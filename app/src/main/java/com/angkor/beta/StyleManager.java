package com.angkor.beta;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;

import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

/**
 * Reusable Dual UI Style Engine supporting two native Android interface designs:
 *  - iOS Style (Liquid Glass): translucent frosted glass, glowing rim borders, floating capsule nav,
 *    spring-like motion, atmospheric blur (auto-disabled on low-RAM/low-core devices).
 *  - Android Style (Material Design): crisp Material 3 tonal surfaces, clean rounded cards,
 *    docked full-width navigation bar, standard ripple feedback, zero particle/blur overhead.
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
                true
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
                false
        );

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
                boolean usesGlassEffects) {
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
        return getCurrentStyle(context) == UiStyle.LIQUID_GLASS;
    }

    public static boolean isMaterialDesign(Context context) {
        return getCurrentStyle(context) == UiStyle.MATERIAL_DESIGN;
    }

    /**
     * Adjusts activity-level atmospheric blur and bottom navigation geometry for the chosen style.
     * Optimized for Redmi 10: Material Design clears RenderEffect blur completely; Liquid Glass
     * enables subtle background-only blur only when hardware supports it.
     */
    public static void applyChromeForStyle(Activity activity, View root, UiStyle style) {
        if (activity == null || root == null || style == null) {
            return;
        }
        View templeBg = root.findViewById(R.id.iv_temple_bg);
        if (templeBg != null) {
            if (style.usesGlassEffects) {
                GlassBlurHelper.applySubtleBackgroundBlur(templeBg, 3.0f);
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

        // Capture base inset-adjusted floating margins on first pass
        int[] baseMargins = (int[]) bottomNav.getTag(R.id.tag_nav_base_margins);
        if (baseMargins == null) {
            float d = bottomNav.getResources().getDisplayMetrics().density;
            int floatSide = Math.round(12f * d);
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
        if (style == UiStyle.LIQUID_GLASS) {
            int targetL = baseMargins[0];
            int targetR = baseMargins[2];
            int targetB = Math.max(baseMargins[3], Math.round(10f * d));
            if (lp.leftMargin != targetL || lp.rightMargin != targetR || lp.bottomMargin != targetB) {
                lp.leftMargin = targetL;
                lp.rightMargin = targetR;
                lp.bottomMargin = targetB;
                bottomNav.setLayoutParams(lp);
            }
            bottomNav.setElevation(16f * d);
        } else {
            // Docked edge-to-edge Material 3 bar, keeping bottom system inset padding inside
            int targetL = 0;
            int targetR = 0;
            int targetB = 0;
            if (lp.leftMargin != targetL || lp.rightMargin != targetR || lp.bottomMargin != targetB) {
                lp.leftMargin = targetL;
                lp.rightMargin = targetR;
                lp.bottomMargin = targetB;
                bottomNav.setLayoutParams(lp);
            }
            bottomNav.setElevation(6f * d);
            int basePadTop = Math.round(8f * d);
            int basePadBottom = Math.round(8f * d) + Math.min(extraInsetBottom, Math.round(40f * d));
            bottomNav.setPadding(
                    Math.round(8f * d),
                    basePadTop,
                    Math.round(8f * d),
                    basePadBottom
            );
        }
    }

    /**
     * Tactile press feedback tailored to the active style: springy bounce for Liquid Glass vs
     * crisp Material motion for Material Design.
     */
    public static void animateTap(View view, Context context) {
        if (view == null) {
            return;
        }
        UiStyle style = getCurrentStyle(context);
        view.animate().cancel();
        if (style == UiStyle.LIQUID_GLASS) {
            view.animate()
                    .scaleX(0.94f)
                    .scaleY(0.94f)
                    .setDuration(80)
                    .withEndAction(() -> view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setInterpolator(new OvershootInterpolator(2.1f))
                            .setDuration(220)
                            .start())
                    .start();
        } else {
            view.animate()
                    .scaleX(0.97f)
                    .scaleY(0.97f)
                    .setDuration(70)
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
