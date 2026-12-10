package com.transiva.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.util.WeakHashMap;

/** A square tile uses either finished Home artwork or an inset standard icon. */
final class CustomerServiceArtworkView extends View {
    private static final double TARGET_SOLID_COVERAGE = .53;
    private static final float MAX_VISIBLE_SPAN = .94f;
    // BitmapDrawable instances for the same resource share their underlying bitmap.
    private static final WeakHashMap<Bitmap, VisibleArt> ART_BOUNDS = new WeakHashMap<>();
    private final Drawable artwork;
    private final VisibleArt visibleArt;
    private final int preferred;
    private final boolean fullTile;
    private final float density;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF outer=new RectF();
    private boolean floatingMotion;
    CustomerServiceArtworkView(Context context,int resource,int preferredPixels,boolean fullTile){
        super(context);this.fullTile=fullTile;preferred=preferredPixels;density=getResources().getDisplayMetrics().density;
        artwork=resource==0?null:context.getDrawable(resource).mutate();
        if (fullTile && artwork instanceof BitmapDrawable) {
            BitmapDrawable bitmap = (BitmapDrawable) artwork;
            bitmap.setFilterBitmap(true);
            visibleArt = measureVisibleArt(bitmap.getBitmap());
        } else {
            visibleArt = null;
        }
        CustomerAppSettings.preserveArtwork(this);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    static boolean motionEnabled(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            return android.animation.ValueAnimator.areAnimatorsEnabled();
        }
        return android.provider.Settings.Global.getFloat(context.getContentResolver(),
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
    }

    void enableFloatingMotion() {
        floatingMotion = motionEnabled(getContext());
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int side=preferred;
        if(MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED)side=Math.min(side,MeasureSpec.getSize(widthSpec));
        if(MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED)side=Math.min(side,MeasureSpec.getSize(heightSpec));
        side=Math.max(0,side);setMeasuredDimension(resolveSize(side,widthSpec),resolveSize(side,heightSpec));
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float side=Math.min(getWidth(),getHeight());if(side<=0)return;
        if (fullTile && artwork != null) {
            if (visibleArt == null) {
                artwork.setBounds(0, 0, getWidth(), getHeight());
            } else {
                // Balance the visible silhouette, including its pastel tile, without stretching the artwork.
                float factor = side * visibleArt.scale;
                int left = Math.round(getWidth() / 2f - visibleArt.bounds.exactCenterX() * factor);
                int top = Math.round(getHeight() / 2f - visibleArt.bounds.exactCenterY() * factor);
                artwork.setBounds(left, top, left + Math.round(visibleArt.width * factor),
                        top + Math.round(visibleArt.height * factor));
            }
            if (floatingMotion && getWindowVisibility() == VISIBLE && isShown()
                    && (android.os.Build.VERSION.SDK_INT < 26
                    || android.animation.ValueAnimator.areAnimatorsEnabled())) {
                float phase = (android.os.SystemClock.uptimeMillis() % 3400L) / 3400f;
                float wave = (float) Math.sin(2 * Math.PI * phase);
                int layer = canvas.save();
                canvas.translate(0f, -wave * side * .032f);
                canvas.rotate(wave * 3.2f, getWidth() / 2f, getHeight() / 2f);
                canvas.scale(.94f, .94f, getWidth() / 2f, getHeight() / 2f);
                artwork.draw(canvas);
                canvas.restoreToCount(layer);
                postInvalidateDelayed(32);
            } else {
                artwork.draw(canvas);
            }
            return;
        }
        float stroke=Math.max(1,density),radius=Math.min(12*density,side/5f);
        outer.set(stroke/2,stroke/2,getWidth()-stroke/2,getHeight()-stroke/2);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xfff8fbff);canvas.drawRoundRect(outer,radius,radius,paint);
        if(artwork!=null){
            // At least 0.3 * radius keeps even the square bitmap corners inside the rounded frame.
            int inset=Math.max(1,Math.round(Math.max(2*density,stroke+radius*.3f)));
            int room=Math.max(0,Math.min(getWidth(),getHeight())-2*inset);
            int w=artwork.getIntrinsicWidth(),h=artwork.getIntrinsicHeight();
            if(w<=0||h<=0){w=room;h=room;}
            float scale=w>0&&h>0?Math.min(room/(float)w,room/(float)h):0;
            int width=Math.round(w*scale),height=Math.round(h*scale);
            int left=(getWidth()-width)/2,top=(getHeight()-height)/2;
            artwork.setBounds(left,top,left+width,top+height);artwork.draw(canvas);
        }
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);paint.setColor(0xffc9d9ec);
        canvas.drawRoundRect(outer,radius,radius,paint);
    }

    private static VisibleArt measureVisibleArt(Bitmap bitmap) {
        if (bitmap == null || (android.os.Build.VERSION.SDK_INT >= 26
                && bitmap.getConfig() == Bitmap.Config.HARDWARE)) return null;
        VisibleArt cached = ART_BOUNDS.get(bitmap);
        if (cached != null) return cached;
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int left = width, top = height, right = 0, bottom = 0, solid = 0;
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) {
                // Ignore soft shadows and isolated semi-transparent pixels around the art.
                if ((row[x] >>> 24) < 128) continue;
                solid++;
                left = Math.min(left, x);
                top = Math.min(top, y);
                right = Math.max(right, x + 1);
                bottom = y + 1;
            }
        }
        if (solid == 0) return null;
        Rect bounds = new Rect(left, top, right, bottom);
        float scale = Math.min((float) Math.sqrt(TARGET_SOLID_COVERAGE / solid),
                MAX_VISIBLE_SPAN / Math.max(bounds.width(), bounds.height()));
        VisibleArt result = new VisibleArt(width, height, bounds, scale);
        ART_BOUNDS.put(bitmap, result);
        return result;
    }

    private static final class VisibleArt {
        final int width, height;
        final Rect bounds;
        final float scale;

        VisibleArt(int width, int height, Rect bounds, float scale) {
            this.width = width;
            this.height = height;
            this.bounds = bounds;
            this.scale = scale;
        }
    }
}
