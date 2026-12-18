package com.angkor.beta;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;

import java.util.List;

/**
 * Dual-mode Server screen featuring:
 * - FREE SERVERS tab: VPN Gate public relays with country search, latency sorting, and Auto Best Server.
 * - IMPORTED OVPN tab: User-imported `.ovpn` files with file name, import date, status, Connect, Rename, Delete.
 */
public class ServerActivity extends AppCompatActivity implements
        ServerAdapter.OnServerActionListener,
        ImportedProfileAdapter.OnImportedProfileListener {

    private PreferencesManager prefsManager;
    private FreeServerManager freeServerManager;
    private FileManager fileManager;
    private OpenVpnManager openVpnManager;
    private ConnectionMonitor connectionMonitor;

    private TabLayout tabLayout;
    private View paneFreeServers;
    private View paneImportedOvpn;

    private EditText etSearchCountry;
    private MaterialButton btnSortLatency;
    private MaterialButton btnManageImportTab;
    private View layoutStatus;
    private ProgressBar progressBar;
    private TextView tvStatusMsg;
    private TextView tvImportedEmpty;

    private ServerAdapter serverAdapter;
    private ImportedProfileAdapter importedAdapter;

    private boolean sortByLatency = true;
    private String currentSearchQuery = "";
    private ImportedOvpnProfile pendingConnectImported;

    private final ActivityResultLauncher<String[]> quickImportLauncher =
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

    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && pendingConnectImported != null) {
                    launchImportedConnection(pendingConnectImported);
                } else {
                    Toast.makeText(this, R.string.err_vpn_permission_denied, Toast.LENGTH_LONG).show();
                }
                pendingConnectImported = null;
            });

    private final ActivityResultLauncher<Uri> allowFolderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), treeUri -> {
                if (treeUri == null) {
                    Toast.makeText(this, R.string.msg_folder_permission_denied, Toast.LENGTH_SHORT).show();
                    return;
                }
                fileManager.grantFolderPermission(treeUri);
                refreshImportedList();
                String folderName = fileManager.getAllowedFolderName();
                Toast.makeText(
                        this,
                        getString(R.string.msg_folder_permission_granted,
                                TextUtils.isEmpty(folderName) ? treeUri.toString() : folderName),
                        Toast.LENGTH_SHORT
                ).show();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server);

        prefsManager = PreferencesManager.getInstance(this);
        freeServerManager = FreeServerManager.getInstance(this);
        fileManager = FileManager.getInstance(this);
        openVpnManager = OpenVpnManager.getInstance(this);
        connectionMonitor = ConnectionMonitor.getInstance(this);

        bindViews();
        applyInsets();
        setupRecyclers();
        setupTabsAndActions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFreeServerList();
        refreshImportedList();
        triggerDiscovery(false);
    }

    private void bindViews() {
        tabLayout = findViewById(R.id.tab_layout_servers);
        paneFreeServers = findViewById(R.id.pane_free_servers);
        paneImportedOvpn = findViewById(R.id.pane_imported_ovpn);

        etSearchCountry = findViewById(R.id.et_search_country);
        btnSortLatency = findViewById(R.id.btn_sort_latency);
        btnManageImportTab = findViewById(R.id.btn_manage_import_tab);
        layoutStatus = findViewById(R.id.layout_servers_status);
        progressBar = findViewById(R.id.pb_servers_loading);
        tvStatusMsg = findViewById(R.id.tv_servers_status_msg);
        tvImportedEmpty = findViewById(R.id.tv_server_imported_empty);
    }

    private void applyInsets() {
        View container = findViewById(R.id.server_content_container);
        final int l = container.getPaddingLeft();
        final int t = container.getPaddingTop();
        final int r = container.getPaddingRight();
        final int b = container.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_server), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            container.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom);
            return insets;
        });
    }

    private void setupRecyclers() {
        RecyclerView recyclerFree = findViewById(R.id.recycler_servers);
        recyclerFree.setLayoutManager(new LinearLayoutManager(this));
        serverAdapter = new ServerAdapter(this);
        recyclerFree.setAdapter(serverAdapter);

        RecyclerView recyclerImported = findViewById(R.id.recycler_imported_tab);
        recyclerImported.setLayoutManager(new LinearLayoutManager(this));
        importedAdapter = new ImportedProfileAdapter(this);
        recyclerImported.setAdapter(importedAdapter);
    }

    private void setupTabsAndActions() {
        findViewById(R.id.btn_back_server).setOnClickListener(v -> finish());

        int initialTab = PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode()) ? 1 : 0;
        TabLayout.Tab startTab = tabLayout.getTabAt(initialTab);
        if (startTab != null) {
            startTab.select();
        }
        updateVisiblePane(initialTab);

        tabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                updateVisiblePane(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });

        etSearchCountry.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentSearchQuery = s != null ? s.toString() : "";
                refreshFreeServerList();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        updateSortButtonLabel();
        btnSortLatency.setOnClickListener(v -> {
            sortByLatency = !sortByLatency;
            updateSortButtonLabel();
            refreshFreeServerList();
        });

        View.OnClickListener refreshClick = v -> {
            if (tabLayout.getSelectedTabPosition() == 1) {
                refreshImportedList();
                Toast.makeText(this, R.string.msg_folder_scanned, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.btn_refresh_nodes, Toast.LENGTH_SHORT).show();
                triggerDiscovery(true);
            }
        };
        findViewById(R.id.btn_refresh_pings).setOnClickListener(refreshClick);
        findViewById(R.id.btn_refresh_nodes_action).setOnClickListener(v -> {
            Toast.makeText(this, R.string.btn_refresh_nodes, Toast.LENGTH_SHORT).show();
            triggerDiscovery(true);
        });

        findViewById(R.id.btn_auto_best_server).setOnClickListener(v -> {
            VpnServer best = freeServerManager.selectBestAvailableServer();
            if (best == null || !best.hasConfig()) {
                Toast.makeText(this, R.string.msg_no_available_server, Toast.LENGTH_LONG).show();
                return;
            }
            prefsManager.setConnectionMode(PreferencesManager.MODE_FREE);
            refreshFreeServerList();
            switchOrSelectFreeServer(best);
        });

        findViewById(R.id.btn_quick_import_tab).setOnClickListener(v ->
                quickImportLauncher.launch(new String[]{
                        "*/*",
                        "application/x-openvpn-profile",
                        "application/octet-stream",
                        "text/plain"
                }));

        btnManageImportTab.setOnClickListener(v -> {
            if (fileManager.hasFolderPermission()) {
                startActivity(new Intent(this, ImportActivity.class));
            } else {
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dialog_allow_folder_title)
                        .setMessage(R.string.dialog_allow_folder_message)
                        .setPositiveButton(R.string.btn_allow, (dialog, which) ->
                                allowFolderLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                        .setNeutralButton(R.string.nav_import_ovpn, (dialog, which) ->
                                startActivity(new Intent(this, ImportActivity.class)))
                        .setNegativeButton(R.string.action_cancel_dialog, null)
                        .show();
            }
        });
    }

    private void updateVisiblePane(int tabPosition) {
        paneFreeServers.setVisibility(tabPosition == 0 ? View.VISIBLE : View.GONE);
        paneImportedOvpn.setVisibility(tabPosition == 1 ? View.VISIBLE : View.GONE);
    }

    private void updateSortButtonLabel() {
        btnSortLatency.setText(sortByLatency ? R.string.btn_sort_latency : R.string.btn_sort_score);
    }

    private void triggerDiscovery(boolean forceNetworkFetch) {
        layoutStatus.setVisibility(View.VISIBLE);
        progressBar.setVisibility(View.VISIBLE);
        tvStatusMsg.setText(R.string.label_servers_loading);

        freeServerManager.refreshServersAsync(forceNetworkFetch, new FreeServerManager.ServerListCallback() {
            @Override
            public void onServersUpdated(List<VpnServer> servers) {
                refreshFreeServerList();
            }

            @Override
            public void onRefreshCompleted(
                    boolean success,
                    List<VpnServer> servers,
                    String errorMessage,
                    FreeServerManager.DiscoveryDebugInfo debugInfo) {
                refreshFreeServerList();
                if (success && servers != null && !servers.isEmpty()) {
                    layoutStatus.setVisibility(View.GONE);
                    if (forceNetworkFetch) {
                        Toast.makeText(
                                ServerActivity.this,
                                getString(R.string.msg_servers_loaded_count, servers.size()),
                                Toast.LENGTH_SHORT
                        ).show();
                    }
                } else {
                    layoutStatus.setVisibility(View.VISIBLE);
                    progressBar.setVisibility(View.GONE);
                    String detail = !TextUtils.isEmpty(errorMessage)
                            ? errorMessage
                            : getString(R.string.label_servers_empty);
                    if (debugInfo != null && debugInfo.httpCode > 0) {
                        detail = detail + " (HTTP " + debugInfo.httpCode
                                + ", rows=" + debugInfo.totalServerRows
                                + ", ovpn=" + debugInfo.validOvpnCount + ")";
                    } else if (debugInfo != null && !TextUtils.isEmpty(debugInfo.apiStatus)) {
                        detail = detail + " (" + debugInfo.apiStatus + ")";
                    }
                    tvStatusMsg.setText(detail);
                    if (forceNetworkFetch && !success) {
                        Toast.makeText(ServerActivity.this, detail, Toast.LENGTH_LONG).show();
                    }
                }
            }
        });
    }

    private void refreshFreeServerList() {
        List<VpnServer> currentList = freeServerManager.filterAndSortServers(currentSearchQuery, sortByLatency);
        VpnServer selected = freeServerManager.getSelectedServer();
        String selectedId = PreferencesManager.MODE_FREE.equals(prefsManager.getConnectionMode()) && selected != null
                ? selected.getId()
                : null;
        boolean connected = openVpnManager.getCurrentState() == OpenVpnManager.VpnState.CONNECTED;
        serverAdapter.submitList(
                currentList,
                selectedId,
                openVpnManager.getActiveServerId(),
                connected
        );
    }

    private void refreshImportedList() {
        List<ImportedOvpnProfile> imported = fileManager.scanImportedProfiles();
        String selectedId = PreferencesManager.MODE_IMPORTED.equals(prefsManager.getConnectionMode())
                ? prefsManager.getSelectedImportedId()
                : null;
        boolean connected = openVpnManager.getCurrentState() == OpenVpnManager.VpnState.CONNECTED;
        importedAdapter.submitList(
                imported,
                selectedId,
                openVpnManager.getActiveServerId(),
                connected
        );
        tvImportedEmpty.setVisibility(imported.isEmpty() ? View.VISIBLE : View.GONE);
        if (btnManageImportTab != null) {
            btnManageImportTab.setText(fileManager.hasFolderPermission()
                    ? R.string.btn_folder_allowed
                    : R.string.btn_allow_folder);
        }
    }

    @Override
    public void onServerSelected(VpnServer server) {
        prefsManager.setConnectionMode(PreferencesManager.MODE_FREE);
        switchOrSelectFreeServer(server);
    }

    private void switchOrSelectFreeServer(VpnServer server) {
        freeServerManager.selectServer(server.getId());
        if (server.hasConfig()
                && openVpnManager.isConnectedOrConnecting()
                && !server.getId().equals(openVpnManager.getActiveServerId())
                && openVpnManager.prepareVpnIntent(this) == null) {
            openVpnManager.disconnect(false);
            openVpnManager.connect(server);
        }
        finish();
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
            pendingConnectImported = profile;
            vpnConsentLauncher.launch(consent);
            return;
        }
        launchImportedConnection(profile);
    }

    private void launchImportedConnection(ImportedOvpnProfile profile) {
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
