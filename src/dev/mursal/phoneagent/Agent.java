package dev.mursal.phoneagent;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.system.ErrnoException;
import android.system.Os;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;

final class Agent {
  enum Task { NONE, INSTALL, SIGN_IN, RUN }

  private static final String PRIVATE = "root/.phone-agent/";
  private static final String WORKSPACE = "root/phone-agent/";
  private static final int SIGNAL_QUIT = 3;
  private static final long RESTART_DELAY = 15_000;
  private static final int MOVE_ATTEMPTS = 12;
  private static final List<String> SIGN_IN_HOSTS = List.of("claude.ai", "claude.com", "anthropic.com");
  private static final Map<String, String> WORKSPACE_FILES = Map.of(
      "CLAUDE.md", "CLAUDE.md", "mcp.json", ".mcp.json", "settings.json", ".claude/settings.json");

  private static Agent instance;

  private final Context context;
  private final Linux linux;
  private final Terminal terminal = new Terminal();
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Set<Runnable> listeners = new CopyOnWriteArraySet<>();
  private final AtomicBoolean refreshing = new AtomicBoolean();
  private volatile Task task = Task.NONE;
  private volatile String progress = "";
  private volatile boolean stopping;
  private volatile Process process;

  private Agent(Context context) {
    this.context = context;
    linux = new Linux(context);
    note("app process started, pid " + android.os.Process.myPid());
  }

  static synchronized Agent get(Context context) {
    if (instance == null) instance = new Agent(context.getApplicationContext());
    return instance;
  }

  Task task() {
    return task;
  }

  String progress() {
    return progress;
  }

  String console() {
    return terminal.text();
  }

  Terminal.Question question() {
    return process == null ? null : terminal.question();
  }

  void answerYesOrNo(boolean yes) {
    if (!yes) stopping = true;
    send(yes ? "y\r" : "n\r");
  }

  void choose(String choice) {
    new Thread(() -> {
      for (int attempt = 0; attempt < MOVE_ATTEMPTS; attempt++) {
        Terminal.Question asked = question();
        int wanted = asked == null ? -1 : asked.choices().indexOf(choice);
        if (wanted < 0) return;
        if (wanted == asked.selected()) {
          if (choice.startsWith("No")) stopping = true;
          send("\r");
          return;
        }
        send(wanted > asked.selected() ? "\u001b[B" : "\u001b[A");
        try {
          Thread.sleep(300);
        } catch (InterruptedException error) {
          Thread.currentThread().interrupt();
          return;
        }
      }
      note("could not select the answer");
    }, "agent-choice").start();
  }

  boolean isInstalled() {
    return linux.hasUbuntu() && linux.hasClaude();
  }

  boolean isSignedIn() {
    return linux.guest(PRIVATE + "signed-in").exists();
  }

  void listen(Runnable listener) {
    listeners.add(listener);
  }

  void forget(Runnable listener) {
    listeners.remove(listener);
  }

  void changed() {
    if (!refreshing.compareAndSet(false, true)) return;
    main.postDelayed(() -> {
      refreshing.set(false);
      listeners.forEach(Runnable::run);
    }, 100);
  }

  synchronized boolean begin(Task next, Runnable onFinished) {
    if (task != Task.NONE) return false;
    task = next;
    stopping = false;
    terminal.clear();
    new Thread(() -> {
      try {
        switch (next) {
          case INSTALL -> install();
          case SIGN_IN -> signIn();
          case RUN -> run();
          case NONE -> {}
        }
      } catch (Exception error) {
        note(next + " failed: " + error);
        terminal.print("\n" + error.getMessage() + "\n");
      } finally {
        task = Task.NONE;
        progress = "";
        changed();
        main.post(onFinished);
      }
    }, "agent").start();
    changed();
    return true;
  }

  void send(String text) {
    Process current = process;
    if (current == null) return;
    new Thread(() -> {
      try {
        OutputStream input = current.getOutputStream();
        input.write(text.getBytes(StandardCharsets.UTF_8));
        input.flush();
      } catch (IOException error) {
        note("input failed: " + error);
      }
    }, "agent-input").start();
  }

  void stop() {
    stopping = true;
    send("\u0003");
    Process current = process;
    if (current == null) return;
    new Thread(() -> {
      try {
        if (current.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) return;
        android.os.Process.sendSignal(Integer.parseInt(Files.readString(pidFile().toPath()).trim()), SIGNAL_QUIT);
      } catch (IOException | InterruptedException error) {
        note("stop failed: " + error);
      }
    }, "agent-stop").start();
  }

  void note(String event) {
    String line = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS) + " " + event + "\n";
    try {
      Files.writeString(new File(context.getFilesDir(), "events.log").toPath(), line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException error) {
      android.util.Log.w("PhoneAgent", error);
    }
  }

  private void install() throws Exception {
    if (!linux.hasUbuntu()) {
      show("Downloading Ubuntu");
      linux.installUbuntu(percent -> show(percent < 100 ? "Downloading Ubuntu " + percent + "%" : "Unpacking Ubuntu"), terminal::print);
      note("ubuntu installed");
    }
    writeFiles();
    show("Installing Claude Code");
    int code = runScript("install.sh");
    note("install.sh ended with " + code);
    if (code != 0 || !linux.hasClaude()) throw new IOException("The installation stopped. Check your internet connection and tap Install again.");
  }

  private void signIn() throws Exception {
    writeFiles();
    show("Signing in");
    File request = linux.guest(PRIVATE + "open-url");
    Files.deleteIfExists(request.toPath());
    Thread watcher = new Thread(() -> openRequestedPages(request), "sign-in-pages");
    watcher.start();
    try {
      note("login.sh ended with " + runScript("login.sh"));
    } finally {
      watcher.interrupt();
    }
  }

  private void run() throws Exception {
    writeFiles();
    byte[] secret = new byte[32];
    new SecureRandom().nextBytes(secret);
    String token = Linux.hex(secret);
    linux.writePrivate(PRIVATE + "headers.json", "{\"Authorization\":\"Bearer " + token + "\"}\n");
    Alerts alerts = new Alerts(context);
    try (PhoneServer server = new PhoneServer(token, asset("tools.json"), alerts::handle)) {
      server.listen();
      while (!stopping) {
        show("Running");
        note("claude started");
        note("claude ended with " + runScript("run.sh"));
        if (stopping) return;
        show("Claude ended. Restarting in 15 seconds");
        long resumeAt = System.currentTimeMillis() + RESTART_DELAY;
        while (!stopping && System.currentTimeMillis() < resumeAt) Thread.sleep(250);
      }
    } finally {
      alerts.clear();
    }
  }

  private int runScript(String name) throws IOException, InterruptedException {
    Process started = linux.start(pidFile(), "/usr/bin/script", "-qefc", "stty cols " + Terminal.COLUMNS + " rows " + Terminal.ROWS + "; exec /root/.phone-agent/guest/" + name, "/dev/null");
    process = started;
    try (Reader output = new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8)) {
      char[] buffer = new char[4096];
      int count;
      while ((count = output.read(buffer)) > 0) {
        terminal.print(new String(buffer, 0, count));
        changed();
      }
      return started.waitFor();
    } finally {
      process = null;
      changed();
    }
  }

  private void openRequestedPages(File request) {
    try {
      while (true) {
        Thread.sleep(300);
        if (!request.exists()) continue;
        Uri page = Uri.parse(Files.readString(request.toPath()).trim());
        Files.deleteIfExists(request.toPath());
        String host = String.valueOf(page.getHost());
        boolean known = SIGN_IN_HOSTS.stream().anyMatch(allowed -> host.equals(allowed) || host.endsWith("." + allowed));
        if (!"https".equals(page.getScheme()) || !known) {
          terminal.print("\nIgnored a page outside Anthropic's sign-in: " + host + "\n");
          continue;
        }
        main.post(() -> context.startActivity(new Intent(Intent.ACTION_VIEW, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
      }
    } catch (InterruptedException finished) {
      Thread.currentThread().interrupt();
    } catch (IOException error) {
      note("sign-in page failed: " + error);
    }
  }

  private void writeFiles() throws IOException {
    String[] scripts = context.getAssets().list("guest");
    if (scripts == null || scripts.length == 0) throw new IOException("The app is missing its scripts");
    for (String script : scripts) {
      linux.write(PRIVATE + "guest/" + script, asset("guest/" + script));
      makePrivate(PRIVATE + "guest/" + script);
    }
    makePrivate(PRIVATE);
    for (Map.Entry<String, String> file : WORKSPACE_FILES.entrySet()) linux.write(WORKSPACE + file.getValue(), asset("workspace/" + file.getKey()));
  }

  private void makePrivate(String path) throws IOException {
    try {
      Os.chmod(linux.guest(path).getPath(), 0700);
    } catch (ErrnoException error) {
      throw new IOException(error);
    }
  }

  private String asset(String name) throws IOException {
    try (InputStream input = context.getAssets().open(name)) {
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private File pidFile() {
    return new File(context.getFilesDir(), "agent.pid");
  }

  private void show(String text) {
    progress = text;
    changed();
  }
}
