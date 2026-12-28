package dev.mursal.phoneagent;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

public final class MainActivity extends Activity {
  private final Runnable refresh = this::show;

  private ScrollView scroll;
  private LinearLayout column;
  private TextView status;
  private Button update;
  private Button install;
  private Button signIn;
  private Button screen;
  private TextView screenHelp;
  private Button appInfo;
  private Button background;
  private Button notifications;
  private Button run;
  private TextView question;
  private LinearLayout answers;
  private TextView console;
  private LinearLayout input;
  private Terminal.Question shown;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    column = new LinearLayout(this);
    column.setOrientation(LinearLayout.VERTICAL);
    int space = pixels(16);
    scroll = new ScrollView(this);
    scroll.addView(column);
    scroll.setOnApplyWindowInsetsListener((view, insets) -> {
      android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
      column.setPadding(space + bars.left, space + bars.top, space + bars.right, space + bars.bottom);
      return WindowInsets.CONSUMED;
    });

    status = text(20, Typeface.DEFAULT_BOLD);
    update = button(view -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Update.page()))));
    update.setText("Update available");
    install = button(view -> AgentService.send(this, AgentService.INSTALL));
    signIn = button(view -> AgentService.send(this, AgentService.SIGN_IN));
    screen = button(view -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    screenHelp = text(13, Typeface.DEFAULT);
    screenHelp.setText("Step 3 refused or greyed out? Android restricts apps installed from a file. Try step 3 first, then open app info, tap the three dots at the top right, choose Allow restricted settings and try step 3 again. That option appears only after you have tried once.");
    appInfo = button(view -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
    appInfo.setText("Open app info");
    background = button(view -> startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
    notifications = button(view -> startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
    run = button(view -> toggle());
    Switch panel = panelSwitch();
    question = text(18, Typeface.DEFAULT_BOLD);
    question.setVisibility(View.GONE);
    answers = new LinearLayout(this);
    answers.setOrientation(LinearLayout.VERTICAL);
    console = text(11, Typeface.MONOSPACE);
    console.setTextIsSelectable(true);
    EditText reply = new EditText(this);
    reply.setHint("Type here only if asked");
    reply.setSingleLine(true);
    Button send = new Button(this);
    send.setText("Send");
    send.setOnClickListener(view -> {
      Agent.get(this).send(reply.getText() + "\r");
      reply.setText("");
    });
    input = row(reply, send);
    for (View view : new View[] {status, update, install, signIn, screen, screenHelp, appInfo, background, notifications, run, panel, console, question, answers, input}) column.addView(view);
    setContentView(scroll);
  }

  @Override
  protected void onResume() {
    super.onResume();
    Agent.get(this).listen(refresh);
    Update.check(version(), () -> runOnUiThread(refresh));
    show();
  }

  @Override
  protected void onPause() {
    Agent.get(this).forget(refresh);
    super.onPause();
  }

  private void show() {
    Agent agent = Agent.get(this);
    boolean idle = agent.task() == Agent.Task.NONE;
    boolean installed = agent.isInstalled();
    boolean signedIn = agent.isSignedIn();
    boolean screenOn = ScreenService.isOn();
    boolean allowed = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
    boolean running = agent.task() == Agent.Task.RUN;
    boolean ready = installed && signedIn && screenOn && allowed;
    Terminal.Question asked = agent.question();
    update.setVisibility(Update.page() == null ? View.GONE : View.VISIBLE);
    status.setText(asked != null ? "Claude needs your answer below" : idle ? (ready ? "Ready to start" : "Do these steps in order") : agent.progress());
    step(install, "1. Install", !installed, idle);
    step(signIn, "2. Sign in to Claude", !signedIn, idle && installed);
    step(screen, screenOn ? "Screen control is on (tap to turn off)" : "3. Turn on screen control", !screenOn || !running, true);
    screenHelp.setVisibility(screenOn ? View.GONE : View.VISIBLE);
    appInfo.setVisibility(screenOn ? View.GONE : View.VISIBLE);
    step(background, "4. Allow it to run in the background", !allowed, true);
    step(notifications, "5. Allow notifications", !getSystemService(NotificationManager.class).areNotificationsEnabled(), true);
    run.setText(running ? "Stop" : "Start");
    run.setEnabled(running || idle && ready);
    console.setText(agent.console());
    showQuestion(asked);
    input.setVisibility(agent.task() == Agent.Task.SIGN_IN ? View.VISIBLE : View.GONE);
  }

  private String version() {
    try {
      return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (PackageManager.NameNotFoundException error) {
      throw new IllegalStateException(error);
    }
  }

  private void toggle() {
    if (Agent.get(this).task() == Agent.Task.RUN) {
      AgentService.send(this, AgentService.STOP);
      return;
    }
    requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
    AgentService.send(this, AgentService.START);
  }

  private Switch panelSwitch() {
    Switch panel = new Switch(this);
    panel.setText("Let Claude use notifications and quick settings");
    panel.setChecked(Privacy.isPanelAllowed(this));
    panel.setPadding(0, pixels(16), 0, pixels(8));
    panel.setOnCheckedChangeListener((view, checked) -> {
      if (!checked) Privacy.allowPanel(this, false);
      else if (!Privacy.isPanelAllowed(this)) confirmPanel(panel);
    });
    return panel;
  }

  private void confirmPanel(Switch panel) {
    new AlertDialog.Builder(this)
        .setTitle("Open the system panel to Claude?")
        .setMessage("Claude will be able to read and tap your notifications and quick settings.\n\n"
            + "It could press Allow on its own requests, so asking you first no longer protects you.\n\n"
            + "It will see messages and codes from all your apps, and strangers can send text meant to trick it.")
        .setPositiveButton("Turn on", (dialog, which) -> Privacy.allowPanel(this, true))
        .setNegativeButton("Cancel", null)
        .setOnDismissListener(dialog -> panel.setChecked(Privacy.isPanelAllowed(this)))
        .show();
  }

  private void showQuestion(Terminal.Question asked) {
    boolean changed = shown == null || asked == null || !shown.text().equals(asked.text()) || !shown.choices().equals(asked.choices());
    if (shown == asked || !changed) return;
    shown = asked;
    answers.removeAllViews();
    question.setText(asked == null ? "" : asked.text());
    question.setVisibility(asked == null ? View.GONE : View.VISIBLE);
    if (asked == null) return;
    Agent agent = Agent.get(this);
    for (String choice : asked.choices()) answer(choice, () -> agent.choose(choice));
    if (asked.choices().isEmpty()) {
      answer("Yes", () -> agent.answerYesOrNo(true));
      answer("No", () -> agent.answerYesOrNo(false));
    }
    scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
  }

  private void answer(String label, Runnable action) {
    Button button = button(view -> action.run());
    button.setText(label);
    answers.addView(button);
  }

  private static void step(Button button, String text, boolean needed, boolean enabled) {
    button.setText(text);
    button.setVisibility(needed ? View.VISIBLE : View.GONE);
    button.setEnabled(enabled);
  }

  private Button button(View.OnClickListener action) {
    Button button = new Button(this);
    button.setAllCaps(false);
    button.setOnClickListener(action);
    LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    layout.topMargin = pixels(10);
    button.setLayoutParams(layout);
    return button;
  }

  private TextView text(int size, Typeface typeface) {
    TextView view = new TextView(this);
    view.setTextSize(size);
    view.setTypeface(typeface);
    view.setPadding(0, pixels(8), 0, pixels(8));
    return view;
  }

  private LinearLayout row(View first, View second) {
    LinearLayout row = new LinearLayout(this);
    row.addView(first, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    row.addView(second);
    return row;
  }

  private int pixels(int size) {
    return Math.round(size * getResources().getDisplayMetrics().density);
  }
}
