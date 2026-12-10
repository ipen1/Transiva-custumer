package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextPaint;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.widget.RatingBar;
import android.widget.TextView;

final class DriverRatingStars {
    private static final int GOLD = 0xffa46800;
    private static final int GOLD_ON_DARK = 0xffffc64f;
    private static final int EMPTY = 0xff71839b;
    private static final int EMPTY_ON_DARK = 0xffb4c2d4;

    private DriverRatingStars() {}

    static void render(TextView star, boolean filled) {
        star.setText(styled(star, filled ? "★" : "☆", 0, filled ? 1 : 0));
    }

    static CharSequence styled(TextView view, String text, int start, int filled) {
        SpannableString result = new SpannableString(text);
        if (filled > 0) {
            result.setSpan(new RatingGoldSpan(view.getContext()), start, start + filled,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return result;
    }

    static void tint(RatingBar stars) {
        boolean dark = CustomerAppSettings.isDarkMode(stars.getContext());
        ColorStateList empty = ColorStateList.valueOf(dark ? EMPTY_ON_DARK : EMPTY);
        stars.setProgressTintList(ColorStateList.valueOf(dark ? GOLD_ON_DARK : GOLD));
        stars.setSecondaryProgressTintList(empty);
        stars.setProgressBackgroundTintList(empty);
    }

    // Rating marks retain their semantic color when the theme adjusts surrounding text.
    private static final class RatingGoldSpan extends ForegroundColorSpan {
        private final Context context;

        RatingGoldSpan(Context context) {
            super(GOLD);
            this.context = context.getApplicationContext();
        }

        @Override public void updateDrawState(TextPaint paint) {
            paint.setColor(CustomerAppSettings.isDarkMode(context) ? GOLD_ON_DARK : GOLD);
        }
    }
}
