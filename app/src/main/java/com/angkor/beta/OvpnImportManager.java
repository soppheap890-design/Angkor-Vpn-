package com.angkor.beta;

import android.content.Context;
import android.net.Uri;

import java.util.List;

/**
 * Clean scoped-storage manager for importing, validating, listing, renaming, deleting, and
 * selecting `.ovpn` profiles compatible with Android 10–15 without root or broad storage access.
 * Targets logical folder `/storage/emulated/0/AngkorVpn/import/` via Android Storage Access Framework.
 */
public final class OvpnImportManager {

    public static final String IMPORT_FOLDER_PATH = FileManager.IMPORT_FOLDER_DISPLAY_PATH;

    private static OvpnImportManager instance;

    private final FileManager fileManager;
    private final Context appContext;

    private OvpnImportManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.fileManager = FileManager.getInstance(appContext);
    }

    public static synchronized OvpnImportManager getInstance(Context context) {
        if (instance == null) {
            instance = new OvpnImportManager(context);
        }
        return instance;
    }

    public String initializeImportFolder() {
        return fileManager.initializeImportFolder();
    }

    public String getDisplayFolderPath() {
        return fileManager.getDisplayImportFolderPath();
    }

    public boolean hasFolderPermission() {
        return fileManager.hasFolderPermission();
    }

    public boolean grantFolderPermission(Uri treeUri) {
        return fileManager.grantFolderPermission(treeUri);
    }

    public void revokeFolderPermission() {
        fileManager.revokeFolderPermission();
    }

    public String getAllowedFolderName() {
        return fileManager.getAllowedFolderName();
    }

    public FileManager.ImportBatchResult importProfiles(List<Uri> uris) {
        return fileManager.importFromUris(uris);
    }

    public List<ImportedOvpnProfile> getImportedProfiles() {
        return fileManager.scanImportedProfiles();
    }

    public ImportedOvpnProfile getProfileById(String id) {
        return fileManager.getProfileById(id);
    }

    public ImportedOvpnProfile getSelectedProfile() {
        return fileManager.getSelectedImportedProfile();
    }

    public void selectProfile(String profileId) {
        PreferencesManager prefs = PreferencesManager.getInstance(appContext);
        prefs.setSelectedImportedId(profileId);
        prefs.setConnectionMode(PreferencesManager.MODE_IMPORTED);
    }

    public boolean renameProfile(String profileId, String newDisplayName) {
        return fileManager.renameProfile(profileId, newDisplayName);
    }

    public boolean deleteProfile(String profileId) {
        return fileManager.deleteProfile(profileId);
    }

    public FileManager.ValidationResult validateOvpnContent(String ovpnContent) {
        return FileManager.validateOvpnContent(appContext, ovpnContent);
    }
}
