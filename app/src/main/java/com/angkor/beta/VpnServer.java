package com.angkor.beta;

import java.util.Locale;

/**
 * Represents an OpenVPN server profile and its measured availability/latency.
 */
public class VpnServer {

    private final String id;
    private String name;
    private String countryCode;
    private String region;
    private String ovpnConfig;
    private String username;
    private String password;
    private String remoteHost;
    private int remotePort = 1194;
    private int latencyMs = -1;
    private boolean available = false;
    private boolean customImported = false;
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

    public String getCountryCode() {
        return countryCode;
    }

    public void setCountryCode(String countryCode) {
        this.countryCode = countryCode;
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

    public int getFlagDrawableRes() {
        if ("KH".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_kh;
        } else if ("SG".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_sg;
        } else if ("JP".equalsIgnoreCase(countryCode)) {
            return R.drawable.ic_flag_jp;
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
