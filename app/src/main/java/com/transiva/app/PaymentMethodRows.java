package com.transiva.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

final class PaymentMethodRows extends ArrayAdapter<String> {
    PaymentMethodRows(Context context) {
        super(context, android.R.layout.simple_list_item_single_choice);
        add("Tunai");
        add("Transiva Pay");
    }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        TextView row = (TextView) super.getView(position, convertView, parent);
        row.setTextSize(14f);
        row.setSingleLine(false);
        row.setMinHeight(dp(row.getContext(), 48));
        decorate(row, position);
        return row;
    }

    static void decorate(TextView view, int kind) {
        Drawable mark = new PaymentMark(kind);
        int size = dp(view.getContext(), 28);
        mark.setBounds(0, 0, size, size);
        view.setCompoundDrawablesRelative(mark, null, null, null);
        view.setCompoundDrawablePadding(dp(view.getContext(), 8));
    }

    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    private static final class PaymentMark extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int kind;
        private int alpha = 255;

        PaymentMark(int kind) { this.kind = kind; }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / 28f, bounds.height() / 28f);
            paint.setColor(kind == 0 ? 0xFFDDF5EA : kind == 1 ? 0xFFDFEBFF : 0xFFF0E8FC);
            paint.setAlpha(alpha);
            canvas.drawRoundRect(0, 0, 28, 28, 8, 8, paint);
            paint.setColor(kind == 0 ? 0xFF0A603F : kind == 1 ? 0xFF114DB0 : 0xFF633398);
            paint.setAlpha(alpha);
            if (kind == 0) {
                paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                paint.setTextSize(12);
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText("Rp", 14, 18, paint);
            } else if (kind == 1) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.7f);
                canvas.drawRoundRect(5.5f, 8, 22.5f, 20, 3, 3, paint);
                canvas.drawRoundRect(16, 12, 22.5f, 16, 1, 1, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                finder(canvas, 6, 6);
                finder(canvas, 16, 6);
                finder(canvas, 6, 16);
                canvas.drawRect(16, 16, 18, 20, paint);
                canvas.drawRect(20, 16, 22, 18, paint);
                canvas.drawRect(19, 20, 22, 22, paint);
            }
            canvas.restoreToCount(save);
        }

        private void finder(Canvas canvas, float x, float y) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.4f);
            canvas.drawRect(x, y, x + 6, y + 6, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(x + 2, y + 2, x + 4, y + 4, paint);
        }

        @Override public void setAlpha(int value) { alpha = value; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
