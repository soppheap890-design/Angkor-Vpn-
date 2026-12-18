package com.angkor.beta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;

/**
 * Handles Auto Connect on app launch/toggle, Auto Reconnect on unexpected tunnel drops,
 * automatic best-server selection, automatic server failover switching, and manual disconnect cancellation.
 */
public final class AutoConnectManager implements ConnectionMonitor.TelemetryListener {

    private static final String TAG = "AutoConnectManager";
    private static final long INITIAL_RETRY_DELAY_MS = 3000L;
    private static final long MAX_RETRY_DELAY_MS = 30000L;

    private static AutoConnectManager instance;

    private final Context appContext;
    private final PreferencesManager prefsManager;
    private final FreeServerManager freeServerManager;
    private final OpenVpnManager openVpnManager;
    private final ConnectionMonitor connectionMonitor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Set<String> triedServersInCycle = new HashSet<>();

    private boolean manualStop = false;
    private boolean autoReconnectPending = false;
    private int retryAttempt = 0;

    private final Runnable reconnectRunnable;

    private AutoConnectManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
        this.freeServerManager = FreeServerManager.getInstance(appContext);
        this.openVpnManager = OpenVpnManager.getInstance(appContext);
        this.connectionMonitor = ConnectionMonitor.getInstance(appContext);
        this.reconnectRunnable = this::attemptReconnect;
        this.connectionMonitor.addListener(this);
    }

    public static synchronized AutoConnectManager getInstance(Context context) {
        if (instance == null) {
            instance = new AutoConnectManager(context);
        }
        return instance;
    }

    public synchronized void recordServerAttempt(String serverId) {
        if (serverId != null) {
            triedServersInCycle.add(serverId);
        }
    }

    /**
     * Automatically switches to the next available server if the current server fails or drops.
     */
    public synchronized boolean trySwitchToFailoverServer(String failedServerId) {
        if (manualStop || openVpnManager.isManualDisconnectRequested()) {
            return false;
        }
        if (failedServerId != null) {
            triedServersInCycle.add(failedServerId);
            freeServerManager.markServerUnavailable(failedServerId);
        }
        VpnServer next = freeServerManager.selectNextAvailableServer(triedServersInCycle);
        if (next == null || !next.hasConfig() || openVpnManager.prepareVpnIntent(appContext) != null) {
            return false;
        }
        Log.i(TAG, "Auto-switching to backup relay: " + next.getDisplayHostname());
        openVpnManager.markReconnecting(next.getDisplayHostname());
        mainHandler.postDelayed(() -> {
            if (!manualStop && !openVpnManager.isManualDisconnectRequested()) {
                openVpnManager.connect(next);
            }
        }, 800L);
        return true;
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
        VpnServer server = freeServerManager.selectNextAvailableServer(triedServersInCycle);
        if (server == null) {
            triedServersInCycle.clear();
            server = freeServerManager.selectBestAvailableServer();
        }
        if (server == null || openVpnManager.prepareVpnIntent(appContext) != null) {
            autoReconnectPending = false;
            return;
        }
        Log.i(TAG, "Auto-reconnecting to " + server.getDisplayHostname() + " (attempt " + (retryAttempt + 1) + ")");
        openVpnManager.markReconnecting(server.getDisplayHostname());
        boolean started = openVpnManager.connect(server);
        if (!started) {
            scheduleNextReconnect();
        }
    }

    /**
     * Called when MainActivity opens. Automatically fetches/selects the best server and connects
     * if Auto Connect or Connect-on-Launch is enabled and Android VPN consent has already been granted.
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
        if (openVpnManager.prepareVpnIntent(appContext) != null) {
            return false;
        }
        manualStop = false;
        triedServersInCycle.clear();
        freeServerManager.ensureConfigurationsReadyAsync(new FreeServerManager.ReadyCallback() {
            @Override
            public void onReady(VpnServer bestOrSelected) {
                if (!manualStop && !openVpnManager.isConnectedOrConnecting()) {
                    openVpnManager.connect(bestOrSelected);
                }
            }

            @Override
            public void onUnavailable(String reason) {
                Log.w(TAG, "Launch auto-connect skipped: " + reason);
            }
        });
        return true;
    }

    public void onUnexpectedDisconnect(String failedServerId) {
        if (manualStop || openVpnManager.isManualDisconnectRequested()) {
            return;
        }
        if (!prefsManager.isAutoReconnectEnabled() && !prefsManager.isAutoConnectEnabled()) {
            return;
        }
        if (failedServerId != null) {
            triedServersInCycle.add(failedServerId);
        }
        autoReconnectPending = true;
        scheduleNextReconnect();
    }

    public synchronized void onConnected() {
        manualStop = false;
        autoReconnectPending = false;
        retryAttempt = 0;
        triedServersInCycle.clear();
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    public synchronized void onManualDisconnect() {
        manualStop = true;
        autoReconnectPending = false;
        retryAttempt = 0;
        triedServersInCycle.clear();
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    public synchronized void resetManualStopForUserConnect() {
        manualStop = false;
        autoReconnectPending = false;
        retryAttempt = 0;
        triedServersInCycle.clear();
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
    }

    @Override
    public void onNetworkAvailabilityChanged(boolean available) {
        if (available && autoReconnectPending && !manualStop && !openVpnManager.isConnectedOrConnecting()) {
            mainHandler.removeCallbacks(reconnectRunnable);
            mainHandler.postDelayed(reconnectRunnable, 1200L);
        }
    }
}
