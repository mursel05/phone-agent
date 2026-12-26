package dev.mursal.phoneagent;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

final class Linux {
  private static final String IMAGE = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release/ubuntu-base-26.04.1-base-arm64.tar.gz";
  private static final String IMAGE_SHA256 = "5a1906794ced63a71a8119c3f211ef5f0bbe0a243001b4bbd41fdf80c5b219fd";
  private static final Map<String, String> RESTRICTED_PROC_FILES = Map.of(
      "loadavg", "0.12 0.07 0.02 2/165 765\n",
      "stat", "cpu  1957 0 2877 93280 262 342 254 87 0 0\ncpu0 31 0 226 12027 82 10 4 9 0 0\nctxt 140223\nbtime 1680020856\nprocesses 772\nprocs_running 2\nprocs_blocked 0\n",
      "uptime", "124.08 932.80\n",
      "version", "Linux version 6.6.0 (android) #1 SMP PREEMPT\n",
      "vmstat", "nr_free_pages 1743136\nnr_zone_inactive_anon 179281\n");

  private static final int HOSTNAME_BYTES = 64;

  private final Context context;
  private final File base;
  private final File temporary;
  private final File libraries;
  final File root;

  Linux(Context context) {
    this.context = context;
    base = new File(context.getFilesDir(), "linux");
    root = new File(base, "ubuntu");
    temporary = new File(base, "tmp");
    libraries = new File(base, "lib");
  }

  File guest(String path) {
    return new File(root, path);
  }

  boolean hasUbuntu() {
    return new File(base, "ubuntu.ready").exists();
  }

  boolean hasClaude() {
    return Files.isSymbolicLink(guest("root/.local/bin/claude").toPath()) || guest("root/.local/bin/claude").exists();
  }

  void installUbuntu(IntConsumer onPercent, java.util.function.Consumer<String> onOutput) throws IOException, InterruptedException {
    prepare();
    File archive = new File(base, "ubuntu.tar.gz");
    download(archive, onPercent);
    deleteTree(root);
    if (!root.mkdirs()) throw new IOException("Could not create " + root);
    Process process = launch(new File(base, "unpack.pid"), List.of(
        proot(), "--link2symlink", "-0", "/system/bin/tar", "-xzf", archive.getPath(), "-C", root.getPath()));
    process.getOutputStream().close();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (process.waitFor() != 0) throw new IOException("Unpacking failed: " + output);
    if (!output.isBlank()) onOutput.accept(output);
    write("etc/resolv.conf", "nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
    write("etc/hosts", "127.0.0.1 localhost\n");
    write("etc/apt/apt.conf.d/99phone-agent", "APT::Sandbox::User \"root\";\n");
    Files.delete(archive.toPath());
    Files.write(new File(base, "ubuntu.ready").toPath(), new byte[0]);
  }

  void write(String path, String text) throws IOException {
    File target = guest(path);
    File parent = target.getParentFile();
    if (parent != null) Files.createDirectories(parent.toPath());
    if (Files.isSymbolicLink(target.toPath())) Files.delete(target.toPath());
    Files.write(target.toPath(), text.getBytes(StandardCharsets.UTF_8));
  }

  void writePrivate(String path, String text) throws IOException {
    write(path, "");
    try {
      Os.chmod(guest(path).getPath(), 0600);
    } catch (ErrnoException error) {
      throw new IOException(error);
    }
    write(path, text);
  }

  Process start(File pidFile, String... command) throws IOException {
    prepare();
    List<String> arguments = new ArrayList<>(List.of(
        proot(), "--kill-on-exit", "--link2symlink", "--sysvipc", "-L", "-0", "-k", systemIdentity(),
        "-r", root.getPath(), "-w", "/root",
        "-b", "/dev", "-b", "/dev/urandom:/dev/random", "-b", "/proc", "-b", "/sys",
        "-b", guest("tmp").getPath() + ":/dev/shm"));
    for (String name : RESTRICTED_PROC_FILES.keySet()) {
      if (!isReadable(new File("/proc", name))) arguments.addAll(List.of("-b", new File(base, "proc/" + name).getPath() + ":/proc/" + name));
    }
    arguments.addAll(List.of(
        "/usr/bin/env", "-i", "HOME=/root", "USER=root", "LANG=C.UTF-8", "TERM=xterm-256color", "TMPDIR=/tmp", "SHELL=/bin/bash",
        "PATH=/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "BROWSER=/root/.phone-agent/guest/open-url.sh"));
    arguments.addAll(Arrays.asList(command));
    return launch(pidFile, arguments);
  }

  private String proot() {
    return new File(context.getApplicationInfo().nativeLibraryDir, "libproot.so").getPath();
  }

  private String systemIdentity() {
    String release = System.getProperty("os.version", "6.6.0");
    return String.join("\\", "", "Linux", deviceName(), release, "#1 SMP PREEMPT", "aarch64", "localdomain", "-1", "");
  }

  private String deviceName() {
    String name = hostname(Settings.Global.getString(context.getContentResolver(), Settings.Global.DEVICE_NAME));
    return name.isEmpty() ? hostname(Build.MANUFACTURER + " " + Build.MODEL) : name;
  }

  private static String hostname(String text) {
    if (text == null) return "";
    String name = text.replaceAll("[\\\\\\p{Cntrl}]", "").strip();
    while (name.getBytes(StandardCharsets.UTF_8).length > HOSTNAME_BYTES) {
      name = name.substring(0, name.offsetByCodePoints(name.length(), -1)).strip();
    }
    return name;
  }

  private Process launch(File pidFile, List<String> arguments) throws IOException {
    List<String> command = new ArrayList<>(List.of("/system/bin/sh", "-c", "echo $$ > \"$0\"; exec \"$@\"", pidFile.getPath()));
    command.addAll(arguments);
    ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).directory(base);
    Map<String, String> environment = builder.environment();
    environment.clear();
    environment.put("PATH", "/system/bin");
    environment.put("LD_LIBRARY_PATH", libraries.getPath());
    environment.put("PROOT_LOADER", new File(context.getApplicationInfo().nativeLibraryDir, "libproot-loader.so").getPath());
    environment.put("PROOT_TMP_DIR", temporary.getPath());
    return builder.start();
  }

  private void prepare() throws IOException {
    for (File folder : List.of(base, temporary, libraries, new File(base, "proc"))) Files.createDirectories(folder.toPath());
    for (Map.Entry<String, String> file : RESTRICTED_PROC_FILES.entrySet()) {
      Files.write(new File(base, "proc/" + file.getKey()).toPath(), file.getValue().getBytes(StandardCharsets.UTF_8));
    }
    String nativeFolder = context.getApplicationInfo().nativeLibraryDir;
    for (Map.Entry<String, String> link : Map.of("libtalloc.so.2", "libtalloc.so", "libandroid-shmem.so", "libandroid-shmem.so").entrySet()) {
      File source = new File(libraries, link.getKey());
      Files.deleteIfExists(source.toPath());
      Files.createSymbolicLink(source.toPath(), new File(nativeFolder, link.getValue()).toPath());
    }
  }

  private static boolean isReadable(File file) {
    try (InputStream input = new FileInputStream(file)) {
      return input.read() >= 0;
    } catch (IOException error) {
      return false;
    }
  }

  private static void download(File target, IntConsumer onPercent) throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(IMAGE).openConnection();
    connection.setConnectTimeout(20_000);
    connection.setReadTimeout(30_000);
    MessageDigest digest = sha256();
    try (InputStream input = connection.getInputStream(); OutputStream output = new FileOutputStream(target)) {
      long total = connection.getContentLengthLong();
      long received = 0;
      byte[] buffer = new byte[64 * 1024];
      int count;
      while ((count = input.read(buffer)) > 0) {
        output.write(buffer, 0, count);
        digest.update(buffer, 0, count);
        received += count;
        if (total > 0) onPercent.accept((int) (received * 100 / total));
      }
    } finally {
      connection.disconnect();
    }
    if (!hex(digest.digest()).equals(IMAGE_SHA256)) {
      Files.delete(target.toPath());
      throw new IOException("The Ubuntu download does not match its checksum");
    }
  }

  static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException error) {
      throw new IllegalStateException(error);
    }
  }

  static String hex(byte[] bytes) {
    StringBuilder text = new StringBuilder();
    for (byte value : bytes) text.append(String.format("%02x", value));
    return text.toString();
  }

  private static void deleteTree(File file) throws IOException {
    if (!Files.isSymbolicLink(file.toPath())) {
      File[] children = file.listFiles();
      if (children != null) for (File child : children) deleteTree(child);
    }
    Files.deleteIfExists(file.toPath());
  }
}
