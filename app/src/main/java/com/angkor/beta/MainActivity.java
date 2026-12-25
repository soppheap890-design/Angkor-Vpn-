package com.angkor.beta;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * Primary gaming VPN dashboard providing one-tap CONNECT VPN functionality:
 * OPEN APP -> TAP CONNECT -> VPN CONNECTED (no .ovpn files or manual setup).
 */
public class MainActivity extends AppCompatActivity implements
        OpenVpnManager.StateObserver,
        ConnectionMonitor.TelemetryListener {

    private PreferencesManager prefsManager;
    private FreeServerManager freeServerManager;
    private OpenVpnManager openVpnManager;
    private AutoConnectManager autoConnectManager;
    private ConnectionMonitor connectionMonitor;

    private View mainContentContainer;
    private View cardStatus;
    private View btnConnectReactor;
    private View viewStatusIndicator;
    private View viewBadgeDot;
    private TextView tvPremiumStatusBadge;
    private AngkorWat3DView angkorWat3DView;
    private NeonConnectionRingView neonRingView;
    private TextView tvConnectionStatus;
    private TextView tvStatusDetail;
    private TextView tvSessionTimer;
    private TextView tvConnectLabel;
    private TextView tvDownloadSpeed;
    private TextView tvUploadSpeed;
    private ImageView ivSelectedFlag;
    private TextView tvCurrentServerName;
    private TextView tvCurrentServerMeta;
    private TextView tvInfoSource;
    private TextView tvInfoIp;
    private TextView tvInfoProtocol;
    private TextView tvInfoPingSpeed;
    private MaterialSwitch switchAutoConnect;
    private MaterialSwitch switchAutoReconnect;

    private boolean launchAutoConnectAttempted = false;

    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK) {
                    connectBestOrSelectedAutomatically();
                } else {
                    openVpnManager.markConnectionFailed(getString(R.string.err_vpn_permission_denied));
                }
            });

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    Toast.makeText(this, R.string.msg_notif_permission_denied, Toast.LENGTH_SHORT).show();
                }
                requestVpnPermissionAndConnect();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefsManager = PreferencesManager.getInstance(this);
        freeServerManager = FreeServerManager.getInstance(this);
        openVpnManager = OpenVpnManager.getInstance(this);
        autoConnectManager = AutoConnectManager.getInstance(this);
        connectionMonitor = ConnectionMonitor.getInstance(this);

        bindViews();
        GlassBlurHelper.applySubtleBackgroundBlur(findViewById(R.id.iv_temple_bg));
        applyEdgeToEdgeInsets();
        BottomNavHelper.setup(this, BottomNavHelper.Tab.HOME);
        ThemeManager.applyToActivity(this);
        setupListeners();
        if (savedInstanceState == null && mainContentContainer != null) {
            mainContentContainer.post(() -> TelegramDialogHelper.maybeShowOnLaunch(this));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeManager.applyToActivityIfChanged(this);
        if (angkorWat3DView != null) {
            angkorWat3DView.setAnimationEnabled(prefsManager.isAngkor3DAnimationEnabled());
        }
        onVpnStateChanged(openVpnManager.getCurrentState(), "");
        refreshServerSummary();
    }

    @Override
    protected void onStart() {
        super.onStart();
        openVpnManager.addObserver(this);
        connectionMonitor.addListener(this);
        refreshServerSummary();
        refreshAutoSwitches();
        freeServerManager.refreshServersAsync(false, servers -> {
            refreshServerSummary();
            if (!launchAutoConnectAttempted) {
                launchAutoConnectAttempted = true;
                autoConnectManager.triggerLaunchAutoConnectIfReady();
            }
        });
    }

    @Override
    protected void onStop() {
        openVpnManager.removeObserver(this);
        connectionMonitor.removeListener(this);
        super.onStop();
    }

    private void bindViews() {
        mainContentContainer = findViewById(R.id.main_content_container);
        cardStatus = findViewById(R.id.card_status);
        btnConnectReactor = findViewById(R.id.btn_connect_reactor);
        viewStatusIndicator = findViewById(R.id.view_status_indicator);
        viewBadgeDot = findViewById(R.id.view_badge_dot);
        tvPremiumStatusBadge = findViewById(R.id.tv_premium_status_badge);
        angkorWat3DView = findViewById(R.id.angkor_wat_3d_view);
        neonRingView = findViewById(R.id.neon_ring_view);
        tvConnectionStatus = findViewById(R.id.tv_connection_status);
        tvStatusDetail = findViewById(R.id.tv_status_detail);
        tvSessionTimer = findViewById(R.id.tv_session_timer);
        tvConnectLabel = findViewById(R.id.tv_connect_label);
        tvDownloadSpeed = findViewById(R.id.tv_download_speed);
        tvUploadSpeed = findViewById(R.id.tv_upload_speed);
        ivSelectedFlag = findViewById(R.id.iv_selected_flag);
        tvCurrentServerName = findViewById(R.id.tv_current_server_name);
        tvCurrentServerMeta = findViewById(R.id.tv_current_server_meta);
        tvInfoSource = findViewById(R.id.tv_info_source);
        tvInfoIp = findViewById(R.id.tv_info_ip);
        tvInfoProtocol = findViewById(R.id.tv_info_protocol);
        tvInfoPingSpeed = findViewById(R.id.tv_info_ping_speed);
        switchAutoConnect = findViewById(R.id.switch_auto_connect);
        switchAutoReconnect = findViewById(R.id.switch_auto_reconnect);
    }

    private void applyEdgeToEdgeInsets() {
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_main),
                mainContentContainer,
                findViewById(R.id.bottom_nav_bar)
        );
    }

    private void setupListeners() {
        btnConnectReactor.setOnClickListener(v -> {
            animateReactorTap();
            onConnectReactorClicked();
        });

        findViewById(R.id.card_server_selector).setOnClickListener(v ->
                startActivity(new Intent(this, ServerActivity.class)));

        ImageButton btnTelegramTop = findViewById(R.id.btn_telegram_top);
        btnTelegramTop.setOnClickListener(v -> openTelegramSupport());

        switchAutoConnect.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) {
                return;
            }
            prefsManager.setAutoConnectEnabled(isChecked);
            if (isChecked && !openVpnManager.isConnectedOrConnecting()) {
                autoConnectManager.resetManualStopForUserConnect();
                startOneTapConnectFlow();
            }
        });

        switchAutoReconnect.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                prefsManager.setAutoReconnectEnabled(isChecked);
            }
        });
    }

    private void animateReactorTap() {
        float pressDepth = 8f * getResources().getDisplayMetrics().density;
        boolean liquidGlass = StyleManager.isLiquidGlass(this);
        btnConnectReactor.animate().cancel();
        if (liquidGlass) {
            btnConnectReactor.animate()
                    .scaleX(0.92f)
                    .scaleY(0.92f)
                    .translationZ(-pressDepth)
                    .setDuration(95)
                    .withEndAction(() -> btnConnectReactor.animate()
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .translationZ(0f)
                            .setInterpolator(new OvershootInterpolator(2.2f))
                            .setDuration(240)
                            .start())
                    .start();
        } else {
            btnConnectReactor.animate()
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .translationZ(-pressDepth * 0.4f)
                    .setDuration(70)
                    .withEndAction(() -> btnConnectReactor.animate()
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .translationZ(0f)
                            .setInterpolator(new androidx.interpolator.view.animation.FastOutSlowInInterpolator())
                            .setDuration(150)
                            .start())
                    .start();
        }
    }

    private void onConnectReactorClicked() {
        if (openVpnManager.isConnectedOrConnecting()) {
            openVpnManager.disconnect(true);
            return;
        }
        autoConnectManager.resetManualStopForUserConnect();
        startOneTapConnectFlow();
    }

    private void startOneTapConnectFlow() {
        if (!connectionMonitor.refreshNetworkAvailability()) {
            openVpnManager.markNoInternet();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && prefsManager.areNotificationsEnabled()
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        requestVpnPermissionAndConnect();
    }

    private void requestVpnPermissionAndConnect() {
        Intent consentIntent = openVpnManager.prepareVpnIntent(this);
        if (consentIntent != null) {
            vpnConsentLauncher.launch(consentIntent);
        } else {
            connectBestOrSelectedAutomatically();
        }
    }

    private void connectBestOrSelectedAutomatically() {
        if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
            ImportedOvpnProfile imported = FileManager.getInstance(this).getSelectedImportedProfile();
            if (imported != null) {
                if (!imported.isValid()) {
                    OpenVpnManager.ErrorCategory cat = imported.getStatus()
                            == ImportedOvpnProfile.ValidationStatus.MISSING_CERTIFICATES
                            ? OpenVpnManager.ErrorCategory.MISSING_CERTIFICATES
                            : OpenVpnManager.ErrorCategory.INVALID_CONFIG;
                    openVpnManager.markFailed(cat, imported.getStatusDetail());
                    return;
                }
                openVpnManager.connect(imported.toVpnServer());
                return;
            }
            prefsManager.setConnectionMode(PreferencesManager.MODE_FREE);
        }
        openVpnManager.startOneTapConnection(false, null);
    }

    private void refreshServerSummary() {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
            ImportedOvpnProfile imported = FileManager.getInstance(this).getSelectedImportedProfile();
            if (imported != null) {
                ivSelectedFlag.setImageResource(R.drawable.ic_flag_custom);
                tvCurrentServerName.setText(imported.getDisplayName());
                tvCurrentServerMeta.setText(imported.getFileName() + " • " + imported.getHostSummary());
                tvCurrentServerMeta.setTextColor(imported.isValid() ? theme.accent : theme.warningColor);
                updateServerInfoCard(
                        getString(R.string.label_source_imported),
                        !TextUtils.isEmpty(imported.getRemoteHost())
                                ? imported.getRemoteHost()
                                : getString(R.string.label_value_na),
                        formatProtocolWithPort(imported.getProtocol(), imported.getRemotePort()),
                        getString(R.string.latency_na)
                );
                return;
            }
        }

        VpnServer server = freeServerManager.getSelectedServer();
        if (server == null) {
            ivSelectedFlag.setImageResource(R.drawable.ic_flag_custom);
            tvCurrentServerName.setText(R.string.no_server_selected);
            tvCurrentServerMeta.setText(R.string.server_meta_auto_best);
            tvCurrentServerMeta.setTextColor(theme.accent);
            updateServerInfoCard(
                    getString(R.string.label_source_vpngate),
                    getString(R.string.label_value_na),
                    getString(R.string.label_value_na),
                    getString(R.string.latency_na)
            );
            return;
        }
        ivSelectedFlag.setImageResource(server.getFlagDrawableRes());
        tvCurrentServerName.setText(server.getDisplayCountry());
        String pingLabel = server.getLatencyMs() > 0
                ? getString(R.string.latency_format, server.getLatencyMs())
                : getString(R.string.latency_na);
        String speedLabel = VpnServer.formatSpeedMbps(server.getReportedSpeedBps());
        tvCurrentServerMeta.setText(server.getDisplayHostname() + " • " + pingLabel + " • " + speedLabel);
        tvCurrentServerMeta.setTextColor(theme.accent);

        String ipOrHost = !TextUtils.isEmpty(server.getDisplayIp())
                ? server.getDisplayIp()
                : getString(R.string.label_value_na);
        updateServerInfoCard(
                getString(R.string.label_source_vpngate),
                ipOrHost,
                formatProtocolWithPort(server.getProtocol(), server.getRemotePort()),
                pingLabel
        );
    }

    private String formatProtocolWithPort(String protocol, int port) {
        String proto = !TextUtils.isEmpty(protocol) ? protocol.toUpperCase(java.util.Locale.US) : "UDP";
        return port > 0 ? proto + ":" + port : proto;
    }

    private void updateServerInfoCard(String source, String ip, String protocol, String ping) {
        if (tvInfoSource != null) {
            tvInfoSource.setText(source);
        }
        if (tvInfoIp != null) {
            tvInfoIp.setText(ip);
        }
        if (tvInfoProtocol != null) {
            tvInfoProtocol.setText(protocol);
        }
        if (tvInfoPingSpeed != null) {
            tvInfoPingSpeed.setText(ping);
        }
    }

    private void refreshAutoSwitches() {
        switchAutoConnect.setChecked(prefsManager.isAutoConnectEnabled());
        switchAutoReconnect.setChecked(prefsManager.isAutoReconnectEnabled());
    }

    private void openTelegramSupport() {
        TelegramDialogHelper.show(this);
    }

    @Override
    public void onVpnStateChanged(OpenVpnManager.VpnState state, String detailMessage) {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        neonRingView.setTheme(theme);
        neonRingView.setVpnState(state);
        if (angkorWat3DView != null) {
            angkorWat3DView.setTheme(theme);
            angkorWat3DView.setUiStyle(StyleManager.getCurrentStyle(this));
            angkorWat3DView.setVpnState(state);
        }

        switch (state) {
            case CONNECTED:
                tvConnectionStatus.setText(R.string.status_connected);
                tvConnectionStatus.setTextColor(theme.connectedColor);
                tvStatusDetail.setText(R.string.status_desc_connected);
                tvConnectLabel.setText(R.string.action_disconnect);
                btnConnectReactor.setSelected(true);
                btnConnectReactor.setActivated(false);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusCardGlow(true);
                setStatusDotColorValue(viewStatusIndicator, theme.connectedColor);
                updateHeaderBadgeColor(R.string.badge_protected, theme.connectedColor);
                refreshServerSummary();
                break;

            case FETCHING_SERVERS:
                tvConnectionStatus.setText(R.string.status_fetching_servers);
                tvConnectionStatus.setTextColor(theme.accent);
                tvStatusDetail.setText(R.string.status_desc_fetching_servers);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusDotColorValue(viewStatusIndicator, theme.accent);
                updateHeaderBadgeColor(R.string.badge_connecting, theme.accent);
                break;

            case CHECKING_SERVER:
                tvConnectionStatus.setText(R.string.status_checking_server);
                tvConnectionStatus.setTextColor(theme.accent);
                tvStatusDetail.setText(R.string.status_desc_checking_server);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusDotColorValue(viewStatusIndicator, theme.accent);
                updateHeaderBadgeColor(R.string.badge_connecting, theme.accent);
                break;

            case DOWNLOADING_CONFIG:
                tvConnectionStatus.setText(R.string.status_downloading_config);
                tvConnectionStatus.setTextColor(theme.accent);
                tvStatusDetail.setText(R.string.status_desc_downloading_config);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusDotColorValue(viewStatusIndicator, theme.accent);
                updateHeaderBadgeColor(R.string.badge_connecting, theme.accent);
                refreshServerSummary();
                break;

            case CONNECTING:
                tvConnectionStatus.setText(R.string.status_connecting);
                tvConnectionStatus.setTextColor(theme.accent);
                tvStatusDetail.setText(R.string.status_desc_connecting);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusDotColorValue(viewStatusIndicator, theme.accent);
                updateHeaderBadgeColor(R.string.badge_connecting, theme.accent);
                refreshServerSummary();
                break;

            case AUTHENTICATING:
                tvConnectionStatus.setText(R.string.status_authenticating);
                tvConnectionStatus.setTextColor(theme.accent);
                tvStatusDetail.setText(R.string.status_desc_authenticating);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusDotColorValue(viewStatusIndicator, theme.accent);
                updateHeaderBadgeColor(R.string.badge_connecting, theme.accent);
                break;

            case RECONNECTING:
                tvConnectionStatus.setText(R.string.status_reconnecting);
                tvConnectionStatus.setTextColor(theme.accent);
                tvStatusDetail.setText(!TextUtils.isEmpty(detailMessage)
                        ? detailMessage
                        : getString(R.string.status_desc_reconnecting));
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusDotColorValue(viewStatusIndicator, theme.accent);
                updateHeaderBadgeColor(R.string.badge_connecting, theme.accent);
                refreshServerSummary();
                break;

            case FAILED:
                OpenVpnManager.ErrorCategory cat = openVpnManager.getLastErrorCategory();
                if (cat == OpenVpnManager.ErrorCategory.NO_INTERNET) {
                    tvConnectionStatus.setText(R.string.status_no_network);
                    tvConnectionStatus.setTextColor(theme.warningColor);
                    setStatusDotColorValue(viewStatusIndicator, theme.warningColor);
                } else if (cat == OpenVpnManager.ErrorCategory.AUTH_FAILED) {
                    tvConnectionStatus.setText(R.string.status_auth_failed);
                    tvConnectionStatus.setTextColor(theme.errorColor);
                    setStatusDotColorValue(viewStatusIndicator, theme.errorColor);
                } else {
                    tvConnectionStatus.setText(R.string.status_error);
                    tvConnectionStatus.setTextColor(theme.errorColor);
                    setStatusDotColorValue(viewStatusIndicator, theme.errorColor);
                }
                tvStatusDetail.setText(!TextUtils.isEmpty(detailMessage)
                        ? detailMessage
                        : getString(R.string.err_no_available_server));
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusCardGlow(false);
                updateHeaderBadgeColor(R.string.badge_standby, theme.goldAccent);
                break;

            case DISCONNECTED:
            default:
                tvConnectionStatus.setText(R.string.status_disconnected);
                tvConnectionStatus.setTextColor(theme.textPrimary);
                tvStatusDetail.setText(R.string.status_desc_disconnected);
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                ThemeManager.applyToConnectButton(btnConnectReactor, theme);
                setStatusCardGlow(false);
                setStatusDotColorValue(viewStatusIndicator, theme.textMuted);
                updateHeaderBadgeColor(R.string.badge_standby, theme.goldAccent);
                break;
        }
    }

    private void setStatusCardGlow(boolean glowing) {
        if (cardStatus != null) {
            ThemeManager.applyToCard(cardStatus, ThemeManager.getCurrentTheme(this), glowing);
        }
    }

    private void updateHeaderBadgeColor(int textRes, int color) {
        if (tvPremiumStatusBadge != null) {
            tvPremiumStatusBadge.setText(textRes);
            tvPremiumStatusBadge.setTextColor(color);
        }
        setStatusDotColorValue(viewBadgeDot, color);
    }

    private void setStatusDotColorValue(View dot, int color) {
        if (dot == null) {
            return;
        }
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        shape.setColor(color);
        dot.setBackground(shape);
    }

    @Override
    public void onVpnError(String errorMessage) {
        if (!TextUtils.isEmpty(errorMessage)) {
            Toast.makeText(this, errorMessage, Toast.LENGTH_LONG).show();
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
            tvSessionTimer.setText(ConnectionMonitor.formatDuration(elapsedSeconds));
            tvDownloadSpeed.setText(ConnectionMonitor.formatSpeed(rxBytesPerSec));
            tvUploadSpeed.setText(ConnectionMonitor.formatSpeed(txBytesPerSec));
        } else {
            String na = getString(R.string.label_metric_unavailable);
            tvSessionTimer.setText(na);
            tvDownloadSpeed.setText(na);
            tvUploadSpeed.setText(na);
        }
    }

    @Override
    public void onNetworkAvailabilityChanged(boolean available) {
        if (!available && openVpnManager.getCurrentState() == OpenVpnManager.VpnState.DISCONNECTED) {
            tvStatusDetail.setText(R.string.status_desc_no_network);
        }
    }
}
