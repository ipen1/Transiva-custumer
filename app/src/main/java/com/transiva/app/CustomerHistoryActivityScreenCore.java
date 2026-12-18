package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RatingBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
class CustomerHistoryActivityScreenCore extends CustomerAdaptiveActivity {
    protected CustomerPullRefreshLayout pullRefresh;




    protected final CustomerFeatureRuntimeController featureRuntime = new CustomerFeatureRuntimeController(CustomerRealtimeCoordinator.Role.HISTORY);

    protected static final String BASE_URL =
            "https://transiva.my.id/";

    protected static final int TIMEOUT_MS = 20000;
    protected static final String ACTION_URL = BASE_URL + "server/customer_order_action.php";
    protected static final String DRIVER_REVIEW_URL = BASE_URL + "server/save_driver_review.php";
    protected static final String FOOD_REVIEW_URL = BASE_URL + "server/save_food_review.php";
    protected static final String FOOD_ORDER_REVIEW_URL = BASE_URL + "server/customer_food_order_review.php";

    protected static final String TAB_ACTIVE = "active";
    protected static final String TAB_HISTORY = "history";

    protected CustomerHistoryRepository historyRepository;
    private final CustomerLifecycleNetworkScope barberOrdersNetwork = new CustomerLifecycleNetworkScope();
    private boolean barberLoading;
    private boolean barberLoadFailed;
    private boolean barberLoaded;

    protected final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    protected final List<JSONObject> allOrders =
            new ArrayList<>();

    protected FrameLayout page;
    protected LinearLayout content;
    protected LinearLayout listBox;
    protected LinearLayout serviceChipRow;
    protected LinearLayout tabRow;
    protected ProgressBar progressBar;
    protected EditText searchInput;
    protected TextView summaryTotal;
    protected TextView summaryActive;
    protected TextView summaryDone;
    protected TextView summarySpent;

    protected int userId;
    protected String username = "User";

    protected String selectedTab = TAB_ACTIVE;
    protected String selectedService = "all";
    protected String searchQuery = "";
    protected boolean loading;
    protected boolean activityVisible;
    protected static final long REALTIME_REFRESH_MS = 5000L;
    private final android.content.BroadcastReceiver queueUpdates = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (activityVisible && !loading) loadHistory(true);
        }
    };

    protected final Runnable realtimeRefresh = new Runnable() {
        @Override
        public void run() {
            if (!activityVisible) {
                return;
            }

            if (!loading && listBox != null) {
                loadHistory(true);
            }

            mainHandler.postDelayed(this, CustomerPerformanceManager.pollingBackground(CustomerHistoryActivityScreenCore.this, REALTIME_REFRESH_MS));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        historyRepository = new CustomerHistoryRepository(this, TIMEOUT_MS);

        CustomerWindowPolicy.status(getWindow(), 
                Color.parseColor("#0B7CFF")
        );

        CustomerWindowPolicy.navigation(getWindow(), 
                Color.parseColor("#071426")
        );

        loadSession();
        setContentView(buildScreen());
        CustomerResponsiveUi.apply(this);
        CustomerAppSettings.apply(this);
        loadHistory();
    }

    private void refreshBarberOrders() {
        if (userId <= 0 || barberLoading) return;
        final CustomerTransportSession owner = CustomerTransportSession.capture(this);
        barberLoading = true;
        Runnable failed = () -> barberOrdersNetwork.post(mainHandler, () -> {
            barberLoading = false;
            if (!owner.matches(this) || isFinishing() || isDestroyed()) return;
            barberLoadFailed = true;
            renderOrders();
        });
        barberOrdersNetwork.execute(() -> {
            try {
                JSONObject response = TransivaHttpRepository.getJsonOnce(this,
                        TransBarberProfileActivity.url("customer", 0), 8500, owner);
                JSONArray list = response.optJSONArray("orders");
                if (!response.optBoolean("success") || list == null) { failed.run(); return; }
                List<JSONObject> fresh = CustomerBarberHistory.fromResponse(list);
                barberOrdersNetwork.post(mainHandler, () -> {
                    barberLoading = false;
                    if (!owner.matches(this) || isFinishing() || isDestroyed()) return;
                    boolean changed = !barberLoaded || barberLoadFailed;
                    List<JSONObject> previous = new ArrayList<>();
                    for (JSONObject item : allOrders) if (CustomerBarberHistory.isBarber(item)) previous.add(item);
                    if (!previous.toString().equals(fresh.toString())) changed = true;
                    barberLoaded = true; barberLoadFailed = false;
                    if (changed) {
                        CustomerBarberHistory.replaceBarber(allOrders, fresh);
                        renderOrders();
                    }
                });
            } catch (Exception error) { failed.run(); }
        }, failed);
    }

    @Override
    protected void onResume() {
        super.onResume();
        featureRuntime.onResume();
        CustomerAppSettings.apply(this);
        activityVisible = true;
        refreshBarberOrders();
        androidx.core.content.ContextCompat.registerReceiver(this,queueUpdates,
                new android.content.IntentFilter(TransivaFirebaseService.ACTION_QUEUE_UPDATE),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);

        mainHandler.removeCallbacks(realtimeRefresh);

        String account = Integer.toString(userId);
        for (JSONObject order : allOrders) {
            if (!CustomerBarberHistory.isBarber(order) && CustomerActivityOrderAction.applyConfirmedStatus(this, account, order)) {
                renderOrders();
                break;
            }
        }
        if (!loading && listBox != null) {
            loadHistory(true);
        }

        mainHandler.postDelayed(realtimeRefresh, CustomerPerformanceManager.pollingBackground(this, REALTIME_REFRESH_MS));
    }

    @Override
    protected void onPause() {
        activityVisible = false;
        unregisterReceiver(queueUpdates);
        mainHandler.removeCallbacks(realtimeRefresh);
        featureRuntime.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        barberOrdersNetwork.destroy();
        cancelHistoryRead();
        featureRuntime.destroy();
        activityVisible = false;
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    protected void loadSession() {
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
        page = new FrameLayout(this);

        page.setBackgroundColor(
                Color.parseColor("#F4F7FB")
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

        pullRefresh = new CustomerPullRefreshLayout(this, scroll, () -> loadHistory(true), () -> loading||userId<=0);
        pullRefresh.setTimeoutAction(() -> {cancelHistoryRead();renderOrders();});
        shell.addView(
                pullRefresh,
                new LinearLayout.LayoutParams(-1, 0, 1)
        );

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(
                dp(12),
                dp(10),
                dp(12),
                dp(12)
        );

        scroll.addView(
                content,
                new ScrollView.LayoutParams(-1, -2)
        );

        buildHeader();
        buildSummary();
        buildTabs();
        buildSearch();
        buildServiceFilters();

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams listLp =
                new LinearLayout.LayoutParams(-1, -2);

        listLp.setMargins(
                0,
                dp(12),
                0,
                0
        );

        content.addView(listBox, listLp);

        shell.addView(
                buildBottomNavigation(),
                new LinearLayout.LayoutParams(-1, dp(CustomerCompactPremium.navHeight(this)))
        );

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setVisibility(View.GONE);

        FrameLayout.LayoutParams progressLp =
                new FrameLayout.LayoutParams(
                        dp(44),
                        dp(44)
                );

        progressLp.gravity = Gravity.CENTER;

        page.addView(progressBar, progressLp);

        renderOrders();

        return page;
    }

    protected void buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = text(
                "Aktivitas",
                22,
                "#142C48",
                true
        );

        LinearLayout titleBox =
                new LinearLayout(this);

        titleBox.setOrientation(
                LinearLayout.VERTICAL
        );

        titleBox.addView(title);

        titleBox.addView(
                text(
                        "Pantau semua pesanan Transiva",
                        11,
                        "#596C83",
                        false
                )
        );

        row.addView(
                titleBox,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        TextView refresh = text(
                "↻",
                22,
                "#0B7CFF",
                true
        );

        refresh.setGravity(Gravity.CENTER);
        refresh.setContentDescription("Muat ulang");
        refresh.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DCE8F6",
                        12,
                        1
                )
        );

        refresh.setOnClickListener(
                view -> { if(pullRefresh!=null)pullRefresh.requestRefresh(); else loadHistory(); }
        );

        row.addView(
                refresh,
                new LinearLayout.LayoutParams(
                        dp(44),
                        dp(44)
                )
        );

        content.addView(row);
    }

    protected void buildSummary() {
        LinearLayout card =
                new LinearLayout(this);

        card.setOrientation(
                LinearLayout.VERTICAL
        );

        card.setPadding(
                dp(12),
                dp(10),
                dp(12),
                dp(10)
        );

        card.setBackground(
                gradient(
                        "#123F91",
                        "#186BC6",
                        14
                )
        );

        card.setElevation(dp(1));

        LinearLayout.LayoutParams cardLp =
                new LinearLayout.LayoutParams(-1, -2);

        cardLp.setMargins(
                0,
                dp(8),
                0,
                dp(8)
        );

        content.addView(card, cardLp);

        card.addView(
                text(
                        "Aktivitas Anda",
                        13,
                        "#EAF5FF",
                        true
                )
        );

        TextView greeting = text(
                "Ringkasan pesanan",
                15,
                "#FFFFFF",
                true
        );

        LinearLayout.LayoutParams greetingLp =
                new LinearLayout.LayoutParams(-1, -2);

        greetingLp.setMargins(
                0,
                dp(2),
                0,
                dp(12)
        );

        // Keep summary compact; greeting is redundant with dashboard.

        LinearLayout stats =
                new LinearLayout(this);

        stats.setOrientation(
                LinearLayout.HORIZONTAL
        );

        summaryTotal = summaryMetric(
                stats,
                "0",
                "Total"
        );

        summaryActive = summaryMetric(
                stats,
                "0",
                "Berjalan"
        );

        summaryDone = summaryMetric(
                stats,
                "0",
                "Selesai"
        );

        summarySpent = summaryMetric(
                stats,
                "Rp0",
                "Pengeluaran"
        );

        card.addView(stats);
    }

    protected TextView summaryMetric(
            LinearLayout parent,
            String value,
            String label
    ) {
        LinearLayout item =
                new LinearLayout(this);

        item.setOrientation(
                LinearLayout.VERTICAL
        );

        item.setGravity(Gravity.CENTER);

        TextView number = text(
                value,
                15,
                "#FFFFFF",
                true
        );

        number.setGravity(Gravity.CENTER);
        number.setSingleLine(true);

        TextView caption = text(
                label,
                9,
                "#DDEFFF",
                false
        );

        caption.setGravity(Gravity.CENTER);

        item.addView(number);
        item.addView(caption);

        parent.addView(
                item,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        return number;
    }



    protected void buildTabs() {
        tabRow = new LinearLayout(this);
        tabRow.setOrientation(
                LinearLayout.HORIZONTAL
        );

        tabRow.setPadding(
                dp(3),
                dp(3),
                dp(3),
                dp(3)
        );

        tabRow.setBackground(
                round(
                        "#EAF1FA",
                        12
                )
        );

        content.addView(
                tabRow,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(CustomerCompactPremium.controlHeight(this))
                )
        );

        rebuildTabs();
    }

    protected void rebuildTabs() {
        tabRow.removeAllViews();

        Button active = tabButton(
                "Sedang Berjalan",
                TAB_ACTIVE.equals(selectedTab)
        );

        Button history = tabButton(
                "Riwayat",
                TAB_HISTORY.equals(selectedTab)
        );

        active.setOnClickListener(view -> {
            if (TAB_ACTIVE.equals(selectedTab)) return;
            selectedTab = TAB_ACTIVE;
            cancelHistoryRead();
            rebuildTabs();
            loadHistory(false);
        });

        history.setOnClickListener(view -> {
            if (TAB_HISTORY.equals(selectedTab)) return;
            selectedTab = TAB_HISTORY;
            cancelHistoryRead();
            rebuildTabs();
            loadHistory(false);
        });

        tabRow.addView(
                active,
                new LinearLayout.LayoutParams(
                        0,
                        -1,
                        1
                )
        );

        LinearLayout.LayoutParams historyLp =
                new LinearLayout.LayoutParams(
                        0,
                        -1,
                        1
                );

        historyLp.setMargins(
                dp(4),
                0,
                0,
                0
        );

        tabRow.addView(history, historyLp);
    }

    protected Button tabButton(
            String label,
            boolean active
    ) {
        Button button = new Button(this);

        button.setText(label);
        button.setAllCaps(false);
        button.setMinHeight(0); button.setMinimumHeight(0); button.setPadding(dp(4),0,dp(4),0);
        button.setTextSize(12);

        button.setTextColor(
                Color.parseColor(
                        active
                                ? "#FFFFFF"
                                : "#64748B"
                )
        );

        button.setTypeface(
                Typeface.DEFAULT,
                active
                        ? Typeface.BOLD
                        : Typeface.NORMAL
        );

        button.setBackground(
                active
                        ? gradient("#124CB1", "#1477D1", 9)
                        : round("#EAF1FA", 9)
        );

        if (active) {
            button.setElevation(0);
        }

        return button;
    }

    protected void buildSearch() {
        searchInput = new EditText(this);

        searchInput.setHint(
                "Cari order, driver, merchant..."
        );

        searchInput.setSingleLine(true);
        searchInput.setTextSize(12);

        searchInput.setTextColor(
                Color.parseColor("#0F172A")
        );

        searchInput.setHintTextColor(
                Color.parseColor("#94A3B8")
        );

        searchInput.setPadding(
                dp(8),
                0,
                dp(8),
                0
        );

        searchInput.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DCE8F6",
                        15,
                        1
                )
        );

        searchInput.setImeOptions(
                EditorInfo.IME_ACTION_SEARCH
        );

        searchInput.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            CharSequence sequence,
                            int start,
                            int count,
                            int after
                    ) {
                    }

                    @Override
                    public void onTextChanged(
                            CharSequence sequence,
                            int start,
                            int before,
                            int count
                    ) {
                        searchQuery =
                                sequence == null
                                        ? ""
                                        : sequence
                                        .toString()
                                        .trim()
                                        .toLowerCase(
                                                Locale.ROOT
                                        );

                        renderOrders();
                    }

                    @Override
                    public void afterTextChanged(
                            Editable editable
                    ) {
                    }
                }
        );

        LinearLayout.LayoutParams searchLp =
                new LinearLayout.LayoutParams(
                        -1,
                        dp(CustomerCompactPremium.controlHeight(this))
                );

        searchLp.setMargins(
                0,
                dp(8),
                0,
                dp(10)
        );

        content.addView(searchInput, searchLp);
    }

    private HorizontalScrollView serviceFilterScroll;
    private String serviceFilterOrder = "";
    private java.util.Map<String, Integer> serviceTabCounts = new java.util.HashMap<>();
    private java.util.Map<String, Integer> serviceRunningCounts = new java.util.HashMap<>();

    protected void buildServiceFilters() {
        HorizontalScrollView scroll =
                new HorizontalScrollView(this);

        serviceFilterScroll = scroll;
        scroll.setHorizontalScrollBarEnabled(
                false
        );

        scroll.setClipToPadding(false);

        serviceChipRow =
                new LinearLayout(this);

        serviceChipRow.setOrientation(
                LinearLayout.HORIZONTAL
        );

        scroll.addView(
                serviceChipRow,
                new HorizontalScrollView.LayoutParams(
                        -2,
                        -2
                )
        );

        content.addView(
                scroll,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(42)
                )
        );

        rebuildServiceFilters();
    }

    protected void rebuildServiceFilters() {
        if (serviceChipRow == null) return;
        boolean active = TAB_ACTIVE.equals(selectedTab);
        serviceTabCounts = CustomerHistoryPolicy.serviceCounts(allOrders, active);
        serviceRunningCounts = active ? serviceTabCounts : CustomerHistoryPolicy.serviceCounts(allOrders, true);
        serviceChipRow.removeAllViews();
        addServiceChip("Semua", "all");
        java.util.List<String> keys = CustomerHistoryPolicy.orderedServiceKeys(serviceTabCounts);
        String signature = selectedTab + keys.toString() + serviceTabCounts.toString();
        if (!signature.equals(serviceFilterOrder) && serviceFilterScroll != null) {
            serviceFilterOrder = signature;
            serviceFilterScroll.post(() -> serviceFilterScroll.smoothScrollTo(0, 0));
        }
        for (String key : keys) {
            if ((key.equals("tour") || key.equals("laundry") || key.equals("other"))
                    && CustomerHistoryPolicy.count(serviceTabCounts, key) == 0
                    && !key.equals(selectedService)) continue;
            addServiceChip(CustomerHistoryPolicy.serviceLabel(key), key);
        }
    }

    protected void addServiceChip(
            String label,
            String value
    ) {
        boolean selected = value.equals(selectedService);
        int count = CustomerHistoryPolicy.count(serviceTabCounts, value);
        int running = CustomerHistoryPolicy.count(serviceRunningCounts, value);
        boolean live = running > 0;
        String caption = label + (count > 0 ? " · " + count : "") + (live ? "  ●" : "");
        TextView chip = text(
                caption,
                10,
                selected
                        ? "#FFFFFF"
                        : (live ? "#087C63" : "#52647A"),
                selected || live
        );

        chip.setGravity(Gravity.CENTER);

        chip.setPadding(
                dp(10),
                dp(5),
                dp(10),
                dp(5)
        );

        chip.setBackground(
                selected
                        ? round("#0B7CFF", 15)
                        : roundStroke(
                                live ? "#E6FAF2" : "#FFFFFF",
                                live ? "#9CDECA" : "#DCE8F6",
                                15,
                                1
                        )
        );
        chip.setContentDescription(label + ", " + count + " pesanan di tab ini, " + running + " sedang berjalan");

        chip.setOnClickListener(view -> {
            selectedService = value;
            renderOrders();
        });

        LinearLayout.LayoutParams chipLp =
                new LinearLayout.LayoutParams(
                        -2,
                        dp(36)
                );

        chipLp.setMargins(
                0,
                0,
                dp(5),
                0
        );

        serviceChipRow.addView(chip, chipLp);
    }

    protected void updateSummary() {
        int total = allOrders.size();
        int active = 0;
        int done = 0;
        double spent = 0;

        for (JSONObject order : allOrders) {
            String status = normalizedStatus(
                    order.optString("status")
            );

            if (isActiveStatus(status)) {
                active++;
            }

            if (isCompletedStatus(status)) {
                done++;
                spent += CustomerHistoryFormatter.orderPrice(order);
            }
        }

        summaryTotal.setText(
                String.valueOf(total)
        );

        summaryActive.setText(
                String.valueOf(active)
        );

        summaryDone.setText(
                String.valueOf(done)
        );

        summarySpent.setText(
                CustomerHistoryFormatter.compactRupiah(spent)
        );
    }

    protected void renderOrders() {
        if (listBox == null) {
            return;
        }

        String account = Integer.toString(userId);
        for (JSONObject order : allOrders) if (!CustomerBarberHistory.isBarber(order)) CustomerActivityOrderAction.applyConfirmedStatus(this, account, order);
        listBox.removeAllViews();
        updateSummary();
        rebuildServiceFilters();

        if (barberLoadFailed && ("all".equals(selectedService) || "barber".equals(selectedService))) {
            TextView retry = text("TransBarber belum diperbarui · Coba lagi ›", 11, "#1453C4", true);
            retry.setGravity(Gravity.CENTER_VERTICAL);
            retry.setMinHeight(dp(44));
            retry.setPadding(dp(10),0,dp(10),0);
            retry.setBackground(roundStroke("#EDF5FF","#D8E7F8",10,1));
            retry.setOnClickListener(v -> refreshBarberOrders());
            listBox.addView(retry);
        }

        if (TAB_HISTORY.equals(selectedTab) && "all".equals(selectedService)) {
            Button reports = outlineButton("Konfirmasi Perjalanan");
            reports.setOnClickListener(view -> CustomerOfflineOrderReports.open(this));
            listBox.addView(reports, new LinearLayout.LayoutParams(-1, dp(46)));
        }

        if ((loading || (barberLoading && !barberLoaded)) && allOrders.isEmpty()) {
            addInfoState(
                    "Memuat aktivitas...",
                    "Data pesanan sedang diperbarui."
            );
            return;
        }

        if (TAB_HISTORY.equals(selectedTab)) {
            Button dates = outlineButton(historyDate.isEmpty() ? "Filter tanggal" : "Tanggal · " + historyDate);
            dates.setOnClickListener(view -> filterHistoryByDate());
            listBox.addView(dates, new LinearLayout.LayoutParams(-1, dp(48)));
        }
        List<JSONObject> filtered = filteredOrders();

        if (filtered.isEmpty()) {
            if (TAB_ACTIVE.equals(selectedTab)) {
                addEmptyState(
                        "Belum ada aktivitas berjalan",
                        "Pesan layanan Transiva dan pantau prosesnya di sini.",
                        "Pesan Sekarang",
                        () -> startActivity(
                                new Intent(
                                        this,
                                        CustomerDashboardActivity.class
                                )
                        )
                );
            } else {
                addEmptyState(
                        nextHistoryPage.isEmpty() ? "Riwayat belum tersedia" : "Belum ada hasil di riwayat yang dimuat",
                        "Pesanan yang selesai atau dibatalkan akan tampil di sini.",
                        "Kembali ke Beranda",
                        () -> startActivity(
                                new Intent(
                                        this,
                                        CustomerDashboardActivity.class
                                )
                        )
                );
            }

            addOlderHistoryAction();
            return;
        }

        TextView section = text(
                TAB_ACTIVE.equals(selectedTab)
                        ? "Pesanan berjalan"
                        : "Riwayat pesanan",
                15,
                "#142C48",
                true
        );

        LinearLayout.LayoutParams sectionLp =
                new LinearLayout.LayoutParams(-1, -2);

        sectionLp.setMargins(
                0,
                0,
                0,
                dp(9)
        );

        listBox.addView(section, sectionLp);

        for (JSONObject order : filtered) {
            listBox.addView(
                    buildOrderCard(order)
            );
        }
        addOlderHistoryAction();
    }

    private void filterHistoryByDate() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        android.app.DatePickerDialog picker = new android.app.DatePickerDialog(this, (view, y, m, d) -> {
            historyDate = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d);
            renderOrders();
        }, now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH), now.get(java.util.Calendar.DAY_OF_MONTH));
        picker.getDatePicker().setMaxDate(now.getTimeInMillis());
        picker.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Semua tanggal", (dialog, which) -> {
            historyDate = "";
            renderOrders();
        });
        picker.show();
    }

    protected List<JSONObject> filteredOrders() {
        List<JSONObject> result =
                new ArrayList<>();

        for (JSONObject order : allOrders) {
            String status = normalizedStatus(
                    order.optString("status")
            );

            boolean tabMatch =
                    TAB_ACTIVE.equals(selectedTab)
                            ? isActiveStatus(status)
                            : !isActiveStatus(status);

            if (!tabMatch) {
                continue;
            }

            if (!serviceMatches(order)) {
                continue;
            }

            if (!queryMatches(order)) continue;
            if (TAB_HISTORY.equals(selectedTab) && !historyDate.isEmpty()
                    && !order.optString("created_at").startsWith(historyDate)) continue;

            result.add(order);
        }

        return result;
    }

    protected boolean serviceMatches(
            JSONObject order
    ) {
        if ("all".equals(selectedService)) {
            return true;
        }

        return selectedService.equals(CustomerHistoryPolicy.serviceKey(order));
    }



    protected boolean queryMatches(
            JSONObject order
    ) {
        if (searchQuery.isEmpty()) {
            return true;
        }

        String haystack =
                (
                        first(
                                order.optString("order_id"),
                                order.optString("id"),
                                ""
                        )
                                + " "
                                + serviceName(order)
                                + " " + order.optString("package_name")
                                + " "
                                + order.optString("driver")
                                + " "
                                + order.optString(
                                "driver_username"
                        )
                                + " "
                                + order.optString(
                                "restaurant_name"
                        )
                                + " "
                                + order.optString(
                                "merchant_name"
                        )
                                + " "
                                + order.optString(
                                "wisata_name"
                        )
                                + " "
                                + order.optString(
                                "pickup_address"
                        )
                                + " "
                                + order.optString(
                                "delivery_address"
                        )
                )
                        .toLowerCase(Locale.ROOT);

        return haystack.contains(searchQuery);
    }



    protected View buildOrderCard(
            JSONObject order
    ) {
        LinearLayout card =
                new LinearLayout(this);

        card.setOrientation(
                LinearLayout.VERTICAL
        );

        card.setPadding(
                dp(11),
                dp(9),
                dp(11),
                dp(9)
        );

        card.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DFE7F1",
                        14,
                        1
                )
        );

        card.setElevation(dp(1));

        LinearLayout.LayoutParams cardLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        cardLp.setMargins(
                0,
                0,
                0,
                dp(6)
        );

        card.setLayoutParams(cardLp);

        LinearLayout top =
                new LinearLayout(this);

        top.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconFrame =
                new FrameLayout(this);

        iconFrame.setBackground(
                round(
                        serviceSoftColor(order),
                        14
                )
        );

        ImageView icon = new ImageView(this);

        int iconResource =
                serviceDrawable(order);

        if (iconResource != 0) {
            icon.setImageResource(iconResource);
        }

        icon.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        FrameLayout.LayoutParams iconLp =
                new FrameLayout.LayoutParams(
                        dp(32),
                        dp(32)
                );

        iconLp.gravity = Gravity.CENTER;

        iconFrame.addView(icon, iconLp);

        top.addView(
                iconFrame,
                new LinearLayout.LayoutParams(
                        dp(44),
                        dp(44)
                )
        );

        LinearLayout titleBox =
                new LinearLayout(this);

        titleBox.setOrientation(
                LinearLayout.VERTICAL
        );

        titleBox.setPadding(
                dp(6),
                0,
                dp(6),
                0
        );

        titleBox.addView(
                text(
                        serviceName(order),
                        14,
                        "#0F3C75",
                        true
                )
        );

        titleBox.addView(
                text(
                        "Order #"
                                + first(
                                order.optString(
                                        "order_id"
                                ),
                                order.optString("id"),
                                "-"
                        ),
                        9,
                        "#657A91",
                        false
                )
        );

        top.addView(
                titleBox,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        String status =
                normalizedStatus(
                        order.optString("status")
                );

        boolean barber = CustomerBarberHistory.isBarber(order);
        String displayStatus=barber ? status : OrderStatusPresentation.displayStatus(order);
        TextView badge = text(
                barber ? TransBarberProfileActivity.status(status) : OrderStatusPresentation.label(displayStatus,serviceType(order)),
                9,
                barber && CustomerHistoryPolicy.isCanceled(status) ? "#B54147" : statusTextColor(displayStatus),
                true
        );

        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(10);
        badge.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);

        badge.setPadding(
                dp(9),
                dp(5),
                dp(9),
                dp(5)
        );

        badge.setBackground(
                round(
                        barber && CustomerHistoryPolicy.isCanceled(status) ? "#FFF1F2" : statusBackground(displayStatus),
                        13
                )
        );

        card.addView(top);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-1, -2);
        badgeLp.topMargin = dp(6); card.addView(badge, badgeLp);



        String mainLine = orderMainLine(order);

        if (!mainLine.isEmpty()) {
            TextView route = text(
                    mainLine,
                    12,
                    "#26384D",
                    true
            );

            route.setMaxLines(2);

            LinearLayout.LayoutParams routeLp =
                    new LinearLayout.LayoutParams(
                            -1,
                            -2
                    );

            routeLp.setMargins(
                    0,
                    dp(6),
                    0,
                    0
            );

            card.addView(route, routeLp);
        }

        java.util.List<String> richSummary = barber ? java.util.Collections.emptyList() : CustomerOrderRichFormatter.compactLines(order);
        if (!richSummary.isEmpty()) {
            LinearLayout detailSummary = new LinearLayout(this);
            detailSummary.setOrientation(LinearLayout.VERTICAL);
            detailSummary.setPadding(dp(11), dp(9), dp(11), dp(9));
            detailSummary.setBackground(roundStroke("#F8FBFF", "#DFEAF6", 12, 1));
            for (String line : richSummary) {
                if (line == null || line.trim().isEmpty()) continue;
                TextView detailLine = text(line, 10, "#50657A", false);
                detailLine.setPadding(0, dp(2), 0, dp(2));
                detailSummary.addView(detailLine);
            }
            LinearLayout.LayoutParams richLp = new LinearLayout.LayoutParams(-1, -2);
            richLp.setMargins(0, dp(8), 0, 0);
            card.addView(detailSummary, richLp);
        }

        String progress = barber ? "" : progressDescription(order);

        if (!progress.isEmpty()) {
            LinearLayout progressRow =
                    new LinearLayout(this);

            progressRow.setGravity(
                    Gravity.CENTER_VERTICAL
            );

            View dot = new View(this);

            dot.setBackground(
                    round(
                            statusDotColor(displayStatus),
                            4
                    )
            );

            progressRow.addView(
                    dot,
                    new LinearLayout.LayoutParams(
                            dp(8),
                            dp(8)
                    )
            );

            TextView progressText = text(
                    progress,
                    11,
                    "#64748B",
                    false
            );

            LinearLayout.LayoutParams progressTextLp =
                    new LinearLayout.LayoutParams(
                            0,
                            -2,
                            1
                    );

            progressTextLp.setMargins(
                    dp(7),
                    0,
                    0,
                    0
            );

            progressRow.addView(
                    progressText,
                    progressTextLp
            );

            LinearLayout.LayoutParams progressLp =
                    new LinearLayout.LayoutParams(
                            -1,
                            -2
                    );

            progressLp.setMargins(
                    0,
                    dp(7),
                    0,
                    0
            );

            card.addView(progressRow, progressLp);
        }

        LinearLayout meta =
                new LinearLayout(this);

        meta.setGravity(Gravity.CENTER_VERTICAL);

        TextView time = text(
                CustomerHistoryFormatter.displayDate(order),
                10,
                "#657A91",
                false
        );

        meta.addView(
                time,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        double price = CustomerHistoryFormatter.orderPrice(order);

        TextView total = text(
                price > 0
                        ? CustomerHistoryFormatter.rupiah(price)
                        : "-",
                13,
                "#142C48",
                true
        );

        meta.addView(total);

        LinearLayout.LayoutParams metaLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        metaLp.setMargins(
                0,
                dp(6),
                0,
                0
        );

        card.addView(meta, metaLp);

        if (!barber && isCompletedStatus(status) && supportsActivityRating(order)) {
            card.addView(buildRatingStatus(order), ratingStatusLayoutParams());
        }

        LinearLayout actions =
                new LinearLayout(this);

        actions.setOrientation(
                LinearLayout.HORIZONTAL
        );

        actions.setPadding(
                0,
                dp(11),
                0,
                0
        );

        Button detail = outlineButton("floating_queued".equals(displayStatus)
                ? "Lihat antrean" : "Lihat Detail");

        detail.setOnClickListener(
                view -> showOrderDetail(order)
        );

        actions.addView(
                detail,
                new LinearLayout.LayoutParams(
                        0,
                        dp(42),
                        1
                )
        );

        // Barber has its own state machine and API; never call trip/driver mutations.
        if (barber) {
            long scheduled = order.optLong("scheduled_epoch");
            if (scheduled > 0) {
                card.addView(text(("pending".equals(status) ? "Usulan · " : "Jadwal · ")
                        + TransBarberProfileActivity.scheduleLabel(scheduled),12,"#31547D",true));
            }
            if ("finished".equals(status) && order.optInt("rating") > 0) {
                card.addView(text("★ " + order.optInt("rating") + "/5 · Sudah dinilai", 11, "#956A16", true));
            }
            Button chat = primaryButton("Chat Barber");
            chat.setOnClickListener(v -> openBarberOrder(order, true));
            LinearLayout.LayoutParams chatLp = new LinearLayout.LayoutParams(0,dp(44),1);
            chatLp.leftMargin = dp(6); actions.addView(chat,chatLp);
            card.addView(actions);
            if (!isActiveStatus(status) && order.optInt("restaurant_id") > 0) {
                Button repeat = outlineButton("Pesan Lagi");
                repeat.setOnClickListener(v -> CustomerMerchantShortcut.openBarber(this, order.optInt("restaurant_id")));
                LinearLayout.LayoutParams repeatLp = new LinearLayout.LayoutParams(-1,dp(44));
                repeatLp.topMargin = dp(6); card.addView(repeat,repeatLp);
            }
            return card;
        }
        SmartWaitingTextView waiting=new SmartWaitingTextView(this); waiting.bind(order.optJSONObject("smart_waiting"),order.optString("status")); card.addView(waiting);
        String proposalSummary=CustomerOrderChangeState.summary(order);
        if(!proposalSummary.isEmpty()) {
            TextView proposal=new TextView(this); proposal.setText(proposalSummary); proposal.setTextSize(14); proposal.setTextColor(Color.parseColor("#0B477D")); proposal.setPadding(dp(6),dp(6),dp(6),dp(6)); card.addView(proposal);
            if(CustomerOrderChangeState.pending(order)) {
                LinearLayout decisions=new LinearLayout(this);
                Button accept=primaryButton("Terima"); accept.setOnClickListener(v -> sendProposalDecision(order,"approve_price"));
                Button reject=dangerButton("Tolak"); reject.setOnClickListener(v -> sendProposalDecision(order,"reject_price"));
                decisions.addView(accept,new LinearLayout.LayoutParams(0,dp(44),1));
                LinearLayout.LayoutParams rejectLp=new LinearLayout.LayoutParams(0,dp(44),1); rejectLp.setMargins(dp(8),0,0,0);
                decisions.addView(reject,rejectLp); card.addView(decisions);

            }
        }
        if (isActiveStatus(status)) {
            boolean customerReceived = order.optInt("customer_received", 0) == 1;
            String normalizedStatus = normalized(status).trim();
            boolean showReceive = "arrived_delivery".equals(normalizedStatus)
                    && CustomerOrderChangeState.canReceive(order)
                    && supportsReceiveButton(order);

            // Tombol utama tetap menampilkan Lacak. Tombol konfirmasi tidak boleh
            // menggantikan tombol Lacak ketika driver telah tiba di pengantaran.
            if (canTrackOrder(status)) {
                Button track = primaryButton("Lacak");

                track.setOnClickListener(
                        view -> openActiveOrder(order)
                );

                LinearLayout.LayoutParams trackLp =
                        new LinearLayout.LayoutParams(
                                0,
                                dp(42),
                                1
                        );

                trackLp.setMargins(
                        dp(8),
                        0,
                        0,
                        0
                );

                actions.addView(track, trackLp);
            }
            boolean foodRequest = CustomerActivityOrderAction.mayRequestFoodCancellation(order);
            String cancelState = CustomerActivityOrderAction.foodCancellationState(order);
            if ((foodRequest && cancelState.isEmpty()) ||
                    (!foodRequest && !canTrackOrder(status) && canCustomerCancel(status))) {
                Button cancel = dangerButton(foodRequest ? "Ajukan batal" : "Batalkan");

                cancel.setOnClickListener(
                        view -> confirmCancelOrder(order)
                );

                LinearLayout.LayoutParams cancelLp =
                        new LinearLayout.LayoutParams(
                                0,
                                dp(42),
                                1
                        );

                cancelLp.setMargins(
                        dp(8),
                        0,
                        0,
                        0
                );

                actions.addView(cancel, cancelLp);
            }

            if (foodRequest && ("pending".equals(cancelState) || "declined".equals(cancelState))) {
                TextView notice = new TextView(this);
                notice.setText("pending".equals(cancelState)
                        ? "Pengajuan batal dikirim · Menunggu keputusan toko"
                        : "Pengajuan batal ditolak toko · Pesanan dilanjutkan");
                notice.setPadding(dp(8), dp(8), dp(8), dp(8));
                card.addView(notice);
            }

            if (showReceive) {
                Button receive = primaryButton("Terima Pesanan");

                receive.setOnClickListener(
                        view -> confirmReceivedFromActivity(order)
                );

                LinearLayout.LayoutParams receiveLp =
                        new LinearLayout.LayoutParams(
                                -1,
                                dp(44)
                        );

                receiveLp.setMargins(
                        0,
                        dp(9),
                        0,
                        0
                );

                card.addView(receive, receiveLp);
            }
        } else {
            if (isCompletedStatus(status) && supportsActivityRating(order) && (isFoodOrder(order) || order.optInt("rating", 0) <= 0)) {
                Button rate = primaryButton(isFoodOrder(order) ? "Nilai Pesanan" : "Nilai Driver");
                rate.setOnClickListener(view -> showActivityReviewDialog(order));
                LinearLayout.LayoutParams rateLp = new LinearLayout.LayoutParams(0, dp(42), 1);
                rateLp.setMargins(dp(8), 0, 0, 0);
                actions.addView(rate, rateLp);
            }

            Button repeat =
                    primaryButton("Pesan Lagi");

            repeat.setOnClickListener(
                    view -> openRepeat(order)
            );

            LinearLayout.LayoutParams repeatLp =
                    new LinearLayout.LayoutParams(
                            0,
                            dp(42),
                            1
                    );

            repeatLp.setMargins(
                    dp(8),
                    0,
                    0,
                    0
            );

            actions.addView(repeat, repeatLp);
        }

        card.addView(actions);

        return card;
    }



    protected LinearLayout.LayoutParams ratingStatusLayoutParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(10), 0, 0);
        return lp;
    }

    protected View buildRatingStatus(JSONObject order) {
        int rating = order.optInt("rating", 0);
        boolean food = isFoodOrder(order);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(11), dp(8), dp(11), dp(8));

        if (food) {
            box.setBackground(roundStroke("#EFF6FF", "#BFDBFE", 13, 1));
            TextView label = text("Nilai merchant, menu yang dipesan, dan pelayanan driver", 10, "#1D4ED8", true);
            box.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            TextView hint = text("Buka", 10, "#0B7CFF", true);
            hint.setOnClickListener(view -> showFoodOrderReviewDialog(order));
            box.addView(hint);
        } else if (rating > 0) {
            box.setBackground(roundStroke("#F0FDF4", "#BBF7D0", 13, 1));
            String prefix = "Driver sudah dinilai  ";
            TextView label = text("", 10, "#15803D", true);
            label.setText(DriverRatingStars.styled(label, prefix + starText(rating),
                    prefix.length(), Math.min(5, rating)));
            box.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            box.setBackground(roundStroke("#FFF7ED", "#FED7AA", 13, 1));
            TextView label = text("Driver belum dinilai", 10, "#C2410C", true);
            box.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            TextView hint = text("Beri rating", 10, "#0B7CFF", true);
            hint.setOnClickListener(view -> showActivityReviewDialog(order));
            box.addView(hint);
        }
        return box;
    }

    protected String starText(int rating) {
        int safe = Math.max(1, Math.min(5, rating));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < safe; i++) out.append("★");
        for (int i = safe; i < 5; i++) out.append("☆");
        return out.toString();
    }

    protected boolean supportsActivityRating(JSONObject order) {
        String type = serviceType(order);
        return type.contains("food")
                || type.contains("ride")
                || type.contains("bike")
                || type.contains("car")
                || type.contains("mobil")
                || type.contains("pickup");
    }

    protected boolean isFoodOrder(JSONObject order) {
        return serviceType(order).contains("food");
    }

    protected void showActivityReviewDialog(JSONObject order) {
        if (isFoodOrder(order)) {
            showFoodOrderReviewDialog(order);
            return;
        }
        if (order.optInt("rating", 0) > 0) {
            toast(isFoodOrder(order) ? "Makanan sudah pernah dinilai." : "Driver sudah pernah dinilai.");
            return;
        }

        boolean food = isFoodOrder(order);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);

        TextView prompt = text(
                food
                        ? "Bagaimana makanan dan pelayanan " + first(order.optString("restaurant_name"), order.optString("pickup_address"), "merchant") + "?"
                        : "Bagaimana pelayanan " + first(order.optString("driver_name"), order.optString("driver"), "driver") + "?",
                14,
                "#142C48",
                true
        );
        box.addView(prompt);

        RatingBar stars = new RatingBar(this, null, android.R.attr.ratingBarStyle);
        stars.setNumStars(5);
        stars.setStepSize(1f);
        stars.setRating(5f);
        DriverRatingStars.tint(stars);
        LinearLayout.LayoutParams starsLp = new LinearLayout.LayoutParams(-2, -2);
        starsLp.setMargins(0, dp(6), 0, 0);
        box.addView(stars, starsLp);

        EditText review = new EditText(this);
        review.setHint(food ? "Tulis ulasan makanan (opsional)" : "Tulis ulasan driver (opsional)");
        review.setMinLines(2);
        review.setMaxLines(4);
        review.setMaxWidth(dp(320));
        box.addView(review, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new TransivaAlertDialogBuilder(this)
                .setTitle(food ? "Beri Rating Makanan" : "Beri Rating Driver")
                .setView(box)
                .setNegativeButton("Nanti", null)
                .setPositiveButton("Kirim", null)
                .create();

        dialog.setOnShowListener(ignore -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int rating = Math.max(1, Math.min(5, Math.round(stars.getRating())));
            submitActivityReview(order, rating, review.getText().toString().trim(), dialog);
        }));
        dialog.show();
    }


    protected void showFoodOrderReviewDialog(JSONObject order) {
        if (loading) return;
        loading = true;
        progressBar.setVisibility(View.VISIBLE);
        featureRuntime.execute(() -> {
            try {
                String endpoint = FOOD_ORDER_REVIEW_URL
                        + "?id=" + order.optInt("id", 0)
                        + "&order_id=" + Uri.encode(first(order.optString("order_id"), ""))
                        + "&v=" + System.currentTimeMillis();
                JSONObject state = getJson(endpoint);
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    if (!state.optBoolean("success", false)) {
                        new TransivaAlertDialogBuilder(this)
                                .setTitle("Penilaian Pesanan")
                                .setMessage(first(state.optString("message"), "Gagal memuat status penilaian."))
                                .setPositiveButton("OK", null)
                                .show();
                        return;
                    }
                    buildFoodOrderReviewDialog(order, state);
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    toast("Gagal memuat penilaian pesanan.");
                });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    toast("Gagal memuat penilaian pesanan.");
                });
             });
    }

    protected static class FoodReviewInput {
        String type;
        int targetId;
        int rating;
        LinearLayout starsRow;
        EditText comment;
        FoodReviewInput(String type, int targetId, int rating, LinearLayout starsRow, EditText comment) {
            this.type = type;
            this.targetId = targetId;
            this.rating = Math.max(1, Math.min(5, rating));
            this.starsRow = starsRow;
            this.comment = comment;
        }
    }

    protected void buildFoodOrderReviewDialog(JSONObject order, JSONObject state) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(12));
        java.util.ArrayList<FoodReviewInput> inputs = new java.util.ArrayList<>();

        String merchantName = first(order.optString("restaurant_name"), order.optString("pickup_address"), "Merchant");
        JSONObject merchantState = state.optJSONObject("merchant");
        addFoodReviewSection(body, inputs, "merchant", order.optInt("restaurant_id", state.optInt("restaurant_id", 0)),
                "Merchant • " + merchantName,
                merchantState == null ? 0 : merchantState.optInt("rating", 0),
                merchantState == null ? "" : merchantState.optString("comment", ""));

        JSONArray foodItems = order.optJSONArray("food_items");
        JSONObject menuStates = state.optJSONObject("menus");
        java.util.HashSet<Integer> shownMenus = new java.util.HashSet<>();
        if (foodItems != null) {
            for (int i = 0; i < foodItems.length(); i++) {
                JSONObject item = foodItems.optJSONObject(i);
                if (item == null) continue;
                int menuId = item.optInt("menu_id", item.optInt("id", 0));
                if (menuId <= 0 || shownMenus.contains(menuId)) continue;
                shownMenus.add(menuId);
                JSONObject menuState = menuStates == null ? null : menuStates.optJSONObject(String.valueOf(menuId));
                String menuName = first(item.optString("name"), "Menu #" + menuId);
                addFoodReviewSection(body, inputs, "menu", menuId,
                        "Menu • " + menuName,
                        menuState == null ? 0 : menuState.optInt("rating", 0),
                        menuState == null ? "" : menuState.optString("comment", ""));
            }
        }

        String driverName = first(order.optString("driver_name"), order.optString("driver"), "");
        if (!driverName.isEmpty()) {
            JSONObject driverState = state.optJSONObject("driver");
            addFoodReviewSection(body, inputs, "driver", 0,
                    "Driver • " + driverName,
                    driverState == null ? 0 : driverState.optInt("rating", 0),
                    driverState == null ? "" : driverState.optString("comment", ""));
        }

        TextView note = text("Anda dapat memperbarui penilaian sebelumnya. Rating merchant dan menu akan terlihat oleh customer lain.", 11, "#64748B", false);
        note.setPadding(0, dp(8), 0, dp(4));
        body.addView(note);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        AlertDialog dialog = new TransivaAlertDialogBuilder(this)
                .setTitle("Nilai Pesanan TransFood")
                .setView(scroll)
                .setNegativeButton("Nanti", null)
                .setPositiveButton("Kirim Penilaian", null)
                .create();
        dialog.setOnShowListener(ignore -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> submitFoodOrderReviews(order, inputs, dialog)));
        dialog.show();
    }

    protected void addFoodReviewSection(LinearLayout parent, java.util.List<FoodReviewInput> inputs,
                                      String type, int targetId, String title, int currentRating, String currentComment) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setBackground(roundStroke("#FFFFFF", "#DCE8F6", 14, 1));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.setMargins(0, 0, 0, dp(10));
        parent.addView(card, cardLp);
        card.addView(text(title, 13, "#142C48", true));

        LinearLayout starsRow = new LinearLayout(this);
        starsRow.setOrientation(LinearLayout.HORIZONTAL);
        starsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams starLp = new LinearLayout.LayoutParams(-1, dp(52));
        starLp.setMargins(0, dp(5), 0, dp(3));
        card.addView(starsRow, starLp);

        EditText comment = new EditText(this);
        comment.setHint("Komentar/saran (opsional)");
        comment.setMinLines(1);
        comment.setMaxLines(3);
        comment.setText(currentComment == null ? "" : currentComment);
        card.addView(comment, new LinearLayout.LayoutParams(-1, -2));

        FoodReviewInput input = new FoodReviewInput(
                type,
                targetId,
                currentRating > 0 ? currentRating : 5,
                starsRow,
                comment
        );
        inputs.add(input);
        renderFoodReviewStars(input);
    }

    protected void renderFoodReviewStars(FoodReviewInput input) {
        if (input == null || input.starsRow == null) return;
        input.starsRow.removeAllViews();

        for (int i = 1; i <= 5; i++) {
            final int starValue = i;
            TextView star = text("", 32, "#71839B", true);
            DriverRatingStars.render(star, i <= input.rating);
            star.setGravity(Gravity.CENTER);
            star.setContentDescription("Beri " + i + " bintang");
            star.setClickable(true);
            star.setFocusable(true);
            star.setPadding(dp(5), 0, dp(5), 0);
            star.setOnClickListener(v -> {
                input.rating = starValue;
                renderFoodReviewStars(input);
            });
            input.starsRow.addView(star, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }

        TextView value = text(input.rating + "/5", 12, "#475569", true);
        value.setPadding(dp(6), 0, 0, 0);
        input.starsRow.addView(value, new LinearLayout.LayoutParams(-2, -2));
    }

    protected void submitFoodOrderReviews(JSONObject order, java.util.List<FoodReviewInput> inputs, AlertDialog dialog) {
        if (loading) return;
        final JSONObject payload = new JSONObject();
        try {
            payload.put("id", order.optInt("id", 0));
            payload.put("order_id", first(order.optString("order_id"), ""));
            JSONArray menus = new JSONArray();
            for (FoodReviewInput input : inputs) {
                int rating = Math.max(1, Math.min(5, input.rating));
                String comment = input.comment.getText().toString().trim();
                JSONObject value = new JSONObject();
                value.put("rating", rating);
                value.put("comment", comment);
                if ("merchant".equals(input.type)) {
                    payload.put("merchant", value);
                } else if ("driver".equals(input.type)) {
                    payload.put("driver", value);
                } else if ("menu".equals(input.type)) {
                    value.put("menu_id", input.targetId);
                    menus.put(value);
                }
            }
            payload.put("menus", menus);
        } catch (Exception e) {
            toast("Data penilaian tidak valid.");
            return;
        }

        loading = true;
        progressBar.setVisibility(View.VISIBLE);
        featureRuntime.execute(() -> {
            try {
                JSONObject response = postJson(FOOD_ORDER_REVIEW_URL, payload);
                boolean success = response.optBoolean("success", false);
                String message = first(response.optString("message"), success ? "Penilaian berhasil disimpan." : "Penilaian gagal disimpan.");
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    if (success && dialog != null && dialog.isShowing()) dialog.dismiss();
                    new TransivaAlertDialogBuilder(this)
                            .setTitle(success ? "Terima kasih" : "Gagal")
                            .setMessage(message)
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    toast("Koneksi gagal menyimpan penilaian.");
                });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    toast("Koneksi gagal menyimpan penilaian.");
                });
             });
    }

    protected void submitActivityReview(JSONObject order, int rating, String review, AlertDialog dialog) {
        if (loading) return;
        loading = true;
        progressBar.setVisibility(View.VISIBLE);

        featureRuntime.execute(() -> {
            try {
                boolean food = isFoodOrder(order);
                JSONObject payload = new JSONObject();
                payload.put("order_id", first(order.optString("order_id"), order.optString("id")));
                payload.put("id", order.optInt("id", 0));
                payload.put("source", order.optString("source", "").contains("pickup") ? "pickup_orders" : "orders");
                payload.put("rating", rating);
                payload.put("review", review == null ? "" : review);

                JSONObject response = postJson(food ? FOOD_REVIEW_URL : DRIVER_REVIEW_URL, payload);
                boolean success = response.optBoolean("success", false);
                String message = first(
                        response.optString("message"),
                        success ? "Terima kasih atas penilaian Anda." : "Rating gagal disimpan."
                );

                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    if (success) {
                        try {
                            order.put("rating", rating);
                            order.put("review", review == null ? "" : review);
                        } catch (Exception ignored) {}
                        if (dialog != null && dialog.isShowing()) dialog.dismiss();
                        renderOrders();
                    }
                    new TransivaAlertDialogBuilder(this)
                            .setTitle(success ? "Terima kasih" : "Gagal")
                            .setMessage(message)
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Exception error) {
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    new TransivaAlertDialogBuilder(this)
                            .setTitle("Gagal")
                            .setMessage("Koneksi server bermasalah. Rating belum dikirim, silakan coba kembali.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        }, () -> { Exception error = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);
                    new TransivaAlertDialogBuilder(this)
                            .setTitle("Gagal")
                            .setMessage("Koneksi server bermasalah. Rating belum dikirim, silakan coba kembali.")
                            .setPositiveButton("OK", null)
                            .show();
                });
             });
    }

    protected void sendProposalDecision(JSONObject order,String action) {
        if(loading || !CustomerOrderChangeState.pending(order)) return;
        final JSONObject payload=new JSONObject();
        try {
            payload.put("order_id",first(order.optString("order_id"),order.optString("id")));
            payload.put("source",order.optString("source","").contains("pickup")?"pickup_orders":"orders");
            payload.put("action",action);
            CustomerOrderChangeState.payload(order,payload,action);
        } catch(Exception error) { return; }
        loading=true; progressBar.setVisibility(View.VISIBLE);
        featureRuntime.execute(() -> {
            try {
                JSONObject response=postJson(ACTION_URL,payload);
                boolean ok=response.optBoolean("success");
                String message=first(response.optString("message"),ok?"Pengajuan diperbarui.":"Pengajuan belum dapat diproses.");
                JSONObject updated=response.optJSONObject("order");
                featureRuntime.post(mainHandler,() -> {
                    loading=false; progressBar.setVisibility(View.GONE);
                    if(ok && updated!=null) {
                        try { java.util.Iterator<String> keys=updated.keys(); while(keys.hasNext()) { String key=keys.next(); order.put(key,updated.opt(key)); } } catch(Exception ignored) { }
                        renderOrders();
                    }
                    toast(message); loadHistory(true);
                });
            } catch(Exception error) {
                featureRuntime.post(mainHandler,() -> { loading=false; progressBar.setVisibility(View.GONE); toast(CustomerOrderChangeState.error(error)); loadHistory(true); });
            }
        }, () -> { Exception error = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler,() -> { loading=false; progressBar.setVisibility(View.GONE); toast(CustomerOrderChangeState.error(error)); loadHistory(true); });
             });
    }

    protected void confirmReceivedFromActivity(JSONObject order) {
        CustomerOrderChangeState.confirmReceipt(this, () -> sendReceivedConfirmation(order));
    }

    protected void sendReceivedConfirmation(JSONObject order) {
        if (loading) {
            return;
        }

        loading = true;
        progressBar.setVisibility(View.VISIBLE);

        featureRuntime.execute(() -> {
            try {
                JSONObject payload = CustomerOrderChangeState.receiptPayload(order);
                JSONObject response = postJson(ACTION_URL, payload);
                boolean success = response.optBoolean("success", false);
                String message = first(
                        response.optString("message"),
                        success ? "Pesanan berhasil dikonfirmasi diterima." : "Konfirmasi gagal."
                );

                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);

                    if (success) {
                        RoyaltyRewardFeedback.completed(this,
                                first(order.optString("order_id"), order.optString("id")),
                                order.optString("source", "orders"));
                        try {
                            order.put("customer_received", 1);
                        } catch (Exception ignored) {
                        }
                        renderOrders();
                    }

                    loadHistory(true);
                    new TransivaAlertDialogBuilder(this)
                            .setTitle(success ? "Berhasil" : "Gagal")
                            .setMessage(message)
                            .setPositiveButton("OK", (d, w) -> { if (success) RoyaltyRewardFeedback.check(this); })
                            .show();
                });

            } catch (Exception error) {
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);

                    loadHistory(true);
                    new TransivaAlertDialogBuilder(this)
                            .setTitle("Gagal")
                            .setMessage(CustomerOrderChangeState.error(error))
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        }, () -> { Exception error = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    loading = false;
                    progressBar.setVisibility(View.GONE);

                    loadHistory(true);
                    new TransivaAlertDialogBuilder(this)
                            .setTitle("Gagal")
                            .setMessage(CustomerOrderChangeState.error(error))
                            .setPositiveButton("OK", null)
                            .show();
                });
             });
    }

    protected JSONObject postJson(String endpoint, JSONObject payload) throws Exception {
        return historyRepository.post(endpoint, payload);
    }



    protected void addEmptyState(
            String title,
            String description,
            String buttonLabel,
            Runnable action
    ) {
        LinearLayout card =
                new LinearLayout(this);

        card.setOrientation(
                LinearLayout.VERTICAL
        );

        card.setGravity(Gravity.CENTER);

        card.setPadding(
                dp(14),
                dp(15),
                dp(14),
                dp(15)
        );

        card.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DFE7F1",
                        14,
                        1
                )
        );

        ImageView image = new ImageView(this);

        int emptyDrawable =
                drawable("img_order_empty");

        if (emptyDrawable != 0) {
            image.setImageResource(
                    emptyDrawable
            );
        }

        image.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        card.addView(
                image,
                new LinearLayout.LayoutParams(
                        dp(72),
                        dp(60)
                )
        );

        TextView heading = text(
                title,
                15,
                "#142C48",
                true
        );

        heading.setGravity(Gravity.CENTER);

        card.addView(heading);

        TextView body = text(
                description,
                11,
                "#596C83",
                false
        );

        body.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams bodyLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        bodyLp.setMargins(
                0,
                dp(6),
                0,
                dp(14)
        );

        card.addView(body, bodyLp);

        Button button =
                primaryButton(buttonLabel);

        button.setOnClickListener(
                view -> action.run()
        );

        card.addView(
                button,
                new LinearLayout.LayoutParams(
                        dp(180),
                        dp(44)
                )
        );

        listBox.addView(card);
    }

    protected void addInfoState(
            String title,
            String description
    ) {
        LinearLayout card =
                new LinearLayout(this);

        card.setOrientation(
                LinearLayout.VERTICAL
        );

        card.setPadding(
                dp(16),
                dp(18),
                dp(16),
                dp(18)
        );

        card.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DFE7F1",
                        17,
                        1
                )
        );

        card.addView(
                text(
                        title,
                        14,
                        "#142C48",
                        true
                )
        );

        TextView body = text(
                description,
                11,
                "#596C83",
                false
        );

        LinearLayout.LayoutParams bodyLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        bodyLp.setMargins(
                0,
                dp(5),
                0,
                0
        );

        card.addView(body, bodyLp);

        listBox.addView(card);
    }

    protected void loadHistory() {
        loadHistory(false);
    }

    private CustomerCancelableRead historyRead;
    private long historyGeneration;
    private String nextHistoryPage = "";
    private String historyDate = "";
    private boolean olderHistoryLoaded;

    private void addOlderHistoryAction() {
        if (!TAB_HISTORY.equals(selectedTab) || nextHistoryPage.isEmpty()) return;
        Button previous = outlineButton("Muat riwayat lebih lama");
        previous.setEnabled(!loading);
        previous.setOnClickListener(view -> loadHistoryPage(false, nextHistoryPage));
        listBox.addView(previous, new LinearLayout.LayoutParams(-1, dp(48)));
    }
    private void cancelHistoryRead() {++historyGeneration;if(historyRead!=null)historyRead.cancel();historyRead=null;loading=false;if(progressBar!=null)progressBar.setVisibility(View.GONE);}
    private void postHistory(CustomerCancelableRead request,long generation,Runnable result) {
        featureRuntime.post(mainHandler,() -> {
            if(isFinishing()||isDestroyed()||historyRead!=request||generation!=historyGeneration)return;
            if(!request.current()){cancelHistoryRead();if(pullRefresh!=null)pullRefresh.finish(false);return;}result.run();
        });
    }
    protected void loadHistory(boolean silent) {
        if (silent && olderHistoryLoaded && TAB_HISTORY.equals(selectedTab)) return;
        loadHistoryPage(silent, "");
    }

    private void loadHistoryPage(boolean silent, String before) {
        if(loading||userId<=0)return;
        if(!Integer.toString(userId).equals(CustomerSessionGuard.capture(this).account))return;
        if (before.isEmpty()) refreshBarberOrders();
        loading=true;if(!silent){progressBar.setVisibility(View.VISIBLE);renderOrders();}
        final boolean paged = TAB_HISTORY.equals(selectedTab);
        final long generation=++historyGeneration;final CustomerCancelableRead request=new CustomerCancelableRead(this);historyRead=request;
        request.start(() -> {
            try {
                JSONObject response=request.read(BASE_URL+"server/get_user_orders.php?user_id="+userId+"&username="+Uri.encode(username)+"&_="+System.currentTimeMillis()
                        +(paged ? "&paged=1&before="+Uri.encode(before) : ""),null,20000);
                JSONArray array=response.optJSONArray("orders");if(!response.optBoolean("success",false)||array==null)throw new IllegalStateException("Data belum dapat diperbarui");
                List<JSONObject> fresh=new ArrayList<>();for(int i=0;i<array.length();i++){JSONObject item=array.optJSONObject(i);if(item!=null)fresh.add(item);}
                postHistory(request,generation,() -> {
                    if (before.isEmpty()) {
                        CustomerBarberHistory.replaceRegular(allOrders,fresh);
                        olderHistoryLoaded = false;
                    } else {
                        allOrders.addAll(fresh);
                        olderHistoryLoaded = true;
                    }
                    nextHistoryPage = response.isNull("next_before") ? "" : response.optString("next_before");
                    loading=false;historyRead=null;
                    progressBar.setVisibility(View.GONE);if(pullRefresh!=null)pullRefresh.finish(true);renderOrders();});
            }catch(Exception error){postHistory(request,generation,() -> {loading=false;historyRead=null;progressBar.setVisibility(View.GONE);
                if(pullRefresh!=null)pullRefresh.finish(false);renderOrders();if(!silent)toast("Gagal memuat aktivitas. Periksa koneksi.");});}
        }, () -> postHistory(request,generation,() -> {cancelHistoryRead();if(pullRefresh!=null)pullRefresh.finish(false);}), () -> {if(!isFinishing()&&!isDestroyed()&&historyRead==request&&historyGeneration==generation){cancelHistoryRead();if(pullRefresh!=null)pullRefresh.finish(false);}});
    }

    protected JSONObject getJson(String endpoint) throws Exception {
        return historyRepository.get(endpoint);
    }

    protected String priceChangeDetail(JSONObject order) {
        double now = CustomerHistoryFormatter.orderPrice(order);
        double original = order.optDouble("original_price", now);
        double requested = order.optDouble("price_change_requested", 0);
        String status = order.optString("price_change_status", "none");
        String reason = order.optString("price_change_reason", "").trim();
        StringBuilder b = new StringBuilder();
        if (original > 0 && now > 0 && Math.abs(original-now) > 0.5) {
            b.append("\nPerubahan harga: ").append(CustomerHistoryFormatter.rupiah(original)).append(" → ").append(CustomerHistoryFormatter.rupiah(now));
            if (!reason.isEmpty()) b.append("\nAlasan driver: ").append(reason);
        } else if ("pending".equalsIgnoreCase(status) && requested > 0) {
            b.append("\nPengajuan harga: ").append(CustomerHistoryFormatter.rupiah(requested));
            if (!reason.isEmpty()) b.append("\nAlasan driver: ").append(reason);
        }
        return b.toString();
    }

    private void openBarberOrder(JSONObject order, boolean chat) {
        Intent intent = new Intent(this, TransBarberProfileActivity.class);
        intent.putExtra("barber_detail_id", Long.toString(order.optLong("id")));
        if (chat) {
            intent.putExtra("open_secure_barber_chat", true);
            intent.putExtra("order_id", Long.toString(order.optLong("id")));
        }
        startActivity(intent);
    }

    protected void showOrderDetail(JSONObject order) {
        if (CustomerBarberHistory.isBarber(order)) { openBarberOrder(order, false); return; }
        if ("floating_queued".equals(OrderStatusPresentation.displayStatus(order))) {
            startActivity(UnifiedLiveOrderCenter.routeIntent(this,new UnifiedLiveOrderCenter.Order(order)));
            return;
        }
        Intent detail = new Intent(this, CustomerOrderDetailActivity.class);
        detail.putExtra("order_json", order.toString());
        startActivity(detail);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    protected void openActiveOrder(
            JSONObject order
    ) {
        try {
            Intent trip = new Intent(
                    this,
                    CustomerTripActivity.class
            );

            trip.putExtra(
                    "order_id",
                    first(
                            order.optString(
                                    "order_id"
                            ),
                            order.optString("id"),
                            ""
                    )
            );

            trip.putExtra(
                    "active_order_id",
                    first(
                            order.optString(
                                    "order_id"
                            ),
                            order.optString("id"),
                            ""
                    )
            );

            trip.putExtra(
                    "order_source",
                    first(
                            order.optString("source"),
                            order.optString("_transiva_table"),
                            "orders"
                    )
            );

            trip.putExtra(
                    "pickup_lat",
                    order.optDouble(
                            "pickup_lat",
                            0
                    )
            );

            trip.putExtra(
                    "pickup_lng",
                    order.optDouble(
                            "pickup_lng",
                            0
                    )
            );

            trip.putExtra(
                    "delivery_lat",
                    order.optDouble(
                            "delivery_lat",
                            0
                    )
            );

            trip.putExtra(
                    "delivery_lng",
                    order.optDouble(
                            "delivery_lng",
                            0
                    )
            );

            trip.putExtra("tracking_only", false);

            trip.putExtra(
                    "active_driver_type",
                    isCarOrder(order)
                            ? "car"
                            : "motor"
            );

            startActivity(trip);

        } catch (Exception error) {
            toast(
                    "Trip View customer tidak dapat dibuka."
            );
        }
    }

    protected void confirmCancelOrder(
            JSONObject order
    ) {
        String orderId = first(
                order.optString("order_id"),
                order.optString("id"),
                ""
        );

        if (orderId.isEmpty()) {
            toast("ID order tidak ditemukan");
            return;
        }

        boolean foodRequest = CustomerActivityOrderAction.mayRequestFoodCancellation(order);
        new TransivaAlertDialogBuilder(this)
                .setTitle(foodRequest ? "Ajukan Pembatalan" : "Batalkan Pesanan")
                .setMessage(
                        foodRequest ? "Pengajuan dikirim ke toko. Pesanan tetap aktif sampai toko menyetujuinya sebelum pickup."
                                : "Pesanan dapat dibatalkan selama belum diambil driver. Lanjutkan pembatalan?"
                )
                .setNegativeButton(
                        "Kembali",
                        null
                )
                .setPositiveButton(
                        foodRequest ? "Kirim pengajuan" : "Batalkan",
                        (dialog, which) ->
                                cancelOrder(order)
                )
                .show();
    }

    protected void cancelOrder(
            JSONObject order
    ) {
        if (loading) {
            return;
        }

        loading = true;
        progressBar.setVisibility(View.VISIBLE);

        CustomerActivityOrderAction.cancel(
                this,
                order,
                userId,
                username,
                new CustomerActivityOrderAction.Callback() {
                    @Override
                    public void onSuccess(
                            String message
                    ) {
                        loading = false;
                        progressBar.setVisibility(
                                View.GONE
                        );

                        renderOrders();
                        toast(message);
                        loadHistory();
                    }

                    @Override
                    public void onError(
                            String message
                    ) {
                        loading = false;
                        progressBar.setVisibility(
                                View.GONE
                        );

                        toast(message);
                        loadHistory();
                    }
                }
        );
    }

    protected boolean isCarOrder(
            JSONObject order
    ) {
        String type = serviceType(order);

        return type.contains("car")
                || type.contains("mobil");
    }



    protected void openRepeat(
            JSONObject order
    ) {
        try {
            RepeatOrderData data =
                    RepeatOrderData.fromOrder(order);

            Intent intent;

            if (data.isFood()) {
                intent = new Intent(
                        this,
                        RepeatFoodOrderActivity.class
                );
            } else if (
                    data.isCar()
                            || serviceType(order)
                            .contains("ride")
                            || serviceType(order)
                            .contains("bike")
                            || serviceType(order)
                            .contains("motor")
            ) {
                intent = new Intent(
                        this,
                        RepeatRideOrderActivity.class
                );
            } else {
                toast(
                        "Pesan lagi belum tersedia untuk layanan ini."
                );
                return;
            }

            data.putInto(intent);
            startActivity(intent);

        } catch (Exception error) {
            toast(
                    "Data order lama tidak dapat dibuka."
            );
        }
    }

    protected View buildBottomNavigation() {
        return CustomerBottomNavigation.build(this, CustomerPageTransition.ACTIVITY);
    }

    protected void openTransactions() {
        String[] candidates = {
                "com.transiva.app.CustomerBalanceHistoryActivity",
                "com.transiva.app.BalanceTransactionHistoryActivity",
                "com.transiva.app.CustomerTransactionHistoryActivity",
                "com.transiva.app.CustomerTopUpActivity"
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

        toast(
                "Halaman transaksi sedang disiapkan."
        );
    }

    protected String serviceType(
            JSONObject order
    ) {
        return CustomerHistoryPolicy.serviceType(order);
    }

    protected String serviceName(
            JSONObject order
    ) {
        return CustomerHistoryPolicy.serviceName(order);
    }

    protected int serviceDrawable(
            JSONObject order
    ) {
        String type = CustomerHistoryPolicy.serviceKey(order);

        if (type.equals("barber")) return R.drawable.home_ic_service_barber_premium;
        if (type.contains("food")) {
            return drawable("ic_service_food");
        }

        if (
                type.contains("tour")
                        || type.contains("wisata")
        ) {
            return drawable("ic_service_tour");
        }

        if (type.contains("laundry")) {
            return drawable(
                    "ic_service_laundry"
            );
        }

        if (type.contains("pickup") || type.equals("simpel")) {
            return drawable(
                    "ic_service_pickup"
            );
        }

        if (type.contains("mart") || type.contains("shop")) {
            return drawable("ic_service_mart");
        }

        if (
                type.contains("car")
                        || type.contains("mobil")
        ) {
            return drawable("ic_service_car");
        }

        return drawable("ic_service_ride");
    }

    protected String serviceSoftColor(
            JSONObject order
    ) {
        return CustomerHistoryPolicy.serviceSoftColor(order);
    }

    protected String normalizedStatus(
            String status
    ) {
        return CustomerHistoryPolicy.normalized(status);
    }

    protected boolean isActiveStatus(
            String status
    ) {
        return CustomerHistoryPolicy.isActive(status);
    }

    /**
     * Server cancel_order.php mengizinkan pembatalan pada:
     * pending dan merchant_accepted.
     *
     * Status pencarian juga ditampilkan sebagai Batalkan karena secara UI
     * driver belum mengambil order. Server tetap menjadi validasi terakhir.
     */
    protected boolean canCustomerCancel(
            String status
    ) {
        return CustomerHistoryPolicy.canCustomerCancel(status);
    }

    /** Status resmi driver dari endpoint PHP. */
    protected boolean canTrackOrder(
            String status
    ) {
        return CustomerHistoryPolicy.canTrack(status);
    }

    protected boolean isCompletedStatus(
            String status
    ) {
        return CustomerHistoryPolicy.isCompleted(status);
    }

    protected boolean isCanceledStatus(
            String status
    ) {
        return CustomerHistoryPolicy.isCanceled(status);
    }

    protected String statusLabel(
            String status
    ) {
        return OrderStatusPresentation.label(status, "");
    }

    protected String statusTextColor(
            String status
    ) {
        return OrderStatusPresentation.textColor(status);
    }

    protected String statusBackground(
            String status
    ) {
        return OrderStatusPresentation.backgroundColor(status);
    }

    protected String statusDotColor(
            String status
    ) {
        return OrderStatusPresentation.dotColor(status);
    }

    protected String progressDescription(
            JSONObject order
    ) {
        return OrderStatusPresentation.description(order);
    }

    protected String orderMainLine(
            JSONObject order
    ) {
        if (CustomerBarberHistory.isBarber(order)) return first(order.optString("restaurant_name"), "Barbershop") + " · " + first(order.optString("package_name"), "Paket perawatan");
        String restaurant = first(
                order.optString(
                        "restaurant_name"
                ),
                order.optString(
                        "merchant_name"
                ),
                ""
        );

        if (!restaurant.isEmpty()) {
            return restaurant;
        }

        String wisata = first(
                order.optString("wisata_name"),
                order.optString("tour_name"),
                ""
        );

        if (!wisata.isEmpty()) {
            return wisata;
        }

        String from = first(
                order.optString(
                        "pickup_address"
                ),
                order.optString(
                        "from_address"
                ),
                ""
        );

        String to = first(
                order.optString(
                        "delivery_address"
                ),
                order.optString(
                        "to_address"
                ),
                order.optString(
                        "destination"
                ),
                ""
        );

        if (!from.isEmpty() && !to.isEmpty()) {
            return CustomerHistoryFormatter.shortText(from)
                    + " → "
                    + CustomerHistoryFormatter.shortText(to);
        }

        return first(
                from,
                to,
                order.optString("description"),
                ""
        );
    }

    protected boolean isPickupOrder(JSONObject order) {
        String type = serviceType(order).toLowerCase(Locale.ROOT);
        String source = order.optString("source", "").toLowerCase(Locale.ROOT);
        String table = order.optString("_transiva_table", "").toLowerCase(Locale.ROOT);

        return type.contains("pickup")
                || type.contains("send")
                || source.contains("pickup_orders")
                || table.contains("pickup_orders");
    }

    protected boolean supportsReceiveButton(JSONObject order) {
        if ("simpel".equals(CustomerHistoryPolicy.serviceKey(order))) return true;
        // Gunakan identitas layanan yang ditampilkan di kartu. Jangan memakai
        // nama tabel/source karena order TransRide/TransCar juga berasal dari
        // tabel orders dan beberapa respons lama memiliki field source ambigu.
        String name = serviceName(order).toLowerCase(Locale.ROOT).trim();
        String type = serviceType(order).toLowerCase(Locale.ROOT).trim();

        if (name.contains("transsend") || type.contains("pickup") || type.contains("send")) {
            return true;
        }

        return name.contains("transride")
                || name.contains("transcar")
                || name.contains("transfood")
                || type.contains("ride")
                || type.contains("car")
                || type.contains("mobil")
                || type.contains("food");
    }



    protected String trackButtonLabel(
            JSONObject order
    ) {
        String type = serviceType(order);

        if (type.contains("food")) {
            return "Lihat Pesanan";
        }

        if (
                type.contains("laundry")
                        || type.contains("pickup")
        ) {
            return "Lihat Proses";
        }

        return "Lacak";
    }

    protected Button primaryButton(
            String label
    ) {
        Button button = new Button(this);

        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(10);
        button.setTextColor(Color.WHITE);

        button.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        button.setBackground(
                gradient(
                        "#086BFF",
                        "#2EA2FF",
                        12
                )
        );

        return button;
    }

    protected Button dangerButton(
            String label
    ) {
        Button button = new Button(this);

        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(10);
        button.setTextColor(Color.WHITE);

        button.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        button.setBackground(
                round(
                        "#E34848",
                        12
                )
        );

        return button;
    }

    protected Button outlineButton(
            String label
    ) {
        Button button = new Button(this);

        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(10);

        button.setTextColor(
                Color.parseColor("#0B7CFF")
        );

        button.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        button.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#B9DBFF",
                        12,
                        1
                )
        );

        return button;
    }

    protected TextView text(
            String value,
            int sizeSp,
            String color,
            boolean bold
    ) {
        TextView view = new TextView(this);

        view.setText(
                value == null ? "" : value
        );

        view.setTextSize(sizeSp);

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

    protected GradientDrawable round(
            String color,
            int radiusDp
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(
                Color.parseColor(color)
        );

        drawable.setCornerRadius(
                dp(radiusDp)
        );

        return drawable;
    }



    private GradientDrawable roundStroke(
            String fill,
            String stroke,
            int radiusDp,
            int strokeDp
    ) {
        GradientDrawable drawable =
                round(fill, radiusDp);

        drawable.setStroke(
                dp(strokeDp),
                Color.parseColor(stroke)
        );

        return drawable;
    }

    private GradientDrawable gradient(
            String start,
            String end,
            int radiusDp
    ) {
        GradientDrawable drawable =
                new GradientDrawable(
                        GradientDrawable
                                .Orientation.LEFT_RIGHT,
                        new int[]{
                                Color.parseColor(start),
                                Color.parseColor(end)
                        }
                );

        drawable.setCornerRadius(
                dp(radiusDp)
        );

        return drawable;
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

    private String normalized(String value) {
        if (value == null) {
            return "";
        }

        return value
                .trim()
                .toLowerCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
    }

    private String first(String... values) {
        return CustomerCommonFormatters.first(values);
    }

    private void toast(String message) {
        Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
        ).show();
    }

}
