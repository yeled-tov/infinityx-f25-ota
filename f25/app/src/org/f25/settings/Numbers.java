package org.f25.settings;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How the number of a contact should be written: with the prefix of the country (+972 50-123-4567) or without it
 * (050-123-4567). Only a number that surely stays the same number is written differently; everything else is left alone.
 */
final class Numbers {
    static final int AS_IT_IS = 0, DASHES = 1, DIGITS = 2;

    /** Android's own knowledge of numbers (PhoneNumberUtils) */
    interface Lib {
        /** +972501234567, or null when this is no valid number */
        String e164(String number, String country);

        /** the same digits with separators where they belong, or null */
        String pretty(String number, String country);
    }

    /** Israel is known here as well: numbers newer than Android's list, a lost + or a lost 0, a 0 too many after the prefix */
    private static final Pattern ISRAEL = Pattern.compile("(?:(?:\\+|00|01[2-9])?972)0?([57]\\d{8}|[23489]\\d{7})|0([57]\\d{8}|[23489]\\d{7})|(5\\d{8})");
    /** marks of writing direction, which are pasted along with a number and which no phone can dial */
    private static final Pattern MARKS = Pattern.compile("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2069\\uFEFF\\u061C]");

    private Numbers() {
    }

    static String unmarked(String number) {
        return MARKS.matcher(number).replaceAll("").replace('\u00A0', ' ').trim();
    }

    /** only what is dialled */
    static String digits(String number) {
        StringBuilder b = new StringBuilder();
        for (char c : number.toCharArray()) {
            int d = Character.digit(c, 10);
            if (d >= 0) b.append(d);
            else if (c == '+' && b.length() == 0) b.append(c);
        }
        return b.toString();
    }

    /** a code, a pause, an extension or a name instead of a number: nothing to touch */
    private static boolean special(String number) {
        for (char c : number.toCharArray()) if (Character.isLetter(c) || "*#,;/&@".indexOf(c) >= 0) return true;
        return number.lastIndexOf('+') > 0 && !number.startsWith("(+");
    }

    /** +972501234567 for every way this number can be written; null when it is not known */
    static String key(String number, String country, Lib lib) {
        String n = unmarked(number);
        if (special(n)) return null;
        String d = digits(n);
        if (country.equals("IL")) {
            Matcher m = ISRAEL.matcher(d);
            if (m.matches()) return "+972" + (m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3));
        }
        return d.length() < 7 ? null : lib.e164(d, country);
    }

    /** as it is dialled inside the country, or null when it belongs to another one */
    private static String home(String key, String country, Lib lib) {
        if (country.equals("IL") && ISRAEL.matcher(key).matches()) return "0" + key.substring(4);
        for (int code = 1; code <= 3 && key.length() > code + 4; code++) {
            for (String trunk : new String[]{"0", "8", "06", ""}) {
                String n = trunk + key.substring(1 + code);
                if (!key.equals(lib.e164(n, country))) continue;
                // Android also accepts a 0 that does not belong there, but then it does not know how to write the number
                String p = lib.pretty(n, country);
                if (p != null && !p.equals(n)) return n;
            }
        }
        return null;
    }

    private static String dashes(String n, String country, Lib lib) {
        if (country.equals("IL")) {
            String abroad = n.startsWith("+972") ? "+972 " : "", d = abroad.isEmpty() ? n : "0" + n.substring(4);
            if (d.matches("0[57]\\d{8}")) d = d.substring(0, 3) + "-" + d.substring(3, 6) + "-" + d.substring(6);
            else if (d.matches("0[23489]\\d{7}")) d = d.substring(0, 2) + "-" + d.substring(2, 5) + "-" + d.substring(5);
            else d = null;
            if (d != null) return abroad.isEmpty() ? d : abroad + d.substring(1);
        }
        String p = lib.pretty(n, country);
        return p == null ? n : p;
    }

    /** how it should be written, or null when it is right as it is */
    static String fix(String number, String country, boolean prefix, int look, Lib lib) {
        String n = unmarked(number), key = key(n, country, lib);
        if (key == null) return n.equals(number) || n.isEmpty() ? null : n;
        String home = home(key, country, lib);
        // 1-800 and the like cannot be reached with the prefix of the country
        boolean onlyHome = home != null && country.equals("IL") && home.startsWith("1");
        String want = home == null || prefix && !onlyHome ? key : home;
        boolean same = want.equals(digits(n));
        if (look == AS_IT_IS && same) return n.equals(number) ? null : n;
        boolean plain = look == DIGITS || look == AS_IT_IS && n.equals(digits(n));
        String out = plain ? want : dashes(want, country, lib);
        return out.equals(number) ? null : out;
    }
}
