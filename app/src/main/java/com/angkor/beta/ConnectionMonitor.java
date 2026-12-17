package com.angkor.beta;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;

import java.util.Locale;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Monitors device network connectivity changes, live VPN session duration,
 * and real-time download/upload throughput from OpenVPN byte counters.
 */
public final class ConnectionMonitor {

    public interface TelemetryListener {
        void onTelemetryUpdated(
                long elapsedSeconds,
                long rxBytesPerSec,
                long txBytesPerSec,
                long totalRxBytes,
                long totalTxBytes
        );

        void onNetworkAvailabilityChanged(boolean available);
    }

    private static ConnectionMonitor instance;

    private final Context appContext;
    private final PreferencesManager prefsManager;
    private final ConnectivityManager connectivityManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArraySet<TelemetryListener> listeners = new CopyOnWriteArraySet<>();

    private volatile boolean networkAvailable = true;
    private boolean sessionActive = false;
    private long sessionStartMs = 0L;
    private long lastByteSampleMs = 0L;
    private long lastRxBytes = 0L;
    private long lastTxBytes = 0L;
    private long currentRxRate = 0L;
    private long currentTxRate = 0L;
    private long sessionTotalRx = 0L;
    private long sessionTotalTx = 0L;

    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            if (!sessionActive) {
                return;
            }
            long now = System.currentTimeMillis();
            // Decay rate smoothly to 0 if no traffic packets arrived in the last 3.5 seconds
            if (lastByteSampleMs > 0 && (now - lastByteSampleMs) > 3500L) {
                currentRxRate = 0L;
                currentTxRate = 0L;
            }
            notifyTelemetry();
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private ConnectionMonitor(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
        this.connectivityManager = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        refreshInitialNetworkState();
        registerNetworkCallback();
    }

    public static synchronized ConnectionMonitor getInstance(Context context) {
        if (instance == null) {
            instance = new ConnectionMonitor(context);
        }
        return instance;
    }

    public void addListener(TelemetryListener listener) {
        listeners.add(listener);
        listener.onTelemetryUpdated(getElapsedSeconds(), currentRxRate, currentTxRate, sessionTotalRx, sessionTotalTx);
        listener.onNetworkAvailabilityChanged(networkAvailable);
    }

    public void removeListener(TelemetryListener listener) {
        listeners.remove(listener);
    }

    public boolean isNetworkAvailable() {
        return networkAvailable;
    }

    public boolean refreshNetworkAvailability() {
        refreshInitialNetworkState();
        return networkAvailable;
    }

    public boolean hasActiveVpnTransport() {
        if (connectivityManager == null) {
            return false;
        }
        try {
            Network[] all = connectivityManager.getAllNetworks();
            for (Network network : all) {
                NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(network);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public synchronized void onSessionConnected() {
        if (sessionActive) {
            return;
        }
        sessionActive = true;
        sessionStartMs = System.currentTimeMillis();
        lastByteSampleMs = sessionStartMs;
        lastRxBytes = 0L;
        lastTxBytes = 0L;
        currentRxRate = 0L;
        currentTxRate = 0L;
        sessionTotalRx = 0L;
        sessionTotalTx = 0L;
        mainHandler.removeCallbacks(timerTick);
        mainHandler.post(timerTick);
    }

    public synchronized void onSessionEnded() {
        if (sessionActive) {
            long durationSec = getElapsedSeconds();
            prefsManager.recordSessionStats(durationSec, sessionTotalRx, sessionTotalTx);
        }
        sessionActive = false;
        sessionStartMs = 0L;
        lastByteSampleMs = 0L;
        currentRxRate = 0L;
        currentTxRate = 0L;
        sessionTotalRx = 0L;
        sessionTotalTx = 0L;
        mainHandler.removeCallbacks(timerTick);
        notifyTelemetry();
    }

    public synchronized void onByteCountUpdate(long totalIn, long totalOut, long diffIn, long diffOut) {
        long now = System.currentTimeMillis();
        if (!sessionActive) {
            return;
        }
        if (lastByteSampleMs > 0 && now > lastByteSampleMs) {
            long elapsedMs = Math.max(500L, now - lastByteSampleMs);
            long deltaIn = totalIn >= lastRxBytes ? (totalIn - lastRxBytes) : Math.max(0L, diffIn);
            long deltaOut = totalOut >= lastTxBytes ? (totalOut - lastTxBytes) : Math.max(0L, diffOut);
            currentRxRate = (deltaIn * 1000L) / elapsedMs;
            currentTxRate = (deltaOut * 1000L) / elapsedMs;
        }
        lastByteSampleMs = now;
        lastRxBytes = Math.max(0L, totalIn);
        lastTxBytes = Math.max(0L, totalOut);
        sessionTotalRx = lastRxBytes;
        sessionTotalTx = lastTxBytes;
        notifyTelemetry();
    }

    public long getElapsedSeconds() {
        if (!sessionActive || sessionStartMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, (System.currentTimeMillis() - sessionStartMs) / 1000L);
    }

    private void notifyTelemetry() {
        final long elapsed = getElapsedSeconds();
        final long rxRate = currentRxRate;
        final long txRate = currentTxRate;
        final long totalRx = sessionTotalRx;
        final long totalTx = sessionTotalTx;
        mainHandler.post(() -> {
            for (TelemetryListener listener : listeners) {
                listener.onTelemetryUpdated(elapsed, rxRate, txRate, totalRx, totalTx);
            }
        });
    }

    private void refreshInitialNetworkState() {
        if (connectivityManager == null) {
            networkAvailable = true;
            return;
        }
        try {
            Network active = connectivityManager.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities activeCaps = connectivityManager.getNetworkCapabilities(active);
                if (activeCaps != null
                        && activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                    networkAvailable = true;
                    return;
                }
            }
            Network[] allNetworks = connectivityManager.getAllNetworks();
            for (Network network : allNetworks) {
                NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(network);
                if (caps != null
                        && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                    networkAvailable = true;
                    return;
                }
            }
            networkAvailable = false;
        } catch (Exception e) {
            networkAvailable = true;
        }
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null) {
            return;
        }
        try {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            connectivityManager.registerNetworkCallback(request, new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    updateNetworkState(true);
                }

                @Override
                public void onLost(Network network) {
                    refreshInitialNetworkState();
                    updateNetworkState(networkAvailable);
                }
            });
        } catch (Exception ignored) {
        }
    }

    private void updateNetworkState(boolean available) {
        if (this.networkAvailable == available) {
            return;
        }
        this.networkAvailable = available;
        mainHandler.post(() -> {
            for (TelemetryListener listener : listeners) {
                listener.onNetworkAvailabilityChanged(available);
            }
        });
    }

    public static String formatSpeed(long bytesPerSec) {
        if (bytesPerSec <= 0L) {
            return "0.0 KB/s";
        }
        double kb = bytesPerSec / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.1f KB/s", kb);
        }
        double mb = kb / 1024.0;
        return String.format(Locale.US, "%.2f MB/s", mb);
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0L) {
            return "0 B";
        }
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    public static String formatDuration(long totalSeconds) {
        long safe = Math.max(0L, totalSeconds);
        long hours = safe / 3600L;
        long minutes = (safe % 3600L) / 60L;
        long seconds = safe % 60L;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
    }
}
