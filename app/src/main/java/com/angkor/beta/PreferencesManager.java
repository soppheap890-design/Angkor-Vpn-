package com.angkor.beta;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Manages application settings, server selection, and persisted connection telemetry.
 */
public final class PreferencesManager {

    private static final String PREFS_NAME = "angkor_vpn_prefs";

    public static final String MODE_FREE = "free";
    public static final String MODE_IMPORTED = "imported";

    private static final String KEY_AUTO_CONNECT = "auto_connect";
    private static final String KEY_AUTO_RECONNECT = "auto_reconnect";
    private static final String KEY_CONNECT_ON_LAUNCH = "connect_on_launch";
    private static final String KEY_NOTIFICATIONS_ENABLED = "notifications_enabled";
    private static final String KEY_DARK_THEME = "dark_theme";
    private static final String KEY_ANGKOR_3D_ANIMATION = "angkor_3d_animation_enabled";
    private static final String KEY_LANGUAGE = "language_code";
    private static final String KEY_SELECTED_SERVER_ID = "selected_server_id";
    private static final String KEY_CONNECTION_MODE = "connection_mode";
    private static final String KEY_SELECTED_IMPORTED_ID = "selected_imported_id";
    private static final String KEY_IMPORT_FOLDER_INITIALIZED = "import_folder_initialized";
    private static final String KEY_IMPORT_TREE_URI = "import_tree_uri";
    private static final String KEY_SERVER_API_URL = "server_api_url";

    private static final String KEY_TOTAL_SECONDS = "total_connected_seconds";
    private static final String KEY_TOTAL_SESSIONS = "total_sessions";
    private static final String KEY_TOTAL_RX_BYTES = "total_rx_bytes";
    private static final String KEY_TOTAL_TX_BYTES = "total_tx_bytes";
    private static final String KEY_LAST_SUCCESS_SERVER_ID = "last_success_server_id";
    private static final String KEY_LAST_SUCCESS_TIME_MS = "last_success_time_ms";

    private static PreferencesManager instance;
    private final SharedPreferences prefs;

    private PreferencesManager(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static synchronized PreferencesManager getInstance(Context context) {
        if (instance == null) {
            instance = new PreferencesManager(context);
        }
        return instance;
    }

    public boolean isAutoConnectEnabled() {
        return prefs.getBoolean(KEY_AUTO_CONNECT, false);
    }

    public void setAutoConnectEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_CONNECT, enabled).apply();
    }

    public boolean isAutoReconnectEnabled() {
        return prefs.getBoolean(KEY_AUTO_RECONNECT, true);
    }

    public void setAutoReconnectEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_RECONNECT, enabled).apply();
    }

    public boolean isConnectOnLaunchEnabled() {
        return prefs.getBoolean(KEY_CONNECT_ON_LAUNCH, false);
    }

    public void setConnectOnLaunchEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_CONNECT_ON_LAUNCH, enabled).apply();
    }

    public boolean areNotificationsEnabled() {
        return prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true);
    }

    public void setNotificationsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply();
    }

    public boolean isDarkThemeEnabled() {
        return prefs.getBoolean(KEY_DARK_THEME, true);
    }

    public void setDarkThemeEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply();
    }

    public boolean isAngkor3DAnimationEnabled() {
        return prefs.getBoolean(KEY_ANGKOR_3D_ANIMATION, true);
    }

    public void setAngkor3DAnimationEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ANGKOR_3D_ANIMATION, enabled).apply();
    }

    public boolean hasSavedLanguage() {
        return prefs.contains(KEY_LANGUAGE);
    }

    public String getLanguageCode() {
        return prefs.getString(KEY_LANGUAGE, LanguageManager.LANG_EN);
    }

    public void setLanguageCode(String code) {
        prefs.edit().putString(KEY_LANGUAGE, code).apply();
    }

    public String getSelectedServerId() {
        return prefs.getString(KEY_SELECTED_SERVER_ID, "");
    }

    public void setSelectedServerId(String serverId) {
        prefs.edit().putString(KEY_SELECTED_SERVER_ID, serverId == null ? "" : serverId).apply();
    }

    public String getConnectionMode() {
        return prefs.getString(KEY_CONNECTION_MODE, MODE_FREE);
    }

    public void setConnectionMode(String mode) {
        String safe = MODE_IMPORTED.equals(mode) ? MODE_IMPORTED : MODE_FREE;
        prefs.edit().putString(KEY_CONNECTION_MODE, safe).apply();
    }

    public String getSelectedImportedId() {
        return prefs.getString(KEY_SELECTED_IMPORTED_ID, "");
    }

    public void setSelectedImportedId(String importedId) {
        prefs.edit().putString(KEY_SELECTED_IMPORTED_ID, importedId == null ? "" : importedId).apply();
    }

    public boolean isImportFolderInitialized() {
        return prefs.getBoolean(KEY_IMPORT_FOLDER_INITIALIZED, false);
    }

    public void setImportFolderInitialized(boolean initialized) {
        prefs.edit().putBoolean(KEY_IMPORT_FOLDER_INITIALIZED, initialized).apply();
    }

    public String getImportTreeUri() {
        return prefs.getString(KEY_IMPORT_TREE_URI, "");
    }

    public void setImportTreeUri(String uri) {
        prefs.edit().putString(KEY_IMPORT_TREE_URI, uri == null ? "" : uri).apply();
    }

    public void setLastSuccessfulServer(String serverId) {
        if (serverId == null || serverId.isEmpty()) {
            return;
        }
        prefs.edit()
                .putString(KEY_LAST_SUCCESS_SERVER_ID, serverId)
                .putLong(KEY_LAST_SUCCESS_TIME_MS, System.currentTimeMillis())
                .apply();
    }

    public String getLastSuccessfulServerId(long maxAgeMs) {
        String id = prefs.getString(KEY_LAST_SUCCESS_SERVER_ID, "");
        long ts = prefs.getLong(KEY_LAST_SUCCESS_TIME_MS, 0L);
        if (id == null || id.isEmpty() || ts <= 0L) {
            return "";
        }
        if (maxAgeMs > 0L && (System.currentTimeMillis() - ts) > maxAgeMs) {
            return "";
        }
        return id;
    }

    public String getServerApiUrl() {
        return prefs.getString(KEY_SERVER_API_URL, "");
    }

    public void setServerApiUrl(String url) {
        prefs.edit().putString(KEY_SERVER_API_URL, url == null ? "" : url.trim()).apply();
    }

    public long getTotalConnectedSeconds() {
        return prefs.getLong(KEY_TOTAL_SECONDS, 0L);
    }

    public int getTotalSessions() {
        return prefs.getInt(KEY_TOTAL_SESSIONS, 0);
    }

    public long getTotalDownloadBytes() {
        return prefs.getLong(KEY_TOTAL_RX_BYTES, 0L);
    }

    public long getTotalUploadBytes() {
        return prefs.getLong(KEY_TOTAL_TX_BYTES, 0L);
    }

    public void recordSessionStats(long sessionSeconds, long rxBytes, long txBytes) {
        if (sessionSeconds <= 0 && rxBytes <= 0 && txBytes <= 0) {
            return;
        }
        prefs.edit()
                .putLong(KEY_TOTAL_SECONDS, getTotalConnectedSeconds() + Math.max(0L, sessionSeconds))
                .putInt(KEY_TOTAL_SESSIONS, getTotalSessions() + 1)
                .putLong(KEY_TOTAL_RX_BYTES, getTotalDownloadBytes() + Math.max(0L, rxBytes))
                .putLong(KEY_TOTAL_TX_BYTES, getTotalUploadBytes() + Math.max(0L, txBytes))
                .apply();
    }
}
