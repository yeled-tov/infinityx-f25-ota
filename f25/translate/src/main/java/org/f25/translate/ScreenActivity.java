package org.f25.translate;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.assist.AssistStructure;
import android.app.contextualsearch.CallbackToken;
import android.app.contextualsearch.ContextualSearchState;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.mlkit.vision.text.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * What a long press on the navigation handle opens when there is no internet (or always, if the user chose that); f25d.sh
 * hold_loop makes that choice. Android gives it a picture of the screen and, on request, the texts in it. The screen is
 * translated in its place, as Google's Circle to Search does with internet, by Google's own offline engine (see Engine).
 */
public class ScreenActivity extends Activity {
    private static final String TAG = "F25Translate";
    private static final String EXTRA = "android.app.contextualsearch.extra.";
    private static final String TRANSLATE_APP = "com.google.android.apps.translate";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Engine engine = new Engine();
    private final List<AssistStructure> structures = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch told = new CountDownLatch(1);
    private SharedPreferences prefs;
    private ScreenView screen;
    private Bitmap shot;
    private volatile int job;                        // a newer request makes the running one stop

    // read once, on the work thread
    private Cleaner picture;
    private List<Para> paras;

    private String from = "", to;                    // from = "" finds it out
    private String found = "";                       // the main language that was found
    private boolean original, dark;
    private int paper, letters, faint, accent, soft;

    private LinearLayout bar, card;
    private FrameLayout root;
    private TextView source, target, state, action;
    private ImageView eye;
    private HandlerThread callbacks;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("translate", MODE_PRIVATE);
        to = prefs.getString("to", "he");
        Bitmap given = getIntent().getParcelableExtra(EXTRA + "SCREENSHOT");
        if (given != null) shot = given.copy(Bitmap.Config.ARGB_8888, false);      // out of the graphics memory
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        paper = dark ? 0xFF1F2023 : 0xFFFFFFFF;
        letters = dark ? 0xFFE8EAED : 0xFF1F1F1F;
        faint = dark ? 0xFFBDC1C6 : 0xFF5F6368;
        accent = dark ? 0xFFA8C7FA : 0xFF0B57D0;
        soft = dark ? 0xFF35363A : 0xFFEDF1F9;
        window();
        setContentView(buildUi());
        if (shot == null) {
            message(getString(R.string.no_picture));
            return;
        }
        askTexts();
        read();
    }

    /** the picture covers all of the screen; the bars of the system stay as they are in it */
    private void window() {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        getWindow().setNavigationBarContrastEnforced(false);
        getWindow().setStatusBarContrastEnforced(false);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        // the clock and the icons are already in the picture
        if (shot != null && getWindow().getInsetsController() != null) getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
    }

    // ---------------------------------------------------------------- reading the screen

    /** the texts of the apps on the screen, from Android */
    private void askTexts() {
        CallbackToken token = null;
        try {
            token = getIntent().getParcelableExtra(EXTRA + "TOKEN");
        } catch (RuntimeException e) {
            Log.w(TAG, "token", e);
        }
        if (token == null) {
            told.countDown();
            return;
        }
        callbacks = new HandlerThread("texts");
        callbacks.start();
        Handler h = new Handler(callbacks.getLooper());
        token.getContextualSearchState(h::post, new OutcomeReceiver<ContextualSearchState, Throwable>() {
            @Override
            public void onResult(ContextualSearchState s) {
                if (s.getStructure() != null) structures.add(s.getStructure());
                h.removeCallbacksAndMessages(null);
                h.postDelayed(told::countDown, 200);                 // one answer for each app on the screen
            }

            @Override
            public void onError(Throwable e) {
                Log.w(TAG, "no texts", e);
                told.countDown();
            }
        });
    }

    private void read() {
        final int me = ++job;
        screen.working(true);
        message(null);
        final long begun = SystemClock.uptimeMillis();
        final Bitmap pixels = shot;
        final String target = to;
        // the packs take a second to load: do it while the screen is being read
        Thread warm = new Thread(() -> {
            if (!target.equals("en")) engine.warm("en", target);
        });
        warm.start();
        work.execute(() -> {
            Text seen = null;
            boolean reader = true;
            try {
                seen = engine.look(pixels);
            } catch (IllegalStateException e) {
                Log.w(TAG, "text reader", e);
                reader = engine.canRead(this);
                if (!reader) engine.askReader(this);
            }
            long seenAt = SystemClock.uptimeMillis();
            try {
                told.await(2500, TimeUnit.MILLISECONDS);
                warm.join(8000);
            } catch (InterruptedException e) {
                return;
            }
            if (picture == null) {
                int w = pixels.getWidth(), h = pixels.getHeight();
                int[] px = new int[w * h];
                pixels.getPixels(px, 0, w, 0, 0, w, h);
                picture = new Cleaner(px, w, h);
            }
            Reader.wantHebrew = !target.equals("he");
            try {
                paras = Reader.read(seen, new ArrayList<>(structures), picture);
            } catch (RuntimeException e) {
                Log.w(TAG, "reading", e);
                paras = new ArrayList<>();
            }
            Log.i(TAG, "read: picture " + (seenAt - begun) + " ms, all " + (SystemClock.uptimeMillis() - begun) + " ms, "
                    + paras.size() + " texts, " + structures.size() + " apps told");
            translate(me, reader);
        });
    }

    // ---------------------------------------------------------------- translating

    private void again() {
        final int me = ++job;
        screen.clear();
        screen.working(true);
        message(null);
        close(card);
        work.execute(() -> {
            if (paras == null) return;
            translate(me, true);
        });
    }

    /** on the work thread */
    private void translate(int me, boolean reader) {
        List<Para> wanted = new ArrayList<>();
        StringBuilder all = new StringBuilder();
        for (Para p : paras) {
            p.out = null;
            p.language = null;
            if (!Reader.wanted(p.text)) continue;
            wanted.add(p);
            if (!to.equals("he") || Reader.hebrew(p.text) * 2 < Reader.letters(p.text)) all.append(Reader.calm(p.text)).append('\n');
        }
        String main = from;
        if (main.isEmpty()) {
            main = all.length() > 8 ? engine.language(all.toString(), 0.4f) : null;
            if (main == null || main.equals(to)) main = to.equals("en") ? "he" : "en";
        }
        Set<String> packs;
        try {
            packs = Engine.packs();
        } catch (IllegalStateException e) {
            Log.w(TAG, "packs", e);
            packs = new HashSet<>(Collections.singletonList("en"));
        }
        Set<String> missing = new HashSet<>();
        List<Para> todo = new ArrayList<>();
        for (Para p : wanted) {
            p.language = language(p.text, main);
            if (p.language.equals(to)) p.language = null;
            else if (!packs.contains(p.language)) missing.add(p.language);
            else todo.add(p);
        }
        boolean noTarget = !packs.contains(to);
        final String first = main;
        post(me, () -> {
            found = first;
            labels();
        });
        if (noTarget || !missing.isEmpty() && todo.isEmpty()) {
            Set<String> need = new HashSet<>(missing);
            if (noTarget) need.add(to);
            post(me, () -> {
                screen.working(false);
                needPacks(need);
            });
            return;
        }
        if (todo.isEmpty()) {
            boolean none = paras.isEmpty();
            post(me, () -> {
                screen.working(false);
                message(getString(!reader ? R.string.no_reader : none ? R.string.no_text : R.string.nothing, Engine.name(to)));
            });
            return;
        }
        Cleaner c = new Cleaner(picture.px, picture.w, picture.h);
        for (Para p : todo) for (Para.Line l : p.lines) c.erase(l);
        c.fill();
        Bitmap clean = Bitmap.createBitmap(c.out, c.w, c.h, Bitmap.Config.ARGB_8888);
        List<Para> known = paras;
        post(me, () -> screen.show(clean, known));
        Typesetter type = new Typesetter(picture, paras);
        boolean rtl = Engine.rightToLeft(to);
        int done = 0;
        for (Para p : todo) {
            if (me != job) return;
            try {
                String out = engine.translate(Reader.calm(p.text), p.language, to).trim();
                if (out.isEmpty() || out.equals(p.text)) continue;
                p.out = out;
                Typesetter.Set s = type.set(p, rtl);
                done++;
                post(me, () -> screen.put(p, s));
            } catch (IllegalStateException e) {
                Log.w(TAG, "translate " + p.language + " to " + to, e);
            }
        }
        final int good = done;
        Log.i(TAG, "translated " + good + " of " + todo.size() + " from " + main + " to " + to);
        post(me, () -> {
            screen.working(false);
            if (!missing.isEmpty()) needPacks(missing);
            else if (good == 0) message(getString(R.string.failed));
        });
    }

    /** of one text; a short one is taken to be in the language of the rest */
    private String language(String text, String main) {
        int all = Reader.letters(text);
        if (Reader.hebrew(text) * 2 > all) return "he";
        boolean latin = Reader.latin(text) * 2 > all, mainLatin = !Arrays.asList("he", "ru", "uk", "be", "bg", "mk", "ar", "fa", "ur",
                "el", "zh", "ja", "ko", "hi", "mr", "bn", "gu", "kn", "ta", "te", "th", "ka").contains(main);
        if (!from.isEmpty() && latin == mainLatin) return main;
        if (latin && mainLatin && (all < 18 || text.trim().indexOf(' ') < 0)) return main;
        String l = engine.language(Reader.calm(text), latin == mainLatin ? 0.7f : 0.3f);
        return l != null ? l : latin == mainLatin ? main : latin ? "en" : main;
    }

    private void post(int me, Runnable r) {
        main.post(() -> {
            if (me == job && !isDestroyed()) r.run();
        });
    }

    // ---------------------------------------------------------------- packs

    private void needPacks(Set<String> need) {
        List<String> names = new ArrayList<>();
        for (String l : need) names.add(Engine.name(l));
        message(getString(online() ? R.string.need_pack : R.string.need_pack_offline, TextUtils.join(", ", names), need.size() * 30));
        if (!online()) return;
        action(getString(R.string.download), v -> {
            message(getString(R.string.downloading, TextUtils.join(", ", names)));
            screen.working(true);
            final int me = job;
            final int[] left = {need.size()};
            for (String l : need) {
                Engine.download(l, false).addOnCompleteListener(t -> post(me, () -> {
                    if (!t.isSuccessful()) {
                        Log.w(TAG, "download " + l, t.getException());
                        screen.working(false);
                        message(getString(R.string.download_failed));
                        left[0] = -1;
                    } else if (--left[0] == 0) {
                        again();
                    }
                }));
            }
        });
    }

    private boolean online() {
        ConnectivityManager m = getSystemService(ConnectivityManager.class);
        NetworkCapabilities c = m.getNetworkCapabilities(m.getActiveNetwork());
        return c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    // ---------------------------------------------------------------- the bar and the card

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable shape(int colour, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private void touch(View v, int colour, float radius) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), shape(colour, radius), shape(-1, radius)));
        v.setClickable(true);
    }

    private TextView label(float size, int colour) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(colour);
        return t;
    }

    private ImageView icon(int drawable, int description, View.OnClickListener tap) {
        ImageView i = new ImageView(this);
        i.setImageResource(drawable);
        i.setImageTintList(ColorStateList.valueOf(letters));
        i.setScaleType(ImageView.ScaleType.CENTER);
        i.setContentDescription(getString(description));
        touch(i, 0, 20);
        i.setOnClickListener(tap);
        return i;
    }

    private View buildUi() {
        root = new FrameLayout(this);
        screen = new ScreenView(this, shot != null ? shot : Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), this::tapped);
        root.addView(screen);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(paper, 24));
        card.setElevation(dp(6));
        card.setPadding(dp(18), dp(14), dp(18), dp(8));
        card.setVisibility(View.GONE);
        card.setClickable(true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(8);
        bottom.addView(card, clp);

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackground(shape(paper, 28));
        bar.setElevation(dp(6));
        bar.setClickable(true);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout message = new LinearLayout(this);
        message.setGravity(Gravity.CENTER_VERTICAL);
        message.setPadding(dp(12), dp(4), dp(4), dp(8));
        state = label(14, letters);
        message.addView(state, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        action = label(14, accent);
        action.setPadding(dp(14), dp(9), dp(14), dp(9));
        message.addView(action);
        bar.addView(message);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(icon(R.drawable.ic_close, R.string.close, v -> finish()), new LinearLayout.LayoutParams(dp(40), dp(40)));
        source = chip(v -> choose(true));
        target = chip(v -> choose(false));
        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_arrow);
        arrow.setImageTintList(ColorStateList.valueOf(faint));
        LinearLayout.LayoutParams grow = new LinearLayout.LayoutParams(0, dp(40), 1);
        row.addView(source, grow);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(18), dp(18));
        alp.setMargins(dp(6), 0, dp(6), 0);
        row.addView(arrow, alp);
        row.addView(target, new LinearLayout.LayoutParams(0, dp(40), 1));
        eye = icon(R.drawable.ic_original, R.string.original, v -> {
            original = !original;
            screen.original(original);
            eye.setImageTintList(ColorStateList.valueOf(original ? accent : letters));
            touch(eye, original ? soft : 0, 20);
            close(card);
        });
        row.addView(eye, new LinearLayout.LayoutParams(dp(40), dp(40)));
        bar.addView(row);
        bottom.addView(bar);
        message(null);
        labels();

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.setMargins(dp(10), dp(40), dp(10), dp(24));
        root.addView(bottom, lp);
        root.setOnApplyWindowInsetsListener((v, i) -> {
            lp.bottomMargin = dp(10) + i.getInsets(WindowInsets.Type.navigationBars()).bottom;
            bottom.setLayoutParams(lp);
            return i;
        });
        bottom.setTranslationY(dp(120));
        bottom.animate().translationY(0).setDuration(260).start();
        return root;
    }

    private TextView chip(View.OnClickListener tap) {
        TextView t = label(15, letters);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(10), 0, dp(10), 0);
        touch(t, soft, 20);
        t.setOnClickListener(tap);
        return t;
    }

    private void labels() {
        source.setText(!from.isEmpty() ? Engine.name(from) : found.isEmpty() ? getString(R.string.detecting) : Engine.name(found));
        target.setText(Engine.name(to));
    }

    private void message(String s) {
        action.setVisibility(View.GONE);
        ((View) state.getParent()).setVisibility(s == null ? View.GONE : View.VISIBLE);
        state.setText(s);
        if (s != null) screen.working(false);
    }

    private void action(String s, View.OnClickListener tap) {
        action.setText(s);
        touch(action, soft, 20);
        action.setOnClickListener(tap);
        action.setVisibility(View.VISIBLE);
    }

    private void close(View v) {
        if (v == card) screen.mark(null);
        v.setVisibility(View.GONE);
    }

    /** a text was tapped: what it said, and what can be done with it */
    private void tapped(Para p) {
        if (p == null || p.out == null) {
            close(card);
            return;
        }
        screen.mark(p);
        card.removeAllViews();
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView was = label(14, faint), is = label(18, letters);
        was.setText(p.text);
        was.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        was.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        was.setTextIsSelectable(true);
        is.setText(p.out);
        is.setTextIsSelectable(true);
        is.setPadding(0, dp(6), 0, 0);
        texts.addView(was);
        texts.addView(is);
        ScrollView scroll = new ScrollView(this) {
            @Override
            protected void onMeasure(int w, int h) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(getResources().getDisplayMetrics().heightPixels * 2 / 5, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(texts);
        card.addView(scroll);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, dp(8), 0, 0);
        buttons.addView(button(R.string.copy, v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", p.out));
            close(card);
        }));
        if (getPackageManager().getLaunchIntentForPackage(TRANSLATE_APP) != null) {
            buttons.addView(button(R.string.open_translate, v -> open(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .setPackage(TRANSLATE_APP).putExtra(Intent.EXTRA_TEXT, p.text))));
        }
        card.addView(buttons);
        card.setVisibility(View.VISIBLE);
    }

    private View button(int text, View.OnClickListener tap) {
        TextView t = label(14, accent);
        t.setText(text);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        touch(t, 0, 20);
        t.setOnClickListener(tap);
        return t;
    }

    private void open(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "open", e);
        }
    }

    // ---------------------------------------------------------------- choosing a language

    private void choose(boolean ofSource) {
        work.execute(() -> {
            Set<String> packs;
            try {
                packs = Engine.packs();
            } catch (IllegalStateException e) {
                return;
            }
            List<String> codes = PacksActivity.sorted(packs);
            if (ofSource) codes.add(0, "");
            CharSequence[] names = new CharSequence[codes.size()];
            for (int i = 0; i < names.length; i++) {
                String c = codes.get(i);
                names[i] = c.isEmpty() ? getString(R.string.auto) : packs.contains(c) ? Engine.name(c) : getString(R.string.not_here, Engine.name(c));
            }
            main.post(() -> {
                if (isDestroyed()) return;
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(ofSource ? R.string.from : R.string.to)
                        .setSingleChoiceItems(names, codes.indexOf(ofSource ? from : to), (d, which) -> {
                            d.dismiss();
                            String c = codes.get(which), now = from.isEmpty() ? found : from;
                            if (ofSource) {
                                from = c;
                                if (c.equals(to)) to = now.equals(c) || now.isEmpty() ? "he".equals(c) ? "en" : "he" : now;
                            } else {
                                if (c.equals(from)) from = "";
                                to = c;
                                prefs.edit().putString("to", to).apply();
                            }
                            labels();
                            if (Reader.wantHebrew != !to.equals("he")) {
                                close(card);
                                screen.clear();
                                read();
                            } else {
                                again();
                            }
                        }).setNegativeButton(R.string.close, null).show();
            });
        });
    }

    // ----------------------------------------------------------------

    @Override
    public void onBackPressed() {
        if (card.getVisibility() == View.VISIBLE) close(card);
        else finish();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish();                   // it shows a moment that has passed
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);                             // the live screen is right behind its picture
    }

    @Override
    protected void onDestroy() {
        job++;
        work.execute(engine::close);
        work.shutdown();
        if (callbacks != null) callbacks.quitSafely();
        super.onDestroy();
    }
}
