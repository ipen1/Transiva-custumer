package com.transiva.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;

import com.google.android.gms.maps.CameraUpdate;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.MapsInitializer;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.model.BitmapDescriptor;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/**
 * Native Google Maps renderer shared by TransRide, TransCar and CustomerTrip.
 * Routing remains on Transiva's existing OSRM engine (StableRouteEngine).
 */
public final class TransivaGoogleMapView extends FrameLayout implements OnMapReadyCallback, CustomerAppSettings.ThemeAware {

    public interface Listener {
        void onReady(double lat, double lng);
        void onCenterChanged(double lat, double lng);
    }

    public interface GestureListener {
        void onGestureStart();
        void onGestureEnd();
    }

    public interface CenterActionListener {
        void onCenterAction();
    }

    public enum Mode { PICKER, TRIP }

    private final MapView nativeMapView;
    private final Mode mode;
    private final List<Marker> placeMarkers = new ArrayList<>();
    private MerchantMapClusters merchantClusters;
    private final List<Marker> driverMarkers = new ArrayList<>();
    private final Map<String,RideNearbyMarker> rideNearbyMarkers=new HashMap<>();
    private final List<Polyline> rideAccessLines=new ArrayList<>();
    private final List<Polyline> rideExtraRoads=new ArrayList<>();
    private final List<Polyline> rideExtraCasings=new ArrayList<>();
    private final List<Polyline> rideApproximateLines=new ArrayList<>();
    private String rideRouteKey="";
    private static final int RIDE_PIN_SIZE_DP=44;
    private final List<Marker> waypointMarkers = new ArrayList<>();
    private final List<Marker> directionMarkers = new ArrayList<>();
    private final Object directionTag = new Object();
    private final ImageView centerPin;
    private View pinShadow;
    private boolean droppingPin;
    private boolean pickerResumed;
    private ValueAnimator pinHover;
    private ValueAnimator pinLanding;
    private Runnable restorePickerGestures;
    private View landingRing;
    private final TextView centerAction;
    private boolean externalPickerAction;
    private final TextView centerLocationCard;
    private final android.view.View focusShade;
    private final TextView networkBadge;
    private final TransivaNetworkMonitor.Listener networkListener;

    private GoogleMap googleMap;
    private LocalRoadOverlayV2 localRoadOverlay;private String localRoadProfile="";
    public void setLocalRoadProfile(String profile){String next=profile==null?"":profile;if(next.equals(localRoadProfile))return;localRoadProfile=next;if(localRoadOverlay!=null)localRoadOverlay.refresh();}
    private LatLng startupCenter;
    private float startupZoom = 17f;
    private Listener listener;
    private GestureListener gestureListener;
    private boolean fullTripGestures;
    private CenterActionListener centerActionListener;
    private Marker pickupMarker;
    private int merchantPickupResource;
    private Marker deliveryMarker;
    private Marker tripDriverMarker;
    private Polyline routePolyline;
    private final List<Polyline> catalogPreviewLines=new ArrayList<>();
    private CustomerMerchantPopup merchantPopup;
    private Polyline checkoutCasing;
    private CheckoutRouteAnimation checkoutAnimation;
    private RoutePreparationView routePreparation;
    private final Runnable preparationTimeout=this::endRoutePreparation;
    void beginRoutePreparation(){
        if(mapDestroyed||mode!=Mode.PICKER||!pickerResumed||!isReady()||!checkoutAnimationsEnabled())return;
        endRoutePreparation();
        cancelCheckoutAnimation(true);
        List<Marker> markers=new ArrayList<>();
        if(pickupMarker!=null)markers.add(pickupMarker);
        markers.addAll(waypointMarkers);
        if(deliveryMarker!=null)markers.add(deliveryMarker);
        if(markers.isEmpty())return;
        routePreparation=new RoutePreparationView(googleMap,markers,getResources().getDisplayMetrics().density,routeVisualTier());
        routePreparation.start();
        removeCallbacks(preparationTimeout);postDelayed(preparationTimeout,35000L);
    }
    void endRoutePreparation(){
        removeCallbacks(preparationTimeout);
        if(routePreparation!=null){routePreparation.stop();routePreparation=null;}
    }
    private String checkoutGeometry = "";
    private String presentedCheckout = "";
    private boolean ready;
    private String selectionMode = "pickup";
    private ValueAnimator driverAnimator;
    private boolean pickerVisible = true, tripDriverCar;
    private String waypointSignature = "";
    private boolean userCameraGesture;
    private long lastDriverFrameAt;
    private boolean numberedRideStops;
    private boolean floatingRideChrome;
    private int floatingLeft, floatingTop, floatingBottom;
    private float floatingPinX, floatingPinY;

    /** Transport-only chrome: keep the camera target, picker pin and route inside the unobscured viewport. */
    void enableFloatingRideChrome() {
        floatingRideChrome = true;
        setClipToOutline(false);
        if(centerPin!=null){
            LayoutParams pin=(LayoutParams)centerPin.getLayoutParams();
            pin.width=dp(shopDeliveryClick!=null?SHOP_PIN_WIDTH_DP:RIDE_PIN_SIZE_DP);
            pin.height=dp(shopDeliveryClick!=null?SHOP_PIN_HEIGHT_DP:RIDE_PIN_SIZE_DP);
            centerPin.setLayoutParams(pin);
        }
    }

    private View floatingHeaderShade;
    void setFloatingHeaderShade(View shade){
        floatingHeaderShade=shade;
        syncFloatingHeaderShade();
    }
    private void onVisualMapLayerChanged(){
        // Preserve the exact quoted geometry and complete any entrance
        // animation. Never invoke pricing, route search, or fit camera here.
        cancelCheckoutAnimation(false);
        syncFloatingHeaderShade();
        applyCheckoutRouteColors();
        if(localRoadOverlay!=null)localRoadOverlay.redrawForLayer();
    }
    private void syncFloatingHeaderShade(){
        if(!floatingRideChrome||floatingHeaderShade==null||googleMap==null)return;
        boolean satellite=googleMap.getMapType()==GoogleMap.MAP_TYPE_HYBRID;
        floatingHeaderShade.setBackground(DeliveryMapChrome.headerShade(satellite));
    }

    void setFloatingRideInsets(int left, int top, int bottom) {
        if (!floatingRideChrome) return;
        floatingLeft = Math.max(0,left);
        floatingTop = Math.max(0,top);
        floatingBottom = Math.max(0,bottom);
        applyFloatingRideInsets();
    }

    private int appliedPaddingLeft=-1, appliedPaddingTop=-1, appliedPaddingBottom=-1;

    private void applyFloatingRideInsets() {
        if (!floatingRideChrome || getWidth()<=0 || getHeight()<=0) return;
        // IME and split screen can transiently make the viewport very short.
        int left = Math.min(floatingLeft, Math.max(0,getWidth()-dp(100)));
        int available = Math.max(0,getHeight()-dp(96));
        int top = Math.min(floatingTop,available);
        int bottom = Math.min(floatingBottom,Math.max(0,available-top));
        float nextX=left/2f, nextY=(top-bottom)/2f;
        if(floatingPinX!=nextX || floatingPinY!=nextY){
            cancelPinMotion();
            floatingPinX=nextX; floatingPinY=nextY;
            if(centerPin!=null){
                centerPin.setTranslationX(nextX);
                centerPin.setTranslationY(pinGround()-dp(floatingRideChrome?2:9));
            }
            if(pinShadow!=null){pinShadow.setTranslationX(nextX);pinShadow.setTranslationY(nextY);}
            if(landingRing!=null){landingRing.setTranslationX(nextX);landingRing.setTranslationY(nextY);}
            refreshPinHover();
        }
        if(googleMap!=null && (appliedPaddingLeft!=left || appliedPaddingTop!=top || appliedPaddingBottom!=bottom)) {
            googleMap.setPadding(left,top,0,bottom);
            appliedPaddingLeft=left; appliedPaddingTop=top; appliedPaddingBottom=bottom;
        }
        TransivaMapLayers.positionFloatingRide(this,top);
        LayoutParams badge=(LayoutParams)networkBadge.getLayoutParams();
        int badgeTop=top+dp(6);
        if(badge.topMargin!=badgeTop || badge.leftMargin!=left){
            badge.topMargin=badgeTop;badge.leftMargin=left;
            networkBadge.setLayoutParams(badge);
        }
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        if(floatingRideChrome) post(this::applyFloatingRideInsets);
    }

    private int routeViewportWidth(){return floatingRideChrome?Math.max(0,getWidth()-floatingLeft):getWidth();}
    private int routeViewportHeight(){return floatingRideChrome?Math.max(0,getHeight()-floatingTop-floatingBottom):getHeight();}
    private CameraUpdate transportBounds(LatLngBounds bounds,int width,int height,int padding){
        return floatingRideChrome ? CameraUpdateFactory.newLatLngBounds(bounds,padding)
                : CameraUpdateFactory.newLatLngBounds(bounds,width,height,padding);
    }
    private final Map<String, BitmapDescriptor> iconCache =
            new java.util.LinkedHashMap<String,BitmapDescriptor>(32,.75f,true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String,BitmapDescriptor> eldest) {
                    return size()>CustomerVisualPerformanceV90.markerCacheLimit(Runtime.getRuntime().maxMemory());
                }
            };
    private boolean mapDestroyed;

    private static final int PICKER_PIN_WIDTH_DP = 42;
    private static final int PICKER_PIN_HEIGHT_DP = 54;
    private static final int SHOP_PIN_WIDTH_DP = 30;
    private static final int SHOP_PIN_HEIGHT_DP = 39;
    private static final int SHOP_PICKER_ACTION_HEIGHT_DP = 44;

    private static final LatLng DEFAULT_CENTER = new LatLng(-0.018137, 120.087380);

    public TransivaGoogleMapView(Context context, Mode mode) {
        super(context);
        CustomerAppSettings.preserveArtwork(this);
        this.mode = mode;
        setClipToOutline(true);
        // Clip Google Maps itself to the same rounded container. This prevents
        // map tiles from bleeding through the rounded border on some GPUs.
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, Math.max(0, view.getWidth()), Math.max(0, view.getHeight()), dp(14));
            }
        });

        try { MapsInitializer.initialize(context.getApplicationContext()); } catch (Exception ignored) {}

        nativeMapView = new MapView(context, PremiumMapStyle.options(context));
        addView(nativeMapView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        merchantPopup = new CustomerMerchantPopup(this, () -> googleMap);

        networkBadge = new TextView(context);
        networkBadge.setText("Mode jaringan lemah • peta/rute terakhir tetap dipakai");
        networkBadge.setTextColor(Color.WHITE);
        networkBadge.setTextSize(11);
        networkBadge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        networkBadge.setGravity(Gravity.CENTER);
        networkBadge.setPadding(dp(10), dp(6), dp(10), dp(6));
        networkBadge.setBackground(actionBackground("#B45309"));
        networkBadge.setVisibility(GONE);
        LayoutParams badgeLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        badgeLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        badgeLp.topMargin = dp(10);
        addView(networkBadge, badgeLp);
        networkListener = next -> post(() -> networkBadge.setVisibility(
                next == TransivaNetworkMonitor.State.VALIDATED ? GONE : VISIBLE));
        TransivaNetworkMonitor.addListener(networkListener);

        if (mode == Mode.PICKER) {
            focusShade = new android.view.View(context);
            focusShade.setBackgroundColor(Color.argb(92, 0, 0, 0));
            focusShade.setVisibility(GONE);
            focusShade.setClickable(false);
            addView(focusShade, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            pinShadow = new View(context);
            android.graphics.drawable.GradientDrawable oval=new android.graphics.drawable.GradientDrawable();
            oval.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            oval.setColor(0x4A172E45);
            pinShadow.setBackground(oval);
            addView(pinShadow,new LayoutParams(dp(15),dp(6),Gravity.CENTER));
            landingRing = new View(context);
            landingRing.setVisibility(GONE);
            addView(landingRing, new LayoutParams(dp(36), dp(36), Gravity.CENTER));
            centerPin = new ImageView(context);
            centerPin.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            centerPin.setImageResource(R.drawable.map_pickup_pin);
            int w = dp(PICKER_PIN_WIDTH_DP), h = dp(PICKER_PIN_HEIGHT_DP);
            LayoutParams lp = new LayoutParams(w, h);
            lp.gravity = Gravity.CENTER;
            // Pin foot and its shadow meet at the camera target.
            centerPin.setTranslationY(-h/2f-dp(7));
            addView(centerPin, lp);
            centerPin.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->refreshPinHover());

            // 2.2: preview card di dalam peta dihapus; kandidat lokasi ditampilkan pada kartu Tujuan di atas peta.
            centerLocationCard = null;

            centerAction = new TextView(context);
            centerAction.setText("Jemput di lokasi ini");
            centerAction.setTextColor(Color.WHITE);
            centerAction.setTextSize(12);
            centerAction.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            centerAction.setGravity(Gravity.CENTER);
            centerAction.setPadding(dp(14), dp(8), dp(14), dp(8));
            centerAction.setBackground(actionBackground("#137343"));
            centerAction.setElevation(dp(5));
            centerAction.setOnClickListener(v -> chooseCenter());
            centerPin.setOnClickListener(v -> chooseCenter());
            LayoutParams actionLp = new LayoutParams(LayoutParams.WRAP_CONTENT, dp(38));
            actionLp.gravity = Gravity.CENTER;
            actionLp.bottomMargin = h + dp(34);
            addView(centerAction, actionLp);
        } else {
            centerPin = null;
            centerAction = null;
            centerLocationCard = null;
            focusShade = null;
        }
    }

    public void setCenterLocationPreview(String title, String subtitle, boolean loading) {
        if (centerLocationCard == null) return;
        if (loading) {
            centerLocationCard.setText("Mencari lokasi…");
        } else {
            String a = title == null ? "Lokasi dipilih" : title.trim();
            String b = subtitle == null ? "" : subtitle.trim();
            centerLocationCard.setText(b.isEmpty() ? a : a + "\n" + b);
        }
        centerLocationCard.setVisibility(VISIBLE);
        centerLocationCard.animate().cancel();
        centerLocationCard.setAlpha(0.75f);
        centerLocationCard.animate().alpha(1f).setDuration(180L).start();
    }

    public void enableFullTripGestures() {
        fullTripGestures = true;
        if (googleMap != null) {
            googleMap.getUiSettings().setAllGesturesEnabled(true);
            googleMap.getUiSettings().setCompassEnabled(true);
        }
    }

    public void setGestureListener(GestureListener listener) {
        this.gestureListener = listener;
    }

    public void setCenterActionListener(CenterActionListener listener) {
        this.centerActionListener = listener;
    }

    public void initialize(Bundle state, Listener listener) {
        this.listener = listener;
        nativeMapView.onCreate(state);
        nativeMapView.getMapAsync(this);
    }

    private Boolean appliedMapDark;
    @Override public void onCustomerThemeChanged(boolean dark) {
        if(googleMap==null || (appliedMapDark!=null && appliedMapDark==dark))return;
        try {
            TransivaMapLayers.apply(getContext(), googleMap, dark,
                    googleMap.getMapType() == GoogleMap.MAP_TYPE_HYBRID);
            appliedMapDark=dark;
            PremiumBuildingTiles.installAttribution(this,googleMap);
            if(merchantClusters!=null)merchantClusters.schedule();
            applyCheckoutRouteColors();
        }catch(Exception ignored){}
    }

    @Override
    public void onMapReady(GoogleMap map) {
        if(mapDestroyed)return;
        googleMap = map;
        appliedPaddingLeft=appliedPaddingTop=appliedPaddingBottom=-1;
        if(merchantClusters!=null)merchantClusters.close();
        merchantClusters=new MerchantMapClusters(this,map,this::icon);
        if(localRoadOverlay!=null)localRoadOverlay.close();
        localRoadOverlay=LocalRoadOverlayV2.google(getContext(),map,()->localRoadProfile);localRoadOverlay.active(pickerResumed);
        map.setOnCameraMoveListener(merchantPopup::position);
        map.setOnMapClickListener(point -> merchantPopup.dismiss());
        TransivaMapLayers.install(this, map, floatingRideChrome, this::onVisualMapLayerChanged);
        syncFloatingHeaderShade();
        if(floatingRideChrome) applyFloatingRideInsets();
        ready = true;

        try {
            map.getUiSettings().setMapToolbarEnabled(false);
            map.getUiSettings().setCompassEnabled(false);
            map.getUiSettings().setRotateGesturesEnabled(false);
            map.getUiSettings().setTiltGesturesEnabled(false);
            map.getUiSettings().setZoomControlsEnabled(false);
            map.setIndoorEnabled(false);
            map.setTrafficEnabled(false);
        } catch (Exception ignored) {}

        if (fullTripGestures) enableFullTripGestures();
        onCustomerThemeChanged(CustomerAppSettings.isDarkMode(getContext()));

        map.moveCamera(CameraUpdateFactory.newLatLngZoom(
                startupCenter != null ? startupCenter : DEFAULT_CENTER,
                startupCenter != null ? startupZoom : (mode == Mode.PICKER ? 17f : 15f)));

        if (mode == Mode.PICKER) {
            map.setOnCameraMoveStartedListener(reason -> {
                if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                    cancelCheckoutAnimation(false);
                    if (gestureListener != null) {
                        userCameraGesture = true;
                        gestureListener.onGestureStart();
                    }
                }
            });
            map.setOnCameraIdleListener(() -> {
                if(merchantClusters!=null)merchantClusters.schedule();
                PremiumMapStyle.cameraIdle(getContext(),map,CustomerAppSettings.isDarkMode(getContext()));
                if (googleMap == null) return;
                LatLng c = googleMap.getCameraPosition().target;
                if (listener != null && valid(c.latitude, c.longitude)) {
                    listener.onCenterChanged(c.latitude, c.longitude);
                }
                if (userCameraGesture && gestureListener != null) gestureListener.onGestureEnd();
                userCameraGesture = false;
                syncPickerMarkers();
                refreshCheckoutDirections();
                if(presenceCameraListener!=null)presenceCameraListener.run();
            });
        }

        if (mode == Mode.TRIP) {
            map.setOnCameraIdleListener(()->{
                PremiumMapStyle.cameraIdle(getContext(),map,CustomerAppSettings.isDarkMode(getContext()));
                if(merchantClusters!=null)merchantClusters.schedule();
            });
            map.setOnCameraMoveStartedListener(reason -> {
                if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE && gestureListener != null) gestureListener.onGestureStart();
            });
        }
        bindPickerMarkerClick();
        LatLng c = map.getCameraPosition().target;
        if (listener != null) listener.onReady(c.latitude, c.longitude);
    }

    public boolean isReady() { return ready && googleMap != null; }

    private Runnable shopDeliveryClick;

    /** Enables TransShop pins and delivery editing for this picker instance. */
    public void enableShopPicker(Runnable deliveryClick) {
        shopDeliveryClick = deliveryClick;
        if (centerPin != null && deliveryClick != null) {
            LayoutParams pin = (LayoutParams) centerPin.getLayoutParams();
            pin.width = dp(SHOP_PIN_WIDTH_DP);
            pin.height = dp(SHOP_PIN_HEIGHT_DP);
            centerPin.setLayoutParams(pin);
            LayoutParams action = (LayoutParams) centerAction.getLayoutParams();
            action.height = dp(SHOP_PICKER_ACTION_HEIGHT_DP);
            centerAction.setLayoutParams(action);
        }
        setSelectionMode("pickup");
        refreshPinHover();
        if (isReady()) bindPickerMarkerClick();
    }

    interface RoutePointClick { boolean onClick(boolean pickup); }
    private RoutePointClick routePointClick;

    void setRoutePointClickListener(RoutePointClick listener) {
        routePointClick = listener;
        if (isReady()) bindPickerMarkerClick();
    }

    private void bindPickerMarkerClick() {
        googleMap.setOnMarkerClickListener(marker -> {
            Object action = marker.getTag();
            if(action==directionTag)return true;
            if (action instanceof Runnable) {
                ((Runnable)action).run();
                return true;
            }
            if (shopDeliveryClick != null && marker.equals(deliveryMarker)) {
                shopDeliveryClick.run();
                return true;
            }
            if (routePointClick == null) return false;
            if (marker.equals(pickupMarker)) return routePointClick.onClick(true);
            if (marker.equals(deliveryMarker)) return routePointClick.onClick(false);
            return false;
        });
    }

    public void setSelectionMode(String mode) {
        selectionMode = "delivery".equals(mode) ? "delivery" : "pickup";
        updateCenterActionPosition(false);
        setOrderFocus(false);
        if (centerPin != null) {
            boolean delivery = "delivery".equals(selectionMode);
            centerPin.setImageResource(shopDeliveryClick != null
                    ? (delivery ? R.drawable.map_shop_delivery_pin : R.drawable.map_shop_pickup_pin)
                    : (delivery ? R.drawable.map_destination_pin : R.drawable.map_pickup_pin));
            if (centerAction != null) {
                centerAction.setText(shopDeliveryClick == null ? "Pilih lokasi ini"
                        : (delivery ? "Antar ke sini" : "Belanja di sini"));
                // CTA utama selalu memakai biru Transiva; warna pin tetap membedakan jemput/tujuan.
                centerAction.setBackground(actionBackground("#075BCC"));
            }
        }
    }

    /** Mode pemilihan waypoint Multi Destination. */
    public void setWaypointSelectionMode(int sequence) {
        setWaypointSelectionMode(sequence, null);
    }

    void setWaypointSelectionMode(int sequence, String actionLabel) {
        selectionMode = "waypoint";
        updateCenterActionPosition(false);
        setOrderFocus(false);
        if (centerPin != null) {
            if(floatingRideChrome)centerPin.setImageBitmap(numberedStopBitmap(sequence));
            else centerPin.setImageResource(R.drawable.map_shop_stop_pin);
            centerPin.setVisibility(VISIBLE);
        }
        if (centerAction != null) {
            int n = Math.max(1, Math.min(CustomerStopPricing.MAX_STOPS, sequence));
            centerAction.setText(actionLabel == null ? "TAMBAH STOP " + n : actionLabel);
            centerAction.setBackground(actionBackground("#8D4405"));
            centerAction.setVisibility(externalPickerAction ? GONE : VISIBLE);
        }
    }

    void useExternalPickerAction() {
        externalPickerAction=true;
        hideCenterAction();
    }

    void confirmPickerCenter() {
        if (pickerVisible && isReady()) chooseCenter();
    }

    private static boolean pickerAnimationsEnabled() {
        return android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    private float pinGround() {
        if (centerPin.getDrawable() == null || centerPin.getHeight() == 0) return floatingPinY-dp(21);
        android.graphics.RectF art = new android.graphics.RectF(
                centerPin.getDrawable().getBounds());
        centerPin.getImageMatrix().mapRect(art);
        if(floatingRideChrome){
            boolean waypoint="waypoint".equals(selectionMode), delivery="delivery".equals(selectionMode);
            float x=waypoint?.5f:markerAnchorX(delivery);
            float y=waypoint?.975f:markerAnchorY(delivery);
            centerPin.setTranslationX(floatingPinX+centerPin.getWidth()/2f-(art.left+art.width()*x));
            return floatingPinY+centerPin.getHeight()/2f-(art.top+art.height()*y);
        }
        return floatingPinY + centerPin.getHeight() / 2f - art.bottom;
    }

    private void chooseCenter() {
        if (centerActionListener == null || droppingPin) return;
        if (!pickerVisible || centerPin == null || !isReady()) {
            centerActionListener.onCenterAction();
            return;
        }
        GoogleMap map = googleMap;
        map.stopAnimation();
        LatLng selected = map.getCameraPosition().target;
        if (!pickerAnimationsEnabled()) {
            dispatchPickerSelection(selected);
            return;
        }
        droppingPin = true;
        stopPinHover();
        boolean scrolling = map.getUiSettings().isScrollGesturesEnabled();
        boolean zoom = map.getUiSettings().isZoomGesturesEnabled();
        map.getUiSettings().setScrollGesturesEnabled(false);
        map.getUiSettings().setZoomGesturesEnabled(false);
        restorePickerGestures = () -> {
            map.getUiSettings().setScrollGesturesEnabled(scrolling);
            map.getUiSettings().setZoomGesturesEnabled(zoom);
        };

        float start = centerPin.getTranslationY();
        float ground = pinGround();
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(dp(2), pinLandingColor());
        landingRing.setBackground(ring);
        landingRing.setAlpha(0f);
        landingRing.setVisibility(VISIBLE);
        ValueAnimator animation = ValueAnimator.ofFloat(0f, 1f);
        animation.setDuration(390);
        animation.setInterpolator(new android.view.animation.LinearInterpolator());
        animation.addUpdateListener(tick -> {
            float phase = (float) tick.getAnimatedValue();
            float drop = Math.min(1f, phase / .43f);
            centerPin.setTranslationY(start + (ground - start) * drop * drop);
            float spread = Math.max(0f, (phase - .43f) / .57f);
            landingRing.setScaleX(.5f + spread * .9f);
            landingRing.setScaleY(.5f + spread * .9f);
            landingRing.setAlpha(phase >= .43f ? .8f * (1f - spread) : 0f);
            pinShadow.setScaleX(.85f + drop * .25f);
            pinShadow.setAlpha(.65f + drop * .30f);
        });
        animation.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator ignored) {
                if (pinLanding != animation) return;
                finishPinLanding();
                if (googleMap == map && pickerVisible && isAttachedToWindow()
                        && selected.equals(map.getCameraPosition().target) && centerActionListener != null) {
                    dispatchPickerSelection(selected);
                }
                refreshPinHover();
            }
        });
        pinLanding = animation;
        animation.start();
    }

    private int pinLandingColor() {
        if ("waypoint".equals(selectionMode)) return 0xffeb9c25;
        boolean pickup = "pickup".equals(selectionMode);
        if (shopDeliveryClick != null) return pickup ? 0xff8b2cc4 : 0xff0b7cff;
        return pickup ? 0xff08995a : 0xffe64639;
    }

    private void dispatchPickerSelection(LatLng selected) {
        if (externalPickerAction && listener != null && valid(selected.latitude, selected.longitude)) {
            listener.onCenterChanged(selected.latitude, selected.longitude);
        }
        centerActionListener.onCenterAction();
    }

    private void stopPinHover() {
        if (pinHover == null) return;
        pinHover.cancel();
        pinHover = null;
    }

    private void finishPinLanding() {
        pinLanding = null;
        droppingPin = false;
        if (landingRing != null) landingRing.setVisibility(GONE);
        if (restorePickerGestures != null) {
            restorePickerGestures.run();
            restorePickerGestures = null;
        }
    }

    private void cancelPinMotion() {
        stopPinHover();
        ValueAnimator animation = pinLanding;
        finishPinLanding();
        if (animation != null) animation.cancel();
    }

    private void refreshPinHover() {
        if (centerPin == null || droppingPin) return;
        if (!pickerVisible || !pickerResumed || !isAttachedToWindow()) {
            stopPinHover();
            return;
        }
        if (pinHover != null) return;
        float ground = pinGround();
        centerPin.setTranslationY(ground - dp(floatingRideChrome?2:9));
        pinShadow.setScaleX(1f);
        pinShadow.setAlpha(.75f);

        // Shop uses the same hover as Ride while its confirmation button stays inside the map.
        if ((!externalPickerAction && shopDeliveryClick == null) || !pickerAnimationsEnabled()
                || CustomerPerformanceManager.isConstrained(getContext())) return;
        pinHover = ValueAnimator.ofFloat(0f, 1f);
        pinHover.setDuration(880);
        pinHover.setRepeatMode(ValueAnimator.REVERSE);
        pinHover.setRepeatCount(ValueAnimator.INFINITE);
        pinHover.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        pinHover.addUpdateListener(tick -> {
            float lift = (float) tick.getAnimatedValue();
            centerPin.setTranslationY(pinGround() - dp(floatingRideChrome?2:9) - dp(floatingRideChrome?3:5) * lift);
            pinShadow.setScaleX(1f - .15f * lift);
            pinShadow.setAlpha(.75f - .2f * lift);
        });
        pinHover.start();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action=event.getActionMasked();
        if (mode==Mode.TRIP && getParent()!=null) {
            if (action==MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                if (googleMap!=null) googleMap.stopAnimation();
                if (gestureListener!=null) gestureListener.onGestureStart();
            } else if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        if (action==MotionEvent.ACTION_DOWN) {endRoutePreparation();cancelCheckoutAnimation(true);}
        return super.dispatchTouchEvent(event);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshPinHover();
    }

    @Override protected void onDetachedFromWindow() {
        endRoutePreparation();
        cancelPinMotion();
        cancelCheckoutAnimation(true);
        settleRideDriverMarkers();
        super.onDetachedFromWindow();
    }

    /** Menampilkan pin pemilih hanya saat pengguna sedang memilih titik. */
    public void showCenterPin(boolean show) {
        if (show) {
            endRoutePreparation();
            cancelCheckoutAnimation(true);
            if(floatingRideChrome)clearRoute();
        }
        pickerVisible = show;
        if (pinShadow != null) pinShadow.setVisibility(show ? VISIBLE : GONE);
        if (!show) cancelPinMotion();
        if (centerPin != null) {
            centerPin.setVisibility(show ? VISIBLE : GONE);
        }
        if (centerAction != null && !"order".equals(selectionMode)) {
            centerAction.setVisibility(show && !externalPickerAction ? VISIBLE : GONE);
        }
        if (centerLocationCard != null) centerLocationCard.setVisibility(show ? VISIBLE : GONE);
        syncPickerMarkers();
        refreshPinHover();
    }

    void hideCenterAction() {
        if (centerAction != null) centerAction.setVisibility(GONE);
    }

    public void showOrderAction(boolean show, String text) {
        pickerVisible = false;
        cancelPinMotion();
        if (pinShadow != null) pinShadow.setVisibility(GONE);
        syncPickerMarkers();
        selectionMode = show ? "order" : selectionMode;
        updateCenterActionPosition(show);
        setOrderFocus(show);
        if (centerPin != null) centerPin.setVisibility(GONE);
        if (centerLocationCard != null) centerLocationCard.setVisibility(GONE);
        if (centerAction != null) {
            centerAction.setText(text == null || text.trim().isEmpty() ? "PESAN SEKARANG" : text);
            centerAction.setBackground(actionBackground("#075BCC"));
            centerAction.setVisibility(show && !externalPickerAction ? VISIBLE : GONE);
        }
    }


    /**
     * Label pickup/tujuan tetap berada di atas marka. Ketika berubah menjadi
     * tombol order, margin dikosongkan sehingga tombol tepat di tengah peta.
     */
    private void updateCenterActionPosition(boolean orderMode) {
        if (centerAction == null) return;
        android.view.ViewGroup.LayoutParams rawParams = centerAction.getLayoutParams();
        if (!(rawParams instanceof FrameLayout.LayoutParams)) return;

        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) rawParams;
        params.gravity = Gravity.CENTER;
        int pickerGap = shopDeliveryClick == null ? PICKER_PIN_HEIGHT_DP + 34 : SHOP_PIN_HEIGHT_DP + 40;
        params.bottomMargin = orderMode ? 0 : dp(pickerGap);
        centerAction.setLayoutParams(params);
    }

    private void setOrderFocus(boolean focused) {
        if (focusShade != null) {
            focusShade.animate().cancel();
            if (focused) {
                focusShade.setAlpha(0f);
                focusShade.setVisibility(VISIBLE);
                focusShade.animate().alpha(1f).setDuration(180L).start();
            } else {
                focusShade.setVisibility(GONE);
                focusShade.setAlpha(1f);
            }
        }
        if (centerAction != null) {
            centerAction.setElevation(dp(focused ? 12 : 5));
            centerAction.setScaleX(focused ? 1.08f : 1f);
            centerAction.setScaleY(focused ? 1.08f : 1f);
        }
    }

    private void syncPickerMarkers() {
        boolean selecting = mode == Mode.PICKER && pickerVisible;
        // Keep the confirmed green pickup visible while choosing a destination.
        // During manual pickup selection the center pin is the only pickup pin.
        if (pickupMarker != null) pickupMarker.setVisible(!selecting || "delivery".equals(selectionMode)
                || (shopDeliveryClick != null && "waypoint".equals(selectionMode)));
        if (deliveryMarker != null) deliveryMarker.setVisible(!selecting
                || (shopDeliveryClick != null && !"delivery".equals(selectionMode)));
        if (centerPin != null && selecting) centerPin.setVisibility(VISIBLE);
        if (pinShadow != null) pinShadow.setVisibility(selecting ? VISIBLE : GONE);
        refreshNearbyPinCollisions();
    }

    public void clearPickup() {
        clearRoute();
        if (pickupMarker != null) {
            pickupMarker.remove();
            pickupMarker = null;
        }
        refreshNearbyPinCollisions();
    }

    public void clearDelivery() {
        clearRoute();
        if (deliveryMarker != null) {
            deliveryMarker.remove();
            deliveryMarker = null;
        }
        refreshNearbyPinCollisions();
    }

    void clearCatalogPreview(){
        for(Polyline line:catalogPreviewLines)try{line.remove();}catch(RuntimeException ignored){}
        catalogPreviewLines.clear();
    }
    void showCatalogPreview(JSONArray options,String selected){
        clearCatalogPreview();if(!isReady()||options==null)return;
        for(int i=0;i<Math.min(3,options.length());i++){
            JSONObject option=options.optJSONObject(i);if(option==null)continue;
            JSONArray xy=option.optJSONArray("preview_geometry");if(xy==null||xy.length()<2||xy.length()>1800)continue;
            ArrayList<LatLng> pts=new ArrayList<>();
            for(int j=0;j<xy.length();j++){
                JSONArray p=xy.optJSONArray(j);if(p==null){pts.clear();break;}
                double lng=p.optDouble(0,Double.NaN),lat=p.optDouble(1,Double.NaN);
                if(!Double.isFinite(lat)||!Double.isFinite(lng)||Math.abs(lat)>90||Math.abs(lng)>180){pts.clear();break;}
                pts.add(new LatLng(lat,lng));
            }
            if(pts.size()>1)catalogPreviewLines.add(googleMap.addPolyline(new PolylineOptions().addAll(pts).color(SmartRoutingQuote.categoryColor(option.optString("kind"))).width(dpF(selected.equals(option.optString("route_hash"))?7:5)).zIndex(selected.equals(option.optString("route_hash"))?3.2f:2.1f)));
        }
    }
    public void clearRoute() {
        endRoutePreparation();
        clearCatalogPreview();
        cancelCheckoutAnimation(true);
        checkoutGeometry = "";
        rideRouteKey="";
        removeCheckoutCasing();
        if (routePolyline != null) {
            routePolyline.remove();
            routePolyline = null;
        }
    }

    private GradientDrawable actionBackground(String color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(color));
        d.setCornerRadius(dp(19));
        d.setStroke(dp(1), Color.argb(70, 255, 255, 255));
        return d;
    }

    private Runnable presenceCameraListener;
    void setPresenceCameraListener(Runnable listener){presenceCameraListener=listener;}
    String presenceViewportQuery(){
        if(!isReady()||getWidth()==0||getHeight()==0)return "";
        try{
            com.google.android.gms.maps.model.LatLngBounds b=googleMap.getProjection().getVisibleRegion().latLngBounds;
            return String.format(java.util.Locale.US,"&south=%.6f&west=%.6f&north=%.6f&east=%.6f",
                    b.southwest.latitude,b.southwest.longitude,b.northeast.latitude,b.northeast.longitude);
        }catch(RuntimeException unavailable){return "";}
    }

    public LatLng getCenter() {
        if (googleMap == null) return DEFAULT_CENTER;
        return googleMap.getCameraPosition().target;
    }

    /** Seed the first map frame even when location arrives before Google Maps. */
    public void centerOnInitialLocation(double lat, double lng, float zoom) {
        if (!valid(lat, lng)) return;
        startupCenter = new LatLng(lat, lng);
        startupZoom = zoom;
        if (isReady()) {
            googleMap.stopAnimation();
            googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(startupCenter, zoom));
        }
    }

    public void moveTo(double lat, double lng, float zoom) {
        if (!isReady() || !valid(lat, lng)) return;
        cancelCheckoutPreview();
        googleMap.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lng), zoom));
    }

    public void followTripDriver(double lat, double lng) {
        if (isReady() && valid(lat,lng)) googleMap.animateCamera(CameraUpdateFactory.newLatLng(new LatLng(lat,lng)));
    }

    public void setMerchantPickupService(String service) {
        int resource = CustomerMerchantMarker.resource(service);
        if (resource == merchantPickupResource) return;
        merchantPickupResource = resource;
        if (pickupMarker != null && isReady()) pickupMarker.setIcon(pickupIcon());
    }

    private BitmapDescriptor pickupIcon() {
        int res = merchantPickupResource;
        if (res == 0 && shopDeliveryClick != null) return shopPin(R.drawable.map_shop_pickup_pin);
        if(res==0&&floatingRideChrome)return icon(R.drawable.map_pickup_pin,RIDE_PIN_SIZE_DP,RIDE_PIN_SIZE_DP);
        return res == 0 ? icon(R.drawable.map_pickup_pin, PICKER_PIN_WIDTH_DP, PICKER_PIN_HEIGHT_DP)
                : icon(res, 34, 44);
    }

    private float markerAnchorX(boolean delivery){
        if(!floatingRideChrome)return .5f;
        return shopDeliveryClick!=null?(delivery?.491f:.497f):
                delivery?RideMapMotion.DELIVERY_X:RideMapMotion.PICKUP_X;
    }
    private float markerAnchorY(boolean delivery){
        if(!floatingRideChrome)return 1f;
        return shopDeliveryClick!=null?.993f:
                delivery?RideMapMotion.DELIVERY_Y:RideMapMotion.PICKUP_Y;
    }

    public void setPickup(double lat, double lng, String label) {
        if (!isReady() || !valid(lat, lng)) return;
        LatLng p = new LatLng(lat, lng);
        if (pickupMarker == null) {
            pickupMarker = googleMap.addMarker(new MarkerOptions()
                    .position(p)
                    .anchor(markerAnchorX(false),markerAnchorY(false))
                    .zIndex(floatingRideChrome?5f:0f)
                    .icon(pickupIcon())
                    .title(shopDeliveryClick != null ? "Lokasi Belanja" : "Lokasi Jemput"));
        } else if (!p.equals(pickupMarker.getPosition())) {
            if (checkoutPreviewRunning() && checkoutAnimation.anchorsPickup(p)) {
                pickupMarker.setSnippet(label == null ? "" : label);
                return;
            }
            endRoutePreparation();
            cancelCheckoutPreview();
            if(floatingRideChrome)clearRoute();
            pickupMarker.setPosition(p);
        }
        if (pickupMarker != null) pickupMarker.setSnippet(label == null ? "" : label);
        syncPickerMarkers();
    }

    public void setDelivery(double lat, double lng, String label) {
        if (!isReady() || !valid(lat, lng)) return;
        LatLng p = new LatLng(lat, lng);
        if (deliveryMarker == null) {
            deliveryMarker = googleMap.addMarker(new MarkerOptions()
                    .position(p)
                    .anchor(markerAnchorX(true),markerAnchorY(true))
                    .zIndex(floatingRideChrome?5f:0f)
                    .icon(shopDeliveryClick != null ? shopPin(R.drawable.map_shop_delivery_pin)
                            : floatingRideChrome?icon(R.drawable.map_destination_pin,RIDE_PIN_SIZE_DP,RIDE_PIN_SIZE_DP)
                            : icon(R.drawable.map_destination_pin, PICKER_PIN_WIDTH_DP, PICKER_PIN_HEIGHT_DP))
                    .title("Lokasi Pengantaran"));
        } else if (!p.equals(deliveryMarker.getPosition())) {
            if (checkoutPreviewRunning() && checkoutAnimation.anchorsDelivery(p)) {
                deliveryMarker.setSnippet(label == null ? "" : label);
                return;
            }
            endRoutePreparation();
            cancelCheckoutPreview();
            if(floatingRideChrome)clearRoute();
            deliveryMarker.setPosition(p);
        }
        if (deliveryMarker != null) deliveryMarker.setSnippet(label == null ? "" : label);
        syncPickerMarkers();
    }

    public void clearWaypoints() {
        endRoutePreparation();
        cancelCheckoutAnimation(true);
        waypointSignature = "";
        for (Marker marker : waypointMarkers) {
            try { marker.remove(); } catch (Exception ignored) {}
        }
        waypointMarkers.clear();
    }

    void useNumberedRideStops() {
        numberedRideStops = true;
    }

    // The actual tip is at (0.5, 0.975); both the picker and saved marker use it.
    private Bitmap numberedStopBitmap(int sequence){
        int w=dp(35),h=dp(44);
        Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c=new android.graphics.Canvas(bitmap);
        c.scale(w/32f,h/40f);
        android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        android.graphics.Path pin=new android.graphics.Path();
        pin.moveTo(16,39);pin.cubicTo(12,33,2,24,2,15);
        pin.cubicTo(2,7,8,1,16,1);pin.cubicTo(24,1,30,7,30,15);
        pin.cubicTo(30,24,20,33,16,39);pin.close();
        p.setColor(0xFFFFFFFF);c.drawPath(pin,p);
        c.save();c.scale(.86f,.89f,16,17);
        p.setColor(0xFFDF780C);c.drawPath(pin,p);c.restore();
        p.setColor(0xFFA7510A);c.drawCircle(16,15,10,p);
        p.setColor(Color.WHITE);p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextSize(17);p.setTextAlign(android.graphics.Paint.Align.CENTER);
        c.drawText(String.valueOf(Math.max(1,Math.min(CustomerStopPricing.MAX_STOPS,sequence))),
                16,15-(p.ascent()+p.descent())/2f,p);
        return bitmap;
    }
    private BitmapDescriptor numberedPremiumStop(int sequence){
        String key="premium-stop:"+sequence;
        BitmapDescriptor descriptor=iconCache.get(key);
        if(descriptor==null){
            descriptor=BitmapDescriptorFactory.fromBitmap(numberedStopBitmap(sequence));
            iconCache.put(key,descriptor);
        }
        return descriptor;
    }

    private BitmapDescriptor numberedRideStop(int sequence) {
        String key = "ride-stop:" + sequence;
        BitmapDescriptor cached = iconCache.get(key);
        if (cached != null) return cached;

        int size = dp(32);
        int center = size / 2;
        Bitmap marker = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(marker);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(android.graphics.Color.WHITE);
        canvas.drawCircle(center, center, center - dp(1), paint);
        paint.setColor(android.graphics.Color.rgb(217, 102, 0));
        canvas.drawCircle(center, center, center - dp(3), paint);
        paint.setColor(android.graphics.Color.WHITE);
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(16));
        canvas.drawText(String.valueOf(sequence), center, center - (paint.ascent() + paint.descent()) / 2f, paint);
        BitmapDescriptor descriptor = BitmapDescriptorFactory.fromBitmap(marker);
        iconCache.put(key, descriptor);
        return descriptor;
    }

    public void setWaypoints(JSONArray waypoints) {
        if (!isReady()) return;
        StringBuilder positions = new StringBuilder();
        for (int i = 0; waypoints != null && i < CustomerStopPricing.MAX_STOPS && i < waypoints.length(); i++) {
            JSONObject point = waypoints.optJSONObject(i);
            if (point != null && valid(point.optDouble("latitude"), point.optDouble("longitude")))
                positions.append(point.optDouble("latitude")).append(':')
                        .append(point.optDouble("longitude")).append(':').append(point.optInt("sequence", i + 1)).append(';');
        }
        String signature = positions.toString();
        if (signature.equals(waypointSignature)) {
            int marker = 0;
            for (int i = 0; waypoints != null && i < CustomerStopPricing.MAX_STOPS && i < waypoints.length(); i++) {
                JSONObject point = waypoints.optJSONObject(i);
                if (point != null && valid(point.optDouble("latitude"), point.optDouble("longitude"))
                        && marker < waypointMarkers.size())
                    waypointMarkers.get(marker++).setSnippet(point.optString("address", "Pemberhentian " + (i + 1)));
            }
            return;
        }
        int previousCount=waypointMarkers.size();
        boolean appended=!waypointSignature.isEmpty()&&signature.startsWith(waypointSignature);
        if(previousCount==0)appended=true;
        if(floatingRideChrome)clearRoute();
        clearWaypoints(); waypointSignature = signature;
        if (waypoints == null) return;
        for (int i = 0; i < waypoints.length() && i < CustomerStopPricing.MAX_STOPS; i++) {
            JSONObject wp = waypoints.optJSONObject(i);
            if (wp == null) continue;
            double lat = wp.optDouble("latitude", Double.NaN);
            double lng = wp.optDouble("longitude", Double.NaN);
            if (!valid(lat, lng)) continue;
            int seq = wp.optInt("sequence", i + 1);
            String address = wp.optString("address", "Pemberhentian " + seq);
            Marker marker = googleMap.addMarker(new MarkerOptions()
                    .position(new LatLng(lat, lng))
                    .anchor(.5f, floatingRideChrome?.975f:numberedRideStops?.5f:1f)
                    .zIndex(floatingRideChrome?5f:0f)
                    .icon(floatingRideChrome ? numberedPremiumStop(seq) : shopDeliveryClick != null ? shopPin(R.drawable.map_shop_stop_pin)
                            : numberedRideStops ? numberedRideStop(seq)
                            : BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE))
                    .title("Stop " + seq)
                    .snippet(address));
            if (marker != null) {
                waypointMarkers.add(marker);
                if(floatingRideChrome&&appended&&waypointMarkers.size()>previousCount
                        &&pickerResumed&&checkoutAnimationsEnabled()){
                    marker.setAlpha(.5f);
                    ValueAnimator reveal=ValueAnimator.ofFloat(.5f,1f);
                    reveal.setDuration(180);
                    reveal.addUpdateListener(frame->{
                        if(waypointMarkers.contains(marker))marker.setAlpha((Float)frame.getAnimatedValue());
                    });
                    reveal.start();
                }
            }
        }
    }

    public void clearPlaces() {
        if(merchantClusters!=null)merchantClusters.clear();
        for (Marker m : placeMarkers) try { m.remove(); } catch (Exception ignored) {}
        placeMarkers.clear();
        merchantPopup.dismiss();
    }

    public void addPlace(double lat, double lng, String name, String type, String address) {
        addPlace(lat, lng, name, type, address, null);
    }

    void addPlace(double lat, double lng, String name, String type, String address, Runnable action) {
        if (!isReady() || !valid(lat, lng)) return;
        int resource = CustomerMerchantMarker.resource(type);
        Marker m = googleMap.addMarker(new MarkerOptions()
                .position(new LatLng(lat, lng))
                .anchor(0.5f, 1f)
                .icon(resource == 0 ? icon(R.drawable.ic_location_pin, 34, 34) : icon(resource, 32, 42))
                .title(empty(name) ? "Lokasi" : name)
                .snippet(join(type, address)));
        if (m != null) {
            m.setTag(action);
            placeMarkers.add(m);
        }
    }

    void addMerchantPlace(double lat, double lng, String name, String type, String address,
                          JSONObject merchant, boolean contact) {
        int resource = CustomerMerchantMarker.resource(type);
        if (resource == 0) { addPlace(lat,lng,name,type,address); return; }
        if (!isReady() || !valid(lat,lng)) return;
        Marker marker = googleMap.addMarker(new MarkerOptions().position(new LatLng(lat,lng))
                .anchor(.5f,1f).icon(icon(resource,32,42)));
        if (marker == null) return;
        placeMarkers.add(marker);
        marker.setTag((Runnable)() -> {
            if (merchant.optInt("id") <= 0) return;
            merchantPopup.show(marker, name, type, merchant, contact);
        });
        if(merchantClusters!=null)merchantClusters.add(marker,resource,empty(name)?"Merchant":name);
    }

    void fitPlaceMarkers() {
        post(() -> {
            if (!isReady() || placeMarkers.isEmpty()) return;
            LatLng first = placeMarkers.get(0).getPosition();
            LatLngBounds.Builder bounds = new LatLngBounds.Builder().include(first);
            boolean distinct = false;
            for (Marker marker : placeMarkers) {
                LatLng location = marker.getPosition();
                bounds.include(location);
                distinct |= !first.equals(location);
            }
            int padding = Math.min(dp(48), Math.min(getWidth(), getHeight()) / 5);
            if (!distinct || padding <= 0) {
                moveTo(first.latitude, first.longitude, 15.5f);
            } else {
                googleMap.animateCamera(CameraUpdateFactory.newLatLngBounds(
                        bounds.build(), getWidth(), getHeight(), padding));
            }
        });
    }

    public void clearOnlineDrivers() {
        for (Marker m : driverMarkers) try { m.remove(); } catch (Exception ignored) {}
        driverMarkers.clear();
        for(RideNearbyMarker state:rideNearbyMarkers.values())removeRideNearbyMarker(state);
        rideNearbyMarkers.clear();
    }

    static final class RideDriverFrame {
        final String key,name;
        final LatLng point;
        final double bearing;
        final boolean car;
        RideDriverFrame(String key,double latitude,double longitude,double bearing,String name,boolean car){
            this.key=key;this.point=new LatLng(latitude,longitude);this.bearing=bearing;this.name=name;this.car=car;
        }
    }
    private static final class RideNearbyMarker {
        Marker marker;
        LatLng target;
        double targetBearing;
        long receivedAt;
        boolean car;
        ValueAnimator animation;
        long lastCollisionCheck;
    }

    /** Reconcile the latest successful transport poll in place. No extra network calls. */
    void setRideDriverFrames(List<RideDriverFrame> frames){
        if(!floatingRideChrome||!isReady())return;
        long now=android.os.SystemClock.elapsedRealtime();
        java.util.Set<String> seen=new java.util.HashSet<>();
        for(RideDriverFrame frame:frames){
            if(frame==null||!valid(frame.point.latitude,frame.point.longitude)||!seen.add(frame.key))continue;
            RideNearbyMarker state=rideNearbyMarkers.get(frame.key);
            if(state==null){
                state=new RideNearbyMarker();
                state.target=frame.point;state.car=frame.car;state.receivedAt=now;
                state.targetBearing=RideMapMotion.normalize(frame.bearing);
                state.marker=googleMap.addMarker(new MarkerOptions().position(frame.point).anchor(.5f,.5f)
                        .flat(true).rotation((float)state.targetBearing).zIndex(3f)
                        .icon(rideVehicleIcon(frame.car)).title(empty(frame.name)?"Driver":frame.name).snippet(frame.name.startsWith("Driver online")?"Lokasi perkiraan · bukan GPS live":"Driver online"));
                if(state.marker!=null)rideNearbyMarkers.put(frame.key,state);
                continue;
            }
            state.marker.setTitle(empty(frame.name)?"Driver":frame.name);
            if(state.car!=frame.car){state.car=frame.car;state.marker.setIcon(rideVehicleIcon(frame.car));}
            long elapsed=now-state.receivedAt;
            state.receivedAt=now;
            if(frame.point.equals(state.target))continue;
            double movement=CustomerGeoMath.distanceMeters(state.target.latitude,state.target.longitude,frame.point.latitude,frame.point.longitude);
            double heading=state.targetBearing;
            if(movement>=2.5){
                heading=Double.isFinite(frame.bearing)?frame.bearing:
                        CustomerGeoMath.bearing(state.target.latitude,state.target.longitude,frame.point.latitude,frame.point.longitude);
            }
            state.target=frame.point;state.targetBearing=RideMapMotion.normalize(heading);
            animateRideNearbyMarker(state,elapsed);
        }
        java.util.Iterator<Map.Entry<String,RideNearbyMarker>> iterator=rideNearbyMarkers.entrySet().iterator();
        while(iterator.hasNext()){
            Map.Entry<String,RideNearbyMarker> item=iterator.next();
            if(!seen.contains(item.getKey())){removeRideNearbyMarker(item.getValue());iterator.remove();}
        }
        refreshNearbyPinCollisions();
    }
    /** Checkout driver decluttering only; never shift the actual marker, route or GPS. */
    private void refreshNearbyPinCollisions(){
        if(mode!=Mode.PICKER||!floatingRideChrome||googleMap==null||rideNearbyMarkers.isEmpty())return;
        for(RideNearbyMarker state:rideNearbyMarkers.values())refreshNearbyPinCollision(state);
    }
    private void refreshNearbyPinCollision(RideNearbyMarker state){
        if(mode!=Mode.PICKER||!floatingRideChrome||googleMap==null||state.marker==null)return;
        try{
            com.google.android.gms.maps.Projection projection=googleMap.getProjection();
            android.graphics.Point driver=projection.toScreenLocation(state.marker.getPosition());
            float density=getResources().getDisplayMetrics().density;
            boolean covered=false;
            Marker[] endpoints={pickupMarker,deliveryMarker};
            for(Marker pin:endpoints){
                if(pin==null||!pin.isVisible())continue;
                android.graphics.Point point=projection.toScreenLocation(pin.getPosition());
                if(SmartRideDisplayPolicy.overlaps(driver.x,driver.y,point.x,point.y,density)){covered=true;break;}
            }
            if(state.marker.isVisible()==covered)state.marker.setVisible(!covered);
        }catch(RuntimeException ignored){/* Map may temporarily be detached during lifecycle. */}
    }
    private void animateRideNearbyMarker(RideNearbyMarker state,long elapsed){
        stopRideNearbyAnimation(state);
        LatLng start=state.marker.getPosition(), end=state.target;
        double distance=CustomerGeoMath.distanceMeters(start.latitude,start.longitude,end.latitude,end.longitude);
        long duration=RideMapMotion.durationMs(distance,elapsed);
        if(!pickerResumed||!checkoutAnimationsEnabled()||duration==0){
            state.marker.setPosition(end);state.marker.setRotation((float)state.targetBearing);refreshNearbyPinCollision(state);return;
        }
        float startBearing=state.marker.getRotation();
        double turn=RideMapMotion.shortestTurn(startBearing,state.targetBearing);
        ValueAnimator animation=ValueAnimator.ofFloat(0f,1f);
        animation.setDuration(duration);
        animation.setInterpolator(new android.view.animation.LinearInterpolator());
        state.animation=animation;
        animation.addUpdateListener(a->{
            if(state.animation!=animation)return;
            float f=(float)a.getAnimatedValue();
            state.marker.setPosition(new LatLng(start.latitude+(end.latitude-start.latitude)*f,
                    RideMapMotion.longitudeAt(start.longitude,end.longitude,f)));
            state.marker.setRotation((float)RideMapMotion.normalize(startBearing+turn*RideMapMotion.smoothHeading(f)));
            long collisionNow=android.os.SystemClock.elapsedRealtime();
            if(collisionNow-state.lastCollisionCheck>=80L){
                state.lastCollisionCheck=collisionNow;refreshNearbyPinCollision(state);
            }
        });
        animation.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(state.animation!=animation)return;
                state.animation=null;
                state.marker.setPosition(end);state.marker.setRotation((float)state.targetBearing);
                refreshNearbyPinCollision(state);
            }
        });
        animation.start();
    }
    private void stopRideNearbyAnimation(RideNearbyMarker state){
        ValueAnimator animation=state.animation;state.animation=null;
        if(animation!=null)animation.cancel();
    }
    private void removeRideNearbyMarker(RideNearbyMarker state){
        stopRideNearbyAnimation(state);
        try{state.marker.remove();}catch(Exception ignored){}
    }
    private void settleRideDriverMarkers(){
        for(RideNearbyMarker state:rideNearbyMarkers.values()){
            stopRideNearbyAnimation(state);
            state.marker.setPosition(state.target);state.marker.setRotation((float)state.targetBearing);
        }
    }

    private BitmapDescriptor rideVehicleIcon(boolean car){
        String key="ride-vehicle:"+car;
        BitmapDescriptor cached=iconCache.get(key);
        if(cached!=null)return cached;
        Bitmap raw=null,scaled=null,mask=null,blurred=null;
        try{
            raw=BitmapFactory.decodeResource(getResources(),car?R.drawable.map_car_top:R.drawable.map_motor_top);
            if(raw==null)return icon(car?R.drawable.map_car_top:R.drawable.map_motor_top,46,46);
            int artwork=dp(42), pad=dp(4), size=artwork+pad*2;
            scaled=Bitmap.createScaledBitmap(raw,artwork,artwork,true);
            mask=scaled.extractAlpha();
            Bitmap out=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas=new android.graphics.Canvas(out);
            android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG|android.graphics.Paint.FILTER_BITMAP_FLAG);
            android.graphics.Paint blurPaint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            blurPaint.setMaskFilter(new android.graphics.BlurMaskFilter(Math.max(1,dpF(1.2f)),android.graphics.BlurMaskFilter.Blur.NORMAL));
            int[] offset=new int[2];blurred=scaled.extractAlpha(blurPaint,offset);
            paint.setColor(0xA51B2836);
            canvas.drawBitmap(blurred,pad+offset[0],pad+offset[1]+dp(1),paint);
            paint.setColor(Color.WHITE);
            float stroke=Math.max(1,dpF(1.05f));
            for(int i=0;i<12;i++){
                double angle=i*Math.PI/6d;
                canvas.drawBitmap(mask,pad+(float)Math.cos(angle)*stroke,pad+(float)Math.sin(angle)*stroke,paint);
            }
            paint.setColor(Color.WHITE);
            canvas.drawBitmap(scaled,pad,pad,paint);
            BitmapDescriptor result=BitmapDescriptorFactory.fromBitmap(out);
            iconCache.put(key,result);return result;
        }catch(Exception ignored){
            return icon(car?R.drawable.map_car_top:R.drawable.map_motor_top,46,46);
        }finally{
            if(blurred!=null)blurred.recycle();
            if(mask!=null)mask.recycle();
            if(scaled!=null&&scaled!=raw)scaled.recycle();
            if(raw!=null)raw.recycle();
        }
    }

    public void addOnlineDriver(double lat, double lng, String name, boolean car) {
        if (!isReady() || !valid(lat, lng)) return;
        Marker m = googleMap.addMarker(new MarkerOptions()
                .position(new LatLng(lat, lng))
                .anchor(0.5f, 0.5f)
                .flat(true)
                .icon(icon(car ? R.drawable.map_car_top : R.drawable.map_motor_top, 46, 46))
                .title(empty(name) ? "Driver" : name)
                .snippet("Driver online"));
        if (m != null) driverMarkers.add(m);
    }

    void clearTripDriver() {
        if (driverAnimator != null) {
            driverAnimator.cancel();
            driverAnimator = null;
        }
        if (tripDriverMarker != null) {
            tripDriverMarker.remove();
            tripDriverMarker = null;
        }
    }

    public void setTripDriver(double lat, double lng, double bearing, boolean car, String name, String status) {
        if (!isReady() || !valid(lat, lng)) return;
        LatLng target = new LatLng(lat, lng);
        long frameAt = android.os.SystemClock.elapsedRealtime();
        long duration = lastDriverFrameAt == 0 ? 900L : Math.max(900L, Math.min(4500L, (frameAt-lastDriverFrameAt)*85/100));
        lastDriverFrameAt = frameAt;
        if (tripDriverMarker == null) {
            tripDriverCar = car;
            tripDriverMarker = googleMap.addMarker(new MarkerOptions()
                    .position(target)
                    .anchor(0.5f, 0.5f)
                    .flat(true)
                    .rotation((float) normalize(bearing))
                    .icon(icon(car ? R.drawable.map_car_top : R.drawable.map_motor_top, 46, 46))
                    .title(empty(name) ? "Driver" : name)
                    .snippet(status == null ? "" : status));
            return;
        }
        if (tripDriverCar != car) {
            tripDriverCar = car;
            tripDriverMarker.setIcon(icon(car ? R.drawable.map_car_top : R.drawable.map_motor_top, 46, 46));
        }
        tripDriverMarker.setTitle(empty(name) ? "Driver" : name);
        tripDriverMarker.setSnippet(status == null ? "" : status);
        animateDriver(tripDriverMarker.getPosition(), target, bearing, duration);
    }

    private void animateDriver(LatLng start, LatLng end, double bearing, long duration) {
        if (tripDriverMarker == null) return;
        if (driverAnimator != null) { driverAnimator.cancel();driverAnimator=null; }
        float[] distance = new float[1];
        android.location.Location.distanceBetween(start.latitude, start.longitude, end.latitude, end.longitude, distance);
        final Marker marker=tripDriverMarker;
        final float startBearing=marker.getRotation();
        final double targetBearing=Double.isFinite(bearing)?RideMapMotion.normalize(bearing):startBearing;
        final double turn=RideMapMotion.shortestTurn(startBearing,targetBearing);
        if(distance[0]>750f||duration<=0||!checkoutAnimationsEnabled()||
                (distance[0]<.5f&&Math.abs(turn)<1f)){
            marker.setPosition(end);marker.setRotation((float)targetBearing);return;
        }
        ValueAnimator animator=ValueAnimator.ofFloat(0f,1f);
        driverAnimator=animator;
        animator.setInterpolator(new android.view.animation.LinearInterpolator());
        animator.setDuration(duration);
        animator.addUpdateListener(a -> {
            if (driverAnimator!=animator||tripDriverMarker!=marker) return;
            float f=(float)a.getAnimatedValue();
            marker.setPosition(new LatLng(start.latitude+(end.latitude-start.latitude)*f,
                    RideMapMotion.longitudeAt(start.longitude,end.longitude,f)));
            marker.setRotation((float)RideMapMotion.normalize(startBearing+turn*RideMapMotion.smoothHeading(f)));
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter(){
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator a){cancelled=true;}
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(driverAnimator!=animator)return;
                driverAnimator=null;
                if(!cancelled&&tripDriverMarker==marker){
                    marker.setPosition(end);marker.setRotation((float)targetBearing);
                }
            }
        });
        animator.start();
    }

    private List<LatLng> routePoints(JSONArray latLngPoints) {
        List<LatLng> points = new ArrayList<>();
        for (int i = 0; latLngPoints != null && i < latLngPoints.length(); i++) {
            JSONArray p = latLngPoints.optJSONArray(i);
            if (p == null || p.length() < 2) continue;
            double lat = p.optDouble(0, Double.NaN);
            double lng = p.optDouble(1, Double.NaN);
            if (valid(lat, lng)) points.add(new LatLng(lat, lng));
        }
        return points;
    }

    public void drawOsrmRoute(JSONArray latLngPoints, String status) {
        if (!isReady()) return;
        List<LatLng> points = routePoints(latLngPoints);
        if (points.size() < 2) return;
        cancelCheckoutPreview();
        removeCheckoutCasing();
        checkoutGeometry = "";
        rideRouteKey="";
        int color = "on_delivery".equals(status) ? Color.rgb(22, 163, 74)
                : ("arrived_pickup".equals(status) ? Color.rgb(245, 158, 11) : Color.rgb(37, 99, 235));
        setRouteLine(points, color, 5.5f);
    }

    private void setRouteLine(List<LatLng> points, int color, float widthDp) {
        if (routePolyline != null) {
            if (!routePolyline.getPoints().equals(points)) routePolyline.setPoints(points);
            routePolyline.setWidth(dpF(widthDp));
            routePolyline.setColor(color);
            return;
        }
        routePolyline = googleMap.addPolyline(new PolylineOptions().addAll(points).width(dpF(widthDp))
                .color(color).geodesic(false).zIndex(2f)
                .jointType(com.google.android.gms.maps.model.JointType.ROUND)
                .startCap(new com.google.android.gms.maps.model.RoundCap())
                .endCap(new com.google.android.gms.maps.model.RoundCap()));
    }

    private String checkoutFareCategory="";
    void setCheckoutFareCategory(String category){checkoutFareCategory=category==null?"":category;}
    private void applyCheckoutRouteColors() {
        boolean night = CustomerAppSettings.isDarkMode(getContext());
        boolean satellite=googleMap!=null && googleMap.getMapType()==GoogleMap.MAP_TYPE_HYBRID;
        int road=satellite?0xFF2388FF:night?0xFF66C7FF:0xFF0870ED;
        if(floatingRideChrome){
            if("local".equals(checkoutFareCategory))road=night||satellite?0xFF4ADE80:0xFF16A34A;
            else if("google".equals(checkoutFareCategory))road=night||satellite?0xFFFBBF24:0xFFD97706;
        }
        int casing=satellite?0xFFFFFFFF:night?0xFF11263D:0xFFFFFFFF;
        if(checkoutCasing!=null&&routePolyline!=null){routePolyline.setColor(road);checkoutCasing.setColor(casing);}
        for(Polyline line:rideExtraRoads)line.setColor(road);
        for(Polyline line:rideExtraCasings)line.setColor(casing);
    }

    private void clearCheckoutDirections(){
        for(Marker marker:directionMarkers)marker.remove();
        directionMarkers.clear();
    }
    // Presentation only: arrowheads on actual server-priced solid road geometry.
    // Do not render arrows on access connectors, estimates, or driver trip polylines.
    private void refreshCheckoutDirections(){
        clearCheckoutDirections();
        if(!isReady()||mode!=Mode.PICKER||!floatingRideChrome||pickerVisible||!pickerResumed
                ||checkoutPreviewRunning()||googleMap.getCameraPosition().zoom<14f
                ||checkoutCasing==null||routePolyline==null||checkoutGeometry.isEmpty())return;
        List<LatLng> points=routePolyline.getPoints();
        if(points.size()<2)return;
        com.google.android.gms.maps.Projection projection=googleMap.getProjection();
        BitmapDescriptor arrow=iconCache.get("v84-route-arrow");
        if(arrow==null){
            int size=dp(10);
            Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);
            android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);paint.setStrokeWidth(dpF(1.6f));
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);paint.setStyle(android.graphics.Paint.Style.STROKE);
            android.graphics.Path path=new android.graphics.Path();
            path.moveTo(.25f*size,.63f*size);path.lineTo(.5f*size,.35f*size);path.lineTo(.75f*size,.63f*size);
            canvas.drawPath(path,paint);
            arrow=BitmapDescriptorFactory.fromBitmap(bitmap);iconCache.put("v84-route-arrow",arrow);
        }
        List<android.graphics.Point> used=new ArrayList<>();
        List<Marker> anchors=new ArrayList<>(waypointMarkers);
        if(pickupMarker!=null)anchors.add(pickupMarker);
        if(deliveryMarker!=null)anchors.add(deliveryMarker);
        List<android.graphics.Point> anchorPixels=new ArrayList<>();
        for(Marker anchor:anchors)anchorPixels.add(projection.toScreenLocation(anchor.getPosition()));
        // Bound projection calls on very large route geometry; never join sampled points.
        int stride=Math.max(1,(points.size()+599)/600);
        for(int i=1;i<points.size()&&directionMarkers.size()<3;i+=stride){
            android.graphics.Point a=projection.toScreenLocation(points.get(i-1));
            android.graphics.Point b=projection.toScreenLocation(points.get(i));
            double length=Math.hypot((double)b.x-a.x,(double)b.y-a.y);
            int x=(int)(((long)a.x+b.x)/2),y=(int)(((long)a.y+b.y)/2);
            if(length>=dp(24)&&x>dp(24)&&x<getWidth()-dp(24)&&y>dp(24)&&y<getHeight()-dp(24)){
                boolean near=false;
                for(android.graphics.Point q:anchorPixels)if(Math.hypot((double)x-q.x,(double)y-q.y)<dp(46))near=true;
                for(android.graphics.Point q:used)if(Math.hypot((double)x-q.x,(double)y-q.y)<dp(94))near=true;
                if(!near){
                    LatLng from=points.get(i-1),to=points.get(i);
                    if(Math.abs(from.longitude-to.longitude)<180){
                        LatLng center=new LatLng((from.latitude+to.latitude)/2,(from.longitude+to.longitude)/2);
                        float[] inverse=new float[2];
                        android.location.Location.distanceBetween(from.latitude,from.longitude,to.latitude,to.longitude,inverse);
                        Marker marker=googleMap.addMarker(new MarkerOptions().position(center).icon(arrow)
                                .flat(true).rotation(inverse[1]).anchor(.5f,.5f).zIndex(2.4f));
                        if(marker!=null){marker.setTag(directionTag);directionMarkers.add(marker);used.add(new android.graphics.Point(x,y));}
                    }
                }
            }
        }
    }

    private void removeCheckoutCasing() {
        clearCheckoutDirections();
        if(checkoutCasing!=null){checkoutCasing.remove();checkoutCasing=null;}
        for(Polyline line:rideAccessLines)line.remove();
        for(Polyline line:rideExtraRoads)line.remove();
        for(Polyline line:rideExtraCasings)line.remove();
        for(Polyline line:rideApproximateLines)line.remove();
        rideAccessLines.clear();rideExtraRoads.clear();rideExtraCasings.clear();rideApproximateLines.clear();
    }

    /** The underlying OSRM geometry is never snapped to the booking pins.
     * Dashed access links show off-road distance; disconnected legs stay separate. */
    void drawRideCheckoutRoute(JSONArray rawLegs,List<Boolean> approximate,String selection){
        if(!floatingRideChrome||!isReady()||pickerVisible||pickupMarker==null||deliveryMarker==null||rawLegs==null
                ||rawLegs.length()!=waypointMarkers.size()+1||approximate==null||approximate.size()!=rawLegs.length())return;
        String key=selection+"|"+rawLegs+"|"+approximate;
        if(key.equals(rideRouteKey)&&(routePolyline!=null||!rideExtraRoads.isEmpty()||!rideApproximateLines.isEmpty()))return;
        List<List<LatLng>> legs=new ArrayList<>();
        for(int i=0;i<rawLegs.length();i++){
            List<LatLng> leg=routePoints(rawLegs.optJSONArray(i));
            if(leg.size()<2)return;
            legs.add(leg);
        }
        clearRoute();
        List<LatLng> anchors=new ArrayList<>();
        anchors.add(pickupMarker.getPosition());
        for(Marker marker:waypointMarkers)anchors.add(marker.getPosition());
        anchors.add(deliveryMarker.getPosition());
        boolean contiguous=!approximate.contains(Boolean.TRUE);
        for(int i=1;i<legs.size();i++){
            List<LatLng> previous=legs.get(i-1);
            if(!previous.get(previous.size()-1).equals(legs.get(i).get(0))){contiguous=false;break;}
        }
        if(contiguous){
            JSONArray merged=new JSONArray();List<Integer> ends=new ArrayList<>();
            try{
                for(int i=0;i<legs.size();i++){
                    List<LatLng> leg=legs.get(i);
                    for(int j=i==0?0:1;j<leg.size();j++){
                        LatLng point=leg.get(j);
                        merged.put(new JSONArray().put(point.latitude).put(point.longitude));
                    }
                    if(i+1<legs.size())ends.add(merged.length()-1);
                }
                drawCheckoutRoute(merged,ends,selection);
            }catch(org.json.JSONException ignored){return;}
        }else{
            // Distinct road snaps must not create fake solid bridges. A network
            // fallback is approximate, and therefore never rendered as a blue road.
            for(int i=0;i<legs.size();i++){
                if(Boolean.TRUE.equals(approximate.get(i))){
                    rideApproximateLines.add(googleMap.addPolyline(new PolylineOptions().addAll(legs.get(i))
                            .width(dpF(4f)).color(0xFFFFC65A).zIndex(2f)
                            .pattern(java.util.Arrays.asList(new com.google.android.gms.maps.model.Dash(dpF(7f)),
                                    new com.google.android.gms.maps.model.Gap(dpF(5f))))));
                }else{
                    rideExtraCasings.add(rideRoadLine(legs.get(i),10f,0xFFFFFFFF,1.8f));
                    rideExtraRoads.add(rideRoadLine(legs.get(i),6f,0xFF0870ED,2f));
                }
            }
            applyCheckoutRouteColors();
            presentedCheckout=selection;
            if(pickerResumed)fitAll();
        }
        for(int i=0;i<legs.size();i++){
            List<LatLng> road=legs.get(i);
            addRideAccess(anchors.get(i),road.get(0));
            addRideAccess(anchors.get(i+1),road.get(road.size()-1));
        }
        rideRouteKey=key;
    }

    private Polyline rideRoadLine(List<LatLng> points,float width,int color,float z){
        return googleMap.addPolyline(new PolylineOptions().addAll(points).width(dpF(width)).color(color)
                .zIndex(z).geodesic(false).jointType(com.google.android.gms.maps.model.JointType.ROUND)
                .startCap(new com.google.android.gms.maps.model.RoundCap()).endCap(new com.google.android.gms.maps.model.RoundCap()));
    }
    private void addRideAccess(LatLng anchor,LatLng road){
        if(!RideMapMotion.needsAccessLine(CustomerGeoMath.distanceMeters(anchor.latitude,anchor.longitude,road.latitude,road.longitude)))return;
        // Neutral dotted connector: visual access gap, not a navigable road or fare geometry.
        java.util.List<com.google.android.gms.maps.model.PatternItem> pattern=java.util.Arrays.asList(
                new com.google.android.gms.maps.model.Dash(dpF(4f)),new com.google.android.gms.maps.model.Gap(dpF(4f)));
        rideAccessLines.add(googleMap.addPolyline(new PolylineOptions().add(anchor,road).width(dpF(4.5f))
                .color(0xFFF8FAFC).zIndex(2.2f).geodesic(false).pattern(pattern)));
        rideAccessLines.add(googleMap.addPolyline(new PolylineOptions().add(anchor,road).width(dpF(2.3f))
                .color(0xFF536C86).zIndex(2.3f).geodesic(false).pattern(pattern)));
    }

    public void drawRideRoute(JSONArray latLngPoints) {
        drawOsrmRoute(latLngPoints, "driver_accepted");
        fitAll();
    }

    void drawCheckoutRoute(JSONArray geometry, List<Integer> legEnds, String selection) {
        if(!catalogPreviewLines.isEmpty())clearCatalogPreview();
        if (!isReady() || pickerVisible || pickupMarker == null || deliveryMarker == null || geometry == null) return;
        endRoutePreparation();
        String geometryKey = selection + '|' + geometry;
        if (geometryKey.equals(checkoutGeometry) && routePolyline != null && checkoutCasing != null) {applyCheckoutRouteColors();return;}
        List<LatLng> points = routePoints(geometry);
        if (points.size() < 2) return;
        if(floatingRideChrome && shopDeliveryClick!=null && !waypointMarkers.isEmpty()
                && (legEnds==null || !validLegEnds(legEnds,points.size()))){
            List<Integer> projectedEnds=new ArrayList<>();
            points=insertProjectedStops(points,projectedEnds);
            legEnds=projectedEnds;
        }
        cancelCheckoutPreview();
        setRouteLine(points, 0xFF0870ED, 6f);
        if (checkoutCasing == null) {
            checkoutCasing = googleMap.addPolyline(new PolylineOptions().addAll(points).width(dpF(10)).zIndex(1.8f)
                    .jointType(com.google.android.gms.maps.model.JointType.ROUND)
                    .startCap(new com.google.android.gms.maps.model.RoundCap())
                    .endCap(new com.google.android.gms.maps.model.RoundCap()));
        } else checkoutCasing.setPoints(points);
        applyCheckoutRouteColors();
        checkoutGeometry = geometryKey;
        clearCheckoutDirections();
        // The camera idle callback updates arrows during subsequent zoom/pan.
        postDelayed(()->{if(geometryKey.equals(checkoutGeometry))refreshCheckoutDirections();},4000L);

        List<Marker> markers = new ArrayList<>();
        markers.add(pickupMarker);
        markers.addAll(waypointMarkers);
        markers.add(deliveryMarker);
        if (legEnds == null || !validLegEnds(legEnds, points.size())) legEnds = nearestLegEnds(points);
        if(floatingRideChrome){
            for(Polyline line:rideAccessLines)line.remove();
            rideAccessLines.clear();
            addRideAccess(pickupMarker.getPosition(),points.get(0));
            addRideAccess(deliveryMarker.getPosition(),points.get(points.size()-1));
            if(validLegEnds(legEnds,points.size()))
                for(int i=0;i<legEnds.size();i++)addRideAccess(waypointMarkers.get(i).getPosition(),points.get(legEnds.get(i)));
        }
        int width = routeViewportWidth(), height = routeViewportHeight();
        if (selection.equals(presentedCheckout)) {refreshCheckoutDirections();return;}
        presentedCheckout = selection;
        if (!checkoutAnimationsEnabled() || !pickerResumed || !validLegEnds(legEnds, points.size())
                || points.size()>1800 || width < dp(160) || height < dp(175)) {
            if (pickerResumed) {fitAll();refreshCheckoutDirections();}
            return;
        }

        LatLngBounds.Builder bounds = LatLngBounds.builder();
        for (LatLng point : points) bounds.include(point);
        for (Marker marker : markers) bounds.include(marker.getPosition());
        int padding = Math.min(dp(70), (Math.min(width, height) - dp(24)) / 2);
        CameraUpdate overview = transportBounds(bounds.build(), width, height, padding);
        checkoutAnimation = new CheckoutRouteAnimation(googleMap, routePolyline, checkoutCasing, points,
                markers, legEnds, getResources().getDisplayMetrics().density, overview,
                ()->{
                    if(geometryKey.equals(checkoutGeometry)&&pickerResumed&&!mapDestroyed){
                        CheckoutRouteAnimation effect=checkoutAnimation;
                        if(effect!=null&&effect.cinematicCompleted())CustomerPerformanceMetrics.routeVisual(getContext(),effect.visualDuration(),effect.renderedFrames(),effect.maxRenderGap());
                        refreshCheckoutDirections();
                    }
                },routeVisualTier());
        checkoutAnimation.start();
    }

    private boolean validLegEnds(List<Integer> legEnds, int pointCount) {
        if (legEnds.size() != waypointMarkers.size()) return false;
        int previous = 0;
        for (int end : legEnds) {
            if (end <= previous || end >= pointCount - 1) return false;
            previous = end;
        }
        return true;
    }

    private List<LatLng> insertProjectedStops(List<LatLng> points,List<Integer> ends){
        double[][] route=new double[points.size()][2];
        for(int i=0;i<points.size();i++){
            route[i][0]=points.get(i).latitude;route[i][1]=points.get(i).longitude;
        }
        List<LatLng> result=new ArrayList<>();
        double[] positions=new double[waypointMarkers.size()];
        double minimum=0;
        for(int i=0;i<positions.length;i++){
            LatLng stop=waypointMarkers.get(i).getPosition();
            minimum=RideMapMotion.routeProjection(route,stop.latitude,stop.longitude,minimum);
            positions[i]=minimum;
        }
        int next=0;
        for(int i=0;i<points.size()-1;i++){
            LatLng a=points.get(i),b=points.get(i+1);
            result.add(a);
            while(next<positions.length && positions[next]<=i+1){
                double f=Math.max(0,Math.min(1,positions[next]-i));
                result.add(new LatLng(a.latitude+(b.latitude-a.latitude)*f,
                        RideMapMotion.longitudeAt(a.longitude,b.longitude,f)));
                ends.add(result.size()-1);next++;
            }
        }
        result.add(points.get(points.size()-1));
        return result;
    }

    private List<Integer> nearestLegEnds(List<LatLng> points) {
        // TransShop returns complete geometry without leg boundaries. Snap each ordered marker
        // to a following vertex, leaving room for later stops and the destination.
        List<Integer> ends = new ArrayList<>();
        int first = 1;
        for (int i = 0; i < waypointMarkers.size(); i++) {
            LatLng stop = waypointMarkers.get(i).getPosition();
            double longitudeScale = Math.cos(Math.toRadians(stop.latitude));
            int last = points.size() - 1 - (waypointMarkers.size() - i);
            int nearest = -1;
            double best = Double.POSITIVE_INFINITY;
            for (int index = first; index <= last; index++) {
                LatLng point = points.get(index);
                double latitude = point.latitude - stop.latitude;
                double longitude = ((point.longitude - stop.longitude + 540) % 360 - 180) * longitudeScale;
                double squareDistance = latitude * latitude + longitude * longitude;
                if (squareDistance < best) {
                    best = squareDistance;
                    nearest = index;
                }
            }
            if (nearest < 0) return ends;
            ends.add(nearest);
            first = nearest + 1;
        }
        return ends;
    }

    void cancelCheckoutPreview() {
        cancelCheckoutAnimation(true);
    }

    private void cancelCheckoutAnimation(boolean stopCamera) {
        if (checkoutAnimation == null) return;
        boolean wasActive = checkoutAnimation.isActive();
        checkoutAnimation.cancel();
        checkoutAnimation = null;
        if (stopCamera && wasActive && googleMap != null) googleMap.stopAnimation();
    }

    private boolean checkoutPreviewRunning() {
        return checkoutAnimation != null && checkoutAnimation.isActive();
    }

    private int routeVisualTier(){
        if(CustomerPerformanceManager.isConstrained(getContext()))return 0;
        return CustomerPerformanceManager.isHigh(getContext())?2:1;
    }

    private boolean checkoutAnimationsEnabled() {
        if (android.os.Build.VERSION.SDK_INT >= 26) return ValueAnimator.areAnimatorsEnabled();
        return android.provider.Settings.Global.getFloat(getContext().getContentResolver(),
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
    }

    public void fitAll() {
        if (checkoutPreviewRunning() || !isReady()) return;
        LatLngBounds.Builder bounds = LatLngBounds.builder();
        int count = 0;
        if (pickupMarker != null) { bounds.include(pickupMarker.getPosition()); count++; }
        if (deliveryMarker != null) { bounds.include(deliveryMarker.getPosition()); count++; }
        for (Marker marker : waypointMarkers) {
            if (marker != null) { bounds.include(marker.getPosition()); count++; }
        }
        if (tripDriverMarker != null) { bounds.include(tripDriverMarker.getPosition()); count++; }
        if ((numberedRideStops || checkoutCasing != null) && routePolyline != null) {
            for (LatLng point : routePolyline.getPoints()) { bounds.include(point); count++; }
        }
        for(Polyline road:rideExtraRoads){
            for(LatLng point:road.getPoints()){bounds.include(point);count++;}
        }
        for(Polyline road:rideApproximateLines){
            for(LatLng point:road.getPoints()){bounds.include(point);count++;}
        }
        if (count == 0) return;
        try {
            CameraUpdate overview;
            if (count == 1) {
                overview = CameraUpdateFactory.newLatLngZoom(bounds.build().getCenter(), 16f);
            } else if (numberedRideStops || checkoutCasing != null) {
                int width = routeViewportWidth(), height = routeViewportHeight();
                if (width < 2 || height < 2) return;
                int padding = Math.min(dp(floatingRideChrome?42:66), Math.max(0, (Math.min(width, height) - dp(12)) / 2));
                overview = transportBounds(bounds.build(), width, height, padding);
            } else {
                overview = CameraUpdateFactory.newLatLngBounds(bounds.build(), dp(58));
            }
            if (checkoutAnimationsEnabled()) googleMap.animateCamera(overview);
            else googleMap.moveCamera(overview);
        } catch (Exception ignored) {}
    }

    public void fitPickupDelivery() {
        if (!isReady() || pickupMarker == null || deliveryMarker == null) return;
        LatLngBounds bounds = new LatLngBounds.Builder()
                .include(pickupMarker.getPosition())
                .include(deliveryMarker.getPosition())
                .build();
        try { googleMap.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, dp(64))); }
        catch (Exception ignored) {}
    }

    /** Fits the two package markers inside the measured TransSend viewport. */
    void fitPickupDeliveryInViewport() {
        if (checkoutPreviewRunning() || !isReady() || pickupMarker == null || deliveryMarker == null) return;
        int width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        LatLng pickup = pickupMarker.getPosition();
        LatLng delivery = deliveryMarker.getPosition();
        float[] distance = new float[1];
        android.location.Location.distanceBetween(pickup.latitude, pickup.longitude,
                delivery.latitude, delivery.longitude, distance);
        if (distance[0] < 5f) {
            boolean pickupOnLeft = pickup.longitude <= delivery.longitude;
            pickupMarker.setAnchor(pickupOnLeft ? 1f : 0f, 1f);
            deliveryMarker.setAnchor(pickupOnLeft ? 0f : 1f, 1f);
            googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(pickup, 17f));
            return;
        }
        resetPickupDeliveryAnchors();
        int padding = Math.min(dp(58), Math.min(width, height) / 3);
        LatLngBounds bounds = new LatLngBounds.Builder().include(pickup).include(delivery).build();
        googleMap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, width, height, padding));
    }

    void resetPickupDeliveryAnchors() {
        if (pickupMarker != null) pickupMarker.setAnchor(markerAnchorX(false),markerAnchorY(false));
        if (deliveryMarker != null) deliveryMarker.setAnchor(markerAnchorX(true),markerAnchorY(true));
    }

    public void onStartMap() { if(mapDestroyed)return; try { nativeMapView.onStart(); } catch (Exception ignored) {} }
    public void onResumeMap() { if(mapDestroyed)return; pickerResumed = true; post(this::refreshCheckoutDirections); if(localRoadOverlay!=null)localRoadOverlay.active(true); refreshPinHover(); try { nativeMapView.onResume(); } catch (Exception ignored) {} }
    public void onPauseMap() { if(mapDestroyed)return; pickerResumed = false; endRoutePreparation(); clearCheckoutDirections(); if(localRoadOverlay!=null)localRoadOverlay.active(false); cancelCheckoutAnimation(true); cancelPinMotion(); settleRideDriverMarkers(); if (driverAnimator != null) driverAnimator.cancel(); try { nativeMapView.onPause(); } catch (Exception ignored) {} }
    public void onStopMap() { if(mapDestroyed)return; try { nativeMapView.onStop(); } catch (Exception ignored) {} }
    public void onDestroyMap() {
        if(mapDestroyed)return;
        mapDestroyed=true;
        endRoutePreparation();
        if(localRoadOverlay!=null){localRoadOverlay.close();localRoadOverlay=null;}
        pickerResumed = false;
        cancelCheckoutAnimation(true);
        cancelPinMotion();
        TransivaNetworkMonitor.removeListener(networkListener);
        if(floatingRideChrome){clearOnlineDrivers();clearRoute();}
        try { if (driverAnimator != null) driverAnimator.cancel(); } catch (Exception ignored) {}
        if(merchantClusters!=null){merchantClusters.close();merchantClusters=null;}
        PremiumBuildingTiles.forget(googleMap);
        try { nativeMapView.onDestroy(); } catch (Exception ignored) {}
        googleMap = null;
        iconCache.clear();
        floatingHeaderShade=null;
        ready = false;
    }
    public void onLowMemoryMap() { iconCache.clear(); if(!mapDestroyed)try { nativeMapView.onLowMemory(); } catch (Exception ignored) {} }
    public void onSaveInstanceStateMap(Bundle out) { try { nativeMapView.onSaveInstanceState(out); } catch (Exception ignored) {} }

    private BitmapDescriptor shopPin(int resId) {
        return icon(resId, SHOP_PIN_WIDTH_DP, SHOP_PIN_HEIGHT_DP);
    }

    private BitmapDescriptor icon(int resId, int widthDp, int heightDp) {
        String key = resId + ":" + widthDp + "x" + heightDp;
        BitmapDescriptor cached = iconCache.get(key);
        if (cached != null) return cached;
        try {
            Bitmap raw = BitmapFactory.decodeResource(getResources(), resId);
            if (raw == null) return BitmapDescriptorFactory.defaultMarker();
            Bitmap scaled = Bitmap.createScaledBitmap(raw, dp(widthDp), dp(heightDp), true);
            BitmapDescriptor descriptor = BitmapDescriptorFactory.fromBitmap(scaled);
            iconCache.put(key, descriptor);
            if (scaled != raw) try { raw.recycle(); } catch (Exception ignored) {}
            return descriptor;
        } catch (Exception e) {
            return BitmapDescriptorFactory.defaultMarker();
        }
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    private float dpF(float v) { return v * getResources().getDisplayMetrics().density; }
    private static boolean valid(double lat, double lng) {
        return Double.isFinite(lat) && Double.isFinite(lng) && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180 && !(lat == 0 && lng == 0);
    }
    private static double normalize(double b) { b %= 360d; return b < 0 ? b + 360d : b; }
    private static boolean empty(String s) { return s == null || s.trim().isEmpty(); }
    private static String join(String a, String b) {
        if (empty(a)) return empty(b) ? "" : b;
        if (empty(b)) return a;
        return a + " • " + b;
    }
}
