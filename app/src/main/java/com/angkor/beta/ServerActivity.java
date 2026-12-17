package com.angkor.beta;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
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

/**
 * Server selection screen displaying built-in Angkor nodes, availability, latency (ms),
 * automatic best server selection, .ovpn import, and HTTPS API sync.
 */
public class ServerActivity extends AppCompatActivity implements ServerAdapter.OnServerActionListener {

    private PreferencesManager prefsManager;
    private ServerManager serverManager;
    private OpenVpnManager openVpnManager;
    private ServerAdapter adapter;

    private String pendingImportTargetId = null;

    private final ActivityResultLauncher<String[]> ovpnPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    handleOvpnImport(uri);
                } else {
                    pendingImportTargetId = null;
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server);

        prefsManager = PreferencesManager.getInstance(this);
        serverManager = ServerManager.getInstance(this);
        openVpnManager = OpenVpnManager.getInstance(this);

        applyInsets();
        setupRecycler();
        setupActions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshList();
        serverManager.measureLatenciesAsync(servers -> refreshList());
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

    private void setupRecycler() {
        RecyclerView recycler = findViewById(R.id.recycler_servers);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ServerAdapter(this);
        recycler.setAdapter(adapter);
    }

    private void setupActions() {
        findViewById(R.id.btn_back_server).setOnClickListener(v -> finish());

        findViewById(R.id.btn_refresh_pings).setOnClickListener(v -> {
            Toast.makeText(this, R.string.btn_refresh_nodes, Toast.LENGTH_SHORT).show();
            serverManager.measureLatenciesAsync(servers -> refreshList());
        });

        findViewById(R.id.btn_auto_best_server).setOnClickListener(v -> {
            VpnServer best = serverManager.selectBestAvailableServer();
            if (best == null || !best.hasConfig()) {
                Toast.makeText(this, R.string.msg_no_available_server, Toast.LENGTH_LONG).show();
                return;
            }
            refreshList();
            switchOrSelectServer(best);
        });

        findViewById(R.id.btn_import_ovpn_server).setOnClickListener(v -> {
            pendingImportTargetId = null;
            ovpnPickerLauncher.launch(new String[]{"*/*"});
        });

        findViewById(R.id.btn_sync_api_server).setOnClickListener(v -> syncFromApi());
    }

    private void syncFromApi() {
        String apiUrl = prefsManager.getServerApiUrl();
        if (TextUtils.isEmpty(apiUrl)) {
            Toast.makeText(this, R.string.msg_api_not_configured, Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        serverManager.syncFromApiAsync(apiUrl, new ServerManager.SyncCallback() {
            @Override
            public void onSuccess(int importedCount) {
                Toast.makeText(
                        ServerActivity.this,
                        getString(R.string.msg_api_sync_success, importedCount),
                        Toast.LENGTH_SHORT
                ).show();
                refreshList();
                serverManager.measureLatenciesAsync(servers -> refreshList());
            }

            @Override
            public void onError(String message) {
                Toast.makeText(
                        ServerActivity.this,
                        getString(R.string.msg_api_sync_failed, message),
                        Toast.LENGTH_LONG
                ).show();
            }
        });
    }

    private void handleOvpnImport(Uri uri) {
        try {
            VpnServer imported = serverManager.importOvpnFromUri(uri, pendingImportTargetId);
            pendingImportTargetId = null;
            Toast.makeText(this, getString(R.string.msg_ovpn_imported, imported.getName()), Toast.LENGTH_SHORT).show();
            refreshList();
            serverManager.measureLatenciesAsync(servers -> refreshList());
        } catch (Exception e) {
            pendingImportTargetId = null;
            Toast.makeText(this, R.string.msg_ovpn_invalid, Toast.LENGTH_LONG).show();
        }
    }

    private void refreshList() {
        VpnServer selected = serverManager.getSelectedServer();
        String selectedId = selected != null ? selected.getId() : null;
        boolean connected = openVpnManager.getCurrentState() == OpenVpnManager.VpnState.CONNECTED;
        adapter.submitList(
                serverManager.getAllServers(),
                selectedId,
                openVpnManager.getActiveServerId(),
                connected
        );
    }

    @Override
    public void onServerSelected(VpnServer server) {
        switchOrSelectServer(server);
    }

    @Override
    public void onLoadConfigRequested(VpnServer server) {
        pendingImportTargetId = server.getId();
        ovpnPickerLauncher.launch(new String[]{"*/*"});
    }

    private void switchOrSelectServer(VpnServer server) {
        serverManager.selectServer(server.getId());
        if (openVpnManager.isConnectedOrConnecting()
                && !server.getId().equals(openVpnManager.getActiveServerId())
                && openVpnManager.prepareVpnIntent(this) == null) {
            openVpnManager.disconnect(false);
            openVpnManager.connect(server);
        }
        finish();
    }
}
