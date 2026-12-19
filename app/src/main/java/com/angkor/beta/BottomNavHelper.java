package com.angkor.beta;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.widget.ImageViewCompat;

/**
 * Coordinates the floating glass 5-tab bottom navigation bar (Home, Servers, Import,
 * Settings, Profile) with dynamic ThemeManager colors and smooth selection animation.
 */
public final class BottomNavHelper {

    public enum Tab {
        HOME,
        SERVERS,
        IMPORT,
        SETTINGS,
        PROFILE
    }

    private BottomNavHelper() {
    }

    public static void setup(Activity activity, Tab activeTab) {
        View navBar = activity.findViewById(R.id.bottom_nav_bar);
        if (navBar == null) {
            return;
        }
        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(activity);
        ThemeManager.applyToNavBar(navBar, theme);

        bindTab(activity, R.id.nav_tab_home, R.id.nav_pill_home, R.id.nav_icon_home, R.id.nav_label_home,
                activeTab == Tab.HOME, theme, true,
                () -> navigateTo(activity, activeTab, Tab.HOME, MainActivity.class));
        bindTab(activity, R.id.nav_tab_servers, R.id.nav_pill_servers, R.id.nav_icon_servers, R.id.nav_label_servers,
                activeTab == Tab.SERVERS, theme, true,
                () -> navigateTo(activity, activeTab, Tab.SERVERS, ServerActivity.class));
        bindTab(activity, R.id.nav_tab_import, R.id.nav_pill_import, R.id.nav_icon_import, R.id.nav_label_import,
                activeTab == Tab.IMPORT, theme, true,
                () -> navigateTo(activity, activeTab, Tab.IMPORT, ImportActivity.class));
        bindTab(activity, R.id.nav_tab_settings, R.id.nav_pill_settings, R.id.nav_icon_settings, R.id.nav_label_settings,
                activeTab == Tab.SETTINGS, theme, true,
                () -> navigateTo(activity, activeTab, Tab.SETTINGS, SettingsActivity.class));
        bindTab(activity, R.id.nav_tab_profile, R.id.nav_pill_profile, R.id.nav_icon_profile, R.id.nav_label_profile,
                activeTab == Tab.PROFILE, theme, true,
                () -> navigateTo(activity, activeTab, Tab.PROFILE, ProfileActivity.class));
    }

    public static void applyTheme(Activity activity, ThemeManager.AppTheme theme) {
        View navBar = activity.findViewById(R.id.bottom_nav_bar);
        if (navBar == null || theme == null) {
            return;
        }
        ThemeManager.applyToNavBar(navBar, theme);
        recolorTab(activity, R.id.nav_tab_home, R.id.nav_pill_home, R.id.nav_icon_home, R.id.nav_label_home, theme);
        recolorTab(activity, R.id.nav_tab_servers, R.id.nav_pill_servers, R.id.nav_icon_servers, R.id.nav_label_servers, theme);
        recolorTab(activity, R.id.nav_tab_import, R.id.nav_pill_import, R.id.nav_icon_import, R.id.nav_label_import, theme);
        recolorTab(activity, R.id.nav_tab_settings, R.id.nav_pill_settings, R.id.nav_icon_settings, R.id.nav_label_settings, theme);
        recolorTab(activity, R.id.nav_tab_profile, R.id.nav_pill_profile, R.id.nav_icon_profile, R.id.nav_label_profile, theme);
    }

    private static void recolorTab(
            Activity activity, int containerId, int pillId, int iconId, int labelId, ThemeManager.AppTheme theme) {
        View container = activity.findViewById(containerId);
        if (container == null) {
            return;
        }
        boolean isActive = container.isSelected();
        View pill = activity.findViewById(pillId);
        ImageView icon = activity.findViewById(iconId);
        TextView label = activity.findViewById(labelId);
        if (pill != null) {
            if (isActive) {
                ThemeManager.applyToNavActivePill(pill, theme);
            } else {
                pill.setBackground(null);
            }
        }
        if (icon != null) {
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(isActive ? theme.accent : theme.textMuted));
        }
        if (label != null) {
            label.setTextColor(isActive ? theme.accentBright : theme.textMuted);
        }
    }

    private static void bindTab(
            Activity activity,
            int containerId,
            int pillId,
            int iconId,
            int labelId,
            boolean isActive,
            ThemeManager.AppTheme theme,
            boolean animate,
            Runnable onClick) {
        View container = activity.findViewById(containerId);
        View pill = activity.findViewById(pillId);
        ImageView icon = activity.findViewById(iconId);
        TextView label = activity.findViewById(labelId);

        if (pill != null) {
            if (isActive) {
                ThemeManager.applyToNavActivePill(pill, theme);
                if (animate) {
                    pill.setScaleX(0.84f);
                    pill.setScaleY(0.84f);
                    pill.setAlpha(0.65f);
                    pill.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .alpha(1f)
                            .setInterpolator(new OvershootInterpolator(1.6f))
                            .setDuration(240)
                            .start();
                }
            } else {
                pill.setBackground(null);
                pill.setScaleX(1f);
                pill.setScaleY(1f);
                pill.setAlpha(1f);
            }
        }
        if (icon != null) {
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(isActive ? theme.accent : theme.textMuted));
            icon.animate()
                    .scaleX(isActive ? 1.08f : 1.0f)
                    .scaleY(isActive ? 1.08f : 1.0f)
                    .setDuration(180)
                    .start();
        }
        if (label != null) {
            label.setTextColor(isActive ? theme.accentBright : theme.textMuted);
            label.setTypeface(null, isActive ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        if (container != null) {
            container.setSelected(isActive);
            container.setOnClickListener(v -> {
                if (!isActive) {
                    v.animate()
                            .scaleX(0.92f)
                            .scaleY(0.92f)
                            .setDuration(75)
                            .withEndAction(() -> {
                                v.setScaleX(1f);
                                v.setScaleY(1f);
                                onClick.run();
                            })
                            .start();
                }
            });
        }
    }

    @SuppressWarnings("deprecation")
    private static void navigateTo(Activity current, Tab from, Tab target, Class<? extends Activity> targetClass) {
        Intent intent = new Intent(current, targetClass);
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (target == Tab.HOME) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        }
        current.startActivity(intent);
        current.overridePendingTransition(R.anim.nav_fade_in, R.anim.nav_fade_out);
        if (from != Tab.HOME && target != Tab.HOME) {
            current.finish();
        }
    }
}
