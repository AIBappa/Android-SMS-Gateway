package com.vlifecycle.smsgateway;

import android.app.AlarmManager;
import android.app.Application;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import com.vlifecycle.smsgateway.Utils.GatewayLogger;
import com.vlifecycle.smsgateway.core.AutoDeleteWorker;
import com.vlifecycle.smsgateway.core.HeartbeatReceiver;
import com.vlifecycle.smsgateway.core.R2ExportWorker;

import java.util.UUID;

public class Aplikasi extends Application {

    public static Application app;
    public static String secret;
    private SharedPreferences sp;

    @Override
    public void onCreate() {
        super.onCreate();
        this.app = this;
        ObjectBox.init(this);
        sp = getSharedPreferences("pref", 0);

        // Device ID: generated once, used for D1 attribution
        if (sp.getString("device_id", null) == null) {
            sp.edit().putString("device_id", UUID.randomUUID().toString()).apply();
        }

        // Legacy `secret` retained only to avoid breaking old prefs; no longer used
        // for any auth. Can be removed in a future migration.
        secret = sp.getString("secret", null);
        if (secret == null) {
            secret = UUID.randomUUID().toString();
            sp.edit().putString("secret", secret).apply();
        }

        scheduleHeartbeat();

        // Schedule both background workers based on current settings
        AutoDeleteWorker.schedule(this);
        R2ExportWorker.schedule(this);
    }

    private void scheduleHeartbeat() {
        Intent intent = new Intent(this, HeartbeatReceiver.class);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) {
            alarmManager.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis(),
                    AlarmManager.INTERVAL_DAY,
                    pendingIntent);
            GatewayLogger.log(this, "SYSTEM", "Heartbeat scheduled");
        }
    }
}