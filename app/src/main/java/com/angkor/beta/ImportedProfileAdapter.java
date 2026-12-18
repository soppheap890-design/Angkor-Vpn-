package com.angkor.beta;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

/**
 * RecyclerView adapter displaying imported `.ovpn` configurations with import date,
 * validation status, Connect/Select button, Rename button, and Delete button.
 */
public class ImportedProfileAdapter extends RecyclerView.Adapter<ImportedProfileAdapter.ImportedViewHolder> {

    public interface OnImportedProfileListener {
        void onSelectProfile(ImportedOvpnProfile profile);
        void onConnectProfile(ImportedOvpnProfile profile);
        void onRenameProfile(ImportedOvpnProfile profile);
        void onDeleteProfile(ImportedOvpnProfile profile);
    }

    private final List<ImportedOvpnProfile> items = new ArrayList<>();
    private final OnImportedProfileListener listener;
    private String selectedProfileId;
    private String connectedServerId;
    private boolean vpnConnected;

    public ImportedProfileAdapter(OnImportedProfileListener listener) {
        this.listener = listener;
    }

    public void submitList(
            List<ImportedOvpnProfile> profiles,
            String selectedProfileId,
            String connectedServerId,
            boolean vpnConnected) {
        this.items.clear();
        if (profiles != null) {
            this.items.addAll(profiles);
        }
        this.selectedProfileId = selectedProfileId;
        this.connectedServerId = connectedServerId;
        this.vpnConnected = vpnConnected;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ImportedViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_imported_ovpn, parent, false);
        return new ImportedViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ImportedViewHolder holder, int position) {
        ImportedOvpnProfile profile = items.get(position);
        Context ctx = holder.itemView.getContext();

        boolean isSelected = profile.getId().equals(selectedProfileId);
        boolean isActive = vpnConnected && ("imp_" + profile.getId()).equals(connectedServerId);

        holder.tvName.setText(profile.getDisplayName());
        holder.tvMeta.setText(profile.getFileName() + " • " + profile.getHostSummary());
        holder.tvDate.setText(ctx.getString(R.string.import_date_format, profile.getFormattedDate()));

        if (isActive) {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_status_connected));
            holder.tvStatus.setText(R.string.server_status_active);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_status_connected));
        } else if (profile.getStatus() == ImportedOvpnProfile.ValidationStatus.VALID) {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_neon_blue));
            holder.tvStatus.setText(R.string.import_status_valid);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_neon_blue));
        } else if (profile.getStatus() == ImportedOvpnProfile.ValidationStatus.MISSING_CERTIFICATES) {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_status_warning));
            holder.tvStatus.setText(R.string.err_missing_certificates);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_status_warning));
        } else {
            holder.statusDot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.angkor_status_error));
            holder.tvStatus.setText(R.string.err_invalid_ovpn_file);
            holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.angkor_status_error));
        }

        holder.cardContainer.setBackgroundResource(
                isSelected ? R.drawable.bg_glass_card_active : R.drawable.bg_glass_card
        );

        holder.btnConnect.setText(isActive ? R.string.server_status_active : R.string.btn_connect_profile);
        holder.cardContainer.setOnClickListener(v -> listener.onSelectProfile(profile));
        holder.btnConnect.setOnClickListener(v -> listener.onConnectProfile(profile));
        holder.btnRename.setOnClickListener(v -> listener.onRenameProfile(profile));
        holder.btnDelete.setOnClickListener(v -> listener.onDeleteProfile(profile));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class ImportedViewHolder extends RecyclerView.ViewHolder {
        final View cardContainer;
        final TextView tvName;
        final TextView tvMeta;
        final TextView tvDate;
        final View statusDot;
        final TextView tvStatus;
        final ImageButton btnRename;
        final ImageButton btnDelete;
        final MaterialButton btnConnect;

        ImportedViewHolder(@NonNull View itemView) {
            super(itemView);
            cardContainer = itemView.findViewById(R.id.imported_card_container);
            tvName = itemView.findViewById(R.id.tv_imported_name);
            tvMeta = itemView.findViewById(R.id.tv_imported_meta);
            tvDate = itemView.findViewById(R.id.tv_imported_date);
            statusDot = itemView.findViewById(R.id.view_imported_status_dot);
            tvStatus = itemView.findViewById(R.id.tv_imported_status);
            btnRename = itemView.findViewById(R.id.btn_rename_imported);
            btnDelete = itemView.findViewById(R.id.btn_delete_imported);
            btnConnect = itemView.findViewById(R.id.btn_connect_imported);
        }
    }
}
