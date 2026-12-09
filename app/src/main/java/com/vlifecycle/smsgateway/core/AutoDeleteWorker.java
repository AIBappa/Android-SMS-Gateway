package com.vlifecycle.smsgateway.core;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.vlifecycle.smsgateway.Utils.GatewayLogger;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.TimeUnit;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

public class AutoDeleteWorker extends Worker {

    private static final int BATCH_SIZE = 500;
    private static final String WORK_NAME = "AutoDelete";

    public AutoDeleteWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        SharedPreferences sp = ctx.getSharedPreferences("pref", 0);

        if (!sp.getBoolean("auto_delete_enabled", false)) {
            return Result.success();
        }

        int cap = sp.getInt("auto_delete_message_cap", 10000);
        if (cap <= 0) return Result.success();

        try {
            int deleted = runFifoCleanup(ctx, cap);

            sp.edit()
                    .putLong("auto_delete_last_run_at", System.currentTimeMillis())
                    .putInt("auto_delete_last_run_count", deleted)
                    .apply();

            GatewayLogger.log(ctx, "SYSTEM",
                    "Auto-Delete (FIFO) complete. Cap=" + cap + ", deleted=" + deleted);
            PushService.writeLog("AUTO-DELETE: removed " + deleted + " (cap " + cap + ")", ctx);
        } catch (Exception e) {
            GatewayLogger.log(ctx, "ERROR", "Auto-Delete failed: " + e.getMessage());
        }
        return Result.success();
    }

    private int runFifoCleanup(Context ctx, int cap) {
        ContentResolver cr = ctx.getContentResolver();
        Uri inboxUri = Telephony.Sms.Inbox.CONTENT_URI;

        int count = 0;
        try (Cursor c = cr.query(inboxUri, new String[]{"_id"}, null, null, null)) {
            if (c != null) count = c.getCount();
        }

        int excess = count - cap;
        if (excess <= 0) return 0;

        int totalDeleted = 0;
        while (excess > 0) {
            int batch = Math.min(excess, BATCH_SIZE);

            List<String> ids = new ArrayList<>(batch);
            try (Cursor c = cr.query(inboxUri, new String[]{"_id"}, null, null, "date ASC, _id ASC")) {
                if (c == null) break;
                int idCol = c.getColumnIndexOrThrow("_id");
                int read = 0;
                while (c.moveToNext() && read < batch) {
                    ids.add(String.valueOf(c.getLong(idCol)));
                    read++;
                }
            }
            if (ids.isEmpty()) break;

            StringBuilder sel = new StringBuilder("_id IN (");
            String[] args = new String[ids.size()];
            for (int i = 0; i < ids.size(); i++) {
                if (i > 0) sel.append(",");
                sel.append("?");
                args[i] = ids.get(i);
            }
            sel.append(")");

            int rows = cr.delete(inboxUri, sel.toString(), args);
            if (rows <= 0) break;

            totalDeleted += rows;
            excess -= rows;
        }
        return totalDeleted;
    }

    // -------- Scheduling --------

    public static void schedule(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences("pref", 0);
        if (!sp.getBoolean("auto_delete_enabled", false)) {
            WorkManager.getInstance(ctx).cancelUniqueWork(WORK_NAME);
            return;
        }

        int intervalHours = Math.max(1, Math.min(168,
                sp.getInt("auto_delete_interval_hours", 24)));
        String startTime = sp.getString("auto_delete_starting_time", "02:00");
        int[] hm = parseHHmm(startTime);
        long delayMs = computeDelayToNextRun(hm[0], hm[1], intervalHours);

        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                AutoDeleteWorker.class, intervalHours, TimeUnit.HOURS)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(new Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build())
                .build();

        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request);
    }

    public static void runNow(Context ctx) {
        androidx.work.OneTimeWorkRequest req =
                new androidx.work.OneTimeWorkRequest.Builder(AutoDeleteWorker.class).build();
        WorkManager.getInstance(ctx).enqueue(req);
    }

    private static int[] parseHHmm(String s) {
        try {
            String[] parts = s.split(":");
            return new int[]{ Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) };
        } catch (Exception e) {
            return new int[]{ 2, 0 };
        }
    }

    private static long computeDelayToNextRun(int startHour, int startMinute, int intervalHours) {
        Calendar now = Calendar.getInstance();
        Calendar anchor = Calendar.getInstance();
        anchor.set(Calendar.HOUR_OF_DAY, startHour);
        anchor.set(Calendar.MINUTE, startMinute);
        anchor.set(Calendar.SECOND, 0);
        anchor.set(Calendar.MILLISECOND, 0);

        long intervalMs = intervalHours * 3600_000L;
        long nowMs = now.getTimeInMillis();
        long anchorMs = anchor.getTimeInMillis();
        if (anchorMs <= nowMs) {
            long k = ((nowMs - anchorMs) / intervalMs) + 1;
            anchorMs += k * intervalMs;
        }
        return anchorMs - nowMs;
    }
}