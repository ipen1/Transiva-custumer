package com.transiva.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.NumberFormat;
import java.util.Locale;

final class FoodCheckoutConfirmation {
    interface OnConfirmed {
        void confirm(String fingerprint);
    }

    private FoodCheckoutConfirmation() {}

    static JSONObject quote(Activity activity, String url, JSONObject payload, int timeout) throws Exception {
        JSONObject request = new JSONObject(payload.toString()).put("quote_only",true);
        JSONObject response = TransivaHttpRepository.postJson(activity,url,request,timeout);
        JSONObject quote = response.optJSONObject("quote");
        if (!response.optBoolean("success") || quote == null || quote.optString("fingerprint").isEmpty()) {
            throw new IllegalStateException(response.optString("message","Harga pesanan belum tersedia."));
        }
        return quote;
    }

    static void show(Activity activity, JSONObject quote, boolean changed, String note, OnConfirmed confirmed, Runnable cancel) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(activity, 18), dp(activity, 6), dp(activity, 18), dp(activity, 8));
        JSONArray items = quote.optJSONArray("items");
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            LinearLayout description = column(activity);
            description.addView(label(activity, item.optInt("qty") + " × " + item.optString("name"), 15, true));
            addDetail(activity, description, item.optString("options"));
            String itemNote = item.optString("note");
            if (!itemNote.isEmpty()) addDetail(activity, description, "Catatan menu: " + itemNote);
            content.addView(line(activity, description, rupiah(item.optLong("subtotal")), 14));
        }
        if (note != null && !note.isEmpty()) addDetail(activity, content, "Catatan pesanan: " + note);

        View divider = new View(activity);
        divider.setBackgroundColor(0xffe1e8f1);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(activity, 1));
        dividerParams.topMargin = dp(activity, 10);
        dividerParams.bottomMargin = dp(activity, 6);
        content.addView(divider, dividerParams);

        addAmount(activity, content, "Subtotal makanan", rupiah(quote.optLong("food_total")));
        addAmount(activity, content, "Ongkir", rupiah(quote.optLong("delivery_fee")));
        if (quote.optLong("voucher_discount") > 0)
            addAmount(activity, content, "Voucher", "−" + rupiah(quote.optLong("voucher_discount")));
        if (quote.optLong("point_discount") > 0)
            addAmount(activity, content, "Poin Transiva", "−" + rupiah(quote.optLong("point_discount")));

        String payment = quote.optString("payment_method");
        LinearLayout totalLabel = column(activity);
        totalLabel.addView(label(activity, "Total bayar", 15, true));
        addDetail(activity, totalLabel, DuitkuSandboxCheckout.label(payment));
        LinearLayout total = line(activity, totalLabel, rupiah(quote.optLong("total")), 22);
        total.setPadding(dp(activity, 11), dp(activity, 8), dp(activity, 11), dp(activity, 8));
        GradientDrawable totalFill = new GradientDrawable();
        totalFill.setColor(0xffe8f1fd);
        totalFill.setCornerRadius(dp(activity, 12));
        total.setBackground(totalFill);
        LinearLayout.LayoutParams totalParams = new LinearLayout.LayoutParams(-1, -2);
        totalParams.topMargin = dp(activity, 10);
        content.addView(total, totalParams);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        String action = DuitkuSandboxCheckout.METHOD.equals(payment) ? "Bayar QRIS" : "Pesan sekarang";
        new TransivaAlertDialogBuilder(activity)
                .setTitle(changed ? "Harga pesanan berubah" : "Konfirmasi harga pesanan")
                .setView(scroll)
                .setNegativeButton("Kembali", (d, w) -> cancel.run())
                .setOnCancelListener(d -> cancel.run())
                .setPositiveButton(action, (d, w) -> confirmed.confirm(quote.optString("fingerprint")))
                .show();
    }

    private static void addAmount(Activity activity, LinearLayout content, String name, String amount) {
        content.addView(line(activity, label(activity, name, 14, false), amount, 14));
    }

    private static LinearLayout line(Activity activity, View description, String amount, int size) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        row.setPadding(0, dp(activity, 4), 0, dp(activity, 4));
        row.addView(description, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = label(activity, amount, size, true);
        value.setGravity(Gravity.END);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(dp(activity, 8));
        row.addView(value, params);
        return row;
    }

    private static void addDetail(Activity activity, LinearLayout column, String text) {
        if (!text.isEmpty()) column.addView(label(activity, text, 13, false));
    }

    private static LinearLayout column(Activity activity) {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private static TextView label(Activity activity, String text, int size, boolean strong) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(strong ? CustomerThemeColors.INK : CustomerThemeColors.LIGHT_MUTED);
        if (strong) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private static int dp(Activity activity, int dp) {
        return Math.round(dp * activity.getResources().getDisplayMetrics().density);
    }

    private static String rupiah(long value) {
        return "Rp"+NumberFormat.getIntegerInstance(new Locale("id","ID")).format(value);
    }
}
