package com.vlifecycle.smsgateway.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.vlifecycle.smsgateway.Utils.GatewayLogger;

public class HeartbeatReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        GatewayLogger.logHeartbeat(context);
    }
}
