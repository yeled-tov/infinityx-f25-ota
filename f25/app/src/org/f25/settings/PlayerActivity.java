package org.f25.settings;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** The player: all that is on the phone, or folder by folder, and what plays now at the bottom. For phones without a store. */
public class PlayerActivity extends Activity {
    private static final float[] SPEEDS = {1, 1.25f, 1.5f, 1.75f, 2, 0.75f};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Object> rows = new ArrayList<>();                 // a Track, or the name of a folder
    private List<PlayerService.Track> all = new ArrayList<>();
    private final List<PlayerService.Track> shown = new ArrayList<>();
    private PlayerService service;
    private int accent, primary, secondary;
    private boolean folders, dragging;
    private String folder, query = "";
    private TextView tabAll, tabFolders, title, artist, time, length, speed, empty;
    private ImageView play, shuffle;
    private SeekBar bar;
    private LinearLayout panel;
    private long drawn = -1;
    private Boolean drawnPlaying;

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int i) {
            return rows.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            LinearLayout row = (LinearLayout) old;
            if (row == null) {
                row = new LinearLayout(PlayerActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(9), dp(16), dp(9));
                ImageView icon = new ImageView(PlayerActivity.this);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(24), dp(24));
                ilp.setMarginEnd(dp(14));
                row.addView(icon, ilp);
                LinearLayout texts = new LinearLayout(PlayerActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.addView(text("", 16, false, primary));
                texts.addView(text("", 13, false, secondary));
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            Object o = rows.get(i);
            ImageView icon = (ImageView) row.getChildAt(0);
            LinearLayout texts = (LinearLayout) row.getChildAt(1);
            TextView a = (TextView) texts.getChildAt(0), b = (TextView) texts.getChildAt(1);
            boolean now = false;
            if (o instanceof String) {
                int n = 0;
                for (PlayerService.Track t : all) if (t.folder.equals(o)) n++;
                a.setText(((String) o).isEmpty() ? getString(R.string.player_no_folder) : (String) o);
                b.setText(getResources().getQuantityString(R.plurals.player_songs, n, n));
                icon.setImageResource(R.drawable.ic_folder);
            } else {
                PlayerService.Track t = (PlayerService.Track) o;
                now = service != null && service.now() != null && service.now().id == t.id;
                a.setText(t.title);
                b.setText(t.artist.isEmpty() ? clock(t.length) : t.artist + " \u00b7 " + clock(t.length));
                icon.setImageResource(R.drawable.ic_note);
            }
            a.setTextColor(now ? accent : primary);
            icon.setImageTintList(ColorStateList.valueOf(now ? accent : secondary));
            return row;
        }
    };

    private final ServiceConnection link = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, IBinder b) {
            service = ((PlayerService.Local) b).get();
            refresh();
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            service = null;
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        accent = color(android.R.attr.colorAccent);
        primary = color(android.R.attr.textColorPrimary);
        secondary = color(android.R.attr.textColorSecondary);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(12), dp(10), dp(12), dp(2));
        tabAll = tab(tabs, R.string.player_all, false);
        tabFolders = tab(tabs, R.string.player_folders, true);
        page.addView(tabs);
        EditText find = new EditText(this);
        find.setHint(R.string.player_find);
        find.setSingleLine(true);
        find.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        find.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                fill();
            }
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(dp(12), 0, dp(12), 0);
        page.addView(find, flp);

        empty = text(getString(R.string.player_empty), 15, false, secondary);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), dp(48), dp(24), 0);
        empty.setVisibility(View.GONE);
        page.addView(empty);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> tapped(i));
        page.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        page.addView(panel());
        page.setFocusableInTouchMode(true);                  // the keyboard stays away until the search is tapped
        setContentView(page);
        page.requestFocus();
        String audio = "android.permission.READ_MEDIA_AUDIO";
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(audio) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, audio}, 1);
    }

    private TextView tab(LinearLayout tabs, int label, boolean byFolder) {
        TextView t = text(getString(label), 15, true, primary);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), dp(8), dp(18), dp(8));
        t.setFocusable(true);
        t.setOnClickListener(v -> {
            folders = byFolder;
            folder = null;
            fill();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(8));
        tabs.addView(t, lp);
        return t;
    }

    /** what plays now; the controls keep their usual order also in Hebrew */
    private View panel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        g.setColor((accent & 0x00FFFFFF) | 0x22000000);
        panel.setBackground(g);
        title = text("", 17, true, primary);
        artist = text("", 13, false, secondary);
        panel.addView(title);
        panel.addView(artist);

        LinearLayout line = new LinearLayout(this);
        line.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(6), 0, 0);
        time = text("0:00", 12, false, secondary);
        length = text("0:00", 12, false, secondary);
        bar = new SeekBar(this);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int at, boolean byHand) {
                if (byHand) time.setText(clock(at));
                if (byHand && !dragging && service != null) service.seek(at);         // with the keys
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (service != null) service.seek(s.getProgress());
            }
        });
        line.addView(time);
        line.addView(bar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        line.addView(length);
        panel.addView(line);

        LinearLayout keys = new LinearLayout(this);
        keys.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        shuffle = key(keys, R.drawable.ic_shuffle, R.string.player_shuffle, 24, v -> service.shuffle(!service.shuffled()));
        word(keys, "\u221215", R.string.player_back15, v -> service.seek(service.position() - 15000));
        key(keys, R.drawable.ic_prev, R.string.player_prev, 32, v -> service.previous());
        play = key(keys, R.drawable.ic_play, R.string.player_play, 44, v -> service.toggle());
        key(keys, R.drawable.ic_next, R.string.player_next, 32, v -> service.next());
        word(keys, "+15", R.string.player_fwd15, v -> service.seek(service.position() + 15000));
        speed = word(keys, "1x", R.string.player_speed, v -> {
            int i = 0;
            while (i < SPEEDS.length && SPEEDS[i] != service.speed()) i++;
            service.speed(SPEEDS[(i + 1) % SPEEDS.length]);
        });
        panel.addView(keys);
        panel.setVisibility(View.GONE);
        return panel;
    }

    private ImageView key(LinearLayout keys, int icon, int label, int size, View.OnClickListener tap) {
        ImageView v = new ImageView(this);
        v.setImageResource(icon);
        v.setImageTintList(ColorStateList.valueOf(primary));
        int pad = dp((52 - size) / 2f);
        v.setPadding(pad, pad, pad, pad);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ready(keys, v, label, tap);
        return v;
    }

    private TextView word(LinearLayout keys, String s, int label, View.OnClickListener tap) {
        TextView v = text(s, 14, true, primary);
        v.setTextDirection(View.TEXT_DIRECTION_LTR);
        v.setGravity(Gravity.CENTER);
        ready(keys, v, label, tap);
        return v;
    }

    private void ready(LinearLayout keys, View v, int label, View.OnClickListener tap) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        v.setBackgroundResource(tv.resourceId);
        v.setContentDescription(getString(label));
        v.setFocusable(true);
        v.setOnClickListener(x -> {
            if (service == null) return;
            tap.onClick(x);
            refresh();
        });
        keys.addView(v, new LinearLayout.LayoutParams(0, dp(52), 1));
    }

    // ---------------------------------------------------------------- the list

    private void tapped(int i) {
        Object o = rows.get(i);
        if (o instanceof String) {
            folder = (String) o;
            fill();
        } else if (service != null) {
            service.play(shown, shown.indexOf(o));
            refresh();
        }
    }

    private void fill() {
        rows.clear();
        shown.clear();
        for (PlayerService.Track t : all) {
            if (folder != null && !t.folder.equals(folder)) continue;
            if (!query.isEmpty() && !(t.title + " " + t.artist).toLowerCase(Locale.ROOT).contains(query)) continue;
            shown.add(t);
        }
        if (folders && folder == null && query.isEmpty()) {
            TreeMap<String, Boolean> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (PlayerService.Track t : all) names.put(t.folder, true);
            rows.addAll(names.keySet());
        } else rows.addAll(shown);
        paint(tabAll, !folders);
        paint(tabFolders, folders);
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void paint(TextView t, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(20));
        g.setColor(on ? (accent & 0x00FFFFFF) | 0x33000000 : 0);
        t.setBackground(g);
        t.setTextColor(on ? accent : secondary);
    }

    private void load() {
        new Thread(() -> {
            final List<PlayerService.Track> found = PlayerService.all(getApplicationContext());
            handler.post(() -> {
                all = found;
                fill();
            });
        }).start();
    }

    // ---------------------------------------------------------------- what plays now

    private void refresh() {
        PlayerService.Track t = service == null ? null : service.now();
        panel.setVisibility(t == null ? View.GONE : View.VISIBLE);
        if (t == null) return;
        put(title, t.title);
        put(artist, t.artist);
        artist.setVisibility(t.artist.isEmpty() ? View.GONE : View.VISIBLE);
        int all = service.length();
        bar.setMax(all > 0 ? all : (int) t.length);
        put(length, clock(all > 0 ? all : t.length));
        if (!dragging) {
            bar.setProgress(service.position());
            put(time, clock(service.position()));
        }
        boolean on = service.playing();
        if (drawnPlaying == null || drawnPlaying != on) {
            drawnPlaying = on;
            play.setImageResource(on ? R.drawable.ic_pause : R.drawable.ic_play);
            play.setContentDescription(getString(on ? R.string.player_pause : R.string.player_play));
        }
        shuffle.setImageTintList(ColorStateList.valueOf(service.shuffled() ? accent : secondary));
        float s = service.speed();
        put(speed, (s == Math.round(s) ? String.valueOf(Math.round(s)) : String.valueOf(s)) + "x");
        if (drawn != t.id) {
            drawn = t.id;
            adapter.notifyDataSetChanged();
        }
    }

    /** only what changed: twice a second the page would otherwise be laid out again, also while nothing plays */
    private static void put(TextView v, String s) {
        if (!s.contentEquals(v.getText())) v.setText(s);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, PlayerService.class), link, BIND_AUTO_CREATE);
        load();
        handler.post(tick);
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(tick);
        unbindService(link);
        service = null;
        super.onStop();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        load();
    }

    @Override
    public void onBackPressed() {
        if (folder != null) {
            folder = null;
            fill();
        } else super.onBackPressed();
    }

    // ---------------------------------------------------------------- pieces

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
