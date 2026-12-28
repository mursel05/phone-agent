package dev.mursal.phoneagent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Path;
import android.os.Bundle;
import android.os.PowerManager;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ScreenService extends AccessibilityService {
  static final class Refused extends Exception {
    Refused(String message) {
      super(message);
    }
  }

  record Picture(String screen, String jpeg) {}

  private static final int REMEMBERED_SCREENS = 6;
  private static volatile ScreenService active;

  private final Map<String, Screen> screens = new LinkedHashMap<>() {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Screen> eldest) {
      return size() > REMEMBERED_SCREENS;
    }
  };
  private int counter;
  private Screen latest;

  static ScreenService get() throws Refused {
    ScreenService service = active;
    if (service == null) throw new Refused("Screen control is off. Ask the user to open Phone Agent and turn on screen control.");
    return service;
  }

  static boolean isOn() {
    return active != null;
  }

  @Override
  protected void onServiceConnected() {
    active = this;
    Agent.get(this).changed();
    AgentService.resume(this);
  }

  @Override
  public boolean onUnbind(Intent intent) {
    active = null;
    Agent.get(this).changed();
    return super.onUnbind(intent);
  }

  @Override
  public void onAccessibilityEvent(AccessibilityEvent event) {}

  @Override
  public void onInterrupt() {}

  synchronized String read() throws Refused {
    return remember(look()).format();
  }

  synchronized String tap(int index, String screenId) throws Refused {
    Screen.Element target = locate(index, screenId);
    boolean tapped = target.node().isClickable() && target.node().performAction(AccessibilityNodeInfo.ACTION_CLICK);
    if (!tapped) gesture(target.bounds().centerX(), target.bounds().centerY(), target.bounds().centerX(), target.bounds().centerY(), 60);
    return settled();
  }

  synchronized String swipe(String direction) throws Refused {
    requireSameApp();
    DisplayMetrics size = getResources().getDisplayMetrics();
    float middleX = size.widthPixels * 0.5f;
    float middleY = size.heightPixels * 0.5f;
    switch (direction) {
      case "up" -> gesture(middleX, size.heightPixels * 0.72f, middleX, size.heightPixels * 0.28f, 300);
      case "down" -> gesture(middleX, size.heightPixels * 0.28f, middleX, size.heightPixels * 0.72f, 300);
      case "left" -> gesture(size.widthPixels * 0.85f, middleY, size.widthPixels * 0.15f, middleY, 300);
      case "right" -> gesture(size.widthPixels * 0.15f, middleY, size.widthPixels * 0.85f, middleY, 300);
      default -> throw new Refused("Direction must be up, down, left or right.");
    }
    closeBlockedPanel();
    return settled();
  }

  synchronized String type(String text, boolean submit, int index, String screenId) throws Refused {
    AccessibilityNodeInfo field;
    if (index > 0) {
      field = locate(index, screenId).node();
      field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
    } else {
      requireSameApp();
      AccessibilityNodeInfo root = getRootInActiveWindow();
      field = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
    }
    if (field == null || !field.isEditable()) throw new Refused("No text field is focused. Tap one first.");
    if (field.isPassword()) throw new Refused("This is a password field. The user must type it.");
    String existing = field.isShowingHintText() || field.getText() == null ? "" : field.getText().toString();
    int end = field.getTextSelectionEnd() < 0 ? existing.length() : Math.min(field.getTextSelectionEnd(), existing.length());
    int start = field.getTextSelectionStart() < 0 ? end : Math.min(field.getTextSelectionStart(), end);
    Bundle arguments = new Bundle();
    arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, existing.substring(0, start) + text + existing.substring(end));
    if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) throw new Refused("This field does not accept typed text.");
    Bundle cursor = new Bundle();
    cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start + text.length());
    cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, start + text.length());
    field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, cursor);
    if (submit && !field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())) throw new Refused("The text was typed, but Enter did not work here.");
    return settled();
  }

  synchronized String press(String key) throws Refused {
    requireUnlocked();
    if (key.equals("lock")) return lock();
    int action = switch (key) {
      case "back" -> GLOBAL_ACTION_BACK;
      case "home" -> GLOBAL_ACTION_HOME;
      case "recents" -> GLOBAL_ACTION_RECENTS;
      case "notifications" -> panelAction(GLOBAL_ACTION_NOTIFICATIONS);
      case "quick_settings" -> panelAction(GLOBAL_ACTION_QUICK_SETTINGS);
      default -> throw new Refused("Key must be back, home, recents, lock, notifications or quick_settings.");
    };
    if (action == GLOBAL_ACTION_BACK) requireSameApp();
    performGlobalAction(action);
    return settled();
  }

  private int panelAction(int action) throws Refused {
    if (!Privacy.isPanelAllowed(this)) throw new Refused("The system panel is off. The user can turn it on in Phone Agent.");
    return action;
  }

  private void closeBlockedPanel() throws Refused {
    pause(350);
    AccessibilityNodeInfo front = getRootInActiveWindow();
    if (front == null || Privacy.isPanelAllowed(this) || !Privacy.isSystemPanel(String.valueOf(front.getPackageName()))) return;
    performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
    throw new Refused("That swipe opened the system panel, which is off, so it was closed again. The user can turn it on in Phone Agent.");
  }

  private String lock() throws Refused {
    if (!performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) throw new Refused("Android did not lock the phone.");
    return "The phone is locked. The screen cannot be used until the user unlocks it.";
  }

  synchronized String open(String name) throws Refused {
    requireUnlocked();
    launch(resolve(name));
    return settled();
  }

  synchronized Picture screenshot(String name) throws Refused {
    requireUnlocked();
    String packageName = resolve(name);
    AccessibilityNodeInfo front = getRootInActiveWindow();
    if (front == null || !packageName.equals(String.valueOf(front.getPackageName()))) {
      launch(packageName);
      settled();
    }
    Screen before = capturable(packageName);
    String jpeg = Screenshot.take(this, before.windowId);
    Screen after = capturable(packageName);
    if (after.windowId != before.windowId) throw new Refused("The screen changed during the screenshot. Try again.");
    return new Picture(remember(after).format(), jpeg);
  }

  private Screen capturable(String packageName) throws Refused {
    Screen now = look();
    if (!now.packageName.equals(packageName)) throw new Refused(now.packageName + " is in front, not " + packageName + ". No screenshot was taken.");
    if (now.hidesSomething()) throw new Refused("A password field or a code is on the screen, so no screenshot is allowed. Use read_screen.");
    return now;
  }

  private String resolve(String name) throws Refused {
    if (name.isBlank()) throw new Refused("Give the app name.");
    PackageManager packages = getPackageManager();
    List<ResolveInfo> apps = packages.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
    String wanted = name.toLowerCase(Locale.ROOT);
    ResolveInfo match = null;
    for (ResolveInfo app : apps) {
      String label = app.loadLabel(packages).toString().toLowerCase(Locale.ROOT);
      if (app.activityInfo.packageName.equals(name) || label.equals(wanted)) {
        match = app;
        break;
      }
      if (match == null && label.contains(wanted)) match = app;
    }
    if (match == null) throw new Refused("No app matches " + name + ".");
    String packageName = match.activityInfo.packageName;
    requireAllowed(packageName);
    return packageName;
  }

  private void launch(String packageName) throws Refused {
    Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
    if (launch == null) throw new Refused(packageName + " cannot be opened.");
    startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  String waitFor(String text, int seconds) throws Refused {
    if (text.isBlank()) throw new Refused("Give the text to wait for.");
    String wanted = text.toLowerCase(Locale.ROOT);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.max(1, Math.min(seconds, 30)));
    while (true) {
      String screen = read();
      if (screen.toLowerCase(Locale.ROOT).contains(wanted)) return screen;
      if (System.nanoTime() > deadline) throw new Refused("Did not appear in time. Now:\n" + screen);
      pause(500);
    }
  }

  private Screen.Element locate(int index, String screenId) throws Refused {
    Screen seen = screens.get(screenId);
    if (seen == null) throw new Refused("Screen " + screenId + " is too old. Use read_screen.");
    Screen.Element before = seen.find(index);
    if (before == null) throw new Refused("Screen " + screenId + " has no element " + index + ".");
    Screen now = look();
    Screen.Element target = now.packageName.equals(seen.packageName) ? now.findSame(before) : null;
    if (target == null) throw new Refused("The screen changed. Now:\n" + remember(now).format());
    return target;
  }

  private Screen look() throws Refused {
    requireUnlocked();
    clearCache();
    for (AccessibilityWindowInfo window : getWindows()) {
      if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
      AccessibilityNodeInfo root = window.getRoot();
      if (root != null && root.getPackageName() != null) requireAllowed(root.getPackageName().toString());
    }
    AccessibilityNodeInfo root = getRootInActiveWindow();
    if (root == null) throw new Refused("The screen cannot be read right now. Try again.");
    requireAllowed(String.valueOf(root.getPackageName()));
    return new Screen(Integer.toString(++counter, 36), root);
  }

  private Screen remember(Screen screen) {
    screens.put(screen.id, screen);
    latest = screen;
    return screen;
  }

  private String settled() throws Refused {
    pause(350);
    Screen before = null;
    for (int attempt = 0; attempt < 10; attempt++) {
      Screen now = null;
      try {
        now = look();
      } catch (Refused refused) {
        if (attempt >= 3) throw refused;
      }
      if (now != null && before != null && now.signature().equals(before.signature())) return remember(now).format();
      before = now;
      pause(250);
    }
    return remember(look()).format();
  }

  private void requireSameApp() throws Refused {
    Screen now = look();
    if (latest == null) throw new Refused("Use read_screen first.");
    if (!now.packageName.equals(latest.packageName)) throw new Refused(now.packageName + " is in front now, not " + latest.packageName + ". Use read_screen or open_app.");
  }

  private void requireUnlocked() throws Refused {
    if (!getSystemService(PowerManager.class).isInteractive() || getSystemService(KeyguardManager.class).isKeyguardLocked()) {
      throw new Refused("The phone is locked or its screen is off. Ask the user to unlock it.");
    }
  }

  private void requireAllowed(String packageName) throws Refused {
    if (Privacy.isBlocked(packageName, Privacy.isPanelAllowed(this))) throw new Refused(packageName + " is on the screen and can't be read or tapped. Use open_app to go to the app you need.");
  }

  private void gesture(float fromX, float fromY, float toX, float toY, long duration) throws Refused {
    Path path = new Path();
    path.moveTo(fromX, fromY);
    if (fromX != toX || fromY != toY) path.lineTo(toX, toY);
    CountDownLatch finished = new CountDownLatch(1);
    AtomicBoolean completed = new AtomicBoolean();
    GestureDescription description = new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path, 0, duration)).build();
    dispatchGesture(description, new GestureResultCallback() {
      @Override
      public void onCompleted(GestureDescription gesture) {
        completed.set(true);
        finished.countDown();
      }

      @Override
      public void onCancelled(GestureDescription gesture) {
        finished.countDown();
      }
    }, null);
    try {
      finished.await(5, TimeUnit.SECONDS);
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
    }
    if (!completed.get()) throw new Refused("Android cancelled the touch. Use read_screen and try again.");
  }

  private static void pause(long milliseconds) {
    try {
      Thread.sleep(milliseconds);
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
    }
  }
}
