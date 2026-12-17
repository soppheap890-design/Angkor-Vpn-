package com.angkor.beta;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

/**
 * Primary gaming VPN dashboard displaying live OpenVPN status, animated neon reactor,
 * upload/download speed telemetry, session timer, server card, and auto-connect control.
 */
public class MainActivity extends AppCompatActivity implements
        OpenVpnManager.StateObserver,
        ConnectionMonitor.TelemetryListener {

    private PreferencesManager prefsManager;
    private ServerManager serverManager;
    private OpenVpnManager openVpnManager;
    private AutoConnectManager autoConnectManager;
    private ConnectionMonitor connectionMonitor;

    private View mainContentContainer;
    private View btnConnectReactor;
    private View viewStatusIndicator;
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

    private VpnServer pendingServerForVpnConsent;
    private boolean launchAutoConnectAttempted = false;

    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK) {
                    VpnServer target = pendingServerForVpnConsent != null
                            ? pendingServerForVpnConsent
                            : serverManager.getSelectedServer();
                    pendingServerForVpnConsent = null;
                    if (target != null) {
                        initiateConnectionAfterPermission(target);
                    }
                } else {
                    pendingServerForVpnConsent = null;
                    Toast.makeText(this, R.string.msg_vpn_permission_denied, Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    Toast.makeText(this, R.string.msg_notif_permission_denied, Toast.LENGTH_SHORT).show();
                }
                proceedWithVpnStart();
            });

    private final ActivityResultLauncher<String[]> ovpnPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    importOvpnUri(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefsManager = PreferencesManager.getInstance(this);
        serverManager = ServerManager.getInstance(this);
        openVpnManager = OpenVpnManager.getInstance(this);
        autoConnectManager = AutoConnectManager.getInstance(this);
        connectionMonitor = ConnectionMonitor.getInstance(this);

        bindViews();
        applyEdgeToEdgeInsets();
        setupListeners();
    }

    @Override
    protected void onStart() {
        super.onStart();
        openVpnManager.addObserver(this);
        connectionMonitor.addListener(this);
        refreshServerSummary();
        refreshAutoConnectSwitch();
        serverManager.measureLatenciesAsync(servers -> {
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
    }

    private void applyEdgeToEdgeInsets() {
        final int basePadLeft = mainContentContainer.getPaddingLeft();
        final int basePadTop = mainContentContainer.getPaddingTop();
        final int basePadRight = mainContentContainer.getPaddingRight();
        final int basePadBottom = mainContentContainer.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_main), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            mainContentContainer.setPadding(
                    basePadLeft + bars.left,
                    basePadTop + bars.top,
                    basePadRight + bars.right,
                    basePadBottom + bars.bottom
            );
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

        ImageButton btnSettings = findViewById(R.id.btn_settings_top);
        btnSettings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        ImageButton btnProfile = findViewById(R.id.btn_profile_top);
        btnProfile.setOnClickListener(v ->
                startActivity(new Intent(this, ProfileActivity.class)));

        ImageButton btnTelegramTop = findViewById(R.id.btn_telegram_top);
        btnTelegramTop.setOnClickListener(v -> openTelegramSupport());

        MaterialButton btnTelegramHome = findViewById(R.id.btn_telegram_home);
        btnTelegramHome.setOnClickListener(v -> openTelegramSupport());

        MaterialButton btnImportHome = findViewById(R.id.btn_import_ovpn_home);
        btnImportHome.setOnClickListener(v ->
                ovpnPickerLauncher.launch(new String[]{"*/*"}));

        switchAutoConnect.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) {
                return;
            }
            prefsManager.setAutoConnectEnabled(isChecked);
            if (isChecked && !openVpnManager.isConnectedOrConnecting()) {
                VpnServer best = serverManager.selectBestAvailableServer();
                if (best != null && best.hasConfig()) {
                    startVpnWithPermissions(best);
                } else {
                    Toast.makeText(this, R.string.msg_no_available_server, Toast.LENGTH_SHORT).show();
                }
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
        VpnServer server = serverManager.getSelectedServer();
        if (server == null || !server.hasConfig()) {
            VpnServer best = serverManager.selectBestAvailableServer();
            if (best != null && best.hasConfig()) {
                server = best;
                refreshServerSummary();
            }
        }
        if (server == null || !server.hasConfig()) {
            showConfigRequiredDialog();
            return;
        }
        autoConnectManager.resetManualStopForUserConnect();
        startVpnWithPermissions(server);
    }

    private void startVpnWithPermissions(VpnServer server) {
        pendingServerForVpnConsent = server;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && prefsManager.areNotificationsEnabled()
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        proceedWithVpnStart();
    }

    private void proceedWithVpnStart() {
        VpnServer target = pendingServerForVpnConsent != null
                ? pendingServerForVpnConsent
                : serverManager.getSelectedServer();
        if (target == null || !target.hasConfig()) {
            showConfigRequiredDialog();
            return;
        }
        Intent consentIntent = openVpnManager.prepareVpnIntent(this);
        if (consentIntent != null) {
            vpnConsentLauncher.launch(consentIntent);
        } else {
            pendingServerForVpnConsent = null;
            initiateConnectionAfterPermission(target);
        }
    }

    private void initiateConnectionAfterPermission(VpnServer server) {
        if (server.isRequiresAuth() && !server.hasCredentials()) {
            showCredentialsDialog(server);
            return;
        }
        openVpnManager.connect(server);
    }

    private void showCredentialsDialog(VpnServer server) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_credentials, null);
        TextInputEditText etUsername = dialogView.findViewById(R.id.et_vpn_username);
        TextInputEditText etPassword = dialogView.findViewById(R.id.et_vpn_password);
        if (!TextUtils.isEmpty(server.getUsername())) {
            etUsername.setText(server.getUsername());
        }
        if (!TextUtils.isEmpty(server.getPassword())) {
            etPassword.setText(server.getPassword());
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_credentials_title)
                .setView(dialogView)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.btn_save_connect, (d, which) -> {
                    String user = etUsername.getText() != null ? etUsername.getText().toString().trim() : "";
                    String pass = etPassword.getText() != null ? etPassword.getText().toString() : "";
                    serverManager.saveCredentials(server.getId(), user, pass);
                    openVpnManager.connect(server);
                })
                .show();
    }

    private void showConfigRequiredDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.app_name)
                .setMessage(R.string.msg_config_missing)
                .setPositiveButton(R.string.label_import_ovpn, (d, w) ->
                        ovpnPickerLauncher.launch(new String[]{"*/*"}))
                .setNeutralButton(R.string.nav_servers, (d, w) ->
                        startActivity(new Intent(this, ServerActivity.class)))
                .setNegativeButton(R.string.btn_close, null)
                .show();
    }

    private void importOvpnUri(Uri uri) {
        try {
            VpnServer selected = serverManager.getSelectedServer();
            String targetSlot = (selected != null && !selected.hasConfig() && !selected.isCustomImported())
                    ? selected.getId()
                    : null;
            VpnServer imported = serverManager.importOvpnFromUri(uri, targetSlot);
            Toast.makeText(this, getString(R.string.msg_ovpn_imported, imported.getName()), Toast.LENGTH_SHORT).show();
            serverManager.measureLatenciesAsync(servers -> refreshServerSummary());
            refreshServerSummary();
        } catch (Exception e) {
            Toast.makeText(this, R.string.msg_ovpn_invalid, Toast.LENGTH_LONG).show();
        }
    }

    private void refreshServerSummary() {
        VpnServer server = serverManager.getSelectedServer();
        if (server == null) {
            tvCurrentServerName.setText(R.string.no_server_selected);
            tvCurrentServerMeta.setText("");
            return;
        }
        ivSelectedFlag.setImageResource(server.getFlagDrawableRes());
        tvCurrentServerName.setText(server.getName());
        if (!server.hasConfig()) {
            tvCurrentServerMeta.setText(R.string.server_status_config_needed);
            tvCurrentServerMeta.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_warning));
        } else if (server.getLatencyMs() > 0) {
            tvCurrentServerMeta.setText(server.getRegion() + " • " + getString(R.string.latency_format, server.getLatencyMs()));
            tvCurrentServerMeta.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
        } else {
            tvCurrentServerMeta.setText(server.getRegion());
            tvCurrentServerMeta.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
        }
    }

    private void refreshAutoConnectSwitch() {
        switchAutoConnect.setChecked(prefsManager.isAutoConnectEnabled());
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
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_status_connected));
                break;

            case CONNECTING:
                tvConnectionStatus.setText(R.string.status_connecting);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
                tvStatusDetail.setText(R.string.status_desc_connecting);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
                break;

            case AUTHENTICATING:
                tvConnectionStatus.setText(R.string.status_authenticating);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
                tvStatusDetail.setText(R.string.status_desc_connecting);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
                break;

            case RECONNECTING:
                tvConnectionStatus.setText(R.string.status_reconnecting);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
                tvStatusDetail.setText(R.string.status_desc_reconnecting);
                tvConnectLabel.setText(R.string.action_cancel);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(true);
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_neon_purple));
                break;

            case NO_NETWORK:
                tvConnectionStatus.setText(R.string.status_no_network);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_warning));
                tvStatusDetail.setText(R.string.status_desc_no_network);
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_status_warning));
                break;

            case AUTH_FAILED:
                tvConnectionStatus.setText(R.string.status_auth_failed);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_error));
                tvStatusDetail.setText(!TextUtils.isEmpty(detailMessage) ? detailMessage : getString(R.string.status_auth_failed));
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_status_error));
                break;

            case ERROR:
                tvConnectionStatus.setText(R.string.status_error);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_status_error));
                tvStatusDetail.setText(!TextUtils.isEmpty(detailMessage) ? detailMessage : getString(R.string.status_error));
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_status_error));
                break;

            case DISCONNECTED:
            default:
                tvConnectionStatus.setText(R.string.status_disconnected);
                tvConnectionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_text_primary));
                tvStatusDetail.setText(R.string.status_desc_disconnected);
                tvConnectLabel.setText(R.string.action_connect);
                btnConnectReactor.setSelected(false);
                btnConnectReactor.setActivated(false);
                viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.angkor_status_disconnected));
                break;
        }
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
