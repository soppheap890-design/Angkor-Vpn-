package com.angkor.beta;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Dedicated connectivity monitor tracking real underlying network state (Wi-Fi, Cellular,
 * Ethernet/Other, Offline) independently of VPN tunnel interfaces.
 */
public final class NetworkMonitor {

    public enum TransportType {
        NONE,
        WIFI,
        CELLULAR,
        OTHER
    }

    public interface Listener {
        void onNetworkChanged(boolean connected, TransportType previous, TransportType current);
    }

    private static NetworkMonitor instance;

    private final ConnectivityManager connectivityManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();

    private ConnectivityManager.NetworkCallback networkCallback;
    private volatile boolean connected = false;
    private volatile TransportType currentTransport = TransportType.NONE;

    private NetworkMonitor(Context context) {
        Context appContext = context.getApplicationContext();
        this.connectivityManager =
                (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        refreshState();
        registerCallback();
    }

    public static synchronized NetworkMonitor getInstance(Context context) {
        if (instance == null) {
            instance = new NetworkMonitor(context);
        }
        return instance;
    }

    public void addListener(Listener listener) {
        if (listener == null) {
            return;
        }
        listeners.add(listener);
        listener.onNetworkChanged(connected, currentTransport, currentTransport);
    }

    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public boolean isConnected() {
        return connected;
    }

    public TransportType getCurrentTransport() {
        return currentTransport;
    }

    public synchronized boolean refreshState() {
        TransportType previous = currentTransport;
        TransportType detected = detectUnderlyingTransport();
        currentTransport = detected;
        connected = detected != TransportType.NONE;
        if (previous != detected) {
            notifyListeners(connected, previous, detected);
        }
        return connected;
    }

    public boolean hasActiveVpnInterface() {
        if (connectivityManager == null) {
            return false;
        }
        try {
            Network[] networks = connectivityManager.getAllNetworks();
            for (Network net : networks) {
                NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(net);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private TransportType detectUnderlyingTransport() {
        if (connectivityManager == null) {
            return TransportType.OTHER;
        }
        try {
            Network active = connectivityManager.getActiveNetwork();
            if (active != null) {
                TransportType t = classifyNonVpn(connectivityManager.getNetworkCapabilities(active));
                if (t != TransportType.NONE) {
                    return t;
                }
            }
            Network[] all = connectivityManager.getAllNetworks();
            TransportType fallback = TransportType.NONE;
            for (Network network : all) {
                TransportType t = classifyNonVpn(connectivityManager.getNetworkCapabilities(network));
                if (t == TransportType.WIFI) {
                    return TransportType.WIFI;
                }
                if (t != TransportType.NONE) {
                    fallback = t;
                }
            }
            return fallback;
        } catch (Exception ignored) {
            return TransportType.OTHER;
        }
    }

    public static TransportType classifyNonVpn(NetworkCapabilities caps) {
        if (caps == null) {
            return TransportType.NONE;
        }
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
            return TransportType.NONE;
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return TransportType.WIFI;
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            return TransportType.CELLULAR;
        }
        return TransportType.OTHER;
    }

    private void registerCallback() {
        if (connectivityManager == null || networkCallback != null) {
            return;
        }
        try {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build();
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    refreshState();
                }

                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    refreshState();
                }

                @Override
                public void onLost(Network network) {
                    refreshState();
                }
            };
            connectivityManager.registerNetworkCallback(request, networkCallback);
        } catch (Exception ignored) {
        }
    }

    private void notifyListeners(boolean isConn, TransportType prev, TransportType curr) {
        mainHandler.post(() -> {
            for (Listener listener : listeners) {
                listener.onNetworkChanged(isConn, prev, curr);
            }
        });
    }

    public synchronized void release() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
            networkCallback = null;
        }
        listeners.clear();
    }
}
