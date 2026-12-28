package dev.mursal.phoneagent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.PowerManager;

public final class AgentService extends Service {
  static final String INSTALL = "install";
  static final String SIGN_IN = "sign_in";
  static final String START = "start";
  static final String STOP = "stop";

  private static final String SHOW = "show";

  private static final String CHANNEL = "agent";
  private static final String KEEP_RUNNING = "keep_running";
  private static final int NOTIFICATION = 1;

  private PowerManager.WakeLock wakeLock;

  static void send(Context context, String action) {
    context.startForegroundService(new Intent(context, AgentService.class).setAction(action));
  }

  static void resume(Context context) {
    if (preferences(context).getBoolean(KEEP_RUNNING, false) && Agent.get(context).task() == Agent.Task.NONE) send(context, START);
  }

  @Override
  public void onCreate() {
    NotificationChannel channel = new NotificationChannel(CHANNEL, "Running", NotificationManager.IMPORTANCE_LOW);
    getSystemService(NotificationManager.class).createNotificationChannel(channel);
    wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneagent:run");
    wakeLock.setReferenceCounted(false);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
    Agent agent = Agent.get(this);
    boolean keepRunning = preferences(this).getBoolean(KEEP_RUNNING, false);
    String action = intent == null || intent.getAction() == null ? (keepRunning ? START : STOP) : intent.getAction();
    if (action.equals(START) || action.equals(STOP)) preferences(this).edit().putBoolean(KEEP_RUNNING, action.equals(START)).commit();
    if (intent == null) agent.note("service restarted by Android");
    if (action.equals(SHOW)) {
      if (agent.task() == Agent.Task.NONE) finish();
      return keepRunning ? START_STICKY : START_NOT_STICKY;
    }
    if (action.equals(STOP)) {
      if (agent.task() == Agent.Task.NONE) finish();
      agent.stop();
      return START_NOT_STICKY;
    }
    wakeLock.acquire();
    agent.begin(switch (action) {
      case INSTALL -> Agent.Task.INSTALL;
      case SIGN_IN -> Agent.Task.SIGN_IN;
      default -> Agent.Task.RUN;
    }, this::finish);
    return START_STICKY;
  }

  @Override
  public void onDestroy() {
    wakeLock.release();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  private static SharedPreferences preferences(Context context) {
    return context.getSharedPreferences("agent", MODE_PRIVATE);
  }

  private void finish() {
    if (Agent.get(this).task() != Agent.Task.NONE) return;
    wakeLock.release();
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
  }

  private Notification notification() {
    PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent stop = PendingIntent.getForegroundService(this, 1, new Intent(this, AgentService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent show = PendingIntent.getForegroundService(this, 3, new Intent(this, AgentService.class).setAction(SHOW), PendingIntent.FLAG_IMMUTABLE);
    return new Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.icon_notification)
        .setContentTitle("Phone Agent is running")
        .setContentText("Tap to open")
        .setContentIntent(open)
        .setOngoing(true)
        .setDeleteIntent(show)
        .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
        .build();
  }
}
