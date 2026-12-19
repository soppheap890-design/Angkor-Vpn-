package com.angkor.beta;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Represents an OpenVPN server profile (including VPN Gate public relays)
 * with transport protocol, DNS/TLS directive validation, live latency, and speed metadata.
 */
public class VpnServer {

    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^((25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[01]?\\d\\d?)$");

    private final String id;
    private String name;
    private String hostname;
    private String ip;
    private String countryCode;
    private String countryName;
    private String region;
    private String ovpnConfig;
    private String username;
    private String password;
    private String remoteHost;
    private int remotePort = 1194;
    private String protocol = "UDP";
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
    private boolean validDnsDirectives = true;
    private boolean hasTlsDirectives = false;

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

    public String getIp() {
        return ip;
    }

    public void setIp(String ip) {
        this.ip = ip;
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

    public String getProtocol() {
        return protocol;
    }

    public boolean isTcpTransport() {
        return "TCP".equalsIgnoreCase(protocol);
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

    public boolean hasValidDnsDirectives() {
        return validDnsDirectives;
    }

    public boolean hasTlsDirectives() {
        return hasTlsDirectives;
    }

    public boolean hasConfig() {
        return !isEmpty(ovpnConfig)
                && !isEmpty(remoteHost)
                && remotePort > 0
                && remotePort <= 65535
                && validDnsDirectives;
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
        String host = !isEmpty(hostname) ? hostname : (!isEmpty(remoteHost) ? remoteHost : name);
        String displayIp = !isEmpty(ip) ? ip : (!isEmpty(remoteHost) ? remoteHost : "");
        if (!isEmpty(displayIp) && !displayIp.equalsIgnoreCase(host)) {
            return host + " (" + displayIp + ") • " + protocol;
        }
        return host + " • " + protocol;
    }

    public String getHostOnlyLabel() {
        String host = !isEmpty(hostname) ? hostname : (!isEmpty(remoteHost) ? remoteHost : name);
        return host + " • " + protocol;
    }

    public String getDisplayIp() {
        if (!isEmpty(ip)) {
            return ip;
        }
        return !isEmpty(remoteHost) ? remoteHost : "";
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
        this.protocol = "UDP";
        this.requiresAuth = false;
        this.validDnsDirectives = true;
        this.hasTlsDirectives = false;

        if (isEmpty(config)) {
            return;
        }

        boolean sawCa = false;
        boolean sawTlsClient = false;
        String[] lines = config.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length == 0) {
                continue;
            }
            String directive = parts[0].toLowerCase(Locale.US);
            if ("remote".equals(directive) && remoteHost == null) {
                if (parts.length >= 2 && isValidRemoteHost(parts[1].trim())) {
                    this.remoteHost = parts[1].trim();
                }
                if (parts.length >= 3) {
                    try {
                        int port = Integer.parseInt(parts[2].trim());
                        this.remotePort = (port > 0 && port <= 65535) ? port : -1;
                    } catch (NumberFormatException ignored) {
                        this.remotePort = -1;
                    }
                }
                if (parts.length >= 4) {
                    String inlineProto = parts[3].trim().toLowerCase(Locale.US);
                    if (inlineProto.startsWith("tcp")) {
                        this.protocol = "TCP";
                    } else if (inlineProto.startsWith("udp")) {
                        this.protocol = "UDP";
                    }
                }
            } else if ("proto".equals(directive)) {
                if (parts.length >= 2) {
                    String protoArg = parts[1].trim().toLowerCase(Locale.US);
                    this.protocol = protoArg.startsWith("tcp") ? "TCP" : "UDP";
                }
            } else if ("auth-user-pass".equals(directive)) {
                this.requiresAuth = true;
            } else if ("dhcp-option".equals(directive)) {
                if (parts.length >= 3 && "dns".equalsIgnoreCase(parts[1])) {
                    if (!isValidDnsAddress(parts[2].trim())) {
                        this.validDnsDirectives = false;
                    }
                }
            } else if ("<ca>".equals(directive) || "ca".equals(directive)) {
                sawCa = true;
            } else if ("tls-client".equals(directive) || "remote-cert-tls".equals(directive)
                    || "<tls-auth>".equals(directive) || "<tls-crypt>".equals(directive)
                    || "<cert>".equals(directive)) {
                sawTlsClient = true;
            }
        }
        this.hasTlsDirectives = sawCa || !sawTlsClient;
    }

    public static boolean isValidRemoteHost(String host) {
        if (host == null || host.isEmpty() || host.length() > 253) {
            return false;
        }
        if (host.contains("..") || host.startsWith("-") || host.endsWith("-")) {
            return false;
        }
        return host.matches("^[A-Za-z0-9._:\\-]+$");
    }

    public static boolean isValidIpAddress(String ip) {
        if (ip == null || ip.trim().isEmpty()) {
            return false;
        }
        String trimmed = ip.trim();
        if (IPV4_PATTERN.matcher(trimmed).matches()) {
            return true;
        }
        return trimmed.contains(":") && trimmed.matches("^[0-9A-Fa-f:.]+$");
    }

    public static boolean isValidDnsAddress(String dns) {
        if (dns == null || dns.isEmpty()) {
            return false;
        }
        if (IPV4_PATTERN.matcher(dns).matches()) {
            return true;
        }
        // Accept standard IPv6 DNS addresses containing ':' and hex digits
        return dns.contains(":") && dns.matches("^[0-9A-Fa-f:]+$");
    }
}
