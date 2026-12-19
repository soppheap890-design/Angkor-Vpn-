package com.angkor.beta;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

/**
 * Coordinates the 5-section premium Khmer bottom navigation bar (Home, Servers, Import OVPN,
 * Settings, Profile) with neon-blue active states and smooth lightweight transitions.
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

        int activeColor = ContextCompat.getColor(activity, R.color.angkor_neon_blue);
        int inactiveColor = ContextCompat.getColor(activity, R.color.angkor_text_muted);

        bindTab(activity, R.id.nav_tab_home, R.id.nav_pill_home, R.id.nav_icon_home, R.id.nav_label_home,
                activeTab == Tab.HOME, activeColor, inactiveColor, () -> navigateTo(activity, activeTab, Tab.HOME, MainActivity.class));
        bindTab(activity, R.id.nav_tab_servers, R.id.nav_pill_servers, R.id.nav_icon_servers, R.id.nav_label_servers,
                activeTab == Tab.SERVERS, activeColor, inactiveColor, () -> navigateTo(activity, activeTab, Tab.SERVERS, ServerActivity.class));
        bindTab(activity, R.id.nav_tab_import, R.id.nav_pill_import, R.id.nav_icon_import, R.id.nav_label_import,
                activeTab == Tab.IMPORT, activeColor, inactiveColor, () -> navigateTo(activity, activeTab, Tab.IMPORT, ImportActivity.class));
        bindTab(activity, R.id.nav_tab_settings, R.id.nav_pill_settings, R.id.nav_icon_settings, R.id.nav_label_settings,
                activeTab == Tab.SETTINGS, activeColor, inactiveColor, () -> navigateTo(activity, activeTab, Tab.SETTINGS, SettingsActivity.class));
        bindTab(activity, R.id.nav_tab_profile, R.id.nav_pill_profile, R.id.nav_icon_profile, R.id.nav_label_profile,
                activeTab == Tab.PROFILE, activeColor, inactiveColor, () -> navigateTo(activity, activeTab, Tab.PROFILE, ProfileActivity.class));
    }

    private static void bindTab(
            Activity activity,
            int containerId,
            int pillId,
            int iconId,
            int labelId,
            boolean isActive,
            int activeColor,
            int inactiveColor,
            Runnable onClick) {
        View container = activity.findViewById(containerId);
        View pill = activity.findViewById(pillId);
        ImageView icon = activity.findViewById(iconId);
        TextView label = activity.findViewById(labelId);

        if (pill != null) {
            pill.setBackgroundResource(isActive ? R.drawable.bg_nav_active_pill : 0);
        }
        int tint = isActive ? activeColor : inactiveColor;
        if (icon != null) {
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(tint));
        }
        if (label != null) {
            label.setTextColor(tint);
            label.setTypeface(null, isActive ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        if (container != null) {
            container.setSelected(isActive);
            container.setOnClickListener(v -> {
                if (!isActive) {
                    onClick.run();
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
