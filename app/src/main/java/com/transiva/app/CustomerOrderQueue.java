package com.transiva.app;

import org.json.JSONObject;

final class CustomerOrderQueue {
    private CustomerOrderQueue() {}

    static boolean isQueued(JSONObject snapshot) {
        return snapshot.optBoolean("queued", snapshot.optInt("queue_position") > 0);
    }

    static int waitPosition(JSONObject snapshot) {
        return Math.max(0, snapshot.optInt("queue_wait_position"));
    }
}
