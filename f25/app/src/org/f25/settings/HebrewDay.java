package org.f25.settings;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * When the Hebrew date changes: at midnight (default), or at sunset in a city the user picks. A city and not the
 * phone's location: across Israel the difference is a few minutes, and this way nothing asks for the location.
 */
final class HebrewDay {
    /** same order as the string array hebday_cities */
    private static final Object[][] CITIES = {
            {"jerusalem", 31.778, 35.235}, {"ofakim", 31.314, 34.620}, {"eilat", 29.558, 34.952},
            {"elad", 32.052, 34.951}, {"ashdod", 31.804, 34.655}, {"ashkelon", 31.669, 34.571},
            {"beer_sheva", 31.252, 34.791}, {"beit_shemesh", 31.747, 34.988}, {"beitar_illit", 31.698, 35.116},
            {"bnei_brak", 32.084, 34.834}, {"haifa", 32.794, 34.990}, {"tiberias", 32.794, 35.531},
            {"modiin_illit", 31.933, 35.042}, {"netivot", 31.422, 34.588}, {"netanya", 32.329, 34.857},
            {"petah_tikva", 32.084, 34.888}, {"safed", 32.966, 35.496}, {"rehovot", 31.894, 34.811},
            {"tel_aviv", 32.080, 34.780}, {"uman", 48.748, 30.222}, {"antwerp", 51.219, 4.402},
            {"london", 51.507, -0.128}, {"new_york", 40.713, -74.006}, {"paris", 48.857, 2.352}};

    private HebrewDay() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("hebday", Context.MODE_PRIVATE);
    }

    static boolean atSunset(Context c) {
        return prefs(c).getBoolean("sunset", false);
    }

    static int city(Context c) {
        String id = prefs(c).getString("city", "");
        for (int i = 0; i < CITIES.length; i++) if (CITIES[i][0].equals(id)) return i;
        return 0;
    }

    static String[] cityNames(Context c) {
        return c.getResources().getStringArray(R.array.hebday_cities);
    }

    /** Saves the choice and shows it everywhere: the home and lock screen lines, the widgets, and Shabbat mode. */
    static boolean set(Context c, boolean sunset, int city) {
        prefs(c).edit().putBoolean("sunset", sunset).putString("city", (String) CITIES[city][0]).commit();
        ClockWidget.dayRuleChanged(c);
        ZmanimWidget.update(c);
        Modes.evaluate(c);
        return HebDateReceiver.publish(c);
    }

    /** where the sunset counts, or null: the date changes at midnight */
    static Sunset place(Context c) {
        return atSunset(c) ? sunset(c) : null;
    }

    /** the last cities of the list are abroad: two days of every holiday there */
    static boolean diaspora(Context c) {
        return (Double) CITIES[city(c)][2] < 34 || (Double) CITIES[city(c)][1] > 34;
    }

    /** the usual candle lighting of the city, in minutes before sunset */
    static int candles(Context c) {
        String id = (String) CITIES[city(c)][0];
        return id.equals("jerusalem") || id.equals("petah_tikva") ? 40 : id.equals("haifa") ? 30 : diaspora(c) ? 18 : 20;
    }

    static String cityName(Context c) {
        return cityNames(c)[city(c)];
    }

    /** sunset in the chosen city, whether or not the date goes by it */
    static Sunset sunset(Context c) {
        Object[] at = CITIES[city(c)];
        return new Sunset((Double) at[1], (Double) at[2]);
    }
}
