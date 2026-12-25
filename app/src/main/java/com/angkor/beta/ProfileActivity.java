package com.angkor.beta;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseUser;

import java.util.Locale;

/**
 * Operator profile screen showing Angkor VPN logo, Google Account Login/Register/Sync card,
 * app version, cumulative connection statistics, official Telegram support link, and developer info.
 */
public class ProfileActivity extends AppCompatActivity implements ConnectionMonitor.TelemetryListener {

    private PreferencesManager prefsManager;
    private ConnectionMonitor connectionMonitor;

    private View avatarAccountBg;
    private TextView tvAccountInitial;
    private ImageView ivAccountGoogleIcon;
    private TextView tvAccountName;
    private TextView tvAccountEmail;
    private TextView tvAccountBadge;
    private View layoutSignedOutActions;
    private View layoutSignedInActions;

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
        ThemeManager.applyToActivity(this);
        refreshAccountCard();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeManager.applyToActivityIfChanged(this);
        refreshAccountCard();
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
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_profile),
                findViewById(R.id.profile_content_container),
                findViewById(R.id.bottom_nav_bar)
        );
    }

    private void bindViews() {
        TextView tvVersion = findViewById(R.id.tv_profile_version);
        tvVersion.setText(getString(R.string.label_version, BuildConfig.VERSION_NAME));

        avatarAccountBg = findViewById(R.id.avatar_account_bg);
        tvAccountInitial = findViewById(R.id.tv_account_initial);
        ivAccountGoogleIcon = findViewById(R.id.iv_account_google_icon);
        tvAccountName = findViewById(R.id.tv_account_name);
        tvAccountEmail = findViewById(R.id.tv_account_email);
        tvAccountBadge = findViewById(R.id.tv_account_badge);
        layoutSignedOutActions = findViewById(R.id.layout_account_signed_out_actions);
        layoutSignedInActions = findViewById(R.id.layout_account_signed_in_actions);

        tvTotalTime = findViewById(R.id.tv_total_time);
        tvTotalSessions = findViewById(R.id.tv_total_sessions);
        tvTotalDownload = findViewById(R.id.tv_total_download);
        tvTotalUpload = findViewById(R.id.tv_total_upload);
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_profile).setOnClickListener(v -> finish());

        findViewById(R.id.btn_profile_login_google).setOnClickListener(v -> {
            Intent intent = new Intent(this, AuthActivity.class);
            intent.putExtra(AuthActivity.EXTRA_INITIAL_MODE, AuthActivity.MODE_LOGIN);
            startActivity(intent);
        });

        findViewById(R.id.btn_profile_register_google).setOnClickListener(v -> {
            Intent intent = new Intent(this, AuthActivity.class);
            intent.putExtra(AuthActivity.EXTRA_INITIAL_MODE, AuthActivity.MODE_REGISTER);
            startActivity(intent);
        });

        findViewById(R.id.btn_profile_sync).setOnClickListener(v -> {
            FirebaseUser user = AuthManager.getInstance().getCurrentUser(this);
            if (user == null) {
                refreshAccountCard();
                return;
            }
            UserProfileRepository.getInstance(this).syncUserProfile(this, user, (success, error) ->
                    runOnUiThread(() -> Toast.makeText(
                            this,
                            success ? R.string.auth_msg_synced : R.string.auth_msg_sync_failed,
                            Toast.LENGTH_SHORT
                    ).show()));
        });

        findViewById(R.id.btn_profile_sign_out).setOnClickListener(v ->
                AuthManager.getInstance().signOut(this, () -> {
                    refreshAccountCard();
                    Toast.makeText(this, R.string.auth_msg_signed_out, Toast.LENGTH_SHORT).show();
                }));

        findViewById(R.id.btn_profile_telegram).setOnClickListener(v -> TelegramDialogHelper.show(this));
    }

    private void refreshAccountCard() {
        if (tvAccountName == null) {
            return;
        }
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        AuthManager.AccountSnapshot account = AuthManager.getInstance().getCurrentAccount(this);

        GradientDrawable avatarCircle = new GradientDrawable();
        avatarCircle.setShape(GradientDrawable.OVAL);
        float d = getResources().getDisplayMetrics().density;

        if (account != null) {
            avatarCircle.setColor(theme.accent);
            avatarCircle.setStroke(Math.max(1, Math.round(1.5f * d)), theme.accentBright);
            avatarAccountBg.setBackground(avatarCircle);

            String initial = !TextUtils.isEmpty(account.displayName)
                    ? account.displayName.substring(0, 1).toUpperCase(Locale.US)
                    : "G";
            tvAccountInitial.setText(initial);
            tvAccountInitial.setTextColor(theme.textOnAccent);
            tvAccountInitial.setVisibility(View.VISIBLE);
            ivAccountGoogleIcon.setVisibility(View.GONE);

            tvAccountName.setText(account.displayName);
            tvAccountEmail.setText(!TextUtils.isEmpty(account.email)
                    ? account.email
                    : getString(R.string.auth_badge_connected));
            tvAccountBadge.setText(R.string.auth_badge_connected);
            tvAccountBadge.setTextColor(theme.connectedColor);
            layoutSignedOutActions.setVisibility(View.GONE);
            layoutSignedInActions.setVisibility(View.VISIBLE);
        } else {
            avatarCircle.setColor(0xFFFFFFFF);
            avatarCircle.setStroke(Math.max(1, Math.round(1.0f * d)), theme.cardBorder);
            avatarAccountBg.setBackground(avatarCircle);

            tvAccountInitial.setVisibility(View.GONE);
            ivAccountGoogleIcon.setVisibility(View.VISIBLE);

            tvAccountName.setText(R.string.auth_card_signed_out_title);
            tvAccountEmail.setText(R.string.auth_card_signed_out_desc);
            tvAccountBadge.setText(R.string.auth_badge_guest);
            tvAccountBadge.setTextColor(theme.goldAccent);
            layoutSignedOutActions.setVisibility(View.VISIBLE);
            layoutSignedInActions.setVisibility(View.GONE);
        }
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
