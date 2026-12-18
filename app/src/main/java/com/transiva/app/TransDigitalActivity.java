package com.transiva.app;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.net.URISyntaxException;

public final class TransDigitalActivity extends CustomerAdaptiveActivity {
    private static final String WEB_STATE = "store_web_state";
    private static final String LAST_PAGE = "store_last_page";
    private FrameLayout content;
    private WebView web;
    private TextView errorMessage;
    private LinearLayout errorPanel;
    private ProgressBar progress;
    private String lastStorePage = TransDigitalLinkPolicy.STORE_URL;
    private boolean externalPromptOpen;
    private boolean pageFailed;
    private String failedStorePage;
    private boolean comingBackFromExternal;
    private LinearLayout checkoutHint;
    private static final String HISTORY_URL = TransDigitalLinkPolicy.STORE_URL + "history";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null && TransDigitalLinkPolicy.isStore(state.getString(LAST_PAGE))) {
            lastStorePage = state.getString(LAST_PAGE);
            comingBackFromExternal = state.getBoolean("digital_payment_handoff");
        }
        buildScreen();
        createWebView();
        Bundle webState = state == null ? null : state.getBundle(WEB_STATE);
        WebBackForwardList history = webState == null ? null : web.restoreState(webState);
        if (history == null || history.getCurrentItem() == null) {
            loadLastPage();
        } else if (!TransDigitalLinkPolicy.isStore(history.getCurrentItem().getUrl())) {
            releaseWebView();
            loadLastPage();
        }
        CustomerAppSettings.apply(this);
        registerCustomBackNavigation();
    }

    private void buildScreen() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xfff7faff);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xffffffff);
        bar.setMinimumHeight(dp(48));
        page.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        Button back = new Button(this, null, android.R.attr.borderlessButtonStyle);
        back.setText("‹");
        back.setTextSize(30);
        back.setContentDescription("Kembali");
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back, new LinearLayout.LayoutParams(dp(56), dp(52)));

        TextView title = new TextView(this);
        title.setText("TransDigital");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(0xff162c4e);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button history = new Button(this, null, android.R.attr.borderlessButtonStyle);
        history.setAllCaps(false);
        history.setText("Riwayat");
        history.setTextColor(0xff1764cf);
        history.setMinHeight(dp(48));
        history.setOnClickListener(v -> openStoreHistory());
        history.setOnLongClickListener(v -> { showPaymentReference(); return true; });
        bar.addView(history, new LinearLayout.LayoutParams(-2, -2));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        page.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        content = new FrameLayout(this);
        page.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        errorPanel = new LinearLayout(this);
        errorPanel.setOrientation(LinearLayout.VERTICAL);
        errorPanel.setGravity(Gravity.CENTER);
        errorPanel.setPadding(dp(28), dp(24), dp(28), dp(24));
        errorPanel.setBackgroundColor(0xfff7faff);
        errorPanel.setVisibility(View.GONE);
        content.addView(errorPanel, new FrameLayout.LayoutParams(-1, -1));

        errorMessage = new TextView(this);
        errorMessage.setGravity(Gravity.CENTER);
        errorMessage.setTextSize(16);
        errorMessage.setTextColor(0xff162c4e);
        errorMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        errorPanel.addView(errorMessage, new LinearLayout.LayoutParams(-1, -2));

        Button retry = new Button(this);
        retry.setText("Coba lagi");
        retry.setAllCaps(false);
        retry.setOnClickListener(v -> loadPage(failedStorePage == null ? lastStorePage : failedStorePage));
        LinearLayout.LayoutParams retryPosition = new LinearLayout.LayoutParams(-2, -2);
        retryPosition.topMargin = dp(12);
        errorPanel.addView(retry, retryPosition);
        Button catalog = new Button(this);
        catalog.setAllCaps(false);
        catalog.setText("Kembali ke katalog");
        catalog.setOnClickListener(v -> loadPage(TransDigitalLinkPolicy.STORE_URL));
        errorPanel.addView(catalog);
        checkoutHint = new LinearLayout(this);
        checkoutHint.setOrientation(LinearLayout.VERTICAL);
        checkoutHint.setPadding(dp(12), dp(4), dp(12), dp(4));
        checkoutHint.setBackgroundColor(0xffeaf3ff);
        checkoutHint.setVisibility(View.GONE);
        TextView hint = new TextView(this);
        hint.setText("Sudah membayar? Periksa status di riwayat toko.");
        hint.setTextColor(0xff162c4e);
        checkoutHint.addView(hint);
        LinearLayout actions = new LinearLayout(this);
        Button check = new Button(this, null, android.R.attr.borderlessButtonStyle);
        check.setText("Cek riwayat toko");
        check.setAllCaps(false);
        check.setOnClickListener(v -> openStoreHistory());
        actions.addView(check, new LinearLayout.LayoutParams(0, -2, 1));
        Button dismiss = new Button(this, null, android.R.attr.borderlessButtonStyle);
        dismiss.setText("Tutup");
        dismiss.setAllCaps(false);
        dismiss.setOnClickListener(v -> checkoutHint.setVisibility(View.GONE));
        actions.addView(dismiss);
        checkoutHint.addView(actions);
        Button reference = new Button(this, null, android.R.attr.borderlessButtonStyle);
        reference.setText("Simpan atau salin referensi toko");
        reference.setAllCaps(false);
        reference.setMinHeight(dp(48));
        reference.setOnClickListener(v -> showPaymentReference());
        checkoutHint.addView(reference, new LinearLayout.LayoutParams(-1, -2));
        page.addView(checkoutHint, 1, new LinearLayout.LayoutParams(-1, -2));
        setContentView(page);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void createWebView() {
        web = new WebView(this);
        CustomerAppSettings.preserveArtwork(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setGeolocationEnabled(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int value) {
                if (view != web) return;
                progress.setProgress(value);
                progress.setVisibility(value >= 100 || pageFailed ? View.INVISIBLE : View.VISIBLE);
            }
        });
        web.setWebViewClient(new StoreClient());
        content.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showPaymentReference() {
        String account = new SessionManager(this).getUserId();
        if (account == null || account.isEmpty() || "0".equals(account)) return;
        android.content.SharedPreferences store = getSharedPreferences("digital_payment_references", MODE_PRIVATE);
        android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setHint("Nomor referensi di riwayat toko");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        input.setText(store.getString(account, ""));
        new TransivaAlertDialogBuilder(this).setTitle("Referensi transaksi TransDigital").setView(input)
                .setNegativeButton("Tutup", null)
                .setPositiveButton("Simpan", (dialog, which) -> {
                    if (account.equals(new SessionManager(this).getUserId())) {
                        store.edit().putString(account, input.getText().toString().trim()).apply();
                    }
                }).setNeutralButton("Salin", (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty() || !account.equals(new SessionManager(this).getUserId())) return;
                    android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
                    if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Referensi TransDigital", value));
                }).show();
    }

    private void openStoreHistory() {
        checkoutHint.setVisibility(View.GONE);
        loadPage(HISTORY_URL);
    }

    private void loadLastPage() { loadPage(lastStorePage); }

    private void loadPage(String page) {
        if (web == null) createWebView();
        pageFailed = false;
        errorPanel.setVisibility(View.GONE);
        progress.setProgress(0);
        progress.setVisibility(View.VISIBLE);
        web.loadUrl(TransDigitalLinkPolicy.isStore(page) ? page : TransDigitalLinkPolicy.STORE_URL);
    }

    private void showPageError(String message) {
        pageFailed = true;
        progress.setVisibility(View.INVISIBLE);
        errorMessage.setText(message);
        errorPanel.setVisibility(View.VISIBLE);
    }

    private final class StoreClient extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String url = request.getUrl().toString();
            if (!request.isForMainFrame()) {
                return !"about:blank".equals(url) && TransDigitalLinkPolicy.httpsHost(url).isEmpty();
            }
            return route(url);
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return route(url);
        }

        @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
            if (!TransDigitalLinkPolicy.isStore(url)) {
                view.stopLoading();
                showPageError("Halaman ini perlu dibuka di luar TransDigital.");
                route(url);
                return;
            }
            pageFailed = false;
            errorPanel.setVisibility(View.GONE);
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (!pageFailed && TransDigitalLinkPolicy.isStore(url)) {
                lastStorePage = url;
                failedStorePage = null;
            }
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) recordFailure(request, "Toko digital belum dapat dimuat. Periksa koneksi internet.");
        }

        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse error) {
            if (request.isForMainFrame()) recordFailure(request, "Toko digital sementara belum tersedia.");
        }

        @androidx.annotation.RequiresApi(26)
        @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
            releaseWebView();
            showPageError("Halaman TransDigital terhenti. Ketuk Coba lagi untuk membukanya kembali.");
            return true;
        }
    }

    private void recordFailure(WebResourceRequest request, String message) {
        String url = request.getUrl().toString();
        failedStorePage = "GET".equals(request.getMethod()) && TransDigitalLinkPolicy.isStore(url) ? url : null;
        showPageError(message);
    }

    private boolean route(String value) {
        if (value == null || value.isEmpty()) return true;
        if (TransDigitalLinkPolicy.isStore(value)) return false;
        progress.setVisibility(View.INVISIBLE);
        String host = TransDigitalLinkPolicy.httpsHost(value);
        if (!host.isEmpty()) {
            confirmExternal(host, new Intent(Intent.ACTION_VIEW, Uri.parse(value)), "");
            return true;
        }

        Uri uri = Uri.parse(value);
        String fallback = "";
        String suppliedPackage = null;
        if ("intent".equalsIgnoreCase(uri.getScheme())) {
            try {
                Intent parsed = Intent.parseUri(value, Intent.URI_INTENT_SCHEME);
                fallback = parsed.getStringExtra("browser_fallback_url");
                suppliedPackage = parsed.getPackage();
                uri = parsed.getData();
            } catch (URISyntaxException ignored) {
                uri = null;
            }
        }

        String paymentPackage = TransDigitalLinkPolicy.paymentPackage(uri == null ? null : uri.getScheme());
        if (!paymentPackage.isEmpty() && (suppliedPackage == null || paymentPackage.equals(suppliedPackage))) {
            Intent payment = new Intent(Intent.ACTION_VIEW, uri);
            payment.setPackage(paymentPackage);
            confirmExternal("aplikasi pembayaran", payment, fallback);
        } else {
            String fallbackHost = TransDigitalLinkPolicy.httpsHost(fallback);
            if (!fallbackHost.isEmpty()) {
                confirmExternal(fallbackHost, new Intent(Intent.ACTION_VIEW, Uri.parse(fallback)), "");
            } else {
                new TransivaAlertDialogBuilder(this).setTitle("Tautan belum dapat dibuka")
                        .setMessage("Kembali ke toko dan pilih metode pembayaran yang tersedia.")
                        .setPositiveButton("Tutup", null).show();
            }
        }
        return true;
    }

    private void confirmExternal(String target, Intent intent, String fallback) {
        if (externalPromptOpen || isFinishing() || isDestroyed()) return;
        externalPromptOpen = true;
        android.app.AlertDialog dialog = new TransivaAlertDialogBuilder(this).setTitle("Lanjutkan di luar TransDigital?")
                .setMessage("Buka " + target + " untuk melanjutkan.")
                .setNegativeButton("Tetap di sini", null)
                .setPositiveButton("Lanjutkan", (d, which) -> launchExternal(intent, fallback)).show();
        dialog.setOnDismissListener(d -> externalPromptOpen = false);
    }

    private void launchExternal(Intent intent, String fallback) {
        try {
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
            comingBackFromExternal = true;
        } catch (ActivityNotFoundException error) {
            String host = TransDigitalLinkPolicy.httpsHost(fallback);
            if (!host.isEmpty()) {
                // Defer until the first confirmation has dismissed.
                content.post(() -> confirmExternal(host, new Intent(Intent.ACTION_VIEW, Uri.parse(fallback)), ""));
            } else {
                new TransivaAlertDialogBuilder(this).setTitle("Aplikasi belum tersedia")
                        .setMessage("Pilih metode pembayaran lain untuk melanjutkan.")
                        .setPositiveButton("Tutup", null).show();
            }
        }
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("digital_payment_handoff", comingBackFromExternal
                || (checkoutHint != null && checkoutHint.getVisibility() == View.VISIBLE));
        state.putString(LAST_PAGE, lastStorePage);
        if (web != null && !pageFailed && TransDigitalLinkPolicy.isStore(web.getUrl())) {
            Bundle webState = new Bundle();
            web.saveState(webState);
            state.putBundle(WEB_STATE, webState);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (comingBackFromExternal && checkoutHint != null) {
            comingBackFromExternal = false;
            checkoutHint.setVisibility(View.VISIBLE);
        }
    }

    @Override protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        releaseWebView();
        super.onDestroy();
    }

    private void releaseWebView() {
        if (web == null) return;
        WebView old = web;
        web = null;
        content.removeView(old);
        old.destroy();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
