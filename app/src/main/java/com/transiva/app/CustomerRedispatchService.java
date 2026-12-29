package com.transiva.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;

/**
 * Menjaga heartbeat redispatch selama order masih mencari driver, termasuk
 * ketika Activity masuk background atau aplikasi disapu dari recent apps.
 * Android tetap menampilkan notifikasi foreground sesuai kebijakan sistem.
 */
public final class CustomerRedispatchService extends Service {
    public static final String ACTION_START = "com.transiva.customer.REDISPATCH_START";
    public static final String ACTION_STOP = "com.transiva.customer.REDISPATCH_STOP";
    private static final String CHANNEL_ID = "transiva_search_driver";
    private static final int NOTIFICATION_ID = 83015;
    private static final long POLL_MS = 5000L;
    private static final String STATUS_URL = "https://transiva.my.id/server/check_order_status.php";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinkedHashSet<String> orders = new LinkedHashSet<>();
    private CustomerSessionGuard owner;
    private boolean requestRunning;
    private String focused = "";

    private final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            if (orders.isEmpty() || owner == null || !owner.matches(CustomerRedispatchService.this)) {
                stopSelfSafely();
                return;
            }
            if(SmartTrafficV103.remaining("check_order_status.php")==0)pollOnce();
            main.postDelayed(this, SmartTrafficV103.interval("check_order_status.php",POLL_MS));
        }
    };

    public static void start(android.content.Context context, String orderId) {
        if (context == null || orderId == null || orderId.trim().isEmpty()) return;
        Intent i = new Intent(context, CustomerRedispatchService.class);
        i.setAction(ACTION_START);
        i.putExtra("order_id", orderId.trim());
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i);
            else context.startService(i);
        } catch (IllegalStateException unavailable) {
            // Server dispatch continues when Android disallows a background service start.
        }
    }

    public static void stop(android.content.Context context, String orderId) {
        if (context == null || orderId == null || orderId.trim().isEmpty()) return;
        Intent intent = new Intent(context, CustomerRedispatchService.class)
                .setAction(ACTION_STOP).putExtra("order_id", orderId.trim());
        try { context.startService(intent); } catch (IllegalStateException unavailable) {
            // The next status check removes the completed order.
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        CustomerSessionGuard current = CustomerSessionGuard.capture(this);
        if (current.account.isEmpty() || !current.matches(this)) {
            stopSelfSafely();
            return START_NOT_STICKY;
        }
        if (owner == null || !current.account.equals(owner.account)) {
            orders.clear();
            orders.addAll(getSharedPreferences("transiva", MODE_PRIVATE)
                    .getStringSet("redispatch_orders_"+current.account, java.util.Collections.emptySet()));
            focused = "";
        }
        owner = current;
        String incoming = intent == null ? "" : safe(intent.getStringExtra("order_id"));
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            finishOrder(incoming);
            return orders.isEmpty() ? START_NOT_STICKY : START_STICKY;
        }
        if (!incoming.isEmpty()) {
            orders.add(incoming);
            focused = incoming;
        }
        if (orders.isEmpty()) {
            // A notification start still has to enter foreground on Android.
            if (intent != null && ACTION_START.equals(intent.getAction())) startForeground(NOTIFICATION_ID, buildNotification());
            stopSelfSafely();
            return START_NOT_STICKY;
        }
        persist();
        refreshNotification();
        main.removeCallbacks(heartbeat);
        main.post(heartbeat);
        return START_STICKY;
    }

    private void pollOnce() {
        if (requestRunning || orders.isEmpty()) return;
        requestRunning = true;
        String currentOrder = orders.iterator().next();
        orders.remove(currentOrder);
        orders.add(currentOrder);
        CustomerSessionGuard pollingOwner = owner;
        TransivaNetworkExecutor.execute(() -> {
            HttpURLConnection conn = null;
            SmartTrafficV103.Lease lease=null;
            try {
                if(!pollingOwner.matches(this))return;
                lease=SmartTrafficV103.claim("order-status",pollingOwner.account,currentOrder,4500L);
                if(lease==null)return;
                conn = CustomerApiClient.open(this, STATUS_URL);
                pollingOwner.authorize(this, conn);
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(6000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                JSONObject payload = new JSONObject();
                payload.put("order_id", currentOrder);
                try (OutputStream os = conn.getOutputStream();
                     BufferedWriter w = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8))) {
                    w.write(payload.toString());
                    w.flush();
                }
                int httpCode = conn.getResponseCode();
                InputStream stream = httpCode < 400 ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder body = new StringBuilder();
                if (stream != null) try (BufferedReader r = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line; while ((line = r.readLine()) != null) body.append(line);
                }
                if (body.length() == 0) return;
                JSONObject root = new JSONObject(body.toString());
                if(!pollingOwner.matches(this))return;
                if(root.optBoolean("success",false))lease.success();
                SmartTrafficV103.observe(conn,httpCode,root.optInt("retry_after",0),root.optString("code",""),STATUS_URL);
                if (!root.optBoolean("success", false)) {
                    String msg = root.optString("message", "").toLowerCase(Locale.US);
                    if (msg.contains("tidak ditemukan") || msg.contains("selesai") || msg.contains("dibatalkan")) {
                        main.post(() -> { if (pollingOwner.matches(this)) finishOrder(currentOrder); });
                    }
                    return;
                }
                JSONObject order = root.optJSONObject("order");
                String status = order == null ? root.optString("status", "") : order.optString("status", root.optString("status", ""));
                status = status.trim().toLowerCase(Locale.US);
                if (isTerminalOrAccepted(status)) {
                    main.post(() -> { if (pollingOwner.matches(this)) finishOrder(currentOrder); });
                }
            } catch (Exception ignored) {
                // Jaringan putus tidak menghentikan service; heartbeat berikutnya mencoba lagi.
            } finally {
                if (conn != null) conn.disconnect();
                if(lease!=null)lease.close();
                main.post(() -> requestRunning = false);
            }
        }, () -> main.post(() -> requestRunning = false));
    }

    private boolean isTerminalOrAccepted(String s) {
        return s.equals("driver_accepted") || s.equals("accepted") || s.equals("taken")
                || s.equals("arrived_pickup") || s.equals("picked_up") || s.equals("on_trip")
                || s.equals("in_progress") || s.equals("ongoing") || s.equals("started")
                || s.equals("finished") || s.equals("completed")
                || s.equals("cancelled") || s.equals("canceled") || s.equals("expired")
                || s.equals("merchant_rejected") || s.equals("rejected") || s.equals("no_driver");
    }

    private void finishOrder(String orderId) {
        orders.remove(orderId);
        if (focused.equals(orderId)) focused = "";
        persist();
        if (orders.isEmpty()) stopSelfSafely();
        else refreshNotification();
    }

    private void persist() {
        if (owner == null) return;
        SharedPreferences prefs = getSharedPreferences("transiva", MODE_PRIVATE);
        prefs.edit().putStringSet("redispatch_orders_"+owner.account, new LinkedHashSet<>(orders)).apply();
    }

    private void refreshNotification() {
        startForeground(NOTIFICATION_ID, buildNotification());
    }

    private Notification buildNotification() {
        String target = focused.isEmpty() && !orders.isEmpty() ? orders.iterator().next() : focused;
        Intent open = new Intent(this, SearchDriverActivity.class).putExtra("order_id", target);
        PendingIntent pi = PendingIntent.getActivity(this, NOTIFICATION_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = orders.size() > 1 ? "Mencari driver untuk " + orders.size() + " pesanan" : "Mencari driver…";
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return b.setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Transiva sedang mencari driver")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Pencarian Driver", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Membantu pencarian driver lain tetap berjalan saat aplikasi di latar belakang.");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private void stopSelfSafely() {
        main.removeCallbacks(heartbeat);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        stopSelf();
    }

    private static String safe(String v) { return v == null ? "" : v.trim(); }
    @Override public void onTimeout(int startId, int fgsType) {
        // Android 15+ limits dataSync foreground-service time. Stop cleanly
        // instead of allowing the system to raise a RemoteServiceException.
        stopSelfSafely();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() { main.removeCallbacks(heartbeat); super.onDestroy(); }
}
