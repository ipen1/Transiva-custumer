package com.transiva.app;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class TransShopPageRequest {
    interface Result {
        void receive(JSONObject page);
    }

    private static final int MAX_RESPONSE = 1024 * 1024;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private Future<?> pending;
    private int generation;

    static Uri.Builder url(String mode, String category, String query, String cursor) {
        Uri.Builder builder = Uri.parse("https://transiva.my.id/server/transshop_catalog.php").buildUpon()
                .appendQueryParameter("mode", mode);
        if (category != null && !category.isEmpty()) builder.appendQueryParameter("category", category);
        if (!query.isEmpty()) builder.appendQueryParameter("q", query);
        if (!cursor.isEmpty()) builder.appendQueryParameter("cursor", cursor);
        return builder;
    }

    void load(Uri uri, String arrayKey, Result callback) {
        cancel();
        int requested = generation;
        pending = network.submit(() -> {
            JSONObject page = read(uri, arrayKey);
            if (!Thread.currentThread().isInterrupted()) main.post(() -> {
                if (requested == generation) callback.receive(page);
            });
        });
    }

    private JSONObject read(Uri uri, String arrayKey) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
            connection.setConnectTimeout(6500);
            connection.setReadTimeout(9000);
            connection.setInstanceFollowRedirects(false);
            if (connection.getResponseCode() != 200) return null;
            try (InputStream stream = connection.getInputStream();
                 ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int size;
                while (!Thread.currentThread().isInterrupted() && (size = stream.read(buffer)) != -1) {
                    if (body.size() + size > MAX_RESPONSE) throw new IOException("Catalog response too large");
                    body.write(buffer, 0, size);
                }
                if (Thread.currentThread().isInterrupted()) return null;
                JSONObject result = new JSONObject(body.toString("UTF-8"));
                return result.optBoolean("success") && result.optJSONArray(arrayKey) != null
                        && result.has("next_cursor") ? result : null;
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    void cancel() {
        generation++;
        if (pending != null) pending.cancel(true);
    }

    void close() {
        cancel();
        network.shutdownNow();
    }
}
