package com.transiva.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;

public final class CustomerQueuedOrderActivity extends CustomerAdaptiveActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;
    private TextView title, position, driver, message, connection;
    private Button chat, destination, retry;
    private View rankRow, driverRow, divider;
    private boolean dark;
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
        dark=CustomerAppSettings.isDarkMode(this);
        int background=dark ? 0xff0b1726 : 0xfff2f7fd;
        int cardColor=dark ? 0xff132436 : 0xffffffff;
        int border=dark ? 0xff38516b : 0xffd6e3f2;
        int ink=dark ? 0xfff1f6ff : 0xff102c4e;
        int secondary=dark ? 0xffb2c6df : 0xff465e79;
        int gold=dark ? 0xffffcd73 : 0xff80521a;
        CustomerWindowPolicy.status(getWindow(),background);
        CustomerWindowPolicy.navigation(getWindow(),background);

        LinearLayout root=column();
        root.setBackgroundColor(background);
        LinearLayout header=row();
        header.setBackgroundColor(cardColor);
        Button backIcon=action("‹",false,ink,border);
        backIcon.setTextSize(28);
        backIcon.setContentDescription("Kembali ke Aktivitas");
        backIcon.setOnClickListener(v -> openHistory());
        header.addView(backIcon,new LinearLayout.LayoutParams(dp(48),dp(52)));
        header.addView(label("Antrean pesanan",18,ink,true),new LinearLayout.LayoutParams(0,-2,1));
        root.addView(header,new LinearLayout.LayoutParams(-1,-2));

        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=column();
        panel.setPadding(dp(16),dp(16),dp(16),dp(20));
        LinearLayout card=column();
        card.setPadding(dp(14),dp(14),dp(14),dp(14));
        card.setBackground(surface(cardColor,border,15));
        panel.addView(card,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout status=row();
        status.addView(icon(R.drawable.ic_customer_queue,0xffffffff,0xff1367c8),new LinearLayout.LayoutParams(dp(42),dp(42)));
        title=label("Memeriksa pesanan…",17,ink,true);
        LinearLayout.LayoutParams titleSize=new LinearLayout.LayoutParams(0,-2,1);
        titleSize.setMarginStart(dp(10));
        status.addView(title,titleSize);
        card.addView(status);

        LinearLayout rank=row();
        rank.setPadding(dp(10),dp(5),dp(7),dp(5));
        rank.setBackground(surface(dark?0xff142b42:0xffeff5ff,border,10));
        rank.addView(label("Urutan tunggu",14,gold,true),new LinearLayout.LayoutParams(0,-2,1));
        position=label("",17,gold,true);
        position.setMinWidth(dp(38));
        position.setPadding(dp(6),dp(4),dp(6),dp(4));
        position.setGravity(Gravity.CENTER);
        position.setBackground(surface(dark?0xff0b1726:0xfff9edda,0,7));
        rank.addView(position);
        rankRow=rank;
        add(card,rank,10);
        renderPosition(getIntent().getIntExtra("queue_wait_position",0));

        divider=new View(this);
        divider.setBackgroundColor(border);
        LinearLayout.LayoutParams dividerSize=new LinearLayout.LayoutParams(-1,dp(1));
        dividerSize.topMargin=dp(11);
        card.addView(divider,dividerSize);

        LinearLayout identity=row();
        identity.addView(icon(R.drawable.ic_customer_queue_driver,secondary,0),
                new LinearLayout.LayoutParams(dp(38),dp(38)));
        LinearLayout driverLabels=column();
        driverLabels.setPadding(dp(8),0,0,0);
        driverLabels.addView(label("Driver",12,secondary,false));
        driver=label("",15,ink,true);
        driverLabels.addView(driver);
        identity.addView(driverLabels,new LinearLayout.LayoutParams(0,-2,1));
        driverRow=identity;
        add(card,identity,9);

        String driverName=getIntent().getStringExtra("queue_driver_name");
        if (driverName!=null && !driverName.isEmpty()) title.setText("Pesanan masuk antrean");
        renderDriver(driverName);
        message=label("",13,secondary,false);
        add(card,message,8);
        connection=label("",13,gold,false);
        connection.setVisibility(View.GONE);
        add(panel,connection,8);

        chat=action("Chat dengan driver",true,ink,border);
        android.graphics.drawable.Drawable chatIcon=getDrawable(R.drawable.ic_nav2_chat).mutate();
        chatIcon.setTint(0xffffffff);
        chatIcon.setBounds(0,0,dp(19),dp(19));
        chat.setCompoundDrawablesRelative(chatIcon,null,null,null);
        chat.setCompoundDrawablePadding(dp(8));
        chat.setVisibility(View.GONE);
        chat.setOnClickListener(v -> openChat());
        add(panel,chat,12);
        destination=action("",true,ink,border);
        destination.setVisibility(View.GONE);
        add(panel,destination,12);
        retry=action("Coba lagi",false,ink,border);
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(v -> refresh());
        add(panel,retry,8);
        Button back=action("Kembali ke Aktivitas",false,ink,border);
        back.setOnClickListener(v -> openHistory());
        add(panel,back,8);
        scroll.addView(panel);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
    }

    private void openHistory() {
        startActivity(new Intent(this,CustomerHistoryActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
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
        renderDriver(name);
        renderPosition(queued ? CustomerOrderQueue.waitPosition(latest) : 0);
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
        position.setText(rank>0 ? String.valueOf(rank) : "");
        rankRow.setVisibility(rank>0 ? View.VISIBLE : View.GONE);
    }

    private void renderDriver(String name) {
        boolean show=name!=null && !name.trim().isEmpty();
        driver.setText(show ? name : "");
        driverRow.setVisibility(show ? View.VISIBLE : View.GONE);
        divider.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private Button action(String value,boolean primary,int ink,int border) {
        Button button=new Button(this);
        button.setAllCaps(false);
        button.setText(value);
        button.setTextSize(14);
        button.setTypeface(null,Typeface.BOLD);
        button.setTextColor(primary ? 0xffffffff : ink);
        button.setMinHeight(dp(48));
        button.setPadding(dp(14),dp(5),dp(14),dp(5));
        int fill=primary ? 0xff0963c5 : dark ? 0xff122337 : 0xffffffff;
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3380b8ff),
                surface(fill,primary ? 0 : border,10),null));
        return button;
    }

    private ImageView icon(int resource,int color,int fill) {
        ImageView icon=new ImageView(this);
        icon.setImageResource(resource);
        icon.setColorFilter(color);
        icon.setPadding(dp(8),dp(8),dp(8),dp(8));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (fill!=0) icon.setBackground(surface(fill,0,10));
        return icon;
    }

    private GradientDrawable surface(int fill,int border,int radius) {
        GradientDrawable drawable=new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        if (border!=0) drawable.setStroke(dp(1),border);
        return drawable;
    }

    private TextView label(String text,int size,int color,boolean bold) {
        TextView view=new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null,Typeface.BOLD);
        return view;
    }

    private LinearLayout column() {
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout=new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void add(LinearLayout parent,View child,int gap) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(gap);
        parent.addView(child,params);
    }

    private int dp(int size) { return Math.round(size*getResources().getDisplayMetrics().density); }
}
