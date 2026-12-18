package com.angkor.beta;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;

/**
 * Manages the `/storage/emulated/0/AngkorVpn/import/` folder (plus scoped app-private
 * `AngkorVpn/import` mirror for rootless Android 7–15 compatibility), Storage Access Framework
 * `.ovpn` imports, validation, rename, delete, folder scanning, and temporary file cleanup.
 */
public final class FileManager {

    private static final String TAG = "FileManager";
    public static final String IMPORT_FOLDER_DISPLAY_PATH = "/storage/emulated/0/AngkorVpn/import/";
    private static final String RELATIVE_SUBDIR = "AngkorVpn" + File.separator + "import";
    private static final String MEDIASTORE_RELATIVE_DIR = Environment.DIRECTORY_DOWNLOADS + "/AngkorVpn/import";
    private static final String METADATA_FILE = "imported_profiles.json";
    private static final int MAX_OVPN_SIZE_BYTES = 2 * 1024 * 1024;

    public static final class ImportBatchResult {
        public final List<ImportedOvpnProfile> imported = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();
    }

    public static final class ValidationResult {
        public final ImportedOvpnProfile.ValidationStatus status;
        public final String remoteHost;
        public final int remotePort;
        public final String protocol;
        public final boolean requiresAuth;
        public final String detail;

        ValidationResult(
                ImportedOvpnProfile.ValidationStatus status,
                String remoteHost,
                int remotePort,
                String protocol,
                boolean requiresAuth,
                String detail) {
            this.status = status;
            this.remoteHost = remoteHost;
            this.remotePort = remotePort;
            this.protocol = protocol;
            this.requiresAuth = requiresAuth;
            this.detail = detail;
        }
    }

    private static FileManager instance;

    private final Context appContext;
    private final PreferencesManager prefsManager;

    private FileManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefsManager = PreferencesManager.getInstance(appContext);
    }

    public static synchronized FileManager getInstance(Context context) {
        if (instance == null) {
            instance = new FileManager(context);
        }
        return instance;
    }

    public File getInternalImportDir() {
        return new File(appContext.getFilesDir(), RELATIVE_SUBDIR);
    }

    public File getSharedExternalImportDir() {
        try {
            File ext = Environment.getExternalStorageDirectory();
            if (ext != null) {
                return new File(ext, RELATIVE_SUBDIR);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Initializes the automatic import folder structure on first launch without duplicating
     * existing directories or requiring root/dangerous storage permissions.
     */
    public synchronized String initializeImportFolder() {
        File internalDir = getInternalImportDir();
        if (!internalDir.exists()) {
            internalDir.mkdirs();
        }

        File externalDir = getSharedExternalImportDir();
        if (externalDir != null) {
            try {
                if (!externalDir.exists()) {
                    externalDir.mkdirs();
                }
            } catch (SecurityException ignored) {
            } catch (Exception e) {
                Log.d(TAG, "External import dir creation skipped: " + e.getMessage());
            }
        }

        prefsManager.setImportFolderInitialized(true);
        return getDisplayImportFolderPath();
    }

    public String getDisplayImportFolderPath() {
        String allowedName = getAllowedFolderName();
        if (!TextUtils.isEmpty(allowedName)) {
            return IMPORT_FOLDER_DISPLAY_PATH + " • Allowed: " + allowedName;
        }
        return IMPORT_FOLDER_DISPLAY_PATH;
    }

    /**
     * Checks whether a persisted Storage Access Framework folder permission is currently granted.
     */
    public boolean hasFolderPermission() {
        String treeUriStr = prefsManager.getImportTreeUri();
        if (TextUtils.isEmpty(treeUriStr)) {
            return false;
        }
        try {
            Uri treeUri = Uri.parse(treeUriStr);
            List<UriPermission> persisted = appContext.getContentResolver().getPersistedUriPermissions();
            if (persisted != null) {
                for (UriPermission perm : persisted) {
                    if (perm != null && treeUri.equals(perm.getUri()) && perm.isReadPermission()) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Persists SAF folder access permission granted via Android's OpenDocumentTree system prompt.
     */
    public boolean grantFolderPermission(Uri treeUri) {
        if (treeUri == null) {
            return false;
        }
        boolean persisted = false;
        try {
            appContext.getContentResolver().takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            );
            persisted = true;
        } catch (SecurityException | UnsupportedOperationException writeUnsupported) {
            try {
                appContext.getContentResolver().takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                );
                persisted = true;
            } catch (Exception ignored) {
            }
        } catch (Exception ignored) {
        }
        prefsManager.setImportTreeUri(treeUri.toString());
        return persisted || !TextUtils.isEmpty(prefsManager.getImportTreeUri());
    }

    /**
     * Releases any persisted SAF folder permission and clears the linked folder URI.
     */
    public void revokeFolderPermission() {
        String treeUriStr = prefsManager.getImportTreeUri();
        if (!TextUtils.isEmpty(treeUriStr)) {
            try {
                Uri treeUri = Uri.parse(treeUriStr);
                appContext.getContentResolver().releasePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                );
            } catch (Exception ignored) {
                try {
                    appContext.getContentResolver().releasePersistableUriPermission(
                            Uri.parse(treeUriStr),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                    );
                } catch (Exception ignoredInner) {
                }
            }
        }
        prefsManager.setImportTreeUri("");
    }

    public String getAllowedFolderName() {
        if (!hasFolderPermission()) {
            return "";
        }
        String customUri = prefsManager.getImportTreeUri();
        try {
            Uri treeUri = Uri.parse(customUri);
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            if (!TextUtils.isEmpty(treeDocId)) {
                int colon = treeDocId.indexOf(':');
                String clean = colon >= 0 && colon + 1 < treeDocId.length()
                        ? treeDocId.substring(colon + 1)
                        : treeDocId;
                return clean.isEmpty() ? treeDocId : clean;
            }
        } catch (Exception ignored) {
        }
        return customUri;
    }

    public Uri getSuggestedInitialFolderUri() {
        String existing = prefsManager.getImportTreeUri();
        if (!TextUtils.isEmpty(existing)) {
            try {
                return Uri.parse(existing);
            } catch (Exception ignored) {
            }
        }
        try {
            return DocumentsContract.buildRootUri("com.android.externalstorage.documents", "primary");
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Imports one or more `.ovpn` files selected through Storage Access Framework.
     */
    public synchronized ImportBatchResult importFromUris(List<Uri> uris) {
        initializeImportFolder();
        ImportBatchResult batch = new ImportBatchResult();
        if (uris == null || uris.isEmpty()) {
            return batch;
        }

        Map<String, ImportedOvpnProfile> catalog = loadMetadataMapLocked();
        for (Uri uri : uris) {
            if (uri == null) {
                continue;
            }
            String fileName = resolveFileName(uri);
            if (!hasOvpnExtension(fileName)) {
                batch.errors.add(fileName + ": " + appContext.getString(R.string.err_invalid_ovpn_file));
                continue;
            }

            String content;
            try {
                content = readUriText(uri);
            } catch (Exception e) {
                Log.e(TAG, "Failed reading SAF URI: " + uri, e);
                batch.errors.add(fileName + ": " + appContext.getString(R.string.err_storage_unavailable));
                continue;
            }

            ValidationResult validation = validateOvpnContent(appContext, content);
            ImportedOvpnProfile profile = saveOrUpdateProfileLocked(
                    catalog,
                    fileName,
                    stripOvpnExtension(fileName),
                    content,
                    validation,
                    true
            );
            if (profile != null) {
                batch.imported.add(profile);
                if (!profile.isValid()) {
                    batch.errors.add(fileName + ": " + profile.getStatusDetail());
                }
            } else {
                batch.errors.add(fileName + ": " + appContext.getString(R.string.err_storage_unavailable));
            }
        }

        saveMetadataMapLocked(catalog);
        return batch;
    }

    /**
     * Scans accessible import locations (app-private AngkorVpn/import, `/storage/emulated/0/AngkorVpn/import/`,
     * and optional user-selected SAF tree URI) for `.ovpn` files, validates all entries, and avoids duplicates.
     */
    public synchronized List<ImportedOvpnProfile> scanImportedProfiles() {
        initializeImportFolder();
        Map<String, ImportedOvpnProfile> catalog = loadMetadataMapLocked();
        boolean changed = false;

        // 1. Scan internal import directory for manually placed or previously saved .ovpn files
        File internalDir = getInternalImportDir();
        if (internalDir.exists() && internalDir.isDirectory()) {
            File[] files = internalDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile() && hasOvpnExtension(f.getName())) {
                        ImportedOvpnProfile existing = findByFileName(catalog, f.getName());
                        if (existing == null) {
                            try {
                                String content = readFileText(f);
                                ValidationResult validation = validateOvpnContent(appContext, content);
                                String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                                ImportedOvpnProfile p = new ImportedOvpnProfile(
                                        id,
                                        f.getName(),
                                        stripOvpnExtension(f.getName()),
                                        f.getAbsolutePath(),
                                        content,
                                        f.lastModified() > 0L ? f.lastModified() : System.currentTimeMillis(),
                                        validation.status,
                                        validation.detail
                                );
                                applyValidationMeta(p, validation);
                                catalog.put(id, p);
                                changed = true;
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
            }
        }

        // 2. Scan shared /storage/emulated/0/AngkorVpn/import/ if OS grants read access
        File externalDir = getSharedExternalImportDir();
        if (externalDir != null && externalDir.exists() && externalDir.isDirectory() && externalDir.canRead()) {
            File[] extFiles = externalDir.listFiles();
            if (extFiles != null) {
                for (File f : extFiles) {
                    if (f.isFile() && hasOvpnExtension(f.getName())) {
                        try {
                            String content = readFileText(f);
                            if (findByFileName(catalog, f.getName()) == null) {
                                ValidationResult validation = validateOvpnContent(appContext, content);
                                saveOrUpdateProfileLocked(
                                        catalog,
                                        f.getName(),
                                        stripOvpnExtension(f.getName()),
                                        content,
                                        validation,
                                        false
                                );
                                changed = true;
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        }

        // 3. Scan persisted SAF tree folder if user granted Allow Folder permission
        String treeUriStr = prefsManager.getImportTreeUri();
        if (!TextUtils.isEmpty(treeUriStr)) {
            try {
                Uri treeUri = Uri.parse(treeUriStr);
                String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
                Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);
                String[] projection = new String[]{
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                };
                try (Cursor cursor = appContext.getContentResolver().query(childrenUri, projection, null, null, null)) {
                    if (cursor != null) {
                        while (cursor.moveToNext()) {
                            String docId = cursor.getString(0);
                            String name = cursor.getString(1);
                            String mime = cursor.getString(2);
                            if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)
                                    && hasOvpnExtension(name)) {
                                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                                String content = readUriText(docUri);
                                ImportedOvpnProfile existing = findByFileName(catalog, name);
                                ValidationResult validation = validateOvpnContent(appContext, content);
                                if (existing == null) {
                                    saveOrUpdateProfileLocked(
                                            catalog,
                                            name,
                                            stripOvpnExtension(name),
                                            content,
                                            validation,
                                            false
                                    );
                                    changed = true;
                                } else if (!TextUtils.equals(existing.getOvpnConfig(), content)) {
                                    existing.setOvpnContent(content);
                                    existing.setStatus(validation.status);
                                    existing.setStatusDetail(validation.detail);
                                    applyValidationMeta(existing, validation);
                                    changed = true;
                                }
                            }
                        }
                    }
                }
            } catch (SecurityException secEx) {
                Log.w(TAG, "Folder permission revoked by system: " + secEx.getMessage());
                prefsManager.setImportTreeUri("");
            } catch (Exception e) {
                Log.d(TAG, "SAF tree scan skipped: " + e.getMessage());
            }
        }

        // 4. Refresh content & validation status from stored files
        List<String> missingIds = new ArrayList<>();
        for (ImportedOvpnProfile profile : catalog.values()) {
            File storedFile = resolveStoredFile(profile);
            if (storedFile != null && storedFile.exists()) {
                try {
                    String diskContent = readFileText(storedFile);
                    profile.setOvpnContent(diskContent);
                    profile.setFilePath(storedFile.getAbsolutePath());
                } catch (Exception ignored) {
                }
            }
            if (TextUtils.isEmpty(profile.getOvpnConfig())) {
                missingIds.add(profile.getId());
                continue;
            }
            ValidationResult revalidated = validateOvpnContent(appContext, profile.getOvpnConfig());
            profile.setStatus(revalidated.status);
            profile.setStatusDetail(revalidated.detail);
            applyValidationMeta(profile, revalidated);
        }
        for (String id : missingIds) {
            catalog.remove(id);
            changed = true;
        }

        if (changed) {
            saveMetadataMapLocked(catalog);
        }

        List<ImportedOvpnProfile> result = new ArrayList<>(catalog.values());
        Collections.sort(result, (a, b) -> Long.compare(b.getImportTimestampMs(), a.getImportTimestampMs()));
        return result;
    }

    public synchronized ImportedOvpnProfile getProfileById(String id) {
        if (TextUtils.isEmpty(id)) {
            return null;
        }
        for (ImportedOvpnProfile profile : scanImportedProfiles()) {
            if (id.equals(profile.getId()) || ("imp_" + profile.getId()).equals(id)) {
                return profile;
            }
        }
        return null;
    }

    public synchronized ImportedOvpnProfile getSelectedImportedProfile() {
        String selectedId = prefsManager.getSelectedImportedId();
        if (!TextUtils.isEmpty(selectedId)) {
            ImportedOvpnProfile exact = getProfileById(selectedId);
            if (exact != null) {
                return exact;
            }
        }
        List<ImportedOvpnProfile> all = scanImportedProfiles();
        for (ImportedOvpnProfile profile : all) {
            if (profile.isValid()) {
                return profile;
            }
        }
        return all.isEmpty() ? null : all.get(0);
    }

    public synchronized boolean renameProfile(String profileId, String newDisplayName) {
        if (TextUtils.isEmpty(profileId) || TextUtils.isEmpty(newDisplayName)) {
            return false;
        }
        String sanitizedDisplay = sanitizeFileBase(newDisplayName);
        if (sanitizedDisplay.isEmpty()) {
            return false;
        }

        Map<String, ImportedOvpnProfile> catalog = loadMetadataMapLocked();
        ImportedOvpnProfile profile = catalog.get(profileId);
        if (profile == null) {
            return false;
        }

        String targetFileName = ensureUniqueFileName(sanitizedDisplay + ".ovpn", profile.getId(), catalog);
        File oldFile = resolveStoredFile(profile);
        File newFile = new File(getInternalImportDir(), targetFileName);
        if (oldFile != null && oldFile.exists() && !oldFile.getAbsolutePath().equals(newFile.getAbsolutePath())) {
            if (!oldFile.renameTo(newFile)) {
                try {
                    writeFileText(newFile, profile.getOvpnConfig());
                    oldFile.delete();
                } catch (Exception e) {
                    return false;
                }
            }
        }

        profile.setDisplayName(sanitizedDisplay);
        profile.setFileName(targetFileName);
        profile.setFilePath(newFile.getAbsolutePath());
        saveMetadataMapLocked(catalog);
        return true;
    }

    public synchronized boolean deleteProfile(String profileId) {
        if (TextUtils.isEmpty(profileId)) {
            return false;
        }
        Map<String, ImportedOvpnProfile> catalog = loadMetadataMapLocked();
        ImportedOvpnProfile removed = catalog.remove(profileId);
        if (removed == null) {
            return false;
        }

        File storedFile = resolveStoredFile(removed);
        if (storedFile != null && storedFile.exists()) {
            storedFile.delete();
        }
        File extDir = getSharedExternalImportDir();
        if (extDir != null && !TextUtils.isEmpty(removed.getFileName())) {
            try {
                File extFile = new File(extDir, removed.getFileName());
                if (extFile.exists() && extFile.canWrite()) {
                    extFile.delete();
                }
            } catch (Exception ignored) {
            }
        }

        saveMetadataMapLocked(catalog);
        if (profileId.equals(prefsManager.getSelectedImportedId())) {
            prefsManager.setSelectedImportedId("");
            if (PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())) {
                prefsManager.setConnectionMode(PreferencesManager.MODE_FREE);
            }
        }
        return true;
    }

    /**
     * Updates stored credentials for an imported profile requiring auth-user-pass.
     */
    public synchronized boolean updateProfileCredentials(String profileId, String username, String password) {
        Map<String, ImportedOvpnProfile> catalog = loadMetadataMapLocked();
        ImportedOvpnProfile profile = catalog.get(profileId);
        if (profile == null) {
            return false;
        }
        profile.setUsername(username != null ? username.trim() : "");
        profile.setPassword(password != null ? password : "");
        saveMetadataMapLocked(catalog);
        return true;
    }

    /**
     * Clears cached OpenVPN log/temp files and cached VPN Gate relay index without deleting
     * user settings or imported `.ovpn` profiles.
     */
    public synchronized int clearTemporaryFiles() {
        int removedCount = 0;
        File cacheDir = appContext.getCacheDir();
        if (cacheDir != null && cacheDir.exists()) {
            removedCount += deleteDirectoryContents(cacheDir);
        }
        File externalCache = appContext.getExternalCacheDir();
        if (externalCache != null && externalCache.exists()) {
            removedCount += deleteDirectoryContents(externalCache);
        }
        SecureConfigStore configStore = new SecureConfigStore(appContext);
        configStore.clearAll();
        FreeServerManager.getInstance(appContext).clearCachedServerState();
        return removedCount;
    }

    private static int deleteDirectoryContents(File dir) {
        if (dir == null || !dir.exists()) {
            return 0;
        }
        int deleted = 0;
        File[] children = dir.listFiles();
        if (children == null) {
            return 0;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                deleted += deleteDirectoryContents(child);
                if (child.delete()) {
                    deleted++;
                }
            } else if (child.delete()) {
                deleted++;
            }
        }
        return deleted;
    }

    /**
     * Thoroughly validates an `.ovpn` configuration string, distinguishing missing external
     * certificates/keys from syntax errors or invalid directives.
     */
    public static ValidationResult validateOvpnContent(Context context, String ovpnContent) {
        if (ovpnContent == null || ovpnContent.trim().isEmpty()) {
            return new ValidationResult(
                    ImportedOvpnProfile.ValidationStatus.INVALID_OVPN,
                    null,
                    1194,
                    "UDP",
                    false,
                    context.getString(R.string.err_invalid_ovpn_file)
            );
        }

        boolean sawInlineCa = false;
        boolean sawInlineCert = false;
        boolean sawInlineKey = false;
        boolean sawInlineTlsAuth = false;
        boolean referencesExternalCertFile = false;
        boolean requiresTlsCa = false;
        boolean hasValidRemote = false;
        String remoteHost = null;
        int remotePort = 1194;
        String protocol = "UDP";
        boolean requiresAuth = false;
        boolean badDns = false;

        String[] lines = ovpnContent.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue;
            }
            String lower = line.toLowerCase(Locale.US);
            if (lower.startsWith("remote ") && remoteHost == null) {
                String[] parts = line.split("\\s+");
                if (parts.length >= 2 && VpnServer.isValidRemoteHost(parts[1].trim())) {
                    remoteHost = parts[1].trim();
                    hasValidRemote = true;
                }
                if (parts.length >= 3) {
                    try {
                        int port = Integer.parseInt(parts[2].trim());
                        if (port > 0 && port <= 65535) {
                            remotePort = port;
                        } else {
                            hasValidRemote = false;
                        }
                    } catch (NumberFormatException e) {
                        hasValidRemote = false;
                    }
                }
                if (parts.length >= 4 && parts[3].trim().toLowerCase(Locale.US).startsWith("tcp")) {
                    protocol = "TCP";
                }
            } else if (lower.startsWith("proto ")) {
                String[] parts = line.split("\\s+");
                if (parts.length >= 2 && parts[1].trim().toLowerCase(Locale.US).startsWith("tcp")) {
                    protocol = "TCP";
                }
            } else if (lower.equals("auth-user-pass") || lower.startsWith("auth-user-pass ")) {
                requiresAuth = true;
            } else if (lower.startsWith("dhcp-option ")) {
                String[] parts = line.split("\\s+");
                if (parts.length >= 3 && "dns".equalsIgnoreCase(parts[1]) && !VpnServer.isValidDnsAddress(parts[2].trim())) {
                    badDns = true;
                }
            } else if (lower.equals("<ca>")) {
                sawInlineCa = true;
            } else if (lower.equals("<cert>")) {
                sawInlineCert = true;
            } else if (lower.equals("<key>")) {
                sawInlineKey = true;
            } else if (lower.equals("<tls-auth>") || lower.equals("<tls-crypt>")) {
                sawInlineTlsAuth = true;
            } else if (lower.equals("tls-client") || lower.startsWith("remote-cert-tls")) {
                requiresTlsCa = true;
            } else if (lower.startsWith("ca ")
                    || lower.startsWith("cert ")
                    || lower.startsWith("key ")
                    || lower.startsWith("pkcs12 ")
                    || lower.startsWith("tls-auth ")
                    || lower.startsWith("tls-crypt ")) {
                if (!lower.contains("[[inline]]")) {
                    referencesExternalCertFile = true;
                }
            }
        }

        if (badDns || !hasValidRemote) {
            return new ValidationResult(
                    ImportedOvpnProfile.ValidationStatus.INVALID_OVPN,
                    remoteHost,
                    remotePort,
                    protocol,
                    requiresAuth,
                    context.getString(R.string.err_invalid_ovpn_file)
            );
        }

        boolean missingInlineForTls = requiresTlsCa && !sawInlineCa;
        boolean emptyCaBlock = sawInlineCa && !containsBetween(ovpnContent, "<ca>", "</ca>");
        boolean emptyCertBlock = sawInlineCert && !containsBetween(ovpnContent, "<cert>", "</cert>");
        boolean emptyKeyBlock = sawInlineKey && !containsBetween(ovpnContent, "<key>", "</key>");
        boolean emptyTlsBlock = sawInlineTlsAuth
                && !containsBetween(ovpnContent, "<tls-auth>", "</tls-auth>")
                && !containsBetween(ovpnContent, "<tls-crypt>", "</tls-crypt>");

        if (referencesExternalCertFile || missingInlineForTls || emptyCaBlock || emptyCertBlock || emptyKeyBlock || emptyTlsBlock) {
            return new ValidationResult(
                    ImportedOvpnProfile.ValidationStatus.MISSING_CERTIFICATES,
                    remoteHost,
                    remotePort,
                    protocol,
                    requiresAuth,
                    context.getString(R.string.err_missing_certificates)
            );
        }

        try {
            ConfigParser parser = new ConfigParser();
            parser.parseConfig(new StringReader(ovpnContent));
            VpnProfile profile = parser.convertProfile();
            if (profile == null) {
                return new ValidationResult(
                        ImportedOvpnProfile.ValidationStatus.INVALID_OVPN,
                        remoteHost,
                        remotePort,
                        protocol,
                        requiresAuth,
                        context.getString(R.string.err_invalid_ovpn_file)
                );
            }
            int errRes = profile.checkProfile(context, false);
            if (errRes != de.blinkt.openvpn.R.string.no_error_found) {
                if (errRes == de.blinkt.openvpn.R.string.no_ca_cert_selected
                        || errRes == de.blinkt.openvpn.R.string.no_keystore_cert_selected) {
                    return new ValidationResult(
                            ImportedOvpnProfile.ValidationStatus.MISSING_CERTIFICATES,
                            remoteHost,
                            remotePort,
                            protocol,
                            requiresAuth,
                            context.getString(R.string.err_missing_certificates)
                    );
                }
                return new ValidationResult(
                        ImportedOvpnProfile.ValidationStatus.INVALID_OVPN,
                        remoteHost,
                        remotePort,
                        protocol,
                        requiresAuth,
                        context.getString(R.string.err_invalid_ovpn_file)
                );
            }
        } catch (Exception e) {
            return new ValidationResult(
                    ImportedOvpnProfile.ValidationStatus.INVALID_OVPN,
                    remoteHost,
                    remotePort,
                    protocol,
                    requiresAuth,
                    context.getString(R.string.err_invalid_ovpn_file)
            );
        }

        return new ValidationResult(
                ImportedOvpnProfile.ValidationStatus.VALID,
                remoteHost,
                remotePort,
                protocol,
                requiresAuth,
                context.getString(R.string.import_status_valid)
        );
    }

    private static boolean containsBetween(String content, String startTag, String endTag) {
        String lower = content.toLowerCase(Locale.US);
        int s = lower.indexOf(startTag.toLowerCase(Locale.US));
        int e = lower.indexOf(endTag.toLowerCase(Locale.US));
        if (s < 0 || e <= s) {
            return false;
        }
        String inner = content.substring(s + startTag.length(), e).trim();
        return !inner.isEmpty();
    }

    private ImportedOvpnProfile saveOrUpdateProfileLocked(
            Map<String, ImportedOvpnProfile> catalog,
            String rawFileName,
            String displayName,
            String ovpnContent,
            ValidationResult validation,
            boolean copyToSharedFolder) {
        String sanitizedFile = sanitizeFileName(rawFileName);
        ImportedOvpnProfile existing = findByFileName(catalog, sanitizedFile);
        if (existing != null && ovpnContent.equals(existing.getOvpnConfig())) {
            existing.setStatus(validation.status);
            existing.setStatusDetail(validation.detail);
            applyValidationMeta(existing, validation);
            return existing;
        }

        String id = existing != null
                ? existing.getId()
                : UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String finalFileName = existing != null
                ? existing.getFileName()
                : ensureUniqueFileName(sanitizedFile, id, catalog);

        File destFile = new File(getInternalImportDir(), finalFileName);
        try {
            writeFileText(destFile, ovpnContent);
        } catch (Exception e) {
            Log.e(TAG, "Failed writing imported profile to internal storage", e);
            return null;
        }

        if (copyToSharedFolder) {
            mirrorToPublicImportFolder(finalFileName, ovpnContent);
        }

        ImportedOvpnProfile profile = new ImportedOvpnProfile(
                id,
                finalFileName,
                !TextUtils.isEmpty(displayName) ? displayName : stripOvpnExtension(finalFileName),
                destFile.getAbsolutePath(),
                ovpnContent,
                System.currentTimeMillis(),
                validation.status,
                validation.detail
        );
        applyValidationMeta(profile, validation);
        catalog.put(id, profile);
        return profile;
    }

    private void mirrorToPublicImportFolder(String fileName, String content) {
        File extDir = getSharedExternalImportDir();
        if (extDir != null) {
            try {
                if (!extDir.exists()) {
                    extDir.mkdirs();
                }
                if (extDir.exists() && extDir.canWrite()) {
                    writeFileText(new File(extDir, fileName), content);
                    return;
                }
            } catch (Exception ignored) {
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentResolver resolver = appContext.getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "application/x-openvpn-profile");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, MEDIASTORE_RELATIVE_DIR);
                Uri outUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (outUri != null) {
                    try (OutputStream os = resolver.openOutputStream(outUri)) {
                        if (os != null) {
                            os.write(content.getBytes(StandardCharsets.UTF_8));
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static void applyValidationMeta(ImportedOvpnProfile profile, ValidationResult validation) {
        profile.setRemoteHost(validation.remoteHost);
        profile.setRemotePort(validation.remotePort);
        profile.setProtocol(validation.protocol);
        profile.setRequiresAuth(validation.requiresAuth);
    }

    private ImportedOvpnProfile findByFileName(Map<String, ImportedOvpnProfile> catalog, String fileName) {
        if (TextUtils.isEmpty(fileName)) {
            return null;
        }
        for (ImportedOvpnProfile profile : catalog.values()) {
            if (fileName.equalsIgnoreCase(profile.getFileName())) {
                return profile;
            }
        }
        return null;
    }

    private static String ensureUniqueFileName(
            String desiredName,
            String selfId,
            Map<String, ImportedOvpnProfile> catalog) {
        String candidate = desiredName;
        int suffix = 1;
        while (true) {
            boolean collision = false;
            for (ImportedOvpnProfile existing : catalog.values()) {
                if (!existing.getId().equals(selfId) && candidate.equalsIgnoreCase(existing.getFileName())) {
                    collision = true;
                    break;
                }
            }
            if (!collision) {
                return candidate;
            }
            candidate = stripOvpnExtension(desiredName) + "_" + suffix + ".ovpn";
            suffix++;
        }
    }

    private File resolveStoredFile(ImportedOvpnProfile profile) {
        if (!TextUtils.isEmpty(profile.getFilePath())) {
            return new File(profile.getFilePath());
        }
        if (!TextUtils.isEmpty(profile.getFileName())) {
            return new File(getInternalImportDir(), profile.getFileName());
        }
        return null;
    }

    private Map<String, ImportedOvpnProfile> loadMetadataMapLocked() {
        Map<String, ImportedOvpnProfile> map = new LinkedHashMap<>();
        File metaFile = new File(getInternalImportDir(), METADATA_FILE);
        if (!metaFile.exists()) {
            return map;
        }
        try {
            String json = readFileText(metaFile);
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                String id = obj.getString("id");
                String fileName = obj.optString("fileName", id + ".ovpn");
                String displayName = obj.optString("displayName", stripOvpnExtension(fileName));
                String filePath = obj.optString("filePath", new File(getInternalImportDir(), fileName).getAbsolutePath());
                String content = obj.optString("ovpnContent", "");
                long ts = obj.optLong("importTimestampMs", System.currentTimeMillis());
                String statusStr = obj.optString("status", ImportedOvpnProfile.ValidationStatus.VALID.name());
                ImportedOvpnProfile.ValidationStatus status;
                try {
                    status = ImportedOvpnProfile.ValidationStatus.valueOf(statusStr);
                } catch (IllegalArgumentException e) {
                    status = ImportedOvpnProfile.ValidationStatus.INVALID_OVPN;
                }
                String detail = obj.optString("statusDetail", "");
                ImportedOvpnProfile p = new ImportedOvpnProfile(
                        id, fileName, displayName, filePath, content, ts, status, detail
                );
                p.setRemoteHost(obj.optString("remoteHost", null));
                p.setRemotePort(obj.optInt("remotePort", 1194));
                p.setProtocol(obj.optString("protocol", "UDP"));
                p.setRequiresAuth(obj.optBoolean("requiresAuth", false));
                p.setUsername(obj.optString("username", ""));
                p.setPassword(obj.optString("password", ""));
                map.put(id, p);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed loading imported profiles metadata: " + e.getMessage());
        }
        return map;
    }

    private void saveMetadataMapLocked(Map<String, ImportedOvpnProfile> catalog) {
        JSONArray array = new JSONArray();
        for (ImportedOvpnProfile p : catalog.values()) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", p.getId());
                obj.put("fileName", p.getFileName());
                obj.put("displayName", p.getDisplayName());
                obj.put("filePath", p.getFilePath() != null ? p.getFilePath() : "");
                obj.put("ovpnContent", p.getOvpnConfig() != null ? p.getOvpnConfig() : "");
                obj.put("importTimestampMs", p.getImportTimestampMs());
                obj.put("status", p.getStatus().name());
                obj.put("statusDetail", p.getStatusDetail() != null ? p.getStatusDetail() : "");
                obj.put("remoteHost", p.getRemoteHost() != null ? p.getRemoteHost() : "");
                obj.put("remotePort", p.getRemotePort());
                obj.put("protocol", p.getProtocol());
                obj.put("requiresAuth", p.isRequiresAuth());
                obj.put("username", p.getUsername() != null ? p.getUsername() : "");
                obj.put("password", p.getPassword() != null ? p.getPassword() : "");
                array.put(obj);
            } catch (Exception ignored) {
            }
        }
        try {
            File metaFile = new File(getInternalImportDir(), METADATA_FILE);
            writeFileText(metaFile, array.toString());
        } catch (Exception e) {
            Log.e(TAG, "Failed saving imported profiles metadata", e);
        }
    }

    private String resolveFileName(Uri uri) {
        String name = null;
        if ("content".equalsIgnoreCase(uri.getScheme())) {
            try (Cursor cursor = appContext.getContentResolver().query(
                    uri,
                    new String[]{OpenableColumns.DISPLAY_NAME},
                    null,
                    null,
                    null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) {
                        name = cursor.getString(idx);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (TextUtils.isEmpty(name)) {
            String path = uri.getLastPathSegment();
            if (!TextUtils.isEmpty(path)) {
                int slash = path.lastIndexOf('/');
                name = slash >= 0 ? path.substring(slash + 1) : path;
            }
        }
        return !TextUtils.isEmpty(name) ? name : "profile.ovpn";
    }

    private String readUriText(Uri uri) throws Exception {
        try (InputStream is = appContext.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                throw new IllegalStateException("Storage stream unavailable");
            }
            return readStreamUtf8(is);
        }
    }

    private static String readFileText(File file) throws Exception {
        try (InputStream is = new FileInputStream(file)) {
            return readStreamUtf8(is);
        }
    }

    private static void writeFileText(File file, String content) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (FileOutputStream fos = new FileOutputStream(file, false)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String readStreamUtf8(InputStream is) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int read;
        int total = 0;
        while ((read = is.read(buf)) != -1) {
            total += read;
            if (total > MAX_OVPN_SIZE_BYTES) {
                throw new IllegalStateException("OVPN file exceeds maximum allowed size");
            }
            out.write(buf, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    public static boolean hasOvpnExtension(String fileName) {
        return fileName != null && fileName.trim().toLowerCase(Locale.US).endsWith(".ovpn");
    }

    public static String stripOvpnExtension(String fileName) {
        if (fileName == null) {
            return "";
        }
        String trimmed = fileName.trim();
        if (trimmed.toLowerCase(Locale.US).endsWith(".ovpn")) {
            return trimmed.substring(0, trimmed.length() - 5);
        }
        return trimmed;
    }

    private static String sanitizeFileBase(String raw) {
        if (raw == null) {
            return "";
        }
        String base = stripOvpnExtension(raw).replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return base.length() > 64 ? base.substring(0, 64) : base;
    }

    private static String sanitizeFileName(String raw) {
        String base = sanitizeFileBase(raw);
        if (base.isEmpty()) {
            base = "imported_profile";
        }
        return base + ".ovpn";
    }
}
