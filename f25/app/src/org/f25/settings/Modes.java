package org.f25.settings;

import android.app.AlarmManager;
import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.net.Uri;
import android.service.notification.Condition;
import android.service.notification.ZenPolicy;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Automatic modes: the phone goes quiet by the clock, on a Wi-Fi network, with a Bluetooth device, or on Shabbat and
 * holidays. Nothing runs in between: evaluate() looks at the facts of the moment, switches what has to be switched and
 * sets an alarm for the next change of the clock. It is called (ModesReceiver) by that alarm, by the system when the
 * phone starts, its clock changes or a Bluetooth device comes and goes, and by f25d when the Wi-Fi network changes.
 *
 * QUIET and TOTAL are the system's own Do Not Disturb rules, one for each mode: they show under Modes in the settings,
 * the user can end one early from quick settings, and Android puts the sound back by itself, also when two overlap.
 * VIBRATE is the ringer mode; Android ignores that from an app that is not on the screen, so f25d switches it.
 */
final class Modes {
    private static final String TAG = "F25Modes";
    static final String REFRESH = "org.f25.settings.MODES_REFRESH";

    private Modes() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("modes", Context.MODE_PRIVATE);
    }

    static synchronized List<Mode> load(Context c) {
        List<Mode> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) list.add(Mode.read(a.getJSONObject(i)));
        } catch (JSONException e) {
            Log.e(TAG, "list", e);
        }
        return list;
    }

    private static void store(Context c, List<Mode> list) {
        JSONArray a = new JSONArray();
        try {
            for (Mode m : list) a.put(m.write());
        } catch (JSONException e) {
            Log.e(TAG, "list", e);
            return;
        }
        prefs(c).edit().putString("list", a.toString()).commit();
    }

    /** Adds the mode or replaces the one with its id, and applies it at once. */
    static synchronized void put(Context c, Mode m) {
        List<Mode> list = load(c);
        int at = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(m.id)) at = i;
        if (at < 0) {
            list.add(m);
        } else {
            // a changed rule is made anew: the system keeps its own copy of what a rule does
            dropRule(c, list.get(at));
            m.rule = "";
            list.set(at, m);
        }
        store(c, list);
        evaluate(c);
    }

    static synchronized void remove(Context c, Mode m) {
        List<Mode> list = load(c);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (!list.get(i).id.equals(m.id)) continue;
            dropRule(c, list.get(i));
            list.remove(i);
        }
        store(c, list);
        evaluate(c);
    }

    // ---------------------------------------------------------------- the facts

    /** {start, end} of the current or next stretch, for the modes that go by the clock */
    static long[] stretch(Context c, Mode m, long now) {
        if (m.when == Mode.TIME) return m.stretch(now);
        if (m.when == Mode.SHABBAT) return Zmanim.holy(now, HebrewDay.sunset(c), HebrewDay.diaspora(c), m.before, m.tam);
        return null;
    }

    static boolean active(Context c, Mode m, long now) {
        if (!m.on) return false;
        if (m.when == Mode.WIFI) return !m.target.isEmpty() && m.target.equals(network(c));
        if (m.when == Mode.BLUETOOTH) return connected(c).contains(m.target);
        long[] s = stretch(c, m, now);
        return s != null && now >= s[0] && now < s[1];
    }

    /** the Wi-Fi network the phone is on, as f25d last told; "" = none */
    static String network(Context c) {
        return prefs(c).getString("ssid", "");
    }

    static void networkIs(Context c, String ssid) {
        prefs(c).edit().putString("ssid", ssid).commit();
    }

    static synchronized void device(Context c, String address, boolean connected) {
        Set<String> s = new HashSet<>(prefs(c).getStringSet("devices", new HashSet<String>()));
        if (connected) s.add(address);
        else s.remove(address);
        prefs(c).edit().putStringSet("devices", s).commit();
    }

    /** after a restart, or when Bluetooth goes off, nothing is connected */
    static void noDevices(Context c) {
        prefs(c).edit().remove("devices").commit();
    }

    private static Set<String> connected(Context c) {
        Set<String> out = new HashSet<>();
        BluetoothManager bm = c.getSystemService(BluetoothManager.class);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null || !a.isEnabled()) return out;
        Set<String> known = prefs(c).getStringSet("devices", new HashSet<String>());
        try {
            for (BluetoothDevice d : a.getBondedDevices()) {
                boolean on = known.contains(d.getAddress());
                try {
                    on = (Boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d);    // system API
                } catch (ReflectiveOperationException e) {
                    Log.i(TAG, "isConnected", e);
                }
                if (on) out.add(d.getAddress());
            }
        } catch (SecurityException e) {
            Log.w(TAG, "no Bluetooth permission", e);
            out.addAll(known);
        }
        return out;
    }

    // ---------------------------------------------------------------- switching

    static synchronized void evaluate(Context c) {
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        List<Mode> list = load(c);
        boolean vibrate = false, wifi = false, stored = false;
        for (Mode m : list) {
            boolean active = active(c, m, now);
            long[] s = m.on ? stretch(c, m, now) : null;
            if (s != null) next = Math.min(next, s[0] > now ? s[0] : s[1]);
            wifi |= m.on && m.when == Mode.WIFI;
            if (m.act == Mode.VIBRATE) vibrate |= active;
            else stored |= rule(c, m, active);
        }
        if (stored) store(c, list);
        vibrate(c, vibrate);
        if (Conf.get(c, "watch_wifi", 0) != (wifi ? 1 : 0)) Conf.set(c, "watch_wifi", wifi ? 1 : 0);

        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(c, 0, new Intent(REFRESH).setClass(c, ModesReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (next == Long.MAX_VALUE) am.cancel(alarm);
        else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next + 500, alarm);
    }

    private static void dropRule(Context c, Mode m) {
        if (m.rule.isEmpty()) return;
        try {
            c.getSystemService(NotificationManager.class).removeAutomaticZenRule(m.rule);
        } catch (RuntimeException e) {
            Log.w(TAG, "remove rule", e);
        }
    }

    private static Uri uri(Mode m) {
        return new Uri.Builder().scheme(Condition.SCHEME).authority("org.f25.settings").appendPath(m.id).build();
    }

    /** makes the system's rule if it is missing and tells it whether the mode is on; true if m was changed */
    private static boolean rule(Context c, Mode m, boolean active) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        boolean changed = false;
        try {
            if (!nm.isNotificationPolicyAccessGranted()) {      // granted by f25d when it starts
                Log.w(TAG, "no Do Not Disturb access yet");
                return false;
            }
            if (m.rule.isEmpty() || nm.getAutomaticZenRule(m.rule) == null) {
                if (!m.on) return false;
                m.rule = nm.addAutomaticZenRule(describe(c, m));
                changed = true;
            }
            nm.setAutomaticZenRuleState(m.rule, new Condition(uri(m), text(c, m),
                    active ? Condition.STATE_TRUE : Condition.STATE_FALSE,
                    m.when == Mode.TIME || m.when == Mode.SHABBAT ? Condition.SOURCE_SCHEDULE : Condition.SOURCE_CONTEXT));
        } catch (RuntimeException e) {
            Log.e(TAG, "rule of " + m.name, e);
        }
        return changed;
    }

    private static AutomaticZenRule describe(Context c, Mode m) {
        ZenPolicy.Builder p = new ZenPolicy.Builder();
        if (m.act == Mode.TOTAL) {
            p.disallowAllSounds().hideAllVisualEffects();       // no alarm, no light, nothing on the screen
        } else {
            p.disallowAllSounds().allowAlarms(true).allowMedia(true).showAllVisualEffects()
                    .allowCalls(m.starred ? ZenPolicy.PEOPLE_TYPE_STARRED : ZenPolicy.PEOPLE_TYPE_NONE)
                    .allowRepeatCallers(m.repeat);
        }
        int type = m.when == Mode.TIME ? AutomaticZenRule.TYPE_SCHEDULE_TIME
                : m.when == Mode.SHABBAT ? AutomaticZenRule.TYPE_SCHEDULE_CALENDAR : AutomaticZenRule.TYPE_OTHER;
        return new AutomaticZenRule.Builder(m.name, uri(m))
                .setType(type)
                .setIconResId(icon(m))
                .setTriggerDescription(text(c, m))
                .setConfigurationActivity(new ComponentName(c, ModesActivity.class))
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(p.build())
                .setManualInvocationAllowed(true)
                .build();
    }

    /** the ringer goes back only if it is still as we left it: a change by the user stays */
    private static void vibrate(Context c, boolean want) {
        SharedPreferences p = prefs(c);
        if (want == p.getBoolean("vibrating", false)) return;
        int mode = c.getSystemService(AudioManager.class).getRingerMode();
        if (want) {
            boolean change = mode == AudioManager.RINGER_MODE_NORMAL;
            p.edit().putBoolean("vibrating", true).putBoolean("ringBack", change).commit();
            if (change) Conf.request(c, "ring_req", "ring_to", AudioManager.RINGER_MODE_VIBRATE);
        } else {
            boolean back = p.getBoolean("ringBack", false) && mode == AudioManager.RINGER_MODE_VIBRATE;
            p.edit().putBoolean("vibrating", false).putBoolean("ringBack", false).commit();
            if (back) Conf.request(c, "ring_req", "ring_to", AudioManager.RINGER_MODE_NORMAL);
        }
    }

    // ---------------------------------------------------------------- words

    static int icon(Mode m) {
        switch (m.when) {
            case Mode.WIFI: return R.drawable.ic_mode_wifi;
            case Mode.BLUETOOTH: return R.drawable.ic_mode_bluetooth;
            case Mode.SHABBAT: return R.drawable.ic_mode_shabbat;
            default: return R.drawable.ic_mode_time;
        }
    }

    /** when it is on, in one line */
    static String text(Context c, Mode m) {
        switch (m.when) {
            case Mode.WIFI:
                return c.getString(R.string.mode_text_wifi, m.targetName);
            case Mode.BLUETOOTH:
                return c.getString(R.string.mode_text_bluetooth, m.targetName);
            case Mode.SHABBAT:
                return c.getString(R.string.mode_text_shabbat, m.before,
                        c.getString(m.tam ? R.string.mode_end_tam_short : R.string.mode_end_stars_short));
            default:
                return days(c, m.days) + " \u00b7 \u2068" + clock(m.from) + "\u2013" + clock(m.to) + "\u2069";
        }
    }

    static String clock(int minutes) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static String days(Context c, int mask) {
        if (mask == 0x7F) return c.getString(R.string.days_all);
        String[] names = c.getResources().getStringArray(R.array.days_short);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if ((mask >> i & 1) == 0) continue;
            int j = i;
            while (j < 6 && (mask >> (j + 1) & 1) != 0) j++;
            if (s.length() > 0) s.append(", ");
            s.append(names[i]);
            if (j > i + 1) {                              // three days or more in a row: "Sun-Thu"
                s.append('\u2013').append(names[j]);
                i = j;
            }
        }
        return s.toString();
    }
}
