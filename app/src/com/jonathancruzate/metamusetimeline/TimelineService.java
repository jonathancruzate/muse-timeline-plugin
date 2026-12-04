package com.jonathancruzate.metamusetimeline;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;

/**
 * TimelineService — the plugin's foreground service: the host's
 * command endpoint (signature-guarded) and the auto-export
 * watcher. On USER_PRESENT (an unlock), if auto-export is enabled
 * and due, it runs one export+upload in the background: unlock is
 * the only reliable window, because the export driver needs an
 * unlocked, interactive screen. It never runs while the phone is
 * locked and never retries a failed auto run more than once per
 * unlock.
 */
public class TimelineService extends Service {

    private static final String CHANNEL = "timeline";
    private static final int NOTIF_ID = 41;

    private BroadcastReceiver unlockReceiver;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                    "Muse Timeline", NotificationManager.IMPORTANCE_LOW));
        }
        android.app.PendingIntent openSettings = android.app.PendingIntent.getActivity(
                this, 0,
                new android.content.Intent(
                        "com.jonathancruzate.metamusetimeline.action.OPEN_SETTINGS")
                        .setClass(this, MainActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
                        | android.app.PendingIntent.FLAG_IMMUTABLE);
        startForeground(NOTIF_ID, new Notification.Builder(this, CHANNEL)
                .setContentTitle("Muse Timeline")
                .setContentText("Timeline export plugin ready")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentIntent(openSettings)
                .build());
        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!ExportEngine.autoDue(context)) return;
                TimelineLog.log(context, "AUTO", "unlock and due: starting sync");
                new Thread(() -> {
                    try {
                        Thread.sleep(5_000);
                    } catch (InterruptedException ignored) {}
                    ExportEngine.Result r = ExportEngine.execute(
                            context, "timeline_sync", null);
                    TimelineStore.recordStatus(context, r.ok
                            ? "auto_sync_ok" : "auto_sync_failed: " + r.error);
                }, "timeline-auto").start();
            }
        };
        registerReceiver(unlockReceiver,
                new IntentFilter(Intent.ACTION_USER_PRESENT));
        TimelineLog.log(this, "SVC", "service created");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra("op")) {
            final String op = intent.getStringExtra("op");
            final String arg = intent.getStringExtra("arg");
            new Thread(() -> {
                ExportEngine.Result r = ExportEngine.execute(
                        getApplicationContext(), op, arg);
                TimelineLog.log(getApplicationContext(), "SVC",
                        "op=" + op + " ok=" + r.ok
                                + (r.error != null ? " error=" + r.error : ""));
            }, "timeline-cmd").start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (unlockReceiver != null) {
            try {
                unregisterReceiver(unlockReceiver);
            } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
