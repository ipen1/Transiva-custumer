package com.transiva.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;

public final class CustomerQueuedOrderActivity extends CustomerAdaptiveActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;
    private TextView position, driver;
    private Button chat;
    private JSONObject queue;
    private CustomerFeatureRuntimeController runtime;
    private String orderId, source;
    private boolean running, busy;

    static void show(android.app.Activity sourceActivity, String orderId, String source, int rank) {
        sourceActivity.startActivity(intent(sourceActivity, orderId, source, rank, "", false));
    }

    static Intent intent(android.content.Context context, String orderId, String source, int rank,
                         String driver, boolean openTrip) {
        return new Intent(context, CustomerQueuedOrderActivity.class)
                .putExtra("order_id", orderId).putExtra("source", source).putExtra("queue_position", rank)
                .putExtra("queue_driver_name", driver).putExtra("open_trip_after_queue", openTrip);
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
        panel.addView(label("Pesanan masuk antrean", 24, 0xfff0f7ff));
        driver = label("", 16, 0xfff0f7ff);
        String driverName = getIntent().getStringExtra("queue_driver_name");
        if (driverName != null && !driverName.isEmpty()) driver.setText("Driver: " + driverName);
        panel.addView(driver);
        position = label("", 26, 0xffffd989);
        panel.addView(position);
        renderPosition(getIntent().getIntExtra("queue_position", 0));
        panel.addView(label("Pesanan akan dimulai saat giliranmu tiba.", 15, 0xffbcd0e7));
        chat = new Button(this);
        chat.setText("Chat dengan driver");
        chat.setAllCaps(false);
        chat.setVisibility(android.view.View.GONE);
        chat.setOnClickListener(v -> openChat());
        panel.addView(chat);
        Button back = new Button(this);
        back.setText("Kembali ke pesanan");
        back.setAllCaps(false);
        back.setOnClickListener(v -> finish());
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
        busy=true;
        runtime.execute(() -> {
            JSONObject data=null;
            try {
                JSONObject reply=TransivaHttpRepository.postJson(this,"https://transiva.my.id/server/customer_floating_status.php",
                        new JSONObject().put("order_id",orderId).put("source",source),10000);
                if(reply.optBoolean("success")) data=reply;
            } catch(Exception ignored) { }
            JSONObject latest=data;
            runtime.post(main, () -> {
                busy=false;
                if (!running) return;
                if (latest != null) {
                    int rank = latest.optInt("queue_position");
                    if (rank == 0 && !latest.optBoolean("queued")) {
                        if (latest.optBoolean("assigned") && !CustomerOrderState.isEnded(latest.optString("status"))
                                && getIntent().getBooleanExtra("open_trip_after_queue", false)) {
                            startActivity(new Intent(this, CustomerTripActivity.class).putExtra("order_id", orderId)
                                    .putExtra("order_source", source));
                        }
                        finish();
                        return;
                    }
                    queue = latest;
                    renderPosition(rank);
                    String name = latest.optString("queue_driver_name");
                    if (!name.isEmpty()) driver.setText("Driver: " + name);
                    chat.setVisibility(latest.optString("queue_room_id").isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
                }
                main.postDelayed(poll, 4000);
            });
        }, () -> main.post(() -> { busy=false; if(running) main.postDelayed(poll, 4000); }));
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
        position.setText(rank > 0 ? "Antrean ke-" + rank : "Memeriksa antrean…");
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
