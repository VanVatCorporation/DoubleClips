package com.vanvatcorporation.doubleclips.helper;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.MainActivity;
import com.vanvatcorporation.doubleclips.constants.Constants;

import java.io.File;
import java.util.Calendar;

/**
 * The app's own (local) notifications - no server involved:
 * <ul>
 *   <li><b>Export ready</b>: an export finished while the app was in the background. Tapping it brings the app back, where the
 *       "save as" screen is waiting.</li>
 *   <li><b>Project reminder</b>: about a day after leaving the editor on a project that was changed and not exported since, one
 *       nudge to finish it ("Your edit is waiting"). Opening the editor again cancels it; exporting that project cancels it; it
 *       is never repeated - a reminder the user ignores is not followed by another.</li>
 * </ul>
 * Each has a switch in Settings (on by default). The notification permission (Android 13+) is asked after the first finished
 * export - the moment a notification is obviously useful - not at the first launch.
 */
public final class AppNotifications {

    public static final String CHANNEL_EXPORTS = "exports";
    public static final String CHANNEL_REMINDERS = "reminders";
    /** Pushes from the server ("picked for you"). The id is also the default channel in the manifest and Push:Fcm:RecommendationsChannelId on the server. */
    public static final String CHANNEL_RECOMMENDATIONS = "recommendations";
    /** Intent extra a tapped push carries (the key the server puts in the message data): the template to open. */
    public static final String EXTRA_OPEN_TEMPLATE = "templateId";
    public static final String PREF_RECOMMENDATIONS = "notify_recommendations";

    public static final String PREF_EXPORT_DONE = "notify_export_done";
    public static final String PREF_PROJECT_REMINDERS = "notify_project_reminders";
    private static final String PREF_PERMISSION_ASKED = "notify_permission_asked";
    private static final String PREF_REMINDER_PROJECT = "notify_reminder_project";
    /** + project path -> checksum of its timeline file when it was last exported (see {@link #exportedSinceLastChange}). */
    private static final String PREF_EXPORTED_TIMELINE = "notify_exported_timeline:";

    /** The extra MainActivity opens a project from (a tapped reminder): the project's folder. */
    public static final String EXTRA_OPEN_PROJECT = "com.vanvatcorporation.doubleclips.OPEN_PROJECT";

    private static final int ID_EXPORT_DONE = 2001;
    private static final int ID_PROJECT_REMINDER = 2002;
    private static final int REQUEST_REMINDER_ALARM = 2101;
    private static final int REQUEST_OPEN_APP = 2102;
    private static final int REQUEST_OPEN_PROJECT = 2103;

    /** A reminder comes about this long after leaving the editor, then moved into the daytime window below. */
    private static final long REMINDER_DELAY_MS = 24L * 60 * 60 * 1000;
    private static final int DAY_START_HOUR = 10, DAY_END_HOUR = 20;   // local time: no reminder at night

    private AppNotifications() {}

    // ── channels and permission ───────────────────────────────────────────────────────────────────────────

    /** Creates the two channels (Android 8+). Safe to call any number of times. */
    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel exports = new NotificationChannel(CHANNEL_EXPORTS,
                context.getString(R.string.notify_channel_exports), NotificationManager.IMPORTANCE_DEFAULT);
        exports.setDescription(context.getString(R.string.notify_channel_exports_description));
        NotificationChannel reminders = new NotificationChannel(CHANNEL_REMINDERS,
                context.getString(R.string.notify_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT);
        reminders.setDescription(context.getString(R.string.notify_channel_reminders_description));
        NotificationChannel recommendations = new NotificationChannel(CHANNEL_RECOMMENDATIONS,
                context.getString(R.string.notify_channel_recommendations), NotificationManager.IMPORTANCE_DEFAULT);
        recommendations.setDescription(context.getString(R.string.notify_channel_recommendations_description));
        nm.createNotificationChannel(exports);
        nm.createNotificationChannel(reminders);
        nm.createNotificationChannel(recommendations);
    }

    /** Asks for the notification permission once, the first time the app opens (MainActivity) (Android 13+; earlier ones need none). */
    public static void askPermissionOnce(Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        SharedPreferences prefs = prefs(activity);
        if (prefs.getBoolean(PREF_PERMISSION_ASKED, false)) return;
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        prefs.edit().putBoolean(PREF_PERMISSION_ASKED, true).apply();
        ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
    }

    private static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || nm.areNotificationsEnabled());
    }

    /** The app is on screen (an export running behind a foreground service doesn't count: the user isn't looking). */
    private static boolean appOnScreen() {
        ActivityManager.RunningAppProcessInfo info = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(info);
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    // ── export ready ──────────────────────────────────────────────────────────────────────────────────────

    /**
     * An export of {@code projectPath} finished: remembers it (no reminder for a project exported since its last change) and,
     * when the app isn't on screen, says so.
     */
    public static void exportFinished(Context context, String projectPath, String projectTitle, boolean asTemplate) {
        Context app = context.getApplicationContext();
        prefs(app).edit().putLong(PREF_EXPORTED_TIMELINE + projectPath, timelineChecksum(projectPath)).apply();
        if (projectPath.equals(prefs(app).getString(PREF_REMINDER_PROJECT, null))) cancelProjectReminder(app);

        if (!prefs(app).getBoolean(PREF_EXPORT_DONE, true) || appOnScreen() || !canPost(app)) return;
        ensureChannels(app);
        String title = app.getString(asTemplate ? R.string.notify_template_ready_title : R.string.notify_export_ready_title);
        String body = app.getString(asTemplate ? R.string.notify_template_ready_body : R.string.notify_export_ready_body,
                projectTitle == null ? "" : projectTitle);
        // Like tapping the app's icon: the task comes back as it was, with the save screen on top.
        Intent open = new Intent(app, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        PendingIntent tap = PendingIntent.getActivity(app, REQUEST_OPEN_APP, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        post(app, ID_EXPORT_DONE, CHANNEL_EXPORTS, title, body, tap);
    }

    // ── project reminder ──────────────────────────────────────────────────────────────────────────────────

    /**
     * The editor was left on this project: one reminder about a day later, in the daytime, if it was changed and not exported
     * since. It replaces any reminder waiting for another project (only the latest one is worth a nudge).
     */
    public static void scheduleProjectReminder(Context context, String projectPath) {
        Context app = context.getApplicationContext();
        if (!prefs(app).getBoolean(PREF_PROJECT_REMINDERS, true) || projectPath == null) {
            cancelProjectReminder(app);
            return;
        }
        if (exportedSinceLastChange(app, projectPath)) return;
        AlarmManager alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        prefs(app).edit().putString(PREF_REMINDER_PROJECT, projectPath).apply();
        // Inexact on purpose: the system may batch it with other wake-ups; within an hour or so is fine for a nudge.
        alarms.set(AlarmManager.RTC, reminderTime(System.currentTimeMillis()), reminderAlarm(app));
    }

    /** The user is back in the editor (or turned reminders off): the waiting reminder goes. */
    public static void cancelProjectReminder(Context context) {
        Context app = context.getApplicationContext();
        AlarmManager alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) alarms.cancel(reminderAlarm(app));
        prefs(app).edit().remove(PREF_REMINDER_PROJECT).apply();
    }

    /** Called by {@link ProjectReminderReceiver} when the alarm goes off. */
    static void showProjectReminder(Context context) {
        Context app = context.getApplicationContext();
        String projectPath = prefs(app).getString(PREF_REMINDER_PROJECT, null);
        prefs(app).edit().remove(PREF_REMINDER_PROJECT).apply();
        if (projectPath == null || !prefs(app).getBoolean(PREF_PROJECT_REMINDERS, true) || !canPost(app)) return;
        if (!new File(projectPath).isDirectory() || exportedSinceLastChange(app, projectPath)) return;

        String projectTitle = projectTitle(app, projectPath);
        // Three phrasings, picked by the day, so it doesn't read the same every time.
        int variant = Calendar.getInstance().get(Calendar.DAY_OF_YEAR) % 3;
        int[] titles = {R.string.notify_reminder_title_1, R.string.notify_reminder_title_2, R.string.notify_reminder_title_3};
        int[] bodies = {R.string.notify_reminder_body_1, R.string.notify_reminder_body_2, R.string.notify_reminder_body_3};

        ensureChannels(app);
        Intent open = new Intent(app, MainActivity.class)
                .putExtra(EXTRA_OPEN_PROJECT, projectPath)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(app, REQUEST_OPEN_PROJECT, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        post(app, ID_PROJECT_REMINDER, CHANNEL_REMINDERS, app.getString(titles[variant]),
                app.getString(bodies[variant], projectTitle), tap);
    }

    private static PendingIntent reminderAlarm(Context app) {
        Intent intent = new Intent(app, ProjectReminderReceiver.class);
        return PendingIntent.getBroadcast(app, REQUEST_REMINDER_ALARM, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** About a day later, moved into 10:00 - 20:00 local time (a time past 20:00 goes to 19:00, one before 10:00 to 10:00). */
    static long reminderTime(long nowMs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs + REMINDER_DELAY_MS);
        int hour = c.get(Calendar.HOUR_OF_DAY);
        if (hour < DAY_START_HOUR) {
            c.set(Calendar.HOUR_OF_DAY, DAY_START_HOUR);
            c.set(Calendar.MINUTE, 0);
        } else if (hour >= DAY_END_HOUR) {
            c.set(Calendar.HOUR_OF_DAY, DAY_END_HOUR - 1);
            c.set(Calendar.MINUTE, 0);
        }
        return c.getTimeInMillis();
    }

    /**
     * The timeline is exactly what was last exported. Compared by content, not by date: the editor saves the timeline every
     * time it is left, changed or not, so a date would say "changed" after merely looking at an exported project.
     */
    private static boolean exportedSinceLastChange(Context app, String projectPath) {
        long exported = prefs(app).getLong(PREF_EXPORTED_TIMELINE + projectPath, -1);
        return exported != -1 && exported == timelineChecksum(projectPath);
    }

    /** CRC-32 of the project's timeline file; -2 when it can't be read (never equal to a stored value of a readable file). */
    private static long timelineChecksum(String projectPath) {
        File file = new File(projectPath, Constants.DEFAULT_TIMELINE_FILENAME);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (int n; (n = in.read(buffer)) > 0; ) crc.update(buffer, 0, n);
            return crc.getValue();
        } catch (java.io.IOException e) {
            return -2;
        }
    }

    private static String projectTitle(Context app, String projectPath) {
        try {
            com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen.ProjectData data =
                    com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen.ProjectData.loadProperties(app, projectPath);
            if (data != null && data.getProjectTitle() != null && !data.getProjectTitle().isEmpty()) return data.getProjectTitle();
        } catch (RuntimeException ignored) {
            // unreadable properties: the folder name will do
        }
        return new File(projectPath).getName();
    }

    private static void post(Context app, int id, String channel, String title, String body, PendingIntent tap) {
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(app, channel) : new Notification.Builder(app);
        b.setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setSmallIcon(app.getApplicationInfo().icon)
                .setContentIntent(tap)
                .setAutoCancel(true);
        NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(id, b.build());
    }
}
