package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.Button;

/** Shared role colors for Trans Simpel point actions and map markers. */
enum TivaPointStyle {
    PICKUP(0xFF056449, 0xFF08785B),
    STOP(0xFF80400C, 0xFFA1530B),
    DELIVERY(0xFF1740A3, 0xFF175CC9);

    final int start, accent;

    TivaPointStyle(int start, int accent) {
        this.start = start;
        this.accent = accent;
    }

    static TivaPointStyle forKind(String kind) {
        if ("stop".equals(kind)) return STOP;
        if ("delivery".equals(kind)) return DELIVERY;
        return PICKUP;
    }

    void apply(Context context, Button button) {
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{start, accent});
        fill.setCornerRadius(CustomerUiPrimitives.dp(context, 13));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35FFFFFF), fill, null));
        button.setTextColor(Color.WHITE);
        button.setTextSize(14);
        button.setMinHeight(CustomerUiPrimitives.dp(context, 44));
        button.setMinimumHeight(CustomerUiPrimitives.dp(context, 44));
    }
}
