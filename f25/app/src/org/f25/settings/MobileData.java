package org.f25.settings;

import android.content.Context;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The mobile data, for every SIM in the phone. The service that runs as root asks for it (EditionReceiver): "svc data" fails
 * there, because Android's SELinux rules do not let the phone app take anything from a service like it.
 *
 * Where it is blocked, the switch is not all: whoever finds one could turn it on again. The phone service has a second word on
 * it, meant for a phone that is too hot. While that says no, it connects no data whatever the switch says, and calls go on. It
 * remembers this only until it starts again and only for the SIMs it knows, so it is told again whenever a SIM is ready.
 */
final class MobileData {
    private MobileData() { }

    private static List<TelephonyManager> sims(Context c) {
        TelephonyManager all = c.getSystemService(TelephonyManager.class);
        List<TelephonyManager> out = new ArrayList<>();
        for (int slot = 0; all != null && slot < all.getActiveModemCount(); slot++) {
            int id = SubscriptionManager.getSubscriptionId(slot);
            if (id != SubscriptionManager.INVALID_SUBSCRIPTION_ID) out.add(all.createForSubscriptionId(id));
        }
        return out;
    }

    /** on for one of the SIMs; without a SIM: what one would begin with */
    static boolean isOn(Context c) {
        List<TelephonyManager> sims = sims(c);
        for (TelephonyManager t : sims) if (t.isDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER)) return true;
        return sims.isEmpty() && Settings.Global.getInt(c.getContentResolver(), "mobile_data", 0) != 0;
    }

    /** the phone service connects no data for any of the SIMs, whatever the switch says */
    static boolean isLocked(Context c) {
        for (TelephonyManager t : sims(c)) if (t.isDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_THERMAL)) return false;
        return true;
    }

    /** is it blocked in this phone? Not while a phone that waits for its filter has it for the download */
    static boolean blocked(Context c) {
        Map<String, String> m = MainActivity.readKv(Conf.file(c, "edition"));
        return ("1".equals(m.get("no_data")) || "1".equals(m.get("no_net"))) && !"1".equals(m.get("lent"));
    }

    /** to: on, off (which also locks it) or toggle */
    static void set(Context c, String to) {
        try {
            boolean on = "toggle".equals(to) ? !isOn(c) : "on".equals(to);
            if (!on && !"off".equals(to) && !"toggle".equals(to)) return;
            List<TelephonyManager> sims = sims(c);
            for (TelephonyManager t : sims) {
                if (!"toggle".equals(to)) t.setDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_THERMAL, on);
                t.setDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER, on);
            }
            if (sims.isEmpty()) Settings.Global.putInt(c.getContentResolver(), "mobile_data", on ? 1 : 0);
            Log.i("f25ed", "mobile data " + (on ? "on" : "off") + ", SIMs: " + sims.size());
        } catch (RuntimeException e) {                       // also a SecurityException
            Log.e("f25ed", "the mobile data was not switched", e);
        }
    }
}
