package com.angkor.beta;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Server selection screen displaying preconfigured Angkor nodes, availability,
 * measured latency (ms), and automatic best server selection.
 */
public class ServerActivity extends AppCompatActivity implements ServerAdapter.OnServerActionListener {

    private ServerManager serverManager;
    private OpenVpnManager openVpnManager;
    private ServerAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server);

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
        serverManager.refreshServersAndPingsAsync(servers -> refreshList());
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

        View.OnClickListener refreshClick = v -> {
            Toast.makeText(this, R.string.btn_refresh_nodes, Toast.LENGTH_SHORT).show();
            serverManager.refreshServersAndPingsAsync(servers -> refreshList());
        };
        findViewById(R.id.btn_refresh_pings).setOnClickListener(refreshClick);
        findViewById(R.id.btn_refresh_nodes_action).setOnClickListener(refreshClick);

        findViewById(R.id.btn_auto_best_server).setOnClickListener(v -> {
            VpnServer best = serverManager.selectBestAvailableServer();
            if (best == null || !best.hasConfig()) {
                Toast.makeText(this, R.string.msg_no_available_server, Toast.LENGTH_LONG).show();
                return;
            }
            refreshList();
            switchOrSelectServer(best);
        });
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

    private void switchOrSelectServer(VpnServer server) {
        serverManager.selectServer(server.getId());
        if (server.hasConfig()
                && openVpnManager.isConnectedOrConnecting()
                && !server.getId().equals(openVpnManager.getActiveServerId())
                && openVpnManager.prepareVpnIntent(this) == null) {
            openVpnManager.disconnect(false);
            openVpnManager.connect(server);
        }
        finish();
    }
}
