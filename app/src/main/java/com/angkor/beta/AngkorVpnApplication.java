package com.angkor.beta;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Process;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import java.util.List;

import de.blinkt.openvpn.ICSOpenVPNApplication;

/**
 * Application entry point initializing OpenVPN notification channels, status listeners,
 * saved theme mode, and app language locale (guarded to the main UI process).
 */
public class AngkorVpnApplication extends ICSOpenVPNApplication {

    @Override
    public void onCreate() {
        super.onCreate();
        if (isMainProcess()) {
            PreferencesManager prefs = PreferencesManager.getInstance(this);
            applyTheme(prefs.isDarkThemeEnabled());
            applyLanguage(prefs.getLanguageCode());
            OpenVpnManager.getInstance(this);
            AutoConnectManager.getInstance(this);
        }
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
