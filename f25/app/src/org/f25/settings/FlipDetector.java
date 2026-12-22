package org.f25.settings;

/**
 * Tells from the accelerometer (m/s2, the phone's own axes) that the phone was turned onto its face, and that it was
 * picked up. A phone that already lies on its face when it starts to ring has to be lifted first. No Android classes in
 * here, so that f25/app/test can check it.
 */
final class FlipDetector {
    static final int NOTHING = 0, FLIPPED = 1, LIFTED = 2;
    private static final long HOLD = 250, SETTLE = 400;                 // ms

    private boolean seenUp, flipped, lifted;
    private long downSince = -1, first = -1;
    private double rx, ry, rz;                                           // how it lay when it started to ring

    int sample(long ms, double x, double y, double z) {
        if (first < 0) first = ms;
        if (ms - first < SETTLE) {                                       // the first ring shakes the phone: average it
            double k = rz == 0 && rx == 0 && ry == 0 ? 1 : 0.3;
            rx += (x - rx) * k;
            ry += (y - ry) * k;
            rz += (z - rz) * k;
        }
        boolean down = z < -8 && Math.abs(x) < 4 && Math.abs(y) < 4;
        if (z > -5) seenUp = true;
        if (!down) downSince = -1;
        else if (downSince < 0) downSince = ms;
        if (!flipped && seenUp && down && ms - downSince >= HOLD) {
            flipped = true;
            return FLIPPED;
        }
        if (!lifted && !flipped && ms - first >= SETTLE) {
            double dot = (x * rx + y * ry + z * rz) / (length(x, y, z) * length(rx, ry, rz) + 1e-9);
            if (dot < 0.9 && z > -5) {                                   // tilted by more than 25 degrees, not onto its face
                lifted = true;
                return LIFTED;
            }
        }
        return NOTHING;
    }

    private static double length(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }
}
