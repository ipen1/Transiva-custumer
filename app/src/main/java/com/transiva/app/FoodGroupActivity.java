package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

public final class FoodGroupActivity extends Activity {
    static final int REQUEST = 7301;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = () -> refresh(false);
    private LinearLayout content;
    private CustomerTransportSession owner;
    private JSONObject delivery, quote, trip;
    private JSONArray stores, trips, drivers;
    private String id = "", error = "", key;
    private int driverId;
    private String driverName;
    private boolean busy, visible;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner = CustomerTransportSession.capture(this);
        Intent intent = getIntent();
        id = intent.getStringExtra("group_trip_id");
        if (id == null) id = "";
        driverId = intent.getIntExtra("driver_id", 0);
        driverName = intent.getStringExtra("driver_name");
        key = UUID.randomUUID().toString();
        try {
            if (intent.hasExtra("stores")) stores = new JSONArray(intent.getStringExtra("stores"));
            String point = intent.getStringExtra("delivery");
            delivery = point == null ? DeliveryAddressGate.point(this) : new JSONObject(point);
            if (state != null) {
                id = state.getString("id", id);
                key = state.getString("key", key);
                driverId = state.getInt("driver", driverId);
                driverName = state.getString("name", driverName);
            }
        } catch (JSONException invalid) {
            error = "Rincian checkout belum tersedia.";
        }
        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        content.setPadding(inset, inset, inset, inset);
        scroll.addView(content);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        setContentView(scroll);
        androidx.core.view.ViewCompat.requestApplyInsets(scroll);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        if (delivery == null && stores != null) {
            delivery = DeliveryAddressGate.point(this);
            render();
        }
        if (!id.isEmpty() || stores == null) refresh(true);
        else if (driverId > 0 && quote == null && delivery != null) quote();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String requested = intent.getStringExtra("group_trip_id");
        if (requested == null || requested.equals(id)) return;
        Intent open = new Intent(this, FoodGroupActivity.class).putExtra("group_trip_id", requested);
        startActivity(open);
        finish();
    }

    @Override protected void onPause() {
        visible = false;
        main.removeCallbacks(poll);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("id", id);
        state.putString("key", key);
        state.putInt("driver", driverId);
        state.putString("name", driverName);
        super.onSaveInstanceState(state);
    }

    private JSONObject payload(String action) {
        JSONObject request = new JSONObject();
        try { request.put("action", action).put("id", id); }
        catch (JSONException invalid) { throw new IllegalStateException(invalid); }
        return request;
    }

    private interface Result { void apply(JSONObject data); }

    private void send(String endpoint, JSONObject request, boolean interactive, Result result) {
        if (busy) return;
        busy = true;
        main.removeCallbacks(poll);
        if (interactive) { error = ""; render(); }
        Runnable rejected = () -> main.post(() -> complete(null, "Sistem sedang sibuk.", result));
        TransivaNetworkExecutor.execute(() -> {
            try {
                JSONObject response = TransivaHttpRepository.postJson(this, ApiConfig.server(endpoint), request, 15000, owner);
                String failure = response.optBoolean("success") ? "" : response.optString("message", "Permintaan gagal.");
                main.post(() -> complete(response, failure, result));
            } catch (Exception failure) {
                main.post(() -> complete(null, "Koneksi gagal. Coba lagi untuk memeriksa status.", result));
            }
        }, rejected);
    }

    private void complete(JSONObject response, String failure, Result result) {
        if (isFinishing() || isDestroyed()) return;
        if (!owner.matches(this)) { finish(); return; }
        busy = false;
        error = failure;
        if (failure.isEmpty()) result.apply(response);
        render();
        if (visible && (!id.isEmpty() || stores == null)) main.postDelayed(poll, 6000);
    }

    private void refresh(boolean interactive) {
        if (!visible) return;
        if (!id.isEmpty()) send("food_group_trip.php", payload("get"), interactive, data -> setTrip(data.optJSONObject("trip")));
        else if (stores == null) send("food_group_trip.php", payload("list"), interactive, data -> trips = data.optJSONArray("trips"));
    }

    private void loadDrivers() {
        if (delivery == null) return;
        JSONObject request = payload("drivers");
        try {
            request.put("lat", delivery.optDouble("lat")).put("lng", delivery.optDouble("lng"))
                    .put("service", "trans_simpel").put("idle_only", true).put("exclude_driver_id", driverId);
        } catch (JSONException invalid) { return; }
        send("customer_transsend_couriers.php", request, true, data -> drivers = data.optJSONArray("couriers"));
    }

    private void quote() { checkout(false); }

    private void checkout(boolean create) {
        if (delivery == null || driverId <= 0) return;
        JSONObject request = payload(create ? "create" : "quote");
        try {
            request.put("delivery", delivery).put("stores", stores).put("driver_id", driverId)
                    .put("service", getIntent().getBooleanExtra("trans_simpel", false) ? "trans_simpel" : "transfood");
            if (create && quote != null) request.put("request_key", key).put("fingerprint", quote.optString("fingerprint"));
        } catch (JSONException invalid) { return; }
        send("food_group_trip.php", request, true, data -> {
            if (create) setTrip(data.optJSONObject("trip"));
            else {
                quote = data.optJSONObject("quote");
                if (quote != null) driverName = quote.optString("driver_name", driverName);
            }
        });
    }

    private void setTrip(JSONObject data) {
        if (data == null) return;
        id = data.optString("id");
        trip = data;
        if (stores != null && "cancelled".equals(data.optString("state"))) setResult(RESULT_CANCELED);
        if (stores != null && isAssigned(data.optString("state"))) {
            setResult(RESULT_OK, new Intent().putExtra("stores", stores.toString()).putExtra("group_trip_id", id));
        }
    }

    private boolean isAssigned(String state) {
        return "driver_accepted".equals(state) || "arrived_pickup".equals(state) || "on_delivery".equals(state)
                || "arrived_delivery".equals(state) || "finished".equals(state);
    }

    private void action(String action) {
        send("food_group_trip.php", payload(action), true, data -> setTrip(data.optJSONObject("trip")));
    }

    private void line(String value, int size) {
        if (value == null || value.isEmpty()) return;
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setPadding(0, 10, 0, 10);
        content.addView(label);
    }

    private void button(String value, Runnable click) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(value);
        button.setEnabled(!busy);
        button.setOnClickListener(view -> click.run());
        content.addView(button, new LinearLayout.LayoutParams(-1, -2));
    }

    private void details(JSONObject data) {
        line("Driver: " + data.optString("driver_name", "Driver pilihan"), 17);
        JSONObject destination = data.optJSONObject("delivery");
        if (destination != null) line("Tujuan: " + destination.optString("address"), 15);
        JSONArray ordered = data.optJSONArray("stores");
        if (ordered != null) for (int i = 0; i < ordered.length(); i++) {
            JSONObject store = ordered.optJSONObject(i);
            if (store == null) continue;
            line((i + 1) + ". " + store.optString("name") + pickupStatus(store), 17);
            String ready = store.optString("estimated_ready_at");
            if (!ready.isEmpty() && "preparing".equals(store.optString("status"))) line("Perkiraan siap: " + ready, 14);
            JSONArray items = store.optJSONArray("items");
            if (items != null) for (int j = 0; j < items.length(); j++) {
                JSONObject item = items.optJSONObject(j);
                if (item != null) line(item.optInt("qty") + " × " + item.optString("name") + " " + item.optString("options"), 14);
            }
        }
        line("Makanan " + TivaFoodMenuDialog.money(data.optLong("food_total"))
                + " · Ongkir " + TivaFoodMenuDialog.money(data.optLong("delivery_fee")), 16);
        line("Total tunai " + TivaFoodMenuDialog.money(data.optLong("total")), 19);
        line(FoodTripEstimate.checkoutLabel(data), 15);
    }

    private String pickupStatus(JSONObject store) {
        if (store.optBoolean("picked")) return " · Diambil";
        switch (store.optString("status")) {
            case "preparing": return " · Disiapkan";
            case "ready": return " · Siap";
            case "merchant_rejected": return " · Dibatalkan";
            case "pending": return " · Menunggu toko";
            default: return "";
        }
    }

    private String status(String state) {
        switch (state) {
            case "waiting_driver": return "Menunggu driver · tawaran berlaku 90 detik";
            case "expired": return "Driver belum merespons";
            case "rejected": return "Driver menolak tawaran";
            case "cancelled": return "Pesanan dibatalkan";
            case "driver_accepted": return "Driver menerima · menunggu persiapan toko";
            case "arrived_pickup": return "Driver mengambil makanan";
            case "on_delivery": return "Menuju alamat tujuan";
            case "arrived_delivery": return "Driver tiba di tujuan";
            case "finished": return "Selesai";
            default: return "Memuat perjalanan";
        }
    }

    private void render() {
        content.removeAllViews();
        line("Pengantaran gabungan", 24);
        if (busy) line("Memuat…", 15);
        line(error, 15);
        if (!id.isEmpty()) {
            if (trip != null) {
                String state = trip.optString("state");
                line(status(state), 20);
                line(trip.optString("reason"), 15);
                details(trip);
                if (trip.optBoolean("can_cancel")) button("Batalkan pesanan", () ->
                        new TransivaAlertDialogBuilder(this).setMessage("Batalkan seluruh pesanan gabungan?")
                                .setNegativeButton("Kembali", null).setPositiveButton("Batalkan", (d, w) -> action("cancel")).show());
                if ("arrived_delivery".equals(state) && !trip.optBoolean("customer_received"))
                    button("Terima pesanan", () -> action("received"));
                if (stores != null && ("expired".equals(state) || "rejected".equals(state) || "cancelled".equals(state))) {
                    button("Pilih driver lain", () -> {
                        trip = null;
                        quote = null;
                        setResult(RESULT_CANCELED);
                        key = UUID.randomUUID().toString();
                        id = "";
                        loadDrivers();
                    });
                }
            }
            button("Perbarui status", () -> refresh(true));
        } else if (stores == null) {
            if (trips != null) for (int i = 0; i < trips.length(); i++) {
                JSONObject row = trips.optJSONObject(i);
                if (row != null) button(status(row.optString("state")) + " · " + row.optString("driver_name"), () -> {
                    setTrip(row);
                    refresh(true);
                });
            }
            if (trips != null && trips.length() == 0) line("Belum ada perjalanan gabungan.", 16);
            button("Perbarui", () -> refresh(true));
        } else if (delivery == null) {
            line("Simpan titik alamat pengantaran untuk melanjutkan.", 16);
            button("Atur alamat", () -> DeliveryAddressGate.edit(this, "TransFood"));
        } else {
            line("Satu driver mengambil pesanan sesuai urutan dan mengantar semuanya sekaligus.", 16);
            if (quote != null) {
                details(quote);
                button("Kirim ke " + driverName, () -> checkout(true));
            }
            if (driverId > 0) button("Hitung ulang rute dan total", this::quote);
            button(driverId > 0 ? "Cari driver lain" : "Cari driver tersedia", this::loadDrivers);
            if (drivers != null && drivers.length() == 0) line("Belum ada driver lain yang tersedia di area ini.", 15);
            if (drivers != null) for (int i = 0; i < drivers.length(); i++) {
                JSONObject driver = drivers.optJSONObject(i);
                if (driver == null) continue;
                button(driver.optString("name"), () -> {
                    driverId = driver.optInt("id");
                    driverName = driver.optString("name");
                    drivers = null;
                    quote = null;
                    key = UUID.randomUUID().toString();
                    quote();
                });
            }
        }
        button("Kembali", this::finish);
        CustomerAppSettings.applyToView(this, content);
    }
}
