package com.angkor.beta;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.widget.CompoundButtonCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;

/**
 * Reusable Join Telegram prompt (t.me/pheapmod2026) styled dynamically with the active
 * ThemeManager palette and StyleManager interface mode (Liquid Glass vs Material 3).
 */
public final class TelegramDialogHelper {

    public static final String PREFS_NAME = "angkor_vpn_prefs";
    public static final String KEY_HIDE_TELEGRAM_DIALOG = "hide_telegram_dialog";

    private static boolean shownThisSession = false;

    private TelegramDialogHelper() {
    }

    public static boolean shouldShowOnLaunch(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return !prefs.getBoolean(KEY_HIDE_TELEGRAM_DIALOG, false);
    }

    public static void setDontShowAgain(Context context, boolean dontShow) {
        if (context == null) {
            return;
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_HIDE_TELEGRAM_DIALOG, dontShow)
                .apply();
    }

    public static void resetSessionState() {
        shownThisSession = false;
    }

    public static AlertDialog maybeShowOnLaunch(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return null;
        }
        if (shownThisSession || !shouldShowOnLaunch(activity)) {
            return null;
        }
        shownThisSession = true;
        return show(activity, true);
    }

    public static AlertDialog show(Activity activity) {
        return show(activity, false);
    }

    public static AlertDialog show(Activity activity, boolean showOptOut) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return null;
        }

        ThemeManager.AppTheme theme = ThemeManager.getCurrentTheme(activity);
        StyleManager.UiStyle style = StyleManager.getCurrentStyle(activity);

        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_join_telegram, null, false);
        applyThemeToContent(content, theme, style);

        MaterialCheckBox cbDontShow = content.findViewById(R.id.cb_telegram_dont_show);
        if (cbDontShow != null) {
            cbDontShow.setVisibility(showOptOut ? View.VISIBLE : View.GONE);
            cbDontShow.setChecked(!shouldShowOnLaunch(activity));
        }

        AlertDialog dialog = ThemeManager.createDialogBuilder(activity)
                .setView(content)
                .setCancelable(true)
                .create();

        dialog.setOnShowListener(d -> {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            }
            content.setBackground(ThemeManager.buildCardDrawable(
                    activity, theme, true, style.dialogCornerDp, style));
        });

        View.OnClickListener openAction = v -> {
            if (showOptOut && cbDontShow != null && cbDontShow.isChecked()) {
                setDontShowAgain(activity, true);
            }
            dialog.dismiss();
            openTelegram(activity);
        };

        View btnJoin = content.findViewById(R.id.btn_telegram_join);
        if (btnJoin != null) {
            btnJoin.setOnClickListener(openAction);
        }
        View chipChannel = content.findViewById(R.id.chip_telegram_channel);
        if (chipChannel != null) {
            chipChannel.setOnClickListener(openAction);
        }
        View btnLater = content.findViewById(R.id.btn_telegram_later);
        if (btnLater != null) {
            btnLater.setOnClickListener(v -> {
                if (showOptOut && cbDontShow != null && cbDontShow.isChecked()) {
                    setDontShowAgain(activity, true);
                }
                dialog.dismiss();
            });
        }

        dialog.show();
        return dialog;
    }

    public static void openTelegram(Context context) {
        if (context == null) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(context.getString(R.string.telegram_url)));
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        } catch (Exception ignored) {
        }
    }

    private static void applyThemeToContent(
            View root,
            ThemeManager.AppTheme theme,
            StyleManager.UiStyle style) {
        float d = root.getResources().getDisplayMetrics().density;

        View badge = root.findViewById(R.id.telegram_icon_badge);
        if (badge != null) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(theme.accentSoft);
            circle.setStroke(Math.max(1, Math.round(1.4f * d)),
                    style.usesGlassEffects ? theme.cardBorderActive : ThemeManager.adjustAlpha(theme.accent, 0.35f));
            badge.setBackground(circle);
        }

        ImageView icon = root.findViewById(R.id.iv_telegram_dialog_icon);
        if (icon != null) {
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(theme.accent));
        }

        TextView title = root.findViewById(R.id.tv_telegram_dialog_title);
        if (title != null) {
            title.setTextColor(theme.textPrimary);
        }

        TextView msg = root.findViewById(R.id.tv_telegram_dialog_message);
        if (msg != null) {
            msg.setTextColor(theme.textSecondary);
        }

        View chip = root.findViewById(R.id.chip_telegram_channel);
        if (chip != null) {
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setShape(GradientDrawable.RECTANGLE);
            chipBg.setCornerRadius(99f * d);
            chipBg.setColor(theme.accentSoft);
            chipBg.setStroke(Math.max(1, Math.round(1f * d)),
                    ThemeManager.adjustAlpha(theme.accent, style.usesGlassEffects ? 0.65f : 0.32f));
            chip.setBackground(chipBg);
        }

        ImageView chipIcon = root.findViewById(R.id.iv_telegram_channel_dot);
        if (chipIcon != null) {
            ImageViewCompat.setImageTintList(chipIcon, ColorStateList.valueOf(theme.accentBright));
        }

        TextView handle = root.findViewById(R.id.tv_telegram_channel_handle);
        if (handle != null) {
            handle.setTextColor(style.usesGlassEffects ? theme.accentBright : theme.accent);
        }

        MaterialCheckBox cb = root.findViewById(R.id.cb_telegram_dont_show);
        if (cb != null) {
            cb.setTextColor(theme.textMuted);
            int[][] states = new int[][]{
                    new int[]{android.R.attr.state_checked},
                    new int[]{}
            };
            CompoundButtonCompat.setButtonTintList(
                    cb,
                    new ColorStateList(states, new int[]{theme.accent, theme.textMuted})
            );
        }

        MaterialButton btnLater = root.findViewById(R.id.btn_telegram_later);
        if (btnLater != null) {
            ThemeManager.applyToPillOutline(btnLater, theme, style);
            btnLater.setTextColor(theme.textPrimary);
            btnLater.setCornerRadius(Math.round((style.usesGlassEffects ? 18f : 14f) * d));
        }

        MaterialButton btnJoin = root.findViewById(R.id.btn_telegram_join);
        if (btnJoin != null) {
            btnJoin.setBackgroundTintList(ColorStateList.valueOf(theme.accent));
            btnJoin.setTextColor(theme.textOnAccent);
            btnJoin.setIconTint(ColorStateList.valueOf(theme.textOnAccent));
            btnJoin.setCornerRadius(Math.round((style.usesGlassEffects ? 18f : 14f) * d));
        }
    }
}
