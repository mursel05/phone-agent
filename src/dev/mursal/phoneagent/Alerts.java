package dev.mursal.phoneagent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.service.notification.StatusBarNotification;
import org.json.JSONObject;

final class Alerts {
  private static final String CHANNEL = "updates";
  private static final String CLAUDE_APP = "com.anthropic.claude";
  private static final int NOTIFICATION = 2;

  private final Context context;
  private final NotificationManager manager;

  Alerts(Context context) {
    this.context = context;
    manager = context.getSystemService(NotificationManager.class);
    manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Finished and waiting for you", NotificationManager.IMPORTANCE_HIGH));
  }

  void handle(JSONObject event) {
    String session = event.optString("session");
    switch (event.optString("event")) {
      case "Stop" -> {
        if (event.optBoolean("background")) show(session, "Claude replied", "Something is still running in the background");
        else show(session, "Claude finished", "Tap to see the result");
      }
      case "StopFailure" -> show(session, "Claude stopped with an error", "Tap to see what happened");
      case "Notification" -> show(session, "Claude needs your approval", "Tap to answer");
      default -> manager.cancel(session, NOTIFICATION);
    }
  }

  void clear() {
    for (StatusBarNotification shown : manager.getActiveNotifications()) {
      if (shown.getId() == NOTIFICATION) manager.cancel(shown.getTag(), NOTIFICATION);
    }
  }

  private void show(String session, String title, String text) {
    Intent claude = context.getPackageManager().getLaunchIntentForPackage(CLAUDE_APP);
    Intent open = claude != null ? claude : new Intent(context, MainActivity.class);
    manager.notify(session, NOTIFICATION, new Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.icon_notification)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(PendingIntent.getActivity(context, 2, open, PendingIntent.FLAG_IMMUTABLE))
        .setAutoCancel(true)
        .build());
  }
}
