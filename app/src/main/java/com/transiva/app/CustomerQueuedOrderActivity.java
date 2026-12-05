package com.transiva.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;

public final class CustomerQueuedOrderActivity extends CustomerAdaptiveActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;
    private TextView title, position, driver, message, connection;
    private Button chat, destination, retry;
    private JSONObject queue;
    private CustomerFeatureRuntimeController runtime;
    private String orderId, source;
    private boolean running, busy;

    static void show(android.app.Activity sourceActivity, String orderId, String source) {
        sourceActivity.startActivity(intent(sourceActivity,orderId,source,0,""));
    }

    static Intent intent(android.content.Context context, String orderId, String source, int waitPosition,
                         String driver) {
        return new Intent(context, CustomerQueuedOrderActivity.class)
                .putExtra("order_id",orderId).putExtra("source",source)
                .putExtra("queue_wait_position",waitPosition).putExtra("queue_driver_name",driver);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        orderId = getIntent().getStringExtra("order_id");
        source = getIntent().getStringExtra("source");
        if (orderId == null || orderId.isEmpty()) { finish(); return; }
        runtime = new CustomerFeatureRuntimeController(CustomerRealtimeCoordinator.Role.SEARCH);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(24), dp(24), dp(24), dp(24));
        panel.setBackgroundColor(0xff0d1a2a);
        title=label("Memeriksa pesanan…",24,0xfff0f7ff);
        panel.addView(title);
        driver = label("", 16, 0xfff0f7ff);
        String driverName = getIntent().getStringExtra("queue_driver_name");
        if (driverName != null && !driverName.isEmpty()) {
            title.setText("Pesanan masuk antrean");
            driver.setText("Driver: " + driverName);
        }
        panel.addView(driver);
        position = label("", 26, 0xffffd989);
        panel.addView(position);
        renderPosition(getIntent().getIntExtra("queue_wait_position",0));
        message=label("",15,0xffbcd0e7);
        panel.addView(message);
        connection=label("",14,0xffffd989);
        connection.setVisibility(View.GONE);
        panel.addView(connection);
        chat = new Button(this);
        chat.setText("Chat dengan driver");
        chat.setAllCaps(false);
        chat.setVisibility(android.view.View.GONE);
        chat.setOnClickListener(v -> openChat());
        panel.addView(chat);
        destination=new Button(this);
        destination.setAllCaps(false);
        destination.setVisibility(View.GONE);
        panel.addView(destination);
        retry=new Button(this);
        retry.setText("Coba lagi");
        retry.setAllCaps(false);
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(v -> refresh());
        panel.addView(retry);
        Button back = new Button(this);
        back.setText("Kembali ke Aktivitas");
        back.setAllCaps(false);
        back.setOnClickListener(v -> {
            if (isTaskRoot()) startActivity(new Intent(this,CustomerHistoryActivity.class));
            finish();
        });
        panel.addView(back);
        scroll.addView(panel);
        setContentView(scroll);
    }

    @Override protected void onStart() {
        super.onStart();
        running = true;
        if (runtime != null) { runtime.onResume(); refresh(); }
    }

    @Override protected void onStop() {
        running = false;
        main.removeCallbacks(poll);
        if (runtime != null) runtime.onPause();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (runtime != null) runtime.destroy();
        super.onDestroy();
    }

    private void refresh() {
        if (!running || busy) return;
        main.removeCallbacks(poll);
        busy=true;
        retry.setEnabled(false);
        runtime.execute(() -> {
            JSONObject data=null;
            try {
                JSONObject reply=TransivaHttpRepository.postJson(this,"https://transiva.my.id/server/customer_floating_status.php",
                        new JSONObject().put("order_id",orderId).put("source",source),10000);
                if(reply.optBoolean("success")) data=reply;
            } catch(Exception ignored) { }
            JSONObject latest=data;
            runtime.post(main,() -> completeRefresh(latest));
        },() -> main.post(() -> completeRefresh(null)));
    }

    private void completeRefresh(JSONObject latest) {
        busy=false;
        if (!running) return;
        retry.setEnabled(true);
        boolean failed=latest==null;
        retry.setVisibility(failed ? View.VISIBLE : View.GONE);
        connection.setVisibility(failed ? View.VISIBLE : View.GONE);
        if (failed) {
            connection.setText("Status terbaru belum dapat dimuat. Periksa koneksi.");
            chat.setEnabled(false);
            destination.setEnabled(false);
        } else {
            renderStatus(latest);
            if (CustomerOrderState.isEnded(latest.optString("status"))) return;
        }
        main.postDelayed(poll,4000);
    }

    private void renderStatus(JSONObject latest) {
        String status=latest.optString("status");
        boolean queued="floating_queued".equals(OrderStatusPresentation.displayStatus(latest));
        boolean ended=CustomerOrderState.isEnded(status);
        boolean active=!ended && (latest.optBoolean("assigned") || CustomerOrderState.hasDriver(status));
        queue=queued ? latest : null;
        String name=queued ? latest.optString("queue_driver_name").trim() : "";
        driver.setText(name.isEmpty() ? "" : "Driver: " + name);
        renderPosition(queued ? latest.optInt("queue_wait_position") : 0);
        chat.setEnabled(true);
        chat.setVisibility(queued && !latest.optString("queue_room_id").isEmpty() ? View.VISIBLE : View.GONE);
        destination.setEnabled(true);
        destination.setVisibility(!queued && !ended ? View.VISIBLE : View.GONE);
        if (queued) {
            title.setText("Pesanan masuk antrean");
            int count=latest.optInt("active_orders_ahead");
            message.setText(count>0 ? "Driver sedang menangani " + count + " pesanan."
                    : "Pesanan akan dimulai saat giliranmu tiba.");
        } else if (ended) {
            title.setText(OrderStatusPresentation.label(status,""));
            message.setText("Kamu bisa melihat status akhir di Aktivitas.");
        } else {
            title.setText(active ? "Pesanan mulai diproses" : "Mencari driver kembali");
            message.setText(active ? "Driver sudah mulai menangani pesananmu."
                    : "Transiva melanjutkan pencarian driver untuk pesananmu.");
            destination.setText(active ? "Buka perjalanan" : "Pantau pencarian");
            destination.setOnClickListener(v -> openCurrent(active));
        }
    }

    private void openCurrent(boolean active) {
        Class<?> screen=active || "pickup_orders".equals(source)
                ? CustomerTripActivity.class : SearchDriverActivity.class;
        startActivity(new Intent(this,screen).putExtra("order_id",orderId).putExtra("order_source",source));
        finish();
    }

    private void openChat() {
        if (queue == null || queue.optString("queue_room_id").isEmpty()) return;
        startActivity(new Intent(this, CustomerChatRoomActivity.class)
                .putExtra("order_id", orderId).putExtra("order_source", source)
                .putExtra("order_db_id", queue.optString("id")).putExtra("room_id", queue.optString("queue_room_id"))
                .putExtra("participant_name", queue.optString("queue_driver_name"))
                .putExtra("order_status", "floating_queued"));
    }

    private void renderPosition(int rank) {
        position.setText(rank>0 ? "Urutan tunggu " + rank : "");
        position.setVisibility(rank>0 ? View.VISIBLE : View.GONE);
    }

    private TextView label(String text,int size,int color) {
        TextView view=new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        view.setPadding(0,dp(7),0,dp(7));
        return view;
    }

    private int dp(int size) { return Math.round(size*getResources().getDisplayMetrics().density); }
}
