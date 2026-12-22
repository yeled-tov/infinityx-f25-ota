package org.f25.translate;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The frozen screen; each translation takes the place of its original as soon as it is ready. Two fingers zoom. */
@SuppressLint("ViewConstructor")
final class ScreenView extends View {
    interface Tap {
        void on(Para p);
    }

    private static final int FADE = 220;

    private final Bitmap shot;
    private final Tap tap;
    private final float dp;
    private Bitmap clean;
    private List<Para> paras;
    private final Map<Para, Typesetter.Set> sets = new HashMap<>();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG), glow = new Paint(), mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix zoom = new Matrix(), back = new Matrix();
    private final int[] at = new int[2];
    private boolean original, held, working = true;
    private long begun = SystemClock.uptimeMillis();
    private Para marked;

    private float downX, downY, lastX, lastY;
    private boolean moved, pinched;
    private final ScaleGestureDetector scale;
    private final Runnable hold = () -> {
        held = true;
        invalidate();
    };

    ScreenView(Context c, Bitmap shot, Tap tap) {
        super(c);
        this.shot = shot;
        this.tap = tap;
        dp = c.getResources().getDisplayMetrics().density;
        mark.setColor(0x4D4C8DF6);
        scale = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float[] v = new float[9];
                zoom.getValues(v);
                float f = Math.max(1, Math.min(5, v[Matrix.MSCALE_X] * d.getScaleFactor())) / v[Matrix.MSCALE_X];
                zoom.postScale(f, f, d.getFocusX() + at[0], d.getFocusY() + at[1]);
                keepInside();
                pinched = true;
                return true;
            }
        });
    }

    /** the texts were read: from here on, translations may come one by one */
    void show(Bitmap clean, List<Para> paras) {
        this.clean = clean;
        this.paras = paras;
        sets.clear();
        marked = null;
        invalidate();
    }

    void put(Para p, Typesetter.Set s) {
        p.since = SystemClock.uptimeMillis();
        sets.put(p, s);
        invalidate();
    }

    void clear() {
        sets.clear();
        marked = null;
        invalidate();
    }

    void working(boolean on) {
        if (on && !working) begun = SystemClock.uptimeMillis();
        working = on;
        invalidate();
    }

    void original(boolean on) {
        original = on;
        invalidate();
    }

    void mark(Para p) {
        marked = p;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        getLocationOnScreen(at);
        c.save();
        c.translate(-at[0], -at[1]);                                 // the picture is of the whole display
        c.concat(zoom);
        c.drawBitmap(shot, 0, 0, paint);
        long now = SystemClock.uptimeMillis();
        boolean again = working;
        if (!original && !held && paras != null) {
            for (Para p : paras) {
                Typesetter.Set s = sets.get(p);
                if (s == null) continue;
                int alpha = (int) Math.min(255, (now - p.since) * 255 / FADE);
                again |= alpha < 255;
                paint.setAlpha(alpha);
                for (Para.Line l : p.lines) {
                    Rect r = new Rect(l.box);
                    int more = Math.round(l.h * 0.25f) + 5;
                    r.inset(-more, -more);
                    if (r.intersect(0, 0, shot.getWidth(), shot.getHeight())) c.drawBitmap(clean, r, r, paint);
                }
                paint.setAlpha(255);
            }
            for (Para p : paras) {                                    // after all the backgrounds, so that none covers a neighbour
                Typesetter.Set s = sets.get(p);
                if (s == null) continue;
                if (p == marked) mark(c, p);
                s.draw(c, (int) Math.min(255, (now - p.since) * 255 / FADE));
            }
        }
        if (working) sweep(c, now);
        c.restore();
        if (again) postInvalidateOnAnimation();
    }

    private void mark(Canvas c, Para p) {
        RectF r = new RectF(p.box);
        r.inset(-4 * dp, -3 * dp);
        c.drawRoundRect(r, 5 * dp, 5 * dp, mark);
    }

    /** a soft light that crosses the screen while it is being read and translated */
    private void sweep(Canvas c, long now) {
        float w = shot.getWidth(), h = shot.getHeight(), band = h * 0.45f, y = ((now - begun) % 1500) / 1500f * (h + band) - band;
        glow.setShader(new LinearGradient(0, y, w * 0.25f, y + band, new int[]{0x004C8DF6, 0x384C8DF6, 0x40A57BF5, 0x30F28B82, 0x00F28B82},
                null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, glow);
    }

    private void keepInside() {
        RectF r = new RectF(0, 0, shot.getWidth(), shot.getHeight());
        zoom.mapRect(r);
        float x = r.left > 0 ? -r.left : r.right < shot.getWidth() ? shot.getWidth() - r.right : 0;
        float y = r.top > 0 ? -r.top : r.bottom < shot.getHeight() ? shot.getHeight() - r.bottom : 0;
        zoom.postTranslate(x, y);
        invalidate();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scale.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                moved = pinched = false;
                postDelayed(hold, 300);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                removeCallbacks(hold);
                pinched = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > 10 * dp) {
                    moved = true;
                    removeCallbacks(hold);
                }
                if (moved && !held && !zoom.isIdentity() && e.getPointerCount() == 1) {
                    zoom.postTranslate(e.getX() - lastX, e.getY() - lastY);
                    keepInside();
                }
                lastX = e.getX();
                lastY = e.getY();
                return true;
            case MotionEvent.ACTION_POINTER_UP:                       // the finger that stays goes on from where it is
                int stays = e.getActionIndex() == 0 ? 1 : 0;
                lastX = e.getX(stays);
                lastY = e.getY(stays);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(hold);
                if (held) {
                    held = false;
                    invalidate();
                } else if (!moved && !pinched && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    tapped(e.getX() + at[0], e.getY() + at[1]);
                }
                return true;
            default:
                return true;
        }
    }

    private void tapped(float x, float y) {
        float[] p = {x, y};
        zoom.invert(back);
        back.mapPoints(p);
        Para found = null;
        int near = Math.round(6 * dp);
        if (!original) {
            for (Para q : sets.keySet()) {
                Rect r = new Rect(q.box);
                r.inset(-near, -near);
                if (r.contains((int) p[0], (int) p[1])
                        && (found == null || q.box.width() * q.box.height() < found.box.width() * found.box.height())) found = q;
            }
        }
        tap.on(found);
    }
}
