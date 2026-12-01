package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class FoodDeliveryChoice {
    private FoodDeliveryChoice() {}

    static void show(Activity activity, JSONArray stores, JSONObject delivery, int driver,
                     boolean sameAddress, Runnable group, Runnable split) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(18 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(inset, 0, inset, 0);
        TextView summary = new TextView(activity);
        summary.setTextSize(14);
        content.addView(summary);
        boolean compare = delivery != null && sameAddress;
        String fallback = sameAddress
                ? "Ongkir dan estimasi dihitung saat checkout."
                : "Pisah pengantaran memakai alamat tersimpan di TransFood. Ongkir dihitung pada alamat masing-masing.";
        summary.setText(describe(stores.length(), null, compare ? "Menghitung perbandingan…" : fallback));
        AlertDialog dialog = new TransivaAlertDialogBuilder(activity).setTitle("Pilih pengantaran")
                .setView(content)
                .setPositiveButton("Satu driver", (d, w) -> group.run())
                .setNeutralButton("Pisah antar", (d, w) -> split.run())
                .setNegativeButton("Kembali", null).create();
        dialog.show();
        if (!compare) return;
        CustomerTransportSession owner = CustomerTransportSession.capture(activity);
        Handler main = new Handler(Looper.getMainLooper());
        Runnable failed = () -> main.post(() -> {
            if (dialog.isShowing() && !activity.isDestroyed()) summary.setText(describe(stores.length(), null, fallback));
        });
        TransivaNetworkExecutor.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("action", "compare").put("stores", stores)
                        .put("delivery", delivery).put("driver_id", driver);
                JSONObject result = TransivaHttpRepository.postJson(activity, ApiConfig.server("food_group_trip.php"), body, 15000, owner);
                if (!result.optBoolean("success")) { failed.run(); return; }
                JSONObject comparison = result.optJSONObject("comparison");
                main.post(() -> {
                    if (dialog.isShowing() && !activity.isDestroyed() && owner.matches(activity)) {
                        summary.setText(describe(stores.length(), comparison, fallback));
                    }
                });
            } catch (JSONException invalid) {
                failed.run();
            } catch (Exception unavailable) {
                failed.run();
            }
        }, failed);
    }

    private static String describe(int stores, JSONObject data, String fallback) {
        JSONObject group = data == null ? null : data.optJSONObject("group");
        JSONObject split = data == null ? null : data.optJSONObject("split");
        String note = group == null && split == null ? fallback : "Di luar waktu persiapan. Total akhir ditampilkan saat checkout.";
        return "Satu driver · 1 pengantaran · Tunai\n" + estimate(group, false)
                + "\n\nPisah antar · " + stores + " pengantaran · Metode di checkout\n"
                + estimate(split, true) + "\n\n" + note;
    }

    private static String estimate(JSONObject mode, boolean parallel) {
        if (mode == null) return "Ongkir dan estimasi menyusul";
        String estimate = Math.max(1, mode.optInt("road_minutes")) + " menit";
        return "Sekitar " + TivaFoodMenuDialog.money(mode.optLong("fee"))
                + " · " + (parallel ? "rute terlama " : "") + estimate
                + (!parallel && !mode.optBoolean("driver_selected", true) ? " · sebelum pilih driver" : "");
    }
}
