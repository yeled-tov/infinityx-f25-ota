package org.f25.settings;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.app.assist.AssistStructure;
import android.app.contextualsearch.CallbackToken;
import android.app.contextualsearch.ContextualSearchState;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.textclassifier.TextClassificationManager;
import android.view.textclassifier.TextLanguage;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * What a long press on the navigation handle opens. Android gives it a picture of the screen and, on request, the texts
 * in it. With internet it passes everything on to Google's Circle to Search, as if we were not here. Without internet
 * it translates the screen in place, with the Offline Translator app as the engine; nothing leaves the phone.
 */
public class ScreenSearchActivity extends Activity {
    private static final String TAG = "F25Screen";
    private static final String EXTRA = "android.app.contextualsearch.extra.";
    private static final String ACTION = "android.app.contextualsearch.action.LAUNCH_CONTEXTUAL_SEARCH";
    static final String GOOGLE = "com.google.android.googlequicksearchbox";
    static final int AUTO = 0, SEARCH = 1, TRANSLATE = 2;                  // the setting hold_action

    private final Handler main = new Handler(Looper.getMainLooper());
    Bitmap shot;
    private Screen screen;
    private TextView message;
    private LinearLayout buttons;
    private Translator translator;
    private List<ScreenText.Block> blocks;
    private boolean intoHebrew = true, showOriginal;
    private int asked, done, failed;
    private String missing, language = "en";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int what = Conf.get(this, "hold_action", AUTO);
        if ((what == SEARCH || what == AUTO && online()) && toGoogle()) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        Bitmap given = getIntent().getParcelableExtra(EXTRA + "SCREENSHOT");
        if (given != null) shot = given.copy(Bitmap.Config.ARGB_8888, false);     // out of the graphics memory
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        setContentView(buildUi());
        if (shot == null) {
            say(getString(R.string.tr_no_picture));
        } else if (!Translator.installed(this)) {
            say(getString(R.string.tr_not_installed));
            button(R.string.tr_setup, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(ScreenSearchActivity.this, TranslateSettingsActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    finish();
                }
            });
        } else {
            translator = new Translator(this);
            say(getString(R.string.tr_reading));
            read();
        }
        closeButton();
    }

    private boolean online() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkCapabilities n = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return n != null && n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private boolean toGoogle() {
        ResolveInfo r = getPackageManager().resolveActivity(new Intent(ACTION).setPackage(GOOGLE), 0);
        if (r == null || r.activityInfo == null) return false;
        Intent i = new Intent(getIntent());                      // with all that Android put in it
        i.setPackage(null);
        i.setComponent(new ComponentName(r.activityInfo.packageName, r.activityInfo.name));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(i, ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle());
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "Circle to Search", e);
            return false;
        }
    }

    // ---------------------------------------------------------------- reading the screen

    void read() {
        HandlerThread t = new HandlerThread("screen");
        t.start();
        final Handler work = new Handler(t.getLooper());
        final List<AssistStructure> all = new ArrayList<>();
        final Runnable finish = new Runnable() {
            private boolean ran;

            @Override
            public void run() {
                if (ran) return;
                ran = true;
                List<ScreenText.Block> found = new ArrayList<>();
                try {
                    found = ScreenText.of(all, shot, dp(31));
                } catch (RuntimeException e) {
                    Log.w(TAG, "reading the screen", e);
                }
                language = language(found);
                final List<ScreenText.Block> result = found;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!isDestroyed()) start(result);
                    }
                });
                Looper.myLooper().quitSafely();
            }
        };
        CallbackToken token = null;
        try {
            token = getIntent().getParcelableExtra(EXTRA + "TOKEN");
        } catch (RuntimeException e) {
            Log.w(TAG, "token", e);
        }
        if (token == null) {
            work.post(finish);
            return;
        }
        token.getContextualSearchState(new Executor() {
            @Override
            public void execute(Runnable r) {
                work.post(r);
            }
        }, new OutcomeReceiver<ContextualSearchState, Throwable>() {
            @Override
            public void onResult(ContextualSearchState s) {
                if (s.getStructure() != null) all.add(s.getStructure());
                work.removeCallbacks(finish);
                work.postDelayed(finish, 250);                  // one answer for each app on the screen
            }

            @Override
            public void onError(Throwable e) {
                Log.w(TAG, "no texts", e);
                work.post(finish);
            }
        });
        work.postDelayed(finish, 3000);
    }

    /** the main foreign language on the screen, found by Android itself on the phone */
    private String language(List<ScreenText.Block> found) {
        StringBuilder s = new StringBuilder();
        for (ScreenText.Block b : found) if (ScreenText.wanted(b.text, true) && s.length() < 2000) s.append(b.text).append('\n');
        if (s.length() < 12) return "en";
        try {
            TextLanguage l = getSystemService(TextClassificationManager.class).getTextClassifier()
                    .detectLanguage(new TextLanguage.Request.Builder(s).build());
            if (l.getLocaleHypothesisCount() > 0 && l.getConfidenceScore(l.getLocale(0)) > 0.5f) {
                return l.getLocale(0).getLanguage();
            }
        } catch (RuntimeException e) {
            Log.i(TAG, "language", e);
        }
        return "en";
    }

    // ---------------------------------------------------------------- translating

    void start(List<ScreenText.Block> found) {
        blocks = found;
        translator.cancel();
        asked = done = failed = 0;
        missing = null;
        List<ScreenText.Block> work = new ArrayList<>();
        for (ScreenText.Block b : blocks) {
            b.out = null;
            if (ScreenText.wanted(b.text, intoHebrew)) work.add(b);
        }
        asked = work.size();
        screen.invalidate();
        controls();
        if (asked == 0) {
            say(getString(blocks.isEmpty() ? R.string.tr_no_text : intoHebrew ? R.string.tr_all_hebrew : R.string.tr_no_hebrew));
            return;
        }
        progress();
        for (final ScreenText.Block b : work) {
            boolean latin = !b.text.isEmpty() && b.text.matches("(?s).*\\p{IsLatin}.*");
            String from = !intoHebrew ? "he" : latin ? language : "";
            translator.translate(b.text, from, intoHebrew ? "he" : "en", new Translator.Answer() {
                @Override
                public void got(String text, String unknown) {
                    done++;
                    if (text == null) failed++;
                    else b.out = text.trim();
                    if (unknown != null) missing = unknown;
                    screen.invalidate();
                    progress();
                }
            });
        }
    }

    private void progress() {
        if (done < asked) {
            say(getString(R.string.tr_progress, done, asked));
        } else if (missing != null) {
            say(getString(R.string.tr_missing, missing));
            languagesButton();
        } else if (failed == asked) {
            say(getString(R.string.tr_failed));
            languagesButton();
        } else {
            say(getString(R.string.tr_done));
        }
    }

    private void languagesButton() {
        controls();
        button(R.string.tr_languages, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(Translator.languages());
            }
        });
    }

    private void open(Intent i) {
        try {
            startActivity(i);
            finish();
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "open", e);
            say(getString(R.string.tr_failed));
        }
    }

    /** the engine's own picture reader, for texts that are part of a picture */
    private void fromPicture() {
        try (FileOutputStream o = new FileOutputStream(ShotProvider.file(this))) {
            shot.compress(Bitmap.CompressFormat.PNG, 100, o);
        } catch (IOException e) {
            Log.w(TAG, "picture", e);
            return;
        }
        Intent i = new Intent(Intent.ACTION_SEND).setType("image/png")
                .setClassName(Translator.PACKAGE, Translator.PACKAGE + ".MainActivity")
                .putExtra(Intent.EXTRA_STREAM, ShotProvider.uri(this))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        i.setClipData(ClipData.newRawUri("", ShotProvider.uri(this)));
        open(i);
    }

    private void details(final ScreenText.Block b) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setMessage(b.text + "\n\n" + b.out)
                .setPositiveButton(R.string.tr_copy, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", b.out));
                    }
                })
                .setNegativeButton(R.string.tr_close, null).show();
    }

    // ---------------------------------------------------------------- the picture and the panel

    private int dp(float v) {
        return CardsActivity.dp(this, v);
    }

    private View buildUi() {
        FrameLayout all = new FrameLayout(this);
        screen = new Screen();
        all.addView(screen);
        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(18), dp(12), dp(18), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(28));
        g.setColor(0xF01F2A38);
        panel.setBackground(g);
        panel.setElevation(dp(8));
        panel.setClickable(true);
        message = new TextView(this);
        message.setTextColor(0xFFFFFFFF);
        message.setGravity(Gravity.CENTER);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        panel.addView(message);
        buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        buttons.setPadding(0, dp(6), 0, 0);
        panel.addView(buttons);
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(dp(12), 0, dp(12), dp(32));
        all.addView(panel, lp);
        all.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                lp.bottomMargin = dp(14) + i.getInsets(WindowInsets.Type.systemBars()).bottom;
                panel.setLayoutParams(lp);
                return i;
            }
        });
        return all;
    }

    private void say(String s) {
        message.setText(s);
    }

    private void button(int label, View.OnClickListener tap) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(0xFFBFD8FF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setMinimumHeight(dp(40));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        t.setBackgroundResource(tv.resourceId);
        t.setOnClickListener(tap);
        int last = buttons.getChildCount();                      // "close" stays the last one
        buttons.addView(t, last > 0 && "close".equals(buttons.getChildAt(last - 1).getTag()) ? last - 1 : last);
        if (label == R.string.tr_close) t.setTag("close");
    }

    private void closeButton() {
        int n = buttons.getChildCount();
        if (n > 0 && "close".equals(buttons.getChildAt(n - 1).getTag())) return;
        button(R.string.tr_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    private void controls() {
        buttons.removeAllViews();
        button(intoHebrew ? R.string.tr_to_english : R.string.tr_to_hebrew, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                intoHebrew = !intoHebrew;
                start(blocks);
            }
        });
        button(R.string.tr_picture, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fromPicture();
            }
        });
        closeButton();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish();               // it shows a moment that has passed
    }

    @Override
    protected void onDestroy() {
        if (translator != null) translator.close();
        super.onDestroy();
    }

    /** the frozen screen with the translations written over the texts; hold it to see the original */
    private final class Screen extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] at = new int[2];
        private float downX, downY;
        private final Runnable hold = new Runnable() {
            @Override
            public void run() {
                showOriginal = true;
                invalidate();
            }
        };

        Screen() {
            super(ScreenSearchActivity.this);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (shot == null) {
                c.drawColor(0xB0000000);
                return;
            }
            getLocationOnScreen(at);
            c.save();
            c.translate(-at[0], -at[1]);                         // the picture is of the whole display
            c.drawBitmap(shot, 0, 0, null);
            if (!showOriginal && blocks != null) for (ScreenText.Block b : blocks) if (b.out != null) block(c, b);
            c.restore();
        }

        private void block(Canvas c, ScreenText.Block b) {
            TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(b.fore);
            Rect ink = b.ink;
            float size = b.size > 0 ? Math.min(b.size, ink.height() * 1.3f) : Math.min(ink.height(), dp(16));
            boolean oneLine = ink.height() < size * 1.9f;
            p.setTextSize(size);
            float need = p.measureText(b.out);
            int width = oneLine ? Math.max(ink.width(), Math.min((int) need + 2, b.view.width() - b.boxLeft - b.boxRight)) : ink.width();
            float least = dp(8);
            // keep it where the original was: at its middle when that is centred in its view, else at its beginning
            int before = ink.left - b.view.left - b.boxLeft, after = b.view.right - b.boxRight - ink.right;
            boolean centred = before > dp(8) && Math.abs(before - after) < dp(6);
            StaticLayout l = lay(b.out, p, width, centred);
            int room = Math.max(ink.height() + dp(4), oneLine ? (int) (size * 1.4f) : 0);
            while (l.getHeight() > room && p.getTextSize() > least) {
                p.setTextSize(p.getTextSize() - 1);
                l = lay(b.out, p, width, centred);
            }
            int spare = width - ink.width();
            int left = ink.left - (centred ? spare / 2 : after < before ? spare : 0);
            left = Math.max(b.view.left + b.boxLeft, Math.min(left, b.view.right - b.boxRight - width));
            int top = ink.top + (ink.height() - l.getHeight()) / 2;
            RectF box = new RectF(Math.min(left, ink.left), Math.min(top, ink.top), Math.max(left + width, ink.right),
                    Math.max(top + l.getHeight(), ink.bottom));
            box.inset(-dp(2), -dp(1));
            fill.setColor(b.back);
            c.drawRoundRect(box, dp(3), dp(3), fill);
            c.save();
            c.translate(left, top);
            l.draw(c);
            c.restore();
        }

        private StaticLayout lay(String s, TextPaint p, int width, boolean centred) {
            return StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.max(width, 1))
                    .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setIncludePad(false)
                    .setAlignment(centred ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL).build();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    postDelayed(hold, 250);
                    return true;
                case MotionEvent.ACTION_UP:
                    removeCallbacks(hold);
                    if (showOriginal) {
                        showOriginal = false;
                        invalidate();
                    } else if (Math.hypot(e.getX() - downX, e.getY() - downY) < dp(12)) {
                        tapped(e.getX() + at[0], e.getY() + at[1]);
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(hold);
                    showOriginal = false;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private void tapped(float x, float y) {
            if (blocks == null) return;
            for (ScreenText.Block b : blocks) {
                if (b.out != null && b.view.contains((int) x, (int) y)) {
                    details(b);
                    return;
                }
            }
        }
    }
}
