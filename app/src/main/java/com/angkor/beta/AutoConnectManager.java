package com.angkor.beta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;

/**
 * Handles Auto Connect, bounded Auto Reconnect on unexpected drops (exponential backoff,
 * server list refresh, backup relay failover, max retry limit), and manual disconnect lockout.
 */
public final class AutoConnectManager implements ConnectionMonitor.TelemetryListener {

    private static final String TAG = "AutoConnectManager";
    private static final long INITIAL_RETRY_DELAY_MS = 3000L;
    private static final long MAX_RETRY_DELAY_MS = 30_000L;
    public static final int MAX_RECONNECT_ATTEMPTS = 5;
    private static final int MAX_FAILOVERS_PER_CYCLE = 4;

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
    private int failoverCountInCycle = 0;
    private Runnable pendingFailoverRunnable = null;

    private final Runnable reconnectRunnable = this::attemptReconnect;

    private AutoConnectManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
        this.freeServerManager = FreeServerManager.getInstance(appContext);
        this.openVpnManager = OpenVpnManager.getInstance(appContext);
        this.connectionMonitor = ConnectionMonitor.getInstance(appContext);
        this.connectionMonitor.addListener(this);
    }

    public static synchronized AutoConnectManager getInstance(Context context) {
        if (instance == null) {
            instance = new AutoConnectManager(context);
        }
        return instance;
    }

    public synchronized boolean isAutoReconnectPending() {
        return autoReconnectPending;
    }

    public synchronized void recordServerAttempt(String serverId) {
        if (serverId != null) {
            triedServersInCycle.add(serverId);
        }
    }

    /**
     * Automatically switches to another available relay during an active connection failure,
     * up to MAX_FAILOVERS_PER_CYCLE to prevent infinite loops.
     */
    public synchronized boolean trySwitchToFailoverServer(String failedServerId) {
        if (manualStop || openVpnManager.isManualDisconnectRequested()) {
            return false;
        }
        if (failedServerId != null && failedServerId.startsWith("imp_")) {
            return false;
        }
        if (pendingFailoverRunnable != null) {
            Log.d(TAG, "Failover switch already queued; ignoring duplicate trigger for " + failedServerId);
            return true;
        }
        if (failoverCountInCycle >= MAX_FAILOVERS_PER_CYCLE) {
            Log.w(TAG, "Reached max failover attempts (" + MAX_FAILOVERS_PER_CYCLE + ") in cycle");
            return false;
        }
        if (failedServerId != null) {
            triedServersInCycle.add(failedServerId);
            freeServerManager.recordServerFailure(failedServerId);
            freeServerManager.markServerUnavailable(failedServerId);
        }
        VpnServer next = freeServerManager.selectNextAvailableServer(triedServersInCycle);
        if (next == null || !next.hasConfig() || openVpnManager.prepareVpnIntent(appContext) != null) {
            return false;
        }
        failoverCountInCycle++;
        Log.i(TAG, "Auto-switching to backup relay (" + failoverCountInCycle + "): " + next.getDisplayHostname());
        openVpnManager.markReconnecting(next.getDisplayHostname());
        final Runnable task = () -> {
            synchronized (AutoConnectManager.this) {
                pendingFailoverRunnable = null;
                if (manualStop || openVpnManager.isManualDisconnectRequested()) {
                    return;
                }
            }
            openVpnManager.connect(next);
        };
        pendingFailoverRunnable = task;
        mainHandler.postDelayed(task, 800L);
        return true;
    }

    private synchronized void cancelPendingFailover() {
        if (pendingFailoverRunnable != null) {
            mainHandler.removeCallbacks(pendingFailoverRunnable);
            pendingFailoverRunnable = null;
        }
    }

    private synchronized void attemptReconnect() {
        if (manualStop || !autoReconnectPending || openVpnManager.isManualDisconnectRequested()) {
            return;
        }
        if (!prefsManager.isAutoReconnectEnabled() && !prefsManager.isAutoConnectEnabled()) {
            autoReconnectPending = false;
            return;
        }
        if (retryAttempt > MAX_RECONNECT_ATTEMPTS) {
            autoReconnectPending = false;
            openVpnManager.markFailed(
                    OpenVpnManager.ErrorCategory.NO_AVAILABLE_SERVER,
                    appContext.getString(R.string.err_connection_lost)
            );
            return;
        }
        if (!connectionMonitor.refreshNetworkAvailability()) {
            // Wait for network recovery via onNetworkAvailabilityChanged
            return;
        }
        if (openVpnManager.getCurrentState() == OpenVpnManager.VpnState.CONNECTED) {
            autoReconnectPending = false;
            return;
        }
        if (openVpnManager.prepareVpnIntent(appContext) != null) {
            autoReconnectPending = false;
            openVpnManager.markFailed(
                    OpenVpnManager.ErrorCategory.VPN_PERMISSION_DENIED,
                    appContext.getString(R.string.err_vpn_permission_denied)
            );
            return;
        }

        if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
            ImportedOvpnProfile imported = FileManager.getInstance(appContext).getSelectedImportedProfile();
            if (imported != null && imported.isValid()) {
                openVpnManager.markReconnecting(imported.getDisplayName());
                if (!openVpnManager.connect(imported.toVpnServer())) {
                    scheduleNextReconnect();
                }
                return;
            }
        }

        final long token = freeServerManager.startNewTaskGeneration();
        openVpnManager.markReconnecting(appContext.getString(R.string.status_desc_reconnecting));

        freeServerManager.ensureConfigurationsReadyAsync(
                token,
                true,
                new HashSet<>(triedServersInCycle),
                new FreeServerManager.ReadyCallback() {
                    @Override
                    public void onReady(VpnServer bestOrSelected) {
                        synchronized (AutoConnectManager.this) {
                            if (manualStop || openVpnManager.isManualDisconnectRequested() || !autoReconnectPending) {
                                return;
                            }
                            Log.i(TAG, "Auto-reconnecting to " + bestOrSelected.getDisplayHostname()
                                    + " (attempt " + retryAttempt + "/" + MAX_RECONNECT_ATTEMPTS + ")");
                            if (!openVpnManager.connect(bestOrSelected)) {
                                scheduleNextReconnect();
                            }
                        }
                    }

                    @Override
                    public void onUnavailable(String reason) {
                        synchronized (AutoConnectManager.this) {
                            if (!manualStop && autoReconnectPending) {
                                scheduleNextReconnect();
                            }
                        }
                    }
                }
        );
    }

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
        failoverCountInCycle = 0;
        if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
            ImportedOvpnProfile imported = FileManager.getInstance(appContext).getSelectedImportedProfile();
            if (imported != null && imported.isValid()) {
                return openVpnManager.connect(imported.toVpnServer());
            }
        }
        return openVpnManager.startOneTapConnection(false, new HashSet<>(triedServersInCycle));
    }

    public synchronized void onUnexpectedDisconnect(String failedServerId) {
        if (manualStop || openVpnManager.isManualDisconnectRequested()) {
            return;
        }
        if (!prefsManager.isAutoReconnectEnabled() && !prefsManager.isAutoConnectEnabled()) {
            return;
        }
        if (failedServerId != null) {
            triedServersInCycle.add(failedServerId);
            freeServerManager.recordServerFailure(failedServerId);
        }
        autoReconnectPending = true;
        scheduleNextReconnect();
    }

    public synchronized void onConnected() {
        manualStop = false;
        autoReconnectPending = false;
        retryAttempt = 0;
        failoverCountInCycle = 0;
        triedServersInCycle.clear();
        cancelPendingFailover();
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    public synchronized void onManualDisconnect() {
        manualStop = true;
        autoReconnectPending = false;
        retryAttempt = 0;
        failoverCountInCycle = 0;
        triedServersInCycle.clear();
        cancelPendingFailover();
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    public synchronized void resetManualStopForUserConnect() {
        manualStop = false;
        autoReconnectPending = false;
        retryAttempt = 0;
        failoverCountInCycle = 0;
        triedServersInCycle.clear();
        cancelPendingFailover();
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    private synchronized void scheduleNextReconnect() {
        if (manualStop || !autoReconnectPending) {
            return;
        }
        if (retryAttempt >= MAX_RECONNECT_ATTEMPTS) {
            autoReconnectPending = false;
            mainHandler.removeCallbacks(reconnectRunnable);
            openVpnManager.markFailed(
                    OpenVpnManager.ErrorCategory.NO_AVAILABLE_SERVER,
                    appContext.getString(R.string.err_no_available_server)
            );
            return;
        }
        long delayMs = computeBackoffDelayMs(retryAttempt);
        retryAttempt++;
        mainHandler.removeCallbacks(reconnectRunnable);
        mainHandler.postDelayed(reconnectRunnable, delayMs);
    }

    public static long computeBackoffDelayMs(int attempt) {
        int clamped = Math.max(0, Math.min(attempt, 4));
        return Math.min(MAX_RETRY_DELAY_MS, INITIAL_RETRY_DELAY_MS * (1L << clamped));
    }

    public synchronized void release() {
        cancelPendingFailover();
        mainHandler.removeCallbacks(reconnectRunnable);
        connectionMonitor.removeListener(this);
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
        if (available && autoReconnectPending && !manualStop
                && openVpnManager.getCurrentState() != OpenVpnManager.VpnState.CONNECTED) {
            mainHandler.removeCallbacks(reconnectRunnable);
            mainHandler.postDelayed(reconnectRunnable, 1200L);
        }
    }
}
