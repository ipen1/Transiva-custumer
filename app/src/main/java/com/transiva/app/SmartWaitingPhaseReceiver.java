package com.transiva.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class SmartWaitingPhaseReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        SmartWaitingNotification.promoteToPaid(context, intent.getIntExtra("notification_id", -1),
                intent.getLongExtra("free_deadline", 0));
    }
}
