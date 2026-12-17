package com.angkor.beta;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;

/**
 * Manages built-in Angkor VPN server profiles, bundled/API/imported .ovpn configs,
 * real TCP reachability latency checks, and automatic best-server selection.
 */
public final class ServerManager {

    private static final String TAG = "ServerManager";

    public static final String SERVER_KH_01 = "angkor_kh_01";
    public static final String SERVER_KH_02 = "angkor_kh_02";
    public static final String SERVER_SG_01 = "angkor_sg_01";
    public static final String SERVER_JP_01 = "angkor_jp_01";

    private static final String STORE_KEY_CONFIG_PREFIX = "ovpn_cfg_";
    private static final String STORE_KEY_USER_PREFIX = "ovpn_user_";
    private static final String STORE_KEY_PASS_PREFIX = "ovpn_pass_";
    private static final String STORE_KEY_CUSTOM_INDEX = "custom_server_index";

    public interface PingCallback {
        void onPingUpdated(List<VpnServer> servers);
    }

    public interface SyncCallback {
        void onSuccess(int importedCount);
        void onError(String message);
    }

    private static ServerManager instance;

    private final Context appContext;
    private final PreferencesManager prefsManager;
    private final SecureConfigStore secureStore;
    private final ServerConfigApiClient apiClient;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<VpnServer> servers = new ArrayList<>();

    private ServerManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
        this.secureStore = new SecureConfigStore(appContext);
        this.apiClient = new ServerConfigApiClient();
        loadServers();
    }

    public static synchronized ServerManager getInstance(Context context) {
        if (instance == null) {
            instance = new ServerManager(context);
        }
        return instance;
    }

    public synchronized void loadServers() {
        servers.clear();

        servers.add(createBuiltInServer(SERVER_KH_01, "ANGKOR KHMER 01", "KH", "Phnom Penh • Cambodia"));
        servers.add(createBuiltInServer(SERVER_KH_02, "ANGKOR KHMER 02", "KH", "Siem Reap • Cambodia"));
        servers.add(createBuiltInServer(SERVER_SG_01, "ANGKOR SINGAPORE 01", "SG", "Singapore • Low Ping"));
        servers.add(createBuiltInServer(SERVER_JP_01, "ANGKOR JAPAN 01", "JP", "Tokyo • Gaming Route"));

        loadCustomImportedServers();
    }

    private VpnServer createBuiltInServer(String id, String name, String countryCode, String region) {
        VpnServer server = new VpnServer(id, name, countryCode, region);
        String savedConfig = secureStore.getDecrypted(STORE_KEY_CONFIG_PREFIX + id);
        if (TextUtils.isEmpty(savedConfig)) {
            savedConfig = readBundledOvpnAsset(id + ".ovpn");
        }
        if (!TextUtils.isEmpty(savedConfig)) {
            server.setOvpnConfig(savedConfig);
            server.setAvailable(true);
        }
        server.setUsername(secureStore.getDecrypted(STORE_KEY_USER_PREFIX + id));
        server.setPassword(secureStore.getDecrypted(STORE_KEY_PASS_PREFIX + id));
        return server;
    }

    private String readBundledOvpnAsset(String fileName) {
        try (InputStream is = appContext.getAssets().open("ovpn/" + fileName);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            String content = sb.toString().trim();
            return isValidOvpnConfig(content) ? content : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void loadCustomImportedServers() {
        String indexJson = secureStore.getDecrypted(STORE_KEY_CUSTOM_INDEX);
        if (TextUtils.isEmpty(indexJson)) {
            return;
        }
        try {
            JSONArray array = new JSONArray(indexJson);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                String id = obj.getString("id");
                String name = obj.getString("name");
                String countryCode = obj.optString("countryCode", "CUSTOM");
                String region = obj.optString("region", "Imported .ovpn");
                VpnServer custom = new VpnServer(id, name, countryCode, region);
                custom.setCustomImported(true);
                String cfg = secureStore.getDecrypted(STORE_KEY_CONFIG_PREFIX + id);
                if (!TextUtils.isEmpty(cfg)) {
                    custom.setOvpnConfig(cfg);
                    custom.setAvailable(true);
                }
                custom.setUsername(secureStore.getDecrypted(STORE_KEY_USER_PREFIX + id));
                custom.setPassword(secureStore.getDecrypted(STORE_KEY_PASS_PREFIX + id));
                servers.add(custom);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse custom servers index", e);
        }
    }

    private void saveCustomImportedIndex() {
        JSONArray array = new JSONArray();
        for (VpnServer server : servers) {
            if (server.isCustomImported()) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("id", server.getId());
                    obj.put("name", server.getName());
                    obj.put("countryCode", server.getCountryCode());
                    obj.put("region", server.getRegion());
                    array.put(obj);
                } catch (Exception ignored) {
                }
            }
        }
        secureStore.putEncrypted(STORE_KEY_CUSTOM_INDEX, array.toString());
    }

    public synchronized List<VpnServer> getAllServers() {
        return Collections.unmodifiableList(new ArrayList<>(servers));
    }

    public synchronized VpnServer getServerById(String id) {
        for (VpnServer server : servers) {
            if (server.getId().equals(id)) {
                return server;
            }
        }
        return servers.isEmpty() ? null : servers.get(0);
    }

    public synchronized VpnServer getSelectedServer() {
        String selectedId = prefsManager.getSelectedServerId();
        VpnServer server = getServerById(selectedId);
        if (server == null && !servers.isEmpty()) {
            server = servers.get(0);
            prefsManager.setSelectedServerId(server.getId());
        }
        return server;
    }

    public synchronized void selectServer(String serverId) {
        prefsManager.setSelectedServerId(serverId);
    }

    public synchronized void saveCredentials(String serverId, String username, String password) {
        VpnServer server = getServerById(serverId);
        if (server != null) {
            server.setUsername(username);
            server.setPassword(password);
        }
        secureStore.putEncrypted(STORE_KEY_USER_PREFIX + serverId, username);
        secureStore.putEncrypted(STORE_KEY_PASS_PREFIX + serverId, password);
    }

    /**
     * Imports a real .ovpn configuration file using Android's Storage Access Framework URI.
     * Validates configuration directives with OpenVPN's ConfigParser before persisting.
     */
    public synchronized VpnServer importOvpnFromUri(Uri uri, String targetServerId) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (InputStream is = appContext.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                throw new IllegalArgumentException("Unable to open selected .ovpn file");
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
        }
        String content = sb.toString().trim();
        if (!isValidOvpnConfig(content)) {
            throw new IllegalArgumentException("Invalid OpenVPN configuration");
        }

        VpnServer target = !TextUtils.isEmpty(targetServerId) ? getServerById(targetServerId) : null;
        if (target == null) {
            String rawName = resolveDisplayName(uri);
            String cleanName = rawName.replace(".ovpn", "").replace('_', ' ').trim();
            if (cleanName.isEmpty()) {
                cleanName = "CUSTOM OVPN";
            }
            String id = "custom_" + System.currentTimeMillis();
            target = new VpnServer(id, cleanName.toUpperCase(Locale.US), detectCountryCode(cleanName), "Imported .ovpn");
            target.setCustomImported(true);
            servers.add(target);
        }

        target.setOvpnConfig(content);
        target.setAvailable(true);
        secureStore.putEncrypted(STORE_KEY_CONFIG_PREFIX + target.getId(), content);
        if (target.isCustomImported()) {
            saveCustomImportedIndex();
        }
        prefsManager.setSelectedServerId(target.getId());
        return target;
    }

    public boolean isValidOvpnConfig(String ovpnContent) {
        if (TextUtils.isEmpty(ovpnContent)) {
            return false;
        }
        try {
            ConfigParser parser = new ConfigParser();
            parser.parseConfig(new StringReader(ovpnContent));
            VpnProfile profile = parser.convertProfile();
            return profile != null && profile.checkProfile(appContext) == de.blinkt.openvpn.R.string.no_error_found;
        } catch (Exception e) {
            Log.w(TAG, "OVPN validation failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Measures real TCP reachability and latency to each configured server's OpenVPN remote host.
     */
    public void measureLatenciesAsync(PingCallback callback) {
        List<VpnServer> snapshot = getAllServers();
        executor.execute(() -> {
            for (VpnServer server : snapshot) {
                if (!server.hasConfig()) {
                    server.setAvailable(false);
                    server.setLatencyMs(-1);
                    continue;
                }
                int rtt = measureTcpPing(server.getRemoteHost(), server.getRemotePort());
                if (rtt >= 0) {
                    server.setLatencyMs(rtt);
                    server.setAvailable(true);
                } else {
                    // Server config is present, though TCP probe timed out (UDP-only servers do not reply to TCP SYN).
                    server.setLatencyMs(-1);
                    server.setAvailable(true);
                }
            }
            if (callback != null) {
                mainHandler.post(() -> callback.onPingUpdated(getAllServers()));
            }
        });
    }

    private int measureTcpPing(String host, int port) {
        if (TextUtils.isEmpty(host)) {
            return -1;
        }
        long start = System.currentTimeMillis();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port > 0 ? port : 1194), 2200);
            return (int) Math.max(1L, System.currentTimeMillis() - start);
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Automatically selects the best available server with a valid .ovpn profile and lowest latency.
     */
    public synchronized VpnServer selectBestAvailableServer() {
        VpnServer current = getSelectedServer();
        VpnServer best = null;
        for (VpnServer candidate : servers) {
            if (!candidate.hasConfig() || !candidate.isAvailable()) {
                continue;
            }
            if (best == null) {
                best = candidate;
            } else {
                int bestLatency = best.getLatencyMs() > 0 ? best.getLatencyMs() : Integer.MAX_VALUE;
                int candLatency = candidate.getLatencyMs() > 0 ? candidate.getLatencyMs() : Integer.MAX_VALUE;
                if (candLatency < bestLatency) {
                    best = candidate;
                }
            }
        }
        if (best != null) {
            prefsManager.setSelectedServerId(best.getId());
            return best;
        }
        return (current != null && current.hasConfig()) ? current : null;
    }

    public void syncFromApiAsync(String apiUrl, SyncCallback callback) {
        executor.execute(() -> {
            try {
                List<ServerConfigApiClient.RemoteServerProfile> remoteProfiles = apiClient.fetchServers(apiUrl);
                int count = 0;
                synchronized (ServerManager.this) {
                    for (ServerConfigApiClient.RemoteServerProfile remote : remoteProfiles) {
                        if (!isValidOvpnConfig(remote.ovpnConfig)) {
                            continue;
                        }
                        VpnServer existing = getServerById(remote.id);
                        if (existing == null || !existing.getId().equals(remote.id)) {
                            existing = new VpnServer(remote.id, remote.name, remote.countryCode, remote.region);
                            existing.setCustomImported(true);
                            servers.add(existing);
                        } else {
                            existing.setName(remote.name);
                            existing.setCountryCode(remote.countryCode);
                            existing.setRegion(remote.region);
                        }
                        existing.setOvpnConfig(remote.ovpnConfig);
                        existing.setAvailable(true);
                        secureStore.putEncrypted(STORE_KEY_CONFIG_PREFIX + existing.getId(), remote.ovpnConfig);
                        if (!TextUtils.isEmpty(remote.username)) {
                            existing.setUsername(remote.username);
                            secureStore.putEncrypted(STORE_KEY_USER_PREFIX + existing.getId(), remote.username);
                        }
                        if (!TextUtils.isEmpty(remote.password)) {
                            existing.setPassword(remote.password);
                            secureStore.putEncrypted(STORE_KEY_PASS_PREFIX + existing.getId(), remote.password);
                        }
                        count++;
                    }
                    saveCustomImportedIndex();
                }
                final int finalCount = count;
                if (callback != null) {
                    mainHandler.post(() -> callback.onSuccess(finalCount));
                }
            } catch (Exception e) {
                Log.e(TAG, "API sync failed", e);
                if (callback != null) {
                    String msg = e.getMessage() != null ? e.getMessage() : "Unknown error";
                    mainHandler.post(() -> callback.onError(msg));
                }
            }
        });
    }

    private String resolveDisplayName(Uri uri) {
        try (Cursor cursor = appContext.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    return cursor.getString(idx);
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "custom.ovpn";
    }

    private String detectCountryCode(String name) {
        String upper = name.toUpperCase(Locale.US);
        if (upper.contains("KHMER") || upper.contains("CAMBODIA") || upper.contains("KH")) {
            return "KH";
        } else if (upper.contains("SINGAPORE") || upper.contains("SG")) {
            return "SG";
        } else if (upper.contains("JAPAN") || upper.contains("TOKYO") || upper.contains("JP")) {
            return "JP";
        }
        return "CUSTOM";
    }
}
