package com.vanvatcorporation.doubleclips.dynamiclibs.auth;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.vanvatcorporation.drivekit.LegalClient;
import com.vanvatcorporation.drivekit.Models;
import com.vanvatcorporation.drivekit.TermsGate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The Terms of Service of OpenEditz, asked right after the user signs in (and when a saved session is restored): if the account has not
 * accepted the current OpenEditz terms and Privacy Policy, the popup shows. Accepting continues; declining signs the user out, because
 * the online features need the terms. A user who has accepted is never asked again until new terms are published (then the
 * services answer 403 tos_required and the app asks again).
 *
 * The signed-out editor needs nothing: it sends no account data. A network failure does not block anyone: the check is repeated
 * the next time (the server enforces the terms on the online services anyway).
 */
public final class OpenEditzTerms {
    private OpenEditzTerms() {}

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static LegalClient legal;
    /** The account id that is known to have accepted the current terms in this run of the app. */
    private static String acceptedFor;
    private static boolean inFlight;
    private static final List<Consumer<Boolean>> waiting = new ArrayList<>();

    private static synchronized LegalClient legal(Activity act) {
        if (legal == null) {
            final android.content.Context app = act.getApplicationContext();
            legal = new LegalClient(() -> RetrofitClient.getInstance(app).getAuthToken());
        }
        return legal;
    }

    /** The page of the terms ("terms" or "privacy") in the language of the app, for the links in Settings. */
    public static String pageUrl(Activity act, String slug) {
        return legal(act).legalPageUrl(slug, languageOf(act));
    }

    /**
     * Makes sure the signed-in user accepted the current terms. {@code done} runs on the main thread with true when they can go on
     * (accepted, nothing to accept, nobody signed in, or the check could not be made) and false when they declined and were signed out.
     * Calls made while a check is running share its answer.
     */
    public static void ensureAccepted(Activity act, Consumer<Boolean> done) {
        final User user = AuthRepository.getInstance(act).getCurrentUser();
        if (user == null || user.getId() == null || user.getId().equals(acceptedFor)) { done.accept(true); return; }
        synchronized (OpenEditzTerms.class) {
            waiting.add(done);
            if (inFlight) return;
            inFlight = true;
        }
        final LegalClient client = legal(act);
        final String lang = languageOf(act);
        IO.execute(() -> {
            Models.LegalStatus status = null;
            try { status = client.status(lang); } catch (Exception ignored) { /* offline: let them in, ask next time */ }
            final Models.LegalStatus st = status;
            MAIN.post(() -> {
                if (st == null) { finish(true, null); return; }
                if (!st.required) { finish(true, user.getId()); return; }
                if (act.isFinishing()) { finish(true, null); return; }
                TermsGate.showForSignIn(act, client, () -> client.status(lang), st, accepted -> {
                    if (accepted) { finish(true, user.getId()); return; }
                    AuthRepository.getInstance(act).logout(new AuthRepository.AuthCallback<Void>() {
                        @Override public void onSuccess(Void data) { finish(false, null); }
                        @Override public void onError(String message) { finish(false, null); }
                    });
                });
            });
        });
    }

    private static void finish(boolean ok, String acceptedUser) {
        List<Consumer<Boolean>> callbacks;
        synchronized (OpenEditzTerms.class) {
            if (acceptedUser != null) acceptedFor = acceptedUser;
            inFlight = false;
            callbacks = new ArrayList<>(waiting);
            waiting.clear();
        }
        for (Consumer<Boolean> c : callbacks) c.accept(ok);
    }

    private static String languageOf(Activity act) {
        try {
            String l = act.getResources().getConfiguration().getLocales().get(0).getLanguage();
            if (l != null && !l.isEmpty()) return l;
        } catch (RuntimeException ignored) { /* default below */ }
        return Locale.getDefault().getLanguage();
    }
}
