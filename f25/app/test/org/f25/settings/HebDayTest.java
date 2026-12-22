package org.f25.settings;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.TimeZone;

/** Checks the sunset times and the change of the Hebrew date. Plain Java: scripts/test_hebday.sh */
public class HebDayTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAILED " + what);
        }
    }

    /** published sunsets (hebcal.com zmanim, sea level), whole minutes */
    private static final String[][] KNOWN = {
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-05-01", "19:17"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-05-13", "19:24"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-05-25", "19:32"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-06-06", "19:38"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-06-18", "19:43"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-06-30", "19:44"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-07-12", "19:43"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-07-24", "19:38"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-08-05", "19:30"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-08-17", "19:19"},
            {"Eilat", "29.55805", "34.94821", "Asia/Jerusalem", "2027-08-29", "19:06"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2026-12-01", "16:34"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2026-12-13", "16:35"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2026-12-25", "16:40"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-01-06", "16:48"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-01-18", "16:59"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-01-30", "17:10"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-02-11", "17:21"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-02-23", "17:32"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-03-07", "17:42"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-03-19", "17:51"},
            {"Haifa", "32.81303", "34.99928", "Asia/Jerusalem", "2027-03-31", "18:59"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2026-12-01", "16:35"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2026-12-23", "16:40"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-01-14", "16:57"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-02-05", "17:17"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-02-27", "17:35"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-04-09", "19:04"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-05-01", "19:19"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-05-23", "19:34"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-06-14", "19:46"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-07-06", "19:48"},
            {"Jerusalem", "31.76904", "35.21633", "Asia/Jerusalem", "2027-07-28", "19:39"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2026-12-01", "15:55"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2026-12-19", "15:53"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-01-06", "16:08"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-01-24", "16:35"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-02-11", "17:08"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-03-01", "17:40"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-03-19", "18:11"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-04-06", "19:42"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-04-24", "20:12"},
            {"London", "51.50853", "-0.12574", "Europe/London", "2027-05-12", "20:41"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2026-12-01", "16:29"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2026-12-19", "16:31"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-01-06", "16:44"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-01-24", "17:04"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-02-11", "17:26"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-03-01", "17:47"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-03-19", "19:07"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-04-06", "19:26"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-04-24", "19:45"},
            {"New_York_City", "40.71427", "-74.00597", "America/New_York", "2027-05-12", "20:03"}
    };

    private static long at(String zone, String dateTime) {
        return ZonedDateTime.parse(dateTime + "[" + zone + "]",
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss'['VV']'")).toInstant().toEpochMilli();
    }

    /** the lookup of scripts/strip_patch/H.smali, as written in its comment */
    static String strip(String t, LocalDate today, LocalTime now) {
        String key = today.toString().concat("=");
        int i = t.indexOf(key);
        if (i < 0) return "";
        i += key.length();
        t = t.substring(i, t.indexOf(";", i));
        i = t.indexOf("|");
        if (i >= 0) {
            if (now.toString().compareTo(t.substring(i + 1, i + 6)) >= 0) t = t.substring(i + 7);
            else t = t.substring(0, i);
        }
        return t;
    }

    public static void main(String[] args) throws Exception {
        for (String[] k : KNOWN) {
            LocalDate d = LocalDate.parse(k[4]);
            long mine = new Sunset(Double.parseDouble(k[1]), Double.parseDouble(k[2]))
                    .on(d.getYear(), d.getMonthValue(), d.getDayOfMonth());
            long theirs = at(k[3], k[4] + " " + k[5] + ":00");
            check(Math.abs(mine - theirs) <= 60000, k[0] + " " + k[4] + ": " + (mine - theirs) / 60000 + " min off");
        }

        String zone = "Asia/Jerusalem";
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        Sunset jerusalem = new Sunset(31.778, 35.235);
        String before = HebrewDate.dateString(at(zone, "2026-12-22 12:00:00")),
                after = HebrewDate.dateString(at(zone, "2026-12-23 12:00:00"));
        check(!before.equals(after), "two days, two dates");
        long sunset = jerusalem.on(2026, 12, 22);
        for (long t : new long[]{at(zone, "2026-12-22 00:00:00"), sunset - 1000}) {
            check(HebrewDate.dateString(HebrewDate.dayOf(t, jerusalem)).equals(before), "before sunset");
        }
        for (long t : new long[]{sunset, at(zone, "2026-12-22 23:59:59"), at(zone, "2026-12-23 00:00:00")}) {
            check(HebrewDate.dateString(HebrewDate.dayOf(t, jerusalem)).equals(after), "from sunset, and past midnight");
        }
        check(HebrewDate.dateString(HebrewDate.dayOf(at(zone, "2026-12-22 23:59:59"), null)).equals(before), "midnight rule");
        check(HebrewDate.nextChange(sunset - 1, jerusalem) == sunset, "next change, before sunset");
        check(HebrewDate.nextChange(sunset, jerusalem) == jerusalem.on(2026, 12, 23), "next change, after sunset");
        check(HebrewDate.nextChange(sunset, null) == at(zone, "2026-12-23 00:00:00"), "next change, midnight rule");

        // every quarter of an hour of 14 months, both rules: the home / lock strip and the widget say the same day, and
        // the rule changes at most once a day. Crosses both clock changes, the new year and a Hebrew leap year.
        for (Sunset place : new Sunset[]{null, jerusalem, new Sunset(29.558, 34.952)}) {
            String table = null, last = null;
            int changes = 0;
            ZonedDateTime z = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneId.of(zone));
            int days = 425;
            for (int i = 0; i < days * 96; i++, z = z.plusMinutes(15)) {
                long t = z.toInstant().toEpochMilli();
                if (i % (96 * 20) == 0) table = HebrewDate.table(t, 60, place);
                String s = strip(table, z.toLocalDate(), z.toLocalTime());
                String want = HebrewDate.shortDate(HebrewDate.dayOf(t, place));
                check(s.startsWith(want + " "), z + ": strip '" + s + "', widget '" + want + "'");
                if (last != null && !last.equals(want)) changes++;
                last = want;
                if (failed > 20) System.exit(1);
            }
            check(Math.abs(changes - days) <= 1, changes + " changes in " + days + " days");
        }
        if (failed > 0) System.exit(1);
        System.out.println("ok: " + KNOWN.length + " known sunsets, strip and widget agree");
    }
}
