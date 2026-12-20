package com.angkor.beta;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Clean repository layer separating VPN relay storage, caching, filtering, and latency sorting
 * from UI screens and OpenVPN tunneling logic. Backed by real VPN Gate data from FreeServerManager.
 */
public final class ServerRepository {

    private static ServerRepository instance;

    private final FreeServerManager freeServerManager;

    private ServerRepository(Context context) {
        this.freeServerManager = FreeServerManager.getInstance(context.getApplicationContext());
    }

    public static synchronized ServerRepository getInstance(Context context) {
        if (instance == null) {
            instance = new ServerRepository(context);
        }
        return instance;
    }

    public List<VpnServer> getAllCachedServers() {
        return freeServerManager.getAllServers();
    }

    public List<VpnServer> getValidServersSortedByLatency(String countryQuery) {
        List<VpnServer> sorted = freeServerManager.filterAndSortServers(countryQuery, true);
        List<VpnServer> validOnly = new ArrayList<>();
        for (VpnServer server : sorted) {
            if (server != null && server.hasConfig() && server.hasTlsDirectives()) {
                validOnly.add(server);
            }
        }
        return validOnly;
    }

    public VpnServer getSelectedServer() {
        return freeServerManager.getSelectedServer();
    }

    public VpnServer getServerById(String id) {
        return freeServerManager.getServerById(id);
    }

    public void selectServer(String serverId) {
        freeServerManager.selectServer(serverId);
    }

    public VpnServer selectBestAvailable() {
        return freeServerManager.selectBestAvailableServer();
    }

    public VpnServer selectNextAvailable(Set<String> excludedIds) {
        return freeServerManager.selectNextAvailableServer(excludedIds);
    }

    public void refreshServers(boolean forceNetworkFetch, FreeServerManager.ServerListCallback callback) {
        freeServerManager.refreshServersAsync(forceNetworkFetch, callback);
    }

    public void markServerUnavailable(String serverId) {
        freeServerManager.markServerUnavailable(serverId);
    }

    public void recordServerSuccess(String serverId) {
        freeServerManager.recordServerSuccess(serverId);
    }

    public void recordServerFailure(String serverId) {
        freeServerManager.recordServerFailure(serverId);
    }

    public void clearCache() {
        freeServerManager.clearCachedServerState();
    }

    public boolean isValidOvpnConfig(String ovpnContent) {
        return freeServerManager.isValidOvpnConfig(ovpnContent);
    }

    public FreeServerManager.DiscoveryDebugInfo getLastDiagnostics() {
        return freeServerManager.getLastDebugInfo();
    }
}
