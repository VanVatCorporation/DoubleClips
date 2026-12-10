package com.vanvatcorporation.doubleclips.helper;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;

/**
 * Firebase calls this when the device gets a new token (first run, app data cleared, token rotated). The app then tells the
 * server (see {@link PushRegistration}). Showing the notification is left to the system: the server sends "notification"
 * messages on the "recommendations" channel, and a tap opens the app with the template id in the intent extras
 * ({@link AppNotifications#EXTRA_OPEN_TEMPLATE}), which MainActivity turns into the template preview.
 */
public class AppFirebaseMessagingService extends FirebaseMessagingService {
    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        PushRegistration.sync(getApplicationContext());
    }
}
