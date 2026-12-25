package com.angkor.beta;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Persists authenticated user profiles under /users/{uid} in the provisioned named Firestore database.
 *
 * Strictly enforces:
 *  - Always initializes via R.string.firestore_database_id (never parameterless getInstance()).
 *  - Fail-fast requireUserId() check on every operation.
 *  - Omits null optional fields to match firestore.rules exactly.
 *  - Preserves immutable userId and createdAt on partial updates.
 *  - Uses FieldValue.serverTimestamp() for createdAt and updatedAt.
 */
public final class UserProfileRepository {

    private static final String TAG = "Firestore";
    private static final String COLLECTION_USERS = "users";

    public interface SyncCallback {
        void onComplete(boolean success, @Nullable String errorMessage);
    }

    private static UserProfileRepository instance;
    private final Context appContext;

    private UserProfileRepository(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    public static synchronized UserProfileRepository getInstance(@NonNull Context context) {
        if (instance == null) {
            instance = new UserProfileRepository(context);
        }
        return instance;
    }

    @Nullable
    private FirebaseFirestore getDbOrNull() {
        try {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext);
            }
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                return null;
            }
            String databaseId = appContext.getString(R.string.firestore_database_id);
            if (TextUtils.isEmpty(databaseId)) {
                return null;
            }
            return FirebaseFirestore.getInstance(databaseId);
        } catch (Throwable t) {
            Log.w(TAG, "Firestore unavailable: " + t.getMessage());
            return null;
        }
    }

    @NonNull
    private String requireUserId() {
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        if (current == null || TextUtils.isEmpty(current.getUid())) {
            throw new IllegalStateException("User must be signed in with Google before accessing Firestore.");
        }
        return current.getUid();
    }

    public void syncUserProfile(
            @NonNull Context context,
            @NonNull FirebaseUser user,
            @Nullable SyncCallback callback) {
        FirebaseFirestore db = getDbOrNull();
        if (db == null) {
            if (callback != null) {
                callback.onComplete(false, "Firestore unavailable");
            }
            return;
        }

        final String uid;
        try {
            uid = requireUserId();
        } catch (IllegalStateException e) {
            if (callback != null) {
                callback.onComplete(false, e.getMessage());
            }
            return;
        }
        if (!uid.equals(user.getUid())) {
            if (callback != null) {
                callback.onComplete(false, "Authenticated UID mismatch");
            }
            return;
        }

        String path = COLLECTION_USERS + "/" + uid;
        DocumentReference docRef = db.collection(COLLECTION_USERS).document(uid);

        String email = truncate(user.getEmail() != null ? user.getEmail().trim() : "", 254);
        if (email.length() < 3) {
            email = "user@angkor.invalid";
        }
        String displayName = user.getDisplayName() != null ? user.getDisplayName().trim() : "";
        if (displayName.isEmpty()) {
            int at = email.indexOf('@');
            displayName = at > 0 ? email.substring(0, at) : context.getString(R.string.auth_default_user_name);
        }
        displayName = truncate(displayName, 100);

        Uri photoUri = user.getPhotoUrl();
        String photoUrl = photoUri != null ? truncate(photoUri.toString().trim(), 500) : null;

        PreferencesManager prefs = PreferencesManager.getInstance(appContext);
        String themeKey = truncate(ThemeManager.getCurrentTheme(appContext).key, 40);
        String styleKey = truncate(StyleManager.getCurrentStyle(appContext).key, 40);
        long totalSeconds = Math.max(0L, Math.min(1_000_000_000L, prefs.getTotalConnectedSeconds()));
        int totalSessions = Math.max(0, Math.min(10_000_000, prefs.getTotalSessions()));

        final String finalDisplayName = displayName;
        final String finalEmail = email;
        final String finalPhotoUrl = photoUrl;

        docRef.get()
                .addOnSuccessListener(snapshot -> {
                    if (snapshot != null && snapshot.exists()) {
                        Map<String, Object> updatePayload = new HashMap<>();
                        updatePayload.put("displayName", finalDisplayName);
                        updatePayload.put("email", finalEmail);
                        if (!TextUtils.isEmpty(finalPhotoUrl)) {
                            updatePayload.put("photoUrl", finalPhotoUrl);
                        }
                        updatePayload.put("preferredTheme", themeKey);
                        updatePayload.put("preferredStyle", styleKey);
                        updatePayload.put("totalConnectedSeconds", totalSeconds);
                        updatePayload.put("totalSessions", totalSessions);
                        updatePayload.put("updatedAt", FieldValue.serverTimestamp());

                        docRef.update(updatePayload)
                                .addOnSuccessListener(unused -> {
                                    if (callback != null) {
                                        callback.onComplete(true, null);
                                    }
                                })
                                .addOnFailureListener(err -> {
                                    handleFirestoreError(err, "UPDATE", path);
                                    if (callback != null) {
                                        callback.onComplete(false, err.getLocalizedMessage());
                                    }
                                });
                    } else {
                        Map<String, Object> createPayload = new HashMap<>();
                        createPayload.put("userId", uid);
                        createPayload.put("displayName", finalDisplayName);
                        createPayload.put("email", finalEmail);
                        if (!TextUtils.isEmpty(finalPhotoUrl)) {
                            createPayload.put("photoUrl", finalPhotoUrl);
                        }
                        createPayload.put("preferredTheme", themeKey);
                        createPayload.put("preferredStyle", styleKey);
                        createPayload.put("totalConnectedSeconds", totalSeconds);
                        createPayload.put("totalSessions", totalSessions);
                        createPayload.put("createdAt", FieldValue.serverTimestamp());
                        createPayload.put("updatedAt", FieldValue.serverTimestamp());

                        docRef.set(createPayload)
                                .addOnSuccessListener(unused -> {
                                    if (callback != null) {
                                        callback.onComplete(true, null);
                                    }
                                })
                                .addOnFailureListener(err -> {
                                    handleFirestoreError(err, "CREATE", path);
                                    if (callback != null) {
                                        callback.onComplete(false, err.getLocalizedMessage());
                                    }
                                });
                    }
                })
                .addOnFailureListener(err -> {
                    handleFirestoreError(err, "GET", path);
                    if (callback != null) {
                        callback.onComplete(false, err.getLocalizedMessage());
                    }
                });
    }

    private void handleFirestoreError(@NonNull Exception error, @NonNull String operation, @NonNull String path) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("operationType", operation);
            obj.put("path", path);
            obj.put("error", error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName());
            FirebaseUser current = null;
            try {
                current = FirebaseAuth.getInstance().getCurrentUser();
            } catch (Throwable ignored) {
            }
            obj.put("uid", current != null ? current.getUid() : "unauthenticated");
            Log.e(TAG, obj.toString(), error);
        } catch (Throwable ignored) {
            Log.e(TAG, operation + " failed at " + path + ": " + error.getMessage(), error);
        }
    }

    @NonNull
    private static String truncate(@NonNull String value, int maxLen) {
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
