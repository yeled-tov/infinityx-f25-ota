package org.f25.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Publishes today's Hebrew date and weekly Torah portion into secure settings, so the patched at-a-glance strip
 * (launcher on the home screen, SystemUI on the lock screen) can append them to its own date line.
 *
 *   f25_hebdate   e.g. "YA b-Tevet 5787"   (full Hebrew date)
 *   f25_hebparsha e.g. "Parashat Vayechi"  (coming Shabbat's reading)
 *
 * Writing secure settings needs WRITE_SECURE_SETTINGS, granted to this priv-app by the privapp-permissions
 * allowlist shipped at /system/etc/permissions. Recomputed at midnight (DATE_CHANGED), on locale/timezone change,
 * and whenever f25d nudges us (org.f25.settings.HEBDATE_REFRESH) - f25d sends that at boot and once a day with
 * FLAG_INCLUDE_STOPPED_PACKAGES, so it works even if this app has never been opened.
 */
public class HebDateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        long now = System.currentTimeMillis();
        try {
            Settings.Secure.putString(c.getContentResolver(), "f25_hebdate", HebrewDate.dateString(now));
            Settings.Secure.putString(c.getContentResolver(), "f25_hebparsha", HebrewDate.parshaString(now));
        } catch (Exception e) {
            // no WRITE_SECURE_SETTINGS (allowlist missing) - nothing to publish
        }
    }
}
