package com.transiva.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.Marker;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Renders a single selected merchant above its pin without dimming the map. */
final class CustomerMerchantPopup {
    interface MapProvider {
        GoogleMap currentMap();
    }

    private final FrameLayout map;
    private final Context context;
    private final MapProvider mapProvider;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout card;
    private Marker selected;
    private CustomerLifecycleNetworkScope request;
    private int accent;
    private boolean dark;

    CustomerMerchantPopup(FrameLayout map, MapProvider mapProvider) {
        this.map = map;
        this.context = map.getContext();
        this.mapProvider = mapProvider;
        map.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) { dismiss(); }
        });
    }

    void show(Marker marker, String name, String type, JSONObject merchant, boolean directory) {
        dismiss();
        selected = marker;
        dark = CustomerAppSettings.isDarkMode(context);
        int resource = CustomerMerchantMarker.resource(type);
        boolean barber = resource == R.drawable.map_merchant_barber;
        boolean food = resource == R.drawable.map_merchant_food;
        accent = barber ? 0xff6927bc : food ? 0xffa4430f : 0xff154fbb;
        int tint = barber ? 0xfff4eaff : food ? 0xffffefdc : 0xffeaf3ff;

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(11), dp(8), dp(11), dp(9));
        card.setElevation(dp(10));
        card.setClickable(true);
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xff26213a, 0xff191c2b} : new int[]{Color.WHITE, tint});
        surface.setCornerRadius(dp(15));
        surface.setStroke(dp(1), dark ? 0xff796997 : tint);
        card.setBackground(surface);
        card.addView(label(CustomerMerchantMarker.title(type, type), 10, true, true));
        TextView title = label(name, 15, true, false);
        title.setMaxLines(2);
        card.addView(title);
        String bio = merchant.isNull("bio") ? "" : merchant.optString("bio").trim();
        if (!bio.isEmpty()) {
            TextView description = label(bio, 11, false, false);
            description.setMaxLines(2);
            card.addView(description);
        }
        if (barber && directory) {
            LinearLayout offers = new LinearLayout(context);
            offers.setOrientation(LinearLayout.VERTICAL);
            card.addView(offers);
            loadOffers(offers, merchant.optInt("id"));
        }
        TextView action = label("Lihat detail  ›", 12, true, false);
        action.setTextColor(Color.WHITE);
        action.setGravity(Gravity.CENTER);
        action.setMinHeight(dp(44));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(accent);
        fill.setCornerRadius(dp(9));
        action.setBackground(fill);
        action.setOnClickListener(view -> {
            dismiss();
            CustomerMerchantShortcut.open(context, name, type, merchant.optInt("id"));
        });
        LinearLayout.LayoutParams actionSize = new LinearLayout.LayoutParams(-1, -2);
        actionSize.topMargin = dp(6);
        card.addView(action, actionSize);

        LinearLayout panel = card;
        int width = Math.min(dp(directory ? 222 : 176), Math.max(dp(96), map.getWidth() - dp(16)));
        panel.setAlpha(0f);
        map.addView(panel, new FrameLayout.LayoutParams(width, -2));
        panel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> position());
        panel.post(() -> {
            if (card != panel) return;
            position();
            panel.setPivotX(panel.getWidth() / 2f);
            panel.setPivotY(panel.getHeight());
            boolean animate = android.os.Build.VERSION.SDK_INT < 26
                    || android.animation.ValueAnimator.areAnimatorsEnabled();
            if (!animate) {
                panel.setAlpha(1f);
                return;
            }
            panel.setScaleX(.91f);
            panel.setScaleY(.91f);
            panel.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
        });
    }

    void position() {
        GoogleMap google = mapProvider.currentMap();
        if (card == null || google == null || selected == null) return;
        Point p = google.getProjection().toScreenLocation(selected.getPosition());
        boolean visible = p.x >= 0 && p.x <= map.getWidth() && p.y >= 0 && p.y <= map.getHeight();
        card.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        if (!visible) return;
        int space = dp(8);
        float above = p.y - dp(45) - card.getHeight();
        float y = above >= space ? above : p.y + dp(6);
        card.setTranslationX(Math.max(space, Math.min(p.x - card.getWidth() / 2f,
                map.getWidth() - card.getWidth() - space)));
        card.setTranslationY(Math.max(space, Math.min(y, map.getHeight() - card.getHeight() - space)));
    }

    void dismiss() {
        if (request != null) request.destroy();
        request = null;
        if (card != null) {
            card.animate().cancel();
            map.removeView(card);
        }
        card = null;
        selected = null;
    }

    private void loadOffers(LinearLayout offers, int outlet) {
        CustomerLifecycleNetworkScope scope = new CustomerLifecycleNetworkScope();
        request = scope;
        scope.execute(() -> {
            try {
                JSONObject data = TransivaHttpRepository.getJsonOnce(context,
                        TransBarberProfileActivity.url("profile", outlet), 7000);
                scope.post(main, () -> {
                    if (scope != request) return;
                    JSONObject profile = data.optJSONObject("shop");
                    if (profile != null && profile.optInt("review_count") > 0) {
                        offers.addView(label(String.format(new Locale("id", "ID"), "★ %.1f",
                                profile.optDouble("rating")), 11, true, true));
                    }
                    JSONArray packages = data.optJSONArray("packages");
                    for (int i=0; packages != null && i<Math.min(2, packages.length()); i++) {
                        JSONObject item = packages.optJSONObject(i);
                        if (item != null) offers.addView(label(item.optString("name") + " · "
                                + TransBarberProfileActivity.price(item.optInt("total")), 11, false, false));
                    }
                });
            } catch (Exception ignored) {}
        });
    }

    private TextView label(String value, int size, boolean bold, boolean category) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextColor(dark ? (category ? 0xffe4ceff : 0xfff8f5ff) : (category ? accent : 0xff202035));
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
