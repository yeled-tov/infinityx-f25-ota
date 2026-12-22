package org.f25.settings;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;

/** One automatic mode: when it is on, and what it does. Modes keeps the list and switches them. */
final class Mode {
    static final int TIME = 0, WIFI = 1, BLUETOOTH = 2, SHABBAT = 3;          // when
    static final int QUIET = 0, TOTAL = 1, VIBRATE = 2;                      // what

    String id = Long.toString(System.currentTimeMillis(), 36);
    String name = "";
    boolean on = true;
    int when = TIME;
    int days = 0x7F;                       // bit 0 = Sunday; a night belongs to the day it starts on
    int from = 9 * 60, to = 13 * 60;       // minutes of the day; to <= from: until the next day
    String target = "", targetName = "";   // the network's name, or the device's address and name
    int before = 20;                       // candle lighting, minutes before sunset
    boolean tam;                           // Shabbat ends 72 minutes after sunset (Rabbenu Tam), not at three stars
    int act = QUIET;
    boolean starred, repeat;               // calls that still ring in QUIET
    String rule = "";                      // the id of its Do Not Disturb rule in the system

    static Mode read(JSONObject o) {
        Mode m = new Mode();
        m.id = o.optString("id", m.id);
        m.name = o.optString("name");
        m.on = o.optBoolean("on");
        m.when = o.optInt("when");
        m.days = o.optInt("days", 0x7F);
        m.from = o.optInt("from");
        m.to = o.optInt("to");
        m.target = o.optString("target");
        m.targetName = o.optString("targetName");
        m.before = o.optInt("before", 20);
        m.tam = o.optBoolean("tam");
        m.act = o.optInt("act");
        m.starred = o.optBoolean("starred");
        m.repeat = o.optBoolean("repeat");
        m.rule = o.optString("rule");
        return m;
    }

    JSONObject write() throws JSONException {
        return new JSONObject().put("id", id).put("name", name).put("on", on).put("when", when).put("days", days)
                .put("from", from).put("to", to).put("target", target).put("targetName", targetName)
                .put("before", before).put("tam", tam).put("act", act).put("starred", starred).put("repeat", repeat)
                .put("rule", rule);
    }

    /**
     * The current or the next stretch of a TIME mode: {start, end}, or null if no day is chosen. Clock times, so a
     * night on which the clock changes is an hour shorter or longer.
     */
    long[] stretch(long now) {
        for (int d = -1; d <= 8; d++) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(Zmanim.noon(now, d));
            if ((days >> (c.get(Calendar.DAY_OF_WEEK) - 1) & 1) == 0) continue;
            long start = at(c, from, 0), end = at(c, to, to <= from ? 1 : 0);
            if (end > now) return new long[]{start, end};
        }
        return null;
    }

    private static long at(Calendar day, int minutes, int addDays) {
        Calendar c = (Calendar) day.clone();
        c.add(Calendar.DAY_OF_MONTH, addDays);
        c.set(Calendar.HOUR_OF_DAY, minutes / 60);
        c.set(Calendar.MINUTE, minutes % 60);
        return c.getTimeInMillis();
    }
}
