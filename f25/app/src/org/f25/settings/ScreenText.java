package org.f25.settings;

import android.app.assist.AssistStructure;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The texts an app shows, with their places on the screen, out of what Android collects for the assistant. */
final class ScreenText {
    static final class Block {
        final String text;
        final Rect view;                 // the view it is in
        Rect ink;                        // the letters themselves, as found in the picture
        float size;                      // of the letters, in pixels; 0 = not told
        int back = Color.WHITE, fore = Color.BLACK;
        int boxLeft, boxRight;           // room taken by a radio button, a checkbox or a switch in the same view
        String out;                      // the translation

        Block(String text, Rect view, float size) {
            this.text = text;
            this.view = view;
            this.size = size;
        }
    }

    private ScreenText() {
    }

    static List<Block> of(List<AssistStructure> all, Bitmap shot, int box) {
        List<Block> out = new ArrayList<>();
        Rect screen = new Rect(0, 0, shot.getWidth(), shot.getHeight());
        for (AssistStructure s : all) {
            for (int i = 0; i < s.getWindowNodeCount(); i++) {
                AssistStructure.WindowNode w = s.getWindowNodeAt(i);
                walk(w.getRootViewNode(), w.getLeft(), w.getTop(), screen, out, box, 0);
            }
        }
        for (Block b : out) look(b, shot);
        return out;
    }

    /** true if this view or one inside it has a text of its own */
    private static boolean walk(AssistStructure.ViewNode n, int x, int y, Rect screen, List<Block> out, int box, int depth) {
        if (n == null || depth > 200 || n.getVisibility() != View.VISIBLE || n.getAlpha() == 0) return false;
        x += n.getLeft();
        y += n.getTop();
        boolean inside = false;
        for (int i = 0; i < n.getChildCount(); i++) {
            inside |= walk(n.getChildAt(i), x - n.getScrollX(), y - n.getScrollY(), screen, out, box, depth + 1);
        }
        CharSequence t = n.getText();
        if (inside || t == null || t.toString().trim().isEmpty()) return inside;
        Rect r = new Rect(x, y, x + n.getWidth(), y + n.getHeight());
        if (r.width() < 4 || r.height() < 4 || !r.intersect(screen)) return false;
        for (Block b : out) if (b.view.equals(r) && b.text.contentEquals(t)) return true;
        Block b = new Block(t.toString().trim(), r, n.getTextSize());
        String kind = String.valueOf(n.getClassName());
        if (r.width() > 3 * box && (kind.endsWith("RadioButton") || kind.endsWith("CheckBox") || kind.endsWith("Switch"))) {
            boolean first = !kind.endsWith("Switch");                    // where a line begins, a switch where it ends
            boolean rtl = hebrew(b.text) > foreign(b.text);
            if (first == rtl) b.boxRight = kind.endsWith("Switch") ? box * 2 : box;
            else b.boxLeft = kind.endsWith("Switch") ? box * 2 : box;
        }
        out.add(b);
        return true;
    }

    /** the background and letter colours, and where in the view the letters are */
    static void look(Block b, Bitmap shot) {
        Rect r = b.view;
        int w = r.width(), h = r.height();
        int[] px = new int[w * h];
        shot.getPixels(px, 0, w, r.left, r.top, w, h);
        Map<Integer, int[]> seen = new HashMap<>();                       // similar colours: {count, red, green, blue}
        for (int y = 0; y < h; y++) {
            for (int x = b.boxLeft; x < w - b.boxRight; x++) {
                int c = px[y * w + x], key = c & 0xF8F8F8;
                int[] n = seen.get(key);
                if (n == null) seen.put(key, n = new int[4]);
                n[0]++;
                n[1] += Color.red(c);
                n[2] += Color.green(c);
                n[3] += Color.blue(c);
            }
        }
        int back = 0, most = 0;
        for (int[] n : seen.values()) {
            if (n[0] > most) {
                most = n[0];
                back = Color.rgb(n[1] / n[0], n[2] / n[0], n[3] / n[0]);
            }
        }
        int fore = back, best = 0;
        for (int[] n : seen.values()) {                                   // far from the background, and not just one spot
            int c = Color.rgb(n[1] / n[0], n[2] / n[0], n[3] / n[0]), score = distance(c, back) * Math.min(20, n[0]);
            if (score > best) {
                best = score;
                fore = c;
            }
        }
        b.back = back;
        b.fore = distance(fore, back) >= 60 ? fore : luminance(back) > 128 ? Color.BLACK : Color.WHITE;
        int left = w, top = h, right = -1, bottom = -1;
        for (int y = 0; y < h; y++) {
            for (int x = b.boxLeft; x < w - b.boxRight; x++) {            // nearer to the letters than to what is behind them
                int c = px[y * w + x];
                if (distance(c, back) < 60 || distance(c, fore) > distance(c, back)) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        b.ink = right < 0 ? new Rect(r) : new Rect(r.left + left, r.top + top, r.left + right + 1, r.top + bottom + 1);
    }

    private static int distance(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
    }

    private static int luminance(int c) {
        return (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10;
    }

    // ---------------------------------------------------------------- languages

    static int hebrew(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) >= '\u05d0' && s.charAt(i) <= '\u05ea') n++;
        return n;
    }

    static int foreign(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
        return n - hebrew(s);
    }

    /** worth translating into Hebrew, or out of it */
    static boolean wanted(String s, boolean intoHebrew) {
        int h = hebrew(s), f = foreign(s);
        if (intoHebrew) return f > 1 && f > h && !s.matches("(?s)\\s*(https?://|www\\.)?[\\w.@/:%+-]+\\.[a-z]{2,}[\\w./?=&%-]*\\s*");
        return h > 1 && h > f;
    }
}
