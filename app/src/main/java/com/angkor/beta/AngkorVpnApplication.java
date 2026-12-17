package com.angkor.beta;

import android.app.ActivityManager;
import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Process;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import java.util.List;

import de.blinkt.openvpn.core.OpenVPNService;
import de.blinkt.openvpn.core.VpnStatus;

/**
 * Application entry point initializing OpenVPN notification channels, log cache,
 * saved theme mode, and app language locale.
 */
public class AngkorVpnApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        createOpenVpnNotificationChannels();
        VpnStatus.initLogCache(getCacheDir());

        if (isMainProcess()) {
            PreferencesManager prefs = PreferencesManager.getInstance(this);
            applyTheme(prefs.isDarkThemeEnabled());
            applyLanguage(prefs.getLanguageCode());
            OpenVpnManager.getInstance(this);
            AutoConnectManager.getInstance(this);
        }
    }

    private void createOpenVpnNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }

        NotificationChannel bgChannel = new NotificationChannel(
                OpenVPNService.NOTIFICATION_CHANNEL_BG_ID,
                getString(de.blinkt.openvpn.R.string.channel_name_background),
                NotificationManager.IMPORTANCE_MIN
        );
        bgChannel.setDescription(getString(de.blinkt.openvpn.R.string.channel_description_background));
        bgChannel.enableLights(false);
        bgChannel.setLightColor(Color.DKGRAY);
        manager.createNotificationChannel(bgChannel);

        NotificationChannel statusChannel = new NotificationChannel(
                OpenVPNService.NOTIFICATION_CHANNEL_NEWSTATUS_ID,
                getString(de.blinkt.openvpn.R.string.channel_name_status),
                NotificationManager.IMPORTANCE_LOW
        );
        statusChannel.setDescription(getString(de.blinkt.openvpn.R.string.channel_description_status));
        statusChannel.enableLights(true);
        statusChannel.setLightColor(Color.BLUE);
        manager.createNotificationChannel(statusChannel);
    }

    private boolean isMainProcess() {
        String processName = resolveProcessName();
        return processName == null || !processName.endsWith(":openvpn");
    }

    private String resolveProcessName() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName();
        }
        int pid = Process.myPid();
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
            if (processes != null) {
                for (ActivityManager.RunningAppProcessInfo info : processes) {
                    if (info.pid == pid) {
                        return info.processName;
                    }
                }
            }
        }
        return getPackageName();
    }

    public static void applyTheme(boolean darkEnabled) {
        AppCompatDelegate.setDefaultNightMode(
                darkEnabled
                        ? AppCompatDelegate.MODE_NIGHT_YES
                        : AppCompatDelegate.MODE_NIGHT_NO
        );
    }

    public static void applyLanguage(String languageCode) {
        String tag = "km".equalsIgnoreCase(languageCode) ? "km" : "en";
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
    }
}
