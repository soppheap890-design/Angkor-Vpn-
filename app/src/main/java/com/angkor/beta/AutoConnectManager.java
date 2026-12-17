package com.angkor.beta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Handles Auto Connect on app launch/toggle, Auto Reconnect on unexpected tunnel drops,
 * automatic best-server selection, and cancellation on manual disconnect.
 */
public final class AutoConnectManager implements ConnectionMonitor.TelemetryListener {

    private static final String TAG = "AutoConnectManager";
    private static final long INITIAL_RETRY_DELAY_MS = 3000L;
    private static final long MAX_RETRY_DELAY_MS = 30000L;

    private static AutoConnectManager instance;

    private final Context appContext;
    private final PreferencesManager prefsManager;
    private final ServerManager serverManager;
    private final OpenVpnManager openVpnManager;
    private final ConnectionMonitor connectionMonitor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean manualStop = false;
    private boolean autoReconnectPending = false;
    private int retryAttempt = 0;

    private final Runnable reconnectRunnable;

    private AutoConnectManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
        this.serverManager = ServerManager.getInstance(appContext);
        this.openVpnManager = OpenVpnManager.getInstance(appContext);
        this.connectionMonitor = ConnectionMonitor.getInstance(appContext);
        this.reconnectRunnable = this::attemptReconnect;
        this.connectionMonitor.addListener(this);
    }

    private void attemptReconnect() {
        if (manualStop || !autoReconnectPending) {
            return;
        }
        if (!prefsManager.isAutoReconnectEnabled() && !prefsManager.isAutoConnectEnabled()) {
            autoReconnectPending = false;
            return;
        }
        if (!connectionMonitor.isNetworkAvailable()) {
            return;
        }
        if (openVpnManager.isConnectedOrConnecting()) {
            autoReconnectPending = false;
            return;
        }
        VpnServer server = serverManager.selectBestAvailableServer();
        if (server == null || openVpnManager.prepareVpnIntent(appContext) != null) {
            autoReconnectPending = false;
            return;
        }
        Log.i(TAG, "Auto-reconnecting to " + server.getName() + " (attempt " + (retryAttempt + 1) + ")");
        openVpnManager.markReconnecting(server.getName());
        boolean started = openVpnManager.connect(server);
        if (!started) {
            scheduleNextReconnect();
        }
    }

    public static synchronized AutoConnectManager getInstance(Context context) {
        if (instance == null) {
            instance = new AutoConnectManager(context);
        }
        return instance;
    }

    /**
     * Called when MainActivity opens. Connects automatically if Auto Connect or Connect-on-Launch
     * is enabled, a valid server config exists, and Android VPN consent has already been granted.
     * Returns true if an automatic connection was triggered, or false if user consent / config is needed.
     */
    public boolean triggerLaunchAutoConnectIfReady() {
        if (!prefsManager.isAutoConnectEnabled() && !prefsManager.isConnectOnLaunchEnabled()) {
            return false;
        }
        if (openVpnManager.isConnectedOrConnecting() || openVpnManager.isManualDisconnectRequested()) {
            return false;
        }
        if (!connectionMonitor.isNetworkAvailable()) {
            return false;
        }
        VpnServer server = serverManager.selectBestAvailableServer();
        if (server == null || !server.hasConfig()) {
            return false;
        }
        if (openVpnManager.prepareVpnIntent(appContext) != null) {
            return false;
        }
        manualStop = false;
        return openVpnManager.connect(server);
    }

    public void onUnexpectedDisconnect() {
        if (manualStop || openVpnManager.isManualDisconnectRequested()) {
            return;
        }
        if (!prefsManager.isAutoReconnectEnabled() && !prefsManager.isAutoConnectEnabled()) {
            return;
        }
        autoReconnectPending = true;
        scheduleNextReconnect();
    }

    public void onConnected() {
        manualStop = false;
        autoReconnectPending = false;
        retryAttempt = 0;
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    public void onManualDisconnect() {
        manualStop = true;
        autoReconnectPending = false;
        retryAttempt = 0;
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    public void resetManualStopForUserConnect() {
        manualStop = false;
        autoReconnectPending = false;
        retryAttempt = 0;
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    private void scheduleNextReconnect() {
        if (manualStop || !autoReconnectPending) {
            return;
        }
        long delayMs = Math.min(MAX_RETRY_DELAY_MS, INITIAL_RETRY_DELAY_MS * (1L << Math.min(retryAttempt, 3)));
        retryAttempt++;
        mainHandler.removeCallbacks(reconnectRunnable);
        mainHandler.postDelayed(reconnectRunnable, delayMs);
    }

    @Override
    public void onTelemetryUpdated(
            long elapsedSeconds,
            long rxBytesPerSec,
            long txBytesPerSec,
            long totalRxBytes,
            long totalTxBytes) {
        // Handled by UI observers
    }

    @Override
    public void onNetworkAvailabilityChanged(boolean available) {
        if (available && autoReconnectPending && !manualStop && !openVpnManager.isConnectedOrConnecting()) {
            mainHandler.removeCallbacks(reconnectRunnable);
            mainHandler.postDelayed(reconnectRunnable, 1200L);
        }
    }
}
