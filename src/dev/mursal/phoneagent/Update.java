package dev.mursal.phoneagent;

import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Pattern;

final class Update {
  private static final String RELEASES = "https://api.github.com/repos/mursel05/phone-agent/releases?per_page=20";
  private static final Pattern VERSION = Pattern.compile("\\d{1,6}(\\.\\d{1,6}){2}");
  private static final long INTERVAL = 6 * 60 * 60 * 1000L;
  private static final int TIMEOUT = 10_000;

  private static volatile String page;
  private static volatile long checked = -INTERVAL;

  private Update() {}

  static String page() {
    return page;
  }

  static void check(String installed, Runnable done) {
    long now = SystemClock.elapsedRealtime();
    if (now - checked < INTERVAL) return;
    checked = now;
    new Thread(() -> {
      try {
        page = newerPage(installed, new JSONArray(download()));
        done.run();
      } catch (IOException | JSONException error) {
        checked = -INTERVAL;
        Log.w("PhoneAgent", "Update check failed", error);
      }
    }).start();
  }

  private static String download() throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(RELEASES).openConnection();
    connection.setConnectTimeout(TIMEOUT);
    connection.setReadTimeout(TIMEOUT);
    connection.setRequestProperty("Accept", "application/vnd.github+json");
    connection.setRequestProperty("User-Agent", "phone-agent");
    try (InputStream body = connection.getInputStream()) {
      return new String(body.readAllBytes(), StandardCharsets.UTF_8);
    } finally {
      connection.disconnect();
    }
  }

  private static String newerPage(String installed, JSONArray releases) throws JSONException {
    String newest = installed;
    String found = null;
    for (int index = 0; index < releases.length(); index++) {
      JSONObject release = releases.getJSONObject(index);
      String version = release.getString("tag_name").replaceFirst("^v", "");
      if (release.getBoolean("draft") || !isNewer(version, newest)) continue;
      newest = version;
      found = release.getString("html_url");
    }
    return found;
  }

  private static boolean isNewer(String version, String other) {
    if (!VERSION.matcher(version).matches() || !VERSION.matcher(other).matches()) return false;
    return Arrays.compare(numbers(version), numbers(other)) > 0;
  }

  private static int[] numbers(String version) {
    return Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
  }
}
