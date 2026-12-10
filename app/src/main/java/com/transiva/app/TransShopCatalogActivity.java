package com.transiva.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class TransShopCatalogActivity extends CustomerAdaptiveActivity {
    private static final int PICK_CATEGORY = 302;
    private static final int BLUE = 0xff0c6cea;
    private final ArrayList<JSONObject> stores = new ArrayList<>();
    private final Set<String> storeIds = new HashSet<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TransShopPageRequest request = new TransShopPageRequest();
    private final Runnable searchChange = this::startSearch;
    private EditText search;
    private TextView status, delivery, title;
    private String loadedDelivery = "";
    private RecyclerView results;
    private ShopAdapter adapter;
    private String category, label, cursor = "", query = "";
    private boolean loading, failed;
    private int ink, muted, link, surface, background, accentSurface;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        category = state == null ? getIntent().getStringExtra(TransShopCategoriesActivity.CATEGORY)
                : state.getString(TransShopCategoriesActivity.CATEGORY);
        label = TransShopCategoriesActivity.label(category);
        boolean dark = CustomerAppSettings.isDarkMode(this);
        ink = dark ? 0xffedf5ff : 0xff143459;
        muted = dark ? 0xffb7cce5 : 0xff536d87;
        link = dark ? 0xff98cbff : 0xff075ec9;
        surface = dark ? 0xff162741 : Color.WHITE;
        background = dark ? 0xff0c182a : 0xffeef6ff;
        accentSurface = dark ? 0xff203957 : 0xffdfedff;
        CustomerWindowPolicy.status(getWindow(), dark ? 0xff102d5c : BLUE);
        CustomerWindowPolicy.navigation(getWindow(), 0xff05101d);
        if (!DeliveryAddressGate.valid(this)) {
            DeliveryAddressGate.showUnavailable(this, "TransShop");
            DeliveryAddressGate.require(this, "TransShop");
            return;
        }
        LinearLayout root = column();
        root.setPadding(dp(14), dp(6), dp(14), dp(6));
        root.setBackgroundColor(background);
        root.setFocusableInTouchMode(true);
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 30, true);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(48)));
        back.setOnClickListener(view -> finish());
        title = text(label.isEmpty() ? "TransShop" : label, 21, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView categories = text("Kategori  ›", 12, true);
        categories.setTextColor(link);
        categories.setGravity(Gravity.CENTER);
        categories.setPadding(dp(12), 0, dp(12), 0);
        categories.setMinHeight(dp(44));
        categories.setBackground(shape(accentSurface, 12));
        categories.setOnClickListener(view -> startActivityForResult(
                new Intent(this, TransShopCategoriesActivity.class)
                        .putExtra(TransShopCategoriesActivity.FROM_CATALOG, true), PICK_CATEGORY));
        header.addView(categories, new LinearLayout.LayoutParams(-2, -2));
        add(root, header, 0);

        delivery = text("", 12, true);
        delivery.setGravity(Gravity.CENTER_VERTICAL);
        delivery.setPadding(dp(12), dp(6), dp(12), dp(6));
        delivery.setMinHeight(dp(44));
        delivery.setMaxLines(2);
        delivery.setEllipsize(TextUtils.TruncateAt.END);
        delivery.setBackground(shape(surface, 12));
        delivery.setOnClickListener(view -> DeliveryAddressGate.edit(this, "TransShop"));
        add(root, delivery, 3);
        bindDelivery();

        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(14);
        search.setTextColor(ink);
        search.setHintTextColor(muted);
        search.setHint("Cari toko atau produk");
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setMinHeight(dp(46));
        search.setBackground(shape(surface, 12));
        Drawable magnifier = getDrawable(R.drawable.ic_smart_search);
        if (magnifier != null) {
            magnifier = magnifier.mutate();
            magnifier.setTintList(ColorStateList.valueOf(muted));
            magnifier.setBounds(0, 0, dp(18), dp(18));
            search.setCompoundDrawablesRelative(magnifier, null, null, null);
            search.setCompoundDrawablePadding(dp(8));
        }
        search.setPadding(dp(12), dp(8), dp(12), dp(8));
        add(root, search, 6);
        if (state != null) search.setText(state.getString("query", ""));

        status = text("", 13, false);
        status.setPadding(dp(2), dp(4), dp(2), 0);
        add(root, status, 6);

        results = new RecyclerView(this);
        results.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ShopAdapter();
        results.setAdapter(adapter);
        root.addView(results, new LinearLayout.LayoutParams(-1, 0, 1));
        root.requestFocus();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                request.cancel();
                loading = true;
                failed = false;
                cursor = "";
                clearResults();
                updateStatus();
                main.removeCallbacks(searchChange);
                main.postDelayed(searchChange, 400);
            }
            @Override public void afterTextChanged(Editable e) {}
        });
        search.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            main.removeCallbacks(searchChange);
            if (!search.getText().toString().trim().equals(query) || loading && stores.isEmpty()) startSearch();
            android.view.inputmethod.InputMethodManager keyboard =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(v.getWindowToken(), 0);
            return true;
        });
        status.setOnClickListener(view -> { if (failed && stores.isEmpty()) load(); });
        startSearch();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!DeliveryAddressGate.valid(this)) {
            if (delivery != null) recreate();
            return;
        }
        if (delivery == null) {
            recreate();
            return;
        }
        String previous = loadedDelivery;
        bindDelivery();
        if (!previous.equals(loadedDelivery)) {
            main.removeCallbacks(searchChange);
            startSearch();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_CATEGORY || resultCode != RESULT_OK || data == null) return;
        String selected = data.getStringExtra(TransShopCategoriesActivity.CATEGORY);
        if (TextUtils.equals(category, selected)) return;
        category = selected;
        label = TransShopCategoriesActivity.label(category);
        if (title == null) return;
        title.setText(label.isEmpty() ? "TransShop" : label);
        main.removeCallbacks(searchChange);
        startSearch();
    }

    private void bindDelivery() {
        String address = DeliveryAddressGate.address(this);
        JSONObject point = DeliveryAddressGate.point(this);
        loadedDelivery = address + "|" + (point == null ? "" : point.optDouble("lat") + "," + point.optDouble("lng"));
        delivery.setText("Antar ke  ·  " + address + "  ›");
        delivery.setContentDescription("Antar ke " + address + ". Ubah alamat pengantaran.");
    }

    private void clearResults() {
        stores.clear();
        storeIds.clear();
        adapter.notifyDataSetChanged();
    }

    private void startSearch() {
        query = search.getText().toString().trim();
        cursor = "";
        loading = false;
        clearResults();
        results.scrollToPosition(0);
        load();
    }

    private void load() {
        if (loading) return;
        loading = true;
        failed = false;
        updateStatus();
        adapter.notifyItemChanged(stores.size());
        Uri.Builder url = TransShopPageRequest.url("shops", category, query, cursor);
        JSONObject point = DeliveryAddressGate.point(this);
        if (point != null) {
            url.appendQueryParameter("lat", String.format(Locale.ROOT, "%.3f", point.optDouble("lat", 0)));
            url.appendQueryParameter("lng", String.format(Locale.ROOT, "%.3f", point.optDouble("lng", 0)));
        }
        request.load(url.build(), "stores", page -> {
            loading = false;
            failed = page == null;
            if (!failed) {
                JSONArray rows = page.optJSONArray("stores");
                int first = stores.size();
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject store = rows.optJSONObject(i);
                    if (store != null && storeIds.add(store.optString("id"))) stores.add(store);
                }
                cursor = page.optString("next_cursor", "");
                adapter.notifyItemRangeInserted(first, stores.size() - first);
            }
            adapter.notifyItemChanged(stores.size());
            updateStatus();
        });
    }

    private void updateStatus() {
        String message = "";
        if (stores.isEmpty()) {
            if (loading) message = "Memuat toko…";
            else if (failed) message = "Katalog belum dapat dimuat. Ketuk untuk coba lagi.";
            else if (cursor.isEmpty()) message = !query.isEmpty() ? "Tidak ada toko atau produk yang cocok."
                    : label.isEmpty() ? "Belum ada toko yang tersedia." : "Belum ada produk " + label + " di sekitar alamat antar.";
        }
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        status.setTextColor(failed ? link : muted);
        status.setClickable(failed);
    }

    private View shopCard(JSONObject shop) {
        LinearLayout card = column();
        card.setPadding(dp(9), dp(9), dp(9), dp(9));
        card.setBackground(shape(surface, 14));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout avatar = new FrameLayout(this);
        avatar.setBackground(shape(accentSurface, 9));
        avatar.setClipToOutline(true);
        String shopName = shop.optString("name", "Toko");
        TextView initials = text(initials(shopName), 14, true);
        initials.setTextColor(link);
        initials.setGravity(Gravity.CENTER);
        initials.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        avatar.addView(initials, new FrameLayout.LayoutParams(-1,-1));
        ImageView logo = new ImageView(this);
        RemoteImageLoader.loadCenterCrop(logo, TransShopImages.url(TransShopImages.shop(shop)), 0);
        avatar.addView(logo, new FrameLayout.LayoutParams(-1,-1));
        head.addView(avatar, new LinearLayout.LayoutParams(dp(38), dp(38)));
        LinearLayout info = column();
        LinearLayout.LayoutParams growing = new LinearLayout.LayoutParams(0, -2, 1);
        growing.setMarginStart(dp(8));
        head.addView(info, growing);
        add(info, text(shop.optString("name"), 15, true), 0);
        TextView location = text(shop.optString("location"), 11, false);
        location.setTextColor(muted);
        add(info, location, 1);
        TextView details = text("Lihat toko ›", 12, true);
        details.setTextColor(link);
        details.setPadding(dp(6), dp(5), 0, dp(5));
        head.addView(details, new LinearLayout.LayoutParams(-2, -2));
        head.setMinimumHeight(dp(44));
        head.setOnClickListener(view -> open(shop, null));
        add(card, head, 0);

        JSONArray items = shop.optJSONArray("items");
        if (items == null || items.length() == 0) return card;
        LinearLayout preview = new LinearLayout(this);
        for (int i = 0; i < 3; i++) {
            JSONObject product = items.optJSONObject(i);
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) cell.setMarginStart(dp(6));
            preview.addView(product == null ? new View(this) : productTile(shop, product), cell);
        }
        add(card, preview, 6);
        if (shop.optBoolean("has_more_products")) {
            TextView more = text("Lihat semua produk  ›", 12, true);
            more.setTextColor(link);
            more.setGravity(Gravity.CENTER);
            more.setMinHeight(dp(44));
            more.setOnClickListener(v -> open(shop, null));
            add(card, more, 2);
        }
        return card;
    }

    private View productTile(JSONObject shop, JSONObject item) {
        LinearLayout tile = column();
        tile.setPadding(dp(5), dp(5), dp(5), dp(6));
        tile.setBackground(shape(background, 10));
        tile.addView(image(TransShopImages.product(item), R.drawable.ic_food_home_store),
                new LinearLayout.LayoutParams(-1, dp(63)));
        TextView name = text(displayName(item.optString("name")), 12, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        add(tile, name, 4);
        TextView price = text("Rp " + String.format(new Locale("id", "ID"), "%,.0f", item.optDouble("price", 0)), 12, true);
        price.setTextColor(link);
        add(tile, price, 2);
        tile.setOnClickListener(view -> open(shop, item));
        return tile;
    }

    private String initials(String name) {
        StringBuilder initials = new StringBuilder();
        for (String word : name.trim().split("\\s+")) {
            if (!word.isEmpty()) initials.appendCodePoint(word.codePointAt(0));
            if (initials.codePointCount(0, initials.length()) == 2) break;
        }
        return initials.length() == 0 ? "T" : initials.toString().toUpperCase(new Locale("id","ID"));
    }

    private String displayName(String name) {
        if (!name.equals(name.toLowerCase(Locale.ROOT))) return name;
        StringBuilder text = new StringBuilder(name.length());
        boolean start = true;
        for (int i=0; i<name.length();) {
            int point=name.codePointAt(i);
            text.appendCodePoint(start ? Character.toTitleCase(point) : point);
            start=Character.isWhitespace(point);
            i+=Character.charCount(point);
        }
        return text.toString();
    }

    private ImageView image(String url, int placeholder) {
        ImageView image = new ImageView(this);
        TransShopImages.load(image, url);
        image.setBackground(shape(accentSurface, 8));
        image.setClipToOutline(true);
        if (TransShopImages.url(url).isEmpty()) image.setImageResource(placeholder);
        return image;
    }

    private void open(JSONObject shop, JSONObject item) {
        Intent intent = new Intent(this, item == null ? TransShopStoreActivity.class : TransShopProductActivity.class)
                .putExtra("store_json", shop.toString())
                .putExtra("paged_catalog", true)
                .putExtra(TransShopCategoriesActivity.CATEGORY, category);
        if (item != null) intent.putExtra("product_json", item.toString());
        startActivity(intent);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(TransShopCategoriesActivity.CATEGORY, category);
        if (search != null) state.putString("query", search.getText().toString());
    }

    @Override protected void onDestroy() {
        main.removeCallbacks(searchChange);
        request.close();
        super.onDestroy();
    }

    private final class ShopAdapter extends RecyclerView.Adapter<ShopHolder> {
        @Override public int getItemCount() { return stores.size() + 1; }
        @Override public ShopHolder onCreateViewHolder(ViewGroup parent, int type) {
            FrameLayout frame = new FrameLayout(TransShopCatalogActivity.this);
            frame.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new ShopHolder(frame);
        }

        @Override public void onBindViewHolder(ShopHolder holder, int position) {
            FrameLayout frame = holder.frame;
            frame.removeAllViews();
            if (position < stores.size()) {
                frame.setPadding(0, 0, 0, dp(7));
                frame.addView(shopCard(stores.get(position)), new FrameLayout.LayoutParams(-1, -2));
            } else {
                LinearLayout footer = column();
                if (!cursor.isEmpty() || failed && !stores.isEmpty()) {
                    TextView more = text(loading ? "Memuat…" : failed ? "Coba lagi" : "Muat lebih banyak toko", 13, true);
                    more.setGravity(Gravity.CENTER);
                    more.setMinHeight(dp(44));
                    more.setTextColor(link);
                    more.setBackground(shape(surface, 12));
                    more.setEnabled(!loading);
                    more.setOnClickListener(v -> load());
                    add(footer,more,0);
                }
                frame.setPadding(0,0,0,dp(6));
                frame.addView(footer, new FrameLayout.LayoutParams(-1, -2));
            }
        }
    }

    private static final class ShopHolder extends RecyclerView.ViewHolder {
        private final FrameLayout frame;
        ShopHolder(FrameLayout frame) { super(frame); this.frame = frame; }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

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

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }
}
