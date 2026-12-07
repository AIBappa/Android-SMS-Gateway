package com.vlifecycle.smsgateway;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;

import com.vlifecycle.smsgateway.Utils.Fungsi;
import com.vlifecycle.smsgateway.Utils.GatewayLogger;
import com.vlifecycle.smsgateway.data.ActionLog;
import com.vlifecycle.smsgateway.data.PrefixRule;
import com.vlifecycle.smsgateway.core.AutoDeleteWorker;
import com.vlifecycle.smsgateway.core.R2ExportWorker;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.objectbox.Box;

public class SettingsFragment extends Fragment {

    private LinearLayout layoutMainSettings;
    private LinearLayout layoutSubMenu;
    private LinearLayout containerSubMenuContent;
    private TextView tvSubMenuTitle;
    private SharedPreferences sp;
    private Box<ActionLog> actionLogBox;

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup c,
                             @Nullable Bundle s) {
        return inflater.inflate(R.layout.fragment_settings, c, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        sp = requireContext().getSharedPreferences("pref", 0);
        actionLogBox = ObjectBox.get().boxFor(ActionLog.class);

        layoutMainSettings = view.findViewById(R.id.layoutMainSettings);
        layoutSubMenu = view.findViewById(R.id.layoutSubMenu);
        containerSubMenuContent = view.findViewById(R.id.containerSubMenuContent);
        tvSubMenuTitle = view.findViewById(R.id.tvSubMenuTitle);

        view.findViewById(R.id.btnCloseSubMenu).setOnClickListener(v -> closeSubMenu());

        view.findViewById(R.id.btnMenuPrefixes).setOnClickListener(v -> openSubMenu("Allowed Prefixes", 1));
        view.findViewById(R.id.btnMenuAutoDelete).setOnClickListener(v -> openSubMenu("Auto-Delete", 2));
        view.findViewById(R.id.btnMenuD1Backup).setOnClickListener(v -> openSubMenu("D1 Backup", 3));
        view.findViewById(R.id.btnMenuLiveLog).setOnClickListener(v -> openSubMenu("Live Log & R2", 4));
        view.findViewById(R.id.btnMenuSystem).setOnClickListener(v -> openSubMenu("System", 5));
    }

    private void openSubMenu(String title, int menuId) {
        tvSubMenuTitle.setText(title);
        layoutMainSettings.setVisibility(View.GONE);
        layoutSubMenu.setVisibility(View.VISIBLE);
        containerSubMenuContent.removeAllViews();
        switch (menuId) {
            case 1: setupPrefixesMenu(); break;
            case 2: setupAutoDeleteMenu(); break;
            case 3: setupD1BackupMenu(); break;
            case 4: setupLiveLogMenu(); break;
            case 5: setupSystemMenu(); break;
        }
    }

    private void closeSubMenu() {
        layoutSubMenu.setVisibility(View.GONE);
        layoutMainSettings.setVisibility(View.VISIBLE);
    }

    // ================= 1. Allowed Prefixes =================

    private void setupPrefixesMenu() {
        Context ctx = requireContext();

        // Universal filters
        LinearLayout filterSection = createSection(ctx, "Universal Filters (gate for routing)");

        Switch swCountry = new Switch(ctx);
        swCountry.setText("Filter by country code");
        swCountry.setChecked(sp.getBoolean("filter_country_enabled", false));
        swCountry.setOnCheckedChangeListener((v, b) ->
                sp.edit().putBoolean("filter_country_enabled", b).apply());
        filterSection.addView(swCountry);

        EditText etCountry = new EditText(ctx);
        etCountry.setHint("Country codes comma-separated (e.g. 91,44,1)");
        etCountry.setText(sp.getString("filter_country_list", ""));
        filterSection.addView(etCountry);

        Switch swLength = new Switch(ctx);
        swLength.setText("Filter by message length");
        swLength.setChecked(sp.getBoolean("filter_length_enabled", false));
        swLength.setOnCheckedChangeListener((v, b) ->
                sp.edit().putBoolean("filter_length_enabled", b).apply());
        filterSection.addView(swLength);

        EditText etLength = new EditText(ctx);
        etLength.setHint("Exact lengths comma-separated (e.g. 6,10,160)");
        etLength.setText(sp.getString("filter_length_list", ""));
        filterSection.addView(etLength);

        Button btnSaveFilters = new Button(ctx);
        btnSaveFilters.setText("Save Filters");
        btnSaveFilters.setOnClickListener(v -> {
            sp.edit()
                    .putString("filter_country_list", etCountry.getText().toString())
                    .putString("filter_length_list", etLength.getText().toString())
                    .apply();
            logAction("Updated Filters", "country=" + etCountry.getText() + " length=" + etLength.getText());
            Toast.makeText(ctx, "Filters saved", Toast.LENGTH_SHORT).show();
        });
        filterSection.addView(btnSaveFilters);

        containerSubMenuContent.addView(filterSection);

        // Prefix rules list
        LinearLayout rulesSection = createSection(ctx, "Prefix Rules");
        Box<PrefixRule> ruleBox = ObjectBox.get().boxFor(PrefixRule.class);

        // In-memory sort — avoids depending on the generated PrefixRule_ class
        List<PrefixRule> rules = ruleBox.getAll();
        rules.sort((a, b) -> {
            String pa = a.prefix == null ? "" : a.prefix;
            String pb = b.prefix == null ? "" : b.prefix;
            return pa.compareTo(pb);
        });

        if (rules.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText("No prefix rules yet. Tap '+ Add Prefix Rule' below.");
            empty.setPadding(10, 10, 10, 20);
            rulesSection.addView(empty);
        }

        for (PrefixRule rule : rules) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(10, 12, 10, 12);

            String prefixDisplay = (rule.prefix == null || rule.prefix.isEmpty()) ? "(catch-all)" : rule.prefix;
            TextView tv = new TextView(ctx);
            tv.setText("Prefix: " + prefixDisplay +
                    "\nURL: " + rule.webhookUrl +
                    "\nSecret: " + (rule.secret == null || rule.secret.isEmpty() ? "(none)" : "****") +
                    "\nEnabled: " + (rule.enabled ? "YES" : "NO"));
            tv.setTextSize(13);

            LinearLayout btnRow = new LinearLayout(ctx);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);

            Button btnEdit = new Button(ctx);
            btnEdit.setText("Edit");
            btnEdit.setOnClickListener(v -> showPrefixRuleDialog(rule));

            Button btnDel = new Button(ctx);
            btnDel.setText("Delete");
            btnDel.setOnClickListener(v -> new AlertDialog.Builder(ctx)
                    .setTitle("Delete Rule")
                    .setMessage("Delete prefix rule '" + prefixDisplay + "'?")
                    .setPositiveButton("Delete", (d, w) -> {
                        ruleBox.remove(rule);
                        logAction("Deleted Prefix Rule", prefixDisplay);
                        containerSubMenuContent.removeAllViews();
                        setupPrefixesMenu();
                    })
                    .setNegativeButton("Cancel", null)
                    .show());

            btnRow.addView(btnEdit);
            btnRow.addView(btnDel);
            row.addView(tv);
            row.addView(btnRow);
            rulesSection.addView(row);
        }

        Button btnAdd = new Button(ctx);
        btnAdd.setText("+ Add Prefix Rule");
        btnAdd.setOnClickListener(v -> showPrefixRuleDialog(null));
        rulesSection.addView(btnAdd);

        TextView note = new TextView(ctx);
        note.setText("If multiple prefixes match, the longest one wins. An empty prefix " +
                "acts as a catch-all with lowest priority. Secret is sent as X-Secret header.");
        note.setTextSize(12);
        note.setPadding(0, 20, 0, 0);
        rulesSection.addView(note);

        containerSubMenuContent.addView(rulesSection);
    }

    private void showPrefixRuleDialog(PrefixRule existing) {
        Context ctx = requireContext();
        Box<PrefixRule> ruleBox = ObjectBox.get().boxFor(PrefixRule.class);

        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(30, 20, 30, 20);

        EditText etPrefix = new EditText(ctx);
        etPrefix.setHint("Prefix (e.g. REG or AD)");
        if (existing != null) etPrefix.setText(existing.prefix);
        layout.addView(etPrefix);

        EditText etUrl = new EditText(ctx);
        etUrl.setHint("Webhook URL (https://...)");
        etUrl.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        if (existing != null) etUrl.setText(existing.webhookUrl);
        layout.addView(etUrl);

        EditText etSecret = new EditText(ctx);
        etSecret.setHint("Secret (sent as X-Secret header)");
        if (existing != null) etSecret.setText(existing.secret);
        layout.addView(etSecret);

        CheckBox cbEnabled = new CheckBox(ctx);
        cbEnabled.setText("Enabled");
        cbEnabled.setChecked(existing == null || existing.enabled);
        layout.addView(cbEnabled);

        new AlertDialog.Builder(ctx)
                .setTitle(existing == null ? "Add Prefix Rule" : "Edit Prefix Rule")
                .setView(layout)
                .setPositiveButton("Save", (d, w) -> {
                    String prefix = etPrefix.getText().toString().trim();
                    String url = etUrl.getText().toString().trim();
                    String secret = etSecret.getText().toString();

                    if (url.isEmpty() || !url.startsWith("http")) {
                        Toast.makeText(ctx, "Valid URL required", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    PrefixRule rule = existing != null ? existing : new PrefixRule();
                    rule.prefix = prefix;
                    rule.webhookUrl = url;
                    rule.secret = secret;
                    rule.enabled = cbEnabled.isChecked();
                    ruleBox.put(rule);
                    logAction(existing == null ? "Added Prefix Rule" : "Updated Prefix Rule",
                            (prefix.isEmpty() ? "(catch-all)" : prefix) + " -> " + url);
                    containerSubMenuContent.removeAllViews();
                    setupPrefixesMenu();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ================= 2. Auto-Delete =================

    private void setupAutoDeleteMenu() {
        Context ctx = requireContext();

        // ---- Current saved state (used for dirty-detection) ----
        final boolean savedEnabled = sp.getBoolean("auto_delete_enabled", false);
        final String savedCap = String.valueOf(sp.getInt("auto_delete_message_cap", 10000));
        final String savedInterval = String.valueOf(sp.getInt("auto_delete_interval_hours", 24));
        final String savedStartTime = sp.getString("auto_delete_starting_time", "02:00");

        // ---- Toggle ----
        Switch swEnabled = new Switch(ctx);
        swEnabled.setText("Enable auto-delete");
        swEnabled.setChecked(savedEnabled);
        containerSubMenuContent.addView(swEnabled);

        // ---- Draft fields ----
        EditText etCap = addDraftField(containerSubMenuContent,
                "Keep at most (messages)", "10000", savedCap);
        EditText etInterval = addDraftField(containerSubMenuContent,
                "Run every (hours, 1–168)", "24", savedInterval);

        // ---- Start time picker ----
        final String[] startTime = { savedStartTime };
        LinearLayout timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setPadding(0, 10, 0, 10);
        TextView timeLabel = new TextView(ctx);
        timeLabel.setText("Starting at: " + (startTime[0].isEmpty() ? "Not set" : startTime[0]));
        timeLabel.setPadding(0, 0, 12, 0);
        Button btnPickTime = new Button(ctx);
        btnPickTime.setText("Pick time");
        timeRow.addView(timeLabel);
        timeRow.addView(btnPickTime);
        containerSubMenuContent.addView(timeRow);

        // ---- Single save button ----
        Button btnSave = new Button(ctx);
        btnSave.setText("Save & Reschedule");
        btnSave.setEnabled(false);
        containerSubMenuContent.addView(btnSave);

        final Runnable updateSaveState = () -> {
            boolean enabled = swEnabled.isChecked();
            boolean fieldsFilled = !etCap.getText().toString().trim().isEmpty()
                    && !etInterval.getText().toString().trim().isEmpty()
                    && !startTime[0].trim().isEmpty();
            boolean dirty = enabled != savedEnabled
                    || !etCap.getText().toString().equals(savedCap)
                    || !etInterval.getText().toString().equals(savedInterval)
                    || !startTime[0].equals(savedStartTime);
            btnSave.setEnabled(enabled && fieldsFilled && dirty);
        };

        btnPickTime.setOnClickListener(v -> showTimePicker(ctx, startTime, timeLabel, updateSaveState));
        watchForChanges(etCap, updateSaveState);
        watchForChanges(etInterval, updateSaveState);
        swEnabled.setOnCheckedChangeListener((v, b) -> updateSaveState.run());
        updateSaveState.run();

        btnSave.setOnClickListener(v -> {
            int cap = parseInput(etCap, 100, 100000);
            int interval = parseInput(etInterval, 1, 168);
            sp.edit()
                    .putBoolean("auto_delete_enabled", true)
                    .putInt("auto_delete_message_cap", cap)
                    .putInt("auto_delete_interval_hours", interval)
                    .putString("auto_delete_starting_time", startTime[0])
                    .apply();
            AutoDeleteWorker.schedule(ctx);
            Toast.makeText(ctx, "Saved & rescheduled", Toast.LENGTH_SHORT).show();
            containerSubMenuContent.removeAllViews();
            setupAutoDeleteMenu();
        });

        // ---- Preview ----
        TextView preview = new TextView(ctx);
        preview.setText(buildSchedulePreview());
        preview.setPadding(0, 16, 0, 16);
        preview.setTextSize(13);
        containerSubMenuContent.addView(preview);

        // ---- Status ----
        TextView status = new TextView(ctx);
        long last = sp.getLong("auto_delete_last_run_at", 0);
        int lastCount = sp.getInt("auto_delete_last_run_count", 0);
        String lastStr = last > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(last))
                : "never";
        int current = countInbox(ctx);
        status.setText("Current inbox: " + current + " messages\nLast run: " + lastStr +
                " (deleted " + lastCount + ")");
        status.setPadding(0, 8, 0, 8);
        containerSubMenuContent.addView(status);

        Button btnNow = new Button(ctx);
        btnNow.setText("Delete Excess Now");
        btnNow.setOnClickListener(v -> {
            AutoDeleteWorker.runNow(ctx);
            Toast.makeText(ctx, "Cleanup queued", Toast.LENGTH_SHORT).show();
        });
        containerSubMenuContent.addView(btnNow);
    }

    private void showTimePicker(Context ctx, String[] selectedTime, TextView timeLabel,
                                Runnable onChanged) {
        String current = selectedTime[0].isEmpty() ? "02:00" : selectedTime[0];
        int h = 2, m = 0;
        try {
            String[] p = current.split(":");
            h = Integer.parseInt(p[0]);
            m = Integer.parseInt(p[1]);
        } catch (Exception ignored) {}

        new TimePickerDialog(ctx, (view, hour, minute) -> {
            String s = String.format(Locale.US, "%02d:%02d", hour, minute);
            selectedTime[0] = s;
            timeLabel.setText("Starting at: " + s);
            onChanged.run();
        }, h, m, true).show();
    }

    private String buildSchedulePreview() {
        int interval = sp.getInt("auto_delete_interval_hours", 24);
        String start = sp.getString("auto_delete_starting_time", "02:00");
        int[] hm = parseHHmm(start);

        StringBuilder sb = new StringBuilder();
        sb.append("Schedule preview:\n");

        if (interval < 24) {
            int perDay = Math.max(1, 24 / interval);
            sb.append("Runs ").append(perDay).append("× per day starting at ").append(start).append("\n");
        } else if (interval == 24) {
            sb.append("Runs once per day at ").append(start).append("\n");
        } else if (interval % 24 == 0) {
            sb.append("Runs once every ").append(interval / 24).append(" days at ").append(start).append("\n");
        } else {
            sb.append("Runs every ").append(interval).append(" hours starting at ").append(start).append("\n");
        }

        sb.append("\nNext runs:\n");
        List<Long> next = computeNextRuns(hm[0], hm[1], interval, 4);
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        for (long t : next) sb.append("  ").append(fmt.format(new Date(t))).append("\n");

        return sb.toString();
    }

    private int countInbox(Context ctx) {
        try {
            android.database.Cursor c = ctx.getContentResolver()
                    .query(android.provider.Telephony.Sms.Inbox.CONTENT_URI,
                            new String[]{"_id"}, null, null, null);
            int n = c != null ? c.getCount() : 0;
            if (c != null) c.close();
            return n;
        } catch (Exception e) { return 0; }
    }

    // ================= 3. D1 Backup =================

    private void setupD1BackupMenu() {
        Context ctx = requireContext();

        // ---- Current saved state ----
        final boolean savedEnabled = sp.getBoolean("d1_backup_enabled", false);
        final String savedUrl = sp.getString("d1_backup_url", "");
        final String savedSecret = sp.getString("d1_backup_secret", "");
        final String savedTimeout = String.valueOf(sp.getInt("d1_backup_timeout", 15));

        // ---- Toggle ----
        Switch sw = new Switch(ctx);
        sw.setText("Enable D1 backup (every SMS)");
        sw.setChecked(savedEnabled);
        containerSubMenuContent.addView(sw);

        // ---- Draft fields ----
        EditText etUrl = addDraftField(containerSubMenuContent,
                "D1 Worker URL", "https://", savedUrl);
        EditText etSecret = addDraftField(containerSubMenuContent,
                "Secret (X-Secret header)", "", savedSecret);
        EditText etTimeout = addDraftField(containerSubMenuContent,
                "Timeout (seconds)", "15", savedTimeout);

        // ---- Single save button ----
        Button btnSave = new Button(ctx);
        btnSave.setText("Save D1 Backup Settings");
        btnSave.setEnabled(false);
        containerSubMenuContent.addView(btnSave);

        final Runnable updateSaveState = () -> {
            boolean enabled = sw.isChecked();
            boolean fieldsFilled = !etUrl.getText().toString().trim().isEmpty()
                    && !etSecret.getText().toString().trim().isEmpty()
                    && !etTimeout.getText().toString().trim().isEmpty();
            boolean dirty = enabled != savedEnabled
                    || !etUrl.getText().toString().equals(savedUrl)
                    || !etSecret.getText().toString().equals(savedSecret)
                    || !etTimeout.getText().toString().equals(savedTimeout);
            btnSave.setEnabled(enabled && fieldsFilled && dirty);
        };

        watchForChanges(etUrl, updateSaveState);
        watchForChanges(etSecret, updateSaveState);
        watchForChanges(etTimeout, updateSaveState);
        sw.setOnCheckedChangeListener((v, b) -> updateSaveState.run());
        updateSaveState.run();

        btnSave.setOnClickListener(v -> {
            sp.edit()
                    .putBoolean("d1_backup_enabled", true)
                    .putString("d1_backup_url", etUrl.getText().toString().trim())
                    .putString("d1_backup_secret", etSecret.getText().toString().trim())
                    .putInt("d1_backup_timeout", parseInput(etTimeout, 1, 300))
                    .apply();
            Toast.makeText(ctx, "D1 backup settings saved", Toast.LENGTH_SHORT).show();
            containerSubMenuContent.removeAllViews();
            setupD1BackupMenu();
        });

        TextView note = new TextView(ctx);
        note.setText("Every incoming SMS is sent to this URL, regardless of filters or prefix matches. " +
                "This is your durable archive.");
        note.setTextSize(12);
        note.setPadding(0, 12, 0, 12);
        containerSubMenuContent.addView(note);

        Button btnTest = new Button(ctx);
        btnTest.setText("Test D1 Connection");
        btnTest.setOnClickListener(v -> testD1Connection(ctx));
        containerSubMenuContent.addView(btnTest);
    }

    private void testD1Connection(Context ctx) {
        String url = sp.getString("d1_backup_url", "");
        if (url.isEmpty() || !url.startsWith("http")) {
            Toast.makeText(ctx, "URL not set", Toast.LENGTH_SHORT).show();
            return;
        }
        String secret = sp.getString("d1_backup_secret", "");
        Toast.makeText(ctx, "Test sent — see live log for result", Toast.LENGTH_SHORT).show();
        try {
            org.json.JSONObject json = new org.json.JSONObject();
            json.put("type", "test");
            json.put("timestamp", System.currentTimeMillis() + "");
            json.put("device_id", sp.getString("device_id", ""));
            com.vlifecycle.smsgateway.core.PostQueueManager.enqueue(
                    ctx, url, json.toString(), "application/json",
                    true, 15, secret, null);
        } catch (Exception e) {
            Toast.makeText(ctx, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    // ================= 4. Live Log & R2 =================

    private void setupLiveLogMenu() {
        Context ctx = requireContext();

        // ---- Live log section (independent save) ----
        addEditableField("Live log max entries", "live_stream_max", "100");

        Switch swSuccess = new Switch(ctx);
        swSuccess.setText("Log successful POSTs");
        swSuccess.setChecked(sp.getBoolean("log_post_success", false));
        swSuccess.setOnCheckedChangeListener((v, b) ->
                sp.edit().putBoolean("log_post_success", b).apply());
        containerSubMenuContent.addView(swSuccess);

        // ---- R2 section ----
        LinearLayout r2Section = createSection(ctx, "R2 Export");

        final boolean savedEnabled = sp.getBoolean("r2_export_enabled", false);
        final String savedUrl = sp.getString("r2_export_url", "");
        final String savedSecret = sp.getString("r2_export_secret", "");
        final String savedInterval = String.valueOf(sp.getInt("r2_export_interval_hours", 1));

        Switch swR2 = new Switch(ctx);
        swR2.setText("Enable R2 export");
        swR2.setChecked(savedEnabled);
        r2Section.addView(swR2);

        EditText etUrl = addDraftField(r2Section,
                "R2 Worker URL", "https://", savedUrl);
        EditText etSecret = addDraftField(r2Section,
                "Secret (X-Secret header)", "", savedSecret);
        EditText etInterval = addDraftField(r2Section,
                "Export every (hours)", "1", savedInterval);

        // ---- Status ----
        TextView status = new TextView(ctx);
        long last = sp.getLong("r2_last_export_at", 0);
        int count = sp.getInt("r2_last_export_count", 0);
        String lastStr = last > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(last))
                : "never";
        status.setText("Last export: " + lastStr + " (" + count + " lines)");
        status.setPadding(0, 8, 0, 8);
        r2Section.addView(status);

        // ---- Export Now (independent action) ----
        Button btnExportNow = new Button(ctx);
        btnExportNow.setText("Export Now");
        btnExportNow.setOnClickListener(v -> {
            R2ExportWorker.runNow(ctx);
            Toast.makeText(ctx, "Export queued", Toast.LENGTH_SHORT).show();
        });
        r2Section.addView(btnExportNow);

        // ---- Single save button ----
        Button btnSaveR2 = new Button(ctx);
        btnSaveR2.setText("Save & Reschedule R2");
        btnSaveR2.setEnabled(false);
        r2Section.addView(btnSaveR2);

        final Runnable updateSaveState = () -> {
            boolean enabled = swR2.isChecked();
            boolean fieldsFilled = !etUrl.getText().toString().trim().isEmpty()
                    && !etSecret.getText().toString().trim().isEmpty()
                    && !etInterval.getText().toString().trim().isEmpty();
            boolean dirty = enabled != savedEnabled
                    || !etUrl.getText().toString().equals(savedUrl)
                    || !etSecret.getText().toString().equals(savedSecret)
                    || !etInterval.getText().toString().equals(savedInterval);
            btnSaveR2.setEnabled(enabled && fieldsFilled && dirty);
        };

        watchForChanges(etUrl, updateSaveState);
        watchForChanges(etSecret, updateSaveState);
        watchForChanges(etInterval, updateSaveState);
        swR2.setOnCheckedChangeListener((v, b) -> updateSaveState.run());
        updateSaveState.run();

        btnSaveR2.setOnClickListener(v -> {
            sp.edit()
                    .putBoolean("r2_export_enabled", true)
                    .putString("r2_export_url", etUrl.getText().toString().trim())
                    .putString("r2_export_secret", etSecret.getText().toString().trim())
                    .putInt("r2_export_interval_hours", parseInput(etInterval, 1, 168))
                    .apply();
            R2ExportWorker.schedule(ctx);
            Toast.makeText(ctx, "Saved & rescheduled", Toast.LENGTH_SHORT).show();
            containerSubMenuContent.removeAllViews();
            setupLiveLogMenu();
        });

        containerSubMenuContent.addView(r2Section);
    }

    // ================= 5. System =================

    private void setupSystemMenu() {
        Context ctx = requireContext();

        // Reliability
        LinearLayout rel = createSection(ctx, "Reliability");

        boolean isDefault = Fungsi.isDefaultSmsApp(ctx);
        TextView def = new TextView(ctx);
        def.setText("Default SMS app: " + (isDefault ? "YES" : "NO"));
        def.setTextColor(isDefault ? 0xFF2E7D32 : 0xFFC62828);
        rel.addView(def);

        if (!isDefault) {
            Button b = new Button(ctx);
            b.setText("Set as Default App");
            b.setOnClickListener(v -> Fungsi.requestDefaultSmsApp(ctx));
            rel.addView(b);
        }

        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        boolean ignoring = pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        TextView batt = new TextView(ctx);
        batt.setText("Battery optimization: " + (ignoring ? "✓ Disabled" : "✗ Active"));
        batt.setTextColor(ignoring ? 0xFF2E7D32 : 0xFFC62828);
        rel.addView(batt);

        Button bb = new Button(ctx);
        bb.setText(ignoring
                ? "Open System Battery Settings"
                : "Request Disable Battery Optimization");
        bb.setOnClickListener(v -> {
            if (pm != null && !pm.isIgnoringBatteryOptimizations(ctx.getPackageName())) {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + BuildConfig.APPLICATION_ID)));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                }
            } else {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        rel.addView(bb);

        TextView oemNote = new TextView(ctx);
        oemNote.setText("On Xiaomi, Huawei, Samsung, Oppo, Vivo and similar devices, additional " +
                "settings may be required. Tap for dontkillmyapp.com.");
        oemNote.setTextSize(12);
        oemNote.setPadding(0, 10, 0, 10);
        oemNote.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://dontkillmyapp.com")));
            } catch (Exception ignored) {}
        });
        rel.addView(oemNote);

        containerSubMenuContent.addView(rel);

        // Logs
        LinearLayout logs = createSection(ctx, "Logs");

        Button auditView = new Button(ctx);
        auditView.setText("View Audit Log");
        auditView.setOnClickListener(v -> showAuditLogDialog());
        logs.addView(auditView);

        Button auditClear = new Button(ctx);
        auditClear.setText("Clear Audit Log");
        auditClear.setOnClickListener(v -> {
            actionLogBox.removeAll();
            Toast.makeText(ctx, "Audit log cleared", Toast.LENGTH_SHORT).show();
        });
        logs.addView(auditClear);

        Button sysView = new Button(ctx);
        sysView.setText("View System Log");
        sysView.setOnClickListener(v -> showSystemLogDialog());
        logs.addView(sysView);

        Button sysShare = new Button(ctx);
        sysShare.setText("Share System Log");
        sysShare.setOnClickListener(v -> shareSystemLogFile());
        logs.addView(sysShare);

        containerSubMenuContent.addView(logs);

        // App info
        LinearLayout info = createSection(ctx, "App Info");
        TextView infoTv = new TextView(ctx);
        infoTv.setText("Version: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n" +
                "Package: " + BuildConfig.APPLICATION_ID + "\n" +
                "Device ID: " + sp.getString("device_id", ""));
        infoTv.setTextIsSelectable(true);
        info.addView(infoTv);
        containerSubMenuContent.addView(info);
    }

    private void showAuditLogDialog() {
        // In-memory sort — avoids depending on the generated ActionLog_ class
        List<ActionLog> all = actionLogBox.getAll();
        all.sort((a, b) -> Long.compare(b.time, a.time)); // newest first
        List<ActionLog> logs = all.size() > 100
                ? new ArrayList<>(all.subList(0, 100))
                : all;

        StringBuilder sb = new StringBuilder();
        for (ActionLog log : logs) {
            sb.append("[").append(log.date).append("] ").append(log.action).append("\n");
            if (log.details != null && !log.details.isEmpty())
                sb.append("   ").append(log.details).append("\n");
            sb.append("\n");
        }
        if (logs.isEmpty()) sb.append("No actions recorded.");
        new AlertDialog.Builder(requireContext())
                .setTitle("Audit Log")
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .show();
    }

    private void showSystemLogDialog() {
        File f = GatewayLogger.getLogFile(requireContext());
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append("\n");
        } catch (IOException e) {
            sb.append("Error reading log: ").append(e.getMessage());
        }
        new AlertDialog.Builder(requireContext())
                .setTitle("System Log")
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .show();
    }

    private void shareSystemLogFile() {
        File f = GatewayLogger.getLogFile(requireContext());
        if (!f.exists()) {
            Toast.makeText(requireContext(), "Log file not found", Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = FileProvider.getUriForFile(requireContext(),
                requireContext().getPackageName() + ".fileprovider", f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Share System Log"));
    }

    // ================= Helpers =================

    private void addEditableField(String label, String prefKey, String hint) {
        addEditableField(containerSubMenuContent, label, prefKey, hint);
    }

    private void addEditableField(LinearLayout parent, String label, String prefKey, String hint) {
        Context ctx = requireContext();
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setPadding(0, 10, 0, 4);
        parent.addView(tv);

        EditText et = new EditText(ctx);
        et.setHint(hint);
        Object existing = sp.getAll().get(prefKey);
        if (existing != null) et.setText(String.valueOf(existing));
        parent.addView(et);

        Button btnSave = new Button(ctx);
        btnSave.setText("Save");
        btnSave.setOnClickListener(v -> {
            String val = et.getText().toString().trim();
            SharedPreferences.Editor editor = sp.edit();
            // Try to save as int when possible, else as string
            try {
                editor.putInt(prefKey, Integer.parseInt(val));
            } catch (Exception e) {
                editor.putString(prefKey, val);
            }
            editor.apply();
            Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show();
            logAction("Updated " + label, val);
        });
        parent.addView(btnSave);
    }

    /** Adds a field whose value stays in the UI until its owning settings group is saved. */
    private EditText addDraftField(LinearLayout parent, String label, String hint, String value) {
        Context ctx = requireContext();
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setPadding(0, 10, 0, 4);
        parent.addView(tv);

        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setText(value);
        parent.addView(et);
        return et;
    }

    private void watchForChanges(EditText field, Runnable onChanged) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                onChanged.run();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private int parseInput(EditText field, int min, int max) {
        try {
            return parseOrDefault(Integer.parseInt(field.getText().toString().trim()), min, max);
        } catch (NumberFormatException e) {
            return min;
        }
    }

    private LinearLayout createSection(Context ctx, String title) {
        LinearLayout s = new LinearLayout(ctx);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setPadding(0, 20, 0, 20);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setTextSize(15);
        t.setPadding(0, 0, 0, 10);
        s.addView(t);
        return s;
    }

    private int parseOrDefault(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private int[] parseHHmm(String s) {
        try {
            String[] p = s.split(":");
            return new int[]{ Integer.parseInt(p[0]), Integer.parseInt(p[1]) };
        } catch (Exception e) {
            return new int[]{ 2, 0 };
        }
    }

    private List<Long> computeNextRuns(int startHour, int startMinute, int intervalHours, int count) {
        List<Long> out = new ArrayList<>();
        Calendar anchor = Calendar.getInstance();
        anchor.set(Calendar.HOUR_OF_DAY, startHour);
        anchor.set(Calendar.MINUTE, startMinute);
        anchor.set(Calendar.SECOND, 0);
        anchor.set(Calendar.MILLISECOND, 0);
        long anchorMs = anchor.getTimeInMillis();
        long nowMs = System.currentTimeMillis();
        long intervalMs = intervalHours * 3600_000L;
        if (anchorMs <= nowMs) {
            long k = ((nowMs - anchorMs) / intervalMs) + 1;
            anchorMs += k * intervalMs;
        }
        for (int i = 0; i < count; i++) {
            out.add(anchorMs);
            anchorMs += intervalMs;
        }
        return out;
    }

    private void logAction(String action, String details) {
        try {
            ActionLog log = new ActionLog();
            log.time = System.currentTimeMillis();
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(log.time);
            log.date = c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH)+1) + "-"
                    + c.get(Calendar.DAY_OF_MONTH) + " " + c.get(Calendar.HOUR_OF_DAY)
                    + ":" + c.get(Calendar.MINUTE) + ":" + c.get(Calendar.SECOND);
            log.action = action;
            log.details = details;
            actionLogBox.put(log);
        } catch (Exception ignored) {}
    }
}