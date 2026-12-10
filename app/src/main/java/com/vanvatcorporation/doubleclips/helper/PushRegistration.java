package com.vanvatcorporation.doubleclips.helper;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.core.app.NotificationManagerCompat;
import androidx.preference.PreferenceManager;

import com.google.firebase.messaging.FirebaseMessaging;
import com.vanvatcorporation.doubleclips.AppLanguage;

import java.util.TimeZone;

/**
 * Keeps the server's idea of "this phone can receive pushes" true. The server only needs one thing: the FCM token together
 * with the signed-in account, the app's language and the phone's time zone.
 *
 * {@link #sync} is cheap and safe to call often (MainActivity.onResume, a new token): it decides what should be true and only
 * talks to the server when that differs from what it last told it (or when the last report is a week old).
 *
 * The server accepts a registration only with the account's own login token (Bearer, see TemplateApi.registerPush).
 *
 * A device is registered only while ALL of these hold; otherwise it is removed from the server, so nothing is sent into the void:
 *  - an account is signed in (pushes are personal),
 *  - Settings > "Recommendations" is on,
 *  - the phone lets the app show notifications (on Android 13+ that is the permission MainActivity asks once, the first time the app opens).
 *
 * Everything Firebase-specific in the app is this class and {@link AppFirebaseMessagingService}.
 */
public final class PushRegistration {
    private PushRegistration() { }

    private static final String PREFS = "push_registration";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_STATE = "state";
    private static final String KEY_AT = "at";
    private static final long REFRESH_MS = 7L * 24 * 60 * 60 * 1000;

    public static void sync(Context context) {
        final Context app = context.getApplicationContext();
        final SharedPreferences mine = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String user = TemplateApi.viewer(app);
        final boolean wanted = user != null
                && PreferenceManager.getDefaultSharedPreferences(app).getBoolean(AppNotifications.PREF_RECOMMENDATIONS, true)
                && NotificationManagerCompat.from(app).areNotificationsEnabled();

        if (!wanted) {
            final String old = mine.getString(KEY_TOKEN, null);
            if (old != null) {
                TemplateApi.unregisterPush(app, old, new TemplateApi.ApiCallback<Boolean>() {
                    @Override public void onSuccess(Boolean v) { mine.edit().clear().apply(); }
                    @Override public void onError(String message) { /* retried on the next sync */ }
                });
            }
            return;
        }

        try {
            FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
                if (!task.isSuccessful() || task.getResult() == null) return;
                register(app, mine, task.getResult(), user);
            });
        } catch (RuntimeException e) {
            // Firebase not available on this device / build: pushes are simply off
        }
    }

    private static void register(Context app, SharedPreferences mine, String token, String user) {
        final int tz = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
        final String language = AppLanguage.currentCode(app);
        final String state = token + "|" + user.toLowerCase() + "|" + language + "|" + tz;

        final boolean same = state.equals(mine.getString(KEY_STATE, null))
                && System.currentTimeMillis() - mine.getLong(KEY_AT, 0) < REFRESH_MS;
        if (same) return;

        TemplateApi.registerPush(app, token, language, tz, new TemplateApi.ApiCallback<Boolean>() {
            @Override public void onSuccess(Boolean v) {
                mine.edit().putString(KEY_TOKEN, token).putString(KEY_STATE, state).putLong(KEY_AT, System.currentTimeMillis()).apply();
            }
            @Override public void onError(String message) { /* retried on the next sync */ }
        });
    }
}
