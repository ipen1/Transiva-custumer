package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** V8.3 Slim Executive checkout presentation only. No network, fare, order or trip state ownership. */
final class SmartRidePremiumUi {
    private SmartRidePremiumUi() {}
    private static int dp(Context c,int n){return CustomerUiPrimitives.dp(c,n);}
    static LinearLayout brand(Context c,String name){
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);box.setPadding(dp(c,4),dp(c,1),0,dp(c,1));
        TextView mark=new TextView(c);mark.setText("TRANSIVA");mark.setTextSize(8);
        mark.setTypeface(Typeface.DEFAULT,Typeface.BOLD_ITALIC);mark.setLetterSpacing(.12f);
        DeliveryMapChrome.readableTitle(mark);
        LinearLayout identity=new LinearLayout(c);identity.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo=new android.widget.ImageView(c);logo.setImageResource(R.drawable.transiva_logo);
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,15),dp(c,10));lp.rightMargin=dp(c,3);
        identity.addView(logo,lp);identity.addView(mark);box.addView(identity);
        TextView service=new TextView(c);service.setText(name);service.setTextSize(19);
        service.setTypeface(Typeface.DEFAULT,Typeface.BOLD);service.setSingleLine(true);
        service.setEllipsize(TextUtils.TruncateAt.END);DeliveryMapChrome.readableTitle(service);
        box.addView(service);return box;
    }
    static void endpoint(TextView view,String label,String address){
        view.setSingleLine(false);view.setMaxLines(2);view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextSize(12.5f);view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        view.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        Context c=view.getContext();
        view.setMinHeight(dp(c,34));view.setMinimumHeight(dp(c,34));view.setIncludeFontPadding(false);
        view.setPaddingRelative(dp(c,1),dp(c,2),dp(c,2),dp(c,2));
        SpannableString s=new SpannableString(label+"\n"+SmartRideDisplayPolicy.address(address));
        s.setSpan(new RelativeSizeSpan(.75f),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(CustomerAppSettings.isDarkMode(view.getContext())?0xffb7c8de:0xff64748b),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(s);
        // A transparent ripple has no tinted destination block behind the text.
        // Endpoint surfaces are set explicitly once in endpointIcon().
    }
    static GradientDrawable rounded(Context c,int fill,int border,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(c,radius));
        if(border!=0)d.setStroke(dp(c,1),border);return d;
    }
    static void card(View v){
        Context c=v.getContext();v.setBackground(rounded(c,0xffffffff,0xffdce7f3,15));
        v.setElevation(dp(c,2));v.setPadding(dp(c,7),dp(c,5),dp(c,7),dp(c,5));
    }
    static void action(Button b){
        Context c=b.getContext();
        b.setBackgroundTintList(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xffeaf3ff,0xffd5e4f7,9),null));
        b.setTextColor(0xff173153);b.setTextSize(11);b.setIncludeFontPadding(false);b.setMinWidth(0);b.setMinimumWidth(0);
        b.setMinHeight(dp(c,38));b.setMinimumHeight(dp(c,38));b.setElevation(0);
        b.setStateListAnimator(null);b.setPadding(dp(c,4),dp(c,2),dp(c,4),dp(c,2));
        b.setMaxLines(2);b.setEllipsize(TextUtils.TruncateAt.END);
    }
    static void stop(Button b){
        action(b);Context c=b.getContext();
        b.setTextColor(0xff075bdd);b.setTextSize(10.5f);b.setMinHeight(dp(c,33));b.setMinimumHeight(dp(c,33));b.setPadding(dp(c,7),dp(c,2),dp(c,7),dp(c,2));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xffffffff,0xff267be7,15),null));
    }
    static void primary(Button b){
        Context c=b.getContext();GradientDrawable fill=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff0787fa,0xff075adb,0xff073fb8});
        fill.setCornerRadius(dp(c,12));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),fill,null));
        b.setTextColor(Color.WHITE);b.setTextSize(14);b.setAllCaps(false);
        b.setMinHeight(dp(c,44));b.setMinimumHeight(dp(c,44));b.setIncludeFontPadding(false);
        b.setPadding(dp(c,10),dp(c,5),dp(c,10),dp(c,5));b.setMaxLines(2);
        Drawable arrow=c.getDrawable(R.drawable.ic_smart_ride_arrow);
        if(arrow!=null){arrow.setBounds(0,0,dp(c,17),dp(c,17));b.setCompoundDrawablesRelative(null,null,arrow,null);}
        b.setCompoundDrawablePadding(dp(c,6));
    }
    static TextView status(Context c){
        TextView t=new TextView(c);t.setTextSize(10);t.setIncludeFontPadding(false);
        t.setPadding(0,dp(c,1),0,0);status(t,false,false);return t;
    }
    static void status(TextView t,boolean verified,boolean pending){
        if(t==null)return;
        t.setText(verified?"Tarif terverifikasi":pending?"Menghitung tarif…":"Tarif belum terverifikasi");
        Drawable shield=verified?glyph(t.getContext(),R.drawable.ic_v81_verified,12,0):null;
        t.setCompoundDrawablesRelative(shield,null,null,null);t.setCompoundDrawablePadding(dp(t.getContext(),4));
        t.setTextColor(CustomerAppSettings.isDarkMode(t.getContext())?0xffb7c8de:verified?0xff52657c:0xff64748b);
    }
    static void price(TextView t){
        Context c=t.getContext();t.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        t.setTextSize(32);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setTextColor(0xff102341);
        t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);t.setIncludeFontPadding(false);
        t.setMinHeight(dp(c,37));t.setMinimumHeight(dp(c,37));
        if(android.os.Build.VERSION.SDK_INT>=26)t.setAutoSizeTextTypeUniformWithConfiguration(12,32,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        else {
            // API 23–25 do not have framework auto-size. Fit the actual live price to its allotted width.
            Runnable fit=()->{
                int width=t.getWidth()-t.getCompoundPaddingLeft()-t.getCompoundPaddingRight();
                if(width<=0)return;
                float scaled=c.getResources().getDisplayMetrics().scaledDensity;
                android.graphics.Paint paint=new android.graphics.Paint(t.getPaint());
                float size=32*scaled;paint.setTextSize(size);
                float measured=paint.measureText(t.getText().toString());
                if(measured>width)size=Math.max(12*scaled,size*width/measured);
                if(Math.abs(t.getTextSize()-size)>.5f)
                    t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);
            };
            t.addOnLayoutChangeListener((v,l,top,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)t.post(fit);});
            t.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence x,int start,int count,int after){}
                public void onTextChanged(CharSequence x,int start,int before,int count){t.post(fit);}
                public void afterTextChanged(android.text.Editable e){}
            });
        }
    }
    /** Executive checkout: controls stacked on the left; trip, verification and live
     * fare stacked on the right. Reparent the real views, never duplicate or change state. */
    static void split(LinearLayout row,LinearLayout info,View fare,LinearLayout controls){
        Context c=row.getContext();
        if(fare.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)fare.getParent()).removeView(fare);
        if(info.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)info.getParent()).removeView(info);
        if(controls.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)controls.getParent()).removeView(controls);
        row.removeAllViews();row.setBaselineAligned(false);row.setGravity(Gravity.CENTER_VERTICAL);
        boolean stack=c.getResources().getConfiguration().screenWidthDp<300||
                c.getResources().getConfiguration().fontScale>1.4f;
        row.setOrientation(stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        info.setPadding(0,0,0,0);
        info.setBackgroundColor(Color.TRANSPARENT);
        // WRAP_CONTENT aligns the verification icon with the label rather than leaving
        // the icon stranded at the opposite edge of a full-width TextView.
        for(int i=0;i<info.getChildCount();i++){
            View child=info.getChildAt(i);
            if(child instanceof TextView){
                TextView line=(TextView)child;
                line.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                line.setIncludeFontPadding(false);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
                lp.gravity=Gravity.END;line.setLayoutParams(lp);
            }
        }
        LinearLayout right=new LinearLayout(c);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        right.setPadding(dp(c,5),dp(c,1),dp(c,1),dp(c,1));
        right.addView(info,new LinearLayout.LayoutParams(-1,-2));
        fare.setPadding(0,0,0,0);
        right.addView(fare,new LinearLayout.LayoutParams(-1,-2));
        row.addView(controls,stack?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1f));
        // Bounded decorative accent; never consumes the remaining viewport height.
        View accent=new View(c);accent.setBackground(rounded(c,0xff0878f5,0,3));
        if(!stack){
            LinearLayout.LayoutParams separator=new LinearLayout.LayoutParams(dp(c,3),dp(c,65));
            separator.setMargins(dp(c,7),dp(c,3),dp(c,4),dp(c,3));
            row.addView(accent,separator);
        }
        LinearLayout.LayoutParams rp=stack?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1.04f);
        if(stack)rp.topMargin=dp(c,4);
        row.addView(right,rp);
    }
    private static Drawable glyph(Context c,int res,int size,int tint){
        Drawable d=c.getDrawable(res);if(d==null)return null;d=d.mutate();
        d.setBounds(0,0,dp(c,size),dp(c,size));if(tint!=0)d.setTint(tint);return d;
    }
    static void endpointIcon(TextView v,boolean pickup){
        Drawable end=v.getCompoundDrawablesRelative()[2];
        v.setBackgroundTintList(null);
        v.setBackground(new RippleDrawable(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_pressed},new int[]{}},
                new int[]{0x180b65df,0x00000000}),null,rounded(v.getContext(),Color.WHITE,0,8)));
        v.setCompoundDrawablesRelative(glyph(v.getContext(),pickup?R.drawable.ic_v81_pickup:R.drawable.ic_v81_destination,18,0),null,end,null);
        v.setCompoundDrawablePadding(dp(v.getContext(),5));
    }
    static void payment(Button b,boolean wallet){
        Context c=b.getContext();action(b);
        b.setMinHeight(dp(c,35));b.setMinimumHeight(dp(c,35));
        b.setPadding(dp(c,6),dp(c,2),dp(c,6),dp(c,2));
        b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setCompoundDrawablePadding(dp(c,4));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xfff9fbfd,0xffdce5ef,9),null));
        if(wallet)b.setCompoundDrawablesRelative(glyph(c,R.drawable.ic_nav2_wallet,16,0xff0865e5),null,glyph(c,R.drawable.ic_v81_chevron,13,0),null);
    }
    static void points(Button b,int balance,boolean active){
        if(b==null)return;
        Context c=b.getContext();
        b.setText(balance>=0?"Poin "+java.text.NumberFormat.getIntegerInstance(new java.util.Locale("id","ID")).format(balance):"Poin");
        b.setCompoundDrawablesRelative(glyph(c,R.drawable.ic_v81_coins,16,0),null,
                glyph(c,active?R.drawable.ic_v81_switch_on:R.drawable.ic_v81_switch_off,23,0),null);
        b.setContentDescription((balance>=0?balance+" poin":"Saldo poin belum tersedia")+". "+(active?"Mode poin aktif, ketuk untuk menonaktifkan":"Ketuk untuk memakai poin"));
    }
    static boolean motionAllowed(Context c){
        return android.os.Build.VERSION.SDK_INT>=26?android.animation.ValueAnimator.areAnimatorsEnabled():
                android.provider.Settings.Global.getFloat(c.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f;
    }
    static LinearLayout payStack(Context c,Button... buttons){
        LinearLayout p=new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setGravity(Gravity.CENTER_VERTICAL);p.setBaselineAligned(false);
        for(Button b:buttons){
            if(b.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)b.getParent()).removeView(b);
            payment(b,p.getChildCount()==0);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            if(p.getChildCount()>0)lp.topMargin=dp(c,4);
            p.addView(b,lp);
        }
        return p;
    }
}
