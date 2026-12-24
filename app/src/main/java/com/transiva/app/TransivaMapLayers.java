package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;

import com.google.android.gms.maps.GoogleMap;

final class TransivaMapLayers {
    private static final String BUTTON = "transiva_map_layers";
    private TransivaMapLayers() {}

    static void install(FrameLayout host, GoogleMap map) {
        install(host,map,false);
    }

    static void install(FrameLayout host, GoogleMap map, boolean defaultSatellite) {
        install(host,map,defaultSatellite,null);
    }

    static void install(FrameLayout host, GoogleMap map, boolean defaultSatellite, Runnable onLayerChanged) {
        Context context = host.getContext();
        SharedPreferences preferences = context.getSharedPreferences("transiva_map_layers", Context.MODE_PRIVATE);
        boolean dark = CustomerAppSettings.isDarkMode(context);
        boolean satellite = preferences.getBoolean("satellite_v51", false);
        apply(context, map, dark, satellite);

        View existing = host.findViewWithTag(BUTTON);
        if (existing != null) host.removeView(existing);
        ImageButton button = new ImageButton(context);
        button.setTag(BUTTON);
        button.setImageResource(R.drawable.ic_map_layers);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setImageTintList(ColorStateList.valueOf(dark ? 0xffe8f2ff : 0xff164676));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(dark ? 0xff142337 : 0xffffffff);
        surface.setCornerRadius(dp(context, 14));
        surface.setStroke(dp(context, 1), dark ? 0xff46627c : 0xffcedeed);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x406799ea), surface, null));
        button.setElevation(dp(context, 5));
        describe(button, satellite);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(context, 48), dp(context, 48),
                Gravity.TOP | Gravity.END);
        params.topMargin = dp(context, 10);
        params.setMarginEnd(dp(context, 10));
        host.addView(button, params);
        PremiumBuildingTiles.installAttribution(host, map);
        // Screens with their own camera-idle callbacks call cameraIdle inside those callbacks.
        map.setOnCameraIdleListener(()->PremiumMapStyle.cameraIdle(context,map,CustomerAppSettings.isDarkMode(context)));
        map.setOnPoiClickListener(place -> {
            if (place.name != null && !place.name.trim().isEmpty()) {
                android.widget.Toast.makeText(context, place.name, android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        button.setOnLongClickListener(v -> {
            boolean cloud = PremiumMapStyle.cloud(context);
            String[] items = cloud
                    ? new String[]{"Standar Premium", "Satelit"}
                    : new String[]{"Bangunan 3D (Default)", "Standar Premium (2D)", "Satelit"};
            int checked = map.getMapType() == GoogleMap.MAP_TYPE_HYBRID ? items.length - 1
                    : (!cloud && !PremiumMapStyle.buildings3d(context) ? 1 : 0);
            new android.app.AlertDialog.Builder(context).setTitle("Tampilan peta")
                    .setSingleChoiceItems(items, checked, (dialog, which) -> {
                        dialog.dismiss();
                        boolean next = which == items.length - 1;
                        if (!cloud && !next) PremiumMapStyle.setBuildings3d(context, which == 0);
                        apply(context, map, CustomerAppSettings.isDarkMode(context), next);
                        preferences.edit().putBoolean("satellite_v51", next).apply();
                        describe(button, next);
                        PremiumBuildingTiles.installAttribution(host, map);
                        if (onLayerChanged != null) onLayerChanged.run();
                    }).setNeutralButton(PremiumBuildingTiles.adaptiveEnabled(context) ? "Detail: ON" : "Detail: OFF", (dialog, which) -> {
                        PremiumBuildingTiles.toggleAdaptive(context);
                        apply(context,map,CustomerAppSettings.isDarkMode(context),map.getMapType()==GoogleMap.MAP_TYPE_HYBRID);
                        PremiumBuildingTiles.installAttribution(host,map);
                    }).setNegativeButton("Tutup", null).show();
            return true;
        });
        button.setOnClickListener(v -> {
            boolean next = map.getMapType() != GoogleMap.MAP_TYPE_HYBRID;
            apply(context, map, CustomerAppSettings.isDarkMode(context), next);
            preferences.edit().putBoolean("satellite_v51", next).apply();
            describe(button, next);
            PremiumBuildingTiles.installAttribution(host, map);
            if(onLayerChanged!=null)onLayerChanged.run();
        });
    }

    static void apply(Context context, GoogleMap map, boolean dark, boolean satellite) {
        int target=satellite?GoogleMap.MAP_TYPE_HYBRID:GoogleMap.MAP_TYPE_NORMAL;
        // Tile style only. Do not reset camera or remove polylines.
        if(map.getMapType()!=target)map.setMapType(target);
        PremiumMapStyle.apply(context, map, dark);
    }

    static void positionFloatingRide(FrameLayout host, int top) {
        View button=host.findViewWithTag(BUTTON);
        if(button==null)return;
        FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)button.getLayoutParams();
        int size=dp(host.getContext(),44);
        int margin=top+dp(host.getContext(),8);
        if(params.width!=size || params.height!=size){
            boolean dark=CustomerAppSettings.isDarkMode(host.getContext());
            GradientDrawable glass=new GradientDrawable();
            glass.setColor(dark?0xee142337:0xeeffffff);
            glass.setCornerRadius(dp(host.getContext(),11));
            glass.setStroke(dp(host.getContext(),1),dark?0xff46627c:0xffdce6f4);
            button.setBackground(new android.graphics.drawable.InsetDrawable(
                    new RippleDrawable(ColorStateList.valueOf(0x306799ea),glass,null),dp(host.getContext(),2)));
            button.setStateListAnimator(null);
            button.setElevation(dp(host.getContext(),1));
            button.setTranslationZ(0);
        }
        if(params.width!=size || params.height!=size || params.topMargin!=margin){
            params.width=size;params.height=size;params.topMargin=margin;
            button.setLayoutParams(params);
        }
        PremiumBuildingTiles.positionAttribution(host);
    }

    static void placeAboveTripCenter(FrameLayout host) {
        View button = host.findViewWithTag(BUTTON);
        if (button == null) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) button.getLayoutParams();
        params.gravity = Gravity.BOTTOM | Gravity.END;
        params.topMargin = 0;
        params.bottomMargin = dp(host.getContext(), 66);
        button.setLayoutParams(params);
        PremiumBuildingTiles.positionAttribution(host);
    }

    private static void describe(ImageButton button, boolean satellite) {
        button.setSelected(satellite);
        String label = satellite ? "Tampilkan peta standar; tahan untuk pilihan" : "Tampilkan peta satelit; tahan untuk pilihan";
        button.setContentDescription(label);
        if (android.os.Build.VERSION.SDK_INT >= 26) button.setTooltipText(label);
    }

    private static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }
}
