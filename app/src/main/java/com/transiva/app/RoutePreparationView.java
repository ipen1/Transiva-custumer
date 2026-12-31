package com.transiva.app;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Decorative, bounded preparation cue. Never generates a route or blocks checkout. */
final class RoutePreparationView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator animation;
    private float phase;
    RoutePreparationView(Context context){super(context);setClickable(false);setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void start(){
        stop();setVisibility(VISIBLE);
        if(android.os.Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled())return;
        if(android.os.Build.VERSION.SDK_INT<26&&android.provider.Settings.Global.getFloat(getContext().getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)<=0)return;
        animation=ValueAnimator.ofFloat(0,1);animation.setDuration(1450);
        animation.setInterpolator(new LinearInterpolator());animation.setRepeatCount(ValueAnimator.INFINITE);
        animation.addUpdateListener(a->{phase=(float)a.getAnimatedValue();invalidate();});animation.start();
    }
    void stop(){if(animation!=null){animation.cancel();animation=null;}setVisibility(GONE);}
    @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float d=getResources().getDisplayMetrics().density;
        float w=getWidth(),h=getHeight(),cy=h/2f,cx=25*d;
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xEC10283F);
        c.drawRoundRect(0,0,w,h,20*d,20*d,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(d);paint.setColor(0x885BB9FF);
        c.drawRoundRect(d/2,d/2,w-d/2,h-d/2,20*d,20*d,paint);
        paint.setStrokeWidth(2*d);paint.setColor(0x554CD9FF);c.drawCircle(cx,cy,13*d,paint);
        paint.setColor(0xFF91EEFF);paint.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(cx-13*d,cy-13*d,cx+13*d,cy+13*d,phase*360-90,108,false,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xFFC9F5FF);c.drawCircle(cx,cy,3*d,paint);
        paint.setColor(Color.WHITE);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        paint.setTextSize(12*d);c.drawText("Menyiapkan rute",46*d,cy+4*d,paint);
    }
}
