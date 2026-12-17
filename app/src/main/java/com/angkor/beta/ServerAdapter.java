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
 * RecyclerView adapter displaying built-in and imported Angkor VPN server nodes.
 */
public class ServerAdapter extends RecyclerView.Adapter<ServerAdapter.ServerViewHolder> {

    public interface OnServerActionListener {
        void onServerSelected(VpnServer server);
        void onLoadConfigRequested(VpnServer server);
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

        boolean isSelected = server.getId().equals(selectedServerId);
        boolean isActive = vpnConnected && server.getId().equals(connectedServerId);

        holder.ivFlag.setImageResource(server.getFlagDrawableRes());
        holder.tvName.setText(server.getName());
        holder.tvRegion.setText(server.getRegion());

        // Availability & connection status
        if (isActive) {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_status_connected));
            holder.tvStatus.setText(R.string.server_status_active);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_status_connected));
        } else if (server.hasConfig() && server.isAvailable()) {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_neon_purple));
            holder.tvStatus.setText(R.string.server_status_ready);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_neon_purple));
        } else if (!server.hasConfig()) {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_status_warning));
            holder.tvStatus.setText(R.string.server_status_config_needed);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_status_warning));
        } else {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_status_error));
            holder.tvStatus.setText(R.string.server_status_unreachable);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_status_error));
        }

        // Latency display
        if (server.getLatencyMs() > 0) {
            holder.tvLatency.setText(ctx.getString(R.string.latency_format, server.getLatencyMs()));
        } else {
            holder.tvLatency.setText(R.string.latency_na);
        }

        holder.cardContainer.setBackgroundResource(
                isSelected ? R.drawable.bg_glass_card_active : R.drawable.bg_glass_card
        );

        if (!server.hasConfig()) {
            holder.btnSelect.setText(R.string.btn_load_ovpn);
            holder.btnSelect.setOnClickListener(v -> listener.onLoadConfigRequested(server));
        } else if (isSelected) {
            holder.btnSelect.setText(R.string.btn_selected_server);
            holder.btnSelect.setOnClickListener(v -> listener.onServerSelected(server));
        } else {
            holder.btnSelect.setText(R.string.btn_select_server);
            holder.btnSelect.setOnClickListener(v -> listener.onServerSelected(server));
        }

        holder.cardContainer.setOnClickListener(v -> {
            if (!server.hasConfig()) {
                listener.onLoadConfigRequested(server);
            } else {
                listener.onServerSelected(server);
            }
        });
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
            statusDot = itemView.findViewById(R.id.view_availability_dot);
            tvStatus = itemView.findViewById(R.id.tv_server_status);
            tvLatency = itemView.findViewById(R.id.tv_server_latency);
            btnSelect = itemView.findViewById(R.id.btn_select_server);
        }
    }
}
