package com.tirion.ember;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/**
 * Local OS notifications fired only after on-device libember decryption.
 */
public final class EmberNotifier {
    public static final String CHANNEL_URGENT = "ember_urgent";
    public static final String CHANNEL_STATUS = "ember_status";

    private EmberNotifier() {}

    public static void ensureChannels(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        NotificationChannel urgent = new NotificationChannel(
                CHANNEL_URGENT,
                "Urgent Family Alerts",
                NotificationManager.IMPORTANCE_HIGH);
        urgent.setDescription("Immediate alerts for high-risk email warnings or family devices that went cold.");
        nm.createNotificationChannel(urgent);

        NotificationChannel status = new NotificationChannel(
                CHANNEL_STATUS,
                "Family Status Updates",
                NotificationManager.IMPORTANCE_DEFAULT);
        status.setDescription("Non-urgent family device check-in updates.");
        nm.createNotificationChannel(status);
    }

    public static void notifyAlert(Context ctx, String deviceId, String title, String body, boolean urgent) {
        ensureChannels(ctx);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                ctx,
                deviceId.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(ctx, urgent ? CHANNEL_URGENT : CHANNEL_STATUS)
                .setSmallIcon(R.drawable.ic_ember)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();

        nm.notify(deviceId.hashCode(), n);
    }
}
