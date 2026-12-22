package org.f25.settings;

/**
 * Sunset at one place: the sun's upper edge on a sea-level horizon with normal refraction (90.833 degrees), by NOAA's
 * solar equations (Meeus). Good to well under a minute at the latitudes of HebrewDay's cities. The same equations give
 * every other moment the sun passes a height, morning or evening (Zmanim). No Android classes in here, so that
 * f25/app/test can check it.
 */
final class Sunset {
    private static final long DAY = 86400000L, MINUTE = 60000L;
    static final double HORIZON = 90.833;
    private final double lat, lon;

    Sunset(double lat, double lon) {
        this.lat = lat;
        this.lon = lon;
    }

    private static double sin(double deg) {
        return Math.sin(Math.toRadians(deg));
    }

    private static double cos(double deg) {
        return Math.cos(Math.toRadians(deg));
    }

    /** the moment of sunset on a civil date of that place, to the nearest minute like printed calendars; -1 if the sun does not set */
    long on(int year, int month, int day) {
        long at = at(year, month, day, HORIZON, true);
        return at < 0 ? -1 : Math.floorDiv(at + MINUTE / 2, MINUTE) * MINUTE;
    }

    /** when the sun's centre is that many degrees from straight up, before or after noon; -1 if it never is that day */
    long at(int year, int month, int day, double zenith, boolean evening) {
        java.util.Calendar utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        utc.clear();
        utc.set(year, month - 1, day);
        long midnight = utc.getTimeInMillis();
        double minutes = (evening ? 1080 : 360) - 4 * lon;    // first guess, 18:00 or 6:00 by the sun
        for (int i = 0; i < 3; i++) {
            double t = ((midnight + minutes * MINUTE) / DAY + 2440587.5 - 2451545.0) / 36525;   // Julian centuries
            double l0 = 280.46646 + t * (36000.76983 + 0.0003032 * t);                          // mean longitude
            double m = 357.52911 + t * (35999.05029 - 0.0001537 * t);                           // mean anomaly
            double e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t);                      // eccentricity
            double centre = sin(m) * (1.914602 - t * (0.004817 + 0.000014 * t))
                    + sin(2 * m) * (0.019993 - 0.000101 * t) + sin(3 * m) * 0.000289;
            double omega = 125.04 - 1934.136 * t;
            double lambda = l0 + centre - 0.00569 - 0.00478 * sin(omega);                       // apparent longitude
            double tilt = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60
                    + 0.00256 * cos(omega);
            double decl = Math.toDegrees(Math.asin(sin(tilt) * sin(lambda)));
            double y = Math.pow(Math.tan(Math.toRadians(tilt / 2)), 2);
            double equation = 4 * Math.toDegrees(y * sin(2 * l0) - 2 * e * sin(m) + 4 * e * y * sin(m) * cos(2 * l0)
                    - 0.5 * y * y * sin(4 * l0) - 1.25 * e * e * sin(2 * m));                   // minutes
            double cosHour = cos(zenith) / (cos(lat) * cos(decl))
                    - Math.tan(Math.toRadians(lat)) * Math.tan(Math.toRadians(decl));
            if (cosHour < -1 || cosHour > 1) return -1;
            double angle = Math.toDegrees(Math.acos(cosHour));
            minutes = 720 + 4 * ((evening ? angle : -angle) - lon) - equation;
        }
        return midnight + Math.round(minutes * MINUTE);
    }
}
