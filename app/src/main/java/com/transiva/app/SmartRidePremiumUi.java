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

/** V8.1 checkout presentation only. No network, fare, order or trip state ownership. */
final class SmartRidePremiumUi {
    private SmartRidePremiumUi() {}
    private static int dp(Context c,int n){return CustomerUiPrimitives.dp(c,n);}
    static LinearLayout brand(Context c,String name){
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);box.setPadding(dp(c,5),dp(c,2),0,dp(c,2));
        TextView mark=new TextView(c);mark.setText("TRANSIVA");mark.setTextSize(9);
        mark.setTypeface(Typeface.DEFAULT,Typeface.BOLD_ITALIC);mark.setLetterSpacing(.12f);
        DeliveryMapChrome.readableTitle(mark);
        LinearLayout identity=new LinearLayout(c);identity.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo=new android.widget.ImageView(c);logo.setImageResource(R.drawable.transiva_logo);
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,17),dp(c,12));lp.rightMargin=dp(c,3);
        identity.addView(logo,lp);identity.addView(mark);box.addView(identity);
        TextView service=new TextView(c);service.setText(name);service.setTextSize(22);
        service.setTypeface(Typeface.DEFAULT,Typeface.BOLD);service.setSingleLine(true);
        service.setEllipsize(TextUtils.TruncateAt.END);DeliveryMapChrome.readableTitle(service);
        box.addView(service);return box;
    }
    static void endpoint(TextView view,String label,String address){
        view.setSingleLine(false);view.setMaxLines(2);view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextSize(14);view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        view.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        view.setMinHeight(dp(view.getContext(),42));view.setIncludeFontPadding(false);
        SpannableString s=new SpannableString(label+"\n"+SmartRideDisplayPolicy.address(address));
        s.setSpan(new RelativeSizeSpan(.74f),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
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
        Context c=v.getContext();v.setBackground(rounded(c,0xffffffff,0xffdce7f3,20));
        v.setElevation(dp(c,3));v.setPadding(dp(c,10),dp(c,8),dp(c,10),dp(c,8));
    }
    static void action(Button b){
        Context c=b.getContext();
        b.setBackgroundTintList(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xffe6f1ff,0xffd5e4f7,12),null));
        b.setTextColor(0xff173153);b.setTextSize(12);b.setMinWidth(0);b.setMinimumWidth(0);
        b.setMinHeight(dp(c,42));b.setMinimumHeight(dp(c,42));b.setElevation(0);
        b.setStateListAnimator(null);b.setPadding(dp(c,5),dp(c,3),dp(c,5),dp(c,3));
        b.setMaxLines(2);b.setEllipsize(TextUtils.TruncateAt.END);
    }
    static void stop(Button b){
        action(b);Context c=b.getContext();
        b.setTextColor(0xff075bdd);b.setPadding(dp(c,10),dp(c,4),dp(c,10),dp(c,4));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xffffffff,0xff267be7,22),null));
    }
    static void primary(Button b){
        Context c=b.getContext();GradientDrawable fill=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff0787fa,0xff075adb,0xff073fb8});
        fill.setCornerRadius(dp(c,15));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),fill,null));
        b.setTextColor(Color.WHITE);b.setTextSize(16);b.setAllCaps(false);
        b.setMinHeight(dp(c,49));b.setMinimumHeight(dp(c,49));b.setIncludeFontPadding(false);
        b.setPadding(dp(c,12),dp(c,8),dp(c,12),dp(c,8));b.setMaxLines(2);
        Drawable arrow=c.getDrawable(R.drawable.ic_smart_ride_arrow);
        if(arrow!=null){arrow.setBounds(0,0,dp(c,19),dp(c,19));b.setCompoundDrawablesRelative(null,null,arrow,null);}
        b.setCompoundDrawablePadding(dp(c,6));
    }
    static TextView status(Context c){
        TextView t=new TextView(c);t.setTextSize(10);t.setIncludeFontPadding(false);
        t.setPadding(0,dp(c,3),0,dp(c,2));status(t,false,false);return t;
    }
    static void status(TextView t,boolean verified,boolean pending){
        if(t==null)return;
        t.setText(verified?"Tarif terverifikasi":pending?"Menghitung tarif…":"Tarif belum terverifikasi");
        Drawable shield=verified?glyph(t.getContext(),R.drawable.ic_v81_verified,14,0):null;
        t.setCompoundDrawablesRelative(shield,null,null,null);t.setCompoundDrawablePadding(dp(t.getContext(),4));
        t.setTextColor(CustomerAppSettings.isDarkMode(t.getContext())?0xffb7c8de:verified?0xff52657c:0xff64748b);
    }
    static void price(TextView t){
        Context c=t.getContext();t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        t.setTextSize(29);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);t.setIncludeFontPadding(false);
        t.setMinHeight(dp(c,36));
        if(android.os.Build.VERSION.SDK_INT>=26)t.setAutoSizeTextTypeUniformWithConfiguration(11,29,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    }
    /** Responsive split: price and payment on ordinary phones; stack at very narrow widths/font scales. */
    static void split(LinearLayout row,LinearLayout left,LinearLayout right){
        Context c=row.getContext();
        row.removeAllViews();row.setGravity(Gravity.CENTER_VERTICAL);
        boolean stacked=c.getResources().getConfiguration().screenWidthDp<340||
                c.getResources().getConfiguration().fontScale>1.25f;
        row.setOrientation(stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        left.setPadding(dp(c,9),dp(c,3),dp(c,5),dp(c,3));
        left.setBackgroundColor(Color.TRANSPARENT);
        // The blue accent is a separate measured view; it never shortens price text.
        LinearLayout farePanel=new LinearLayout(c);
        farePanel.setGravity(Gravity.CENTER_VERTICAL);
        View accent=new View(c);accent.setBackground(rounded(c,0xff0878f5,0,4));
        farePanel.addView(accent,new LinearLayout.LayoutParams(dp(c,4),dp(c,64)));
        farePanel.addView(left,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(farePanel,stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1.22f));
        LinearLayout.LayoutParams rp=stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1f);
        if(stacked)rp.topMargin=dp(c,5);else rp.leftMargin=dp(c,8);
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
        v.setCompoundDrawablesRelative(glyph(v.getContext(),pickup?R.drawable.ic_v81_pickup:R.drawable.ic_v81_destination,21,0),null,end,null);
        v.setCompoundDrawablePadding(dp(v.getContext(),7));
    }
    static void payment(Button b,boolean wallet){
        Context c=b.getContext();action(b);b.setPadding(dp(c,9),dp(c,4),dp(c,9),dp(c,4));
        b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setCompoundDrawablePadding(dp(c,4));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xfff9fbfd,0xffdce5ef,13),null));
        if(wallet)b.setCompoundDrawablesRelative(glyph(c,R.drawable.ic_nav2_wallet,19,0xff0865e5),null,glyph(c,R.drawable.ic_v81_chevron,16,0),null);
    }
    static void points(Button b,int balance,boolean active){
        if(b==null)return;
        Context c=b.getContext();
        b.setText(balance>=0?"Poin "+java.text.NumberFormat.getIntegerInstance(new java.util.Locale("id","ID")).format(balance):"Poin");
        b.setCompoundDrawablesRelative(glyph(c,R.drawable.ic_v81_coins,19,0),null,
                glyph(c,active?R.drawable.ic_v81_switch_on:R.drawable.ic_v81_switch_off,27,0),null);
        b.setContentDescription((balance>=0?balance+" poin":"Saldo poin belum tersedia")+". "+(active?"Mode poin aktif, ketuk untuk menonaktifkan":"Ketuk untuk memakai poin"));
    }
    static boolean motionAllowed(Context c){
        return android.os.Build.VERSION.SDK_INT>=26?android.animation.ValueAnimator.areAnimatorsEnabled():
                android.provider.Settings.Global.getFloat(c.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f;
    }
    static LinearLayout payStack(Context c,Button... buttons){
        LinearLayout p=new LinearLayout(c);p.setOrientation(LinearLayout.VERTICAL);
        for(Button b:buttons){if(b.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)b.getParent()).removeView(b);
            payment(b,p.getChildCount()==0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            if(p.getChildCount()>0)lp.topMargin=dp(c,5);p.addView(b,lp);}
        return p;
    }
}
