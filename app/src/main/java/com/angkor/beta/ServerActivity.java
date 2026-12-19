package com.angkor.beta;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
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
import android.widget.ScrollView;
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
    private MaterialButton btnRetryDiscovery;
    private TextView tvImportedEmpty;

    private ServerAdapter serverAdapter;
    private ImportedProfileAdapter importedAdapter;

    private boolean sortByLatency = true;
    private String currentSearchQuery = "";
    private ImportedOvpnProfile pendingConnectImported;
    private VpnServer pendingConnectFree;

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
                if (result.getResultCode() == RESULT_OK) {
                    if (pendingConnectImported != null) {
                        launchImportedConnection(pendingConnectImported);
                    } else if (pendingConnectFree != null) {
                        launchFreeServerConnection(pendingConnectFree);
                    }
                } else {
                    Toast.makeText(this, R.string.err_vpn_permission_denied, Toast.LENGTH_LONG).show();
                }
                pendingConnectImported = null;
                pendingConnectFree = null;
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
        BottomNavHelper.setup(this, BottomNavHelper.Tab.SERVERS);
        setupRecyclers();
        setupTabsAndActions();
        ThemeManager.applyToActivity(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeManager.applyToActivityIfChanged(this);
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
        btnRetryDiscovery = findViewById(R.id.btn_retry_discovery);
        tvImportedEmpty = findViewById(R.id.tv_server_imported_empty);
    }

    private void applyInsets() {
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_server),
                findViewById(R.id.server_content_container),
                findViewById(R.id.bottom_nav_bar)
        );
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
        findViewById(R.id.btn_diagnostics).setOnClickListener(v -> showDiagnosticsDialog());
        findViewById(R.id.btn_refresh_pings).setOnClickListener(refreshClick);
        findViewById(R.id.btn_refresh_nodes_action).setOnClickListener(v -> {
            Toast.makeText(this, R.string.btn_refresh_nodes, Toast.LENGTH_SHORT).show();
            triggerDiscovery(true);
        });
        btnRetryDiscovery.setOnClickListener(v -> triggerDiscovery(true));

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
                ThemeManager.showStyledDialog(
                        ThemeManager.createDialogBuilder(this)
                                .setTitle(R.string.dialog_allow_folder_title)
                                .setMessage(R.string.dialog_allow_folder_message)
                                .setPositiveButton(R.string.btn_allow, (dialog, which) ->
                                        allowFolderLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                                .setNeutralButton(R.string.nav_import_ovpn, (dialog, which) ->
                                        startActivity(new Intent(this, ImportActivity.class)))
                                .setNegativeButton(R.string.action_cancel_dialog, null),
                        this
                );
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
        btnRetryDiscovery.setVisibility(View.GONE);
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
                    btnRetryDiscovery.setVisibility(View.GONE);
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
                    btnRetryDiscovery.setVisibility(View.VISIBLE);
                    String detail = !TextUtils.isEmpty(errorMessage)
                            ? errorMessage
                            : getString(R.string.label_servers_empty);
                    if (debugInfo != null && debugInfo.httpCode > 0) {
                        String sizePart = debugInfo.responseSize > 0
                                ? ", " + Math.max(1, debugInfo.responseSize / 1024) + "KB"
                                : "";
                        detail = detail + " (HTTP " + debugInfo.httpCode
                                + sizePart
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

    @Override
    public void onServerConnect(VpnServer server) {
        if (server == null || !server.hasConfig()) {
            Toast.makeText(this, R.string.err_invalid_ovpn_file, Toast.LENGTH_LONG).show();
            return;
        }
        if (!connectionMonitor.refreshNetworkAvailability()) {
            Toast.makeText(this, R.string.err_no_internet, Toast.LENGTH_LONG).show();
            return;
        }
        prefsManager.setConnectionMode(PreferencesManager.MODE_FREE);
        freeServerManager.selectServer(server.getId());

        if (openVpnManager.getCurrentState() == OpenVpnManager.VpnState.CONNECTED
                && server.getId().equals(openVpnManager.getActiveServerId())) {
            finish();
            return;
        }

        Intent consent = openVpnManager.prepareVpnIntent(this);
        if (consent != null) {
            pendingConnectFree = server;
            vpnConsentLauncher.launch(consent);
            return;
        }
        launchFreeServerConnection(server);
    }

    private void launchFreeServerConnection(VpnServer server) {
        AutoConnectManager.getInstance(this).resetManualStopForUserConnect();
        openVpnManager.switchToServer(server);
        finish();
    }

    private void switchOrSelectFreeServer(VpnServer server) {
        freeServerManager.selectServer(server.getId());
        if (server.hasConfig()
                && openVpnManager.isConnectedOrConnecting()
                && !server.getId().equals(openVpnManager.getActiveServerId())
                && openVpnManager.prepareVpnIntent(this) == null) {
            openVpnManager.switchToServer(server);
        }
        finish();
    }

    private void showDiagnosticsDialog() {
        String report = buildDiagnosticsReport();
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setPadding(pad, pad / 2, pad, 0);

        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        ScrollView scrollView = new ScrollView(this);
        ThemeManager.applyToCard(scrollView, theme, false);
        scrollView.setPadding(pad, pad, pad, pad);

        TextView tv = new TextView(this);
        tv.setText(report);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(12f);
        tv.setTextColor(theme.textPrimary);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(4f, 1.15f);
        scrollView.addView(tv);
        wrapper.addView(scrollView);

        ThemeManager.showStyledDialog(
                ThemeManager.createDialogBuilder(this)
                        .setTitle(R.string.dialog_diagnostics_title)
                        .setView(wrapper)
                        .setPositiveButton(R.string.btn_refresh, (dialog, which) -> triggerDiscovery(true))
                        .setNeutralButton(R.string.btn_copy, (dialog, which) -> {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("AngkorVPN Diagnostics", report));
                                Toast.makeText(this, R.string.msg_diagnostics_copied, Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton(R.string.btn_close, null),
                this
        );
    }

    private String buildDiagnosticsReport() {
        FreeServerManager.DiscoveryDebugInfo info = freeServerManager.getLastDebugInfo();
        VpnServer active = openVpnManager.getActiveServer();
        VpnServer selected = active != null ? active : freeServerManager.getSelectedServer();
        String none = getString(R.string.diag_none);
        String selectedLabel = selected != null
                ? selected.getDisplayCountry() + "\n  " + selected.getDisplayHostname()
                : none;

        String lastErr = openVpnManager.getLastErrorDetail();
        if (TextUtils.isEmpty(lastErr) && info != null) {
            lastErr = info.parserError;
        }
        if (TextUtils.isEmpty(lastErr)) {
            lastErr = none;
        }

        String apiStatus = info != null && !TextUtils.isEmpty(info.apiStatus) ? info.apiStatus : "IDLE";
        String httpStatus = info != null && info.httpCode > 0 ? String.valueOf(info.httpCode) : none;
        String contentType = info != null && !TextUtils.isEmpty(info.contentType) ? info.contentType : none;
        int respSize = info != null ? info.responseSize : 0;
        String csvHeader = info != null && info.csvHeaderFound
                ? getString(R.string.diag_found)
                : getString(R.string.diag_missing);
        int totalRows = info != null ? info.totalServerRows : 0;
        int validServers = info != null ? info.validServerCount : freeServerManager.getAllServers().size();
        int validOvpn = info != null ? info.validOvpnCount : validServers;

        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.diag_api_status)).append(": ").append(apiStatus).append('\n');
        sb.append(getString(R.string.diag_http_status)).append(": ").append(httpStatus).append('\n');
        sb.append(getString(R.string.diag_content_type)).append(": ").append(contentType).append('\n');
        sb.append(getString(R.string.diag_response_size)).append(": ")
                .append(getString(R.string.diag_bytes_format, respSize)).append('\n');
        sb.append(getString(R.string.diag_csv_header_status)).append(": ").append(csvHeader).append('\n');
        sb.append(getString(R.string.diag_total_server_rows)).append(": ").append(totalRows).append('\n');
        sb.append(getString(R.string.diag_valid_server_count)).append(": ").append(validServers).append('\n');
        sb.append(getString(R.string.diag_valid_ovpn_count)).append(": ").append(validOvpn).append('\n');
        sb.append(getString(R.string.diag_selected_server)).append(": ").append(selectedLabel).append('\n');
        sb.append(getString(R.string.diag_config_status)).append(": ").append(openVpnManager.getLastConfigStatus()).append('\n');
        sb.append(getString(R.string.diag_engine_status)).append(": ").append(openVpnManager.getEngineStatusLabel()).append('\n');
        sb.append(getString(R.string.diag_last_error)).append(": ").append(lastErr);
        return sb.toString();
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
        openVpnManager.switchToServer(profile.toVpnServer());
        finish();
    }

    private void showCredentialsDialog(ImportedOvpnProfile profile) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);

        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        EditText etUser = new EditText(this);
        etUser.setHint(R.string.hint_username);
        etUser.setInputType(InputType.TYPE_CLASS_TEXT);
        etUser.setTextColor(theme.textPrimary);
        etUser.setHintTextColor(theme.textMuted);
        etUser.setText(profile.getUsername());
        layout.addView(etUser);

        EditText etPass = new EditText(this);
        etPass.setHint(R.string.hint_password);
        etPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etPass.setTextColor(theme.textPrimary);
        etPass.setHintTextColor(theme.textMuted);
        etPass.setText(profile.getPassword());
        layout.addView(etPass);

        ThemeManager.showStyledDialog(
                ThemeManager.createDialogBuilder(this)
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
                        .setNegativeButton(R.string.action_cancel_dialog, null),
                this
        );
    }

    @Override
    public void onRenameProfile(ImportedOvpnProfile profile) {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        EditText input = new EditText(this);
        input.setText(profile.getDisplayName());
        input.setTextColor(theme.textPrimary);
        input.setHintTextColor(theme.textMuted);
        input.setSingleLine(true);

        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(input);

        ThemeManager.showStyledDialog(
                ThemeManager.createDialogBuilder(this)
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
                        .setNegativeButton(R.string.action_cancel_dialog, null),
                this
        );
    }

    @Override
    public void onDeleteProfile(ImportedOvpnProfile profile) {
        ThemeManager.showStyledDialog(
                ThemeManager.createDialogBuilder(this)
                        .setTitle(R.string.dialog_delete_title)
                        .setMessage(getString(R.string.dialog_delete_message, profile.getDisplayName()))
                        .setPositiveButton(R.string.btn_delete, (dialog, which) -> {
                            if (fileManager.deleteProfile(profile.getId())) {
                                refreshImportedList();
                                Toast.makeText(this, R.string.msg_profile_deleted, Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton(R.string.action_cancel_dialog, null),
                this
        );
    }
}
