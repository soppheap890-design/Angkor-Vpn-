package com.angkor.beta;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseUser;

/**
 * Dedicated Login / Register with Google screen powered by Jetpack Credential Manager
 * and Firebase Auth.
 *
 * Adapts seamlessly to all 6 color themes, all 6 UI styles, and the 3D Angkor Wat backdrop.
 */
public class AuthActivity extends AppCompatActivity {

    public static final String EXTRA_INITIAL_MODE = "initial_mode";
    public static final String MODE_LOGIN = "login";
    public static final String MODE_REGISTER = "register";

    private boolean isRegisterMode = false;
    private boolean isLoading = false;

    private TextView tabLogin;
    private TextView tabRegister;
    private TextView tvAuthTitle;
    private TextView tvAuthSubtitle;
    private TextView tvAuthError;
    private View btnGoogleAuth;
    private View layoutGoogleBtnContent;
    private TextView tvGoogleAuthLabel;
    private ProgressBar progressGoogleAuth;
    private TextView tvSwitchHint;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_auth);

        String modeExtra = getIntent() != null ? getIntent().getStringExtra(EXTRA_INITIAL_MODE) : null;
        isRegisterMode = MODE_REGISTER.equalsIgnoreCase(modeExtra);

        bindViews();
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_auth),
                findViewById(R.id.auth_content_container),
                null
        );
        ThemeManager.applyToActivity(this);
        updateModeUi();
        styleGoogleButton();
        setupListeners();

        // Silent auto sign-in for previously authorized accounts (separate GetGoogleIdOption request)
        if (!AuthManager.getInstance().isSignedIn(this)) {
            AuthManager.getInstance().attemptAutoSignIn(this, new AuthManager.AuthCallback() {
                @Override
                public void onSuccess(@NonNull FirebaseUser user, boolean isNewRegistration) {
                    if (!isFinishing()) {
                        finishWithSuccess(user, isNewRegistration);
                    }
                }

                @Override
                public void onCancelled() {
                    // Stay on interactive Login / Register screen
                }

                @Override
                public void onError(@NonNull String message) {
                    // Silent check failed; user can tap Google button interactively
                }
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeManager.applyToActivityIfChanged(this);
        updateModeUi();
        styleGoogleButton();
    }

    private void bindViews() {
        tabLogin = findViewById(R.id.tab_auth_login);
        tabRegister = findViewById(R.id.tab_auth_register);
        tvAuthTitle = findViewById(R.id.tv_auth_title);
        tvAuthSubtitle = findViewById(R.id.tv_auth_subtitle);
        tvAuthError = findViewById(R.id.tv_auth_error);
        btnGoogleAuth = findViewById(R.id.btn_google_auth);
        layoutGoogleBtnContent = findViewById(R.id.layout_google_btn_content);
        tvGoogleAuthLabel = findViewById(R.id.tv_google_auth_label);
        progressGoogleAuth = findViewById(R.id.progress_google_auth);
        tvSwitchHint = findViewById(R.id.tv_auth_mode_switch_hint);
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_auth).setOnClickListener(v -> finish());
        findViewById(R.id.btn_continue_guest).setOnClickListener(v -> finish());

        tabLogin.setOnClickListener(v -> {
            if (isRegisterMode) {
                isRegisterMode = false;
                clearError();
                StyleManager.animateTap(v, this);
                updateModeUi();
            }
        });

        tabRegister.setOnClickListener(v -> {
            if (!isRegisterMode) {
                isRegisterMode = true;
                clearError();
                StyleManager.animateTap(v, this);
                updateModeUi();
            }
        });

        tvSwitchHint.setOnClickListener(v -> {
            isRegisterMode = !isRegisterMode;
            clearError();
            updateModeUi();
        });

        btnGoogleAuth.setOnClickListener(v -> {
            if (isLoading) {
                return;
            }
            StyleManager.animateTap(btnGoogleAuth, this);
            launchInteractiveGoogleAuth();
        });
    }

    private void launchInteractiveGoogleAuth() {
        clearError();
        setLoading(true);
        AuthManager.getInstance().signInWithGoogle(this, new AuthManager.AuthCallback() {
            @Override
            public void onSuccess(@NonNull FirebaseUser user, boolean isNewRegistration) {
                if (isFinishing()) {
                    return;
                }
                setLoading(false);
                finishWithSuccess(user, isNewRegistration);
            }

            @Override
            public void onCancelled() {
                if (isFinishing()) {
                    return;
                }
                setLoading(false);
            }

            @Override
            public void onError(@NonNull String message) {
                if (isFinishing()) {
                    return;
                }
                setLoading(false);
                showError(message);
            }
        });
    }

    private void finishWithSuccess(@NonNull FirebaseUser user, boolean isNewRegistration) {
        String label = !TextUtils.isEmpty(user.getDisplayName())
                ? user.getDisplayName()
                : (!TextUtils.isEmpty(user.getEmail()) ? user.getEmail() : getString(R.string.auth_default_user_name));
        int msgRes = (isNewRegistration || isRegisterMode)
                ? R.string.auth_msg_registered
                : R.string.auth_msg_logged_in;
        Toast.makeText(this, getString(msgRes, label), Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void updateModeUi() {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        StyleManager.UiStyle style = StyleManager.getCurrentStyle(this);
        float d = getResources().getDisplayMetrics().density;

        GradientDrawable activePill = new GradientDrawable();
        activePill.setShape(GradientDrawable.RECTANGLE);
        activePill.setCornerRadius(Math.max(6f, Math.min(24f, style.buttonCornerDp - 4f)) * d);
        activePill.setColor(theme.accent);

        if (isRegisterMode) {
            tabRegister.setBackground(activePill);
            tabRegister.setTextColor(theme.textOnAccent);
            tabLogin.setBackground(null);
            tabLogin.setTextColor(theme.textSecondary);
            tvAuthTitle.setText(R.string.auth_register_title);
            tvAuthSubtitle.setText(R.string.auth_register_subtitle);
            tvGoogleAuthLabel.setText(R.string.auth_btn_register_google);
            tvSwitchHint.setText(R.string.auth_switch_to_login);
        } else {
            tabLogin.setBackground(activePill);
            tabLogin.setTextColor(theme.textOnAccent);
            tabRegister.setBackground(null);
            tabRegister.setTextColor(theme.textSecondary);
            tvAuthTitle.setText(R.string.auth_login_title);
            tvAuthSubtitle.setText(R.string.auth_login_subtitle);
            tvGoogleAuthLabel.setText(R.string.auth_btn_login_google);
            tvSwitchHint.setText(R.string.auth_switch_to_register);
        }
        tvSwitchHint.setTextColor(theme.accentBright);
    }

    private void styleGoogleButton() {
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(this);
        StyleManager.UiStyle style = StyleManager.getCurrentStyle(this);
        float d = getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Math.min(26f, style.buttonCornerDp) * d);
        bg.setColor(0xFFFFFFFF);
        bg.setStroke(Math.max(1, Math.round((theme.isLight ? 1.2f : 1.0f) * d)),
                theme.isLight ? 0xFFD1D5DB : theme.cardBorderActive);
        btnGoogleAuth.setBackground(bg);
        tvGoogleAuthLabel.setTextColor(0xFF1F2937);
        progressGoogleAuth.setIndeterminateTintList(ColorStateList.valueOf(theme.accent));
    }

    private void setLoading(boolean loading) {
        this.isLoading = loading;
        btnGoogleAuth.setEnabled(!loading);
        btnGoogleAuth.setAlpha(loading ? 0.78f : 1.0f);
        layoutGoogleBtnContent.setVisibility(loading ? View.INVISIBLE : View.VISIBLE);
        progressGoogleAuth.setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private void showError(@NonNull String message) {
        tvAuthError.setText(message);
        tvAuthError.setVisibility(View.VISIBLE);
    }

    private void clearError() {
        tvAuthError.setText("");
        tvAuthError.setVisibility(View.GONE);
    }

    public boolean isRegisterMode() {
        return isRegisterMode;
    }

    public boolean isLoading() {
        return isLoading;
    }
}
