package com.vlifecycle.smsgateway.core;

import android.app.Activity;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.telephony.SmsManager;

import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.vlifecycle.smsgateway.Aplikasi;
import com.vlifecycle.smsgateway.Utils.Fungsi;
import com.vlifecycle.smsgateway.Utils.SimUtil;
import com.vlifecycle.smsgateway.data.LiveLogBuffer;
import com.vlifecycle.smsgateway.data.LogLine;

import java.util.Calendar;

/**
 * Background service that:
 *  - registers SMS sent/delivered broadcast receivers
 *  - retries failed sends via SimUtil
 *  - logs send/delivery status to the local live log (RAM only)
 *  - provides the shared writeLog() helper used by SmsListener
 *
 * The app is receive-only: outgoing SMS are only those the user sends via the
 * phone's normal SMS UI. Their statuses are logged locally but NOT POSTed
 * anywhere — the legacy urlPost forwarding has been removed.
 */
public class PushService extends Service {

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public static Context context;

    BroadcastReceiver deliveredReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context arg0, Intent arg1) {
            String msg = null;
            switch (getResultCode()) {
                case Activity.RESULT_OK:
                    msg = "success";
                    break;
                case Activity.RESULT_CANCELED:
                    msg = "failed";
                    break;
            }
            if (msg != null) {
                writeLog("DELIVERED: " + msg + " : " + arg1.getStringExtra("number"), arg0);
            }
        }
    };

    BroadcastReceiver sentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context arg0, Intent arg1) {
            String msg = null;
            switch (getResultCode()) {
                case Activity.RESULT_OK:
                    msg = "success";
                    break;
                case SmsManager.RESULT_ERROR_GENERIC_FAILURE:
                    msg = "Generic failure";
                    break;
                case SmsManager.RESULT_ERROR_NO_SERVICE:
                    msg = "No service";
                    break;
                case SmsManager.RESULT_ERROR_NULL_PDU:
                    msg = "Null PDU";
                    break;
                case SmsManager.RESULT_ERROR_RADIO_OFF:
                    msg = "Radio off";
                    break;
            }

            // Retry up to 3 times on failure (10s apart) via the same SIM
            if (msg != null && !msg.equals("success")) {
                int retry = arg1.getIntExtra("retry", 0);
                if (retry < 3) {
                    PushService.writeLog("SENT FAILED: " + msg, context);
                    PushService.writeLog("RETRY SEND SMS in 10s #" + (retry + 1), context);
                    new Handler().postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            String number = arg1.getStringExtra("number");
                            int simID = arg1.getIntExtra("simID", 0);
                            String centerNum = arg1.getStringExtra("centerNum");
                            String smsText = arg1.getStringExtra("smsText");
                            int retry = arg1.getIntExtra("retry", 0);
                            retry++;
                            SimUtil.sendSMS(context, simID, number, centerNum, smsText, retry);
                        }
                    }, 10000);
                    return;
                }
            }

            if (msg != null) {
                writeLog("SENT: " + msg + " : " + arg1.getStringExtra("number"), arg0);
            }
        }
    };

    @Override
    public void onCreate() {
        context = this;
        registerReceiver(sentReceiver, new IntentFilter(Fungsi.SENT));
        registerReceiver(deliveredReceiver, new IntentFilter(Fungsi.DELIVERED));
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(sentReceiver);
        unregisterReceiver(deliveredReceiver);
        super.onDestroy();
    }

    public static void tellMainActivity() {
        Intent i = new Intent("MainActivity");
        i.putExtra("newMessage", "newMessage");
        if (context == null) context = Aplikasi.app;
        LocalBroadcastManager.getInstance(context).sendBroadcast(i);
    }

    static public LogLine writeLog(String message, Context cx) {
        try {
            SharedPreferences sp = cx.getSharedPreferences("pref", 0);
            int maxEntries = sp.getInt("live_stream_max", 100);
            LiveLogBuffer.setMaxEntries(maxEntries);
        } catch (Exception e) {
            // ignore
        }

        LogLine ll = new LogLine();
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(System.currentTimeMillis());
        ll.time = cal.getTimeInMillis();
        ll.date = cal.get(Calendar.YEAR) + "-" + (cal.get(Calendar.MONTH) + 1) + "-"
                + cal.get(Calendar.DAY_OF_MONTH) + " " + cal.get(Calendar.HOUR_OF_DAY)
                + ":" + cal.get(Calendar.MINUTE) + ":" + cal.get(Calendar.SECOND);
        ll.message = message;

        LiveLogBuffer.add(ll);
        tellMainActivity();
        return ll;
    }
}