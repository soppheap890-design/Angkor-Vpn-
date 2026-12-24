package com.angkor.beta;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;

import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

/**
 * Multi-Style Interface Engine supporting 6 distinct visual "faces" that combine freely
 * with all 6 ThemeManager color palettes (36 combinations):
 *  - LIQUID_GLASS (iOS Style): translucent frosted glass, glowing rim, floating capsule nav.
 *  - MATERIAL_DESIGN (Android Style): crisp Material 3 tonal surfaces, docked bar, ripple feedback.
 *  - MINIMAL_LESS (Less Style): ultra-clean matte hairline cards, quiet single-arc ring, zero clutter.
 *  - CYBER_HUD (Cyber HUD): sharp beveled tactical corners, neon edge trim, dual-dash radar ring.
 *  - ROYAL_KHMER (Royal Khmer): champagne-gold rims, deep sapphire glass, golden lotus compass ring.
 *  - SOFT_CLOUD (Soft Cloud): pillowy extra-rounded pill cards, velvety glow, silky spring motion.
 *
 * Persists selection & previous style via SharedPreferences and switches in-place without
 * recreating Activities or disconnecting active OpenVPN sessions.
 */
public final class StyleManager {

    private static final String PREFS_NAME = "angkor_vpn_prefs";
    private static final String KEY_UI_STYLE = "ui_style";
    private static final String KEY_PREVIOUS_UI_STYLE = "previous_ui_style";

    public static final UiStyle DEFAULT_STYLE = UiStyle.LIQUID_GLASS;

    public enum UiStyle {
        LIQUID_GLASS(
                "ios_liquid_glass",
                R.string.style_ios_name,
                R.string.style_ios_desc,
                R.string.style_ios_tag,
                R.drawable.img_style_ios_glass_1797779348633,
                24f,
                26f,
                26f,
                24f,
                true,
                true,
                false,
                false,
                RingFace.NEON_GLOW
        ),
        MATERIAL_DESIGN(
                "android_material",
                R.string.style_android_name,
                R.string.style_android_desc,
                R.string.style_android_tag,
                R.drawable.img_style_material3_1797779348196,
                16f,
                14f,
                0f,
                28f,
                false,
                false,
                false,
                false,
                RingFace.MATERIAL_CLEAN
        ),
        MINIMAL_LESS(
                "minimal_less",
                R.string.style_minimal_name,
                R.string.style_minimal_desc,
                R.string.style_minimal_tag,
                R.drawable.img_style_minimal_less_1798130604564,
                12f,
                10f,
                0f,
                18f,
                false,
                false,
                true,
                false,
                RingFace.MINIMAL_HAIRLINE
        ),
        CYBER_HUD(
                "cyber_hud",
                R.string.style_cyber_name,
                R.string.style_cyber_desc,
                R.string.style_cyber_tag,
                R.drawable.img_style_cyber_hud_1798130605198,
                8f,
                6f,
                10f,
                10f,
                true,
                true,
                false,
                false,
                RingFace.CYBER_RADAR
        ),
        ROYAL_KHMER(
                "royal_khmer",
                R.string.style_royal_name,
                R.string.style_royal_desc,
                R.string.style_royal_tag,
                R.drawable.img_style_royal_khmer_clean_1798130632605,
                22f,
                22f,
                24f,
                24f,
                true,
                true,
                false,
                true,
                RingFace.ROYAL_COMPASS
        ),
        SOFT_CLOUD(
                "soft_cloud",
                R.string.style_cloud_name,
                R.string.style_cloud_desc,
                R.string.style_cloud_tag,
                R.drawable.img_style_soft_cloud_1798130606821,
                30f,
                99f,
                32f,
                30f,
                true,
                true,
                false,
                false,
                RingFace.SOFT_HALO
        );

        public enum RingFace {
            NEON_GLOW,
            MATERIAL_CLEAN,
            MINIMAL_HAIRLINE,
            CYBER_RADAR,
            ROYAL_COMPASS,
            SOFT_HALO
        }

        public final String key;
        public final int titleRes;
        public final int descRes;
        public final int badgeRes;
        public final int previewImageRes;
        public final float cardCornerDp;
        public final float buttonCornerDp;
        public final float navCornerDp;
        public final float dialogCornerDp;
        public final boolean usesGlassEffects;
        public final boolean floatingNav;
        public final boolean ultraMinimal;
        public final boolean goldTrim;
        public final RingFace ringFace;

        UiStyle(
                String key,
                int titleRes,
                int descRes,
                int badgeRes,
                int previewImageRes,
                float cardCornerDp,
                float buttonCornerDp,
                float navCornerDp,
                float dialogCornerDp,
                boolean usesGlassEffects,
                boolean floatingNav,
                boolean ultraMinimal,
                boolean goldTrim,
                RingFace ringFace) {
            this.key = key;
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.badgeRes = badgeRes;
            this.previewImageRes = previewImageRes;
            this.cardCornerDp = cardCornerDp;
            this.buttonCornerDp = buttonCornerDp;
            this.navCornerDp = navCornerDp;
            this.dialogCornerDp = dialogCornerDp;
            this.usesGlassEffects = usesGlassEffects;
            this.floatingNav = floatingNav;
            this.ultraMinimal = ultraMinimal;
            this.goldTrim = goldTrim;
            this.ringFace = ringFace;
        }

        public static UiStyle fromKey(String key) {
            if (key != null) {
                for (UiStyle s : values()) {
                    if (s.key.equalsIgnoreCase(key.trim())) {
                        return s;
                    }
                }
            }
            return DEFAULT_STYLE;
        }
    }

    private StyleManager() {
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static UiStyle getCurrentStyle(Context context) {
        if (context == null) {
            return DEFAULT_STYLE;
        }
        String saved = getPrefs(context).getString(KEY_UI_STYLE, DEFAULT_STYLE.key);
        return UiStyle.fromKey(saved);
    }

    public static UiStyle getPreviousStyle(Context context) {
        if (context == null) {
            return DEFAULT_STYLE;
        }
        SharedPreferences prefs = getPrefs(context);
        if (!prefs.contains(KEY_PREVIOUS_UI_STYLE)) {
            return DEFAULT_STYLE;
        }
        return UiStyle.fromKey(prefs.getString(KEY_PREVIOUS_UI_STYLE, DEFAULT_STYLE.key));
    }

    public static boolean hasPreviousStyle(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = getPrefs(context);
        if (!prefs.contains(KEY_PREVIOUS_UI_STYLE)) {
            return false;
        }
        return getPreviousStyle(context) != getCurrentStyle(context);
    }

    public static void saveStyle(Context context, UiStyle style) {
        if (context == null) {
            return;
        }
        UiStyle target = style != null ? style : DEFAULT_STYLE;
        UiStyle current = getCurrentStyle(context);
        SharedPreferences.Editor editor = getPrefs(context).edit();
        if (current != target) {
            editor.putString(KEY_PREVIOUS_UI_STYLE, current.key);
        }
        editor.putString(KEY_UI_STYLE, target.key);
        editor.apply();
    }

    public static UiStyle restorePreviousStyle(Context context) {
        if (context == null) {
            return DEFAULT_STYLE;
        }
        UiStyle target = hasPreviousStyle(context) ? getPreviousStyle(context) : DEFAULT_STYLE;
        saveStyle(context, target);
        return target;
    }

    public static UiStyle resetToDefault(Context context) {
        saveStyle(context, DEFAULT_STYLE);
        return DEFAULT_STYLE;
    }

    public static boolean isLiquidGlass(Context context) {
        return getCurrentStyle(context).usesGlassEffects;
    }

    public static boolean isMaterialDesign(Context context) {
        return !getCurrentStyle(context).usesGlassEffects;
    }

    public static boolean isMinimalLess(Context context) {
        return getCurrentStyle(context) == UiStyle.MINIMAL_LESS;
    }

    /**
     * Adjusts activity-level atmospheric blur and bottom navigation geometry for the chosen style.
     * Minimal Less & Material Design clear RenderEffect blur completely for zero overhead.
     */
    public static void applyChromeForStyle(Activity activity, View root, UiStyle style) {
        if (activity == null || root == null || style == null) {
            return;
        }
        View templeBg = root.findViewById(R.id.iv_temple_bg);
        if (templeBg != null) {
            if (style.usesGlassEffects && style != UiStyle.CYBER_HUD) {
                float radius = style == UiStyle.SOFT_CLOUD ? 4.5f : 3.0f;
                GlassBlurHelper.applySubtleBackgroundBlur(templeBg, radius);
            } else {
                GlassBlurHelper.clearBlur(templeBg);
            }
        }

        View bottomNav = root.findViewById(R.id.bottom_nav_bar);
        if (bottomNav != null) {
            applyBottomNavGeometry(bottomNav, style);
        }
    }

    private static void applyBottomNavGeometry(View bottomNav, UiStyle style) {
        ViewGroup.LayoutParams rawLp = bottomNav.getLayoutParams();
        if (!(rawLp instanceof ViewGroup.MarginLayoutParams)) {
            return;
        }
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) rawLp;

        int[] baseMargins = (int[]) bottomNav.getTag(R.id.tag_nav_base_margins);
        if (baseMargins == null) {
            float d = bottomNav.getResources().getDisplayMetrics().density;
            int floatSide = Math.round(10f * d);
            int floatBottom = Math.round(10f * d);
            baseMargins = new int[]{
                    Math.max(floatSide, lp.leftMargin),
                    lp.topMargin,
                    Math.max(floatSide, lp.rightMargin),
                    Math.max(floatBottom, lp.bottomMargin)
            };
            bottomNav.setTag(R.id.tag_nav_base_margins, baseMargins);
        }

        float d = bottomNav.getResources().getDisplayMetrics().density;
        int extraInsetBottom = Math.max(0, lp.bottomMargin - Math.round(10f * d));
        if (style.floatingNav) {
            int targetL = baseMargins[0];
            int targetR = baseMargins[2];
            int targetB = Math.max(baseMargins[3], Math.round(10f * d));
            if (lp.leftMargin != targetL || lp.rightMargin != targetR || lp.bottomMargin != targetB) {
                lp.leftMargin = targetL;
                lp.rightMargin = targetR;
                lp.bottomMargin = targetB;
                bottomNav.setLayoutParams(lp);
            }
            bottomNav.setElevation(style == UiStyle.SOFT_CLOUD ? 20f * d : 16f * d);
        } else {
            int targetL = 0;
            int targetR = 0;
            int targetB = 0;
            if (lp.leftMargin != targetL || lp.rightMargin != targetR || lp.bottomMargin != targetB) {
                lp.leftMargin = targetL;
                lp.rightMargin = targetR;
                lp.bottomMargin = targetB;
                bottomNav.setLayoutParams(lp);
            }
            bottomNav.setElevation(style.ultraMinimal ? 0f : 6f * d);
            int basePadTop = Math.round((style.ultraMinimal ? 6f : 8f) * d);
            int basePadBottom = Math.round((style.ultraMinimal ? 6f : 8f) * d)
                    + Math.min(extraInsetBottom, Math.round(40f * d));
            bottomNav.setPadding(
                    Math.round(6f * d),
                    basePadTop,
                    Math.round(6f * d),
                    basePadBottom
            );
        }
    }

    /**
     * Tactile press feedback tailored to each style face.
     */
    public static void animateTap(View view, Context context) {
        animateTap(view, getCurrentStyle(context));
    }

    public static void animateTap(View view, UiStyle style) {
        if (view == null || style == null) {
            return;
        }
        view.animate().cancel();
        if (style == UiStyle.LIQUID_GLASS || style == UiStyle.SOFT_CLOUD || style == UiStyle.ROYAL_KHMER) {
            float downScale = style == UiStyle.SOFT_CLOUD ? 0.92f : 0.94f;
            float tension = style == UiStyle.SOFT_CLOUD ? 2.4f : 2.0f;
            view.animate()
                    .scaleX(downScale)
                    .scaleY(downScale)
                    .setDuration(80)
                    .withEndAction(() -> view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setInterpolator(new OvershootInterpolator(tension))
                            .setDuration(230)
                            .start())
                    .start();
        } else if (style == UiStyle.CYBER_HUD) {
            view.animate()
                    .scaleX(0.95f)
                    .scaleY(0.95f)
                    .setDuration(50)
                    .withEndAction(() -> view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setInterpolator(new FastOutSlowInInterpolator())
                            .setDuration(105)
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
}
