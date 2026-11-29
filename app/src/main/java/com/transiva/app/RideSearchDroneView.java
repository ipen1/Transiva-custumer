package com.transiva.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.model.BitmapDescriptor;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MapStyleOptions;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;

/** The only positions rendered are the pickup and the driver confirmed by the order endpoint. */
final class RideSearchDroneView extends FrameLayout implements CustomerAppSettings.ThemeAware {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable orbitStep = this::orbitPickup;
    private final MapView mapView;
    private final View mapFallback;
    private final PickupRipple ripple;
    private final TextView pickupLabel;
    private ValueAnimator orbitAnimation;
    private float pickupBearing;
    private final boolean car;

    private GoogleMap map;
    private Marker pickupMarker, driverMarker;
    private LatLng pickup, acceptedPosition;
    private boolean loaded, started, resumed, closed, accepted, stopped;
    private Boolean lastDark;
    private int acceptedCardInset;

    RideSearchDroneView(Context context, boolean car) {
        super(context);
        this.car = car;
        setBackgroundColor(0xff091b32);
        CustomerAppSettings.preserveArtwork(this);

        mapView = new MapView(context);
        addView(mapView, new LayoutParams(-1, -1));
        mapFallback = new View(context);
        mapFallback.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff173753, 0xff09192d}));
        addView(mapFallback, new LayoutParams(-1, -1));

        ripple = new PickupRipple(context);
        ripple.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(ripple, new LayoutParams(-1, -1));
        pickupLabel = new TextView(context);
        pickupLabel.setText("Titik jemput");
        pickupLabel.setTextSize(11);
        pickupLabel.setTextColor(0xfff3f7fd);
        pickupLabel.setGravity(Gravity.CENTER);
        pickupLabel.setPadding(dp(8), dp(3), dp(8), dp(3));
        pickupLabel.setBackground(panel(0xee0b1c2d, 0xff39566b, 18));
        pickupLabel.setTranslationY(dp(17));
        pickupLabel.setVisibility(GONE);
        addView(pickupLabel, new LayoutParams(-2, -2, Gravity.CENTER));

        // The map stays readable during the orbit. A short viewport can still scroll the page.
        View mapTouchShield = new View(context);
        mapTouchShield.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        mapTouchShield.setOnTouchListener((view, event) -> true);
        addView(mapTouchShield, new LayoutParams(-1, -1));

        mapView.onCreate(null);
        mapView.getMapAsync(this::mapReady);
    }

    private void mapReady(GoogleMap value) {
        if (closed) return;
        map=value;
        applyStyle(CustomerAppSettings.isDarkMode(getContext()));
        map.getUiSettings().setMapToolbarEnabled(false);
        map.getUiSettings().setCompassEnabled(false);
        map.getUiSettings().setAllGesturesEnabled(false);
        map.getUiSettings().setZoomControlsEnabled(false);
        map.setOnMapLoadedCallback(() -> {
            if (closed) return;
            loaded=true;
            updateFallback();
            if (accepted) renderAccepted();
            else scheduleOrbit(350);
        });
        if (accepted) renderAccepted();
        else placePickup();
    }

    void setOrigin(double latitude,double longitude) {
        if (accepted || !CustomerGeoMath.valid(latitude,longitude)) return;
        LatLng position=new LatLng(latitude,longitude);
        if (position.equals(pickup)) return;
        pickup=position;
        placePickup();
        updateFallback();
        scheduleOrbit(350);
    }

    private void placePickup() {
        if (map==null || pickup==null) return;
        if (pickupMarker==null) {
            pickupMarker=map.addMarker(new MarkerOptions().position(pickup)
                    .anchor(.5f,1f).icon(image(R.drawable.map_pickup_pin,31,42)));
        } else pickupMarker.setPosition(pickup);
        map.moveCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition.Builder()
                .target(pickup).zoom(15.6f).tilt(motionEnabled()?43f:0f).build()));
    }

    private void scheduleOrbit(long delay) {
        main.removeCallbacks(orbitStep);
        if (resumed && loaded && !accepted && !stopped && !closed && pickup!=null && motionEnabled()) {
            main.postDelayed(orbitStep,delay);
        }
    }

    private void orbitPickup() {
        if (map==null || pickup==null || !resumed || accepted || stopped || closed || !motionEnabled()
                || orbitAnimation != null) return;
        ripple.start();
        pickupBearing=map.getCameraPosition().bearing;
        orbitAnimation=ValueAnimator.ofFloat(0f,1f);
        orbitAnimation.setDuration(13000L);
        orbitAnimation.setRepeatCount(ValueAnimator.INFINITE);
        orbitAnimation.setInterpolator(new android.view.animation.LinearInterpolator());
        orbitAnimation.addUpdateListener(frame -> {
            float portion=(float)frame.getAnimatedValue();
            float bearing=(pickupBearing+360f*portion)%360f;
            ripple.invalidate();
            map.moveCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition.Builder()
                    .target(pickup).zoom(15.6f).tilt(43f).bearing(bearing).build()));
        });
        orbitAnimation.start();
    }

    private void stopOrbitAnimation() {
        if (orbitAnimation!=null) {
            orbitAnimation.cancel();
            orbitAnimation=null;
        }
        ripple.stop();
    }

    boolean showAccepted(double lat,double lng) {
        accepted=true;
        setClipToOutline(false);
        setBackgroundColor(0xFF091B32);
        acceptedPosition=CustomerGeoMath.valid(lat,lng)?new LatLng(lat,lng):null;
        stopScanning();
        pickupLabel.setVisibility(GONE);
        renderAccepted();
        return acceptedPosition!=null;
    }

    void setAcceptedCardInset(int inset) {
        acceptedCardInset = inset;
        if (map != null && accepted) map.setPadding(0, 0, 0, acceptedCardInset);
    }

    private void renderAccepted() {
        updateFallback();
        if (map==null || closed || !loaded || !resumed) return;
        map.setPadding(0, 0, 0, acceptedCardInset);
        if (acceptedPosition == null) return;
        if (pickupMarker!=null) pickupMarker.setVisible(false);
        if (driverMarker==null) {
            driverMarker=map.addMarker(new MarkerOptions().position(acceptedPosition)
                    .icon(image(car?R.drawable.map_car_top:R.drawable.map_motor_top,62,62))
                    .anchor(.5f,.5f).zIndex(4));
        }
        CameraPosition closeUp=new CameraPosition.Builder().target(acceptedPosition).zoom(17.8f)
                .tilt(motionEnabled()?45f:0f).bearing(18f).build();
        if (motionEnabled()) map.animateCamera(CameraUpdateFactory.newCameraPosition(closeUp),1050,null);
        else map.moveCamera(CameraUpdateFactory.newCameraPosition(closeUp));
    }

    private void updateFallback() {
        if (!loaded || (pickup==null && acceptedPosition==null)) return;
        mapFallback.setVisibility(GONE);
        pickupLabel.setVisibility(!accepted && pickup != null ? VISIBLE : GONE);
    }

    private boolean motionEnabled() {
        if (Build.VERSION.SDK_INT>=26) return ValueAnimator.areAnimatorsEnabled();
        return Settings.Global.getFloat(getContext().getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0;
    }

    void startMap() {
        if (!started && !closed) {
            started=true;
            mapView.onStart();
        }
    }

    void resumeMap() {
        if (resumed || closed) return;
        resumed=true;
        mapView.onResume();
        if (accepted) renderAccepted();
        else scheduleOrbit(0);
    }

    void pauseMap() {
        if (!resumed) return;
        resumed=false;
        main.removeCallbacks(orbitStep);
        stopOrbitAnimation();
        if (map!=null) map.stopAnimation();
        mapView.onPause();
    }

    void stopMap() {
        if (!started) return;
        started=false;
        mapView.onStop();
    }

    void stopScanning() {
        stopped=true;
        main.removeCallbacks(orbitStep);
        stopOrbitAnimation();
        if (map!=null) map.stopAnimation();
    }

    void resumeScanning() {
        if (accepted || closed) return;
        stopped=false;
        scheduleOrbit(0);
    }

    void lowMemory() {
        if (!closed) mapView.onLowMemory();
    }

    void close() {
        if (closed) return;
        closed=true;
        stopScanning();
        pauseMap();
        stopMap();
        mapView.onDestroy();
        map=null;
    }

    @Override public void onCustomerThemeChanged(boolean dark) {
        if (map!=null && (lastDark==null || lastDark!=dark)) applyStyle(dark);
    }

    private void applyStyle(boolean dark) {
        map.setMapStyle(dark?MapStyleOptions.loadRawResourceStyle(getContext(),R.raw.google_map_dark):null);
        lastDark=dark;
    }

    private BitmapDescriptor image(int resource,int width,int height) {
        int w=dp(width),h=dp(height);
        Bitmap source=BitmapFactory.decodeResource(getResources(),resource);
        if (source==null) return BitmapDescriptorFactory.defaultMarker();
        Bitmap artwork=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        float scale=Math.min((float)w/source.getWidth(),(float)h/source.getHeight());
        float drawWidth=scale*source.getWidth(), drawHeight=scale*source.getHeight();
        new Canvas(artwork).drawBitmap(source,null,new RectF((w-drawWidth)/2,(h-drawHeight)/2,
                (w+drawWidth)/2,(h+drawHeight)/2),new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));
        source.recycle();
        return BitmapDescriptorFactory.fromBitmap(artwork);
    }

    static int rippleAge(long elapsedMs) {
        if (elapsedMs < 0) return -1;
        long phase = elapsedMs % 5000L;
        return phase < 2000L ? -1 : (int) ((phase - 2000L) % 1000L);
    }

    private final class PickupRipple extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long startTime = -1L;

        PickupRipple(Context context) {
            super(context);
        }

        void start() {
            startTime = SystemClock.uptimeMillis();
            invalidate();
        }

        void stop() {
            startTime = -1L;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (startTime < 0) return;
            int age = rippleAge(SystemClock.uptimeMillis() - startTime);
            if (age < 0) return;
            float progress = age / 1000f;
            float eased = 1f - (1f - progress) * (1f - progress);
            float maxRadius = Math.min(dp(92), Math.min(getWidth(), getHeight()) * .34f);
            float radius = dp(12) + (maxRadius - dp(12)) * eased;
            float opacity = Math.min(1f, progress * 10f) * (1f - progress);
            float x = getWidth() / 2f;
            float y = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff22bc9a);
            paint.setAlpha(Math.round(opacity * 36));
            canvas.drawCircle(x, y, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setAlpha(Math.round(opacity * 140));
            canvas.drawCircle(x, y, radius, paint);
        }
    }

    private GradientDrawable panel(int color,int stroke,int radius) {
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);
        shape.setStroke(dp(1),stroke);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int value) {
        return CustomerUiPrimitives.dp(getContext(),value);
    }
}
