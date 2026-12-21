package org.f25.settings;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * f25d broadcasts here (org.f25.settings.OTA_AVAILABLE) when the twice-daily background check finds a new
 * system update. We post it as a real F25 notification - own high-importance channel so it pops as a heads-up,
 * the F25 icon, and an "update now" action - instead of the plain `cmd notification post` shell message f25d
 * used before, which was low key and easy to miss. Tapping it, or the action, opens the F25 updater (the top
 * banner there is the actual install button). minSdk is 30, so the channel API is always available.
 */
public class OtaReceiver extends BroadcastReceiver {
    static final String CHANNEL = "f25_update";
    static final int ID = 0x2519;

    @Override
    public void onReceive(Context c, Intent i) {
        String version = i.getStringExtra("version");
        if (version == null || version.isEmpty()) version = c.getString(R.string.sec_updates);

        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL,
                c.getString(R.string.chan_update), NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription(c.getString(R.string.chan_update_desc));
        nm.createNotificationChannel(ch);

        Intent open = new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(c.getApplicationInfo().icon)
                .setContentTitle(c.getString(R.string.noti_update_title))
                .setContentText(version)
                .setStyle(new Notification.BigTextStyle().bigText(c.getString(R.string.noti_update_body, version)))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .addAction(new Notification.Action.Builder(0, c.getString(R.string.btn_update_now), pi).build())
                .build();
        nm.notify(ID, n);
    }
}
