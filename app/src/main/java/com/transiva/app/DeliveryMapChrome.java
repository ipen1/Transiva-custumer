package com.transiva.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.core.graphics.Insets;

/** Shared full-map layout for delivery booking, without owning order or selection state. */
final class DeliveryMapChrome {
    // Local callback instead of java.util.function.BooleanSupplier (introduced in API 24).
    // Java 8 lambda desugaring supports this interface on the Direct flavor's API 23.
    interface CheckoutState { boolean isCheckout(); }

    private final Activity host;
    private final FrameLayout page;
    private final View header, dock, shade, gps;
    private final TransivaGoogleMapView map;
    private final CheckoutState checkout;
    private boolean searching, disposed;
    private View fitControl;
    private int lastLeft=-1,lastTop=-1,lastBottom=-1;

    DeliveryMapChrome(Activity host, FrameLayout page, View mapBox, View header, View dock,
                      TransivaGoogleMapView map, View gps, CheckoutState checkout) {
        this.host=host; this.page=page; this.header=header; this.dock=dock;
        this.map=map; this.gps=gps; this.checkout=checkout;
        detach(mapBox); detach(header); detach(dock);
        page.addView(mapBox,0,new FrameLayout.LayoutParams(-1,-1));
        shade=new View(host);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xC8092039,0x66092039,Color.TRANSPARENT}));
        shade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        CustomerAppSettings.preserveArtwork(shade);
        page.addView(shade,1,new FrameLayout.LayoutParams(-1,dp(110),Gravity.TOP));
        page.addView(header,position(Gravity.TOP|Gravity.LEFT));
        page.addView(dock,position(Gravity.BOTTOM|Gravity.LEFT));
        dock.setElevation(dp(5)); header.setElevation(dp(6));
        page.setFocusableInTouchMode(true);
        CustomerWindowPolicy.setDeliveryFloatingMap(host.getWindow(),true,this::refresh);
        View.OnLayoutChangeListener changed=(v,l,t,r,b,ol,ot,or,ob)->refresh();
        page.addOnLayoutChangeListener(changed);
        header.addOnLayoutChangeListener(changed);
        dock.addOnLayoutChangeListener(changed);
        page.post(this::refresh);
    }
    private static void detach(View v) {
        if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
    }
    private FrameLayout.LayoutParams position(int gravity){
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-1,-2,gravity);
        p.setMargins(dp(10),dp(6),dp(10),dp(8));return p;
    }
    private int dp(int n){return CustomerUiPrimitives.dp(host,n);}
    void setSearching(boolean value){searching=value;refresh();}
    void setFitControl(View control){fitControl=control;refresh();}
    void onStageChanged(){refresh();}

    void dispose(){disposed=true;CustomerWindowPolicy.setDeliveryFloatingMap(host.getWindow(),false,null);}
    private void refresh(){
        if(disposed||page.getWidth()==0||page.getHeight()==0)return;
        int width=page.getWidth(),height=page.getHeight();
        Insets bars=CustomerWindowPolicy.floatingRideBars(host.getWindow());
        boolean wide=width>=dp(520)&&(width>height||width>=dp(700));
        int panel=wide?Math.min(dp(420),width*44/100):-1;
        boolean hide=searching && height<dp(440);
        if(dock.getVisibility()!=(hide?View.GONE:View.VISIBLE))dock.setVisibility(hide?View.GONE:View.VISIBLE);
        int tm=bars.top+dp(5),bm=bars.bottom+dp(8);
        boolean opposite=wide&&!hide&&header.getHeight()+dock.getHeight()+tm+bm+dp(8)>height;
        FrameLayout.LayoutParams h=(FrameLayout.LayoutParams)header.getLayoutParams();
        if(h.width!=panel||h.topMargin!=tm){h.width=panel;h.topMargin=tm;header.setLayoutParams(h);}
        FrameLayout.LayoutParams d=(FrameLayout.LayoutParams)dock.getLayoutParams();
        int gravity=Gravity.BOTTOM|(opposite?Gravity.RIGHT:Gravity.LEFT);
        if(d.width!=panel||d.bottomMargin!=bm||d.gravity!=gravity){d.width=panel;d.bottomMargin=bm;d.gravity=gravity;dock.setLayoutParams(d);}
        FrameLayout.LayoutParams s=(FrameLayout.LayoutParams)shade.getLayoutParams();
        int shadeW=wide?panel+dp(20):-1,shadeH=bars.top+dp(96);
        if(s.width!=shadeW||s.height!=shadeH){s.width=shadeW;s.height=shadeH;shade.setLayoutParams(s);}
        int left=wide?panel+dp(18):0;
        int top=wide?bars.top:header.getHeight()+tm+dp(6);
        int bottom=hide||wide&&!opposite?bars.bottom:dock.getHeight()+bm+dp(6);
        if(lastLeft!=left||lastTop!=top||lastBottom!=bottom){
            lastLeft=left;lastTop=top;lastBottom=bottom;
            map.setFloatingRideInsets(left,top,bottom);
            if(checkout.isCheckout()&&!searching)map.post(()->{if(!disposed&&checkout.isCheckout()&&!searching)map.fitAll();});
        }
        FrameLayout.LayoutParams g=(FrameLayout.LayoutParams)gps.getLayoutParams();
        int gb=Math.max(bars.bottom,bottom)+dp(8);
        boolean showFit=fitControl!=null&&!hide&&checkout.isCheckout();
        if(fitControl!=null){
            fitControl.setVisibility(showFit?View.VISIBLE:View.GONE);
            FrameLayout.LayoutParams f=(FrameLayout.LayoutParams)fitControl.getLayoutParams();
            if(f.bottomMargin!=gb){f.bottomMargin=gb;fitControl.setLayoutParams(f);}
        }
        if(showFit)gb+=dp(50);
        if(g.bottomMargin!=gb){g.bottomMargin=gb;gps.setLayoutParams(g);}
        gps.setVisibility(hide?View.GONE:View.VISIBLE);
    }
    static void surface(Activity host,View v){
        GradientDrawable fill=new GradientDrawable();
        fill.setColor(0xF7FFFFFF);fill.setCornerRadius(CustomerUiPrimitives.dp(host,18));
        fill.setStroke(CustomerUiPrimitives.dp(host,1),0xFFD7E6F8);
        v.setBackground(fill);
    }
    static void glass(Activity host,View v){
        GradientDrawable fill=new GradientDrawable();
        fill.setColor(0xB8112B46);fill.setCornerRadius(CustomerUiPrimitives.dp(host,24));
        fill.setStroke(CustomerUiPrimitives.dp(host,1),0x55FFFFFF);
        v.setBackground(fill);CustomerAppSettings.preserveArtwork(v);
    }
    static void animateIn(View v){
        if(android.os.Build.VERSION.SDK_INT>=26&&!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        v.setPivotX(0);v.setPivotY(0);v.setAlpha(.55f);v.setTranslationY(-8);v.setScaleX(.97f);
        v.animate().alpha(1).translationY(0).scaleX(1).setDuration(210)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
}
