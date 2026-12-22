package org.f25.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Publishes the Hebrew date + weekly Torah portion of the coming days into secure setting f25_hebtable, for the
 * patched at-a-glance strip (launcher on the home screen, SystemUI on the lock screen) to append to its date line.
 *
 * A table and not just today's text: Android does not deliver DATE_CHANGED to a background app, so a single value
 * stayed a day behind after midnight. With the table the strip picks the right day by itself.
 *
 * Writing secure settings needs WRITE_SECURE_SETTINGS, granted to this priv-app by the privapp-permissions allowlist
 * shipped at /system/etc/permissions. f25d nudges us (org.f25.settings.HEBDATE_REFRESH) at boot and twice a day with
 * FLAG_INCLUDE_STOPPED_PACKAGES, so it works even if this app has never been opened.
 */
public class HebDateReceiver extends BroadcastReceiver {
    private static final int DAYS = 60;

    @Override
    public void onReceive(Context c, Intent i) {
        publish(c);
        ZmanimWidget.update(c);
        Modes.evaluate(c);
        ClockWidget.nudge(c);     // same moments matter to the widget: boot, a changed clock, time zone or language
    }

    static boolean publish(Context c) {
        try {
            return Settings.Secure.putString(c.getContentResolver(), "f25_hebtable",
                    HebrewDate.table(System.currentTimeMillis(), DAYS, HebrewDay.place(c)));
        } catch (Exception e) {
            android.util.Log.e("F25HebDate", "cannot publish the Hebrew date table", e);
            return false;
        }
    }
}
