package org.f25.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * The apps the user pinned to the top row of the app drawer, in order. Kept in device-protected storage so the
 * prediction service can read them whenever the system binds it.
 */
final class Pins {
    private static final String PREFS = "drawer";
    private static final String KEY_PINNED = "pinned";
    private static final String KEY_SLOTS = "slots";

    private Pins() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static List<ComponentName> load(Context c) {
        List<ComponentName> out = new ArrayList<>();
        for (String line : prefs(c).getString(KEY_PINNED, "").split("\n")) {
            ComponentName cn = ComponentName.unflattenFromString(line.trim());
            if (cn != null && !out.contains(cn)) out.add(cn);
        }
        return out;
    }

    static void save(Context c, List<ComponentName> list) {
        StringBuilder sb = new StringBuilder();
        for (ComponentName cn : list) sb.append(cn.flattenToString()).append('\n');
        prefs(c).edit().putString(KEY_PINNED, sb.toString()).commit();
        PinnedAppsService.refreshAll();
    }

    /** how many apps the launcher's top row asked for (0 = not known yet) */
    static int slots(Context c) {
        return prefs(c).getInt(KEY_SLOTS, 0);
    }

    static void setSlots(Context c, int n) {
        if (n > 0 && n != slots(c)) prefs(c).edit().putInt(KEY_SLOTS, n).apply();
    }
}
