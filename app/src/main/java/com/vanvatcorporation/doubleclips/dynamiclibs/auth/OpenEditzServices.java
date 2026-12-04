package com.vanvatcorporation.doubleclips.dynamiclibs.auth;

import android.app.Activity;
import android.content.Context;

import com.vanvatcorporation.drivekit.SttClient;
import com.vanvatcorporation.drivekit.TranslateClient;

/**
 * The server-side services of the account (api.vanvatcorp.com/services/...): speech-to-text and translation. One client each, signed
 * with the account's JWT like the Drive API. Both repeat a refused call once after the user accepts new Terms of Service
 * ({@code 403 tos_required}); call {@link #askTermsOn(Activity)} with the screen that is showing before a job starts.
 */
public final class OpenEditzServices {
    private OpenEditzServices() {}

    private static SttClient stt;
    private static TranslateClient translate;

    public static synchronized SttClient stt(Context context) {
        if (stt == null) {
            final Context app = context.getApplicationContext();
            stt = new SttClient(() -> RetrofitClient.getInstance(app).getAuthToken());
        }
        return stt;
    }

    public static synchronized TranslateClient translate(Context context) {
        if (translate == null) {
            final Context app = context.getApplicationContext();
            translate = new TranslateClient(() -> RetrofitClient.getInstance(app).getAuthToken());
        }
        return translate;
    }

    /** From now on a {@code tos_required} answer shows the terms popup on {@code activity} and waits for the answer. */
    public static void askTermsOn(Activity activity) {
        stt(activity).onTosRequired = () -> OpenEditzTerms.acceptNowBlocking(activity);
        translate(activity).onTosRequired = () -> OpenEditzTerms.acceptNowBlocking(activity);
    }
}
