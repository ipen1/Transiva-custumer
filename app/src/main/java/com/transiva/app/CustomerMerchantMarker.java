package com.transiva.app;

import java.util.Locale;

final class CustomerMerchantMarker {
    private CustomerMerchantMarker() {}

    static int resource(String service) {
        switch (kind(service)) {
            case "food": return R.drawable.map_merchant_food;
            case "shop": return R.drawable.map_merchant_shop;
            case "barber": return R.drawable.map_merchant_barber;
            default: return 0;
        }
    }

    static String title(String service, String fallback) {
        switch (kind(service)) {
            case "food": return "TransFood";
            case "shop": return "TransShop";
            case "barber": return "TransBarber";
            default: return fallback;
        }
    }

    private static String kind(String raw) {
        String value = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replace(" ", "");
        switch (value) {
            case "food": case "transfood": return "food";
            case "shop": case "transshop": case "transmart": case "transtitip": return "shop";
            case "barber": case "transbarber": return "barber";
            default: return "";
        }
    }
}
