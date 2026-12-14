package com.transiva.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

enum CustomerAdditionalService {
    TITIP("TransTitip", "Pilih toko di peta, driver belikan", R.drawable.home_ic_service_titip_premium),
    BARBER("TransBarber", "Lihat barbershop di sekitar", R.drawable.home_ic_service_barber_premium),
    DIGITAL("TransDigital", "Pulsa, paket data, voucher game dan tagihan", R.drawable.home_ic_service_digital_premium),
    SURPRISE("Surprise", "Menu istimewa segera hadir", R.drawable.home_ic_service_surprise_premium);

    final String title;
    final String description;
    final int artwork;

    CustomerAdditionalService(String title, String description, int artwork) {
        this.title = title;
        this.description = description;
        this.artwork = artwork;
    }

    static CustomerAdditionalService find(String name) {
        if ("TransMart".equalsIgnoreCase(name)) return DIGITAL;
        for (CustomerAdditionalService service : values()) {
            if (service.title.equalsIgnoreCase(name)) return service;
        }
        return null;
    }

    void open(Activity activity) {
        switch (this) {
            case TITIP:
                activity.startActivity(new Intent(activity, TransShopLegacyActivity.class));
                break;
            case SURPRISE:
                announce(activity, description);
                break;
            case BARBER:
                activity.startActivity(new Intent(activity, TransBarberActivity.class));
                break;
            case DIGITAL:
                if (activity instanceof CustomerAdaptiveActivity) {
                    // Keep the existing service-access settings for the replaced tile.
                    ((CustomerAdaptiveActivity) activity).openCustomerService("digital", () -> openDigitalStore(activity));
                }
                break;
        }
    }

    private void openDigitalStore(Activity activity) {
        Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse("https://transiva.gamesquad.id/"));
        // A null session opens a standalone Custom Tab in compatible browsers.
        Bundle customTab = new Bundle();
        customTab.putBinder("android.support.customtabs.extra.SESSION", null);
        browser.putExtras(customTab);
        try {
            activity.startActivity(browser);
        } catch (ActivityNotFoundException error) {
            announce(activity, "Pasang browser untuk membuka TransDigital.");
        }
    }

    private void announce(Activity activity, String message) {
        new TransivaAlertDialogBuilder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Tutup", null)
                .show();
    }
}
