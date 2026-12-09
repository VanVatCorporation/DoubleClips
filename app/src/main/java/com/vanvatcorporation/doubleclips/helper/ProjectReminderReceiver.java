package com.vanvatcorporation.doubleclips.helper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The project reminder's alarm went off: {@link AppNotifications} decides whether it is still worth showing, and shows it. */
public class ProjectReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        AppNotifications.showProjectReminder(context);
    }
}
