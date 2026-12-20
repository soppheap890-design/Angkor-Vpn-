package com.angkor.beta;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.ImageViewCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import com.google.android.material.button.MaterialButton;

/**
 * Interface Style selector screen letting users choose between:
 *  - iOS Style – Liquid Glass
 *  - Android Style – Material Design
 *
 * Previews changes live on real controls (cards, preview image frames, switch, buttons, blur,
 * and particles) before saving. Never recreates Activities or disconnects an active VPN session.
 */
public class StyleActivity extends AppCompatActivity {

    private StyleManager.UiStyle savedStyle;
    private StyleManager.UiStyle previewStyle;
    private ThemeManager.AppTheme activeTheme;

    private View cardIos;
    private View cardAndroid;
    private ImageView ivPreviewIos;
    private ImageView ivPreviewAndroid;
    private View badgeCheckIos;
    private View badgeCheckAndroid;
    private ImageView ivCheckIos;
    private ImageView ivCheckAndroid;
    private TextView tvIosState;
    private TextView tvAndroidState;
    private TextView tvPreviewBadge;
    private TextView tvComboSubtitle;
    private TextView tvActiveThemeName;
    private View viewThemeSwatch;
    private MaterialButton btnRestoreStyle;
    private MaterialButton btnApplyStyle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_style);

        activeTheme = ThemeManager.getCurrentTheme(this);
        savedStyle = StyleManager.getCurrentStyle(this);
        previewStyle = savedStyle;

        bindViews();
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_style),
                findViewById(R.id.style_content_container),
                findViewById(R.id.style_action_bar)
        );

        applyPreviewState(previewStyle, false);
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeManager.AppTheme latestTheme = ThemeManager.getCurrentTheme(this);
        if (latestTheme != activeTheme) {
            activeTheme = latestTheme;
            applyPreviewState(previewStyle, true);
        }
    }

    private void bindViews() {
        cardIos = findViewById(R.id.card_style_ios);
        cardAndroid = findViewById(R.id.card_style_android);
        ivPreviewIos = findViewById(R.id.iv_style_preview_ios);
        ivPreviewAndroid = findViewById(R.id.iv_style_preview_android);
        badgeCheckIos = findViewById(R.id.badge_check_ios);
        badgeCheckAndroid = findViewById(R.id.badge_check_android);
        ivCheckIos = findViewById(R.id.iv_check_ios);
        ivCheckAndroid = findViewById(R.id.iv_check_android);
        tvIosState = findViewById(R.id.tv_style_ios_state);
        tvAndroidState = findViewById(R.id.tv_style_android_state);
        tvPreviewBadge = findViewById(R.id.tv_style_preview_badge);
        tvComboSubtitle = findViewById(R.id.tv_style_combo_subtitle);
        tvActiveThemeName = findViewById(R.id.tv_style_active_theme_name);
        viewThemeSwatch = findViewById(R.id.view_style_theme_swatch);
        btnRestoreStyle = findViewById(R.id.btn_restore_style);
        btnApplyStyle = findViewById(R.id.btn_apply_style);
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_style).setOnClickListener(v -> finish());

        cardIos.setOnClickListener(v -> onStyleCardTapped(StyleManager.UiStyle.LIQUID_GLASS, v));
        cardAndroid.setOnClickListener(v -> onStyleCardTapped(StyleManager.UiStyle.MATERIAL_DESIGN, v));

        findViewById(R.id.row_open_themes).setOnClickListener(v ->
                startActivity(new Intent(this, ThemeActivity.class)));

        findViewById(R.id.btn_style_sample_primary).setOnClickListener(v ->
                animateControlTap(v, previewStyle));
        findViewById(R.id.btn_style_sample_outline).setOnClickListener(v ->
                animateControlTap(v, previewStyle));

        btnRestoreStyle.setOnClickListener(v -> {
            previewStyle = StyleManager.restorePreviousStyle(this);
            savedStyle = previewStyle;
            applyPreviewState(previewStyle, true);
            Toast.makeText(
                    this,
                    getString(R.string.msg_style_applied, getString(savedStyle.titleRes)),
                    Toast.LENGTH_SHORT
            ).show();
        });

        btnApplyStyle.setOnClickListener(v -> {
            StyleManager.saveStyle(this, previewStyle);
            savedStyle = previewStyle;
            applyPreviewState(savedStyle, true);
            animateControlTap(btnApplyStyle, savedStyle);
            Toast.makeText(
                    this,
                    getString(R.string.msg_style_applied, getString(savedStyle.titleRes)),
                    Toast.LENGTH_SHORT
            ).show();
        });
    }

    private void onStyleCardTapped(StyleManager.UiStyle tapped, View cardView) {
        previewStyle = tapped;
        animateControlTap(cardView, tapped);
        applyPreviewState(previewStyle, true);
    }

    private void animateControlTap(View view, StyleManager.UiStyle style) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        if (style == StyleManager.UiStyle.LIQUID_GLASS) {
            view.animate()
                    .scaleX(0.95f)
                    .scaleY(0.95f)
                    .setDuration(80)
                    .withEndAction(() -> view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setInterpolator(new OvershootInterpolator(2.0f))
                            .setDuration(220)
                            .start())
                    .start();
        } else {
            view.animate()
                    .scaleX(0.98f)
                    .scaleY(0.98f)
                    .setDuration(65)
                    .withEndAction(() -> view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setInterpolator(new FastOutSlowInInterpolator())
                            .setDuration(140)
                            .start())
                    .start();
        }
    }

    private void applyPreviewState(StyleManager.UiStyle style, boolean animate) {
        ThemeManager.applyToActivity(this, activeTheme, style, animate);

        // Clip 4:3 preview images smoothly to match the active card geometry
        float imageRadiusDp = style.usesGlassEffects ? 16f : 12f;
        clipRoundedImage(ivPreviewIos, imageRadiusDp);
        clipRoundedImage(ivPreviewAndroid, imageRadiusDp);

        // Update combo subtitle (e.g., "iOS Style – Liquid Glass • Neon Cyber")
        tvComboSubtitle.setText(getString(style.titleRes) + "  •  " + getString(activeTheme.titleRes));

        // Active theme shortcut row details
        tvActiveThemeName.setText(activeTheme.titleRes);
        tvActiveThemeName.setTextColor(activeTheme.accent);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(activeTheme.accent);
        float d = getResources().getDisplayMetrics().density;
        dot.setStroke(Math.max(1, Math.round(1.5f * d)), activeTheme.cardBorderActive);
        viewThemeSwatch.setBackground(dot);

        boolean isSaved = style == savedStyle;
        tvPreviewBadge.setText(isSaved ? R.string.style_badge_active : R.string.style_badge_preview);
        tvPreviewBadge.setTextColor(isSaved ? activeTheme.goldAccent : activeTheme.accentBright);

        btnApplyStyle.setText(isSaved ? R.string.btn_style_applied : R.string.btn_apply_style);
        btnApplyStyle.setAlpha(isSaved ? 0.85f : 1.0f);

        boolean canRestore = StyleManager.hasPreviousStyle(this) || savedStyle != StyleManager.DEFAULT_STYLE;
        btnRestoreStyle.setAlpha(canRestore ? 1.0f : 0.6f);

        updateCardState(
                cardIos,
                StyleManager.UiStyle.LIQUID_GLASS,
                style,
                badgeCheckIos,
                ivCheckIos,
                tvIosState
        );
        updateCardState(
                cardAndroid,
                StyleManager.UiStyle.MATERIAL_DESIGN,
                style,
                badgeCheckAndroid,
                ivCheckAndroid,
                tvAndroidState
        );
    }

    private void updateCardState(
            View card,
            StyleManager.UiStyle cardStyle,
            StyleManager.UiStyle activePreview,
            View checkBadge,
            ImageView ivCheck,
            TextView tvState) {
        boolean isSelected = cardStyle == activePreview;
        boolean isCurrentSaved = cardStyle == savedStyle;

        ThemeManager.applyToCard(card, activeTheme, isSelected, activePreview);

        if (isSelected) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(activeTheme.accent);
            checkBadge.setBackground(circle);
            ImageViewCompat.setImageTintList(ivCheck, ColorStateList.valueOf(activeTheme.textOnAccent));

            if (checkBadge.getVisibility() != View.VISIBLE) {
                checkBadge.setVisibility(View.VISIBLE);
                checkBadge.setScaleX(0.4f);
                checkBadge.setScaleY(0.4f);
                checkBadge.setAlpha(0f);
                checkBadge.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setInterpolator(activePreview.usesGlassEffects
                                ? new OvershootInterpolator(2.2f)
                                : new FastOutSlowInInterpolator())
                        .setDuration(activePreview.usesGlassEffects ? 230 : 160)
                        .start();
            } else {
                checkBadge.setScaleX(1f);
                checkBadge.setScaleY(1f);
                checkBadge.setAlpha(1f);
            }
        } else {
            checkBadge.setVisibility(View.INVISIBLE);
        }

        if (isCurrentSaved) {
            tvState.setText(R.string.style_badge_active);
            tvState.setTextColor(activeTheme.goldAccent);
        } else if (isSelected) {
            tvState.setText(R.string.style_badge_preview);
            tvState.setTextColor(activeTheme.accentBright);
        } else {
            tvState.setText("");
        }
    }

    private void clipRoundedImage(ImageView imageView, float radiusDp) {
        if (imageView == null) {
            return;
        }
        final float radiusPx = radiusDp * getResources().getDisplayMetrics().density;
        imageView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        imageView.setClipToOutline(true);
    }

    public StyleManager.UiStyle getPreviewStyle() {
        return previewStyle;
    }

    public StyleManager.UiStyle getSavedStyle() {
        return savedStyle;
    }
}
