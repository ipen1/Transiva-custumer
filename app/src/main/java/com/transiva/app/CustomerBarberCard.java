package com.transiva.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;

final class CustomerBarberCard {
    private CustomerBarberCard() {}

    static void show(Context context, String name, JSONObject shop, boolean contact) {
        boolean dark = CustomerAppSettings.isDarkMode(context);
        int heading = dark ? 0xfffbf3ff : 0xff321362;
        int secondary = dark ? 0xffe2d1f8 : 0xff5d427a;
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(context,14), dp(context,12), dp(context,14), dp(context,12));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xff37204d,0xff201632} : new int[]{0xfffcf8ff,0xffeee2ff});
        background.setCornerRadius(dp(context,20));
        background.setStroke(dp(context,1), dark ? 0xff7653a6 : 0xffc4a2fb);
        panel.setBackground(background);

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView pin = new ImageView(context);
        pin.setImageResource(R.drawable.map_merchant_barber);
        header.addView(pin, new LinearLayout.LayoutParams(dp(context,28), dp(context,37)));
        LinearLayout identity = new LinearLayout(context);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setPaddingRelative(dp(context,9), 0, dp(context,4), 0);
        double km = shop.optDouble("distance_km");
        identity.addView(text(context, Double.isFinite(km)
                ? String.format(new Locale("id","ID"), "TransBarber · %.1f km", km)
                : "TransBarber", 11, secondary, true));
        identity.addView(text(context, name, 16, heading, true));
        header.addView(identity, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = text(context, "×", 22, heading, true);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Tutup");
        close.setOnClickListener(v -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(context,44), dp(context,44)));
        panel.addView(header);
        String bio = shop.isNull("bio") ? "" : shop.optString("bio").trim();
        if (!bio.isEmpty()) {
            TextView description = text(context, bio, 13, secondary, false);
            LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-1, -2);
            space.topMargin = dp(context,7);
            panel.addView(description, space);
        }
        if (contact) {
            LinearLayout offers = new LinearLayout(context);
            offers.setOrientation(LinearLayout.VERTICAL);
            panel.addView(offers);
            int id = shop.optInt("id");
            CustomerLifecycleNetworkScope scope = new CustomerLifecycleNetworkScope();
            dialog.setOnDismissListener(d -> scope.destroy());
            scope.execute(() -> {
                try {
                    JSONObject profile = TransivaHttpRepository.getJsonOnce(context,
                            TransBarberProfileActivity.url("profile",id),7000);
                    scope.post(new android.os.Handler(android.os.Looper.getMainLooper()), () -> {
                        JSONObject info=profile.optJSONObject("shop");
                        if(info!=null) offers.addView(text(context,info.optInt("review_count")>0
                                ? String.format(new Locale("id","ID"),"★ %.1f",info.optDouble("rating"))
                                : "Belum ada ulasan",12,heading,true));
                        org.json.JSONArray list=profile.optJSONArray("packages");
                        if(list==null)return;
                        for(int i=0;i<Math.min(2,list.length());i++){
                            JSONObject item=list.optJSONObject(i);
                            if(item!=null)offers.addView(text(context,item.optString("name")+" · "
                                    +TransBarberProfileActivity.price(item.optInt("total")),13,secondary,true));
                        }
                    });
                } catch(Exception ignored) {}
            });
            TextView action = text(context, "Lihat detail", 13, Color.WHITE, true);
            action.setGravity(Gravity.CENTER);
            action.setMinHeight(dp(context,44));
            GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xff5924a7,0xff6933c5});
            fill.setCornerRadius(dp(context,12));
            action.setBackground(fill);
            action.setOnClickListener(v -> { dialog.dismiss(); CustomerMerchantShortcut.openBarber(context,id); });
            LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-1, -2);
            space.topMargin = dp(context,10);
            panel.addView(action, space);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.addView(panel);
        dialog.setContentView(scroll);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int available = context.getResources().getDisplayMetrics().widthPixels - dp(context,32);
            dialog.getWindow().setLayout(Math.min(available, dp(context,330)), -2);
        }
    }

    private static TextView text(Context context, String label, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
