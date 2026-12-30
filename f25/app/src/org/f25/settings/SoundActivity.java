package org.f25.settings;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.database.Cursor;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.IOException;
import java.util.Locale;

/**
 * A small window that plays one recording, opened from the recorder or from the files. For phones where no app can be installed: this
 * system has none that would do it (f25ed.sh, sound). It goes on with the screen off, and ends when the window is left.
 */
public class SoundActivity extends Activity {
    private static final float[] SPEEDS = {1, 1.25f, 1.5f, 2, 0.75f};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private boolean ready, dragging;
    private int speed;
    private int primary, secondary;
    private TextView time, length, rate, trouble;
    private ImageView play;
    private SeekBar bar;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri what = getIntent().getData();
        if (what == null) {
            finish();
            return;
        }
        primary = color(android.R.attr.textColorPrimary);
        secondary = color(android.R.attr.textColorSecondary);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        setTitle(R.string.sound);
        setContentView(page(name(what)));
        play.requestFocus();                                 // the keypad has it in its hand
        AudioAttributes a = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(a).setOnAudioFocusChangeListener(c -> {
            if (c < 0) pause();                              // a call, or another app that plays
        }).build();
        player = new MediaPlayer();
        player.setAudioAttributes(a);
        player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
        player.setOnPreparedListener(p -> {
            ready = true;
            bar.setMax(p.getDuration());
            length.setText(clock(p.getDuration()));
            start();
        });
        player.setOnCompletionListener(p -> {
            if (!ready) return;
            p.seekTo(0);
            leave();
            show();
        });
        player.setOnErrorListener((p, x, y) -> {
            bad("error " + x + " " + y);
            return true;
        });
        try {
            player.setDataSource(this, what);
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {         // gone, or this app may not read it
            bad(String.valueOf(e));
        }
        handler.post(tick);
    }

    private void bad(String why) {
        Log.w("f25", "a recording cannot be played: " + why);
        ready = false;
        trouble.setVisibility(View.VISIBLE);
    }

    private String name(Uri u) {
        String n = u.getLastPathSegment();
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) n = c.getString(0);
        } catch (RuntimeException e) {                       // it knows no names
            Log.i("f25", "no name: " + e);
        }
        return n == null ? "" : n.replaceFirst("^.*/", "").replaceFirst("\\.[A-Za-z0-9]{2,5}$", "");
    }

    // ---------------------------------------------------------------- playing

    private void start() {
        if (!ready || getSystemService(AudioManager.class).requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        player.start();
        if (SPEEDS[speed] != 1) player.setPlaybackParams(player.getPlaybackParams().setSpeed(SPEEDS[speed]));
        show();
    }

    private void pause() {
        if (ready && player.isPlaying()) player.pause();
        show();
    }

    private void leave() {
        getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
    }

    private void toggle() {
        if (!ready) return;
        if (player.isPlaying()) {
            pause();
            leave();
        } else start();
    }

    private void jump(int ms) {
        if (ready) player.seekTo(Math.max(0, Math.min(player.getDuration(), player.getCurrentPosition() + ms)));
        show();
    }

    private void faster() {
        speed = (speed + 1) % SPEEDS.length;
        // (a player that stands begins to play when it gets a speed, so it gets it when it starts)
        if (ready && player.isPlaying()) player.setPlaybackParams(player.getPlaybackParams().setSpeed(SPEEDS[speed]));
        show();
    }

    private void show() {
        if (!ready) return;
        boolean on = player.isPlaying();
        play.setImageResource(on ? R.drawable.ic_pause : R.drawable.ic_play);
        play.setContentDescription(getString(on ? R.string.player_pause : R.string.player_play));
        float s = SPEEDS[speed];
        rate.setText((s == Math.round(s) ? String.valueOf(Math.round(s)) : String.valueOf(s)) + "x");
        if (dragging) return;
        bar.setProgress(player.getCurrentPosition());
        time.setText(clock(player.getCurrentPosition()));
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            show();
            handler.postDelayed(this, 500);
        }
    };

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_HEADSETHOOK || code == KeyEvent.KEYCODE_SPACE) {
            toggle();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    /** somebody went on to another app; the screen that goes dark is not that */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        finish();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        recreate();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        ready = false;
        if (player != null) {
            player.release();
            leave();
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------- the window; the controls keep their usual order also in Hebrew

    private View page(String name) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18), dp(6), dp(18), dp(14));
        page.setMinimumWidth(dp(300));
        TextView t = text(name, 16, true, primary);
        t.setSingleLine(false);
        t.setMaxLines(3);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        page.addView(t);
        trouble = text(getString(R.string.sound_bad), 14, false, secondary);
        trouble.setSingleLine(false);
        trouble.setPadding(0, dp(8), 0, 0);
        trouble.setVisibility(View.GONE);
        page.addView(trouble);

        LinearLayout line = new LinearLayout(this);
        line.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(12), 0, 0);
        time = text("0:00", 13, false, secondary);
        length = text("0:00", 13, false, secondary);
        bar = new SeekBar(this);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int at, boolean byHand) {
                if (byHand) time.setText(clock(at));
                if (byHand && !dragging && ready) player.seekTo(at);         // with the keys
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (ready) player.seekTo(s.getProgress());
            }
        });
        line.addView(time);
        line.addView(bar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        line.addView(length);
        page.addView(line);

        LinearLayout keys = new LinearLayout(this);
        keys.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.setPadding(0, dp(6), 0, 0);
        word(keys, "\u221215", R.string.player_back15, () -> jump(-15000));
        play = new ImageView(this);
        play.setImageResource(R.drawable.ic_play);
        play.setImageTintList(ColorStateList.valueOf(primary));
        play.setPadding(dp(4), dp(4), dp(4), dp(4));
        play.setScaleType(ImageView.ScaleType.FIT_CENTER);
        add(keys, play, R.string.player_play, this::toggle);
        word(keys, "+15", R.string.player_fwd15, () -> jump(15000));
        rate = word(keys, "1x", R.string.player_speed, this::faster);
        page.addView(keys);
        return page;
    }

    private TextView word(LinearLayout keys, String s, int label, Runnable tap) {
        TextView v = text(s, 15, true, primary);
        v.setTextDirection(View.TEXT_DIRECTION_LTR);
        v.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        v.setGravity(Gravity.CENTER);
        add(keys, v, label, tap);
        return v;
    }

    private void add(LinearLayout keys, View v, int label, Runnable tap) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        v.setBackgroundResource(tv.resourceId);
        v.setContentDescription(getString(label));
        v.setFocusable(true);
        v.setOnClickListener(x -> tap.run());
        keys.addView(v, new LinearLayout.LayoutParams(0, dp(56), 1));
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private int dp(float v) {
        return CardsActivity.dp(this, v);
    }

    private int color(int attr) {
        TypedArray a = obtainStyledAttributes(new int[]{attr});
        int c = a.getColor(0, 0xFF808080);
        a.recycle();
        return c;
    }

    private TextView text(String s, float sp, boolean bold, int c) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(c);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return t;
    }
}
