package com.angkor.beta;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

/**
 * Coordinates the floating dark-glass 5-tab bottom navigation bar (Home, Servers, Import,
 * Settings, Profile) with electric-cyan active glow and smooth lightweight selection animation.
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

        int activeIconColor = ContextCompat.getColor(activity, R.color.angkor_neon_blue);
        int activeLabelColor = ContextCompat.getColor(activity, R.color.angkor_ice_blue);
        int inactiveColor = ContextCompat.getColor(activity, R.color.angkor_text_muted);

        bindTab(activity, R.id.nav_tab_home, R.id.nav_pill_home, R.id.nav_icon_home, R.id.nav_label_home,
                activeTab == Tab.HOME, activeIconColor, activeLabelColor, inactiveColor,
                () -> navigateTo(activity, activeTab, Tab.HOME, MainActivity.class));
        bindTab(activity, R.id.nav_tab_servers, R.id.nav_pill_servers, R.id.nav_icon_servers, R.id.nav_label_servers,
                activeTab == Tab.SERVERS, activeIconColor, activeLabelColor, inactiveColor,
                () -> navigateTo(activity, activeTab, Tab.SERVERS, ServerActivity.class));
        bindTab(activity, R.id.nav_tab_import, R.id.nav_pill_import, R.id.nav_icon_import, R.id.nav_label_import,
                activeTab == Tab.IMPORT, activeIconColor, activeLabelColor, inactiveColor,
                () -> navigateTo(activity, activeTab, Tab.IMPORT, ImportActivity.class));
        bindTab(activity, R.id.nav_tab_settings, R.id.nav_pill_settings, R.id.nav_icon_settings, R.id.nav_label_settings,
                activeTab == Tab.SETTINGS, activeIconColor, activeLabelColor, inactiveColor,
                () -> navigateTo(activity, activeTab, Tab.SETTINGS, SettingsActivity.class));
        bindTab(activity, R.id.nav_tab_profile, R.id.nav_pill_profile, R.id.nav_icon_profile, R.id.nav_label_profile,
                activeTab == Tab.PROFILE, activeIconColor, activeLabelColor, inactiveColor,
                () -> navigateTo(activity, activeTab, Tab.PROFILE, ProfileActivity.class));
    }

    private static void bindTab(
            Activity activity,
            int containerId,
            int pillId,
            int iconId,
            int labelId,
            boolean isActive,
            int activeIconColor,
            int activeLabelColor,
            int inactiveColor,
            Runnable onClick) {
        View container = activity.findViewById(containerId);
        View pill = activity.findViewById(pillId);
        ImageView icon = activity.findViewById(iconId);
        TextView label = activity.findViewById(labelId);

        if (pill != null) {
            pill.setBackgroundResource(isActive ? R.drawable.bg_nav_active_pill : 0);
            if (isActive) {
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
            } else {
                pill.setScaleX(1f);
                pill.setScaleY(1f);
                pill.setAlpha(1f);
            }
        }
        if (icon != null) {
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(isActive ? activeIconColor : inactiveColor));
            icon.animate()
                    .scaleX(isActive ? 1.08f : 1.0f)
                    .scaleY(isActive ? 1.08f : 1.0f)
                    .setDuration(180)
                    .start();
        }
        if (label != null) {
            label.setTextColor(isActive ? activeLabelColor : inactiveColor);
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
