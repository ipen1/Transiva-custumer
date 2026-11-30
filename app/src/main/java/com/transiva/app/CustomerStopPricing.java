package com.transiva.app;

import org.json.JSONObject;

final class CustomerStopPricing {
    private CustomerStopPricing() {}

    static int maxStops(JSONObject rule) {
        return rule == null ? 2 : Math.max(0, Math.min(2, rule.optInt("max_stops", 2)));
    }

    static String freeTime(JSONObject rule) {
        int seconds = Math.max(0, rule.optInt("free_seconds"));
        int minutes = seconds / 60;
        int remainder = seconds % 60;
        if (minutes == 0 && remainder > 0) return remainder + " detik";
        return minutes + " menit" + (remainder == 0 ? "" : " " + remainder + " detik");
    }

    static int stopFee(JSONObject rule, JSONObject quote, int count) {
        if (quote != null) return quote.optInt("stop_fee");
        return rule == null ? 0 : rule.optInt("stop_fee") * count;
    }
}
