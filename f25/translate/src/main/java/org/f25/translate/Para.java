package org.f25.translate;

import android.graphics.Rect;

import java.util.ArrayList;
import java.util.List;

/** A piece of text on the screen that is translated as one: a paragraph, a title, a button. */
final class Para {
    static final int LEFT = 0, CENTER = 1, RIGHT = 2;

    /** One line of it, in its own coordinates: u runs along the letters, v down across them, from (x, y). */
    static final class Line {
        final String text;
        final float cos, sin, h;
        float x, y, w;
        final Rect box;                      // on the screen, around it all
        // found in the picture by Cleaner
        float left, top, right, bottom;      // the letters themselves (u, v)
        int fore = 0xFF000000;
        float cover;                         // how much of the place the letters fill
        boolean busy;                        // what is behind the letters is a picture, not a colour
        float size, base;                    // text size, and where the letters stand (v); set by Reader
        boolean bold, weighed;               // weighed: it was seen whether they are bold

        Line(String text, Rect r) {
            this(text, r.left, r.top, r.width(), r.height(), 1, 0);
        }

        Line(String text, float x, float y, float w, float h, float cos, float sin) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.cos = cos;
            this.sin = sin;
            float x1 = x + w * cos, y1 = y + w * sin, x2 = x - h * sin, y2 = y + h * cos, x3 = x1 - h * sin, y3 = y1 + h * cos;
            box = new Rect((int) Math.floor(Math.min(Math.min(x, x1), Math.min(x2, x3))),
                    (int) Math.floor(Math.min(Math.min(y, y1), Math.min(y2, y3))),
                    (int) Math.ceil(Math.max(Math.max(x, x1), Math.max(x2, x3))),
                    (int) Math.ceil(Math.max(Math.max(y, y1), Math.max(y2, y3))));
            right = w;
            bottom = h;
        }

        boolean straight() {
            return sin == 0;
        }
    }

    final List<Line> lines = new ArrayList<>();
    final Rect box = new Rect();             // around the lines
    Rect view;                               // the view of the app it is in, if known
    String text;                             // what it says
    String language;                         // of the text; null = nothing to translate
    String out;                              // the translation
    long since;                              // when the translation came
    int fore, align;
    float size, pitch;                       // of the letters; from line to line, 0 = one line
    boolean bold, weighed;

    Para(String text) {
        this.text = text;
    }

    void add(Line l) {
        if (lines.isEmpty()) box.set(l.box);
        else box.union(l.box);
        lines.add(l);
    }

    boolean straight() {
        for (Line l : lines) if (!l.straight()) return false;
        return true;
    }
}
