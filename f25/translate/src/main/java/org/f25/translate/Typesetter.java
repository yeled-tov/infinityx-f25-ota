package org.f25.translate;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;

import java.util.List;

/** Puts a translation where the original was: same place, size, weight, colour and distance between the lines. */
final class Typesetter {
    /** a translation, ready to be drawn */
    static final class Set {
        StaticLayout text;
        float x, y, cos = 1, sin;                    // of its corner

        void draw(Canvas c, int alpha) {
            c.save();
            c.translate(x, y);
            if (sin != 0) c.rotate((float) Math.toDegrees(Math.atan2(sin, cos)));
            text.getPaint().setAlpha(alpha);
            text.draw(c);
            c.restore();
        }
    }

    private final Cleaner picture;
    private final List<Para> all;

    Typesetter(Cleaner picture, List<Para> all) {
        this.picture = picture;
        this.all = all;
    }

    Set set(Para p, boolean rtl) {
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        t.setColor(p.fore);
        t.setTypeface(p.bold ? Reader.BOLD : Reader.PLAIN);
        t.setTextSize(p.size);
        return p.lines.size() == 1 ? one(p, t, rtl) : many(p, t, rtl);
    }

    private static StaticLayout lay(String s, TextPaint t, float width, float pitch, boolean rtl, Layout.Alignment a, int most) {
        Paint.FontMetrics m = t.getFontMetrics();
        StaticLayout.Builder b = StaticLayout.Builder.obtain(s, 0, s.length(), t, Math.max(1, Math.round(width))).setAlignment(a)
                .setTextDirection(rtl ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.LTR)
                .setIncludePad(false).setUseLineSpacingFromFallbacks(false)
                .setLineSpacing(pitch > 0 ? pitch - (m.descent - m.ascent) : 0, 1);
        if (most > 0) b.setMaxLines(most).setEllipsize(TextUtils.TruncateAt.END);
        return b.build();
    }

    // ---------------------------------------------------------------- one line

    private Set one(Para p, TextPaint t, boolean rtl) {
        Para.Line l = p.lines.get(0);
        float have = l.right - l.left, before = room(p, l, -1), after = room(p, l, 1), need = t.measureText(p.out) + 1;
        int align = place(p, l, before, after);
        float slack = p.size * 0.5f;
        before = Math.max(0, before - slack);
        after = Math.max(0, after - slack);
        float most = have + (align == Para.CENTER ? 2 * Math.min(before, after) : align == Para.LEFT ? after : before);
        if (need > most) {
            t.setTextSize(Math.max(p.size * 0.6f, p.size * most / need));
            need = t.measureText(p.out) + 1;
        }
        float w = Math.min(need, Math.max(most, 1));
        Set s = new Set();
        s.text = lay(p.out, t, (float) Math.ceil(w), 0, rtl, Layout.Alignment.ALIGN_NORMAL, 1);
        float u = align == Para.CENTER ? (l.left + l.right - w) / 2 : align == Para.LEFT ? l.left : l.right - w;
        // smaller letters stand in the middle of the original ones, not on their line
        float v = l.base - (p.size - t.getTextSize()) * 0.3f - s.text.getLineBaseline(0);
        s.cos = l.cos;
        s.sin = l.sin;
        s.x = l.x + u * l.cos - v * l.sin;
        s.y = l.y + u * l.sin + v * l.cos;
        return s;
    }

    /** to which side a single line keeps: as other texts under or above it, or the middle of its button */
    private int place(Para p, Para.Line l, float before, float after) {
        if (!l.straight()) return Para.CENTER;
        float near = p.size * 0.6f;
        if (Math.abs(before - after) < near && before + after < l.w * 3) return Para.CENTER;
        int left = 0, right = 0, centre = 0;
        for (Para o : all) {
            if (o == p || !o.straight()) continue;
            if (Math.abs(o.box.left - p.box.left) <= 3) left++;
            else if (Math.abs(o.box.right - p.box.right) <= 3) right++;
            else if (Math.abs(o.box.centerX() - p.box.centerX()) <= 3) centre++;
        }
        if (left == 0 && right == 0 && centre == 0) return Math.abs(before - after) < near * 2 ? Para.CENTER : before < after ? Para.LEFT : Para.RIGHT;
        return centre > left && centre > right ? Para.CENTER : right > left ? Para.RIGHT : Para.LEFT;
    }

    /** how far from the end of the line there is nothing but background */
    private float room(Para p, Para.Line l, int side) {
        int most = Math.round(p.size * 12), skip = Math.max(2, Math.round(p.size * 0.12f));
        float u0 = side < 0 ? l.left - skip : l.right + skip;
        int n = Math.max(3, Math.round((l.bottom - l.top) / 4));
        int[] was = new int[n];
        for (int i = 0; i <= most; i++) {
            float u = u0 + side * i;
            for (int k = 0; k < n; k++) {
                float v = l.top + (l.bottom - l.top) * k / (n - 1);
                int x = Math.round(l.x + u * l.cos - v * l.sin), y = Math.round(l.y + u * l.sin + v * l.cos);
                if (x < 0 || x >= picture.w || y < 0 || y >= picture.h) return i;
                int c = picture.at(x, y);
                if (i > 0 && Cleaner.distance(c, was[k]) > 26) return i;
                was[k] = c;
            }
            int x = Math.round(l.x + u * l.cos), y = Math.round(l.y + l.h / 2 + u * l.sin);
            if (l.straight()) for (Para o : all) if (o != p && o.box.contains(x, y)) return i;
        }
        return most;
    }

    // ---------------------------------------------------------------- a paragraph

    private Set many(Para p, TextPaint t, boolean rtl) {
        int n = p.lines.size();
        Para.Line first = p.lines.get(0);
        float left = Float.MAX_VALUE, right = 0;
        for (Para.Line l : p.lines) {
            left = Math.min(left, l.x + l.left);
            right = Math.max(right, l.x + l.right);
        }
        float width = right - left + 1;
        boolean more = below(p);
        Layout.Alignment a = p.align == Para.CENTER ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL;
        StaticLayout l = lay(p.out, t, width, p.pitch, rtl, a, 0);
        for (float f = 0.97f; l.getLineCount() > n && f > 0.62f; f -= 0.03f) {
            if (more && f < 0.86f && l.getLineCount() == n + 1) break;
            t.setTextSize(p.size * f);
            l = lay(p.out, t, width, p.pitch * Math.max(f, 0.8f), rtl, a, 0);
        }
        if (l.getLineCount() > n + (more ? 1 : 0)) l = lay(p.out, t, width, p.pitch * 0.8f, rtl, a, n + (more ? 1 : 0));
        Set s = new Set();
        s.text = l;
        s.x = left;
        s.y = first.y + first.base - l.getLineBaseline(0);
        if (p.align == Para.CENTER && l.getLineCount() < n) s.y += (n - l.getLineCount()) * p.pitch / 2;
        return s;
    }

    /** there is an empty line under the paragraph */
    private boolean below(Para p) {
        int from = p.box.bottom + 2, to = Math.round(p.box.bottom + p.pitch);
        if (to >= picture.h) return false;
        for (Para o : all) {
            if (o != p && o.box.top < to && o.box.bottom > from && o.box.left < p.box.right && o.box.right > p.box.left) return false;
        }
        for (int x = p.box.left; x < p.box.right; x += 5) {
            for (int y = from + 1; y <= to; y += 2) if (Cleaner.distance(picture.at(x, y), picture.at(x, y - 2)) > 26) return false;
        }
        return true;
    }
}
