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
    private TextView position;
    private CustomerFeatureRuntimeController runtime;
    private String orderId, source;
    private boolean running, busy;

    static void show(android.app.Activity sourceActivity, String orderId, String source, int rank) {
        sourceActivity.startActivity(new Intent(sourceActivity, CustomerQueuedOrderActivity.class)
                .putExtra("order_id", orderId).putExtra("source", source).putExtra("queue_position", rank));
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
        panel.addView(label("Driver menerima pesananmu", 24, 0xfff0f7ff));
        position = label("", 26, 0xffffd989);
        panel.addView(position);
        renderPosition(getIntent().getIntExtra("queue_position", 0));
        panel.addView(label("Pesanan akan dimulai saat giliranmu tiba.", 15, 0xffbcd0e7));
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
            int rank=-1;
            try {
                JSONObject reply=TransivaHttpRepository.postJson(this,"https://transiva.my.id/server/customer_floating_status.php",
                        new JSONObject().put("order_id",orderId).put("source",source),10000);
                if(reply.optBoolean("success")) rank=reply.optInt("queue_position");
            } catch(Exception ignored) { }
            int next=rank;
            runtime.post(main, () -> {
                busy=false;
                if (!running) return;
                if (next==0) { finish(); return; }
                if (next>0) renderPosition(next);
                main.postDelayed(poll, 4000);
            });
        }, () -> main.post(() -> { busy=false; if(running) main.postDelayed(poll, 4000); }));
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
