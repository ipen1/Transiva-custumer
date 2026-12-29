package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.CountDownTimer;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import org.json.JSONException;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
class SearchDriverActivityScreenCore extends CustomerAdaptiveActivity {



    protected final CustomerFeatureRuntimeController featureRuntime =
            new CustomerFeatureRuntimeController(CustomerRealtimeCoordinator.Role.SEARCH);

    protected static final String BASE_URL = "https://transiva.my.id/";
    protected static final int TIMEOUT_MS = 20000;
    protected static final int REQ_LOCATION = 2201;

    protected final Handler mainHandler = new Handler(Looper.getMainLooper());

    protected FrameLayout pageRoot;
    protected CustomerMatchmakingView matchingView;
    protected TextView countdownText;
    protected TextView countdownLabel;
    protected CountDownTimer matchCountdown;
    protected long countdownRemainingMs = 30000L;
    protected int searchPhase = 1;
    protected String offeredDriverUsername = "";
    protected TextView titleText;
    protected TextView subtitleText;
    protected TextView driverNameText;
    protected TextView driverAvatarText;
    protected TextView driverPlateText;
    protected TextView acceptedBadgeText;
    private TextView acceptedRating;
    protected ImageView driverPhotoView;
    private static final long ACCEPTED_CARD_MS = 9000L;
    private ImageView acceptedVehiclePhoto;
    private Button acceptedChatButton;
    private TextView acceptedVehicleModel;
    protected LinearLayout driverCard;
    protected WebView miniMap;
    private RideSearchDroneView droneView;
    private ScrollView searchScroll;
    private double searchPickupLat, searchPickupLng;
    private boolean foreground;
    private Runnable pendingTripHandoff;
    private long handoffRemainingMs, handoffStartedAt;
    private boolean handoffScheduled;
    private final Runnable tripHandoff = () -> {
        if (!foreground || pendingTripHandoff == null || isFinishing() || isDestroyed()) return;
        handoffScheduled = false;
        Runnable open = pendingTripHandoff;
        pendingTripHandoff = null;
        open.run();
    };
    protected Button cancelBtn;
    protected ProgressBar progressBar;

    protected boolean isCanceling = false;
    protected boolean driverFound = false;
    protected boolean destroyed = false;

    protected String activeOrderId = "";
    private boolean shopOrder;
    private String requestedOrderType = "";
    protected double userLat = 0;
    protected double userLng = 0;
    protected boolean hasUserLocation = false;
    protected volatile String cachedDriverType = "bike";
    protected final AtomicBoolean matchRequestInFlight = new AtomicBoolean(false);
    protected final AtomicBoolean statusRequestInFlight = new AtomicBoolean(false);

    protected final Runnable driverMatchRunnable = new Runnable() {
        @Override public void run() {
            if (!destroyed && !isCanceling && !driverFound) {
                if(SmartTrafficV103.remaining()==0)loadMatchingDrivers();
                mainHandler.postDelayed(this, SmartTrafficV103.interval(8000L));
            }
        }
    };

    protected final Runnable checkOrderRunnable = new Runnable() {
        @Override public void run() {
            if (!destroyed && !isCanceling && !driverFound) {
                if(SmartTrafficV103.remaining("check_order_status.php")==0)checkOrderStatus();
                mainHandler.postDelayed(this, SmartTrafficV103.interval("check_order_status.php",3000L));
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            CustomerWindowPolicy.status(getWindow(), Color.parseColor("#071426"));
            CustomerWindowPolicy.navigation(getWindow(), Color.parseColor("#071426"));
        } catch (Exception ignored) {}

        activeOrderId = firstNonEmpty(
                getIntent().getStringExtra("order_id"),
                getStringPref("active_order_id"),
                getStringPref("order_id")
        );
        cachedDriverType = normalizeDriverType(firstNonEmpty(
                getIntent().getStringExtra("driver_type"),
                getIntent().getStringExtra("active_driver_type"),
                getStringPref("active_driver_type"),
                "bike"
        ));

        String savedOrderType = activeOrderId.equals(getStringPref("active_order_id"))
                ? getStringPref("active_order_type") : "";
        requestedOrderType = firstNonEmpty(getIntent().getStringExtra("active_order_type"),
                getIntent().getStringExtra("order_type"), savedOrderType);
        shopOrder = "TransShop".equalsIgnoreCase(requestedOrderType);
        Bundle extras = getIntent().getExtras();
        searchPickupLat = firstValidCoordValue(safeDouble(String.valueOf(extras == null ? null : extras.get("pickup_lat"))),
                activeOrderId.equals(getStringPref("active_order_id")) ? getDoublePref("pickup_lat") : 0);
        searchPickupLng = firstValidCoordValue(safeDouble(String.valueOf(extras == null ? null : extras.get("pickup_lng"))),
                activeOrderId.equals(getStringPref("active_order_id")) ? getDoublePref("pickup_lng") : 0);

        buildLayout();
        if (droneView != null) droneView.setOrigin(searchPickupLat,searchPickupLng);
        JSONObject orderReference = new JSONObject();
        try { orderReference.put("order_id", activeOrderId); }
        catch (org.json.JSONException ignored) { }
        if (CustomerActivityOrderAction.applyConfirmedStatus(
                this, CustomerSessionGuard.capture(this).account, orderReference)) {
            openCustomerDashboard();
            return;
        }
        getUserLocationThenStart();
    }

    private PremiumOrderStatusView searchStatus;
    private CustomerPasangAntar entertainment;
    private Button entertainmentButton;
    private String entertainmentState = CustomerOrderState.PENDING;
    private String entertainmentLabel = "Mencari driver terdekat";

    private boolean isRideSearch() {
        String service = requestedOrderType.trim().toLowerCase(Locale.ROOT);
        return "transride".equals(service) || "transbike".equals(service) || "transcar".equals(service)
                || "ride".equals(service) || "car".equals(service);
    }

    private Button boostFareButton;
    private long boostBase;
    private int confirmedBoost;
    private boolean boostAvailable;
    private boolean boostSaving;
    private boolean queueShown;
    private boolean queued;

    protected void buildLayout() {
        FrameLayout page = new FrameLayout(this);
        pageRoot = page;
        page.setBackground(shopOrder ? roundGradient("#100C27", "#101E3C", 0)
                : roundGradient("#020817", "#071A36", 0));

        ScrollView scroll = new ScrollView(this);
        searchScroll = scroll;
        scroll.setFillViewport(true);
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(18), dp(16), dp(18), dp(20));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        TextView appTitle = text(shopOrder ? "TRANSIVA  /  TRANSSHOP" : "TRANSIVA • MATCHMAKING",
                13, shopOrder ? "#D6BDFF" : "#53B7FF", true);
        appTitle.setGravity(Gravity.CENTER);
        root.addView(appTitle, new LinearLayout.LayoutParams(-1, -2));

        titleText = text(shopOrder ? "Pesanan belanja dibuat" : "Temukan driver yang pas", 22, "#F0F7FF", true);
        titleText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.setMargins(0, dp(10), 0, dp(6));
        root.addView(titleText, titleLp);

        subtitleText = text(shopOrder ? "Mencari driver untuk belanjaan Anda"
                : "Mencocokkan Anda dengan driver terdekat", 14, "#D5E8FF", false);
        subtitleText.setGravity(Gravity.CENTER);
        root.addView(subtitleText, new LinearLayout.LayoutParams(-1, -2));

        boostFareButton = new Button(this);
        boostFareButton.setAllCaps(false);
        boostFareButton.setText("⚡ Tambah ongkir");
        boostFareButton.setTextColor(0xff0b284d);
        boostFareButton.setMinHeight(dp(48));
        boostFareButton.setBackground(roundStroke("#FCE4A6","#D4A756",dp(14),1));
        boostFareButton.setVisibility(View.GONE);
        boostFareButton.setOnClickListener(v -> {
            if (queued) {
                CustomerQueuedOrderActivity.show(this,activeOrderId,"orders");
            } else showBoostFare();
        });
        LinearLayout.LayoutParams boostParams = new LinearLayout.LayoutParams(-1,-2);
        boostParams.topMargin=dp(10);
        root.addView(boostFareButton,boostParams);

        searchStatus = new PremiumOrderStatusView(this, true);
        JSONObject initialStatus = null;
        if (shopOrder) {
            initialStatus = new JSONObject();
            try {
                initialStatus.put("order_id", activeOrderId);
                initialStatus.put("order_type", "TransShop");
                initialStatus.put("service_name", "TransShop");
                initialStatus.put("status", "pending");
            } catch (JSONException ignored) {}
        }
        searchStatus.bind(initialStatus, "Mencari driver terdekat", "Pesanan sedang diproses");
        LinearLayout.LayoutParams searchStatusLp = new LinearLayout.LayoutParams(-1, -2);
        searchStatusLp.topMargin = dp(16); root.addView(searchStatus, searchStatusLp);
        matchingView = new CustomerMatchmakingView(this, "car".equals(cachedDriverType), shopOrder);
        if (isRideSearch()) {
            try {
                droneView = new RideSearchDroneView(this,"car".equals(cachedDriverType));
            } catch (RuntimeException mapError) {
                // Keep the search and cancellation available if Maps cannot initialize.
            }
        }
        LinearLayout.LayoutParams matchingLp = new LinearLayout.LayoutParams(-1,
                droneView == null ? dp(192) : dp(220));
        matchingLp.setMargins(0, dp(12), 0, dp(14));
        if (droneView != null) root.addView(droneView,matchingLp);
        else if (!isRideSearch()) root.addView(matchingView,matchingLp);
        else matchingView.setVisibility(View.GONE);

        countdownLabel = text((shopOrder ? "MENCARI DI SEKITAR TOKO" : "MENCARI DI SEKITAR JEMPUT"), 10, "#8FCBFF", true);
        countdownLabel.setGravity(Gravity.CENTER);
        root.addView(countdownLabel, new LinearLayout.LayoutParams(-1, -2));

        countdownText = text("00:30", 24, "#E2F2FF", true);
        countdownText.setGravity(Gravity.CENTER);
        countdownText.setPadding(dp(18), dp(7), dp(18), dp(7));
        countdownText.setBackground(roundStroke("#102B49", "#285677", dp(14), 1));
        LinearLayout.LayoutParams countdownLp = new LinearLayout.LayoutParams(dp(124), -2);
        countdownLp.gravity = Gravity.CENTER_HORIZONTAL;
        countdownLp.setMargins(0, dp(6), 0, dp(10));
        root.addView(countdownText, countdownLp);

        TextView secureLine = text("🛡 Pesanan aman • Driver terverifikasi", 12, "#B8D7F7", false);
        secureLine.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams secureLp = new LinearLayout.LayoutParams(-1, -2);
        secureLp.setMargins(0, 0, 0, dp(16));
        root.addView(secureLine, secureLp);

        entertainmentButton = CustomerPasangAntar.launcher(this, this::openEntertainment);
        entertainmentButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams entertainmentParams = new LinearLayout.LayoutParams(-1, -2);
        entertainmentParams.bottomMargin = dp(9);
        root.addView(entertainmentButton, entertainmentParams);

        cancelBtn = new Button(this);
        cancelBtn.setAllCaps(false);
        cancelBtn.setText("Batalkan pesanan");
        cancelBtn.setTextSize(13);
        cancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cancelBtn.setTextColor(Color.parseColor("#F3B9BD"));
        cancelBtn.setBackground(roundStroke("#182B43", "#5C3E51", dp(14), 1));
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(-1, dp(46));
        cancelBtn.setOnClickListener(v -> confirmCancelOrder());
        if (droneView == null) root.addView(cancelBtn,cancelLp);
        else {
            appTitle.setVisibility(View.GONE);
            searchStatus.setVisibility(View.GONE);
            secureLine.setVisibility(View.GONE);
            root.removeView(titleText);
            root.removeView(subtitleText);
            root.removeView(countdownText);
            root.removeView(countdownLabel);
            root.removeView(boostFareButton);
            root.removeView(entertainmentButton);
            root.setPadding(0, 0, 0, 0);
            matchingLp.setMargins(0, 0, 0, 0);
            matchingLp.weight = 1;
            droneView.setLayoutParams(matchingLp);
            RideSearchChrome chrome = new RideSearchChrome(this, titleText, subtitleText,
                    countdownText, boostFareButton, cancelBtn, entertainmentButton);
            root.addView(chrome.header, 0);
            root.addView(chrome.dock);
        }

        driverCard = new LinearLayout(this);
        driverCard.setOrientation(LinearLayout.VERTICAL);
        driverCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        driverCard.setBackground(roundStroke("#FFFFFF", "#CFE1F7", dp(20), 1));
        driverCard.setElevation(dp(8));
        driverCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams driverCardLp = new LinearLayout.LayoutParams(-1, -2);
        driverCardLp.topMargin = dp(12);
        root.addView(driverCard, driverCardLp);

        acceptedBadgeText = text("Driver siap menjemput", 12, "#08783E", true);
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        driverCard.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        View readyDot = new View(this);
        readyDot.setBackground(round("#07965C", dp(4)));
        readyDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotParams.setMarginEnd(dp(6));
        heading.addView(readyDot, dotParams);
        heading.addView(acceptedBadgeText, new LinearLayout.LayoutParams(0, -2, 1));
        acceptedRating = text("", 11, "#8A5A00", true);
        heading.addView(acceptedRating, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.topMargin = dp(8);
        driverCard.addView(row, rowLp);

        FrameLayout avatarFrame = new FrameLayout(this);
        avatarFrame.setBackground(round("#0B65D8", dp(14)));
        avatarFrame.setClipToOutline(true);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        avatarLp.rightMargin = dp(10);
        row.addView(avatarFrame, avatarLp);

        driverAvatarText = text("D", 19, "#FFFFFF", true);
        driverAvatarText.setGravity(Gravity.CENTER);
        avatarFrame.addView(driverAvatarText, new FrameLayout.LayoutParams(-1, -1));

        driverPhotoView = new ImageView(this);
        driverPhotoView.setContentDescription("Foto profil driver");
        avatarFrame.addView(driverPhotoView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        row.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));

        driverNameText = text("Driver", 16, "#0B3A78", true);
        driverNameText.setMaxLines(2);
        driverNameText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(driverNameText);
        acceptedVehicleModel = text("", 13, "#334F72", true);
        identity.addView(acceptedVehicleModel);
        driverPlateText = text("", 11, "#244C77", true);
        driverPlateText.setBackground(round("#E5F0FE", dp(5)));
        driverPlateText.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams plateParams = new LinearLayout.LayoutParams(-2, -2);
        plateParams.topMargin = dp(2);
        identity.addView(driverPlateText, plateParams);

        acceptedVehiclePhoto = new ImageView(this);
        acceptedVehiclePhoto.setContentDescription("Foto kendaraan driver");
        acceptedVehiclePhoto.setBackground(round("#EAF3FF", dp(10)));
        acceptedVehiclePhoto.setClipToOutline(true);
        acceptedVehiclePhoto.setVisibility(View.GONE);
        LinearLayout.LayoutParams photoLp = new LinearLayout.LayoutParams(dp(57), dp(50));
        photoLp.leftMargin = dp(8);
        row.addView(acceptedVehiclePhoto, photoLp);

        acceptedChatButton = new Button(this);
        acceptedChatButton.setAllCaps(false);
        acceptedChatButton.setMinHeight(dp(48));
        acceptedChatButton.setText("Chat driver");
        acceptedChatButton.setTextColor(Color.WHITE);
        acceptedChatButton.setTextSize(14);
        acceptedChatButton.setTypeface(Typeface.DEFAULT_BOLD);
        acceptedChatButton.setBackground(round("#0B65D8", dp(12)));
        LinearLayout.LayoutParams chatLp = new LinearLayout.LayoutParams(-1, -2);
        chatLp.topMargin = dp(8);
        driverCard.addView(acceptedChatButton, chatLp);

        if (droneView == null) {
            miniMap = new CustomerThemedWebView(this);
            miniMap.setBackgroundColor(Color.TRANSPARENT);
            WebSettings settings = miniMap.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            settings.setDomStorageEnabled(true);
            miniMap.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view,String url) { if(view instanceof CustomerThemedWebView)((CustomerThemedWebView)view).refreshCustomerTheme(); }
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
                @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return true; }
            });
            settings.setLoadWithOverviewMode(true);
            settings.setUseWideViewPort(true);
            LinearLayout.LayoutParams mapLp = new LinearLayout.LayoutParams(-1, dp(144));
            mapLp.setMargins(0, dp(10), 0, 0);
            driverCard.addView(miniMap, mapLp);
            page.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int available = bottom - top;
                if (available <= 0 || miniMap == null) return;
                int target = Math.max(dp(96), Math.min(dp(240), available * 32 / 100));
                if (mapLp.height != target) {
                    mapLp.height = target;
                    miniMap.setLayoutParams(mapLp);
                }
            });
        }

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(dp(48), dp(48));
        pLp.gravity = Gravity.CENTER;
        page.addView(progressBar, pLp);

        setContentView(page);
        CustomerAppSettings.apply(this);
    }

    protected void getUserLocationThenStart() {
        if (activeOrderId.length() == 0) {
            showInfo("Order Tidak Ada", "Order aktif tidak ditemukan.");
            goHomeDelayed(800);
            return;
        }

        saveStringPref("active_order_id", activeOrderId);
        CustomerRedispatchService.start(this, activeOrderId);

        if (checkSelfPermissionSafe(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermissionSafe(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            startLoops();
            return;
        }

        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) {
                setSubtitle("Lokasi belum tersedia, pencarian tetap berjalan");
                startLoops();
                return;
            }

            boolean gps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean network = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);

            Location best = null;
            if (gps) {
                try { best = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER); } catch (Exception ignored) {}
            }
            if (best == null && network) {
                try { best = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER); } catch (Exception ignored) {}
            }
            if (best != null) updateUserLocation(best);

            String provider = gps ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            if (gps || network) {
                lm.requestSingleUpdate(provider, new LocationListener() {
                    @Override public void onLocationChanged(Location location) { updateUserLocation(location); }
                    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
                    @Override public void onProviderEnabled(String provider) {}
                    @Override public void onProviderDisabled(String provider) {}
                }, Looper.getMainLooper());
            } else {
                setSubtitle("GPS belum aktif, pencarian tetap berjalan");
            }
        } catch (Exception e) {
            setSubtitle("Lokasi belum terbaca, pencarian tetap berjalan");
        }

        startLoops();
    }

    protected void updateUserLocation(Location location) {
        if (location == null) return;
        userLat = location.getLatitude();
        userLng = location.getLongitude();
        hasUserLocation = true;
        if (droneView != null && !CustomerGeoMath.valid(searchPickupLat,searchPickupLng)) {
            droneView.setOrigin(userLat,userLng);
        }
        if (!driverFound && !isCanceling) setSubtitle("Mencari driver aktif di sekitar Anda");
    }

    protected void startLoops() {
        if (droneView != null) droneView.resumeScanning();
        startMatchCountdown();
        mainHandler.removeCallbacks(driverMatchRunnable);
        mainHandler.removeCallbacks(checkOrderRunnable);
        loadMatchingDrivers();
        checkOrderStatus();
        mainHandler.postDelayed(driverMatchRunnable, CustomerPerformanceManager.pollingCritical(this, 8000));
        mainHandler.postDelayed(checkOrderRunnable, CustomerPerformanceManager.pollingCritical(this, 3000));
    }

    protected void startMatchCountdown() {
        stopMatchCountdown();
        countdownRemainingMs = 90000L;
        if (countdownText!=null) {
            if (droneView!=null) countdownText.setTextSize(14);
            countdownText.setText(droneView==null?"00:30":"01:30");
        }
        if (countdownLabel != null) countdownLabel.setText((shopOrder ? "MENCARI DI SEKITAR TOKO" : "MENCARI DI SEKITAR JEMPUT"));
        setSearchPhase(1);
        matchCountdown = new CountDownTimer(90000L, 1000L) {
            @Override public void onTick(long millisUntilFinished) {
                countdownRemainingMs = millisUntilFinished;
                long elapsed = 90000L - millisUntilFinished;
                int phase = elapsed < 30000L ? 1 : (elapsed < 60000L ? 2 : 3);
                setSearchPhase(phase);
                long nextBoundary = phase == 1 ? 30000L : (phase == 2 ? 60000L : 90000L);
                long until = droneView==null ? nextBoundary-elapsed : millisUntilFinished;
                int seconds = Math.max(0,(int)Math.ceil(until/1000.0));
                if (countdownText!=null) {
                    countdownText.setText(String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60));
                    if (droneView == null && seconds<=5 && allowCameraMotion()) {
                        countdownText.animate().scaleX(1.06f).scaleY(1.06f).setDuration(160).withEndAction(() ->
                                countdownText.animate().scaleX(1f).scaleY(1f).setDuration(160).start()).start();
                    }
                }
            }

            @Override public void onFinish() {
                if (destroyed || isCanceling || driverFound) return;
                setSearchPhase(3);
                if (countdownText!=null) {
                    if (droneView!=null) countdownText.setTextSize(12);
                    countdownText.setText(droneView==null?"LIVE":"Masih mencari");
                }
            }
        }.start();
    }

    protected void setSearchPhase(int phase) {
        int safe = Math.max(1, Math.min(3, phase));
        if (searchPhase == safe && matchingView != null) {
            matchingView.setSearchPhase(safe);
            return;
        }
        searchPhase = safe;
        if (matchingView != null) matchingView.setSearchPhase(safe);
        if (countdownLabel != null) {
            countdownLabel.setText(safe == 1 ? (shopOrder ? "MENCARI DI SEKITAR TOKO" : "MENCARI DI SEKITAR JEMPUT") : (safe == 2 ? "MEMPERLUAS PENCARIAN" : "MENCARI DRIVER ONLINE"));
        }
        if (safe == 1) setSubtitle(shopOrder ? "Memprioritaskan driver di sekitar toko"
                : "Mencari di sekitar titik jemput");
        else if (safe == 2) setSubtitle("Mencari kecocokan di area yang lebih luas");
        else setSubtitle("Pencarian diperluas ke seluruh driver online");
        loadMatchingDrivers();
    }

    protected void stopMatchCountdown() {
        if (matchCountdown != null) {
            matchCountdown.cancel();
            matchCountdown = null;
        }
    }

    private String driverReadyMessage(JSONObject order, JSONObject response) {
        String type = firstNonEmpty(order.optString("order_type"), response.optString("order_type"),
                order.optString("service_type"), response.optString("service_type"),
                requestedOrderType).toLowerCase(Locale.ROOT);
        switch (type) {
            case "transshop": case "shop": case "transmart": case "mart":
                return "Driver siap membelanjakan pesanan Anda.";
            case "transfood": case "food":
                return "Driver siap mengambil pesanan Anda di restoran.";
            case "transsend": case "send": case "pickup":
                return "Driver siap mengambil paket Anda.";
            case "transride": case "transbike": case "transcar":
            case "ride": case "bike": case "car": case "motor": case "mobil":
                return "Driver siap menjemput Anda.";
            default:
                return "Driver sudah menerima pesanan Anda.";
        }
    }

    protected void playDriverAcceptedEffect(String message) {
        if (pageRoot == null || destroyed) return;

        FrameLayout overlay = new FrameLayout(this);
        overlay.setClickable(true);
        overlay.setBackgroundColor(Color.argb(238, 1, 8, 24));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(26), dp(30), dp(26), dp(30));
        box.setBackground(roundStroke("#071B3C", "#F4C85A", dp(28), 2));

        TextView icon = text("✓", 48, "#FFFFFF", true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(roundGradient("#10B981", "#0B7CFF", dp(48)));
        box.addView(icon, new LinearLayout.LayoutParams(dp(96), dp(96)));

        TextView found = text("Driver Siap", 28, "#FFF1A6", true);
        found.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams foundLp = new LinearLayout.LayoutParams(-1, -2);
        foundLp.setMargins(0, dp(18), 0, dp(6));
        box.addView(found, foundLp);

        TextView desc = text(message, 15, "#D7E9FF", false);
        desc.setGravity(Gravity.CENTER);
        box.addView(desc, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(-1, -2);
        boxLp.gravity = Gravity.CENTER;
        boxLp.setMargins(dp(28), 0, dp(28), 0);
        overlay.addView(box, boxLp);
        pageRoot.addView(overlay, new FrameLayout.LayoutParams(-1, -1));

        overlay.setAlpha(0f);
        box.setScaleX(.55f); box.setScaleY(.55f);
        icon.setScaleX(.2f); icon.setScaleY(.2f);

        AnimatorSet enter = new AnimatorSet();
        ObjectAnimator fade = ObjectAnimator.ofFloat(overlay, View.ALPHA, 0f, 1f);
        ObjectAnimator sx = ObjectAnimator.ofFloat(box, View.SCALE_X, .55f, 1f);
        ObjectAnimator sy = ObjectAnimator.ofFloat(box, View.SCALE_Y, .55f, 1f);
        enter.playTogether(fade, sx, sy);
        enter.setDuration(480L);
        enter.setInterpolator(new OvershootInterpolator(1.15f));
        enter.start();

        icon.animate().scaleX(1f).scaleY(1f).setStartDelay(180L).setDuration(420L)
                .setInterpolator(new OvershootInterpolator(1.6f)).start();

        ValueAnimator glow = ValueAnimator.ofFloat(1f, 1.12f, 1f);
        glow.setDuration(720L);
        glow.setRepeatCount(1);
        glow.setInterpolator(new AccelerateDecelerateInterpolator());
        glow.addUpdateListener(a -> {
            float v = (float) a.getAnimatedValue();
            icon.setScaleX(v); icon.setScaleY(v);
        });
        glow.start();

        mainHandler.postDelayed(() -> overlay.animate().alpha(0f).setDuration(380L).withEndAction(() -> {
            try { pageRoot.removeView(overlay); } catch (Exception ignored) {}
        }).start(), 1500L);
    }



    protected void loadMatchingDrivers() {
        if (!matchRequestInFlight.compareAndSet(false, true)) return;
        featureRuntime.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("type", normalizeDriverType(cachedDriverType));
                payload.put("order_id", activeOrderId);
                payload.put("search_phase", searchPhase);
                boolean hasPickup = isRideSearch() && CustomerGeoMath.valid(searchPickupLat,searchPickupLng);
                double originLat = hasPickup ? searchPickupLat : userLat;
                double originLng = hasPickup ? searchPickupLng : userLng;
                if (hasPickup || hasUserLocation) {
                    payload.put("latitude", originLat);
                    payload.put("longitude", originLng);
                    payload.put("max_km", searchPhase == 1 ? 12 : (searchPhase == 2 ? 24 : 40));
                    payload.put("limit", searchPhase == 1 ? 16 : (searchPhase == 2 ? 24 : 32));
                }

                JSONObject res = postJson(BASE_URL + "server/get_idle_drivers.php", payload);
                if (!res.optBoolean("success", false)) {
                    featureRuntime.post(mainHandler, () -> setSubtitle(firstNonEmpty(res.optString("message"), "Gagal mengambil driver")));
                    return;
                }

                JSONArray arr = res.optJSONArray("drivers");
                List<MatchDriver> drivers = parseDrivers(arr);
                int serverPhase = Math.max(1, Math.min(3, res.optInt("search_phase", searchPhase)));
                String activeOffer = firstNonEmpty(res.optString("offered_driver", ""), offeredDriverUsername);
                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || driverFound || isCanceling) return;
                    searchPhase = serverPhase;
                    offeredDriverUsername = activeOffer;
                    matchingView.setSearchPhase(serverPhase);
                    matchingView.setOfferedDriver(activeOffer);
                    matchingView.setDriverCount(drivers.size());
                    if (!drivers.isEmpty() && CustomerGeoMath.valid(originLat,originLng)) {
                        double nearest = nearestDistance(drivers,originLat,originLng);
                        setSubtitle(nearest < 0.1 ? (shopOrder ? "Driver tersedia di dekat toko" : "Driver tersedia di dekat titik jemput")
                                : "Driver terdekat sekitar " + String.format(Locale.US, "%.1f", nearest) + " km");
                    } else if (drivers.size() > 0) {
                        setSubtitle("Ada " + drivers.size() + " driver aktif, menunggu GPS akurat");
                    } else {
                        setSubtitle("Belum ada driver aktif di sekitar Anda");
                    }
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> setSubtitle("Koneksi gagal mengambil driver"));
            } finally {
                matchRequestInFlight.set(false);
            }
        });
    }

    protected List<MatchDriver> parseDrivers(JSONArray arr) {
        List<MatchDriver> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.optJSONObject(i);
            if (d == null) continue;
            double lat = safeDouble(firstNonEmpty(d.optString("lat"), d.optString("latitude")));
            double lng = safeDouble(firstNonEmpty(d.optString("lng"), d.optString("longitude")));
            if (!CustomerGeoMath.valid(lat,lng)) continue;
            MatchDriver rd = new MatchDriver();
            rd.name = firstNonEmpty(d.optString("name"), d.optString("username"), "Driver");
            rd.username = firstNonEmpty(d.optString("username"), rd.name);
            rd.clusterName = d.optString("cluster_name", "");
            rd.lat = lat;
            rd.lng = lng;
            list.add(rd);
        }
        return list;
    }

    private double nearestDistance(List<MatchDriver> drivers,double originLat,double originLng) {
        double best = 999999;
        for (MatchDriver d : drivers) {
            best = Math.min(best, distanceKm(originLat, originLng, d.lat, d.lng));
        }
        return best == 999999 ? 0 : best;
    }

    private String boostMoney(long value) {
        return "Rp" + java.text.NumberFormat.getIntegerInstance(new Locale("id","ID")).format(value);
    }

    private void bindBoostAndQueue(JSONObject response) {
        boolean previous = queued;
        queued = CustomerOrderQueue.isQueued(response);
        boostAvailable = response.optBoolean("boost_available");
        boostBase = response.optLong("boost_base");
        confirmedBoost = response.optInt("boost_amount");
        if (queued) {
            if (!previous) {
                stopMatchCountdown();
                countdownText.setText("Antrean");
                String name = response.optString("queue_driver_name").trim();
                setSubtitle(name.isEmpty() ? "Driver menerima pesananmu" : "Diterima oleh " + name);
            }
            int waiting=CustomerOrderQueue.waitPosition(response);
            boostFareButton.setText(waiting>0 ? "Lihat antrean · "+waiting : "Lihat antrean");
            boostFareButton.setVisibility(View.VISIBLE);
            if (!queueShown && foreground && !isCanceling) {
                queueShown=true;
                CustomerQueuedOrderActivity.show(this,activeOrderId,"orders");
            }
        } else {
            if (previous && !driverFound && !response.optBoolean("is_taken")) {
                queueShown=false;
                startMatchCountdown();
                setSubtitle("Mencari driver kembali");
            }
            updateBoostButton();
        }
    }

    private void updateBoostButton() {
        boostFareButton.setVisibility(boostAvailable ? View.VISIBLE : View.GONE);
        boostFareButton.setEnabled(!boostSaving && confirmedBoost<10000);
        boostFareButton.setText(confirmedBoost>0 ? "⚡ Ongkir " + boostMoney(boostBase) + " → "
                + boostMoney(boostBase+confirmedBoost) : "⚡ Tambah ongkir");
    }

    private void showBoostFare() {
        if (!boostAvailable || boostSaving || confirmedBoost>=10000) return;
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(8),dp(20),dp(8));
        TextView amount=text("",24,"#0F172A",true);
        amount.setGravity(Gravity.CENTER);
        amount.setPadding(dp(8),dp(12),dp(8),dp(12));
        amount.setTextColor(0xff3b2407);
        amount.setBackground(roundStroke("#FCE4A6","#D4A756",dp(12),1));
        content.addView(amount);
        TextView total=text("",15,"#64748B",true);
        total.setGravity(Gravity.CENTER);
        content.addView(total);
        android.widget.SeekBar slider=new android.widget.SeekBar(this);
        int min=Math.max(1,confirmedBoost/1000+1);
        slider.setMax(10-min);
        slider.setContentDescription("Tambahan ongkir");
        content.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
        Runnable render=()->{
            int extra=(min+slider.getProgress())*1000;
            amount.setText("+"+boostMoney(extra));
            total.setText(boostMoney(boostBase)+" → "+boostMoney(boostBase+extra));
        };
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar,int progress,boolean user){ render.run(); }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) { }
        });
        render.run();
        new TransivaAlertDialogBuilder(this).setTitle("Tambah ongkir")
                .setView(content).setNegativeButton("Batal",null)
                .setPositiveButton("Konfirmasi",(dialog,which)->saveBoost((min+slider.getProgress())*1000)).show();
    }

    private void saveBoost(int amount) {
        if (!boostAvailable || boostSaving || queued) return;
        boostSaving=true;
        updateBoostButton();
        Runnable failure=()->{
            boostSaving=false;
            if (!queued) updateBoostButton();
            showInfo("Tambah ongkir","Ongkir belum terkonfirmasi. Coba lagi.");
        };
        featureRuntime.execute(()->{
            try {
                JSONObject reply=postJson(BASE_URL+"server/customer_fare_boost.php",
                        new JSONObject().put("order_id",activeOrderId).put("boost_amount",amount));
                featureRuntime.post(mainHandler,()->{
                    boostSaving=false;
                    if (reply.optBoolean("success")) {
                        boostBase=reply.optLong("base_price");
                        confirmedBoost=reply.optInt("boost_amount");
                    } else showInfo("Tambah ongkir",reply.optString("message","Ongkir belum ditambah."));
                    if (!queued) updateBoostButton();
                    checkOrderStatus();
                });
            } catch(Exception error) { featureRuntime.post(mainHandler,failure); }
        },()->featureRuntime.post(mainHandler,failure));
    }

    protected void checkOrderStatus() {
        if (!statusRequestInFlight.compareAndSet(false, true)) return;
        final CustomerSessionGuard pollingOwner=CustomerSessionGuard.capture(this);
        final CustomerTransportSession transport=CustomerTransportSession.capture(this);
        final String polledOrder=activeOrderId;
        featureRuntime.execute(() -> {
            SmartTrafficV103.Lease lease=null;
            try {
                if(!pollingOwner.matches(this)||!polledOrder.equals(activeOrderId))return;
                lease=SmartTrafficV103.claim("order-status",pollingOwner.account,polledOrder,1500L);
                if(lease==null)return;
                JSONObject payload = new JSONObject();
                payload.put("order_id", polledOrder);
                JSONObject res = TransivaHttpRepository.postJson(this,BASE_URL + "server/check_order_status.php",payload,TIMEOUT_MS,transport);
                if(!pollingOwner.matches(this)||!polledOrder.equals(activeOrderId))return;
                if(res.optBoolean("success",false))lease.success();
                if (!res.optBoolean("success", false)) {
                    featureRuntime.post(mainHandler, () -> { if (entertainment != null) entertainment.reconnecting(); });
                    return;
                }

                featureRuntime.post(mainHandler, () -> {
                    if (!isFinishing() && !isDestroyed() && boostFareButton != null) bindBoostAndQueue(res);
                });
                if (CustomerOrderQueue.isQueued(res)) return;
                JSONObject order = res.optJSONObject("order");
                if (order == null) order = new JSONObject();

                String status = firstNonEmpty(
                        order.optString("status", ""),
                        res.optString("status", "")
                ).trim().toLowerCase(Locale.US);
                CustomerOrderBreadcrumbs.state(activeOrderId, status, "search_driver");

                String currentOffer = firstNonEmpty(
                        order.optString("offered_driver", ""),
                        res.optString("offered_driver", "")
                ).trim();
                int phaseFromServer = Math.max(1, Math.min(3, Math.max(
                        order.optInt("search_phase", 0), res.optInt("search_phase", 0))));
                if (phaseFromServer <= 0) phaseFromServer = searchPhase;
                final int finalPhaseFromServer = phaseFromServer;
                final String finalCurrentOffer = currentOffer;
                featureRuntime.post(mainHandler, () -> {
                    offeredDriverUsername = finalCurrentOffer;
                    setSearchPhase(finalPhaseFromServer);
                    if (matchingView != null) matchingView.setOfferedDriver(finalCurrentOffer);
                });

                final JSONObject statusOrder = new JSONObject(order.toString());
                statusOrder.put("status", status);
                if (statusOrder.optString("order_id").isEmpty()) statusOrder.put("order_id", activeOrderId);
                if (statusOrder.optString("order_type").isEmpty()) statusOrder.put("order_type", res.optString("order_type"));
                if (shopOrder) {
                    statusOrder.put("order_type", "TransShop");
                    statusOrder.put("service_name", "TransShop");
                }
                featureRuntime.post(mainHandler, () -> {
                    if (!isFinishing() && !isDestroyed() && searchStatus != null) {
                        searchStatus.bind(statusOrder, "", "Pesanan sedang diproses");
                        bindEntertainmentStatus(statusOrder);
                    }
                });
                String orderType = firstNonEmpty(order.optString("order_type", ""), res.optString("order_type", "")).trim().toLowerCase(Locale.US);
                cachedDriverType = normalizeDriverType(firstNonEmpty(
                        order.optString("driver_type", ""),
                        res.optString("driver_type", ""),
                        orderType, cachedDriverType));
                String merchantStatus = firstNonEmpty(order.optString("merchant_status", ""), res.optString("merchant_status", "")).trim().toLowerCase(Locale.US);
                int cookMinutes = Math.max(order.optInt("cook_minutes", 0), res.optInt("cook_minutes", 0));
                if ("food".equals(orderType) && !merchantStatus.isEmpty() && !isDriverAcceptedStatus(status)) {
                    String merchantLine;
                    if ("ready".equals(merchantStatus)) merchantLine = "Pesanan sudah siap diambil • menunggu driver";
                    else if ("preparing".equals(merchantStatus)) merchantLine = "Merchant sedang menyiapkan pesanan" + (cookMinutes > 0 ? (" • ±" + cookMinutes + " menit") : "");
                    else if ("merchant_accepted".equals(merchantStatus)) merchantLine = "Merchant menerima pesanan" + (cookMinutes > 0 ? (" • estimasi " + cookMinutes + " menit") : "");
                    else merchantLine = "";
                    if (!merchantLine.isEmpty()) {
                        String finalMerchantLine = merchantLine;
                        featureRuntime.post(mainHandler, () -> setSubtitle(finalMerchantLine));
                    }
                }

                if(FoodOrderDecision.isFood(res,activeOrderId)&&FoodOrderDecision.terminal(res)){
                    featureRuntime.post(mainHandler,()->{
                        if(isFinishing()||isDestroyed())return;destroyLoops();
                        Intent result=new Intent(this,CustomerFoodOrderStatusActivity.class).putExtra("order_id",activeOrderId);
                        result.putExtra("status",FoodOrderDecision.rejected(res)?"merchant_rejected":FoodOrderDecision.status(res));
                        result.putExtra("merchant_reject_reason",FoodOrderDecision.reason(res));
                        result.putExtra("restaurant_name",FoodOrderDecision.order(res).optString("restaurant_name",""));
                        startActivity(result);finish();
                    });return;
                }

                if (status.equals("canceled") || status.equals("cancelled")) {
                    CustomerRedispatchService.stop(this, activeOrderId);
                    clearOrderPrefs();
                    featureRuntime.post(mainHandler, () -> {
                        destroyLoops();
                        openCustomerDashboard();
                    });
                    return;
                }

                // FIX MATCHING:
                // Backend lama/fitur tertentu tidak selalu memakai literal "driver_accepted".
                // Pickup/TransSend bisa memakai "taken", sedangkan endpoint kompatibilitas
                // dapat mengembalikan "accepted"/"assigned". Flag is_taken/driver_found
                // berasal dari order.driver yang sudah benar-benar terisi, BUKAN offered_driver,
                // sehingga aman dipakai sebagai sinyal bahwa driver sudah memenangkan order.
                boolean serverTaken = res.optBoolean("is_taken", false);
                boolean serverDriverFound = res.optBoolean("driver_found", false);
                String assignedDriver = firstNonEmpty(
                        order.optString("driver", ""),
                        order.optString("driver_username", ""),
                        res.optString("driver_username", "")
                ).trim();

                boolean trulyAccepted = isDriverAcceptedStatus(status)
                        || serverTaken
                        || (serverDriverFound && !assignedDriver.isEmpty());

                if (trulyAccepted) {
                    featureRuntime.post(mainHandler, () -> showDriver(res));
                }
            } catch (Exception ignored) {
                featureRuntime.post(mainHandler, () -> { if (entertainment != null) entertainment.reconnecting(); });
            } finally {
                if(lease!=null)lease.close();
                statusRequestInFlight.set(false);
            }
        },()->statusRequestInFlight.set(false));
    }

    protected boolean isDriverAcceptedStatus(String rawStatus) {
        return CustomerOrderState.hasDriver(rawStatus);
    }

    protected void showDriver(JSONObject data) {
        CustomerRedispatchService.stop(this, activeOrderId);
        if (isCanceling || driverFound || destroyed) return;
        driverFound = true;
        closeEntertainment();
        if (entertainmentButton != null) entertainmentButton.setVisibility(View.GONE);
        stopMatchCountdown();
        destroyLoopsKeepScreen();
        matchingView.stopMatching();
        if (droneView == null) matchingView.setVisibility(View.GONE);
        countdownLabel.setVisibility(View.GONE);
        countdownText.setVisibility(View.GONE);
        JSONObject order = data.optJSONObject("order");
        if (order == null) order = new JSONObject();
        String readyMessage = driverReadyMessage(order, data);
        if (droneView == null) playDriverAcceptedEffect(readyMessage);

        titleText.setText("Driver Siap");
        setSubtitle(readyMessage);
        cancelBtn.setVisibility(View.GONE);
        if (droneView!=null) {
            if (driverCard.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup)driverCard.getParent()).removeView(driverCard);
            }
            ((android.view.ViewGroup) droneView.getParent()).removeView(droneView);
            searchScroll.setVisibility(View.GONE);
            pageRoot.addView(droneView, 0, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout.LayoutParams sheet=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
            sheet.setMargins(dp(10),0,dp(10),dp(12));
            pageRoot.addView(driverCard,sheet);
            driverCard.setElevation(dp(6));
            // Keep the driver marker and the Maps attribution above the floating card.
            driverCard.addOnLayoutChangeListener((view, left, top, right, bottom,
                                                   oldLeft, oldTop, oldRight, oldBottom) -> {
                if (bottom - top != oldBottom - oldTop) {
                    droneView.setAcceptedCardInset(bottom - top + sheet.bottomMargin);
                }
            });
        }
        driverCard.setVisibility(View.VISIBLE);
        if (allowCameraMotion()) {
            driverCard.setAlpha(0f);
            driverCard.setTranslationY(dp(droneView==null?14:108));
            driverCard.animate().alpha(1f).translationY(0f)
                    .setStartDelay(droneView == null ? 0 : 240L).setDuration(420L)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }

        JSONObject driver = data.optJSONObject("driver");
        if (driver == null) driver = new JSONObject();

        String driverName = firstNonEmpty(
                driver.optString("name", ""),
                driver.optString("username", ""),
                order.optString("driver_username", ""),
                data.optString("driver_username", ""),
                "Driver"
        );

        String driverPlate = firstNonEmpty(
                driver.optString("plate", ""),
                driver.optString("vehicle_plate", ""),
                driver.optString("plat", ""),
                order.optString("driver_plate", ""),
                data.optString("driver_plate", ""),
                "-"
        );
        double rating = driver.optDouble("rating", data.optDouble("driver_rating", 0));
        acceptedRating.setText(rating > 0 ? "★ " + String.format(Locale.US, "%.1f", rating) : "");
        driverNameText.setText(driverName);
        driverPlateText.setText("-".equals(driverPlate) ? "Plat belum tersedia" : driverPlate);
        driverAvatarText.setText(CallPeerIdentity.initials(driverName));
        String portrait = CustomerDriverIdentity.portrait(driver, order, data);
        RemoteImageLoader.loadCenterCrop(driverPhotoView, portrait, 0);

        String driverType = normalizeDriverType(firstNonEmpty(
                driver.optString("driver_type", ""), driver.optString("vehicle_type", ""),
                order.optString("driver_type", ""), order.optString("price_mode", ""),
                data.optString("driver_type", ""), data.optString("order_type", ""),
                getStringPref("active_driver_type"), "bike"));
        acceptedVehicleModel.setText(CustomerDriverIdentity.vehicleLabel(driver, order, data, "car".equals(driverType)));
        String vehiclePhoto = CustomerDriverIdentity.vehiclePhoto(driver, order, data);
        acceptedVehiclePhoto.setVisibility(vehiclePhoto.isEmpty() ? View.GONE : View.VISIBLE);
        RemoteImageLoader.loadCenterCrop(acceptedVehiclePhoto, vehiclePhoto, 0);

        String service = CallPeerIdentity.first(order.optString("order_type"), requestedOrderType);
        String status = CallPeerIdentity.first(order.optString("status"), data.optString("status"), "driver_accepted");
        acceptedChatButton.setOnClickListener(view -> {
            pauseTripHandoff();
            startActivity(new Intent(this, CustomerChatRoomActivity.class)
                    .putExtra("assigned_order_chat", true)
                    .putExtra("order_id", activeOrderId)
                    .putExtra("order_source", "orders")
                    .putExtra("order_type", service)
                    .putExtra("order_status", status)
                    .putExtra("participant_name", driverName)
                    .putExtra("participant_photo", portrait));
        });
        CustomerAppSettings.applyToView(this, driverCard);

        double driverLat = getJsonDouble(driver, "driver_lat", "lat", "latitude");
        double driverLng = getJsonDouble(driver, "driver_lng", "lng", "longitude");
        if (!CustomerGeoMath.valid(driverLat,driverLng)) {
            driverLat = getJsonDouble(data,"driver_lat");
            driverLng = getJsonDouble(data,"driver_lng");
        }

        double pickupLat = firstValidCoordValue(
                getJsonDouble(order, "pickup_lat", "pickupLatitude", "pickup_latitude"),
                getJsonDouble(data, "pickup_lat", "pickupLatitude", "pickup_latitude"),
                getDoublePref("pickup_lat")
        );
        double pickupLng = firstValidCoordValue(
                getJsonDouble(order, "pickup_lng", "pickupLongitude", "pickup_longitude"),
                getJsonDouble(data, "pickup_lng", "pickupLongitude", "pickup_longitude"),
                getDoublePref("pickup_lng")
        );
        double deliveryLat = firstValidCoordValue(
                getJsonDouble(order, "delivery_lat", "deliveryLatitude", "delivery_latitude"),
                getJsonDouble(data, "delivery_lat", "deliveryLatitude", "delivery_latitude"),
                getDoublePref("delivery_lat")
        );
        double deliveryLng = firstValidCoordValue(
                getJsonDouble(order, "delivery_lng", "deliveryLongitude", "delivery_longitude"),
                getJsonDouble(data, "delivery_lng", "deliveryLongitude", "delivery_longitude"),
                getDoublePref("delivery_lng")
        );

        saveTripPrefs(activeOrderId, driverType, pickupLat, pickupLng, deliveryLat, deliveryLng);
        if (droneView == null) {
            loadDriverMap(driverName, driverLat, driverLng, pickupLat, pickupLng);
        } else {
            droneView.showAccepted(driverLat,driverLng);
        }
        pendingTripHandoff = () -> openNativeTrip(driverType, pickupLat, pickupLng, deliveryLat, deliveryLng);
        handoffRemainingMs = ACCEPTED_CARD_MS;
        scheduleTripHandoff();
    }

    private boolean allowCameraMotion() {
        if (android.os.Build.VERSION.SDK_INT >= 26) return ValueAnimator.areAnimatorsEnabled();
        return Settings.Global.getFloat(getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f) > 0f;
    }

    protected void openNativeTrip(String driverType, double pickupLat, double pickupLng, double deliveryLat, double deliveryLng) {
        if (isCanceling || destroyed) return;
        try {
            Intent i = new Intent(SearchDriverActivityScreenCore.this, CustomerTripActivity.class);
            i.putExtra("order_id", activeOrderId);
            i.putExtra("active_order_id", activeOrderId);
            i.putExtra("active_driver_type", driverType);
            if (pickupLat != 0 && pickupLng != 0) {
                i.putExtra("pickup_lat", pickupLat);
                i.putExtra("pickup_lng", pickupLng);
            }
            if (deliveryLat != 0 && deliveryLng != 0) {
                i.putExtra("delivery_lat", deliveryLat);
                i.putExtra("delivery_lng", deliveryLng);
            }
            destroyLoops();
            if (matchingView != null) {
                matchingView.stopMatching();
                matchingView.setVisibility(View.GONE);
            }

            startActivity(i);
            overridePendingTransition(0, 0);
            finish();
        } catch (Exception e) {
            showInfo("Trip Native", "CustomerTripActivity belum ditemukan. Pastikan file Java dan AndroidManifest sudah ditambahkan.");
        }
    }


    private void scheduleTripHandoff() {
        if (!foreground || pendingTripHandoff == null || handoffScheduled) return;
        handoffStartedAt = android.os.SystemClock.elapsedRealtime();
        handoffScheduled = true;
        mainHandler.postDelayed(tripHandoff, handoffRemainingMs);
    }

    private void pauseTripHandoff() {
        if (!handoffScheduled) return;
        handoffRemainingMs = Math.max(0, handoffRemainingMs
                - (android.os.SystemClock.elapsedRealtime() - handoffStartedAt));
        handoffScheduled = false;
        mainHandler.removeCallbacks(tripHandoff);
    }

    protected void loadDriverMap(String driverName, double driverLat, double driverLng, double pickupLat, double pickupLng) {
        if (driverLat == 0 || driverLng == 0 || pickupLat == 0 || pickupLng == 0) {
            miniMap.loadData("<html><body style='font-family:sans-serif;text-align:center;padding:30px;color:#64748B'>Koordinat driver belum lengkap</body></html>", "text/html", "UTF-8");
            return;
        }

        String tileUrl = CustomerAppSettings.isDarkMode(this)
                ? "https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png"
                : "https://{s}.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}{r}.png";

        String html = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                "<link rel='stylesheet' href='https://unpkg.com/leaflet@1.9.4/dist/leaflet.css'/>" +
                "<script src='https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'></script>" +
                "<style>html,body,#map{height:100%;margin:0} .leaflet-control-attribution{display:none}</style></head>" +
                "<body><div id='map'></div><script>" +
                "var map=L.map('map',{zoomControl:false,attributionControl:false});" +
                "window.transivaThemeTiles=L.tileLayer('" + tileUrl + "').addTo(map);" +
                "var d=[" + driverLat + "," + driverLng + "], p=[" + pickupLat + "," + pickupLng + "];" +
                "L.marker(d).addTo(map).bindPopup('" + jsSafe(driverName) + "').openPopup();" +
                "L.marker(p).addTo(map).bindPopup('Lokasi Jemput');" +
                "var line=L.polyline([d,p],{color:'#0B7CFF',weight:5,opacity:.9}).addTo(map);" +
                "map.fitBounds(line.getBounds(),{padding:[30,30]});" +
                "</script></body></html>";

        miniMap.loadDataWithBaseURL("https://transiva.my.id/", html, "text/html", "UTF-8", null);
    }

    protected void saveTripPrefs(String orderId, String driverType, double pickupLat, double pickupLng, double deliveryLat, double deliveryLng) {
        try {
            SharedPreferences.Editor e = getSharedPreferences("transiva", MODE_PRIVATE).edit();
            e.putString("active_order_id", firstNonEmpty(orderId, activeOrderId));
            e.putString("active_driver_type", normalizeDriverType(driverType));
            if (pickupLat != 0 && pickupLng != 0) {
                e.putLong("pickup_lat", Double.doubleToLongBits(pickupLat));
                e.putLong("pickup_lng", Double.doubleToLongBits(pickupLng));
                e.putString("pickup_lat_text", String.valueOf(pickupLat));
                e.putString("pickup_lng_text", String.valueOf(pickupLng));
            }
            if (deliveryLat != 0 && deliveryLng != 0) {
                e.putLong("delivery_lat", Double.doubleToLongBits(deliveryLat));
                e.putLong("delivery_lng", Double.doubleToLongBits(deliveryLng));
                e.putString("delivery_lat_text", String.valueOf(deliveryLat));
                e.putString("delivery_lng_text", String.valueOf(deliveryLng));
            }
            e.apply();
        } catch (Exception ignored) {}
    }

    protected String normalizeDriverType(String raw) {
        String type = firstNonEmpty(raw, "bike").toLowerCase(Locale.US).trim();
        if (type.equals("transcar") || type.equals("car") || type.equals("mobil")) return "car";
        return "motor";
    }

    protected double getJsonDouble(JSONObject obj, String... keys) {
        if (obj == null || keys == null) return 0;
        for (String key : keys) {
            if (key == null || key.length() == 0) continue;
            double value = safeDouble(obj.optString(key, ""));
            if (value != 0) return value;
        }
        return 0;
    }

    protected double getDoublePref(String key) {
        try {
            SharedPreferences sp = getSharedPreferences("transiva", MODE_PRIVATE);
            if (sp.contains(key)) {
                try { return Double.longBitsToDouble(sp.getLong(key, Double.doubleToLongBits(0))); } catch (Exception ignored) {}
                try { return safeDouble(sp.getString(key, "0")); } catch (Exception ignored) {}
            }
            return safeDouble(sp.getString(key + "_text", "0"));
        } catch (Exception ignored) {}
        return 0;
    }

    protected double firstValidCoordValue(double... values) {
        if (values == null) return 0;
        for (double v : values) {
            if (v != 0 && Double.isFinite(v)) return v;
        }
        return 0;
    }

    protected void confirmCancelOrder() {
        new TransivaAlertDialogBuilder(this)
                .setTitle("Batalkan Order")
                .setMessage("Yakin ingin membatalkan pencarian driver?")
                .setNegativeButton("Tidak", null)
                .setPositiveButton("Ya", (d, w) -> cancelOrder())
                .show();
    }



    private void restoreAfterCancelFailure(CustomerSessionGuard owner, String message) {
        if (!owner.matches(this) || isFinishing() || isDestroyed()) return;
        progressBar.setVisibility(View.GONE);
        isCanceling = false;
        cancelBtn.setEnabled(true);
        cancelBtn.setText("Batalkan pesanan");
        titleText.setText(droneView==null?"Mencari Driver...":"Mencari driver");
        showInfo("Pembatalan", message);
        startLoops();
    }

    private void cancelOrder() {
        if (isCanceling) return;
        isCanceling = true;
        destroyLoopsKeepScreen();
        cancelBtn.setEnabled(false);
        cancelBtn.setText("Membatalkan...");
        titleText.setText("Membatalkan Order...");
        setSubtitle("Mohon tunggu sebentar");
        progressBar.setVisibility(View.VISIBLE);
        final CustomerSessionGuard owner = CustomerSessionGuard.capture(this);
        final String orderId = activeOrderId;

        featureRuntime.execute(() -> {
            try {
                if (!owner.matches(this)) return;
                String token = new SessionManager(this).getToken();
                if (token == null || token.trim().isEmpty()) {
                    throw new IllegalStateException(
                            "Sesi login tidak ditemukan. Silakan login kembali."
                    );
                }

                JSONObject payload = new JSONObject();
                payload.put("order_id", orderId);
                payload.put("food_cancel_request_supported", true);
                JSONObject res = postJson(
                        BASE_URL + "server/cancel_order.php",
                        payload,
                        token.trim()
                );
                boolean ok = res.optBoolean("success", false);
                boolean canceled = ok && !res.optBoolean("cancel_requested", false);
                String msg = firstNonEmpty(res.optString("message"), ok ? "Order dibatalkan" : "Order gagal dibatalkan");
                JSONObject result = res.optJSONObject("order");
                if (canceled) {
                    JSONObject canceledOrder = result != null ? result : new JSONObject().put("order_id", orderId);
                    mainHandler.post(() -> CustomerActivityOrderAction.recordConfirmedCancellation(this, owner.account, canceledOrder));
                }
                featureRuntime.post(mainHandler, () -> {
                    if (!owner.matches(this) || isFinishing() || isDestroyed()) return;
                    progressBar.setVisibility(View.GONE);
                    if (canceled) {
                        openCustomerDashboard();
                    } else {
                        restoreAfterCancelFailure(owner, msg);
                    }
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> restoreAfterCancelFailure(owner, "Koneksi gagal saat membatalkan order"));
            }
        }, () -> featureRuntime.post(mainHandler, () -> restoreAfterCancelFailure(owner, "Sistem sedang sibuk. Coba lagi.")));
    }

    private JSONObject postJson(
            String urlText,
            JSONObject payload
    ) throws Exception {
        return postJson(urlText, payload, "");
    }

    private JSONObject postJson(
            String urlText,
            JSONObject payload,
            String bearerToken
    ) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = CustomerApiClient.open(this, urlText);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setDoInput(true);
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");

            // Semua endpoint customer Transiva memakai p0_require_customer().
            // SearchDriverActivity sebelumnya melewati CustomerApiClient sehingga
            // check_order_status.php dipanggil TANPA Bearer token. Server lalu
            // menolak request dan radar tidak pernah melihat driver_accepted.

            // Token eksplisit (mis. cancel order) tetap boleh meng-overwrite token sesi.
            if (bearerToken != null && !bearerToken.trim().isEmpty()) {
                conn.setRequestProperty(
                        "Authorization",
                        "Bearer " + bearerToken.trim()
                );
            }
            conn.setRequestProperty(
                    "X-Device-UUID",
                    DeviceIdentityManager.getInstallationUuid(this)
            );

            conn.setRequestProperty("X-App-Scope", "customer");

            OutputStream os = conn.getOutputStream();
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8));
            writer.write(payload == null ? "{}" : payload.toString());
            writer.flush();
            writer.close();
            os.close();

            int code = conn.getResponseCode();
            InputStream is = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
            String body = readStream(is).trim();
            CustomerApiClient.handleSessionResponse(this, code, body);
            if (body.length() == 0) return new JSONObject();
            JSONObject result=new JSONObject(body);
            SmartTrafficV103.observe(conn,code,result.optInt("retry_after",0),result.optString("code",""),urlText);
            return result;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String readStream(InputStream stream) throws Exception {
        if (stream == null) return "";
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line);
        reader.close();
        return sb.toString();
    }

    private void bindEntertainmentStatus(JSONObject order) {
        String status = CustomerOrderState.normalize(order.optString("status"));
        boolean waiting = !activeOrderId.isEmpty() && !driverFound && !destroyed && !isCanceling
                && (CustomerOrderState.PENDING.equals(status) || CustomerOrderState.MERCHANT_ACCEPTED.equals(status))
                && !"pending".equals(CustomerActivityOrderAction.foodCancellationState(order));
        if (entertainmentButton != null) entertainmentButton.setVisibility(waiting ? View.VISIBLE : View.GONE);
        if (!waiting) { closeEntertainment(); return; }
        String merchant = order.optString("merchant_status");
        if ("ready".equals(merchant) || "preparing".equals(merchant) || "merchant_accepted".equals(merchant)) {
            entertainmentState = CustomerOrderState.MERCHANT_ACCEPTED;
            entertainmentLabel = "ready".equals(merchant) ? "Pesanan siap dijemput" : "Pesanan sedang disiapkan";
        } else {
            entertainmentState = status;
            entertainmentLabel = CustomerPasangAntar.label(status, order.optString("order_type"));
        }
        if (entertainment != null) entertainment.bind(entertainmentState, entertainmentLabel);
    }

    private void openEntertainment() {
        if (isFinishing() || isDestroyed() || driverFound || isCanceling || destroyed
                || entertainmentButton == null || entertainmentButton.getVisibility() != View.VISIBLE
                || (entertainment != null && entertainment.isShowing())) return;
        entertainment = new CustomerPasangAntar(this, entertainmentState, entertainmentLabel);
    }

    private void closeEntertainment() {
        if (entertainment != null) entertainment.close();
        entertainment = null;
    }

    private void destroyLoops() {
        mainHandler.removeCallbacks(tripHandoff);
        pendingTripHandoff = null;
        if (droneView != null) droneView.stopScanning();
        closeEntertainment();
        stopMatchCountdown();
        destroyed = true;
        mainHandler.removeCallbacks(driverMatchRunnable);
        mainHandler.removeCallbacks(checkOrderRunnable);
    }

    private void destroyLoopsKeepScreen() {
        if (droneView != null) droneView.stopScanning();
        stopMatchCountdown();
        mainHandler.removeCallbacks(driverMatchRunnable);
        mainHandler.removeCallbacks(checkOrderRunnable);
    }


    @Override protected void onStart() {
        super.onStart();
        if (droneView != null) droneView.startMap();
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (droneView != null) droneView.resumeMap();
        scheduleTripHandoff();
        featureRuntime.onResume();
        if (entertainment != null) entertainment.setForeground(true);
        if (matchingView != null) matchingView.setAnimatingEnabled(!driverFound && !isCanceling);
    }

    @Override
    protected void onPause() {
        foreground = false;
        pauseTripHandoff();
        if (droneView != null) droneView.pauseMap();
        if (entertainment != null) entertainment.setForeground(false);
        if (matchingView != null) matchingView.setAnimatingEnabled(false);
        featureRuntime.onPause();
        super.onPause();
    }

    @Override protected void onStop() {
        if (droneView != null) droneView.stopMap();
        super.onStop();
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        if (droneView != null) droneView.lowMemory();
    }

    @Override protected void onDestroy() {
        featureRuntime.destroy();
        destroyLoops();
        if (droneView != null) droneView.close();
        try { if (miniMap != null) miniMap.destroy(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION) {
            boolean ok = false;
            if (grantResults != null) {
                for (int g : grantResults) if (g == PackageManager.PERMISSION_GRANTED) ok = true;
            }
            if (ok) getUserLocationThenStart();
            else setSubtitle("Izin lokasi belum aktif, pencarian tetap berjalan");
        }
    }

    private int checkSelfPermissionSafe(String permission) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) return checkSelfPermission(permission);
            return PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return PackageManager.PERMISSION_DENIED;
        }
    }

    private void openCustomerDashboard() {
        Intent intent = new Intent(this, CustomerDashboardActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void goHomeDelayed(long delay) {
        mainHandler.postDelayed(this::openCustomerDashboard, delay);
    }

    private void clearOrderPrefs() {
        SharedPreferences prefs = getSharedPreferences("transiva", MODE_PRIVATE);
        if (!activeOrderId.equals(prefs.getString("active_order_id", ""))) return;
        SharedPreferences.Editor e = prefs.edit();
        e.remove("active_order_id");
        e.remove("active_order");
        e.remove("order_status");
        e.apply();
    }

    private void saveStringPref(String key, String value) {
        getSharedPreferences("transiva", MODE_PRIVATE).edit().putString(key, value == null ? "" : value).apply();
    }

    private String getStringPref(String key) {
        return getSharedPreferences("transiva", MODE_PRIVATE).getString(key, "");
    }

    private void setSubtitle(String s) {
        subtitleText.setText(s == null ? "" : s);
    }

    private void showInfo(String title, String message) {
        try {
            new TransivaAlertDialogBuilder(this)
                    .setTitle(title)
                    .setMessage(message)
                    .setPositiveButton("OK", null)
                    .show();
        } catch (Exception ignored) {}
    }

    private TextView text(String value, int sp, String color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(value);
        tv.setTextSize(sp);
        tv.setTextColor(Color.parseColor(color));
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private GradientDrawable round(String color, int radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(color));
        gd.setCornerRadius(radius);
        return gd;
    }

    private GradientDrawable roundStroke(String color, String stroke, int radius, int width) {
        GradientDrawable gd = round(color, radius);
        gd.setStroke(dp(width), Color.parseColor(stroke));
        return gd;
    }

    private GradientDrawable roundGradient(String start, String end, int radius) {
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Color.parseColor(start), Color.parseColor(end)});
        gd.setCornerRadius(radius);
        return gd;
    }

    private String firstNonEmpty(String... values) {
        return CustomerCommonFormatters.firstBasic(values);
    }

    private double safeDouble(String v) {
        try { return Double.parseDouble(v == null ? "" : v.trim()); } catch (Exception e) { return 0; }
    }

    private String jsSafe(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ");
    }

    private double distanceKm(double lat1, double lng1, double lat2, double lng2) {
        return CustomerGeoMath.distanceKm(lat1, lng1, lat2, lng2);
    }

    private int dp(int v) {
        return CustomerUiPrimitives.dp(this, v);
    }

    private static class MatchDriver {
        String name = "Driver";
        String username = "";
        String clusterName = "";
        double lat;
        double lng;
    }

}
