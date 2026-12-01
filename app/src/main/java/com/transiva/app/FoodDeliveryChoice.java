package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class FoodDeliveryChoice {
    static final String GROUP_LABEL = "Satu driver";
    static final String SPLIT_LABEL = "Pisah antar";
    static final String STORE_LIMIT_HINT = "Satu driver tersedia untuk 2–4 toko.";

    private FoodDeliveryChoice() {}

    static boolean supportsGroup(int selectedStores) {
        return selectedStores >= 2 && selectedStores <= 4;
    }

    static void show(Activity activity, JSONArray stores, JSONObject delivery, int driver,
                     boolean sameAddress, Runnable group, Runnable split) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(activity, 16);
        content.setPadding(inset, dp(activity, 4), inset, dp(activity, 8));
        boolean dark = CustomerAppSettings.isDarkMode(activity);
        TextView summary = new TextView(activity);
        summary.setTextSize(13);
        summary.setTextColor(dark ? CustomerThemeColors.MUTED : CustomerThemeColors.LIGHT_MUTED);
        boolean compare = delivery != null && sameAddress;
        String fallback = sameAddress
                ? "Ongkir dan estimasi dihitung saat checkout."
                : "Pisah pengantaran memakai alamat tersimpan di TransFood. Ongkir dihitung pada alamat masing-masing.";
        summary.setText(describe(stores.length(), null, compare ? "Menghitung perbandingan…" : fallback));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        AlertDialog dialog = new TransivaAlertDialogBuilder(activity).setTitle("Bandingkan pengantaran")
                .setView(scroll).setNegativeButton("Kembali", null).create();
        addOption(activity, content, GROUP_LABEL, true, dark, () -> {
            dialog.dismiss();
            group.run();
        });
        addOption(activity, content, SPLIT_LABEL, false, dark, () -> {
            dialog.dismiss();
            split.run();
        });
        LinearLayout.LayoutParams details = new LinearLayout.LayoutParams(-1, -2);
        details.topMargin = dp(activity, 10);
        content.addView(summary, details);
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

    private static void addOption(Activity activity, LinearLayout content, String label,
                                  boolean primary, boolean dark, Runnable click) {
        Button button = new Button(activity);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(activity, 12));
        background.setColor(primary ? CustomerThemeColors.PRIMARY_BLUE
                : dark ? CustomerThemeColors.SOFT : 0xffeaf3ff);
        button.setBackground(background);
        button.setBackgroundTintList(null);
        button.setStateListAnimator(null);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(primary ? CustomerThemeColors.PEARL
                : dark ? CustomerThemeColors.TEXT : CustomerThemeColors.INK);
        button.setMinimumHeight(dp(activity, 48));
        button.setOnClickListener(view -> click.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(activity, 6);
        content.addView(button, params);
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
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
