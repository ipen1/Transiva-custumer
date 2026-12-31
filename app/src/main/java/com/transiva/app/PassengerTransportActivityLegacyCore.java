package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.Address;
import android.location.Geocoder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.ScrollView;
import android.text.Editable;
import android.text.TextWatcher;
import android.content.ClipboardManager;
import android.content.ClipData;

import com.google.android.gms.common.api.ApiException;
import android.util.Log;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.libraries.places.api.Places;
import com.google.android.libraries.places.api.model.Place;
import com.google.android.libraries.places.api.net.PlacesClient;
import com.google.android.libraries.places.api.net.FetchPlaceRequest;
import com.google.android.libraries.places.api.model.AutocompleteSessionToken;
import com.google.android.libraries.places.api.model.RectangularBounds;
import com.google.android.libraries.places.api.model.CircularBounds;
import com.google.android.libraries.places.api.net.SearchNearbyRequest;

import org.json.JSONObject;
import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
class PassengerTransportActivityLegacyCore extends CustomerAdaptiveActivity {



    private JSONObject stopPricing;
    private TextView stopPricingText;
    private int maxStopCount() { return CustomerStopPricing.maxStops(stopPricing); }
    private void applyStopPricing(JSONObject rule) {
        if(rule==null)return;
        stopPricing=rule;
        if (waypointDraft && ecosystemFeatures.waypoints.length() >= maxStopCount()) {
            removeWaypointAt(ecosystemFeatures.waypoints.length());
            return;
        }
        updateStopSummary();
        updateWaypointButton();
    }
    private JSONObject finalFareQuote;
    private SmartRoutingQuote pricedRoad;
    private final RideFareBridgeV84 fareBridge=new RideFareBridgeV84();
    private CustomerTransportSession fareBridgeOwner;
    private boolean quoteSearchCatalog;
    private void ensureFareBridgeSession(){
        if(fareBridgeOwner==null||!fareBridgeOwner.matches(this)){
            if(fareBridgeOwner!=null){
                locationQuoteReady=false;finalFareQuote=null;pricedRoad=null;quoteValidUntil=0L;
                fareInputKey="";routeChoice.clear();quoteLoading=false;++quoteVersion;
                featureRuntime.cancel("ride-fare-quote");
            }
            fareBridge.clear();
            instantPricing=null;instantPricingUntil=0L;instantPricingPending="";instantPricingKey="";instantPricingRetryAfter=0L;
            fareBridgeOwner=CustomerTransportSession.capture(this);
        }
    }
    private final SmartRoutingQuote.Choice routeChoice=new SmartRoutingQuote.Choice();
    private String routeKey(){return (isCarService()?"car|":"motor|")+SmartRoutingQuote.key(pickupLat,pickupLng,deliveryLat,deliveryLng,ecosystemFeatures.waypoints);}
    private void chooseRoad(){
        SmartRoutingQuote road=pricedRoad;
        if(road==null||!locationQuoteReady||ordering||editingCheckoutPoint)return;
        String key=routeKey();
        road.chooseCatalog(this,mapView,hash->{
            if(road!=pricedRoad||!locationQuoteReady||ordering||!key.equals(routeKey()))return;
            if(SmartRoutingQuote.REQUEST_GOOGLE.equals(hash)){nextGoogleRoute=true;hash="";}
            if(road.hash.equals(hash))return;
            JSONObject option=hash==null?null:road.optionFor(hash);
            if(option!=null){
                fareBridge.rememberOptionDistance(key,hash,option,android.os.SystemClock.elapsedRealtime());
                if(mapView!=null)mapView.clearRoute();
            }
            routeChoice.set(key,hash);fareInputKey="";forceFullRoute=hash==null||hash.isEmpty();nextRouteCatalog=forceFullRoute;requestPaymentQuote();
        });
    }
    private String freeStopTime() {
        return CustomerStopPricing.freeTime(stopPricing);
    }
    private void updateStopSummary() {
        if(stopPricingText==null)return;
        int count=ecosystemFeatures.waypoints.length();
        stopPricingText.setVisibility(count>0 && stopPricing!=null?View.VISIBLE:View.GONE);
        if(count>0 && stopPricing!=null){
            int fee=CustomerStopPricing.stopFee(stopPricing, finalFareQuote, count);
            stopPricingText.setText(count+" singgah"+(fee>0?" · Rp"+formatMoney(fee):"")+"\nTunggu gratis "+freeStopTime()+(stopPricing==null?"":" · lalu Rp"+formatMoney(stopPricing.optInt("rate_per_minute"))+"/menit"));
        }
    }
    private void showFinalFareDetails() {
        JSONObject q=finalFareQuote;
        StringBuilder body=new StringBuilder();
        if(q!=null){
            int original=q.optInt("original_price"),stops=q.optInt("stop_fee");
            body.append("Ongkir seluruh rute: Rp").append(formatMoney(Math.max(0,original-stops)));
            if(stops>0)body.append("\nBiaya persinggahan: Rp").append(formatMoney(stops));
            if(q.optInt("voucher_discount")>0)body.append("\nVoucher: −Rp").append(formatMoney(q.optInt("voucher_discount")));
            if(q.optInt("point_discount")>0)body.append("\nPoin: −Rp").append(formatMoney(q.optInt("point_discount")));
            body.append("\nTotal sebelum biaya tunggu: Rp").append(formatMoney(q.optInt("price")));
        }else body.append("Tarif sedang disiapkan. Tunggu hingga total muncul sebelum memesan.");
        if(stopPricing!=null) body.append("\n\nWaktu tunggu di jemput, singgah dan tujuan: gratis ")
                .append(freeStopTime()).append(", lalu Rp").append(formatMoney(stopPricing.optInt("rate_per_minute")))
                .append(" per menit tambahan yang dimulai. Biaya tunggu dihitung terpisah.");
        TransivaAlertDialogBuilder detail=new TransivaAlertDialogBuilder(this);
        if(pricedRoad!=null)detail.setNegativeButton("Pilihan rute",(d,w)->chooseRoad());
        detail.setTitle("Rincian perjalanan").setMessage(body.toString())
                .setNeutralButton("Opsi perjalanan", (dialog, which) -> {
                    if (checkoutOptions != null) checkoutOptions.run();
                }).setPositiveButton("Tutup", null).show();
    }
    private void compactBookingButton(Button button) {
        button.setTextSize(11);button.setMinHeight(0);button.setMinimumHeight(0);button.setMinWidth(0);button.setMinimumWidth(0);
        button.setSingleLine(true);button.setEllipsize(android.text.TextUtils.TruncateAt.END);button.setIncludeFontPadding(false);button.setPadding(dp(8),0,dp(8),0);
        flatRideButton(button);
    }
    private void loadStopPricing() {
        featureRuntime.execute(() -> {try {
            JSONObject payload=new JSONObject().put("service_type",isCarService()?"Transcar":"Transbike");
            JSONObject result=postJson(BASE_URL+"server/ride_stop_config.php",payload);
            featureRuntime.post(mainHandler,() -> {if(!destroyed&&result.optBoolean("success"))applyStopPricing(result.optJSONObject("stop_pricing"));});
        }catch(Exception ignored){}},() -> {});
    }
    protected boolean isCarService() { return false; }
    protected String serviceName() { return isCarService() ? "Transcar" : "TransRide"; }
    protected String offerService() { return isCarService() ? "TransCar" : "TransRide"; }
    protected String driverType() { return isCarService() ? "car" : "bike"; }
    protected String serviceTitle() { return isCarService() ? "TransCar" : "TransRide"; }
    protected String orderButtonText() { return isCarService() ? "🚘 Order Mobil" : "🏍️ Order Motor"; }
    protected String orderNoun() { return isCarService() ? "mobil" : "motor"; }

    protected final CustomerFeatureRuntimeController featureRuntime =
            new CustomerFeatureRuntimeController(CustomerRealtimeCoordinator.Role.SEARCH);
    protected CustomerGeocodingRepository geocodingRepository;

    protected static final String BASE_URL = "https://transiva.my.id/";
    protected static final String CREATE_ORDER_URL = BASE_URL + "server/createOrder.php";
    protected static final String PAYMENT_QUOTE_URL = BASE_URL + "server/ride_payment_quote.php";
    protected static final String HEMAT_STATUS_URL = BASE_URL + "server/customer_point_status.php";
    protected static final String RESOLVE_MAPS_URL = BASE_URL + "server/resolve_google_maps.php";
    protected static final String GET_BUSINESSES_URL = BASE_URL + "server/getBusinesses.php";
    protected static final String GET_LAUNDRIES_URL = BASE_URL + "server/admin_get_laundries.php";
    protected static final String GET_ONLINE_DRIVERS_URL = BASE_URL + "server/get_map_drivers.php";
    protected static final int REQ_LOCATION = 44;
    protected static final int TIMEOUT_MS = 25000;

    protected final Handler mainHandler = new Handler(Looper.getMainLooper());

    protected TransivaGoogleMapView mapView;
    protected TextView pickupText, deliveryText, fareText, paymentSummaryText, driverAvailabilityText;
    protected TextView distanceInfoText, originalPriceText, finalPriceText, discountInfoText, wizardStepText;
    protected Button voucherChoiceBtn, noteChoiceBtn, paymentChoiceBtn;
    protected LinearLayout bookingDetailsCard;
    private boolean editingCheckoutPoint;
    private android.window.OnBackInvokedCallback checkoutBackCallback;
    protected EditText googleMapInput, noteInput, voucherInput;
    private String driverNoteDraft = "";
    protected Button pickupBtn, deliveryBtn, gpsBtn, orderBtn, backBtn, useLinkBtn;
    protected ProgressBar progressBar;

    protected boolean mapReady = false;
    // 2.2: preview lokasi peta terpisah dari tujuan yang sudah dikonfirmasi.
    protected volatile boolean deliverySelectionLocked = false;
    protected volatile String pendingDeliveryTitle = "";
    protected volatile String pendingDeliverySubtitle = "";
    // 2.4: guards reverse-geocode/Places callbacks so an older map position can never overwrite the latest candidate.
    protected volatile long destinationResolveGeneration = 0L;

    // 2.5 API Saver: keep Google Places traffic intentionally low.
    protected static final int PLACES_MIN_QUERY_CHARS = 3;
    protected static final long PLACES_DEBOUNCE_MS = 700L;
    protected static final long PLACES_ERROR_COOLDOWN_MS = 30L * 60L * 1000L;
    protected volatile long placesCooldownUntilMs = 0L;
    protected final java.util.LinkedHashMap<String, String> nearbyLandmarkCache = new java.util.LinkedHashMap<String, String>() {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, String> e) { return size() > 48; }
    };
    protected boolean ordering = false;
    protected String mode = "pickup";

    /*
     * SATU-SATUNYA PENGATURAN UKURAN MARKER JEMPUT/TUJUAN.
     *
     * Marker center Android dan marker tersimpan Leaflet memakai ukuran yang sama.
     * Cukup ubah angka MARKER_WIDTH_DP untuk memperbesar atau memperkecil semuanya.
     *
     * Rekomendasi:
     * 36 = kecil
     * 40 = sedang
     * 44 = besar
     */
    protected static final int MARKER_WIDTH_DP = 40;

    // Rasio mengikuti file ikon asli (46 x 58).
    protected static final int MARKER_HEIGHT_DP =
            Math.round(MARKER_WIDTH_DP * 58f / 46f);

    protected static final int MARKER_BOX_WIDTH_DP = MARKER_WIDTH_DP;
    protected static final int MARKER_BOX_HEIGHT_DP = MARKER_HEIGHT_DP;
    protected static final int MARKER_IMAGE_WIDTH_DP = MARKER_WIDTH_DP;
    protected static final int MARKER_IMAGE_HEIGHT_DP = MARKER_HEIGHT_DP;

    protected static final int MARKER_ANCHOR_X_PX =
            MARKER_BOX_WIDTH_DP / 2;

    protected static final int MARKER_ANCHOR_Y_PX =
            Math.max(1, MARKER_IMAGE_HEIGHT_DP - 2);
    protected String username = "";
    protected String authToken = "";
    protected String paymentMethod = "cash";
    protected String scheduledAt = "";
    protected String priceMode = "standard";
    protected int familyMemberId = 0;
    protected final RideEcosystemFeatures ecosystemFeatures = new RideEcosystemFeatures();
    protected Button waypointBtn, groupRideBtn, safetyRideBtn, familyBtn;
    protected LinearLayout waypointHeaderRows;
    protected LinearLayout ecosystemRow;
    protected SplitBillManager splitBillManager;
    protected int lastQuotedFare = 0;
    protected int royaltyOriginalFare = 0;
    protected boolean selectingWaypoint = false;
    private boolean waypointDraft;
    private boolean checkoutRouteExpanded, checkoutRouteVisible;
    private ScrollView routeEditor;
    private FrameLayout floatingPage;
    private View floatingHeaderShade;
    private TextView premiumFareStatus;
    private Button premiumPointsButton;
    private int premiumPointBalance=-1;
    private boolean premiumPointsApplied;
    private int confirmedAvailabilityGeneration = -1;
    private LinearLayout floatingTop, floatingDock;
    private FrameLayout floatingMap;
    private int chromeTop, chromeBottom, chromeLeft;
    private boolean searchDockHidden;
    private LinearLayout collapsedRoute;
    private LinearLayout pickPointBar;
    private Button pickPointAction;
    private TextView routePickup, routeDestination;
    private Button editRouteButton, stopChip, fitRouteButton;
    private Runnable checkoutOptions;
    private int waypointEditIndex = -1;
    protected String familyMemberName = "";
    protected boolean smartFavoriteIntent = false;
    protected int userId = 0;

    protected double pickupLat = 0, pickupLng = 0;
    protected double deliveryLat = 0, deliveryLng = 0;
    protected double centerLat = -0.018137, centerLng = 120.087380;
    protected double pickLat = 0, pickLng = 0;

    protected String pickupAddress = "Lokasi Jemput";
    protected String deliveryAddress = "Lokasi Pengantaran";
    protected boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        geocodingRepository = new CustomerGeocodingRepository(this);
        initializePlacesAutocomplete();
        splitBillManager = new SplitBillManager(this, (key,size,ready) -> { ecosystemFeatures.groupSize=size; ecosystemFeatures.splitFareMode=size>1?"custom":"none"; if(groupRideBtn!=null) groupRideBtn.setText(size>1 ? (ready?"✅ Split "+size:"⏳ Split "+size) : "💳 Split Pay"); });
        try {
            CustomerWindowPolicy.status(getWindow(), Color.parseColor("#072450"));
            CustomerWindowPolicy.navigation(getWindow(), Color.parseColor("#071426"));
        } catch (Exception ignored) {}

        readUser();
        familyMemberId = getIntent() == null ? 0 : getIntent().getIntExtra("family_member_id", 0);
        familyMemberName = getIntent() == null ? "" : firstNonEmpty(getIntent().getStringExtra("family_member_name"), "");
        if (getIntent() != null && getIntent().getBooleanExtra("split_pay_entry", false)) paymentMethod = "balance";
        if (savedInstanceState != null) {
            driverNoteDraft = savedInstanceState.getString("driver_note_draft", "");
            waypointDraft = savedInstanceState.getBoolean("waypoint_draft");
            try {
                JSONArray stops = new JSONArray(savedInstanceState.getString("waypoints", "[]"));
                for (int i = 0; i < stops.length() && i < CustomerStopPricing.MAX_STOPS; i++) {
                    JSONObject stop = stops.optJSONObject(i);
                    if (stop != null && validCoord(stop.optDouble("latitude"), stop.optDouble("longitude"))) {
                        ecosystemFeatures.waypoints.put(stop);
                    }
                }
                resequenceWaypoints();
            } catch (org.json.JSONException ignored) {}
        }
        buildLayout();
        loadStopPricing();
        String royaltyVoucher=getIntent()==null?"":getIntent().getStringExtra("royalty_voucher_code");
        if (royaltyVoucher != null && !royaltyVoucher.isEmpty() && voucherInput != null) {
            voucherInput.setText(royaltyVoucher);
            updateVoucherAction(true, 0);
        }

        applySmartFavoriteIntent();
        CustomerBestOffer.load(this, offerService(), offer -> featureRuntime.post(mainHandler, () -> {
            if (offer != null && voucherInput != null && voucherInput.getText().toString().trim().isEmpty()) {
                String code = offer.optString("promo_code", "").trim();
                if (!code.isEmpty()) {
                    voucherInput.setText(code);
                    updateVoucherAction(true, 0);
                }
            }
        }));
        applySharedLocationIntent();
        requestLocationIfNeeded();
        if (savedInstanceState == null && getIntent() != null
                && getIntent().getBooleanExtra("focus_destination_search", false)) {
            mode = "delivery";
            featureRuntime.post(mainHandler, () -> { if (!destroyed) openDestinationAutocomplete(); });
        }
    }

    protected void readUser() {
        SharedPreferences sp = getSharedPreferences("transiva", MODE_PRIVATE);

        try {
            SessionManager session = new SessionManager(this);
            // Token dibaca terpisah dari status session agar session lama yang masih valid
            // tetap dapat dimigrasikan oleh SessionManager.getToken().
            authToken = session.getToken();
            if (session.isLoggedIn()) {
                username = firstNonEmpty(
                        session.getUsername(),
                        session.getName(),
                        sp.getString("username", ""),
                        sp.getString("user_username", ""),
                        sp.getString("player_username", "")
                );

                try {
                    userId = Integer.parseInt(firstNonEmpty(
                            session.getId(),
                            session.getUserId(),
                            String.valueOf(sp.getInt("user_id", 0)),
                            String.valueOf(sp.getInt("id", 0)),
                            "0"
                    ));
                } catch (Exception ignored) {
                    userId = 0;
                }

                return;
            }
        } catch (Exception ignored) {}

        username = firstNonEmpty(
                sp.getString("username", ""),
                sp.getString("user_username", ""),
                sp.getString("player_username", "")
        );

        userId = sp.getInt(
                "user_id",
                sp.getInt("id", 0)
        );

        if (userId <= 0) {
            try {
                userId = Integer.parseInt(firstNonEmpty(
                        sp.getString("user_id", ""),
                        sp.getString("id", ""),
                        "0"
                ));
            } catch (Exception ignored) {
                userId = 0;
            }
        }
    }

    protected void buildLayout() {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Color.parseColor("#F4F8FD"));

        floatingPage = page;
        final int screenHeightDp = getResources().getConfiguration().screenHeightDp;
        final boolean compactScreen = screenHeightDp < 700;
        page.setClipChildren(false);

        /* =========================
         * HEADER COMPACT
         * ========================= */
        LinearLayout topCard = new LinearLayout(this);
        topCard.setOrientation(LinearLayout.VERTICAL);
        topCard.setPadding(0, 0, 0, dp(3));
        floatingTop = topCard;
        FrameLayout.LayoutParams topPosition = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.LEFT);
        topPosition.setMargins(dp(10),dp(4),dp(10),0);
        page.addView(topCard, topPosition);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(0,0,0,0);
        CustomerAppSettings.preserveArtwork(titleRow);
        topCard.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));
        backBtn = smallButton("‹", "#B5132944", "#FFFFFF", "#50FFFFFF");
        backBtn.setBackground(new android.graphics.drawable.InsetDrawable(
                rideRipple("#B5132944","#50FFFFFF",20),dp(2)));
        flatRideButton(backBtn);
        backBtn.setTextSize(25);
        backBtn.setIncludeFontPadding(false);
        backBtn.setMinWidth(0);
        backBtn.setPadding(0, 0, 0, 0);
        backBtn.setElevation(0);
        backBtn.setMinimumHeight(0); backBtn.setMinHeight(0);
        LinearLayout.LayoutParams backSpace = new LinearLayout.LayoutParams(dp(39),dp(39));
        backSpace.rightMargin=dp(4);
        titleRow.addView(backBtn, backSpace);

        titleRow.addView(SmartRidePremiumUi.brand(this,serviceTitle()), new LinearLayout.LayoutParams(0,-2,1));
        editRouteButton = smallButton("Ubah rute", "#FFFFFF", "#075BDD", "#A9CCFF");
        compactBookingButton(editRouteButton);
        editRouteButton.setMinHeight(dp(36));
        editRouteButton.setMinimumHeight(dp(36));
        editRouteButton.setBackground(rideRipple("#F4FFFFFF","#C7E0FF",12));
        editRouteButton.setOnClickListener(v -> toggleCheckoutRoute());
        titleRow.addView(editRouteButton, new LinearLayout.LayoutParams(-2, dp(36)));
        wizardStepText = text("", 10, "#0B7CFF", true);
        wizardStepText.setVisibility(View.GONE);
        topCard.addView(wizardStepText);

        collapsedRoute = new LinearLayout(this);
        collapsedRoute.setGravity(Gravity.CENTER_VERTICAL);
        collapsedRoute.setPadding(dp(10), dp(4), dp(6), dp(4));
        SmartRidePremiumUi.card(collapsedRoute);
        collapsedRoute.setElevation(dp(2));
        LinearLayout routeLabels = new LinearLayout(this) {
            private final Paint connector = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                if(getChildCount()<2)return;
                View a=getChildAt(0),b=getChildAt(getChildCount()-1);
                float x=getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?getWidth()-dp(9):dp(9);
                float from=a.getTop()+a.getHeight()/2f+dp(8);
                float to=b.getTop()+b.getHeight()/2f-dp(8);
                if(to<=from)return;
                connector.setColor(CustomerAppSettings.isDarkMode(getContext())?0xff7892ad:0xffa9b9cb);
                connector.setStrokeWidth(Math.max(1,dp(1)));
                connector.setStrokeCap(Paint.Cap.ROUND);
                connector.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(2),dp(2)},0));
                canvas.drawLine(x,from,x,to,connector);
            }
        };
        routeLabels.setWillNotDraw(false);
        routeLabels.setOrientation(LinearLayout.VERTICAL);
        routePickup = checkoutEndpoint("Jemput", "#15803D", "pickup");
        routeDestination = checkoutEndpoint("Tujuan", "#DC2626", "delivery");
        routeLabels.addView(routePickup);
        View rule=new View(this);rule.setBackgroundColor(0xffe3eaf1);
        LinearLayout.LayoutParams ruleLp=new LinearLayout.LayoutParams(-1,dp(1));ruleLp.leftMargin=dp(23);ruleLp.rightMargin=dp(5);
        routeLabels.addView(rule,ruleLp);
        routeLabels.addView(routeDestination);
        collapsedRoute.addView(routeLabels, new LinearLayout.LayoutParams(0, -2, 1));
        stopChip = smallButton("Singgah", "#FFF6E8", "#99520C", "#F0D8AB");
        compactBookingButton(stopChip);
        stopChip.setMinHeight(dp(36));
        stopChip.setMinimumHeight(dp(36));
        SmartRidePremiumUi.stop(stopChip);
        stopChip.setOnClickListener(v -> {
            if (ecosystemFeatures.waypoints.length() == 0 && maxStopCount() > 0) showWaypointDialog();
            else toggleCheckoutRoute();
        });
        collapsedRoute.addView(stopChip, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams summarySpace = new LinearLayout.LayoutParams(-1, -2);
        summarySpace.setMargins(0, dp(4), 0, dp(2));
        topCard.addView(collapsedRoute, summarySpace);

        routeEditor = new ScrollView(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int available = getResources().getConfiguration().screenHeightDp;
                int max = dp(Math.max(90, Math.min(300, Math.round(available * .43f))));
                if (floatingPage != null && floatingPage.getHeight() > 0 && floatingDock != null) {
                    androidx.core.graphics.Insets bars=CustomerWindowPolicy.floatingRideBars(getWindow());
                    int remaining = floatingPage.getHeight() - floatingDock.getHeight() - bars.top - bars.bottom - dp(68);
                    max = Math.min(max, Math.max(dp(64), remaining));
                }
                if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
                    max = Math.min(max, MeasureSpec.getSize(heightSpec));
                }
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
            }
        };
        routeEditor.setFillViewport(false);
        routeEditor.setPadding(dp(3),dp(3),dp(3),dp(3));
        routeEditor.setVerticalScrollBarEnabled(false);
        routeEditor.setBackground(roundStroke("#F5FFFFFF","#D9E6F5",dp(15),1));
        routeEditor.setElevation(dp(2));
        routeEditor.setClipToPadding(false);
        LinearLayout.LayoutParams editorSpace = new LinearLayout.LayoutParams(-1,-2);
        editorSpace.topMargin=dp(6);
        topCard.addView(routeEditor, editorSpace);
        LinearLayout pointRow = new LinearLayout(this);
        pointRow.setOrientation(LinearLayout.VERTICAL);
        routeEditor.addView(pointRow, new ScrollView.LayoutParams(-1, -2));

        pickupBtn = compactPointButton("Jemput", "Lokasi Anda", "#116138");
        deliveryBtn = compactPointButton("Tujuan", "Mau ke mana?", "#B8201A");
        pickupBtn.setBackground(rideRipple("#F1FAF6","#DCEDE5",11));
        deliveryBtn.setBackground(rideRipple("#FFF5F4","#F3DFDF",11));
        pickupBtn.setMinimumHeight(dp(40));
        deliveryBtn.setMinimumHeight(dp(40));
        pickupBtn.setTextSize(12);
        deliveryBtn.setTextSize(12);
        pickupBtn.setCompoundDrawablePadding(dp(7));
        deliveryBtn.setCompoundDrawablePadding(dp(7));
        pickupBtn.setCompoundDrawablesRelative(pointGlyph(R.drawable.ic_booking_pickup,17),null,pointGlyph(R.drawable.ic_smart_search,16),null);
        deliveryBtn.setCompoundDrawablesRelative(pointGlyph(R.drawable.ic_booking_destination,17),null,
                pointGlyph(R.drawable.ic_smart_search,16),null);
        pointCardText(pickupBtn, "Jemput\nLokasi Anda");
        pointCardText(deliveryBtn, "Tujuan\nMau ke mana?");
        pointRow.addView(pickupBtn, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams deliveryLp = new LinearLayout.LayoutParams(-1, -2);
        deliveryLp.setMargins(0, dp(3), 0, 0);
        waypointHeaderRows = new LinearLayout(this);
        waypointHeaderRows.setOrientation(LinearLayout.VERTICAL);
        pointRow.addView(waypointHeaderRows, new LinearLayout.LayoutParams(-1, -2));
        pointRow.addView(deliveryBtn, deliveryLp);
        pointUtilityRow = new LinearLayout(this);
        pointUtilityRow.setGravity(Gravity.CENTER_VERTICAL);
        pickupGpsBadge = text("GPS sedang mencari…", 11, "#875217", false);
        pickupGpsBadge.setSingleLine(true);
        pickupGpsBadge.setEllipsize(android.text.TextUtils.TruncateAt.END);
        pickupGpsBadge.setPadding(dp(4), 0, dp(4), 0);
        pickupGpsBadge.setGravity(Gravity.CENTER_VERTICAL);
        pickupGpsBadge.setCompoundDrawablePadding(dp(4));
        pickupGpsBadge.setCompoundDrawablesRelative(pointGlyph(R.drawable.ic_booking_gps,14),null,null,null);
        pickupGpsBadge.setOnClickListener(v -> showGpsPickupDialog());
        pointUtilityRow.addView(pickupGpsBadge, new LinearLayout.LayoutParams(0, dp(35), 1));
        waypointHeaderAdd = smallButton("＋ Singgah", "#FFF6E8", "#99520C", "#F0D8AB");
        compactBookingButton(waypointHeaderAdd);
        waypointHeaderAdd.setBackground(rideRipple("#FFF6E8","#F0D8AB",11));
        waypointHeaderAdd.setContentDescription("Tambah persinggahan, opsional, maksimal tiga titik");
        waypointHeaderAdd.setOnClickListener(v -> showWaypointDialog());
        pointUtilityRow.addView(waypointHeaderAdd, new LinearLayout.LayoutParams(dp(88), dp(34)));
        pointRow.addView(pointUtilityRow, new LinearLayout.LayoutParams(-1, -2));
        refreshWaypointHeader();

        pickupText = text("Penjemputan: belum dipilih", 9, "#334155", false);
        deliveryText = text("Pengantaran: belum dipilih", 9, "#334155", false);
        pickupText.setVisibility(View.GONE);
        deliveryText.setVisibility(View.GONE);

        // Input teknis tersembunyi untuk resolver link Google Maps.
        // UI publik cukup dua field di atas agar tidak membingungkan pengguna awam.
        googleMapInput = new EditText(this);
        googleMapInput.setVisibility(View.GONE);
        topCard.addView(googleMapInput, new LinearLayout.LayoutParams(1, 1));
        useLinkBtn = new Button(this);
        useLinkBtn.setVisibility(View.GONE);

        /* =========================
         * MAP - PRIORITAS RUANG UTAMA
         * ========================= */
        FrameLayout mapBox = new FrameLayout(this);
        mapBox.setBackgroundColor(0xff10243b);
        floatingMap=mapBox;
        page.addView(mapBox, 0, new FrameLayout.LayoutParams(-1,-1));
        // A non-interactive fade below the header keeps white lettering readable
        // over both bright satellite imagery and the standard map.
        floatingHeaderShade=new View(this);
        floatingHeaderShade.setBackground(DeliveryMapChrome.headerShade(false));
        floatingHeaderShade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        CustomerAppSettings.preserveArtwork(floatingHeaderShade);
        page.addView(floatingHeaderShade,1,new FrameLayout.LayoutParams(-1,dp(104),Gravity.TOP|Gravity.LEFT));

        mapView = new TransivaGoogleMapView(this, TransivaGoogleMapView.Mode.PICKER);
        mapView.setLocalRoadProfile(isCarService()?"car":"motor");
        mapView.enableFloatingRideChrome();
        mapView.setFloatingHeaderShade(floatingHeaderShade);
        mapView.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->{
            if (checkoutRouteVisible && !editingCheckoutPoint && !selectingWaypoint
                    && (r-l!=oldR-oldL || b-t!=oldB-oldT)) mapView.post(()->{
                if (!destroyed && !editingCheckoutPoint && checkoutRouteVisible) mapView.fitAll();
            });
        });
        FrameLayout.LayoutParams webLp = new FrameLayout.LayoutParams(-1, -1);
        mapView.useNumberedRideStops();
        mapBox.addView(mapView, webLp);
        mapView.initialize(null, new TransivaGoogleMapView.Listener() {
            @Override public void onReady(double lat, double lng) {
                mapReady = true;
                if (pickPointAction != null) pickPointAction.setEnabled(!ordering);
                centerLat = lat; centerLng = lng; pickLat = lat; pickLng = lng;
                if (smartFavoriteIntent && validCoord(deliveryLat, deliveryLng) && mapView != null) {
                    mapView.setDelivery(deliveryLat, deliveryLng, deliveryAddress);
                }
                if (validCoord(pickupLat, pickupLng)) {
                    mapView.setPickup(pickupLat, pickupLng, pickupAddress);
                }
                if (liveGpsBest != null && followInitialGpsCamera) {
                    mapView.centerOnInitialLocation(liveGpsBest.getLatitude(), liveGpsBest.getLongitude(), 17f);
                }
                if (ecosystemFeatures.waypoints.length() > 0) mapView.setWaypoints(ecosystemFeatures.waypoints);
                startLiveGps();
                queueNearbyPickup(true);
                refreshSmartAvailability();
                requestVisibleOsrmRoute();
            }
            @Override public void onCenterChanged(double lat, double lng) {
                centerLat = lat; centerLng = lng; pickLat = lat; pickLng = lng;
            }
        });
        mapView.setRoutePointClickListener(pickup -> beginCheckoutPointEdit(pickup ? "pickup" : "delivery"));
        mapView.setGestureListener(new TransivaGoogleMapView.GestureListener() {
            @Override public void onGestureStart() {
                ++warmGeneration;
                featureRuntime.cancel("ride-route-warm");
                if(manualRouteWarm!=null)manualRouteWarm.cancelPending();
                featureRuntime.cancel("ride-gesture-address");
                if (isRouteConfirmationLocked()) return;
                pointSelectionGeneration++;
                pointSearchHandler.removeCallbacksAndMessages(null);
                if (transportPlaceSearch != null) transportPlaceSearch.cancel();
                hideKeyboard();
                if (pointSearchScroll != null) pointSearchScroll.setVisibility(View.GONE);
                if (pointSearchResults != null) pointSearchResults.setTag("");
                followInitialGpsCamera = false;
                if ("pickup".equals(mode) && !editingCheckoutPoint && !selectingWaypoint) {
                    pickupGpsSelected = false;
                    pickupGpsPinned = true;
                }
                // Setelah tujuan dikonfirmasi, menggeser peta tidak boleh mengubah nama tujuan.
                if (selectingWaypoint || (!"pickup".equals(mode) && deliverySelectionLocked && !editingCheckoutPoint)) return;
                destinationResolveGeneration++;
                pendingDeliveryTitle = ""; pendingDeliverySubtitle = "";
                if ("pickup".equals(mode)) { if (pickupBtn != null) pointCardText(pickupBtn, "●  Jemput di mana?\nMencari lokasi…"); }
                else if (deliveryBtn != null) pointCardText(deliveryBtn, "●  Mau ke mana?\nMencari lokasi…");
            }
            @Override public void onGestureEnd() {
                if (isRouteConfirmationLocked() || selectingWaypoint
                        || (!"pickup".equals(mode) && deliverySelectionLocked && !editingCheckoutPoint)) return;
                final LatLng settled=mapView.getCenter();
                if(settled==null)return;
                final double lat=settled.latitude,lng=settled.longitude;
                if (!validCoord(lat, lng)) return;
                pickLat=lat;pickLng=lng;
                final boolean resolvingPickup = "pickup".equals(mode);
                if(screenLocationActive&&!ordering){
                    double a=resolvingPickup?lat:pickupLat,b=resolvingPickup?lng:pickupLng;
                    double x=resolvingPickup?deliveryLat:lat,y=resolvingPickup?deliveryLng:lng;
                    if(validCoord(a,b)&&validCoord(x,y)){
                        if(manualRouteWarm==null)manualRouteWarm=new QuantumRouteWarm(PassengerTransportActivityLegacyCore.this,BASE_URL);
                        manualRouteWarm.schedulePreview(a,b,x,y,ecosystemFeatures.waypoints,isCarService(),pickupGpsSelected?"gps":"manual");
                    }
                }
                final long generation = ++destinationResolveGeneration;
                featureRuntime.executeLatest("ride-gesture-address",CustomerLoadingCoordinator.OPTIONAL,() -> {
                    final String road = reverseAddress(lat, lng);
                    final String admin = road.isEmpty()?buildAdministrativeFallback(lat, lng):"";
                    final String localName = "";
                    featureRuntime.post(mainHandler, () -> {String googleName="";
                        if (destroyed || selectingWaypoint || resolvingPickup != "pickup".equals(mode) || (!resolvingPickup && deliverySelectionLocked && !editingCheckoutPoint) || generation != destinationResolveGeneration) return;
                        String landmark = cleanLandmarkName(firstNonEmpty(googleName, localName, ""));
                        String title;
                        if (!landmark.isEmpty()) title = "Dekat " + landmark;
                        else if (!admin.isEmpty()) title = "Dekat " + admin;
                        else if (!road.isEmpty()) title = compactDisplayName(road);
                        else title = String.format(Locale.US, "%.5f, %.5f", lat, lng);
                        String subtitle = compactDisplayName(road);
                        if (subtitle.equalsIgnoreCase(title) || (!landmark.isEmpty() && subtitle.toLowerCase(Locale.ROOT).contains(landmark.toLowerCase(Locale.ROOT)))) subtitle = admin;
                        if (resolvingPickup) {
                            if (pickupBtn != null) pointCardText(pickupBtn, "●  Jemput di mana?\n" + title + "?");
                            return;
                        }
                        pendingDeliveryTitle = title;
                        pendingDeliverySubtitle = subtitle;
                        if (deliveryBtn != null) pointCardText(deliveryBtn, "●  Mau ke mana?\nKe " + title + "?");
                    });
                }, () -> {});
            }
        });

        mapView.useExternalPickerAction();
        mapView.setCenterActionListener(() -> {
            if (editingCheckoutPoint) {
                confirmCheckoutPoint();
                return;
            }
            if (selectingWaypoint) {
                addWaypointFromCenter();
                return;
            }
            if (!deliverySelectionLocked && "delivery".equals(mode) && validCoord(pickLat, pickLng)) {
                confirmPendingDeliveryFromMap();
                return;
            }
            if ("pickup".equals(mode)) { setPointFromCenter(); return; }
            if (validCoord(pickupLat, pickupLng) && validCoord(deliveryLat, deliveryLng)) handleWizardPrimaryAction();
            else setPointFromCenter();
        });

        gpsBtn = smallButton("⌖", "#FFFFFF", "#0B7CFF", "#9DCAFF");
        gpsBtn.setTextSize(18);
        FrameLayout.LayoutParams gpsMapLp = new FrameLayout.LayoutParams(dp(42), dp(42));
        gpsMapLp.gravity = Gravity.BOTTOM | Gravity.END;
        gpsMapLp.setMargins(0, 0, dp(10), dp(64));
        gpsMapLp.width = gpsMapLp.height = dp(44);
        compactBookingButton(gpsBtn);
        gpsBtn.setTextSize(20);
        styleFloatingMapButton(gpsBtn);
        gpsBtn.setContentDescription("Lokasi saya");
        gpsBtn.setPadding(0, 0, 0, 0);
        mapBox.addView(gpsBtn, gpsMapLp);
        fitRouteButton = smallButton("⛶", "#FFFFFF", "#075BDD", "#ABC9EE");
        fitRouteButton.setTextSize(20);
        fitRouteButton.setPadding(0, 0, 0, 0);
        fitRouteButton.setContentDescription("Tampilkan seluruh rute");
        fitRouteButton.setOnClickListener(v -> { if (mapView != null) { mapView.cancelCheckoutPreview(); mapView.fitAll(); } });
        compactBookingButton(fitRouteButton);
        fitRouteButton.setTextSize(20);
        styleFloatingMapButton(fitRouteButton);
        FrameLayout.LayoutParams fitParams = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.BOTTOM | Gravity.END);
        fitParams.setMargins(0, 0, dp(10), dp(10));
        mapBox.addView(fitRouteButton, fitParams);


        floatingDock = new LinearLayout(this);
        floatingDock.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams dockPosition = new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM | Gravity.LEFT);
        dockPosition.setMargins(dp(10),0,dp(10),dp(8));
        page.addView(floatingDock,dockPosition);
        pickPointBar=new LinearLayout(this);
        pickPointBar.setPadding(dp(5),dp(5),dp(5),dp(5));
        pickPointBar.setBackground(roundStroke("#FFFFFF","#D7E6F8",dp(16),1));
        pickPointAction=smallButton("Pilih lokasi ini","#075EE2","#FFFFFF","#075EE2");
        pickPointAction.setTextSize(14);
        configureBookingPrimary(pickPointAction);
        pickPointAction.setMinimumHeight(dp(44));
        pickPointAction.setOnClickListener(v->mapView.confirmPickerCenter());
        pickPointBar.addView(pickPointAction,new LinearLayout.LayoutParams(-1,-2));
        pickPointBar.setElevation(dp(2));
        floatingDock.addView(pickPointBar,new LinearLayout.LayoutParams(-1,-2));

        /* =========================
         * DRAIV-STYLE BOTTOM CARD
         * ========================= */
        LinearLayout bottomCard = new LinearLayout(this);
        bookingDetailsCard = bottomCard;
        bottomCard.setOrientation(LinearLayout.VERTICAL);
        bottomCard.setPadding(dp(8), dp(5), dp(8), dp(6));
        SmartRidePremiumUi.card(bottomCard);
        bottomCard.setElevation(dp(2));
        LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(-1, -2);

        floatingDock.addView(bottomCard, bottomLp);
        bottomCard.setVisibility(View.GONE);

        driverAvailabilityText = text("Tidak ada driver " + serviceName() + " yang online", 10, "#B91C1C", true);
        driverAvailabilityText.setGravity(Gravity.CENTER);
        driverAvailabilityText.setIncludeFontPadding(false);
        driverAvailabilityText.setTextSize(10);
        driverAvailabilityText.setMinHeight(dp(22));
        driverAvailabilityText.setPadding(dp(5), dp(2), dp(5), dp(2));
        driverAvailabilityText.setBackground(roundStroke("#FEF2F2", "#FECACA", dp(8), 1));
        driverAvailabilityText.setVisibility(View.GONE);
        LinearLayout.LayoutParams driverAvailabilityLp = new LinearLayout.LayoutParams(-1, -2);
        driverAvailabilityLp.setMargins(0, 0, 0, dp(2));
        bottomCard.addView(driverAvailabilityText, driverAvailabilityLp);

        voucherInput = new EditText(this);
        voucherInput.setSingleLine(true);
        noteInput = new EditText(this);
        noteInput.setSingleLine(true);
        noteInput.setText(driverNoteDraft);

        stopPricingText = text("", 12, "#64748B", false);
        stopPricingText.setVisibility(View.GONE);
        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.VERTICAL);
        LinearLayout quickTop=new LinearLayout(this);
        LinearLayout quickBottom=new LinearLayout(this);
        quickRow.addView(quickTop,new LinearLayout.LayoutParams(-1,-2));
        quickRow.addView(quickBottom,new LinearLayout.LayoutParams(-1,-2));
        paymentChoiceBtn = checkoutAction(paymentButtonLabel());
        voucherChoiceBtn = checkoutAction("Voucher");
        updateVoucherAction(false, 0);
        Button fareDetails = checkoutAction("Rincian");
        fareDetails.setContentDescription("Lihat rincian biaya dan opsi perjalanan");
        fareDetails.setOnClickListener(v -> showFinalFareDetails());

        Button scheduleBtn = checkoutAction("Sekarang");
        scheduleBtn.setOnClickListener(v -> showScheduleDialog(scheduleBtn));

        noteChoiceBtn=checkoutAction(driverNoteDraft.isEmpty()?"Catatan":"Catatan ✓");
        noteChoiceBtn.setContentDescription("Catatan untuk driver");
        bookingControlIcon(voucherChoiceBtn, R.drawable.ic_booking_voucher);
        if(voucherChoiceBtn.getCompoundDrawablesRelative()[0]!=null)voucherChoiceBtn.getCompoundDrawablesRelative()[0].mutate().setTint(0xff0865e5);
        bookingControlIcon(fareDetails, R.drawable.ic_booking_receipt);
        bookingControlIcon(noteChoiceBtn, R.drawable.ic_booking_note);
        Button[] checkoutActions={voucherChoiceBtn,fareDetails,noteChoiceBtn};
        for(Button action:checkoutActions)SmartRidePremiumUi.action(action);
        placeCheckoutActions(quickTop,quickBottom,checkoutActions,
                getResources().getConfiguration().screenWidthDp<320 || getResources().getConfiguration().fontScale>1.25f);
        quickRow.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            boolean wrap=r-l<dp(296) || getResources().getConfiguration().fontScale>1.25f;
            if ((quickBottom.getVisibility()==View.VISIBLE)!=wrap)
                placeCheckoutActions(quickTop,quickBottom,checkoutActions,wrap);
        });
        Button hematBtn = smallButton("Pakai poin", "#EAF4FF", "#0B7CFF", "#9DCAFF");
        hematBtn.setTextSize(11);
        hematBtn.setMinWidth(0); hematBtn.setMinimumWidth(0);
        premiumPointsButton=hematBtn;
        SmartRidePremiumUi.points(hematBtn,premiumPointBalance,false);
        familyBtn = smallButton(familyMemberId > 0 ? "👨‍👩‍👧 " + firstNonEmpty(familyMemberName,"Family") : "👨‍👩‍👧 Family", "#FFFFFF", "#0B3A78", "#C8D9EC");
        waypointBtn = smallButton("＋ Tambahkan persinggahan (Opsional)", "#FFFFFF", "#0B3A78", "#C8D9EC");
        groupRideBtn = smallButton("💳 Split Pay", "#FFFFFF", "#0B3A78", "#C8D9EC");
        safetyRideBtn = smallButton("🛡 Guardian", "#EAF4FF", "#0B7CFF", "#9DCAFF");

        LinearLayout advancedBox = new LinearLayout(this);
        advancedBox.setOrientation(LinearLayout.VERTICAL);
        advancedBox.setPadding(0, dp(5), 0, 0);
        advancedBox.addView(scheduleBtn, new LinearLayout.LayoutParams(-1, -2));
        advancedBox.addView(stopPricingText, new LinearLayout.LayoutParams(-1, -2));
        checkoutOptions = () -> showCheckoutOptions(advancedBox);


        // Existing points action is now beside the fare, not duplicated.
        advancedBox.addView(familyBtn, new LinearLayout.LayoutParams(-1, -2));

        ecosystemRow = new LinearLayout(this);
        ecosystemRow.setOrientation(LinearLayout.VERTICAL);
        advancedBox.addView(ecosystemRow, new LinearLayout.LayoutParams(-1, -2));
        ecosystemRow.addView(waypointBtn, new LinearLayout.LayoutParams(-1, -2));
        ecosystemRow.addView(groupRideBtn, new LinearLayout.LayoutParams(-1, -2));
        ecosystemRow.addView(safetyRideBtn, new LinearLayout.LayoutParams(-1, -2));

        hematBtn.setOnClickListener(v -> {
            if ("hemat".equals(priceMode)) { priceMode = "standard"; premiumPointsApplied=false; SmartRidePremiumUi.points(hematBtn,premiumPointBalance,false); requestPaymentQuote(); }
            else checkHematAccess(hematBtn);
        });
        familyBtn.setOnClickListener(v -> startActivity(new Intent(this, TransivaFamilyActivity.class)));
        waypointBtn.setOnClickListener(v -> showWaypointDialog());
        groupRideBtn.setOnClickListener(v -> showGroupRideDialog());
        safetyRideBtn.setOnClickListener(v -> showSafetyOptionsDialog());
        voucherChoiceBtn.setOnClickListener(v -> showVoucherDialog());
        noteChoiceBtn.setOnClickListener(v -> showNoteDialog());
        paymentChoiceBtn.setOnClickListener(v -> showPaymentDialog());
        updateTransPayOnlyFeatures();

        LinearLayout estimateRow = new LinearLayout(this);
        estimateRow.setOrientation(LinearLayout.HORIZONTAL);
        estimateRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams estimateLp = new LinearLayout.LayoutParams(-1, -2);
        estimateLp.setMargins(0, dp(1), 0, dp(2));
        bottomCard.addView(estimateRow, estimateLp);

        LinearLayout tripInfo = new LinearLayout(this);
        tripInfo.setOrientation(LinearLayout.VERTICAL);
        tripInfo.setGravity(Gravity.CENTER_VERTICAL);
        estimateRow.addView(tripInfo, new LinearLayout.LayoutParams(0, -2, 1));

        distanceInfoText = text("Jarak —", 12, "#11264D", true);
        distanceInfoText.setIncludeFontPadding(false);
        tripInfo.addView(distanceInfoText, new LinearLayout.LayoutParams(-1, -2));
        distanceInfoText.setOnClickListener(v->chooseRoad());
        distanceInfoText.setContentDescription("Jarak, estimasi waktu dan pilihan rute");

        LinearLayout priceBox = new LinearLayout(this);
        priceBox.setOrientation(LinearLayout.VERTICAL);
        priceBox.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        premiumFareStatus=SmartRidePremiumUi.status(this);
        tripInfo.addView(premiumFareStatus);
        priceBox.setGravity(Gravity.END);
        SmartRidePremiumUi.split(estimateRow,tripInfo,priceBox,SmartRidePremiumUi.payStack(this,paymentChoiceBtn,hematBtn));
        SmartRidePremiumUi.points(hematBtn,premiumPointBalance,false);

        originalPriceText = text("", 10, "#94A3B8", false);
        originalPriceText.setGravity(Gravity.END);
        originalPriceText.setVisibility(View.GONE);
        priceBox.addView(originalPriceText, new LinearLayout.LayoutParams(-1, -2));

        finalPriceText = text("Rp -", 18, "#0B3A78", true);
        finalPriceText.setIncludeFontPadding(false);
        finalPriceText.setOnClickListener(v -> {
            if (!ordering && !activeFareValid() && !quoteLoading && quoteCoordinatesReady()) {forceFullRoute=routeChoice.requestedChoice(routeKey()).isEmpty();requestPaymentQuote();}
        });
        finalPriceText.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        SmartRidePremiumUi.price(finalPriceText);
        priceBox.addView(finalPriceText, new LinearLayout.LayoutParams(-1, -2));

        discountInfoText = text("", 9, "#16A34A", true);
        discountInfoText.setGravity(Gravity.END);
        discountInfoText.setVisibility(View.GONE);
        priceBox.addView(discountInfoText, new LinearLayout.LayoutParams(-1, -2));

        bottomCard.addView(quickRow, new LinearLayout.LayoutParams(-1, -2));
        fareText = text("Menghitung biaya perjalanan", 8, "#64748B", false);
        fareText.setVisibility(View.GONE);
        paymentSummaryText = text("", 8, "#64748B", false);
        paymentSummaryText.setVisibility(View.GONE);
        bottomCard.addView(paymentSummaryText,new LinearLayout.LayoutParams(-1,-2));

        // CTA wizard selalu berada di posisi yang sama pada bagian bawah kartu.
        orderBtn = smallButton("LANJUT — PILIH TUJUAN", "#075EE2", "#FFFFFF", "#075EE2");
        orderBtn.setTextSize(14);
        orderBtn.setVisibility(View.GONE);
        orderBtn.setEnabled(false);
        configureBookingPrimary(orderBtn);
        SmartRidePremiumUi.primary(orderBtn);
        LinearLayout.LayoutParams orderLp = new LinearLayout.LayoutParams(-1, -2);
        orderLp.setMargins(0, dp(3), 0, 0);
        bottomCard.addView(orderBtn, orderLp);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams progressLp = new FrameLayout.LayoutParams(dp(50), dp(50));
        progressLp.gravity = Gravity.CENTER;
        page.addView(progressBar, progressLp);

        // Only this shared Ride/Car screen uses edge-to-edge map overlays.
        page.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> updateFloatingChrome());
        topCard.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> updateFloatingChrome());
        floatingDock.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> updateFloatingChrome());
        setContentView(page);
        CustomerWindowPolicy.setFloatingRideInsetsListener(getWindow(), this::updateFloatingChrome);
        CustomerAppSettings.apply(this);
        bindActions();
        updateModeUI();
    }



    private void updateFloatingChrome() {
        if (destroyed || floatingPage == null || floatingMap == null || mapView == null
                || floatingPage.getWidth() <= 0 || floatingPage.getHeight() <= 0) return;
        int width=floatingPage.getWidth(), height=floatingPage.getHeight();
        boolean wide=width>=dp(520) && (width>height || width>=dp(700));
        int panelWidth=wide ? Math.min(dp(420),width*44/100) : -1;
        FrameLayout.LayoutParams top=(FrameLayout.LayoutParams)floatingTop.getLayoutParams();
        FrameLayout.LayoutParams dock=(FrameLayout.LayoutParams)floatingDock.getLayoutParams();
        androidx.core.graphics.Insets bars=CustomerWindowPolicy.floatingRideBars(getWindow());
        int topMargin=bars.top+dp(4), bottomMargin=bars.bottom+dp(8);
        if(floatingHeaderShade!=null){
            FrameLayout.LayoutParams fade=(FrameLayout.LayoutParams)floatingHeaderShade.getLayoutParams();
            int fadeWidth=wide?panelWidth+dp(20):-1;
            int fadeHeight=bars.top+dp(92);
            if(fade.width!=fadeWidth || fade.height!=fadeHeight){
                fade.width=fadeWidth;fade.height=fadeHeight;floatingHeaderShade.setLayoutParams(fade);
            }
        }
        if(top.width!=panelWidth || top.topMargin!=topMargin){
            top.width=panelWidth;top.topMargin=topMargin;floatingTop.setLayoutParams(top);
        }
        // On short landscape screens, put the checkout on the opposite side if the
        // two floating cards otherwise overlap. Keep the same view tree and form state.
        boolean dockOpposite=wide && floatingTop.getHeight()+floatingDock.getHeight()
                +topMargin+bottomMargin+dp(8)>height;
        int dockGravity=Gravity.BOTTOM | (dockOpposite?Gravity.RIGHT:Gravity.LEFT);
        if(dock.width!=panelWidth || dock.bottomMargin!=bottomMargin || dock.gravity!=dockGravity){
            dock.width=panelWidth;dock.bottomMargin=bottomMargin;dock.gravity=dockGravity;
            floatingDock.setLayoutParams(dock);
        }
        boolean hideDock=pointSearchHost!=null && height<dp(420);
        if(searchDockHidden!=hideDock){
            searchDockHidden=hideDock;
            floatingDock.setVisibility(hideDock?View.GONE:View.VISIBLE);
        }
        int topInset=floatingTop.getHeight()+top.topMargin+dp(6);
        int bottomInset=hideDock?bars.bottom:floatingDock.getHeight()+dock.bottomMargin+dp(6);
        int leftInset=wide?panelWidth+top.leftMargin+dp(8):0;
        if(wide){topInset=bars.top;if(!dockOpposite)bottomInset=bars.bottom;}
        if(chromeTop!=topInset || chromeBottom!=bottomInset || chromeLeft!=leftInset){
            chromeTop=topInset;chromeBottom=bottomInset;chromeLeft=leftInset;
            mapView.setFloatingRideInsets(leftInset,topInset,bottomInset);
            if(checkoutRouteVisible && !editingCheckoutPoint && !selectingWaypoint && pointSearchHost==null)
                mapView.post(() -> {if(!destroyed && mapView!=null && checkoutRouteVisible && !editingCheckoutPoint && !selectingWaypoint && pointSearchHost==null) mapView.fitAll();});
        }
        gpsBtn.setVisibility(hideDock?View.GONE:View.VISIBLE);
        fitRouteButton.setVisibility(checkoutRouteVisible&&!hideDock?View.VISIBLE:View.GONE);
        positionFloatingMapControls();
    }

    private void positionFloatingMapControls(){
        if(gpsBtn==null || fitRouteButton==null)return;
        int base=chromeBottom+dp(8);
        FrameLayout.LayoutParams gps=(FrameLayout.LayoutParams)gpsBtn.getLayoutParams();
        FrameLayout.LayoutParams fit=(FrameLayout.LayoutParams)fitRouteButton.getLayoutParams();
        int gpsBottom=base+(checkoutRouteVisible?dp(49):0);
        if(gps.bottomMargin!=gpsBottom){gps.bottomMargin=gpsBottom;gpsBtn.setLayoutParams(gps);}
        if(fit.bottomMargin!=base){fit.bottomMargin=base;fitRouteButton.setLayoutParams(fit);}
    }

    private void flatRideButton(Button button){
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setTranslationZ(0);
    }

    private android.graphics.drawable.Drawable rideRipple(String bg,String stroke,int radius){
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x230B6EE8),
                roundStroke(bg,stroke,dp(radius),1),null);
    }

    private void styleFloatingMapButton(Button button){
        // 40dp visual surface inside the existing 44dp tap area.
        button.setBackground(new android.graphics.drawable.InsetDrawable(
                rideRipple("#EEFFFFFF","#DCE6F4",11),dp(2)));
        flatRideButton(button);
        button.setElevation(dp(1));
    }

    private android.graphics.drawable.Drawable pointGlyph(int id, int sizeDp) {
        android.graphics.drawable.Drawable glyph = getDrawable(id);
        if (glyph != null) glyph.setBounds(0, 0, dp(sizeDp), dp(sizeDp));
        return glyph;
    }

    private void bookingControlIcon(Button button, int id) {
        button.setCompoundDrawablePadding(dp(3));
        button.setCompoundDrawablesRelative(pointGlyph(id, 13), null, null, null);
        DeliveryMapChrome.centerAction(button);
    }

    private void updateVoucherAction(boolean selected, int discount) {
        if (voucherChoiceBtn == null) return;
        boolean dark = CustomerAppSettings.isDarkMode(this);
        voucherChoiceBtn.setTextColor(dark ? 0xffEEF5FF : 0xff122D50);
        voucherChoiceBtn.setBackground(selected
                ? rideRipple(dark ? "#4A361A" : "#FFF4DD", dark ? "#805A28" : "#ECCB8E", 9)
                : rideRipple(dark ? "#1C2D42" : "#F8FBFF", dark ? "#314A65" : "#DFE7F1", 9));
        voucherChoiceBtn.setContentDescription(discount > 0 ? "Voucher aktif, hemat Rp" + formatMoney(discount)
                : selected ? "Voucher dipilih" : "Pilih voucher");
    }

    private void updatePickerLabel(String title) {
        android.text.SpannableString caption = new android.text.SpannableString("◉  " + title);
        android.graphics.drawable.Drawable pin = pointGlyph(R.drawable.ic_booking_confirm, 16);
        if (pin != null) {
            caption.setSpan(new android.text.style.ImageSpan(pin, android.text.style.ImageSpan.ALIGN_BOTTOM),
                    0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        pickPointAction.setText(caption);
        pickPointAction.setContentDescription(title);
    }

    private void configureBookingPrimary(Button button) {
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF064FD6, 0xFF086AF2});
        fill.setCornerRadius(dp(12));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x44FFFFFF), fill, null));
        flatRideButton(button);
        button.setMinHeight(0);button.setMinimumHeight(0);
        button.setIncludeFontPadding(false);
        button.setPadding(dp(10),dp(8),dp(10),dp(8));
    }

    private void pointCardText(Button button, String copy) {
        String value = copy.startsWith("●  ") ? copy.substring(3) : copy;
        if (value.indexOf('\n') < 0) {
            button.setText(value);
            return;
        }
        int address = value.indexOf('\n') + 1;
        android.text.SpannableString styled = new android.text.SpannableString(value);
        styled.setSpan(new android.text.style.ForegroundColorSpan(0xFF173153), address,
                value.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(styled);
    }

    private void showTripEstimate(double km, double minutes) {
        distanceInfoText.setText(String.format(new Locale("id", "ID"),
                "%.1f km · ±%.0f menit", km, minutes));
    }

    private TextView checkoutEndpoint(String label, String color, String point) {
        TextView view = text(label, 12, color, true);
        view.setTextSize(12.5f);
        view.setIncludeFontPadding(false);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setCompoundDrawablePadding(dp(7));
        SmartRidePremiumUi.endpointIcon(view,"pickup".equals(point));
        view.setMinHeight(dp(24));
        view.setTextColor(0xff173153);
        view.setMaxLines(3);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setFocusable(true);
        view.setOnClickListener(v -> onPointCardClicked(point));
        return view;
    }

    private void placeCheckoutActions(LinearLayout top,LinearLayout bottom,Button[] buttons,boolean wrap) {
        top.removeAllViews();
        bottom.removeAllViews();
        top.setBaselineAligned(false);
        bottom.setBaselineAligned(false);
        for (int i=0;i<buttons.length;i++) {
            LinearLayout row=wrap && i>=2?bottom:top;
            LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(0,-2,1);
            space.setMargins(dp(2),dp(1),dp(2),0);
            row.addView(buttons[i],space);
        }
        bottom.setVisibility(wrap?View.VISIBLE:View.GONE);
    }

    private Button checkoutAction(String label) {
        Button button = smallButton(label, "#FFFFFF", "#122D50", "#E4E9F0");
        button.setBackground(rideRipple("#F8FBFF","#DFE7F1",9));
        button.setTextSize(11);
        flatRideButton(button);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(40));
        button.setMinimumHeight(dp(40));
        button.setIncludeFontPadding(false);
        button.setPadding(dp(4), dp(2), dp(4), dp(2));
        button.setMaxLines(2);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return button;
    }

    private void toggleCheckoutRoute() {
        if (!checkoutRouteVisible || ordering) return;
        checkoutRouteExpanded = !checkoutRouteExpanded;
        renderCheckoutRoute();
        if (!checkoutRouteExpanded && mapView != null) mapView.post(() -> {
            if (mapView != null && checkoutRouteVisible && !checkoutRouteExpanded) mapView.fitAll();
        });
    }

    private void renderCheckoutRoute() {
        if (routeEditor == null) return;
        collapsedRoute.setVisibility(checkoutRouteVisible && !checkoutRouteExpanded ? View.VISIBLE : View.GONE);
        routeEditor.setVisibility(pointSearchHost==null && (!checkoutRouteVisible || checkoutRouteExpanded) ? View.VISIBLE : View.GONE);
        editRouteButton.setVisibility(checkoutRouteVisible ? View.VISIBLE : View.GONE);
        editRouteButton.setText(checkoutRouteExpanded ? "Tutup rute" : "Ubah rute");
        fitRouteButton.setVisibility(checkoutRouteVisible ? View.VISIBLE : View.GONE);
        positionFloatingMapControls();
        SmartRidePremiumUi.endpoint(routePickup,"Jemput",firstNonEmpty(pickupAddress, "Lokasi jemput"));
        SmartRidePremiumUi.endpoint(routeDestination,"Tujuan",firstNonEmpty(deliveryAddress, "Tujuan"));
        routePickup.setContentDescription("Ubah jemput. " + pickupAddress);
        routeDestination.setContentDescription("Ubah tujuan. " + deliveryAddress);
        int count = ecosystemFeatures.waypoints.length();
        SmartRidePremiumUi.stopCount(stopChip,count == 0 ? "+ Singgah" : count + " singgah ›");
        stopChip.setContentDescription("Kelola persinggahan. " + count + " singgah.");
    }

    private void showCheckoutOptions(LinearLayout content) {
        if (ordering || isFinishing() || content.getParent() != null) return;
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        AlertDialog dialog = new TransivaAlertDialogBuilder(this).setTitle("Opsi perjalanan")
                .setView(scroll).setPositiveButton("Selesai", null).create();
        dialog.setOnDismissListener(ignored -> scroll.removeView(content));
        dialog.show();
    }

    protected void showScheduleDialog(Button target) {
        final java.util.Calendar c = java.util.Calendar.getInstance();
        new android.app.DatePickerDialog(this, (d, y, m, day) -> {
            new android.app.TimePickerDialog(this, (t, hour, minute) -> {
                java.util.Calendar chosen = java.util.Calendar.getInstance();
                chosen.set(y, m, day, hour, minute, 0);
                if (chosen.getTimeInMillis() < System.currentTimeMillis() + 15 * 60 * 1000L) {
                    toastDialog("Jadwal minimal 15 menit dari sekarang."); return;
                }
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
                scheduledAt = f.format(chosen.getTime());
                java.text.SimpleDateFormat label = new java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault());
                target.setText("🕒 " + label.format(chosen.getTime()));
                if (!"cash".equals(paymentMethod)) { paymentMethod = "cash"; if (paymentChoiceBtn != null) paymentChoiceBtn.setText("💵 Tunai"); }
            }, c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), true).show();
        }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show();
    }

    protected void showVoucherDialog() {
        RoyaltyVoucherPicker.show(this,royaltyOriginalFare,royaltyOriginalFare,voucherInput==null?"":voucherInput.getText().toString(),(code,discount)->{
            if(voucherInput!=null)voucherInput.setText(code);
            updateVoucherAction(!code.isEmpty(), 0);
            requestPaymentQuote();
        });
    }

    protected void showNoteDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(false);
        input.setMinLines(3);
        input.setMaxLines(5);
        input.setText(noteInput == null ? "" : noteInput.getText().toString());
        input.setHint("Contoh: jemput di depan pagar");
        input.setPadding(dp(14), dp(8), dp(14), dp(8));

        final android.app.AlertDialog noteDialog = new TransivaAlertDialogBuilder(this)
                .setTitle("Catatan untuk driver (opsional)")
                .setView(input)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", null)
                .create();
        noteDialog.show();
        noteDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String note=input.getText().toString().trim();
            driverNoteDraft=note;
            if(noteInput!=null) noteInput.setText(note);
            if(noteChoiceBtn!=null) noteChoiceBtn.setText(note.isEmpty()?"Catatan":"Catatan ✓");
            noteDialog.dismiss();
        });
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putString("driver_note_draft", noteInput==null?driverNoteDraft:noteInput.getText().toString());
        outState.putString("waypoints", ecosystemFeatures.waypoints.toString());
        outState.putBoolean("waypoint_draft", waypointDraft);
        super.onSaveInstanceState(outState);
    }

    protected void showWaypointDialog() {
        if (ordering || editingCheckoutPoint) return;
        int count = ecosystemFeatures.waypoints.length();
        if (count >= maxStopCount()) return;
        waypointDraft = true;
        beginWaypointSelection(count, true);
    }

    private void beginWaypointSelection(int index, boolean search) {
        int count = ecosystemFeatures.waypoints.length();
        if (ordering || editingCheckoutPoint || index < 0 || index > count
                || (index == count && (!waypointDraft || count >= maxStopCount()))) return;
        closePointSearch();
        selectingWaypoint = true;
        waypointEditIndex = index;
        setCheckoutBackEnabled(true);
        followInitialGpsCamera = false;
        ++destinationResolveGeneration;
        ++routePreviewVersion;
        ++quoteVersion; featureRuntime.cancel("ride-fare-quote");
        locationQuoteReady = false;
        quoteLoading = false;
        if (mapView != null) {
            JSONObject point = ecosystemFeatures.waypoints.optJSONObject(index);
            if (point != null) {
                centerLat = pickLat = point.optDouble("latitude");
                centerLng = pickLng = point.optDouble("longitude");
                mapView.centerOnInitialLocation(centerLat, centerLng, 17f);
            }
        }
        updateModeUI();
        if (search) showSmartDestinationSearch("waypoint");
    }

    protected void addWaypointFromCenter() {
        double lat = centerLat, lng = centerLng;
        if (mapView != null && mapView.isReady()) {
            LatLng center = mapView.getCenter();
            if (center != null && validCoord(center.latitude, center.longitude)) {
                lat = center.latitude;
                lng = center.longitude;
            }
        }
        if (!validCoord(lat, lng)) {
            toastDialog("Posisi peta belum tersedia.");
            return;
        }
        applyWaypointLocation(lat, lng, "", true);
    }

    private void applyWaypointLocation(double lat, double lng, String address, boolean resolve) {
        int index = waypointEditIndex;
        int count = ecosystemFeatures.waypoints.length();
        if (!selectingWaypoint || ordering || index < 0 || index > count || !validCoord(lat, lng)) return;
        boolean added = index == count;
        String title = firstNonEmpty(address, shortCoord(lat, lng));
        if (added) {
            if (!waypointDraft || count >= maxStopCount() || !ecosystemFeatures.addWaypoint(lat, lng, title)) return;
            waypointDraft = false;
        }
        JSONObject waypoint = ecosystemFeatures.waypoints.optJSONObject(index);
        if (waypoint == null) return;
        if (!added) {
            try {
                waypoint.put("latitude", lat).put("longitude", lng).put("address", title);
            } catch (org.json.JSONException ignored) { return; }
        }
        cancelWaypointSelection();
        if (mapView != null) mapView.moveTo(lat, lng, 17f);
        updateWaypointsAndQuote();
        if (resolve) {
            featureRuntime.execute(() -> {
                String place = buildSmartAddress(lat, lng);
                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || ordering || place == null || place.trim().isEmpty()
                            || !containsWaypoint(waypoint) || waypoint.optDouble("latitude") != lat
                            || waypoint.optDouble("longitude") != lng) return;
                    try {
                        waypoint.put("address", place);
                    } catch (org.json.JSONException ignored) { return; }
                    updateWaypointsAndQuote();
                });
            }, () -> {});
        }
        if (added) showWaypointNotePopup(index + 1);
    }

    private boolean containsWaypoint(JSONObject point) {
        for (int i = 0; i < ecosystemFeatures.waypoints.length(); i++) {
            if (ecosystemFeatures.waypoints.optJSONObject(i) == point) return true;
        }
        return false;
    }

    private void updateWaypointsAndQuote() {
        if (mapView != null) mapView.setWaypoints(ecosystemFeatures.waypoints);
        updateWaypointButton();
        updateModeUI();
        requestPaymentQuote();
        if (!locationReady()) requestVisibleOsrmRoute();
    }

    protected void showWaypointNotePopup(final int sequence) {
        String existingGlobalNote = noteInput == null ? "" : noteInput.getText().toString().trim();
        if (!existingGlobalNote.isEmpty()) {
            try { JSONObject wp = ecosystemFeatures.waypoints.optJSONObject(sequence - 1); if (wp != null && wp.optString("note","").trim().isEmpty()) wp.put("note", existingGlobalNote); } catch (Exception ignored) {}
            if (mapView != null) mapView.setWaypoints(ecosystemFeatures.waypoints);
            requestPaymentQuote(); requestVisibleOsrmRoute();
            return;
        }
        final EditText input = new EditText(this);
        input.setHint("Contoh: Singgah di ATM / ambil barang / tunggu di depan");
        input.setSingleLine(false);
        input.setMinLines(2);
        input.setMaxLines(4);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        new TransivaAlertDialogBuilder(this)
                .setTitle("Catatan Stop " + sequence)
                .setMessage("Tambahkan catatan agar driver tahu apa yang perlu dilakukan di titik ini.")
                .setView(input)
                .setNegativeButton("Lewati", (d,w) -> { requestPaymentQuote(); requestVisibleOsrmRoute(); })
                .setPositiveButton("Simpan", (d,w) -> {
                    String note = input.getText().toString().trim();
                    try {
                        JSONObject wp = ecosystemFeatures.waypoints.optJSONObject(sequence - 1);
                        if (wp != null) wp.put("note", note);
                    } catch (Exception ignored) {}
                    if (mapView != null) mapView.setWaypoints(ecosystemFeatures.waypoints);
                    requestPaymentQuote();
                    requestVisibleOsrmRoute();
                    android.widget.Toast.makeText(this, "Stop " + sequence + " berhasil ditambahkan", android.widget.Toast.LENGTH_SHORT).show();
                }).show();
    }

    protected boolean isRouteConfirmationLocked() {
        return bookingDetailsCard != null && bookingDetailsCard.getVisibility() == View.VISIBLE;
    }

    protected void refreshWaypointHeader() {
        if (waypointHeaderRows == null) return;
        waypointHeaderRows.removeAllViews();
        int count = ecosystemFeatures.waypoints.length();
        int rows = count + (waypointDraft ? 1 : 0);
        for (int i = 0; i < rows; i++) {
            final int position = i;
            String name = "Singgah " + (i + 1);
            String address = i == count ? "Cari tempat / tempel link Maps   ›" : shortAddress(addressForWaypoint(i));
            if (address.trim().isEmpty()) address = "Titik dipilih di peta";
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, 0, dp(3), 0);
            row.setBackground(roundStroke("#FFF9F0", "#F2D5A8", dp(14), 1));
            Button place = compactPointButton("●  " + name, address, "#A65408");
            place.setBackground(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            place.setMinimumHeight(dp(42));
            place.setContentDescription(name + ", " + address + ". Ketuk untuk mencari atau mengubah lokasi.");
            place.setEnabled(!ordering && !editingCheckoutPoint);
            place.setOnClickListener(v -> beginWaypointSelection(position, true));
            row.addView(place, new LinearLayout.LayoutParams(0, -2, 1));
            Button remove = smallButton("×", "#FFF1E1", "#9A440A", "#F2D5A8");
            compactBookingButton(remove);
            remove.setTextSize(20);
            remove.setPadding(0, 0, 0, 0);
            remove.setMinWidth(0);
            remove.setContentDescription("Hapus " + name);
            remove.setEnabled(!ordering && !editingCheckoutPoint);
            remove.setOnClickListener(v -> removeWaypointAt(position));
            row.addView(remove, new LinearLayout.LayoutParams(dp(42), dp(42)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(4);
            waypointHeaderRows.addView(row, params);
        }
        if (waypointHeaderAdd != null) waypointHeaderAdd.setVisibility(
                rows < maxStopCount() && !waypointDraft && !ordering && !editingCheckoutPoint ? View.VISIBLE : View.GONE);
        waypointHeaderRows.setVisibility(rows == 0 ? View.GONE : View.VISIBLE);
    }

    protected String addressForWaypoint(int index) {
        JSONObject waypoint = ecosystemFeatures.waypoints.optJSONObject(index);
        return waypoint == null ? "" : waypoint.optString("address", "Titik persinggahan");
    }

    private void resequenceWaypoints() {
        for (int i = 0; i < ecosystemFeatures.waypoints.length(); i++) {
            JSONObject point = ecosystemFeatures.waypoints.optJSONObject(i);
            if (point != null) {
                try { point.put("sequence", i + 1); }
                catch (org.json.JSONException ignored) {}
            }
        }
    }

    protected void removeWaypointAt(int index) {
        if (ordering || editingCheckoutPoint || index < 0) return;
        int count = ecosystemFeatures.waypoints.length();
        if (index < count) ecosystemFeatures.waypoints.remove(index);
        else if (index == count && waypointDraft) waypointDraft = false;
        else return;
        cancelWaypointSelection();
        resequenceWaypoints();
        updateWaypointsAndQuote();
    }

    private void cancelWaypointSelection() {
        if (selectingWaypoint) {
            closePointSearch();
            setCheckoutBackEnabled(editingCheckoutPoint);
        }
        selectingWaypoint = false;
        waypointEditIndex = -1;
    }

    protected void updateWaypointButton(){
        int count = ecosystemFeatures.waypoints.length();
        updateStopSummary();
        if (waypointBtn != null) waypointBtn.setText(count >= maxStopCount() ? "✓ Persinggahan " + count + "/" + maxStopCount() : "＋ Persinggahan " + count + "/" + maxStopCount());
        refreshWaypointHeader();
    }

    protected void showGroupRideDialog() {
        if (!"balance".equals(paymentMethod)) { toastDialog("Split Pay hanya tersedia jika pembayaran Transiva Pay dipilih."); return; }
        final String[] options={"Sendiri (tanpa split)","2 orang","3 orang","4 orang"};
        new TransivaAlertDialogBuilder(this).setTitle("Split Pay").setSingleChoiceItems(options, Math.max(0, Math.min(3, ecosystemFeatures.groupSize-1)), (d,which)->{
            d.dismiss();
            if(which==0){ ecosystemFeatures.groupSize=1; ecosystemFeatures.splitFareMode="none"; if(splitBillManager!=null)splitBillManager.clear(); if(groupRideBtn!=null)groupRideBtn.setText("💳 Split Pay"); return; }
            int size=which+1; ecosystemFeatures.groupSize=size; ecosystemFeatures.splitFareMode="custom";
            if(splitBillManager!=null) splitBillManager.start(size,lastQuotedFare,"ride");
        }).setNegativeButton("Batal",null).show();
    }

    protected void updateTransPayOnlyFeatures() {
        boolean show="balance".equals(paymentMethod);
        if(familyBtn!=null) familyBtn.setVisibility(show || familyMemberId > 0 ? View.VISIBLE : View.GONE);
        if(waypointBtn!=null) waypointBtn.setVisibility(View.GONE);
        if(groupRideBtn!=null) groupRideBtn.setVisibility(show?View.VISIBLE:View.GONE);
        if(!show){
            // Payment selection must not erase the passenger selected in Transiva Family.
            ecosystemFeatures.groupSize=1; ecosystemFeatures.splitFareMode="none";
        }
    }

    protected void showSafetyOptionsDialog() {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(8),0,dp(8),0);
        final android.widget.Switch guardian=new android.widget.Switch(this); guardian.setText("Trip Monitoring otomatis"); guardian.setChecked(ecosystemFeatures.tripMonitoring); box.addView(guardian);
        final android.widget.Switch audio=new android.widget.Switch(this); audio.setText("AudioProtect / Safety Recording"); audio.setChecked(ecosystemFeatures.audioProtect); box.addView(audio);
        TextView info=text("AudioProtect hanya aktif saat perjalanan dan file disimpan privat di aplikasi. Android akan menampilkan notifikasi saat mikrofon aktif.",11,"#64748B",false); info.setPadding(0,dp(8),0,0); box.addView(info);
        new TransivaAlertDialogBuilder(this).setTitle("Proteksi perjalanan").setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan",(d,w)->{
            ecosystemFeatures.tripMonitoring=guardian.isChecked(); ecosystemFeatures.audioProtect=audio.isChecked();
            if(audio.isChecked() && android.os.Build.VERSION.SDK_INT>=23 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},91);
            if(safetyRideBtn!=null)safetyRideBtn.setText(ecosystemFeatures.tripMonitoring?"🛡 Guardian":"🛡 Safety");
        }).show();
    }

    private void showDriverAvailability(String label, int kind){
        if(driverAvailabilityText==null)return;
        // 0: actual empty result; 1: actual nearby driver; 2: advisory only.
        boolean dark=CustomerAppSettings.isDarkMode(this);
        String fg=kind==0?(dark?"#FCA5A5":"#B91C1C"):kind==1?(dark?"#86EFAC":"#166534"):(dark?"#FCD34D":"#925A10");
        String bg=kind==0?(dark?"#401F29":"#FFF2F2"):kind==1?(dark?"#16372B":"#ECFDF3"):(dark?"#3D301B":"#FFF8E8");
        String stroke=kind==0?(dark?"#69333D":"#F5D0D1"):kind==1?(dark?"#2F654A":"#C5EBD4"):(dark?"#735B30":"#F4E2B8");
        driverAvailabilityText.setTextColor(Color.parseColor(fg));
        boolean changed=!driverAvailabilityText.getText().toString().equals("●  "+label)||driverAvailabilityText.getVisibility()!=View.VISIBLE;
        driverAvailabilityText.setBackground(roundStroke(bg,stroke,dp(12),1));
        driverAvailabilityText.setText("●  "+label);
        driverAvailabilityText.setContentDescription(label);
        driverAvailabilityText.setVisibility(View.VISIBLE);
        if(changed&&SmartRidePremiumUi.motionAllowed(this)){
            driverAvailabilityText.animate().cancel();driverAvailabilityText.setAlpha(.85f);
            driverAvailabilityText.animate().alpha(1f).setDuration(180).start();
        }else driverAvailabilityText.setAlpha(1f);
    }

    protected void refreshSmartAvailability(){
        if(quantumPresence!=null)quantumPresence.refresh();
    }

    protected void checkHematAccess(Button hematBtn) {
        if (!ensureAuthTokenForOrder()) return;
        hematBtn.setEnabled(false);
        TierBadgeUi.showSpinner(hematBtn, dp(20));
        featureRuntime.execute(() -> {
            try {
                JSONObject res = postJson(HEMAT_STATUS_URL, new JSONObject());
                featureRuntime.post(mainHandler, () -> {
                    hematBtn.setEnabled(true);
                    if (!res.optBoolean("success", false)) {
                        SmartRidePremiumUi.points(hematBtn,premiumPointBalance,premiumPointsApplied);
                        toastDialog(firstNonEmpty(res.optString("message", ""), "Status Poin Transiva belum dapat diperiksa."));
                        return;
                    }
                    JSONObject coin = res.optJSONObject("points");
                    if(coin==null)coin=res.optJSONObject("coin");
                    if (coin == null) coin = res.optJSONObject("ride");
                    int balanceCoin = coin == null ? 0 : coin.optInt("balance", coin.optInt("remaining", 0));
                    if(coin!=null&&(coin.has("balance")||coin.has("remaining")))premiumPointBalance=Math.max(0,balanceCoin);
                    int minRedeem = coin == null ? 1000 : coin.optInt("min_redeem_coins", coin.optInt("limit", 1000));
                    int value = coin == null ? 1 : coin.optInt("coin_value_rupiah", 1);
                    String tier = coin == null ? "BRONZE" : coin.optString("tier", "BRONZE");
                    boolean canRedeem = coin != null && coin.optBoolean("can_redeem", balanceCoin >= minRedeem);
                    TierBadgeUi.saveActiveTier(this, tier);
                    SmartRidePremiumUi.points(hematBtn,premiumPointBalance,premiumPointsApplied);
                    if (!canRedeem) {
                        priceMode = "standard";
                        premiumPointsApplied=false;SmartRidePremiumUi.points(hematBtn,premiumPointBalance,false);
                        new TransivaAlertDialogBuilder(this)
                                .setTitle("Poin belum cukup")
                                .setMessage("Saldo kamu " + balanceCoin + " poin. Minimal " + minRedeem + " poin untuk potongan pembayaran.")
                                .setPositiveButton("Mengerti", null).show();
                        return;
                    }
                    priceMode = "hemat";
                    new TransivaAlertDialogBuilder(this)
                            .setTitle("Hemat dengan Poin Transiva")
                            .setMessage("Saldo " + balanceCoin + " poin • 1 poin = Rp" + value + ". Sistem akan memakai poin otomatis sesuai batas aman yang diatur admin.")
                            .setPositiveButton("Pakai poin", (d, w) -> requestPaymentQuote())
                            .setNegativeButton("Batal", (d, w) -> { priceMode = "standard"; premiumPointsApplied=false;SmartRidePremiumUi.points(hematBtn,premiumPointBalance,false); })
                            .show();
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> { hematBtn.setEnabled(true); SmartRidePremiumUi.points(hematBtn,premiumPointBalance,premiumPointsApplied); toastDialog(TransivaUserMessage.network()); });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> { hematBtn.setEnabled(true); SmartRidePremiumUi.points(hematBtn,premiumPointBalance,premiumPointsApplied); toastDialog(TransivaUserMessage.network()); });
             });
    }

    private String paymentButtonLabel() {
        if (DuitkuSandboxCheckout.METHOD.equals(paymentMethod)) return "QRIS";
        return "balance".equals(paymentMethod) ? "Transiva Pay" : "Tunai";
    }

    protected void showPaymentDialog() {
        DuitkuSandboxCheckout.chooseMethod(this, CREATE_ORDER_URL, isCarService() ? "TransCar" : "TransRide",
                paymentMethod, scheduledAt.isEmpty(), "Pilih metode pembayaran", TIMEOUT_MS, method -> {
                    if (ordering || (DuitkuSandboxCheckout.METHOD.equals(method) && !scheduledAt.isEmpty())) return;
                    paymentMethod = method;
                    paymentChoiceBtn.setText(paymentButtonLabel());
                    updateTransPayOnlyFeatures();
                    if (!"balance".equals(method) && splitBillManager != null) splitBillManager.clear();
                    requestPaymentQuote();
                });
    }

    protected void bindActions() {
        pickupBtn.setOnClickListener(v -> onPointCardClicked("pickup"));
        deliveryBtn.setOnClickListener(v -> onPointCardClicked("delivery"));
        gpsBtn.setOnClickListener(v -> goToMyLocation());
        backBtn.setOnClickListener(v -> onBackPressed());
        orderBtn.setOnClickListener(v -> handleWizardPrimaryAction());
        googleMapInput.setOnClickListener(v -> openDestinationAutocomplete());
        useLinkBtn.setOnClickListener(v -> openDestinationAutocomplete());
    }

    private void onPointCardClicked(String point) {
        if (ordering) return;
        if (beginCheckoutPointEdit(point)) {
            openDestinationAutocomplete();
            return;
        }
        cancelWaypointSelection();
        mode = point;
        openDestinationAutocomplete();
    }

    private boolean beginCheckoutPointEdit(String point) {
        if (ordering || (!editingCheckoutPoint && !isRouteConfirmationLocked())) return false;
        if (editingCheckoutPoint && point.equals(mode)) return true;
        closePointSearch();
        editingCheckoutPoint = true;
        setCheckoutBackEnabled(true);
        mode = point;
        followInitialGpsCamera = false;
        cancelWaypointSelection();
        pendingDeliveryTitle = "";
        pendingDeliverySubtitle = "";
        ++destinationResolveGeneration;
        ++pickupAddressRequest;
        ++deliveryAddressRequest;
        pickupAddressResolving = false;
        ++quoteVersion; featureRuntime.cancel("ride-fare-quote");
        ++routePreviewVersion;
        quoteLoading = false;
        restoreConfirmedPointLabels();
        updateModeUI();
        if (mapView != null) {
            boolean pickup = "pickup".equals(point);
            double lat = pickup ? pickupLat : deliveryLat;
            double lng = pickup ? pickupLng : deliveryLng;
            mapView.clearRoute();
            centerLat = pickLat = lat;
            centerLng = pickLng = lng;
            mapView.centerOnInitialLocation(lat, lng, 17f);
        }
        return true;
    }

    private void confirmCheckoutPoint() {
        if (!mapReady || mapView == null || ordering) return;
        LatLng selected = mapView.getCenter();
        if (!validCoord(selected.latitude, selected.longitude)) return;
        boolean pickup = "pickup".equals(mode);
        double oldLat = pickup ? pickupLat : deliveryLat;
        double oldLng = pickup ? pickupLng : deliveryLng;
        if (Math.abs(oldLat - selected.latitude) < .0000001
                && Math.abs(oldLng - selected.longitude) < .0000001) {
            cancelCheckoutPointEdit();
            return;
        }

        if(manualRouteWarm!=null)manualRouteWarm.handoff(pickup?selected.latitude:pickupLat,pickup?selected.longitude:pickupLng,pickup?deliveryLat:selected.latitude,pickup?deliveryLng:selected.longitude,ecosystemFeatures.waypoints,isCarService());
        featureRuntime.cancel("ride-gesture-address");
        forceFullRoute=false;nextRouteCatalog=false;nextGoogleRoute=false;
        locationQuoteReady = false;
        finalFareQuote = null;
        lastQuotedFare = -1;
        finalPriceText.setText("Menghitung ulang…");
        originalPriceText.setVisibility(View.GONE);
        discountInfoText.setVisibility(View.GONE);
        distanceInfoText.setText("Memperbarui rute…");
        if (pickup) {
            pickupLat = selected.latitude;
            pickupLng = selected.longitude;
            pickupAddress = "Mencari alamat jemput…";
            pickupGpsSelected = false;
            pickupGpsPinned = true;
            mapView.setPickup(pickupLat, pickupLng, pickupAddress);
            updateGpsBadge(liveGpsBest);
        } else {
            deliveryLat = selected.latitude;
            deliveryLng = selected.longitude;
            deliveryAddress = "Mencari alamat tujuan…";
            mapView.setDelivery(deliveryLat, deliveryLng, deliveryAddress);
        }
        finishCheckoutPointEdit();
        resolveAddressAsync(pickup, selected.latitude, selected.longitude);
    }

    private void restoreConfirmedPointLabels() {
        pickupText.setText("Penjemputan: " + pickupAddress);
        deliveryText.setText("Pengantaran: " + deliveryAddress);
        pointCardText(pickupBtn, "●  Jemput\n" + shortAddress(pickupAddress));
        pointCardText(deliveryBtn, "●  Tujuan\n" + shortAddress(deliveryAddress));
    }

    private void finishCheckoutPointEdit() {
        closePointSearch();
        editingCheckoutPoint = false;
        setCheckoutBackEnabled(false);
        mode = "delivery";
        deliverySelectionLocked = true;
        ++destinationResolveGeneration;
        pendingDeliveryTitle = "";
        pendingDeliverySubtitle = "";
        restoreConfirmedPointLabels();
        updateModeUI();
        if (mapView != null) mapView.post(() -> {
            if (!destroyed && !editingCheckoutPoint && mapView != null) mapView.fitAll();
        });
    }

    private void cancelCheckoutPointEdit() {
        if(manualRouteWarm!=null)manualRouteWarm.cancelPending();
        featureRuntime.cancel("ride-gesture-address");
        finishCheckoutPointEdit();
        if (locationQuoteReady) requestVisibleOsrmRoute();
        else requestPaymentQuote();
    }

    @Override public void onBackPressed() {
        if (pointSearchHost != null) { closePointSearch(); updateModeUI(); }
        else if (editingCheckoutPoint) cancelCheckoutPointEdit();
        else if (selectingWaypoint) {
            if (waypointDraft && waypointEditIndex == ecosystemFeatures.waypoints.length()) {
                removeWaypointAt(waypointEditIndex);
            } else {
                cancelWaypointSelection();
                updateWaypointsAndQuote();
            }
        } else super.onBackPressed();
    }

    private void setCheckoutBackEnabled(boolean enabled) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        if (enabled && checkoutBackCallback == null) {
            checkoutBackCallback = this::onBackPressed;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, checkoutBackCallback);
        } else if (!enabled && checkoutBackCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(checkoutBackCallback);
            checkoutBackCallback = null;
        }
    }

    /**
     * Smart destination search for TransRide + TransCar.
     * Places only selects a destination; Transiva's existing order, route and fare flow stays unchanged.
     */
    protected void initializePlacesAutocomplete() {
        try {
            if (Places.isInitialized()) return;
            String apiKey = getString(R.string.google_maps_key);
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                Places.initializeWithNewPlacesApiEnabled(getApplicationContext(), apiKey.trim());
            }
        } catch (Exception ignored) {
            // Map picker remains available as a safe fallback.
        }
    }

    private LinearLayout pointUtilityRow;
    private Button waypointHeaderAdd;
    private FrameLayout pointSearchHost;
    private EditText pointSearchInput;
    private LinearLayout pointSearchResults;
    private ScrollView pointSearchScroll;
    private final Handler pointSearchHandler = new Handler(Looper.getMainLooper());
    private long pointSelectionGeneration;

    protected void openDestinationAutocomplete() {
        if (ordering || (!editingCheckoutPoint && isRouteConfirmationLocked())) return;
        followInitialGpsCamera = false;
        if (!editingCheckoutPoint && "pickup".equals(mode)) { pickupGpsSelected = false; pickupGpsPinned = true; }
        showSmartDestinationSearch();
    }

    /** The selected field becomes the search box; the native map stays in place. */
    protected void showSmartDestinationSearch() {
        showSmartDestinationSearch("pickup".equals(mode) ? "pickup" : "delivery");
    }

    private String activePointMode() {
        return selectingWaypoint ? "waypoint" : mode;
    }

    private void showSmartDestinationSearch(String selectedMode) {
        final boolean waypoint = "waypoint".equals(selectedMode);
        final boolean pickup = "pickup".equals(selectedMode);
        final boolean compactScreen = getResources().getDisplayMetrics().heightPixels
                / getResources().getDisplayMetrics().density < 700;
        closePointSearch();
        activeSearchOriginLat = currentSearchOriginLat();
        activeSearchOriginLng = currentSearchOriginLng();
        if (waypoint) {
            JSONObject point = ecosystemFeatures.waypoints.optJSONObject(waypointEditIndex);
            if (point != null) {
                activeSearchOriginLat = point.optDouble("latitude");
                activeSearchOriginLng = point.optDouble("longitude");
            }
        } else {
            double oldLat = pickup ? pickupLat : deliveryLat;
            double oldLng = pickup ? pickupLng : deliveryLng;
            if (!editingCheckoutPoint) handlePointButtonClick(selectedMode);
            if (mapView != null && validCoord(oldLat, oldLng)) {
                centerLat = pickLat = oldLat; centerLng = pickLng = oldLng;
                mapView.centerOnInitialLocation(oldLat, oldLng, 17f);
            }
        }
        final FrameLayout host = new FrameLayout(this);
        host.setTag(selectedMode);
        pointSearchHost = host;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8),dp(6),dp(8),dp(8));
        String accent=waypoint?"#A65408":pickup?"#116138":"#B8201A";
        box.setBackground(roundStroke("#F9FFFFFF","#D9E6F5",dp(15),1));
        host.setElevation(dp(5));
        host.addView(box, new FrameLayout.LayoutParams(-1, -2));
        String fieldName=waypoint?"Singgah "+(waypointEditIndex+1):pickup?"Jemput":"Tujuan";
        TextView fieldLabel=text(fieldName,11,accent,true);
        fieldLabel.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        fieldLabel.setCompoundDrawablePadding(dp(5));
        if(!waypoint)fieldLabel.setCompoundDrawablesRelative(pointGlyph(pickup?R.drawable.ic_booking_pickup:R.drawable.ic_booking_destination,14),null,null,null);
        fieldLabel.setPadding(dp(3),0,0,dp(4));
        box.addView(fieldLabel,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText search = new EditText(this);
        pointSearchInput = search;
        search.setSingleLine(true);
        search.setTextSize(12);
        search.setPadding(dp(10), dp(3), dp(8), dp(3));
        search.setHint("Cari lokasi atau link Maps");
        search.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        search.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        search.setSelectAllOnFocus(false);
        search.setContentDescription(waypoint ? "Pencarian lokasi Singgah " + (waypointEditIndex + 1)
                : pickup ? "Pencarian lokasi jemput" : "Pencarian lokasi tujuan");
        search.setTextColor(Color.parseColor("#0B3A78"));
        search.setBackground(roundStroke("#FFFFFF", waypoint ? "#D97706" : pickup ? "#16A34A" : "#EF4444", dp(14), 2));
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        row.addView(search, new LinearLayout.LayoutParams(0, dp(44), 1));
        Button map = smallButton("Peta", "#EAF4FF", "#0B7CFF", "#C8D9EC");
        compactBookingButton(map);
        map.setContentDescription("Tutup pencarian dan pilih lokasi di peta");
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(58), dp(44));
        mlp.setMargins(dp(4), 0, 0, 0);
        row.addView(map, mlp);
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(this) {
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int height=View.MeasureSpec.getSize(heightSpec);
                if(floatingPage!=null && floatingPage.getHeight()>0){
                    int room=floatingPage.getHeight()-CustomerWindowPolicy.floatingRideBars(getWindow()).top-dp(132);
                    height=Math.min(height,Math.max(dp(52),room));
                }
                super.onMeasure(widthSpec,View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        pointSearchScroll = scroll;
        LinearLayout results = new LinearLayout(this);
        pointSearchResults = results;
        results.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(results, new ScrollView.LayoutParams(-1, -2));
        scroll.setVisibility(View.GONE);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, dp(compactScreen ? 126 : 150)));
        LinearLayout.LayoutParams focusSpace=new LinearLayout.LayoutParams(-1,-2);
        focusSpace.topMargin=dp(6);
        floatingTop.addView(host,2,focusSpace);
        routeEditor.setVisibility(View.GONE);
        collapsedRoute.setVisibility(View.GONE);
        if (pointUtilityRow != null) pointUtilityRow.setVisibility(View.GONE);
        if(android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled()){
            host.setPivotX(0f);host.setPivotY(0f);
            host.setAlpha(.55f);host.setTranslationY(-dp(8));host.setScaleX(.97f);
            host.animate().alpha(1f).translationY(0f).scaleX(1f).setDuration(210L)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        floatingPage.post(this::updateFloatingChrome);
        map.setOnClickListener(v -> { closePointSearch(); updateModeUI(); });
        initializePlacesAutocomplete();
        final AutocompleteSessionToken token = AutocompleteSessionToken.newInstance();
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int st, int count, int after) { }
            public void afterTextChanged(Editable e) { }
            public void onTextChanged(CharSequence c, int st, int before, int count) {
                pointSelectionGeneration++;
                ++warmGeneration;
                setLoading(false);
                pointSearchHandler.removeCallbacksAndMessages(null);
                if (transportPlaceSearch != null) transportPlaceSearch.cancel();
                final String query = c.toString().trim();
                results.setTag(query);
                results.removeAllViews();
                scroll.scrollTo(0, 0);
                scroll.setVisibility(query.length() >= PLACES_MIN_QUERY_CHARS ? View.VISIBLE : View.GONE);
                pointSearchHandler.postDelayed(() -> {
                    if (!isPointSearchCurrent(host, results, query)) return;
                    String mapsLink = TransportMapsInput.findLink(query);
                    if (!mapsLink.isEmpty()) {
                        showPlacesFriendlyFallback(results, "Membaca lokasi dari Google Maps…");
                        googleMapInput.setText(mapsLink);
                        useGoogleMapLinkForMode();
                    } else if (query.length() >= PLACES_MIN_QUERY_CHARS) {
                        loadSmartPredictions(query, token, results, host);
                    }
                }, PLACES_DEBOUNCE_MS);
            }
        });
        search.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            pointSearchHandler.removeCallbacksAndMessages(null);
            final String query = search.getText().toString().trim();
            String link = TransportMapsInput.findLink(query);
            if (!link.isEmpty()) {
                googleMapInput.setText(link); useGoogleMapLinkForMode();
            } else if (query.length() >= PLACES_MIN_QUERY_CHARS) {
                results.setTag(query); scroll.setVisibility(View.VISIBLE);
                loadSmartPredictions(query, token, results, host);
            }
            hideKeyboard();
            return true;
        });
        if (getIntent() != null && "delivery".equals(selectedMode)) {
            String query = getIntent().getStringExtra("destination_query");
            getIntent().removeExtra("destination_query");
            if (query != null && !query.trim().isEmpty()) {
                search.setText(query.trim()); search.setSelection(search.length());
            }
        }
        search.requestFocus();
        search.post(() -> {
            if (pointSearchHost != host || destroyed) return;
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                    .showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private boolean isPointSearchCurrent(FrameLayout host, LinearLayout results, String query) {
        return !destroyed && host != null && host.getParent() != null
                && activePointMode().equals(host.getTag()) && query.equals(results.getTag());
    }

    private void closePointSearch() {
        hideKeyboard();
        setLoading(false);
        pointSearchHandler.removeCallbacksAndMessages(null);
        if (transportPlaceSearch != null) transportPlaceSearch.cancel();
        pointSelectionGeneration++;
        ++warmGeneration;
        if (pointSearchHost != null && pointSearchHost.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup)pointSearchHost.getParent()).removeView(pointSearchHost);
        pointSearchHost = null; pointSearchInput = null;
        if(!destroyed && routeEditor!=null)renderCheckoutRoute();
        if(!destroyed && floatingPage!=null)floatingPage.post(this::updateFloatingChrome);
        pointSearchResults = null; pointSearchScroll = null;
        if (pointUtilityRow != null) pointUtilityRow.setVisibility(View.VISIBLE);
        if (pickupBtn != null) pickupBtn.setVisibility(View.VISIBLE);
        if (deliveryBtn != null) deliveryBtn.setVisibility(View.VISIBLE);
    }

    private TransportPlaceSearch transportPlaceSearch;
    private double activeSearchOriginLat = Double.NaN, activeSearchOriginLng = Double.NaN;

    protected void loadSmartPredictions(String query, AutocompleteSessionToken token, LinearLayout results, FrameLayout overlay) {
        if (query == null || !isPointSearchCurrent(overlay, results, query.trim())) return;
        showPlacesFriendlyFallback(results, "Mencari tempat di sekitar…");
        try {
            if (transportPlaceSearch == null) transportPlaceSearch = new TransportPlaceSearch(Places.createClient(this));
            transportPlaceSearch.search(query, currentSearchOriginLat(), currentSearchOriginLng(), token,
                    new TransportPlaceSearch.Callback() {
                public void onResults(java.util.List<TransportSearchRanking.Result> rows, boolean wider, boolean complete) {
                    if (!isPointSearchCurrent(overlay, results, query.trim())) return;
                    renderNearbyResults(rows, wider, complete, token, results, overlay);
                }
                public void onFailure() {
                    if (!isPointSearchCurrent(overlay, results, query.trim())) return;
                    showPlacesFriendlyFallback(results, "Tempat belum dapat dimuat. Coba lagi, tempel link Maps, atau pilih di peta.");
                }
            });
        } catch (Exception error) {
            placesErrorDetail("TRANSPORT_SEARCH", error);
            showPlacesFriendlyFallback(results, "Pencarian belum tersedia. Tempel link Maps atau pilih di peta.");
        }
    }

    protected double currentSearchOriginLat() {
        if (pointSearchHost != null && validCoord(activeSearchOriginLat, activeSearchOriginLng)) return activeSearchOriginLat;
        if (validCoord(pickupLat, pickupLng)) return pickupLat;
        if (liveGpsBest != null) return liveGpsBest.getLatitude();
        return validCoord(centerLat, centerLng) ? centerLat : Double.NaN;
    }
    protected double currentSearchOriginLng() {
        if (pointSearchHost != null && validCoord(activeSearchOriginLat, activeSearchOriginLng)) return activeSearchOriginLng;
        if (validCoord(pickupLat, pickupLng)) return pickupLng;
        if (liveGpsBest != null) return liveGpsBest.getLongitude();
        return validCoord(centerLat, centerLng) ? centerLng : Double.NaN;
    }

    protected void showPlacesFriendlyFallback(LinearLayout results, String message) {
        if (results == null) return;
        results.removeAllViews();
        TextView info = text(message, 11, "#64748B", false);
        info.setPadding(dp(8), dp(10), dp(8), dp(10));
        results.addView(info);
    }

    private void renderNearbyResults(java.util.List<TransportSearchRanking.Result> rows, boolean wider, boolean complete,
                                     AutocompleteSessionToken token, LinearLayout results, FrameLayout host) {
        int previousScroll = pointSearchScroll == null ? 0 : pointSearchScroll.getScrollY();
        results.removeAllViews();
        if (rows.isEmpty()) {
            showPlacesFriendlyFallback(results, "Belum ada hasil. Coba nama tempat lebih lengkap atau pilih di peta.");
            return;
        }
        // Only a single completed coordinate result may warm the exact fare.
        // No speculative batch, fresh road-provider request, or paid Google request.
        if(complete&&!wider&&rows.size()==1&&"delivery".equals(activePointMode())){
            TransportSearchRanking.Result candidate=rows.get(0);
            if(candidate.hasCoordinates())scheduleRouteWarm(candidate.latitude,candidate.longitude);
        }
        TextView heading = text(wider ? "Area sekitar belum ada hasil · area diperluas"
                : (complete ? "Sekitar lokasi · jarak lurus" : "Sekitar lokasi · melengkapi hasil…"), 9, "#64748B", false);
        heading.setPadding(dp(8), dp(5), dp(8), dp(5));
        results.addView(heading);
        int n = Math.min(10, rows.size());
        for (int i = 0; i < n; i++) {
            TransportSearchRanking.Result place = rows.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(9), dp(8), dp(9), dp(8));
            row.setMinimumHeight(dp(56));
            LinearLayout titleLine = new LinearLayout(this);
            titleLine.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = text(place.name, 12, "#172033", true);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            titleLine.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            TextView distance = text(TransportSearchRanking.distanceLabel(place.meters), 10, "#0B7CFF", true);
            distance.setGravity(Gravity.END);
            distance.setSingleLine(true);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(62), -2);
            dlp.leftMargin = dp(6);
            titleLine.addView(distance, dlp);
            row.addView(titleLine, new LinearLayout.LayoutParams(-1, -2));
            String address = place.address.replaceAll("(?i),?\\s*Indonesia\\s*$", "").trim();
            TextView subtitle = text(address.isEmpty() ? "Ketuk untuk memilih lokasi" : address, 10, "#64748B", false);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            subtitle.setPadding(0, dp(3), 0, 0);
            row.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));
            row.setContentDescription(place.name + ", " + place.address + ", jarak lurus " + TransportSearchRanking.distanceLabel(place.meters));
            row.setBackgroundResource(android.R.drawable.list_selector_background);
            row.setOnClickListener(v -> selectNearbyResult(place, token, host));
            results.addView(row, new LinearLayout.LayoutParams(-1, -2));
            if (i < n - 1) {
                View divider = new View(this); divider.setBackgroundColor(Color.parseColor("#E2E8F0"));
                results.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
            }
        }
        if (pointSearchScroll != null) pointSearchScroll.scrollTo(0, previousScroll);
    }

    private void selectNearbyResult(TransportSearchRanking.Result row, AutocompleteSessionToken token, FrameLayout host) {
        final String selectedMode = activePointMode();
        final long generation = ++pointSelectionGeneration;
        if (transportPlaceSearch != null) transportPlaceSearch.cancel();
        if (row.hasCoordinates()) {
            applyNearbyResult(row, host, selectedMode, generation);
            return;
        }
        try {
            java.util.List<Place.Field> fields = java.util.Arrays.asList(Place.Field.ID, Place.Field.NAME, Place.Field.ADDRESS, Place.Field.LAT_LNG);
            Places.createClient(this).fetchPlace(FetchPlaceRequest.builder(row.id, fields).setSessionToken(token).build())
                    .addOnSuccessListener(response -> {
                Place p = response.getPlace(); LatLng point = p.getLatLng();
                if (point == null) {
                    if (!destroyed && generation == pointSelectionGeneration) toastDialog("Koordinat tempat belum tersedia. Pilih di peta.");
                    return;
                }
                applyNearbyResult(new TransportSearchRanking.Result(row.id, firstNonEmpty(p.getName(), row.name),
                        firstNonEmpty(p.getAddress(), row.address), point.latitude, point.longitude, row.meters), host, selectedMode, generation);
            }).addOnFailureListener(error -> {
                if (!destroyed && generation == pointSelectionGeneration && host.getParent() != null)
                    toastDialog("Tempat belum dapat dipilih. Coba lagi atau pilih di peta.");
            });
        } catch (Exception error) { toastDialog("Tempat belum dapat dipilih. Coba lagi atau pilih di peta."); }
    }

    private void applyNearbyResult(TransportSearchRanking.Result row, FrameLayout host, String selectedMode, long generation) {
        if (destroyed || generation != pointSelectionGeneration || host.getParent() == null
                || !selectedMode.equals(activePointMode()) || !validCoord(row.latitude, row.longitude)) return;
        String address = row.address.isEmpty() ? row.name : row.name + ", " + row.address;
        if ("waypoint".equals(selectedMode)) {
            applyWaypointLocation(row.latitude, row.longitude, address, false);
            return;
        }
        if ("pickup".equals(selectedMode)) {
            pickupGpsSelected = false; pickupGpsPinned = true;
            pickupLat = row.latitude; pickupLng = row.longitude; pickupAddress = address;
            pickupText.setText("Penjemputan: " + address);
            pointCardText(pickupBtn, "●  Jemput\n" + shortAddress(row.name));
            updateGpsBadge(liveGpsBest);
            if (mapView != null) { mapView.setPickup(pickupLat, pickupLng, address); mapView.moveTo(pickupLat, pickupLng, 17f); }
        } else {
            deliveryLat = row.latitude; deliveryLng = row.longitude; deliveryAddress = address;
            deliverySelectionLocked = true;
            deliveryText.setText("Pengantaran: " + address);
            pointCardText(deliveryBtn, "●  Tujuan\n" + shortAddress(row.name));
            if (mapView != null) { mapView.setDelivery(deliveryLat, deliveryLng, address); mapView.moveTo(deliveryLat, deliveryLng, 17f); }
        }
        if (editingCheckoutPoint) {
            locationQuoteReady = false;
            finalFareQuote = null;
            lastQuotedFare = -1;
            finishCheckoutPointEdit();
        } else {
            closePointSearch();
            updateModeUI();
        }
        requestPaymentQuote();
    }

    protected String placesErrorDetail(String stage, Exception e) {
        String type = e == null ? "null" : e.getClass().getName();
        String msg = (e == null || e.getMessage() == null || e.getMessage().trim().isEmpty()) ? "(tanpa pesan)" : e.getMessage().trim();
        String cause = "";
        if (e != null && e.getCause() != null) {
            cause = "\nCause: " + e.getCause().getClass().getSimpleName() + ": " + String.valueOf(e.getCause().getMessage());
        }
        int statusCode = -1;
        String statusName = "NON_API_EXCEPTION";
        if (e instanceof ApiException) {
            ApiException ae = (ApiException)e;
            statusCode = ae.getStatusCode();
            statusName = placesStatusName(statusCode);
        }
        String runtimeKey = "";
        try { runtimeKey = getString(R.string.google_maps_key).trim(); } catch (Exception ignored) {}
        String keyTail = runtimeKey.length() <= 7 ? runtimeKey : runtimeKey.substring(runtimeKey.length() - 7);
        String sha1 = runtimeSigningSha1();
        String expectedTail = "ThmOXqo";
        String keyMatch = expectedTail.equals(keyTail) ? "COCOK" : "TIDAK COCOK";
        String diag = "Places gagal [" + stage + "]" +
                "\nStatus: " + statusName + " (" + statusCode + ")" +
                "\nException: " + type +
                "\nMessage: " + msg + cause +
                "\nSDK mode: Places API (New)" +
                "\nPackage: " + getPackageName() +
                "\nAPI key runtime: ..." + keyTail +
                "\nKey Cloud (...ThmOXqo): " + keyMatch +
                "\nSHA-1 runtime: " + sha1 +
                "\nJika status 9011 + key/SHA cocok: cek Billing dan restriction Places API (New) pada project key ini.";
        Log.e("TransivaPlaces", diag, e);
        return diag;
    }

    @SuppressWarnings("deprecation")
    protected String runtimeSigningSha1() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_SIGNATURES);
            if (pi.signatures == null || pi.signatures.length == 0) return "TIDAK TERBACA";
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(pi.signatures[0].toByteArray());
            StringBuilder out = new StringBuilder();
            for (byte b : digest) {
                if (out.length() > 0) out.append(':');
                out.append(String.format(java.util.Locale.US, "%02X", b & 0xFF));
            }
            return out.toString();
        } catch (Exception e) {
            Log.e("TransivaPlaces", "Gagal membaca SHA-1 runtime", e);
            return "ERROR: " + e.getClass().getSimpleName();
        }
    }

    protected String placesStatusName(int code) {
        switch (code) {
            case 0: return "SUCCESS";
            case 7: return "NETWORK_ERROR";
            case 8: return "INTERNAL_ERROR";
            case 10: return "DEVELOPER_ERROR";
            case 13: return "ERROR";
            case 14: return "INTERRUPTED";
            case 15: return "TIMEOUT";
            case 16: return "CANCELED";
            case 17: return "API_NOT_CONNECTED";
            default: return "STATUS_" + code;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != DuitkuSandboxCheckout.REQUEST_PAYMENT || resultCode != RESULT_OK || data == null) return;
        try {
            JSONObject receipt = new JSONObject(data.getStringExtra("order_receipt"));
            pickupLat = receipt.optDouble("pickup_lat", pickupLat);
            pickupLng = receipt.optDouble("pickup_lng", pickupLng);
            deliveryLat = receipt.optDouble("delivery_lat", deliveryLat);
            deliveryLng = receipt.optDouble("delivery_lng", deliveryLng);
            pickupAddress = receipt.optString("pickup_address", pickupAddress);
            deliveryAddress = receipt.optString("delivery_address", deliveryAddress);
            handleOrderResult(receipt);
        } catch (Exception invalid) {
            startActivity(new Intent(this, CustomerHistoryActivity.class));
        }
    }

    /** Tombol ringkasan di atas mengaktifkan pemilihan ulang titik terkait. */
    protected void handlePointButtonClick(String requestedMode) {
        pointSelectionGeneration++;
        setLoading(false);
        destinationResolveGeneration++;
        locationQuoteReady = false; quoteLoading = false; ++quoteVersion; featureRuntime.cancel("ride-fare-quote"); ++routePreviewVersion;
        followInitialGpsCamera = false;
        if ("pickup".equals(requestedMode)) { pickupGpsSelected = false; pickupGpsPinned = true; }
        mode = requestedMode;
        if ("pickup".equals(requestedMode)) {
            pickupLat = 0;
            pickupLng = 0;
            pickupAddress = "Lokasi jemput belum dipilih";
            pointCardText(pickupBtn, "●  Jemput\nCari lokasi / geser peta");
            ++pickupAddressRequest; pickupAddressResolving = false;
            if (mapView != null) mapView.clearPickup();
        } else {
            deliveryLat = 0;
            deliveryLng = 0;
            deliveryAddress = "Lokasi tujuan belum dipilih";
            pointCardText(deliveryBtn, "●  Tujuan\nCari lokasi / geser peta");
            ++deliveryAddressRequest;
            deliverySelectionLocked = false; pendingDeliveryTitle = ""; pendingDeliverySubtitle = "";
            if (mapView != null) mapView.clearDelivery();
        }
        updateModeUI();
    }




    /** Mengunci kandidat tujuan peta. Nama/koordinat tidak lagi mengikuti gesture setelah dikonfirmasi. */
    protected void confirmPendingDeliveryFromMap() {
        closePointSearch();
        final double lat = validCoord(pickLat, pickLng) ? pickLat : centerLat;
        final double lng = validCoord(pickLat, pickLng) ? pickLng : centerLng;
        if (!validCoord(lat, lng)) return;
        // Gesture labels are provisional; confirmed address enrichment remains asynchronous.
        String title = firstNonEmpty(pendingDeliveryTitle,String.format(Locale.US, "%.5f, %.5f", lat, lng));
        String subtitle = firstNonEmpty(pendingDeliverySubtitle, "");
        deliveryLat = lat; deliveryLng = lng;
        deliveryAddress = subtitle.isEmpty() ? title : title + ", " + subtitle;
        deliverySelectionLocked = true;
        deliveryText.setText("Pengantaran: " + deliveryAddress);
        pointCardText(deliveryBtn, "●  Tujuan\n" + title + (subtitle.isEmpty() ? "" : "  •  " + subtitle));
        deliveryBtn.setScaleX(0.97f); deliveryBtn.setScaleY(0.97f); deliveryBtn.setAlpha(0.72f);
        deliveryBtn.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260L).start();
        if (mapView != null) {
            mapView.setDelivery(deliveryLat, deliveryLng, deliveryAddress);
            mapView.showCenterPin(false);
        }
        setWizardProgress(1);
        updateModeUI();
        requestPaymentQuote();
        resolveAddressAsync(false,lat,lng);
    }

    protected void setPointFromCenter() {
        featureRuntime.cancel("ride-gesture-address");
        closePointSearch();
        double selectedLat = validCoord(pickLat, pickLng) ? pickLat : centerLat;
        double selectedLng = validCoord(pickLat, pickLng) ? pickLng : centerLng;
        if (!validCoord(selectedLat, selectedLng)) return;
        boolean pickupPoint="pickup".equals(mode);
        if(manualRouteWarm!=null)manualRouteWarm.handoff(pickupPoint?selectedLat:pickupLat,pickupPoint?selectedLng:pickupLng,pickupPoint?deliveryLat:selectedLat,pickupPoint?deliveryLng:selectedLng,ecosystemFeatures.waypoints,isCarService());

        if ("pickup".equals(mode)) {
            pickupGpsSelected = false; pickupGpsPinned = true;
            updateGpsBadge(liveGpsBest);
            pickupLat = selectedLat;
            pickupLng = selectedLng;
            pickupAddress = "Mencari alamat jemput...";

            pickupText.setText("Penjemputan: " + pickupAddress);
            pointCardText(pickupBtn, "●  Jemput\nMencari alamat...");
            if (mapView != null) mapView.setPickup(pickupLat, pickupLng, pickupAddress);

            resolveAddressAsync(true, pickupLat, pickupLng);
            mode = "delivery";
        } else {
            deliveryLat = selectedLat;
            deliveryLng = selectedLng;
            deliveryAddress = "Mencari alamat pengantaran...";

            deliveryText.setText("Pengantaran: " + deliveryAddress);
            pointCardText(deliveryBtn, "●  Tujuan\nMencari alamat...");
            if (mapView != null) mapView.setDelivery(deliveryLat, deliveryLng, deliveryAddress);

            resolveAddressAsync(false, deliveryLat, deliveryLng);
        }

        updateModeUI();

    }

    private PassengerLocationController passengerLocation;
    private Location liveGpsBest;
    private boolean pickupGpsSelected = true;
    private boolean pickupGpsPinned = false;
    private long pickupAddressRequest = 0;
    private android.widget.TextView pickupGpsBadge;
    private boolean followInitialGpsCamera = true;
    private boolean screenLocationActive;
    private boolean explicitGpsRequest;
    private long lastGpsAppliedAt = 0L;
    private void updateGpsBadge(Location loc) {
        if (pickupGpsBadge == null) return;
        String quality = gpsQuality(loc);
        pickupGpsBadge.setText(!pickupGpsSelected ? "Jemput dipilih manual" :
                (loc == null ? "GPS sedang mencari…" :
                (Math.abs(System.currentTimeMillis() - loc.getTime()) > 15000 ? "Ketuk untuk perbarui GPS" :
                "GPS ±" + Math.round(loc.getAccuracy()) + " m")));
        pickupGpsBadge.setContentDescription(quality + ". Ketuk untuk detail lokasi.");
        boolean fresh = loc != null && Math.abs(System.currentTimeMillis()-loc.getTime()) <= 15000 && loc.hasAccuracy();
        int color = !fresh || loc.getAccuracy()>50 ? 0xFFB64539 : loc.getAccuracy()<=20 ? 0xFF15803D : 0xFF935D0F;
        int actualColor=!pickupGpsSelected?0xFF64748B:color;
        pickupGpsBadge.setTextColor(actualColor);
        android.graphics.drawable.Drawable gps=pointGlyph(R.drawable.ic_booking_gps,14);
        if(gps!=null){gps=gps.mutate();gps.setTint(actualColor);pickupGpsBadge.setCompoundDrawablesRelative(gps,null,null,null);}
    }
    private String gpsQuality(Location loc) {
        if (loc == null) return "GPS mencari sinyal…";
        long age = Math.max(0, System.currentTimeMillis() - loc.getTime());
        if (age > 15000) return "🔴 GPS lama • perbarui lokasi";
        if (!loc.hasAccuracy()) return "🔴 Akurasi belum diketahui";
        int m = Math.round(loc.getAccuracy());
        return (m <= 20 ? "🟢 " : m <= 50 ? "🟡 " : "🔴 ") + "Akurasi GPS ±" + m + " m";
    }
    private void showGpsPickupDialog() {
        Location loc = liveGpsBest;
        new TransivaAlertDialogBuilder(this).setTitle("Lokasi jemput & GPS")
            .setMessage(gpsQuality(loc) + "\n\n" + (loc == null ? "Menunggu lokasi terkini." :
                "Ketelitian adalah perkiraan radius GPS, bukan jaminan titik tepat."))
            .setPositiveButton("⌖ Tetapkan GPS terbaru", (d,w) -> goToMyLocation())
            .setNegativeButton("Pilih manual", (d,w) -> { pickupGpsSelected=false; pickupGpsPinned=true; followInitialGpsCamera=false; mode="pickup"; openDestinationAutocomplete(); })
            .setNeutralButton("Tutup", null).show();
    }
    private void applyGpsPickup(Location loc, boolean force) {
        if (loc == null || !loc.hasAccuracy() || loc.getAccuracy() > 100f) return;
        if (Math.max(0L, (android.os.SystemClock.elapsedRealtimeNanos() - loc.getElapsedRealtimeNanos()) / 1000000L) > 15000L) return;
        if (editingCheckoutPoint || (!force && (!pickupGpsSelected || pickupGpsPinned || isRouteConfirmationLocked()))) return;
        if (!force && liveGpsBest != null && lastGpsAppliedAt > 0 &&
                loc.getTime() < lastGpsAppliedAt) return;
        pickupLat=loc.getLatitude(); pickupLng=loc.getLongitude();
        lastGpsAppliedAt=loc.getTime();
        pickupAddress="Mencari alamat lokasi terbaru…";
        if (pickupBtn != null) pointCardText(pickupBtn, "●  Jemput\n"+shortAddress(pickupAddress));
        updateGpsBadge(loc);
        if (pickupText != null) pickupText.setText("Penjemputan: "+pickupAddress);
        if (mapView != null) { mapView.setPickup(pickupLat,pickupLng,pickupAddress); if (force) mapView.moveTo(pickupLat,pickupLng,17f); }
        resolveAddressAsync(true,pickupLat,pickupLng);
    }
    private boolean hasLocationPermission() {
        return checkSelfPermissionCompat(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermissionCompat(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void startLiveGps() {
        if (!screenLocationActive || !hasLocationPermission()) return;
        if (passengerLocation == null) passengerLocation = new PassengerLocationController(this,
                new PassengerLocationController.Callback() {
            @Override public void onLocation(Location loc, boolean current) {
                if (!screenLocationActive || destroyed || isFinishing()) return;
                liveGpsBest = loc;
                queueNearbyPickup(false);
                updateGpsBadge(loc);
                if (editingCheckoutPoint || !pickupGpsSelected || pickupGpsPinned || isRouteConfirmationLocked()) return;
                // A recent cache can position the map immediately, but only a fresh,
                // accurate fix becomes the order's pickup coordinate.
                if (followInitialGpsCamera && mapView != null) {
                    mapView.centerOnInitialLocation(loc.getLatitude(), loc.getLongitude(), 17f);
                }
                if (!current) return;
                applyGpsPickup(loc, false);
                if (lastGpsAppliedAt != loc.getTime()) return;
                pickupGpsPinned = true;
                explicitGpsRequest = false;
                updateGpsBadge(loc);
                mode = "delivery";
                updateModeUI();
                refreshSmartAvailability();
            }
            @Override public void onUnavailable(String message) {
                if (!screenLocationActive || destroyed || isFinishing()) return;
                if (pickupGpsBadge != null && !validCoord(pickupLat, pickupLng)) {
                    pickupGpsBadge.setText("Pilih jemput di peta / GPS");
                    pickupGpsBadge.setContentDescription(message);
                }
                if (explicitGpsRequest) { explicitGpsRequest = false; toastDialog(message); }
            }
        });
        passengerLocation.start();
    }

    private void stopLiveGps() {
        if (passengerLocation != null) passengerLocation.stop();
    }

    protected void goToMyLocation() {
        if (editingCheckoutPoint || selectingWaypoint) {
            if (mapView != null && liveGpsBest != null) {
                mapView.centerOnInitialLocation(liveGpsBest.getLatitude(), liveGpsBest.getLongitude(), 17f);
            } else {
                toastDialog("Lokasi perangkat belum tersedia. Geser peta untuk memilih titik.");
            }
            return;
        }
        if (isRouteConfirmationLocked()) {
            if (mapView != null && liveGpsBest != null) {
                mapView.moveTo(liveGpsBest.getLatitude(), liveGpsBest.getLongitude(), 17f);
            } else toastDialog("Lokasi perangkat belum tersedia.");
            return;
        }
        closePointSearch();
        if (!hasLocationPermission()) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        explicitGpsRequest = true;
        pickupGpsSelected = true;
        pickupGpsPinned = false;
        followInitialGpsCamera = true;
        lastGpsAppliedAt = 0L;
        stopLiveGps();
        startLiveGps();
    }

    /** Smart Favorite: tujuan dari server favorit, jemput otomatis dari GPS saat ini. */
    protected void applySmartFavoriteIntent() {
        Intent intent = getIntent();
        if (intent == null || !intent.getBooleanExtra("smart_favorite", false)) return;
        double lat = intent.getDoubleExtra("smart_destination_lat", 0d);
        double lng = intent.getDoubleExtra("smart_destination_lng", 0d);
        if (!validCoord(lat, lng)) return;
        smartFavoriteIntent = true;
        deliveryLat = lat; deliveryLng = lng;
        deliveryAddress = firstNonEmpty(intent.getStringExtra("smart_destination_address"), intent.getStringExtra("smart_destination_label"), "Tujuan favorit");
        if (deliveryText != null) deliveryText.setText("Pengantaran: " + deliveryAddress);
        if (deliveryBtn != null) pointCardText(deliveryBtn, "●  Tujuan\n" + deliveryAddress);
        mode = "delivery";
        updateModeUI();
    }

    /** Applies a WhatsApp/Google Maps location received through SharedLocationActivity. */
    protected void applySharedLocationIntent() {
        Intent intent = getIntent();
        if (intent == null) return;

        String shared = intent.getStringExtra("shared_location_uri");
        String role = intent.getStringExtra("shared_location_role");
        if (shared == null || shared.trim().isEmpty()) return;

        final boolean asPickup = "pickup".equalsIgnoreCase(role);
        if (asPickup) { pickupGpsSelected = false; pickupGpsPinned = true; }
        followInitialGpsCamera = false;
        final String rawLocation = shared.trim();
        setLoading(true);

        featureRuntime.execute(() -> {
            String resolved = rawLocation;
            try {
                if (resolved.startsWith("geo:")) {
                    resolved = resolved.substring(4);
                }

                if (resolved.contains("maps.app.goo.gl") || resolved.contains("goo.gl/maps")) {
                    JSONObject response = postJson(
                            RESOLVE_MAPS_URL,
                            new JSONObject().put("url", resolved)
                    );
                    if (response.optBoolean("success", false)
                            && !response.optString("url", "").isEmpty()) {
                        resolved = response.optString("url");
                    }
                }

                final double[] coordinate = extractLatLng(resolved);
                featureRuntime.post(mainHandler, () -> {
                    setLoading(false);
                    if (coordinate == null || !validCoord(coordinate[0], coordinate[1])) {
                        toastDialog("Lokasi dari WhatsApp/Google Maps tidak bisa dibaca.");
                        return;
                    }

                    if (asPickup) {
                        pickupLat = coordinate[0];
                        pickupLng = coordinate[1];
                        pickupAddress = "Mencari alamat jemput...";
                        pickupText.setText("Penjemputan: " + pickupAddress);
                        pointCardText(pickupBtn, "●  Jemput\nMencari alamat...");
                        mode = "pickup";
                        if (mapView != null) {
                            mapView.setPickup(pickupLat, pickupLng, pickupAddress);
                            mapView.moveTo(pickupLat, pickupLng, 17f);
                        }
                        resolveAddressAsync(true, pickupLat, pickupLng);
                    } else {
                        deliveryLat = coordinate[0];
                        deliveryLng = coordinate[1];
                        deliveryAddress = "Mencari alamat pengantaran...";
                        deliveryText.setText("Pengantaran: " + deliveryAddress);
                        pointCardText(deliveryBtn, "●  Tujuan\nMencari alamat...");
                        mode = "delivery";
                        if (mapView != null) {
                            mapView.setDelivery(deliveryLat, deliveryLng, deliveryAddress);
                            mapView.moveTo(deliveryLat, deliveryLng, 17f);
                        }
                        resolveAddressAsync(false, deliveryLat, deliveryLng);
                    }
                    updateModeUI();
                });
            } catch (Exception ignored) {
                featureRuntime.post(mainHandler, () -> {
                    setLoading(false);
                    toastDialog("Gagal membuka lokasi yang dibagikan.");
                });
            }
        }, () -> { Exception ignored = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    setLoading(false);
                    toastDialog("Gagal membuka lokasi yang dibagikan.");
                });
             });
    }

    protected void useGoogleMapLink() {
        final String link = TransportMapsInput.findLink(googleMapInput.getText().toString());
        final String selectedMode = activePointMode();
        final long selectionGeneration = ++pointSelectionGeneration;
        if (link.length() == 0) {
            toastDialog("Tempel link lokasi Google Maps terlebih dahulu.");
            return;
        }

        hideKeyboard();
        setLoading(true);

        featureRuntime.execute(() -> {
            String finalLink = link;

            try {
                if (link.contains("maps.app.goo.gl") || link.contains("goo.gl/maps")) {
                    JSONObject res = postJson(RESOLVE_MAPS_URL, new JSONObject().put("url", link));
                    if (res.optBoolean("success", false) && res.optString("url", "").length() > 0) {
                        finalLink = res.optString("url");
                    }
                }

                double[] c = extractLatLng(finalLink);

                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || selectionGeneration != pointSelectionGeneration || !selectedMode.equals(activePointMode())) return;
                    setLoading(false);

                    if (c == null || !validCoord(c[0], c[1])) {
                        toastDialog("Link Google Maps tidak bisa dibaca.");
                        return;
                    }

                    if ("waypoint".equals(selectedMode)) {
                        googleMapInput.setText("");
                        applyWaypointLocation(c[0], c[1], "", true);
                        return;
                    }
                    boolean pickup = "pickup".equals(selectedMode);
                    if (pickup) {
                        pickupGpsSelected = false; pickupGpsPinned = true;
                        pickupLat=c[0]; pickupLng=c[1]; pickupAddress="Mencari alamat jemput...";
                        pickupText.setText("Penjemputan: "+pickupAddress); pointCardText(pickupBtn, "●  Lokasi Jemput\nMencari alamat...");
                        if(mapView!=null){mapView.setPickup(pickupLat,pickupLng,pickupAddress);mapView.moveTo(pickupLat,pickupLng,17f);}
                    } else {
                        deliverySelectionLocked = true;
                        deliveryLat=c[0]; deliveryLng=c[1]; deliveryAddress="Mencari alamat pengantaran...";
                        deliveryText.setText("Pengantaran: "+deliveryAddress); pointCardText(deliveryBtn, "●  Mau ke mana?\nMencari alamat...");
                        if(mapView!=null){mapView.setDelivery(deliveryLat,deliveryLng,deliveryAddress);mapView.moveTo(deliveryLat,deliveryLng,17f);}
                    }
                    googleMapInput.setText("");
                    if (editingCheckoutPoint) {
                        locationQuoteReady = false;
                        finalFareQuote = null;
                        lastQuotedFare = -1;
                        finishCheckoutPointEdit();
                    } else {
                        closePointSearch();
                        updateModeUI();
                    }
                    resolveAddressAsync(pickup, c[0], c[1]);
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || selectionGeneration != pointSelectionGeneration || !selectedMode.equals(activePointMode())) return;
                    setLoading(false);
                    toastDialog("Gagal membaca link Google Maps.");
                });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || selectionGeneration != pointSelectionGeneration || !selectedMode.equals(activePointMode())) return;
                    setLoading(false);
                    toastDialog("Gagal membaca link Google Maps.");
                });
             });
    }


    protected void useGoogleMapLinkForMode() {
        useGoogleMapLink();
    }

    protected double[] extractLatLng(String link) {
        return TransportMapsInput.coordinates(link);
    }


    protected void resolveAddressAsync(boolean isPickup, double lat, double lng) {
        long requestId = isPickup ? ++pickupAddressRequest : ++deliveryAddressRequest;
        if (isPickup) {
            pickupAddressResolving = true;
            resolvingPickupLat = lat;
            resolvingPickupLng = lng;
        }
        // A confirmed coordinate is a valid fallback address; the lookup still enriches the label.
        if(!addressReady(isPickup?pickupAddress:deliveryAddress)&&validCoord(lat,lng)){
            String fallback=String.format(Locale.US,"%.6f, %.6f",lat,lng);
            applyResolvedAddress(isPickup,fallback);
        }
        // Pricing depends on coordinates, not the reverse geocoder or landmark.
        // A changed coordinate invalidates via the fare input key.
        prefetchInstantPricing();
        requestPaymentQuote();
        updateWizardState();
        new ConfirmedAddressLookup(isPickup, requestId, lat, lng).start();
    }

    private final class ConfirmedAddressLookup {
        private final boolean pickup;
        private final long id;
        private final double lat, lng;
        private final String key;
        private final CustomerTransportSession owner = CustomerTransportSession.capture(PassengerTransportActivityLegacyCore.this);
        private final Runnable deadline = () -> complete("");
        private String road = "", localMerchant = "";
        private boolean finished;

        ConfirmedAddressLookup(boolean pickup, long id, double lat, double lng) {
            this.pickup = pickup;
            this.id = id;
            this.lat = lat;
            this.lng = lng;
            key = pickup ? "confirmed-pickup-address" : "confirmed-delivery-address";
        }

        void start() {
            mainHandler.postDelayed(deadline, 8000L);
            featureRuntime.executeLatest(key, CustomerLoadingCoordinator.CONTENT, () -> {
                String result = reverseAddress(lat, lng);
                featureRuntime.post(mainHandler, () -> {
                    if (current()) road = result;
                });
                String nearby = findNearestPlaceName(lat, lng);
                featureRuntime.post(mainHandler, () -> {
                    if (!current()) return;
                    localMerchant = nearby;
                    resolveNearestGooglePlace(lat, lng, this::complete);
                });
            }, () -> featureRuntime.post(mainHandler, deadline));
        }

        private boolean current() {
            return !finished && isCurrentAddressRequest(pickup, id, lat, lng)
                    && owner.matches(PassengerTransportActivityLegacyCore.this);
        }

        private void complete(String googleName) {
            if (!current()) return;
            finished = true;
            mainHandler.removeCallbacks(deadline);
            featureRuntime.cancel(key);
            if (pickup) pickupAddressResolving = false;
            String landmark = cleanLandmarkName(firstNonEmpty(googleName, localMerchant, ""));
            String address = road;
            if (!landmark.isEmpty()) address = "Dekat " + landmark + (road.isEmpty() ? "" : ", " + road);
            if (address.isEmpty()) address = String.format(Locale.US, "%.6f, %.6f", lat, lng);
            applyResolvedAddress(pickup, address);
        }
    }

    private boolean isCurrentAddressRequest(boolean pickup, long requestId, double lat, double lng) {
        long currentId = pickup ? pickupAddressRequest : deliveryAddressRequest;
        double currentLat = pickup ? pickupLat : deliveryLat;
        double currentLng = pickup ? pickupLng : deliveryLng;
        return !destroyed && currentId == requestId
                && Math.abs(lat - currentLat) <= .000001 && Math.abs(lng - currentLng) <= .000001;
    }

    protected interface NearbyPlaceCallback { void onResult(String name); }

    /** Cari landmark Google terdekat agar titik hasil geser peta mudah dipahami driver. */
    protected void resolveNearestGooglePlace(double lat, double lng, NearbyPlaceCallback callback) {
        try {
            if (!Places.isInitialized() || System.currentTimeMillis() < placesCooldownUntilMs) { callback.onResult(""); return; }
            final String cacheKey=String.format(Locale.US,"%.4f,%.4f",lat,lng);
            if(nearbyLandmarkCache.containsKey(cacheKey)){ callback.onResult(nearbyLandmarkCache.get(cacheKey)); return; }
            PlacesClient client = Places.createClient(this);
            java.util.List<Place.Field> fields = java.util.Arrays.asList(Place.Field.ID, Place.Field.NAME, Place.Field.LAT_LNG);
            SearchNearbyRequest request = SearchNearbyRequest.builder(CircularBounds.newInstance(new LatLng(lat, lng), 250.0), fields)
                    .setMaxResultCount(10).build();
            client.searchNearby(request).addOnSuccessListener(response -> {
                String bestName = ""; double best = 121.0;
                for (Place place : response.getPlaces()) {
                    LatLng point = place.getLatLng(); String name = cleanLandmarkName(place.getName());
                    if (point == null || name.isEmpty()) continue;
                    double d = distanceMeter(lat, lng, point.latitude, point.longitude);
                    // A POI farther than ~120 m is often misleading for a driver's pickup/dropoff label.
                    if (d <= 120.0 && d < best) { best = d; bestName = name; }
                }
                nearbyLandmarkCache.put(cacheKey,bestName);
                callback.onResult(bestName);
            }).addOnFailureListener(error -> {
                placesErrorDetail("NEARBY_LANDMARK", error);
                if(error instanceof ApiException) placesCooldownUntilMs=System.currentTimeMillis()+PLACES_ERROR_COOLDOWN_MS;
                callback.onResult("");
            });
        } catch (Exception ignored) { callback.onResult(""); }
    }

    /** Removes placeholder/generic names that must never be sent to drivers. */
    protected String cleanLandmarkName(String value) {
        String v = firstNonEmpty(value, "").trim();
        if (v.isEmpty()) return "";
        String n = v.toLowerCase(Locale.ROOT);
        if (n.equals("lokasi dipilih") || n.equals("selected location") || n.equals("pin dipilih") ||
                n.equals("lokasi") || n.equals("unnamed road") || n.equals("jalan tanpa nama")) return "";
        if (n.startsWith("dekat ")) v = v.substring(6).trim();
        return v;
    }

    /**
     * Driver-safe fallback when Google has no useful POI near the pin.
     * Prefer village/sub-locality + district/sub-admin-area + postal code instead of a generic placeholder.
     */
    protected String buildAdministrativeFallback(double lat, double lng) {
        try {
            if (!Geocoder.isPresent()) return "";
            Geocoder g = new Geocoder(this, new Locale("id", "ID"));
            List<Address> rows = g.getFromLocation(lat, lng, 1);
            if (rows == null || rows.isEmpty()) return "";
            Address a = rows.get(0);
            String village = firstNonEmpty(a.getSubLocality(), a.getLocality(), "");
            String district = firstNonEmpty(a.getSubAdminArea(), "");
            String postal = firstNonEmpty(a.getPostalCode(), "");
            StringBuilder out = new StringBuilder();
            if (!village.isEmpty()) out.append(village);
            if (!district.isEmpty() && !district.equalsIgnoreCase(village)) {
                if (out.length() > 0) out.append(", ");
                out.append(district);
            }
            if (!postal.isEmpty()) {
                if (out.length() > 0) out.append(" • ");
                out.append(postal);
            }
            return out.toString().trim();
        } catch (Exception ignored) { return ""; }
    }

    protected void applyResolvedAddress(boolean isPickup, String address) {
        if (destroyed) return;
        if (isPickup) {
            pickupAddress = address;
            pickupText.setText("Penjemputan: " + address);
            pointCardText(pickupBtn, "●  Jemput\n" + shortAddress(address));
            updateGpsBadge(liveGpsBest);
            if (mapView != null) mapView.setPickup(pickupLat, pickupLng, address);
        } else {
            deliveryAddress = address;
            deliveryText.setText("Pengantaran: " + address);
            pointCardText(deliveryBtn, "●  Tujuan\n" + shortAddress(address));
            if (mapView != null) mapView.setDelivery(deliveryLat, deliveryLng, address);
        }
        renderCheckoutRoute();
        if (quoteCoordinatesReady() && !activeFareValid() && !quoteLoading) requestPaymentQuote();
    }



    protected String buildSmartAddress(double lat, double lng) {
        String nearName = findNearestPlaceName(lat, lng);
        String roadName = reverseAddress(lat, lng);

        if (nearName.length() > 0 && roadName.length() > 0) {
            return "Dekat " + nearName + ", " + roadName;
        }

        if (nearName.length() > 0) {
            return "Dekat " + nearName;
        }

        if (roadName.length() > 0) {
            return roadName;
        }

        return String.format(Locale.US, "%.6f, %.6f", lat, lng);
    }

    protected String reverseAddress(double lat, double lng) {
        return geocodingRepository.reverse(lat, lng);
    }


    protected String compactDisplayName(String value) {
        String v = firstNonEmpty(value, "");
        if (v.length() == 0) return "";

        String[] parts = v.split(",");
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < parts.length && i < 3; i++) {
            String part = parts[i].trim();
            if (part.length() == 0) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(part);
        }

        return sb.length() > 0 ? sb.toString() : v;
    }

    protected String findNearestPlaceName(double lat, double lng) {
        String food = findNearestFromUrl(GET_BUSINESSES_URL, "businesses", lat, lng, 150);
        if (food.length() > 0) return food;

        String laundry = findNearestFromUrl(GET_LAUNDRIES_URL, "laundries", lat, lng, 150);
        if (laundry.length() > 0) return laundry;

        return "";
    }

    protected String findNearestFromUrl(String urlText, String arrayKey, double lat, double lng, double maxMeter) {
        try {
            JSONObject res = getJson(urlText + nearbyQuery(lat, lng) + "&radius_km=0.2&limit=4");

            if (!res.optBoolean("success", false)) return "";

            JSONArray arr = res.optJSONArray(arrayKey);
            if (arr == null) return "";

            String bestName = "";
            double bestDistance = maxMeter;

            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;

                double itemLat = item.optDouble("latitude", 0);
                double itemLng = item.optDouble("longitude", 0);

                if (!validCoord(itemLat, itemLng)) continue;

                double d = distanceMeter(lat, lng, itemLat, itemLng);

                if (d <= bestDistance) {
                    bestDistance = d;
                    bestName = firstNonEmpty(
                            item.optString("name", ""),
                            item.optString("business_name", ""),
                            item.optString("title", "")
                    );
                }
            }

            return bestName;
        } catch (Exception ignored) {
            return "";
        }
    }

    private double nearbyPickupLat = Double.NaN;
    private double nearbyPickupLng = Double.NaN;
    private int nearbyPickupGeneration;
    private final Runnable nearbyDriverPoll = this::loadOnlineDrivers;
    private final Runnable nearbyMerchantLoad = this::loadMapPlaces;

    private static String nearbyQuery(double latitude, double longitude) {
        return "?lat=" + latitude + "&lng=" + longitude;
    }

    private void queueNearbyPickup(boolean force) {
        if (!mapReady || !screenLocationActive || destroyed) return;
        double latitude = pickupLat, longitude = pickupLng;
        if (!validCoord(latitude, longitude) && liveGpsBest != null) {
            latitude = liveGpsBest.getLatitude();
            longitude = liveGpsBest.getLongitude();
        }
        if (!validCoord(latitude, longitude)) return;
        if (!force && validCoord(nearbyPickupLat, nearbyPickupLng)
                && distanceMeter(latitude, longitude, nearbyPickupLat, nearbyPickupLng) < 150) return;
        nearbyPickupLat = latitude;
        nearbyPickupLng = longitude;
        nearbyPickupGeneration++;
        featureRuntime.cancel("nearby-pickup-drivers");
        featureRuntime.cancel("nearby-pickup-merchants");
        mainHandler.removeCallbacks(nearbyDriverPoll);
        mainHandler.removeCallbacks(nearbyMerchantLoad);
        if (mapView != null) {
            mapView.clearOnlineDrivers();
            mapView.clearPlaces();
        }
        if (driverAvailabilityText != null) driverAvailabilityText.setVisibility(View.GONE);
        boolean routeFirst=quoteCoordinatesReady()&&!activeFareValid();
        mainHandler.postDelayed(nearbyDriverPoll, routeFirst?2000:200);
        mainHandler.postDelayed(nearbyMerchantLoad, routeFirst?3500:1200);
    }

    private void loadMapPlaces() {
        if (!screenLocationActive || !mapReady || destroyed) return;
        final int generation = nearbyPickupGeneration;
        final String url = GET_BUSINESSES_URL + nearbyQuery(nearbyPickupLat, nearbyPickupLng) + "&radius_km=3&limit=8";
        featureRuntime.executeLatest("nearby-pickup-merchants", CustomerLoadingCoordinator.CONTENT, () -> {
            try {
                JSONObject response = getJson(url);
                if (!response.optBoolean("success")) return;
                JSONArray merchants = response.optJSONArray("businesses");
                featureRuntime.post(mainHandler, () -> {
                    if (!screenLocationActive || destroyed || generation != nearbyPickupGeneration || mapView == null) return;
                    mapView.clearPlaces();
                    drawPlaces(merchants, "TransFood");
                });
            } catch (Exception ignored) { /* The map and booking remain available. */ }
        }, null);
    }

    protected void drawPlaces(JSONArray arr, String type) {
        if (arr == null) return;

        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;

            double lat = item.optDouble("latitude", 0);
            double lng = item.optDouble("longitude", 0);

            if (!validCoord(lat, lng)) continue;

            String name = firstNonEmpty(
                    item.optString("name", ""),
                    item.optString("business_name", ""),
                    type
            );

            String address = firstNonEmpty(
                    item.optString("address", ""),
                    item.optString("category", ""),
                    ""
            );

            if (mapView != null) mapView.addMerchantPlace(lat, lng, name,
                    CustomerMerchantMarker.title(item.optString("account_category"), type), address, item, false);
        }
    }

    private QuantumPresenceController quantumPresence;
    private void loadOnlineDrivers() {
        if(!screenLocationActive||!mapReady||destroyed||mapView==null)return;
        if(quantumPresence==null)quantumPresence=new QuantumPresenceController(this,mapView,BASE_URL,
            ()->new double[]{nearbyPickupLat,nearbyPickupLng},this::isCarService,this::showDriverAvailability);
        quantumPresence.start();
    }

    protected JSONObject getJson(String urlText) throws Exception {
        HttpURLConnection conn = null;

        try {
            conn = CustomerApiClient.open(this, urlText);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json");
            String requestToken = refreshAuthToken();
            if (!requestToken.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + requestToken);
                conn.setRequestProperty("X-App-Scope", "customer");
            }
            conn.setRequestProperty("X-Device-UUID", DeviceIdentityManager.getInstallationUuid(this));

            String body = readStream(conn.getInputStream()).trim();
            return body.length() == 0 ? new JSONObject() : new JSONObject(body);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    protected double distanceMeter(double lat1, double lng1, double lat2, double lng2) {
        return CustomerGeoMath.distanceMeters(lat1, lng1, lat2, lng2);
    }

    protected String refreshAuthToken() {
        try {
            String latest = new SessionManager(this).getToken();
            if (latest != null && !latest.trim().isEmpty()) {
                authToken = latest.trim();
            }
        } catch (Exception ignored) {}
        return authToken == null ? "" : authToken.trim();
    }

    protected boolean ensureAuthTokenForOrder() {
        if (!refreshAuthToken().isEmpty()) return true;
        toastDialog("Sesi login tidak memiliki token autentikasi. Silakan login ulang sekali untuk memperbarui sesi.");
        return false;
    }

    protected void createOrder() {
        if (ordering) return;
        if(!locationReady() || !activeFareValid()) { requestPaymentQuote(); updateWizardState(); return; }

        if (userId <= 0) {
            readUser();
        }

        if (userId <= 0) {
            toastDialog("Akun belum terbaca. Silakan masuk lagi.");
            return;
        }

        if (!ensureAuthTokenForOrder()) {
            return;
        }

        if (!validCoord(pickupLat, pickupLng)) {
            toastDialog("Pilih lokasi jemput terlebih dahulu.");
            return;
        }

        if (!validCoord(deliveryLat, deliveryLng)) {
            toastDialog("Pilih lokasi pengantaran terlebih dahulu.");
            return;
        }

        final String submittedDriverNote = noteInput == null ? "" : noteInput.getText().toString().trim();
        final String submittedRouteHash=pricedRoad==null?"":pricedRoad.hash;
        final String submittedQuoteToken=finalFareQuote==null?"":finalFareQuote.optString("quote_token", "");
        if(submittedQuoteToken.isEmpty()){requestPaymentQuote();toastDialog("Hitung ulang dan periksa tarif sebelum memesan.");return;}
        ordering = true;
        setLoading(true);
        orderBtn.setEnabled(false);
        orderBtn.setText(DuitkuSandboxCheckout.METHOD.equals(paymentMethod) ? "Membuat tagihan..." : "Mencari driver...");

        featureRuntime.executeOrder(() -> {
            try {
                String orderId = "ORD-" + System.currentTimeMillis();

                JSONObject pickup = new JSONObject();
                pickup.put("latitude", pickupLat);
                pickup.put("longitude", pickupLng);
                pickup.put("address", firstNonEmpty(pickupAddress, "Lokasi Jemput"));

                JSONObject delivery = new JSONObject();
                delivery.put("latitude", deliveryLat);
                delivery.put("longitude", deliveryLng);
                delivery.put("address", firstNonEmpty(deliveryAddress, "Lokasi Pengantaran"));

                JSONObject userLocation = new JSONObject();
                userLocation.put("latitude", pickupLat);
                userLocation.put("longitude", pickupLng);

                JSONObject payload = new JSONObject();
                payload.put("id", orderId);
                payload.put("quote_token", submittedQuoteToken);
                if(!submittedRouteHash.isEmpty())payload.put("route_hash",submittedRouteHash);
                payload.put("user_id", userId);
                payload.put("username", username);
                payload.put("customer", username);
                payload.put("order_type", serviceName());
                payload.put("driver_type", driverType());
                payload.put("service_type", serviceName());
                payload.put("service_name", serviceName());
                payload.put("price_mode", priceMode);
                payload.put("scheduled_at", scheduledAt);
                payload.put("family_member_id", familyMemberId);
                payload.put("price_guarantee", true);
                payload.put("pickup", pickup);
                payload.put("delivery", delivery);
                payload.put("pickup_address", firstNonEmpty(pickupAddress, "Lokasi Jemput"));
                payload.put("delivery_address", firstNonEmpty(deliveryAddress, "Lokasi Pengantaran"));
                payload.put("userLocation", userLocation);
                payload.put("note", submittedDriverNote);
                payload.put("payment_method", paymentMethod);
                payload.put("voucher_code", voucherInput == null ? "" : voucherInput.getText().toString().trim().toUpperCase(Locale.US));
                JSONObject eco = ecosystemFeatures.toJson();
                payload.put("ecosystem", eco);
                payload.put("waypoints", eco.optJSONArray("waypoints"));
                payload.put("trip_monitoring", ecosystemFeatures.tripMonitoring);
                payload.put("audio_protect", ecosystemFeatures.audioProtect);
                payload.put("group_size", ecosystemFeatures.groupSize);
                payload.put("split_fare_mode", ecosystemFeatures.splitFareMode);
                if (splitBillManager != null && !splitBillManager.sessionKey().isEmpty()) payload.put("split_session_key", splitBillManager.sessionKey());
                if (splitBillManager != null && splitBillManager.groupSize() > 1) payload.put("split_bill_required", true);

                JSONObject res = DuitkuSandboxCheckout.METHOD.equals(payload.optString("payment_method"))
                        ? DuitkuSandboxCheckout.create(this, CREATE_ORDER_URL, isCarService() ? "TransCar" : "TransRide", payload, TransivaHttpRepository.CHECKOUT_ORDER_TIMEOUT_MS)
                        : ReliableOrderClient.create(this, CREATE_ORDER_URL, payload, TransivaHttpRepository.CHECKOUT_ORDER_TIMEOUT_MS);
                featureRuntime.post(mainHandler, () -> handleOrderResult(res));
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> {
                    resetOrderButton();
                    if(CustomerOrderQuotePolicy.refreshRequired(e)){fareInputKey="";locationQuoteReady=false;requestPaymentQuote();}
                    if (!RideOrderRecoveryPrompt.show(this, CREATE_ORDER_URL)) toastDialog(ReliableOrderClient.failureMessage(e));
                });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    resetOrderButton();
                    if(CustomerOrderQuotePolicy.refreshRequired(e)){fareInputKey="";locationQuoteReady=false;requestPaymentQuote();}
                    toastDialog(ReliableOrderClient.failureMessage(e));
                });
             });
    }

    protected void handleOrderResult(JSONObject res) {
        resetOrderButton();

        if (res == null || !res.optBoolean("success", false)) {
            if(CustomerOrderQuotePolicy.refreshRequired(res)){fareInputKey="";locationQuoteReady=false;requestPaymentQuote();}
            String msg = res != null
                    ? res.optString("message", "Gagal membuat order " + orderNoun() + ".")
                    : "Gagal membuat order " + orderNoun() + ".";
            toastDialog(TransivaUserMessage.fromServer(msg));
            return;
        }

        if (DuitkuSandboxCheckout.showResult(this, CREATE_ORDER_URL, res, TIMEOUT_MS)) return;
        String orderId = firstNonEmpty(res.optString("order_id", ""), res.optString("id", ""));
        if (res.optBoolean("recovered_previous_attempt")) {
            RideOrderRecoveryPrompt.result(this, orderId, "Pesanan " + orderId + " sudah tercatat.");
            return;
        }
        syncEcosystemOrder(orderId);
        if (orderId.length() == 0) {
            toastDialog("Order berhasil, tetapi ID order tidak ditemukan.");
            return;
        }

        if ("scheduled".equalsIgnoreCase(res.optString("status", ""))) {
            ReliableOrderClient.acknowledgeRide(this, orderId);
            toastDialog("Perjalanan dijadwalkan untuk " + res.optString("scheduled_at", scheduledAt) + ". Driver akan dicari sekitar 15 menit sebelum jadwal.");
            finish();
            return;
        }

        getSharedPreferences("transiva", MODE_PRIVATE).edit()
                .putString("active_order_id", orderId)
                .putString("active_order_source", "orders")
                .putString("active_order_type", serviceName())
                .putString("active_driver_type", driverType())
                .putString("active_service_name", serviceName())
                .putString("pickup_lat", String.valueOf(pickupLat))
                .putString("pickup_lng", String.valueOf(pickupLng))
                .putString("delivery_lat", String.valueOf(deliveryLat))
                .putString("delivery_lng", String.valueOf(deliveryLng))
                .putString("pickup_address", firstNonEmpty(pickupAddress, "Lokasi Jemput"))
                .putString("delivery_address", firstNonEmpty(deliveryAddress, "Lokasi Pengantaran"))
                .putString("active_order_price", res.optString("price", ""))
                .putString("active_order_payment_method", res.optString("payment_method", paymentMethod))
                .putBoolean("active_order_trip_monitoring", ecosystemFeatures.tripMonitoring)
                .putBoolean("active_order_audio_protect", ecosystemFeatures.audioProtect)
                .putInt("active_order_group_size", ecosystemFeatures.groupSize)
                .putString("active_order_split_fare_mode", ecosystemFeatures.splitFareMode)
                .putString("active_order_voucher", res.optString("voucher_code", ""))
                .apply();

        try {
            Intent i = new Intent(this, SearchDriverActivity.class);
            i.putExtra("order_id", orderId);
            i.putExtra("active_order_id", orderId);
            i.putExtra("order_source", "orders");
            i.putExtra("active_driver_type", driverType());
            i.putExtra("driver_type", driverType());
            i.putExtra("active_order_type", serviceName());
            i.putExtra("pickup_lat", String.valueOf(pickupLat));
            i.putExtra("pickup_lng", String.valueOf(pickupLng));
            i.putExtra("delivery_lat", String.valueOf(deliveryLat));
            i.putExtra("delivery_lng", String.valueOf(deliveryLng));
            i.putExtra("pickup_address", firstNonEmpty(pickupAddress, "Lokasi Jemput"));
            i.putExtra("delivery_address", firstNonEmpty(deliveryAddress, "Lokasi Pengantaran"));
            startActivity(i);
            ReliableOrderClient.acknowledgeRide(this, orderId);
            finish();
        } catch (Exception e) {
            toastDialog("Order " + serviceName() + " berhasil dibuat. ID: " + orderId);
        }
    }

    protected void syncEcosystemOrder(String orderId){
        if(orderId==null||orderId.trim().isEmpty())return;
        JSONObject b=new JSONObject(); try{b.put("action","sync");b.put("order_id",orderId);b.put("ecosystem",ecosystemFeatures.toJson());}catch(Exception ignored){}
        featureRuntime.execute(()->{try{RideSafetyApi.post(this,"ride_ecosystem_order.php",b);}catch(Exception ignored){}}, () -> { Exception ignored = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis");  });
    }




    private int routePreviewVersion = 0;
    private int quoteVersion = 0;
    private boolean locationQuoteReady;
    private boolean quoteLoading;
    private boolean pickupAddressResolving;
    private double resolvingPickupLat, resolvingPickupLng;
    private long deliveryAddressRequest;
    private boolean locationReady() {
        return !editingCheckoutPoint && !selectingWaypoint && !waypointDraft && validCoord(pickupLat,pickupLng) && validCoord(deliveryLat,deliveryLng)
            && addressReady(pickupAddress) && addressReady(deliveryAddress);
    }
    private boolean addressReady(String address) {
        String value=address==null?"":address.trim().toLowerCase(Locale.ROOT);
        return !value.isEmpty() && !value.contains("mencari") && !value.contains("mengambil") && !value.contains("belum") && !value.contains("menunggu");
    }


    private String fareInputKey="";
    private long quoteValidUntil=0L;
    private boolean forceFullRoute;
    private boolean nextRouteCatalog;
    private boolean nextGoogleRoute;
    private JSONObject instantPricing;
    private String instantPricingKey="",instantPricingPending="";
    private long instantPricingUntil=0L,instantPricingRetryAfter=0L;
    private double pricingAnchorLat,pricingAnchorLng,pricingReuseRadius;
    private String pricingAnchorService="";

    private String warmKey="";
    private long warmUntil=0L;
    private long warmGeneration=0L;
    private long lastFarePrepareAt=-5000L;
    private QuantumRouteWarm manualRouteWarm;
    private String fareProfile(){return isCarService()?"car":"motor";}
    private boolean pricingUsable(){
        return instantPricing!=null&&android.os.SystemClock.elapsedRealtime()<instantPricingUntil
                &&pricingAnchorService.equals(fareProfile())&&validCoord(pickupLat,pickupLng)
                &&CustomerGeoMath.distanceMeters(pricingAnchorLat,pricingAnchorLng,pickupLat,pickupLng)<=pricingReuseRadius;
    }
    private void scheduleRouteWarm(double lat,double lng){
        ensureFareBridgeSession();
        if(!validCoord(pickupLat,pickupLng)||!validCoord(lat,lng)||!"delivery".equals(mode)||selectingWaypoint||ordering||editingCheckoutPoint||deliverySelectionLocked)return;
        final long generation=++warmGeneration;
        final double a=pickupLat,b=pickupLng;final String profile=fareProfile();
        final JSONArray stops;
        try{stops=new JSONArray(ecosystemFeatures.waypoints.toString());}catch(Exception e){return;}
        final String key=profile+"|"+SmartRoutingQuote.key(a,b,lat,lng,stops);
        final String voucher=voucherInput==null?"":voucherInput.getText().toString().trim().toUpperCase(Locale.US);
        final String method=paymentMethod,modeAtPrepare=priceMode;
        final String preparedInput=CheckoutIdentityV100.fare(key,isCarService(),method,modeAtPrepare,voucher);
        final CustomerTransportSession owner=CustomerTransportSession.capture(this);
        featureRuntime.postDelayed(mainHandler,()->{
            if(destroyed||ordering||generation!=warmGeneration||!screenLocationActive||!validCoord(pickupLat,pickupLng)
                    ||!profile.equals(fareProfile())||Math.abs(pickupLat-a)>.00000005||Math.abs(pickupLng-b)>.00000005
                    ||!key.equals(profile+"|"+SmartRoutingQuote.key(a,b,lat,lng,ecosystemFeatures.waypoints))
                    ||deliverySelectionLocked||editingCheckoutPoint||selectingWaypoint||!"delivery".equals(mode))return;
            long now=android.os.SystemClock.elapsedRealtime();
            if(!owner.matches(this)||quoteLoading||now-lastFarePrepareAt<5000L
                    ||preparedInput.equals(warmKey)&&now<warmUntil)return;
            lastFarePrepareAt=now;warmKey=preparedInput;warmUntil=now+15000L;
            JSONObject body=new JSONObject();try{body.put("route_only",true).put("fare_prepare",true).put("quick_checkout",true).put("payment_method",method).put("price_mode",modeAtPrepare).put("voucher_code",voucher).put("pickup_lat",a).put("pickup_lng",b)
                    .put("delivery_lat",lat).put("delivery_lng",lng).put("service_type","car".equals(profile)?"Transcar":"Transbike").put("waypoints",stops);}catch(Exception e){return;}
            featureRuntime.executeLatest("ride-route-warm",CustomerLoadingCoordinator.PREFETCH,()->{
                try{JSONObject r=TransivaHttpRepository.postJson(this,PAYMENT_QUOTE_URL,body,3500,owner);
                    if(!r.optBoolean("success")||!r.optBoolean("route_only"))return;
                    final boolean automatic;
                    if(r.optBoolean("fare_prepared")&&r.optInt("fare_bridge_version")==84){
                        if(!profile.equals(r.optString("route_profile"))||r.optInt("route_leg_count",-1)!=stops.length()+1
                                ||!r.optString("route_hash").matches("[a-f0-9]{64}"))return;
                        automatic=!r.optBoolean("route_local_retry_pending")&&(r.optBoolean("route_local_verified")||!r.optBoolean("route_detour_detected"));
                    }else{
                        SmartRoutingQuote road=SmartRoutingQuote.parse(r,profile,stops.length());
                        if(road==null)return;
                        automatic=!road.localRetryPending&&(road.localVerified||!road.detour);
                    }
                    featureRuntime.post(mainHandler,()->{
                        if(destroyed||!owner.matches(this)||!preparedInput.equals(warmKey))return;
                        if(fareBridgeOwner==null||!fareBridgeOwner.matches(this))return;
                        // Late preparation can only update display for precisely the matching fare key.
                        if(!locationQuoteReady||!preparedInput.equals(fareKey())){
                            fareBridge.remember(key,preparedInput,"",r,automatic,android.os.SystemClock.elapsedRealtime());
                        }
                        if(quoteLoading&&preparedInput.equals(fareKey()))showInstantEstimate();
                    });
                }catch(Exception ignored){}
            },()->{});
        },350L);
    }
    private String pricingPickupKey(){
        return CheckoutIdentityV100.pickup(isCarService(),pickupLat,pickupLng);
    }
    private String fareKey(){
        return CheckoutIdentityV100.fare(routeKey(),isCarService(),paymentMethod,priceMode,voucherInput==null?"":voucherInput.getText().toString());
    }
    private boolean quoteCoordinatesReady(){
        return !editingCheckoutPoint&&!selectingWaypoint&&!waypointDraft&&validCoord(pickupLat,pickupLng)&&validCoord(deliveryLat,deliveryLng);
    }
    private boolean activeFareValid(){
        return locationQuoteReady&&pricedRoad!=null&&finalFareQuote!=null
                &&pricedRoad.hash.equals(finalFareQuote.optString("route_hash"))
                &&finalFareQuote.optString("quote_token").matches("[a-f0-9]{64}")
                &&(routeChoice.requestedChoice(routeKey()).isEmpty()||pricedRoad.hash.equals(routeChoice.requestedChoice(routeKey())))
                &&fareBridgeOwner!=null&&fareBridgeOwner.matches(this)
                &&fareInputKey.equals(fareKey())&&android.os.SystemClock.elapsedRealtime()<quoteValidUntil;
    }
    private void prefetchInstantPricing(){
        if(destroyed||ordering||!validCoord(pickupLat,pickupLng))return;
        // With both pins confirmed, the authoritative quote already returns tariff:
        // do not launch an additional competing pricing request on cold pickup change.
        if(quoteCoordinatesReady()){
            if(!instantPricingPending.isEmpty()&&!instantPricingPending.equals(pricingPickupKey())){
                featureRuntime.cancel("ride-tariff-prefetch");instantPricingPending="";
            }
            return;
        }
        ensureFareBridgeSession();
        final String key=pricingPickupKey();long now=android.os.SystemClock.elapsedRealtime();
        if(pricingUsable()||key.equals(instantPricingPending)
                ||key.equals(instantPricingKey)&&now<instantPricingRetryAfter)return;
        instantPricingPending=key;instantPricingKey=key;instantPricing=null;instantPricingUntil=0L;
        final JSONObject request=new JSONObject();
        final CustomerTransportSession owner=CustomerTransportSession.capture(this);
        try{request.put("pricing_only",true).put("pickup_lat",pickupLat).put("pickup_lng",pickupLng)
                .put("service_type",isCarService()?"Transcar":"Transbike");}catch(org.json.JSONException e){instantPricingPending="";return;}
        featureRuntime.executeLatest("ride-tariff-prefetch",CustomerLoadingCoordinator.PREFETCH,()->{
            JSONObject result=null;
            try{result=TransivaHttpRepository.postJson(this,PAYMENT_QUOTE_URL,request,5000,owner);}catch(Exception ignored){}
            final JSONObject response=result;
            featureRuntime.post(mainHandler,()->{
                if(!owner.matches(this)||!key.equals(instantPricingPending)||!key.equals(pricingPickupKey())){if(key.equals(instantPricingPending))instantPricingPending="";return;}
                instantPricingPending="";
                if(response!=null&&response.optBoolean("success")&&response.optBoolean("pricing_only")
                        &&request.optString("service_type").equals(response.optString("service_type"))
                        &&Math.abs(request.optDouble("pickup_lat")-response.optDouble("pickup_lat",Double.NaN))<.0000001
                        &&Math.abs(request.optDouble("pickup_lng")-response.optDouble("pickup_lng",Double.NaN))<.0000001){
                    instantPricing=response.optJSONObject("pricing_policy");
                    pricingAnchorLat=request.optDouble("pickup_lat");pricingAnchorLng=request.optDouble("pickup_lng");
                    pricingAnchorService="Transcar".equals(request.optString("service_type"))?"car":"motor";
                    pricingReuseRadius=Math.max(.02,Math.min(500,response.optDouble("reuse_radius_m",.02)));
                    instantPricingUntil=android.os.SystemClock.elapsedRealtime()+1000L*Math.max(0,Math.min(120,response.optInt("valid_for_seconds",0)));
                    if(quoteLoading)showInstantEstimate();
                }else instantPricingRetryAfter=android.os.SystemClock.elapsedRealtime()+15000L;
            });
        },()->featureRuntime.post(mainHandler,()->{
            if(key.equals(instantPricingPending)){instantPricingPending="";instantPricingRetryAfter=android.os.SystemClock.elapsedRealtime()+15000L;}
        }));
    }
    private boolean showInstantEstimate(){
        if(!quoteCoordinatesReady()||!quoteLoading||!fareInputKey.equals(fareKey()))return false;
        if(fareBridgeOwner==null||!fareBridgeOwner.matches(this))return false;
        RideFareBridgeV84.Preview preview=fareBridge.preview(routeKey(),fareKey(),routeChoice.requestedChoice(routeKey()),
                pricingUsable()?instantPricing:null,
                InstantRideEstimate.directKm(pickupLat,pickupLng,deliveryLat,deliveryLng,ecosystemFeatures.waypoints),
                ecosystemFeatures.waypoints.length(),android.os.SystemClock.elapsedRealtime(),quoteSearchCatalog);
        if(preview==null)return false;
        boolean model=preview.source==RideFareBridgeV84.MODEL;
        boolean server=preview.source==RideFareBridgeV84.SERVER;
        finalPriceText.setText("Est. Rp"+formatMoney((int)preview.amount));
        finalPriceText.setContentDescription(server?"Pratinjau tarif server, menunggu verifikasi pesanan":
                model?"Estimasi jarak jalan model sebelum diskon":"Estimasi jarak jalan sebelum diskon");
        finalPriceText.setTextColor(Color.parseColor("#64748B"));
        if(!model&&preview.minutes>0){showTripEstimate(preview.km,preview.minutes);distanceInfoText.append(" · Memverifikasi");}
        else distanceInfoText.setText(serviceTitle()+" · Estimasi jalan");
        paymentSummaryText.setText(server?"Tarif server siap · verifikasi pesanan…":
                model?"Perkiraan jarak jalan · sebelum diskon. Tarif dapat berbeda.":
                "Jarak jalan sebelumnya · sebelum diskon, memverifikasi…");
        paymentSummaryText.setVisibility(View.VISIBLE);
        paymentSummaryText.setOnClickListener(null);
        return true;
    }

    private void requestPaymentQuote() {
        if (destroyed||ordering||editingCheckoutPoint) return;
        prefetchInstantPricing();
        final String inputKey=fareKey();
        if(quoteCoordinatesReady()&&inputKey.equals(fareInputKey)&&(quoteLoading||activeFareValid())){
            updateWizardState();requestVisibleOsrmRoute();return;
        }
        if(quoteCoordinatesReady()){
            if(manualRouteWarm!=null)manualRouteWarm.handoff(pickupLat,pickupLng,deliveryLat,deliveryLng,ecosystemFeatures.waypoints,isCarService());
            ++warmGeneration;
            featureRuntime.cancel("ride-route-warm");
            featureRuntime.cancel("ride-gesture-address");
        }
        final int quoteRequest = ++quoteVersion; featureRuntime.cancel("ride-fare-quote");
        fareInputKey=inputKey;quoteValidUntil=0L;
        locationQuoteReady=false;
        quoteLoading=false;
        premiumPointsApplied=false;SmartRidePremiumUi.points(premiumPointsButton,premiumPointBalance,false);
        updateWizardState();
        final String requestedRouteKey=routeKey();
        final String requestedRouteChoice=forceFullRoute?"":routeChoice.requestedChoice(requestedRouteKey);
        final boolean requestedCatalog=nextRouteCatalog;nextRouteCatalog=false;
        quoteSearchCatalog=requestedCatalog||forceFullRoute;
        final boolean requestedGoogle=nextGoogleRoute&&requestedCatalog;nextGoogleRoute=false;
        pricedRoad=null;
        if(paymentSummaryText!=null)paymentSummaryText.setVisibility(View.GONE);
        if(!quoteCoordinatesReady()) return;
        quoteLoading=true;
        SmartRidePremiumUi.status(premiumFareStatus,false,true);
        if (originalPriceText != null) originalPriceText.setVisibility(View.GONE);
        if (discountInfoText != null) discountInfoText.setVisibility(View.GONE);
        if (!validCoordinate(pickupLat, pickupLng)
                || !validCoordinate(deliveryLat, deliveryLng)) {
            if (paymentSummaryText != null) {
                paymentSummaryText.setText("Pilih titik penjemputan dan pengantaran");
            }
            if (distanceInfoText != null) distanceInfoText.setText(serviceName() + " • Jarak -");
            if (finalPriceText != null) finalPriceText.setText("Rp -");
            if (originalPriceText != null) originalPriceText.setVisibility(View.GONE);
            if (discountInfoText != null) discountInfoText.setVisibility(View.GONE);
            return;
        }

        if(mapView!=null&&checkoutRouteVisible)mapView.beginRoutePreparation();
        if (distanceInfoText != null) distanceInfoText.setText(requestedGoogle?"Mencari rute Google…":requestedCatalog?"Mencari rute gratis…":serviceTitle() + " · Menghitung rute");
        finalPriceText.setContentDescription("Sedang menghitung tarif");
        finalPriceText.setText("Menghitung...");
        finalPriceText.setTextColor(Color.parseColor("#64748B"));
        finalFareQuote=null;lastQuotedFare=-1;updateStopSummary();
        paymentSummaryText.setText("Menghitung biaya perjalanan...");
        showInstantEstimate();
        featureRuntime.postDelayed(mainHandler,()->{
            if(!destroyed&&quoteRequest==quoteVersion&&quoteLoading){
                if(!showInstantEstimate()){finalPriceText.setText("Memuat tarif...");
                    distanceInfoText.setText(serviceTitle()+" · Menghubungi server");}
            }
        },2500L);
        featureRuntime.postDelayed(mainHandler,()->{
            if(!destroyed&&quoteRequest==quoteVersion&&quoteLoading){
                if(!showInstantEstimate())distanceInfoText.setText(serviceTitle()+" · Menunggu rute terverifikasi");
            }
        },12000L);

        final JSONObject payload;
        try {
            payload = new JSONObject();

            JSONObject pickup = new JSONObject();
            pickup.put("latitude", pickupLat);
            pickup.put("longitude", pickupLng);

            JSONObject delivery = new JSONObject();
            delivery.put("latitude", deliveryLat);
            delivery.put("longitude", deliveryLng);

            payload.put("pickup", pickup);
            payload.put("delivery", delivery);

            // Field datar ditambahkan untuk kompatibilitas endpoint lama/hosting cache.
            payload.put("pickup_lat", pickupLat);
            payload.put("pickup_lng", pickupLng);
            payload.put("delivery_lat", deliveryLat);
            payload.put("delivery_lng", deliveryLng);
            payload.put("service_type", isCarService() ? "Transcar" : "Transbike");
            payload.put("route_origin",pickupGpsSelected?"gps":"manual");
            payload.put("routing_client",100);
            payload.put("include_route_geometry", true);
            payload.put("quick_checkout",!forceFullRoute);
            payload.put("full_route_search",forceFullRoute);
            payload.put("route_catalog",requestedCatalog);
            payload.put("route_google_requested",requestedGoogle);
            forceFullRoute=false;
            if(!requestedRouteChoice.isEmpty())payload.put("route_choice",requestedRouteChoice);
            payload.put("payment_method", paymentMethod);
            payload.put("price_mode", priceMode);
            JSONObject ecosystem = new JSONObject(ecosystemFeatures.toJson().toString());
            payload.put("ecosystem", ecosystem);
            payload.put("waypoints", ecosystem.optJSONArray("waypoints"));
            payload.put(
                    "voucher_code",
                    voucherInput == null
                            ? ""
                            : voucherInput.getText().toString()
                            .trim()
                            .toUpperCase(Locale.US)
            );
        } catch (org.json.JSONException invalid) {
            quoteLoading = false;
            showQuoteRetry();
            return;
        }

        final long quantumQuoteEnqueued=android.os.SystemClock.elapsedRealtime();
        final CustomerTransportSession quantumQuoteOwner=CustomerTransportSession.capture(this);
        featureRuntime.executeLatest("ride-fare-quote",CustomerLoadingCoordinator.CHECKOUT,() -> {
            try {
                JSONObject res = TransivaHttpRepository.checkoutQuote(this,PAYMENT_QUOTE_URL,payload,quantumQuoteOwner,quantumQuoteEnqueued);
                SmartRoutingQuote road=SmartRoutingQuote.parse(res,payload.optString("service_type").equals("Transcar")?"car":"motor",
                        payload.optJSONArray("waypoints")==null?0:payload.optJSONArray("waypoints").length());

                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || !quantumQuoteOwner.matches(this) || quoteRequest != quoteVersion || !inputKey.equals(fareKey())) return;
                    quoteLoading=false;
                    if(mapView!=null)mapView.endRoutePreparation();
                    if (!res.optBoolean("success", false)) {
                        String message = firstNonEmpty(
                                res.optString("message", ""),
                                "Tarif belum dapat dihitung"
                        );
                        paymentSummaryText.setText(TransivaUserMessage.fromServer(message));
                        if("ROUTE_CHOICE_EXPIRED".equals(res.optString("error_code")))routeChoice.clear();
                        showQuoteRetry();
                        finalPriceText.setTextColor(Color.parseColor("#0B3A78"));
                        return;
                    }

                    finalFareQuote=res;
                    applyStopPricing(res.optJSONObject("stop_pricing"));
                    int original = jsonInt(
                            res,
                            "original_price",
                            jsonInt(res, "standard_price", 0)
                    );
                    royaltyOriginalFare=original;
                    int discount = jsonInt(res, "discount", 0);
                    int voucherDiscount = jsonInt(res, "voucher_discount", Math.max(0,discount-jsonInt(res,"hemat_discount",0)));
                    String appliedVoucher=res.optString("voucher_code", "");
                    updateVoucherAction(!appliedVoucher.isEmpty(), voucherDiscount);
                    int total = jsonInt(
                            res,
                            "price",
                            jsonInt(res, "final_price", original)
                    );
                    int balance = jsonInt(res, "balance", 0);
                    int hematRemaining = jsonInt(res, "hemat_remaining", -1);
                    int hematLimit = jsonInt(res, "hemat_limit", -1);
                    String hematTier = res.optString("hemat_tier", "");

                    double distanceKm = res.optDouble("distance_km", Double.NaN);
                    double durationMinutes = res.optDouble("duration_minutes", Double.NaN);
                    if (road==null || !Double.isFinite(distanceKm) || distanceKm<0
                            || !Double.isFinite(durationMinutes) || durationMinutes<0) {
                        finalFareQuote=null;
                        if(mapView!=null)mapView.clearRoute();
                        paymentSummaryText.setText("Rute jalan belum dapat diverifikasi. Hitung ulang.");
                        showQuoteRetry();
                        return;
                    }

                    showTripEstimate(distanceKm,Math.max(1.0,durationMinutes));
                    distanceInfoText.append(road.suffix().endsWith("▾")?" · Pilih rute ▾":road.suffix()+" · Pilih rute ▾");

                    if (!CustomerFinancialRules.validRideQuote(original, total) || !res.optString("quote_token","").matches("[a-f0-9]{64}")) {
                        paymentSummaryText.setText("Biaya belum tersedia");
                        showQuoteRetry();
                        finalPriceText.setTextColor(Color.parseColor("#0B3A78"));
                        return;
                    }

                    if(!requestedRouteChoice.isEmpty()&&!requestedRouteChoice.equals(road.hash)){
                        paymentSummaryText.setText("Rute pilihan berubah. Pilih ulang sebelum memesan.");
                        routeChoice.clear();showQuoteRetry();return;
                    }
                    fareBridge.remember(requestedRouteKey,inputKey,requestedRouteChoice,res,
                            requestedRouteChoice.isEmpty()&&!road.localRetryPending&&(road.localVerified||!road.detour),
                            android.os.SystemClock.elapsedRealtime());
                    routeChoice.remember(requestedRouteKey,road);
                    pricedRoad=road;
                    quoteValidUntil=android.os.SystemClock.elapsedRealtime()+1000L*Math.max(0,Math.min(270,res.optInt("quote_valid_for_seconds",300)-30));
                    locationQuoteReady=true;
                    requestVisibleOsrmRoute();
                    lastQuotedFare = total;
                    int actualCoins=jsonInt(res,"coin_balance",-1);
                    if(actualCoins>=0)premiumPointBalance=actualCoins;
                    premiumPointsApplied="hemat".equals(priceMode);
                    SmartRidePremiumUi.points(premiumPointsButton,premiumPointBalance,premiumPointsApplied);
                    // Keep the verified quote/map usable; never trigger background full
                    // provider searches merely because a local candidate timed out.
                    final long refreshDelay=Math.max(1000L,quoteValidUntil-android.os.SystemClock.elapsedRealtime()-15000L);
                    featureRuntime.postDelayed(mainHandler,()->{if(!destroyed&&screenLocationActive&&!ordering&&quoteRequest==quoteVersion&&inputKey.equals(fareKey())&&quoteCoordinatesReady()){fareInputKey="";requestPaymentQuote();}},refreshDelay);
                    finalPriceText.setContentDescription("Tarif Rp " + formatMoney(total));
                    SmartRidePremiumUi.verifiedPrice(finalPriceText,"Rp" + formatMoney(total));
                    updateWizardState();

                    if (discount > 0 && original > total) {
                        originalPriceText.setVisibility(View.VISIBLE);
                        originalPriceText.setText("Rp " + formatMoney(original));
                        originalPriceText.setPaintFlags(
                                originalPriceText.getPaintFlags()
                                        | Paint.STRIKE_THRU_TEXT_FLAG
                        );
                        finalPriceText.setTextColor(Color.parseColor("#16A34A"));
                        discountInfoText.setVisibility(View.VISIBLE);
                        discountInfoText.setText(
                                "Hemat Rp " + formatMoney(discount)
                        );
                    } else {
                        originalPriceText.setVisibility(View.GONE);
                        originalPriceText.setPaintFlags(
                                originalPriceText.getPaintFlags()
                                        & ~Paint.STRIKE_THRU_TEXT_FLAG
                        );
                        finalPriceText.setTextColor(Color.parseColor("#0B3A78"));
                        discountInfoText.setVisibility(View.GONE);
                    }

                    String info = DuitkuSandboxCheckout.label(paymentMethod);
                    paymentChoiceBtn.setText(paymentButtonLabel());
                    if (paymentMethod.equals("balance")) {
                        info += " • Saldo Rp" + formatMoney(balance);
                    }
                    if (ecosystemFeatures.groupSize > 1) {
                        int share = (int)Math.ceil(total / (double)ecosystemFeatures.groupSize);
                        info += " • Group " + ecosystemFeatures.groupSize + " ≈ Rp" + formatMoney(share) + "/orang";
                    }
                    if (ecosystemFeatures.waypoints.length() > 0) {
                        info += " • " + ecosystemFeatures.waypoints.length() + " stop";
                    }

                    if(res.optInt("stop_fee")>0)info+="\nTermasuk biaya singgah Rp"+formatMoney(res.optInt("stop_fee"))+" • waktu tunggu dihitung terpisah";
                    fareText.setText("Biaya perjalanan: Rp" + formatMoney(total));
                    if(road.overshoot||road.detour||road.etaUncertain||road.localVerified||road.options.length()>1||road.catalogChecked){
                        paymentSummaryText.setText(road.overshoot?"Periksa putar balik · Ketuk jarak untuk pilihan rute":road.localVerified?"Jalan lokal · Ketuk jarak untuk pilihan rute":road.detour?"Rute memutar · Ketuk jarak untuk periksa pilihan":road.etaUncertain?"ETA berdasarkan model jalan · Ketuk jarak untuk alternatif":"Ketuk jarak untuk pilihan rute");
                        paymentSummaryText.setVisibility(View.VISIBLE);
                        paymentSummaryText.setOnClickListener(v->chooseRoad());
                    }else paymentSummaryText.setVisibility(View.GONE);
                    if(requestedCatalog&&screenLocationActive&&!ordering&&!editingCheckoutPoint){
                        if(road.catalogChecked)chooseRoad();
                        else toastDialog("Server belum mendukung pilihan tiga rute. Periksa versi server.");
                    }
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || !quantumQuoteOwner.matches(this) || quoteRequest != quoteVersion || !inputKey.equals(fareKey())) return;
                    quoteLoading=false;
                    String quoteError=e instanceof TransivaHttpRepository.ServerResponseException
                            ? e.getMessage() : "Biaya belum bisa dimuat. Coba lagi.";
                    if(e instanceof TransivaHttpRepository.ServerResponseException){
                        JSONObject error=((TransivaHttpRepository.ServerResponseException)e).response;
                        if(error!=null&&"ROUTE_CHOICE_EXPIRED".equals(error.optString("error_code")))routeChoice.clear();
                    }
                    paymentSummaryText.setText(TransivaUserMessage.fromServer(quoteError));
                    showQuoteRetry();
                    finalPriceText.setTextColor(Color.parseColor("#0B3A78"));
                });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || !quantumQuoteOwner.matches(this) || quoteRequest != quoteVersion || !inputKey.equals(fareKey())) return;
                    quoteLoading=false;
                    paymentSummaryText.setText("Biaya belum bisa dimuat. Coba lagi.");
                    showQuoteRetry();
                    finalPriceText.setTextColor(Color.parseColor("#0B3A78"));
                });
             });
    }

    private void showQuoteRetry() {
        if(mapView!=null)mapView.endRoutePreparation();
        locationQuoteReady=false;quoteValidUntil=0L;fareInputKey="";finalFareQuote=null;
        if(paymentSummaryText!=null){paymentSummaryText.setVisibility(View.VISIBLE);paymentSummaryText.setOnClickListener(null);}
        pricedRoad=null;
        if(mapView!=null)mapView.clearRoute();
        if(distanceInfoText!=null)distanceInfoText.setText(serviceTitle()+" · Rute belum tersedia");
        finalPriceText.setText("Hitung ulang ↻");
        finalPriceText.setContentDescription("Tarif belum tersedia. Ketuk untuk hitung ulang ongkir.");
        updateWizardState();
    }

    private int jsonInt(JSONObject json, String key, int fallback) {
        return CustomerJsonValues.intValue(json, key, fallback);
    }

    private double jsonDouble(JSONObject json, String key, double fallback) {
        return CustomerJsonValues.doubleValue(json, key, fallback);
    }

    private String formatMoney(int value) {
        return CustomerCommonFormatters.formatMoneyInt(value);
    }

    private boolean validCoordinate(double latitude, double longitude) {
        return CustomerGeoMath.valid(latitude, longitude);
    }

    private JSONObject postJson(String urlText, JSONObject payload) throws Exception {
        return TransivaHttpRepository.postJson(this, urlText, payload, TIMEOUT_MS);
    }

    private String readStream(InputStream stream) throws Exception {
        return CustomerIo.readUtf8(stream);
    }

    private void updateModeUI() {
        queueNearbyPickup(false);
        prefetchInstantPricing();
        boolean pickupMode = "pickup".equals(mode);

        boolean routeComplete = !editingCheckoutPoint && !selectingWaypoint && !waypointDraft && validCoord(pickupLat, pickupLng) && validCoord(deliveryLat, deliveryLng);
        if (checkoutRouteVisible != routeComplete) checkoutRouteExpanded = false;
        checkoutRouteVisible = routeComplete;
        if (bookingDetailsCard != null) bookingDetailsCard.setVisibility(routeComplete ? View.VISIBLE : View.GONE);
        if (pickPointBar != null) {
            pickPointBar.setVisibility(routeComplete || waypointDraft&&!selectingWaypoint ? View.GONE : View.VISIBLE);
            pickPointAction.setEnabled(mapReady && !ordering);
            updatePickerLabel(selectingWaypoint ? "Pilih lokasi singgah" : pickupMode ? "Pilih titik jemput" : "Pilih titik tujuan");
        }
        renderCheckoutRoute();
        if (pickupBtn != null) pickupBtn.setContentDescription("Ubah titik jemput. " + pickupAddress);
        if (deliveryBtn != null) deliveryBtn.setContentDescription("Ubah titik tujuan. " + deliveryAddress);
        if (backBtn != null) {
            backBtn.setText("‹");
            backBtn.setContentDescription(editingCheckoutPoint ? "Batalkan perubahan titik" : "Tutup " + serviceTitle());
        }
        if (pointUtilityRow != null && pointSearchHost == null) {
            pointUtilityRow.setVisibility(editingCheckoutPoint ? View.GONE : View.VISIBLE);
        }
        if (waypointBtn != null) waypointBtn.setVisibility(View.GONE);
        refreshWaypointHeader();
        if (mapView != null) {
            if (routeComplete) {
                mapView.showOrderAction(false, "");
            } else {
                if (selectingWaypoint) mapView.setWaypointSelectionMode(waypointEditIndex + 1, "PILIH SINGGAH " + (waypointEditIndex + 1));
                else mapView.setSelectionMode(pickupMode ? "pickup" : "delivery");
                mapView.showCenterPin(true);
            }
        }
        updateWizardState();
    }

    private void requestVisibleOsrmRoute() {
        if (destroyed || editingCheckoutPoint || !checkoutRouteVisible || !mapReady || mapView == null
                || !locationQuoteReady || pricedRoad == null) return;
        mapView.setCheckoutFareCategory(pricedRoad.localVerified?"local":"google_routes".equals(pricedRoad.providerEngine)?"google":"default");
        pricedRoad.draw(mapView,ecosystemFeatures.waypoints);
    }
    private boolean validCoord(double lat, double lng) {
        return CustomerGeoMath.valid(lat, lng);
    }
    private boolean isDriverBusy(JSONObject driver) {
        if (driver == null) return false;
        Object raw = driver.opt("is_busy");
        if (raw == null || raw == JSONObject.NULL) raw = driver.opt("busy");
        if (raw == null || raw == JSONObject.NULL) raw = driver.opt("status");
        String value = String.valueOf(raw == null ? "" : raw).trim().toLowerCase(Locale.US);
        return "1".equals(value) || "true".equals(value) || "busy".equals(value)
                || "sibuk".equals(value) || "on_trip".equals(value)
                || "in_progress".equals(value) || "driver_accepted".equals(value);
    }

    private void handleWizardPrimaryAction() {
        if(!locationReady()) { updateWizardState(); return; }
        if (!validCoord(deliveryLat, deliveryLng)) {
            mode = "delivery";
            updateModeUI();
            toastDialog("Tentukan tujuan perjalanan terlebih dahulu.");
            return;
        }
        if (!validCoord(pickupLat, pickupLng)) {
            mode = "pickup";
            updateModeUI();
            toastDialog("Periksa dan tentukan lokasi jemput.");
            return;
        }
        if (!activeFareValid() || finalPriceText == null || finalPriceText.getText().toString().contains("-")) {
            requestPaymentQuote();
            toastDialog("Sedang menghitung harga perjalanan. Coba lagi sebentar.");
            return;
        }
        if (wizardStepText != null) {
            String green = "#16A34A";
            wizardStepText.setText(android.text.Html.fromHtml("<font color='"+green+"'><b>✓ Tujuan</b></font> &nbsp;›&nbsp; <font color='"+green+"'><b>✓ Harga</b></font> &nbsp;›&nbsp; <font color='"+green+"'><b>✓ Pesan</b></font>"));
            wizardStepText.setScaleX(.96f); wizardStepText.setScaleY(.96f);
            wizardStepText.animate().scaleX(1f).scaleY(1f).setDuration(180L).start();
        }
        createOrder();
    }

    private void setWizardProgress(int stage) {
        if (wizardStepText == null) return;
        String green = "#16A34A", blue = "#0B7CFF", gray = "#94A3B8";
        String a = stage > 0 ? "<font color='"+green+"'><b>✓ Tujuan</b></font>" : "<font color='"+blue+"'><b>● Tujuan</b></font>";
        String b = stage > 1 ? "<font color='"+green+"'><b>✓ Harga</b></font>" : (stage == 1 ? "<font color='"+blue+"'><b>● Harga</b></font>" : "<font color='"+gray+"'>2 Harga</font>");
        String c = stage >= 2 ? "<font color='"+blue+"'><b>● Pesan</b></font>" : "<font color='"+gray+"'>3 Pesan</font>";
        wizardStepText.setText(android.text.Html.fromHtml(a + " &nbsp;›&nbsp; " + b + " &nbsp;›&nbsp; " + c));
        wizardStepText.setAlpha(0.55f);
        wizardStepText.animate().alpha(1f).setDuration(220L).start();
    }

    private void updateWizardState() {
        if (orderBtn == null) return;
        if (ordering) {
            orderBtn.setVisibility(View.VISIBLE);
            orderBtn.setEnabled(false);
            return;
        }
        boolean ready = locationReady() && activeFareValid() && lastQuotedFare >= 0;
        SmartRidePremiumUi.status(premiumFareStatus,ready,quoteLoading);
        orderBtn.setVisibility(ready ? View.VISIBLE : View.GONE);
        orderBtn.setEnabled(ready);
        orderBtn.setAlpha(1f);
        if (wizardStepText != null) setWizardProgress(ready ? 2 : (locationReady() ? 1 : 0));
        if (ready) orderBtn.setText(DuitkuSandboxCheckout.METHOD.equals(paymentMethod) ? "Bayar QRIS"
                : "Pesan " + serviceTitle());
    }

    private void resetOrderButton() { ordering = false; setLoading(false); orderBtn.setEnabled(true); updateWizardState(); }
    private void setLoading(boolean b) { if (progressBar != null) progressBar.setVisibility(b ? View.VISIBLE : View.GONE); }
    private int checkSelfPermissionCompat(String p) { return android.os.Build.VERSION.SDK_INT >= 23 ? checkSelfPermission(p) : PackageManager.PERMISSION_GRANTED; }
    private void requestLocationIfNeeded() {
        if (!hasLocationPermission() && android.os.Build.VERSION.SDK_INT >= 23)
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION && hasLocationPermission()) startLiveGps();
    }

    private void hideKeyboard() {
        try {
            View focused = getCurrentFocus();
            View source = focused != null ? focused : (pointSearchInput != null ? pointSearchInput : googleMapInput);
            if (source != null) ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(source.getWindowToken(), 0);
        } catch (Exception ignored) { }
    }
    private void toastDialog(String msg) { try { new TransivaAlertDialogBuilder(this).setTitle("Transiva").setMessage(msg).setPositiveButton("OK", null).show(); } catch (Exception ignored) {} }
    private String firstNonEmpty(String... v) {
        return CustomerCommonFormatters.firstBasic(v);
    }

    private Button compactPointButton(String title, String sub, String color) {
        Button b = new Button(this);
        b.setText(title + "\n" + sub);
        b.setAllCaps(false);
        b.setTextSize(11f);
        b.setMaxLines(2);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(10), dp(2), dp(8), dp(2));
        b.setIncludeFontPadding(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor(color));
        flatRideButton(b);
        b.setBackground(rideRipple("#FFFFFF", "#E2E8F0",11));
        return b;
    }

    private String shortAddress(String value) {
        String v = firstNonEmpty(value, "");
        if (v.length() > 38) return v.substring(0, 38) + "...";
        return v;
    }

    private String shortCoord(double lat, double lng) {
        return String.format(Locale.US, "%.5f, %.5f", lat, lng);
    }

    private String cleanError(String value) {
        String v = firstNonEmpty(value, "");
        if (v.length() == 0) return "";
        if (v.length() > 160) v = v.substring(0, 160);
        return v;
    }



    private int getDrawableId(String... names) {
        try {
            for (String name : names) {
                int id = getResources().getIdentifier(name, "drawable", getPackageName());
                if (id > 0) return id;
            }
        } catch (Exception ignored) {}
        return 0;
    }



    private Button rowButton(String value, String color) { Button b = smallButton(value, "#FFFFFF", color, "#E2E8F0"); b.setGravity(Gravity.CENTER_VERTICAL); b.setPadding(dp(12), 0, dp(12), 0); return b; }
    private Button smallButton(String value, String bg, String fg, String stroke) { Button b = new Button(this); b.setText(value); b.setAllCaps(false); b.setTextSize(13); b.setTypeface(Typeface.DEFAULT_BOLD); b.setTextColor(Color.parseColor(fg)); b.setBackground(roundStroke(bg, stroke, dp(16), 1)); return b; }
    private TextView text(String value, int sp, String color, boolean bold) { TextView tv = new TextView(this); tv.setText(value); tv.setTextSize(sp); tv.setTextColor(Color.parseColor(color)); if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD); return tv; }
    private GradientDrawable round(String color, int radius) { GradientDrawable gd = new GradientDrawable(); gd.setColor(Color.parseColor(color)); gd.setCornerRadius(radius); return gd; }
    private GradientDrawable roundStroke(String color, String stroke, int radius, int width) { GradientDrawable gd = round(color, radius); gd.setStroke(dp(width), Color.parseColor(stroke)); return gd; }
    private int dp(int v) {
        return CustomerUiPrimitives.dp(this, v);
    }

    @Override protected void onStart() {
        super.onStart();
        if (mapView != null) mapView.onStartMap();
    }

    @Override protected void onResume() {
        super.onResume();
        featureRuntime.onResume();
        if (!ordering) RideOrderRecoveryPrompt.show(this, CREATE_ORDER_URL);
        screenLocationActive = true;
        if(manualRouteWarm!=null)manualRouteWarm.resume();
        updateGpsBadge(liveGpsBest);
        startLiveGps();
        if (mapView != null) mapView.onResumeMap();
        queueNearbyPickup(true);
        if(quoteCoordinatesReady()&&!ordering)requestPaymentQuote();
    }

    @Override protected void onPause() {
        screenLocationActive = false;
        if(manualRouteWarm!=null)manualRouteWarm.pause();
        ++warmGeneration;featureRuntime.cancel("ride-route-warm");featureRuntime.cancel("ride-gesture-address");
        if(quantumPresence!=null)quantumPresence.stop();
        nearbyPickupGeneration++;
        mainHandler.removeCallbacks(nearbyDriverPoll);
        mainHandler.removeCallbacks(nearbyMerchantLoad);
        featureRuntime.cancel("nearby-pickup-drivers");
        featureRuntime.cancel("nearby-pickup-merchants");
        stopLiveGps();
        featureRuntime.onPause();
        if (mapView != null) mapView.onPauseMap();
        super.onPause();
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        if (mapView != null) mapView.onLowMemoryMap();
    }

    @Override protected void onStop() {
        if (mapView != null) mapView.onStopMap();
        super.onStop();
    }

    @Override protected void onDestroy() {
        setCheckoutBackEnabled(false);
        if(quantumPresence!=null)quantumPresence.close();
        if(manualRouteWarm!=null)manualRouteWarm.close();
        featureRuntime.destroy();
        destroyed = true;
        CustomerWindowPolicy.setFloatingRideInsetsListener(getWindow(),null);
        screenLocationActive = false;
        stopLiveGps();
        closePointSearch();
        try {
            mainHandler.removeCallbacksAndMessages(null);
            if (mapView != null) {
                mapView.onDestroyMap();
                mapView = null;
            }
        } catch (Exception ignored) {}
        super.onDestroy();
    }

}
