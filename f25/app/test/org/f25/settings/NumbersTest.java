package org.f25.settings;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;

/** The numbers of contacts, with the library that is inside Android, called as android.telephony.PhoneNumberUtils does. */
public final class NumbersTest {
    private static int bad;

    private static final Numbers.Lib LIB = new Numbers.Lib() {
        final PhoneNumberUtil u = PhoneNumberUtil.getInstance();

        @Override
        public String e164(String n, String country) {
            try {
                PhoneNumber p = u.parse(n, country);
                return u.isValidNumber(p) ? u.format(p, PhoneNumberUtil.PhoneNumberFormat.E164) : null;
            } catch (NumberParseException e) {
                return null;
            }
        }

        @Override
        public String pretty(String n, String country) {
            try {
                return u.formatInOriginalFormat(u.parseAndKeepRawInput(n, country), country);
            } catch (NumberParseException e) {
                return null;
            }
        }
    };

    private static void is(String in, String country, boolean prefix, int look, String want) {
        String got = Numbers.fix(in, country, prefix, look, LIB);
        boolean ok = want == null ? got == null : want.equals(got);
        System.out.println((ok ? "ok   " : "BAD  ") + in + " " + country + (prefix ? " with" : " without") + " look " + look + ": " + got + (ok ? "" : ", not " + want));
        if (!ok) bad++;
        // what was fixed once is right
        if (got != null && Numbers.fix(got, country, prefix, look, LIB) != null) {
            System.out.println("BAD  " + got + " is changed again to " + Numbers.fix(got, country, prefix, look, LIB));
            bad++;
        }
    }

    public static void main(String[] a) {
        int as = Numbers.AS_IT_IS, da = Numbers.DASHES, di = Numbers.DIGITS;
        is("+972501234567", "IL", false, as, "0501234567");
        is("+972-50-123-4567", "IL", false, as, "050-123-4567");
        is("+972 50-123-4567", "IL", false, di, "0501234567");
        is("972501234567", "IL", false, as, "0501234567");
        is("+9720501234567", "IL", false, as, "0501234567");
        is("00972501234567", "IL", false, as, "0501234567");
        is("501234567", "IL", false, as, "0501234567");
        is("0501234567", "IL", false, as, null);
        is("050-1234567", "IL", false, as, null);
        is("050-1234567", "IL", false, da, "050-123-4567");
        is("050-1234567", "IL", false, di, "0501234567");
        is("0501234567", "IL", true, as, "+972501234567");
        is("050-1234567", "IL", true, as, "+972 50-123-4567");
        is("(02) 654-3210", "IL", true, di, "+97226543210");
        is("+97226543210", "IL", false, da, "02-654-3210");
        is("0771234567", "IL", true, as, "+972771234567");
        is("\u202A050-1234567\u202C", "IL", false, as, "050-1234567");
        is("\u200E+972 50 123 4567", "IL", false, as, "050-123-4567");
        // left alone: codes, short numbers, extensions, numbers of other countries, what is no number
        for (String s : new String[]{"*2800", "100", "144", "*#06#", "02-6543210,12", "1-700-700-700", "1800123456", "1-599-500-500", "050-12", "+12125550123", "ask Dana", "12345678901234567", ""})
            for (boolean p : new boolean[]{false, true}) is(s, "IL", p, as, null);
        is("+972-1-700-700-700", "IL", false, di, "1700700700");
        is("+1 (212) 555-0123", "IL", false, di, "+12125550123");
        is("0012125550123", "IL", false, as, "+12125550123");
        // other countries
        is("+12125550123", "US", false, da, "(212) 555-0123");
        is("212-555-0123", "US", true, di, "+12125550123");
        is("+442079460123", "GB", false, as, "02079460123");
        is("020 7946 0123", "GB", true, di, "+442079460123");
        is("+972501234567", "GB", false, as, null);
        is("+33612345678", "FR", false, da, "06 12 34 56 78");
        if (!"+972501234567".equals(Numbers.key("050-123 4567", "IL", LIB))) { System.out.println("BAD  key"); bad++; }
        if (bad > 0) { System.out.println(bad + " wrong"); System.exit(1); }
    }
}
