package com.transiva.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class TransShopCategoriesActivity extends CustomerAdaptiveActivity {
    static final String CATEGORY = "transshop_category";
    static final String FROM_CATALOG = "from_transshop_catalog";
    static final String RETAIL = "retail";
    private static final int BLUE = 0xff0c6cea;
    private static final String[] CODES = {"fashion", "beauty", RETAIL, "elektronik", "otomotif", "atk", "sport", "kesehatan"};
    private static final String[] LABELS = {"Fashion", "Beauty", "Retail", "Elektronik", "Otomotif", "ATK", "Sport", "Kesehatan"};
    private static final String[] SUBTITLES = {"Pakaian & sepatu", "Rias & perawatan", "Kebutuhan harian",
            "Gawai & aksesori", "Suku cadang & aksesori", "Alat tulis & kantor", "Perlengkapan olahraga", "Perlengkapan kesehatan"};
    private static final int[] ART = {R.drawable.transshop_fashion, R.drawable.transshop_beauty,
            R.drawable.transshop_retail, R.drawable.transshop_elektronik, R.drawable.transshop_otomotif,
            R.drawable.transshop_atk, R.drawable.transshop_sport, R.drawable.transshop_kesehatan};
    private boolean dark;

    static String label(String code) {
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(code)) return LABELS[i];
        return "";
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        CustomerWindowPolicy.status(getWindow(), dark ? 0xff102d5c : BLUE);
        CustomerWindowPolicy.navigation(getWindow(), 0xff05101d);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(dark ? 0xff0c182a : 0xffeef6ff);
        scroll.setFillViewport(true);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(8), dp(16), dp(20));
        FrameLayout center = new FrameLayout(this) {
            @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
                super.onSizeChanged(w, h, oldW, oldH);
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) page.getLayoutParams();
                int width = Math.min(w, dp(620));
                if (params.width != width) {
                    params.width = width;
                    page.setLayoutParams(params);
                }
            }
        };
        center.addView(page, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        scroll.addView(center);
        setContentView(scroll);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 31, true, dark ? 0xffeaf4ff : 0xff143459);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(text("Toko Terdaftar", 21, true, dark ? 0xffeaf4ff : 0xff143459),
                new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(header);
        page.addView(new TransShopBannerCarousel(this), new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < CODES.length; i += 4) {
            LinearLayout row = new LinearLayout(this);
            LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, -2);
            line.topMargin = dp(7);
            page.addView(row, line);
            for (int column = 0; column < 4; column++) {
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1);
                if (column != 0) cell.setMarginStart(dp(4));
                row.addView(tile(i + column), cell);
            }
        }

        // Keep registered stores with uncategorized products reachable through the full catalog.
        TextView allStores = text("Lihat semua toko  ›", 14, true, dark ? 0xff8dc4ff : BLUE);
        allStores.setMinHeight(dp(48));
        allStores.setGravity(Gravity.CENTER);
        allStores.setBackground(shape(dark ? 0xff162741 : Color.WHITE, 14));
        allStores.setForeground(new RippleDrawable(ColorStateList.valueOf(0x250c6cea),
                null, shape(Color.WHITE, 14)));
        allStores.setFocusable(true);
        allStores.setOnClickListener(v -> openCatalog(null));
        LinearLayout.LayoutParams allStoresParams = new LinearLayout.LayoutParams(-1, -2);
        allStoresParams.topMargin = dp(12);
        page.addView(allStores, allStoresParams);
    }

    private void openCatalog(String category) {
        if (getIntent().getBooleanExtra(FROM_CATALOG, false)) {
            Intent result = new Intent().putExtra(CATEGORY, category);
            setResult(RESULT_OK, result);
            finish();
        } else {
            startActivity(new Intent(this, TransShopCatalogActivity.class).putExtra(CATEGORY, category));
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }
    }

    private View tile(int index) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        card.setPadding(0, dp(3), 0, dp(5));
        card.setForeground(new RippleDrawable(ColorStateList.valueOf(0x250c6cea), null, shape(Color.WHITE, 12)));
        card.setFocusable(true);
        card.setContentDescription(LABELS[index] + ", " + SUBTITLES[index]);
        card.setOnClickListener(v -> openCatalog(CODES[index]));

        CustomerServiceArtworkView icon = new CustomerServiceArtworkView(this, ART[index], dp(70), true);
        card.addView(icon, new LinearLayout.LayoutParams(-2, -2));
        TextView title = text(LABELS[index], 12, true, dark ? 0xffeaf4ff : 0xff143459);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(3), 0, 0);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(title, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(radius));
        return result;
    }

    private TextView text(String value, int size, boolean bold, int color) {
        TextView result = new TextView(this);
        result.setText(value);
        result.setTextSize(size);
        result.setTextColor(color);
        if (bold) result.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return result;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
