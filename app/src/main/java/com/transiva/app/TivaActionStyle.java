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

    enum Role {
        BACK(0xff354764,0xff506783,R.drawable.ic_smart_home),
        CONTINUE(0xff163b9f,0xff0869cc,R.drawable.ic_food_home_chevron),
        SEND(0xff1544b3,0xff076cc8,R.drawable.ic_nav2_chat),
        CART(0xff075c47,0xff097755,R.drawable.ic_food_cart_premium),
        RESTAURANT(0xff963c13,0xffa75019,R.drawable.tiva_service_food_3d),
        CHAT(0xff50328e,0xff7048a3,R.drawable.ic_nav2_chat),
        SEARCH(0xff214b87,0xff2864aa,R.drawable.ic_smart_search),
        REVIEW(0xff45418c,0xff6159a2,R.drawable.ic_checkout_note),
        CANCEL(0xff9a2635,0xffb43648,R.drawable.ic_checkout_note);

        final int start,end,icon;
        Role(int start,int end,int icon) { this.start=start;this.end=end;this.icon=icon; }

        void style(Context context,Button button) { apply(context,button,start,end,icon); }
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
