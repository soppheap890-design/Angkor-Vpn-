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
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArraySet;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;
import de.blinkt.openvpn.core.ConnectionStatus;
import de.blinkt.openvpn.core.LogItem;
import de.blinkt.openvpn.core.OpenVPNService;
import de.blinkt.openvpn.core.ProfileManager;
import de.blinkt.openvpn.core.VpnStatus;

/**
 * Coordinates real OpenVPN tunnel lifecycle through de.blinkt.openvpn (VpnService),
 * enforcing pre-flight checks, handshake timeout protection, OpenVPN3 fallback,
 * granular error reporting, and live byte counters.
 */
public final class OpenVpnManager implements
        VpnStatus.StateListener,
        VpnStatus.ByteCountListener,
        VpnStatus.LogListener {

    private static final String TAG = "OpenVpnManager";
    private static final String ACTION_VPN_STATUS = "de.blinkt.openvpn.VPN_STATUS";
    private static final long CONNECT_TIMEOUT_MS = 20_000L;

    public enum VpnState {
        DISCONNECTED,
        CONNECTING,
        AUTHENTICATING,
        CONNECTED,
        RECONNECTING,
        NO_NETWORK,
        AUTH_FAILED,
        ERROR
    }

    public enum ErrorCategory {
        NONE,
        NO_INTERNET,
        SERVER_UNAVAILABLE,
        INVALID_CONFIG,
        AUTH_FAILED,
        CONNECTION_TIMEOUT,
        SERVICE_INIT_FAILED,
        EXEC_FALLBACK_REQUIRED
    }

    public interface StateObserver {
        void onVpnStateChanged(VpnState state, String detailMessage);
        void onVpnError(String errorMessage);
    }

    private static OpenVpnManager instance;

    private final Context appContext;
    private final ConnectionMonitor connectionMonitor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArraySet<StateObserver> observers = new CopyOnWriteArraySet<>();

    private volatile VpnState currentState = VpnState.DISCONNECTED;
    private volatile String currentDetail = "";
    private volatile boolean manualDisconnectRequested = false;
    private volatile String activeServerId = null;
    private volatile VpnServer activeServer = null;
    private volatile boolean triedOpenVpn3ForAttempt = false;
    private volatile String pendingFailureReason = null;
    private volatile ErrorCategory pendingErrorCategory = ErrorCategory.NONE;

    private final Runnable connectTimeoutRunnable = this::onConnectTimeout;

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION_VPN_STATUS.equals(intent.getAction())) {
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

        VpnStatus.addStateListener(this);
        VpnStatus.addByteCountListener(this);
        VpnStatus.addLogListener(this);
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
        IntentFilter filter = new IntentFilter(ACTION_VPN_STATUS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            appContext.registerReceiver(statusReceiver, filter);
        }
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

    public boolean isConnectedOrConnecting() {
        return currentState == VpnState.CONNECTED
                || currentState == VpnState.CONNECTING
                || currentState == VpnState.AUTHENTICATING
                || currentState == VpnState.RECONNECTING;
    }

    public boolean isManualDisconnectRequested() {
        return manualDisconnectRequested;
    }

    public String getActiveServerId() {
        return activeServerId;
    }

    public Intent prepareVpnIntent(Context activityContext) {
        return VpnService.prepare(activityContext);
    }

    public void markConnecting(String detail) {
        manualDisconnectRequested = false;
        pendingFailureReason = null;
        pendingErrorCategory = ErrorCategory.NONE;
        updateInternalState(VpnState.CONNECTING, detail != null ? detail : "");
    }

    public void markNoInternet() {
        cancelConnectTimeout();
        String msg = appContext.getString(R.string.err_no_internet);
        updateInternalState(VpnState.NO_NETWORK, msg);
        notifyError(msg);
    }

    public void markAuthFailed(String reason) {
        cancelConnectTimeout();
        String msg = !TextUtils.isEmpty(reason) ? reason : appContext.getString(R.string.err_auth_failed);
        updateInternalState(VpnState.AUTH_FAILED, msg);
        notifyError(msg);
    }

    public void markConnectionFailed(String reason) {
        cancelConnectTimeout();
        String msg = !TextUtils.isEmpty(reason) ? reason : appContext.getString(R.string.err_server_unavailable);
        updateInternalState(VpnState.ERROR, msg);
        notifyError(msg);
    }

    public boolean connect(VpnServer server) {
        return connectInternal(server, false);
    }

    private boolean connectInternal(VpnServer server, boolean useOpenVpn3) {
        if (!connectionMonitor.refreshNetworkAvailability()) {
            markNoInternet();
            return false;
        }
        if (server == null || !server.hasConfig()) {
            markConnectionFailed(appContext.getString(R.string.err_server_unavailable));
            return false;
        }
        if (VpnService.prepare(appContext) != null) {
            markConnectionFailed(appContext.getString(R.string.err_vpn_permission_denied));
            return false;
        }

        VpnProfile profile;
        try {
            ConfigParser parser = new ConfigParser();
            parser.parseConfig(new StringReader(server.getOvpnConfig()));
            profile = parser.convertProfile();
            if (profile == null) {
                markConnectionFailed(appContext.getString(R.string.err_invalid_config));
                return false;
            }
            VpnProfile.mDoUseOpenVPN3 = useOpenVpn3;
            int checkError = profile.checkProfile(appContext, useOpenVpn3);
            if (checkError != de.blinkt.openvpn.R.string.no_error_found) {
                String libraryReason = appContext.getString(checkError);
                Log.e(TAG, "Profile validation error: " + libraryReason);
                markConnectionFailed(appContext.getString(R.string.err_invalid_config));
                return false;
            }
        } catch (Exception e) {
            Log.e(TAG, "Invalid OpenVPN configuration", e);
            markConnectionFailed(appContext.getString(R.string.err_invalid_config));
            return false;
        }

        profile.mName = server.getName();
        profile.mProfileCreator = appContext.getPackageName();
        profile.mUsername = server.getUsername() != null ? server.getUsername() : "";
        profile.mPassword = server.getPassword() != null ? server.getPassword() : "";

        if (profile.isUserPWAuth() && profile.needUserPWInput(null, null) != 0) {
            markAuthFailed(appContext.getString(R.string.err_auth_failed));
            return false;
        }

        manualDisconnectRequested = false;
        activeServer = server;
        activeServerId = server.getId();
        triedOpenVpn3ForAttempt = useOpenVpn3;
        pendingFailureReason = null;
        pendingErrorCategory = ErrorCategory.NONE;

        AutoConnectManager.getInstance(appContext).recordServerAttempt(server.getId());
        updateInternalState(VpnState.CONNECTING, server.getName());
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

    /**
     * Starts OpenVPNService via startService() while in foreground to avoid Android 8+
     * ForegroundServiceDidNotStartInTimeException caused by OpenVPNService delaying startForeground()
     * until LEVEL_CONNECTED. Falls back to startForegroundService() only if called in background.
     */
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
            markConnectionFailed(errorMsg);
        }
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
        Log.w(TAG, "OpenVPN connection attempt timed out after " + CONNECT_TIMEOUT_MS + " ms");
        stopOpenVpnServiceOnly();
        String timedOutServerId = activeServerId;
        if (timedOutServerId != null
                && AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(timedOutServerId)) {
            return;
        }
        markConnectionFailed(appContext.getString(R.string.err_connection_timeout));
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
        cancelConnectTimeout();
        if (userInitiated) {
            manualDisconnectRequested = true;
            pendingFailureReason = null;
            pendingErrorCategory = ErrorCategory.NONE;
            AutoConnectManager.getInstance(appContext).onManualDisconnect();
        }
        if (isConnectedOrConnecting() || VpnStatus.isVPNActive()) {
            stopOpenVpnServiceOnly();
        } else {
            connectionMonitor.onSessionEnded();
        }
        updateInternalState(VpnState.DISCONNECTED, "");
    }

    public void markReconnecting(String detail) {
        scheduleConnectTimeout();
        updateInternalState(VpnState.RECONNECTING, detail);
    }

    @Override
    public void updateState(
            String state,
            String logmessage,
            int localizedResId,
            ConnectionStatus level,
            Intent intent) {
        String detail = !TextUtils.isEmpty(logmessage) ? logmessage : state;
        handleConnectionStatus(level, detail);
    }

    @Override
    public void setConnectedVPN(String uuid) {
        // Tracked via activeServerId and VpnState.CONNECTED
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
            Log.e(TAG, "OpenVPN Log Error: " + msg);
            ErrorCategory category = classifyEngineError(msg);
            if (category == ErrorCategory.EXEC_FALLBACK_REQUIRED
                    && !triedOpenVpn3ForAttempt
                    && activeServer != null
                    && !manualDisconnectRequested
                    && currentState != VpnState.CONNECTED) {
                triedOpenVpn3ForAttempt = true;
                Log.i(TAG, "Retrying OpenVPN connection using in-process OpenVPN3 engine");
                final VpnServer retryTarget = activeServer;
                mainHandler.post(() -> {
                    if (!manualDisconnectRequested && currentState != VpnState.CONNECTED) {
                        stopOpenVpnServiceOnly();
                        connectInternal(retryTarget, true);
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
                cancelConnectTimeout();
                pendingFailureReason = null;
                pendingErrorCategory = ErrorCategory.NONE;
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
                cancelConnectTimeout();
                connectionMonitor.onSessionEnded();
                markNoInternet();
                break;

            case LEVEL_WAITING_FOR_USER_INPUT:
            case LEVEL_AUTH_FAILED:
                cancelConnectTimeout();
                stopOpenVpnServiceOnly();
                if (!manualDisconnectRequested
                        && AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(activeServerId)) {
                    return;
                }
                markAuthFailed(appContext.getString(R.string.err_auth_failed));
                break;

            case LEVEL_VPNPAUSED:
                scheduleConnectTimeout();
                updateInternalState(VpnState.RECONNECTING, detail != null ? detail : "");
                break;

            case LEVEL_NOTCONNECTED:
            case UNKNOWN_LEVEL:
            default:
                cancelConnectTimeout();
                boolean wasConnecting = (currentState == VpnState.CONNECTING
                        || currentState == VpnState.AUTHENTICATING
                        || currentState == VpnState.RECONNECTING);
                boolean wasConnected = (currentState == VpnState.CONNECTED);
                boolean alreadyInFailure = (currentState == VpnState.ERROR
                        || currentState == VpnState.AUTH_FAILED
                        || currentState == VpnState.NO_NETWORK);
                connectionMonitor.onSessionEnded();

                if (!manualDisconnectRequested && alreadyInFailure) {
                    return;
                }

                if (!manualDisconnectRequested && (wasConnecting || wasConnected)) {
                    if (AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(activeServerId)) {
                        return;
                    }
                    if (pendingErrorCategory == ErrorCategory.AUTH_FAILED) {
                        markAuthFailed(pendingFailureReason);
                        return;
                    }
                    if (!TextUtils.isEmpty(pendingFailureReason)) {
                        markConnectionFailed(pendingFailureReason);
                        return;
                    }
                    if (wasConnecting) {
                        markConnectionFailed(appContext.getString(R.string.err_server_unavailable));
                        return;
                    }
                    AutoConnectManager.getInstance(appContext).onUnexpectedDisconnect(activeServerId);
                }
                updateInternalState(VpnState.DISCONNECTED, "");
                break;
        }
    }

    private String messageForCategory(ErrorCategory category) {
        switch (category) {
            case NO_INTERNET:
                return appContext.getString(R.string.err_no_internet);
            case INVALID_CONFIG:
                return appContext.getString(R.string.err_invalid_config);
            case AUTH_FAILED:
                return appContext.getString(R.string.err_auth_failed);
            case CONNECTION_TIMEOUT:
                return appContext.getString(R.string.err_connection_timeout);
            case SERVICE_INIT_FAILED:
                return appContext.getString(R.string.err_service_init_failed);
            case SERVER_UNAVAILABLE:
            default:
                return appContext.getString(R.string.err_server_unavailable);
        }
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
        if (lower.contains("network is unreachable")
                || lower.contains("no network")
                || lower.contains("enetunreach")) {
            return ErrorCategory.NO_INTERNET;
        }
        if (lower.contains("timeout")
                || lower.contains("timed out")
                || lower.contains("inactivity")
                || lower.contains("tls handshake failed")) {
            return ErrorCategory.CONNECTION_TIMEOUT;
        }
        if (lower.contains("options error")
                || lower.contains("configparseerror")
                || lower.contains("cannot load")
                || lower.contains("missing")
                || lower.contains("certificate")) {
            return ErrorCategory.INVALID_CONFIG;
        }
        if (lower.contains("cannot open tun")
                || lower.contains("tun") && lower.contains("failed")
                || lower.contains("protect socket")) {
            return ErrorCategory.SERVICE_INIT_FAILED;
        }
        if (lower.contains("connection refused")
                || lower.contains("resolve host")
                || lower.contains("server poll")
                || lower.contains("unreachable")) {
            return ErrorCategory.SERVER_UNAVAILABLE;
        }
        return ErrorCategory.NONE;
    }

    private void updateInternalState(VpnState newState, String detail) {
        this.currentState = newState;
        this.currentDetail = detail != null ? detail : "";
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
}
