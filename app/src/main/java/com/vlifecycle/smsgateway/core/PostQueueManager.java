package com.vlifecycle.smsgateway.core;

import android.content.Context;

import com.vlifecycle.smsgateway.Utils.GatewayLogger;
import com.vlifecycle.smsgateway.data.LiveLogBuffer;
import com.vlifecycle.smsgateway.data.LogLine;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.vlifecycle.smsgateway.core.PushService.tellMainActivity;

public class PostQueueManager {
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();

    /**
     * Enqueue a POST. Optional secretHeader is sent verbatim as X-Secret.
     * No HMAC, no Bearer, no encryption.
     */
    public static void enqueue(Context context, String url, String payload, String contentType,
                               boolean logSuccess, int timeout, String secretHeader, LogLine logLine) {
        executor.execute(() ->
                postData(context, url, payload, contentType, logSuccess, timeout, secretHeader, logLine));
    }

    private static void postData(Context context, String targetUrl, String payload, String contentType,
                                 boolean logSuccess, int timeout, String secretHeader, LogLine logLine) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(targetUrl);
            conn = (HttpURLConnection) url.openConnection();

            int safeTimeout = Math.max(1, timeout);
            conn.setReadTimeout(safeTimeout * 1000);
            conn.setConnectTimeout(safeTimeout * 1000);
            conn.setRequestMethod("POST");
            conn.setDoInput(true);
            conn.setDoOutput(true);

            if (contentType != null) {
                conn.setRequestProperty("Content-Type", contentType);
            }
            if (secretHeader != null && !secretHeader.isEmpty()) {
                conn.setRequestProperty("X-Secret", secretHeader);
            }

            try (OutputStream os = conn.getOutputStream();
                 BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8))) {
                writer.write(payload);
                writer.flush();
            }

            int responseCode = conn.getResponseCode();

            if (responseCode >= 200 && responseCode < 300) {
                if (logLine != null) {
                    LiveLogBuffer.updateLatestStatus(logLine, "ACK [" + responseCode + "]");
                }
                tellMainActivity();
                GatewayLogger.log(context, "POST_SUCCESS", "URL: " + targetUrl + " | Code: " + responseCode);
                if (logSuccess) {
                    PushService.writeLog("SMS: POST : " + targetUrl + " : Code " + responseCode, context);
                }
            } else {
                if (logLine != null) {
                    LiveLogBuffer.updateLatestStatus(logLine, "FAIL [" + responseCode + "]");
                }
                tellMainActivity();
                GatewayLogger.log(context, "POST_FAIL", "HTTP " + responseCode + " | URL: " + targetUrl);
                PushService.writeLog("SMS: POST FAILED : " + targetUrl + " : HTTP " + responseCode, context);
            }
        } catch (Exception e) {
            if (logLine != null) {
                LiveLogBuffer.updateLatestStatus(logLine, "ERR");
            }
            tellMainActivity();
            GatewayLogger.log(context, "POST_ERROR", e.getMessage() + " | URL: " + targetUrl);
            PushService.writeLog("SMS: POST FAILED : " + targetUrl + " : " + e.getMessage(), context);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}