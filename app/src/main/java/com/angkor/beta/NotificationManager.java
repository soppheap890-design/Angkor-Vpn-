package com.angkor.beta;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/**
 * Application notification helper handling Android 13–15 runtime POST_NOTIFICATIONS checks,
 * notification channel creation, and live VPN connection/error status notifications.
 * Named NotificationManager to match the ANGKOR VPN architecture specification.
 */
public final class NotificationManager {

    public static final String CHANNEL_VPN_STATUS = "angkor_vpn_status";
    public static final int NOTIFICATION_ID_STATUS = 4101;

    private static NotificationManager instance;

    private final Context appContext;
    private final android.app.NotificationManager systemManager;

    private NotificationManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.systemManager = (android.app.NotificationManager)
                appContext.getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannels();
    }

    public static synchronized NotificationManager getInstance(Context context) {
        if (instance == null) {
            instance = new NotificationManager(context);
        }
        return instance;
    }

    public void ensureChannels() {
        if (systemManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel existing = systemManager.getNotificationChannel(CHANNEL_VPN_STATUS);
        if (existing != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_VPN_STATUS,
                appContext.getString(R.string.notif_channel_vpn_name),
                android.app.NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription(appContext.getString(R.string.notif_channel_vpn_desc));
        channel.setShowBadge(false);
        systemManager.createNotificationChannel(channel);
    }

    public boolean canPostNotifications() {
        if (!PreferencesManager.getInstance(appContext).areNotificationsEnabled()) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled();
    }

    public void showStatusNotification(String title, String message, boolean ongoing) {
        if (!canPostNotifications()) {
            return;
        }
        ensureChannels();
        String safeTitle = !TextUtils.isEmpty(title) ? title : appContext.getString(R.string.app_name);
        String safeMsg = OpenVpnManager.sanitizeDiagnosticLog(message);

        Intent openApp = new Intent(appContext, MainActivity.class);
        openApp.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentIntent = PendingIntent.getActivity(appContext, 0, openApp, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(appContext, CHANNEL_VPN_STATUS)
                .setSmallIcon(R.drawable.ic_shield_check)
                .setContentTitle(safeTitle)
                .setContentText(safeMsg)
                .setContentIntent(contentIntent)
                .setOnlyAlertOnce(true)
                .setOngoing(ongoing)
                .setPriority(NotificationCompat.PRIORITY_LOW);

        if (ongoing) {
            Intent disconnect = new Intent(appContext, VpnConnectionService.class);
            disconnect.setAction(VpnConnectionService.ACTION_DISCONNECT);
            PendingIntent disconnectIntent = PendingIntent.getService(appContext, 1, disconnect, flags);
            builder.addAction(0, appContext.getString(R.string.action_disconnect), disconnectIntent);
        }

        try {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_STATUS, builder.build());
        } catch (SecurityException ignored) {
            // Gracefully respect revoked Android 13–15 notification permission
        }
    }

    public void showStateNotification(OpenVpnManager.VpnState state, String detail) {
        if (state == null || state == OpenVpnManager.VpnState.DISCONNECTED) {
            cancelStatusNotification();
            return;
        }
        if (state == OpenVpnManager.VpnState.CONNECTED) {
            String msg = !TextUtils.isEmpty(detail)
                    ? detail
                    : appContext.getString(R.string.status_desc_connected);
            showStatusNotification(appContext.getString(R.string.status_connected), msg, true);
        } else if (state == OpenVpnManager.VpnState.FAILED) {
            String msg = !TextUtils.isEmpty(detail)
                    ? detail
                    : appContext.getString(R.string.err_no_available_server);
            showStatusNotification(appContext.getString(R.string.status_error), msg, false);
        } else if (state == OpenVpnManager.VpnState.RECONNECTING) {
            showStatusNotification(
                    appContext.getString(R.string.status_reconnecting),
                    !TextUtils.isEmpty(detail) ? detail : appContext.getString(R.string.status_desc_reconnecting),
                    true
            );
        } else {
            showStatusNotification(
                    appContext.getString(R.string.status_connecting),
                    !TextUtils.isEmpty(detail) ? detail : appContext.getString(R.string.status_desc_connecting),
                    true
            );
        }
    }

    public void cancelStatusNotification() {
        try {
            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_STATUS);
        } catch (Exception ignored) {
        }
    }
}
