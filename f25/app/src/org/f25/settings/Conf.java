package org.f25.settings;

import android.content.Context;

import java.io.File;
import java.util.Map;

/**
 * f25.conf, the "key=number" file through which this app asks the root service (f25d) for things. Every write keeps the
 * keys it does not know: several screens and receivers write to the same file.
 */
final class Conf {
    private Conf() {
    }

    static File file(Context c, String name) {
        File dir = c.createDeviceProtectedStorageContext().getFilesDir();
        dir.mkdirs();
        return new File(dir, name);
    }

    static int get(Context c, String key, int def) {
        try {
            return Integer.parseInt(MainActivity.readKv(file(c, "f25.conf")).get(key));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** key, value, key, value... */
    static synchronized boolean set(Context c, Object... kv) {
        File f = file(c, "f25.conf");
        Map<String, String> m = MainActivity.readKv(f);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], String.valueOf(kv[i + 1]));
        return MainActivity.writeKv(f, m);
    }

    /** ask f25d for something once: KEY=<unix time>. Two requests in one second still differ. */
    static synchronized boolean request(Context c, String key, Object... kv) {
        long stamp = Math.max(System.currentTimeMillis() / 1000, get(c, key, 0) + 1L);
        if (stamp > System.currentTimeMillis() / 1000 + 60) stamp = System.currentTimeMillis() / 1000;   // the clock was set back
        Object[] all = new Object[kv.length + 2];
        System.arraycopy(kv, 0, all, 0, kv.length);
        all[kv.length] = key;
        all[kv.length + 1] = stamp;
        return set(c, all);
    }
}
