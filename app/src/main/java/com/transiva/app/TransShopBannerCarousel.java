package com.transiva.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

final class TransShopBannerCarousel extends LinearLayout {
    private static final int[] ART = {R.drawable.transshop_banner_nearby,
            R.drawable.transshop_banner_store,R.drawable.transshop_banner_products};
    private static final String[] LABELS = {"Belanja dari toko sekitar. Pilih kategori dan temukan produkmu.",
            "Toko dekat, belanja mudah. Jelajahi produk dari toko terdaftar.",
            "Banyak pilihan, dekat rumah. Temukan kebutuhanmu di toko sekitar."};
    private static final int DELAY_MS = 4800;
    private final ViewPager pager;
    private final View[] dots = new View[ART.length];
    private final Runnable advance = this::advance;
    private boolean touching;
    private boolean dragging;

    TransShopBannerCarousel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        pager = new ViewPager(context) {
            @Override protected void onMeasure(int width, int height) {
                int pixels = MeasureSpec.getSize(width);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(Math.round(pixels / 3f), MeasureSpec.EXACTLY));
            }
        };
        pager.setBackground(shape(Color.TRANSPARENT, 14));
        pager.setClipToOutline(true);
        pager.setAdapter(new PagerAdapter() {
            @Override public int getCount() { return ART.length + 2; }
            @Override public boolean isViewFromObject(View view, Object item) { return view == item; }
            @Override public Object instantiateItem(ViewGroup parent, int position) {
                int index = bannerIndex(position);
                ImageView image = new ImageView(context);
                image.setScaleType(ImageView.ScaleType.FIT_XY);
                image.setImageResource(ART[index]);
                image.setContentDescription(LABELS[index]);
                CustomerAppSettings.preserveArtwork(image);
                parent.addView(image);
                return image;
            }
            @Override public void destroyItem(ViewGroup parent, int position, Object item) {
                parent.removeView((View)item);
            }
        });
        addView(pager, new LayoutParams(-1,-2));
        LinearLayout pagination = new LinearLayout(context);
        pagination.setGravity(Gravity.CENTER);
        addView(pagination,new LayoutParams(-1,dp(18)));
        for (int i=0;i<dots.length;i++) {
            View dot=new View(context);
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams params=new LayoutParams(dp(5),dp(5));
            params.setMargins(dp(2),0,dp(2),0);
            pagination.addView(dot,params);
            dots[i]=dot;
        }
        pager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
            @Override public void onPageSelected(int position) { paintDots(position); }
            @Override public void onPageScrollStateChanged(int state) {
                dragging=state!=ViewPager.SCROLL_STATE_IDLE;
                if (!dragging) {
                    int page=pager.getCurrentItem();
                    if (page==0) pager.setCurrentItem(ART.length,false);
                    else if (page==ART.length+1) pager.setCurrentItem(1,false);
                }
                schedule();
            }
        });
        pager.setCurrentItem(1,false);
        paintDots(1);
    }

    private int bannerIndex(int page) { return (page+ART.length-1)%ART.length; }
    private void paintDots(int page) {
        for (int i=0;i<dots.length;i++)
            dots[i].setBackground(shape(i==bannerIndex(page)?0xff0c6cea:0xffa3bedc,6));
    }
    private void advance() {
        if (!canAdvance()) return;
        int page=pager.getCurrentItem();
        if (page==ART.length+1) page=1;
        pager.setCurrentItem(page+1,true);
        schedule();
    }
    private boolean canAdvance() {
        return isAttachedToWindow() && hasWindowFocus() && isShown() && !touching && !dragging
                && (android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled());
    }
    private void schedule() {
        removeCallbacks(advance);
        if (canAdvance()) postDelayed(advance,DELAY_MS);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action=event.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) { touching=true; schedule(); }
        boolean handled=super.dispatchTouchEvent(event);
        if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) { touching=false; schedule(); }
        return handled;
    }
    @Override public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus);schedule(); }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow();schedule(); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(advance);super.onDetachedFromWindow(); }
    private GradientDrawable shape(int color,int radius) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
}
