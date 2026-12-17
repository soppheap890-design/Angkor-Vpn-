package com.angkor.beta;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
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
import com.google.android.material.textfield.TextInputEditText;

/**
 * Settings screen covering Auto Connect, Auto Reconnect, Launch VPN, Notifications,
 * Dark Theme, English/Khmer language, Server Config API endpoint, About, and Privacy Policy.
 */
public class SettingsActivity extends AppCompatActivity {

    private PreferencesManager prefsManager;

    private MaterialSwitch switchAutoConnect;
    private MaterialSwitch switchAutoReconnect;
    private MaterialSwitch switchLaunchConnect;
    private MaterialSwitch switchNotifications;
    private MaterialSwitch switchDarkTheme;
    private TextView tvCurrentLanguage;
    private TextView tvApiUrlValue;

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                prefsManager.setNotificationsEnabled(granted);
                switchNotifications.setChecked(granted);
                if (!granted) {
                    Toast.makeText(this, R.string.msg_notif_permission_denied, Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        prefsManager = PreferencesManager.getInstance(this);

        applyInsets();
        bindViews();
        populateState();
        setupListeners();
    }

    private void applyInsets() {
        View container = findViewById(R.id.settings_content_container);
        final int l = container.getPaddingLeft();
        final int t = container.getPaddingTop();
        final int r = container.getPaddingRight();
        final int b = container.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_settings), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            container.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom);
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
        tvApiUrlValue = findViewById(R.id.tv_api_url_value);
    }

    private void populateState() {
        switchAutoConnect.setChecked(prefsManager.isAutoConnectEnabled());
        switchAutoReconnect.setChecked(prefsManager.isAutoReconnectEnabled());
        switchLaunchConnect.setChecked(prefsManager.isConnectOnLaunchEnabled());
        switchNotifications.setChecked(prefsManager.areNotificationsEnabled());
        switchDarkTheme.setChecked(prefsManager.isDarkThemeEnabled());

        boolean isKhmer = "km".equalsIgnoreCase(prefsManager.getLanguageCode());
        tvCurrentLanguage.setText(isKhmer ? R.string.lang_khmer : R.string.lang_english);

        String apiUrl = prefsManager.getServerApiUrl();
        tvApiUrlValue.setText(TextUtils.isEmpty(apiUrl)
                ? getString(R.string.setting_api_url_not_set)
                : apiUrl);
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

        findViewById(R.id.row_language).setOnClickListener(v -> showLanguageDialog());
        findViewById(R.id.row_api_url).setOnClickListener(v -> showApiUrlDialog());
        findViewById(R.id.row_about).setOnClickListener(v -> showAboutDialog());
        findViewById(R.id.row_privacy).setOnClickListener(v -> showPrivacyDialog());
    }

    private void showLanguageDialog() {
        String[] labels = new String[]{
                getString(R.string.lang_english),
                getString(R.string.lang_khmer)
        };
        int checked = "km".equalsIgnoreCase(prefsManager.getLanguageCode()) ? 1 : 0;

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_language)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    String langCode = which == 1 ? "km" : "en";
                    prefsManager.setLanguageCode(langCode);
                    AngkorVpnApplication.applyLanguage(langCode);
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void showApiUrlDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_api_url, null);
        TextInputEditText etUrl = view.findViewById(R.id.et_api_url);
        etUrl.setText(prefsManager.getServerApiUrl());

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_api_url)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.btn_save, (d, w) -> {
                    String url = etUrl.getText() != null ? etUrl.getText().toString().trim() : "";
                    prefsManager.setServerApiUrl(url);
                    populateState();
                })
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
}
