package com.angkor.beta;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.button.MaterialButton;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;

import de.blinkt.openvpn.core.LogItem;
import de.blinkt.openvpn.core.VpnStatus;

/**
 * Live VPN Process & Diagnostics tab displaying the 7-stage connection pipeline stepper,
 * real-time tunnel telemetry (showing "--" when inactive), secret-scrubbed OpenVPN engine
 * logs, and direct Connect / Disconnect / Reconnect / Copy / Clear controls.
 */
public class ProcessActivity extends AppCompatActivity implements
        OpenVpnManager.StateObserver,
        ConnectionMonitor.TelemetryListener,
        VpnStatus.LogListener {

    private static final int MAX_LOG_LINES = 120;

    private static final OpenVpnManager.VpnState[] PIPELINE_STATES = new OpenVpnManager.VpnState[]{
            OpenVpnManager.VpnState.DISCONNECTED,
            OpenVpnManager.VpnState.FETCHING_SERVERS,
            OpenVpnManager.VpnState.CHECKING_SERVER,
            OpenVpnManager.VpnState.DOWNLOADING_CONFIG,
            OpenVpnManager.VpnState.CONNECTING,
            OpenVpnManager.VpnState.AUTHENTICATING,
            OpenVpnManager.VpnState.CONNECTED
    };

    private static final int[] PIPELINE_LABEL_RES = new int[]{
            R.string.status_disconnected,
            R.string.status_fetching_servers,
            R.string.status_checking_server,
            R.string.status_downloading_config,
            R.string.status_connecting,
            R.string.status_authenticating,
            R.string.status_connected
    };

    private final Deque<String> logBuffer = new ArrayDeque<>(MAX_LOG_LINES);
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private OpenVpnManager openVpnManager;
    private ConnectionMonitor connectionMonitor;
    private FreeServerManager freeServerManager;
    private PreferencesManager prefsManager;

    private View badgeDot;
    private TextView tvBadgeLabel;
    private View cardStatus;
    private ImageView ivServerFlag;
    private TextView tvStateTitle;
    private TextView tvServerName;
    private TextView tvStateDetail;
    private MaterialButton btnPrimaryAction;
    private MaterialButton btnReconnect;
    private LinearLayout containerSteps;
    private TextView tvStageCount;
    private TextView tvDuration;
    private TextView tvDownloadSpeed;
    private TextView tvUploadSpeed;
    private TextView tvRxBytes;
    private TextView tvTxBytes;
    private TextView tvNetwork;
    private View boxLogConsole;
    private ScrollView scrollLogs;
    private TextView tvLogs;

    private boolean pendingReconnectAfterPermission = false;

    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK) {
                    launchConnection(pendingReconnectAfterPermission);
                } else {
                    openVpnManager.markConnectionFailed(getString(R.string.err_vpn_permission_denied));
                }
                pendingReconnectAfterPermission = false;
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_process);

        openVpnManager = OpenVpnManager.getInstance(this);
        connectionMonitor = ConnectionMonitor.getInstance(this);
        freeServerManager = FreeServerManager.getInstance(this);
        prefsManager = PreferencesManager.getInstance(this);

        applyInsets();
        BottomNavHelper.setup(this, BottomNavHelper.Tab.PROCESS);
        bindViews();
        setupListeners();
        ThemeManager.applyToActivity(this);
        styleConsoleAndButtons();
        seedExistingLogs();
        renderCurrentState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeManager.applyToActivityIfChanged(this);
        styleConsoleAndButtons();
        renderCurrentState();
    }

    @Override
    protected void onStart() {
        super.onStart();
        openVpnManager.addObserver(this);
        connectionMonitor.addListener(this);
        VpnStatus.addLogListener(this);
        refreshNetworkLabel();
    }

    @Override
    protected void onStop() {
        VpnStatus.removeLogListener(this);
        connectionMonitor.removeListener(this);
        openVpnManager.removeObserver(this);
        super.onStop();
    }

    private void applyInsets() {
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_process),
                findViewById(R.id.process_content_container),
                findViewById(R.id.bottom_nav_bar)
        );
    }

    private void bindViews() {
        badgeDot = findViewById(R.id.view_process_badge_dot);
        tvBadgeLabel = findViewById(R.id.tv_process_badge_label);
        cardStatus = findViewById(R.id.card_process_status);
        ivServerFlag = findViewById(R.id.iv_process_server_flag);
        tvStateTitle = findViewById(R.id.tv_process_state_title);
        tvServerName = findViewById(R.id.tv_process_server_name);
        tvStateDetail = findViewById(R.id.tv_process_state_detail);
        btnPrimaryAction = findViewById(R.id.btn_process_primary_action);
        btnReconnect = findViewById(R.id.btn_process_reconnect);
        containerSteps = findViewById(R.id.container_process_steps);
        tvStageCount = findViewById(R.id.tv_process_stage_count);
        tvDuration = findViewById(R.id.tv_process_duration);
        tvDownloadSpeed = findViewById(R.id.tv_process_download_speed);
        tvUploadSpeed = findViewById(R.id.tv_process_upload_speed);
        tvRxBytes = findViewById(R.id.tv_process_rx_bytes);
        tvTxBytes = findViewById(R.id.tv_process_tx_bytes);
        tvNetwork = findViewById(R.id.tv_process_network);
        boxLogConsole = findViewById(R.id.box_process_log_console);
        scrollLogs = findViewById(R.id.scroll_process_logs);
        tvLogs = findViewById(R.id.tv_process_logs);
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_process).setOnClickListener(v -> finish());

        btnPrimaryAction.setOnClickListener(v -> {
            if (openVpnManager.isConnectedOrConnecting()) {
                openVpnManager.disconnect(true);
            } else {
                requestPermissionAndConnect(false);
            }
        });

        btnReconnect.setOnClickListener(v -> {
            if (openVpnManager.isConnectedOrConnecting()) {
                openVpnManager.disconnect(false);
            }
            requestPermissionAndConnect(true);
        });

        findViewById(R.id.btn_process_copy_logs).setOnClickListener(v -> copyLogsToClipboard());
        findViewById(R.id.btn_process_clear_logs).setOnClickListener(v -> clearLogs());
    }

    private void requestPermissionAndConnect(boolean isReconnect) {
        if (!connectionMonitor.refreshNetworkAvailability()) {
            openVpnManager.markNoInternet();
            return;
        }
        Intent consentIntent = openVpnManager.prepareVpnIntent(this);
        if (consentIntent != null) {
            pendingReconnectAfterPermission = isReconnect;
            vpnConsentLauncher.launch(consentIntent);
        } else {
            launchConnection(isReconnect);
        }
    }

    private void launchConnection(boolean isReconnect) {
        AutoConnectManager.getInstance(this).resetManualStopForUserConnect();
        if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
            ImportedOvpnProfile imported = FileManager.getInstance(this).getSelectedImportedProfile();
            if (imported != null && imported.isValid()) {
                openVpnManager.connect(imported.toVpnServer());
                return;
            }
        }
        openVpnManager.startOneTapConnection(isReconnect, null);
    }

    private void styleConsoleAndButtons() {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        StyleManager.UiStyle style = StyleManager.getCurrentStyle(this);
        float d = getResources().getDisplayMetrics().density;

        if (boxLogConsole != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(14f * d);
            int consoleBg = theme.isLight
                    ? ThemeManager.blendOpaque(theme.bgSolid, theme.accent, 0.05f)
                    : ThemeManager.adjustAlpha(0xFF02060D, 0.85f);
            bg.setColor(consoleBg);
            bg.setStroke(Math.max(1, Math.round(1f * d)), ThemeManager.adjustAlpha(theme.cardBorder, 0.65f));
            boxLogConsole.setBackground(bg);
        }
        if (tvLogs != null) {
            tvLogs.setTextColor(theme.textSecondary);
        }
        if (btnReconnect != null) {
            ThemeManager.applyToPillOutline(btnReconnect, theme, style);
            btnReconnect.setTextColor(theme.textPrimary);
            btnReconnect.setIconTint(ColorStateList.valueOf(theme.accent));
            btnReconnect.setCornerRadius(Math.round((style.usesGlassEffects ? 18f : 14f) * d));
        }
        if (btnPrimaryAction != null) {
            btnPrimaryAction.setCornerRadius(Math.round((style.usesGlassEffects ? 18f : 14f) * d));
        }
    }

    private void seedExistingLogs() {
        try {
            LogItem[] existing = VpnStatus.getlogbuffer();
            if (existing != null) {
                int start = Math.max(0, existing.length - MAX_LOG_LINES);
                for (int i = start; i < existing.length; i++) {
                    appendLogItem(existing[i], false);
                }
            }
        } catch (Throwable ignored) {
        }
        renderLogs();
    }

    private void renderCurrentState() {
        onVpnStateChanged(openVpnManager.getCurrentState(), openVpnManager.getLastErrorDetail());
        onTelemetryUpdated(
                connectionMonitor.getElapsedSeconds(),
                0L,
                0L,
                connectionMonitor.getTotalRxBytes(),
                connectionMonitor.getTotalTxBytes()
        );
        refreshNetworkLabel();
    }

    private void refreshServerHeader() {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        VpnServer active = openVpnManager.getActiveServer();
        if (active != null) {
            ivServerFlag.setImageResource(active.getFlagDrawableRes());
            tvServerName.setText(active.getDisplayCountry() + " • " + active.getDisplayHostname());
            tvServerName.setTextColor(theme.textSecondary);
            return;
        }
        if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
            ImportedOvpnProfile imported = FileManager.getInstance(this).getSelectedImportedProfile();
            if (imported != null) {
                ivServerFlag.setImageResource(R.drawable.ic_flag_custom);
                tvServerName.setText(imported.getDisplayName() + " • " + imported.getHostSummary());
                tvServerName.setTextColor(theme.textSecondary);
                return;
            }
        }
        VpnServer selected = freeServerManager.getSelectedServer();
        if (selected != null) {
            ivServerFlag.setImageResource(selected.getFlagDrawableRes());
            tvServerName.setText(selected.getDisplayCountry() + " • " + selected.getDisplayHostname());
            tvServerName.setTextColor(theme.textSecondary);
        } else {
            ivServerFlag.setImageResource(R.drawable.ic_flag_custom);
            tvServerName.setText(R.string.no_server_selected);
            tvServerName.setTextColor(theme.textMuted);
        }
    }

    private int stageIndexFor(OpenVpnManager.VpnState state) {
        if (state == null) {
            return 0;
        }
        switch (state) {
            case FETCHING_SERVERS:
                return 1;
            case CHECKING_SERVER:
                return 2;
            case DOWNLOADING_CONFIG:
                return 3;
            case CONNECTING:
            case RECONNECTING:
                return 4;
            case AUTHENTICATING:
                return 5;
            case CONNECTED:
                return 6;
            case DISCONNECTED:
            case FAILED:
            default:
                return 0;
        }
    }

    private void renderPipelineStepper(OpenVpnManager.VpnState state, ThemeManager.AppTheme theme) {
        if (containerSteps == null) {
            return;
        }
        containerSteps.removeAllViews();
        int activeIdx = stageIndexFor(state);
        boolean isFailed = state == OpenVpnManager.VpnState.FAILED;
        boolean isReconnecting = state == OpenVpnManager.VpnState.RECONNECTING;
        float d = getResources().getDisplayMetrics().density;

        if (tvStageCount != null) {
            tvStageCount.setText((activeIdx + 1) + "/" + PIPELINE_STATES.length);
            tvStageCount.setTextColor(isFailed ? theme.errorColor
                    : (state == OpenVpnManager.VpnState.CONNECTED ? theme.connectedColor : theme.accent));
        }

        for (int i = 0; i < PIPELINE_STATES.length; i++) {
            boolean done = !isFailed && (i < activeIdx || (state == OpenVpnManager.VpnState.CONNECTED && i == activeIdx));
            boolean current = i == activeIdx && state != OpenVpnManager.VpnState.CONNECTED;
            boolean errorHere = isFailed && i == 0;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);

            // Indicator column (circle + vertical connector line)
            LinearLayout indicatorCol = new LinearLayout(this);
            indicatorCol.setOrientation(LinearLayout.VERTICAL);
            indicatorCol.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams indParams = new LinearLayout.LayoutParams(
                    Math.round(24f * d), LinearLayout.LayoutParams.WRAP_CONTENT);
            indicatorCol.setLayoutParams(indParams);

            View dot = new View(this);
            int dotSize = Math.round((current || errorHere ? 14f : 12f) * d);
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dotSize, dotSize);
            dotParams.topMargin = Math.round(4f * d);
            dot.setLayoutParams(dotParams);

            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            if (errorHere) {
                circle.setColor(theme.errorColor);
            } else if (done) {
                circle.setColor(theme.connectedColor);
            } else if (current) {
                circle.setColor(theme.accent);
                circle.setStroke(Math.max(1, Math.round(2f * d)), ThemeManager.adjustAlpha(theme.accentBright, 0.5f));
            } else {
                circle.setColor(ThemeManager.adjustAlpha(theme.textMuted, 0.25f));
                circle.setStroke(Math.max(1, Math.round(1f * d)), ThemeManager.adjustAlpha(theme.textMuted, 0.55f));
            }
            dot.setBackground(circle);
            indicatorCol.addView(dot);

            if (i < PIPELINE_STATES.length - 1) {
                View connector = new View(this);
                LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                        Math.max(2, Math.round(2f * d)), Math.round(20f * d));
                lineParams.topMargin = Math.round(3f * d);
                connector.setLayoutParams(lineParams);
                connector.setBackgroundColor(done ? theme.connectedColor : ThemeManager.adjustAlpha(theme.divider, 0.9f));
                indicatorCol.addView(connector);
            }

            row.addView(indicatorCol);

            // Step label
            TextView tvStep = new TextView(this);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            textParams.setMarginStart(Math.round(10f * d));
            tvStep.setLayoutParams(textParams);
            String label = getString(PIPELINE_LABEL_RES[i]);
            if (isReconnecting && i == activeIdx) {
                label = getString(R.string.status_reconnecting);
            }
            tvStep.setText(label);
            tvStep.setTextSize(13f);
            tvStep.setTextColor(errorHere ? theme.errorColor
                    : (done ? theme.textPrimary : (current ? theme.accentBright : theme.textMuted)));
            if (current || done) {
                tvStep.setTypeface(null, Typeface.BOLD);
            }
            row.addView(tvStep);

            // Right status chip text
            TextView tvStateTag = new TextView(this);
            tvStateTag.setTextSize(10.5f);
            tvStateTag.setTypeface(null, Typeface.BOLD);
            if (errorHere) {
                tvStateTag.setText(R.string.process_step_error);
                tvStateTag.setTextColor(theme.errorColor);
            } else if (done) {
                tvStateTag.setText(R.string.process_step_done);
                tvStateTag.setTextColor(theme.connectedColor);
            } else if (current) {
                tvStateTag.setText(R.string.process_step_active);
                tvStateTag.setTextColor(theme.accent);
            } else {
                tvStateTag.setText(R.string.process_step_waiting);
                tvStateTag.setTextColor(theme.textMuted);
            }
            row.addView(tvStateTag);

            containerSteps.addView(row);
        }
    }

    private void updateBadge(int textRes, int color) {
        if (tvBadgeLabel != null) {
            tvBadgeLabel.setText(textRes);
            tvBadgeLabel.setTextColor(color);
        }
        if (badgeDot != null) {
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(color);
            badgeDot.setBackground(shape);
        }
    }

    private void refreshNetworkLabel() {
        if (tvNetwork == null) {
            return;
        }
        if (!connectionMonitor.isNetworkAvailable()) {
            tvNetwork.setText(R.string.process_network_offline);
            tvNetwork.setTextColor(ThemeManager.getCurrentTheme(this).errorColor);
            return;
        }
        ConnectionMonitor.NetworkTransport transport = connectionMonitor.getCurrentTransport();
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        if (transport == ConnectionMonitor.NetworkTransport.WIFI) {
            tvNetwork.setText(R.string.process_network_wifi);
            tvNetwork.setTextColor(theme.accent);
        } else if (transport == ConnectionMonitor.NetworkTransport.CELLULAR) {
            tvNetwork.setText(R.string.process_network_cellular);
            tvNetwork.setTextColor(theme.goldAccent);
        } else if (transport == ConnectionMonitor.NetworkTransport.OTHER) {
            tvNetwork.setText(R.string.process_network_other);
            tvNetwork.setTextColor(theme.textPrimary);
        } else {
            tvNetwork.setText(R.string.label_metric_unavailable);
            tvNetwork.setTextColor(theme.textMuted);
        }
    }

    @Override
    public void onVpnStateChanged(OpenVpnManager.VpnState state, String detailMessage) {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        refreshServerHeader();
        renderPipelineStepper(state, theme);

        boolean connected = state == OpenVpnManager.VpnState.CONNECTED;
        boolean busy = openVpnManager.isConnectedOrConnecting();

        if (cardStatus != null) {
            ThemeManager.applyToCard(cardStatus, theme, connected || busy);
        }

        switch (state) {
            case CONNECTED:
                tvStateTitle.setText(R.string.status_connected);
                tvStateTitle.setTextColor(theme.connectedColor);
                tvStateDetail.setText(R.string.status_desc_connected);
                updateBadge(R.string.badge_protected, theme.connectedColor);
                btnPrimaryAction.setText(R.string.action_disconnect);
                btnPrimaryAction.setBackgroundTintList(ColorStateList.valueOf(theme.errorColor));
                btnPrimaryAction.setTextColor(theme.textOnAccent);
                btnPrimaryAction.setIconTint(ColorStateList.valueOf(theme.textOnAccent));
                break;

            case FETCHING_SERVERS:
                applyBusyState(R.string.status_fetching_servers, R.string.status_desc_fetching_servers, theme);
                break;

            case CHECKING_SERVER:
                applyBusyState(R.string.status_checking_server, R.string.status_desc_checking_server, theme);
                break;

            case DOWNLOADING_CONFIG:
                applyBusyState(R.string.status_downloading_config, R.string.status_desc_downloading_config, theme);
                break;

            case CONNECTING:
                applyBusyState(R.string.status_connecting, R.string.status_desc_connecting, theme);
                break;

            case AUTHENTICATING:
                applyBusyState(R.string.status_authenticating, R.string.status_desc_authenticating, theme);
                break;

            case RECONNECTING:
                applyBusyState(R.string.status_reconnecting, R.string.status_desc_reconnecting, theme);
                break;

            case FAILED:
                tvStateTitle.setText(R.string.status_error);
                tvStateTitle.setTextColor(theme.errorColor);
                tvStateDetail.setText(!TextUtils.isEmpty(detailMessage)
                        ? detailMessage
                        : getString(R.string.err_no_available_server));
                updateBadge(R.string.badge_standby, theme.errorColor);
                applyIdleButton(theme);
                break;

            case DISCONNECTED:
            default:
                tvStateTitle.setText(R.string.status_disconnected);
                tvStateTitle.setTextColor(theme.textPrimary);
                tvStateDetail.setText(R.string.status_desc_disconnected);
                updateBadge(R.string.badge_standby, theme.goldAccent);
                applyIdleButton(theme);
                break;
        }
    }

    private void applyBusyState(int titleRes, int detailRes, ThemeManager.AppTheme theme) {
        tvStateTitle.setText(titleRes);
        tvStateTitle.setTextColor(theme.accent);
        tvStateDetail.setText(detailRes);
        updateBadge(R.string.badge_connecting, theme.accent);
        btnPrimaryAction.setText(R.string.action_cancel);
        btnPrimaryAction.setBackgroundTintList(ColorStateList.valueOf(theme.accent));
        btnPrimaryAction.setTextColor(theme.textOnAccent);
        btnPrimaryAction.setIconTint(ColorStateList.valueOf(theme.textOnAccent));
    }

    private void applyIdleButton(ThemeManager.AppTheme theme) {
        btnPrimaryAction.setText(R.string.action_connect);
        btnPrimaryAction.setBackgroundTintList(ColorStateList.valueOf(theme.accent));
        btnPrimaryAction.setTextColor(theme.textOnAccent);
        btnPrimaryAction.setIconTint(ColorStateList.valueOf(theme.textOnAccent));
    }

    @Override
    public void onVpnError(String errorMessage) {
        if (!TextUtils.isEmpty(errorMessage)) {
            appendRawLogLine("ERROR", errorMessage);
        }
    }

    @Override
    public void onTelemetryUpdated(
            long elapsedSeconds,
            long rxBytesPerSec,
            long txBytesPerSec,
            long totalRxBytes,
            long totalTxBytes) {
        if (connectionMonitor.isSessionActive()) {
            tvDuration.setText(ConnectionMonitor.formatDuration(elapsedSeconds));
            tvDownloadSpeed.setText(ConnectionMonitor.formatSpeed(rxBytesPerSec));
            tvUploadSpeed.setText(ConnectionMonitor.formatSpeed(txBytesPerSec));
            tvRxBytes.setText(ConnectionMonitor.formatBytes(totalRxBytes));
            tvTxBytes.setText(ConnectionMonitor.formatBytes(totalTxBytes));
        } else {
            String na = getString(R.string.label_metric_unavailable);
            tvDuration.setText(na);
            tvDownloadSpeed.setText(na);
            tvUploadSpeed.setText(na);
            tvRxBytes.setText(na);
            tvTxBytes.setText(na);
        }
    }

    @Override
    public void onNetworkAvailabilityChanged(boolean available) {
        refreshNetworkLabel();
    }

    @Override
    public void onNetworkTransportChanged(
            ConnectionMonitor.NetworkTransport previous,
            ConnectionMonitor.NetworkTransport current) {
        refreshNetworkLabel();
    }

    @Override
    public void newLog(LogItem logItem) {
        runOnUiThread(() -> appendLogItem(logItem, true));
    }

    private void appendLogItem(LogItem logItem, boolean refreshUi) {
        if (logItem == null) {
            return;
        }
        String raw = logItem.getString(this);
        if (TextUtils.isEmpty(raw)) {
            return;
        }
        String level = logItem.getLogLevel() != null ? logItem.getLogLevel().name() : "INFO";
        appendRawLogLine(level, raw, refreshUi);
    }

    public void appendRawLogLine(String level, String rawMessage) {
        appendRawLogLine(level, rawMessage, true);
    }

    private void appendRawLogLine(String level, String rawMessage, boolean refreshUi) {
        String safe = OpenVpnManager.sanitizeDiagnosticLog(rawMessage);
        if (TextUtils.isEmpty(safe)) {
            return;
        }
        String stamp = timeFormat.format(new Date());
        String line = "[" + stamp + "] " + level + ": " + safe;
        synchronized (logBuffer) {
            if (logBuffer.size() >= MAX_LOG_LINES) {
                logBuffer.removeFirst();
            }
            logBuffer.addLast(line);
        }
        if (refreshUi) {
            renderLogs();
        }
    }

    public String getLogBufferText() {
        synchronized (logBuffer) {
            if (logBuffer.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (String line : logBuffer) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(line);
            }
            return sb.toString();
        }
    }

    public void clearLogs() {
        synchronized (logBuffer) {
            logBuffer.clear();
        }
        renderLogs();
        Toast.makeText(this, R.string.process_logs_cleared, Toast.LENGTH_SHORT).show();
    }

    private void copyLogsToClipboard() {
        String text = getLogBufferText();
        if (TextUtils.isEmpty(text)) {
            Toast.makeText(this, R.string.process_logs_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Angkor VPN Logs", text));
            Toast.makeText(this, R.string.process_logs_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void renderLogs() {
        if (tvLogs == null) {
            return;
        }
        String content = getLogBufferText();
        if (TextUtils.isEmpty(content)) {
            tvLogs.setText(R.string.process_logs_empty);
        } else {
            tvLogs.setText(content);
            if (scrollLogs != null) {
                scrollLogs.post(() -> scrollLogs.fullScroll(View.FOCUS_DOWN));
            }
        }
    }
}
