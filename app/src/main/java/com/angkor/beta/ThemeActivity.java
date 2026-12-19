package com.angkor.beta;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.button.MaterialButton;

import java.util.EnumMap;
import java.util.Map;

/**
 * Theme Settings screen displaying 6 selectable themes with live mini UI previews, color swatches,
 * animated selection checkmarks, instant live preview before applying, and Default Theme reset.
 * Never recreates Activities or disconnects active VPN sessions.
 */
public class ThemeActivity extends AppCompatActivity {

    private final Map<ThemeManager.AppTheme, View> cardViews = new EnumMap<>(ThemeManager.AppTheme.class);

    private ThemeManager.AppTheme savedTheme;
    private ThemeManager.AppTheme previewTheme;

    private LinearLayout gridContainer;
    private TextView tvPreviewBadge;
    private MaterialButton btnDefaultTheme;
    private MaterialButton btnApplyTheme;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_theme);

        savedTheme = ThemeManager.getCurrentTheme(this);
        previewTheme = savedTheme;

        bindViews();
        GlassBlurHelper.applySubtleBackgroundBlur(findViewById(R.id.iv_temple_bg));
        GlassBlurHelper.applyFloatingNavInsets(
                findViewById(R.id.root_theme),
                findViewById(R.id.theme_content_container),
                findViewById(R.id.theme_action_bar)
        );

        buildThemeGrid();
        applyPreviewState(previewTheme, false);
        setupListeners();
    }

    private void bindViews() {
        gridContainer = findViewById(R.id.theme_grid_container);
        tvPreviewBadge = findViewById(R.id.tv_theme_preview_badge);
        btnDefaultTheme = findViewById(R.id.btn_default_theme);
        btnApplyTheme = findViewById(R.id.btn_apply_theme);
    }

    private void setupListeners() {
        findViewById(R.id.btn_back_theme).setOnClickListener(v -> finish());

        btnDefaultTheme.setOnClickListener(v -> {
            previewTheme = ThemeManager.resetToDefault(this);
            savedTheme = previewTheme;
            applyPreviewState(previewTheme, true);
            Toast.makeText(
                    this,
                    getString(R.string.msg_theme_applied, getString(savedTheme.titleRes)),
                    Toast.LENGTH_SHORT
            ).show();
        });

        btnApplyTheme.setOnClickListener(v -> {
            ThemeManager.saveTheme(this, previewTheme);
            savedTheme = previewTheme;
            applyPreviewState(savedTheme, true);
            btnApplyTheme.animate()
                    .scaleX(0.95f)
                    .scaleY(0.95f)
                    .setDuration(80)
                    .withEndAction(() -> btnApplyTheme.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setInterpolator(new OvershootInterpolator(2f))
                            .setDuration(200)
                            .start())
                    .start();
            Toast.makeText(
                    this,
                    getString(R.string.msg_theme_applied, getString(savedTheme.titleRes)),
                    Toast.LENGTH_SHORT
            ).show();
        });
    }

    private void buildThemeGrid() {
        gridContainer.removeAllViews();
        cardViews.clear();

        LayoutInflater inflater = LayoutInflater.from(this);
        ThemeManager.AppTheme[] all = ThemeManager.AppTheme.values();
        float d = getResources().getDisplayMetrics().density;
        int gap = Math.round(5f * d);
        int rowBottom = Math.round(10f * d);

        for (int i = 0; i < all.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            rowLp.bottomMargin = rowBottom;
            row.setLayoutParams(rowLp);

            for (int col = 0; col < 2; col++) {
                int index = i + col;
                if (index >= all.length) {
                    View spacer = new View(this);
                    spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
                    row.addView(spacer);
                    continue;
                }
                ThemeManager.AppTheme itemTheme = all[index];
                View card = inflater.inflate(R.layout.item_theme_preview, row, false);
                LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                );
                if (col == 0) {
                    cardLp.rightMargin = gap;
                } else {
                    cardLp.leftMargin = gap;
                }
                card.setLayoutParams(cardLp);
                populatePreviewCard(card, itemTheme);
                card.setOnClickListener(v -> onThemeCardTapped(itemTheme, v));
                cardViews.put(itemTheme, card);
                row.addView(card);
            }

            gridContainer.addView(row);
        }
    }

    private void populatePreviewCard(View card, ThemeManager.AppTheme itemTheme) {
        float d = getResources().getDisplayMetrics().density;

        TextView tvName = card.findViewById(R.id.tv_theme_name);
        TextView tvDesc = card.findViewById(R.id.tv_theme_desc);
        tvName.setText(itemTheme.titleRes);
        tvDesc.setText(itemTheme.descRes);

        // Mini phone mockup strictly uses itemTheme colors (never overridden by outer theme!)
        View miniRoot = card.findViewById(R.id.theme_preview_mini_root);
        GradientDrawable miniBg = new GradientDrawable();
        miniBg.setCornerRadius(14f * d);
        miniBg.setColor(itemTheme.miniPhoneBg);
        miniBg.setStroke(Math.max(1, Math.round(1f * d)), itemTheme.cardBorder);
        miniRoot.setBackground(miniBg);

        styleShape(card.findViewById(R.id.mini_top_dot), GradientDrawable.OVAL, itemTheme.accent, 0, 0);
        styleShape(card.findViewById(R.id.mini_top_bar), GradientDrawable.RECTANGLE,
                ThemeManager.adjustAlpha(itemTheme.textPrimary, 0.55f), 4f * d, 0);
        styleShape(card.findViewById(R.id.mini_badge), GradientDrawable.RECTANGLE,
                ThemeManager.adjustAlpha(itemTheme.accent, 0.35f), 4f * d, 0);

        GradientDrawable orbRing = new GradientDrawable();
        orbRing.setShape(GradientDrawable.OVAL);
        orbRing.setColor(ThemeManager.adjustAlpha(itemTheme.miniOrbRing, 0.22f));
        orbRing.setStroke(Math.max(1, Math.round(1.6f * d)), itemTheme.miniOrbRing);
        card.findViewById(R.id.mini_orb_ring).setBackground(orbRing);

        styleShape(card.findViewById(R.id.mini_orb_core), GradientDrawable.OVAL, itemTheme.miniOrbCore, 0,
                ThemeManager.adjustAlpha(itemTheme.miniOrbRing, 0.85f));

        styleShape(card.findViewById(R.id.mini_card_1), GradientDrawable.RECTANGLE,
                itemTheme.miniCardBg, 5f * d, ThemeManager.adjustAlpha(itemTheme.miniOrbRing, 0.45f));
        styleShape(card.findViewById(R.id.mini_card_2), GradientDrawable.RECTANGLE,
                itemTheme.miniCardBg, 5f * d, ThemeManager.adjustAlpha(itemTheme.miniOrbRing, 0.45f));
        styleShape(card.findViewById(R.id.mini_nav_bar), GradientDrawable.RECTANGLE,
                itemTheme.miniCardBg, 6f * d, ThemeManager.adjustAlpha(itemTheme.miniOrbRing, 0.35f));

        // 3 Color Swatch dots
        styleShape(card.findViewById(R.id.swatch_1), GradientDrawable.OVAL,
                itemTheme.swatch1, 0, ThemeManager.adjustAlpha(0xFF94A3B8, 0.6f));
        styleShape(card.findViewById(R.id.swatch_2), GradientDrawable.OVAL,
                itemTheme.swatch2, 0, ThemeManager.adjustAlpha(0xFF94A3B8, 0.4f));
        styleShape(card.findViewById(R.id.swatch_3), GradientDrawable.OVAL,
                itemTheme.swatch3, 0, ThemeManager.adjustAlpha(0xFF94A3B8, 0.4f));
    }

    private void onThemeCardTapped(ThemeManager.AppTheme tapped, View cardView) {
        previewTheme = tapped;
        cardView.animate()
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(75)
                .withEndAction(() -> cardView.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setInterpolator(new OvershootInterpolator(1.8f))
                        .setDuration(200)
                        .start())
                .start();
        applyPreviewState(previewTheme, true);
    }

    private void applyPreviewState(ThemeManager.AppTheme activePreview, boolean animate) {
        ThemeManager.applyToActivity(this, activePreview, animate);

        boolean isSaved = activePreview == savedTheme;
        tvPreviewBadge.setText(isSaved ? R.string.theme_badge_active : R.string.theme_badge_preview);
        tvPreviewBadge.setTextColor(isSaved ? activePreview.goldAccent : activePreview.accentBright);

        btnApplyTheme.setText(isSaved ? R.string.btn_theme_applied : R.string.btn_apply_theme);
        btnApplyTheme.setAlpha(isSaved ? 0.85f : 1.0f);

        for (Map.Entry<ThemeManager.AppTheme, View> entry : cardViews.entrySet()) {
            ThemeManager.AppTheme itemTheme = entry.getKey();
            View card = entry.getValue();
            boolean isSelected = itemTheme == activePreview;
            boolean isCurrentSaved = itemTheme == savedTheme;

            // Style card shell using current outer theme (with glowing border when selected!)
            ThemeManager.applyToCard(card, activePreview, isSelected);

            View checkBadge = card.findViewById(R.id.badge_theme_check);
            ImageView ivCheck = card.findViewById(R.id.iv_theme_check);
            TextView tvTag = card.findViewById(R.id.tv_theme_tag);

            if (isSelected) {
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(activePreview.accent);
                checkBadge.setBackground(circle);
                ImageViewCompat.setImageTintList(ivCheck, ColorStateList.valueOf(activePreview.textOnAccent));

                if (checkBadge.getVisibility() != View.VISIBLE) {
                    checkBadge.setVisibility(View.VISIBLE);
                    checkBadge.setScaleX(0.4f);
                    checkBadge.setScaleY(0.4f);
                    checkBadge.setAlpha(0f);
                    checkBadge.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .alpha(1f)
                            .setInterpolator(new OvershootInterpolator(2.2f))
                            .setDuration(230)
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
                tvTag.setText(R.string.theme_badge_active);
                tvTag.setTextColor(activePreview.goldAccent);
            } else if (itemTheme == ThemeManager.DEFAULT_THEME) {
                tvTag.setText(R.string.theme_badge_default);
                tvTag.setTextColor(activePreview.textMuted);
            } else {
                tvTag.setText("");
            }
        }
    }

    private void styleShape(View v, int shape, int fillColor, float cornerRadiusPx, int strokeColor) {
        if (v == null) {
            return;
        }
        GradientDrawable d = new GradientDrawable();
        d.setShape(shape);
        if (shape == GradientDrawable.RECTANGLE && cornerRadiusPx > 0f) {
            d.setCornerRadius(cornerRadiusPx);
        }
        d.setColor(fillColor);
        if (strokeColor != 0) {
            float density = getResources().getDisplayMetrics().density;
            d.setStroke(Math.max(1, Math.round(1f * density)), strokeColor);
        }
        v.setBackground(d);
    }

    public ThemeManager.AppTheme getPreviewTheme() {
        return previewTheme;
    }

    public ThemeManager.AppTheme getSavedTheme() {
        return savedTheme;
    }
}
