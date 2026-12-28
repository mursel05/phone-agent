package dev.mursal.phoneagent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Region;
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

  record Spot(int x, int y) {}

  private record Shot(String screen, int windowId, String packageName, Rect bounds, int width, int height) {}

  private static final int REMEMBERED_SCREENS = 6;
  private static final int TOUCH = 60;
  private static final int HOLD = 800;
  private static final int SWIPE = 300;
  private static final int PATH_CHECKS = 16;
  private static final String SETTINGS_SCREEN = "android\\.settings\\.[A-Za-z0-9_.]+";
  private static volatile ScreenService active;

  private final Map<String, Screen> screens = new LinkedHashMap<>() {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Screen> eldest) {
      return size() > REMEMBERED_SCREENS;
    }
  };
  private int counter;
  private Screen latest;
  private Shot shot;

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

  synchronized String tap(int index, String screenId, Spot spot, boolean hold) throws Refused {
    int duration = hold ? HOLD : TOUCH;
    if (spot != null) {
      PointF point = point(spot, screenId);
      gesture(point, point, duration);
      return settled();
    }
    Screen.Element target = locate(index, screenId);
    AccessibilityNodeInfo node = target.node();
    boolean done = hold
        ? node.isLongClickable() && node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        : node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    if (!done) {
      PointF center = new PointF(target.bounds().centerX(), target.bounds().centerY());
      gesture(center, center, duration);
    }
    return settled();
  }

  synchronized String swipe(String direction, Spot from, Spot to, String screenId, boolean hold) throws Refused {
    if (from != null || to != null) {
      if (from == null || to == null) throw new Refused("Give from_x, from_y, to_x and to_y.");
      PointF start = point(from, screenId);
      PointF end = point(to, screenId);
      if (hold) drag(start, end);
      else gesture(start, end, SWIPE);
    } else {
      requireSameApp();
      DisplayMetrics size = getResources().getDisplayMetrics();
      float width = size.widthPixels;
      float height = size.heightPixels;
      PointF top = new PointF(width * 0.5f, height * 0.28f);
      PointF bottom = new PointF(width * 0.5f, height * 0.72f);
      PointF left = new PointF(width * 0.15f, height * 0.5f);
      PointF right = new PointF(width * 0.85f, height * 0.5f);
      switch (direction) {
        case "up" -> gesture(bottom, top, SWIPE);
        case "down" -> gesture(top, bottom, SWIPE);
        case "left" -> gesture(right, left, SWIPE);
        case "right" -> gesture(left, right, SWIPE);
        default -> throw new Refused("Direction must be up, down, left or right.");
      }
    }
    closeBlockedPanel();
    return settled();
  }

  private PointF point(Spot spot, String screenId) throws Refused {
    Shot seen = shot;
    if (seen == null || !seen.screen().equals(screenId)) throw new Refused("Points need the screen id of the latest screenshot. Take a screenshot first.");
    if (spot.x() < 0 || spot.y() < 0 || spot.x() >= seen.width() || spot.y() >= seen.height()) {
      throw new Refused("The point is outside the " + seen.width() + "x" + seen.height() + " picture.");
    }
    Screen now = look();
    if (!now.packageName.equals(seen.packageName()) || now.windowId != seen.windowId() || !boundsOf(now.windowId).equals(seen.bounds())) {
      throw new Refused("The window changed since the screenshot. Take another one.");
    }
    if (now.hidesSomething()) throw new Refused("A password field or a code is on the screen, so touching by point is not allowed. Use read_screen.");
    Rect bounds = seen.bounds();
    return new PointF(bounds.left + (float) spot.x() * bounds.width() / seen.width(), bounds.top + (float) spot.y() * bounds.height() / seen.height());
  }

  private Rect boundsOf(int windowId) throws Refused {
    for (AccessibilityWindowInfo window : getWindows()) {
      if (window.getId() != windowId) continue;
      Rect bounds = new Rect();
      window.getBoundsInScreen(bounds);
      return bounds;
    }
    throw new Refused("The window is gone. Try again.");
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
      case "all_apps" -> GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS;
      default -> throw new Refused("Key must be back, home, recents, all_apps, lock, notifications or quick_settings.");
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
    if (name.matches(SETTINGS_SCREEN)) openSettings(name);
    else launch(resolve(name));
    return settled();
  }

  private void openSettings(String action) throws Refused {
    try {
      startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    } catch (ActivityNotFoundException | SecurityException error) {
      throw new Refused("This phone has no screen for " + action + " that can be opened.");
    }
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
    Rect bounds = boundsOf(before.windowId);
    Screenshot.Image image = Screenshot.take(this, before.windowId);
    Screen after = capturable(packageName);
    if (after.windowId != before.windowId) throw new Refused("The screen changed during the screenshot. Try again.");
    shot = new Shot(after.id, after.windowId, after.packageName, bounds, image.width(), image.height());
    String size = "\nPicture " + image.width() + "x" + image.height() + ". To touch a point in it, give x and y with screen " + after.id + ".";
    return new Picture(remember(after).format() + size, image.jpeg());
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

  private void gesture(PointF from, PointF to, long duration) throws Refused {
    requireReachable(from, to);
    dispatch(new GestureDescription.StrokeDescription(line(from, to), 0, duration));
  }

  private void drag(PointF from, PointF to) throws Refused {
    requireReachable(from, to);
    GestureDescription.StrokeDescription press = new GestureDescription.StrokeDescription(line(from, from), 0, HOLD, true);
    dispatch(press);
    dispatch(press.continueStroke(line(from, to), 0, HOLD, false));
  }

  private static Path line(PointF from, PointF to) {
    Path path = new Path();
    path.moveTo(from.x, from.y);
    if (!from.equals(to)) path.lineTo(to.x, to.y);
    return path;
  }

  private void requireReachable(PointF from, PointF to) throws Refused {
    List<AccessibilityWindowInfo> windows = getWindows();
    Region region = new Region();
    for (int step = 0; step <= PATH_CHECKS; step++) {
      int x = Math.round(from.x + (to.x - from.x) * step / PATH_CHECKS);
      int y = Math.round(from.y + (to.y - from.y) * step / PATH_CHECKS);
      for (AccessibilityWindowInfo window : windows) {
        window.getRegionInScreen(region);
        if (!region.contains(x, y)) continue;
        AccessibilityNodeInfo root = window.getRoot();
        if (root == null || root.getPackageName() == null) throw new Refused("The touch would land on something that can't be checked. Use read_screen.");
        requireAllowed(root.getPackageName().toString());
        break;
      }
    }
  }

  private void dispatch(GestureDescription.StrokeDescription stroke) throws Refused {
    CountDownLatch finished = new CountDownLatch(1);
    AtomicBoolean completed = new AtomicBoolean();
    GestureDescription description = new GestureDescription.Builder().addStroke(stroke).build();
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
