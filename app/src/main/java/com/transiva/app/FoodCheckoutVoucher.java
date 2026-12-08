package com.transiva.app;

/** Tracks the voucher preview for one fare quote and ignores stale replies. */
final class FoodCheckoutVoucher {
    private String key = "";

    boolean begin(int generation, String code, double gross, double fare) {
        String next = generation + ":" + code + ":" + Math.round(gross) + ":" + fare;
        if (next.equals(key)) return false;
        key = next;
        return true;
    }

    String current() { return key; }
    boolean matches(String preview) { return key.equals(preview); }
    void invalidate() { key = ""; }
}
