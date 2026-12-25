package com.angkor.beta;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.AdditionalUserInfo;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;

/**
 * Manages Google Login / Registration via Jetpack Credential Manager and Firebase Auth.
 *
 * Security invariants:
 *  - Uses Google Sign-In exclusively (GetSignInWithGoogleOption for interactive flow,
 *    GetGoogleIdOption in a separate request for silent auto sign-in — one option per request).
 *  - Never uses anonymous auth or email/password auth.
 *  - Unwraps ContextWrapper safely before invoking Credential Manager.
 *  - Catches GetCredentialCancellationException separately for diagnostic observability.
 */
public final class AuthManager {

    private static final String TAG = "Auth";

    public interface AuthCallback {
        void onSuccess(@NonNull FirebaseUser user, boolean isNewRegistration);
        void onCancelled();
        void onError(@NonNull String message);
    }

    public static final class AccountSnapshot {
        public final String uid;
        public final String displayName;
        public final String email;
        @Nullable
        public final String photoUrl;

        public AccountSnapshot(
                @NonNull String uid,
                @NonNull String displayName,
                @NonNull String email,
                @Nullable String photoUrl) {
            this.uid = uid;
            this.displayName = displayName;
            this.email = email;
            this.photoUrl = photoUrl;
        }
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static AuthManager instance;

    private AuthManager() {
    }

    public static synchronized AuthManager getInstance() {
        if (instance == null) {
            instance = new AuthManager();
        }
        return instance;
    }

    @Nullable
    public FirebaseAuth getFirebaseAuthOrNull(@NonNull Context context) {
        try {
            if (FirebaseApp.getApps(context.getApplicationContext()).isEmpty()) {
                FirebaseApp.initializeApp(context.getApplicationContext());
            }
            if (FirebaseApp.getApps(context.getApplicationContext()).isEmpty()) {
                return null;
            }
            return FirebaseAuth.getInstance();
        } catch (Throwable t) {
            Log.w(TAG, "FirebaseAuth unavailable: " + t.getMessage());
            return null;
        }
    }

    @Nullable
    public FirebaseUser getCurrentUser(@NonNull Context context) {
        FirebaseAuth auth = getFirebaseAuthOrNull(context);
        return auth != null ? auth.getCurrentUser() : null;
    }

    public boolean isSignedIn(@NonNull Context context) {
        FirebaseUser user = getCurrentUser(context);
        return user != null && !TextUtils.isEmpty(user.getUid());
    }

    @Nullable
    public AccountSnapshot getCurrentAccount(@NonNull Context context) {
        FirebaseUser user = getCurrentUser(context);
        if (user == null || TextUtils.isEmpty(user.getUid())) {
            return null;
        }
        String email = user.getEmail() != null ? user.getEmail() : "";
        String name = user.getDisplayName();
        if (TextUtils.isEmpty(name)) {
            int at = email.indexOf('@');
            name = at > 0 ? email.substring(0, at) : context.getString(R.string.auth_default_user_name);
        }
        Uri photo = user.getPhotoUrl();
        return new AccountSnapshot(
                user.getUid(),
                name,
                email,
                photo != null ? photo.toString() : null
        );
    }

    /**
     * Unwraps ContextWrapper (e.g., ContextThemeWrapper inside dialogs) to its host Activity.
     */
    @Nullable
    public static Activity findActivity(@Nullable Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return current instanceof Activity ? (Activity) current : null;
    }

    @Nullable
    private String resolveWebClientId(@NonNull Context context) {
        try {
            String clientId = context.getString(R.string.default_web_client_id);
            return TextUtils.isEmpty(clientId) ? null : clientId;
        } catch (RuntimeException e) {
            Log.w(TAG, "default_web_client_id not found: " + e.getMessage());
            return null;
        }
    }

    /**
     * Silent auto sign-in for returning authorized accounts on AuthActivity launch.
     * Uses a single GetGoogleIdOption inside its own GetCredentialRequest.
     */
    public void attemptAutoSignIn(
            @NonNull Context context,
            @NonNull AuthCallback callback) {
        FirebaseUser existing = getCurrentUser(context);
        if (existing != null) {
            mainHandler.post(() -> callback.onSuccess(existing, false));
            return;
        }
        Activity activity = findActivity(context);
        String clientId = resolveWebClientId(context);
        if (activity == null || clientId == null) {
            mainHandler.post(callback::onCancelled);
            return;
        }
        CredentialManager credentialManager = CredentialManager.create(activity);
        GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(true)
                .build();
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build();

        credentialManager.getCredentialAsync(
                activity,
                request,
                new CancellationSignal(),
                ContextCompat.getMainExecutor(activity),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(@NonNull GetCredentialResponse response) {
                        handleCredentialResponse(activity, response.getCredential(), callback);
                    }

                    @Override
                    public void onError(@NonNull GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) {
                            Log.w(TAG, "Silent Google Sign-In cancelled: " + e.getMessage(), e);
                        } else if (!(e instanceof NoCredentialException)) {
                            Log.w(TAG, "Silent Google Sign-In unavailable: " + e.getMessage());
                        }
                        mainHandler.post(callback::onCancelled);
                    }
                }
        );
    }

    /**
     * Interactive Google Login / Register flow using GetSignInWithGoogleOption (one option per request).
     */
    public void signInWithGoogle(
            @NonNull Context context,
            @NonNull AuthCallback callback) {
        Activity activity = findActivity(context);
        if (activity == null) {
            mainHandler.post(() -> callback.onError(
                    context.getString(R.string.auth_error_no_activity)));
            return;
        }
        String clientId = resolveWebClientId(context);
        if (clientId == null) {
            mainHandler.post(() -> callback.onError(
                    context.getString(R.string.auth_error_config_missing)));
            return;
        }
        FirebaseAuth auth = getFirebaseAuthOrNull(context);
        if (auth == null) {
            mainHandler.post(() -> callback.onError(
                    context.getString(R.string.auth_error_config_missing)));
            return;
        }

        CredentialManager credentialManager = CredentialManager.create(activity);
        GetSignInWithGoogleOption signInOption =
                new GetSignInWithGoogleOption.Builder(clientId).build();
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(signInOption)
                .build();

        credentialManager.getCredentialAsync(
                activity,
                request,
                new CancellationSignal(),
                ContextCompat.getMainExecutor(activity),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(@NonNull GetCredentialResponse response) {
                        handleCredentialResponse(activity, response.getCredential(), callback);
                    }

                    @Override
                    public void onError(@NonNull GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) {
                            Log.w(TAG, "Google Sign-In flow cancelled or dismissed: " + e.getMessage(), e);
                            mainHandler.post(callback::onCancelled);
                        } else if (e instanceof NoCredentialException) {
                            Log.w(TAG, "No Google account credential available: " + e.getMessage(), e);
                            mainHandler.post(() -> callback.onError(
                                    activity.getString(R.string.auth_error_no_account)));
                        } else {
                            Log.e(TAG, "Google Sign-In failed", e);
                            String msg = e.getLocalizedMessage();
                            mainHandler.post(() -> callback.onError(
                                    !TextUtils.isEmpty(msg)
                                            ? msg
                                            : activity.getString(R.string.auth_error_generic)));
                        }
                    }
                }
        );
    }

    private void handleCredentialResponse(
            @NonNull Context context,
            @NonNull Credential credential,
            @NonNull AuthCallback callback) {
        if (!(credential instanceof CustomCredential)
                || !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            mainHandler.post(() -> callback.onError(
                    context.getString(R.string.auth_error_unexpected_credential)));
            return;
        }

        final String idToken;
        try {
            GoogleIdTokenCredential googleCred =
                    GoogleIdTokenCredential.createFrom(credential.getData());
            idToken = googleCred.getIdToken();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to parse GoogleIdTokenCredential", t);
            mainHandler.post(() -> callback.onError(
                    context.getString(R.string.auth_error_generic)));
            return;
        }

        FirebaseAuth auth = getFirebaseAuthOrNull(context);
        if (auth == null) {
            mainHandler.post(() -> callback.onError(
                    context.getString(R.string.auth_error_config_missing)));
            return;
        }

        AuthCredential firebaseCredential = GoogleAuthProvider.getCredential(idToken, null);
        auth.signInWithCredential(firebaseCredential)
                .addOnSuccessListener(authResult -> {
                    FirebaseUser user = authResult.getUser();
                    if (user == null) {
                        mainHandler.post(() -> callback.onError(
                                context.getString(R.string.auth_error_generic)));
                        return;
                    }
                    AdditionalUserInfo info = authResult.getAdditionalUserInfo();
                    boolean isNewUser = info != null && info.isNewUser();
                    // Sync profile to Firestore asynchronously (never blocks sign-in completion)
                    UserProfileRepository.getInstance(context).syncUserProfile(context, user, null);
                    mainHandler.post(() -> callback.onSuccess(user, isNewUser));
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Firebase signInWithCredential failed", e);
                    String msg = e.getLocalizedMessage();
                    mainHandler.post(() -> callback.onError(
                            !TextUtils.isEmpty(msg)
                                    ? msg
                                    : context.getString(R.string.auth_error_generic)));
                });
    }

    /**
     * Clears Credential Manager state BEFORE signing out of Firebase Auth so subsequent
     * sign-ins allow switching Google accounts cleanly.
     */
    public void signOut(@NonNull Context context, @Nullable Runnable onComplete) {
        Context appCtx = context.getApplicationContext();
        CredentialManager credentialManager = CredentialManager.create(appCtx);
        ClearCredentialStateRequest clearRequest = new ClearCredentialStateRequest();
        Runnable finishSignOut = () -> {
            FirebaseAuth auth = getFirebaseAuthOrNull(appCtx);
            if (auth != null) {
                auth.signOut();
            }
            if (onComplete != null) {
                mainHandler.post(onComplete);
            }
        };

        try {
            credentialManager.clearCredentialStateAsync(
                    clearRequest,
                    new CancellationSignal(),
                    ContextCompat.getMainExecutor(appCtx),
                    new CredentialManagerCallback<Void, ClearCredentialException>() {
                        @Override
                        public void onResult(@NonNull Void unused) {
                            finishSignOut.run();
                        }

                        @Override
                        public void onError(@NonNull ClearCredentialException e) {
                            Log.w(TAG, "Failed to clear credential state: " + e.getMessage());
                            finishSignOut.run();
                        }
                    }
            );
        } catch (Throwable t) {
            Log.w(TAG, "clearCredentialStateAsync unavailable: " + t.getMessage());
            finishSignOut.run();
        }
    }
}
