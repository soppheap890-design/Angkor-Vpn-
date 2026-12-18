package com.angkor.beta;

import java.util.Locale;

/**
 * Represents an OpenVPN server profile (including VPN Gate public relays)
 * and its live measured latency, reported bandwidth speed, and availability.
 */
public class VpnServer {

    private final String id;
    private String name;
    private String hostname;
    private String countryCode;
    private String countryName;
    private String region;
    private String ovpnConfig;
    private String username;
    private String password;
    private String remoteHost;
    private int remotePort = 1194;
    private int latencyMs = -1;
    private long reportedSpeedBps = 0L;
    private int numVpnSessions = 0;
    private long uptimeMs = 0L;
    private long score = 0L;
    private String operator;
    private String logType;
    private boolean available = false;
    private boolean customImported = false;
    private boolean publicRelay = false;
    private boolean requiresAuth = false;

    public VpnServer(String id, String name, String countryCode, String region) {
        this.id = id;
        this.name = name;
        this.countryCode = countryCode;
        this.region = region;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getHostname() {
        return hostname;
    }

    public void setHostname(String hostname) {
        this.hostname = hostname;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public void setCountryCode(String countryCode) {
        this.countryCode = countryCode;
    }

    public String getCountryName() {
        return countryName;
    }

    public void setCountryName(String countryName) {
        this.countryName = countryName;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getOvpnConfig() {
        return ovpnConfig;
    }

    public void setOvpnConfig(String ovpnConfig) {
        this.ovpnConfig = ovpnConfig;
        parseConfigMetadata(ovpnConfig);
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getRemoteHost() {
        return remoteHost;
    }

    public int getRemotePort() {
        return remotePort;
    }

    public int getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(int latencyMs) {
        this.latencyMs = latencyMs;
    }

    public long getReportedSpeedBps() {
        return reportedSpeedBps;
    }

    public void setReportedSpeedBps(long reportedSpeedBps) {
        this.reportedSpeedBps = Math.max(0L, reportedSpeedBps);
    }

    public int getNumVpnSessions() {
        return numVpnSessions;
    }

    public void setNumVpnSessions(int numVpnSessions) {
        this.numVpnSessions = Math.max(0, numVpnSessions);
    }

    public long getUptimeMs() {
        return uptimeMs;
    }

    public void setUptimeMs(long uptimeMs) {
        this.uptimeMs = Math.max(0L, uptimeMs);
    }

    public long getScore() {
        return score;
    }

    public void setScore(long score) {
        this.score = score;
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public String getLogType() {
        return logType;
    }

    public void setLogType(String logType) {
        this.logType = logType;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    public boolean isCustomImported() {
        return customImported;
    }

    public void setCustomImported(boolean customImported) {
        this.customImported = customImported;
    }

    public boolean isPublicRelay() {
        return publicRelay;
    }

    public void setPublicRelay(boolean publicRelay) {
        this.publicRelay = publicRelay;
    }

    public boolean isRequiresAuth() {
        return requiresAuth;
    }

    public boolean hasConfig() {
        return !isEmpty(ovpnConfig) && !isEmpty(remoteHost);
    }

    public boolean hasCredentials() {
        return !isEmpty(username) && !isEmpty(password);
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    public String getDisplayCountry() {
        if (!isEmpty(countryName) && !isEmpty(countryCode)) {
            return countryName + " (" + countryCode.toUpperCase(Locale.US) + ")";
        }
        if (!isEmpty(countryName)) {
            return countryName;
        }
        return !isEmpty(region) ? region : "Public Relay";
    }

    public String getDisplayHostname() {
        if (!isEmpty(hostname)) {
            return hostname;
        }
        if (!isEmpty(remoteHost)) {
            return remoteHost;
        }
        return name;
    }

    public static String formatSpeedMbps(long bps) {
        if (bps <= 0L) {
            return "-- Mbps";
        }
        double mbps = bps / 1_000_000.0;
        if (mbps >= 1.0) {
            return String.format(Locale.US, "%.1f Mbps", mbps);
        }
        long kbps = Math.max(1L, bps / 1000L);
        return String.format(Locale.US, "%d Kbps", kbps);
    }

    public int getFlagDrawableRes() {
        if ("KH".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_kh;
        } else if ("SG".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_sg;
        } else if ("JP".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_jp;
        } else if ("KR".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_kr;
        } else if ("US".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_us;
        } else if ("VN".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_vn;
        } else if ("TH".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_th;
        } else if ("ID".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_id;
        }
        return R.drawable.ic_flag_custom;
    }

    private void parseConfigMetadata(String config) {
        this.remoteHost = null;
        this.remotePort = 1194;
        this.requiresAuth = false;
        if (isEmpty(config)) {
            return;
        }
        String[] lines = config.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue;
            }
            String lower = line.toLowerCase(Locale.US);
            if (lower.startsWith("remote ") && remoteHost == null) {
                String[] parts = line.split("\\s+");
                if (parts.length >= 2) {
                    this.remoteHost = parts[1].trim();
                }
                if (parts.length >= 3) {
                    try {
                        this.remotePort = Integer.parseInt(parts[2].trim());
                    } catch (NumberFormatException ignored) {
                        this.remotePort = 1194;
                    }
                }
            } else if (lower.equals("auth-user-pass") || lower.startsWith("auth-user-pass ")) {
                this.requiresAuth = true;
            }
        }
    }
}
