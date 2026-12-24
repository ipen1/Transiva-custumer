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

/** V8 checkout presentation only. No network, fare, order or trip state ownership. */
final class SmartRidePremiumUi {
    private SmartRidePremiumUi() {}
    private static int dp(Context c,int n){return CustomerUiPrimitives.dp(c,n);}
    static LinearLayout brand(Context c,String name){
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);box.setPadding(dp(c,5),dp(c,3),0,dp(c,3));
        TextView mark=new TextView(c);mark.setText("TRANSIVA");mark.setTextSize(9);
        mark.setTypeface(Typeface.DEFAULT,Typeface.BOLD_ITALIC);mark.setLetterSpacing(.12f);
        DeliveryMapChrome.readableTitle(mark);box.addView(mark);
        TextView service=new TextView(c);service.setText(name);service.setTextSize(22);
        service.setTypeface(Typeface.DEFAULT,Typeface.BOLD);service.setSingleLine(true);
        service.setEllipsize(TextUtils.TruncateAt.END);DeliveryMapChrome.readableTitle(service);
        box.addView(service);return box;
    }
    static void endpoint(TextView view,String label,String address){
        view.setSingleLine(false);view.setMaxLines(3);view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextSize(14);view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        view.setMinHeight(dp(view.getContext(),42));view.setIncludeFontPadding(false);
        SpannableString s=new SpannableString(label+"\n"+address);
        s.setSpan(new RelativeSizeSpan(.74f),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(CustomerAppSettings.isDarkMode(view.getContext())?0xffb7c8de:0xff64748b),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(s);
    }
    static GradientDrawable rounded(Context c,int fill,int border,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(c,radius));
        if(border!=0)d.setStroke(dp(c,1),border);return d;
    }
    static void card(View v){
        Context c=v.getContext();v.setBackground(rounded(c,0xfffcfdff,0xffdce7f3,20));
        v.setElevation(dp(c,3));v.setPadding(dp(c,10),dp(c,8),dp(c,10),dp(c,8));
    }
    static void action(Button b){
        Context c=b.getContext();
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xffeaf3ff,0xffd5e4f7,12),null));
        b.setTextColor(0xff173153);b.setTextSize(12);b.setMinWidth(0);b.setMinimumWidth(0);
        b.setMinHeight(dp(c,42));b.setMinimumHeight(dp(c,42));b.setElevation(0);
        b.setStateListAnimator(null);b.setPadding(dp(c,5),dp(c,3),dp(c,5),dp(c,3));
        b.setMaxLines(2);b.setEllipsize(TextUtils.TruncateAt.END);
    }
    static void stop(Button b){
        action(b);Context c=b.getContext();
        b.setTextColor(0xff075bdd);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b65df),rounded(c,0xfff9fcff,0xff4790ed,22),null));
    }
    static void primary(Button b){
        Context c=b.getContext();GradientDrawable fill=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff0787fa,0xff075adb,0xff073fb8});
        fill.setCornerRadius(dp(c,15));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),fill,null));
        b.setTextColor(Color.WHITE);b.setTextSize(16);b.setAllCaps(false);
        b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));b.setIncludeFontPadding(false);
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
        t.setText(verified?"✓ Tarif terverifikasi":pending?"Menghitung tarif…":"Tarif belum terverifikasi");
        t.setTextColor(verified?0xff177243:CustomerAppSettings.isDarkMode(t.getContext())?0xffb7c8de:0xff64748b);
    }
    static void price(TextView t){
        Context c=t.getContext();t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        t.setTextSize(28);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);t.setIncludeFontPadding(false);
        t.setMinHeight(dp(c,36));
        if(android.os.Build.VERSION.SDK_INT>=26)t.setAutoSizeTextTypeUniformWithConfiguration(10,28,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    }
    /** Responsive split: price and payment on ordinary phones; stack at very narrow widths/font scales. */
    static void split(LinearLayout row,LinearLayout left,LinearLayout right){
        Context c=row.getContext();
        row.removeAllViews();row.setGravity(Gravity.CENTER_VERTICAL);
        boolean stacked=c.getResources().getConfiguration().screenWidthDp<340||
                c.getResources().getConfiguration().fontScale>1.25f;
        row.setOrientation(stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        left.setPadding(dp(c,8),dp(c,2),dp(c,7),dp(c,2));
        left.setBackground(rounded(c,0xfff1f7ff,0,10));
        // Theme manager can recolor this surface and its text normally.
        row.addView(left,stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1.25f));
        LinearLayout.LayoutParams rp=stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1f);
        if(stacked)rp.topMargin=dp(c,5);else rp.leftMargin=dp(c,8);
        row.addView(right,rp);
    }
    static LinearLayout payStack(Context c,Button... buttons){
        LinearLayout p=new LinearLayout(c);p.setOrientation(LinearLayout.VERTICAL);
        for(Button b:buttons){if(b.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)b.getParent()).removeView(b);
            action(b);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            if(p.getChildCount()>0)lp.topMargin=dp(c,5);p.addView(b,lp);}
        return p;
    }
}
