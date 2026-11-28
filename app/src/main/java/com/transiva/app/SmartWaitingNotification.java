package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;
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

    static void configure(NotificationCompat.Builder builder, Map<String, String> data) {
        boolean running = "waiting_started".equals(data.get("event"));
        long start = number(data, "waiting_started_at") * 1000;
        if (running && start > 0) {
            builder.setWhen(Math.min(start, System.currentTimeMillis()))
                    .setShowWhen(true).setUsesChronometer(true)
                    .setOnlyAlertOnce(true).setTimeoutAfter(0);
            return;
        }
        long end = number(data, "waiting_ended_at") * 1000;
        if (start > 0 && end >= start) {
            builder.setSubText("Durasi " + String.format(java.util.Locale.ROOT, "%02d:%02d",
                    (end - start) / 60000, (end - start) / 1000 % 60));
        }
        builder.setOnlyAlertOnce(true).setTimeoutAfter(30000);
    }

    private static long number(Map<String, String> data, String key) {
        try { return Math.max(0, Long.parseLong(data.get(key))); }
        catch (NumberFormatException ignored) { return 0; }
    }
}
