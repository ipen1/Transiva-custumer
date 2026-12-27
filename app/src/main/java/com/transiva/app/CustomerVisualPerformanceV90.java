package com.transiva.app;

/** Pure presentation budgets. Never supplies distances, estimates, or order state. */
final class CustomerVisualPerformanceV90 {
    private CustomerVisualPerformanceV90() {}

    static int bottomInset(boolean pip, boolean floatingMap, int bars, int ime) {
        if (pip) return 0;
        return floatingMap ? Math.max(0, ime) : Math.max(Math.max(0, bars), ime);
    }

    // Stable size buckets avoid a separate disk cache entry for every pixel of layout.
    static int imageEdge(int width, int height, boolean crop, long heapBytes) {
        boolean small = heapBytes <= 128L * 1024 * 1024;
        int cap = crop ? (small ? 512 : 1024) : (small ? 1024 : 2048);
        // Preserve-scale images may be zoomed, so keep their original budget.
        if (!crop || width <= 0 || height <= 0) return cap;
        long wanted = Math.max(width, height);
        int bucket = 256;
        while (bucket < wanted && bucket < cap) bucket *= 2;
        return Math.min(bucket, cap);
    }

    static int cacheKilobytes(long heapBytes) {
        return (int)Math.max(2048L, Math.min(24576L, heapBytes / 1024L / 16L));
    }

    static int retainedCacheKilobytes(int normal, boolean hidden) {
        return hidden ? Math.max(1, normal / 4) : Math.max(1, normal / 2);
    }

    static int markerCacheLimit(long heapBytes) {
        return heapBytes <= 128L * 1024 * 1024 ? 32 : 64;
    }
}
