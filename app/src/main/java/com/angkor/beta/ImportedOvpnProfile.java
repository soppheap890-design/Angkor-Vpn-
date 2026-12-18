package com.angkor.beta;

import android.text.TextUtils;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Represents a validated or inspected imported `.ovpn` profile stored by FileManager.
 */
public class ImportedOvpnProfile {

    public enum ValidationStatus {
        VALID,
        MISSING_CERTIFICATES,
        INVALID_OVPN
    }

    private final String id;
    private String fileName;
    private String displayName;
    private String filePath;
    private String ovpnContent;
    private long importTimestampMs;
    private ValidationStatus status;
    private String statusDetail;
    private String remoteHost;
    private int remotePort = 1194;
    private String protocol = "UDP";
    private boolean requiresAuth = false;
    private String username = "";
    private String password = "";

    public ImportedOvpnProfile(
            String id,
            String fileName,
            String displayName,
            String filePath,
            String ovpnContent,
            long importTimestampMs,
            ValidationStatus status,
            String statusDetail) {
        this.id = id;
        this.fileName = fileName;
        this.displayName = displayName;
        this.filePath = filePath;
        this.ovpnContent = ovpnContent;
        this.importTimestampMs = importTimestampMs;
        this.status = status != null ? status : ValidationStatus.INVALID_OVPN;
        this.statusDetail = statusDetail != null ? statusDetail : "";
    }

    public String getId() {
        return id;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getDisplayName() {
        return !TextUtils.isEmpty(displayName) ? displayName : fileName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public String getOvpnConfig() {
        return ovpnContent;
    }

    public void setOvpnContent(String ovpnContent) {
        this.ovpnContent = ovpnContent;
    }

    public long getImportTimestampMs() {
        return importTimestampMs;
    }

    public void setImportTimestampMs(long importTimestampMs) {
        this.importTimestampMs = importTimestampMs;
    }

    public ValidationStatus getStatus() {
        return status;
    }

    public void setStatus(ValidationStatus status) {
        this.status = status;
    }

    public String getStatusDetail() {
        return statusDetail;
    }

    public void setStatusDetail(String statusDetail) {
        this.statusDetail = statusDetail;
    }

    public String getRemoteHost() {
        return remoteHost;
    }

    public void setRemoteHost(String remoteHost) {
        this.remoteHost = remoteHost;
    }

    public int getRemotePort() {
        return remotePort;
    }

    public void setRemotePort(int remotePort) {
        this.remotePort = remotePort;
    }

    public String getProtocol() {
        return protocol;
    }

    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public boolean isRequiresAuth() {
        return requiresAuth;
    }

    public void setRequiresAuth(boolean requiresAuth) {
        this.requiresAuth = requiresAuth;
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

    public boolean isValid() {
        return status == ValidationStatus.VALID;
    }

    public String getFormattedDate() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        return sdf.format(new Date(importTimestampMs > 0L ? importTimestampMs : System.currentTimeMillis()));
    }

    public String getHostSummary() {
        if (TextUtils.isEmpty(remoteHost)) {
            return protocol;
        }
        return remoteHost + ":" + remotePort + " • " + protocol;
    }

    public VpnServer toVpnServer() {
        String title = getDisplayName();
        VpnServer server = new VpnServer("imp_" + id, title, "CUSTOM", "Imported OVPN");
        server.setHostname(!TextUtils.isEmpty(remoteHost) ? remoteHost : fileName);
        server.setCountryName(title);
        server.setCustomImported(true);
        server.setPublicRelay(false);
        server.setOvpnConfig(ovpnContent);
        server.setUsername(username);
        server.setPassword(password);
        server.setAvailable(isValid());
        return server;
    }
}
