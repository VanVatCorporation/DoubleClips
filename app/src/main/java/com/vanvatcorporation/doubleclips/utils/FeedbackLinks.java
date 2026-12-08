package com.vanvatcorporation.doubleclips.utils;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import com.vanvatcorporation.doubleclips.R;

/** Where feedback goes: the project's GitHub issues, or an email (iOS: Feedback.swift, Desktop: FeedbackLinks). */
public final class FeedbackLinks {
    private FeedbackLinks() {}

    public static final String ISSUES_URL = "https://github.com/VanVatCorporation/DoubleClips/issues";
    public static final String[] EMAILS = {"contact@vanvatcorp.com", "trollchannel199@gmail.com"};

    public static void openIssues(Context context) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(ISSUES_URL));
        start(context, intent);
    }

    /** A new email to both addresses, with the app and phone details already in the body (a bug report needs them). */
    public static void sendEmail(Context context) {
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
        intent.putExtra(Intent.EXTRA_EMAIL, EMAILS);
        intent.putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.feedback_email_subject));
        intent.putExtra(Intent.EXTRA_TEXT, "\n\n---\n" + details(context));
        start(context, intent);
    }

    private static String details(Context context) {
        String version = "?";
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (info.versionName != null) version = info.versionName;
        } catch (Exception ignored) { /* shown as ? */ }
        return "DoubleClips " + version + " (Android " + Build.VERSION.RELEASE + ", " + Build.MANUFACTURER + " " + Build.MODEL + ")";
    }

    private static void start(Context context, Intent intent) {
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.feedback_no_app, Toast.LENGTH_LONG).show();
        }
    }
}
