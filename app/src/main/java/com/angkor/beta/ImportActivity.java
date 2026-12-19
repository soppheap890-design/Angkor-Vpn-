package com.angkor.beta;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

/**
 * Screen for importing single or multiple `.ovpn` files via Android Storage Access Framework,
 * scanning the automatic `AngkorVpn/import` folder without root access, and managing/connecting
 * imported OpenVPN configurations.
 */
public class ImportActivity extends AppCompatActivity implements ImportedProfileAdapter.OnImportedProfileListener {

    private FileManager fileManager;
    private PreferencesManager prefsManager;
    private OpenVpnManager openVpnManager;
    private ConnectionMonitor connectionMonitor;

    private TextView tvFolderPath;
    private TextView tvFolderPermissionStatus;
    private MaterialButton btnAllowFolder;
    private TextView tvEmpty;
    private ImportedProfileAdapter adapter;
    private ImportedOvpnProfile pendingConnectProfile;

    private final ActivityResultLauncher<String[]> openMultiOvpnLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
                if (uris == null || uris.isEmpty()) {
                    return;
                }
                FileManager.ImportBatchResult batch = fileManager.importFromUris(uris);
                refreshImportedList();
                if (!batch.imported.isEmpty()) {
                    ImportedOvpnProfile first = batch.imported.get(0);
                    if (first.isValid()) {
                        prefsManager.setSelectedImportedId(first.getId());
                        prefsManager.setConnectionMode(PreferencesManager.MODE_IMPORTED);
                    }
                    Toast.makeText(
                            this,
                            getString(R.string.msg_import_success_count, batch.imported.size()),
                            Toast.LENGTH_SHORT
                    ).show();
                }
                if (!batch.errors.isEmpty()) {
                    Toast.makeText(this, batch.errors.get(0), Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<Uri> openFolderTreeLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), treeUri -> {
                if (treeUri == null) {
                    Toast.makeText(this, R.string.msg_folder_permission_denied, Toast.LENGTH_SHORT).show();
                    return;
                }
                fileManager.grantFolderPermission(treeUri);
                refreshFolderPermissionUi();
                refreshImportedList();
                String folderName = fileManager.getAllowedFolderName();
                Toast.makeText(
                        this,
                        getString(R.string.msg_folder_permission_granted,
                                TextUtils.isEmpty(folderName) ? treeUri.toString() : folderName),
                        Toast.LENGTH_SHORT
                ).show();
            });

    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && pendingConnectProfile != null) {
                    launchConnection(pendingConnectProfile);
                } else {
                    Toast.makeText(this, R.string.err_vpn_permission_denied, Toast.LENGTH_LONG).show();
                }
                pendingConnectProfile = null;
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_import);

        fileManager = FileManager.getInstance(this);
        prefsManager = PreferencesManager.getInstance(this);
        openVpnManager = OpenVpnManager.getInstance(this);
        connectionMonitor = ConnectionMonitor.getInstance(this);

        fileManager.initializeImportFolder();
        bindViews();
        applyInsets();
        BottomNavHelper.setup(this, BottomNavHelper.Tab.IMPORT);
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFolderPermissionUi();
        refreshImportedList();
    }

    private void bindViews() {
        tvFolderPath = findViewById(R.id.tv_import_folder_path);
        tvFolderPermissionStatus = findViewById(R.id.tv_folder_permission_status);
        btnAllowFolder = findViewById(R.id.btn_link_saf_folder);
        tvEmpty = findViewById(R.id.tv_imported_empty);
        refreshFolderPermissionUi();

        RecyclerView recycler = findViewById(R.id.recycler_imported_ovpn);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ImportedProfileAdapter(this);
        recycler.setAdapter(adapter);
    }

    private void refreshFolderPermissionUi() {
        tvFolderPath.setText(fileManager.getDisplayImportFolderPath());
        if (fileManager.hasFolderPermission()) {
            String folderName = fileManager.getAllowedFolderName();
            tvFolderPermissionStatus.setText(getString(R.string.folder_permission_status_allowed, folderName));
            tvFolderPermissionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
            btnAllowFolder.setText(R.string.btn_folder_allowed);
        } else {
            tvFolderPermissionStatus.setText(R.string.folder_permission_status_needed);
            tvFolderPermissionStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_text_secondary));
            btnAllowFolder.setText(R.string.btn_allow_folder);
        }
    }

    private void applyInsets() {
        View container = findViewById(R.id.import_content_container);
        final View bottomNav = findViewById(R.id.bottom_nav_bar);
        final int l = container.getPaddingLeft();
        final int t = container.getPaddingTop();
        final int r = container.getPaddingRight();
        final int b = container.getPaddingBottom();
        final int nl = bottomNav != null ? bottomNav.getPaddingLeft() : 0;
        final int nt = bottomNav != null ? bottomNav.getPaddingTop() : 0;
        final int nr = bottomNav != null ? bottomNav.getPaddingRight() : 0;
        final int nb = bottomNav != null ? bottomNav.getPaddingBottom() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_import), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            container.setPadding(l + bars.left, t + bars.top, r + bars.right, b);
            if (bottomNav != null) {
                bottomNav.setPadding(nl + bars.left, nt, nr + bars.right, nb + bars.bottom);
            }
            return insets;
        });
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_import).setOnClickListener(v -> finish());

        findViewById(R.id.btn_scan_import_folder).setOnClickListener(v -> {
            refreshImportedList();
            Toast.makeText(this, R.string.msg_folder_scanned, Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.btn_import_ovpn_files).setOnClickListener(v ->
                openMultiOvpnLauncher.launch(new String[]{
                        "*/*",
                        "application/x-openvpn-profile",
                        "application/octet-stream",
                        "text/plain"
                }));

        btnAllowFolder.setOnClickListener(v -> handleAllowFolderClick());
    }

    private void handleAllowFolderClick() {
        if (fileManager.hasFolderPermission()) {
            String allowedName = fileManager.getAllowedFolderName();
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dialog_manage_folder_title)
                    .setMessage(getString(R.string.dialog_manage_folder_message, allowedName))
                    .setPositiveButton(R.string.btn_change_folder, (dialog, which) ->
                            openFolderTreeLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                    .setNeutralButton(R.string.btn_revoke_folder, (dialog, which) -> {
                        fileManager.revokeFolderPermission();
                        refreshFolderPermissionUi();
                        refreshImportedList();
                        Toast.makeText(this, R.string.msg_folder_permission_revoked, Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(R.string.btn_close, null)
                    .show();
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dialog_allow_folder_title)
                    .setMessage(R.string.dialog_allow_folder_message)
                    .setPositiveButton(R.string.btn_allow, (dialog, which) ->
                            openFolderTreeLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                    .setNegativeButton(R.string.action_cancel_dialog, null)
                    .show();
        }
    }

    private void refreshImportedList() {
        List<ImportedOvpnProfile> list = fileManager.scanImportedProfiles();
        boolean connected = openVpnManager.getCurrentState() == OpenVpnManager.VpnState.CONNECTED;
        adapter.submitList(
                list,
                prefsManager.getSelectedImportedId(),
                openVpnManager.getActiveServerId(),
                connected
        );
        tvEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onSelectProfile(ImportedOvpnProfile profile) {
        if (!profile.isValid()) {
            Toast.makeText(this, profile.getStatusDetail(), Toast.LENGTH_LONG).show();
            return;
        }
        prefsManager.setSelectedImportedId(profile.getId());
        prefsManager.setConnectionMode(PreferencesManager.MODE_IMPORTED);
        refreshImportedList();
        Toast.makeText(this, getString(R.string.msg_profile_selected, profile.getDisplayName()), Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onConnectProfile(ImportedOvpnProfile profile) {
        if (!profile.isValid()) {
            Toast.makeText(this, profile.getStatusDetail(), Toast.LENGTH_LONG).show();
            return;
        }
        if (!connectionMonitor.refreshNetworkAvailability()) {
            Toast.makeText(this, R.string.err_no_internet, Toast.LENGTH_LONG).show();
            return;
        }
        if (profile.isRequiresAuth() && TextUtils.isEmpty(profile.getUsername())) {
            showCredentialsDialog(profile);
            return;
        }
        startImportedConnection(profile);
    }

    private void startImportedConnection(ImportedOvpnProfile profile) {
        prefsManager.setSelectedImportedId(profile.getId());
        prefsManager.setConnectionMode(PreferencesManager.MODE_IMPORTED);

        Intent consent = openVpnManager.prepareVpnIntent(this);
        if (consent != null) {
            pendingConnectProfile = profile;
            vpnConsentLauncher.launch(consent);
            return;
        }
        launchConnection(profile);
    }

    private void launchConnection(ImportedOvpnProfile profile) {
        AutoConnectManager.getInstance(this).resetManualStopForUserConnect();
        if (openVpnManager.isConnectedOrConnecting()) {
            openVpnManager.disconnect(false);
        }
        openVpnManager.connect(profile.toVpnServer());
        finish();
    }

    private void showCredentialsDialog(ImportedOvpnProfile profile) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);

        EditText etUser = new EditText(this);
        etUser.setHint(R.string.hint_username);
        etUser.setInputType(InputType.TYPE_CLASS_TEXT);
        etUser.setText(profile.getUsername());
        layout.addView(etUser);

        EditText etPass = new EditText(this);
        etPass.setHint(R.string.hint_password);
        etPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etPass.setText(profile.getPassword());
        layout.addView(etPass);

        new MaterialAlertDialogBuilder(this)
                .setTitle(profile.getDisplayName())
                .setView(layout)
                .setPositiveButton(R.string.btn_connect_profile, (dialog, which) -> {
                    String u = etUser.getText() != null ? etUser.getText().toString().trim() : "";
                    String p = etPass.getText() != null ? etPass.getText().toString() : "";
                    fileManager.updateProfileCredentials(profile.getId(), u, p);
                    profile.setUsername(u);
                    profile.setPassword(p);
                    startImportedConnection(profile);
                })
                .setNegativeButton(R.string.action_cancel_dialog, null)
                .show();
    }

    @Override
    public void onRenameProfile(ImportedOvpnProfile profile) {
        EditText input = new EditText(this);
        input.setText(profile.getDisplayName());
        input.setSingleLine(true);

        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(input);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_rename_title)
                .setView(container)
                .setPositiveButton(R.string.btn_save, (dialog, which) -> {
                    String newName = input.getText() != null ? input.getText().toString().trim() : "";
                    if (newName.isEmpty() || !fileManager.renameProfile(profile.getId(), newName)) {
                        Toast.makeText(this, R.string.err_rename_failed, Toast.LENGTH_SHORT).show();
                    } else {
                        refreshImportedList();
                    }
                })
                .setNegativeButton(R.string.action_cancel_dialog, null)
                .show();
    }

    @Override
    public void onDeleteProfile(ImportedOvpnProfile profile) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_delete_title)
                .setMessage(getString(R.string.dialog_delete_message, profile.getDisplayName()))
                .setPositiveButton(R.string.btn_delete, (dialog, which) -> {
                    if (fileManager.deleteProfile(profile.getId())) {
                        refreshImportedList();
                        Toast.makeText(this, R.string.msg_profile_deleted, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.action_cancel_dialog, null)
                .show();
    }
}
