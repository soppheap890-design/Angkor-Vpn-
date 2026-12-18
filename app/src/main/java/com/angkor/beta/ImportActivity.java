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
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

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
                    return;
                }
                try {
                    int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
                    getContentResolver().takePersistableUriPermission(treeUri, flags);
                } catch (Exception ignored) {
                }
                prefsManager.setImportTreeUri(treeUri.toString());
                tvFolderPath.setText(fileManager.getDisplayImportFolderPath());
                refreshImportedList();
                Toast.makeText(this, R.string.msg_folder_scanned, Toast.LENGTH_SHORT).show();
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
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshImportedList();
    }

    private void bindViews() {
        tvFolderPath = findViewById(R.id.tv_import_folder_path);
        tvEmpty = findViewById(R.id.tv_imported_empty);
        tvFolderPath.setText(fileManager.getDisplayImportFolderPath());

        RecyclerView recycler = findViewById(R.id.recycler_imported_ovpn);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ImportedProfileAdapter(this);
        recycler.setAdapter(adapter);
    }

    private void applyInsets() {
        View container = findViewById(R.id.import_content_container);
        final int l = container.getPaddingLeft();
        final int t = container.getPaddingTop();
        final int r = container.getPaddingRight();
        final int b = container.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_import), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            container.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom);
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

        findViewById(R.id.btn_link_saf_folder).setOnClickListener(v ->
                openFolderTreeLauncher.launch(null));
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
