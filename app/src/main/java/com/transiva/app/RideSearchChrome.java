package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The search title and actions stay outside the map to leave the viewport unobstructed. */
final class RideSearchChrome {
    final LinearLayout header, dock;

    RideSearchChrome(Context context, TextView title, TextView subtitle, TextView clock,
                     Button boost, Button cancel, Button game) {
        header = new Panel(context) {
            @Override public void applyPalette(boolean dark) {
                setBackgroundColor(dark ? 0xff0a1728 : 0xfff6f9fd);
                title.setTextColor(dark ? 0xfff3f7fd : 0xff102b4e);
                subtitle.setTextColor(dark ? 0xff9dbad2 : 0xff48627d);
                clock.setTextColor(dark ? 0xfff3f7fd : 0xff102b4e);
                clock.setBackground(shape(context, dark ? 0xff101e30 : 0xffedf4fd,
                        dark ? 0xff39566b : 0xffb9cee6, 24));
                GradientDrawable dot = shape(context, dark ? 0xff659eff : 0xff1b62bc, 0, 5);
                dot.setBounds(0, 0, dp(context, 8), dp(context, 8));
                clock.setCompoundDrawablesRelative(dot, null, null, null);
            }
        };
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(context, 18), dp(context, 12), dp(context, 16), dp(context, 12));

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        header.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        title.setText("Mencari driver");
        title.setTextSize(22);
        title.setGravity(Gravity.START);
        copy.addView(title, new LinearLayout.LayoutParams(-1, -2));
        subtitle.setText("Mencari di sekitar titik jemput");
        subtitle.setTextSize(13);
        subtitle.setGravity(Gravity.START);
        subtitle.setPadding(0, dp(context, 3), 0, 0);
        copy.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));
        clock.setText("01:30");
        clock.setTextSize(14);
        clock.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");
        clock.setPadding(dp(context, 9), dp(context, 5), dp(context, 9), dp(context, 5));
        clock.setCompoundDrawablePadding(dp(context, 6));
        clock.setMaxWidth(dp(context, 116));
        LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(-2, -2);
        clockParams.setMarginStart(dp(context, 10));
        header.addView(clock, clockParams);

        dock = new Panel(context) {
            @Override public void applyPalette(boolean dark) {
                setBackgroundColor(dark ? 0xff0a1728 : 0xfff6f9fd);
                boost.setTextColor(dark ? 0xfff3d38e : 0xff72501c);
                boost.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28d3a652),
                        shape(context, dark ? 0xff111f30 : 0xfffffcf3,
                                dark ? 0xffc5a465 : 0xffa78348, 12), null));
                cancel.setTextColor(dark ? 0xffefadb6 : 0xff9d3147);
                game.setTextColor(dark ? 0xffa4c3df : 0xff174c83);
            }
        };
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 4));
        styleAction(boost, 15);
        dock.addView(boost, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout secondary = new LinearLayout(context);
        styleAction(cancel, 13);
        styleAction(game, 13);
        cancel.setBackground(textAction(context));
        game.setBackground(textAction(context));
        secondary.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1f));
        secondary.addView(game, new LinearLayout.LayoutParams(0, -2, 1f));
        dock.addView(secondary, new LinearLayout.LayoutParams(-1, -2));
        boolean dark = CustomerAppSettings.isDarkMode(context);
        ((Panel) header).onCustomerThemeChanged(dark);
        ((Panel) dock).onCustomerThemeChanged(dark);
    }

    private abstract static class Panel extends LinearLayout implements CustomerAppSettings.ThemeAware {
        private Boolean lastDark;

        Panel(Context context) {
            super(context);
            setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            CustomerAppSettings.preserveArtwork(this);
        }

        @Override public final void onCustomerThemeChanged(boolean dark) {
            if (lastDark != null && lastDark == dark) return;
            lastDark = dark;
            applyPalette(dark);
        }

        abstract void applyPalette(boolean dark);
    }

    private static void styleAction(Button button, int size) {
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(button.getContext(), 48));
        button.setMinimumHeight(dp(button.getContext(), 48));
        button.setPadding(dp(button.getContext(), 6), dp(button.getContext(), 6),
                dp(button.getContext(), 6), dp(button.getContext(), 6));
        button.setTextSize(size);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    private static RippleDrawable textAction(Context context) {
        return new RippleDrawable(ColorStateList.valueOf(0x283f8cdf), null,
                shape(context, 0xffffffff, 0, 10));
    }

    private static GradientDrawable shape(Context context, int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(context, radius));
        if (stroke != 0) shape.setStroke(dp(context, 1), stroke);
        return shape;
    }

    private static int dp(Context context, int value) {
        return CustomerUiPrimitives.dp(context, value);
    }
}
