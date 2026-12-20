package com.angkor.beta;

import android.content.Context;

import java.util.Locale;

/**
 * Unified settings & preferences facade aggregating theme, UI style, language, automation flags,
 * last selected server, and notification settings. Strictly prohibits storing VPN passwords or
 * private keys inside plain-text SharedPreferences.
 */
public final class SettingsManager {

    private static SettingsManager instance;

    private final Context appContext;
    private final PreferencesManager prefs;

    private SettingsManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = PreferencesManager.getInstance(appContext);
    }

    public static synchronized SettingsManager getInstance(Context context) {
        if (instance == null) {
            instance = new SettingsManager(context);
        }
        return instance;
    }

    /**
     * Guards against accidentally persisting sensitive VPN credentials or private key material
     * in plain-text SharedPreferences.
     */
    public static boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase(Locale.US);
        return lower.contains("password")
                || lower.contains("passwd")
                || lower.contains("private_key")
                || lower.contains("privatekey")
                || lower.contains("secret")
                || lower.contains("token")
                || lower.contains("cert_pem");
    }

    public ThemeManager.AppTheme getTheme() {
        return ThemeManager.getCurrentTheme(appContext);
    }

    public void setTheme(ThemeManager.AppTheme theme) {
        ThemeManager.saveTheme(appContext, theme);
    }

    public StyleManager.UiStyle getUiStyle() {
        return StyleManager.getCurrentStyle(appContext);
    }

    public void setUiStyle(StyleManager.UiStyle style) {
        StyleManager.saveStyle(appContext, style);
    }

    public String getLanguageCode() {
        return LanguageManager.getSelectedLanguage(appContext);
    }

    public void setLanguageCode(String code) {
        LanguageManager.setLanguage(appContext, code);
    }

    public boolean isAutoConnectEnabled() {
        return prefs.isAutoConnectEnabled();
    }

    public void setAutoConnectEnabled(boolean enabled) {
        prefs.setAutoConnectEnabled(enabled);
    }

    public boolean isAutoReconnectEnabled() {
        return prefs.isAutoReconnectEnabled();
    }

    public void setAutoReconnectEnabled(boolean enabled) {
        prefs.setAutoReconnectEnabled(enabled);
    }

    public boolean isConnectOnLaunchEnabled() {
        return prefs.isConnectOnLaunchEnabled();
    }

    public void setConnectOnLaunchEnabled(boolean enabled) {
        prefs.setConnectOnLaunchEnabled(enabled);
    }

    public boolean areNotificationsEnabled() {
        return prefs.areNotificationsEnabled();
    }

    public void setNotificationsEnabled(boolean enabled) {
        prefs.setNotificationsEnabled(enabled);
    }

    public String getLastSelectedServerId() {
        return prefs.getSelectedServerId();
    }

    public void setLastSelectedServerId(String serverId) {
        prefs.setSelectedServerId(serverId);
    }

    public String getConnectionMode() {
        return prefs.getConnectionMode();
    }

    public void setConnectionMode(String mode) {
        prefs.setConnectionMode(mode);
    }

    public long getTotalConnectedSeconds() {
        return prefs.getTotalConnectedSeconds();
    }

    public int getTotalSessions() {
        return prefs.getTotalSessions();
    }

    public long getTotalDownloadBytes() {
        return prefs.getTotalDownloadBytes();
    }

    public long getTotalUploadBytes() {
        return prefs.getTotalUploadBytes();
    }
}
