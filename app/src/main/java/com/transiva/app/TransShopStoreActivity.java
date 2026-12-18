package com.transiva.app;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Products arrive in pages; selections are keyed by product ID across pages and searches. */
public class TransShopStoreActivity extends CustomerAdaptiveActivity {
    private static final int BLUE = 0xff0c6cea;
    private static final int PRODUCT_REQUEST = 202;
    private final TransShopPageRequest request = new TransShopPageRequest();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable searchChange = this::startSearch;
    private final ArrayList<JSONObject> items = new ArrayList<>();
    private final Map<String, Integer> positions = new HashMap<>();
    private final Map<String, JSONObject> cart = new LinkedHashMap<>();
    private JSONObject store, pendingProduct;
    private JSONArray legacyProducts;
    private String category, query = "", cursor = "";
    private boolean paged, loading, failed;
    private RecyclerView list;
    private ProductAdapter adapter;
    private EditText search;
    private TextView summary;
    private Button checkout;
    private int surface, background, ink, link, muted, accent;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            store = new JSONObject(getIntent().getStringExtra("store_json"));
        } catch (Exception invalid) {
            finish();
            return;
        }
        paged = getIntent().getBooleanExtra("paged_catalog", false);
        category = getIntent().getStringExtra(TransShopCategoriesActivity.CATEGORY);
        legacyProducts = store.optJSONArray("items");
        if (legacyProducts == null) legacyProducts = new JSONArray();
        if (state == null) {
            JSONObject selected = legacyProducts.optJSONObject(getIntent().getIntExtra("selected_index", -1));
            if (selected != null) setQuantity(selected, getIntent().getIntExtra("selected_quantity", 1));
        } else {
            try {
                JSONArray saved = new JSONArray(state.getString("cart", "[]"));
                for (int i = 0; i < saved.length(); i++) {
                    JSONObject row = saved.getJSONObject(i);
                    cart.put(row.optString("id"), row);
                }
                String pending = state.getString("pending_product");
                if (pending != null) pendingProduct = new JSONObject(pending);
            } catch (JSONException ignored) { }
        }
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xff0c182a : 0xffeef6ff;
        surface = dark ? 0xff162741 : Color.WHITE;
        ink = dark ? 0xffedf5ff : 0xff143459;
        muted = dark ? 0xffb7cce5 : 0xff536d87;
        accent = dark ? 0xff203957 : 0xffdfedff;
        link = dark ? 0xff98cbff : 0xff075ec9;
        CustomerWindowPolicy.status(getWindow(), dark ? 0xff102d5c : BLUE);
        CustomerWindowPolicy.navigation(getWindow(), 0xff05101d);

        LinearLayout root = column();
        root.setPadding(dp(12), dp(5), dp(12), dp(6));
        root.setBackgroundColor(background);
        root.setFocusableInTouchMode(true);
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 30, true);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(46)));
        back.setOnClickListener(v -> finish());
        LinearLayout title = column();
        add(title, text(store.optString("name", "Detail toko"), 18, true), 0);
        TextView location = text(store.optString("location"), 11, false);
        location.setTextColor(muted);
        add(title, location, 1);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (!TransShopImages.field(store, "whatsapp").isEmpty()) {
            TextView contact = text("WhatsApp", 12, true);
            contact.setTextColor(link);
            contact.setPadding(dp(6), dp(10), dp(4), dp(10));
            contact.setOnClickListener(v -> whatsapp());
            header.addView(contact);
        }
        add(root, header, 0);
        String description = TransShopImages.field(store, "description");
        if (!description.isEmpty()) {
            TextView detail = text(description, 12, false);
            detail.setTextColor(muted);
            detail.setMaxLines(2);
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            add(root, detail, 4);
            detail.setOnClickListener(v -> new TransivaAlertDialogBuilder(this)
                    .setTitle(store.optString("name")).setMessage(description).setPositiveButton("Tutup", null).show());
        }
        search = new EditText(this);
        search.setSingleLine();
        search.setTextSize(14);
        search.setTextColor(ink);
        search.setHintTextColor(muted);
        search.setHint("Cari produk di toko ini");
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        search.setMinHeight(dp(44));
        search.setPadding(dp(12), dp(7), dp(12), dp(7));
        search.setBackground(shape(surface, 12));
        if (state != null) search.setText(state.getString("query", ""));
        add(root, search, 6);

        list = new RecyclerView(this);
        GridLayoutManager grid = new GridLayoutManager(this, 1);
        grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) {
                return position >= items.size() ? grid.getSpanCount() : 1;
            }
        });
        list.setLayoutManager(grid);
        list.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int columns = right - left >= dp(600) ? 2 : 1;
            if (grid.getSpanCount() != columns) grid.setSpanCount(columns);
        });
        adapter = new ProductAdapter();
        list.setAdapter(adapter);
        LinearLayout.LayoutParams listSize = new LinearLayout.LayoutParams(-1, 0, 1);
        listSize.topMargin = dp(7);
        root.addView(list, listSize);

        LinearLayout footer = column();
        footer.setPadding(dp(10), dp(6), dp(10), dp(6));
        footer.setBackground(shape(surface, 12));
        summary = text("", 12, true);
        summary.setPadding(0, dp(4), 0, dp(3));
        summary.setOnClickListener(v -> showCart());
        add(footer, summary, 0);
        checkout = new Button(this);
        checkout.setAllCaps(false);
        checkout.setTextColor(Color.WHITE);
        checkout.setBackground(shape(BLUE, 11));
        checkout.setMinHeight(dp(44));
        checkout.setOnClickListener(v -> order());
        add(footer, checkout, 2);
        add(root, footer, 5);
        updateCart();
        root.requestFocus();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                request.cancel();
                loading = true;
                failed = false;
                items.clear();
                positions.clear();
                cursor = "";
                adapter.notifyDataSetChanged();
                main.removeCallbacks(searchChange);
                main.postDelayed(searchChange, 400);
            }
            @Override public void afterTextChanged(Editable e) {}
        });
        startSearch();
    }

    private void startSearch() {
        query = search.getText().toString().trim();
        cursor = "";
        loading = false;
        failed = false;
        items.clear();
        positions.clear();
        list.scrollToPosition(0);
        if (paged) {
            adapter.notifyDataSetChanged();
            load();
        } else {
            String term = query.toLowerCase(Locale.ROOT);
            for (int i = 0; i < legacyProducts.length(); i++) {
                JSONObject row = legacyProducts.optJSONObject(i);
                if (row != null && row.optString("name").toLowerCase(Locale.ROOT).contains(term)) appendProduct(row);
            }
            adapter.notifyDataSetChanged();
        }
    }

    private void load() {
        if (loading) return;
        loading = true;
        failed = false;
        adapter.notifyItemChanged(items.size());
        Uri url = TransShopPageRequest.url("items", category, query, cursor)
                .appendQueryParameter("store", store.optString("id")).build();
        request.load(url, "items", page -> {
            loading = false;
            failed = page == null;
            if (!failed) {
                int first = items.size();
                JSONArray rows = page.optJSONArray("items");
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row == null || !appendProduct(row)) continue;
                    if (cart.containsKey(row.optString("id"))) setQuantity(row, quantity(row));
                }
                cursor = page.optString("next_cursor", "");
                adapter.notifyItemRangeInserted(first, items.size() - first);
                updateCart();
            }
            adapter.notifyItemChanged(items.size());
        });
    }

    private View product(JSONObject item) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(6), dp(8), dp(6));
        row.setBackground(shape(surface, 12));
        ImageView photo = new ImageView(this);
        TransShopImages.load(photo, TransShopImages.product(item));
        photo.setBackground(shape(accent, 8));
        photo.setClipToOutline(true);
        row.addView(photo, new LinearLayout.LayoutParams(dp(51), dp(51)));
        LinearLayout copy = column();
        LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(0, -2, 1);
        fill.setMarginStart(dp(8));
        row.addView(copy, fill);
        add(copy, text(item.optString("name"), 14, true), 0);
        TextView price = text(money(item.optDouble("price",0)), 12, true);
        price.setTextColor(link);
        add(copy, price, 2);
        if (limit(item) == 0) {
            TextView sold = text("Stok habis", 11, false);
            sold.setTextColor(muted);
            add(copy, sold, 2);
        }
        row.setOnClickListener(v -> openProduct(item));
        int selected = quantity(item);
        if (selected > 0) {
            TextView minus = control("−", "Kurangi jumlah");
            row.addView(minus);
            minus.setOnClickListener(v -> change(item, -1));
            TextView count = text(String.valueOf(selected), 13, true);
            count.setGravity(Gravity.CENTER);
            count.setMinWidth(dp(22));
            row.addView(count);
        }
        TextView plus = control("+", "Tambah jumlah");
        row.addView(plus);
        plus.setEnabled(selected < limit(item));
        plus.setAlpha(plus.isEnabled() ? 1f : .45f);
        plus.setOnClickListener(v -> change(item, 1));
        return row;
    }

    private TextView control(String symbol, String meaning) {
        TextView view = text(symbol, 20, true);
        view.setTextColor(link);
        view.setContentDescription(meaning);
        view.setGravity(Gravity.CENTER);
        view.setBackground(shape(accent, 8));
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return view;
    }

    private void openProduct(JSONObject product) {
        pendingProduct = product;
        startActivityForResult(new Intent(this, TransShopProductActivity.class)
                .putExtra("store_json", store.toString())
                .putExtra("product_json", product.toString())
                .putExtra("product_index", indexOf(product.optString("id")))
                .putExtra("selected_quantity", quantity(product)), PRODUCT_REQUEST);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != PRODUCT_REQUEST) return;
        if (result == RESULT_OK && data != null && pendingProduct != null) {
            int index = indexOf(pendingProduct.optString("id"));
            setQuantity(index >= 0 ? items.get(index) : pendingProduct, data.getIntExtra("selected_quantity",0));
            if (index >= 0) adapter.notifyItemChanged(index);
            updateCart();
        }
        pendingProduct = null;
    }

    private boolean appendProduct(JSONObject item) {
        String id = item.optString("id");
        if (id.isEmpty() || positions.containsKey(id)) return false;
        positions.put(id, items.size());
        items.add(item);
        return true;
    }

    private int indexOf(String id) {
        Integer position = positions.get(id);
        return position == null ? -1 : position;
    }

    private int quantity(JSONObject item) {
        JSONObject row = cart.get(item.optString("id"));
        return row == null ? 0 : row.optInt("quantity");
    }

    private void setQuantity(JSONObject item, int count) {
        String id = item.optString("id");
        if (id.isEmpty()) return;
        int qty = Math.max(0, Math.min(limit(item), count));
        if (qty == 0) {
            cart.remove(id);
            return;
        }
        try {
            JSONObject line = new JSONObject().put("id", id).put("name", item.optString("name"))
                    .put("price", item.optDouble("price",0)).put("quantity",qty);
            if (item.has("stock")) line.put("stock",item.opt("stock"));
            cart.put(id, line);
        } catch (JSONException ignored) { }
    }

    private int limit(JSONObject item) {
        return item.isNull("stock") ? 99 : Math.min(99, Math.max(0,item.optInt("stock")));
    }

    private void change(JSONObject item, int amount) {
        setQuantity(item, quantity(item) + amount);
        int position = indexOf(item.optString("id"));
        if (position >= 0) adapter.notifyItemChanged(position);
        updateCart();
    }

    private void updateCart() {
        double total = 0;
        int count = 0;
        for (JSONObject line : cart.values()) {
            count += line.optInt("quantity");
            total += line.optDouble("price",0) * line.optInt("quantity");
        }
        summary.setText(count == 0 ? "Pilih produk untuk dipesan"
                : count + " barang · Estimasi " + money(total) + "  ›\nDibelikan driver · Harga sesuai struk");
        summary.setClickable(count > 0);
        checkout.setEnabled(count > 0);
        checkout.setAlpha(count > 0 ? 1f : .5f);
        checkout.setText(count > 0 ? "Lanjut pemesanan  ›" : "Pilih produk dahulu");
    }

    private void showCart() {
        ArrayList<JSONObject> selected = new ArrayList<>(cart.values());
        String[] labels = new String[selected.size()];
        for (int i = 0; i < labels.length; i++) {
            JSONObject line = selected.get(i);
            labels[i] = line.optInt("quantity") + " × " + line.optString("name");
        }
        new TransivaAlertDialogBuilder(this).setTitle("Daftar belanja")
                .setItems(labels, (dialog, index) -> {
                    JSONObject line = selected.get(index);
                    new TransivaAlertDialogBuilder(this).setTitle(line.optString("name"))
                            .setMessage("Hapus produk ini dari daftar belanja?")
                            .setNegativeButton("Batal", null)
                            .setPositiveButton("Hapus", (confirm, button) -> change(line, -quantity(line))).show();
                }).setNegativeButton("Tutup", null).show();
    }

    private void order() {
        if (cart.isEmpty()) return;
        if (cart.size() > 30) {
            Toast.makeText(this, "Maksimal 30 jenis produk per pesanan.", Toast.LENGTH_LONG).show();
            return;
        }
        StringBuilder note = new StringBuilder("Belanja di ").append(store.optString("name"))
                .append("\nAlamat toko: ").append(store.optString("location"));
        double total = 0;
        for (JSONObject line : cart.values()) {
            int qty = line.optInt("quantity");
            double price = line.optDouble("price",0);
            note.append("\n").append(qty).append("x ").append(line.optString("name")).append(" @ ").append(money(price));
            total += qty * price;
        }
        note.append("\nSubtotal referensi produk: ").append(money(total));
        if (note.length() > 2000) {
            Toast.makeText(this, "Daftar belanja terlalu panjang. Kurangi beberapa produk.", Toast.LENGTH_LONG).show();
            return;
        }
        startActivity(new Intent(this, TransShopLegacyActivity.class)
                .putExtra("transshop_catalog_list", note.toString())
                .putExtra("transshop_store_json", store.toString())
                .putExtra("transshop_cart_json", new JSONArray(cart.values()).toString()));
    }

    private void whatsapp() {
        String phone = store.optString("whatsapp").replaceAll("[^0-9]", "");
        if (phone.startsWith("0")) phone = "62" + phone.substring(1);
        if (phone.matches("[1-9][0-9]{7,14}")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + phone + "?text="
                        + Uri.encode("Halo, saya melihat " + store.optString("name") + " di Transiva TransShop."))));
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(this, "WhatsApp toko belum dapat dibuka.", Toast.LENGTH_SHORT).show();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("cart", new JSONArray(cart.values()).toString());
        if (search != null) state.putString("query", search.getText().toString());
        if (pendingProduct != null) state.putString("pending_product", pendingProduct.toString());
    }

    @Override protected void onDestroy() {
        main.removeCallbacks(searchChange);
        request.close();
        super.onDestroy();
    }

    private final class ProductAdapter extends RecyclerView.Adapter<ProductHolder> {
        @Override public int getItemCount() { return items.size() + 1; }
        @Override public ProductHolder onCreateViewHolder(ViewGroup parent, int type) {
            FrameLayout frame = new FrameLayout(TransShopStoreActivity.this);
            frame.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
            return new ProductHolder(frame);
        }
        @Override public void onBindViewHolder(ProductHolder holder, int position) {
            FrameLayout frame = holder.frame;
            frame.removeAllViews();
            frame.setPadding(0,0,0,dp(6));
            if (position < items.size()) {
                frame.addView(product(items.get(position)),new FrameLayout.LayoutParams(-1,-2));
                return;
            }
            if (!loading && !failed && cursor.isEmpty() && !items.isEmpty()) return;
            TextView status = text(loading ? "Memuat produk…" : failed ? "Produk belum dapat dimuat. Coba lagi"
                    : !cursor.isEmpty() ? "Muat lebih banyak produk" : "Tidak ada produk yang tampil.", 13, true);
            status.setGravity(Gravity.CENTER);
            status.setTextColor(link);
            status.setMinHeight(dp(44));
            if (!loading && (failed || !cursor.isEmpty())) status.setOnClickListener(view -> load());
            frame.addView(status,new FrameLayout.LayoutParams(-1,-2));
        }
    }

    private static final class ProductHolder extends RecyclerView.ViewHolder {
        private final FrameLayout frame;
        ProductHolder(FrameLayout frame) { super(frame); this.frame = frame; }
    }

    private String money(double value) { return "Rp " + String.format(new Locale("id","ID"),"%,.0f",value); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }
    private TextView text(String value, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(ink);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }
    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);
        params.topMargin = dp(margin);
        parent.addView(child, params);
    }
}
