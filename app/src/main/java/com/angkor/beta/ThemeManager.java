package com.angkor.beta;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.tabs.TabLayout;

/**
 * Reusable dynamic Theme Engine for Angkor VPN (6 selectable themes).
 * Saves selection via SharedPreferences, restores on launch, supports live preview before
 * applying, and updates UI trees in-place without recreating Activities or disconnecting VPN.
 */
public final class ThemeManager {

    private static final String PREFS_NAME = "angkor_vpn_prefs";
    private static final String KEY_SELECTED_THEME = "selected_theme";
    private static final String KEY_DARK_THEME = "dark_theme";

    public static final String TAG_CARD = "theme_card";
    public static final String TAG_CARD_ACTIVE = "theme_card_active";
    public static final String TAG_SERVER_CARD = "theme_server_card";
    public static final String TAG_PILL_BUTTON = "theme_pill_btn";
    public static final String TAG_PILL_OUTLINE = "theme_pill_outline";
    public static final String TAG_BADGE = "theme_badge";
    public static final String TAG_DIVIDER = "theme_divider";
    public static final String TAG_NAV_BAR = "theme_nav_bar";
    public static final String TAG_NAV_PILL = "theme_nav_pill";
    public static final String TAG_SKIP_TINT = "theme_skip_tint";
    public static final String TAG_ICON_ACCENT = "theme_icon_accent";
    public static final String TAG_ICON_NEUTRAL = "theme_icon_neutral";

    private static final String ROLE_PRIMARY = "primary";
    private static final String ROLE_SECONDARY = "secondary";
    private static final String ROLE_MUTED = "muted";
    private static final String ROLE_ACCENT = "accent";
    private static final String ROLE_ACCENT_BRIGHT = "accent_bright";
    private static final String ROLE_GOLD = "gold";
    private static final String ROLE_ON_ACCENT = "on_accent";
    private static final String ROLE_ERROR = "error";
    private static final String ROLE_WARNING = "warning";
    private static final String ROLE_KEEP = "keep";

    public static final AppTheme DEFAULT_THEME = AppTheme.NEON;

    public enum AppTheme {
        DARK(
                "dark",
                R.string.theme_dark_name,
                R.string.theme_dark_desc,
                R.drawable.bg_theme_dark,
                R.drawable.btn_connect_dark,
                false,
                0xFF030407, // bgSolid
                0xCC111216, // cardStart
                0xDC08090C, // cardEnd
                0xD91E2026, // cardActiveStart
                0xE6111317, // cardActiveEnd
                0xD80D0E12, // navBarStart
                0xEA06070A, // navBarEnd
                0x1CE2E8F0, // cardGlow
                0x5294A3B8, // cardBorder
                0xB8E2E8F0, // cardBorderActive
                0x48FFFFFF, // cardHighlight
                0x2B94A3B8, // divider
                0xFFE2E8F0, // accent (Silver)
                0xFFF8FAFC, // accentBright
                0x2ECBD5E1, // accentSoft
                0xFFF8FAFC, // textPrimary
                0xFFB4BCC9, // textSecondary
                0xFF7B8596, // textMuted
                0xFF090B0E, // textOnAccent
                0xFFD4AF37, // goldAccent (Royal Gold)
                0xFFF1F5F9, // connectedColor
                0xFFEF4444, // errorColor
                0xFFF59E0B, // warningColor
                0x20E2E8F0, // ambientTop
                0x1694A3B8, // ambientBottom
                0xFFF1F5F9, // particle1
                0xFFCBD5E1, // particle2
                0xFF64748B, // particle3
                0xFF15171D, // miniCardBg
                0xFF030407, // miniPhoneBg
                0xFF23262E, // miniOrbCore
                0xFFE2E8F0, // miniOrbRing
                0xFF030407, // swatch1
                0xFF475569, // swatch2
                0xFFE2E8F0, // swatch3
                0xFFF8FAFC, // connectTextDisconnected
                0xFFFFFFFF  // connectTextActive
        ),
        LIGHT(
                "light",
                R.string.theme_light_name,
                R.string.theme_light_desc,
                R.drawable.bg_theme_light,
                R.drawable.btn_connect_light,
                true,
                0xFFF8FAFC, // bgSolid
                0xD6FFFFFF, // cardStart
                0xCCF1F5F9, // cardEnd
                0xEEFFFFFF, // cardActiveStart
                0xE0E2E8F0, // cardActiveEnd
                0xE6FFFFFF, // navBarStart
                0xDCEFF3F8, // navBarEnd
                0x1A64748B, // cardGlow
                0x5294A3B8, // cardBorder
                0xB0334155, // cardBorderActive
                0xD8FFFFFF, // cardHighlight
                0x2E94A3B8, // divider
                0xFF1E3A5F, // accent (Royal Slate Navy)
                0xFF0284C7, // accentBright
                0x1F0284C7, // accentSoft
                0xFF0F172A, // textPrimary
                0xFF475569, // textSecondary
                0xFF64748B, // textMuted
                0xFFFFFFFF, // textOnAccent
                0xFFB08D3B, // goldAccent (Champagne Gold)
                0xFF0284C7, // connectedColor
                0xFFDC2626, // errorColor
                0xFFD97706, // warningColor
                0x1A94A3B8, // ambientTop
                0x14BAE6FD, // ambientBottom
                0xFF94A3B8, // particle1
                0xFFCBD5E1, // particle2
                0xFFD4AF37, // particle3
                0xFFFFFFFF, // miniCardBg
                0xFFF1F5F9, // miniPhoneBg
                0xFFE2E8F0, // miniOrbCore
                0xFF475569, // miniOrbRing
                0xFFFFFFFF, // swatch1
                0xFFCBD5E1, // swatch2
                0xFFD4AF37, // swatch3
                0xFF0F172A, // connectTextDisconnected
                0xFFFFFFFF  // connectTextActive
        ),
        NEON(
                "neon",
                R.string.theme_neon_name,
                R.string.theme_neon_desc,
                R.drawable.bg_minecraft_angkor,
                R.drawable.btn_connect,
                false,
                0xFF03050A, // bgSolid
                0x9E0D1A30, // cardStart
                0xB3070D1B, // cardEnd
                0xC410294F, // cardActiveStart
                0xD1081730, // cardActiveEnd
                0xC90B1528, // navBarStart
                0xDC050912, // navBarEnd
                0x24168BFF, // cardGlow
                0x7638BDF8, // cardBorder
                0xCC7DD3FC, // cardBorderActive
                0x60BAE6FD, // cardHighlight
                0x3638BDF8, // divider
                0xFF168BFF, // accent (Electric Blue)
                0xFF38BDF8, // accentBright (Neon Cyan)
                0x2E168BFF, // accentSoft
                0xFFF8FAFC, // textPrimary
                0xFFB8C9DE, // textSecondary
                0xFF7389A8, // textMuted
                0xFFFFFFFF, // textOnAccent
                0xFFD4AF37, // goldAccent (Royal Gold)
                0xFF38BDF8, // connectedColor
                0xFFEF4444, // errorColor
                0xFFF59E0B, // warningColor
                0x34168BFF, // ambientTop
                0x2638BDF8, // ambientBottom
                0xFF7DD3FC, // particle1
                0xFF38BDF8, // particle2
                0xFFD4AF37, // particle3
                0xFF0E1A30, // miniCardBg
                0xFF03050A, // miniPhoneBg
                0xFF0E294D, // miniOrbCore
                0xFF38BDF8, // miniOrbRing
                0xFF03050A, // swatch1
                0xFF168BFF, // swatch2
                0xFF38BDF8, // swatch3
                0xFFF8FAFC, // connectTextDisconnected
                0xFFFFFFFF  // connectTextActive
        ),
        BLUE(
                "blue",
                R.string.theme_blue_name,
                R.string.theme_blue_desc,
                R.drawable.bg_theme_blue,
                R.drawable.btn_connect_blue,
                false,
                0xFF051228, // bgSolid
                0xB00F2552, // cardStart
                0xC409193A, // cardEnd
                0xD0193B7A, // cardActiveStart
                0xDC0E2654, // cardActiveEnd
                0xD40C1F45, // navBarStart
                0xE6061229, // navBarEnd
                0x282563EB, // cardGlow
                0x7D60A5FA, // cardBorder
                0xD093C5FD, // cardBorderActive
                0x64DBEAFE, // cardHighlight
                0x4260A5FA, // divider
                0xFF2563EB, // accent (Royal Sapphire)
                0xFF60A5FA, // accentBright
                0x332563EB, // accentSoft
                0xFFF8FAFC, // textPrimary
                0xFFBFDBFE, // textSecondary
                0xFF7CA4DE, // textMuted
                0xFFFFFFFF, // textOnAccent
                0xFFD4AF37, // goldAccent (Royal Gold)
                0xFF60A5FA, // connectedColor
                0xFFEF4444, // errorColor
                0xFFF59E0B, // warningColor
                0x3A2563EB, // ambientTop
                0x2860A5FA, // ambientBottom
                0xFF93C5FD, // particle1
                0xFF60A5FA, // particle2
                0xFF2563EB, // particle3
                0xFF0F2552, // miniCardBg
                0xFF051228, // miniPhoneBg
                0xFF1D4ED8, // miniOrbCore
                0xFF60A5FA, // miniOrbRing
                0xFF051228, // swatch1
                0xFF2563EB, // swatch2
                0xFF93C5FD, // swatch3
                0xFFF8FAFC, // connectTextDisconnected
                0xFFFFFFFF  // connectTextActive
        ),
        RED(
                "red",
                R.string.theme_red_name,
                R.string.theme_red_desc,
                R.drawable.bg_theme_red,
                R.drawable.btn_connect_red,
                false,
                0xFF090306, // bgSolid
                0xAC1D0810, // cardStart
                0xBC100409, // cardEnd
                0xCC3B0A1A, // cardActiveStart
                0xD622050F, // cardActiveEnd
                0xD418070D, // navBarStart
                0xE6090306, // navBarEnd
                0x26E11D48, // cardGlow
                0x7CE11D48, // cardBorder
                0xCCFB7185, // cardBorderActive
                0x56FECDD3, // cardHighlight
                0x3DFB7185, // divider
                0xFFE11D48, // accent (Ruby Red)
                0xFFFB7185, // accentBright
                0x30E11D48, // accentSoft
                0xFFF8FAFC, // textPrimary
                0xFFE8C2CA, // textSecondary
                0xFFA87883, // textMuted
                0xFFFFFFFF, // textOnAccent
                0xFFD4AF37, // goldAccent (Emperor Gold)
                0xFFFB7185, // connectedColor
                0xFFEF4444, // errorColor
                0xFFF59E0B, // warningColor
                0x36E11D48, // ambientTop
                0x22FB7185, // ambientBottom
                0xFFFDA4AF, // particle1
                0xFFFB7185, // particle2
                0xFFD4AF37, // particle3
                0xFF210912, // miniCardBg
                0xFF090306, // miniPhoneBg
                0xFF4C0519, // miniOrbCore
                0xFFE11D48, // miniOrbRing
                0xFF090306, // swatch1
                0xFFE11D48, // swatch2
                0xFFFDA4AF, // swatch3
                0xFFF8FAFC, // connectTextDisconnected
                0xFFFFFFFF  // connectTextActive
        ),
        GREEN(
                "green",
                R.string.theme_green_name,
                R.string.theme_green_desc,
                R.drawable.bg_theme_green,
                R.drawable.btn_connect_green,
                false,
                0xFF030A07, // bgSolid
                0xAC081C14, // cardStart
                0xBC04110C, // cardEnd
                0xCC0B3626, // cardActiveStart
                0xD6062117, // cardActiveEnd
                0xD4071811, // navBarStart
                0xE6030A07, // navBarEnd
                0x2610B981, // cardGlow
                0x7C10B981, // cardBorder
                0xCC6EE7B7, // cardBorderActive
                0x56D1FAE5, // cardHighlight
                0x3D34D399, // divider
                0xFF10B981, // accent (Emerald Green)
                0xFF34D399, // accentBright
                0x2E10B981, // accentSoft
                0xFFF8FAFC, // textPrimary
                0xFFBCE3D4, // textSecondary
                0xFF70A390, // textMuted
                0xFFFFFFFF, // textOnAccent
                0xFFD4AF37, // goldAccent (Royal Gold)
                0xFF34D399, // connectedColor
                0xFFEF4444, // errorColor
                0xFFF59E0B, // warningColor
                0x3410B981, // ambientTop
                0x2234D399, // ambientBottom
                0xFF6EE7B7, // particle1
                0xFF34D399, // particle2
                0xFFD4AF37, // particle3
                0xFF0A2018, // miniCardBg
                0xFF030A07, // miniPhoneBg
                0xFF064E3B, // miniOrbCore
                0xFF10B981, // miniOrbRing
                0xFF030A07, // swatch1
                0xFF10B981, // swatch2
                0xFF6EE7B7, // swatch3
                0xFFF8FAFC, // connectTextDisconnected
                0xFFFFFFFF  // connectTextActive
        );

        public final String key;
        public final int titleRes;
        public final int descRes;
        public final int bgDrawableRes;
        public final int connectOrbDrawableRes;
        public final boolean isLight;
        public final int bgSolid;
        public final int cardStart;
        public final int cardEnd;
        public final int cardActiveStart;
        public final int cardActiveEnd;
        public final int navBarStart;
        public final int navBarEnd;
        public final int cardGlow;
        public final int cardBorder;
        public final int cardBorderActive;
        public final int cardHighlight;
        public final int divider;
        public final int accent;
        public final int accentBright;
        public final int accentSoft;
        public final int textPrimary;
        public final int textSecondary;
        public final int textMuted;
        public final int textOnAccent;
        public final int goldAccent;
        public final int connectedColor;
        public final int errorColor;
        public final int warningColor;
        public final int ambientTop;
        public final int ambientBottom;
        public final int particle1;
        public final int particle2;
        public final int particle3;
        public final int miniCardBg;
        public final int miniPhoneBg;
        public final int miniOrbCore;
        public final int miniOrbRing;
        public final int swatch1;
        public final int swatch2;
        public final int swatch3;
        public final int connectTextDisconnected;
        public final int connectTextActive;

        AppTheme(
                String key, int titleRes, int descRes, int bgDrawableRes, int connectOrbDrawableRes,
                boolean isLight, int bgSolid, int cardStart, int cardEnd, int cardActiveStart,
                int cardActiveEnd, int navBarStart, int navBarEnd, int cardGlow, int cardBorder,
                int cardBorderActive, int cardHighlight, int divider, int accent, int accentBright,
                int accentSoft, int textPrimary, int textSecondary, int textMuted, int textOnAccent,
                int goldAccent, int connectedColor, int errorColor, int warningColor,
                int ambientTop, int ambientBottom, int particle1, int particle2, int particle3,
                int miniCardBg, int miniPhoneBg, int miniOrbCore, int miniOrbRing,
                int swatch1, int swatch2, int swatch3,
                int connectTextDisconnected, int connectTextActive) {
            this.key = key;
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.bgDrawableRes = bgDrawableRes;
            this.connectOrbDrawableRes = connectOrbDrawableRes;
            this.isLight = isLight;
            this.bgSolid = bgSolid;
            this.cardStart = cardStart;
            this.cardEnd = cardEnd;
            this.cardActiveStart = cardActiveStart;
            this.cardActiveEnd = cardActiveEnd;
            this.navBarStart = navBarStart;
            this.navBarEnd = navBarEnd;
            this.cardGlow = cardGlow;
            this.cardBorder = cardBorder;
            this.cardBorderActive = cardBorderActive;
            this.cardHighlight = cardHighlight;
            this.divider = divider;
            this.accent = accent;
            this.accentBright = accentBright;
            this.accentSoft = accentSoft;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.textMuted = textMuted;
            this.textOnAccent = textOnAccent;
            this.goldAccent = goldAccent;
            this.connectedColor = connectedColor;
            this.errorColor = errorColor;
            this.warningColor = warningColor;
            this.ambientTop = ambientTop;
            this.ambientBottom = ambientBottom;
            this.particle1 = particle1;
            this.particle2 = particle2;
            this.particle3 = particle3;
            this.miniCardBg = miniCardBg;
            this.miniPhoneBg = miniPhoneBg;
            this.miniOrbCore = miniOrbCore;
            this.miniOrbRing = miniOrbRing;
            this.swatch1 = swatch1;
            this.swatch2 = swatch2;
            this.swatch3 = swatch3;
            this.connectTextDisconnected = connectTextDisconnected;
            this.connectTextActive = connectTextActive;
        }

        public static AppTheme fromKey(String key) {
            if (key != null) {
                for (AppTheme t : values()) {
                    if (t.key.equalsIgnoreCase(key.trim())) {
                        return t;
                    }
                }
            }
            return DEFAULT_THEME;
        }
    }

    private ThemeManager() {
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static AppTheme getCurrentTheme(Context context) {
        SharedPreferences prefs = getPrefs(context);
        if (prefs.contains(KEY_SELECTED_THEME)) {
            return AppTheme.fromKey(prefs.getString(KEY_SELECTED_THEME, DEFAULT_THEME.key));
        }
        // Migrate legacy dark_theme boolean smoothly if user never picked a custom theme yet
        if (prefs.contains(KEY_DARK_THEME) && !prefs.getBoolean(KEY_DARK_THEME, true)) {
            return AppTheme.LIGHT;
        }
        return DEFAULT_THEME;
    }

    public static String getCurrentThemeKey(Context context) {
        return getCurrentTheme(context).key;
    }

    public static void saveTheme(Context context, AppTheme theme) {
        AppTheme safe = theme != null ? theme : DEFAULT_THEME;
        getPrefs(context).edit()
                .putString(KEY_SELECTED_THEME, safe.key)
                .putBoolean(KEY_DARK_THEME, !safe.isLight)
                .apply();
    }

    public static AppTheme resetToDefault(Context context) {
        saveTheme(context, DEFAULT_THEME);
        return DEFAULT_THEME;
    }

    public static boolean isThemeAppliedOnRoot(View root, AppTheme theme) {
        if (root == null || theme == null) {
            return false;
        }
        Object applied = root.getTag(R.id.tag_applied_theme);
        return theme.key.equals(applied);
    }

    public static boolean isThemeAndStyleAppliedOnRoot(View root, AppTheme theme, StyleManager.UiStyle style) {
        if (root == null || theme == null || style == null) {
            return false;
        }
        Object appliedTheme = root.getTag(R.id.tag_applied_theme);
        Object appliedStyle = root.getTag(R.id.tag_applied_style);
        return theme.key.equals(appliedTheme) && style.key.equals(appliedStyle);
    }

    /**
     * Applies the saved theme & UI style in-place without recreating the Activity or touching VPN state.
     */
    public static void applyToActivity(Activity activity) {
        applyToActivity(activity, getCurrentTheme(activity), StyleManager.getCurrentStyle(activity), false);
    }

    public static void applyToActivityIfChanged(Activity activity) {
        if (activity == null) {
            return;
        }
        AppTheme currentTheme = getCurrentTheme(activity);
        StyleManager.UiStyle currentStyle = StyleManager.getCurrentStyle(activity);
        View root = findActivityRoot(activity);
        if (root != null && isThemeAndStyleAppliedOnRoot(root, currentTheme, currentStyle)) {
            return;
        }
        applyToActivity(activity, currentTheme, currentStyle, true);
    }

    /**
     * Applies a specific theme (saved or preview) with the saved UI style to an Activity in-place.
     */
    public static void applyToActivity(Activity activity, AppTheme theme, boolean animate) {
        applyToActivity(activity, theme, StyleManager.getCurrentStyle(activity), animate);
    }

    /**
     * Applies a specific theme and UI style (saved or preview) to an Activity in-place.
     */
    public static void applyToActivity(
            Activity activity, AppTheme theme, StyleManager.UiStyle style, boolean animate) {
        if (activity == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        View root = findActivityRoot(activity);
        if (root == null) {
            return;
        }

        if (animate && !isThemeAndStyleAppliedOnRoot(root, theme, safeStyle)) {
            root.animate().cancel();
            root.setAlpha(safeStyle.usesGlassEffects ? 0.90f : 0.94f);
            root.animate().alpha(1f).setDuration(safeStyle.usesGlassEffects ? 240 : 170).start();
        }

        applySystemBars(activity, theme);

        // Apply root/background drawable
        View templeBg = root.findViewById(R.id.iv_temple_bg);
        if (templeBg instanceof ImageView) {
            root.setBackgroundColor(theme.bgSolid);
            ((ImageView) templeBg).setImageResource(theme.bgDrawableRes);
            float bgAlpha;
            if (safeStyle == StyleManager.UiStyle.MINIMAL_LESS) {
                bgAlpha = theme.isLight ? 0.06f : 0.10f;
            } else if (safeStyle == StyleManager.UiStyle.MATERIAL_DESIGN) {
                bgAlpha = theme.isLight ? 0.16f : 0.24f;
            } else if (safeStyle == StyleManager.UiStyle.CYBER_HUD) {
                bgAlpha = theme.isLight ? 0.45f : 0.70f;
            } else {
                bgAlpha = 1.0f;
            }
            templeBg.setAlpha(bgAlpha);
        } else {
            root.setBackgroundResource(theme.bgDrawableRes);
        }

        StyleManager.applyChromeForStyle(activity, root, safeStyle);
        applyToViewTree(root, theme, safeStyle, root.getContext());

        // Refresh bottom nav bar active/inactive state colors explicitly
        View navBar = root.findViewById(R.id.bottom_nav_bar);
        if (navBar != null) {
            BottomNavHelper.applyTheme(activity, theme, safeStyle);
        }

        root.setTag(R.id.tag_applied_theme, theme.key);
        root.setTag(R.id.tag_applied_style, safeStyle.key);
    }

    private static View findActivityRoot(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
            return ((ViewGroup) content).getChildAt(0);
        }
        return null;
    }

    public static void applySystemBars(Activity activity, AppTheme theme) {
        Window window = activity.getWindow();
        if (window == null) {
            return;
        }
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setNavigationBarContrastEnforced(false);
        }
        View decor = window.getDecorView();
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(window, decor);
        controller.setAppearanceLightStatusBars(theme.isLight);
        controller.setAppearanceLightNavigationBars(theme.isLight);
    }

    public static void applyToViewTree(View view, AppTheme theme, Context ctx) {
        applyToViewTree(view, theme, StyleManager.getCurrentStyle(ctx), ctx);
    }

    public static void applyToViewTree(View view, AppTheme theme, StyleManager.UiStyle style, Context ctx) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        if (view instanceof AngkorWat3DView) {
            AngkorWat3DView monument = (AngkorWat3DView) view;
            monument.setTheme(theme);
            monument.setUiStyle(safeStyle);
            if (ctx != null) {
                monument.setAnimationEnabled(
                        PreferencesManager.getInstance(ctx).isAngkor3DAnimationEnabled());
            }
            return;
        }
        if (view instanceof NeonParticleView) {
            NeonParticleView npv = (NeonParticleView) view;
            npv.setTheme(theme);
            npv.setAmbientOnly(!safeStyle.usesGlassEffects || safeStyle == StyleManager.UiStyle.MINIMAL_LESS);
            return;
        }
        if (view instanceof NeonConnectionRingView) {
            NeonConnectionRingView ring = (NeonConnectionRingView) view;
            ring.setTheme(theme);
            ring.setRingFace(safeStyle.ringFace);
            return;
        }

        Object tag = view.getTag();
        String tagStr = tag instanceof String ? (String) tag : "";

        // Apply tagged container backgrounds
        int id = view.getId();
        if (id == R.id.btn_connect_reactor) {
            applyToConnectButton(view, theme, safeStyle);
        } else if (id == R.id.card_server_selector || TAG_SERVER_CARD.equals(tagStr)) {
            applyToServerCard(view, theme, safeStyle);
        } else if (id == R.id.bottom_nav_bar || TAG_NAV_BAR.equals(tagStr)) {
            applyToNavBar(view, theme, safeStyle);
        } else if (id == R.id.badge_premium_status || id == R.id.tv_info_source || TAG_BADGE.equals(tagStr)) {
            applyToStatusBadge(view, theme, safeStyle);
        } else if (id == R.id.tv_change_server_badge || TAG_PILL_OUTLINE.equals(tagStr)) {
            applyToPillOutline(view, theme, safeStyle);
        } else if (TAG_PILL_BUTTON.equals(tagStr)) {
            applyToPillButton(view, theme, safeStyle);
        } else if (TAG_CARD_ACTIVE.equals(tagStr)) {
            applyToCard(view, theme, true, safeStyle);
        } else if (TAG_CARD.equals(tagStr)) {
            applyToCard(view, theme, false, safeStyle);
        } else if (TAG_DIVIDER.equals(tagStr)) {
            view.setBackgroundColor(theme.divider);
        } else {
            // Auto-detect common cards & dividers by original background if untagged
            String bgRole = (String) view.getTag(R.id.tag_theme_bg_role);
            if (bgRole == null) {
                Drawable bg = view.getBackground();
                if (bg instanceof ColorDrawable) {
                    int color = ((ColorDrawable) bg).getColor();
                    if (color == 0x3638BDF8 && view.getLayoutParams() != null && view.getLayoutParams().height <= 4) {
                        bgRole = TAG_DIVIDER;
                    }
                }
                if (bgRole != null) {
                    view.setTag(R.id.tag_theme_bg_role, bgRole);
                }
            }
            if (TAG_DIVIDER.equals(bgRole)) {
                view.setBackgroundColor(theme.divider);
            }
        }

        // Widget-specific styling
        if (view instanceof MaterialSwitch) {
            applyToSwitch((MaterialSwitch) view, theme, safeStyle);
        } else if (view instanceof TabLayout) {
            applyToTabLayout((TabLayout) view, theme, safeStyle);
        } else if (view instanceof ProgressBar) {
            ProgressBar pb = (ProgressBar) view;
            pb.setIndeterminateTintList(ColorStateList.valueOf(theme.accent));
        } else if (view instanceof MaterialButton) {
            applyToMaterialButton((MaterialButton) view, theme, safeStyle, tagStr);
        } else if (view instanceof TextView) {
            applyToTextView((TextView) view, theme);
        } else if (view instanceof ImageButton) {
            applyToImageIcon((ImageButton) view, theme, tagStr);
        } else if (view instanceof ImageView) {
            applyToImageIcon((ImageView) view, theme, tagStr);
        }

        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                // Keep ThemeActivity preview cards' internal mini phone mockups pure!
                if (child.getId() == R.id.theme_preview_mini_root) {
                    continue;
                }
                applyToViewTree(child, theme, safeStyle, ctx);
            }
        }
    }

    private static void applyToTextView(TextView tv, AppTheme theme) {
        if (tv.getId() == R.id.tv_connect_label) {
            View parent = tv.getParent() instanceof View ? (View) tv.getParent() : null;
            boolean active = parent != null && (parent.isSelected() || parent.isActivated());
            tv.setTextColor(getConnectButtonContentColor(theme, active));
            return;
        }
        String role = (String) tv.getTag(R.id.tag_theme_text_role);
        if (role == null) {
            int color = tv.getCurrentTextColor();
            if (color == 0xFFF8FAFC || color == 0xFFFFFFFF) {
                role = ROLE_PRIMARY;
            } else if (color == 0xFFB6C5D8) {
                role = ROLE_SECONDARY;
            } else if (color == 0xFF7689A6) {
                role = ROLE_MUTED;
            } else if (color == 0xFF38BDF8 || color == 0xFF168BFF) {
                role = ROLE_ACCENT;
            } else if (color == 0xFF7DD3FC) {
                role = ROLE_ACCENT_BRIGHT;
            } else if (color == 0xFFD8BD83) {
                role = ROLE_GOLD;
            } else if (color == 0xFFEF4444) {
                role = ROLE_ERROR;
            } else if (color == 0xFFF59E0B) {
                role = ROLE_WARNING;
            } else {
                role = ROLE_PRIMARY;
            }
            // Don't overwrite hint color role separately
            tv.setTag(R.id.tag_theme_text_role, role);
        }

        switch (role) {
            case ROLE_SECONDARY:
                tv.setTextColor(theme.textSecondary);
                break;
            case ROLE_MUTED:
                tv.setTextColor(theme.textMuted);
                break;
            case ROLE_ACCENT:
                tv.setTextColor(theme.accent);
                break;
            case ROLE_ACCENT_BRIGHT:
                tv.setTextColor(theme.accentBright);
                break;
            case ROLE_GOLD:
                tv.setTextColor(theme.goldAccent);
                break;
            case ROLE_ON_ACCENT:
                tv.setTextColor(theme.textOnAccent);
                break;
            case ROLE_ERROR:
                tv.setTextColor(theme.errorColor);
                break;
            case ROLE_WARNING:
                tv.setTextColor(theme.warningColor);
                break;
            case ROLE_KEEP:
                break;
            case ROLE_PRIMARY:
            default:
                tv.setTextColor(theme.textPrimary);
                break;
        }
        if (tv instanceof EditText) {
            ((EditText) tv).setHintTextColor(theme.textMuted);
        }
    }

    private static void applyToMaterialButton(
            MaterialButton btn, AppTheme theme, StyleManager.UiStyle style, String tagStr) {
        int id = btn.getId();
        if (TAG_PILL_BUTTON.equals(tagStr) || id == R.id.btn_auto_best_server
                || id == R.id.btn_quick_import_tab
                || id == R.id.btn_import_ovpn_files
                || id == R.id.btn_profile_telegram
                || id == R.id.btn_select_server
                || id == R.id.btn_connect_imported
                || id == R.id.btn_apply_theme
                || id == R.id.btn_apply_style
                || id == R.id.btn_style_sample_primary) {
            applyToPillButton(btn, theme, style);
            btn.setTextColor(theme.textOnAccent);
            btn.setIconTint(ColorStateList.valueOf(theme.textOnAccent));
        } else if (TAG_PILL_OUTLINE.equals(tagStr) || id == R.id.btn_sort_latency
                || id == R.id.btn_refresh_nodes_action
                || id == R.id.btn_retry_discovery
                || id == R.id.btn_manage_import_tab
                || id == R.id.btn_link_saf_folder
                || id == R.id.btn_default_theme
                || id == R.id.btn_restore_style
                || id == R.id.btn_style_sample_outline) {
            applyToPillOutline(btn, theme, style);
            btn.setTextColor(theme.textPrimary);
            btn.setIconTint(ColorStateList.valueOf(theme.accent));
        }
    }

    private static void applyToImageIcon(ImageView iv, AppTheme theme, String tagStr) {
        if (TAG_SKIP_TINT.equals(tagStr)) {
            return;
        }
        int id = iv.getId();
        if (id == R.id.iv_temple_bg || id == R.id.iv_logo || id == R.id.iv_selected_flag
                || id == R.id.iv_server_flag) {
            return;
        }
        if (id == R.id.iv_power_icon) {
            View parent = iv.getParent() instanceof View ? (View) iv.getParent() : null;
            boolean active = parent != null && (parent.isSelected() || parent.isActivated());
            ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(getConnectButtonContentColor(theme, active)));
            return;
        }
        if (id == R.id.nav_icon_home || id == R.id.nav_icon_servers || id == R.id.nav_icon_import
                || id == R.id.nav_icon_process || id == R.id.nav_icon_settings || id == R.id.nav_icon_profile) {
            // Handled explicitly by BottomNavHelper.applyTheme
            return;
        }
        if (TAG_ICON_ACCENT.equals(tagStr)) {
            ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(theme.accent));
            return;
        }
        if (TAG_ICON_NEUTRAL.equals(tagStr)) {
            ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(theme.textSecondary));
            return;
        }

        // Preserve original semantic tint role once
        String tintRole = (String) iv.getTag(R.id.tag_theme_tint_role);
        if (tintRole == null) {
            ColorStateList existing = ImageViewCompat.getImageTintList(iv);
            if (existing != null) {
                int c = existing.getDefaultColor();
                if (c == 0xFFD8BD83) {
                    tintRole = ROLE_GOLD;
                } else if (c == 0xFF38BDF8 || c == 0xFF168BFF) {
                    tintRole = ROLE_ACCENT;
                } else if (c == 0xFF7DD3FC) {
                    tintRole = ROLE_ACCENT_BRIGHT;
                } else if (c == 0xFFB6C5D8 || c == 0xFF7689A6) {
                    tintRole = ROLE_SECONDARY;
                } else if (c == 0xFFF8FAFC || c == 0xFFFFFFFF) {
                    tintRole = ROLE_PRIMARY;
                } else {
                    tintRole = ROLE_KEEP;
                }
            } else {
                tintRole = ROLE_KEEP;
            }
            iv.setTag(R.id.tag_theme_tint_role, tintRole);
        }

        switch (tintRole) {
            case ROLE_ACCENT:
                ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(theme.accent));
                break;
            case ROLE_ACCENT_BRIGHT:
                ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(theme.accentBright));
                break;
            case ROLE_GOLD:
                ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(theme.goldAccent));
                break;
            case ROLE_SECONDARY:
                ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(theme.textSecondary));
                break;
            case ROLE_PRIMARY:
                ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(theme.textPrimary));
                break;
            default:
                break;
        }
    }

    public static void applyToSwitch(MaterialSwitch sw, AppTheme theme) {
        applyToSwitch(sw, theme, StyleManager.getCurrentStyle(sw != null ? sw.getContext() : null));
    }

    public static void applyToSwitch(MaterialSwitch sw, AppTheme theme, StyleManager.UiStyle style) {
        if (sw == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };
        if (safeStyle.usesGlassEffects) {
            // iOS-inspired sleek pill switch: white thumb, vivid accent track, borderless soft neutral track
            int trackUnchecked = theme.isLight ? 0xFFE2E8F0 : 0x52FFFFFF;
            int thumbColor = 0xFFFFFFFF;
            sw.setTrackTintList(new ColorStateList(states, new int[]{theme.accent, trackUnchecked}));
            sw.setTrackDecorationTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            sw.setThumbTintList(new ColorStateList(states, new int[]{thumbColor, thumbColor}));
        } else {
            // Android Material 3 switch: crisp outlined unchecked track + tonal thumb contrast
            int trackUnchecked = blendOpaque(theme.bgSolid, theme.textPrimary, theme.isLight ? 0.08f : 0.12f);
            int outlineUnchecked = adjustAlpha(theme.textMuted, 0.72f);
            int thumbUnchecked = theme.isLight ? 0xFF64748B : 0xFFCBD5E1;
            sw.setTrackTintList(new ColorStateList(states, new int[]{theme.accent, trackUnchecked}));
            sw.setTrackDecorationTintList(new ColorStateList(states, new int[]{Color.TRANSPARENT, outlineUnchecked}));
            sw.setThumbTintList(new ColorStateList(states, new int[]{theme.textOnAccent, thumbUnchecked}));
        }
    }

    public static void applyToTabLayout(TabLayout tabLayout, AppTheme theme) {
        applyToTabLayout(tabLayout, theme, StyleManager.getCurrentStyle(tabLayout != null ? tabLayout.getContext() : null));
    }

    public static void applyToTabLayout(TabLayout tabLayout, AppTheme theme, StyleManager.UiStyle style) {
        applyToCard(tabLayout, theme, false, style);
        tabLayout.setSelectedTabIndicatorColor(theme.accent);
        tabLayout.setTabTextColors(theme.textSecondary, theme.accent);
    }

    public static void applyToConnectButton(View btn, AppTheme theme) {
        applyToConnectButton(btn, theme, StyleManager.getCurrentStyle(btn != null ? btn.getContext() : null));
    }

    public static void applyToConnectButton(View btn, AppTheme theme, StyleManager.UiStyle style) {
        if (btn == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        boolean active = btn.isSelected() || btn.isActivated();
        if (safeStyle.usesGlassEffects) {
            btn.setBackgroundResource(theme.connectOrbDrawableRes);
        } else {
            float d = btn.getResources().getDisplayMetrics().density;
            int fillColor = active
                    ? theme.accent
                    : blendOpaque(theme.bgSolid, theme.textPrimary, theme.isLight ? 0.06f : 0.10f);
            int strokeColor = active
                    ? adjustAlpha(theme.accentBright, 0.55f)
                    : adjustAlpha(theme.accent, 0.45f);
            GradientDrawable m3Orb = new GradientDrawable();
            m3Orb.setShape(GradientDrawable.OVAL);
            m3Orb.setColor(fillColor);
            m3Orb.setStroke(Math.max(1, Math.round(1.5f * d)), strokeColor);
            RippleDrawable ripple = new RippleDrawable(
                    ColorStateList.valueOf(adjustAlpha(theme.accent, 0.25f)),
                    m3Orb,
                    m3Orb
            );
            btn.setBackground(ripple);
        }
        int contentColor = safeStyle.usesGlassEffects
                ? getConnectButtonContentColor(theme, active)
                : (active ? theme.textOnAccent : theme.accent);
        if (btn instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) btn;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (child instanceof ImageView) {
                    ImageViewCompat.setImageTintList((ImageView) child, ColorStateList.valueOf(contentColor));
                } else if (child instanceof TextView) {
                    ((TextView) child).setTextColor(contentColor);
                }
            }
        }
    }

    public static int getConnectButtonContentColor(AppTheme theme, boolean activeOrConnecting) {
        if (theme == null) {
            return Color.WHITE;
        }
        return activeOrConnecting ? theme.connectTextActive : theme.connectTextDisconnected;
    }

    public static void applyToCard(View view, AppTheme theme, boolean active) {
        if (view == null || theme == null) {
            return;
        }
        applyToCard(view, theme, active, StyleManager.getCurrentStyle(view.getContext()));
    }

    public static void applyToCard(View view, AppTheme theme, boolean active, StyleManager.UiStyle style) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        int padL = view.getPaddingLeft();
        int padT = view.getPaddingTop();
        int padR = view.getPaddingRight();
        int padB = view.getPaddingBottom();
        view.setBackground(buildCardDrawable(view.getContext(), theme, active, safeStyle.cardCornerDp, safeStyle));
        view.setPadding(padL, padT, padR, padB);
    }

    public static void applyToServerCard(View view, AppTheme theme) {
        if (view == null || theme == null) {
            return;
        }
        applyToServerCard(view, theme, StyleManager.getCurrentStyle(view.getContext()));
    }

    public static void applyToServerCard(View view, AppTheme theme, StyleManager.UiStyle style) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        int padL = view.getPaddingLeft();
        int padT = view.getPaddingTop();
        int padR = view.getPaddingRight();
        int padB = view.getPaddingBottom();
        view.setBackground(buildCardDrawable(view.getContext(), theme, true, safeStyle.cardCornerDp, safeStyle));
        view.setPadding(padL, padT, padR, padB);
    }

    public static void applyToNavBar(View view, AppTheme theme) {
        if (view == null || theme == null) {
            return;
        }
        applyToNavBar(view, theme, StyleManager.getCurrentStyle(view.getContext()));
    }

    public static void applyToNavBar(View view, AppTheme theme, StyleManager.UiStyle style) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        int padL = view.getPaddingLeft();
        int padT = view.getPaddingTop();
        int padR = view.getPaddingRight();
        int padB = view.getPaddingBottom();
        view.setBackground(buildNavBarDrawable(view.getContext(), theme, safeStyle));
        view.setPadding(padL, padT, padR, padB);
    }

    public static void applyToNavActivePill(View view, AppTheme theme) {
        if (view == null || theme == null) {
            return;
        }
        applyToNavActivePill(view, theme, StyleManager.getCurrentStyle(view.getContext()));
    }

    public static void applyToNavActivePill(View view, AppTheme theme, StyleManager.UiStyle style) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        float d = view.getResources().getDisplayMetrics().density;
        if (safeStyle == StyleManager.UiStyle.MINIMAL_LESS) {
            GradientDrawable pill = new GradientDrawable();
            pill.setShape(GradientDrawable.RECTANGLE);
            pill.setCornerRadius(6f * d);
            pill.setColor(adjustAlpha(theme.accent, theme.isLight ? 0.10f : 0.16f));
            pill.setStroke(Math.max(1, Math.round(0.8f * d)), adjustAlpha(theme.accent, 0.45f));
            view.setBackground(pill);
            return;
        }
        if (!safeStyle.usesGlassEffects) {
            // Material 3 solid stadium indicator pill without border or top glowing line
            GradientDrawable pill = new GradientDrawable();
            pill.setShape(GradientDrawable.RECTANGLE);
            pill.setCornerRadius(99f * d);
            pill.setColor(blendOpaque(theme.bgSolid, theme.accent, theme.isLight ? 0.18f : 0.28f));
            view.setBackground(pill);
            return;
        }

        int pillAccent = safeStyle.goldTrim ? theme.goldAccent : theme.accentBright;
        GradientDrawable pill = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        safeStyle.goldTrim ? adjustAlpha(theme.goldAccent, 0.24f) : theme.accentSoft,
                        adjustAlpha(safeStyle.goldTrim ? theme.goldAccent : theme.accent, 0.10f)
                }
        );
        float pillRadius = safeStyle == StyleManager.UiStyle.CYBER_HUD ? 6f : (safeStyle == StyleManager.UiStyle.SOFT_CLOUD ? 99f : 16f);
        pill.setCornerRadius(pillRadius * d);
        pill.setStroke(Math.max(1, Math.round(1f * d)), adjustAlpha(pillAccent, 0.68f));

        GradientDrawable topGlow = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00FFFFFF, pillAccent, 0x00FFFFFF}
        );
        topGlow.setCornerRadius(2f * d);

        LayerDrawable layer = new LayerDrawable(new Drawable[]{pill, topGlow});
        layer.setLayerGravity(1, Gravity.TOP | Gravity.FILL_HORIZONTAL);
        layer.setLayerHeight(1, Math.max(1, Math.round(2f * d)));
        int side = Math.round((safeStyle == StyleManager.UiStyle.CYBER_HUD ? 4f : 10f) * d);
        layer.setLayerInset(1, side, 0, side, 0);
        view.setBackground(layer);
    }

    public static void applyToPillButton(View view, AppTheme theme) {
        if (view == null || theme == null) {
            return;
        }
        applyToPillButton(view, theme, StyleManager.getCurrentStyle(view.getContext()));
    }

    public static void applyToPillButton(View view, AppTheme theme, StyleManager.UiStyle style) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        float d = view.getResources().getDisplayMetrics().density;
        int padL = view.getPaddingLeft();
        int padT = view.getPaddingTop();
        int padR = view.getPaddingRight();
        int padB = view.getPaddingBottom();

        if (!safeStyle.usesGlassEffects) {
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.RECTANGLE);
            fill.setCornerRadius(safeStyle.buttonCornerDp * d);
            fill.setColor(theme.accent);
            RippleDrawable ripple = new RippleDrawable(
                    ColorStateList.valueOf(adjustAlpha(theme.textOnAccent, 0.24f)),
                    fill,
                    fill
            );
            view.setBackground(ripple);
            view.setPadding(padL, padT, padR, padB);
            return;
        }

        GradientDrawable glow = new GradientDrawable();
        glow.setShape(GradientDrawable.RECTANGLE);
        glow.setCornerRadius((safeStyle.buttonCornerDp + 1f) * d);
        glow.setColor(adjustAlpha(theme.accent, 0.22f));

        GradientDrawable fill = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{theme.accent, theme.accentBright}
        );
        fill.setCornerRadius(safeStyle.buttonCornerDp * d);
        fill.setStroke(Math.max(1, Math.round(1f * d)), adjustAlpha(theme.accentBright, 0.85f));

        LayerDrawable layer = new LayerDrawable(new Drawable[]{glow, fill});
        int inset = Math.round(1f * d);
        layer.setLayerInset(1, inset, inset, inset, inset);

        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(adjustAlpha(theme.textOnAccent, 0.25f)),
                layer,
                fill
        );
        view.setBackground(ripple);
        view.setPadding(padL, padT, padR, padB);
    }

    public static void applyToPillOutline(View view, AppTheme theme) {
        if (view == null || theme == null) {
            return;
        }
        applyToPillOutline(view, theme, StyleManager.getCurrentStyle(view.getContext()));
    }

    public static void applyToPillOutline(View view, AppTheme theme, StyleManager.UiStyle style) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        float d = view.getResources().getDisplayMetrics().density;
        int padL = view.getPaddingLeft();
        int padT = view.getPaddingTop();
        int padR = view.getPaddingRight();
        int padB = view.getPaddingBottom();

        GradientDrawable fill;
        if (safeStyle == StyleManager.UiStyle.MINIMAL_LESS) {
            fill = new GradientDrawable();
            fill.setShape(GradientDrawable.RECTANGLE);
            fill.setCornerRadius(safeStyle.buttonCornerDp * d);
            fill.setColor(Color.TRANSPARENT);
            fill.setStroke(Math.max(1, Math.round(0.8f * d)), adjustAlpha(theme.textMuted, 0.42f));
        } else if (safeStyle.usesGlassEffects) {
            fill = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{theme.cardStart, theme.cardEnd}
            );
            fill.setCornerRadius(safeStyle.buttonCornerDp * d);
            fill.setStroke(Math.max(1, Math.round(1f * d)),
                    safeStyle.goldTrim ? adjustAlpha(theme.goldAccent, 0.72f) : theme.cardBorderActive);
        } else {
            fill = new GradientDrawable();
            fill.setShape(GradientDrawable.RECTANGLE);
            fill.setCornerRadius(safeStyle.buttonCornerDp * d);
            fill.setColor(blendOpaque(theme.bgSolid, theme.textPrimary, theme.isLight ? 0.04f : 0.07f));
            fill.setStroke(Math.max(1, Math.round(1f * d)), adjustAlpha(theme.textMuted, 0.50f));
        }

        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(adjustAlpha(theme.accent, 0.22f)),
                fill,
                fill
        );
        view.setBackground(ripple);
        view.setPadding(padL, padT, padR, padB);
    }

    public static void applyToStatusBadge(View view, AppTheme theme) {
        if (view == null || theme == null) {
            return;
        }
        applyToStatusBadge(view, theme, StyleManager.getCurrentStyle(view.getContext()));
    }

    public static void applyToStatusBadge(View view, AppTheme theme, StyleManager.UiStyle style) {
        if (view == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        float d = view.getResources().getDisplayMetrics().density;
        int padL = view.getPaddingLeft();
        int padT = view.getPaddingTop();
        int padR = view.getPaddingRight();
        int padB = view.getPaddingBottom();

        GradientDrawable pill;
        if (safeStyle == StyleManager.UiStyle.MINIMAL_LESS) {
            pill = new GradientDrawable();
            pill.setShape(GradientDrawable.RECTANGLE);
            pill.setCornerRadius(4f * d);
            pill.setColor(Color.TRANSPARENT);
            pill.setStroke(Math.max(1, Math.round(0.8f * d)), adjustAlpha(theme.textMuted, 0.35f));
        } else if (safeStyle.usesGlassEffects) {
            pill = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{theme.cardStart, theme.cardEnd}
            );
            pill.setCornerRadius((safeStyle == StyleManager.UiStyle.CYBER_HUD ? 4f : 99f) * d);
            pill.setStroke(Math.max(1, Math.round(1f * d)),
                    adjustAlpha(safeStyle.goldTrim ? theme.goldAccent : theme.accentBright, safeStyle.goldTrim ? 0.85f : 0.55f));
        } else {
            pill = new GradientDrawable();
            pill.setShape(GradientDrawable.RECTANGLE);
            pill.setCornerRadius(8f * d);
            pill.setColor(blendOpaque(theme.bgSolid, theme.accent, theme.isLight ? 0.14f : 0.24f));
        }
        view.setBackground(pill);
        view.setPadding(padL, padT, padR, padB);
    }

    public static Drawable buildGlassCardDrawable(Context context, AppTheme theme, boolean active, float cornerDp) {
        return buildCardDrawable(context, theme, active, cornerDp, StyleManager.getCurrentStyle(context));
    }

    public static Drawable buildCardDrawable(
            Context context, AppTheme theme, boolean active, float cornerDp, StyleManager.UiStyle style) {
        float d = context.getResources().getDisplayMetrics().density;
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;

        if (safeStyle == StyleManager.UiStyle.MINIMAL_LESS) {
            // Ultra-minimal flat matte card with razor hairline border and zero glow
            int surfaceColor = theme.isLight
                    ? (active ? 0xFFFFFFFF : 0xFFF8FAFC)
                    : blendOpaque(theme.bgSolid, theme.textPrimary, active ? 0.055f : 0.025f);
            int strokeColor = active
                    ? adjustAlpha(theme.accent, 0.72f)
                    : adjustAlpha(theme.textMuted, theme.isLight ? 0.20f : 0.16f);
            GradientDrawable body = new GradientDrawable();
            body.setShape(GradientDrawable.RECTANGLE);
            body.setCornerRadius(cornerDp * d);
            body.setColor(surfaceColor);
            body.setStroke(Math.max(1, Math.round((active ? 1.1f : 0.7f) * d)), strokeColor);
            return body;
        }

        if (!safeStyle.usesGlassEffects) {
            // Material 3 clean tonal elevated card: solid/near-opaque fill, crisp border, zero glow/sheen
            int surfaceColor = blendOpaque(
                    theme.bgSolid,
                    active ? theme.accent : theme.textPrimary,
                    theme.isLight ? (active ? 0.08f : 0.03f) : (active ? 0.16f : 0.07f)
            );
            if (theme.isLight && !active) {
                surfaceColor = 0xFFFFFFFF;
            }
            int strokeColor = active
                    ? theme.accent
                    : adjustAlpha(theme.textMuted, theme.isLight ? 0.26f : 0.22f);
            GradientDrawable body = new GradientDrawable();
            body.setShape(GradientDrawable.RECTANGLE);
            body.setCornerRadius(cornerDp * d);
            body.setColor(adjustAlpha(surfaceColor, 0.96f));
            body.setStroke(Math.max(1, Math.round((active ? 1.8f : 1.0f) * d)), strokeColor);
            return body;
        }

        boolean isCyber = safeStyle == StyleManager.UiStyle.CYBER_HUD;
        boolean isRoyal = safeStyle.goldTrim;
        boolean isCloud = safeStyle == StyleManager.UiStyle.SOFT_CLOUD;

        int strokePx = Math.max(1, Math.round((active ? (isCyber ? 1.6f : 1.4f) : 1.0f) * d));
        int glowInset = Math.round((active ? (isCloud ? 3.0f : 2.0f) : (isCloud ? 1.8f : 1.2f)) * d);

        int glowColor = isRoyal
                ? adjustAlpha(theme.goldAccent, active ? 0.24f : 0.10f)
                : (active ? adjustAlpha(theme.accent, isCloud ? 0.26f : 0.22f) : theme.cardGlow);
        int borderColor = isRoyal
                ? adjustAlpha(theme.goldAccent, active ? 0.92f : 0.48f)
                : (active ? theme.cardBorderActive : (isCyber ? adjustAlpha(theme.accent, 0.55f) : theme.cardBorder));

        GradientDrawable glow = new GradientDrawable();
        glow.setShape(GradientDrawable.RECTANGLE);
        glow.setCornerRadius((cornerDp + (isCloud ? 2.5f : 1.5f)) * d);
        glow.setColor(glowColor);

        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                active
                        ? new int[]{theme.cardActiveStart, theme.cardActiveEnd}
                        : new int[]{theme.cardStart, theme.cardEnd}
        );
        body.setCornerRadius(cornerDp * d);
        body.setStroke(strokePx, borderColor);

        int sheenColor = isRoyal ? adjustAlpha(0xFFF3D999, 0.72f) : theme.cardHighlight;
        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00FFFFFF, sheenColor, 0x00FFFFFF}
        );
        sheen.setCornerRadius(2f * d);

        LayerDrawable layer = new LayerDrawable(new Drawable[]{glow, body, sheen});
        layer.setLayerInset(1, glowInset, glowInset, glowInset, glowInset);
        int sheenH = Math.max(1, Math.round((isCyber ? 2.0f : 1.5f) * d));
        int sheenSide = Math.round((isCyber ? 8f : isCloud ? 26f : 20f) * d);
        int sheenTop = glowInset + Math.max(1, Math.round(1f * d));
        layer.setLayerGravity(2, Gravity.TOP | Gravity.FILL_HORIZONTAL);
        layer.setLayerHeight(2, sheenH);
        layer.setLayerInset(2, sheenSide, sheenTop, sheenSide, 0);
        return layer;
    }

    private static Drawable buildNavBarDrawable(Context context, AppTheme theme, StyleManager.UiStyle style) {
        float d = context.getResources().getDisplayMetrics().density;
        if (style == StyleManager.UiStyle.MINIMAL_LESS) {
            ColorDrawable bg = new ColorDrawable(theme.isLight ? 0xFFFFFFFF : blendOpaque(theme.bgSolid, theme.textPrimary, 0.02f));
            ColorDrawable topLine = new ColorDrawable(adjustAlpha(theme.textMuted, theme.isLight ? 0.16f : 0.14f));
            LayerDrawable layer = new LayerDrawable(new Drawable[]{bg, topLine});
            layer.setLayerGravity(1, Gravity.TOP | Gravity.FILL_HORIZONTAL);
            layer.setLayerHeight(1, Math.max(1, Math.round(0.75f * d)));
            return layer;
        }
        if (!style.usesGlassEffects) {
            // Material 3 docked full-width tonal bar with crisp 1dp top hairline
            int surfaceColor = theme.isLight
                    ? 0xFFF8FAFC
                    : blendOpaque(theme.bgSolid, theme.textPrimary, 0.08f);
            ColorDrawable bg = new ColorDrawable(surfaceColor);
            ColorDrawable topLine = new ColorDrawable(adjustAlpha(theme.textMuted, theme.isLight ? 0.22f : 0.24f));
            LayerDrawable layer = new LayerDrawable(new Drawable[]{bg, topLine});
            layer.setLayerGravity(1, Gravity.TOP | Gravity.FILL_HORIZONTAL);
            layer.setLayerHeight(1, Math.max(1, Math.round(1f * d)));
            return layer;
        }

        boolean isRoyal = style.goldTrim;
        boolean isCyber = style == StyleManager.UiStyle.CYBER_HUD;
        float radiusDp = style.navCornerDp > 0f ? style.navCornerDp : 26f;
        int glowInset = Math.round(1.5f * d);

        GradientDrawable glow = new GradientDrawable();
        glow.setShape(GradientDrawable.RECTANGLE);
        glow.setCornerRadius((radiusDp + 1f) * d);
        glow.setColor(adjustAlpha(isRoyal ? theme.goldAccent : theme.accent, theme.isLight ? 0.14f : 0.20f));

        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{theme.navBarStart, theme.navBarEnd}
        );
        body.setCornerRadius(radiusDp * d);
        body.setStroke(Math.max(1, Math.round(1f * d)),
                isRoyal ? adjustAlpha(theme.goldAccent, 0.60f) : (isCyber ? adjustAlpha(theme.accent, 0.65f) : theme.cardBorder));

        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00FFFFFF, isRoyal ? adjustAlpha(0xFFF3D999, 0.72f) : theme.cardHighlight, 0x00FFFFFF}
        );
        sheen.setCornerRadius(2f * d);

        LayerDrawable layer = new LayerDrawable(new Drawable[]{glow, body, sheen});
        layer.setLayerInset(1, glowInset, glowInset, glowInset, glowInset);
        layer.setLayerGravity(2, Gravity.TOP | Gravity.FILL_HORIZONTAL);
        layer.setLayerHeight(2, Math.max(1, Math.round(1.5f * d)));
        int side = Math.round((isCyber ? 10f : 26f) * d);
        layer.setLayerInset(2, side, glowInset + Math.round(1f * d), side, 0);
        return layer;
    }

    /**
     * Builds a MaterialAlertDialogBuilder styled for the active theme (Light vs Dark themes).
     */
    public static MaterialAlertDialogBuilder createDialogBuilder(Context context) {
        AppTheme theme = getCurrentTheme(context);
        int styleRes = theme.isLight ? R.style.Theme_AngkorVPN_Light : R.style.Theme_AngkorVPN;
        return new MaterialAlertDialogBuilder(context, styleRes);
    }

    /**
     * Applies the active theme + UI style (glass vs Material 3 28dp dialog) to an AlertDialog.
     */
    public static AlertDialog showStyledDialog(MaterialAlertDialogBuilder builder, Context context) {
        AlertDialog dialog = builder.show();
        styleDialog(dialog, getCurrentTheme(context), StyleManager.getCurrentStyle(context));
        return dialog;
    }

    public static void styleDialog(AlertDialog dialog, AppTheme theme) {
        if (dialog == null || theme == null) {
            return;
        }
        styleDialog(dialog, theme, StyleManager.getCurrentStyle(dialog.getContext()));
    }

    public static void styleDialog(AlertDialog dialog, AppTheme theme, StyleManager.UiStyle style) {
        if (dialog == null || theme == null) {
            return;
        }
        StyleManager.UiStyle safeStyle = style != null ? style : StyleManager.DEFAULT_STYLE;
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(
                    buildCardDrawable(dialog.getContext(), theme, true, safeStyle.dialogCornerDp, safeStyle));
        }
        TextView title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
        if (title != null) {
            title.setTextColor(theme.textPrimary);
        }
        TextView msg = dialog.findViewById(android.R.id.message);
        if (msg != null) {
            msg.setTextColor(theme.textSecondary);
        }
        Button pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (pos != null) {
            pos.setTextColor(theme.accent);
        }
        Button neg = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (neg != null) {
            neg.setTextColor(theme.textSecondary);
        }
        Button neu = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (neu != null) {
            neu.setTextColor(theme.goldAccent);
        }
    }

    public static int blendOpaque(int baseColor, int overlayColor, float overlayRatio) {
        float t = Math.max(0f, Math.min(1f, overlayRatio));
        int r = Math.round(Color.red(baseColor) * (1f - t) + Color.red(overlayColor) * t);
        int g = Math.round(Color.green(baseColor) * (1f - t) + Color.green(overlayColor) * t);
        int b = Math.round(Color.blue(baseColor) * (1f - t) + Color.blue(overlayColor) * t);
        return Color.rgb(r, g, b);
    }

    public static int adjustAlpha(int color, float factor) {
        int alpha = Math.max(0, Math.min(255, Math.round(Color.alpha(color) * factor)));
        if (Color.alpha(color) == 255) {
            alpha = Math.max(0, Math.min(255, Math.round(255f * factor)));
        }
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
