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
        String out;                      // the translation

        Block(String text, Rect view, float size) {
            this.text = text;
            this.view = view;
            this.size = size;
        }
    }

    private ScreenText() {
    }

    static List<Block> of(List<AssistStructure> all, Bitmap shot) {
        List<Block> out = new ArrayList<>();
        Rect screen = new Rect(0, 0, shot.getWidth(), shot.getHeight());
        for (AssistStructure s : all) {
            for (int i = 0; i < s.getWindowNodeCount(); i++) {
                AssistStructure.WindowNode w = s.getWindowNodeAt(i);
                walk(w.getRootViewNode(), w.getLeft(), w.getTop(), screen, out, 0);
            }
        }
        for (Block b : out) look(b, shot);
        return out;
    }

    /** true if this view or one inside it has a text of its own */
    private static boolean walk(AssistStructure.ViewNode n, int x, int y, Rect screen, List<Block> out, int depth) {
        if (n == null || depth > 200 || n.getVisibility() != View.VISIBLE || n.getAlpha() == 0) return false;
        x += n.getLeft();
        y += n.getTop();
        boolean inside = false;
        for (int i = 0; i < n.getChildCount(); i++) {
            inside |= walk(n.getChildAt(i), x - n.getScrollX(), y - n.getScrollY(), screen, out, depth + 1);
        }
        CharSequence t = n.getText();
        if (inside || t == null || t.toString().trim().isEmpty()) return inside;
        Rect r = new Rect(x, y, x + n.getWidth(), y + n.getHeight());
        if (r.width() < 4 || r.height() < 4 || !r.intersect(screen)) return false;
        for (Block b : out) if (b.view.equals(r) && b.text.contentEquals(t)) return true;
        out.add(new Block(t.toString().trim(), r, n.getTextSize()));
        return true;
    }

    /** the background and letter colours, and where in the view the letters are */
    private static void look(Block b, Bitmap shot) {
        Rect r = b.view;
        int w = r.width(), h = r.height();
        int[] px = new int[w * h];
        shot.getPixels(px, 0, w, r.left, r.top, w, h);
        Map<Integer, Integer> seen = new HashMap<>();
        int step = Math.max(1, px.length / 20000);
        for (int i = 0; i < px.length; i += step) {
            int key = px[i] & 0xF8F8F8;
            Integer n = seen.get(key);
            seen.put(key, n == null ? 1 : n + 1);
        }
        int back = 0, most = 0;
        for (Map.Entry<Integer, Integer> e : seen.entrySet()) {
            if (e.getValue() > most) {
                most = e.getValue();
                back = e.getKey();
            }
        }
        int fore = back, best = 0;
        for (Map.Entry<Integer, Integer> e : seen.entrySet()) {           // far from the background, and not just one spot
            int score = distance(e.getKey(), back) * Math.min(20, e.getValue());
            if (score > best) {
                best = score;
                fore = e.getKey();
            }
        }
        if (distance(fore, back) < 60) fore = luminance(back) > 128 ? 0 : 0xFFFFFF;
        b.back = 0xFF000000 | back | (back >> 5 & 0x070707);
        b.fore = 0xFF000000 | fore | (fore >> 5 & 0x070707);
        int left = w, top = h, right = -1, bottom = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (distance(px[y * w + x], back) < 90) continue;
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
