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
    private MaterialSwitch switchDarkTheme;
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
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFolderPermissionState();
    }

    private void applyInsets() {
        View container = findViewById(R.id.settings_content_container);
        final View bottomNav = findViewById(R.id.bottom_nav_bar);
        final int l = container.getPaddingLeft();
        final int t = container.getPaddingTop();
        final int r = container.getPaddingRight();
        final int b = container.getPaddingBottom();
        final int nl = bottomNav != null ? bottomNav.getPaddingLeft() : 0;
        final int nt = bottomNav != null ? bottomNav.getPaddingTop() : 0;
        final int nr = bottomNav != null ? bottomNav.getPaddingRight() : 0;
        final int nb = bottomNav != null ? bottomNav.getPaddingBottom() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_settings), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            container.setPadding(l + bars.left, t + bars.top, r + bars.right, b);
            if (bottomNav != null) {
                bottomNav.setPadding(nl + bars.left, nt, nr + bars.right, nb + bars.bottom);
            }
            return insets;
        });
    }

    private void bindViews() {
        switchAutoConnect = findViewById(R.id.switch_setting_auto_connect);
        switchAutoReconnect = findViewById(R.id.switch_setting_auto_reconnect);
        switchLaunchConnect = findViewById(R.id.switch_setting_launch_connect);
        switchNotifications = findViewById(R.id.switch_setting_notifications);
        switchDarkTheme = findViewById(R.id.switch_setting_dark_theme);
        tvCurrentLanguage = findViewById(R.id.tv_current_language);
        tvAllowFolderStatus = findViewById(R.id.tv_allow_folder_status);
    }

    private void populateState() {
        switchAutoConnect.setChecked(prefsManager.isAutoConnectEnabled());
        switchAutoReconnect.setChecked(prefsManager.isAutoReconnectEnabled());
        switchLaunchConnect.setChecked(prefsManager.isConnectOnLaunchEnabled());
        switchNotifications.setChecked(prefsManager.areNotificationsEnabled());
        switchDarkTheme.setChecked(prefsManager.isDarkThemeEnabled());

        String currentLang = LanguageManager.getSelectedLanguage(this);
        tvCurrentLanguage.setText(LanguageManager.getLanguageDisplayRes(currentLang));
        refreshFolderPermissionState();
    }

    private void refreshFolderPermissionState() {
        if (tvAllowFolderStatus == null || fileManager == null) {
            return;
        }
        if (fileManager.hasFolderPermission()) {
            String folderName = fileManager.getAllowedFolderName();
            tvAllowFolderStatus.setText(getString(R.string.setting_allow_folder_granted_desc, folderName));
            tvAllowFolderStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_neon_blue));
        } else {
            tvAllowFolderStatus.setText(R.string.setting_allow_folder_needed_desc);
            tvAllowFolderStatus.setTextColor(ContextCompat.getColor(this, R.color.angkor_text_secondary));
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

        switchDarkTheme.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) {
                return;
            }
            prefsManager.setDarkThemeEnabled(isChecked);
            AngkorVpnApplication.applyTheme(isChecked);
        });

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
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dialog_manage_folder_title)
                    .setMessage(getString(R.string.dialog_manage_folder_message, allowedName))
                    .setPositiveButton(R.string.btn_change_folder, (dialog, which) ->
                            allowFolderLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                    .setNeutralButton(R.string.btn_revoke_folder, (dialog, which) -> {
                        fileManager.revokeFolderPermission();
                        refreshFolderPermissionState();
                        Toast.makeText(this, R.string.msg_folder_permission_revoked, Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(R.string.btn_close, null)
                    .show();
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dialog_allow_folder_title)
                    .setMessage(R.string.dialog_allow_folder_message)
                    .setPositiveButton(R.string.btn_allow, (dialog, which) ->
                            allowFolderLauncher.launch(fileManager.getSuggestedInitialFolderUri()))
                    .setNegativeButton(R.string.action_cancel_dialog, null)
                    .show();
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

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_language)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    String selectedCode = codes[which];
                    LanguageManager.setLanguage(this, selectedCode);
                    tvCurrentLanguage.setText(LanguageManager.getLanguageDisplayRes(selectedCode));
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.action_cancel_dialog, null)
                .show();
    }

    private void showAboutDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_about)
                .setMessage(getString(R.string.about_text, BuildConfig.VERSION_NAME))
                .setPositiveButton(R.string.btn_close, null)
                .show();
    }

    private void showPrivacyDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_privacy)
                .setMessage(R.string.privacy_text)
                .setPositiveButton(R.string.btn_close, null)
                .show();
    }

    private void openTelegramSupport() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.telegram_url)));
            startActivity(intent);
        } catch (Exception ignored) {
        }
    }
}
