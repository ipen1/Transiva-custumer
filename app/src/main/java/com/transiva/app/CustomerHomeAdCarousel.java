package com.transiva.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

final class CustomerHomeAdCarousel extends LinearLayout {
    private static final long ROTATE_MS = 5200L;
    private static final long REFRESH_MS = 60000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ViewPager pager;
    private final LinearLayout pagination;
    private final Runnable advance = this::advance;
    private final Runnable reload = this::reload;
    private final java.util.Set<Long> counted = new java.util.HashSet<>();
    private final Runnable measureImpression = this::measureImpression;
    private final android.view.ViewTreeObserver.OnScrollChangedListener onScroll = this::scheduleImpression;
    private List<Banner> visibleBanners = java.util.Collections.emptyList();
    private long lastFetch;
    private CustomerTransportSession bannerOwner;
    private int count;
    private boolean resumed, loading, touching, dragging;
    private String rendered;

    CustomerHomeAdCarousel(Activity host) {
        super(host);
        setOrientation(VERTICAL);
        setVisibility(GONE);
        pager = new ViewPager(host) {
            @Override protected void onMeasure(int width, int height) {
                int bannerWidth = Math.min(MeasureSpec.getSize(width), dp(600));
                super.onMeasure(MeasureSpec.makeMeasureSpec(bannerWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(bannerWidth / 3, MeasureSpec.EXACTLY));
            }
        };
        pager.setBackground(shape(0xffe8f2ff, 13));
        pager.setClipToOutline(true);
        LayoutParams bannerPosition = new LayoutParams(-1, -2);
        bannerPosition.gravity = Gravity.CENTER_HORIZONTAL;
        addView(pager, bannerPosition);
        pagination = new LinearLayout(host);
        pagination.setGravity(Gravity.CENTER);
        addView(pagination, new LayoutParams(-1, dp(12)));
        pager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
            @Override public void onPageSelected(int position) { paintDots(position); scheduleImpression(); }
            @Override public void onPageScrollStateChanged(int state) {
                dragging = state != ViewPager.SCROLL_STATE_IDLE;
                if (!dragging && count > 1) {
                    int page = pager.getCurrentItem();
                    if (page == 0) pager.setCurrentItem(count, false);
                    else if (page == count + 1) pager.setCurrentItem(1, false);
                }
                schedule();
            }
        });
    }

    void resume() {
        resumed = true;
        reload();
        schedule();
    }

    void pause() {
        resumed = false;
        main.removeCallbacks(reload);
        main.removeCallbacks(advance);
        main.removeCallbacks(measureImpression);
    }

    private void reload() {
        main.removeCallbacks(reload);
        if (!resumed) return;
        main.postDelayed(reload, REFRESH_MS);
        if (bannerOwner != null && !bannerOwner.matches(getContext())) {
            bannerOwner = null;
            counted.clear();
            render(new JSONArray());
        }
        if (loading || (bannerOwner != null && android.os.SystemClock.elapsedRealtime() - lastFetch < REFRESH_MS)) return;
        CustomerTransportSession owner = CustomerTransportSession.capture(getContext());
        loading = true;
        TransivaNetworkExecutor.execute(() -> {
            JSONArray response = null;
            try {
                JSONObject data = TransivaHttpRepository.getJsonOnce(getContext(),
                        ApiConfig.server("customer_home_ads.php"), 6000, owner);
                if (data.optBoolean("success")) response = data.optJSONArray("banners");
            } catch (Exception unavailable) {
                // Keep the last successfully loaded carousel while the dashboard is open.
            }
            JSONArray banners = response;
            main.post(() -> {
                loading = false;
                if (resumed && isAttachedToWindow() && owner.matches(getContext()) && banners != null) {
                    bannerOwner = owner;
                    lastFetch = android.os.SystemClock.elapsedRealtime();
                    render(banners);
                }
            });
        }, () -> main.post(() -> loading = false));
    }

    private void render(JSONArray response) {
        String key = response.toString();
        if (key.equals(rendered)) return;
        rendered = key;
        List<Banner> banners = new ArrayList<>();
        for (int i = 0; i < response.length() && banners.size() < 20; i++) {
            JSONObject item = response.optJSONObject(i);
            if (item == null) continue;
            String image = item.optString("image_url");
            String action = item.optString("action_url");
            if (https(image) && https(action)) banners.add(new Banner(item.optLong("id"), item.optString("title"), image, action));
        }
        visibleBanners = banners;
        count = banners.size();
        dragging = false;
        pagination.removeAllViews();
        pagination.setVisibility(count > 1 ? VISIBLE : GONE);
        if (count > 1) {
            for (int i = 0; i < count; i++) {
                View dot = new View(getContext());
                dot.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                LayoutParams size = new LayoutParams(dp(5), dp(5));
                size.setMargins(dp(2), 0, dp(2), 0);
                pagination.addView(dot, size);
            }
        }
        pager.setAdapter(count == 0 ? null : new BannerAdapter(banners));
        if (count > 1) pager.setCurrentItem(1, false);
        setVisibility(count == 0 ? GONE : VISIBLE);
        paintDots(pager.getCurrentItem());
        schedule();
    }

    private final class BannerAdapter extends PagerAdapter {
        private final List<Banner> banners;
        BannerAdapter(List<Banner> banners) { this.banners = banners; }

        @Override public int getCount() { return banners.size() == 1 ? 1 : banners.size() + 2; }
        @Override public boolean isViewFromObject(View view, Object item) { return view == item; }

        @Override public Object instantiateItem(ViewGroup parent, int position) {
            int size = banners.size();
            Banner item = banners.get(size == 1 ? 0 : (position + size - 1) % size);
            FrameLayout card = new FrameLayout(getContext());
            TextView fallback = new TextView(getContext());
            fallback.setText(item.title);
            fallback.setTextColor(0xff204f84);
            fallback.setGravity(Gravity.CENTER);
            fallback.setPadding(dp(38), dp(10), dp(38), dp(10));
            fallback.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(fallback, new FrameLayout.LayoutParams(-1, -1));

            ImageView image = new ImageView(getContext());
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            CustomerAppSettings.preserveArtwork(image);
            RemoteImageLoader.loadCenterCrop(image, item.image, 0);
            card.addView(image, new FrameLayout.LayoutParams(-1, -1));

            TextView badge = new TextView(getContext());
            badge.setText("Iklan");
            badge.setTextSize(10);
            badge.setTextColor(0xffffffff);
            badge.setPadding(dp(7), dp(3), dp(7), dp(3));
            badge.setBackground(shape(0xd91a3758, 8));
            badge.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams badgePosition = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            badgePosition.topMargin = dp(7);
            badgePosition.setMarginEnd(dp(7));
            card.addView(badge, badgePosition);

            card.setContentDescription(item.title.isEmpty() ? "Buka iklan" : "Iklan. " + item.title);
            card.setFocusable(true);
            card.setOnClickListener(v -> { logEvent(item.id, "click"); open(item.action); });
            card.setForeground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
                    new android.graphics.drawable.ColorDrawable(0xffffffff)));
            parent.addView(card);
            return card;
        }
        @Override public void destroyItem(ViewGroup parent, int position, Object item) {
            parent.removeView((View)item);
        }
    }

    private static boolean https(String value) {
        try {
            URI uri = new URI(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (java.net.URISyntaxException invalid) {
            return false;
        }
    }

    private void open(String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            getContext().startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(getContext(), "Link iklan belum bisa dibuka.", Toast.LENGTH_SHORT).show();
        }
    }

    private void paintDots(int page) {
        if (count < 2) return;
        int selected = (page + count - 1) % count;
        for (int i = 0; i < pagination.getChildCount(); i++) {
            View dot = pagination.getChildAt(i);
            LayoutParams lp = (LayoutParams) dot.getLayoutParams();
            lp.width = dp(i == selected ? 13 : 5); dot.setLayoutParams(lp);
            dot.setBackground(shape(i == selected ? 0xff1453c4 : 0xffafc8e8, 5));
        }
    }

    private void advance() {
        if (!canAdvance()) return;
        pager.setCurrentItem(Math.min(pager.getCurrentItem() + 1, count + 1), true);
        schedule();
    }

    private boolean canAdvance() {
        return resumed && count > 1 && isAttachedToWindow() && isShown() && hasWindowFocus()
                && !touching && !dragging
                && (android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled());
    }

    private void schedule() {
        main.removeCallbacks(advance);
        if (canAdvance()) main.postDelayed(advance, ROTATE_MS);
        scheduleImpression();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touching = true;
            schedule();
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touching = false;
            schedule();
        }
        return handled;
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus) touching = false;
        schedule();
    }

    private void scheduleImpression() {
        main.removeCallbacks(measureImpression);
        if (resumed && isShown() && count > 0) main.postDelayed(measureImpression, 750);
    }

    private void measureImpression() {
        android.graphics.Rect area = new android.graphics.Rect();
        if (!resumed || dragging || count == 0 || !hasWindowFocus() || !pager.getGlobalVisibleRect(area)
                || area.height() * 2 < pager.getHeight()) return;
        int position = count == 1 ? 0 : (pager.getCurrentItem() + count - 1) % count;
        long id = visibleBanners.get(position).id;
        if (id > 0 && counted.add(id)) logEvent(id, "impression");
    }

    private void logEvent(long id, String event) {
        CustomerTransportSession owner = bannerOwner;
        if (id <= 0 || owner == null || !owner.matches(getContext())) return;
        TransivaNetworkExecutor.execute(() -> {
            try {
                TransivaHttpRepository.postJson(getContext(), ApiConfig.server("customer_home_ads.php"),
                        new JSONObject().put("ad_id", id).put("event", event), 3500, owner);
            } catch (Exception unavailable) { /* A failed metric must not interrupt navigation. */ }
        }, () -> {});
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnScrollChangedListener(onScroll);
    }

    @Override protected void onDetachedFromWindow() {
        if (getViewTreeObserver().isAlive()) getViewTreeObserver().removeOnScrollChangedListener(onScroll);
        pause();
        super.onDetachedFromWindow();
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(int value) { return CustomerUiPrimitives.dp(getContext(), value); }

    private static final class Banner {
        final long id;
        final String title, image, action;
        Banner(long id, String title, String image, String action) {
            this.id = id;
            this.title = title;
            this.image = image;
            this.action = action;
        }
    }
}
