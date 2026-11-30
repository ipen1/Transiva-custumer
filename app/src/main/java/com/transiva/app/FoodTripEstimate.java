package com.transiva.app;

import org.json.JSONObject;
import java.text.NumberFormat;
import java.util.Locale;

final class FoodTripEstimate {
    private FoodTripEstimate() {}

    static String checkoutLabel(JSONObject data) {
        JSONObject eta = data == null ? null : data.optJSONObject("delivery_estimate");
        if (eta == null || eta.optInt("travel_min") <= 0 || eta.optInt("travel_max") < eta.optInt("travel_min")) return "";
        NumberFormat distance = NumberFormat.getNumberInstance(new Locale("id", "ID"));
        distance.setMaximumFractionDigits(1);
        String basis="straight_line_estimate".equals(eta.optString("basis")) ? " km garis lurus" : " km lewat jalan";
        return distance.format(eta.optDouble("distance_km", 0)) + basis + " · perkiraan "
                + eta.optInt("travel_min") + "–" + eta.optInt("travel_max") + " menit perjalanan. Waktu siapkan makanan terpisah.";
    }
}
