package com.angkor.beta;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.io.StringReader;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicLong;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;
import de.blinkt.openvpn.core.ConnectionStatus;
import de.blinkt.openvpn.core.LogItem;
import de.blinkt.openvpn.core.OpenVPNService;
import de.blinkt.openvpn.core.ProfileManager;
import de.blinkt.openvpn.core.VpnStatus;

/**
 * Coordinates the full OpenVPN connection state machine:
 * DISCONNECTED -> FETCHING_SERVERS -> CHECKING_SERVER -> DOWNLOADING_CONFIG ->
 * CONNECTING -> AUTHENTICATING -> CONNECTED (only after real tunnel up) /
 * RECONNECTING / FAILED.
 */
public final class OpenVpnManager implements
        VpnStatus.StateListener,
        VpnStatus.ByteCountListener,
        VpnStatus.LogListener,
        ConnectionMonitor.TelemetryListener {

    private static final String TAG = "OpenVpnManager";
    private static final String ACTION_VPN_STATUS = "de.blinkt.openvpn.VPN_STATUS";
    private static final long CONNECT_TIMEOUT_MS = 30_000L;

    public enum VpnState {
        DISCONNECTED,
        FETCHING_SERVERS,
        CHECKING_SERVER,
        DOWNLOADING_CONFIG,
        CONNECTING,
        AUTHENTICATING,
        CONNECTED,
        RECONNECTING,
        FAILED
    }

    public enum ErrorCategory {
        NONE,
        NO_INTERNET,
        NO_AVAILABLE_SERVER,
        SERVER_TIMEOUT,
        INVALID_CONFIG,
        MISSING_CERTIFICATES,
        STORAGE_UNAVAILABLE,
        AUTH_FAILED,
        TLS_HANDSHAKE_FAILED,
        VPN_PERMISSION_DENIED,
        SERVICE_INIT_FAILED,
        EXEC_FALLBACK_REQUIRED,
        NETWORK_CHANGED,
        ENGINE_UNAVAILABLE
    }

    public interface StateObserver {
        void onVpnStateChanged(VpnState state, String detailMessage);
        void onVpnError(String errorMessage);
    }

    private static OpenVpnManager instance;

    private final Context appContext;
    private final ConnectionMonitor connectionMonitor;
    private final FreeServerManager freeServerManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArraySet<StateObserver> observers = new CopyOnWriteArraySet<>();
    private final AtomicLong activeAttemptToken = new AtomicLong(0L);

    private volatile VpnState currentState = VpnState.DISCONNECTED;
    private volatile String currentDetail = "";
    private volatile ErrorCategory lastErrorCategory = ErrorCategory.NONE;
    private volatile String lastErrorDetail = "";
    private volatile String lastConfigStatus = "NONE";
    private volatile boolean manualDisconnectRequested = false;
    private volatile String activeServerId = null;
    private volatile VpnServer activeServer = null;
    private volatile boolean triedOpenVpn3ForAttempt = false;
    private volatile String pendingFailureReason = null;
    private volatile ErrorCategory pendingErrorCategory = ErrorCategory.NONE;
    private volatile boolean receiverRegistered = false;
    private volatile boolean disconnecting = false;
    private volatile long suppressStaleDisconnectUntilMs = 0L;
    private volatile long lastStateListenerEventMs = 0L;
    private Runnable pendingSwitchRunnable = null;

    private final Runnable connectTimeoutRunnable = this::onConnectTimeout;

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION_VPN_STATUS.equals(intent.getAction())) {
                return;
            }
            // OpenVPNService runs in the same process, so VpnStatus.StateListener already delivers live updates.
            // Ignore delayed duplicate broadcasts to prevent stale NONETWORK/NOPROCESS from aborting a new attempt.
            if (System.currentTimeMillis() - lastStateListenerEventMs < 5_000L) {
                return;
            }
            String statusStr = intent.getStringExtra("status");
            String detailStr = intent.getStringExtra("detailstatus");
            if (statusStr != null) {
                try {
                    ConnectionStatus level = ConnectionStatus.valueOf(statusStr);
                    handleConnectionStatus(level, detailStr);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    };

    private OpenVpnManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.connectionMonitor = ConnectionMonitor.getInstance(appContext);
        this.freeServerManager = FreeServerManager.getInstance(appContext);

        VpnStatus.addStateListener(this);
        VpnStatus.addByteCountListener(this);
        VpnStatus.addLogListener(this);
        connectionMonitor.addListener(this);
        registerStatusReceiver();

        if (VpnStatus.isVPNActive()) {
            currentState = VpnState.CONNECTED;
            connectionMonitor.onSessionConnected();
        }
    }

    public static synchronized OpenVpnManager getInstance(Context context) {
        if (instance == null) {
            instance = new OpenVpnManager(context);
        }
        return instance;
    }

    private void registerStatusReceiver() {
        if (receiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(ACTION_VPN_STATUS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            appContext.registerReceiver(statusReceiver, filter);
        }
        receiverRegistered = true;
    }

    public void addObserver(StateObserver observer) {
        observers.add(observer);
        observer.onVpnStateChanged(currentState, currentDetail);
    }

    public void removeObserver(StateObserver observer) {
        observers.remove(observer);
    }

    public VpnState getCurrentState() {
        return currentState;
    }

    public ErrorCategory getLastErrorCategory() {
        return lastErrorCategory;
    }

    public String getLastErrorDetail() {
        return lastErrorDetail;
    }

    public String getLastConfigStatus() {
        return lastConfigStatus;
    }

    public VpnServer getActiveServer() {
        return activeServer;
    }

    public boolean isTunnelTransportVerified() {
        return currentState == VpnState.CONNECTED && connectionMonitor.hasActiveVpnTransport();
    }

    public String getEngineStatusLabel() {
        if (currentState == VpnState.CONNECTED) {
            return connectionMonitor.hasActiveVpnTransport()
                    ? "CONNECTED (TUN ACTIVE)"
                    : "CONNECTED (AWAITING TUN)";
        }
        return currentState.name() + (TextUtils.isEmpty(currentDetail) ? "" : " (" + currentDetail + ")");
    }

    public boolean isConnectedOrConnecting() {
        return currentState == VpnState.FETCHING_SERVERS
                || currentState == VpnState.CHECKING_SERVER
                || currentState == VpnState.DOWNLOADING_CONFIG
                || currentState == VpnState.CONNECTING
                || currentState == VpnState.AUTHENTICATING
                || currentState == VpnState.CONNECTED
                || currentState == VpnState.RECONNECTING;
    }

    public boolean isActiveHandshake() {
        return currentState == VpnState.FETCHING_SERVERS
                || currentState == VpnState.CHECKING_SERVER
                || currentState == VpnState.DOWNLOADING_CONFIG
                || currentState == VpnState.CONNECTING
                || currentState == VpnState.AUTHENTICATING
                || currentState == VpnState.RECONNECTING;
    }

    public boolean isManualDisconnectRequested() {
        return manualDisconnectRequested;
    }

    public boolean isDisconnecting() {
        return disconnecting;
    }

    public String getActiveServerId() {
        return activeServerId;
    }

    public Intent prepareVpnIntent(Context activityContext) {
        return VpnService.prepare(activityContext);
    }

    /**
     * Full one-tap connection pipeline enforcing duplicate-attempt guards, connectivity checks,
     * server discovery/probing, config download/validation, and OpenVPN initialization.
     */
    public synchronized boolean startOneTapConnection(boolean forceServerRefresh, Set<String> excludedServerIds) {
        if (isConnectedOrConnecting()) {
            Log.d(TAG, "Ignoring duplicate connection request; current state=" + currentState);
            return false;
        }
        if (!connectionMonitor.refreshNetworkAvailability()) {
            markFailed(ErrorCategory.NO_INTERNET, appContext.getString(R.string.err_no_internet));
            return false;
        }
        if (VpnService.prepare(appContext) != null) {
            markFailed(ErrorCategory.VPN_PERMISSION_DENIED, appContext.getString(R.string.err_vpn_permission_denied));
            return false;
        }

        manualDisconnectRequested = false;
        lastErrorCategory = ErrorCategory.NONE;
        lastErrorDetail = "";
        pendingErrorCategory = ErrorCategory.NONE;
        pendingFailureReason = null;

        final long attemptToken = freeServerManager.startNewTaskGeneration();
        activeAttemptToken.set(attemptToken);

        VpnServer current = !forceServerRefresh ? freeServerManager.getSelectedServer() : null;
        if (current != null
                && current.hasConfig()
                && current.isAvailable()
                && !freeServerManager.isInCooldown(current.getId())
                && (excludedServerIds == null || !excludedServerIds.contains(current.getId()))) {
            updateInternalState(VpnState.CHECKING_SERVER, current.getDisplayHostname());
            updateInternalState(VpnState.DOWNLOADING_CONFIG, current.getDisplayHostname());
            return connectInternal(current, false, attemptToken);
        }

        updateInternalState(VpnState.FETCHING_SERVERS, "");
        freeServerManager.ensureConfigurationsReadyAsync(
                attemptToken,
                forceServerRefresh,
                excludedServerIds != null ? excludedServerIds : Collections.emptySet(),
                new FreeServerManager.ReadyCallback() {
                    @Override
                    public void onStageFetchingServers() {
                        if (isCurrentAttempt(attemptToken)) {
                            updateInternalState(VpnState.FETCHING_SERVERS, "");
                        }
                    }

                    @Override
                    public void onStageCheckingServer() {
                        if (isCurrentAttempt(attemptToken)) {
                            updateInternalState(VpnState.CHECKING_SERVER, "");
                        }
                    }

                    @Override
                    public void onStageDownloadingConfig() {
                        if (isCurrentAttempt(attemptToken)) {
                            updateInternalState(VpnState.DOWNLOADING_CONFIG, "");
                        }
                    }

                    @Override
                    public void onReady(VpnServer bestOrSelected) {
                        if (isCurrentAttempt(attemptToken) && !manualDisconnectRequested) {
                            connectInternal(bestOrSelected, false, attemptToken);
                        }
                    }

                    @Override
                    public void onUnavailable(String reason) {
                        if (isCurrentAttempt(attemptToken) && !manualDisconnectRequested) {
                            markFailed(ErrorCategory.NO_AVAILABLE_SERVER, reason);
                        }
                    }
                }
        );
        return true;
    }

    public boolean connect(VpnServer server) {
        cancelPendingSwitch();
        manualDisconnectRequested = false;
        long token = freeServerManager.startNewTaskGeneration();
        activeAttemptToken.set(token);
        return connectInternal(server, false, token);
    }

    /**
     * Smoothly switches from an active/connecting tunnel to a new server, pausing briefly
     * after stopping OpenVPNService so stale NOPROCESS callbacks cannot abort the new attempt.
     */
    public synchronized boolean switchToServer(VpnServer server) {
        if (server == null) {
            return false;
        }
        cancelPendingSwitch();
        manualDisconnectRequested = false;
        final long token = freeServerManager.startNewTaskGeneration();
        activeAttemptToken.set(token);

        if (isConnectedOrConnecting() || VpnStatus.isVPNActive()) {
            cancelConnectTimeout();
            suppressStaleDisconnectUntilMs = System.currentTimeMillis() + 3_000L;
            pendingFailureReason = null;
            pendingErrorCategory = ErrorCategory.NONE;
            lastErrorCategory = ErrorCategory.NONE;
            lastErrorDetail = "";
            activeServer = server;
            activeServerId = server.getId();
            updateInternalState(VpnState.RECONNECTING, server.getDisplayHostname());
            stopOpenVpnServiceOnly();

            final Runnable switchTask = () -> {
                synchronized (OpenVpnManager.this) {
                    pendingSwitchRunnable = null;
                }
                if (isCurrentAttempt(token)) {
                    connectInternal(server, false, token);
                }
            };
            pendingSwitchRunnable = switchTask;
            mainHandler.postDelayed(switchTask, 350L);
            return true;
        }
        return connectInternal(server, false, token);
    }

    private synchronized void cancelPendingSwitch() {
        if (pendingSwitchRunnable != null) {
            mainHandler.removeCallbacks(pendingSwitchRunnable);
            pendingSwitchRunnable = null;
        }
    }

    private boolean isCurrentAttempt(long token) {
        return token == activeAttemptToken.get() && !manualDisconnectRequested;
    }

    private synchronized boolean connectInternal(VpnServer server, boolean useOpenVpn3, long attemptToken) {
        if (!isCurrentAttempt(attemptToken)) {
            return false;
        }
        if (!useOpenVpn3
                && server != null
                && server.getId().equals(activeServerId)
                && (currentState == VpnState.CONNECTING || currentState == VpnState.AUTHENTICATING)) {
            Log.d(TAG, "Ignoring duplicate connectInternal for same active handshake");
            return true;
        }
        if (!connectionMonitor.refreshNetworkAvailability()) {
            markFailed(ErrorCategory.NO_INTERNET, appContext.getString(R.string.err_no_internet));
            return false;
        }
        if (server == null || TextUtils.isEmpty(server.getOvpnConfig())) {
            lastConfigStatus = "EMPTY";
            markFailed(ErrorCategory.NO_AVAILABLE_SERVER, appContext.getString(R.string.err_no_available_server));
            return false;
        }
        if (!server.hasValidDnsDirectives() || !server.hasTlsDirectives() || !server.hasConfig()) {
            if (!server.isCustomImported()) {
                freeServerManager.markServerUnavailable(server.getId());
            }
            if (!server.hasTlsDirectives()) {
                lastConfigStatus = "MISSING_CERTIFICATES";
                markFailed(ErrorCategory.MISSING_CERTIFICATES, appContext.getString(R.string.err_missing_certificates));
            } else {
                lastConfigStatus = "INVALID";
                markFailed(ErrorCategory.INVALID_CONFIG, appContext.getString(R.string.err_invalid_ovpn_file));
            }
            return false;
        }
        if (VpnService.prepare(appContext) != null) {
            markFailed(ErrorCategory.VPN_PERMISSION_DENIED, appContext.getString(R.string.err_vpn_permission_denied));
            return false;
        }

        VpnProfile profile;
        try {
            ConfigParser parser = new ConfigParser();
            parser.parseConfig(new StringReader(server.getOvpnConfig()));
            profile = parser.convertProfile();
            if (profile == null) {
                lastConfigStatus = "INVALID";
                if (!server.isCustomImported()) {
                    freeServerManager.markServerUnavailable(server.getId());
                }
                markFailed(ErrorCategory.INVALID_CONFIG, appContext.getString(R.string.err_invalid_ovpn_file));
                return false;
            }
            VpnProfile.mDoUseOpenVPN3 = useOpenVpn3;
            int checkError = profile.checkProfile(appContext, useOpenVpn3);
            if (checkError != de.blinkt.openvpn.R.string.no_error_found) {
                Log.e(TAG, "Profile validation error: " + appContext.getString(checkError));
                if (!server.isCustomImported()) {
                    freeServerManager.markServerUnavailable(server.getId());
                }
                if (checkError == de.blinkt.openvpn.R.string.no_ca_cert_selected
                        || checkError == de.blinkt.openvpn.R.string.no_keystore_cert_selected) {
                    lastConfigStatus = "MISSING_CERTIFICATES";
                    markFailed(ErrorCategory.MISSING_CERTIFICATES, appContext.getString(R.string.err_missing_certificates));
                } else {
                    lastConfigStatus = "INVALID";
                    markFailed(ErrorCategory.INVALID_CONFIG, appContext.getString(R.string.err_invalid_ovpn_file));
                }
                return false;
            }
        } catch (Exception e) {
            Log.e(TAG, "Invalid OpenVPN configuration", e);
            lastConfigStatus = "PARSE_ERROR";
            if (!server.isCustomImported()) {
                freeServerManager.markServerUnavailable(server.getId());
            }
            markFailed(ErrorCategory.INVALID_CONFIG, appContext.getString(R.string.err_invalid_ovpn_file));
            return false;
        }

        // Preserve strict TLS/cert hostname verification and supply reliable DNS fallback when not pushed
        profile.mName = server.getDisplayCountry();
        profile.mProfileCreator = appContext.getPackageName();
        String effectiveUser = server.getUsername() != null ? server.getUsername() : "";
        String effectivePass = server.getPassword() != null ? server.getPassword() : "";
        if (server.isPublicRelay() && !server.isCustomImported()) {
            if (TextUtils.isEmpty(effectiveUser)) {
                effectiveUser = "vpn";
            }
            if (TextUtils.isEmpty(effectivePass)) {
                effectivePass = "vpn";
            }
        }
        profile.mUsername = effectiveUser;
        profile.mPassword = effectivePass;
        if (!profile.mUsePull && TextUtils.isEmpty(profile.mDNS1)) {
            profile.mOverrideDNS = true;
            profile.mDNS1 = "1.1.1.1";
            profile.mDNS2 = "8.8.8.8";
        }

        if (profile.isUserPWAuth() && profile.needUserPWInput(null, null) != 0) {
            lastConfigStatus = "AUTH_REQUIRED";
            if (!server.isCustomImported()) {
                freeServerManager.markServerUnavailable(server.getId());
            }
            markFailed(ErrorCategory.AUTH_FAILED, appContext.getString(R.string.err_auth_failed));
            return false;
        }

        manualDisconnectRequested = false;
        activeServer = server;
        activeServerId = server.getId();
        triedOpenVpn3ForAttempt = useOpenVpn3;
        pendingFailureReason = null;
        pendingErrorCategory = ErrorCategory.NONE;
        lastErrorCategory = ErrorCategory.NONE;
        lastErrorDetail = "";
        lastConfigStatus = useOpenVpn3 ? "VALID (OVPN3)" : "VALID";

        AutoConnectManager.getInstance(appContext).recordServerAttempt(server.getId());
        suppressStaleDisconnectUntilMs = Math.max(suppressStaleDisconnectUntilMs, System.currentTimeMillis() + 1_800L);
        updateInternalState(VpnState.CONNECTING, server.getDisplayHostname());
        scheduleConnectTimeout();

        try {
            ProfileManager.setTemporaryProfile(appContext, profile);
            Intent startIntent = profile.getStartServiceIntent(appContext, "AngkorVPN", true);
            startOpenVpnServiceSafely(startIntent);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize OpenVPNService", e);
            cancelConnectTimeout();
            handleLaunchFailure(server.getId(), appContext.getString(R.string.err_service_init_failed));
            return false;
        }
    }

    private void startOpenVpnServiceSafely(Intent startIntent) {
        try {
            appContext.startService(startIntent);
        } catch (IllegalStateException backgroundRestriction) {
            ContextCompat.startForegroundService(appContext, startIntent);
        }
    }

    private void handleLaunchFailure(String failedServerId, String errorMsg) {
        boolean switched = AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(failedServerId);
        if (!switched) {
            markFailed(ErrorCategory.SERVICE_INIT_FAILED, errorMsg);
        }
    }

    public void markFailed(ErrorCategory category, String reason) {
        cancelConnectTimeout();
        lastErrorCategory = category != null ? category : ErrorCategory.NONE;
        String msg = !TextUtils.isEmpty(reason) ? reason : messageForCategory(lastErrorCategory);
        lastErrorDetail = msg;
        updateInternalState(VpnState.FAILED, msg);
        notifyError(msg);
    }

    public void markNoInternet() {
        markFailed(ErrorCategory.NO_INTERNET, appContext.getString(R.string.err_no_internet));
    }

    public void markAuthFailed(String reason) {
        markFailed(ErrorCategory.AUTH_FAILED, !TextUtils.isEmpty(reason) ? reason : appContext.getString(R.string.err_auth_failed));
    }

    public void markConnectionFailed(String reason) {
        markFailed(ErrorCategory.NO_AVAILABLE_SERVER, reason);
    }

    public void markReconnecting(String detail) {
        cancelConnectTimeout();
        pendingFailureReason = null;
        pendingErrorCategory = ErrorCategory.NONE;
        suppressStaleDisconnectUntilMs = Math.max(suppressStaleDisconnectUntilMs, System.currentTimeMillis() + 3_500L);
        updateInternalState(VpnState.RECONNECTING, detail != null ? detail : "");
    }

    private void scheduleConnectTimeout() {
        mainHandler.removeCallbacks(connectTimeoutRunnable);
        mainHandler.postDelayed(connectTimeoutRunnable, CONNECT_TIMEOUT_MS);
    }

    private void cancelConnectTimeout() {
        mainHandler.removeCallbacks(connectTimeoutRunnable);
    }

    private void onConnectTimeout() {
        if (manualDisconnectRequested || currentState == VpnState.CONNECTED) {
            return;
        }
        if (currentState != VpnState.CONNECTING
                && currentState != VpnState.AUTHENTICATING
                && currentState != VpnState.RECONNECTING) {
            return;
        }
        Log.w(TAG, "OpenVPN handshake timed out after " + CONNECT_TIMEOUT_MS + " ms");
        stopOpenVpnServiceOnly();
        String timedOutServerId = activeServerId;
        if (timedOutServerId != null
                && AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(timedOutServerId)) {
            return;
        }
        markFailed(ErrorCategory.SERVER_TIMEOUT, appContext.getString(R.string.err_connection_timeout));
    }

    private void stopOpenVpnServiceOnly() {
        try {
            Intent disconnectIntent = new Intent(appContext, OpenVPNService.class);
            disconnectIntent.setAction(OpenVPNService.DISCONNECT_VPN);
            appContext.startService(disconnectIntent);
        } catch (Exception e) {
            Log.e(TAG, "Error stopping OpenVPNService", e);
        }
        connectionMonitor.onSessionEnded();
    }

    public void disconnect(boolean userInitiated) {
        disconnecting = true;
        cancelPendingSwitch();
        cancelConnectTimeout();
        activeAttemptToken.incrementAndGet();
        freeServerManager.cancelObsoleteTasks();

        if (userInitiated) {
            manualDisconnectRequested = true;
            suppressStaleDisconnectUntilMs = 0L;
            pendingFailureReason = null;
            pendingErrorCategory = ErrorCategory.NONE;
            lastErrorCategory = ErrorCategory.NONE;
            lastErrorDetail = "";
            AutoConnectManager.getInstance(appContext).onManualDisconnect();
        } else {
            suppressStaleDisconnectUntilMs = System.currentTimeMillis() + 2_500L;
        }
        if (isConnectedOrConnecting() || VpnStatus.isVPNActive()) {
            stopOpenVpnServiceOnly();
        } else {
            connectionMonitor.onSessionEnded();
        }
        disconnecting = false;
        updateInternalState(VpnState.DISCONNECTED, "");
    }

    @Override
    public void updateState(
            String state,
            String logmessage,
            int localizedResId,
            ConnectionStatus level,
            Intent intent) {
        lastStateListenerEventMs = System.currentTimeMillis();
        String detail = !TextUtils.isEmpty(logmessage) ? logmessage : state;
        handleConnectionStatus(level, detail);
    }

    @Override
    public void setConnectedVPN(String uuid) {
    }

    @Override
    public void updateByteCount(long in, long out, long diffIn, long diffOut) {
        connectionMonitor.onByteCountUpdate(in, out, diffIn, diffOut);
    }

    @Override
    public void newLog(LogItem logItem) {
        if (logItem == null) {
            return;
        }
        VpnStatus.LogLevel level = logItem.getLogLevel();
        String msg = logItem.getString(appContext);
        if (TextUtils.isEmpty(msg)) {
            return;
        }

        if (level == VpnStatus.LogLevel.ERROR) {
            String safeLog = sanitizeDiagnosticLog(msg);
            Log.e(TAG, "OpenVPN Log Error: " + safeLog);
            ErrorCategory category = classifyEngineError(msg);
            if (category == ErrorCategory.EXEC_FALLBACK_REQUIRED
                    && !triedOpenVpn3ForAttempt
                    && activeServer != null
                    && !manualDisconnectRequested
                    && currentState != VpnState.CONNECTED) {
                triedOpenVpn3ForAttempt = true;
                Log.i(TAG, "Retrying OpenVPN connection using in-process OpenVPN3 engine");
                final VpnServer retryTarget = activeServer;
                final long tokenSnapshot = activeAttemptToken.get();
                mainHandler.post(() -> {
                    if (!manualDisconnectRequested
                            && currentState != VpnState.CONNECTED
                            && tokenSnapshot == activeAttemptToken.get()) {
                        stopOpenVpnServiceOnly();
                        connectInternal(retryTarget, true, tokenSnapshot);
                    }
                });
                return;
            }
            if (category != ErrorCategory.NONE) {
                pendingErrorCategory = category;
                pendingFailureReason = messageForCategory(category);
            } else if (pendingFailureReason == null) {
                pendingFailureReason = msg;
            }
        }
    }

    private void handleConnectionStatus(ConnectionStatus level, String detail) {
        if (level == null) {
            return;
        }
        switch (level) {
            case LEVEL_CONNECTED:
                if (manualDisconnectRequested) {
                    stopOpenVpnServiceOnly();
                    return;
                }
                cancelConnectTimeout();
                pendingFailureReason = null;
                pendingErrorCategory = ErrorCategory.NONE;
                lastErrorCategory = ErrorCategory.NONE;
                lastErrorDetail = "";
                if (activeServerId != null) {
                    freeServerManager.recordServerSuccess(activeServerId);
                }
                connectionMonitor.onSessionConnected();
                AutoConnectManager.getInstance(appContext).onConnected();
                updateInternalState(VpnState.CONNECTED, detail != null ? detail : "");
                break;

            case LEVEL_START:
            case LEVEL_CONNECTING_NO_SERVER_REPLY_YET:
                if (!manualDisconnectRequested) {
                    scheduleConnectTimeout();
                    updateInternalState(VpnState.CONNECTING, detail != null ? detail : "");
                }
                break;

            case LEVEL_CONNECTING_SERVER_REPLIED:
                if (!manualDisconnectRequested) {
                    scheduleConnectTimeout();
                    updateInternalState(VpnState.AUTHENTICATING, detail != null ? detail : "");
                }
                break;

            case LEVEL_NONETWORK:
                if (manualDisconnectRequested) {
                    return;
                }
                if (currentState == VpnState.CONNECTING
                        || currentState == VpnState.AUTHENTICATING
                        || currentState == VpnState.RECONNECTING) {
                    // com.fleetvpn:openvpn routinely emits NONETWORK ~50-150ms after VPN_GENERATE_CONFIG
                    // right before TCP_CONNECT -> WAIT -> AUTH -> CONNECTED. Never abort an active handshake here.
                    Log.d(TAG, "Ignoring transient NONETWORK during active handshake (" + currentState + ")");
                    scheduleConnectTimeout();
                    break;
                }
                if (connectionMonitor.refreshNetworkAvailability()) {
                    Log.d(TAG, "Ignoring transient NONETWORK while device network is available");
                    if (currentState == VpnState.CONNECTED) {
                        scheduleConnectTimeout();
                        updateInternalState(VpnState.RECONNECTING, detail != null ? detail : "");
                    }
                    break;
                }
                cancelConnectTimeout();
                connectionMonitor.onSessionEnded();
                markNoInternet();
                break;

            case LEVEL_WAITING_FOR_USER_INPUT:
            case LEVEL_AUTH_FAILED:
                cancelConnectTimeout();
                String authFailedServerId = activeServerId;
                pendingFailureReason = null;
                pendingErrorCategory = ErrorCategory.NONE;
                if (!manualDisconnectRequested && authFailedServerId != null && !authFailedServerId.startsWith("imp_")) {
                    freeServerManager.recordServerFailure(authFailedServerId);
                    suppressStaleDisconnectUntilMs = System.currentTimeMillis() + 3_500L;
                    stopOpenVpnServiceOnly();
                    if (AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(authFailedServerId)) {
                        return;
                    }
                } else {
                    stopOpenVpnServiceOnly();
                }
                markAuthFailed(appContext.getString(R.string.err_auth_failed));
                break;

            case LEVEL_VPNPAUSED:
                if (!manualDisconnectRequested) {
                    scheduleConnectTimeout();
                    updateInternalState(VpnState.RECONNECTING, detail != null ? detail : "");
                }
                break;

            case LEVEL_NOTCONNECTED:
            case UNKNOWN_LEVEL:
            default:
                boolean isStaleTeardownEvent = (detail == null
                        || detail.isEmpty()
                        || "NOPROCESS".equalsIgnoreCase(detail)
                        || "EXITING".equalsIgnoreCase(detail));
                if (!manualDisconnectRequested
                        && isStaleTeardownEvent
                        && pendingErrorCategory == ErrorCategory.NONE
                        && TextUtils.isEmpty(pendingFailureReason)
                        && System.currentTimeMillis() < suppressStaleDisconnectUntilMs
                        && (currentState == VpnState.CONNECTING
                        || currentState == VpnState.AUTHENTICATING
                        || currentState == VpnState.RECONNECTING)) {
                    Log.d(TAG, "Ignoring stale teardown event (" + detail + ") during transition/failover");
                    break;
                }
                cancelConnectTimeout();
                boolean wasConnecting = (currentState == VpnState.CONNECTING
                        || currentState == VpnState.AUTHENTICATING
                        || currentState == VpnState.RECONNECTING);
                boolean wasConnected = (currentState == VpnState.CONNECTED);
                boolean alreadyFailed = (currentState == VpnState.FAILED);
                connectionMonitor.onSessionEnded();

                if (!manualDisconnectRequested && alreadyFailed) {
                    return;
                }

                if (!manualDisconnectRequested && (wasConnecting || wasConnected)) {
                    if (wasConnected) {
                        AutoConnectManager.getInstance(appContext).onUnexpectedDisconnect(activeServerId);
                        if (AutoConnectManager.getInstance(appContext).isAutoReconnectPending()) {
                            updateInternalState(VpnState.RECONNECTING, "");
                            return;
                        }
                    } else if (AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(activeServerId)) {
                        return;
                    }

                    if (pendingErrorCategory != ErrorCategory.NONE) {
                        markFailed(pendingErrorCategory, pendingFailureReason);
                        return;
                    }
                    if (!TextUtils.isEmpty(pendingFailureReason)) {
                        markFailed(ErrorCategory.NO_AVAILABLE_SERVER, pendingFailureReason);
                        return;
                    }
                    if (wasConnecting) {
                        markFailed(ErrorCategory.SERVER_TIMEOUT, appContext.getString(R.string.err_connection_timeout));
                        return;
                    }
                }
                updateInternalState(VpnState.DISCONNECTED, "");
                break;
        }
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
        if (!available && isConnectedOrConnecting() && !manualDisconnectRequested) {
            updateInternalState(VpnState.RECONNECTING, appContext.getString(R.string.status_desc_no_network));
        }
    }

    @Override
    public void onNetworkTransportChanged(
            ConnectionMonitor.NetworkTransport previous,
            ConnectionMonitor.NetworkTransport current) {
        if (manualDisconnectRequested
                || previous == ConnectionMonitor.NetworkTransport.NONE
                || current == ConnectionMonitor.NetworkTransport.NONE
                || previous == current) {
            return;
        }
        // Smooth Wi-Fi <-> Mobile Data handoff: re-anchor tunnel over the new transport
        if (currentState == VpnState.CONNECTED) {
            Log.i(TAG, "Transport changed (" + previous + " -> " + current + "); re-anchoring VPN tunnel");
            final VpnServer target = activeServer;
            cancelConnectTimeout();
            stopOpenVpnServiceOnly();
            updateInternalState(VpnState.RECONNECTING, target != null ? target.getDisplayHostname() : "");
            mainHandler.postDelayed(() -> {
                if (!manualDisconnectRequested && connectionMonitor.isNetworkAvailable()) {
                    if (target != null && target.hasConfig()) {
                        connect(target);
                    } else {
                        startOneTapConnection(false, Collections.emptySet());
                    }
                }
            }, 900L);
        }
    }

    private String messageForCategory(ErrorCategory category) {
        switch (category) {
            case NO_INTERNET:
                return appContext.getString(R.string.err_no_internet);
            case INVALID_CONFIG:
                return appContext.getString(R.string.err_invalid_ovpn_file);
            case MISSING_CERTIFICATES:
                return appContext.getString(R.string.err_missing_certificates);
            case STORAGE_UNAVAILABLE:
                return appContext.getString(R.string.err_storage_unavailable);
            case AUTH_FAILED:
                return appContext.getString(R.string.err_auth_failed);
            case TLS_HANDSHAKE_FAILED:
                return appContext.getString(R.string.err_tls_handshake_failed);
            case VPN_PERMISSION_DENIED:
                return appContext.getString(R.string.err_vpn_permission_denied);
            case SERVER_TIMEOUT:
                return appContext.getString(R.string.err_connection_timeout);
            case SERVICE_INIT_FAILED:
                return appContext.getString(R.string.err_service_init_failed);
            case NETWORK_CHANGED:
                return appContext.getString(R.string.err_network_changed);
            case ENGINE_UNAVAILABLE:
                return appContext.getString(R.string.err_engine_unavailable);
            case NO_AVAILABLE_SERVER:
            default:
                return appContext.getString(R.string.err_no_available_server);
        }
    }

    /**
     * Scrubs sensitive tokens, passwords, private key headers, and PEM blocks from diagnostic
     * messages before logging or displaying notifications.
     */
    public static String sanitizeDiagnosticLog(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String sanitized = raw;
        sanitized = sanitized.replaceAll(
                "(?is)-----BEGIN [^-]*PRIVATE KEY-----.*?-----END [^-]*PRIVATE KEY-----",
                "[REDACTED_PRIVATE_KEY]"
        );
        sanitized = sanitized.replaceAll(
                "(?i)(password|passwd|passphrase|secret|token|auth-user-pass)\\s*[:=]\\s*\\S+",
                "$1=[REDACTED]"
        );
        sanitized = sanitized.replaceAll(
                "(?i)(password|passwd|passphrase)\\s+\\S+",
                "$1 [REDACTED]"
        );
        return sanitized;
    }

    public static ErrorCategory classifyEngineError(String rawMessage) {
        if (rawMessage == null || rawMessage.trim().isEmpty()) {
            return ErrorCategory.NONE;
        }
        String lower = rawMessage.toLowerCase(Locale.US);
        if (lower.contains("cannot run program")
                || lower.contains("permission denied")
                || lower.contains("error=13")
                || lower.contains("exec format")
                || lower.contains("failed to make openvpn executable")) {
            return ErrorCategory.EXEC_FALLBACK_REQUIRED;
        }
        if (lower.contains("auth_failed")
                || lower.contains("auth-failure")
                || lower.contains("authentication failed")
                || lower.contains("private key password")) {
            return ErrorCategory.AUTH_FAILED;
        }
        if (lower.contains("tls handshake failed")
                || lower.contains("tls error")
                || lower.contains("verify error")
                || lower.contains("certificate verify failed")
                || lower.contains("x509")
                || lower.contains("ssl_ctx")) {
            return ErrorCategory.TLS_HANDSHAKE_FAILED;
        }
        if (lower.contains("network is unreachable")
                || lower.contains("no network")
                || lower.contains("enetunreach")) {
            return ErrorCategory.NO_INTERNET;
        }
        if (lower.contains("timeout")
                || lower.contains("timed out")
                || lower.contains("inactivity")) {
            return ErrorCategory.SERVER_TIMEOUT;
        }
        if (lower.contains("no ca")
                || lower.contains("missing certificate")
                || lower.contains("cannot load certificate")
                || lower.contains("cannot load private key")) {
            return ErrorCategory.MISSING_CERTIFICATES;
        }
        if (lower.contains("options error")
                || lower.contains("configparseerror")
                || lower.contains("cannot load")
                || lower.contains("missing")
                || lower.contains("certificate")) {
            return ErrorCategory.INVALID_CONFIG;
        }
        if (lower.contains("cannot open tun")
                || (lower.contains("tun") && lower.contains("failed"))
                || lower.contains("protect socket")) {
            return ErrorCategory.SERVICE_INIT_FAILED;
        }
        if (lower.contains("connection refused")
                || lower.contains("resolve host")
                || lower.contains("server poll")
                || lower.contains("unreachable")) {
            return ErrorCategory.NO_AVAILABLE_SERVER;
        }
        return ErrorCategory.NONE;
    }

    private void updateInternalState(VpnState newState, String detail) {
        this.currentState = newState;
        this.currentDetail = detail != null ? detail : "";
        try {
            NotificationManager.getInstance(appContext).showStateNotification(newState, this.currentDetail);
        } catch (Exception ignored) {
        }
        mainHandler.post(() -> {
            for (StateObserver observer : observers) {
                observer.onVpnStateChanged(newState, this.currentDetail);
            }
        });
    }

    private void notifyError(String message) {
        mainHandler.post(() -> {
            for (StateObserver observer : observers) {
                observer.onVpnError(message);
            }
        });
    }

    public synchronized void release() {
        cancelConnectTimeout();
        connectionMonitor.removeListener(this);
        VpnStatus.removeStateListener(this);
        VpnStatus.removeByteCountListener(this);
        VpnStatus.removeLogListener(this);
        if (receiverRegistered) {
            try {
                appContext.unregisterReceiver(statusReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
        observers.clear();
    }
}
