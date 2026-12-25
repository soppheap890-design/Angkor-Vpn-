package com.angkor.beta;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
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

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * Settings screen covering Auto Connect, Auto Reconnect, Launch VPN, Notifications,
 * Dark Theme, English/Khmer/Vietnamese language switching, About, Privacy Policy,
 * and Official Telegram Support.
 */
public class SettingsActivity extends AppCompatActivity {

    private PreferencesManager prefsManager;

    private FileManager fileManager;

    private MaterialSwitch switchAutoConnect;
    private MaterialSwitch switchAutoReconnect;
    private MaterialSwitch switchLaunchConnect;
    private MaterialSwitch switchNotifications;
    private MaterialSwitch switchAngkor3D;
    private TextView tvAccountStatus;
    private TextView tvCurrentStyle;
    private TextView tvCurrentTheme;
    private View viewThemeSwatch;
    private TextView tvCurrentLanguage;
    private TextView tvAllowFolderStatus;

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                prefsManager.setNotificationsEnabled(granted);
                switchNotifications.setChecked(granted);
                if (!granted) {
                    Toast.makeText(this, R.string.msg_notif_permission_denied, Toast.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<Uri> allowFolderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), treeUri -> {
                if (treeUri == null) {
                    Toast.makeText(this, R.string.msg_folder_permission_denied, Toast.LENGTH_SHORT).show();
                    return;
                }
                fileManager.grantFolderPermission(treeUri);
                refreshFolderPermissionState();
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
        setContentView(R.layout.activity_settings);

        prefsManager = PreferencesManager.getInstance(this);
        fileManager = FileManager.getInstance(this);

        applyInsets();
        BottomNavHelper.setup(this, BottomNavHelper.Tab.SETTINGS);
        bindViews();
        populateState();
        ThemeManager.applyToActivity(this);
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeManager.applyToActivityIfChanged(this);
        refreshAccountSummary();
        refreshStyleSummary();
        refreshThemeSummary();
        refreshFolderPermissionState();
    }

    private void applyInsets() {
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_settings),
                findViewById(R.id.settings_content_container),
                findViewById(R.id.bottom_nav_bar)
        );
    }

    private void bindViews() {
        switchAutoConnect = findViewById(R.id.switch_setting_auto_connect);
        switchAutoReconnect = findViewById(R.id.switch_setting_auto_reconnect);
        switchLaunchConnect = findViewById(R.id.switch_setting_launch_connect);
        switchNotifications = findViewById(R.id.switch_setting_notifications);
        switchAngkor3D = findViewById(R.id.switch_setting_angkor_3d);
        tvAccountStatus = findViewById(R.id.tv_account_status);
        tvCurrentStyle = findViewById(R.id.tv_current_style);
        tvCurrentTheme = findViewById(R.id.tv_current_theme);
        viewThemeSwatch = findViewById(R.id.view_theme_swatch);
        tvCurrentLanguage = findViewById(R.id.tv_current_language);
        tvAllowFolderStatus = findViewById(R.id.tv_allow_folder_status);
    }

    private void populateState() {
        switchAutoConnect.setChecked(prefsManager.isAutoConnectEnabled());
        switchAutoReconnect.setChecked(prefsManager.isAutoReconnectEnabled());
        switchLaunchConnect.setChecked(prefsManager.isConnectOnLaunchEnabled());
        switchNotifications.setChecked(prefsManager.areNotificationsEnabled());
        if (switchAngkor3D != null) {
            switchAngkor3D.setChecked(prefsManager.isAngkor3DAnimationEnabled());
        }

        String currentLang = LanguageManager.getSelectedLanguage(this);
        tvCurrentLanguage.setText(LanguageManager.getLanguageDisplayRes(currentLang));
        refreshAccountSummary();
        refreshStyleSummary();
        refreshThemeSummary();
        refreshFolderPermissionState();
    }

    private void refreshAccountSummary() {
        if (tvAccountStatus == null) {
            return;
        }
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        AuthManager.AccountSnapshot account = AuthManager.getInstance().getCurrentAccount(this);
        if (account != null) {
            tvAccountStatus.setText(android.text.TextUtils.isEmpty(account.email)
                    ? account.displayName
                    : account.email);
            tvAccountStatus.setTextColor(theme.connectedColor);
        } else {
            tvAccountStatus.setText(R.string.auth_card_signed_out_title);
            tvAccountStatus.setTextColor(theme.accent);
        }
    }

    private void refreshStyleSummary() {
        StyleManager.UiStyle style = StyleManager.getCurrentStyle(this);
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        if (tvCurrentStyle != null) {
            tvCurrentStyle.setText(style.titleRes);
            tvCurrentStyle.setTextColor(theme.accent);
        }
    }

    private void refreshThemeSummary() {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        if (tvCurrentTheme != null) {
            tvCurrentTheme.setText(theme.titleRes);
            tvCurrentTheme.setTextColor(theme.accent);
        }
        if (viewThemeSwatch != null) {
            android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dot.setColor(theme.accent);
            float d = getResources().getDisplayMetrics().density;
            dot.setStroke(Math.max(1, Math.round(1.5f * d)), theme.cardBorderActive);
            viewThemeSwatch.setBackground(dot);
        }
    }

    private void refreshFolderPermissionState() {
        if (tvAllowFolderStatus == null || fileManager == null) {
            return;
        }
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        if (fileManager.hasFolderPermission()) {
            String folderName = fileManager.getAllowedFolderName();
            tvAllowFolderStatus.setText(getString(R.string.setting_allow_folder_granted_desc, folderName));
            tvAllowFolderStatus.setTextColor(theme.accent);
        } else {
            tvAllowFolderStatus.setText(R.string.setting_allow_folder_needed_desc);
            tvAllowFolderStatus.setTextColor(theme.textSecondary);
        }
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_settings).setOnClickListener(v -> finish());

        switchAutoConnect.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                prefsManager.setAutoConnectEnabled(isChecked);
            }
        });

        switchAutoReconnect.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                prefsManager.setAutoReconnectEnabled(isChecked);
            }
        });

        switchLaunchConnect.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                prefsManager.setConnectOnLaunchEnabled(isChecked);
            }
        });

        switchNotifications.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) {
                return;
            }
            if (isChecked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
                return;
            }
            prefsManager.setNotificationsEnabled(isChecked);
        });

        if (switchAngkor3D != null) {
            switchAngkor3D.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (buttonView.isPressed()) {
                    prefsManager.setAngkor3DAnimationEnabled(isChecked);
                }
            });
        }

        findViewById(R.id.row_google_account).setOnClickListener(v -> {
            Class<?> target = AuthManager.getInstance().isSignedIn(this)
                    ? ProfileActivity.class
                    : AuthActivity.class;
            startActivity(new Intent(this, target));
        });

        findViewById(R.id.row_ui_style).setOnClickListener(v ->
                startActivity(new Intent(this, StyleActivity.class)));

        findViewById(R.id.row_app_theme).setOnClickListener(v ->
                startActivity(new Intent(this, ThemeActivity.class)));

        findViewById(R.id.row_allow_folder).setOnClickListener(v -> handleAllowFolderClick());
        findViewById(R.id.row_language).setOnClickListener(v -> showLanguageDialog());
        findViewById(R.id.row_about).setOnClickListener(v -> showAboutDialog());
        findViewById(R.id.row_privacy).setOnClickListener(v -> showPrivacyDialog());
        findViewById(R.id.row_telegram_settings).setOnClickListener(v -> openTelegramSupport());
        findViewById(R.id.row_clear_temp).setOnClickListener(v -> {
            int cleared = FileManager.getInstance(this).clearTemporaryFiles();
            Toast.makeText(this, getString(R.string.msg_temp_cleared, cleared), Toast.LENGTH_SHORT).show();
        });
    }

    private void handleAllowFolderClick() {
        if (fileManager.hasFolderPermission()) {
            String allowedName = fileManager.getAllowedFolderName();
            ThemeManager.showStyledDialog(
                    ThemeManager.createDialogBuilder(this)
                            .setTitle(R.string.dialog_manage_folder_title)
                            .setMessage(getString(R.string.dialog_manage_folder_message, allowedName))
                            .setPositiveButton(R.string.btn_change_folder, (dialog, which) ->
                                    allowFolderLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                            .setNeutralButton(R.string.btn_revoke_folder, (dialog, which) -> {
                                fileManager.revokeFolderPermission();
                                refreshFolderPermissionState();
                                Toast.makeText(this, R.string.msg_folder_permission_revoked, Toast.LENGTH_SHORT).show();
                            })
                            .setNegativeButton(R.string.btn_close, null),
                    this
            );
        } else {
            ThemeManager.showStyledDialog(
                    ThemeManager.createDialogBuilder(this)
                            .setTitle(R.string.dialog_allow_folder_title)
                            .setMessage(R.string.dialog_allow_folder_message)
                            .setPositiveButton(R.string.btn_allow, (dialog, which) ->
                                    allowFolderLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                            .setNegativeButton(R.string.action_cancel_dialog, null),
                    this
            );
        }
    }

    private void showLanguageDialog() {
        final String[] codes = new String[]{
                LanguageManager.LANG_EN,
                LanguageManager.LANG_KM,
                LanguageManager.LANG_VI
        };
        final String[] labels = new String[]{
                getString(R.string.lang_english),
                getString(R.string.lang_khmer),
                getString(R.string.lang_vietnamese)
        };

        String currentLang = LanguageManager.getSelectedLanguage(this);
        int checked = 0;
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equalsIgnoreCase(currentLang)) {
                checked = i;
                break;
            }
        }

        ThemeManager.showStyledDialog(
                ThemeManager.createDialogBuilder(this)
                        .setTitle(R.string.setting_language)
                        .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                            String selectedCode = codes[which];
                            LanguageManager.setLanguage(this, selectedCode);
                            tvCurrentLanguage.setText(LanguageManager.getLanguageDisplayRes(selectedCode));
                            dialog.dismiss();
                        })
                        .setNegativeButton(R.string.action_cancel_dialog, null),
                this
        );
    }

    private void showAboutDialog() {
        ThemeManager.showStyledDialog(
                ThemeManager.createDialogBuilder(this)
                        .setTitle(R.string.setting_about)
                        .setMessage(getString(R.string.about_text, BuildConfig.VERSION_NAME))
                        .setPositiveButton(R.string.btn_close, null),
                this
        );
    }

    private void showPrivacyDialog() {
        ThemeManager.showStyledDialog(
                ThemeManager.createDialogBuilder(this)
                        .setTitle(R.string.setting_privacy)
                        .setMessage(R.string.privacy_text)
                        .setPositiveButton(R.string.btn_close, null),
                this
        );
    }

    private void openTelegramSupport() {
        TelegramDialogHelper.show(this);
    }
}
