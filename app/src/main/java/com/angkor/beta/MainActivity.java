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
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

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
    private View btnConnectReactor;
    private View viewStatusIndicator;
    private View viewBadgeDot;
    private TextView tvPremiumStatusBadge;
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
        applyEdgeToEdgeInsets();
        BottomNavHelper.setup(this, BottomNavHelper.Tab.HOME);
        setupListeners();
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
        btnConnectReactor = findViewById(R.id.btn_connect_reactor);
        viewStatusIndicator = findViewById(R.id.view_status_indicator);
        viewBadgeDot = findViewById(R.id.view_badge_dot);
        tvPremiumStatusBadge = findViewById(R.id.tv_premium_status_badge);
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
        switchAutoConnect = findViewById(R.id.switch_auto_connect);
        switchAutoReconnect = findViewById(R.id.switch_auto_reconnect);
    }

    private void applyEdgeToEdgeInsets() {
        final View bottomNav = findViewById(R.id.bottom_nav_bar);
        final int basePadLeft = mainContentContainer.getPaddingLeft();
        final int basePadTop = mainContentContainer.getPaddingTop();
        final int basePadRight = mainContentContainer.getPaddingRight();
        final int basePadBottom = mainContentContainer.getPaddingBottom();
        final int navPadLeft = bottomNav != null ? bottomNav.getPaddingLeft() : 0;
        final int navPadTop = bottomNav != null ? bottomNav.getPaddingTop() : 0;
        final int navPadRight = bottomNav != null ? bottomNav.getPaddingRight() : 0;
        final int navPadBottom = bottomNav != null ? bottomNav.getPaddingBottom() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_main), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            mainContentContainer.setPadding(
                    basePadLeft + bars.left,
                    basePadTop + bars.top,
                    basePadRight + bars.right,
                    basePadBottom
            );
            if (bottomNav != null) {
                bottomNav.setPadding(
                        navPadLeft + bars.left,
                        navPadTop,
                        navPadRight + bars.right,
                        navPadBottom + bars.bottom
                );
            }
            return insets;
        });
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
        btnConnectReactor.animate()
                .scaleX(0.93f)
                .scaleY(0.93f)
                .setDuration(90)
                .withEndAction(() -> btnConnectReactor.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setInterpolator(new OvershootInterpolator(2.0f))
                        .setDuration(220)
                        .start())
                .start();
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
        if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
            ImportedOvpnProfile imported = FileManager.getInstance(this).getSelectedImportedProfile();
            if (imported != null) {
                ivSelectedFlag.setImageResource(R.drawable.ic_flag_custom);
                tvCurrentServerName.setText(imported.getDisplayName());
                tvCurrentServerMeta.setText(imported.getFileName() + " • " + imported.getHostSummary());
                tvCurrentServerMeta.setTextColor(ContextCompat.getColor(this,
                        imported.isValid() ? R.color.angkor_neon_blue : R.color.angkor_status_warning));
                return;
            }
        }

        VpnServer server = freeServerManager.getSelectedServer();
        if (server == null) {
            ivSelectedFlag.setImageResource(R.drawable.ic_flag_custom);
            tvCurrentServerName.setText(R.string.no_server_selected);
            tvCurrentServerMeta.setText(R.string.server_meta_auto_best);
            tvCurrentServerMeta.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
            return;
        }
        ivSelectedFlag.setImageResource(server.getFlagDrawableRes());
        tvCurrentServerName.setText(server.getDisplayCountry());
        String pingLabel = server.getLatencyMs() > 0
                ? getString(R.string.latency_format, server.getLatencyMs())
                : getString(R.string.latency_na);
        String speedLabel = VpnServer.formatSpeedMbps(server.getReportedSpeedBps());
        tvCurrentServerMeta.setText(server.getDisplayHostname() + " • " + pingLabel + " • " + speedLabel);
        tvCurrentServerMeta.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
    }

    private void refreshAutoSwitches() {
        switchAutoConnect.setChecked(prefsManager.isAutoConnectEnabled());
        switchAutoReconnect.setChecked(prefsManager.isAutoReconnectEnabled());
    }

    private void openTelegramSupport() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.telegram_url)));
            startActivity(intent);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onVpnStateChanged(OpenVpnManager.VpnState state, String detailMessage) {
        neonRingView.setVpnState(state);

        switch (state) {
            case CONNECTED:
                tvConnectionStatus.setText(R.string.status_connected);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_connected));
                tvStatusDetail.setText(R.string.status_desc_connected);
                tvConnectLabel.setText(R.string.action_disconnect);
                btnConnectReactor.setSelected(true);
                btnConnectReactor.setActivated(false);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_status_connected);
                updateHeaderBadge(R.string.badge_protected, R.color.angkor_status_connected);
                refreshServerSummary();
                break;

            case FETCHING_SERVERS:
                tvConnectionStatus.setText(R.string.status_fetching_servers);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
                tvStatusDetail.setText(R.string.status_desc_fetching_servers);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_neon_blue);
                updateHeaderBadge(R.string.badge_connecting, R.color.angkor_neon_blue);
                break;

            case CHECKING_SERVER:
                tvConnectionStatus.setText(R.string.status_checking_server);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
                tvStatusDetail.setText(R.string.status_desc_checking_server);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_neon_blue);
                updateHeaderBadge(R.string.badge_connecting, R.color.angkor_neon_blue);
                break;

            case DOWNLOADING_CONFIG:
                tvConnectionStatus.setText(R.string.status_downloading_config);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
                tvStatusDetail.setText(R.string.status_desc_downloading_config);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_neon_blue);
                updateHeaderBadge(R.string.badge_connecting, R.color.angkor_neon_blue);
                refreshServerSummary();
                break;

            case CONNECTING:
                tvConnectionStatus.setText(R.string.status_connecting);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
                tvStatusDetail.setText(R.string.status_desc_connecting);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_neon_blue);
                updateHeaderBadge(R.string.badge_connecting, R.color.angkor_neon_blue);
                refreshServerSummary();
                break;

            case AUTHENTICATING:
                tvConnectionStatus.setText(R.string.status_authenticating);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
                tvStatusDetail.setText(R.string.status_desc_authenticating);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_neon_blue);
                updateHeaderBadge(R.string.badge_connecting, R.color.angkor_neon_blue);
                break;

            case RECONNECTING:
                tvConnectionStatus.setText(R.string.status_reconnecting);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
                tvStatusDetail.setText(!TextUtils.isEmpty(detailMessage)
                        ? detailMessage
                        : getString(R.string.status_desc_reconnecting));
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_neon_blue);
                updateHeaderBadge(R.string.badge_connecting, R.color.angkor_neon_blue);
                refreshServerSummary();
                break;

            case FAILED:
                OpenVpnManager.ErrorCategory cat = openVpnManager.getLastErrorCategory();
                if (cat == OpenVpnManager.ErrorCategory.NO_INTERNET) {
                    tvConnectionStatus.setText(R.string.status_no_network);
                    tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_warning));
                    setStatusDotColor(viewStatusIndicator, R.color.angkor_status_warning);
                } else if (cat == OpenVpnManager.ErrorCategory.AUTH_FAILED) {
                    tvConnectionStatus.setText(R.string.status_auth_failed);
                    tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_error));
                    setStatusDotColor(viewStatusIndicator, R.color.angkor_status_error);
                } else {
                    tvConnectionStatus.setText(R.string.status_error);
                    tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_error));
                    setStatusDotColor(viewStatusIndicator, R.color.angkor_status_error);
                }
                tvStatusDetail.setText(!TextUtils.isEmpty(detailMessage)
                        ? detailMessage
                        : getString(R.string.err_no_available_server));
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                updateHeaderBadge(R.string.badge_standby, R.color.angkor_soft_gold);
                break;

            case DISCONNECTED:
            default:
                tvConnectionStatus.setText(R.string.status_disconnected);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_text_primary));
                tvStatusDetail.setText(R.string.status_desc_disconnected);
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                setStatusDotColor(viewStatusIndicator, R.color.angkor_status_disconnected);
                updateHeaderBadge(R.string.badge_standby, R.color.angkor_soft_gold);
                break;
        }
    }

    private void updateHeaderBadge(int textRes, int colorRes) {
        if (tvPremiumStatusBadge != null) {
            tvPremiumStatusBadge.setText(textRes);
            tvPremiumStatusBadge.setTextColor(ContextCompat.getColor(this, colorRes));
        }
        setStatusDotColor(viewBadgeDot, colorRes);
    }

    private void setStatusDotColor(View dot, int colorRes) {
        if (dot == null) {
            return;
        }
        int color = ContextCompat.getColor(this, colorRes);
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
        tvSessionTimer.setText(ConnectionMonitor.formatDuration(elapsedSeconds));
        tvDownloadSpeed.setText(ConnectionMonitor.formatSpeed(rxBytesPerSec));
        tvUploadSpeed.setText(ConnectionMonitor.formatSpeed(txBytesPerSec));
    }

    @Override
    public void onNetworkAvailabilityChanged(boolean available) {
        if (!available && openVpnManager.getCurrentState() == OpenVpnManager.VpnState.DISCONNECTED) {
            tvStatusDetail.setText(R.string.status_desc_no_network);
        }
    }
}
