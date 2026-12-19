package com.angkor.beta;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

/**
 * RecyclerView adapter displaying VPN Gate public relays with country flag,
 * hostname, ping (ms), reported speed (Mbps), and availability status.
 */
public class ServerAdapter extends RecyclerView.Adapter<ServerAdapter.ServerViewHolder> {

    public interface OnServerActionListener {
        void onServerSelected(VpnServer server);

        default void onServerConnect(VpnServer server) {
            onServerSelected(server);
        }
    }

    private final List<VpnServer> items = new ArrayList<>();
    private final OnServerActionListener listener;
    private String selectedServerId;
    private String connectedServerId;
    private boolean vpnConnected;

    public ServerAdapter(OnServerActionListener listener) {
        this.listener = listener;
    }

    public void submitList(
            List<VpnServer> newServers,
            String selectedServerId,
            String connectedServerId,
            boolean vpnConnected) {
        this.items.clear();
        if (newServers != null) {
            this.items.addAll(newServers);
        }
        this.selectedServerId = selectedServerId;
        this.connectedServerId = connectedServerId;
        this.vpnConnected = vpnConnected;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ServerViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_server, parent, false);
        return new ServerViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ServerViewHolder holder, int position) {
        VpnServer server = items.get(position);
        Context ctx = holder.itemView.getContext();

        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(ctx);
        boolean isSelected = server.getId().equals(selectedServerId);
        boolean isActive = vpnConnected && server.getId().equals(connectedServerId);

        holder.ivFlag.setImageResource(server.getFlagDrawableRes());
        holder.tvName.setText(server.getDisplayCountry());
        holder.tvName.setTextColor(theme.textPrimary);
        holder.tvRegion.setText(server.getHostOnlyLabel());
        holder.tvRegion.setTextColor(theme.textSecondary);

        String displayIp = server.getDisplayIp();
        if (displayIp != null && !displayIp.isEmpty()) {
            holder.tvIp.setVisibility(View.VISIBLE);
            holder.tvIp.setText(ctx.getString(R.string.server_ip_format, displayIp));
            holder.tvIp.setTextColor(theme.textMuted);
        } else {
            holder.tvIp.setVisibility(View.GONE);
        }

        if (isActive) {
            holder.statusDot.setBackgroundColor(theme.connectedColor);
            holder.tvStatus.setText(R.string.server_status_active);
            holder.tvStatus.setTextColor(theme.connectedColor);
        } else if (server.hasConfig() && server.isAvailable()) {
            holder.statusDot.setBackgroundColor(theme.accent);
            holder.tvStatus.setText(ctx.getString(R.string.server_ovpn_ready_proto, server.getProtocol()));
            holder.tvStatus.setTextColor(theme.accent);
        } else if (!server.hasConfig()) {
            holder.statusDot.setBackgroundColor(theme.accent);
            holder.tvStatus.setText(R.string.server_status_standby);
            holder.tvStatus.setTextColor(theme.textSecondary);
        } else {
            holder.statusDot.setBackgroundColor(theme.errorColor);
            holder.tvStatus.setText(R.string.server_status_unreachable);
            holder.tvStatus.setTextColor(theme.errorColor);
        }

        String pingText = server.getLatencyMs() > 0
                ? ctx.getString(R.string.latency_format, server.getLatencyMs())
                : ctx.getString(R.string.latency_na);
        String speedText = VpnServer.formatSpeedMbps(server.getReportedSpeedBps());
        holder.tvLatency.setText(ctx.getString(R.string.server_ping_speed_format, pingText, speedText));
        holder.tvLatency.setTextColor(theme.textSecondary);

        ThemeManager.applyToCard(holder.cardContainer, theme, isSelected || isActive);
        ThemeManager.applyToPillButton(holder.btnSelect, theme);
        holder.btnSelect.setTextColor(theme.textOnAccent);
        holder.btnSelect.setText(isActive ? R.string.btn_connected_server : R.string.btn_connect_server);
        holder.btnSelect.setOnClickListener(v -> listener.onServerConnect(server));
        holder.cardContainer.setOnClickListener(v -> listener.onServerSelected(server));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class ServerViewHolder extends RecyclerView.ViewHolder {
        final View cardContainer;
        final ImageView ivFlag;
        final TextView tvName;
        final TextView tvRegion;
        final TextView tvIp;
        final View statusDot;
        final TextView tvStatus;
        final TextView tvLatency;
        final MaterialButton btnSelect;

        ServerViewHolder(@NonNull View itemView) {
            super(itemView);
            cardContainer = itemView.findViewById(R.id.server_card_container);
            ivFlag = itemView.findViewById(R.id.iv_server_flag);
            tvName = itemView.findViewById(R.id.tv_server_name);
            tvRegion = itemView.findViewById(R.id.tv_server_region);
            tvIp = itemView.findViewById(R.id.tv_server_ip);
            statusDot = itemView.findViewById(R.id.view_availability_dot);
            tvStatus = itemView.findViewById(R.id.tv_server_status);
            tvLatency = itemView.findViewById(R.id.tv_server_latency);
            btnSelect = itemView.findViewById(R.id.btn_select_server);
        }
    }
}
