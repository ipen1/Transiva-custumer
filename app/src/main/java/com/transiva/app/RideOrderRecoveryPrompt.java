package com.transiva.app;

import android.app.Activity;
import android.content.Intent;

final class RideOrderRecoveryPrompt {
    private RideOrderRecoveryPrompt() {}

    static boolean show(Activity host, String checkoutUrl) {
        if (host.isFinishing() || host.isDestroyed() || !ReliableOrderClient.hasRideRecovery(host)) return false;
        CustomerTransportSession owner = CustomerTransportSession.capture(host);
        new TransivaAlertDialogBuilder(host)
                .setTitle("Periksa pesanan sebelumnya")
                .setMessage("Jika koneksi sempat putus, periksa apakah pesanan sebelumnya sudah tercatat.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Periksa pesanan", (dialog, which) -> {
                    Runnable unavailable = () -> host.runOnUiThread(() -> {
                        if (active(host, owner)) result(host, "", "Status belum bisa diperiksa. Coba lagi saat koneksi stabil.");
                    });
                    TransivaNetworkExecutor.execute(() -> {
                        try {
                            String id = ReliableOrderClient.recoverRide(host, checkoutUrl);
                            host.runOnUiThread(() -> {
                                if (!active(host, owner)) return;
                                if (id.isEmpty()) {
                                    result(host, "", "Server belum menemukan pesanan yang tercatat. Anda dapat kembali dan melanjutkan pemesanan.");
                                } else {
                                    result(host, id, "Pesanan " + id + " sudah tercatat.");
                                }
                            });
                        } catch (Exception error) {
                            unavailable.run();
                        }
                    }, unavailable);
                }).show();
        return true;
    }

    private static boolean active(Activity host, CustomerTransportSession owner) {
        return !host.isFinishing() && !host.isDestroyed() && owner.matches(host);
    }

    static void result(Activity host, String id, String message) {
        new TransivaAlertDialogBuilder(host)
                .setTitle(id.isEmpty() ? "Status pesanan" : "Pesanan ditemukan")
                .setMessage(message)
                .setNegativeButton("Tutup", null)
                .setPositiveButton("Buka Aktivitas", (dialog, which) -> {
                    host.startActivity(new Intent(host, CustomerHistoryActivity.class));
                    if (!id.isEmpty()) ReliableOrderClient.acknowledgeRide(host, id);
                    host.finish();
                }).show();
    }
}
