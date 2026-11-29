package com.transiva.app;

import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.widget.RemoteViews;
import java.util.Locale;
import androidx.core.app.NotificationCompat;
import java.util.Map;

final class SmartWaitingNotification {
    private SmartWaitingNotification() {}

    static boolean isUpdate(Map<String, String> data) {
        if (data == null) return false;
        String event = data.get("event");
        return "waiting_started".equals(event) || "waiting_paused".equals(event)
                || "waiting_ended".equals(event);
    }

    static int id(String orderId, String source) {
        return ("smart_waiting|" + source + "|" + orderId).hashCode() & Integer.MAX_VALUE;
    }

    static synchronized boolean accept(Context context, String orderId, Map<String, String> data) {
        long eventTime = number(data, "waiting_revision");
        if (eventTime <= 0) {
            eventTime = Math.max(number(data, "waiting_started_at"), number(data, "waiting_ended_at")) * 1000000L;
        }
        if (eventTime <= 0) return true;
        SharedPreferences prefs = context.getSharedPreferences("waiting_notifications_v2", Context.MODE_PRIVATE);
        String key = String.valueOf(id(orderId, data.get("source")));
        int rank = "waiting_started".equals(data.get("event")) ? 0 : 1;
        long update = eventTime * 2 + rank;
        if (update <= prefs.getLong(key, 0)) return false;
        prefs.edit().putLong(key, update).apply();
        return true;
    }

    private static final String DEADLINE = "transiva.waiting.free_deadline";
    private static final String PLACE = "transiva.waiting.place";
    private static final String RATE = "transiva.waiting.rate";

    static long configure(Context context, NotificationCompat.Builder builder, Map<String, String> data) {
        boolean running = "waiting_started".equals(data.get("event"));
        long start = number(data, "waiting_started_at");
        long allowance = number(data, "waiting_free_seconds");
        long freeUntil = number(data, "waiting_free_until");
        if (freeUntil == 0 && start > 0) freeUntil = start + allowance;
        long end = number(data, "waiting_ended_at");
        long rate = number(data, "waiting_rate");
        String place = data.get("waiting_label");
        if (place == null || place.trim().isEmpty()) place = "Perjalanan Transiva";

        long now = SystemClock.elapsedRealtime();
        long serverSample = number(data, "waiting_delivery_epoch");
        if (serverSample <= 0) serverSample = number(data, "waiting_server_epoch");
        long reference = WaitingClock.referenceMillis(System.currentTimeMillis(), serverSample);
        long deadline = freeUntil > 0 ? now + freeUntil * 1000L - reference : now;
        boolean free = running && deadline > now;
        String phase = running ? (free ? "Sisa waktu gratis" : "Waktu berbayar")
                : "waiting_paused".equals(data.get("event")) ? "Waktu tunggu dijeda" : "Waktu tunggu berakhir";
        long frozenSeconds = running ? Math.max(0, (deadline - now + 999) / 1000) : Math.max(0, end - start);

        builder.setShowWhen(false).setUsesChronometer(false).setLargeIcon((android.graphics.Bitmap) null)
                .setOnlyAlertOnce(true).setTimeoutAfter(running ? 0 : 30000)
                .setStyle(new NotificationCompat.DecoratedCustomViewStyle());
        RemoteViews views = clock(context, phase, place, rate, deadline, running, free, frozenSeconds);
        builder.setCustomContentView(views).setCustomBigContentView(views).setCustomHeadsUpContentView(views);
        if (!free || Build.VERSION.SDK_INT < 24) return 0;

        Bundle extras = new Bundle();
        extras.putLong(DEADLINE, deadline);
        extras.putString(PLACE, place);
        extras.putLong(RATE, rate);
        builder.addExtras(extras);
        return deadline;
    }

    private static RemoteViews clock(Context context, String phase, String place, long rate,
                                     long deadline, boolean running, boolean free, long frozenSeconds) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.notification_smart_waiting);
        views.setTextViewText(R.id.waiting_notification_phase, phase);
        String caption = rate > 0 ? place + " · Rp" + java.text.NumberFormat.getIntegerInstance(
                new Locale("id", "ID")).format(rate) + "/mnt" : place;
        views.setTextViewText(R.id.waiting_notification_place, caption);
        if (running && (!free || Build.VERSION.SDK_INT >= 24)) {
            if (Build.VERSION.SDK_INT >= 24) {
                views.setChronometerCountDown(R.id.waiting_notification_clock, free);
            }
            views.setChronometer(R.id.waiting_notification_clock, deadline, null, true);
        } else {
            views.setTextViewText(R.id.waiting_notification_clock,
                    String.format(Locale.ROOT, "%02d:%02d", frozenSeconds / 60, frozenSeconds % 60));
        }
        return views;
    }

    @SuppressLint("MissingPermission") // Caller checks POST_NOTIFICATIONS before entering.
    static synchronized void post(Context context, int notificationId, Notification notification, long deadline) {
        androidx.core.app.NotificationManagerCompat.from(context).notify(notificationId, notification);
        scheduleTransition(context, notificationId, deadline);
    }

    private static void scheduleTransition(Context context, int notificationId, long deadline) {
        if (Build.VERSION.SDK_INT < 24) return;
        Context app = context.getApplicationContext();
        AlarmManager alarm = app.getSystemService(AlarmManager.class);
        Intent intent = new Intent(app, SmartWaitingPhaseReceiver.class)
                .putExtra("notification_id", notificationId).putExtra("free_deadline", deadline);
        PendingIntent pending = PendingIntent.getBroadcast(app, notificationId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (alarm != null) {
            try {
                alarm.cancel(pending);
                if (deadline > 0) {
                    if (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
                        alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending);
                    } else {
                        alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending);
                    }
                }
            } catch (RuntimeException ignored) {
                // The in-process transition still runs if scheduling is unavailable.
            }
        }
        if (deadline > 0) {
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> promoteToPaid(app, notificationId, deadline),
                    Math.max(0, deadline - SystemClock.elapsedRealtime()));
        }
    }

    static synchronized void promoteToPaid(Context context, int notificationId, long deadline) {
        if (Build.VERSION.SDK_INT < 24 || notificationId < 0 || deadline <= 0
                || SystemClock.elapsedRealtime() < deadline) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        try {
            for (StatusBarNotification active : manager.getActiveNotifications()) {
                Notification current = active.getNotification();
                if (active.getId() != notificationId || current.extras.getLong(DEADLINE) != deadline) continue;
                RemoteViews views = clock(context, "Waktu berbayar", current.extras.getString(PLACE, "Perjalanan Transiva"),
                        current.extras.getLong(RATE), deadline, true, false, 0);
                Notification.Builder next = Notification.Builder.recoverBuilder(context, current);
                next.getExtras().remove(DEADLINE);
                next.setStyle(new Notification.DecoratedCustomViewStyle())
                        .setCustomContentView(views).setCustomBigContentView(views).setCustomHeadsUpContentView(views)
                        .setOnlyAlertOnce(true);
                manager.notify(notificationId, next.build());
                return;
            }
        } catch (RuntimeException ignored) {
            // Android can revoke notification permission while this alarm is pending.
        }
    }

    private static long number(Map<String, String> data, String key) {
        try { return Math.max(0, Long.parseLong(data.get(key))); }
        catch (NumberFormatException ignored) { return 0; }
    }
}
