package org.f25.settings;

import java.util.Calendar;

/**
 * The times of the Jewish day at one place, by the sun at sea level (Sunset). "Hours" are a twelfth of the day from
 * sunrise to sunset (Gra), or from 72 minutes before to 72 minutes after it (Magen Avraham). A time until which
 * something may be done is rounded down to the minute and a time from which it may be done is rounded up.
 * No Android classes in here, so that f25/app/test can check it.
 */
final class Zmanim {
    /** same order as the string array zmanim_names */
    static final int DAWN = 0, TALLIT = 1, SUNRISE = 2, SHMA_MA = 3, SHMA = 4, TEFILA_MA = 5, TEFILA = 6, NOON = 7,
            MINCHA = 8, MINCHA_SMALL = 9, PLAG = 10, SUNSET = 11, STARS = 12, STARS_TAM = 13, COUNT = 14;

    private static final long MINUTE = 60000L, OUTER = 72 * MINUTE;
    private static final double THREE_STARS = 98.5;                 // three small stars: 8.5 degrees below the horizon

    private Zmanim() {
    }

    /** all times of a civil date (any moment of it, in the phone's time zone); -1 for one that does not happen */
    static long[] of(long day, Sunset place) {
        long[] t = new long[COUNT];
        long rise = sun(day, place, Sunset.HORIZON, false), set = sun(day, place, Sunset.HORIZON, true);
        t[DAWN] = down(sun(day, place, 90 + 16.1, false));
        t[TALLIT] = up(sun(day, place, 90 + 11.5, false));
        t[SUNRISE] = nearest(rise);
        t[SUNSET] = nearest(set);
        t[STARS] = up(sun(day, place, THREE_STARS, true));
        if (rise < 0 || set < 0) {
            for (int i : new int[]{SHMA_MA, SHMA, TEFILA_MA, TEFILA, NOON, MINCHA, MINCHA_SMALL, PLAG, STARS_TAM}) t[i] = -1;
            return t;
        }
        t[SHMA_MA] = down(part(rise - OUTER, set + OUTER, 3));
        t[SHMA] = down(part(rise, set, 3));
        t[TEFILA_MA] = down(part(rise - OUTER, set + OUTER, 4));
        t[TEFILA] = down(part(rise, set, 4));
        t[NOON] = nearest(part(rise, set, 6));
        t[MINCHA] = up(part(rise, set, 6.5));
        t[MINCHA_SMALL] = up(part(rise, set, 9.5));
        t[PLAG] = up(part(rise, set, 10.75));
        t[STARS_TAM] = up(set + OUTER);
        return t;
    }

    /**
     * The current or the next stretch of Shabbat and holidays: {candle lighting, end}. Consecutive days are one stretch.
     * before = minutes from candle lighting to sunset; tam = it ends 72 minutes after sunset instead of at three stars.
     */
    static long[] holy(long now, Sunset place, boolean diaspora, int before, boolean tam) {
        for (int d = -4; d < 12; d++) {
            if (!HebrewDate.holy(noon(now, d), diaspora) || HebrewDate.holy(noon(now, d - 1), diaspora)) continue;
            int last = d;
            while (HebrewDate.holy(noon(now, last + 1), diaspora)) last++;
            long sunset = sun(noon(now, d - 1), place, Sunset.HORIZON, true), end = end(noon(now, last), place, tam);
            if (sunset > 0 && end > now) return new long[]{down(sunset) - before * MINUTE, end};
        }
        return null;
    }

    /** the end of a Shabbat or holiday on this civil date; where the stars never show (far north, summer): 72 minutes */
    static long end(long day, Sunset place, boolean tam) {
        long stars = up(sun(day, place, THREE_STARS, true)), sunset = sun(day, place, Sunset.HORIZON, true);
        return sunset < 0 ? -1 : tam || stars < 0 ? up(sunset + OUTER) : stars;
    }

    static long noon(long millis, int addDays) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        c.set(Calendar.HOUR_OF_DAY, 12);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, addDays);
        return c.getTimeInMillis();
    }

    private static long sun(long day, Sunset place, double zenith, boolean evening) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(day);
        return place.at(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), zenith, evening);
    }

    private static long part(long from, long to, double hours) {
        return from + Math.round((to - from) * hours / 12);
    }

    private static long down(long t) {
        return t < 0 ? -1 : Math.floorDiv(t, MINUTE) * MINUTE;
    }

    private static long up(long t) {
        return t < 0 ? -1 : -Math.floorDiv(-t, MINUTE) * MINUTE;
    }

    private static long nearest(long t) {
        return t < 0 ? -1 : Math.floorDiv(t + MINUTE / 2, MINUTE) * MINUTE;
    }
}
