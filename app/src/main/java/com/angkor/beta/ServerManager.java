package com.angkor.beta;

import android.content.Context;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Compatibility delegate forwarding server discovery and selection calls to {@link FreeServerManager}.
 */
public final class ServerManager {

    public interface PingCallback {
        void onPingUpdated(List<VpnServer> servers);
    }

    public interface ReadyCallback {
        void onReady(VpnServer bestOrSelected);
        void onUnavailable(String reason);
    }

    private static ServerManager instance;
    private final FreeServerManager delegate;

    private ServerManager(Context context) {
        this.delegate = FreeServerManager.getInstance(context);
    }

    public static synchronized ServerManager getInstance(Context context) {
        if (instance == null) {
            instance = new ServerManager(context);
        }
        return instance;
    }

    public List<VpnServer> getAllServers() {
        return delegate.getAllServers();
    }

    public VpnServer getSelectedServer() {
        return delegate.getSelectedServer();
    }

    public void selectServer(String serverId) {
        delegate.selectServer(serverId);
    }

    public void markServerUnavailable(String serverId) {
        delegate.markServerUnavailable(serverId);
    }

    public void ensureConfigurationsReadyAsync(ReadyCallback callback) {
        long token = delegate.startNewTaskGeneration();
        delegate.ensureConfigurationsReadyAsync(token, false, Collections.emptySet(), new FreeServerManager.ReadyCallback() {
            @Override
            public void onReady(VpnServer bestOrSelected) {
                if (callback != null) {
                    callback.onReady(bestOrSelected);
                }
            }

            @Override
            public void onUnavailable(String reason) {
                if (callback != null) {
                    callback.onUnavailable(reason);
                }
            }
        });
    }

    public void refreshServersAndPingsAsync(PingCallback callback) {
        delegate.refreshServersAsync(false, servers -> {
            if (callback != null) {
                callback.onPingUpdated(servers);
            }
        });
    }

    public VpnServer selectBestAvailableServer() {
        return delegate.selectBestAvailableServer();
    }

    public VpnServer selectNextAvailableServer(Set<String> excludedIds) {
        return delegate.selectNextAvailableServer(excludedIds);
    }
}
