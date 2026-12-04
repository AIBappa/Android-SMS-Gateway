package com.vlifecycle.smsgateway.core;

import static com.vlifecycle.smsgateway.core.PushService.writeLog;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.util.Log;

import com.vlifecycle.smsgateway.ObjectBox;
import com.vlifecycle.smsgateway.data.LogLine;
import com.vlifecycle.smsgateway.data.PrefixRule;
import com.vlifecycle.smsgateway.data.PrefixRule_;

import org.json.JSONObject;

import java.util.List;

import io.objectbox.Box;

public class SmsListener extends BroadcastReceiver {

    SharedPreferences sp;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (sp == null) sp = context.getSharedPreferences("pref", 0);

        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;

        for (SmsMessage smsMessage : Telephony.Sms.Intents.getMessagesFromIntent(intent)) {
            String from = smsMessage.getOriginatingAddress();
            String body = smsMessage.getMessageBody();
            String timestamp = smsMessage.getTimestampMillis() + "";

            Log.i("SMS From", from);
            Log.i("SMS Body", body);

            LogLine logLine = writeLog("SMS: RECEIVED : " + from + " " + body, context);

            if (!sp.getBoolean("gateway_on", true)) {
                writeLog("GATEWAY OFF: SMS NOT ROUTED", context);
                // D1 backup still fires even when gateway is off
                postToD1Backup(context, from, body, timestamp, "", "GATEWAY_OFF");
                continue;
            }

            // ---- Stage 1: Universal Filters (gate for routing only) ----
            boolean passed = true;
            String filterResult = "PASSED";

            if (sp.getBoolean("filter_country_enabled", false)) {
                if (!passesCountryFilter(from, sp.getString("filter_country_list", ""))) {
                    passed = false;
                    filterResult = "FILTERED_COUNTRY";
                }
            }
            if (passed && sp.getBoolean("filter_length_enabled", false)) {
                if (!passesLengthFilter(body, sp.getString("filter_length_list", ""))) {
                    passed = false;
                    filterResult = "FILTERED_LENGTH";
                }
            }

            // ---- Stage 2: Prefix routing (only if passed) ----
            PrefixRule matchedRule = null;
            if (passed) {
                matchedRule = findMatchingPrefixRule(body);
            }

            if (!passed) {
                writeLog("SMS: " + filterResult + " : " + from + " " + body, context);
            } else if (matchedRule == null) {
                writeLog("SMS: NO MATCHING PREFIX : " + from + " " + body, context);
            }

            if (passed && matchedRule != null) {
                postToPrefixWebhook(context, matchedRule, from, body, timestamp, logLine);
            }

            // ---- Stage 3: D1 backup (ALWAYS, if enabled) ----
            postToD1Backup(context, from, body, timestamp,
                    matchedRule != null ? matchedRule.prefix : "",
                    filterResult);
        }
    }

    // ---- Country filter ----
    // Allow-list semantics: numeric senders must start with one of the codes.
    // Alphanumeric senders (shortcodes) bypass the filter.
    private boolean passesCountryFilter(String from, String countryList) {
        if (from == null || from.isEmpty()) return true;
        if (!from.matches("^\\+?[0-9]+$")) return true;  // not a numeric MSISDN → bypass
        if (countryList == null || countryList.isEmpty()) return true;
        for (String code : countryList.split(",")) {
            String c = code.trim();
            if (!c.isEmpty() && from.startsWith(c)) return true;
            if (!c.isEmpty() && from.startsWith("+" + c)) return true;
        }
        return false;
    }

    // ---- Length filter ----
    // Exact-match list: body length must equal one of the listed values.
    private boolean passesLengthFilter(String body, String lengthList) {
        if (lengthList == null || lengthList.isEmpty()) return true;
        int len = body == null ? 0 : body.length();
        for (String s : lengthList.split(",")) {
            try {
                if (!s.trim().isEmpty() && len == Integer.parseInt(s.trim())) return true;
            } catch (Exception e) { /* ignore malformed entries */ }
        }
        return false;
    }

    // ---- Prefix router ----
    // Longest matching prefix wins; empty prefix acts as catch-all.
    private PrefixRule findMatchingPrefixRule(String body) {
        if (body == null) return null;
        Box<PrefixRule> box = ObjectBox.get().boxFor(PrefixRule.class);
        List<PrefixRule> rules = box.query()
                .equal(PrefixRule_.enabled, true)
                .build()
                .find();

        PrefixRule best = null;
        int bestLen = -1;
        for (PrefixRule r : rules) {
            boolean matches = r.prefix == null || r.prefix.isEmpty() || body.startsWith(r.prefix);
            if (matches) {
                int len = (r.prefix == null) ? 0 : r.prefix.length();
                if (len > bestLen) {
                    bestLen = len;
                    best = r;
                }
            }
        }
        return best;
    }

    private void postToPrefixWebhook(Context context, PrefixRule rule, String from, String body,
                                     String timestamp, LogLine logLine) {
        try {
            JSONObject json = new JSONObject();
            json.put("from", from);
            json.put("message", body);
            json.put("type", "received");
            json.put("timestamp", timestamp);
            json.put("prefix", rule.prefix == null ? "" : rule.prefix);

            int timeout = sp.getInt("network_timeout", 15);
            boolean logSuccess = sp.getBoolean("log_post_success", false);

            PostQueueManager.enqueue(context, rule.webhookUrl, json.toString(),
                    "application/json", logSuccess, timeout, rule.secret, logLine);
        } catch (Exception e) {
            writeLog("SMS: PREFIX POST ERROR : " + e.getMessage(), context);
        }
    }

    private void postToD1Backup(Context context, String from, String body, String timestamp,
                                String prefix, String filterResult) {
        if (!sp.getBoolean("d1_backup_enabled", false)) return;

        String url = sp.getString("d1_backup_url", "");
        if (url.isEmpty() || !url.startsWith("http")) return;

        try {
            JSONObject json = new JSONObject();
            json.put("from", from);
            json.put("message", body);
            json.put("type", "received");
            json.put("timestamp", timestamp);
            json.put("prefix", prefix == null ? "" : prefix);
            json.put("matched", !prefix.isEmpty());
            json.put("filter_result", filterResult);
            json.put("device_id", sp.getString("device_id", ""));

            int timeout = sp.getInt("d1_backup_timeout", 15);
            String secret = sp.getString("d1_backup_secret", "");

            PostQueueManager.enqueue(context, url, json.toString(),
                    "application/json", false, timeout, secret, null);
        } catch (Exception e) {
            writeLog("D1 BACKUP ERROR : " + e.getMessage(), context);
        }
    }

    /**
     * Legacy helper used by PushService (sent/delivered status) — plain JSON, no crypto.
     */
    public static void sendPOST(String urlPost, String from, String msg, String tipe,
                                Context context, String msgTimestamp, LogLine logLine) {
        if (urlPost == null || !urlPost.startsWith("http")) return;
        if (from == null) from = "";

        SharedPreferences sp = context.getSharedPreferences("pref", 0);
        int timeout = sp.getInt("network_timeout", 15);
        boolean logSuccess = sp.getBoolean("log_post_success", false);

        try {
            JSONObject json = new JSONObject();
            json.put("from", from);
            json.put("message", msg);
            json.put("type", tipe);
            json.put("timestamp", msgTimestamp);

            PostQueueManager.enqueue(context, urlPost, json.toString(),
                    "application/json", logSuccess, timeout, null, logLine);
        } catch (Exception e) {
            writeLog("SMS: POST ERROR : " + e.getMessage(), context);
        }
    }

    /** Backward-compatible overload without LogLine. */
    public static void sendPOST(String urlPost, String from, String msg, String tipe,
                                Context context, String msgTimestamp) {
        sendPOST(urlPost, from, msg, tipe, context, msgTimestamp, null);
    }
}