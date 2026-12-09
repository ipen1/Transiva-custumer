package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;

/** Small, full-color actions using the same 3D service artwork as the Tiva menu. */
final class TivaActionStyle {
    private TivaActionStyle() {}

    static int art(String service) {
        if ("food".equals(service)) return R.drawable.tiva_service_food_3d;
        if ("ride".equals(service)) return R.drawable.tiva_service_ride_3d;
        if ("shop".equals(service)) return R.drawable.tiva_service_shop_3d;
        if ("send".equals(service)) return R.drawable.tiva_service_send_3d;
        return R.drawable.tiva_ai_avatar;
    }

    static void service(Context host,Button button,String service,boolean primary) {
        int start=0xff284985,end=0xff2864aa;
        if ("food".equals(service)) { start=0xff943b10; end=0xffad4c12; }
        else if ("shop".equals(service)) { start=0xff075945; end=0xff087958; }
        else if ("send".equals(service)) { start=0xff56318b; end=0xff7643a4; }
        else if ("ride".equals(service) || primary) { start=0xff143da2; end=0xff0768c8; }
        apply(host,button,start,end,art(service));
    }

    static void apply(Context host,Button button,int start,int end,int icon) {
        GradientDrawable fill=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{start,end});
        fill.setCornerRadius(dp(host,12));
        fill.setStroke(dp(host,1),0x38ffffff);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x32ffffff),fill,null));
        button.setTextColor(Color.WHITE);
        button.setTextSize(13);
        button.setAllCaps(false);
        button.setMinHeight(dp(host,44));
        button.setMinimumHeight(dp(host,44));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPaddingRelative(dp(host,10),dp(host,5),dp(host,10),dp(host,5));
        if (icon!=0) {
            button.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            button.setCompoundDrawablePadding(dp(host,7));
            button.setCompoundDrawablesRelative(tile(host,icon),null,null,null);
        }
    }

    static Drawable tile(Context host,int icon) {
        GradientDrawable plate=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xaaffffff,0x32ffffff,0x30071745});
        plate.setCornerRadius(dp(host,8));
        plate.setStroke(dp(host,1),0x45ffffff);
        Drawable art=host.getDrawable(icon);
        LayerDrawable tile=new LayerDrawable(new Drawable[]{plate,art});
        tile.setLayerInset(1,dp(host,3),dp(host,3),dp(host,3),dp(host,3));
        tile.setBounds(0,0,dp(host,29),dp(host,29));
        return tile;
    }

    private static int dp(Context host,int value) { return CustomerUiPrimitives.dp(host,value); }
}
