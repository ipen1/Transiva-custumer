package com.transiva.app;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Locale;

public class TransShopCatalogActivity extends CustomerAdaptiveActivity {
    private static final String ENDPOINT = "https://transiva.my.id/server/transshop_catalog.php";
    private static final int BLUE = 0xff0c6cea;
    private final ArrayList<JSONObject> stores = new ArrayList<>();
    private LinearLayout results;
    private EditText search;
    private TextView status;
    private String category, label;
    private boolean loading, failed, dark;
    private int ink, link, surface, background;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        category = getIntent().getStringExtra(TransShopCategoriesActivity.CATEGORY);
        label = TransShopCategoriesActivity.label(category);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xffedf5ff : 0xff143459;
        link = dark ? 0xff8dc4ff : BLUE;
        surface = dark ? 0xff162741 : Color.WHITE;
        background = dark ? 0xff0c182a : 0xffeef6ff;
        CustomerWindowPolicy.status(getWindow(), dark ? 0xff102d5c : BLUE);
        CustomerWindowPolicy.navigation(getWindow(), 0xff05101d);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(background);
        LinearLayout root = column();
        pad(root, 16);
        scroll.addView(root);
        setContentView(scroll);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 32, true);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(view -> finish());
        header.addView(text(label.isEmpty() ? "Toko Terdaftar" : label, 23, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        add(root, header, 0);
        TextView map = text(label.isEmpty() ? "Titip belanja dari lokasi lain  ›" : "Titip belanja lewat peta  ›", 15, true);
        map.setTextColor(Color.WHITE);
        GradientDrawable mapBackground = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xff123d9f, 0xff0b63cb});
        mapBackground.setCornerRadius(dp(16));
        map.setBackground(mapBackground);
        pad(map, 16);
        add(root, map, 10);
        map.setOnClickListener(view -> {
            if (label.isEmpty()) {
                startActivity(new Intent(this, TransShopCategoriesActivity.class));
            } else {
                startActivity(new Intent(this, TransShopLegacyActivity.class)
                        .putExtra(TransShopCategoriesActivity.CATEGORY, category));
            }
        });
        add(root, text(label.isEmpty() ? "Pilihan toko" : "Toko dengan produk " + label, 18, true), 18);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setTextColor(ink);
        search.setHintTextColor(dark ? 0xffb7cce5 : 0xff536d87);
        search.setHint("Cari toko atau produk");
        search.setBackground(shape(surface, 14));
        pad(search, 13);
        add(root, search, 8);
        if (state != null) search.setText(state.getString("query", ""));
        status = text("", 14, false);
        add(root, status, 8);
        results = column();
        add(root, results, 0);
        status.setOnClickListener(view -> { if (failed) load(); });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { render(); }
            public void afterTextChanged(Editable e) {}
        });
        load();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("query", search.getText().toString());
    }

    private void load() {
        if (loading) return;
        loading = true;
        failed = false;
        render();
        String url = ENDPOINT + "?pos=1";
        if (!label.isEmpty()) url += "&category=" + category;
        JSONObject point = DeliveryAddressGate.point(this);
        if (point != null) url += String.format(Locale.ROOT, "&lat=%.3f&lng=%.3f",
                point.optDouble("lat", 0), point.optDouble("lng", 0));
        final String request = url;
        new Thread(() -> {
            ArrayList<JSONObject> fresh = new ArrayList<>();
            boolean success = false;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(request).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(10000);
                try (InputStream stream = connection.getInputStream();
                     ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[4096];
                    int length;
                    while ((length = stream.read(buffer)) != -1) {
                        body.write(buffer, 0, length);
                        if (body.size() > 8 * 1024 * 1024) throw new IOException("Katalog terlalu besar");
                    }
                    JSONObject data = new JSONObject(body.toString("UTF-8"));
                    if (!data.optBoolean("success")) throw new IOException("Katalog belum tersedia");
                    JSONArray array = data.getJSONArray("stores");
                    for (int i = 0; i < array.length(); i++) fresh.add(array.getJSONObject(i));
                    success = true;
                }
            } catch (Exception ignored) {
                // The map remains available while the catalog is offline.
            } finally {
                if (connection != null) connection.disconnect();
            }
            final boolean ready = success;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                loading = false;
                failed = !ready;
                if (ready) {
                    stores.clear();
                    stores.addAll(fresh);
                }
                render();
            });
        }, "TransShop catalog").start();
    }

    private void render() {
        results.removeAllViews();
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (JSONObject shop : stores) {
            String title = shop.optString("name");
            String location = shop.optString("location");
            boolean shopMatches = contains(title + " " + location + " " + shop.optString("description"), query);
            JSONArray items = shop.optJSONArray("items");
            ArrayList<JSONObject> preview = new ArrayList<>();
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item != null && (shopMatches || contains(item.optString("name"), query))) preview.add(item);
            }
            if (shopMatches || !preview.isEmpty()) add(results, shopCard(shop, preview), 8);
        }
        String message = loading ? "Memuat toko…"
                : failed ? "Katalog belum dapat dimuat. Ketuk untuk coba lagi."
                : results.getChildCount() > 0 ? ""
                : !query.isEmpty() ? "Tidak ada toko atau produk yang cocok."
                : label.isEmpty() ? "Belum ada toko yang tersedia."
                : "Belum ada produk " + label + " di sekitar alamat antar. Kamu tetap bisa titip belanja lewat peta.";
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        status.setTextColor(failed ? link : ink);
        status.setClickable(failed);
    }

    private View shopCard(JSONObject shop, ArrayList<JSONObject> preview) {
        LinearLayout card = column();
        pad(card, 12);
        card.setBackground(shape(surface, 16));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        TransShopImages.load(logo, TransShopImages.shop(shop));
        head.addView(logo, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout info = column();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginStart(dp(10));
        head.addView(info, params);
        add(info, text(shop.optString("name"), 17, true), 0);
        add(info, text(shop.optString("location"), 12, false), 3);
        TextView details = text("Lihat toko  ›", 13, true);
        details.setTextColor(link);
        add(info, details, 3);
        add(card, head, 0);
        head.setOnClickListener(view -> open(shop, null));
        if (preview.isEmpty()) return card;

        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout tiles = new LinearLayout(this);
        strip.addView(tiles);
        for (int i = 0; i < Math.min(preview.size(), 8); i++) {
            JSONObject product = preview.get(i);
            LinearLayout tile = column();
            pad(tile, 7);
            tile.setBackground(shape(background, 12));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(116), -2);
            size.setMarginEnd(dp(8));
            tiles.addView(tile, size);
            ImageView photo = new ImageView(this);
            TransShopImages.load(photo, TransShopImages.product(product));
            tile.addView(photo, new LinearLayout.LayoutParams(-1, dp(82)));
            TextView name = text(product.optString("name"), 13, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            add(tile, name, 6);
            TextView price = text("Rp " + String.format(new Locale("id", "ID"), "%,.0f", product.optDouble("price", 0)), 12, true);
            price.setTextColor(link);
            add(tile, price, 3);
            tile.setOnClickListener(view -> open(shop, product));
        }
        add(card, strip, 8);
        return card;
    }

    private void open(JSONObject shop, JSONObject item) {
        Intent intent = new Intent(this, item == null ? TransShopStoreActivity.class : TransShopProductActivity.class);
        intent.putExtra("store_json", shop.toString());
        if (item != null) intent.putExtra("product_json", item.toString());
        startActivity(intent);
    }

    private boolean contains(String value, String lowerCaseQuery) {
        return value.toLowerCase(Locale.ROOT).contains(lowerCaseQuery);
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(radius));
        return result;
    }

    private TextView text(String value, int sp, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(ink);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private void pad(View view, int amount) {
        view.setPadding(dp(amount), dp(amount), dp(amount), dp(amount));
    }

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }
}
