package dev.mursal.phoneagent;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;

final class Screen {
  record Element(int index, String label, String role, Rect bounds, List<String> flags, AccessibilityNodeInfo node) {}

  private static final int MAX_LABEL = 1000;
  private static final int MAX_DEPTH = 80;
  private static final int MOVE_TOLERANCE = 40;

  final String id;
  final String packageName;
  final int windowId;
  final List<Element> elements = new ArrayList<>();
  private boolean hasPassword;

  Screen(String id, AccessibilityNodeInfo root) {
    this.id = id;
    packageName = String.valueOf(root.getPackageName());
    windowId = root.getWindowId();
    collect(root, false, 0);
  }

  String format() {
    StringBuilder text = new StringBuilder("screen ").append(id).append(" · ").append(packageName);
    for (int position = 0; position < elements.size(); position++) {
      Element element = elements.get(position);
      String label = redactedLabel(position);
      if (label.length() > MAX_LABEL) label = label.substring(0, MAX_LABEL) + "…";
      text.append('\n').append(element.index()).append(' ').append(element.role());
      if (!label.isEmpty()) text.append(' ').append(JSONObject.quote(label).replace("\\/", "/"));
      if (!element.flags().isEmpty()) text.append(" (").append(String.join(", ", element.flags())).append(')');
    }
    return text.toString();
  }

  boolean hidesSomething() {
    for (int position = 0; position < elements.size(); position++) {
      if (!redactedLabel(position).equals(elements.get(position).label())) return true;
    }
    return hasPassword;
  }

  private String redactedLabel(int position) {
    String before = position > 0 ? elements.get(position - 1).label() : "";
    String after = position + 1 < elements.size() ? elements.get(position + 1).label() : "";
    String label = elements.get(position).label();
    return Privacy.isSystemPanel(packageName) ? Privacy.redactNumbers(label) : Privacy.redactCodes(label, before + "\n" + after);
  }

  String signature() {
    String text = format();
    int firstLine = text.indexOf('\n');
    return packageName + (firstLine < 0 ? "" : text.substring(firstLine));
  }

  Element find(int index) {
    return index >= 1 && index <= elements.size() ? elements.get(index - 1) : null;
  }

  Element findSame(Element before) {
    for (Element now : elements) {
      boolean near = Math.abs(now.bounds().centerX() - before.bounds().centerX()) <= MOVE_TOLERANCE
          && Math.abs(now.bounds().centerY() - before.bounds().centerY()) <= MOVE_TOLERANCE;
      if (near && now.label().equals(before.label()) && now.role().equals(before.role())) return now;
    }
    return null;
  }

  private void collect(AccessibilityNodeInfo node, boolean insideLabelled, int depth) {
    if (node == null || depth > MAX_DEPTH || !node.isVisibleToUser()) return;
    hasPassword |= node.isPassword();
    boolean interactive = isInteractive(node);
    String role = roleOf(node);
    String own = ownText(node);
    String label = interactive ? labelOf(node, role) : own;
    Rect bounds = new Rect();
    node.getBoundsInScreen(bounds);
    boolean keep = interactive ? !label.isEmpty() || role.equals("input") || role.equals("list") : !label.isEmpty() && !insideLabelled;
    if (keep && !bounds.isEmpty()) elements.add(new Element(elements.size() + 1, label, role, bounds, flagsOf(node, role), node));
    boolean absorbs = interactive && !role.equals("list") && !role.equals("input") && own.isEmpty();
    for (int child = 0; child < node.getChildCount(); child++) collect(node.getChild(child), interactive ? absorbs : insideLabelled, depth + 1);
  }

  private static boolean isInput(AccessibilityNodeInfo node) {
    return node.isEditable() || String.valueOf(node.getClassName()).matches(".*(EditText|AutoComplete).*");
  }

  private static boolean isInteractive(AccessibilityNodeInfo node) {
    return isInput(node) || node.isClickable() || node.isCheckable() || node.isScrollable() || node.isLongClickable();
  }

  private static String ownText(AccessibilityNodeInfo node) {
    if (node.isPassword()) return "password field";
    CharSequence text = node.isShowingHintText() ? null : node.getText();
    if (text != null && text.length() > 0) return text.toString();
    CharSequence description = node.getContentDescription();
    return description == null ? "" : description.toString();
  }

  private static void addChildText(AccessibilityNodeInfo node, Set<String> found, int depth) {
    if (depth > MAX_DEPTH) return;
    for (int position = 0; position < node.getChildCount(); position++) {
      AccessibilityNodeInfo child = node.getChild(position);
      if (child == null || !child.isVisibleToUser() || isInteractive(child)) continue;
      String text = ownText(child);
      if (!text.isEmpty()) found.add(text);
      addChildText(child, found, depth + 1);
    }
  }

  private static String roleOf(AccessibilityNodeInfo node) {
    String className = String.valueOf(node.getClassName());
    if (isInput(node)) return "input";
    if (node.isCheckable()) return className.contains("CheckBox") ? "checkbox" : className.contains("Radio") ? "radio" : "switch";
    if (node.isClickable() || node.isLongClickable()) return "button";
    return node.isScrollable() ? "list" : "text";
  }

  private static String labelOf(AccessibilityNodeInfo node, String role) {
    String own = ownText(node);
    if (!own.isEmpty()) return own;
    if (role.equals("input")) return node.getHintText() == null ? "" : node.getHintText().toString();
    if (role.equals("list")) return "";
    Set<String> inner = new LinkedHashSet<>();
    addChildText(node, inner, 0);
    if (!inner.isEmpty()) return String.join(" · ", inner);
    String resource = node.getViewIdResourceName();
    return resource == null ? "" : "#" + resource.substring(resource.lastIndexOf('/') + 1);
  }

  @SuppressWarnings("deprecation")
  private static List<String> flagsOf(AccessibilityNodeInfo node, String role) {
    List<String> flags = new ArrayList<>();
    boolean noText = node.isShowingHintText() || node.getText() == null || node.getText().length() == 0;
    if (List.of("switch", "checkbox", "radio").contains(role)) flags.add(node.isChecked() ? "on" : "off");
    if (role.equals("input") && noText && !node.isPassword()) flags.add("empty");
    if (!node.isEnabled()) flags.add("disabled");
    if (node.isSelected()) flags.add("selected");
    if (role.equals("input") && node.isFocused()) flags.add("focused");
    return flags;
  }
}
