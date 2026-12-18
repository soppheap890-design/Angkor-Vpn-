package com.angkor.beta;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Stores OpenVPN configurations and credentials in app-private MODE_PRIVATE storage
 * without requiring Android Keystore.
 */
public final class SecureConfigStore {

    private static final String PREF_NAME = "angkor_vpn_configs";
    private final SharedPreferences prefs;

    public SecureConfigStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void putEncrypted(String key, String plainText) {
        if (plainText == null) {
            prefs.edit().remove(key).apply();
            return;
        }
        prefs.edit().putString(key, plainText).apply();
    }

    public String getDecrypted(String key) {
        String value = prefs.getString(key, null);
        return (value == null || value.isEmpty()) ? null : value;
    }

    public void remove(String key) {
        prefs.edit().remove(key).apply();
    }

    public void clearAll() {
        prefs.edit().clear().apply();
    }
}
