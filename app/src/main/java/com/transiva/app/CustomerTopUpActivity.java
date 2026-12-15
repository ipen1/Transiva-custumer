package com.transiva.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;

public class CustomerTopUpActivity extends DepositTopUpScreen {
    private static final int TIMEOUT = 25000;
    private final Handler callback = new Handler(Looper.getMainLooper());
    private final CustomerLifecycleNetworkScope network = new CustomerLifecycleNetworkScope();

    @Override protected boolean darkMode() { return CustomerAppSettings.isDarkMode(this); }
    @Override protected void applyAppearance() { CustomerAppSettings.apply(this); }
    @Override protected String balanceLabel() { return "Saldo TransPay"; }
    @Override protected Class<CustomerManualDepositActivity> manualActivity() { return CustomerManualDepositActivity.class; }
    @Override protected void checkout(Uri uri, String method) { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }

    @Override protected void startRequest(String action, JSONObject body, String key, Result result, Runnable failed) {
        String path = action.startsWith("history?") ? "manual_deposit_history.php" + action.substring("history".length())
                : "customer_duitku_deposit.php?action=" + action;
        String url = ApiConfig.server(path);
        Runnable reportFailure = () -> network.post(callback, failed);
        network.execute(() -> {
            try {
                JSONObject answer;
                if (body == null) answer = TransivaHttpRepository.getJsonOnce(this, url, TIMEOUT);
                else if (key != null) answer = TransivaHttpRepository.postJsonIdempotent(this, url, body, TIMEOUT, key);
                else answer = TransivaHttpRepository.postJson(this, url, body, TIMEOUT);
                network.post(callback, () -> result.accept(answer));
            } catch (TransivaHttpRepository.ServerResponseException error) {
                if (error.response == null) reportFailure.run();
                else network.post(callback, () -> result.accept(error.response));
            } catch (Exception error) {
                reportFailure.run();
            }
        }, reportFailure);
    }

    @Override protected void onDestroy() {
        callback.removeCallbacksAndMessages(null);
        network.destroy();
        super.onDestroy();
    }
}
