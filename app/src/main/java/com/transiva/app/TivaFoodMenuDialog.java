package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Builds standard food-order lines. One bundle topping remains one portion configuration. */
final class TivaFoodMenuDialog {
    interface Added { void accept(JSONArray lines); }

    private static final int PORTIONS_PER_LINE = 20;
    private final Activity host;
    private final JSONObject menu;
    private final int lineLimit;
    private final long stock;
    private final Added onAdd;
    private final List<Row> portions = new ArrayList<>();
    private final List<Row> extras = new ArrayList<>();
    private final LinearLayout content;
    private final TextView summary;
    private AlertDialog dialog;

    TivaFoodMenuDialog(Activity host, JSONObject menu, int lineLimit, long stock, Added onAdd) {
        this.host = host;
        this.menu = menu;
        this.lineLimit = lineLimit;
        this.stock = stock;
        this.onAdd = onAdd;
        content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(4), dp(14), dp(4));
        summary = text("", 14, true);
    }

    void show() {
        long price = menu.optLong("price");
        boolean required = menu.optBoolean("requires_topping") || FoodToppingSelection.required(menu);
        if (!required) portions.add(new Row("Porsi biasa", "", price, PORTIONS_PER_LINE));
        JSONArray groups = menu.optJSONArray("options");
        for (int i = 0; groups != null && i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            if (group == null) continue;
            String type = group.optString("type", "option");
            JSONArray options = group.optJSONArray("items");
            for (int j = 0; options != null && j < options.length(); j++) {
                JSONObject option = options.optJSONObject(j);
                if (option == null || option.optString("name").trim().isEmpty()) continue;
                String name = option.optString("name");
                if (FoodToppingSelection.isBundle(type)) {
                    long bundlePrice = option.optLong("display_price", option.optLong("bundle_price"));
                    if (bundlePrice > 0) portions.add(new Row(name, type, bundlePrice, PORTIONS_PER_LINE));
                } else {
                    long extraPrice = option.optLong("price");
                    if (!required || extraPrice == 0) extras.add(new Row(name, type, extraPrice, 1));
                }
            }
        }

        ScrollView scroll = new ScrollView(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int max = dp(Math.max(96, host.getResources().getConfiguration().screenHeightDp / 2));
                int mode = MeasureSpec.getMode(heightSpec);
                if (mode != MeasureSpec.UNSPECIFIED) max = Math.min(max, MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(content);
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        for (Row row : portions) content.addView(row.view);
        if (portions.isEmpty()) content.addView(text("Topping sedang tidak tersedia.", 14, false));
        if (!extras.isEmpty()) {
            TextView heading = text("Tambahan per porsi", 14, true);
            heading.setPadding(0, dp(8), 0, dp(3));
            content.addView(heading);
            for (Row row : extras) content.addView(row.view);
        }
        summary.setPadding(dp(14), dp(8), dp(14), dp(4));
        panel.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        dialog = new TransivaAlertDialogBuilder(host).setTitle(menu.optString("name"))
                .setView(panel).setNegativeButton("Batal", null)
                .setPositiveButton("Tambah ke keranjang", (d, w) -> onAdd.accept(lines())).create();
        dialog.setOnShowListener(d -> {
            TivaActionStyle.apply(host,dialog.getButton(AlertDialog.BUTTON_POSITIVE),0xff153eac,0xff0766c5,0);
            update();
        });
        dialog.show();
    }

    private JSONArray lines() {
        JSONArray result = new JSONArray();
        try {
            for (Row row : portions) {
                if (row.quantity == 0) continue;
                JSONArray selected = new JSONArray();
                if (FoodToppingSelection.isBundle(row.type)) selected.put(row.option());
                for (Row extra : extras) {
                    if (extra.quantity > 0 && (row.type.isEmpty() || extra.price == 0)) selected.put(extra.option());
                }
                JSONObject line = new JSONObject().put("id", menu.optInt("id")).put("name", menu.optString("name"))
                        .put("qty", row.quantity).put("selected_options", selected)
                        .put("menu_unit_price", unitPrice(row));
                if (!menu.isNull("stock")) line.put("stock", menu.optInt("stock"));
                result.put(line);
            }
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
        return result;
    }

    private long unitPrice(Row row) {
        if (FoodToppingSelection.isBundle(row.type)) return row.price;
        long result = row.price;
        for (Row extra : extras) if (extra.quantity > 0) result += extra.price;
        return result;
    }

    private void update() {
        int quantity = 0, lines = 0, options = 0;
        long subtotal = 0;
        boolean hasBase = false;
        for (Row row : portions) {
            quantity += row.quantity;
            if (row.quantity == 0) continue;
            lines++;
            hasBase |= row.type.isEmpty();
            subtotal += row.quantity * unitPrice(row);
        }
        boolean hasVariant = false;
        for (Row row : extras) {
            if (quantity == 0) row.quantity = 0;
            if (row.quantity == 0) continue;
            options++;
            hasVariant |= "variant".equals(row.type);
        }
        for (Row row : portions) {
            row.render(row.quantity < row.limit && quantity < stock
                    && (row.quantity > 0 || lines < lineLimit));
        }
        for (Row row : extras) {
            boolean withinOptionLimit = options < 23 || "variant".equals(row.type) && hasVariant;
            row.render((hasBase || row.price == 0 && quantity > 0) && row.quantity == 0 && withinOptionLimit);
        }
        summary.setText(quantity + " porsi · " + money(subtotal));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(quantity > 0);
    }

    static String money(long amount) {
        return "Rp " + NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(amount);
    }

    private final class Row {
        final String name, type;
        final long price;
        final int limit;
        final LinearLayout view;
        final TextView count;
        final Button minus, plus;
        int quantity;

        Row(String name, String type, long price, int limit) {
            this.name = name;
            this.type = type;
            this.price = price;
            this.limit = limit;
            view = new LinearLayout(host);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(0, dp(2), 0, dp(2));
            LinearLayout description = new LinearLayout(host);
            description.setOrientation(LinearLayout.VERTICAL);
            description.addView(text(name, 14, true));
            description.addView(text((limit == 1 && price > 0 ? "+ " : "") + money(price), 13, false));
            view.addView(description, new LinearLayout.LayoutParams(0, -2, 1));
            minus = step("−", "Kurangi " + name, -1);
            count = text("0", 14, true);
            count.setGravity(Gravity.CENTER);
            view.addView(count, new LinearLayout.LayoutParams(dp(26), -2));
            plus = step("+", "Tambah " + name, 1);
        }

        Button step(String label, String accessibility, int delta) {
            Button button = new Button(host);
            button.setText(label);
            button.setTextSize(20);
            button.setTextColor(0xFFFFFFFF);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setPadding(0, 0, 0, 0);
            TivaActionStyle.apply(host,button,delta>0?0xff075945:0xff343f89,delta>0?0xff087958:0xff4a59a9,0);
            button.setTextSize(18);
            button.setGravity(Gravity.CENTER);
            button.setContentDescription(accessibility);
            button.setOnClickListener(v -> {
                if (delta > 0 && "variant".equals(type)) {
                    for (Row row : extras) if ("variant".equals(row.type)) row.quantity = 0;
                }
                quantity += delta;
                if (type.isEmpty() && quantity == 0) {
                    for (Row row : extras) if (row.price > 0) row.quantity = 0;
                }
                update();
            });
            view.addView(button, new LinearLayout.LayoutParams(dp(48), dp(48)));
            return button;
        }

        JSONObject option() throws JSONException {
            return new JSONObject().put("type", type).put("name", name);
        }

        void render(boolean enablePlus) {
            count.setText(String.valueOf(quantity));
            minus.setEnabled(quantity > 0);
            plus.setEnabled(enablePlus);
            minus.setAlpha(minus.isEnabled() ? 1f : .40f);
            plus.setAlpha(plus.isEnabled() ? 1f : .40f);
        }
    }

    private TextView text(String value, int size, boolean bold) {
        TextView text = new TextView(host);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(CustomerAppSettings.isDarkMode(host) ? 0xFFE3EDFC : 0xFF173A60);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private int dp(int value) {
        return CustomerUiPrimitives.dp(host, value);
    }
}
