package com.angkor.beta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Discovers, validates, latency-probes, caches, and intelligently selects live public
 * OpenVPN relays from VPN Gate (University of Tsukuba, Japan) with per-server failure
 * cooldowns, last-successful-server memory, and stale-task cancellation.
 */
public final class FreeServerManager {

    private static final String TAG = "FreeServerManager";
    public static final String VPNGATE_API_URL = "https://www.vpngate.net/api/iphone/";

    private static final int MAX_CACHED_RELAYS = 40;
    private static final int MAX_PROBE_RELAYS = 24;
    private static final int PROBE_TIMEOUT_MS = 1800;
    private static final long CACHE_TTL_MS = 3 * 60 * 1000L;
    private static final long LAST_SUCCESS_TTL_MS = 6 * 60 * 60 * 1000L;
    private static final long BASE_COOLDOWN_MS = 30_000L;
    private static final long MAX_COOLDOWN_MS = 5 * 60 * 1000L;

    private static final String STORE_KEY_VPNGATE_INDEX = "vpngate_relay_index";
    private static final String STORE_KEY_CFG_PREFIX = "vg_cfg_";
    private static final String STORE_KEY_USER_PREFIX = "vg_usr_";
    private static final String STORE_KEY_PASS_PREFIX = "vg_pwd_";

    public interface ServerListCallback {
        void onServersUpdated(List<VpnServer> servers);
    }

    public interface ReadyCallback {
        default void onStageFetchingServers() {}
        default void onStageCheckingServer() {}
        default void onStageDownloadingConfig() {}
        void onReady(VpnServer bestOrSelected);
        void onUnavailable(String reason);
    }

    private static FreeServerManager instance;

    private final Context appContext;
    private final PreferencesManager prefsManager;
    private final SecureConfigStore secureStore;
    private final ServerConfigApiClient backendClient;
    private final OkHttpClient httpClient;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final ExecutorService probePool = Executors.newFixedThreadPool(8);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<VpnServer> servers = new ArrayList<>();
    private final List<ServerListCallback> pendingListCallbacks = new ArrayList<>();

    private final Map<String, Integer> failureCounts = new ConcurrentHashMap<>();
    private final Map<String, Long> failureCooldownUntil = new ConcurrentHashMap<>();
    private final AtomicLong activeTaskGeneration = new AtomicLong(0L);
    private final Object networkFetchLock = new Object();

    private volatile long lastRefreshTimestampMs = 0L;
    private volatile boolean refreshInFlight = false;

    private FreeServerManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
        this.secureStore = new SecureConfigStore(appContext);
        this.backendClient = new ServerConfigApiClient();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build();
        loadInitialCachedAndBundledServers();
    }

    public static synchronized FreeServerManager getInstance(Context context) {
        if (instance == null) {
            instance = new FreeServerManager(context);
        }
        return instance;
    }

    public long startNewTaskGeneration() {
        return activeTaskGeneration.incrementAndGet();
    }

    public void cancelObsoleteTasks() {
        activeTaskGeneration.incrementAndGet();
    }

    private boolean isTaskObsolete(long token) {
        return token != activeTaskGeneration.get();
    }

    private synchronized void loadInitialCachedAndBundledServers() {
        servers.clear();
        loadBundledManifest();
        loadCachedRelays();
    }

    private void loadBundledManifest() {
        try (InputStream is = appContext.getAssets().open("ovpn/servers.json");
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            List<ServerConfigApiClient.RemoteServerProfile> bundled = backendClient.parseJson(sb.toString());
            for (ServerConfigApiClient.RemoteServerProfile profile : bundled) {
                VpnServer server = new VpnServer(profile.id, profile.name, profile.countryCode, profile.region);
                server.setOvpnConfig(profile.ovpnConfig);
                server.setUsername(profile.username);
                server.setPassword(profile.password);
                if (!server.hasConfig() || !isValidOvpnConfig(profile.ovpnConfig)) {
                    continue;
                }
                server.setAvailable(true);
                servers.add(server);
            }
        } catch (Exception ignored) {
        }
    }

    private void loadCachedRelays() {
        String indexJson = secureStore.getDecrypted(STORE_KEY_VPNGATE_INDEX);
        if (TextUtils.isEmpty(indexJson)) {
            return;
        }
        try {
            JSONArray array = new JSONArray(indexJson);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                String id = obj.getString("id");
                String cfg = secureStore.getDecrypted(STORE_KEY_CFG_PREFIX + id);
                if (!isValidOvpnConfig(cfg)) {
                    continue;
                }
                String name = obj.optString("name", id);
                String cc = obj.optString("countryCode", "ZZ");
                String region = obj.optString("region", cc);
                VpnServer server = new VpnServer(id, name, cc, region);
                server.setHostname(obj.optString("hostname", name));
                server.setCountryName(obj.optString("countryName", region));
                server.setReportedSpeedBps(obj.optLong("speedBps", 0L));
                server.setLatencyMs(obj.optInt("latencyMs", -1));
                server.setScore(obj.optLong("score", 0L));
                server.setOperator(obj.optString("operator", ""));
                server.setLogType(obj.optString("logType", ""));
                server.setPublicRelay(obj.optBoolean("publicRelay", true));
                server.setOvpnConfig(cfg);
                server.setUsername(secureStore.getDecrypted(STORE_KEY_USER_PREFIX + id));
                server.setPassword(secureStore.getDecrypted(STORE_KEY_PASS_PREFIX + id));
                server.setAvailable(obj.optBoolean("available", false));
                if (server.hasConfig() && server.hasTlsDirectives()) {
                    addOrUpdateServer(server);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to restore cached relays: " + e.getMessage());
        }
    }

    private synchronized void persistRelaysCache() {
        JSONArray array = new JSONArray();
        int count = 0;
        for (VpnServer server : servers) {
            if (!server.hasConfig() || !server.isAvailable() || count >= MAX_CACHED_RELAYS) {
                continue;
            }
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", server.getId());
                obj.put("name", server.getName());
                obj.put("hostname", server.getHostname() != null ? server.getHostname() : "");
                obj.put("countryCode", server.getCountryCode() != null ? server.getCountryCode() : "");
                obj.put("countryName", server.getCountryName() != null ? server.getCountryName() : "");
                obj.put("region", server.getRegion() != null ? server.getRegion() : "");
                obj.put("speedBps", server.getReportedSpeedBps());
                obj.put("latencyMs", server.getLatencyMs());
                obj.put("score", server.getScore());
                obj.put("operator", server.getOperator() != null ? server.getOperator() : "");
                obj.put("logType", server.getLogType() != null ? server.getLogType() : "");
                obj.put("publicRelay", server.isPublicRelay());
                obj.put("available", server.isAvailable());
                array.put(obj);

                secureStore.putEncrypted(STORE_KEY_CFG_PREFIX + server.getId(), server.getOvpnConfig());
                if (!TextUtils.isEmpty(server.getUsername())) {
                    secureStore.putEncrypted(STORE_KEY_USER_PREFIX + server.getId(), server.getUsername());
                }
                if (!TextUtils.isEmpty(server.getPassword())) {
                    secureStore.putEncrypted(STORE_KEY_PASS_PREFIX + server.getId(), server.getPassword());
                }
                count++;
            } catch (Exception ignored) {
            }
        }
        secureStore.putEncrypted(STORE_KEY_VPNGATE_INDEX, array.toString());
    }

    private synchronized void addOrUpdateServer(VpnServer incoming) {
        for (int i = 0; i < servers.size(); i++) {
            if (servers.get(i).getId().equals(incoming.getId())) {
                servers.set(i, incoming);
                return;
            }
        }
        servers.add(incoming);
    }

    public synchronized List<VpnServer> getAllServers() {
        List<VpnServer> online = new ArrayList<>();
        for (VpnServer server : servers) {
            if (server.hasConfig() && server.isAvailable()) {
                online.add(server);
            }
        }
        return Collections.unmodifiableList(online);
    }

    public synchronized List<VpnServer> filterAndSortServers(String countryQuery, boolean sortByLatency) {
        String normalized = countryQuery == null ? "" : countryQuery.trim().toLowerCase(Locale.US);
        List<VpnServer> filtered = new ArrayList<>();
        for (VpnServer server : servers) {
            if (!server.hasConfig() || !server.isAvailable()) {
                continue;
            }
            if (!normalized.isEmpty()) {
                String country = server.getCountryName() != null ? server.getCountryName().toLowerCase(Locale.US) : "";
                String code = server.getCountryCode() != null ? server.getCountryCode().toLowerCase(Locale.US) : "";
                String host = server.getDisplayHostname().toLowerCase(Locale.US);
                if (!country.contains(normalized) && !code.contains(normalized) && !host.contains(normalized)) {
                    continue;
                }
            }
            filtered.add(server);
        }
        if (sortByLatency) {
            filtered.sort(Comparator
                    .comparingInt((VpnServer s) -> s.getLatencyMs() > 0 ? s.getLatencyMs() : Integer.MAX_VALUE)
                    .thenComparing((a, b) -> Long.compare(b.getReportedSpeedBps(), a.getReportedSpeedBps())));
        } else {
            sortServersByQuality(filtered);
        }
        return Collections.unmodifiableList(filtered);
    }

    public synchronized void clearCachedServerState() {
        lastRefreshTimestampMs = 0L;
        failureCounts.clear();
        failureCooldownUntil.clear();
        servers.clear();
        loadBundledManifest();
    }

    public synchronized VpnServer getServerById(String id) {
        if (!TextUtils.isEmpty(id)) {
            for (VpnServer server : servers) {
                if (server.getId().equals(id)) {
                    return server;
                }
            }
        }
        return null;
    }

    public synchronized VpnServer getSelectedServer() {
        String selectedId = prefsManager.getSelectedServerId();
        VpnServer exact = getServerById(selectedId);
        if (exact != null && exact.hasConfig() && exact.isAvailable() && !isInCooldown(exact.getId())) {
            return exact;
        }
        return selectBestAvailableServer();
    }

    public synchronized void selectServer(String serverId) {
        prefsManager.setSelectedServerId(serverId);
    }

    public synchronized void markServerUnavailable(String serverId) {
        recordServerFailure(serverId);
        VpnServer server = getServerById(serverId);
        if (server != null) {
            server.setAvailable(false);
            server.setLatencyMs(-1);
        }
    }

    public void recordServerFailure(String serverId) {
        if (TextUtils.isEmpty(serverId)) {
            return;
        }
        int nextCount = failureCounts.getOrDefault(serverId, 0) + 1;
        failureCounts.put(serverId, nextCount);
        long cooldownMs = Math.min(MAX_COOLDOWN_MS, BASE_COOLDOWN_MS * (1L << Math.min(nextCount - 1, 4)));
        failureCooldownUntil.put(serverId, System.currentTimeMillis() + cooldownMs);
    }

    public void recordServerSuccess(String serverId) {
        if (TextUtils.isEmpty(serverId)) {
            return;
        }
        failureCounts.remove(serverId);
        failureCooldownUntil.remove(serverId);
        prefsManager.setLastSuccessfulServer(serverId);
    }

    public boolean isInCooldown(String serverId) {
        if (TextUtils.isEmpty(serverId)) {
            return false;
        }
        Long until = failureCooldownUntil.get(serverId);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            failureCooldownUntil.remove(serverId);
            return false;
        }
        return true;
    }

    public synchronized boolean hasAnyAvailableServer() {
        for (VpnServer server : servers) {
            if (server.hasConfig() && server.isAvailable() && !isInCooldown(server.getId())) {
                return true;
            }
        }
        return false;
    }

    public boolean isRefreshInFlight() {
        return refreshInFlight;
    }

    public boolean isValidOvpnConfig(String ovpnContent) {
        if (ovpnContent == null || ovpnContent.trim().isEmpty()) {
            return false;
        }
        try {
            ConfigParser parser = new ConfigParser();
            parser.parseConfig(new StringReader(ovpnContent));
            VpnProfile profile = parser.convertProfile();
            return profile != null
                    && profile.checkProfile(appContext) == de.blinkt.openvpn.R.string.no_error_found;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Multi-stage pipeline:
     * FETCHING_SERVERS -> CHECKING_SERVER -> DOWNLOADING_CONFIG -> READY.
     * Cancels automatically if a newer connection task or manual disconnect supersedes taskToken.
     */
    public void ensureConfigurationsReadyAsync(
            long taskToken,
            boolean forceRefresh,
            Set<String> excludedIds,
            ReadyCallback callback) {
        executor.execute(() -> {
            if (isTaskObsolete(taskToken)) {
                return;
            }
            boolean cacheFresh = (System.currentTimeMillis() - lastRefreshTimestampMs) < CACHE_TTL_MS;
            if (forceRefresh || !cacheFresh || !hasAnyAvailableServer()) {
                if (callback != null) {
                    mainHandler.post(() -> {
                        if (!isTaskObsolete(taskToken)) {
                            callback.onStageFetchingServers();
                        }
                    });
                }
                fetchServersIntoPoolSync(forceRefresh);
            }

            if (isTaskObsolete(taskToken)) {
                return;
            }

            if (callback != null) {
                mainHandler.post(() -> {
                    if (!isTaskObsolete(taskToken)) {
                        callback.onStageCheckingServer();
                    }
                });
            }

            synchronized (networkFetchLock) {
                probeSubsetSync(getRawServersSnapshot());
                sortServersByQuality(servers);
                removeOfflineServersLocked();
                persistRelaysCache();
            }

            if (isTaskObsolete(taskToken)) {
                return;
            }

            VpnServer chosen = selectNextAvailableServer(excludedIds);
            if (chosen == null) {
                // Retry once excluding only permanent failures if cooldowns filtered everyone out
                chosen = selectNextAvailableServer(Collections.emptySet());
            }

            if (chosen != null && callback != null) {
                final VpnServer candidate = chosen;
                mainHandler.post(() -> {
                    if (!isTaskObsolete(taskToken)) {
                        callback.onStageDownloadingConfig();
                    }
                });
                boolean validConfig = candidate.hasConfig()
                        && candidate.hasTlsDirectives()
                        && isValidOvpnConfig(candidate.getOvpnConfig());
                if (!validConfig) {
                    markServerUnavailable(candidate.getId());
                    chosen = selectNextAvailableServer(excludedIds);
                }
            }

            final VpnServer finalResult = chosen;
            if (callback != null) {
                mainHandler.post(() -> {
                    if (isTaskObsolete(taskToken)) {
                        return;
                    }
                    if (finalResult != null && finalResult.hasConfig() && finalResult.isAvailable()) {
                        callback.onReady(finalResult);
                    } else {
                        callback.onUnavailable(appContext.getString(R.string.err_no_available_server));
                    }
                });
            }
        });
    }

    public void refreshServersAsync(boolean forceNetworkFetch, ServerListCallback callback) {
        synchronized (pendingListCallbacks) {
            if (callback != null) {
                pendingListCallbacks.add(callback);
            }
            if (refreshInFlight && !forceNetworkFetch) {
                return;
            }
            refreshInFlight = true;
        }

        executor.execute(() -> {
            try {
                boolean cacheFresh = (System.currentTimeMillis() - lastRefreshTimestampMs) < CACHE_TTL_MS;
                if (forceNetworkFetch || !cacheFresh || servers.isEmpty()) {
                    fetchServersIntoPoolSync(forceNetworkFetch);
                }
                synchronized (networkFetchLock) {
                    probeSubsetSync(getRawServersSnapshot());
                    sortServersByQuality(servers);
                    removeOfflineServersLocked();
                    persistRelaysCache();
                }
            } finally {
                List<ServerListCallback> toNotify;
                synchronized (pendingListCallbacks) {
                    refreshInFlight = false;
                    toNotify = new ArrayList<>(pendingListCallbacks);
                    pendingListCallbacks.clear();
                }
                final List<VpnServer> updated = getAllServers();
                mainHandler.post(() -> {
                    for (ServerListCallback cb : toNotify) {
                        cb.onServersUpdated(updated);
                    }
                });
            }
        });
    }

    private synchronized List<VpnServer> getRawServersSnapshot() {
        return new ArrayList<>(servers);
    }

    private void fetchServersIntoPoolSync(boolean forceRefresh) {
        synchronized (networkFetchLock) {
            boolean cacheFresh = (System.currentTimeMillis() - lastRefreshTimestampMs) < CACHE_TTL_MS;
            if (!forceRefresh && cacheFresh && !servers.isEmpty()) {
                return;
            }

            List<VpnServer> discovered = new ArrayList<>();

            String backendUrl = resolveBackendApiUrl();
            if (!TextUtils.isEmpty(backendUrl)) {
                try {
                    List<ServerConfigApiClient.RemoteServerProfile> remoteProfiles =
                            backendClient.fetchServers(backendUrl, BuildConfig.ANGKOR_API_KEY);
                    for (ServerConfigApiClient.RemoteServerProfile remote : remoteProfiles) {
                        VpnServer s = new VpnServer(remote.id, remote.name, remote.countryCode, remote.region);
                        s.setHostname(remote.name);
                        s.setCountryName(remote.region);
                        s.setOvpnConfig(remote.ovpnConfig);
                        s.setUsername(remote.username);
                        s.setPassword(remote.password);
                        s.setCustomImported(true);
                        if (s.hasConfig() && s.hasTlsDirectives() && isValidOvpnConfig(remote.ovpnConfig)) {
                            discovered.add(s);
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Backend server fetch skipped: " + e.getMessage());
                }
            }

            try {
                String csv = downloadText(VPNGATE_API_URL);
                List<VpnServer> gateRelays = parseVpnGateCsv(csv);
                int validCount = 0;
                for (VpnServer relay : gateRelays) {
                    if (relay.hasConfig() && relay.hasTlsDirectives() && isValidOvpnConfig(relay.getOvpnConfig())) {
                        discovered.add(relay);
                        validCount++;
                        if (validCount >= MAX_CACHED_RELAYS) {
                            break;
                        }
                    }
                }
                Log.i(TAG, "Fetched " + validCount + " valid VPN Gate public relays");
            } catch (Exception e) {
                Log.w(TAG, "VPN Gate discovery failed: " + e.getMessage());
            }

            if (!discovered.isEmpty()) {
                synchronized (this) {
                    servers.clear();
                    servers.addAll(discovered);
                }
                lastRefreshTimestampMs = System.currentTimeMillis();
            }
        }
    }

    private synchronized void removeOfflineServersLocked() {
        for (int i = servers.size() - 1; i >= 0; i--) {
            VpnServer s = servers.get(i);
            if (!s.hasConfig() || !s.isAvailable()) {
                servers.remove(i);
            }
        }
    }

    private String downloadText(String url) throws Exception {
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", "AngkorVPN/" + BuildConfig.VERSION_NAME + " (Android)")
                .get()
                .build();
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IllegalStateException("HTTP " + response.code());
            }
            ResponseBody body = response.body();
            return body != null ? body.string() : "";
        }
    }

    private String resolveBackendApiUrl() {
        if (!TextUtils.isEmpty(BuildConfig.ANGKOR_SERVER_API_URL)) {
            return BuildConfig.ANGKOR_SERVER_API_URL.trim();
        }
        return prefsManager.getServerApiUrl();
    }

    private void probeSubsetSync(List<VpnServer> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        int limit = Math.min(candidates.size(), MAX_PROBE_RELAYS);
        CountDownLatch latch = new CountDownLatch(limit);
        for (int i = 0; i < limit; i++) {
            final VpnServer server = candidates.get(i);
            probePool.execute(() -> {
                try {
                    if (!server.hasConfig() || !server.hasTlsDirectives()) {
                        server.setAvailable(false);
                        server.setLatencyMs(-1);
                        return;
                    }
                    int rtt = measureServerResponsiveness(server);
                    if (rtt >= 0) {
                        server.setLatencyMs(rtt);
                        server.setAvailable(true);
                    } else {
                        server.setLatencyMs(-1);
                        server.setAvailable(false);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
        try {
            latch.await(8, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static int measureServerResponsiveness(VpnServer server) {
        String host = server.getRemoteHost();
        int port = server.getRemotePort();
        if (host == null || host.isEmpty()) {
            return -1;
        }
        long start = System.currentTimeMillis();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port > 0 ? port : 1194), PROBE_TIMEOUT_MS);
            return (int) Math.max(1L, System.currentTimeMillis() - start);
        } catch (Exception tcpError) {
            // For UDP-only OpenVPN relays, TCP socket connect on the UDP port may be refused by host;
            // verify DNS resolution and host reachability without discarding valid UDP profiles.
            if (!server.isTcpTransport()) {
                try {
                    InetAddress addr = InetAddress.getByName(host);
                    if (addr != null && addr.isReachable(PROBE_TIMEOUT_MS)) {
                        int elapsed = (int) Math.max(1L, System.currentTimeMillis() - start);
                        return server.getLatencyMs() > 0 ? server.getLatencyMs() : elapsed;
                    }
                } catch (Exception ignored) {
                }
            }
            return -1;
        }
    }

    private void sortServersByQuality(List<VpnServer> list) {
        if (list == null) {
            return;
        }
        list.sort(Comparator
                .comparing((VpnServer s) -> !(s.hasConfig() && s.isAvailable()))
                .thenComparing((VpnServer s) -> isInCooldown(s.getId()))
                .thenComparingInt(s -> failureCounts.getOrDefault(s.getId(), 0))
                .thenComparingInt(s -> s.getLatencyMs() > 0 ? s.getLatencyMs() : Integer.MAX_VALUE)
                .thenComparing((a, b) -> Long.compare(b.getReportedSpeedBps(), a.getReportedSpeedBps())));
    }

    public synchronized VpnServer selectBestAvailableServer() {
        return selectNextAvailableServer(Collections.emptySet());
    }

    /**
     * Smart selection:
     * 1. Prefer remembered last successful server if healthy and not excluded/cooled-down.
     * 2. Prefer lowest latency + lowest failure count + highest speed.
     * 3. Fall back to lowest-failure cooled-down server if all healthy servers were exhausted.
     */
    public synchronized VpnServer selectNextAvailableServer(Set<String> excludedIds) {
        String lastSuccessId = prefsManager.getLastSuccessfulServerId(LAST_SUCCESS_TTL_MS);
        if (!TextUtils.isEmpty(lastSuccessId)
                && (excludedIds == null || !excludedIds.contains(lastSuccessId))
                && !isInCooldown(lastSuccessId)) {
            VpnServer remembered = getServerById(lastSuccessId);
            if (remembered != null && remembered.hasConfig() && remembered.isAvailable()) {
                prefsManager.setSelectedServerId(remembered.getId());
                return remembered;
            }
        }

        VpnServer bestHealthy = pickCandidate(excludedIds, false);
        if (bestHealthy != null) {
            prefsManager.setSelectedServerId(bestHealthy.getId());
            return bestHealthy;
        }

        VpnServer fallback = pickCandidate(excludedIds, true);
        if (fallback != null) {
            prefsManager.setSelectedServerId(fallback.getId());
        }
        return fallback;
    }

    private VpnServer pickCandidate(Set<String> excludedIds, boolean allowCooldown) {
        VpnServer best = null;
        for (VpnServer candidate : servers) {
            if (!candidate.hasConfig() || !candidate.isAvailable()) {
                continue;
            }
            if (excludedIds != null && excludedIds.contains(candidate.getId())) {
                continue;
            }
            if (!allowCooldown && isInCooldown(candidate.getId())) {
                continue;
            }
            if (best == null) {
                best = candidate;
            } else if (isBetterCandidate(candidate, best)) {
                best = candidate;
            }
        }
        return best;
    }

    private boolean isBetterCandidate(VpnServer candidate, VpnServer currentBest) {
        int candFails = failureCounts.getOrDefault(candidate.getId(), 0);
        int bestFails = failureCounts.getOrDefault(currentBest.getId(), 0);
        if (candFails != bestFails) {
            return candFails < bestFails;
        }
        int candLatency = candidate.getLatencyMs() > 0 ? candidate.getLatencyMs() : Integer.MAX_VALUE;
        int bestLatency = currentBest.getLatencyMs() > 0 ? currentBest.getLatencyMs() : Integer.MAX_VALUE;
        if (candLatency != bestLatency) {
            return candLatency < bestLatency;
        }
        return candidate.getReportedSpeedBps() > currentBest.getReportedSpeedBps();
    }

    public void release() {
        cancelObsoleteTasks();
        probePool.shutdownNow();
        executor.shutdownNow();
        httpClient.dispatcher().executorService().shutdown();
        httpClient.connectionPool().evictAll();
    }

    /**
     * Pure-Java parser for the official VPN Gate CSV feed (`https://www.vpngate.net/api/iphone/`).
     * Filters empty/invalid/DNS-broken configs, decodes Base64 `.ovpn` configurations, and sorts best candidates first.
     */
    public static List<VpnServer> parseVpnGateCsv(String csvContent) {
        List<VpnServer> parsed = new ArrayList<>();
        if (csvContent == null || csvContent.trim().isEmpty()) {
            return parsed;
        }

        String[] lines = csvContent.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) {
                continue;
            }
            List<String> cols = splitCsvLine(line);
            if (cols.size() < 15) {
                continue;
            }

            String hostName = cols.get(0).trim();
            String ip = cols.get(1).trim();
            long score = parseLongSafe(cols.get(2), 0L);
            int ping = (int) parseLongSafe(cols.get(3), -1L);
            long speedBps = parseLongSafe(cols.get(4), 0L);
            String countryLong = cols.get(5).trim();
            String countryShort = cols.get(6).trim().toUpperCase(Locale.US);
            int sessions = (int) parseLongSafe(cols.get(7), 0L);
            long uptime = parseLongSafe(cols.get(8), 0L);
            String logType = cols.get(11).trim();
            String operator = cols.get(12).trim();
            String base64Config = cols.get(14).trim();

            if (base64Config.isEmpty()) {
                continue;
            }
            String ovpnConfig = decodeBase64ToUtf8(base64Config);
            if (ovpnConfig == null || ovpnConfig.trim().isEmpty()) {
                continue;
            }

            String displayHost = !hostName.isEmpty() ? hostName : ip;
            if (displayHost.isEmpty()) {
                continue;
            }

            String idSeed = (!ip.isEmpty() ? ip : displayHost) + "_" + countryShort;
            String id = "vg_" + idSeed.replaceAll("[^A-Za-z0-9_]", "_");
            String displayName = !countryLong.isEmpty()
                    ? countryLong + " • " + displayHost
                    : displayHost;

            VpnServer server = new VpnServer(id, displayName, countryShort, countryLong);
            server.setHostname(displayHost);
            server.setCountryName(countryLong);
            server.setScore(score);
            server.setLatencyMs(ping > 0 ? ping : -1);
            server.setReportedSpeedBps(speedBps);
            server.setNumVpnSessions(sessions);
            server.setUptimeMs(uptime);
            server.setLogType(logType);
            server.setOperator(operator);
            server.setPublicRelay(true);
            server.setOvpnConfig(ovpnConfig);

            if (!server.hasConfig() || !server.hasTlsDirectives()) {
                continue;
            }
            if (server.isRequiresAuth() && !server.hasCredentials()) {
                server.setUsername("vpn");
                server.setPassword("vpn");
            }
            parsed.add(server);
        }

        parsed.sort((a, b) -> Long.compare(b.getScore(), a.getScore()));
        return parsed;
    }

    private static List<String> splitCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields;
    }

    private static long parseLongSafe(String raw, long fallback) {
        if (raw == null) {
            return fallback;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "-".equals(trimmed)) {
            return fallback;
        }
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    static String decodeBase64ToUtf8(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream((encoded.length() * 3) / 4);
        int buffer = 0;
        int bitsCollected = 0;
        for (int i = 0; i < encoded.length(); i++) {
            char ch = encoded.charAt(i);
            if (ch == '=' || Character.isWhitespace(ch)) {
                continue;
            }
            int val;
            if (ch >= 'A' && ch <= 'Z') {
                val = ch - 'A';
            } else if (ch >= 'a' && ch <= 'z') {
                val = ch - 'a' + 26;
            } else if (ch >= '0' && ch <= '9') {
                val = ch - '0' + 52;
            } else if (ch == '+') {
                val = 62;
            } else if (ch == '/') {
                val = 63;
            } else {
                return null;
            }
            buffer = (buffer << 6) | val;
            bitsCollected += 6;
            if (bitsCollected >= 8) {
                bitsCollected -= 8;
                out.write((buffer >> bitsCollected) & 0xFF);
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
