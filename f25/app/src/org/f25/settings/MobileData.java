package org.f25.settings;

import android.content.Context;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * The switch of the mobile data, for every SIM in the phone. The service that runs as root asks for it (EditionReceiver):
 * "svc data" fails there, because Android's SELinux rules do not let the phone app take anything from a service like it.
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

    /** to: on, off or toggle */
    static void set(Context c, String to) {
        try {
            boolean on = "toggle".equals(to) ? !isOn(c) : "on".equals(to);
            if (!on && !"off".equals(to) && !"toggle".equals(to)) return;
            List<TelephonyManager> sims = sims(c);
            for (TelephonyManager t : sims) t.setDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER, on);
            if (sims.isEmpty()) Settings.Global.putInt(c.getContentResolver(), "mobile_data", on ? 1 : 0);
            Log.i("f25ed", "mobile data " + (on ? "on" : "off") + ", SIMs: " + sims.size());
        } catch (RuntimeException e) {                       // also a SecurityException
            Log.e("f25ed", "the mobile data was not switched", e);
        }
    }
}
