package com.transiva.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.UUID;

public class CustomerTopUpActivity extends Activity {
    private static final String DEPOSIT_API = "customer_duitku_deposit.php?action=";
    private static final int TIMEOUT = 25000;
    private final CustomerLifecycleNetworkScope network = new CustomerLifecycleNetworkScope();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView balance, status, invoice;
    private EditText amount;
    private ScrollView depositScroll;
    private LinearLayout activeCard;
    private Button pay, payVa, copyVa, resumePayment, archive, refresh;
    private String vaNumber = "";
    private String invoiceId = "", paymentUrl = "";
    private boolean busy, available;
    private int cooldown;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) invoiceId = state.getString("duitku_invoice", "");
        ScrollView scroll = new ScrollView(this);
        depositScroll = scroll;
        scroll.setBackgroundColor(Color.parseColor("#F3F8FE"));
        LinearLayout content = column();
        content.setPadding(dp(16), dp(16), dp(16), dp(20));
        scroll.addView(content);
        setContentView(scroll);

        Button back = button("‹  Deposit TransPay", false);
        back.setContentDescription("Kembali dari Deposit TransPay");
        back.setOnClickListener(v -> finish());
        content.addView(back);

        DepositPresentation presentation = new DepositPresentation(this, false);
        LinearLayout balanceCard = card(content);
        balanceCard.setBackground(presentation.balance());
        TextView balanceTitle = label("Saldo TransPay", 13, true);
        balanceTitle.setTextColor(0xffdbeaff);
        balanceCard.addView(balanceTitle);
        balance = label("Memuat saldo…", 26, true);
        balance.setTextColor(Color.WHITE);
        balanceCard.addView(balance);

        activeCard = card(content);
        activeCard.setVisibility(View.GONE);
        activeCard.addView(label("Tagihan Aktif", 13, true));
        invoice = label("", 17, true);
        activeCard.addView(invoice);
        resumePayment = button("Lanjutkan Pembayaran", true);
        resumePayment.setOnClickListener(v -> openPayment());
        activeCard.addView(resumePayment);
        copyVa = button("Salin nomor VA", false);
        copyVa.setOnClickListener(v -> copyVirtualAccount());
        activeCard.addView(copyVa);
        archive = button("Arsipkan Tagihan", false);
        archive.setOnClickListener(v -> confirmArchive());
        activeCard.addView(archive);

        LinearLayout form = card(content);
        form.addView(label("Nominal Isi Saldo", 18, true));
        form.addView(label("Masukkan nominal untuk QRIS atau VA.", 13, false));
        amount = new EditText(this);
        amount.setSingleLine();
        amount.setInputType(InputType.TYPE_CLASS_NUMBER);
        amount.setHint("Rp 50.000");
        if (state != null) amount.setText(state.getString("duitku_amount", ""));
        presentation.amountField(amount);
        form.addView(amount);
        LinearLayout quick = new LinearLayout(this);
        for (int value : new int[]{10000, 50000, 100000}) {
            Button option = button(rupiah(value), false);
            option.setOnClickListener(v -> amount.setText(String.valueOf(value)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            params.topMargin = dp(8);
            if (quick.getChildCount() > 0) params.setMarginStart(dp(6));
            quick.addView(option, params);
        }
        form.addView(quick);
        form.addView(label("Metode Deposit", 16, true));
        pay = presentation.addMethod(form, DepositPresentation.Method.QRIS, () -> createInvoice("qris"));
        payVa = presentation.addMethod(form, DepositPresentation.Method.VA, () -> createInvoice("va"));
        presentation.addMethod(form, DepositPresentation.Method.MANUAL,
                () -> startActivity(new Intent(this, CustomerManualDepositActivity.class)));
        refresh = button("Cek Status", false);
        refresh.setOnClickListener(v -> refresh());
        form.addView(refresh, spacedRow());
        status = label("", 13, false);
        status.setVisibility(View.GONE);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(status);
        updateControls();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("duitku_invoice", invoiceId);
        state.putString("duitku_amount", amount.getText().toString());
    }

    private void refresh() {
        if (busy) return;
        if (invoiceId.isEmpty()) {
            loadActive("");
            return;
        }
        String id = invoiceId;
        run("Memeriksa pembayaran…", () -> post("status", id), result -> {
            JSONObject record = result.optJSONObject("deposit");
            if (result.optBoolean("success") && record != null) {
                balance.setText(rupiah(result.optInt("balance")));
                if ("PAID".equals(record.optString("status")) && !record.isNull("credited_at")) {
                    amount.setText("");
                    loadActive("Deposit berhasil. Saldo TransPay sudah bertambah.");
                    return;
                }
            }
            loadActive(result.optBoolean("provider_check_pending") ? "Menunggu konfirmasi pembayaran dari Duitku." : "");
        });
    }

    private void loadActive(String notice) {
        run(notice.isEmpty() ? "Memuat deposit…" : notice, () ->
                TransivaHttpRepository.getJsonOnce(this, url("active"), TIMEOUT), result -> {
            available = result.optBoolean("success") && result.optBoolean("available");
            if (result.optBoolean("success")) {
                balance.setText(rupiah(result.optInt("balance")));
                cooldown = result.optInt("cooldown_seconds");
                JSONObject current = result.optJSONObject("active");
                if (current == null) {
                    invoiceId = "";
                    paymentUrl = "";
                    vaNumber = "";
                    activeCard.setVisibility(View.GONE);
                } else {
                    showInvoice(current);
                }
            }
            if (!notice.isEmpty()) setStatus(notice);
            else if (!available) setStatus(result.optString("message", "Deposit otomatis belum dapat diperiksa."));
            else if (cooldown > 0) setStatus("Tunggu " + cooldown + " detik untuk membuat tagihan baru.");
            else if (invoiceId.isEmpty()) setStatus("Pilih nominal untuk membuat tagihan.");
            else setStatus("Tagihan aktif tersedia.");
            main.removeCallbacks(cooldownEnd);
            if (cooldown > 0) main.postDelayed(cooldownEnd, cooldown * 1000L);
        });
    }

    private final Runnable cooldownEnd = () -> { if (!isFinishing() && !busy) loadActive(""); };

    private void createInvoice(String method) {
        int value;
        try { value = Integer.parseInt(amount.getText().toString().trim()); }
        catch (NumberFormatException ignored) { value = 0; }
        if (value < 10000 || value > 5000000) {
            amount.requestFocus();
            amount.setError("Masukkan nominal Rp10.000 sampai Rp5.000.000.");
            return;
        }
        if ("va".equals(method) && value < 50000) {
            amount.requestFocus();
            amount.setError("Minimal deposit Virtual Account Rp50.000.");
            return;
        }
        final int deposit = value;
        final String key = UUID.randomUUID().toString();
        run("Menyiapkan tagihan…", () -> TransivaHttpRepository.postJsonIdempotent(this, url("create"),
                new JSONObject().put("amount", deposit).put("method", method), TIMEOUT, key), result -> {
            if (!result.optBoolean("success")) {
                String message = result.optString("message", "Tagihan belum dapat dibuat.");
                loadActive(message);
                return;
            }
            showInvoice(result);
            if (!vaNumber.isEmpty() || paymentUrl.isEmpty()) {
                setStatus(vaNumber.isEmpty() ? "Tagihan sedang disiapkan. Ketuk Cek Status." : "");
                depositScroll.post(() -> depositScroll.smoothScrollTo(0, 0));
            } else {
                openPayment();
            }
        });
    }

    private void showInvoice(JSONObject current) {
        invoiceId = current.optString("order_id");
        paymentUrl = current.optString("redirect_url");
        vaNumber = current.optString("va_number");
        String method = "va".equals(current.optString("method"))
                ? current.optString("bank", "Virtual Account") : "QRIS";
        invoice.setText(method + "\n" + rupiah(current.optInt("amount")) + "\n" + invoiceId
                + (vaNumber.isEmpty() ? "" : "\nNomor VA: " + vaNumber + "\nTransfer sesuai nominal tagihan."));
        activeCard.setVisibility(View.VISIBLE);
    }

    private void copyVirtualAccount() {
        android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
        if (clipboard != null) {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Virtual Account", vaNumber));
            setStatus("Nomor Virtual Account disalin.");
        }
    }

    private void openPayment() {
        Uri link = Uri.parse(paymentUrl);
        String host = link.getHost();
        if (!"https".equals(link.getScheme()) || link.getUserInfo() != null || link.getPort() != -1
                || !("passport.duitku.com".equals(host) || "app.duitku.com".equals(host) || "api.duitku.com".equals(host))) {
            setStatus("Halaman pembayaran belum tersedia. Ketuk Cek Status.");
            return;
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, link)); }
        catch (ActivityNotFoundException ignored) { setStatus("Browser untuk membuka Duitku tidak tersedia."); }
    }

    private void confirmArchive() {
        String id = invoiceId;
        new TransivaAlertDialogBuilder(this).setTitle("Arsipkan Tagihan?")
                .setMessage("Arsipkan hanya jika tagihan belum dibayar. Pembayaran yang sudah dilakukan tetap diperiksa.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Arsipkan", (d, which) ->
                        run("Mengarsipkan tagihan…", () -> post("cancel", id), result ->
                                loadActive(result.optString("message", "Status tagihan belum dapat diperiksa."))))
                .show();
    }

    private interface Request { JSONObject execute() throws Exception; }
    private interface Result { void accept(JSONObject data); }

    private void run(String message, Request request, Result result) {
        if (busy) return;
        busy = true;
        setStatus(message);
        updateControls();
        Runnable failed = () -> network.post(main, () -> {
            busy = false;
            setStatus("Koneksi bermasalah. Ketuk Cek Status untuk memuat ulang.");
            updateControls();
        });
        network.execute(() -> {
            try {
                JSONObject response = request.execute();
                network.post(main, () -> {
                    busy = false;
                    result.accept(response);
                    updateControls();
                });
            } catch (Exception ignored) { failed.run(); }
        }, failed);
    }

    private JSONObject post(String action, String id) throws Exception {
        return TransivaHttpRepository.postJson(this, url(action), new JSONObject().put("order_id", id), TIMEOUT);
    }

    private String url(String action) { return ApiConfig.server(DEPOSIT_API + action); }

    private void updateControls() {
        pay.setEnabled(!busy && available && invoiceId.isEmpty() && cooldown == 0);
        payVa.setEnabled(pay.isEnabled());
        copyVa.setVisibility(vaNumber.isEmpty() ? View.GONE : View.VISIBLE);
        copyVa.setEnabled(!busy);
        resumePayment.setEnabled(!busy && !paymentUrl.isEmpty());
        archive.setEnabled(!busy && !invoiceId.isEmpty());
        refresh.setEnabled(!busy);
    }

    private void setStatus(String message) {
        status.setText(message);
        status.setVisibility(android.text.TextUtils.isEmpty(message) ? View.GONE : View.VISIBLE);
    }

    private LinearLayout.LayoutParams spacedRow() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        return params;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout layout = column();
        layout.setPadding(dp(16), dp(16), dp(16), dp(16));
        layout.setBackground(background("#FFFFFF"));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        parent.addView(layout, params);
        return layout;
    }

    private TextView label(String value, int size, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(Color.parseColor("#113056"));
        label.setPadding(0, dp(6), 0, dp(6));
        if (bold) label.setTypeface(Typeface.DEFAULT_BOLD);
        return label;
    }

    private Button button(String value, boolean primary) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextColor(Color.parseColor(primary ? "#FFFFFF" : "#134C98"));
        button.setBackground(background(primary ? "#125CCA" : "#EDF4FE"));
        return button;
    }

    private GradientDrawable background(String color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.parseColor(color));
        shape.setCornerRadius(dp(16));
        return shape;
    }

    private String rupiah(int value) {
        NumberFormat money = NumberFormat.getCurrencyInstance(new Locale("id", "ID"));
        money.setMaximumFractionDigits(0);
        return money.format(value);
    }

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        network.destroy();
        super.onDestroy();
    }
}
