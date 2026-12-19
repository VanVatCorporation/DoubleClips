package com.vanvatcorporation.doubleclips.helper;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import com.google.android.play.core.review.ReviewManager;
import com.google.android.play.core.review.ReviewManagerFactory;

/**
 * Google Play's "rate this app" popup, once, after the first export the user saved. Play decides whether it really shows (it has its
 * own limits, and an app not installed from Play gets nothing) and doesn't say, so the app asks one time and doesn't try again.
 */
public final class StoreReview {

    private static final String PREFS = "store_review", ASKED = "asked";

    private StoreReview() {}

    public static void askOnce(Activity activity) {
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean(ASKED, false)) return;
        ReviewManager manager = ReviewManagerFactory.create(activity);
        manager.requestReviewFlow().addOnCompleteListener(task -> {
            // No connection, no Play Store: not counted as asked, the next export tries again.
            if (!task.isSuccessful() || activity.isFinishing() || activity.isDestroyed()) return;
            prefs.edit().putBoolean(ASKED, true).apply();
            manager.launchReviewFlow(activity, task.getResult());
        });
    }
}
