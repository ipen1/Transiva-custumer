package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

public final class FoodGroupActivity extends Activity {
    static final int REQUEST = 7301;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = () -> refresh(false);
    private FoodGroupUi ui;
    private LinearLayout section;
    private boolean polling;
    private Runnable deferredAction;
    private CustomerTransportSession owner;
    private JSONObject delivery, quote, trip;
    private JSONArray stores, trips, drivers;
    private String id = "", error = "", key;
    private int driverId;
    private String driverName;
    private boolean busy, visible;
    private String promptedFeedback="";
    private CustomerTripAppreciation appreciation;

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
                promptedFeedback = state.getString("prompted_feedback","");
            }
        } catch (JSONException invalid) {
            error = "Rincian checkout belum tersedia.";
        }
        ui = new FoodGroupUi(this, "Pengantaran gabungan", this::finish);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        if (id.isEmpty() && stores != null && !getIntent().hasExtra("delivery")) {
            JSONObject saved = DeliveryAddressGate.point(this);
            if (saved != null && !saved.toString().equals(String.valueOf(delivery))) {
                delivery = saved;
                quote = null;
                drivers = null;
                key = UUID.randomUUID().toString();
            }
        }
        render();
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
        state.putString("prompted_feedback",promptedFeedback);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if(appreciation!=null)appreciation.dismiss();
        super.onDestroy();
    }

    private void showAppreciation(String orderId) {
        if(!visible||isFinishing()||isDestroyed()||(appreciation!=null&&appreciation.isShowing()))return;
        promptedFeedback=orderId;
        appreciation=new CustomerTripAppreciation(this,orderId,"orders",new JSONObject(),new JSONObject(),
                trip.optString("driver_name"),"");
    }

    private JSONObject payload(String action) {
        JSONObject request = new JSONObject();
        try { request.put("action", action).put("id", id); }
        catch (JSONException invalid) { throw new IllegalStateException(invalid); }
        return request;
    }

    private interface Result { void apply(JSONObject data); }

    private void send(String endpoint, JSONObject request, boolean interactive, Result result) {
        if (busy) {
            if (interactive && polling && deferredAction == null)
                deferredAction = () -> send(endpoint, request, true, result);
            return;
        }
        polling = !interactive;
        busy = true;
        main.removeCallbacks(poll);
        if (interactive) { error = ""; render(); }
        Runnable rejected = () -> main.post(() -> complete(null, "Sistem sedang sibuk.", result));
        TransivaNetworkExecutor.execute(() -> {
            try {
                JSONObject response = TransivaHttpRepository.postJson(this, ApiConfig.server(endpoint), request, 15000, owner);
                String failure = response.optBoolean("success") ? "" : response.optString("message", "Permintaan gagal.");
                main.post(() -> complete(response, failure, result));
            } catch (TransivaHttpRepository.ServerResponseException rejectedByServer) {
                JSONObject details = rejectedByServer.response;
                main.post(() -> complete(details, details == null ? "Permintaan belum bisa diproses."
                        : details.optString("message", "Permintaan belum bisa diproses."), result));
            } catch (Exception failure) {
                main.post(() -> complete(null, "Koneksi gagal. Coba lagi untuk memeriksa status.", result));
            }
        }, rejected);
    }

    private void complete(JSONObject response, String failure, Result result) {
        if (isFinishing() || isDestroyed()) return;
        if (!owner.matches(this)) { finish(); return; }
        boolean silent = polling;
        String previous = snapshot();
        busy = false;
        polling = false;
        error = failure;
        if (failure.isEmpty()) result.apply(response);
        else if (response != null && "FOOD_GROUP_QUOTE_CHANGED".equals(response.optString("code"))) {
            JSONObject revised = response.optJSONObject("quote");
            if (revised != null) {
                quote = revised;
                key = UUID.randomUUID().toString();
                driverName = quote.optString("driver_name", driverName);
            }
        }
        Runnable next = deferredAction;
        deferredAction = null;
        if (!visible) return;
        if (!silent || !previous.equals(snapshot())) render();
        if (next != null) { next.run(); return; }
        if (!id.isEmpty() || stores == null) main.postDelayed(poll, 6000);
    }

    private String snapshot() { return String.valueOf(trip) + trips + error; }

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
        ui.label(section, value, size, size >= 16);
    }

    private void button(String value, Runnable click) {
        ui.button(section, value, !busy || polling, click);
    }

    private String total(JSONObject data) {
        return "Total tunai  " + TivaFoodMenuDialog.money(data.optLong("total"));
    }

    private void details(JSONObject data, boolean confirm) {
        section = ui.card();
        line(data.optString("driver_name", "Driver pilihan"), 17);
        if (confirm) button("Ganti driver", this::loadDrivers);
        section = ui.card();
        line("Rute pengambilan", 16);
        JSONArray ordered = data.optJSONArray("stores");
        if (ordered != null) for (int i = 0; i < ordered.length(); i++) {
            JSONObject store = ordered.optJSONObject(i);
            if (store == null) continue;
            StringBuilder details = new StringBuilder();
            String ready = store.optString("estimated_ready_at");
            if (!ready.isEmpty() && "preparing".equals(store.optString("status"))) {
                details.append("Perkiraan siap ").append(ready);
            }
            JSONArray items = store.optJSONArray("items");
            if (items != null) for (int j = 0; j < items.length(); j++) {
                JSONObject item = items.optJSONObject(j);
                if (item == null) continue;
                if (details.length() > 0) details.append('\n');
                details.append(item.optInt("qty")).append(" × ").append(item.optString("name"));
                String options = item.optString("options");
                if (!options.isEmpty()) details.append(" · ").append(options);
            }
            ui.step(section, String.valueOf(i + 1), store.optString("name") + pickupStatus(store), details.toString());
        }
        JSONObject destination = data.optJSONObject("delivery");
        if (destination != null) {
            String address = destination.optString("address");
            String shortAddress = address.length() > 68 ? address.substring(0, 65).trim() + "…" : address;
            ui.step(section, "•", "Tujuan pengantaran", shortAddress);
            if (!shortAddress.equals(address)) button("Lihat alamat lengkap", () ->
                    new TransivaAlertDialogBuilder(this).setTitle("Alamat pengantaran")
                            .setMessage(address).setPositiveButton("Tutup",null).show());
        }
        if (data.optBoolean("estimate_revised")) line("Rute disesuaikan. Estimasi awal tidak berlaku.", 13);
        else line(FoodTripEstimate.checkoutLabel(data), 13);
        section = ui.card();
        line("Makanan  " + TivaFoodMenuDialog.money(data.optLong("food_total"))
                + "   ·   Ongkir  " + TivaFoodMenuDialog.money(data.optLong("delivery_fee")), 14);
        if (confirm) button("Hitung ulang", this::quote);
        else line(total(data), 17);
    }

    private void report() {
        android.widget.EditText reason = new android.widget.EditText(this);
        reason.setHint("Ceritakan kendalanya");
        reason.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(240)});
        new TransivaAlertDialogBuilder(this).setTitle("Laporkan kendala").setView(reason)
                .setNegativeButton("Kembali", null).setPositiveButton("Kirim laporan", (d, w) -> {
                    JSONObject request = payload("report_issue");
                    try { request.put("reason", reason.getText().toString().trim()); }
                    catch (JSONException invalid) { return; }
                    send("food_group_trip.php", request, true, data -> setTrip(data.optJSONObject("trip")));
                }).show();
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
        int scrollY = ui.scroll.getScrollY();
        ui.clear();
        if ((busy && !polling) || !error.isEmpty()) {
            section = ui.card();
            if (busy && !polling) line("Memuat…", 14);
            line(error, 14);
        }
        section = ui.card();
        if (!id.isEmpty()) {
            if (trip != null) {
                String state = trip.optString("state");
                line(status(state), 20);
                line(trip.optString("reason"), 15);
                JSONObject issue = trip.optJSONObject("issue");
                if (issue != null && "open".equals(issue.optString("status"))) line("Laporan #" + issue.optInt("id") + " menunggu Admin", 14);
                if (issue != null && "resolved".equals(issue.optString("status"))) line(issue.optString("resolution"), 14);
                details(trip, false);
                String feedbackId=trip.optString("feedback_order_id");
                if("finished".equals(state)&&!feedbackId.isEmpty()){
                    button("Beri rating dan tip",() -> showAppreciation(feedbackId));
                    if(!feedbackId.equals(promptedFeedback))main.post(() -> {
                        if(trip!=null && feedbackId.equals(trip.optString("feedback_order_id"))
                                && !feedbackId.equals(promptedFeedback))showAppreciation(feedbackId);
                    });
                }
                if (isAssigned(state) && !"finished".equals(state)) button("Laporkan kendala", this::report);
                if (trip.optBoolean("can_cancel")) button("Batalkan pesanan", () ->
                        new TransivaAlertDialogBuilder(this).setMessage("Batalkan seluruh pesanan gabungan?")
                                .setNegativeButton("Kembali", null).setPositiveButton("Batalkan", (d, w) -> action("cancel")).show());
                if ("arrived_delivery".equals(state) && !trip.optBoolean("customer_received"))
                    ui.primary(total(trip), "Terima pesanan", !busy || polling, () -> action("received"));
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
            line(stores.length() + " toko · 1 pengantaran", 17);
            line("Bayar tunai · 1 ongkir untuk seluruh rute", 13);
            if (!getIntent().hasExtra("delivery")) button("Ubah alamat", () -> DeliveryAddressGate.edit(this, "TransFood"));
            if (quote != null && drivers == null) {
                details(quote, true);
                ui.primary(total(quote), "Kirim ke " + driverName, !busy || polling, () -> checkout(true));
            } else {
                if (driverId > 0 && drivers == null) button("Hitung rute dan total", this::quote);
                button(drivers != null ? "Muat ulang driver" : "Cari driver tersedia", this::loadDrivers);
            }
            if (drivers != null && drivers.length() == 0) line("Belum ada driver lain yang tersedia di area ini.", 14);
            if (drivers != null) for (int i = 0; i < drivers.length(); i++) {
                JSONObject driver = drivers.optJSONObject(i);
                if (driver == null) continue;
                section = ui.card();
                line("Tersedia", 13);
                button(driver.optString("name") + "  ›", () -> {
                    driverId = driver.optInt("id");
                    driverName = driver.optString("name");
                    drivers = null;
                    quote = null;
                    key = UUID.randomUUID().toString();
                    quote();
                });
            }
        }
        ui.scroll.post(() -> ui.scroll.scrollTo(0, scrollY));
    }
}
