package com.angkor.beta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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

import javax.net.ssl.SSLException;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Discovers, validates, latency-probes, caches, and intelligently selects live public
 * OpenVPN relays from VPN Gate (University of Tsukuba, Japan) using RFC-4180 CSV parsing,
 * header-matched columns, Base64 OpenVPN decoding, duplicate-request protection, and debug telemetry.
 */
public final class FreeServerManager {

    private static final String TAG = "FreeServerManager";
    public static final String VPNGATE_API_URL = "https://www.vpngate.net/api/iphone/";

    private static final int MAX_CACHED_RELAYS = 80;
    private static final int MAX_PROBE_RELAYS = 24;
    private static final int PROBE_TIMEOUT_MS = 1800;
    private static final long CACHE_TTL_MS = 3 * 60 * 1000L;
    private static final long LAST_SUCCESS_TTL_MS = 6 * 60 * 60 * 1000L;
    private static final long BASE_COOLDOWN_MS = 30_000L;
    private static final long MAX_COOLDOWN_MS = 5 * 60 * 1000L;

    private static final String CACHE_DIR_NAME = "vpngate_cache";
    private static final String CACHE_INDEX_FILE = "index.json";
    private static final String CACHE_OVPN_EXT = ".ovpn";

    public static final class DiscoveryDebugInfo {
        public String apiStatus = "IDLE";
        public int httpCode = 0;
        public String contentType = "";
        public int responseSize = 0;
        public boolean csvHeaderFound = false;
        public int totalServerRows = 0;
        public int validServerCount = 0;
        public int validOvpnCount = 0;
        public String parserError = "";
        public long lastFetchTimeMs = 0L;

        public DiscoveryDebugInfo copy() {
            DiscoveryDebugInfo c = new DiscoveryDebugInfo();
            c.apiStatus = this.apiStatus;
            c.httpCode = this.httpCode;
            c.contentType = this.contentType;
            c.responseSize = this.responseSize;
            c.csvHeaderFound = this.csvHeaderFound;
            c.totalServerRows = this.totalServerRows;
            c.validServerCount = this.validServerCount;
            c.validOvpnCount = this.validOvpnCount;
            c.parserError = this.parserError;
            c.lastFetchTimeMs = this.lastFetchTimeMs;
            return c;
        }

        public void logAll() {
            Log.d(TAG, "API_STATUS=" + apiStatus
                    + " HTTP_CODE=" + httpCode
                    + " CONTENT_TYPE=" + (contentType == null ? "" : contentType)
                    + " RESPONSE_SIZE=" + responseSize
                    + " CSV_HEADER_FOUND=" + csvHeaderFound
                    + " TOTAL_SERVER_ROWS=" + totalServerRows
                    + " VALID_SERVER_COUNT=" + validServerCount
                    + " VALID_OVPN_COUNT=" + validOvpnCount
                    + " PARSER_ERROR=" + (parserError == null ? "" : parserError));
        }

        public String toSummaryString() {
            return "API_STATUS=" + apiStatus
                    + ", HTTP_CODE=" + httpCode
                    + (TextUtils.isEmpty(contentType) ? "" : ", CONTENT_TYPE=" + contentType)
                    + ", RESPONSE_SIZE=" + responseSize
                    + ", CSV_HEADER_FOUND=" + csvHeaderFound
                    + ", TOTAL_SERVER_ROWS=" + totalServerRows
                    + ", VALID_SERVER_COUNT=" + validServerCount
                    + ", VALID_OVPN_COUNT=" + validOvpnCount
                    + (TextUtils.isEmpty(parserError) ? "" : ", PARSER_ERROR=" + parserError);
        }
    }

    public static final class VpnGateParseResult {
        public final List<VpnServer> servers = new ArrayList<>();
        public boolean csvHeaderFound = false;
        public int totalServerRows = 0;
        public int validServerCount = 0;
        public int validOvpnCount = 0;
        public String parserError = "";
    }

    private static final class FetchOutcome {
        boolean success;
        String errorMessage = "";
        final DiscoveryDebugInfo debugInfo = new DiscoveryDebugInfo();
    }

    public interface ServerListCallback {
        void onServersUpdated(List<VpnServer> servers);

        default void onRefreshCompleted(
                boolean success,
                List<VpnServer> servers,
                String errorMessage,
                DiscoveryDebugInfo debugInfo) {
            onServersUpdated(servers);
        }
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
    private final File cacheDir;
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
    private final Object cacheIoLock = new Object();

    private volatile long lastRefreshTimestampMs = 0L;
    private volatile boolean refreshInFlight = false;
    private volatile DiscoveryDebugInfo lastDebugInfo = new DiscoveryDebugInfo();

    private FreeServerManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
        this.cacheDir = new File(appContext.getCacheDir(), CACHE_DIR_NAME);
        this.backendClient = new ServerConfigApiClient();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .build();
        loadCachedRelays();
    }

    public static synchronized FreeServerManager getInstance(Context context) {
        if (instance == null) {
            instance = new FreeServerManager(context);
        }
        return instance;
    }

    public DiscoveryDebugInfo getLastDebugInfo() {
        return lastDebugInfo;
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

    private void loadCachedRelays() {
        synchronized (cacheIoLock) {
            File indexFile = new File(cacheDir, CACHE_INDEX_FILE);
            if (!indexFile.exists() || !indexFile.isFile()) {
                return;
            }
            try {
                String indexJson = readTextFile(indexFile);
                if (TextUtils.isEmpty(indexJson)) {
                    return;
                }
                JSONArray array = new JSONArray(indexJson);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    String id = obj.getString("id");
                    File ovpnFile = new File(cacheDir, sanitizeCacheFileName(id) + CACHE_OVPN_EXT);
                    if (!ovpnFile.exists()) {
                        continue;
                    }
                    String cfg = readTextFile(ovpnFile);
                    if (!isValidOvpnConfig(cfg)) {
                        continue;
                    }
                    String name = obj.optString("name", id);
                    String cc = obj.optString("countryCode", "ZZ");
                    String region = obj.optString("region", cc);
                    VpnServer server = new VpnServer(id, name, cc, region);
                    server.setHostname(obj.optString("hostname", name));
                    server.setIp(obj.optString("ip", ""));
                    server.setCountryName(obj.optString("countryName", region));
                    server.setReportedSpeedBps(obj.optLong("speedBps", 0L));
                    server.setLatencyMs(obj.optInt("latencyMs", -1));
                    server.setScore(obj.optLong("score", 0L));
                    server.setNumVpnSessions(obj.optInt("sessions", 0));
                    server.setUptimeMs(obj.optLong("uptimeMs", 0L));
                    server.setOperator(obj.optString("operator", ""));
                    server.setLogType(obj.optString("logType", ""));
                    server.setPublicRelay(obj.optBoolean("publicRelay", true));
                    server.setOvpnConfig(cfg);
                    String usr = obj.optString("username", "");
                    String pwd = obj.optString("password", "");
                    if (!usr.isEmpty()) {
                        server.setUsername(usr);
                    }
                    if (!pwd.isEmpty()) {
                        server.setPassword(pwd);
                    }
                    server.setAvailable(obj.optBoolean("available", true));
                    if (server.hasConfig()) {
                        addOrUpdateServer(server);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to restore cached relays: " + e.getMessage());
            }
        }
    }

    private void persistRelaysCache() {
        List<VpnServer> snapshot = getRawServersSnapshot();
        synchronized (cacheIoLock) {
            if (!cacheDir.exists() && !cacheDir.mkdirs()) {
                Log.w(TAG, "Unable to create relay cache directory");
                return;
            }
            Set<String> keepFiles = new HashSet<>();
            keepFiles.add(CACHE_INDEX_FILE);
            JSONArray array = new JSONArray();
            int count = 0;
            for (VpnServer server : snapshot) {
                if (!server.hasConfig() || !server.isAvailable() || count >= MAX_CACHED_RELAYS) {
                    continue;
                }
                try {
                    String safeFile = sanitizeCacheFileName(server.getId()) + CACHE_OVPN_EXT;
                    writeTextFile(new File(cacheDir, safeFile), server.getOvpnConfig());
                    keepFiles.add(safeFile);

                    JSONObject obj = new JSONObject();
                    obj.put("id", server.getId());
                    obj.put("name", server.getName());
                    obj.put("hostname", server.getHostname() != null ? server.getHostname() : "");
                    obj.put("ip", server.getIp() != null ? server.getIp() : "");
                    obj.put("countryCode", server.getCountryCode() != null ? server.getCountryCode() : "");
                    obj.put("countryName", server.getCountryName() != null ? server.getCountryName() : "");
                    obj.put("region", server.getRegion() != null ? server.getRegion() : "");
                    obj.put("speedBps", server.getReportedSpeedBps());
                    obj.put("latencyMs", server.getLatencyMs());
                    obj.put("score", server.getScore());
                    obj.put("sessions", server.getNumVpnSessions());
                    obj.put("uptimeMs", server.getUptimeMs());
                    obj.put("operator", server.getOperator() != null ? server.getOperator() : "");
                    obj.put("logType", server.getLogType() != null ? server.getLogType() : "");
                    obj.put("publicRelay", server.isPublicRelay());
                    obj.put("available", server.isAvailable());
                    if (!TextUtils.isEmpty(server.getUsername())) {
                        obj.put("username", server.getUsername());
                    }
                    if (!TextUtils.isEmpty(server.getPassword())) {
                        obj.put("password", server.getPassword());
                    }
                    array.put(obj);
                    count++;
                } catch (Exception ignored) {
                }
            }
            try {
                writeTextFile(new File(cacheDir, CACHE_INDEX_FILE), array.toString());
            } catch (Exception e) {
                Log.w(TAG, "Failed to persist relay cache index: " + e.getMessage());
            }
            File[] existing = cacheDir.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    if (f.isFile() && !keepFiles.contains(f.getName())) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
        }
    }

    private void deleteDiskCache() {
        synchronized (cacheIoLock) {
            File[] files = cacheDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
    }

    private static String sanitizeCacheFileName(String id) {
        if (id == null || id.isEmpty()) {
            return "relay";
        }
        return id.replaceAll("[^A-Za-z0-9_\\-]", "_");
    }

    private static String readTextFile(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeTextFile(File file, String content) throws IOException {
        if (content == null) {
            return;
        }
        try (FileOutputStream fos = new FileOutputStream(file, false)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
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
                String ip = server.getIp() != null ? server.getIp().toLowerCase(Locale.US) : "";
                if (!country.contains(normalized)
                        && !code.contains(normalized)
                        && !host.contains(normalized)
                        && !ip.contains(normalized)) {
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
        deleteDiskCache();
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

    /**
     * Validates an OpenVPN configuration using OpenVPN's ConfigParser and required remote/DNS directives,
     * preserving valid VPN Gate profiles that use inline CA or embedded auth/cert configurations.
     */
    public boolean isValidOvpnConfig(String ovpnContent) {
        if (ovpnContent == null || ovpnContent.trim().isEmpty()) {
            return false;
        }
        VpnServer probe = new VpnServer("probe", "probe", "ZZ", "probe");
        probe.setOvpnConfig(ovpnContent);
        if (!probe.hasConfig()) {
            return false;
        }
        return canParseOvpnSyntax(ovpnContent);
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
            FetchOutcome outcome = null;
            boolean cacheFresh = (System.currentTimeMillis() - lastRefreshTimestampMs) < CACHE_TTL_MS;
            if (forceRefresh || !cacheFresh || !hasAnyAvailableServer()) {
                if (callback != null) {
                    mainHandler.post(() -> {
                        if (!isTaskObsolete(taskToken)) {
                            callback.onStageFetchingServers();
                        }
                    });
                }
                outcome = fetchServersIntoPoolSync(forceRefresh);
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

            probeSubsetSync(getRawServersSnapshot());
            synchronized (this) {
                sortServersByQuality(servers);
            }
            persistRelaysCache();

            if (isTaskObsolete(taskToken)) {
                return;
            }

            VpnServer chosen = selectNextAvailableServer(excludedIds);
            if (chosen != null && callback != null) {
                final VpnServer candidate = chosen;
                mainHandler.post(() -> {
                    if (!isTaskObsolete(taskToken)) {
                        callback.onStageDownloadingConfig();
                    }
                });
                boolean validConfig = candidate.hasConfig() && isValidOvpnConfig(candidate.getOvpnConfig());
                if (!validConfig) {
                    markServerUnavailable(candidate.getId());
                    chosen = selectNextAvailableServer(excludedIds);
                }
            }

            final VpnServer finalResult = chosen;
            final String failureReason = (outcome != null && !outcome.success && !TextUtils.isEmpty(outcome.errorMessage))
                    ? outcome.errorMessage
                    : appContext.getString(R.string.err_no_available_server);
            if (callback != null) {
                mainHandler.post(() -> {
                    if (isTaskObsolete(taskToken)) {
                        return;
                    }
                    if (finalResult != null && finalResult.hasConfig() && finalResult.isAvailable()) {
                        callback.onReady(finalResult);
                    } else {
                        callback.onUnavailable(failureReason);
                    }
                });
            }
        });
    }

    /**
     * Refreshes the VPN Gate server list in a background ExecutorService while preventing
     * duplicate concurrent API requests.
     */
    public void refreshServersAsync(boolean forceNetworkFetch, ServerListCallback callback) {
        synchronized (pendingListCallbacks) {
            if (callback != null) {
                pendingListCallbacks.add(callback);
            }
            if (refreshInFlight) {
                Log.d(TAG, "Duplicate API request prevented; joining active refresh");
                return;
            }
            refreshInFlight = true;
        }

        executor.execute(() -> {
            FetchOutcome outcome = new FetchOutcome();
            try {
                boolean cacheFresh = (System.currentTimeMillis() - lastRefreshTimestampMs) < CACHE_TTL_MS;
                if (forceNetworkFetch || !cacheFresh || servers.isEmpty()) {
                    outcome = fetchServersIntoPoolSync(forceNetworkFetch);
                } else {
                    DiscoveryDebugInfo cached = lastDebugInfo.copy();
                    cached.apiStatus = "CACHED";
                    cached.validServerCount = getAllServers().size();
                    if (cached.validOvpnCount <= 0) {
                        cached.validOvpnCount = cached.validServerCount;
                    }
                    if (cached.httpCode > 0) {
                        cached.csvHeaderFound = true;
                    }
                    outcome.success = cached.validServerCount > 0;
                    outcome.debugInfo.apiStatus = cached.apiStatus;
                    outcome.debugInfo.httpCode = cached.httpCode;
                    outcome.debugInfo.contentType = cached.contentType;
                    outcome.debugInfo.responseSize = cached.responseSize;
                    outcome.debugInfo.csvHeaderFound = cached.csvHeaderFound;
                    outcome.debugInfo.totalServerRows = cached.totalServerRows;
                    outcome.debugInfo.validServerCount = cached.validServerCount;
                    outcome.debugInfo.validOvpnCount = cached.validOvpnCount;
                    outcome.debugInfo.parserError = cached.parserError;
                    outcome.debugInfo.lastFetchTimeMs = cached.lastFetchTimeMs;
                    outcome.debugInfo.logAll();
                }

                probeSubsetSync(getRawServersSnapshot());
                synchronized (this) {
                    sortServersByQuality(servers);
                }
                persistRelaysCache();
            } finally {
                List<ServerListCallback> toNotify;
                synchronized (pendingListCallbacks) {
                    refreshInFlight = false;
                    toNotify = new ArrayList<>(pendingListCallbacks);
                    pendingListCallbacks.clear();
                }
                final List<VpnServer> updated = getAllServers();
                final boolean success = outcome.success && !updated.isEmpty();
                final String errorMsg = !success && TextUtils.isEmpty(outcome.errorMessage)
                        ? appContext.getString(R.string.err_no_available_server)
                        : outcome.errorMessage;
                final DiscoveryDebugInfo debugSnapshot = outcome.debugInfo;
                lastDebugInfo = debugSnapshot;

                mainHandler.post(() -> {
                    for (ServerListCallback cb : toNotify) {
                        cb.onRefreshCompleted(success, updated, errorMsg, debugSnapshot);
                    }
                });
            }
        });
    }

    private synchronized List<VpnServer> getRawServersSnapshot() {
        return new ArrayList<>(servers);
    }

    private FetchOutcome fetchServersIntoPoolSync(boolean forceRefresh) {
        synchronized (networkFetchLock) {
            FetchOutcome outcome = new FetchOutcome();
            boolean cacheFresh = (System.currentTimeMillis() - lastRefreshTimestampMs) < CACHE_TTL_MS;
            if (!forceRefresh && cacheFresh && !servers.isEmpty()) {
                DiscoveryDebugInfo cached = lastDebugInfo.copy();
                outcome.success = true;
                outcome.debugInfo.apiStatus = "CACHED";
                outcome.debugInfo.httpCode = cached.httpCode;
                outcome.debugInfo.contentType = cached.contentType;
                outcome.debugInfo.responseSize = cached.responseSize;
                outcome.debugInfo.csvHeaderFound = cached.csvHeaderFound || cached.httpCode > 0;
                outcome.debugInfo.totalServerRows = cached.totalServerRows;
                outcome.debugInfo.validServerCount = getAllServers().size();
                outcome.debugInfo.validOvpnCount = cached.validOvpnCount > 0 ? cached.validOvpnCount : outcome.debugInfo.validServerCount;
                outcome.debugInfo.parserError = cached.parserError;
                outcome.debugInfo.lastFetchTimeMs = cached.lastFetchTimeMs;
                outcome.debugInfo.logAll();
                return outcome;
            }

            List<VpnServer> discovered = new ArrayList<>();

            // Optional custom backend profiles if configured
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
                        s.setAvailable(true);
                        if (s.hasConfig() && isValidOvpnConfig(remote.ovpnConfig)) {
                            discovered.add(s);
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Backend server fetch skipped: " + e.getMessage());
                }
            }

            // Official VPN Gate Public Relay API (HTTPS GET, streaming with 1x retry on empty failure)
            final int maxAttempts = 2;
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                boolean isRetry = attempt > 1;
                Request.Builder reqBuilder = new Request.Builder()
                        .url(VPNGATE_API_URL)
                        .header("User-Agent", "AngkorVPN/" + BuildConfig.VERSION_NAME + " (Android)")
                        .header("Accept", "text/csv, text/plain, */*")
                        .get();
                if (isRetry) {
                    reqBuilder.header("Cache-Control", "no-cache");
                    reqBuilder.header("Connection", "close");
                }
                Request request = reqBuilder.build();

                VpnGateParseResult parsed = new VpnGateParseResult();
                CountingInputStream countingStream = null;
                boolean shouldRetry = false;
                try (Response response = httpClient.newCall(request).execute()) {
                    outcome.debugInfo.httpCode = response.code();
                    outcome.debugInfo.lastFetchTimeMs = System.currentTimeMillis();
                    String contentTypeHeader = response.header("Content-Type", "");
                    outcome.debugInfo.contentType = contentTypeHeader != null ? contentTypeHeader : "";
                    if (!response.isSuccessful()) {
                        outcome.debugInfo.apiStatus = "HTTP_ERROR";
                        outcome.debugInfo.parserError = "HTTP " + response.code();
                        outcome.errorMessage = appContext.getString(R.string.err_vpngate_http, response.code());
                        shouldRetry = (response.code() >= 500 && response.code() <= 599) && attempt < maxAttempts;
                        if (!shouldRetry) {
                            outcome.debugInfo.logAll();
                            lastDebugInfo = outcome.debugInfo;
                            return outcome;
                        }
                    } else {
                        ResponseBody body = response.body();
                        if (body == null) {
                            outcome.debugInfo.apiStatus = "EMPTY_RESPONSE";
                            outcome.debugInfo.parserError = "Empty response body from VPN Gate";
                            outcome.errorMessage = appContext.getString(R.string.err_vpngate_empty);
                            shouldRetry = attempt < maxAttempts;
                        } else {
                            countingStream = new CountingInputStream(new BufferedInputStream(body.byteStream(), 16384));
                            Reader reader = new InputStreamReader(countingStream, StandardCharsets.UTF_8);
                            final int[] lastPublishedCount = {0};
                            final long[] lastPublishTimeMs = {0L};
                            final CountingInputStream streamRef = countingStream;
                            final List<VpnServer> baseDiscovered = new ArrayList<>(discovered);

                            try {
                                parseVpnGateCsvStream(reader, appContext, parsed, currentCount -> {
                                    outcome.debugInfo.responseSize = streamRef.getBytesRead();
                                    outcome.debugInfo.csvHeaderFound = parsed.csvHeaderFound;
                                    outcome.debugInfo.totalServerRows = parsed.totalServerRows;
                                    outcome.debugInfo.validOvpnCount = parsed.validOvpnCount;
                                    outcome.debugInfo.validServerCount = currentCount;

                                    long now = System.currentTimeMillis();
                                    boolean firstBatch = lastPublishedCount[0] == 0 && currentCount >= 3;
                                    boolean periodicBatch = currentCount - lastPublishedCount[0] >= 15
                                            && (now - lastPublishTimeMs[0]) >= 800L;
                                    if (firstBatch || periodicBatch) {
                                        lastPublishedCount[0] = currentCount;
                                        lastPublishTimeMs[0] = now;
                                        publishProgressiveServers(baseDiscovered, parsed.servers);
                                    }
                                });
                            } catch (IOException streamEx) {
                                outcome.debugInfo.responseSize = countingStream.getBytesRead();
                                outcome.debugInfo.csvHeaderFound = parsed.csvHeaderFound;
                                outcome.debugInfo.totalServerRows = parsed.totalServerRows;
                                outcome.debugInfo.validOvpnCount = parsed.validOvpnCount;
                                if (!parsed.servers.isEmpty()) {
                                    // Preserve already-downloaded valid relays instead of discarding on slow-link timeout
                                    String err = streamEx.getMessage() != null ? streamEx.getMessage() : "Stream interrupted";
                                    parsed.parserError = "Partial stream (" + parsed.servers.size() + " relays): " + err;
                                    Log.w(TAG, "VPN Gate stream ended early, keeping " + parsed.servers.size() + " valid relays: " + err);
                                } else {
                                    throw streamEx;
                                }
                            }

                            outcome.debugInfo.responseSize = countingStream.getBytesRead();
                            outcome.debugInfo.csvHeaderFound = parsed.csvHeaderFound;
                            outcome.debugInfo.totalServerRows = parsed.totalServerRows;
                            outcome.debugInfo.validOvpnCount = parsed.validOvpnCount;
                            outcome.debugInfo.parserError = parsed.parserError;

                            if (outcome.debugInfo.responseSize == 0 && parsed.totalServerRows == 0) {
                                outcome.debugInfo.apiStatus = "EMPTY_RESPONSE";
                                outcome.debugInfo.parserError = "Empty response body from VPN Gate";
                                outcome.errorMessage = appContext.getString(R.string.err_vpngate_empty);
                                shouldRetry = attempt < maxAttempts;
                            } else if (!parsed.csvHeaderFound) {
                                String lowerCt = outcome.debugInfo.contentType.toLowerCase(Locale.US);
                                if (lowerCt.contains("text/html") || lowerCt.contains("application/json")) {
                                    outcome.debugInfo.apiStatus = "UNEXPECTED_CONTENT_TYPE";
                                    outcome.debugInfo.parserError = "Unexpected Content-Type: " + outcome.debugInfo.contentType;
                                } else {
                                    outcome.debugInfo.apiStatus = "MALFORMED_CSV";
                                }
                                outcome.errorMessage = appContext.getString(R.string.err_vpngate_malformed_csv);
                                shouldRetry = false;
                            } else if (parsed.servers.isEmpty()) {
                                outcome.debugInfo.apiStatus = "NO_VALID_SERVERS";
                                outcome.errorMessage = appContext.getString(R.string.err_vpngate_no_valid_servers);
                                shouldRetry = false;
                            } else {
                                parsed.servers.sort((a, b) -> Long.compare(b.getScore(), a.getScore()));
                                for (VpnServer relay : parsed.servers) {
                                    relay.setAvailable(true);
                                    discovered.add(relay);
                                }
                                outcome.debugInfo.validServerCount = discovered.size();
                                outcome.debugInfo.apiStatus = TextUtils.isEmpty(parsed.parserError) ? "SUCCESS" : "PARTIAL_OK";
                                outcome.debugInfo.logAll();
                                lastDebugInfo = outcome.debugInfo;

                                synchronized (this) {
                                    servers.clear();
                                    servers.addAll(discovered);
                                }
                                lastRefreshTimestampMs = System.currentTimeMillis();
                                outcome.success = true;
                                return outcome;
                            }
                        }
                    }
                } catch (SSLException sslEx) {
                    if (countingStream != null) {
                        outcome.debugInfo.responseSize = countingStream.getBytesRead();
                    }
                    outcome.debugInfo.apiStatus = "SSL_ERROR";
                    outcome.debugInfo.parserError = sslEx.getMessage() != null ? sslEx.getMessage() : "SSL failure";
                    outcome.errorMessage = appContext.getString(R.string.err_vpngate_ssl);
                    Log.e(TAG, "VPN Gate SSL failure (attempt " + attempt + ")", sslEx);
                    shouldRetry = false;
                } catch (SocketTimeoutException timeoutEx) {
                    if (countingStream != null) {
                        outcome.debugInfo.responseSize = countingStream.getBytesRead();
                    }
                    outcome.debugInfo.apiStatus = "TIMEOUT";
                    outcome.debugInfo.parserError = timeoutEx.getMessage() != null ? timeoutEx.getMessage() : "Timed out";
                    outcome.errorMessage = appContext.getString(R.string.err_connection_timeout);
                    Log.e(TAG, "VPN Gate request timed out (attempt " + attempt + ")", timeoutEx);
                    shouldRetry = attempt < maxAttempts;
                } catch (InterruptedIOException ioInterrupt) {
                    if (countingStream != null) {
                        outcome.debugInfo.responseSize = countingStream.getBytesRead();
                    }
                    outcome.debugInfo.apiStatus = "TIMEOUT";
                    outcome.debugInfo.parserError = ioInterrupt.getMessage() != null ? ioInterrupt.getMessage() : "Call timeout";
                    outcome.errorMessage = appContext.getString(R.string.err_connection_timeout);
                    Log.e(TAG, "VPN Gate request interrupted (attempt " + attempt + ")", ioInterrupt);
                    shouldRetry = attempt < maxAttempts;
                } catch (IOException ioEx) {
                    if (countingStream != null) {
                        outcome.debugInfo.responseSize = countingStream.getBytesRead();
                    }
                    outcome.debugInfo.apiStatus = "NETWORK_ERROR";
                    outcome.debugInfo.parserError = ioEx.getMessage() != null ? ioEx.getMessage() : "Network error";
                    outcome.errorMessage = appContext.getString(R.string.err_vpngate_network);
                    Log.e(TAG, "VPN Gate network failure (attempt " + attempt + ")", ioEx);
                    shouldRetry = attempt < maxAttempts;
                } catch (Exception ex) {
                    if (countingStream != null) {
                        outcome.debugInfo.responseSize = countingStream.getBytesRead();
                    }
                    outcome.debugInfo.apiStatus = "PARSER_ERROR";
                    outcome.debugInfo.parserError = ex.getMessage() != null ? ex.getMessage() : "Unexpected error";
                    outcome.errorMessage = appContext.getString(R.string.err_vpngate_malformed_csv);
                    Log.e(TAG, "VPN Gate discovery failure (attempt " + attempt + ")", ex);
                    shouldRetry = false;
                }

                if (!shouldRetry) {
                    break;
                }
                try {
                    Thread.sleep(600L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }

            outcome.debugInfo.logAll();
            lastDebugInfo = outcome.debugInfo;
            return outcome;
        }
    }

    private void publishProgressiveServers(List<VpnServer> baseDiscovered, List<VpnServer> streamedRelays) {
        List<VpnServer> merged = new ArrayList<>(baseDiscovered);
        for (VpnServer s : streamedRelays) {
            if (s != null && s.hasConfig()) {
                s.setAvailable(true);
                merged.add(s);
            }
        }
        if (merged.isEmpty()) {
            return;
        }
        merged.sort((a, b) -> Long.compare(b.getScore(), a.getScore()));
        synchronized (this) {
            servers.clear();
            servers.addAll(merged);
        }
        final List<ServerListCallback> listeners;
        synchronized (pendingListCallbacks) {
            listeners = new ArrayList<>(pendingListCallbacks);
        }
        if (!listeners.isEmpty()) {
            final List<VpnServer> snapshot = getAllServers();
            mainHandler.post(() -> {
                for (ServerListCallback cb : listeners) {
                    cb.onServersUpdated(snapshot);
                }
            });
        }
    }

    private static final class CountingInputStream extends InputStream {
        private final InputStream delegate;
        private int bytesRead = 0;

        CountingInputStream(InputStream delegate) {
            this.delegate = delegate;
        }

        int getBytesRead() {
            return bytesRead;
        }

        @Override
        public int read() throws IOException {
            int b = delegate.read();
            if (b >= 0) {
                bytesRead++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = delegate.read(b, off, len);
            if (n > 0) {
                bytesRead += n;
            }
            return n;
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }

    private String resolveBackendApiUrl() {
        if (!TextUtils.isEmpty(BuildConfig.ANGKOR_SERVER_API_URL)) {
            return BuildConfig.ANGKOR_SERVER_API_URL.trim();
        }
        return prefsManager.getServerApiUrl();
    }

    /**
     * Measures live TCP/port responsiveness for top relays without deleting or hiding valid relays
     * when a UDP firewall or restricted network prevents ICMP/TCP socket probes.
     */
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
                    if (!server.hasConfig()) {
                        return;
                    }
                    // Only run direct TCP socket probe on TCP transport servers;
                    // preserve CSV reported ping and availability for all valid relays.
                    if (server.isTcpTransport()) {
                        int rtt = measureTcpSocketLatency(server);
                        if (rtt > 0) {
                            server.setLatencyMs(rtt);
                        }
                    }
                    server.setAvailable(true);
                } finally {
                    latch.countDown();
                }
            });
        }
        try {
            latch.await(6, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static int measureTcpSocketLatency(VpnServer server) {
        String host = !TextUtils.isEmpty(server.getIp()) ? server.getIp() : server.getRemoteHost();
        int port = server.getRemotePort();
        if (host == null || host.isEmpty() || port <= 0) {
            return -1;
        }
        long start = System.currentTimeMillis();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), PROBE_TIMEOUT_MS);
            return (int) Math.max(1L, System.currentTimeMillis() - start);
        } catch (Exception ignored) {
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
                .thenComparing((a, b) -> Long.compare(b.getScore(), a.getScore()))
                .thenComparingInt(s -> s.getLatencyMs() > 0 ? s.getLatencyMs() : Integer.MAX_VALUE)
                .thenComparing((a, b) -> Long.compare(b.getReportedSpeedBps(), a.getReportedSpeedBps())));
    }

    public synchronized VpnServer selectBestAvailableServer() {
        return selectNextAvailableServer(Collections.emptySet());
    }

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
     * Convenience wrapper returning parsed valid VPN Gate servers.
     */
    public static List<VpnServer> parseVpnGateCsv(String csvContent) {
        return parseVpnGateCsvDetailed(csvContent, null).servers;
    }

    /**
     * RFC-4180 CSV parser for official VPN Gate feed (`https://www.vpngate.net/api/iphone/`):
     * 1. Skips only the first metadata line (`*vpn_servers`) and trailing `*` end marker.
     * 2. Preserves the second line (`#HostName,IP,...`), removes leading `#`, and maps columns by header name.
     * 3. Uses quote-aware CSV parsing (never simple String.split(",")) to support quoted commas.
     * 4. Decodes `OpenVPN_ConfigData_Base64` and validates decoded OpenVPN config directives.
     * 5. Keeps all valid relays even when CSV `Ping` is missing (`-` / empty / 0).
     */
    interface StreamProgressListener {
        void onValidServerParsed(int validCount);
    }

    public static VpnGateParseResult parseVpnGateCsvDetailed(String csvContent, Context contextForConfigParser) {
        VpnGateParseResult result = new VpnGateParseResult();
        if (csvContent == null || csvContent.trim().isEmpty()) {
            result.parserError = "Empty CSV payload";
            return result;
        }
        try {
            parseVpnGateCsvStream(new StringReader(csvContent), contextForConfigParser, result, null);
        } catch (IOException ioEx) {
            result.parserError = ioEx.getMessage() != null ? ioEx.getMessage() : "CSV read error";
        }
        return result;
    }

    /**
     * Streaming RFC-4180 CSV parser reading directly from a Reader so slow connections parse
     * valid VPN Gate relays incrementally and preserve already-received servers if the stream
     * times out before EOF.
     */
    static void parseVpnGateCsvStream(
            Reader reader,
            Context contextForConfigParser,
            VpnGateParseResult result,
            StreamProgressListener progressListener) throws IOException {
        boolean[] skippedFirstMetadataLine = {false};
        Map<String, Integer>[] headerIndexHolder = new Map[]{null};
        Set<String> seenIds = new HashSet<>();

        List<String> currentRecord = new ArrayList<>();
        StringBuilder currentField = new StringBuilder();
        boolean inQuotes = false;
        boolean pendingQuote = false;
        boolean pendingCarriageReturn = false;
        boolean checkedBom = false;

        char[] buf = new char[8192];
        int n;
        while ((n = reader.read(buf)) != -1) {
            for (int i = 0; i < n; i++) {
                char c = buf[i];
                if (!checkedBom) {
                    checkedBom = true;
                    if (c == '\uFEFF') {
                        continue;
                    }
                }

                if (pendingCarriageReturn) {
                    pendingCarriageReturn = false;
                    if (c == '\n') {
                        continue;
                    }
                }

                if (pendingQuote) {
                    pendingQuote = false;
                    if (c == '"') {
                        currentField.append('"');
                        continue;
                    } else {
                        inQuotes = false;
                        // Fall through to process current char outside quotes
                    }
                }

                if (inQuotes) {
                    if (c == '"') {
                        pendingQuote = true;
                    } else {
                        currentField.append(c);
                    }
                } else {
                    if (c == '"') {
                        inQuotes = true;
                    } else if (c == ',') {
                        currentRecord.add(currentField.toString());
                        currentField.setLength(0);
                    } else if (c == '\r' || c == '\n') {
                        if (c == '\r') {
                            pendingCarriageReturn = true;
                        }
                        currentRecord.add(currentField.toString());
                        currentField.setLength(0);
                        processVpnGateRecord(
                                currentRecord,
                                result,
                                skippedFirstMetadataLine,
                                headerIndexHolder,
                                seenIds,
                                progressListener
                        );
                        currentRecord.clear();
                    } else {
                        currentField.append(c);
                    }
                }
            }
        }

        if (pendingQuote) {
            inQuotes = false;
        }
        if (currentField.length() > 0 || !currentRecord.isEmpty()) {
            currentRecord.add(currentField.toString());
            processVpnGateRecord(
                    currentRecord,
                    result,
                    skippedFirstMetadataLine,
                    headerIndexHolder,
                    seenIds,
                    progressListener
            );
        }

        if (!result.csvHeaderFound) {
            result.parserError = "CSV header (#HostName,IP,...,OpenVPN_ConfigData_Base64) not found";
        } else if (result.servers.isEmpty()) {
            result.parserError = "No valid OpenVPN server rows decoded";
        }
        result.validServerCount = result.servers.size();
        result.servers.sort((a, b) -> Long.compare(b.getScore(), a.getScore()));
    }

    @SuppressWarnings("unchecked")
    private static void processVpnGateRecord(
            List<String> record,
            VpnGateParseResult result,
            boolean[] skippedFirstMetadataLine,
            Map<String, Integer>[] headerIndexHolder,
            Set<String> seenIds,
            StreamProgressListener progressListener) {
        if (isBlankRecord(record)) {
            return;
        }
        String firstCell = record.get(0).trim();

        // Skip only leading metadata line (*vpn_servers) and trailing end-of-feed (*)
        if (firstCell.startsWith("*")) {
            if (!skippedFirstMetadataLine[0] && !result.csvHeaderFound) {
                skippedFirstMetadataLine[0] = true;
            }
            return;
        }

        // Locate & parse the header line (#HostName,IP,Score,...) without discarding it
        if (!result.csvHeaderFound) {
            if (firstCell.startsWith("#")) {
                firstCell = firstCell.substring(1).trim();
            }
            if (record.size() >= 3 && (firstCell.equalsIgnoreCase("HostName") || containsHeaderColumn(record, "OpenVPN_ConfigData_Base64"))) {
                Map<String, Integer> headerIndex = buildHeaderIndexMap(record, firstCell);
                headerIndexHolder[0] = headerIndex;
                result.csvHeaderFound = headerIndex.containsKey("openvpn_configdata_base64")
                        && (headerIndex.containsKey("ip") || headerIndex.containsKey("hostname"));
                if (!result.csvHeaderFound) {
                    result.parserError = "Header missing required OpenVPN or host columns";
                }
            }
            return;
        }

        // Skip accidental duplicate comment lines after header
        if (firstCell.startsWith("#")) {
            return;
        }

        Map<String, Integer> headerIndex = headerIndexHolder[0];
        result.totalServerRows++;

        String hostName = getColByName(record, headerIndex, "hostname");
        String ip = getColByName(record, headerIndex, "ip");
        long score = parseLongSafe(getColByName(record, headerIndex, "score"), 0L);
        int ping = (int) parseLongSafe(getColByName(record, headerIndex, "ping"), -1L);
        long speedBps = parseLongSafe(getColByName(record, headerIndex, "speed"), 0L);
        String countryLong = getColByName(record, headerIndex, "countrylong");
        String countryShort = getColByName(record, headerIndex, "countryshort").toUpperCase(Locale.US);
        int sessions = (int) parseLongSafe(getColByName(record, headerIndex, "numvpnsessions"), 0L);
        long uptime = parseLongSafe(getColByName(record, headerIndex, "uptime"), 0L);
        String logType = getColByName(record, headerIndex, "logtype");
        String operator = getColByName(record, headerIndex, "operator");
        String base64Config = getColByName(record, headerIndex, "openvpn_configdata_base64");

        if (base64Config.isEmpty()) {
            return;
        }

        String ovpnConfig = decodeBase64ToUtf8(base64Config);
        if (ovpnConfig == null || ovpnConfig.trim().isEmpty()) {
            return;
        }

        String displayHost = !hostName.isEmpty() ? hostName : ip;
        if (displayHost.isEmpty() || !VpnServer.isValidRemoteHost(displayHost)) {
            return;
        }

        String baseIdSeed = (!ip.isEmpty() ? ip : displayHost) + "_" + countryShort;
        String id = "vg_" + baseIdSeed.replaceAll("[^A-Za-z0-9_]", "_");
        if (!seenIds.add(id)) {
            int suffix = 2;
            while (!seenIds.add(id + "_" + suffix)) {
                suffix++;
            }
            id = id + "_" + suffix;
        }

        String displayName = !countryLong.isEmpty()
                ? countryLong + " • " + displayHost
                : displayHost;

        VpnServer server = new VpnServer(id, displayName, countryShort, countryLong);
        server.setHostname(displayHost);
        server.setIp(ip);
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

        // Fall back to remoteHost if CSV IP was blank and config contains a valid IP literal
        if (!VpnServer.isValidIpAddress(server.getIp())) {
            if (VpnServer.isValidIpAddress(server.getRemoteHost())) {
                server.setIp(server.getRemoteHost());
            } else {
                return;
            }
        }

        if (!server.hasConfig() || !canParseOvpnSyntax(ovpnConfig)) {
            return;
        }

        result.validOvpnCount++;
        if (server.isRequiresAuth() && !server.hasCredentials()) {
            server.setUsername("vpn");
            server.setPassword("vpn");
        }
        server.setAvailable(true);
        result.servers.add(server);
        result.validServerCount = result.servers.size();

        if (progressListener != null) {
            progressListener.onValidServerParsed(result.validServerCount);
        }
    }

    private static boolean canParseOvpnSyntax(String ovpnContent) {
        try {
            ConfigParser parser = new ConfigParser();
            parser.parseConfig(new StringReader(ovpnContent));
            VpnProfile profile = parser.convertProfile();
            return profile != null && profile.mServerName != null && !profile.mServerName.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isBlankRecord(List<String> record) {
        if (record == null || record.isEmpty()) {
            return true;
        }
        return record.size() == 1 && record.get(0).trim().isEmpty();
    }

    private static boolean containsHeaderColumn(List<String> record, String targetCol) {
        for (String col : record) {
            String normalized = col.trim();
            if (normalized.startsWith("#")) {
                normalized = normalized.substring(1).trim();
            }
            if (targetCol.equalsIgnoreCase(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Integer> buildHeaderIndexMap(List<String> headerRecord, String normalizedFirstCell) {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < headerRecord.size(); i++) {
            String name = (i == 0) ? normalizedFirstCell : headerRecord.get(i).trim();
            if (name.startsWith("#")) {
                name = name.substring(1).trim();
            }
            if (!name.isEmpty()) {
                map.put(name.toLowerCase(Locale.US), i);
            }
        }
        return map;
    }

    private static String getColByName(List<String> record, Map<String, Integer> headerIndex, String headerKey) {
        if (headerIndex == null) {
            return "";
        }
        Integer idx = headerIndex.get(headerKey.toLowerCase(Locale.US));
        if (idx == null || idx < 0 || idx >= record.size()) {
            return "";
        }
        String val = record.get(idx);
        return val != null ? val.trim() : "";
    }

    /**
     * Full RFC-4180 quote-aware CSV parser handling quoted commas, escaped double quotes (`""`),
     * and both CRLF and LF line endings.
     */
    static List<List<String>> parseCsvRecords(String csvContent) {
        List<List<String>> records = new ArrayList<>();
        List<String> currentRecord = new ArrayList<>();
        StringBuilder currentField = new StringBuilder();
        boolean inQuotes = false;

        int len = csvContent.length();
        for (int i = 0; i < len; i++) {
            char c = csvContent.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < len && csvContent.charAt(i + 1) == '"') {
                    currentField.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                currentRecord.add(currentField.toString());
                currentField.setLength(0);
            } else if ((c == '\r' || c == '\n') && !inQuotes) {
                if (c == '\r' && i + 1 < len && csvContent.charAt(i + 1) == '\n') {
                    i++;
                }
                currentRecord.add(currentField.toString());
                currentField.setLength(0);
                records.add(currentRecord);
                currentRecord = new ArrayList<>();
            } else {
                currentField.append(c);
            }
        }

        if (currentField.length() > 0 || !currentRecord.isEmpty()) {
            currentRecord.add(currentField.toString());
            records.add(currentRecord);
        }
        return records;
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
