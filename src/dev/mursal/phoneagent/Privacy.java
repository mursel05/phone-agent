package dev.mursal.phoneagent;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.List;
import java.util.regex.Pattern;

final class Privacy {
  private static final String HIDDEN = "••••";
  private static final int UNICODE = Pattern.UNICODE_CASE | Pattern.CASE_INSENSITIVE;
  private static final Pattern KEYWORD = Pattern.compile(
      "(?<!\\p{L})(?:codes?|kod\\p{L}*|otp|pin|passcode|password|parol\\p{L}*|şifrə\\p{L}*|sifre\\p{L}*|şifre\\p{L}*|təsdiq\\p{L}*|verification|verify|код\\p{L}*|пароль|2fa)(?!\\p{L})", UNICODE);
  private static final Pattern PREFIXED = Pattern.compile("(?<![\\p{L}\\d])[A-Z]{1,3}-\\d{4,8}(?!\\d)");
  private static final Pattern DIGITS = Pattern.compile(
      "(?<![\\d+.,:/])\\d(?:[ -]?\\d){3,7}(?![\\d:/]|[.,]\\d)(?!\\s*(?:azn|usd|eur|try|₼|\\$|€|₺|%))", UNICODE);
  private static final List<String> OWN_CONTROLS = List.of("dev.mursal.phoneagent", "com.anthropic.claude");
  private static final String SYSTEM_PANEL = "com.android.systemui";
  private static final String PANEL_ALLOWED = "system_panel";

  private Privacy() {}

  static boolean isSystemPanel(String packageName) {
    return SYSTEM_PANEL.equals(packageName);
  }

  static boolean isBlocked(String packageName, boolean panelAllowed) {
    return OWN_CONTROLS.contains(packageName) || isSystemPanel(packageName) && !panelAllowed;
  }

  static boolean isPanelAllowed(Context context) {
    return settings(context).getBoolean(PANEL_ALLOWED, false);
  }

  static void allowPanel(Context context, boolean allowed) {
    settings(context).edit().putBoolean(PANEL_ALLOWED, allowed).apply();
  }

  private static SharedPreferences settings(Context context) {
    return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
  }

  static String redactCodes(String text, String context) {
    boolean mentionsCode = KEYWORD.matcher((context + "\n" + text).replace('İ', 'i')).find();
    return mentionsCode ? redactNumbers(text) : PREFIXED.matcher(text).replaceAll(HIDDEN);
  }

  static String redactNumbers(String text) {
    return DIGITS.matcher(PREFIXED.matcher(text).replaceAll(HIDDEN)).replaceAll(HIDDEN);
  }
}
