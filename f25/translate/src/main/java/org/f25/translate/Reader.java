package org.f25.translate;

import android.app.assist.AssistStructure;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.view.View;

import com.google.mlkit.vision.text.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The texts on the screen and where they are. Two sources: Google's text reader sees the picture (every app, also words
 * inside photos, but only Latin letters), and Android tells the texts of the app itself (exact words in any alphabet, but
 * only the place of the whole view). Lines come from the picture; where both know a text, the words come from the app.
 */
final class Reader {
    private static final float SURE = 0.7f;          // Hebrew read as if it were Latin letters gets 0.3 to 0.6

    static final class Told {                        // a text the app told
        final String text;
        final Rect view;

        Told(String text, Rect view) {
            this.text = text;
            this.view = view;
        }
    }

    private Reader() {
    }

    static List<Para> read(Text seen, List<AssistStructure> structures, Cleaner picture) {
        List<Told> told = new ArrayList<>();
        Rect screen = new Rect(0, 0, picture.w, picture.h);
        for (AssistStructure s : structures) {
            for (int i = 0; i < s.getWindowNodeCount(); i++) {
                AssistStructure.WindowNode w = s.getWindowNodeAt(i);
                walk(w.getRootViewNode(), w.getLeft(), w.getTop(), screen, told, 0);
            }
        }
        List<Para.Line> lines = new ArrayList<>();
        if (seen != null) for (Text.TextBlock b : seen.getTextBlocks()) for (Text.Line l : b.getLines()) line(l, lines);
        return paragraphs(lines, told, picture);
    }

    // ---------------------------------------------------------------- what the picture shows

    private static void line(Text.Line l, List<Para.Line> out) {
        List<? extends Text.Element> words = l.getElements();
        int from = 0, to = words.size() - 1, all = 0, sure = 0;
        for (Text.Element e : words) {
            all += e.getText().length();
            if (e.getConfidence() >= SURE) sure += e.getText().length();
        }
        if (sure * 2 < all || words.isEmpty() || l.getBoundingBox() == null) return;
        if (l.getConfidence() < SURE) {                             // part of it is in another alphabet
            while (from < to && words.get(from).getConfidence() < SURE) from++;
            while (to > from && words.get(to).getConfidence() < SURE) to--;
        }
        StringBuilder s = new StringBuilder();
        Rect r = null;
        for (int i = from; i <= to; i++) {
            Text.Element e = words.get(i);
            if (e.getBoundingBox() == null) continue;
            s.append(s.length() > 0 ? " " : "").append(e.getText());
            if (r == null) r = new Rect(e.getBoundingBox());
            else r.union(e.getBoundingBox());
        }
        if (r == null) return;
        Point[] p = l.getCornerPoints();
        boolean whole = from == 0 && to == words.size() - 1;
        double tilt = p == null || p.length < 4 ? 0 : Math.toDegrees(Math.atan2(p[1].y - p[0].y, p[1].x - p[0].x));
        // short straight words are often reported as turned by a degree or two
        if (Math.abs(tilt) < 4 || !whole) {
            if (Math.abs(tilt) < 4) out.add(new Para.Line(s.toString(), whole ? l.getBoundingBox() : r));
            return;
        }
        double w = Math.hypot(p[1].x - p[0].x, p[1].y - p[0].y), h = Math.hypot(p[3].x - p[0].x, p[3].y - p[0].y);
        if (w < 6 || h < 6) return;
        out.add(new Para.Line(s.toString(), p[0].x, p[0].y, (float) w, (float) h, (float) ((p[1].x - p[0].x) / w),
                (float) ((p[1].y - p[0].y) / w)));
    }

    // ---------------------------------------------------------------- what the app tells

    /** true if this view or one inside it has a text of its own */
    private static boolean walk(AssistStructure.ViewNode n, int x, int y, Rect screen, List<Told> out, int depth) {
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
        for (Told b : out) if (b.view.equals(r) && b.text.contentEquals(t)) return true;
        out.add(new Told(t.toString().trim(), r));
        return true;
    }

    // ---------------------------------------------------------------- both together

    private static List<Para> paragraphs(List<Para.Line> lines, List<Told> told, Cleaner picture) {
        List<Para> out = new ArrayList<>();
        Collections.sort(told, (a, b) -> Integer.compare(a.view.width() * a.view.height(), b.view.width() * b.view.height()));
        for (Told t : told) {
            List<Para.Line> in = new ArrayList<>();
            for (Para.Line l : lines) if (t.view.contains(l.box.centerX(), l.box.centerY())) in.add(l);
            if (latin(t.text) * 2 >= letters(t.text)) {
                if (in.isEmpty() || t.text.indexOf('\n') >= 0) continue;
                Collections.sort(in, (a, b) -> a.box.top - b.box.top);
                StringBuilder s = new StringBuilder();
                for (Para.Line l : in) s.append(l.text).append(' ');
                if (!alike(s.toString(), t.text)) continue;
                Para p = new Para(t.text.replaceAll("\\s+", " "));
                for (Para.Line l : in) p.add(l);
                p.view = t.view;
                finish(p, picture);
                out.add(p);
                lines.removeAll(in);
            } else {                                                // another alphabet: the picture's lines are nonsense there
                lines.removeAll(in);
                if (hebrew(t.text) * 2 > letters(t.text) && !wantHebrew) continue;
                List<Rect> rows = new ArrayList<>();
                Cleaner.rows(picture, t.view, rows);
                if (rows.isEmpty()) continue;
                Para p = new Para(t.text.replaceAll("\\s+", " "));
                for (Rect r : rows) p.add(new Para.Line(rows.size() == 1 ? p.text : "", r));
                p.view = t.view;
                finish(p, picture);
                out.add(p);
            }
        }
        for (Para.Line l : lines) measure(l, picture);
        join(lines, out);
        Collections.sort(out, (a, b) -> a.box.top - b.box.top);
        for (Para p : out) if (!p.weighed) like(p, out);
        return out;
    }

    /** a line on a picture has the weight of the one next to it, if they look the same otherwise */
    private static void like(Para p, List<Para> all) {
        float best = p.size * 1.6f;
        for (Para q : all) {
            if (!q.weighed || Math.abs(q.size - p.size) > p.size * 0.18f || Cleaner.distance(q.fore, p.fore) > 90) continue;
            if (q.box.right < p.box.left || q.box.left > p.box.right) continue;
            float gap = Math.max(q.box.top - p.box.bottom, p.box.top - q.box.bottom);
            if (gap >= best) continue;
            best = gap;
            p.bold = q.bold;
        }
    }

    static volatile boolean wantHebrew;                             // the user asked to translate Hebrew into another language

    /** lines that belong together, by their size, colour and place */
    private static void join(List<Para.Line> lines, List<Para> out) {
        Collections.sort(lines, (a, b) -> a.box.top - b.box.top);
        List<Para> open = new ArrayList<>();
        for (Para.Line l : lines) {
            Para to = null;
            for (Para p : open) if (follows(p, l) && (to == null || p.box.bottom > to.box.bottom)) to = p;
            if (to == null) {
                to = new Para("");
                open.add(to);
            }
            to.add(l);
        }
        for (Para p : open) {
            StringBuilder s = new StringBuilder();
            for (Para.Line l : p.lines) {
                if (s.length() > 1 && s.charAt(s.length() - 1) == '-' && Character.isLetter(s.charAt(s.length() - 2))
                        && !l.text.isEmpty() && Character.isLowerCase(l.text.charAt(0))) s.setLength(s.length() - 1);
                else if (s.length() > 0) s.append(' ');
                s.append(l.text);
            }
            p.text = s.toString();
            whole(p);
            out.add(p);
        }
    }

    private static boolean follows(Para p, Para.Line l) {
        Para.Line a = p.lines.get(p.lines.size() - 1);
        if (!l.straight() || !a.straight() || Cleaner.distance(a.fore, l.fore) > 90) return false;
        float size = Math.max(a.size, l.size);
        if (Math.abs(a.size - l.size) > size * 0.18f || a.bold != l.bold && a.weighed && l.weighed && a.text.length() > 6 && l.text.length() > 6) return false;
        float step = l.y + l.base - a.y - a.base;
        if (step < size * 0.8f || step > size * 1.9f) return false;
        if (p.lines.size() > 1 && Math.abs(step - (a.y + a.base - p.lines.get(0).y - p.lines.get(0).base) / (p.lines.size() - 1)) > size * 0.3f) return false;
        boolean left = Math.abs(p.box.left - l.box.left) < size * 0.7f, right = Math.abs(p.box.right - l.box.right) < size * 0.7f;
        boolean centre = Math.abs(p.box.centerX() - l.box.centerX()) < size * 0.6f;
        if (!left && !right && !centre) return false;
        // had the first word of this line fitted at the end of the last one, it would be there
        int word = l.text.indexOf(' ');
        float need = l.w * (word < 0 ? 1 : (float) word / l.text.length()) + size * 0.25f;
        float room = Math.max(p.box.right, l.box.right) - (left || right ? a.box.right : a.box.right);
        if (centre && !left) room = Math.max(p.box.width(), l.box.width()) - a.box.width();
        if (need < room * 0.92f) return false;
        // a list of short items, not a sentence
        boolean items = Character.isUpperCase(first(l.text)) && Character.isUpperCase(first(a.text)) && !a.text.endsWith(",");
        return !(items && words(a.text) <= 4 && words(l.text) <= 4);
    }

    private static char first(String s) {
        return s.isEmpty() ? ' ' : s.charAt(0);
    }

    private static int words(String s) {
        return s.trim().split("\\s+").length;
    }

    private static void finish(Para p, Cleaner picture) {
        for (Para.Line l : p.lines) measure(l, picture);
        whole(p);
    }

    /** the look of the paragraph out of its lines */
    private static void whole(Para p) {
        int n = p.lines.size(), bold = 0, weighed = 0, guess = 0;
        float[] size = new float[n];
        for (int i = 0; i < n; i++) {
            size[i] = p.lines.get(i).size;
            Para.Line l = p.lines.get(i);
            if (l.weighed) weighed++;
            if (l.bold) guess++;
            if (l.weighed && l.bold) bold++;
        }
        p.size = Cleaner.median(size);
        p.weighed = weighed > 0;
        p.bold = weighed > 0 ? bold * 2 > weighed : guess * 2 > n;
        Para.Line longest = p.lines.get(0);
        for (Para.Line l : p.lines) if (l.w > longest.w) longest = l;
        p.fore = longest.fore;
        if (n < 2 || !p.straight()) return;
        Para.Line a = p.lines.get(0), z = p.lines.get(n - 1);
        p.pitch = (z.y + z.base - a.y - a.base) / (n - 1);
        float left = 0, right = 0, centre = 0;
        for (Para.Line l : p.lines) {
            left += Math.abs(l.box.left - p.box.left);
            right += Math.abs(l.box.right - p.box.right);
            centre += Math.abs(l.box.centerX() - p.box.centerX());
        }
        float slack = p.size * 0.3f * n;
        p.align = left <= slack ? Para.LEFT : centre < right && centre <= slack ? Para.CENTER : right < left ? Para.RIGHT : Para.LEFT;
    }

    // ---------------------------------------------------------------- size and weight of the letters

    static final Typeface PLAIN = Typeface.create("sans-serif", Typeface.NORMAL), BOLD = Typeface.create("sans-serif", Typeface.BOLD);

    private static void measure(Para.Line l, Cleaner picture) {
        picture.look(l);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(PLAIN);
        p.setTextSize(100);
        Rect r = new Rect();
        String s = l.text.isEmpty() ? "xhg" : l.text;
        p.getTextBounds(s, 0, s.length(), r);
        float ink = l.bottom - l.top;
        if (r.height() < 20) r.set(0, -72, 100, 0);
        l.size = ink * 100 / r.height();
        float wide = p.measureText(s);
        if (!l.text.isEmpty() && wide > 0) {                        // the width tells it too, and does not hang on one letter
            float by = (l.right - l.left) * 100 / wide;
            if (by < l.size * 0.85f) l.size = Math.max(by, l.size * 0.8f);
            else if (by > l.size * 1.2f) l.size *= 1.1f;
        }
        l.base = l.top - r.top * l.size / 100;
        if (l.text.length() < 2 || l.cover == 0 || l.size < 6) return;
        l.bold = Math.abs(cover(s, l, BOLD) - l.cover) < Math.abs(cover(s, l, PLAIN) - l.cover);
        l.weighed = !l.busy;                                         // on a picture this is only a guess
    }

    /** how much of the line's place these letters would fill */
    private static float cover(String s, Para.Line l, Typeface face) {
        int w = Math.max(1, Math.round(l.w)), h = Math.max(1, Math.round(l.h));
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(face);
        p.setTextSize(l.size);
        p.setTextScaleX(Math.max(0.7f, Math.min(1.4f, (l.right - l.left) / Math.max(1, p.measureText(s)))));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new Canvas(b).drawText(s, l.left, l.base, p);
        int[] v = new int[w * h];
        b.getPixels(v, 0, w, 0, 0, w, h);
        b.recycle();
        long sum = 0;
        for (int c : v) sum += c >>> 24;
        return sum / 255f / (w * h);
    }

    // ---------------------------------------------------------------- texts

    static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
        return n;
    }

    static int hebrew(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) >= '\u05d0' && s.charAt(i) <= '\u05ea') n++;
        return n;
    }

    static int latin(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c) && Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN) n++;
        }
        return n;
    }

    /** the same text, but for what the reader of the picture may have missed */
    static boolean alike(String a, String b) {
        String x = plain(a), y = plain(b);
        if (x.length() < 2 || y.length() < 2) return x.equals(y) && !x.isEmpty();
        if (x.length() < y.length() * 0.85f || x.length() > y.length() * 1.15f) return false;
        int same = 0;
        for (int i = 0; i + 1 < x.length(); i++) if (y.contains(x.substring(i, i + 2))) same++;
        return same >= (x.length() - 1) * 0.7f;
    }

    private static String plain(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(c)) b.append(c);
        return b.toString();
    }

    /** there is something to translate in it: not a number, a link or an address */
    static boolean wanted(String s) {
        return letters(s) > 1 && !s.trim().matches("(?i)(https?://|www\\.)\\S+|\\S+@\\S+\\.\\S+|[\\w-]+(\\.[\\w-]+)*\\.(com|org|net|co|il|io|gov|edu|app|dev)(/\\S*)?");
    }

    /** a title in capitals is translated badly, letter by letter */
    static String calm(String s) {
        if (letters(s) < 5 || s.indexOf(' ') < 0 || !s.equals(s.toUpperCase(Locale.ROOT)) || s.equals(s.toLowerCase(Locale.ROOT))) return s;
        String t = s.toLowerCase(Locale.ROOT);
        return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }
}
