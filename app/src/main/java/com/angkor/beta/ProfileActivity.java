package com.angkor.beta;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Operator profile screen showing Angkor VPN logo, app version, cumulative connection statistics,
 * official Telegram support link, and developer information.
 */
public class ProfileActivity extends AppCompatActivity implements ConnectionMonitor.TelemetryListener {

    private PreferencesManager prefsManager;
    private ConnectionMonitor connectionMonitor;

    private TextView tvTotalTime;
    private TextView tvTotalSessions;
    private TextView tvTotalDownload;
    private TextView tvTotalUpload;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        prefsManager = PreferencesManager.getInstance(this);
        connectionMonitor = ConnectionMonitor.getInstance(this);

        applyInsets();
        BottomNavHelper.setup(this, BottomNavHelper.Tab.PROFILE);
        bindViews();
        setupListeners();
    }

    @Override
    protected void onStart() {
        super.onStart();
        connectionMonitor.addListener(this);
    }

    @Override
    protected void onStop() {
        connectionMonitor.removeListener(this);
        super.onStop();
    }

    private void applyInsets() {
        View container = findViewById(R.id.profile_content_container);
        final View bottomNav = findViewById(R.id.bottom_nav_bar);
        final int l = container.getPaddingLeft();
        final int t = container.getPaddingTop();
        final int r = container.getPaddingRight();
        final int b = container.getPaddingBottom();
        final int nl = bottomNav != null ? bottomNav.getPaddingLeft() : 0;
        final int nt = bottomNav != null ? bottomNav.getPaddingTop() : 0;
        final int nr = bottomNav != null ? bottomNav.getPaddingRight() : 0;
        final int nb = bottomNav != null ? bottomNav.getPaddingBottom() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_profile), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            container.setPadding(l + bars.left, t + bars.top, r + bars.right, b);
            if (bottomNav != null) {
                bottomNav.setPadding(nl + bars.left, nt, nr + bars.right, nb + bars.bottom);
            }
            return insets;
        });
    }

    private void bindViews() {
        TextView tvVersion = findViewById(R.id.tv_profile_version);
        tvVersion.setText(getString(R.string.label_version, BuildConfig.VERSION_NAME));

        tvTotalTime = findViewById(R.id.tv_total_time);
        tvTotalSessions = findViewById(R.id.tv_total_sessions);
        tvTotalDownload = findViewById(R.id.tv_total_download);
        tvTotalUpload = findViewById(R.id.tv_total_upload);
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_profile).setOnClickListener(v -> finish());

        findViewById(R.id.btn_profile_telegram).setOnClickListener(v -> {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.telegram_url)));
                startActivity(intent);
            } catch (Exception ignored) {
            }
        });
    }

    @Override
    public void onTelemetryUpdated(
            long elapsedSeconds,
            long rxBytesPerSec,
            long txBytesPerSec,
            long totalRxBytes,
            long totalTxBytes) {
        long combinedTime = prefsManager.getTotalConnectedSeconds() + elapsedSeconds;
        long combinedRx = prefsManager.getTotalDownloadBytes() + totalRxBytes;
        long combinedTx = prefsManager.getTotalUploadBytes() + totalTxBytes;

        tvTotalTime.setText(ConnectionMonitor.formatDuration(combinedTime));
        tvTotalSessions.setText(String.valueOf(prefsManager.getTotalSessions()));
        tvTotalDownload.setText(ConnectionMonitor.formatBytes(combinedRx));
        tvTotalUpload.setText(ConnectionMonitor.formatBytes(combinedTx));
    }

    @Override
    public void onNetworkAvailabilityChanged(boolean available) {
        // Not needed on profile screen
    }
}
