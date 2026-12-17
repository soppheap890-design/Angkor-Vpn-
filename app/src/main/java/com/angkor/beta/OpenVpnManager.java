package com.angkor.beta;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.text.TextUtils;
import android.util.Log;

import java.util.Collections;
import java.util.concurrent.CopyOnWriteArraySet;

import de.blinkt.openvpn.OpenVpnApi;
import de.blinkt.openvpn.core.ConnectionStatus;
import de.blinkt.openvpn.core.LogItem;
import de.blinkt.openvpn.core.OpenVPNService;
import de.blinkt.openvpn.core.VpnStatus;

/**
 * Coordinates real OpenVPN tunnel lifecycle through de.blinkt.openvpn (VpnService),
 * listening to connection states, errors, and live byte counters.
 */
public final class OpenVpnManager implements
        VpnStatus.StateListener,
        VpnStatus.ByteCountListener,
        VpnStatus.LogListener {

    private static final String TAG = "OpenVpnManager";
    private static final String ACTION_VPN_STATUS = "de.blinkt.openvpn.VPN_STATUS";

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
        updateInternalState(VpnState.CONNECTING, detail != null ? detail : "");
    }

    public void markConnectionFailed(String reason) {
        String msg = !TextUtils.isEmpty(reason) ? reason : appContext.getString(R.string.msg_no_available_server);
        updateInternalState(VpnState.ERROR, msg);
        notifyError(msg);
    }

    public boolean connect(VpnServer server) {
        if (server == null || !server.hasConfig()) {
            markConnectionFailed(appContext.getString(R.string.msg_no_available_server));
            return false;
        }
        if (VpnService.prepare(appContext) != null) {
            Log.w(TAG, "VPN permission not granted yet");
            return false;
        }

        manualDisconnectRequested = false;
        activeServerId = server.getId();
        AutoConnectManager.getInstance(appContext).recordServerAttempt(server.getId());
        updateInternalState(VpnState.CONNECTING, server.getName());

        try {
            String username = server.getUsername() != null ? server.getUsername() : "";
            String password = server.getPassword() != null ? server.getPassword() : "";
            OpenVpnApi.startVpn(
                    appContext,
                    server.getOvpnConfig(),
                    server.getName(),
                    username,
                    password,
                    Collections.emptyList(),
                    false
            );
            return true;
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to start OpenVPN", e);
            String msg = e.getMessage() != null ? e.getMessage() : appContext.getString(R.string.status_error);
            handleLaunchFailure(server.getId(), msg);
            return false;
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error starting OpenVPN", e);
            String msg = e.getMessage() != null ? e.getMessage() : appContext.getString(R.string.status_error);
            handleLaunchFailure(server.getId(), msg);
            return false;
        }
    }

    private void handleLaunchFailure(String failedServerId, String errorMsg) {
        boolean switched = AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(failedServerId);
        if (!switched) {
            updateInternalState(VpnState.ERROR, errorMsg);
            notifyError(errorMsg);
        }
    }

    public void disconnect(boolean userInitiated) {
        if (userInitiated) {
            manualDisconnectRequested = true;
            AutoConnectManager.getInstance(appContext).onManualDisconnect();
        }
        if (isConnectedOrConnecting() || VpnStatus.isVPNActive()) {
            try {
                Intent disconnectIntent = new Intent(appContext, OpenVPNService.class);
                disconnectIntent.setAction(OpenVPNService.DISCONNECT_VPN);
                appContext.startService(disconnectIntent);
            } catch (Exception e) {
                Log.e(TAG, "Error stopping OpenVPNService", e);
            }
        }
        connectionMonitor.onSessionEnded();
        updateInternalState(VpnState.DISCONNECTED, "");
    }

    public void markReconnecting(String detail) {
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
        if (level == VpnStatus.LogLevel.ERROR) {
            String msg = logItem.getString(appContext);
            if (!TextUtils.isEmpty(msg)) {
                Log.e(TAG, "OpenVPN Log Error: " + msg);
                if (currentState != VpnState.CONNECTED && !manualDisconnectRequested) {
                    notifyError(msg);
                }
            }
        }
    }

    private void handleConnectionStatus(ConnectionStatus level, String detail) {
        if (level == null) {
            return;
        }
        VpnState mapped;
        switch (level) {
            case LEVEL_CONNECTED:
                mapped = VpnState.CONNECTED;
                connectionMonitor.onSessionConnected();
                AutoConnectManager.getInstance(appContext).onConnected();
                break;
            case LEVEL_START:
            case LEVEL_CONNECTING_NO_SERVER_REPLY_YET:
                mapped = VpnState.CONNECTING;
                break;
            case LEVEL_CONNECTING_SERVER_REPLIED:
                mapped = VpnState.AUTHENTICATING;
                break;
            case LEVEL_NONETWORK:
                mapped = VpnState.NO_NETWORK;
                connectionMonitor.onSessionEnded();
                break;
            case LEVEL_AUTH_FAILED:
                mapped = VpnState.AUTH_FAILED;
                connectionMonitor.onSessionEnded();
                if (!manualDisconnectRequested
                        && AutoConnectManager.getInstance(appContext).trySwitchToFailoverServer(activeServerId)) {
                    return;
                }
                notifyError(appContext.getString(R.string.status_auth_failed));
                break;
            case LEVEL_VPNPAUSED:
                mapped = VpnState.RECONNECTING;
                break;
            case LEVEL_NOTCONNECTED:
            case LEVEL_WAITING_FOR_USER_INPUT:
            case UNKNOWN_LEVEL:
            default:
                boolean wasActive = (currentState == VpnState.CONNECTED
                        || currentState == VpnState.CONNECTING
                        || currentState == VpnState.AUTHENTICATING);
                mapped = VpnState.DISCONNECTED;
                connectionMonitor.onSessionEnded();
                if (wasActive && !manualDisconnectRequested) {
                    AutoConnectManager.getInstance(appContext).onUnexpectedDisconnect(activeServerId);
                }
                break;
        }
        updateInternalState(mapped, detail != null ? detail : "");
    }

    private void updateInternalState(VpnState newState, String detail) {
        this.currentState = newState;
        this.currentDetail = detail;
        mainHandler.post(() -> {
            for (StateObserver observer : observers) {
                observer.onVpnStateChanged(newState, detail);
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
