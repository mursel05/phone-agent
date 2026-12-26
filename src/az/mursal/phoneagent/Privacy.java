package az.mursal.phoneagent;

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
  private static final List<Pattern> BLOCKED = List.of(
      "*bank*", "*wallet*", "*authenticator*", "*password*", "*keepass*", "*bitwarden*", "*lastpass*", "*dashlane*",
      "*1password*", "*onepassword*", "*authy*", "*paypal*", "*revolut*", "*wise.android*", "*binance*", "*coinbase*",
      "*birbank*", "*m10*", "com.samsung.android.spay*", "com.samsung.android.samsungpass*", "com.samsung.knox.securefolder",
      "com.google.android.apps.nbu.paisa*", "az.dpc.sima*").stream().map(Privacy::toPattern).toList();
  private static final List<String> OWN_CONTROLS = List.of("az.mursal.phoneagent", "com.anthropic.claude", "com.android.systemui");

  private Privacy() {}

  static boolean isBlocked(String packageName) {
    return BLOCKED.stream().anyMatch(pattern -> pattern.matcher(packageName).matches());
  }

  static boolean isOwnControl(String packageName) {
    return OWN_CONTROLS.contains(packageName);
  }

  static String redactCodes(String text, String context) {
    String withoutPrefixed = PREFIXED.matcher(text).replaceAll(HIDDEN);
    boolean mentionsCode = KEYWORD.matcher((context + "\n" + text).replace('İ', 'i')).find();
    return mentionsCode ? DIGITS.matcher(withoutPrefixed).replaceAll(HIDDEN) : withoutPrefixed;
  }

  private static Pattern toPattern(String glob) {
    return Pattern.compile("\\Q" + glob.replace("*", "\\E.*\\Q") + "\\E", Pattern.CASE_INSENSITIVE);
  }
}
