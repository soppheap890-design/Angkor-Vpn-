package com.angkor.beta;

import android.content.Context;
import android.content.res.Resources;
import android.os.Build;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import java.util.Locale;

/**
 * Manages English (en), Khmer (km), and Vietnamese (vi) localization,
 * first-launch device language auto-detection, persistence, and immediate in-app switching.
 */
public final class LanguageManager {

    public static final String LANG_EN = "en";
    public static final String LANG_KM = "km";
    public static final String LANG_VI = "vi";

    private LanguageManager() {
    }

    public static void initOnAppStart(Context context) {
        PreferencesManager prefs = PreferencesManager.getInstance(context);
        String targetCode;
        if (!prefs.hasSavedLanguage()) {
            targetCode = detectDeviceLanguage();
            prefs.setLanguageCode(targetCode);
        } else {
            targetCode = resolveLocaleTag(prefs.getLanguageCode());
        }
        applyLocale(targetCode);
    }

    public static String detectDeviceLanguage() {
        Locale systemLocale;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            systemLocale = Resources.getSystem().getConfiguration().getLocales().get(0);
        } else {
            systemLocale = Resources.getSystem().getConfiguration().locale;
        }
        if (systemLocale == null) {
            systemLocale = Locale.getDefault();
        }
        return resolveLocaleTag(systemLocale != null ? systemLocale.getLanguage() : null);
    }

    public static String resolveLocaleTag(String rawLanguage) {
        if (rawLanguage == null) {
            return LANG_EN;
        }
        String normalized = rawLanguage.trim().toLowerCase(Locale.US);
        if (normalized.startsWith(LANG_KM) || normalized.startsWith("kh")) {
            return LANG_KM;
        }
        if (normalized.startsWith(LANG_VI) || normalized.startsWith("vn")) {
            return LANG_VI;
        }
        return LANG_EN;
    }

    public static String getSelectedLanguage(Context context) {
        PreferencesManager prefs = PreferencesManager.getInstance(context);
        if (!prefs.hasSavedLanguage()) {
            return detectDeviceLanguage();
        }
        return resolveLocaleTag(prefs.getLanguageCode());
    }

    public static void setLanguage(Context context, String languageCode) {
        String tag = resolveLocaleTag(languageCode);
        PreferencesManager.getInstance(context).setLanguageCode(tag);
        applyLocale(tag);
    }

    public static void applyLocale(String languageCode) {
        String tag = resolveLocaleTag(languageCode);
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
    }

    @StringRes
    public static int getLanguageDisplayRes(String languageCode) {
        String tag = resolveLocaleTag(languageCode);
        if (LANG_KM.equals(tag)) {
            return R.string.lang_khmer;
        }
        if (LANG_VI.equals(tag)) {
            return R.string.lang_vietnamese;
        }
        return R.string.lang_english;
    }
}
