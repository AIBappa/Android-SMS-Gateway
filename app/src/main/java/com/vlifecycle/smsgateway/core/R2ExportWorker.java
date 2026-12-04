package com.vlifecycle.smsgateway.core;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.vlifecycle.smsgateway.Utils.GatewayLogger;
import com.vlifecycle.smsgateway.data.LiveLogBuffer;
import com.vlifecycle.smsgateway.data.LogLine;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class R2ExportWorker extends Worker {

    private static final String WORK_NAME = "R2Export";

    public R2ExportWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        SharedPreferences sp = ctx.getSharedPreferences("pref", 0);

        if (!sp.getBoolean("r2_export_enabled", false)) return Result.success();

        String url = sp.getString("r2_export_url", "");
        String secret = sp.getString("r2_export_secret", "");
        if (url.isEmpty() || !url.startsWith("http")) return Result.success();

        List<LogLine> lines = LiveLogBuffer.getLogs();
        if (lines.isEmpty()) return Result.success();

        try {
            JSONArray arr = new JSONArray();
            for (LogLine ll : lines) {
                JSONObject o = new JSONObject();
                o.put("time", ll.time);
                o.put("date", ll.date);
                o.put("message", ll.message);
                o.put("status", ll.status == null ? "" : ll.status);
                arr.put(o);
            }

            int timeout = sp.getInt("network_timeout", 15);
            boolean ok = postJson(url, arr.toString(), secret, timeout);

            if (ok) {
                sp.edit()
                        .putLong("r2_last_export_at", System.currentTimeMillis())
                        .putInt("r2_last_export_count", lines.size())
                        .apply();
                LiveLogBuffer.clear();
                GatewayLogger.log(ctx, "SYSTEM", "R2 export OK (" + lines.size() + " lines)");
            } else {
                GatewayLogger.log(ctx, "INTERRUPT", "R2 export failed — retaining buffer");
            }
        } catch (Exception e) {
            GatewayLogger.log(ctx, "ERROR", "R2 export error: " + e.getMessage());
        }
        return Result.success();
    }

    private boolean postJson(String urlStr, String payload, String secret, int timeoutSec) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            int t = Math.max(1, timeoutSec);
            conn.setReadTimeout(t * 1000);
            conn.setConnectTimeout(t * 1000);
            conn.setRequestMethod("POST");
            conn.setDoInput(true);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            if (secret != null && !secret.isEmpty()) {
                conn.setRequestProperty("X-Secret", secret);
            }
            try (OutputStream os = conn.getOutputStream();
                 BufferedWriter w = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8))) {
                w.write(payload);
                w.flush();
            }
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // -------- Scheduling --------

    public static void schedule(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences("pref", 0);
        if (!sp.getBoolean("r2_export_enabled", false)) {
            WorkManager.getInstance(ctx).cancelUniqueWork(WORK_NAME);
            return;
        }
        int interval = Math.max(1, Math.min(168,
                sp.getInt("r2_export_interval_hours", 1)));

        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(
                R2ExportWorker.class, interval, TimeUnit.HOURS)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build())
                .build();

        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, req);
    }

    public static void runNow(Context ctx) {
        androidx.work.OneTimeWorkRequest req =
                new androidx.work.OneTimeWorkRequest.Builder(R2ExportWorker.class)
                        .setConstraints(new Constraints.Builder()
                                .setRequiredNetworkType(NetworkType.CONNECTED)
                                .build())
                        .build();
        WorkManager.getInstance(ctx).enqueue(req);
    }
}