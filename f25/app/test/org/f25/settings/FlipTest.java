package org.f25.settings;

/** Checks FlipDetector with made-up movements. Plain Java: scripts/test_hebday.sh */
public class FlipTest {
    private static int failed;

    /** points: {ms, x, y, z}, straight lines between them, 60 ms apart, with a little shaking */
    private static String run(double[]... p) {
        FlipDetector d = new FlipDetector();
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (int i = 0; i + 1 < p.length; i++) {
            for (double t = p[i][0]; t < p[i + 1][0]; t += 60) {
                double k = (t - p[i][0]) / (p[i + 1][0] - p[i][0]), shake = (n++ % 2 == 0 ? 0.4 : -0.4);
                int r = d.sample((long) t, p[i][1] + (p[i + 1][1] - p[i][1]) * k + shake,
                        p[i][2] + (p[i + 1][2] - p[i][2]) * k - shake, p[i][3] + (p[i + 1][3] - p[i][3]) * k + shake);
                if (r == FlipDetector.FLIPPED) out.append("flip ");
                if (r == FlipDetector.LIFTED) out.append("lift ");
            }
        }
        return out.toString().trim();
    }

    private static void check(String what, String want, double[]... p) {
        String got = run(p);
        if (got.equals(want)) return;
        failed++;
        System.out.println("FAILED " + what + ": '" + got + "', expected '" + want + "'");
    }

    private static double[] p(double ms, double x, double y, double z) {
        return new double[]{ms, x, y, z};
    }

    public static void main(String[] a) {
        check("lies on its back", "", p(0, 0, 0, 9.8), p(30000, 0, 0, 9.8));
        check("lies on its face", "", p(0, 0, 0, -9.8), p(30000, 0, 0, -9.8));
        check("back to face over the side", "lift flip", p(0, 0, 0, 9.8), p(2000, 0, 0, 9.8), p(2400, 9.8, 0, 0),
                p(2800, 0, 0, -9.8), p(4000, 0, 0, -9.8));
        check("face, lifted, down on its face again", "lift flip", p(0, 0, 0, -9.8), p(2000, 0, 0, -9.8), p(2500, 0, 7, 7),
                p(4000, 0, 7, 7), p(4600, 0, 0, -9.8), p(6000, 0, 0, -9.8));
        check("picked up and looked at", "lift", p(0, 0, 0, 9.8), p(2000, 0, 0, 9.8), p(2600, 0, 7, 7), p(9000, 0, 7, 7));
        check("in a pocket, walking", "", p(0, 1, -9.5, 1), p(500, 2, -9.3, -1), p(1000, 0, -9.7, 1), p(1500, 1, -9.5, 0));
        check("face down for a moment only", "lift", p(0, 0, 0, 9.8), p(1000, 0, 0, 9.8), p(1400, 0, 9.8, 0),
                p(1600, 0, 0, -9.8), p(1700, 0, 9.8, 0), p(3000, 0, 9.8, 0));
        if (failed > 0) System.exit(1);
        System.out.println("ok: turning over and picking up");
    }
}
