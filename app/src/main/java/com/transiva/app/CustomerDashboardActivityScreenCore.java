package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.Canvas;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.maps.model.LatLng;
import com.google.android.libraries.places.api.Places;
import com.google.android.libraries.places.api.model.AutocompletePrediction;
import com.google.android.libraries.places.api.model.AutocompleteSessionToken;
import com.google.android.libraries.places.api.model.Place;
import com.google.android.libraries.places.api.model.RectangularBounds;
import com.google.android.libraries.places.api.net.FetchPlaceRequest;
import com.google.android.libraries.places.api.net.FindAutocompletePredictionsRequest;
import com.google.android.libraries.places.api.net.PlacesClient;

import com.transiva.app.customer.data.CustomerDashboardRepositoryImpl;
import com.transiva.app.customer.data.DashboardStateCache;
import com.transiva.app.customer.domain.DashboardState;
import com.transiva.app.customer.domain.DashboardState.Section;
import com.transiva.app.customer.domain.Promo;
import com.transiva.app.customer.presentation.CustomerDashboardContract;
import com.transiva.app.customer.presentation.CustomerDashboardPresenter;

import org.json.JSONObject;
import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import java.text.NumberFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
class CustomerDashboardActivityScreenCore extends CustomerAdaptiveActivity
        implements CustomerDashboardContract.View {
    protected CustomerPullRefreshLayout pullRefresh;




    protected final CustomerLifecycleNetworkScope networkScope = new CustomerLifecycleNetworkScope();
    protected final CustomerFeatureRuntimeController featureRuntime =
            new CustomerFeatureRuntimeController(CustomerRealtimeCoordinator.Role.DASHBOARD);

    // Menyimpan pilihan customer ketika card transisi K Online di Dashboard ditutup.
    protected static final String PREF_KONLINE_TRANSITION = "k_online_transition";
    protected static final String KEY_KONLINE_DASH_DISMISSED = "dashboard_dismissed";

    protected static final int REQ_LOCATION = 1201;
    protected static final long PROMO_INTERVAL_MS = 4500L;
    protected static final int PROMO_CARD_WIDTH_DP = 275;
    protected static final int PROMO_CARD_GAP_DP = 9;
    protected static final String PREF_SMART_USAGE = "transiva_smart_usage";

    protected final Handler uiHandler =
            new Handler(Looper.getMainLooper());

    protected CustomerDashboardPresenter presenter;
    protected DashboardController dashboardController;

    protected LinearLayout content;
    protected TextView locationText;
    protected TextView clusterText;
    protected TextView balanceText;
    private TextView dashboardRetry;
    private boolean hasDashboardBalance;
    private boolean hasDashboardOrder;
    private boolean firstDashboardLoad = true;
    private boolean recoverStartupOrder;
    private boolean verifyStartupOrder;
    private boolean initialLocationPending = true;
    private final Runnable initialLocation = this::loadInitialLocation;
    private long startupRecoveryUntil;
    private CustomerSessionGuard dashboardSession;
    private TransivaNetworkMonitor.State lastDashboardNetworkState;
    private final java.util.EnumMap<Section, String> dashboardErrors = new java.util.EnumMap<>(Section.class);

    private final TransivaNetworkMonitor.Listener dashboardNetworkListener = state -> uiHandler.post(() -> {
        if (!this.orderStatusVisible || presenter == null) return;
        TransivaNetworkMonitor.State previous = lastDashboardNetworkState;
        lastDashboardNetworkState = state;
        if ((previous == TransivaNetworkMonitor.State.OFFLINE && state != TransivaNetworkMonitor.State.OFFLINE)
                || (previous == TransivaNetworkMonitor.State.CONNECTED && state == TransivaNetworkMonitor.State.VALIDATED)) {
            presenter.networkRestored();
            if (this.recommendationController != null) this.recommendationController.retryIfFailed();
        }
    });
    private PremiumOrderStatusView premiumOrder;
    private TextView dashboardCancel;
    private boolean dashboardCancelBusy;
    protected TextView orderText;
    protected TextView orderHint;
    private SmartWaitingTextView dashboardWaiting;
    private boolean orderStatusVisible;
    private final Runnable orderStatusRefresh=new Runnable(){public void run(){if(!orderStatusVisible)return;if(presenter!=null)presenter.pollOrder();refreshSimpelQueue();uiHandler.postDelayed(this,5000L);}};
    protected FrameLayout orderCard;
    protected JSONObject activeOrderJson;
    protected TextView loyaltyTierText;
    protected ImageView loyaltyTierBadge;
    protected TextView loyaltyPointsText;
    protected TextView loyaltyNextText;
    protected TextView offerTitleText;
    protected TextView offerDetailText;
    protected TextView referralCodeText;
    protected TextView referralStatText;
    protected TextView verificationText;
    private boolean accountStatusVisible;
    private final SharedPreferences.OnSharedPreferenceChangeListener accountStatusListener = (prefs, key) -> {
        if (accountStatusVisible && (key == null || "raw_user".equals(key) || "json".equals(key)
                || "owner".equals(key) || "logged_in".equals(key))) refreshVerificationBadge();
    };
    private final Runnable accountStatusRefresh = new Runnable() {
        @Override public void run() {
            if (!accountStatusVisible) return;
            final CustomerSessionGuard owner = CustomerSessionGuard.capture(CustomerDashboardActivityScreenCore.this);
            CustomerProfileCache.fetch(CustomerDashboardActivityScreenCore.this, true, profile -> {
                if (accountStatusVisible && owner.matches(CustomerDashboardActivityScreenCore.this)) refreshVerificationBadge();
            });
            uiHandler.postDelayed(this, 30000L);
        }
    };
    private void refreshVerificationBadge() {
        if (verificationText == null || isFinishing() || isDestroyed()) return;
        boolean verified = isVerifiedUser();
        verificationText.setText(verified ? "✓ Akun terverifikasi" : "• Verifikasi akun");
        verificationText.setBackground(Shape.roundStroke(verified ? "#1AFFFFFF" : "#26FFF4D6",
                verified ? "#70FFFFFF" : "#FFFFD166", dp(13), 1));
        verificationText.setContentDescription(verified ? "Akun terverifikasi" : "Verifikasi akun melalui menu Akun");
    }

    protected TextView greetingText;
    protected double currentBalance;
    protected boolean balanceVisible = true;
    protected String currentOrderText = "Belum ada pesanan aktif";
    protected String currentLocation = "Lokasi saya";

    protected LinearLayout promoSection;
    protected TextView promoHeader;
    protected HorizontalScrollView promoScroll;
    protected LinearLayout promoTrack;
    protected LinearLayout promoDots;

    protected ProgressBar loading;
    protected RecommendationSectionController recommendationController;
    protected DashboardSmartRecommendationController smartRecommendationController;
    protected LinearLayout locationPopularFallback;
    protected TextView fallbackWeatherText;
    protected TextView fallbackAlfamidiDistance;
    protected TextView fallbackSpbuDistance;
    protected TextView fallbackPasarDistance;
    protected double fallbackLat = Double.NaN;
    protected double fallbackLng = Double.NaN;

    protected int promoCount;
    protected int activePromoIndex;

    protected String username = "User";
    protected int userId;

    protected final Runnable promoAutoRunnable =
            new Runnable() {
                @Override
                public void run() {
                    if (
                            promoCount <= 1
                                    || promoScroll == null
                                    || promoScroll.getVisibility()
                                    != View.VISIBLE
                    ) {
                        return;
                    }

                    activePromoIndex =
                            (activePromoIndex + 1) % promoCount;

                    int target =
                            activePromoIndex
                                    * (
                                    dp(PROMO_CARD_WIDTH_DP)
                                            + dp(PROMO_CARD_GAP_DP)
                            );

                    promoScroll.smoothScrollTo(target, 0);
                    updatePromoDots(activePromoIndex);

                    uiHandler.postDelayed(
                            this,
                            CustomerPerformanceManager.promoInterval(CustomerDashboardActivityScreenCore.this, PROMO_INTERVAL_MS)
                    );
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dashboardController = new DashboardController(this);
        dashboardController.onCreate();

        readSession();
        dashboardSession = CustomerSessionGuard.capture(this);
        lastDashboardNetworkState = TransivaNetworkMonitor.state();
        verifyStartupOrder = savedInstanceState == null && getIntent().getBooleanExtra(
                ActiveOrderRecovery.CHECK_ON_DASHBOARD, false);
        recoverStartupOrder = verifyStartupOrder;
        startupRecoveryUntil = android.os.SystemClock.elapsedRealtime() + 5500L;

        presenter =
                new CustomerDashboardPresenter(
                        new CustomerDashboardRepositoryImpl(this),
                        this, userId
                );

        setContentView(buildScreen());
        CustomerResponsiveUi.apply(this);
        CustomerAppSettings.apply(this);

        for (Section section : Section.values()) {
            DashboardState cached = DashboardStateCache.get(this, section);
            if (cached != null) showSection(section, cached, false);
        }
        DashboardUpdateCoordinator.check(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consumeSimpelBooking();
    }

    @Override
    protected void onResume() {
        super.onResume();
        featureRuntime.onResume();
        accountStatusVisible = true;
        getSharedPreferences("transiva_native_session", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(accountStatusListener);
        getSharedPreferences("customer_profile_cache_v28", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(accountStatusListener);
        refreshVerificationBadge();
        uiHandler.removeCallbacks(accountStatusRefresh);
        uiHandler.post(accountStatusRefresh);
        orderStatusVisible=true;uiHandler.removeCallbacks(orderStatusRefresh);uiHandler.postDelayed(orderStatusRefresh,5000L);
        consumeSimpelBooking();
        refreshSimpelQueue();
        TransivaNetworkMonitor.addListener(dashboardNetworkListener);
        if (firstDashboardLoad && presenter != null) {
            firstDashboardLoad = false;
            if (hasDashboardBalance && hasDashboardOrder) presenter.refresh();
            else presenter.load();
        }
        if (initialLocationPending) {
            long delay = recoverStartupOrder && TransivaNetworkMonitor.isOnline()
                    ? Math.max(0L, startupRecoveryUntil - android.os.SystemClock.elapsedRealtime()) : 0L;
            uiHandler.postDelayed(initialLocation, delay);
        }
        DeliveryAddressGate.prefetch(this);
        RoyaltyRewardFeedback.check(this);

        // Terapkan ulang agar perubahan tema dari menu Pengaturan langsung
        // terlihat saat kembali ke Dashboard.
        CustomerAppSettings.apply(this);

        SessionValidationClient.validate(this);

        if (dashboardController != null) {
            dashboardController.onResume();
        }

        boolean canceled = wasDashboardOrderCanceled(activeOrderJson);
        if (canceled) {
            renderDashboardOrder(null, "");
            refreshSmartRecommendation();
        }
        if (presenter != null) {
            if (canceled) presenter.refreshAfterCancellation();
            else presenter.refresh();
        }

        startPromoAutoSlide();

        if (recommendationController != null) {
            recommendationController.refresh();
        }

        if (greetingText != null) {
            greetingText.setText(CustomerDashboardFormatters.timeGreeting());
        }
        refreshSmartRecommendation();
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        recoverStartupOrder = false;
    }

    @Override
    protected void onPause() {
        recoverStartupOrder = false;
        uiHandler.removeCallbacks(initialLocation);
        TransivaNetworkMonitor.removeListener(dashboardNetworkListener);
        if (presenter != null) presenter.stopRecovery();
        accountStatusVisible = false;
        uiHandler.removeCallbacks(accountStatusRefresh);
        getSharedPreferences("transiva_native_session", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(accountStatusListener);
        getSharedPreferences("customer_profile_cache_v28", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(accountStatusListener);
        orderStatusVisible=false;uiHandler.removeCallbacks(orderStatusRefresh);
        stopPromoAutoSlide();
        featureRuntime.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        orderStatusVisible=false;uiHandler.removeCallbacks(orderStatusRefresh);
        if (dashboardController != null) dashboardController.onDestroy();
        featureRuntime.destroy();
        if (recommendationController != null) recommendationController.destroy();
        networkScope.destroy();
        stopPromoAutoSlide();

        if (presenter != null) {
            presenter.destroy();
        }

        super.onDestroy();
    }

    protected void readSession() {
        try {
            SessionManager session =
                    new SessionManager(this);

            username = first(
                    session.getUsername(),
                    session.getName(),
                    "User"
            );

            try {
                userId = Integer.parseInt(
                        first(
                                session.getId(),
                                session.getUserId(),
                                "0"
                        )
                );
            } catch (Exception ignored) {
                userId = 0;
            }

        } catch (Exception ignored) {
            username = "User";
            userId = 0;
        }
    }

    protected View buildScreen() {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(
                Color.parseColor("#F1F7FE")
        );

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);

        page.addView(
                shell,
                new FrameLayout.LayoutParams(-1, -1)
        );

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);

        pullRefresh = new CustomerPullRefreshLayout(this, scroll, () -> { if(presenter!=null)presenter.load(); }, () -> presenter==null||presenter.isLoading());
        pullRefresh.setTimeoutAction(() -> {if(presenter!=null)presenter.cancelLoad();});
        shell.addView(
                pullRefresh,
                new LinearLayout.LayoutParams(-1, 0, 1)
        );

        content = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                    int width = Math.min(MeasureSpec.getSize(widthSpec), dp(640));
                    widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(
                dp(12),
                0,
                dp(12),
                dp(8)
        );

        scroll.addView(content, new ScrollView.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setClipChildren(false);
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(-1, -2);
        heroLp.setMargins(-dp(12), 0, -dp(12), dp(8));
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.addView(hero, heroLp);
        buildHeader(hero);
        buildSmartDestinationSection(hero);

        dashboardRetry = text("", 12, "#075BB8", true);
        dashboardRetry.setPadding(dp(12), dp(8), dp(12), dp(8));
        dashboardRetry.setMinHeight(dp(44));
        dashboardRetry.setGravity(Gravity.CENTER_VERTICAL);
        dashboardRetry.setBackground(Shape.roundStroke("#F1F6FC", "#CBE4FF", dp(12), 1));
        dashboardRetry.setVisibility(View.GONE);
        dashboardRetry.setFocusable(true);
        dashboardRetry.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        dashboardRetry.setOnClickListener(v -> pullRefresh.requestRefresh());
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(-1, -2);
        retryLp.bottomMargin = dp(9);
        content.addView(dashboardRetry, retryLp);

        // Dashboard 4.0: urutan dibuat seperti super-app modern dan lebih fokus pada aksi utama.
        // Header sudah memuat identitas, saldo dan royalti dalam satu card responsif.
        buildServiceSection();
        LinearLayout.LayoutParams courierCard = new LinearLayout.LayoutParams(-1, -2);
        courierCard.setMargins(0, dp(5), 0, dp(9));
        content.addView(TransSendCourierDirectoryActivity.homeCard(this), courierCard);
        buildOrderSection();
        // Fitur lanjutan dipindahkan ke "Lihat Semua" agar Dashboard tetap sederhana.

        if (!isKOnlineDashboardCardDismissed()) {
            buildKOnlineTransitionCard();
        }

        // Bagian terbawah khusus konten dinamis: promo lalu rekomendasi personal.
        buildPromoSection();
        buildRecommendationSection();
        buildLocationPopularFallback();
        updateLocationPopularFallback();

        shell.addView(
                buildBottomNavigation(),
                new LinearLayout.LayoutParams(-1, dp(getResources().getConfiguration().fontScale > 1.25f ? 68 : 56))
        );

        loading = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loading.setVisibility(View.GONE);

        // Zero Spinner: a thin, non-blocking activity line replaces the old
        // centered circular spinner. Existing dashboard content stays usable.
        loading.setIndeterminate(true);
        FrameLayout.LayoutParams loadingLp =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        dp(2)
                );
        loadingLp.gravity = Gravity.TOP;
        page.addView(loading, loadingLp);

        return page;
    }

    private void buildHeader(LinearLayout hero) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(15), dp(16), dp(43));
        header.setBackground(new CustomerHomeBackdrop(false, dp(20)));
        CustomerAppSettings.preserveArtwork(header);
        hero.addView(header, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setPadding(dp(7),0,dp(4),0);
        topRow.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));

        greetingText = text(CustomerDashboardFormatters.timeGreeting(), 12, "#EAF4FF", false);
        identity.addView(greetingText);

        TextView name = text(CustomerDashboardFormatters.displayName(username), 24, "#FFFFFF", true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-1, -2);
        nameLp.setMargins(0, 0, 0, dp(2));
        identity.addView(name, nameLp);

        boolean verified = isVerifiedUser();
        verificationText = text(
                verified ? "✓ Akun terverifikasi" : "• Verifikasi akun",
                10,
                "#FFFFFF",
                true
        );
        verificationText.setPadding(dp(9), dp(5), dp(9), dp(5));
        verificationText.setBackground(
                Shape.roundStroke(
                        verified ? "#1AFFFFFF" : "#26FFF4D6",
                        verified ? "#70FFFFFF" : "#FFFFD166",
                        dp(13),
                        1
                )
        );
        verificationText.setOnClickListener(view -> {
            if (!isVerifiedUser()) {
                Toast.makeText(this, "Lengkapi verifikasi melalui menu Akun", Toast.LENGTH_SHORT).show();
            }
        });
        identity.addView(verificationText, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        topRow.addView(actions, new LinearLayout.LayoutParams(-2, -2));

        actions.addView(headerIconAction(R.drawable.ic_home_bell, "Pemberitahuan", () ->
                startActivity(new Intent(this, CustomerNotificationActivity.class))));

        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(dp(40), dp(42));
        settingsLp.setMargins(dp(4), 0, 0, 0);
        View settings = headerIconAction(R.drawable.ic_home_settings, "Pengaturan", () ->
                startActivity(new Intent(this, CustomerSettingsActivity.class)));
        actions.addView(settings, settingsLp);

        LinearLayout.LayoutParams chatLp = new LinearLayout.LayoutParams(dp(40), dp(42));
        chatLp.setMargins(dp(4), 0, 0, 0);
        View chat = headerIconAction(R.drawable.ic_home_headset, "Customer Service", () ->
                startActivity(new Intent(this, CustomerSupportActivity.class)));
        actions.addView(chat, chatLp);

        // Saldo + Royalti menyatu dengan card username agar ringkas, responsif, dan mudah dipindai.
        LinearLayout financeRow = new LinearLayout(this);
        financeRow.setOrientation(LinearLayout.HORIZONTAL);
        financeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams financeRowLp = new LinearLayout.LayoutParams(-1, -2);
        financeRowLp.setMargins(0, dp(10), 0, 0);
        header.addView(financeRow, financeRowLp);
        financeRow.setBackground(Shape.roundStroke("#1DFFFFFF","#50FFFFFF",dp(15),1));

        View balanceMini = buildHeaderBalanceCard();
        LinearLayout.LayoutParams balanceMiniLp = new LinearLayout.LayoutParams(0, -2, 1.06f);
        balanceMiniLp.setMargins(0, 0, dp(5), 0);
        financeRow.addView(balanceMini, balanceMiniLp);
        View financeDivider=new View(this);
        financeDivider.setBackgroundColor(0x55FFFFFF);
        financeRow.addView(financeDivider,new LinearLayout.LayoutParams(dp(1),dp(36)));

        View loyaltyMini = buildHeaderLoyaltyCard();
        LinearLayout.LayoutParams loyaltyMiniLp = new LinearLayout.LayoutParams(0, -2, 0.94f);
        loyaltyMiniLp.setMargins(dp(5), 0, 0, 0);
        financeRow.addView(loyaltyMini, loyaltyMiniLp);

        // Lokasi tetap diproses untuk layanan dan kartu informasi di bawah beranda.
        // Header hanya memuat identitas, saldo, dan royalti.
    }

    protected View buildHeaderBalanceCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(15), dp(6), dp(8), dp(6));
        card.setMinimumHeight(dp(54));
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription("Saldo Transiva");

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));

        body.addView(text("Saldo", 11, "#BBDFFF", false));
        balanceText = text("Memuat saldo...", 18, "#FFFFFF", true);
        RupiahGoldText.setSurface(balanceText, 0xff17418b);
        balanceText.setMaxLines(2);
        balanceText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        body.addView(balanceText);

        EyeToggleView eye = new EyeToggleView(this);
        eye.setContentDescription("Tampilkan atau sembunyikan saldo");
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        eyeLp.setMargins(dp(5), 0, 0, 0);
        card.addView(eye, eyeLp);

        eye.setOnClickListener(v -> {
            balanceVisible = !balanceVisible;
            eye.setOpen(balanceVisible);
            renderBalance();
        });

        card.setOnClickListener(v -> openBalanceTransactions());
        return card;
    }



    protected void renderBalance() {
        if (balanceText == null) return;
        if (!hasDashboardBalance) {
            boolean failed = dashboardErrors.containsKey(Section.BALANCE);
            balanceText.setText(failed ? "Saldo belum dimuat" : "Memuat saldo...");
        } else if (balanceVisible) {
            balanceText.setText(rupiah(currentBalance));
        } else {
            balanceText.setText("Rp••••••");
        }
    }

    protected static final class EyeToggleView extends View {
        protected final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        protected boolean open = true;

        EyeToggleView(android.content.Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dpStatic(context, 2f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.WHITE);
        }

        void setOpen(boolean open) {
            this.open = open;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float rx = w * 0.30f;
            float ry = h * 0.19f;

            Path eye = new Path();
            eye.moveTo(cx - rx, cy);
            eye.quadTo(cx, cy - ry * 1.55f, cx + rx, cy);
            eye.quadTo(cx, cy + ry * 1.55f, cx - rx, cy);
            canvas.drawPath(eye, paint);

            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, Math.max(2f, w * 0.065f), paint);
            paint.setStyle(Paint.Style.STROKE);

            if (!open) {
                canvas.drawLine(cx - rx * 0.9f, cy - ry * 1.35f, cx + rx * 0.9f, cy + ry * 1.35f, paint);
            }
        }

        protected static float dpStatic(android.content.Context c, float v) {
            return v * c.getResources().getDisplayMetrics().density;
        }
    }

    protected View buildHeaderLoyaltyCard() {
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.HORIZONTAL);card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(9),dp(6),dp(9),dp(6));
        card.setMinimumHeight(dp(54));card.setClickable(true);card.setFocusable(true);
        loyaltyTierBadge=PoinTransivaUi.icon(this,40);card.addView(loyaltyTierBadge,new LinearLayout.LayoutParams(dp(40),dp(40)));
        loyaltyTierText=text("…",19,"#FFFFFF",true);loyaltyTierText.setSingleLine(true);loyaltyTierText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(android.os.Build.VERSION.SDK_INT>=26)loyaltyTierText.setAutoSizeTextTypeUniformWithConfiguration(12,19,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout points=new LinearLayout(this);
        points.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams amount=new LinearLayout.LayoutParams(0,-2,1);
        amount.leftMargin=dp(9);
        card.addView(points,amount);
        points.addView(loyaltyTierText);
        points.addView(text("Poin",10,"#D6EAFF",false));
        loyaltyPointsText=null;
        card.setContentDescription("Lihat Poin Transiva");card.setOnClickListener(v->startActivity(new Intent(this,CustomerLoyaltyActivity.class)));return card;
    }

    protected View headerAction(String symbol, String description, Runnable action) {
        TextView button = text(symbol, 19, "#FFFFFF", false);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(description);
        button.setBackground(Shape.roundStroke("#1AFFFFFF", "#55FFFFFF", dp(14), 1));
        button.setOnClickListener(view -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return button;
    }

    private View headerIconAction(int icon, String description, Runnable action) {
        ImageView button = new ImageView(this);
        button.setImageResource(icon);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(9), dp(9), dp(9), dp(9));
        button.setContentDescription(description);
        button.setBackground(Shape.roundStroke("#1AFFFFFF", "#55FFFFFF", dp(14), 1));
        button.setOnClickListener(view -> {
            view.animate().scaleX(0.90f).scaleY(0.90f).setDuration(80L)
                    .withEndAction(() -> {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(110L).start();
                        action.run();
                    }).start();
        });
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(42)));
        return button;
    }



    /**
     * Brand-transition card:
     * memberi nuansa bahwa layanan K Online sekarang berada di dalam
     * ekosistem Transiva tanpa mengubah alur order atau logic backend.
     */
    protected void buildKOnlineTransitionCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(
                dp(15),
                dp(14),
                dp(15),
                dp(13)
        );

        card.setBackground(
                Shape.gradient(
                        "#F3F8FF",
                        "#FFFFFF",
                        dp(20)
                )
        );

        card.setElevation(dp(2));

        LinearLayout.LayoutParams cardLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        cardLp.setMargins(
                0,
                0,
                0,
                dp(12)
        );

        content.addView(
                card,
                cardLp
        );

        LinearLayout topBar =
                new LinearLayout(this);

        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout row =
                new LinearLayout(this);

        row.setOrientation(
                LinearLayout.HORIZONTAL
        );

        row.setGravity(
                Gravity.CENTER_VERTICAL
        );

        topBar.addView(
                row,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        TextView close =
                text(
                        "×",
                        22,
                        "#6C8199",
                        false
                );

        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Tutup informasi K Online");
        close.setBackground(Shape.round("#EEF4FA", dp(18)));

        LinearLayout.LayoutParams closeLp =
                new LinearLayout.LayoutParams(
                        dp(34),
                        dp(34)
                );
        closeLp.setMargins(dp(8), 0, 0, 0);

        topBar.addView(close, closeLp);

        card.addView(
                topBar,
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                )
        );

        close.setOnClickListener(v -> {
            getSharedPreferences(PREF_KONLINE_TRANSITION, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_KONLINE_DASH_DISMISSED, true)
                    .apply();

            content.removeView(card);
        });

        // Logo resmi K Online. Simpan PNG sebagai res/drawable-nodpi/k_online_logo.png
        ImageView kLogo = new ImageView(this);
        int kLogoId = getResources().getIdentifier("k_online_logo", "drawable", getPackageName());
        if (kLogoId != 0) kLogo.setImageResource(kLogoId);
        kLogo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        kLogo.setContentDescription("Logo resmi K Online");
        row.addView(kLogo, new LinearLayout.LayoutParams(dp(50), dp(50)));

        TextView arrow =
                text(
                        "→",
                        18,
                        "#7A8DA6",
                        true
                );

        arrow.setGravity(
                Gravity.CENTER
        );

        LinearLayout.LayoutParams arrowLp =
                new LinearLayout.LayoutParams(
                        dp(38),
                        dp(50)
                );

        row.addView(
                arrow,
                arrowLp
        );

        LinearLayout brandBox =
                new LinearLayout(this);

        brandBox.setOrientation(
                LinearLayout.HORIZONTAL
        );

        brandBox.setGravity(
                Gravity.CENTER_VERTICAL
        );

        row.addView(
                brandBox,
                new LinearLayout.LayoutParams(
                        0,
                        dp(50),
                        1
                )
        );

        ImageView transivaLogo =
                new ImageView(this);

        transivaLogo.setImageResource(
                getResources().getIdentifier(
                        "transiva_logo",
                        "drawable",
                        getPackageName()
                )
        );

        transivaLogo.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        brandBox.addView(
                transivaLogo,
                new LinearLayout.LayoutParams(
                        dp(40),
                        dp(40)
                )
        );

        LinearLayout transivaTextBox =
                new LinearLayout(this);

        transivaTextBox.setOrientation(
                LinearLayout.VERTICAL
        );

        LinearLayout.LayoutParams brandTextLp =
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                );

        brandTextLp.setMargins(
                dp(8),
                0,
                0,
                0
        );

        brandBox.addView(
                transivaTextBox,
                brandTextLp
        );

        transivaTextBox.addView(
                text(
                        "TRANSIVA",
                        16,
                        "#0B3A78",
                        true
                )
        );

        transivaTextBox.addView(
                text(
                        "Satu ekosistem, lebih lengkap",
                        9,
                        "#6C8199",
                        false
                )
        );

        TextView title =
                text(
                        "K Online kini menjadi bagian dari Transiva",
                        14,
                        "#0B3A78",
                        true
                );

        LinearLayout.LayoutParams titleLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        titleLp.setMargins(
                0,
                dp(12),
                0,
                0
        );

        card.addView(
                title,
                titleLp
        );

        TextView message =
                text(
                        "Layanan yang Anda kenal kini terhubung dalam satu aplikasi Transiva — lebih praktis, aman, dan lengkap.",
                        10,
                        "#5D728A",
                        false
                );

        message.setLineSpacing(
                0f,
                1.08f
        );

        LinearLayout.LayoutParams messageLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        messageLp.setMargins(
                0,
                dp(5),
                0,
                0
        );

        card.addView(
                message,
                messageLp
        );

        LinearLayout footer =
                new LinearLayout(this);

        footer.setOrientation(
                LinearLayout.HORIZONTAL
        );

        footer.setGravity(
                Gravity.CENTER_VERTICAL
        );

        LinearLayout.LayoutParams footerLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        footerLp.setMargins(
                0,
                dp(11),
                0,
                0
        );

        card.addView(
                footer,
                footerLp
        );

        TextView trust =
                text(
                        "✓ Tetap melayani Anda",
                        9,
                        "#12834B",
                        true
                );

        trust.setPadding(
                dp(9),
                dp(5),
                dp(9),
                dp(5)
        );

        trust.setBackground(
                Shape.roundStroke(
                        "#ECFAF2",
                        "#BFE8CF",
                        dp(12),
                        1
                )
        );

        footer.addView(
                trust,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        TextView learn =
                text(
                        "Selengkapnya  ›",
                        10,
                        "#0B7CFF",
                        true
                );

        learn.setGravity(
                Gravity.CENTER_VERTICAL
                        | Gravity.RIGHT
        );

        learn.setPadding(
                dp(8),
                dp(6),
                0,
                dp(6)
        );

        footer.addView(
                learn,
                new LinearLayout.LayoutParams(
                        -2,
                        -2
                )
        );

        View.OnClickListener openInfo =
                view ->
                        showKOnlineTransitionDialog();

        learn.setOnClickListener(openInfo);
        card.setOnClickListener(openInfo);
    }

    protected boolean isKOnlineDashboardCardDismissed() {
        return getSharedPreferences(PREF_KONLINE_TRANSITION, MODE_PRIVATE)
                .getBoolean(KEY_KONLINE_DASH_DISMISSED, false);
    }

    protected void showKOnlineTransitionDialog() {
        try {
            new TransivaAlertDialogBuilder(this)
                    .setTitle("K Online × Transiva")
                    .setMessage(
                            "K Online kini menjadi bagian dari Transiva.\n\n"
                                    + "Anda tetap dapat menikmati layanan yang sudah dikenal, kini dalam ekosistem Transiva yang lebih lengkap.\n\n"
                                    + "• Satu aplikasi untuk berbagai kebutuhan\n"
                                    + "• Dukungan layanan dan keamanan Transiva\n"
                                    + "• Pengalaman pemesanan yang lebih terintegrasi\n\n"
                                    + "Terima kasih telah tumbuh bersama kami.\n\n"
                                    + "#KOnlineBersamaTransiva"
                    )
                    .setPositiveButton(
                            "Mengerti",
                            null
                    )
                    .show();

        } catch (Throwable ignored) { }
    }

    protected void buildSmartRecommendation() {
        if (!CustomerResourceConfig.feature(this, "smart_recommendations", true)) return;
        smartRecommendationController = new DashboardSmartRecommendationController(
                this,
                networkScope,
                uiHandler,
                new DashboardSmartRecommendationController.Host() {
                    @Override public String activeOrderText() { return currentOrderText; }
                    @Override public double balance() { return currentBalance; }
                    @Override public String location() { return first(currentLocation, "lokasi Anda"); }
                    @Override public boolean hasActiveOrder() { return isActiveOrderText(currentOrderText); }
                    @Override public String favoriteService() { return favoriteServiceKey(); }
                    @Override public void openTrackedService(String service) { CustomerDashboardActivityScreenCore.this.openTrackedService(service); }
                }
        );
        smartRecommendationController.attach(content);
    }

    protected void refreshSmartRecommendation() {
        if (smartRecommendationController != null) smartRecommendationController.refresh();
    }

    protected boolean isVerifiedUser() {
        try {
            SharedPreferences preferences =
                    getSharedPreferences(
                            "transiva_native_session",
                            MODE_PRIVATE
                    );

            JSONObject user = new JSONObject(
                    preferences.getString(
                            "raw_user",
                            "{}"
                    )
            );

            JSONObject snapshot = CustomerProfileCache.cached(this);
            if (snapshot != null && snapshot.has("email_verified")) {
                return snapshot.optInt("email_verified", 0) == 1 || snapshot.optInt("verified_by_admin", 0) == 1;
            }
            return user.optInt(
                    "email_verified",
                    0
            ) == 1
                    || user.optInt(
                    "verified_by_admin",
                    0
            ) == 1
                    || user.optBoolean(
                    "verified",
                    false
            )
                    || user.optBoolean(
                    "is_verified",
                    false
            );

        } catch (Exception ignored) {
            return false;
        }
    }



    protected void buildWalletCard() {
        FrameLayout frame = new FrameLayout(this);

        frame.setBackground(
                Shape.gradient(
                        "#075EF4",
                        "#22A4FF",
                        dp(22)
                )
        );

        frame.setElevation(dp(3));

        LinearLayout.LayoutParams frameLp =
                new LinearLayout.LayoutParams(
                        -1,
                        dp(128)
                );

        frameLp.setMargins(
                0,
                dp(14),
                0,
                dp(16)
        );

        content.addView(frame, frameLp);

        ImageView art = new ImageView(this);
        art.setImageResource(
                drawable("img_wallet_transiva")
        );

        art.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        FrameLayout.LayoutParams artLp =
                new FrameLayout.LayoutParams(
                        dp(112),
                        dp(112)
                );

        artLp.gravity =
                Gravity.END | Gravity.CENTER_VERTICAL;

        frame.addView(art, artLp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);

        card.setPadding(
                dp(16),
                dp(13),
                dp(16),
                dp(10)
        );

        frame.addView(
                card,
                new FrameLayout.LayoutParams(-1, -1)
        );

        card.addView(
                text(
                        "Transiva Pay",
                        15,
                        "#FFFFFF",
                        true
                )
        );

        card.addView(
                text(
                        "Saldo Anda",
                        11,
                        "#EAF4FF",
                        false
                )
        );

        balanceText = text(
                "Memuat saldo...",
                25,
                "#FFFFFF",
                true
        );

        balanceText.setSingleLine(true);

        LinearLayout.LayoutParams balanceLp =
                new LinearLayout.LayoutParams(-1, -2);

        balanceLp.setMargins(
                0,
                dp(1),
                0,
                0
        );

        card.addView(balanceText, balanceLp);

    }

    protected void buildGrowthCards() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout loyalty = (LinearLayout)buildHeaderLoyaltyCard();
        loyalty.setOnClickListener(v -> startActivity(new Intent(this, CustomerLoyaltyActivity.class)));
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, -2, 1);
        a.setMargins(0, 0, dp(6), 0);
        row.addView(loyalty, a);

        LinearLayout referral = miniGrowthCard("🎁", "Referral", "Ajak teman", "Promo Rp1.000");
        referralCodeText = (TextView) ((LinearLayout) referral.getChildAt(1)).getChildAt(1);
        referralStatText = (TextView) ((LinearLayout) referral.getChildAt(1)).getChildAt(2);
        referral.setOnClickListener(v -> startActivity(new Intent(this, CustomerReferralActivity.class)));
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(0, -2, 1);
        b.setMargins(dp(6), 0, 0, 0);
        row.addView(referral, b);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.setMargins(0, 0, 0, dp(12));
        content.addView(row, rowLp);

        LinearLayout offer = new LinearLayout(this);
        offer.setOrientation(LinearLayout.VERTICAL);
        offer.setPadding(dp(16), dp(14), dp(16), dp(14));
        offer.setBackground(Shape.roundStroke("#ECFDF5", "#B7E8CD", dp(18), 1));
        offerTitleText = text("💸 Transiva Hemat", 15, "#076B42", true);
        offerDetailText = text("Promo terbaik akan dipilih otomatis", 12, "#39745D", false);
        offerDetailText.setPadding(0, dp(4), 0, 0);
        loyaltyNextText = text("", 11, "#64748B", false);
        loyaltyNextText.setPadding(0, dp(6), 0, 0);
        offer.addView(offerTitleText);
        offer.addView(offerDetailText);
        offer.addView(loyaltyNextText);
        offer.setOnClickListener(v -> startActivity(new Intent(this, CustomerLoyaltyActivity.class)));
        LinearLayout.LayoutParams offerLp = new LinearLayout.LayoutParams(-1, -2);
        offerLp.setMargins(0, 0, 0, dp(14));
        content.addView(offer, offerLp);
    }

    protected LinearLayout miniGrowthCard(String iconText, String label, String value, String sub) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(13), dp(12), dp(13), dp(12));
        card.setBackground(Shape.roundStroke("#FFFFFF", "#D9E8F8", dp(17), 1));
        TextView icon = text(iconText, 22, "#0878F9", true);
        card.addView(icon, new LinearLayout.LayoutParams(dp(34), -2));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(label, 10, "#64748B", true);
        TextView main = text(value, 13, "#0B3A78", true);
        TextView secondary = text(sub, 10, "#7890AA", false);
        body.addView(title);
        body.addView(main);
        body.addView(secondary);
        card.addView(body, new LinearLayout.LayoutParams(0, -2, 1));
        return card;
    }

    protected void buildFeatureShortcuts() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sectionLp = new LinearLayout.LayoutParams(-1, -2);
        sectionLp.setMargins(0, 0, 0, dp(16));
        content.addView(section, sectionLp);

        TextView title = text("Fitur Pintar & Aman", 16, "#0B3A78", true);
        section.addView(title);
        TextView hint = text("Akses cepat untuk keluarga, tempat favorit, dan keamanan perjalanan", 10, "#7B8DA3", false);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.setMargins(0, dp(2), 0, dp(9));
        section.addView(hint, hintLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        section.addView(row, new LinearLayout.LayoutParams(-1, -2));

        addFeatureShortcut(row, "ic_feature_family_premium", "Family", "Kelola keluarga", TransivaFamilyActivity.class, 0);
        addFeatureShortcut(row, "ic_feature_favorite_premium", "Favorit", "Lokasi tersimpan", FavoritePlacesActivity.class, 1);
        addFeatureShortcut(row, "ic_feature_safety_premium", "Safety", "Pusat keamanan", SafetyCenterActivity.class, 2);
    }

    protected void addFeatureShortcut(LinearLayout row, String iconName, String label, String sub,
                                    Class<?> target, int index) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(8), dp(10), dp(8), dp(10));
        card.setMinimumHeight(dp(112));
        card.setBackground(Shape.roundStroke("#FFFFFF", "#D9E8F8", dp(18), 1));
        card.setElevation(dp(1));

        ImageView icon = new ImageView(this);
        icon.setImageResource(drawable(iconName));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setBackground(Shape.round("#F1F7FF", dp(17)));
        icon.setPadding(dp(7), dp(7), dp(7), dp(7));
        card.addView(icon, new LinearLayout.LayoutParams(dp(50), dp(50)));

        TextView title = text(label, 11, "#0B3A78", true);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.setMargins(0, dp(5), 0, 0);
        card.addView(title, titleLp);

        TextView subtitle = text(sub, 8, "#7890AA", false);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setMaxLines(2);
        card.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

        card.setOnClickListener(v -> startActivity(new Intent(this, target)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (index > 0) lp.leftMargin = dp(6);
        if (index < 2) lp.rightMargin = dp(6);
        row.addView(card, lp);
    }

    protected void openBalanceTransactions() {
        String[] candidates = {
                "com.transiva.app.CustomerBalanceHistoryActivity",
                "com.transiva.app.BalanceTransactionHistoryActivity",
                "com.transiva.app.CustomerTransactionHistoryActivity"
        };

        for (String className : candidates) {
            try {
                startActivity(
                        new Intent(
                                this,
                                Class.forName(className)
                        )
                );
                return;

            } catch (Exception ignored) {
            }
        }

        Toast.makeText(
                this,
                "Riwayat transaksi saldo sedang disiapkan",
                Toast.LENGTH_SHORT
        ).show();
    }

    protected void buildPromoSection() {
        if (!CustomerResourceConfig.feature(this, "dashboard_promos", true)) return;
        promoSection = new LinearLayout(this);
        promoSection.setVisibility(View.GONE);
        promoSection.setOrientation(
                LinearLayout.VERTICAL
        );

        LinearLayout.LayoutParams sectionLp =
                new LinearLayout.LayoutParams(-1, -2);

        sectionLp.setMargins(
                0,
                0,
                0,
                dp(12)
        );

        content.addView(promoSection, sectionLp);

        promoHeader = text(
                "Promo Hari Ini",
                16,
                "#0B3A78",
                true
        );

        promoSection.addView(
                promoHeader,
                new LinearLayout.LayoutParams(-1, -2)
        );

        TextView promoHint = text(
                "Geser untuk melihat penawaran terbaik",
                10,
                "#7B8DA3",
                false
        );
        LinearLayout.LayoutParams promoHintLp = new LinearLayout.LayoutParams(-1, -2);
        promoHintLp.setMargins(0, dp(3), 0, 0);
        promoSection.addView(promoHint, promoHintLp);

        promoScroll =
                new HorizontalScrollView(this);

        promoScroll.setHorizontalScrollBarEnabled(
                false
        );

        promoScroll.setClipToPadding(false);
        promoScroll.setVisibility(View.GONE);

        promoTrack = new LinearLayout(this);
        promoTrack.setOrientation(
                LinearLayout.HORIZONTAL
        );

        promoScroll.addView(
                promoTrack,
                new HorizontalScrollView.LayoutParams(
                        -2,
                        -2
                )
        );

        LinearLayout.LayoutParams scrollLp =
                new LinearLayout.LayoutParams(
                        -1,
                        dp(126)
                );

        scrollLp.setMargins(
                0,
                dp(7),
                0,
                dp(5)
        );

        promoSection.addView(
                promoScroll,
                scrollLp
        );

        promoDots = new LinearLayout(this);
        promoDots.setGravity(Gravity.CENTER);
        promoDots.setVisibility(View.GONE);

        LinearLayout.LayoutParams dotsLp =
                new LinearLayout.LayoutParams(
                        -1,
                        dp(14)
                );

        promoSection.addView(
                promoDots,
                dotsLp
        );

        promoScroll.setOnScrollChangeListener(
                (
                        view,
                        scrollX,
                        scrollY,
                        oldX,
                        oldY
                ) -> {
                    if (promoCount <= 1) {
                        return;
                    }

                    int width =
                            dp(PROMO_CARD_WIDTH_DP)
                                    + dp(PROMO_CARD_GAP_DP);

                    int index = Math.max(
                            0,
                            Math.min(
                                    promoCount - 1,
                                    Math.round(
                                            (float) scrollX
                                                    / width
                                    )
                            )
                    );

                    if (index != activePromoIndex) {
                        activePromoIndex = index;
                        updatePromoDots(index);
                    }

                    stopPromoAutoSlide();

                    uiHandler.postDelayed(
                            promoAutoRunnable,
                            CustomerPerformanceManager.promoInterval(CustomerDashboardActivityScreenCore.this, PROMO_INTERVAL_MS)
                    );
                }
        );
    }



    protected void renderPromos(List<Promo> promos) {
        if (promoSection == null) return;
        stopPromoAutoSlide();

        promoTrack.removeAllViews();
        promoDots.removeAllViews();

        promoCount =
                promos == null
                        ? 0
                        : Math.min(2, promos.size());

        if (promoCount == 0) {
            activePromoIndex = 0;

            if (promoHeader != null) promoHeader.setVisibility(View.GONE);
            if (promoSection != null) promoSection.setVisibility(View.GONE);

            promoScroll.setVisibility(
                    View.GONE
            );

            promoDots.setVisibility(
                    View.GONE
            );

            promoScroll.scrollTo(0, 0);

            // Tidak ada fixed-height banner. Fallback lokasi boleh tampil jika rekomendasi juga kosong.
            updateLocationPopularFallback();
            return;
        }

        if (promoSection != null) promoSection.setVisibility(View.VISIBLE);
        updateLocationPopularFallback();
        if (promoHeader != null) promoHeader.setVisibility(View.VISIBLE);
        promoScroll.setVisibility(View.VISIBLE);

        promoDots.setVisibility(
                promoCount > 1
                        ? View.VISIBLE
                        : View.GONE
        );

        for (int i = 0; i < promoCount; i++) {
            promoTrack.addView(
                    promoBanner(promos.get(i))
            );
        }

        if (promoCount > 1) {
            for (int i = 0; i < promoCount; i++) {
                View dot = new View(this);

                LinearLayout.LayoutParams dotLp =
                        new LinearLayout.LayoutParams(
                                dp(7),
                                dp(7)
                        );

                dotLp.setMargins(
                        dp(3),
                        0,
                        dp(3),
                        0
                );

                promoDots.addView(dot, dotLp);
            }
        }

        activePromoIndex = 0;
        updatePromoDots(0);

        promoScroll.post(
                () -> promoScroll.scrollTo(0, 0)
        );

        startPromoAutoSlide();
    }

    protected View promoBanner(Promo promo) {
        FrameLayout card = new FrameLayout(this);

        card.setBackground(
                Shape.gradient(
                        promo.themeStart,
                        promo.themeEnd,
                        dp(17)
                )
        );

        card.setElevation(dp(2));

        ImageView image = new ImageView(this);

        RemoteImageLoader.loadCenterCrop(
                image,
                promo.imageUrl,
                drawable("img_promo_vehicle")
        );

        FrameLayout.LayoutParams imageLp =
                new FrameLayout.LayoutParams(
                        dp(132),
                        -1
                );

        imageLp.gravity = Gravity.END;
        card.addView(image, imageLp);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        box.setPadding(
                dp(13),
                dp(10),
                dp(8),
                dp(8)
        );

        card.addView(
                box,
                new FrameLayout.LayoutParams(-1, -1)
        );

        box.addView(
                text(
                        promo.title,
                        20,
                        "#FFFFFF",
                        true
                )
        );

        TextView description = text(
                promo.description,
                11,
                "#FFFFFF",
                false
        );

        LinearLayout.LayoutParams descriptionLp =
                new LinearLayout.LayoutParams(
                        dp(165),
                        -2
                );

        descriptionLp.setMargins(
                0,
                dp(2),
                0,
                dp(6)
        );

        box.addView(
                description,
                descriptionLp
        );

        if (
                promo.code != null
                        && !promo.code.trim().isEmpty()
        ) {
            TextView code = text(
                    "Kode: " + promo.code,
                    10,
                    "#FFFFFF",
                    true
            );

            code.setPadding(
                    dp(7),
                    dp(4),
                    dp(7),
                    dp(4)
            );

            code.setBackground(
                    Shape.roundStroke(
                            "#0A6FEA",
                            "#FFFFFF",
                            dp(8),
                            1
                    )
            );

            box.addView(
                    code,
                    new LinearLayout.LayoutParams(-2, -2)
            );
        }

        LinearLayout.LayoutParams cardLp =
                new LinearLayout.LayoutParams(
                        dp(PROMO_CARD_WIDTH_DP),
                        dp(118)
                );

        cardLp.setMargins(
                0,
                0,
                dp(PROMO_CARD_GAP_DP),
                0
        );

        card.setLayoutParams(cardLp);
        card.setOnClickListener(view -> {
            view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80L)
                    .withEndAction(() -> view.animate().scaleX(1f).scaleY(1f).setDuration(120L).start())
                    .start();
            if (promo.code != null && !promo.code.trim().isEmpty()) {
                Toast.makeText(this, "Kode promo: " + promo.code, Toast.LENGTH_SHORT).show();
            }
        });

        return card;
    }

    protected void updatePromoDots(int selected) {
        if (promoDots == null) {
            return;
        }

        for (
                int i = 0;
                i < promoDots.getChildCount();
                i++
        ) {
            promoDots
                    .getChildAt(i)
                    .setBackground(
                            Shape.round(
                                    i == selected
                                            ? "#0B7CFF"
                                            : "#CBD5E1",
                                    dp(4)
                            )
                    );
        }
    }

    protected void startPromoAutoSlide() {
        stopPromoAutoSlide();

        if (
                promoCount > 1
                        && promoScroll != null
                        && promoScroll.getVisibility()
                        == View.VISIBLE
        ) {
            uiHandler.postDelayed(
                    promoAutoRunnable,
                    PROMO_INTERVAL_MS
            );
        }
    }

    protected void stopPromoAutoSlide() {
        uiHandler.removeCallbacks(
                promoAutoRunnable
        );
    }

    /** Smart Dashboard 5.1: compact destination-first entry point. */
    private void buildSmartDestinationSection(LinearLayout hero) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(9), dp(7), dp(9), dp(7));
        card.setBackground(Shape.roundStroke("#FFFFFF", "#D8E8F8", dp(18), 1));
        card.setElevation(dp(3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(12), -dp(29), dp(12), 0);
        hero.addView(card, lp);

        LinearLayout search = new LinearLayout(this);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setPadding(dp(10), 0, dp(10), 0);
        search.setBackground(Shape.round("#F2F7FD", dp(15)));
        ImageView pin = new ImageView(this);
        pin.setImageResource(drawable("ic_smart_search"));
        pin.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        pin.setPadding(dp(6), dp(6), dp(6), dp(6));
        search.addView(pin, new LinearLayout.LayoutParams(dp(32), dp(40)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.addView(text("Mau ke mana?", 16, "#0B3A78", true));
        TextView sub = text("Cari alamat atau tempel link Google Maps", 10, "#516781", false);
        sub.setMaxLines(2);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(sub);
        search.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = text("›", 23, "#0878F9", true);
        search.addView(arrow);
        search.setOnClickListener(v -> {
            recordServiceUsage("TransRide");
            startActivity(new Intent(this, TransRideActivity.class).putExtra("focus_destination_search", true));
        });
        search.setMinimumHeight(dp(40));
        card.addView(search, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout quick = new LinearLayout(this);
        quick.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, dp(32));
        qlp.setMargins(0, dp(6), 0, 0);
        card.addView(quick, qlp);
        quick.addView(smartQuickAction("ic_smart_my_location", "Lokasi", () -> loadLocation()), new LinearLayout.LayoutParams(0, dp(30), 1));
        addQuickGap(quick);
        quick.addView(smartQuickAction("ic_smart_home", "Rumah", () -> startActivity(new Intent(this, FavoritePlacesActivity.class))), new LinearLayout.LayoutParams(0, dp(30), 1));
        addQuickGap(quick);
        quick.addView(smartQuickAction("ic_smart_work", "Kantor", () -> startActivity(new Intent(this, FavoritePlacesActivity.class))), new LinearLayout.LayoutParams(0, dp(30), 1));
        addQuickGap(quick);
        quick.addView(smartQuickAction("ic_smart_map", "Peta", () -> startActivity(new Intent(this, TransRideActivity.class).putExtra("open_map_picker", true))), new LinearLayout.LayoutParams(0, dp(30), 1));

    }

    protected void addQuickGap(LinearLayout row) {
        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(4), 1));
    }

    protected View smartQuickAction(String iconName, String label, Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setGravity(Gravity.CENTER);
        item.setBackground(Shape.round("#E3F1FE", dp(12)));
        ImageView icon = new ImageView(this);
        icon.setImageResource(drawable(iconName));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        item.addView(icon, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView t = text(label, 9, "#0B6DD9", true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.setMargins(dp(3), 0, 0, 0);
        item.addView(t, tlp);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        item.setOnClickListener(v -> action.run());
        return item;
    }

    /**
     * Dashboard service launcher 3.0
     *
     * Tujuan:
     * - layanan utama berada tepat setelah header, sehingga terasa seperti aplikasi super-app modern;
     * - 4 kolom x 2 baris pada ponsel normal, tetap aman pada layar kecil karena setiap item memakai weight;
     * - tidak memakai lebar piksel tetap, sehingga tidak terpotong pada 320dp, mode font besar, atau tablet;
     * - ikon memakai aset premium baru hasil desain Transiva.
     */
    protected void buildServiceSection() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(2), 0, dp(1));

        LinearLayout.LayoutParams sectionLp = new LinearLayout.LayoutParams(-1, -2);
        sectionLp.setMargins(0, 0, 0, dp(6));
        content.addView(section, sectionLp);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        section.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleRow.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));
        titleBox.addView(text("Layanan Transiva", 17, "#102B57", true));

        TextView seeAll = text("Lihat semua  ›", 11, "#075EC9", true);
        seeAll.setGravity(Gravity.CENTER);
        seeAll.setPadding(dp(8), dp(6), dp(7), dp(6));
        seeAll.setMinHeight(dp(34));
        seeAll.setOnClickListener(v -> startActivity(new Intent(this, AllServicesActivity.class)));
        titleRow.addView(seeAll, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(-1, -2);
        gridLp.setMargins(0, dp(6), 0, 0);
        section.addView(grid, gridLp);

        // Smart Dashboard 5.1: lima layanan utama dalam satu baris agar status order
        // langsung terlihat pada layar pertama tanpa membuang ruang vertikal.
        grid.addView(serviceRow(
                service("TransRide", "ic_service_ride_premium", TransRideActivity.class),
                service("TransCar", "ic_service_car_premium", PassengerCarActivity.class),
                service("TransFood", "ic_service_food_premium", TransFoodActivity.class),
                service("TransShop", "ic_service_shop_premium", TransShopActivity.class),
                service("TransSend", "ic_service_send_premium", TransPickupActivity.class)
        ));
    }

    /**
     * Semua fitur sekunder tetap tersedia, tetapi tidak memenuhi Dashboard utama.
     * Nama yang tampil sengaja memakai bahasa pengguna, bukan istilah internal sistem.
     */
    protected void showAllServicesDialog() {
        final String[] labels = {
                "TransCar — Pesan mobil",
                "Split Pay — Patungan pembayaran",
                "Family — Kelola keluarga",
                "Poin Transiva — Misi & hadiah",
                "Referral — Ajak teman",
                "Tempat Favorit",
                "Pusat Keamanan",
                "Transiva Pay — Isi saldo",
                "Asisten Transiva",
                "TransMart — Segera hadir"
        };
        new TransivaAlertDialogBuilder(this)
                .setTitle("Semua Fitur")
                .setItems(labels, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            startActivity(new Intent(this, PassengerCarActivity.class));
                            break;
                        case 1:
                            Toast.makeText(this, "Pilih Transiva Pay saat memesan, lalu pilih Split Pay untuk patungan.", Toast.LENGTH_LONG).show();
                            startActivity(new Intent(this, TransRideActivity.class));
                            break;
                        case 2:
                            startActivity(new Intent(this, TransivaFamilyActivity.class));
                            break;
                        case 3:
                            startActivity(new Intent(this, CustomerLoyaltyActivity.class));
                            break;
                        case 4:
                            startActivity(new Intent(this, CustomerReferralActivity.class));
                            break;
                        case 5:
                            startActivity(new Intent(this, FavoritePlacesActivity.class));
                            break;
                        case 6:
                            startActivity(new Intent(this, SafetyCenterActivity.class));
                            break;
                        case 7:
                            startActivity(new Intent(this, CustomerTopUpActivity.class));
                            break;
                        case 8:
                            startActivity(new Intent(this, TransAssistantActivity.class));
                            break;
                        default:
                            Toast.makeText(this, "TransMart segera hadir.", Toast.LENGTH_SHORT).show();
                            break;
                    }
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    protected View serviceRow(View... items) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);

        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(0, -2, 1f);
            int gap = dp(2);
            if (i > 0) itemLp.leftMargin = gap;
            if (i < items.length - 1) itemLp.rightMargin = gap;
            row.addView(items[i], itemLp);
        }

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.setMargins(0, 0, 0, 0);
        row.setLayoutParams(rowLp);
        return row;
    }

    protected View service(String title, String icon, Class<?> destination) {
        return serviceAction(title, icon, () -> startActivity(new Intent(this, destination)));
    }

    protected View serviceComingSoon(String title, String icon) {
        FrameLayout wrapper = new FrameLayout(this);
        View base = serviceAction(title, icon, () -> Toast.makeText(
                this,
                "TransMart segera hadir. Nantikan pembaruannya!",
                Toast.LENGTH_SHORT
        ).show());
        wrapper.addView(base, new FrameLayout.LayoutParams(-1, -2));

        TextView badge = text("COMING SOON", 7, "#FFFFFF", true);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(6), dp(3), dp(6), dp(3));
        badge.setBackground(Shape.round("#FF8A00", dp(10)));
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(-2, -2);
        badgeLp.gravity = Gravity.TOP | Gravity.END;
        badgeLp.setMargins(0, dp(1), dp(1), 0);
        wrapper.addView(badge, badgeLp);
        wrapper.setContentDescription("TransMart segera hadir");
        return wrapper;
    }

    protected View serviceAction(String title, String icon, Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        card.setPadding(0, dp(1), 0, dp(3));
        card.setMinimumHeight(dp(64));
        card.setBackground(Shape.round("#00FFFFFF", dp(16)));
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription("Buka " + title);

        int iconSize;
        switch (CustomerResponsiveUi.profile(this)) {
            case COMPACT:
                iconSize = dp(46);
                break;
            case SMALL:
                iconSize = dp(48);
                break;
            case TABLET:
                iconSize = dp(52);
                break;
            default:
                iconSize = dp(62);
                break;
        }

        int art;
        switch (icon) {
            case "ic_service_ride_premium": art = R.drawable.home_ic_service_ride_premium; break;
            case "ic_service_car_premium": art = R.drawable.home_ic_service_car_premium; break;
            case "ic_service_food_premium": art = R.drawable.home_ic_service_food_premium; break;
            case "ic_service_shop_premium": art = R.drawable.home_ic_service_shop_premium; break;
            case "ic_service_send_premium": art = R.drawable.home_ic_service_send_premium; break;
            default: art = 0;
        }
        CustomerServiceArtworkView artwork = new CustomerServiceArtworkView(
                this, art == 0 ? drawable(icon) : art, iconSize, art != 0);
        // AT_MOST width from the weighted menu column bounds the complete square tile.
        card.addView(artwork, new LinearLayout.LayoutParams(-2, -2));

        TextView label = text(title, 10, "#102B57", true);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setSingleLine(false);
        label.setEllipsize(null);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-1, -2);
        labelLp.setMargins(0, dp(3), 0, 0);
        card.addView(label, labelLp);

        card.setOnClickListener(view -> {
            view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70L)
                    .withEndAction(() -> {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(100L).start();
                        recordServiceUsage(title);
                        action.run();
                    })
                    .start();
        });

        return card;
    }

    protected void recordServiceUsage(String serviceName) {
        if (serviceName == null || serviceName.trim().isEmpty()
                || "Lainnya".equalsIgnoreCase(serviceName)) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences(PREF_SMART_USAGE, MODE_PRIVATE);
        String key = "count_" + serviceName.toLowerCase(Locale.ROOT);
        int count = prefs.getInt(key, 0) + 1;
        prefs.edit()
                .putInt(key, count)
                .putString("last_service", serviceName)
                .putLong("last_used_at", System.currentTimeMillis())
                .apply();
    }

    protected String favoriteServiceKey() {
        SharedPreferences prefs = getSharedPreferences(PREF_SMART_USAGE, MODE_PRIVATE);
        String[] services = {"TransRide", "TransCar", "TransFood", "TransSend", "TransShop"};
        String favorite = "";
        int best = 0;
        for (String service : services) {
            int count = prefs.getInt("count_" + service.toLowerCase(Locale.ROOT), 0);
            if (count > best) {
                best = count;
                favorite = service;
            }
        }
        if (best <= 0) {
            return first(prefs.getString("last_service", ""), "");
        }
        return favorite;
    }

    protected void openTrackedService(String serviceName) {
        if (("TransFood".equalsIgnoreCase(serviceName) || "TransShop".equalsIgnoreCase(serviceName))
                && !DeliveryAddressGate.require(this, serviceName)) return;
        recordServiceUsage(serviceName);
        if ("TransRide".equalsIgnoreCase(serviceName)) {
            startActivity(new Intent(this, TransRideActivity.class));
        } else if ("TransCar".equalsIgnoreCase(serviceName)) {
            startActivity(new Intent(this, PassengerCarActivity.class));
        } else if ("TransFood".equalsIgnoreCase(serviceName)) {
            startActivity(new Intent(this, TransFoodActivity.class));
        } else if ("TransSend".equalsIgnoreCase(serviceName)
                || "Pickup".equalsIgnoreCase(serviceName)) {
            startActivity(new Intent(this, TransPickupActivity.class));
        } else if ("TransShop".equalsIgnoreCase(serviceName)) {
            startActivity(new Intent(this, TransShopActivity.class));
        } else if ("TransMart".equalsIgnoreCase(serviceName)) {
            Toast.makeText(this, "TransMart segera hadir. Nantikan pembaruannya!", Toast.LENGTH_SHORT).show();
        } else {
            startActivity(new Intent(this, TransRideActivity.class));
        }
    }



    private TextView dashboardReceive;
    private TextView simpelBookingHint;
    private View simpelWaves;
    private String simpelContact="", simpelOrderId="";
    private boolean simpelQueue, simpelQueueRead;

    private void consumeSimpelBooking() {
        Intent intent=getIntent();
        if (intent==null || !intent.hasExtra("trans_simpel_contact")) return;
        simpelContact=first(intent.getStringExtra("trans_simpel_contact"),"");
        simpelOrderId=first(intent.getStringExtra("trans_simpel_created"),"");
        simpelQueue=intent.getBooleanExtra("trans_simpel_waiting",false);
        intent.removeExtra("trans_simpel_contact");
        intent.removeExtra("trans_simpel_created");
        intent.removeExtra("trans_simpel_waiting");
        renderSimpelBooking();
        if (presenter!=null) presenter.pollOrder();
    }

    private void refreshSimpelQueue() {
        if (!orderStatusVisible || !simpelQueue || simpelQueueRead || simpelContact.isEmpty()) return;
        final String contact=simpelContact;
        CustomerSessionGuard owner=CustomerSessionGuard.capture(this);
        simpelQueueRead=true;
        TransivaNetworkExecutor.execute(()->{
            try {
                JSONObject response=TransivaHttpRepository.postJson(this,ApiConfig.server("trans_simpel.php"),
                        new JSONObject().put("action","get").put("contact_id",contact),10000);
                JSONObject route=response.optJSONObject("route");
                runOnUiThread(()->{
                    simpelQueueRead=false;
                    if (isFinishing() || isDestroyed() || !owner.matches(this) || !contact.equals(simpelContact) || route==null) return;
                    String state=route.optString("state");
                    if ("waiting_driver".equals(state)) return;
                    simpelQueue=false;
                    simpelOrderId=route.optString("order_id");
                    if (!"ordered".equals(state) || CustomerOrderState.isEnded(route.optString("order_status"))) {
                        simpelContact="";simpelOrderId="";
                    }
                    renderSimpelBooking();
                    if (presenter!=null) presenter.pollOrder();
                });
            } catch(Exception ignored) { runOnUiThread(()->simpelQueueRead=false); }
        },()->runOnUiThread(()->simpelQueueRead=false));
    }

    private void renderSimpelBooking() {
        if (simpelBookingHint==null) return;
        boolean matched=activeOrderJson!=null && !simpelOrderId.isEmpty()
                && simpelOrderId.equals(activeOrderJson.optString("order_id"));
        boolean tripStarted=matched && CustomerOrderState.targetsDelivery(activeOrderJson.optString("status"));
        boolean visible=!simpelContact.isEmpty() && (simpelQueue || (!simpelOrderId.isEmpty() && !tripStarted));
        simpelWaves.setVisibility(visible?View.VISIBLE:View.GONE);
        simpelBookingHint.setVisibility(visible?View.VISIBLE:View.GONE);
        if (visible) {
            simpelBookingHint.setText(simpelQueue?"Trans Simpel · Menunggu driver selesai":
                    matched?"Pesanan Trans Simpel aktif":"Trans Simpel · Memuat pesanan");
        }
        if (tripStarted) simpelContact="";
    }
    private boolean dashboardReceiveBusy;
    private final java.util.Set<String> dashboardReceivedOrders = new java.util.HashSet<>();

    private void buildOrderSection() {
        orderCard = new FrameLayout(this);
        premiumOrder = new PremiumOrderStatusView(this, true, true);
        premiumOrder.setAction(v -> openActiveOrder());
        premiumOrder.bind(null, "Memuat status pesanan…", "Lihat pusat pesanan  ›");
        orderCard.addView(premiumOrder, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(1), 0, dp(8)); content.addView(orderCard, lp);
        // Keep inherited references compatible; presentation now belongs to the shared card.
        orderText = text("", 12, "#64748B", false);
        orderHint = text("", 12, "#64748B", false);
        dashboardWaiting = new SmartWaitingTextView(this);
        premiumOrder.addView(dashboardWaiting, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout booking=new LinearLayout(this);
        booking.setGravity(Gravity.CENTER_VERTICAL);
        simpelWaves=new View(this) {
            private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                float x=getWidth()/2f,y=getHeight()/2f;
                boolean animate=android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled();
                float time=animate?(android.os.SystemClock.uptimeMillis()%1400L)/1400f:0.25f;
                paint.setColor(0xff0966d8);
                for (int ring=0;ring<3;ring++) {
                    float phase=(time+ring/3f)%1f;
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1));
                    paint.setAlpha(Math.round(160*(1f-phase)));
                    canvas.drawCircle(x,y,dp(3)+phase*dp(15),paint);
                }
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setAlpha(255);
                canvas.drawCircle(x,y,dp(4),paint);
                if (animate && isShown()) postInvalidateDelayed(32);
            }
        };
        simpelWaves.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        booking.addView(simpelWaves,new LinearLayout.LayoutParams(dp(40),dp(40)));
        simpelBookingHint=text("",12,"#1254A3",true);
        booking.addView(simpelBookingHint,new LinearLayout.LayoutParams(0,-2,1));
        premiumOrder.addView(booking);
        renderSimpelBooking();
        dashboardCancel = text("Batalkan pesanan", 11, "#B54147", true);
        dashboardCancel.setGravity(Gravity.CENTER);
        dashboardCancel.setPadding(dp(12), dp(6), dp(12), dp(6));
        dashboardCancel.setMinHeight(dp(44));
        dashboardCancel.setBackground(Shape.roundStroke("#FFF5F5", "#F1D5D8", dp(12), 1));
        dashboardCancel.setVisibility(View.GONE);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(-2, -2);
        cancelLp.gravity = Gravity.END; cancelLp.topMargin = dp(5);
        premiumOrder.addView(dashboardCancel, cancelLp);
        dashboardCancel.setOnClickListener(v -> confirmDashboardCancel());
        dashboardReceive = text("Terima Pesanan", 13, "#047857", true);
        dashboardReceive.setGravity(Gravity.CENTER);
        dashboardReceive.setMinHeight(dp(48));
        dashboardReceive.setBackground(Shape.roundStroke("#ECFDF5", "#86EFAC", dp(12), 1));
        dashboardReceive.setVisibility(View.GONE);
        premiumOrder.addView(dashboardReceive, new LinearLayout.LayoutParams(-1, -2));
        dashboardReceive.setOnClickListener(v -> {
            JSONObject order = activeOrderJson;
            if (order != null && CustomerOrderChangeState.canReceive(order)) {
                CustomerOrderChangeState.confirmReceipt(this, () -> receiveDashboardOrder(order));
            }
        });
    }

    private String receiptKey(JSONObject order) {
        return order.optString("source") + "/" + first(order.optString("order_id"), order.optString("id"), "");
    }

    private void renderDashboardReceive() {
        if (dashboardReceive == null) return;
        boolean eligible = activeOrderJson != null && CustomerOrderChangeState.canReceive(activeOrderJson)
                && !dashboardReceivedOrders.contains(receiptKey(activeOrderJson));
        dashboardReceive.setVisibility(eligible ? View.VISIBLE : View.GONE);
        dashboardReceive.setEnabled(!dashboardReceiveBusy);
        dashboardReceive.setText(dashboardReceiveBusy ? "Memproses…" : "Terima Pesanan");
    }

    private void receiveDashboardOrder(JSONObject order) {
        if (dashboardReceiveBusy || !sameDashboardOrder(order, activeOrderJson)
                || !CustomerOrderChangeState.canReceive(activeOrderJson)) return;
        CustomerSessionGuard owner = CustomerSessionGuard.capture(this);
        dashboardReceiveBusy = true;
        renderDashboardReceive();
        TransivaNetworkExecutor.execute(() -> {
            try {
                if (!owner.matches(this)) throw new IllegalStateException("Sesi login berubah");
                JSONObject response = TransivaHttpRepository.postJson(this,
                        ApiConfig.server("customer_order_action.php"), CustomerOrderChangeState.receiptPayload(order), 15000);
                runOnUiThread(() -> completeDashboardReceipt(owner, order, response.optBoolean("success"),
                        response.optString("message", "Konfirmasi pesanan diproses.")));
            } catch (Exception error) {
                runOnUiThread(() -> completeDashboardReceipt(owner, order, false, CustomerOrderChangeState.error(error)));
            }
        }, () -> runOnUiThread(() -> completeDashboardReceipt(owner, order, false, "Sistem sedang sibuk. Coba lagi.")));
    }

    private void completeDashboardReceipt(CustomerSessionGuard owner, JSONObject order, boolean success, String message) {
        dashboardReceiveBusy = false;
        if (isFinishing() || isDestroyed() || !owner.matches(this)) return;
        if (success) {
            dashboardReceivedOrders.add(receiptKey(order));
            RoyaltyRewardFeedback.completed(this, first(order.optString("order_id"), order.optString("id"), ""),
                    order.optString("source", "orders"));
        }
        renderDashboardReceive();
        if (presenter != null) presenter.refresh();
        new TransivaAlertDialogBuilder(this).setTitle(success ? "Berhasil" : "Gagal")
                .setMessage(message).setPositiveButton("OK", (dialog, which) -> {
                    if (success) RoyaltyRewardFeedback.check(this);
                }).show();
    }

    private void renderDashboardCancel() {
        if (dashboardCancel == null) return;
        boolean foodRequest = activeOrderJson != null && CustomerActivityOrderAction.mayRequestFoodCancellation(activeOrderJson);
        String state = foodRequest ? CustomerActivityOrderAction.foodCancellationState(activeOrderJson) : "";
        boolean allowed = activeOrderJson != null
                && (foodRequest || CustomerHistoryPolicy.canCustomerCancel(activeOrderJson.optString("status")));
        dashboardCancel.setVisibility(allowed ? View.VISIBLE : View.GONE);
        dashboardCancel.setEnabled(!dashboardCancelBusy && state.isEmpty());
        dashboardCancel.setAlpha(dashboardCancelBusy ? .6f : 1f);
        if (dashboardCancelBusy) dashboardCancel.setText("Memproses…");
        else if ("pending".equals(state)) dashboardCancel.setText("Menunggu keputusan toko");
        else if ("declined".equals(state)) dashboardCancel.setText("Pengajuan ditolak toko");
        else dashboardCancel.setText(foodRequest ? "Ajukan pembatalan" : "Batalkan pesanan");
    }

    private void confirmDashboardCancel() {
        if (dashboardCancelBusy || activeOrderJson == null) return;
        final JSONObject order = activeOrderJson;
        final boolean foodRequest = CustomerActivityOrderAction.mayRequestFoodCancellation(order);
        if (foodRequest ? !CustomerActivityOrderAction.foodCancellationState(order).isEmpty()
                : !CustomerHistoryPolicy.canCustomerCancel(order.optString("status"))) return;
        if (first(order.optString("order_id"), order.optString("id"), "").isEmpty()) {
            Toast.makeText(this, "ID order tidak ditemukan", Toast.LENGTH_SHORT).show();
            return;
        }
        final String sessionToken = new SessionManager(this).getToken();
        new TransivaAlertDialogBuilder(this)
                .setTitle(foodRequest ? "Ajukan Pembatalan" : "Batalkan Pesanan")
                .setMessage(foodRequest ? "Pesanan tetap aktif sampai toko menyetujui pengajuan sebelum pickup."
                        : "Pesanan dapat dibatalkan selama belum diambil driver. Lanjutkan pembatalan?")
                .setNegativeButton("Kembali", null)
                .setPositiveButton(foodRequest ? "Kirim pengajuan" : "Batalkan", (dialog, which) -> {
                    if (dashboardCancelBusy || isFinishing() || isDestroyed()
                            || !java.util.Objects.equals(sessionToken, new SessionManager(this).getToken())) return;
                    dashboardCancelBusy = true;
                    renderDashboardCancel();
                    CustomerActivityOrderAction.cancel(this, order, userId, username,
                            new CustomerActivityOrderAction.Callback() {
                        private void complete(String message, boolean canceled) {
                            dashboardCancelBusy = false;
                            if (isFinishing() || isDestroyed()
                                    || !java.util.Objects.equals(sessionToken, new SessionManager(CustomerDashboardActivityScreenCore.this).getToken())) return;
                            if (canceled && wasDashboardOrderCanceled(activeOrderJson)) {
                                renderDashboardOrder(null, "");
                                refreshSmartRecommendation();
                            } else {
                                renderDashboardCancel();
                            }
                            Toast.makeText(CustomerDashboardActivityScreenCore.this, message, Toast.LENGTH_SHORT).show();
                            if (presenter != null) {
                                if (canceled) presenter.refreshAfterCancellation();
                                else presenter.refresh();
                            }
                        }
                        @Override public void onRequested(String message) { complete(message, false); }
                        @Override public void onSuccess(String message) { complete(message, true); }
                        @Override public void onError(String message) { complete(message, false); }
                    });
                }).show();
    }

    private void openActiveOrder() {
        // Unified Live Order Center is the single entry point for all active services.
        // It refreshes from the server and routes each order to radar/trip safely.
        if (dashboardController != null) dashboardController.openLiveOrderCenter();
        else startActivity(new Intent(this, LiveOrderCenterActivity.class));
    }

    private void buildRecommendationSection() {
        recommendationController =
                new RecommendationSectionController(this);

        content.addView(
                recommendationController.buildView(),
                new LinearLayout.LayoutParams(-1, -2)
        );
        recommendationController.setVisibilityChangedListener(this::updateLocationPopularFallback);
    }

    /** Dashboard 5.4 fallback: lokasi + cuaca aktual + jarak tempat populer. */
    private void buildLocationPopularFallback() {
        locationPopularFallback = new LinearLayout(this);
        locationPopularFallback.setOrientation(LinearLayout.VERTICAL);
        locationPopularFallback.setVisibility(View.GONE);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("Di sekitar Anda", 16, "#102B57", true));
        locationPopularFallback.addView(header);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.setMargins(0, dp(5), 0, dp(6));
        locationPopularFallback.addView(row, rowLp);

        LinearLayout loc = new LinearLayout(this);
        loc.setOrientation(LinearLayout.VERTICAL);
        loc.setGravity(Gravity.CENTER_VERTICAL);
        loc.setPadding(dp(11), dp(6), dp(11), dp(6));
        loc.setBackground(new CustomerHomeBackdrop(true, dp(16)));
        CustomerAppSettings.preserveArtwork(loc);
        TextView locTitle = text(currentLocation, 14, "#FFFFFF", true);
        locTitle.setTag("fallback_location_title");
        loc.addView(locTitle);
        fallbackWeatherText = text("Memuat cuaca…", 12, "#FFFFFF", true);
        LinearLayout.LayoutParams weatherLp = new LinearLayout.LayoutParams(-1, -2);
        weatherLp.setMargins(0, dp(5), 0, dp(2));
        loc.addView(fallbackWeatherText, weatherLp);
        loc.addView(text("Lokasi aktif • ketuk untuk perbarui", 8, "#E8F4FF", false));
        loc.setOnClickListener(v -> loadLocation());
        row.addView(loc, new LinearLayout.LayoutParams(0, -1, 0.43f));

        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(7), 1));

        LinearLayout popular = new LinearLayout(this);
        popular.setOrientation(LinearLayout.VERTICAL);
        popular.setPadding(dp(12), dp(2), dp(10), dp(2));
        popular.setBackground(Shape.roundStroke("#FFFFFF", "#E1EAF4", dp(16), 1));
        fallbackAlfamidiDistance = addPopularPlace(popular, "Alfamidi");
        addNearbyDivider(popular);
        fallbackSpbuDistance = addPopularPlace(popular, "SPBU");
        addNearbyDivider(popular);
        fallbackPasarDistance = addPopularPlace(popular, "Pasar");
        row.addView(popular, new LinearLayout.LayoutParams(0, -2, 0.57f));

        content.addView(locationPopularFallback, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addNearbyDivider(LinearLayout group) {
        View divider = new View(this);
        divider.setBackgroundColor(0xFFDCE5F2);
        group.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private TextView addPopularPlace(LinearLayout parent, String name) {
        LinearLayout item = new LinearLayout(this);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(0, dp(1), 0, dp(1));
        item.addView(text(name, 11, "#123A68", true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView distance = text("— km", 10, "#536681", false);
        LinearLayout.LayoutParams distanceLp = new LinearLayout.LayoutParams(-2, -2);
        distanceLp.setMargins(dp(4), 0, dp(5), 0);
        item.addView(distance, distanceLp);
        item.addView(text("›", 16, "#0B6DD9", true));
        item.setOnClickListener(v -> {
            Intent i = new Intent(this, TransRideActivity.class);
            i.putExtra("focus_destination_search", true);
            i.putExtra("destination_query", name);
            startActivity(i);
        });
        item.setMinimumHeight(dp(28));
        parent.addView(item, new LinearLayout.LayoutParams(-1, -2));
        return distance;
    }

    private void updateLocationPopularFallback() {
        if (locationPopularFallback == null) return;
        boolean promoAvailable = promoCount > 0;
        boolean recommendationAvailable = recommendationController != null && recommendationController.hasContent();
        boolean show = !promoAvailable && !recommendationAvailable;
        locationPopularFallback.setVisibility(show ? View.VISIBLE : View.GONE);
        View title = locationPopularFallback.findViewWithTag("fallback_location_title");
        if (title instanceof TextView) ((TextView) title).setText(currentLocation == null || currentLocation.trim().isEmpty() ? "Lokasi Anda" : currentLocation);
        if (show && !Double.isNaN(fallbackLat)) refreshLocationPopularData(fallbackLat, fallbackLng);
    }

    private void refreshLocationPopularData(double lat, double lng) {
        fallbackLat = lat;
        fallbackLng = lng;
        if (fallbackWeatherText != null) fallbackWeatherText.setText("Memuat cuaca…");
        if (fallbackAlfamidiDistance != null) fallbackAlfamidiDistance.setText("…");
        if (fallbackSpbuDistance != null) fallbackSpbuDistance.setText("…");
        if (fallbackPasarDistance != null) fallbackPasarDistance.setText("…");

        // Cuaca tidak menghambat pencarian tempat. Places berjalan paralel di main thread SDK.
        networkScope.newThread(() -> {
            String weather = loadCompactWeather(lat, lng);
            networkScope.post(uiHandler, () -> {
                if (fallbackWeatherText != null) fallbackWeatherText.setText(weather);
            });
        }).start();

        // 5.6 API Saver: dashboard tidak perlu membakar Places Autocomplete + FetchPlace
        // setiap kali dibuka. Gunakan Geocoder lokal untuk kartu informatif; Places disimpan
        // untuk flow inti pencarian TransRide/TransCar.
        resolvePopularDistanceGeocoderFallback("Alfamidi", lat, lng, fallbackAlfamidiDistance);
        resolvePopularDistanceGeocoderFallback("SPBU", lat, lng, fallbackSpbuDistance);
        resolvePopularDistanceGeocoderFallback("Pasar", lat, lng, fallbackPasarDistance);
    }

    private void ensurePlacesReady() {
        try {
            if (!Places.isInitialized()) {
                String key = getString(R.string.google_maps_key);
                if (key != null && !key.trim().isEmpty())
                    Places.initializeWithNewPlacesApiEnabled(getApplicationContext(), key.trim());
            }
        } catch (Exception ignored) {}
    }

    /**
     * 5.5: gunakan Google Places yang sama dengan pencarian TransRide/TransCar.
     * Origin + bias 12 km membuat hasil benar-benar berpusat pada GPS customer, bukan hasil
     * Geocoder generik yang sebelumnya dapat mengembalikan koordinat sama untuk 3 kategori.
     */
    private void resolvePopularDistanceRealtime(String query, double lat, double lng, TextView target) {
        if (target == null) return;
        try {
            if (!Places.isInitialized()) { resolvePopularDistanceGeocoderFallback(query, lat, lng, target); return; }
            PlacesClient client = Places.createClient(this);
            double radiusKm = 12d;
            double latDelta = radiusKm / 111.32d;
            double cos = Math.cos(Math.toRadians(lat));
            double lngDelta = latDelta / Math.max(0.25d, Math.abs(cos));
            AutocompleteSessionToken token = AutocompleteSessionToken.newInstance();
            FindAutocompletePredictionsRequest req = FindAutocompletePredictionsRequest.builder()
                    .setQuery(query)
                    .setCountries(java.util.Arrays.asList("ID"))
                    .setOrigin(new LatLng(lat, lng))
                    .setLocationBias(RectangularBounds.newInstance(
                            new LatLng(lat-latDelta, lng-lngDelta),
                            new LatLng(lat+latDelta, lng+lngDelta)))
                    .setSessionToken(token).build();
            client.findAutocompletePredictions(req).addOnSuccessListener(r -> {
                if (r.getAutocompletePredictions().isEmpty()) {
                    resolvePopularDistanceGeocoderFallback(query, lat, lng, target); return;
                }
                // Prediction pertama sudah diurutkan dengan origin; fetch koordinat asli Place.
                AutocompletePrediction ap = r.getAutocompletePredictions().get(0);
                FetchPlaceRequest fp = FetchPlaceRequest.builder(ap.getPlaceId(),
                        java.util.Arrays.asList(Place.Field.ID, Place.Field.NAME, Place.Field.LAT_LNG)).build();
                client.fetchPlace(fp).addOnSuccessListener(fr -> {
                    LatLng point = fr.getPlace().getLatLng();
                    if (point == null) { resolvePopularDistanceGeocoderFallback(query, lat, lng, target); return; }
                    float[] d = new float[1];
                    Location.distanceBetween(lat, lng, point.latitude, point.longitude, d);
                    target.setText(formatPopularDistance(d[0]));
                }).addOnFailureListener(e -> resolvePopularDistanceGeocoderFallback(query, lat, lng, target));
            }).addOnFailureListener(e -> resolvePopularDistanceGeocoderFallback(query, lat, lng, target));
        } catch (Exception e) {
            resolvePopularDistanceGeocoderFallback(query, lat, lng, target);
        }
    }

    private String formatPopularDistance(float meters) {
        if (meters < 1000f) return Math.max(1, Math.round(meters)) + " m";
        return String.format(Locale.US, "%.1f km", meters / 1000f);
    }

    private void resolvePopularDistanceGeocoderFallback(String query, double lat, double lng, TextView target) {
        networkScope.newThread(() -> {
            String value = resolvePopularDistance(query, lat, lng);
            networkScope.post(uiHandler, () -> { if (target != null) target.setText(value); });
        }).start();
    }

    private String loadCompactWeather(double lat, double lng) {
        HttpURLConnection conn = null;
        try {
            String u = String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,weather_code,is_day&timezone=auto", lat, lng);
            conn = (HttpURLConnection) new URL(u).openConnection();
            conn.setConnectTimeout(5000); conn.setReadTimeout(5000); conn.setRequestMethod("GET");
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(); String line;
            while ((line = br.readLine()) != null) out.append(line);
            JSONObject cur = new JSONObject(out.toString()).optJSONObject("current");
            if (cur != null) {
                int temp = (int) Math.round(cur.optDouble("temperature_2m", Double.NaN));
                int code = cur.optInt("weather_code", -1);
                boolean day = cur.optInt("is_day", isLocalDaytime() ? 1 : 0) == 1;
                String icon = day ? "☀" : "☾";
                if (code >= 1 && code <= 3) icon = day ? "☀" : "☾";
                else if (code >= 45 && code <= 48) icon = "☁";
                else if (code >= 51 && code <= 67) icon = "☂";
                else if (code >= 71 && code <= 77) icon = "❄";
                else if (code >= 80 && code <= 82) icon = "☂";
                else if (code >= 95) icon = "⚡";
                if (!Double.isNaN(cur.optDouble("temperature_2m", Double.NaN))) return icon + "  " + temp + "°C";
            }
        } catch (Exception ignored) {
        } finally { if (conn != null) conn.disconnect(); }
        return (isLocalDaytime() ? "☀" : "☾") + "  Cuaca lokal";
    }

    private boolean isLocalDaytime() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hour >= 6 && hour < 18;
    }

    private String resolvePopularDistance(String query, double lat, double lng) {
        try {
            Geocoder geocoder = new Geocoder(this, new Locale("id", "ID"));
            String q = query + " dekat " + (currentLocation == null ? "" : currentLocation);
            List<Address> found = geocoder.getFromLocationName(q, 5, lat - 0.12, lng - 0.12, lat + 0.12, lng + 0.12);
            if (found == null || found.isEmpty()) found = geocoder.getFromLocationName(query, 5, lat - 0.12, lng - 0.12, lat + 0.12, lng + 0.12);
            if (found != null && !found.isEmpty()) {
                float best = Float.MAX_VALUE;
                float[] result = new float[1];
                for (Address a : found) {
                    if (!a.hasLatitude() || !a.hasLongitude()) continue;
                    Location.distanceBetween(lat, lng, a.getLatitude(), a.getLongitude(), result);
                    if (result[0] < best) best = result[0];
                }
                if (best < Float.MAX_VALUE) {
                    if (best < 1000f) return Math.max(1, Math.round(best)) + " m";
                    return String.format(Locale.US, "%.1f km", best / 1000f);
                }
            }
        } catch (Exception ignored) {}
        return "— km";
    }

    private View buildBottomNavigation() {
        return CustomerBottomNavigation.build(this, CustomerPageTransition.HOME);
    }

    private void loadInitialLocation() {
        if (!initialLocationPending || !orderStatusVisible || isFinishing() || isDestroyed()) return;
        initialLocationPending = false;
        loadLocation();
    }

    private void loadLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        if (locationText != null) locationText.setText("Mencari lokasi terbaru...");
        if (clusterText != null) clusterText.setText("Cluster: mendeteksi...");
        try {
            TransivaFreshLocation.request(this, new TransivaFreshLocation.Callback() {
                @Override public void onLocation(Location location, boolean fresh) {
                    resolveLocation(location);
                }
                @Override public void onFailure(String message) {
                    if (locationText != null) locationText.setText("Lokasi belum ditemukan");
                    if (clusterText != null) clusterText.setText("Cluster: belum diketahui");
                    new TransivaAlertDialogBuilder(CustomerDashboardActivityScreenCore.this)
                            .setTitle("Lokasi")
                            .setMessage(message)
                            .setNegativeButton("Tutup", null)
                            .setPositiveButton("Pengaturan", (d,w) -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)))
                            .show();
                }
            });
        } catch (SecurityException e) {
            if (locationText != null) locationText.setText("Izin lokasi diperlukan");
        }
    }

    private void resolveLocation(Location location) {
        networkScope.newThread(
                () -> {
                    String result = "Lokasi saya";

                    try {
                        List<Address> addresses =
                                new Geocoder(
                                        this,
                                        new Locale("id", "ID")
                                ).getFromLocation(
                                        location.getLatitude(),
                                        location.getLongitude(),
                                        1
                                );

                        if (
                                addresses != null
                                        && !addresses.isEmpty()
                        ) {
                            Address address =
                                    addresses.get(0);

                            result = first(
                                    address.getSubLocality(),
                                    address.getLocality(),
                                    address.getSubAdminArea(),
                                    "Lokasi saya"
                            );
                        }

                        new SessionManager(this)
                                .saveLastLocation(
                                        String.valueOf(
                                                location.getLatitude()
                                        ),
                                        String.valueOf(
                                                location.getLongitude()
                                        )
                                );

                    } catch (Exception ignored) {
                    }

                    String finalResult = result;

                    networkScope.post(uiHandler, 
                            () -> {
                                currentLocation = finalResult;
                                if (locationText != null) locationText.setText(finalResult);
                                fallbackLat = location.getLatitude();
                                fallbackLng = location.getLongitude();
                                updateLocationPopularFallback();
                                refreshLocationPopularData(fallbackLat, fallbackLng);
                                if (clusterText != null) clusterText.setText("Cluster: sinkronisasi...");
                                networkScope.newThread(() -> {
                                    RegionalClusterResolver.Result area = RegionalClusterResolver.resolve(CustomerDashboardActivityScreenCore.this, location.getLatitude(), location.getLongitude());
                                    networkScope.post(uiHandler, () -> {
                                        if (clusterText != null) {
                                            String prefix = area.regionalName == null || area.regionalName.isEmpty() ? "" : area.regionalName + " • ";
                                            clusterText.setText(prefix + "Cluster " + area.clusterId + " • " + area.clusterName);
                                        }
                                    });
                                }).start();
                                refreshSmartRecommendation();
                            }
                    );
                }
        ).start();
    }

    @Override
    public void showLoading(boolean visible) {
        if (loading != null) {
            loading.setVisibility(
                    visible && !(pullRefresh!=null&&pullRefresh.isRefreshing())
                            ? View.VISIBLE
                            : View.GONE
            );
        }
    }

    @Override
    public void showSection(Section section, DashboardState state, boolean live) {
        if (!hasDashboardSession()) return;
        if (live) {
            DashboardStateCache.put(this, section, state, Integer.toString(userId));
            if (dashboardErrors.remove(section) != null) updateDashboardError();
        }
        switch (section) {
            case BALANCE:
                hasDashboardBalance = true;
                currentBalance = state.balance;
                renderBalance();
                break;
            case ORDER:
                hasDashboardOrder = true;
                JSONObject order = state.activeOrder;
                if (live && verifyStartupOrder) {
                    verifyStartupOrder = false;
                    if (recoverStartupOrder && orderStatusVisible
                            && android.os.SystemClock.elapsedRealtime() <= startupRecoveryUntil) {
                        if (state.recoveryOrder == null) ActiveOrderRecovery.clearLegacy(this);
                        else if (!wasDashboardOrderCanceled(state.recoveryOrder)
                                && ActiveOrderRecovery.open(this, state.recoveryOrder)) {
                            presenter.destroy();
                            return;
                        }
                    }
                    if (initialLocationPending) {
                        uiHandler.removeCallbacks(initialLocation);
                        uiHandler.post(initialLocation);
                    }
                }
                String status = state.activeOrderText;
                // Keep the waiting tile steady while the details of this order are refreshed.
                if (sameDashboardOrder(order, activeOrderJson) && !order.has("smart_waiting")) {
                    org.json.JSONObject waiting = activeOrderJson.optJSONObject("smart_waiting");
                    if (waiting != null && order.optString("status").equals(activeOrderJson.optString("status"))) {
                        try { order = new JSONObject(order.toString()).put("smart_waiting", waiting); }
                        catch (org.json.JSONException ignored) { }
                    }
                }
                if (live && !simpelOrderId.isEmpty() && activeOrderJson!=null
                        && simpelOrderId.equals(activeOrderJson.optString("order_id")) && !sameDashboardOrder(order,activeOrderJson)) {
                    simpelContact="";simpelOrderId="";
                }
                renderDashboardOrder(order, status);
                if (orderHint != null) orderHint.setVisibility(View.GONE);
                break;
            case ORDER_DETAILS:
                if (sameDashboardOrder(state.activeOrder, activeOrderJson)) {
                    renderDashboardOrder(state.activeOrder, state.activeOrderText);
                }
                return;
            case PROMOS:
                renderPromos(state.promos);
                return;
            case REFERRAL:
                renderGrowthState(state);
                if (live && state.referral != null && state.referral.has("wallet_balance")
                        && (!hasDashboardBalance
                        || Math.abs(currentBalance - state.referral.optDouble("wallet_balance", currentBalance)) >= 1d)) {
                    presenter.refreshBalance();
                }
                return;
            default:
                renderGrowthState(state);
                return;
        }
        refreshSmartRecommendation();
    }

    private static boolean sameDashboardOrder(JSONObject firstOrder, JSONObject secondOrder) {
        if (firstOrder == null || secondOrder == null) return false;
        String id = firstOrder.optString("order_id");
        return !id.isEmpty() && id.equals(secondOrder.optString("order_id"))
                && firstOrder.optString("source").equals(secondOrder.optString("source"));
    }

    private boolean wasDashboardOrderCanceled(JSONObject order) {
        return com.transiva.app.customer.data.DashboardStateCache.wasCanceled(
                this, Integer.toString(userId), order);
    }

    private void renderDashboardOrder(JSONObject order, String label) {
        boolean active = order != null && !wasDashboardOrderCanceled(order)
                && !CustomerOrderState.isEnded(order.optString("status")) && isActiveOrderText(label);
        activeOrderJson = active ? order : null;
        currentOrderText = active ? label : "Belum ada pesanan aktif";
        if (dashboardWaiting != null) {
            dashboardWaiting.bind(active ? order.optJSONObject("smart_waiting") : null,
                    active ? order.optString("status") : "");
        }
        if (premiumOrder != null) {
            premiumOrder.bind(activeOrderJson, currentOrderText,
                    active ? "Pantau pesanan Anda  ›" : "Lihat pusat pesanan  ›");
        }
        renderDashboardCancel();
        renderDashboardReceive();
        renderSimpelBooking();
    }

    private void renderGrowthState(DashboardState state) {
        if (state.loyalty != null) {
            JSONObject d = state.loyalty.optJSONObject("data");
            if (d != null) {
                String activeTier = first(d.optString("season_tier"), d.optString("tier"), "BRONZE");
                TierBadgeUi.saveActiveTier(this, activeTier);
                long points=d.optLong("points_balance",d.optLong("points",0));
                if(loyaltyTierText!=null){loyaltyTierText.setText(java.text.NumberFormat.getIntegerInstance(new Locale("id","ID")).format(points));loyaltyTierText.setContentDescription(points+" Poin Transiva");}
                if (loyaltyNextText != null) loyaltyNextText.setText(first(d.optString("card_progress"), d.optString("next_tier_text"), ""));
            }
        }
        if (state.referral != null) {
            String code = first(state.referral.optString("referral_code"), "Ajak teman");
            if (referralCodeText != null) referralCodeText.setText(code);
            if (referralStatText != null) referralStatText.setText(state.referral.optInt("rewarded_count", 0) + " berhasil");
        }
        if (state.bestOffer != null) {
            JSONObject offer = state.bestOffer.optJSONObject("offer");
            if (offer != null) {
                if (offerTitleText != null) offerTitleText.setText("💸 " + first(offer.optString("title"), "Transiva Hemat"));
                if (offerDetailText != null) offerDetailText.setText(first(offer.optString("saving_text"), offer.optString("description"), "Promo terbaik tersedia"));
            }
        }
    }

    @Override
    public void finishRefresh(boolean success) {
        if (pullRefresh != null) pullRefresh.finish(success);
    }

    @Override
    public void showError(Section section, String message) {
        if (!hasDashboardSession() || (section != Section.BALANCE && section != Section.ORDER)) return;
        dashboardErrors.put(section, message);
        updateDashboardError();
        if (section == Section.BALANCE && !hasDashboardBalance) renderBalance();
        if (section == Section.ORDER && !hasDashboardOrder) {
            premiumOrder.bind(null, "Status pesanan belum dimuat", "Lihat pusat pesanan  ›");
        }
    }

    private void updateDashboardError() {
        String balance = dashboardErrors.get(Section.BALANCE);
        String order = dashboardErrors.get(Section.ORDER);
        if (balance == null && order == null) {
            dashboardRetry.setVisibility(View.GONE);
            return;
        }
        boolean stale = (balance != null && hasDashboardBalance) || (order != null && hasDashboardOrder);
        String status = stale ? "Data terakhir masih ditampilkan. " : "";
        String message = balance != null ? balance : order;
        if (balance != null && order != null && !balance.equals(order)) message += " " + order;
        dashboardRetry.setText(status + message + "\nKetuk untuk coba lagi");
        dashboardRetry.setVisibility(View.VISIBLE);
    }

    private boolean hasDashboardSession() {
        return dashboardSession != null && dashboardSession.matches(this)
                && Integer.toString(userId).equals(dashboardSession.account);
    }

    private boolean isActiveOrderText(
            String value
    ) {
        String normalized =
                first(value)
                        .trim()
                        .toLowerCase(
                                Locale.ROOT
                        );

        if (normalized.isEmpty()) {
            return false;
        }

        return !normalized.equals(
                "belum ada pesanan aktif"
        )
                && !normalized.equals(
                "tidak ada pesanan aktif"
        )
                && !normalized.equals(
                "belum ada order aktif"
        )
                && !normalized.equals(
                "tidak ada order aktif"
        )
                && !normalized.equals(
                "no active order"
        );
    }

    private TextView text(
            String value,
            int sp,
            String color,
            boolean bold
    ) {
        TextView view = new TextView(this);

        view.setText(
                value == null ? "" : value
        );

        view.setTextSize(sp);

        view.setTextColor(
                Color.parseColor(color)
        );

        view.setIncludeFontPadding(false);

        if (bold) {
            view.setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
            );
        }

        return view;
    }

    private int drawable(String name) {
        return getResources().getIdentifier(
                name,
                "drawable",
                getPackageName()
        );
    }

    private int dp(int value) {
        return CustomerUiPrimitives.dp(this, value);
    }

    private String rupiah(double amount) {
        return CustomerCommonFormatters.rupiah(amount);
    }

    private String first(String... values) {
        return CustomerCommonFormatters.first(values);
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (
                requestCode == REQ_LOCATION
                        && grantResults.length > 0
                        && grantResults[0]
                        == PackageManager.PERMISSION_GRANTED
        ) {
            loadLocation();

        } else if (requestCode == REQ_LOCATION) {
            if (locationText != null) locationText.setText("Izin ditolak");
        }
    }

}
