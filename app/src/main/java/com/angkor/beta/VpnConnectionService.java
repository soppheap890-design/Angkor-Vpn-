package com.angkor.beta;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import androidx.annotation.Nullable;

/**
 * Lightweight coordination Service exposing explicit VPN control actions (connect, disconnect,
 * status refresh) and forwarding real tunnel execution to OpenVpnManager + OpenVPNService.
 * Runs non-exported for internal app and notification action intents.
 */
public class VpnConnectionService extends Service {

    public static final String ACTION_CONNECT = "com.angkor.beta.action.VPN_CONNECT";
    public static final String ACTION_DISCONNECT = "com.angkor.beta.action.VPN_DISCONNECT";
    public static final String ACTION_STATUS = "com.angkor.beta.action.VPN_STATUS";
    public static final String EXTRA_FORCE_REFRESH = "extra_force_refresh";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(getApplicationContext());
        NotificationManager notificationManager = NotificationManager.getInstance(getApplicationContext());

        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if (ACTION_DISCONNECT.equals(action)) {
                vpnManager.disconnect(true);
                notificationManager.cancelStatusNotification();
                stopSelf(startId);
                return START_NOT_STICKY;
            } else if (ACTION_CONNECT.equals(action)) {
                boolean forceRefresh = intent.getBooleanExtra(EXTRA_FORCE_REFRESH, false);
                vpnManager.startOneTapConnection(forceRefresh, null);
                notificationManager.showStateNotification(vpnManager.getCurrentState(), "");
                stopSelf(startId);
                return START_NOT_STICKY;
            } else if (ACTION_STATUS.equals(action)) {
                notificationManager.showStateNotification(
                        vpnManager.getCurrentState(),
                        vpnManager.getEngineStatusLabel()
                );
                stopSelf(startId);
                return START_NOT_STICKY;
            }
        }
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
