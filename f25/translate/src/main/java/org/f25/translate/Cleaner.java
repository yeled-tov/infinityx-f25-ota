package org.f25.translate;

import android.graphics.Rect;

import java.util.Arrays;
import java.util.List;

/**
 * Takes the letters out of the picture of the screen, and only them: every pixel that is not part of a letter stays as it
 * is, and what was behind the letters is completed from what is around them. So there is no box behind the translation,
 * whether the background is one colour, a gradient or a photo.
 */
final class Cleaner {
    private static final int FAR = 40;       // difference (red + green + blue) of a letter from what is behind it
    private static final int NEAR = 12;      // even the faint edge of a letter is that different

    final int w, h;
    final int[] px;                          // the picture
    final int[] out;                         // the picture without the letters
    private final byte[] mask;               // 1 = to be completed

    Cleaner(int[] px, int w, int h) {
        this.px = px;
        this.w = w;
        this.h = h;
        out = px.clone();
        mask = new byte[w * h];
    }

    static int distance(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    /** the colour there; outside the picture, its edge */
    int at(int x, int y) {
        return px[Math.max(0, Math.min(h - 1, y)) * w + Math.max(0, Math.min(w - 1, x))];
    }

    private int at(Para.Line l, float u, float v) {
        return at(Math.round(l.x + u * l.cos - v * l.sin), Math.round(l.y + u * l.sin + v * l.cos));
    }

    // ---------------------------------------------------------------- one line of text

    /** finds the letters of a line and their colour */
    void look(Para.Line l) {
        scan(l, false);
        if (l.busy || l.fore == 0) return;
        float before = ends(l, -1), after = ends(l, 1);   // the text reader sometimes loses the first or the last letter
        if (before == 0 && after == 0) return;
        l.x -= before * l.cos;
        l.y -= before * l.sin;
        l.w += before + after;
        scan(l, false);
    }

    /** marks the letters of a line to be taken out */
    void erase(Para.Line l) {
        scan(l, true);
    }

    /** how far letters go on beyond the end of the line: near, narrow and of the same colour */
    private float ends(Para.Line l, int side) {
        int found = 0, gap = 0, most = Math.round(l.h * 1.1f), wide = Math.max(2, Math.round(l.h * 0.36f));
        int back = at(l, side < 0 ? -2 : l.w + 2, -2);
        for (int i = 1; i <= most; i++) {
            float u = side < 0 ? -i : l.w - 1 + i;
            boolean letter = false;
            for (int v = 0; v < l.h && !letter; v++) {
                int c = at(l, u, v), near = distance(c, l.fore);
                letter = near < 90 && near * 2 < distance(c, back);
            }
            if (letter) {
                found = i;
                gap = 0;
            } else if (++gap > wide) {
                return found;
            }
        }
        return found > most - wide ? 0 : found;           // it goes on: not a letter
    }

    private void scan(Para.Line l, boolean erase) {
        // on a picture nothing looks for a lost last letter (ends), so more is taken out there
        int mu = Math.max(2, Math.round(l.h * (erase && l.busy ? 0.38f : 0.2f))), mv = Math.max(2, Math.round(l.h * 0.22f));
        int cols = Math.round(l.w) + 2 * mu, rows = Math.round(l.h) + 2 * mv;
        int[] c = new int[cols * rows];
        for (int j = 0; j < rows; j++) for (int i = 0; i < cols; i++) c[j * cols + i] = at(l, i - mu, j - mv);
        // what is behind: above and below the letters, at several places along the line
        int tile = Math.max(10, Math.round(l.h * 1.2f)), n = Math.max(1, (cols + tile / 2) / tile);
        int[] up = new int[n], down = new int[n];
        for (int t = 0; t < n; t++) {
            int from = t * cols / n, to = (t + 1) * cols / n;
            up[t] = most(c, cols, from, to, 0, mv + 1);
            down[t] = most(c, cols, from, to, rows - mv - 1, rows);
            if (distance(up[t], down[t]) > 48) {          // an edge passes there: the side that is also between the letters
                int a = count(c, cols, from, to, mv, rows - mv, up[t]), b = count(c, cols, from, to, mv, rows - mv, down[t]);
                if (a > b) down[t] = up[t];
                else up[t] = down[t];
            }
        }
        steady(up);
        steady(down);
        int[] far = new int[cols * rows];
        int ink = 0, inside = 0;
        for (int i = 0; i < cols; i++) {
            float p = (i + 0.5f) * n / cols - 0.5f;
            int t = Math.max(0, Math.min(n - 1, (int) Math.floor(p))), s = Math.min(n - 1, t + 1);
            float f = Math.max(0, Math.min(1, p - t));
            int a = mix(up[t], up[s], f), b = mix(down[t], down[s], f);
            for (int j = 0; j < rows; j++) {
                int k = j * cols + i;
                far[k] = distance(c[k], a == b ? a : mix(a, b, (float) j / rows));
                if (j >= mv && j < rows - mv && i >= mu && i < cols - mu) {
                    inside++;
                    if (far[k] > FAR) ink++;
                }
            }
        }
        if (!erase) {
            l.busy = ink > inside * 0.62f;
            l.fore = letters(c, far, cols, rows, mu, mv);
            bounds(l, c, far, cols, rows, mu, mv);
            return;
        }

        // the frame of a button or a line between two items is not a letter: stop there
        int top = 0, bottom = rows, left = 0, right = cols;
        for (int j = mv - 1; j >= 0 && top == 0; j--) if (rule(c, far, cols, j, 2)) top = j + 1;
        for (int j = rows - mv; j < rows && bottom == rows; j++) if (rule(c, far, cols, j, -2)) bottom = j;
        for (int i = mu - 1; i >= 0 && left == 0; i--) if (post(c, far, cols, rows, i, 2)) left = i + 1;
        for (int i = cols - mu; i < cols && right == cols; i++) if (post(c, far, cols, rows, i, -2)) right = i;
        int grow = l.straight() ? 1 : 2;
        for (int j = top; j < bottom; j++) {
            for (int i = left; i < right; i++) {
                if (!l.busy && far[j * cols + i] <= NEAR) continue;
                int x = Math.round(l.x + (i - mu) * l.cos - (j - mv) * l.sin);
                int y = Math.round(l.y + (i - mu) * l.sin + (j - mv) * l.cos);
                for (int b = Math.max(0, y - grow); b <= Math.min(h - 1, y + grow); b++) {
                    for (int a = Math.max(0, x - grow); a <= Math.min(w - 1, x + grow); a++) mask[b * w + a] = 1;
                }
            }
        }
        if (l.straight()) {                               // growing must not eat into that frame
            keep(Math.round(l.x) - mu, Math.round(l.y) - mv, cols, top, -1);
            keep(Math.round(l.x) - mu, Math.round(l.y) - mv, cols, bottom, 1);
        }
    }

    /** gives back the row of a frame that the mask touched */
    private void keep(int x0, int y0, int cols, int edge, int side) {
        int y = side < 0 ? y0 + edge - 1 : y0 + edge;
        if (side < 0 && edge == 0 || y < 0 || y >= h) return;
        for (int x = Math.max(0, x0 - 1); x < Math.min(w, x0 + cols + 1); x++) mask[y * w + x] = 0;
    }

    /** a row all along the line that is unlike what is behind the letters, and begins at once: a colour that changes slowly
     *  is a picture and not a frame. "in" is the way to the letters. */
    private static boolean rule(int[] c, int[] far, int cols, int j, int in) {
        int k = 0, step = 0;
        for (int i = 0; i < cols; i++) {
            if (far[j * cols + i] > NEAR) k++;
            if (distance(c[j * cols + i], c[(j + in) * cols + i]) > NEAR) step++;
        }
        return k == cols && step > cols * 0.6f;           // an underline ends with the letters, a frame goes on
    }

    private static boolean post(int[] c, int[] far, int cols, int rows, int i, int in) {
        int k = 0, step = 0;
        for (int j = 0; j < rows; j++) {
            if (far[j * cols + i] > NEAR) k++;
            if (distance(c[j * cols + i], c[j * cols + i + in]) > NEAR) step++;
        }
        return k > rows * 0.95f && step > rows * 0.6f;
    }

    /** the commonest colour in a part of the line */
    private static int most(int[] c, int cols, int from, int to, int top, int bottom) {
        int[] v = new int[(to - from) * (bottom - top)];
        int n = 0;
        for (int j = top; j < bottom; j++) for (int i = from; i < to; i++) v[n++] = c[j * cols + i];
        return most(v, n);
    }

    static int most(int[] v, int n) {
        int best = 0, back = n > 0 ? v[0] : 0;
        for (int i = 0; i < n; i++) {
            int k = 0;
            for (int j = 0; j < n; j++) if (distance(v[i], v[j]) <= 6) k++;
            if (k > best) {
                best = k;
                back = v[i];
                if (k > n / 2) break;
            }
        }
        // one colour of the group if it leads there, else their average (a gradient)
        int same = 0, r = 0, g = 0, b = 0, m = 0;
        for (int i = 0; i < n; i++) {
            if (v[i] == back) same++;
            if (distance(v[i], back) > 6) continue;
            m++;
            r += v[i] >> 16 & 255;
            g += v[i] >> 8 & 255;
            b += v[i] & 255;
        }
        return same * 2 > m || m == 0 ? back : 0xFF000000 | r / m << 16 | g / m << 8 | b / m;
    }

    private static int count(int[] c, int cols, int from, int to, int top, int bottom, int colour) {
        int k = 0;
        for (int j = top; j < bottom; j++) for (int i = from; i < to; i++) if (distance(c[j * cols + i], colour) <= 24) k++;
        return k;
    }

    /** one place along the line that is unlike both its neighbours, which are alike, was something else */
    private static void steady(int[] t) {
        for (int i = 0; i < t.length; i++) {
            int a = i > 0 ? t[i - 1] : t.length > 2 ? t[2] : t[i], b = i < t.length - 1 ? t[i + 1] : t.length > 2 ? t[i - 2] : t[i];
            if (distance(a, b) < 40 && distance(t[i], a) > 60 && distance(t[i], b) > 60) t[i] = mix(a, b, 0.5f);
        }
    }

    static int mix(int a, int b, float f) {
        int q = Math.round(f * 256);
        int r = (a >> 16 & 255) * (256 - q) + (b >> 16 & 255) * q >> 8, g = (a >> 8 & 255) * (256 - q) + (b >> 8 & 255) * q >> 8;
        return 0xFF000000 | r << 16 | g << 8 | (a & 255) * (256 - q) + (b & 255) * q >> 8;
    }

    /** the colour of the letters: common, and far from what is behind them */
    private static int letters(int[] c, int[] far, int cols, int rows, int mu, int mv) {
        double[] score = new double[4096];
        for (int j = mv; j < rows - mv; j++) {
            for (int i = mu; i < cols - mu; i++) {
                int k = j * cols + i;
                if (far[k] > FAR) score[key(c[k])] += (double) far[k] * far[k];
            }
        }
        int best = -1;
        for (int i = 0; i < 4096; i++) if (score[i] > 0 && (best < 0 || score[i] > score[best])) best = i;
        if (best < 0) return 0;
        long r = 0, g = 0, b = 0, m = 0;
        for (int j = mv; j < rows - mv; j++) {
            for (int i = mu; i < cols - mu; i++) {
                int k = j * cols + i;
                if (far[k] <= FAR || key(c[k]) != best) continue;
                r += c[k] >> 16 & 255;
                g += c[k] >> 8 & 255;
                b += c[k] & 255;
                m++;
            }
        }
        return 0xFF000000 | (int) (r / m) << 16 | (int) (g / m) << 8 | (int) (b / m);
    }

    private static int key(int c) {
        return (c >> 20 & 15) << 8 | (c >> 12 & 15) << 4 | c >> 4 & 15;
    }

    /** where exactly the letters are, and how much of the place they fill */
    private static void bounds(Para.Line l, int[] c, int[] far, int cols, int rows, int mu, int mv) {
        int a = cols, b = rows, x = -1, y = -1, slack = Math.max(1, mv / 2);
        double sum = 0;
        for (int j = mv - slack; j < rows - mv + slack; j++) {
            for (int i = mu - slack < 0 ? 0 : mu - slack; i < Math.min(cols, cols - mu + slack); i++) {
                int k = j * cols + i, near = distance(c[k], l.fore);
                if (far[k] <= NEAR || near > 2 * far[k] && far[k] < FAR) continue;
                double part = (double) far[k] / Math.max(1, far[k] + near);
                if (j >= mv && j < rows - mv) sum += part;
                if (part < 0.4) continue;
                a = Math.min(a, i);
                x = Math.max(x, i);
                b = Math.min(b, j);
                y = Math.max(y, j);
            }
        }
        l.cover = (float) (sum / Math.max(1, l.w * l.h));
        if (x < 0 || l.fore == 0 || l.busy) return;
        l.left = a - mu;
        l.right = x + 1 - mu;
        l.top = b - mv;
        l.bottom = y + 1 - mv;
        if (l.right - l.left < l.w * 0.6f || l.bottom - l.top < l.h * 0.45f) {      // not believable
            l.left = l.top = 0;
            l.right = l.w;
            l.bottom = l.h;
        }
    }

    // ---------------------------------------------------------------- completing the picture

    /** fills everything that was marked, from coarse to fine, and then smooths it into what is around it */
    void fill() {
        int levels = 1;
        while (w >> levels > 1 || h >> levels > 1) levels++;
        float[][] v = new float[levels + 1][];
        int[] lw = new int[levels + 1], lh = new int[levels + 1];
        lw[0] = w;
        lh[0] = h;
        v[0] = new float[w * h * 4];
        for (int i = 0; i < w * h; i++) {
            if (mask[i] != 0) continue;
            v[0][i * 4] = px[i] >> 16 & 255;
            v[0][i * 4 + 1] = px[i] >> 8 & 255;
            v[0][i * 4 + 2] = px[i] & 255;
            v[0][i * 4 + 3] = 1;
        }
        for (int s = 1; s <= levels; s++) {
            int pw = lw[s - 1], ph = lh[s - 1], cw = lw[s] = (pw + 1) / 2, ch = lh[s] = (ph + 1) / 2;
            float[] p = v[s - 1], q = v[s] = new float[cw * ch * 4];
            for (int y = 0; y < ph; y++) {
                for (int x = 0; x < pw; x++) {
                    int a = (y * pw + x) * 4, b = (y / 2 * cw + x / 2) * 4;
                    float m = p[a + 3];
                    if (m == 0) continue;
                    q[b] += p[a] * m;
                    q[b + 1] += p[a + 1] * m;
                    q[b + 2] += p[a + 2] * m;
                    q[b + 3] += m;
                }
            }
            for (int i = 0; i < cw * ch * 4; i += 4) {
                if (q[i + 3] == 0) continue;
                q[i] /= q[i + 3];
                q[i + 1] /= q[i + 3];
                q[i + 2] /= q[i + 3];
                q[i + 3] = 1;
            }
        }
        for (int s = levels - 1; s >= 0; s--) {
            int cw = lw[s], ch = lh[s], pw = lw[s + 1], ph = lh[s + 1];
            float[] p = v[s + 1], q = v[s];
            for (int y = 0; y < ch; y++) {
                for (int x = 0; x < cw; x++) {
                    int a = (y * cw + x) * 4;
                    if (q[a + 3] != 0) continue;
                    int x0 = x / 2, y0 = y / 2;
                    int x1 = Math.max(0, Math.min(pw - 1, x0 + ((x & 1) == 0 ? -1 : 1)));
                    int y1 = Math.max(0, Math.min(ph - 1, y0 + ((y & 1) == 0 ? -1 : 1)));
                    for (int k = 0; k < 3; k++) {
                        q[a + k] = (9 * p[(y0 * pw + x0) * 4 + k] + 3 * p[(y0 * pw + x1) * 4 + k]
                                + 3 * p[(y1 * pw + x0) * 4 + k] + p[(y1 * pw + x1) * 4 + k]) / 16;
                    }
                    q[a + 3] = 1;
                }
            }
        }
        int[] todo = new int[w * h];
        int n = 0;
        for (int i = 0; i < w * h; i++) if (mask[i] != 0) todo[n++] = i;
        float[] z = v[0];
        for (int pass = 0; pass < 24; pass++) {
            for (int t = 0; t < n; t++) {
                int i = todo[(pass & 1) == 0 ? t : n - 1 - t], x = i % w, y = i / w;
                int a = (x > 0 ? i - 1 : i) * 4, b = (x < w - 1 ? i + 1 : i) * 4, c = (y > 0 ? i - w : i) * 4, d = (y < h - 1 ? i + w : i) * 4;
                for (int k = 0; k < 3; k++) z[i * 4 + k] = (z[a + k] + z[b + k] + z[c + k] + z[d + k]) / 4;
            }
        }
        for (int t = 0; t < n; t++) {
            int i = todo[t];
            out[i] = 0xFF000000 | Math.round(z[i * 4]) << 16 | Math.round(z[i * 4 + 1]) << 8 | Math.round(z[i * 4 + 2]);
        }
    }

    // ---------------------------------------------------------------- text of an app, where the lines are not known

    /** the lines of letters inside a view */
    static void rows(Cleaner c, Rect r, List<Rect> found) {
        int cols = r.width(), rows = r.height();
        if (cols < 4 || rows < 4) return;
        int[] v = new int[(cols / 3 + 1) * (rows / 3 + 1)];
        int n = 0;
        for (int y = r.top; y < r.bottom; y += 3) for (int x = r.left; x < r.right; x += 3) v[n++] = c.at(x, y);
        int step = Math.max(1, n / 1500), m = 0;
        for (int i = 0; i < n; i += step) v[m++] = v[i];
        int back = most(v, m), from = -1, gap = 0;
        for (int y = r.top; y <= r.bottom; y++) {
            int ink = 0;
            if (y < r.bottom) for (int x = r.left; x < r.right; x++) if (distance(c.at(x, y), back) > FAR) ink++;
            boolean letters = ink > 0 && ink < cols * 0.9f;
            if (letters) {
                if (from < 0) from = y;
                gap = 0;
            } else if (from >= 0 && (++gap > 2 || y == r.bottom)) {
                int to = y - gap + 1;
                if (to - from >= 5) {
                    int a = r.right, b = r.left;
                    for (int j = from; j < to; j++) {
                        for (int x = r.left; x < r.right; x++) {
                            if (distance(c.at(x, j), back) <= FAR) continue;
                            a = Math.min(a, x);
                            b = Math.max(b, x);
                        }
                    }
                    found.add(new Rect(a, from, b + 1, to));
                }
                from = -1;
            }
        }
    }

    boolean masked(int i) {
        return mask[i] != 0;
    }

    static float median(float[] v) {
        if (v.length == 0) return 0;
        float[] s = v.clone();
        Arrays.sort(s);
        return s[s.length / 2];
    }
}
