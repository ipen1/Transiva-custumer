package com.transiva.app;

import android.app.Activity;
import android.content.Intent;

enum CustomerAdditionalService {
    TITIP("TransTitip", "Pilih toko di peta, driver belikan", R.drawable.home_ic_service_titip_premium),
    BARBER("TransBarber", "Lihat barbershop di sekitar", R.drawable.home_ic_service_barber_premium),
    DIGITAL("TransDigital", "Pulsa, paket data dan voucher", R.drawable.home_ic_service_digital_premium),
    MART("TransMart", "Belanja kebutuhan harian dari toko mitra", R.drawable.home_ic_service_mart_premium),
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
            case MART:
                if (activity instanceof CustomerAdaptiveActivity) {
                    ((CustomerAdaptiveActivity) activity).openCustomerService("mart",
                            () -> announce(activity, "TransMart akan segera tersedia."));
                }
                break;
            case BARBER:
                activity.startActivity(new Intent(activity, TransBarberActivity.class));
                break;
            case DIGITAL:
                announce(activity, description + " segera tersedia.");
                break;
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
