package com.transiva.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;

import org.json.JSONArray;
import org.json.JSONObject;


public final class TransBarberActivity extends CustomerAdaptiveActivity {
    private static final int REQUEST_LOCATION = 701;
    private static final long RECENT_LOCATION_MS = 30 * 60 * 1000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CustomerLifecycleNetworkScope network = new CustomerLifecycleNetworkScope();
    private CancellationTokenSource locationRequest;
    private TransivaGoogleMapView map;
    private TextView status;
    private JSONArray shops = new JSONArray();
    private boolean visible;
    private int requestVersion;
    private double latitude = Double.NaN, longitude = Double.NaN;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        CustomerWindowPolicy.status(getWindow(), 0xff075ec9);
        LinearLayout root = column();
        root.setPadding(0, dp(4), 0, 0);
        root.setBackgroundColor(0xffeef6ff);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), 0, dp(12), dp(4));
        TextView back = text("‹", 30, true);
        back.setContentDescription("Kembali");
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(48)));
        header.addView(text("TransBarber", 23, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView refresh = text("Lokasi saya", 12, true);
        refresh.setGravity(Gravity.CENTER);
        refresh.setPadding(dp(10), 0, dp(10), 0);
        refresh.setBackground(surface(0xffdcecff));
        refresh.setOnClickListener(v -> {
            if (locationAllowed()) locate(true);
            else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION);
        });
        header.addView(refresh, new LinearLayout.LayoutParams(-2, dp(44)));
        root.addView(header);
        status = text("", 13, false);
        status.setPadding(dp(14), dp(4), dp(14), dp(6));
        root.addView(status);
        status.setVisibility(View.GONE);

        map = new TransivaGoogleMapView(this, TransivaGoogleMapView.Mode.TRIP);
        map.enableFullTripGestures();
        root.addView(map, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        map.initialize(state == null ? null : state.getBundle("barber_map"), new TransivaGoogleMapView.Listener() {
            @Override public void onReady(double lat, double lng) { centerMap(); drawMarkers(); }
            @Override public void onCenterChanged(double lat, double lng) { }
        });
        CustomerAppSettings.apply(this);
    }

    private void refreshNearby() {
        JSONObject recent = new SessionManager(this).getLastLocationJson();
        if (System.currentTimeMillis() - recent.optLong("saved_at") <= RECENT_LOCATION_MS
                && valid(recent.optDouble("latitude"), recent.optDouble("longitude"))) {
            load(recent.optDouble("latitude"), recent.optDouble("longitude"));
        } else {
            JSONObject saved = DeliveryAddressGate.point(this);
            if (saved != null && valid(saved.optDouble("lat"), saved.optDouble("lng"))) {
                load(saved.optDouble("lat"), saved.optDouble("lng"));
            } else {
                showStatus("Aktifkan lokasi untuk melihat barbershop di sekitar.", false);
            }
        }
        if (locationAllowed()) locate(false);
    }

    private boolean locationAllowed() {
        return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void locate(boolean explicit) {
        if (locationRequest != null) locationRequest.cancel();
        CancellationTokenSource request = new CancellationTokenSource();
        locationRequest = request;
        if (explicit || !valid(latitude, longitude)) showStatus("Mencari lokasi Anda…", false);
        LocationServices.getFusedLocationProviderClient(this)
                .getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, request.getToken())
                .addOnCompleteListener(this, result -> {
                    if (!visible || locationRequest != request) return;
                    Location location = result.isSuccessful() ? result.getResult() : null;
                    if (location == null || !valid(location.getLatitude(), location.getLongitude())) {
                        boolean hasOrigin = valid(latitude, longitude);
                        if (explicit || !hasOrigin) showStatus(hasOrigin
                                ? "GPS belum tersedia. Hasil mengikuti lokasi tersimpan."
                                : "Lokasi belum ditemukan. Coba lagi.", false);
                        return;
                    }
                    double lat = location.getLatitude(), lng = location.getLongitude();
                    float[] distance = new float[1];
                    if (valid(latitude, longitude)) Location.distanceBetween(latitude, longitude, lat, lng, distance);
                    if (explicit || !valid(latitude, longitude) || distance[0] >= 200) load(lat, lng);
                });
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code != REQUEST_LOCATION) return;
        if (locationAllowed()) locate(true);
        else if (!valid(latitude, longitude)) showStatus("Izinkan akses lokasi untuk melihat barbershop di sekitar.", false);
    }

    private void load(double lat, double lng) {
        latitude = lat;
        longitude = lng;
        centerMap();
        int version = ++requestVersion;
        showStatus("Memuat barbershop di sekitar…", false);
        String url = Uri.parse(ApiConfig.server("getBusinesses.php")).buildUpon()
                .appendQueryParameter("service", "barber").appendQueryParameter("lat", String.valueOf(lat))
                .appendQueryParameter("lng", String.valueOf(lng)).appendQueryParameter("radius_km", "15")
                .appendQueryParameter("limit", "60").build().toString();
        network.execute(() -> {
            JSONArray rows = null;
            try {
                JSONObject response = TransivaHttpRepository.getJsonOnce(this, url, 8500);
                if (response.optBoolean("success")) rows = response.optJSONArray("businesses");
            } catch (Exception ignored) { }
            JSONArray result = rows;
            network.post(main, () -> {
                if (!visible || version != requestVersion) return;
                shops = result == null ? new JSONArray() : result;
                drawMarkers();
                if (result == null) showStatus("Barbershop belum dapat dimuat. Ketuk untuk coba lagi.", true);
                else if (shops.length() == 0) showStatus("Belum ada barbershop terverifikasi dalam 15 km.", false);
                else showStatus("", false);
            });
        }, () -> network.post(main, () -> {
            if (visible && version == requestVersion)
                showStatus("Pencarian belum dapat dimulai. Ketuk untuk coba lagi.", true);
        }));
    }

    private void drawMarkers() {
        if (!map.isReady()) return;
        map.clearPlaces();
        for (int i = 0; i < shops.length(); i++) {
            JSONObject shop = shops.optJSONObject(i);
            if (shop == null) continue;
            map.addMerchantPlace(shop.optDouble("latitude"), shop.optDouble("longitude"),
                    shop.optString("name", "Barbershop"), "TransBarber", "", shop, true);
        }
        map.fitPlaceMarkers();
    }

    private void centerMap() {
        if (map.isReady() && valid(latitude, longitude)) map.moveTo(latitude, longitude, 12.5f);
    }

    private void showStatus(String text, boolean retry) {
        status.setText(text);
        status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        status.setOnClickListener(retry ? v -> load(latitude, longitude) : null);
        status.setClickable(retry);
    }

    private static boolean valid(double lat, double lng) {
        return Double.isFinite(lat) && Double.isFinite(lng) && Math.abs(lat) <= 90
                && Math.abs(lng) <= 180 && (lat != 0 || lng != 0);
    }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private TextView text(String content, int size, boolean bold) {
        TextView label = new TextView(this);
        label.setText(content);
        label.setTextSize(size);
        label.setTextColor(bold ? 0xff13345a : 0xff4f6782);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private GradientDrawable surface(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(13));
        return shape;
    }

    private int dp(float size) { return Math.round(size * getResources().getDisplayMetrics().density); }

    @Override protected void onStart() { super.onStart(); map.onStartMap(); }
    @Override protected void onResume() { super.onResume(); map.onResumeMap(); visible = true; refreshNearby(); }
    @Override protected void onPause() {
        visible = false;
        ++requestVersion;
        if (locationRequest != null) locationRequest.cancel();
        map.onPauseMap();
        super.onPause();
    }
    @Override protected void onStop() { map.onStopMap(); super.onStop(); }
    @Override protected void onDestroy() {
        network.destroy();
        main.removeCallbacksAndMessages(null);
        map.onDestroyMap();
        super.onDestroy();
    }
    @Override public void onLowMemory() { super.onLowMemory(); map.onLowMemoryMap(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        Bundle mapState = new Bundle();
        map.onSaveInstanceStateMap(mapState);
        state.putBundle("barber_map", mapState);
    }
}
