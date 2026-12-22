package org.f25.settings;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

/**
 * Self-contained Hebrew date + weekly Torah portion (Parashat HaShavua, Israel schedule).
 *
 * Hebrew calendar: the arithmetic (molad + dehiyot) of Maimonides as given by Dershowitz & Reingold,
 * "Calendrical Calculations". Sedra: a faithful port of hebcal's year-type pattern table (Dershowitz/Radwin).
 * Both were cross-checked in Python against the Hebcal Israel schedule - the calendar on known dates and the
 * sedra on 490 parasha-Shabbatot across ~10 Hebrew years (8 year types), with zero mismatches - before porting.
 *
 * The texts are those of a civil date. dayOf() says which one belongs to a moment: the same date, or from sunset on the
 * next one, if the user wants the Hebrew day to begin at sunset (HebrewDay). The parsha shown is the one read on the
 * coming Shabbat (or that Shabbat's holiday reading), so after the Shabbat's sunset it is the next week's.
 */
public final class HebrewDate {
    private HebrewDate() {}

    private static final int HEBREW_EPOCH = -1373427;

    // ---------------- Gregorian <-> fixed (RD) ----------------
    private static boolean gregLeap(int y) {
        return y % 4 == 0 && (y % 100 != 0 || y % 400 == 0);
    }

    private static int gregToFixed(int y, int m, int d) {
        int n = 365 * (y - 1) + (y - 1) / 4 - (y - 1) / 100 + (y - 1) / 400;
        int[] dbm = {0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334};
        n += dbm[m - 1];
        if (m > 2 && gregLeap(y)) n += 1;
        return n + d;
    }

    // ---------------- Hebrew calendar ----------------
    private static boolean hebLeap(int year) {
        return (7 * year + 1) % 19 < 7;
    }

    private static int hebMonthsInYear(int year) {
        return hebLeap(year) ? 13 : 12;
    }

    private static int hebElapsedDays(int year) {
        int months = 235 * ((year - 1) / 19) + 12 * ((year - 1) % 19) + (7 * ((year - 1) % 19) + 1) / 19;
        int parts = 204 + 793 * (months % 1080);
        int hours = 5 + 12 * months + 793 * (months / 1080) + parts / 1080;
        int cday = 1 + 29 * months + hours / 24;
        int cparts = 1080 * (hours % 24) + parts % 1080;
        int day;
        if (cparts >= 19440
                || (cday % 7 == 2 && cparts >= 9924 && !hebLeap(year))
                || (cday % 7 == 1 && cparts >= 16789 && hebLeap(year - 1))) {
            day = cday + 1;
        } else {
            day = cday;
        }
        int dow = day % 7;
        if (dow == 0 || dow == 3 || dow == 5) day += 1;   // Rosh Hashana never Sun/Wed/Fri
        return day;
    }

    private static int hebNewYearFixed(int year) {
        return HEBREW_EPOCH + hebElapsedDays(year) - 1;
    }

    private static int hebYearDays(int year) {
        return hebElapsedDays(year + 1) - hebElapsedDays(year);
    }

    private static int hebMonthDays(int year, int month) {
        switch (month) {
            case 1: case 3: case 5: case 7: case 11: return 30;
            case 2: case 4: case 6: case 10: case 13: return 29;
            case 12: return hebLeap(year) ? 30 : 29;
            case 8: return hebYearDays(year) % 10 == 5 ? 30 : 29;   // Cheshvan
            case 9: return hebYearDays(year) % 10 == 3 ? 29 : 30;   // Kislev
            default: throw new IllegalArgumentException("month " + month);
        }
    }

    /** months in calendar order from Tishrei (7) wrapping to Elul (6) */
    private static int[] monthsInOrder(int year) {
        int n = hebMonthsInYear(year);
        int[] r = new int[n];
        int i = 0;
        for (int m = 7; m <= n; m++) r[i++] = m;
        for (int m = 1; m <= 6; m++) r[i++] = m;
        return r;
    }

    private static int hebToFixed(int year, int month, int day) {
        int f = hebNewYearFixed(year);
        for (int m : monthsInOrder(year)) {
            if (m == month) break;
            f += hebMonthDays(year, m);
        }
        return f + day - 1;
    }

    /** {year, month, day} for an absolute (RD) date */
    private static int[] fixedToHeb(int fixed) {
        int year = (fixed - HEBREW_EPOCH) / 366;
        while (hebNewYearFixed(year + 1) <= fixed) year++;
        int month = 7;
        for (int m : monthsInOrder(year)) {
            month = m;
            if (fixed <= hebToFixed(year, m, hebMonthDays(year, m))) break;
        }
        int day = fixed - hebToFixed(year, month, 1) + 1;
        return new int[]{year, month, day};
    }

    // ---------------- sedra (Parashat HaShavua) ----------------
    private static final int RH = -101, YK = -102, SUKKOT = -103, CHMSUKOT = -104, SHMINI = -105,
            PESACH = -106, PESACH1 = -107, CHMPESACH = -108, PESACH7 = -109, PESACH8 = -110, SHAVUOT = -111;

    private static int D(int p) {
        return -p;
    }

    private static int[] rng(int a, int b) {
        int[] r = new int[b - a + 1];
        for (int i = 0; i < r.length; i++) r[i] = a + i;
        return r;
    }

    /** flatten a mix of Integer and int[] into one int[] */
    private static int[] cat(Object... parts) {
        int len = 0;
        for (Object o : parts) len += (o instanceof int[]) ? ((int[]) o).length : 1;
        int[] r = new int[len];
        int i = 0;
        for (Object o : parts) {
            if (o instanceof int[]) {
                for (int v : (int[]) o) r[i++] = v;
            } else {
                r[i++] = (Integer) o;
            }
        }
        return r;
    }

    private static final Map<String, int[]> TYPES = new HashMap<>();

    static {
        int[] ysV = {51, 52, CHMSUKOT};
        int[] ysH = {52, YK, CHMSUKOT};
        int[] ysR = {RH, 52, SUKKOT, SHMINI};
        int[] r020 = rng(0, 20), r027 = rng(0, 27), r3340 = rng(33, 40), r4349 = rng(43, 49), r4350 = rng(43, 50);
        TYPES.put("020", cat(ysV, r020, D(21), 23, 24, CHMPESACH, 25, D(26), D(28), 30, D(31), r3340, D(41), r4349, D(50)));
        TYPES.put("0220", cat(ysV, r020, D(21), 23, 24, CHMPESACH, 25, D(26), D(28), 30, D(31), 33, SHAVUOT, rng(34, 37), D(38), 40, D(41), r4349, D(50)));
        TYPES.put("0510", cat(ysH, r020, D(21), 23, 24, PESACH1, PESACH8, 25, D(26), D(28), 30, D(31), r3340, D(41), r4350));
        TYPES.put("0511", cat(ysH, r020, D(21), 23, 24, PESACH, 25, D(26), D(28), rng(30, 40), D(41), r4350));
        TYPES.put("052", cat(ysH, rng(0, 24), PESACH7, 25, D(26), D(28), 30, D(31), r3340, D(41), r4350));
        TYPES.put("070", cat(ysR, r020, D(21), 23, 24, PESACH7, 25, D(26), D(28), 30, D(31), r3340, D(41), r4350));
        TYPES.put("072", cat(ysR, r020, D(21), 23, 24, CHMPESACH, 25, D(26), D(28), 30, D(31), r3340, D(41), r4349, D(50)));
        TYPES.put("1200", cat(ysV, r027, CHMPESACH, rng(28, 33), SHAVUOT, rng(34, 37), D(38), 40, D(41), r4349, D(50)));
        TYPES.put("1201", cat(ysV, r027, CHMPESACH, rng(28, 40), D(41), r4349, D(50)));
        TYPES.put("1220", cat(ysV, r027, PESACH1, PESACH8, rng(28, 40), D(41), r4350));
        TYPES.put("1221", cat(ysV, r027, PESACH, rng(28, 50)));
        TYPES.put("150", cat(ysH, rng(0, 28), PESACH7, rng(29, 50)));
        TYPES.put("152", cat(ysH, rng(0, 28), CHMPESACH, rng(29, 49), D(50)));
        TYPES.put("170", cat(ysR, r027, CHMPESACH, rng(28, 40), D(41), r4349, D(50)));
        TYPES.put("1720", cat(ysR, r027, CHMPESACH, rng(28, 33), SHAVUOT, rng(34, 37), D(38), 40, D(41), r4349, D(50)));
        TYPES.put("0221", TYPES.get("020"));
        TYPES.put("0310", TYPES.get("0220"));
        TYPES.put("0311", TYPES.get("020"));
        TYPES.put("1310", TYPES.get("1220"));
        TYPES.put("1311", TYPES.get("1221"));
        TYPES.put("1721", TYPES.get("170"));
    }

    private static int yearType(int y) {
        boolean longCheshvan = hebYearDays(y) % 10 == 5;
        boolean shortKislev = hebYearDays(y) % 10 == 3;
        if (longCheshvan && !shortKislev) return 2;   // COMPLETE
        if (shortKislev && !longCheshvan) return 0;   // INCOMPLETE
        return 1;                                     // REGULAR
    }

    private static int[] sedraArray(int year) {
        int rh = hebToFixed(year, 7, 1);
        int rhDay = rh % 7 + 1;                       // 1=Sun .. 7=Sat
        int leap = hebLeap(year) ? 1 : 0;
        String key = "" + leap + rhDay + yearType(year);
        int[] arr = TYPES.get(key);
        if (arr != null) return arr;
        return TYPES.get(key + "1");                  // Israel schedule (il = 1)
    }

    private static int firstSaturday(int year) {
        int rh = hebToFixed(year, 7, 1);
        int d = rh + 6;
        return d - ((d - 6) % 7);                     // Saturday on or after Rosh Hashana
    }

    /** the entry (parsha index, D(p), or chag sentinel) read on the Shabbat on or after fixed */
    private static int sedraEntry(int fixed) {
        int sat = (fixed + 6) - ((fixed + 6 - 6) % 7);
        int year = fixedToHeb(fixed)[0];
        for (int guard = 0; guard < 3; guard++) {
            int[] arr = sedraArray(year);
            int wk = (sat - firstSaturday(year)) / 7;
            if (wk >= 0 && wk < arr.length) return arr[wk];
            year++;                                   // Shabbat falls in next year's schedule
        }
        return 0;
    }

    // ---------------- Hebrew text ----------------
    private static final String GERESH = "\u05f3", GERSHAYIM = "\u05f4";
    private static final String[] ONES = {"", "\u05d0", "\u05d1", "\u05d2", "\u05d3", "\u05d4", "\u05d5", "\u05d6", "\u05d7", "\u05d8"};
    private static final String[] TENS = {"", "\u05d9", "\u05db", "\u05dc", "\u05de", "\u05e0", "\u05e1", "\u05e2", "\u05e4", "\u05e6"};
    private static final String[] HUND = {"", "\u05e7", "\u05e8", "\u05e9", "\u05ea", "\u05ea\u05e7", "\u05ea\u05e8", "\u05ea\u05e9", "\u05ea\u05ea", "\u05ea\u05ea\u05e7"};

    private static String gematria(int n) {
        StringBuilder s = new StringBuilder();
        s.append(HUND[n / 100]);
        int r = n % 100;
 if (r == 15) s.append("\u05d8\u05d5"); //
 else if (r == 16) s.append("\u05d8\u05d6"); //
        else s.append(TENS[r / 10]).append(ONES[r % 10]);
        String str = s.toString();
        if (str.length() == 1) return str + GERESH;
        return str.substring(0, str.length() - 1) + GERSHAYIM + str.substring(str.length() - 1);
    }

    private static final String[] MONTHS = {"", "\u05e0\u05d9\u05e1\u05df", "\u05d0\u05d9\u05d9\u05e8", "\u05e1\u05d9\u05d5\u05df",
            "\u05ea\u05de\u05d5\u05d6", "\u05d0\u05d1", "\u05d0\u05dc\u05d5\u05dc", "\u05ea\u05e9\u05e8\u05d9", "\u05d7\u05e9\u05d5\u05df",
            "\u05db\u05e1\u05dc\u05d5", "\u05d8\u05d1\u05ea", "\u05e9\u05d1\u05d8", "\u05d0\u05d3\u05e8", "\u05d0\u05d3\u05e8 \u05d1\u05f3"};

    private static String monthName(int year, int m) {
 if (m == 12 && hebLeap(year)) return "\u05d0\u05d3\u05e8 \u05d0\u05f3"; // '
        return MONTHS[m];
    }

    private static final String[] PARSHIOT = {
            "\u05d1\u05e8\u05d0\u05e9\u05d9\u05ea", "\u05e0\u05d7", "\u05dc\u05da \u05dc\u05da", "\u05d5\u05d9\u05e8\u05d0",
            "\u05d7\u05d9\u05d9 \u05e9\u05e8\u05d4", "\u05ea\u05d5\u05dc\u05d3\u05d5\u05ea", "\u05d5\u05d9\u05e6\u05d0",
            "\u05d5\u05d9\u05e9\u05dc\u05d7", "\u05d5\u05d9\u05e9\u05d1", "\u05de\u05e7\u05e5", "\u05d5\u05d9\u05d2\u05e9",
            "\u05d5\u05d9\u05d7\u05d9", "\u05e9\u05de\u05d5\u05ea", "\u05d5\u05d0\u05e8\u05d0", "\u05d1\u05d0",
            "\u05d1\u05e9\u05dc\u05d7", "\u05d9\u05ea\u05e8\u05d5", "\u05de\u05e9\u05e4\u05d8\u05d9\u05dd",
            "\u05ea\u05e8\u05d5\u05de\u05d4", "\u05ea\u05e6\u05d5\u05d4", "\u05db\u05d9 \u05ea\u05e9\u05d0",
            "\u05d5\u05d9\u05e7\u05d4\u05dc", "\u05e4\u05e7\u05d5\u05d3\u05d9", "\u05d5\u05d9\u05e7\u05e8\u05d0", "\u05e6\u05d5",
            "\u05e9\u05de\u05d9\u05e0\u05d9", "\u05ea\u05d6\u05e8\u05d9\u05e2", "\u05de\u05e6\u05d5\u05e8\u05e2",
            "\u05d0\u05d7\u05e8\u05d9 \u05de\u05d5\u05ea", "\u05e7\u05d3\u05d5\u05e9\u05d9\u05dd", "\u05d0\u05de\u05d5\u05e8",
            "\u05d1\u05d4\u05e8", "\u05d1\u05d7\u05e7\u05ea\u05d9", "\u05d1\u05de\u05d3\u05d1\u05e8", "\u05e0\u05e9\u05d0",
            "\u05d1\u05d4\u05e2\u05dc\u05d5\u05ea\u05da", "\u05e9\u05dc\u05d7", "\u05e7\u05e8\u05d7", "\u05d7\u05e7\u05ea",
            "\u05d1\u05dc\u05e7", "\u05e4\u05d9\u05e0\u05d7\u05e1", "\u05de\u05d8\u05d5\u05ea", "\u05de\u05e1\u05e2\u05d9",
            "\u05d3\u05d1\u05e8\u05d9\u05dd", "\u05d5\u05d0\u05ea\u05d7\u05e0\u05df", "\u05e2\u05e7\u05d1", "\u05e8\u05d0\u05d4",
            "\u05e9\u05d5\u05e4\u05d8\u05d9\u05dd", "\u05db\u05d9 \u05ea\u05e6\u05d0", "\u05db\u05d9 \u05ea\u05d1\u05d5\u05d0",
            "\u05e0\u05e6\u05d1\u05d9\u05dd", "\u05d5\u05d9\u05dc\u05da", "\u05d4\u05d0\u05d6\u05d9\u05e0\u05d5",
            "\u05d5\u05d6\u05d0\u05ea \u05d4\u05d1\u05e8\u05db\u05d4"};

    private static String chagName(int code) {
        switch (code) {
 case RH: return "\u05e8\u05d0\u05e9 \u05d4\u05e9\u05e0\u05d4"; //
 case YK: return "\u05d9\u05d5\u05dd \u05db\u05d9\u05e4\u05d5\u05e8"; //
 case SUKKOT: return "\u05e1\u05d5\u05db\u05d5\u05ea"; //
            case CHMSUKOT: return "\u05e9\u05d1\u05ea \u05d7\u05d5\u05d4\u05f4\u05de \u05e1\u05d5\u05db\u05d5\u05ea";
 case SHMINI: return "\u05e9\u05de\u05d7\u05ea \u05ea\u05d5\u05e8\u05d4"; //
 case PESACH: case PESACH1: return "\u05e4\u05e1\u05d7"; //
            case CHMPESACH: return "\u05e9\u05d1\u05ea \u05d7\u05d5\u05d4\u05f4\u05de \u05e4\u05e1\u05d7";
            case PESACH7: return "\u05e9\u05d1\u05d9\u05e2\u05d9 \u05e9\u05dc \u05e4\u05e1\u05d7";
            case PESACH8: return "\u05d0\u05d7\u05e8\u05d5\u05df \u05e9\u05dc \u05e4\u05e1\u05d7";
 case SHAVUOT: return "\u05e9\u05d1\u05d5\u05e2\u05d5\u05ea"; // '
            default: return "";
        }
    }

    // ---------------- when the day changes ----------------

    private static long sunsetOn(Calendar day, Sunset place) {
        return place.on(day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH));
    }

    private static Calendar noon(long millis, int addDays) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        c.set(Calendar.HOUR_OF_DAY, 12);              // noon: adding days never crosses a DST edge
        c.add(Calendar.DAY_OF_MONTH, addDays);
        return c;
    }

    /** a moment on the civil date whose Hebrew date it is at now; place = null: the day changes at midnight */
    static long dayOf(long now, Sunset place) {
        if (place == null) return now;
        long sunset = sunsetOn(noon(now, 0), place);
        return sunset > 0 && now >= sunset ? noon(now, 1).getTimeInMillis() : now;
    }

    /**
     * Shabbat or a holiday on which work is forbidden, on the civil date of that moment (its daytime).
     * diaspora = two days of every holiday
     */
    static boolean holy(long millis, boolean diaspora) {
        int fixed = fixedFromMillis(millis);
        if (fixed % 7 == 6) return true;
        int[] h = fixedToHeb(fixed);
        int day = h[2];
        switch (h[1]) {
            case 1: return day == 15 || day == 21 || diaspora && (day == 16 || day == 22);                  // Pesach
            case 3: return day == 6 || diaspora && day == 7;                                                // Shavuot
            case 7: return day == 1 || day == 2 || day == 10 || day == 15 || day == 22
                    || diaspora && (day == 16 || day == 23);                                                // Tishrei
            default: return false;
        }
    }

    /** when the Hebrew date changes next */
    static long nextChange(long now, Sunset place) {
        for (int i = 0; place != null && i < 2; i++) {
            long sunset = sunsetOn(noon(now, i), place);
            if (sunset > now) return sunset;
        }
        Calendar c = noon(now, 1);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    // ---------------- public API ----------------

 /** today's Hebrew date, e.g. " '' " */
    public static String dateString(long millis) {
        int[] h = hebFromMillis(millis);
        return gematria(h[2]) + " \u05d1" + monthName(h[0], h[1]) + " " + gematria(h[0] % 1000);
    }

 /** the coming Shabbat's reading, with the "" prefix for a weekly portion (holiday name as-is) */
    public static String parshaString(long millis) {
        int entry = sedraEntry(fixedFromMillis(millis));
        if (entry <= -101) return chagName(entry);
 if (entry >= 0) return "\u05e4\u05e8\u05e9\u05ea " + PARSHIOT[entry]; //
        int p = -entry;
        return "\u05e4\u05e8\u05e9\u05ea " + PARSHIOT[p] + "\u05be" + PARSHIOT[p + 1];   // maqaf
    }

    /** short form for the at-a-glance strip, which shares one line with the date and the weather: no year */
    public static String shortDate(long millis) {
        int[] h = hebFromMillis(millis);
        return gematria(h[2]) + " \u05d1" + monthName(h[0], h[1]);
    }

    /** the coming Shabbat's reading without the "parashat" prefix; the longest names in their usual short form */
    public static String shortParsha(long millis) {
        int entry = sedraEntry(fixedFromMillis(millis));
        if (entry == CHMSUKOT || entry == CHMPESACH) return chagName(entry).substring(4);   // drop "shabbat "
        if (entry <= -101) return chagName(entry);
        if (entry >= 0) return PARSHIOT[entry];
        int p = -entry;
        String first = p == 28 ? PARSHIOT[p].substring(0, 4) : PARSHIOT[p];                 // acharei [mot]-kedoshim
        return first + "\u05be" + PARSHIOT[p + 1];
    }

    /** usual abbreviations, for the few days a year when the whole line would not fit (see fitted) */
    private static final String[][] ABBREV = {
            {"\u05d7\u05d5\u05d4\u05f4\u05de \u05e1\u05d5\u05db\u05d5\u05ea", "\u05d7\u05d5\u05d4\u05f4\u05de"},
            {"\u05d7\u05d5\u05d4\u05f4\u05de \u05e4\u05e1\u05d7", "\u05d7\u05d5\u05d4\u05f4\u05de"},
            {"\u05e9\u05de\u05d7\u05ea \u05ea\u05d5\u05e8\u05d4", "\u05e9\u05de\u05d7\u05f4\u05ea"},
            {"\u05e8\u05d0\u05e9 \u05d4\u05e9\u05e0\u05d4", "\u05e8\u05f4\u05d4"},
            {"\u05d9\u05d5\u05dd \u05db\u05d9\u05e4\u05d5\u05e8", "\u05d9\u05d5\u05f4\u05db"},
            {"\u05e9\u05d1\u05d9\u05e2\u05d9 \u05e9\u05dc \u05e4\u05e1\u05d7", "\u05d6\u05f3 \u05e4\u05e1\u05d7"},
            {"\u05d5\u05d9\u05e7\u05d4\u05dc\u05be\u05e4\u05e7\u05d5\u05d3\u05d9", "\u05d5\u05d9\u05e7\u05f4\u05e4"},
            {"\u05ea\u05d6\u05e8\u05d9\u05e2\u05be\u05de\u05e6\u05d5\u05e8\u05e2", "\u05ea\u05d6\u05d5\u05f4\u05de"},
            {"\u05d0\u05d7\u05e8\u05d9\u05be\u05e7\u05d3\u05d5\u05e9\u05d9\u05dd", "\u05d0\u05d7\u05d5\u05f4\u05e7"},
            {"\u05d1\u05d4\u05e8\u05be\u05d1\u05d7\u05e7\u05ea\u05d9", "\u05d1\u05d4\u05f4\u05d1"},
            {"\u05d7\u05e7\u05ea\u05be\u05d1\u05dc\u05e7", "\u05d7\u05d5\u05f4\u05d1"},
            {"\u05de\u05d8\u05d5\u05ea\u05be\u05de\u05e1\u05e2\u05d9", "\u05de\u05d8\u05d5\u05f4\u05de"},
            {"\u05e0\u05e6\u05d1\u05d9\u05dd\u05be\u05d5\u05d9\u05dc\u05da", "\u05e0\u05e6\u05d5\u05f4\u05d9"}};

    private static final String[] GREG_MONTHS = {"\u05d9\u05e0\u05d5\u05d0\u05e8", "\u05e4\u05d1\u05e8\u05d5\u05d0\u05e8", "\u05de\u05e8\u05e5", "\u05d0\u05e4\u05e8\u05d9\u05dc",
            "\u05de\u05d0\u05d9", "\u05d9\u05d5\u05e0\u05d9", "\u05d9\u05d5\u05dc\u05d9", "\u05d0\u05d5\u05d2\u05d5\u05e1\u05d8",
            "\u05e1\u05e4\u05d8\u05de\u05d1\u05e8", "\u05d0\u05d5\u05e7\u05d8\u05d5\u05d1\u05e8", "\u05e0\u05d5\u05d1\u05de\u05d1\u05e8", "\u05d3\u05e6\u05de\u05d1\u05e8"};
    private static final String NARROW = " ,\u00b7\u05be\u05d5\u05d6\u05d9\u05df\u05f3\u05f4";
    private static final int FITS = 65;

    /** rough width of a text: narrow letters and marks count 1, the others 2 */
    static int width(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) n += NARROW.indexOf(s.charAt(i)) >= 0 ? 1 : 2;
        return n;
    }

    /**
     * date and reading as they go into the strip. The home screen writes them after the full Gregorian date
     * ("weekday, 22 in-December"), one line that is cut off when it is too long: then the reading is abbreviated.
     * hebrew = a moment on the civil date the Hebrew part belongs to, the next one after sunset.
     */
    static String fitted(long millis, long hebrew) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        String date = shortDate(hebrew) + " \u00b7 ", reading = shortParsha(hebrew);
        String before = (c.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ? "\u05d9\u05d5\u05dd " : "")   // "yom shabbat" there
                + weekday(millis) + ", " + c.get(Calendar.DAY_OF_MONTH) + " \u05d1" + GREG_MONTHS[c.get(Calendar.MONTH)] + " \u00b7 ";
        if (width(before + date + reading) > FITS) {
            for (String[] a : ABBREV) if (a[0].equals(reading)) reading = a[1];
        }
        return date + reading;
    }

    /**
     * "2026-12-22=text;2026-12-23=text;" from yesterday on - what the patched strip looks today up in. When the date
     * changes at sunset: "2026-12-22=text|16:41|text from then on;", the time in the phone's own time zone.
     */
    static String table(long millis, int days, Sunset place) {
        StringBuilder s = new StringBuilder();
        Calendar c = noon(millis, -1), at = Calendar.getInstance();
        for (int i = 0; i <= days; i++, c.add(Calendar.DAY_OF_MONTH, 1)) {
            long t = c.getTimeInMillis();
            s.append(String.format(java.util.Locale.ROOT, "%04d-%02d-%02d=", c.get(Calendar.YEAR),
                    c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)));
            s.append(fitted(t, t));
            long sunset = place == null ? -1 : sunsetOn(c, place);
            at.setTimeInMillis(sunset);
            if (sunset > 0 && at.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) {
                s.append(String.format(java.util.Locale.ROOT, "|%02d:%02d|", at.get(Calendar.HOUR_OF_DAY),
                        at.get(Calendar.MINUTE))).append(fitted(t, noon(t, 1).getTimeInMillis()));
            }
            s.append(';');
        }
        return s.toString();
    }

    private static final String[] DOW = {
            "\u05d9\u05d5\u05dd \u05e8\u05d0\u05e9\u05d5\u05df", "\u05d9\u05d5\u05dd \u05e9\u05e0\u05d9",
            "\u05d9\u05d5\u05dd \u05e9\u05dc\u05d9\u05e9\u05d9", "\u05d9\u05d5\u05dd \u05e8\u05d1\u05d9\u05e2\u05d9",
            "\u05d9\u05d5\u05dd \u05d7\u05de\u05d9\u05e9\u05d9", "\u05d9\u05d5\u05dd \u05e9\u05d9\u05e9\u05d9", "\u05e9\u05d1\u05ea"};

    /** day of the week in Hebrew, e.g. Monday -> "yom sheni" */
    public static String weekday(long millis) {
        return DOW[fixedFromMillis(millis) % 7];   // fixed % 7: 0 = Sunday .. 6 = Saturday
    }

    private static int fixedFromMillis(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        return gregToFixed(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private static int[] hebFromMillis(long millis) {
        return fixedToHeb(fixedFromMillis(millis));
    }
}
