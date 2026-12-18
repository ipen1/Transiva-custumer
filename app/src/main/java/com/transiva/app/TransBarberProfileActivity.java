package com.transiva.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Button;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.UUID;

public final class TransBarberProfileActivity extends CustomerAdaptiveActivity {
    private final CustomerLifecycleNetworkScope network=new CustomerLifecycleNetworkScope();
    private final Handler main=new Handler(Looper.getMainLooper());
    private LinearLayout panel;
    private int surface, border, ink, muted, accent;
    private int outlet;
    private boolean busy;
    private BarberOrderChat chat;
    private String pendingKey="", pendingRequest="";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        outlet=getIntent().getIntExtra("outlet",0);

        if(state!=null){pendingKey=state.getString("booking_key","");pendingRequest=state.getString("booking_id","");}
        boolean dark = CustomerAppSettings.isDarkMode(this);
        surface = dark ? 0xff211b30 : Color.WHITE;
        border = dark ? 0xff4a3a62 : 0xffe7def5;
        ink = dark ? 0xfff6efff : 0xff291b40;
        muted = dark ? 0xffc9b8de : 0xff665779;
        accent = dark ? 0xffd8b7ff : 0xff6826ab;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(dark ? 0xff171321 : 0xfff7f3fc);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(10), dp(14), dp(26));
        scroll.addView(panel);
        setContentView(scroll);
        if (outlet > 0) load();
        else {
            panel.addView(button("Kembali", this::finish));
            panel.addView(label("Pesanan TransBarber",24,true));
            panel.addView(button("Muat pesanan", this::orders));
            orders();
        }
    }

    static String url(String mode,int id) { return ApiConfig.server("transbarber.php")+"?mode="+mode+"&outlet="+id; }
    static String price(int amount) { return "Rp"+String.format(new Locale("id","ID"),"%,d",amount); }

    private void load() {
        panel.removeAllViews();
        header("TransBarber", this::finish);
        panel.addView(label("Memuat profil…", 14, false));
        read("profile", data -> {
            JSONObject shop = data.optJSONObject("shop");
            if (!data.optBoolean("success") || shop == null) {
                retry(data);
                return;
            }
            panel.removeAllViews();
            header("TransBarber", this::finish);
            showProfile(shop);

            panel.addView(label("Paket perawatan", 19, true));
            JSONArray packages = data.optJSONArray("packages");
            if (packages == null || packages.length() == 0) {
                card().addView(label("Paket belum tersedia.", 14, false));
            } else {
                for (int i = 0; i < packages.length(); i++) {
                    JSONObject item = packages.optJSONObject(i);
                    if (item != null) showPackage(item, data.optInt("fee"));
                }
            }
        });
    }

    private void header(String title, Runnable backAction) {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = action("‹", false, backAction);
        back.setTextSize(25);
        back.setMinWidth(0);
        back.setPadding(0, 0, 0, 0);
        back.setContentDescription("Kembali");
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(dp(44), dp(44));
        backSize.rightMargin = dp(10);
        header.addView(back, backSize);
        header.addView(label(title, 20, true), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = dp(12);
        panel.addView(header, size);
    }

    private void showProfile(JSONObject shop) {
        LinearLayout profile = card();
        LinearLayout identity = new LinearLayout(this);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        ImageView avatar = new ImageView(this);
        avatar.setBackground(fill(0xffe9dcfb, 0, 14));
        avatar.setClipToOutline(true);
        String banner = TransShopImages.url(TransShopImages.field(shop, "banner"));
        RemoteImageLoader.loadCenterCrop(avatar, banner, R.drawable.home_ic_service_barber_premium);
        LinearLayout.LayoutParams avatarSize = new LinearLayout.LayoutParams(dp(68), dp(68));
        avatarSize.rightMargin = dp(12);
        identity.addView(avatar, avatarSize);
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.addView(label(shop.optString("name", "TransBarber"), 21, true));
        String rating = shop.optInt("review_count") > 0
                ? String.format(new Locale("id", "ID"), "★ %.1f · %d ulasan",
                    shop.optDouble("rating"), shop.optInt("review_count"))
                : "Belum ada ulasan";
        TextView ratingView = label(rating, 13, true);
        ratingView.setTextColor(shop.optInt("review_count") > 0
                ? (CustomerAppSettings.isDarkMode(this) ? 0xffffd078 : 0xff895300) : muted);
        details.addView(ratingView);
        identity.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        profile.addView(identity);

        String bio = TransShopImages.field(shop, "bio");
        if (!bio.isEmpty()) profile.addView(label(bio, 14, false));
        profile.addView(action("Pesanan saya", false, this::orders), spaced());
        if (Double.isFinite(shop.optDouble("latitude")) && Double.isFinite(shop.optDouble("longitude"))) {
            profile.addView(action("Naik TransRide ke Barbershop", false, () -> startActivity(
                    new android.content.Intent(this, TransRideActivity.class)
                            .putExtra("smart_favorite", true)
                            .putExtra("smart_destination_lat", shop.optDouble("latitude"))
                            .putExtra("smart_destination_lng", shop.optDouble("longitude"))
                            .putExtra("smart_destination_label", shop.optString("name")))), spaced());
        }
    }

    private void showPackage(JSONObject item, int fee) {
        LinearLayout packageCard = card();
        String title = item.optString("name");
        String photo = TransShopImages.url(TransShopImages.field(item, "image_url"));
        if (!photo.isEmpty()) {
            ImageView image = new ImageView(this);
            image.setBackground(fill(border, 0, 12));
            image.setClipToOutline(true);
            image.setContentDescription("Foto paket " + title);
            packageCard.addView(image, new LinearLayout.LayoutParams(-1, dp(124)));
            RemoteImageLoader.loadCenterCrop(image, photo, R.drawable.home_ic_service_barber_premium);
        }
        packageCard.addView(label(title, 16, true));
        TextView amount = label(price(item.optInt("total")), 19, true);
        amount.setTextColor(accent);
        packageCard.addView(amount);
        packageCard.addView(label("Termasuk biaya layanan " + price(fee), 12, false));
        packageCard.addView(action("Pilih paket", true, () -> choose(item)), spaced());
    }

    private LinearLayout card() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(12), dp(11), dp(12), dp(11));
        view.setBackground(fill(surface, border, 17));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = dp(10);
        panel.addView(view, size);
        return view;
    }

    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(7);
        return size;
    }

    private GradientDrawable fill(int color, int rim, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (rim != 0) drawable.setStroke(dp(1), rim);
        return drawable;
    }

    private void choose(JSONObject item) {
        if(busy)return;
        new TransivaAlertDialogBuilder(this).setTitle(item.optString("name"))
                .setItems(new String[]{"Datang ke Barbershop","Panggil Barber ke Lokasi"},(d,w)->confirm(item,w==1))
                .setNegativeButton("Batal",null).show();
    }

    private void confirm(JSONObject item,boolean home) {
        AlertDialog.Builder dialog=new TransivaAlertDialogBuilder(this)
                .setTitle(home?"Panggil Barber ke Lokasi":"Datang ke Barbershop")
                .setMessage("Total "+price(item.optInt("total"))+" · bayar saat layanan. Tunggu konfirmasi barber.");
        EditText address=new EditText(this);
        if(home){
            address.setHint("Alamat lengkap dan patokan");
            address.setFilters(new InputFilter[]{new InputFilter.LengthFilter(240)});
            address.setText(DeliveryAddressGate.address(this));
        }
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp(18), 0, dp(18), 0);
        if (home) options.addView(address, new LinearLayout.LayoutParams(-1,-2));
        long[] appointment = {0};
        Button schedule = action("Pilih jadwal (opsional)", false, () -> {});
        schedule.setOnClickListener(v -> chooseSchedule(item.optInt("slot"), appointment, schedule));
        options.addView(schedule, new LinearLayout.LayoutParams(-1,-2));
        dialog.setView(options);
        dialog.setNegativeButton("Batal",null).setPositiveButton("Kirim permintaan",(d,w)->{
            String location=home?address.getText().toString().trim():"";
            if(home&&location.isEmpty()){toast("Isi alamat lengkap.");confirm(item,true);return;}
            book(item,home?"home":"studio",location,appointment[0]);
        }).show();
    }

    private void chooseSchedule(int packageSlot, long[] appointment, Button schedule) {
        java.util.Calendar now = java.util.Calendar.getInstance();
        android.app.DatePickerDialog date = new android.app.DatePickerDialog(this, (view, year, month, day) -> {
            String selectedDate = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day);
            String endpoint = url("customer", outlet) + "&action=slots&day=" + selectedDate + "&slot=" + packageSlot;
            schedule.setEnabled(false);
            readEndpoint(endpoint, result -> {
                schedule.setEnabled(true);
                if (isFinishing() || isDestroyed() || !schedule.isAttachedToWindow()) return;
                JSONArray slots = result.optJSONArray("slots");
                if (slots == null || slots.length() == 0) {
                    toast(result.optBoolean("success") ? "Tidak ada jadwal yang tersedia pada tanggal ini."
                            : result.optString("message", "Jadwal belum dapat dimuat."));
                    return;
                }
                String[] labels = new String[slots.length()];
                for (int i = 0; i < slots.length(); i++) labels[i] = slots.optJSONObject(i).optString("label");
                new TransivaAlertDialogBuilder(this)
                        .setTitle("Mulai layanan · " + result.optInt("duration_minutes") + " menit")
                        .setItems(labels, (window, index) -> {
                            JSONObject picked = slots.optJSONObject(index);
                            appointment[0] = picked.optLong("epoch");
                            schedule.setText("Usulan " + selectedDate + " · " + labels[index]);
                        }).setNeutralButton("Tanpa jadwal", (window, index) -> {
                            appointment[0] = 0;
                            schedule.setText("Pilih jadwal (opsional)");
                        }).setNegativeButton("Kembali", null).show();
            });
        }, now.get(java.util.Calendar.YEAR),now.get(java.util.Calendar.MONTH),now.get(java.util.Calendar.DAY_OF_MONTH));
        date.getDatePicker().setMinDate(now.getTimeInMillis());
        date.getDatePicker().setMaxDate(now.getTimeInMillis()+14*86400000L);
        date.show();
    }

    static String scheduleLabel(long epoch) {
        return new java.text.SimpleDateFormat("EEE, d MMM · HH:mm",new Locale("id","ID"))
                .format(new java.util.Date(epoch*1000));
    }

    private void book(JSONObject item,String mode,String address,long scheduled) {
        if(busy)return;
        String key=item.optInt("slot")+"|"+item.optInt("total")+"|"+mode+"|"+address+"|"+scheduled;
        if(!pendingKey.equals(key)){pendingKey=key;pendingRequest=UUID.randomUUID().toString();}
        final String request=pendingRequest;
        busy=true;
        network.execute(()->{
            JSONObject result=new JSONObject();
            try{
                JSONObject payload=new JSONObject().put("request_id",request).put("slot",item.optInt("slot"))
                        .put("total",item.optInt("total")).put("order_mode",mode).put("address",address);
                if (scheduled > 0) payload.put("scheduled_epoch",scheduled);
                result=TransivaHttpRepository.postJson(this,url("customer",outlet),payload,11000);
            }catch(Exception ignored){}
            JSONObject response=result;
            network.post(main,()->{
                busy=false;
                if(response.optBoolean("success")){
                    pendingKey="";pendingRequest="";
                    long created=response.optLong("order_id");
                    if (created>0) getIntent().putExtra("barber_detail_id",Long.toString(created));
                    toast("Permintaan dikirim.");orders();
                }else toast(response.optString("message","Hasil belum dikonfirmasi. Ulangi permintaan yang sama."));
            });
        },()->network.post(main,()->{busy=false;toast("Sistem sedang sibuk.");}));
    }

    private void orders() {
        read("customer",data->{
            if(!data.optBoolean("success")){toast(data.optString("message","Pesanan belum dapat dimuat."));return;}
            panel.removeAllViews();
            panel.addView(button("Kembali", outlet>0 ? this::load : this::finish));
            panel.addView(label("Pesanan TransBarber", 20, true));
            panel.addView(button("Muat ulang", this::orders));
            if (getIntent().hasExtra("barber_detail_id")) {
                panel.addView(action("Semua pesanan", false, () -> {
                    getIntent().removeExtra("barber_detail_id");
                    orders();
                }));
            }
            JSONArray orders = data.optJSONArray("orders");
            if (orders == null || orders.length() == 0) {
                panel.addView(label("Belum ada pesanan.", 14, false));
                return;
            }
            String detailId = getIntent().getStringExtra("barber_detail_id");
            boolean found = false;
            for (int i=0; i<orders.length(); i++) {
                JSONObject row = orders.optJSONObject(i);
                if (row == null) continue;
                if (detailId != null && !detailId.equals(Long.toString(row.optLong("id")))) continue;
                found = true;
                String shop = row.isNull("name") ? "Barbershop" : row.optString("name", "Barbershop");
                String state = row.optString("status");
                LinearLayout orderCard = card();
                orderCard.addView(label(shop + " · #" + row.optLong("id"), 16, true));
                orderCard.addView(label(row.optString("package_name") + " · " + status(state) + " · "
                        + price(row.optInt("base_price") + row.optInt("fee")), 14, false));
                long scheduled=row.optLong("scheduled_epoch");
                long deadline=row.optLong("reply_deadline_epoch");
                if (scheduled>0) orderCard.addView(label(
                        ("accepted".equals(state)||"finished".equals(state)?"Jadwal · ":"Usulan · ")+scheduleLabel(scheduled),12,true));
                if ("pending".equals(state) && deadline>0)
                    orderCard.addView(label("Konfirmasi hingga "+scheduleLabel(deadline),12,false));
                orderCard.addView(label(CustomerHistoryFormatter.displayDate(row), 12, false));
                orderCard.addView(button("Chat dengan Barber", () -> openChat(row, shop)));
                if (getIntent().getBooleanExtra("open_secure_barber_chat", false)
                        && Long.toString(row.optLong("id")).equals(getIntent().getStringExtra("order_id"))) {
                    getIntent().removeExtra("open_secure_barber_chat");
                    openChat(row, shop);
                }
                if ("finished".equals(state) && row.optInt("rating") == 0) {
                    orderCard.addView(button("Beri rating", () -> rateOrder(row)));
                }
            }
            if (!found) panel.addView(label("Pesanan belum ditemukan. Muat ulang untuk mencoba lagi.", 13, false));
            CustomerAppSettings.apply(this);
        });
    }

    private void openChat(JSONObject order, String shop) {
        if (chat != null) chat.close();
        long id = order.optLong("id");
        String endpoint = url("customer", order.optInt("restaurant_id", outlet));
        CustomerTransportSession owner = CustomerTransportSession.capture(this);
        chat = new BarberOrderChat(this, "customer", shop, id, new BarberOrderChat.Api() {
            @Override public JSONObject read(long before) throws Exception {
                return TransivaHttpRepository.getJsonOnce(TransBarberProfileActivity.this,
                        endpoint + "&action=chat&order_id=" + id + "&before_id=" + before, 8500, owner);
            }
            @Override public JSONObject send(JSONObject message) throws Exception {
                return TransivaHttpRepository.postJson(TransBarberProfileActivity.this, endpoint, message, 8500, owner);
            }
        });
        chat.show();
    }

    private void rateOrder(JSONObject order) {
        new TransivaAlertDialogBuilder(this).setTitle("Beri rating Barber")
                .setItems(new String[]{"1 bintang","2 bintang","3 bintang","4 bintang","5 bintang"},(v,r)->{
                    int rating = r + 1;
                    network.execute(() -> {
                        JSONObject result = new JSONObject();
                        try {
                            JSONObject payload = new JSONObject().put("action","rate").put("order_id",order.optLong("id"))
                                    .put("rating",rating);
                            result = TransivaHttpRepository.postJson(this,
                                    url("customer",order.optInt("restaurant_id",outlet)),payload,8500);
                        } catch (Exception ignored) {}
                        JSONObject response = result;
                        network.post(main, () -> {
                            toast(response.optString("message","Rating belum dapat dikirim."));
                            if (response.optBoolean("success")) orders();
                        });
                    }, () -> network.post(main, () -> toast("Sistem sedang sibuk.")));
                }).setNegativeButton("Batal",null).show();
    }

    private interface ProfileResponse {
        void onResult(JSONObject response);
    }

    private void read(String mode, ProfileResponse ui) {
        String target=url(mode,outlet);
        String detail=getIntent().getStringExtra("barber_detail_id");
        if ("customer".equals(mode) && detail!=null && detail.matches("[1-9][0-9]{0,18}")) target += "&order_id="+detail;
        readEndpoint(target, ui);
    }

    private void readEndpoint(String endpoint, ProfileResponse ui) {
        network.execute(()->{
            JSONObject result=new JSONObject();
            try{result=TransivaHttpRepository.getJsonOnce(this,endpoint,8500);}catch(Exception ignored){}
            JSONObject delivered=result;network.post(main,()->ui.onResult(delivered));
        },()->network.post(main,()->ui.onResult(new JSONObject())));
    }
    private void retry(JSONObject result){panel.addView(label(result.optString("message","Profil belum dapat dimuat."),14,false));panel.addView(button("Coba lagi",this::load));}
    private void toast(String text){android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_SHORT).show();}
    private TextView label(String title,int size,boolean bold){
        TextView view=new TextView(this);view.setText(title);view.setTextSize(size);view.setTextColor(bold ? ink : muted);
        if(bold)view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        view.setPadding(0,dp(5),0,dp(5));return view;
    }
    private Button button(String title, Runnable action) {
        return action(title, true, action);
    }

    private Button action(String title, boolean primary, Runnable listener) {
        Button view = new Button(this);
        view.setText(title);
        view.setTextSize(13);
        view.setAllCaps(false);
        view.setMinHeight(dp(48));
        view.setMinimumHeight(dp(48));
        view.setPadding(dp(9), dp(5), dp(9), dp(5));
        view.setTextColor(primary ? Color.WHITE : ink);
        view.setBackground(fill(primary ? 0xff6429aa : surface, primary ? 0 : border, 11));
        view.setOnClickListener(v -> listener.run());
        return view;
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    static String status(String raw){
        switch(raw){case "accepted":return "Diterima";case "declined":return "Ditolak";case "finished":return "Selesai";case "cancelled":return "Dibatalkan";case "expired":return "Konfirmasi kedaluwarsa";default:return "Menunggu konfirmasi";}
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);state.putString("booking_key",pendingKey);state.putString("booking_id",pendingRequest);
    }
    @Override protected void onStop() {
        if (chat != null) chat.close();
        super.onStop();
    }
    @Override protected void onDestroy(){network.destroy();super.onDestroy();}
}
