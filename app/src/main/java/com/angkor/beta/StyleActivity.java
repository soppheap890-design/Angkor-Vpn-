package com.angkor.beta;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.ImageViewCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

/**
 * Multi-Style Interface selector screen presenting all 6 distinct visual "faces":
 *  - iOS Style – Liquid Glass
 *  - Android Style – Material Design
 *  - Less – Minimal Architecture
 *  - Cyber HUD – Tactical Neon
 *  - Royal Khmer – Gold Signature
 *  - Soft Cloud – Plush Glass
 *
 * Previews changes live across real controls (cards, preview image frames, connect ring face,
 * switch, buttons, blur, and particles) before saving. Never recreates Activities or disconnects
 * an active VPN session.
 */
public class StyleActivity extends AppCompatActivity {

    private static final class StyleCardHolder {
        final StyleManager.UiStyle style;
        final View card;
        final ImageView ivPreview;
        final TextView tvTag;
        final View badgeCheck;
        final ImageView ivCheck;
        final TextView tvName;
        final TextView tvState;
        final TextView tvDesc;

        StyleCardHolder(
                StyleManager.UiStyle style,
                View card,
                ImageView ivPreview,
                TextView tvTag,
                View badgeCheck,
                ImageView ivCheck,
                TextView tvName,
                TextView tvState,
                TextView tvDesc) {
            this.style = style;
            this.card = card;
            this.ivPreview = ivPreview;
            this.tvTag = tvTag;
            this.badgeCheck = badgeCheck;
            this.ivCheck = ivCheck;
            this.tvName = tvName;
            this.tvState = tvState;
            this.tvDesc = tvDesc;
        }
    }

    private StyleManager.UiStyle savedStyle;
    private StyleManager.UiStyle previewStyle;
    private ThemeManager.AppTheme activeTheme;

    private final List<StyleCardHolder> cardHolders = new ArrayList<>();
    private LinearLayout containerStyleCards;
    private NeonConnectionRingView ringSamplePreview;
    private TextView tvSampleFaceName;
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
        buildStyleCards();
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
        containerStyleCards = findViewById(R.id.container_style_cards);
        ringSamplePreview = findViewById(R.id.ring_style_sample_preview);
        tvSampleFaceName = findViewById(R.id.tv_style_sample_face_name);
        tvPreviewBadge = findViewById(R.id.tv_style_preview_badge);
        tvComboSubtitle = findViewById(R.id.tv_style_combo_subtitle);
        tvActiveThemeName = findViewById(R.id.tv_style_active_theme_name);
        viewThemeSwatch = findViewById(R.id.view_style_theme_swatch);
        btnRestoreStyle = findViewById(R.id.btn_restore_style);
        btnApplyStyle = findViewById(R.id.btn_apply_style);

        if (ringSamplePreview != null) {
            ringSamplePreview.setVpnState(OpenVpnManager.VpnState.CONNECTED);
        }
    }

    private void buildStyleCards() {
        containerStyleCards.removeAllViews();
        cardHolders.clear();
        LayoutInflater inflater = LayoutInflater.from(this);

        for (StyleManager.UiStyle style : StyleManager.UiStyle.values()) {
            View card = inflater.inflate(R.layout.item_style_card, containerStyleCards, false);
            card.setId(getCardIdForStyle(style));

            ImageView ivPreview = card.findViewById(R.id.iv_style_item_preview);
            ivPreview.setId(getPreviewImageIdForStyle(style));
            ivPreview.setImageResource(style.previewImageRes);
            ivPreview.setContentDescription(getString(getPreviewContentDescRes(style)));

            TextView tvTag = card.findViewById(R.id.tv_style_item_tag);
            tvTag.setText(style.badgeRes);

            View badgeCheck = card.findViewById(R.id.badge_style_item_check);
            ImageView ivCheck = card.findViewById(R.id.iv_style_item_check);

            TextView tvName = card.findViewById(R.id.tv_style_item_name);
            tvName.setText(style.titleRes);

            TextView tvState = card.findViewById(R.id.tv_style_item_state);

            TextView tvDesc = card.findViewById(R.id.tv_style_item_desc);
            tvDesc.setText(style.descRes);

            card.setOnClickListener(v -> onStyleCardTapped(style, v));
            containerStyleCards.addView(card);

            cardHolders.add(new StyleCardHolder(
                    style, card, ivPreview, tvTag, badgeCheck, ivCheck, tvName, tvState, tvDesc
            ));
        }
    }

    private int getCardIdForStyle(StyleManager.UiStyle style) {
        switch (style) {
            case LIQUID_GLASS:
                return R.id.card_style_ios;
            case MATERIAL_DESIGN:
                return R.id.card_style_android;
            case MINIMAL_LESS:
                return R.id.card_style_minimal;
            case CYBER_HUD:
                return R.id.card_style_cyber;
            case ROYAL_KHMER:
                return R.id.card_style_royal;
            case SOFT_CLOUD:
            default:
                return R.id.card_style_cloud;
        }
    }

    private int getPreviewImageIdForStyle(StyleManager.UiStyle style) {
        switch (style) {
            case LIQUID_GLASS:
                return R.id.iv_style_preview_ios;
            case MATERIAL_DESIGN:
                return R.id.iv_style_preview_android;
            case MINIMAL_LESS:
                return R.id.iv_style_preview_minimal;
            case CYBER_HUD:
                return R.id.iv_style_preview_cyber;
            case ROYAL_KHMER:
                return R.id.iv_style_preview_royal;
            case SOFT_CLOUD:
            default:
                return R.id.iv_style_preview_cloud;
        }
    }

    private int getPreviewContentDescRes(StyleManager.UiStyle style) {
        switch (style) {
            case LIQUID_GLASS:
                return R.string.cd_style_preview_ios;
            case MATERIAL_DESIGN:
                return R.string.cd_style_preview_android;
            case MINIMAL_LESS:
                return R.string.cd_style_preview_minimal;
            case CYBER_HUD:
                return R.string.cd_style_preview_cyber;
            case ROYAL_KHMER:
                return R.string.cd_style_preview_royal;
            case SOFT_CLOUD:
            default:
                return R.string.cd_style_preview_cloud;
        }
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_style).setOnClickListener(v -> finish());

        findViewById(R.id.row_open_themes).setOnClickListener(v ->
                startActivity(new Intent(this, ThemeActivity.class)));

        findViewById(R.id.btn_style_sample_primary).setOnClickListener(v ->
                StyleManager.animateTap(v, previewStyle));
        findViewById(R.id.btn_style_sample_outline).setOnClickListener(v ->
                StyleManager.animateTap(v, previewStyle));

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
            StyleManager.animateTap(btnApplyStyle, savedStyle);
            Toast.makeText(
                    this,
                    getString(R.string.msg_style_applied, getString(savedStyle.titleRes)),
                    Toast.LENGTH_SHORT
            ).show();
        });
    }

    private void onStyleCardTapped(StyleManager.UiStyle tapped, View cardView) {
        previewStyle = tapped;
        StyleManager.animateTap(cardView, tapped);
        applyPreviewState(previewStyle, true);
    }

    private void applyPreviewState(StyleManager.UiStyle style, boolean animate) {
        ThemeManager.applyToActivity(this, activeTheme, style, animate);

        // Clip 4:3 preview images smoothly to match each style face geometry
        float imageRadiusDp = Math.max(4f, Math.min(22f, style.cardCornerDp - 6f));
        for (StyleCardHolder holder : cardHolders) {
            clipRoundedImage(holder.ivPreview, imageRadiusDp);
        }

        if (ringSamplePreview != null) {
            ringSamplePreview.setTheme(activeTheme);
            ringSamplePreview.setRingFace(style.ringFace);
            ringSamplePreview.setVpnState(OpenVpnManager.VpnState.CONNECTED);
        }
        if (tvSampleFaceName != null) {
            tvSampleFaceName.setText(style.titleRes);
        }

        // Update combo subtitle (e.g., "Less – Minimal Architecture • Neon Cyber")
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

        for (StyleCardHolder holder : cardHolders) {
            updateCardState(holder, style);
        }
    }

    private void updateCardState(StyleCardHolder holder, StyleManager.UiStyle activePreview) {
        boolean isSelected = holder.style == activePreview;
        boolean isCurrentSaved = holder.style == savedStyle;

        ThemeManager.applyToCard(holder.card, activeTheme, isSelected, activePreview);

        if (isSelected) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(holder.style.goldTrim ? activeTheme.goldAccent : activeTheme.accent);
            holder.badgeCheck.setBackground(circle);
            ImageViewCompat.setImageTintList(
                    holder.ivCheck, ColorStateList.valueOf(activeTheme.textOnAccent));

            if (holder.badgeCheck.getVisibility() != View.VISIBLE) {
                holder.badgeCheck.setVisibility(View.VISIBLE);
                holder.badgeCheck.setScaleX(0.4f);
                holder.badgeCheck.setScaleY(0.4f);
                holder.badgeCheck.setAlpha(0f);
                holder.badgeCheck.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setInterpolator(activePreview.usesGlassEffects
                                ? new OvershootInterpolator(2.2f)
                                : new FastOutSlowInInterpolator())
                        .setDuration(activePreview.usesGlassEffects ? 230 : 160)
                        .start();
            } else {
                holder.badgeCheck.setScaleX(1f);
                holder.badgeCheck.setScaleY(1f);
                holder.badgeCheck.setAlpha(1f);
            }
        } else {
            holder.badgeCheck.setVisibility(View.INVISIBLE);
        }

        if (isCurrentSaved) {
            holder.tvState.setText(R.string.style_badge_active);
            holder.tvState.setTextColor(activeTheme.goldAccent);
        } else if (isSelected) {
            holder.tvState.setText(R.string.style_badge_preview);
            holder.tvState.setTextColor(activeTheme.accentBright);
        } else {
            holder.tvState.setText("");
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
