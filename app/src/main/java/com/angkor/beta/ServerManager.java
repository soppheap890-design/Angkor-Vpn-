package com.angkor.beta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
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
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;

/**
 * Manages built-in Angkor VPN server profiles, bundled/backend API server configurations,
 * real TCP reachability latency checks, best-server selection, and automatic failover switching.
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
    private static final String STORE_KEY_CUSTOM_INDEX = "backend_server_index";

    public interface PingCallback {
        void onPingUpdated(List<VpnServer> servers);
    }

    public interface ReadyCallback {
        void onReady(VpnServer bestOrSelected);
        void onUnavailable(String reason);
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

        loadBundledJsonManifest();
        loadCachedBackendServers();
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

    private void loadBundledJsonManifest() {
        try (InputStream is = appContext.getAssets().open("ovpn/servers.json");
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            List<ServerConfigApiClient.RemoteServerProfile> bundled = apiClient.parseJson(sb.toString());
            applyRemoteProfiles(bundled, false);
        } catch (Exception ignored) {
        }
    }

    private void loadCachedBackendServers() {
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
                String region = obj.optString("region", "OpenVPN Gateway");
                VpnServer existing = findExactById(id);
                if (existing == null) {
                    existing = new VpnServer(id, name, countryCode, region);
                    existing.setCustomImported(true);
                    servers.add(existing);
                }
                String cfg = secureStore.getDecrypted(STORE_KEY_CONFIG_PREFIX + id);
                if (!TextUtils.isEmpty(cfg)) {
                    existing.setOvpnConfig(cfg);
                    existing.setAvailable(true);
                }
                existing.setUsername(secureStore.getDecrypted(STORE_KEY_USER_PREFIX + id));
                existing.setPassword(secureStore.getDecrypted(STORE_KEY_PASS_PREFIX + id));
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse cached backend server index", e);
        }
    }

    private void saveBackendServerIndex() {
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

    private synchronized VpnServer findExactById(String id) {
        for (VpnServer server : servers) {
            if (server.getId().equals(id)) {
                return server;
            }
        }
        return null;
    }

    public synchronized List<VpnServer> getAllServers() {
        return Collections.unmodifiableList(new ArrayList<>(servers));
    }

    public synchronized VpnServer getServerById(String id) {
        VpnServer exact = findExactById(id);
        if (exact != null) {
            return exact;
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

    public synchronized void markServerUnavailable(String serverId) {
        VpnServer server = findExactById(serverId);
        if (server != null) {
            server.setAvailable(false);
            server.setLatencyMs(-1);
        }
    }

    public synchronized boolean hasAnyConfiguredServer() {
        for (VpnServer server : servers) {
            if (server.hasConfig()) {
                return true;
            }
        }
        return false;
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
     * Automatically ensures valid server configurations are available (from bundled assets
     * or the secure backend API), measures latencies, and returns the selected or best server.
     */
    public void ensureConfigurationsReadyAsync(ReadyCallback callback) {
        executor.execute(() -> {
            String apiUrl = resolveBackendApiUrl();
            String apiKey = BuildConfig.ANGKOR_API_KEY;
            String lastError = null;
            boolean sawInvalidRemoteConfig = false;

            if ((!hasAnyConfiguredServer() || selectBestAvailableServer() == null) && !TextUtils.isEmpty(apiUrl)) {
                try {
                    List<ServerConfigApiClient.RemoteServerProfile> remoteProfiles =
                            apiClient.fetchServers(apiUrl, apiKey);
                    int applied = applyRemoteProfiles(remoteProfiles, true);
                    if (applied == 0 && !remoteProfiles.isEmpty()) {
                        sawInvalidRemoteConfig = true;
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Backend server fetch failed: " + e.getMessage());
                    lastError = appContext.getString(R.string.err_server_unavailable);
                }
            }

            probeAllServersSync();

            VpnServer selected = getSelectedServer();
            if (selected == null || !selected.hasConfig() || !selected.isAvailable()) {
                selected = selectBestAvailableServer();
            }

            final VpnServer result = selected;
            final String finalError;
            if (sawInvalidRemoteConfig && (result == null || !result.hasConfig())) {
                finalError = appContext.getString(R.string.err_invalid_config);
            } else {
                finalError = lastError;
            }
            if (callback != null) {
                mainHandler.post(() -> {
                    if (result != null && result.hasConfig()) {
                        callback.onReady(result);
                    } else {
                        String reason = !TextUtils.isEmpty(finalError)
                                ? finalError
                                : appContext.getString(R.string.err_server_unavailable);
                        callback.onUnavailable(reason);
                    }
                });
            }
        });
    }

    /**
     * Refreshes server configurations from the backend API (if configured) and measures live latencies.
     */
    public void refreshServersAndPingsAsync(PingCallback callback) {
        executor.execute(() -> {
            String apiUrl = resolveBackendApiUrl();
            if (!TextUtils.isEmpty(apiUrl)) {
                try {
                    List<ServerConfigApiClient.RemoteServerProfile> remoteProfiles =
                            apiClient.fetchServers(apiUrl, BuildConfig.ANGKOR_API_KEY);
                    applyRemoteProfiles(remoteProfiles, true);
                } catch (Exception e) {
                    Log.w(TAG, "Background API sync skipped: " + e.getMessage());
                }
            }
            probeAllServersSync();
            if (callback != null) {
                mainHandler.post(() -> callback.onPingUpdated(getAllServers()));
            }
        });
    }

    private String resolveBackendApiUrl() {
        if (!TextUtils.isEmpty(BuildConfig.ANGKOR_SERVER_API_URL)) {
            return BuildConfig.ANGKOR_SERVER_API_URL.trim();
        }
        return prefsManager.getServerApiUrl();
    }

    private synchronized int applyRemoteProfiles(
            List<ServerConfigApiClient.RemoteServerProfile> remoteProfiles,
            boolean persistEncrypted) {
        int count = 0;
        for (ServerConfigApiClient.RemoteServerProfile remote : remoteProfiles) {
            if (!isValidOvpnConfig(remote.ovpnConfig)) {
                continue;
            }
            VpnServer existing = findExactById(remote.id);
            if (existing == null) {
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
            if (!TextUtils.isEmpty(remote.username)) {
                existing.setUsername(remote.username);
            }
            if (!TextUtils.isEmpty(remote.password)) {
                existing.setPassword(remote.password);
            }
            if (persistEncrypted) {
                secureStore.putEncrypted(STORE_KEY_CONFIG_PREFIX + existing.getId(), remote.ovpnConfig);
                if (!TextUtils.isEmpty(remote.username)) {
                    secureStore.putEncrypted(STORE_KEY_USER_PREFIX + existing.getId(), remote.username);
                }
                if (!TextUtils.isEmpty(remote.password)) {
                    secureStore.putEncrypted(STORE_KEY_PASS_PREFIX + existing.getId(), remote.password);
                }
            }
            count++;
        }
        if (persistEncrypted && count > 0) {
            saveBackendServerIndex();
        }
        return count;
    }

    private void probeAllServersSync() {
        List<VpnServer> snapshot = getAllServers();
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
                server.setLatencyMs(-1);
                server.setAvailable(true);
            }
        }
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
     * Automatically selects the best available server with a valid configuration and lowest latency.
     */
    public synchronized VpnServer selectBestAvailableServer() {
        return selectNextAvailableServer(Collections.emptySet());
    }

    /**
     * Selects the best available server not present in excludedIds for automatic failover switching.
     */
    public synchronized VpnServer selectNextAvailableServer(Set<String> excludedIds) {
        VpnServer best = null;
        for (VpnServer candidate : servers) {
            if (!candidate.hasConfig() || !candidate.isAvailable()) {
                continue;
            }
            if (excludedIds != null && excludedIds.contains(candidate.getId())) {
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
        return null;
    }
}
