package org.f25.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Settings screen for the Qin F25 build. It only writes /data/user_de/0/org.f25.settings/files/f25.conf
 * ("key=number" lines); the f25d service (root, started by init) validates and applies the values and
 * writes back "status" (phone defaults, versions), "ota" (update progress), "available" and "changelog".
 * Requests (check / install / restart) are "key=unix time" lines that f25d handles once.
 */
public class MainActivity extends Activity {

    // hands-free speech enhancement field values (see f25d.sh)
    private static final String[] NR_DB = {"23", "20.5", "18", "15.5", "13", "10.5", "8", null}; // field 0..7, 7 = off
    private static final String[] EXP_DB = {"3", "9", "12", "15"};                              // field 0..3
    private static final int[] AGC_ORDER = {1, 3, 2, 0};                                        // slider position to field value
    private static final int ES_MIN = 3, ES_STEP = 2, ES_POSITIONS = 14;                        // field 3..29
    private static final String CHANGELOG_URL = "https://github.com/yeled-tov/infinityx-f25-ota/blob/main/"
            + (Phone.F21 ? "CHANGELOG-F21.md" : "CHANGELOG.md");
    private static final Pattern INFINITY = Pattern.compile("Infinity-X-([0-9.]+)-gsi-([0-9.]+)");
    private static final int CHANGELOG_LINES = 14;
    private static final long AUTO_CHECK_MS = 10 * 60 * 1000L;

    private final Map<String, Integer> conf = new LinkedHashMap<>();
    private final Map<String, String> status = new LinkedHashMap<>();
    private Map<String, String> ota = new LinkedHashMap<>();
    private Map<String, String> avail = new LinkedHashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private File confFile, statusFile, otaFile, availFile, changelogFile;
    private TextView statusView;
    private int stockNr = 1, stockExp = 3, stockMic = 6, stockAgc = 1, stockEs = 13;
    private Row nrRow, expRow, micRow, agcRow, esRow;
    private long savedAt, requestAt;
    private int accent, secondary;

    private TextView updTitle, updSub, updSlot, updState, updAvail, updRecheck, updChangelog, updMore;
    private ProgressBar updProgress;
    private Button updButton;
    private boolean changelogOpen;
    private LinearLayout banner;              // highlighted row at the very top when an update is waiting
    private TextView bannerTitle, bannerSub;
    private Button bannerBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Context de = createDeviceProtectedStorageContext();
        File dir = de.getFilesDir();
        dir.mkdirs();
        confFile = new File(dir, "f25.conf");
        statusFile = new File(dir, "status");
        otaFile = new File(dir, "ota");
        availFile = new File(dir, "available");
        changelogFile = new File(dir, "changelog");
        accent = attrColor(android.R.attr.colorAccent);
        secondary = attrColor(android.R.attr.textColorSecondary);
        readStatus();
        readConf();
        setContentView(buildUi());
        refreshUpdates();
    }

    @Override
    protected void onResume() {
        super.onResume();
        readConf();
        autoCheck();
        handler.post(poll);
    }

    /**
     * What the update section shows comes from the last check, and once an update was found the button installs
     * instead of checking. So look again (quietly) whenever the screen opens and that check is older than
     * AUTO_CHECK_MS: the update shown is always the newest one, also when another one came out since (installing
     * always takes the newest one, from any older update).
     */
    private void autoCheck() {
        if (EditionActivity.offline(this)) return;
        Map<String, String> o = readKv(otaFile);
        String phase = o.containsKey("phase") ? o.get("phase") : "idle";
        if (busy(phase) || "ready_reboot".equals(phase) || "commit_done".equals(phase)) return;
        if ("1".equals(status.get("onslot"))) return;
        long checked = lnum(readKv(availFile).get("checked"), 0) * 1000L;
        if (Math.abs(System.currentTimeMillis() - checked) < AUTO_CHECK_MS) return;
        conf.put("auto_req", (int) (System.currentTimeMillis() / 1000));
        writeConf();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    // ---------------------------------------------------------------- data

    static String readText(File f, int max) {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && out.size() < max) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    static Map<String, String> readKv(File f) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String line : readText(f, 65536).split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) m.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        return m;
    }

    private static int num(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return def;
        }
    }

    private static long lnum(String s, long def) {
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return def;
        }
    }

    private void readStatus() {
        status.clear();
        status.putAll(readKv(statusFile));
        stockNr = num(status.get("stock_nr"), stockNr);
        stockExp = num(status.get("stock_exp"), stockExp);
        stockMic = num(status.get("stock_mic"), stockMic);
        stockAgc = num(status.get("stock_agc"), stockAgc);
        stockEs = num(status.get("stock_es"), stockEs);
    }

    private void readConf() {
        Map<String, String> m = readKv(confFile);
        // defaults = what f25d applies when nothing was chosen yet
        conf.put("nr", num(m.get("nr"), 4));
        conf.put("exp", num(m.get("exp"), 1));
        conf.put("mic", num(m.get("mic"), stockMic));
        conf.put("agc", num(m.get("agc"), stockAgc));
        conf.put("es", num(m.get("es"), 99));
        conf.put("ims_fix", num(m.get("ims_fix"), 1));
        conf.put("cts", num(m.get("cts"), 1));
        conf.put("pcs_fix", num(m.get("pcs_fix"), 1));
        conf.put("ui_boost", num(m.get("ui_boost"), 1));
        for (String k : new String[]{"check_req", "auto_req", "ota_req", "commit_req", "reboot_req"}) {
            conf.put(k, num(m.get(k), 0));
        }
    }

    /** only the keys of this screen; the others in the file belong to other screens (Conf) */
    private boolean writeConf() {
        Object[] kv = new Object[conf.size() * 2];
        int i = 0;
        for (Map.Entry<String, Integer> e : conf.entrySet()) {
            kv[i++] = e.getKey();
            kv[i++] = e.getValue();
        }
        return Conf.set(this, kv);
    }

    static boolean writeKv(File f, Map<String, ?> values) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, ?> e : values.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            return false;
        }
        return tmp.renameTo(f);
    }

    private void save() {
        if (!writeConf()) {
            statusView.setText(R.string.status_no_service);
            return;
        }
        savedAt = System.currentTimeMillis();
        statusView.setText(R.string.status_saved);
        handler.removeCallbacks(checkStatus);
        handler.postDelayed(checkStatus, 1500);
    }

    /** ask f25d for something: KEY=<unix time> */
    private void request(String key) {
        conf.put(key, (int) (System.currentTimeMillis() / 1000));
        requestAt = System.currentTimeMillis();
        writeConf();
        refreshUpdates();
    }

    private final Runnable checkStatus = new Runnable() {
        private int tries;

        @Override
        public void run() {
            readStatus();
            long applied = lnum(status.get("applied"), 0) * 1000L;
            if (applied >= savedAt - 2000) {
                tries = 0;
                if ("after-call".equals(status.get("reload"))) statusView.setText(R.string.status_after_call);
                else statusView.setText(R.string.status_applied);
            } else if (++tries < 6) {
                handler.postDelayed(this, 1000);
            } else {
                tries = 0;
                statusView.setText(R.string.status_no_service);
            }
        }
    };

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            readStatus();
            ota = readKv(otaFile);
            avail = readKv(availFile);
            refreshUpdates();
            handler.postDelayed(this, 2000);
        }
    };

    // ---------------------------------------------------------------- labels

    private String nrLabel(int field) {
        String v = NR_DB[Math.max(0, Math.min(7, field))];
        return v == null ? getString(R.string.off) : getString(R.string.db, v);
    }

    private String expLabel(int field) {
        return getString(R.string.db, EXP_DB[Math.max(0, Math.min(3, field))]);
    }

    private String micLabel(int field) {
        return getString(R.string.db_plus, String.valueOf(field));
    }

    private String agcLabel(int field) {
        switch (field) {
            case 0: return getString(R.string.agc_10);
            case 2: return getString(R.string.agc_6_10);
            case 3: return getString(R.string.agc_0_10);
            default: return getString(R.string.agc_off);
        }
    }

    private String esLabel(int field) {
        return getString(R.string.db, String.valueOf(-62 + 2 * field));
    }

    // ---------------------------------------------------------------- UI helpers

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private int attrColor(int attr) {
        TypedArray a = obtainStyledAttributes(new int[]{attr});
        int c = a.getColor(0, 0xFF808080);
        a.recycle();
        return c;
    }

    private TextView text(String s, float sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(color != 0 ? color : attrColor(android.R.attr.textColorPrimary));
        t.setTextDirection(View.TEXT_DIRECTION_LOCALE);      // also when a Hebrew line begins with an English word
        return t;
    }

    private LinearLayout page;   // the scrolling column
    private LinearLayout root;   // the card being filled

    /** a rounded, lightly tinted card; the helpers below add to it */
    private void card(int title) {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(14), dp(18), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(24));
        g.setColor((accent & 0x00FFFFFF) | 0x1C000000);
        root.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(10));
        page.addView(root, lp);
        TextView t = text(getString(title), 18, true, accent);
        t.setPadding(0, 0, 0, dp(6));
        root.addView(t);
    }

    private void hint(int res) {
        TextView t = text(getString(res), 13, false, secondary);
        t.setPadding(0, 0, 0, dp(10));
        root.addView(t);
    }

    private void gap(int h) {
        View v = new View(this);
        root.addView(v, new LinearLayout.LayoutParams(1, dp(h)));
    }

    /** one slider: title and current value, bar, min and max labels, phone default */
    private class Row {
        final TextView value, stock;
        final SeekBar bar;
        final Labeler labeler;
        final Mapper mapper;
        final String key;
        final int stockField;

        Row(int title, String key, int positions, Mapper mapper, Labeler labeler, int stockField,
            String minLabel, String maxLabel) {
            this.key = key;
            this.mapper = mapper;
            this.labeler = labeler;
            this.stockField = stockField;
            LinearLayout top = new LinearLayout(MainActivity.this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(text(getString(title), 16, false, 0),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            value = text("", 16, true, accent);
            top.addView(value);
            top.setPadding(0, dp(8), 0, 0);
            root.addView(top);
            bar = new SeekBar(MainActivity.this);
            bar.setMax(positions - 1);
            bar.setPadding(dp(4), dp(10), dp(4), dp(6));
            root.addView(bar);
            LinearLayout ends = new LinearLayout(MainActivity.this);
            ends.setOrientation(LinearLayout.HORIZONTAL);
            TextView lo = text(minLabel, 12, false, secondary);
            TextView hi = text(maxLabel, 12, false, secondary);
            hi.setGravity(Gravity.END);
            ends.addView(lo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ends.addView(hi, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            root.addView(ends);
            stock = text("", 12, false, secondary);
            stock.setPadding(0, dp(2), 0, dp(10));
            root.addView(stock);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int p, boolean user) {
                    show(Row.this.mapper.field(p));
                }

                @Override
                public void onStartTrackingTouch(SeekBar s) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar s) {
                    int f = Row.this.mapper.field(s.getProgress());
                    conf.put(Row.this.key, "es".equals(Row.this.key) && f == stockEs ? 99 : f);
                    save();
                }
            });
            set(conf.get(key));
        }

        void set(int field) {
            if ("es".equals(key) && field == 99) field = stockEs;
            bar.setProgress(mapper.position(field));
            show(field);
        }

        void show(int field) {
            value.setText(labeler.label(field));
            stock.setText(getString(R.string.stock, labeler.label(stockField)));
        }
    }

    private interface Labeler {
        String label(int field);
    }

    private interface Mapper {
        int field(int position);

        int position(int field);
    }

    private void switchRow(int title, int summary, final String key) {
        Switch s = new Switch(this);
        s.setText(getString(title));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        s.setChecked(conf.get(key) == 1);
        s.setPadding(0, dp(8), 0, dp(2));
        s.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton v, boolean on) {
                conf.put(key, on ? 1 : 0);
                save();
            }
        });
        root.addView(s);
        hint(summary);
    }

    /** the two that RingService does while the phone rings; both off = the service is off */
    private void ringSwitch(int title, int summary, final String key) {
        Switch s = new Switch(this);
        s.setText(getString(title));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        s.setChecked(Conf.get(this, key, 0) == 1);
        s.setPadding(0, dp(8), 0, dp(2));
        s.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton v, boolean on) {
                Conf.set(MainActivity.this, key, on ? 1 : 0);
                RingService.enable(MainActivity.this);
            }
        });
        root.addView(s);
        hint(summary);
    }

    private static final int[] LEVELS = {0, 90, 85, 80, 70};         // same order as the string array charge_levels

    private void chargeRows() {
        root.addView(text(getString(R.string.charge_title), 16, false, 0));
        android.widget.RadioGroup g = new android.widget.RadioGroup(this);
        final int[] ids = new int[LEVELS.length];
        String[] labels = getResources().getStringArray(R.array.charge_levels);
        int now = Conf.get(this, "charge_limit", 0);
        final Button full = new Button(this);
        for (int i = 0; i < LEVELS.length; i++) {
            android.widget.RadioButton b = new android.widget.RadioButton(this);
            b.setId(ids[i] = View.generateViewId());
            b.setText(labels[i]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            g.addView(b);
            if (LEVELS[i] == now) g.check(ids[i]);
        }
        g.setOnCheckedChangeListener(new android.widget.RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.RadioGroup group, int id) {
                for (int i = 0; i < ids.length; i++) {
                    if (ids[i] != id) continue;
                    Conf.set(MainActivity.this, "charge_limit", LEVELS[i]);
                    full.setVisibility(LEVELS[i] == 0 ? View.GONE : View.VISIBLE);
                }
            }
        });
        root.addView(g);
        hint(R.string.charge_hint);
        full.setText(R.string.charge_full);
        full.setAllCaps(false);
        full.setVisibility(now == 0 ? View.GONE : View.VISIBLE);
        full.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Conf.request(MainActivity.this, "full_req");
                android.widget.Toast.makeText(MainActivity.this, R.string.charge_full_done, android.widget.Toast.LENGTH_LONG).show();
            }
        });
        root.addView(full);
    }

    private void openRow(int title, int summary, final Intent page) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, dp(10));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        box.setBackgroundResource(tv.resourceId);
        box.addView(text(getString(title) + "  \u203a", 16, false, 0));
        box.addView(text(getString(summary), 13, false, secondary));
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(page);
                } catch (ActivityNotFoundException ignored) {
                }
            }
        });
        root.addView(box);
    }

    private void linkRow(int title, int summary, final String... actions) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, dp(10));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        box.setBackgroundResource(tv.resourceId);
        box.addView(text(getString(title) + "  ›", 16, false, 0));
        box.addView(text(getString(summary), 13, false, secondary));
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                for (String a : actions) {
                    try {
                        startActivity(new Intent(a));
                        return;
                    } catch (ActivityNotFoundException ignored) {
                    }
                }
            }
        });
        root.addView(box);
    }

    // ---------------------------------------------------------------- screens

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(page);

        final boolean offline = EditionActivity.offline(this);      // what is blocked in this phone is not shown
        if (!offline) {
            buildBanner();
            buildUpdates();
        }

        card(R.string.sec_speaker);
        hint(R.string.speaker_hint);
        nrRow = new Row(R.string.nr_title, "nr", 8,
                new Mapper() {
                    public int field(int p) { return 7 - p; }
                    public int position(int f) { return 7 - f; }
                }, new Labeler() { public String label(int f) { return nrLabel(f); } }, stockNr, getString(R.string.off), getString(R.string.db, "23"));
        expRow = new Row(R.string.exp_title, "exp", 4,
                new Mapper() {
                    public int field(int p) { return p; }
                    public int position(int f) { return f; }
                }, new Labeler() { public String label(int f) { return expLabel(f); } }, stockExp, getString(R.string.db, "3"), getString(R.string.db, "15"));
        micRow = new Row(R.string.mic_title, "mic", 16,
                new Mapper() {
                    public int field(int p) { return p; }
                    public int position(int f) { return f; }
                }, new Labeler() { public String label(int f) { return micLabel(f); } }, stockMic, getString(R.string.db_plus, "0"), getString(R.string.db_plus, "15"));
        agcRow = new Row(R.string.agc_title, "agc", 4,
                new Mapper() {
                    public int field(int p) { return AGC_ORDER[p]; }
                    public int position(int f) {
                        for (int i = 0; i < AGC_ORDER.length; i++) if (AGC_ORDER[i] == f) return i;
                        return 0;
                    }
                }, new Labeler() { public String label(int f) { return agcLabel(f); } }, stockAgc, getString(R.string.agc_off), getString(R.string.agc_10));
        esRow = new Row(R.string.es_title, "es", ES_POSITIONS,
                new Mapper() {
                    public int field(int p) { return ES_MIN + ES_STEP * p; }
                    public int position(int f) { return Math.max(0, Math.min(ES_POSITIONS - 1, (f - ES_MIN) / ES_STEP)); }
                }, new Labeler() { public String label(int f) { return esLabel(f); } }, stockEs, getString(R.string.es_strong), getString(R.string.es_weak));
        hint(R.string.es_hint);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button rec = new Button(this);
        rec.setText(R.string.btn_recommended);
        rec.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyPreset(4, 1, stockMic, stockAgc);
            }
        });
        Button stock = new Button(this);
        stock.setText(R.string.btn_stock);
        stock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyPreset(stockNr, stockExp, stockMic, stockAgc);
            }
        });
        buttons.addView(rec, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        buttons.addView(stock, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(buttons);
        statusView = text("", 13, true, accent);
        statusView.setPadding(0, dp(6), 0, 0);
        root.addView(statusView);

        card(R.string.sec_calls);
        switchRow(R.string.ims_title, R.string.ims_summary, "ims_fix");
        if (!EditionActivity.isBlocked(this, "no_data", "no_net")) linkRow(R.string.volte_title, R.string.volte_summary,
                Settings.ACTION_DATA_ROAMING_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS);
        if (!EditionActivity.isBlocked(this, "no_wifi", "no_net")) linkRow(R.string.wfc_title, R.string.wfc_summary,
                "android.settings.WIFI_CALLING_SETTINGS", Settings.ACTION_DATA_ROAMING_SETTINGS);

        openRow(R.string.cf_title, R.string.cf_link_sum, new Intent(this, ContactsFixActivity.class));

        card(R.string.sec_quiet);
        openRow(R.string.modes_title, R.string.modes_link_sum, new Intent(this, ModesActivity.class));
        if (Phone.feelsMotion(this)) {
            ringSwitch(R.string.flip_title, R.string.flip_summary, "flip_mute");
            ringSwitch(R.string.lift_title, R.string.lift_summary, "lift_quiet");
        }
        Intent bcr = getPackageManager().getLaunchIntentForPackage("com.chiller3.bcr");
        if (bcr != null) openRow(R.string.rec_title, R.string.rec_summary, bcr);

        if (!offline) card(R.string.sec_screen);
        if (!offline) openRow(R.string.hold_link_title, R.string.hold_link_sum, new Intent(this, TranslateSettingsActivity.class));

        card(R.string.sec_battery);
        chargeRows();

        card(R.string.sec_home);
        linkRow(R.string.homeset_title, R.string.homeset_summary, "org.f25.settings.HOME_SETTINGS");
        openRow(R.string.zmanim_title, R.string.zmanim_link_sum, new Intent(this, ZmanimActivity.class));

        card(R.string.sec_other);
        if (!EditionActivity.isBlocked(this, "no_gms")) switchRow(R.string.cts_title, R.string.cts_summary, "cts");
        if (!EditionActivity.isBlocked(this, "no_gms")) openRow(R.string.rh_title, R.string.rh_link_sum, new Intent(this, RootActivity.class));
        switchRow(R.string.pcs_title, R.string.pcs_summary, "pcs_fix");
        switchRow(R.string.ui_title, R.string.ui_summary, "ui_boost");
        return scroll;
    }

    /** A bold accent row pinned above every card; shown only when an update is waiting or ready to reboot. */
    private void buildBanner() {
        banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(dp(16), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        // in a dark theme the accent is a light colour: white letters could not be read on it
        int letters = Color.luminance(accent) > 0.21f ? 0xFF1F1F1F : 0xFFFFFFFF;
        bg.setColor(accent);
        bg.setCornerRadius(dp(16));
        banner.setBackground(bg);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        bannerTitle = text("", 16, true, letters);
        bannerSub = text("", 13, false, letters);
        bannerSub.setAlpha(0.92f);
        col.addView(bannerTitle);
        col.addView(bannerSub);
        banner.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        bannerBtn = new Button(this);
        bannerBtn.setAllCaps(false);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(letters);
        btnBg.setCornerRadius(dp(22));
        bannerBtn.setBackground(btnBg);
        bannerBtn.setTextColor(accent);
        bannerBtn.setMinimumWidth(0);
        bannerBtn.setPadding(dp(18), dp(6), dp(18), dp(6));
        banner.addView(bannerBtn);

        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        page.addView(banner, lp);
    }

    private void buildUpdates() {
        card(R.string.sec_updates);
        updTitle = text("", 21, true, 0);
        root.addView(updTitle);
        updSub = text("", 13, false, secondary);
        root.addView(updSub);
        updSlot = text(getString(R.string.upd_on_slot), 13, true, 0xFFE65100);
        updSlot.setPadding(0, dp(8), 0, 0);
        root.addView(updSlot);
        updState = text("", 14, false, 0);
        updState.setPadding(0, dp(10), 0, dp(4));
        root.addView(updState);
        updProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        updProgress.setMax(100);
        root.addView(updProgress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        updAvail = text("", 15, true, accent);
        updAvail.setPadding(0, dp(10), 0, dp(4));
        root.addView(updAvail);
        updRecheck = text(getString(R.string.upd_check_again), 13, true, accent);
        updRecheck.setPadding(0, 0, 0, dp(6));
        updRecheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                request("check_req");
            }
        });
        root.addView(updRecheck);
        updChangelog = text("", 13, false, 0);
        updChangelog.setLineSpacing(0, 1.15f);
        root.addView(updChangelog);
        updMore = text("", 13, true, accent);
        updMore.setPadding(0, dp(6), 0, dp(6));
        updMore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                changelogOpen = !changelogOpen;
                refreshUpdates();
            }
        });
        root.addView(updMore);
        gap(6);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        updButton = new Button(this);
        row.addView(updButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3));
        Button web = new Button(this);
        web.setText(R.string.btn_history);
        web.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String page = readKv(availFile).get("page");         // where this phone's updates come from
                if (page == null || !page.startsWith("https://github.com/")) page = CHANGELOG_URL;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(page)));
                } catch (ActivityNotFoundException ignored) {
                }
            }
        });
        row.addView(web, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        root.addView(row);
    }

    private static boolean busy(String phase) {
        return "checking".equals(phase) || "downloading".equals(phase) || "verifying".equals(phase)
                || "installing".equals(phase) || "committing".equals(phase);
    }

    private void refreshUpdates() {
        if (updTitle == null) return;
        int cur = num(status.get("update"), -1);
        updTitle.setText(cur > 0 ? getString(R.string.upd_installed, cur) : getString(R.string.upd_installed_unknown));
        StringBuilder sub = new StringBuilder();
        Matcher m = INFINITY.matcher(status.containsKey("infinity") ? status.get("infinity") : "");
        if (m.find()) sub.append(getString(R.string.upd_sub_inf, m.group(1), m.group(2)));
        String android = status.get("android");
        if (android != null && !android.isEmpty()) {
            if (sub.length() > 0) sub.append("  ·  ");
            sub.append(getString(R.string.upd_android, android));
        }
        String edition = EditionActivity.chosen(this);
        if (edition != null) sub.append(sub.length() > 0 ? "  \u00b7  " : "").append(edition);
        updSub.setText(sub);
        updSub.setVisibility(sub.length() > 0 ? View.VISIBLE : View.GONE);

        String phase = ota.containsKey("phase") ? ota.get("phase") : "idle";
        String msg = ota.containsKey("msg") ? ota.get("msg") : "";
        int pct = num(ota.get("pct"), 0);
        boolean onSlot = "1".equals(status.get("onslot"));
        boolean working = busy(phase);

        // a request the service has not answered (older builds have no updater service)
        if (requestAt > 0) {
            long answered = lnum(ota.get("t"), 0) * 1000L;
            if (answered >= requestAt - 2000) {
                requestAt = 0;
            } else if (System.currentTimeMillis() - requestAt > 8000) {
                requestAt = 0;
                msg = getString(R.string.upd_no_service);
                phase = "error";
            } else {
                working = true;
                if (msg.isEmpty() || !busy(phase)) msg = getString(R.string.upd_asking);
            }
        }

        updSlot.setVisibility(onSlot && !"committing".equals(phase) && !"commit_done".equals(phase) ? View.VISIBLE : View.GONE);
        updState.setText(msg);
        updState.setVisibility(msg.isEmpty() ? View.GONE : View.VISIBLE);
        updState.setTextColor("error".equals(phase) ? 0xFFD32F2F : updSub.getCurrentTextColor());
        if ("commit_done".equals(phase) || "ready_reboot".equals(phase)) updState.setTextColor(accent);
        updProgress.setVisibility(working ? View.VISIBLE : View.GONE);
        updProgress.setIndeterminate(working && (pct <= 0 || "checking".equals(phase) || "verifying".equals(phase)));
        updProgress.setProgress(pct);

        final int an = num(avail.get("update"), -1);
        boolean newer = an > 0 && (cur < 0 || an > cur);
        if (an > 0) {
            String v = avail.containsKey("version") ? avail.get("version") : getString(R.string.upd_installed, an);
            long size = lnum(avail.get("size"), 0);
            long delta = lnum(avail.get("delta_size"), 0);
            String line = !newer ? getString(R.string.upd_latest)
                    : delta > 0 ? getString(R.string.upd_available_delta, v, String.valueOf(Math.max(1, delta / 1048576)))
                    : getString(R.string.upd_available, v, String.valueOf(size / 1048576));
            long checked = lnum(avail.get("checked"), 0);
            if (checked > 0) {
                line += "\n" + getString(R.string.upd_checked,
                        DateFormat.getDateFormat(this).format(new Date(checked * 1000)) + " "
                                + DateFormat.getTimeFormat(this).format(new Date(checked * 1000)));
            }
            updAvail.setText(line);
            updAvail.setVisibility(View.VISIBLE);
        } else {
            updAvail.setVisibility(View.GONE);
        }
        // the button installs when an update is shown, so checking again needs its own link
        updRecheck.setVisibility(newer && !working && !"ready_reboot".equals(phase) && !"commit_done".equals(phase)
                && !onSlot ? View.VISIBLE : View.GONE);

        String cl = readText(changelogFile, 65536).trim();
        if (cl.isEmpty()) {
            updChangelog.setVisibility(View.GONE);
            updMore.setVisibility(View.GONE);
        } else {
            String[] lines = cl.split("\n");
            boolean longText = lines.length > CHANGELOG_LINES;
            if (longText && !changelogOpen) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < CHANGELOG_LINES; i++) sb.append(lines[i]).append('\n');
                updChangelog.setText(sb.toString().trim() + " …");
            } else {
                updChangelog.setText(cl);
            }
            updChangelog.setVisibility(View.VISIBLE);
            updMore.setText(changelogOpen ? R.string.upd_show_less : R.string.upd_show_all);
            updMore.setVisibility(longText ? View.VISIBLE : View.GONE);
        }

        updButton.setEnabled(!working);
        if (working) {
            updButton.setText(R.string.btn_busy);
            updButton.setOnClickListener(null);
        } else if ("ready_reboot".equals(phase) || "commit_done".equals(phase)) {
            updButton.setText(R.string.btn_reboot);
            updButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirm(getString(R.string.dlg_reboot_title), getString(R.string.dlg_reboot_msg),
                            getString(R.string.btn_reboot), "reboot_req");
                }
            });
        } else if (onSlot && "error".equals(phase)) {
            updButton.setText(R.string.btn_retry_commit);
            updButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    request("commit_req");
                }
            });
        } else if (newer) {
            updButton.setText(getString(R.string.btn_install, an));
            final long size = lnum(avail.get("delta_size"), 0) > 0 ? lnum(avail.get("delta_size"), 0) : lnum(avail.get("size"), 0);
            updButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirm(getString(R.string.dlg_install_title, an),
                            getString(R.string.dlg_install_msg, String.valueOf(Math.max(1, size / 1048576))),
                            getString(R.string.dlg_install_ok), "ota_req");
                }
            });
        } else {
            updButton.setText(R.string.btn_check);
            updButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    request("check_req");
                }
            });
        }

        refreshBanner(phase, newer, working, onSlot, an);
    }

    /** The top banner mirrors the one action that matters right now: install the waiting update, or reboot. */
    private void refreshBanner(String phase, boolean newer, boolean working, boolean onSlot, final int an) {
        if (banner == null) return;
        if ("ready_reboot".equals(phase) || "commit_done".equals(phase)) {
            bannerTitle.setText(R.string.banner_ready_title);
            bannerSub.setText(R.string.banner_ready_sub);
            bannerBtn.setText(R.string.btn_reboot);
            bannerBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vw) {
                    confirm(getString(R.string.dlg_reboot_title), getString(R.string.dlg_reboot_msg),
                            getString(R.string.btn_reboot), "reboot_req");
                }
            });
            banner.setVisibility(View.VISIBLE);
        } else if (newer && !working && !onSlot) {
            final long size = lnum(avail.get("delta_size"), 0) > 0
                    ? lnum(avail.get("delta_size"), 0) : lnum(avail.get("size"), 0);
            bannerTitle.setText(R.string.banner_avail_title);
            bannerSub.setText(avail.containsKey("version") ? avail.get("version") : getString(R.string.upd_installed, an));
            bannerBtn.setText(R.string.btn_update_now);
            bannerBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vw) {
                    confirm(getString(R.string.dlg_install_title, an),
                            getString(R.string.dlg_install_msg, String.valueOf(Math.max(1, size / 1048576))),
                            getString(R.string.dlg_install_ok), "ota_req");
                }
            });
            banner.setVisibility(View.VISIBLE);
        } else {
            banner.setVisibility(View.GONE);
        }
    }

    private void confirm(String title, String msg, String ok, final String key) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton(ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        request(key);
                    }
                })
                .setNegativeButton(R.string.dlg_cancel, null)
                .show();
    }

    private void applyPreset(int nr, int exp, int mic, int agc) {
        conf.put("nr", nr);
        conf.put("exp", exp);
        conf.put("mic", mic);
        conf.put("agc", agc);
        conf.put("es", 99);
        nrRow.set(nr);
        expRow.set(exp);
        micRow.set(mic);
        agcRow.set(agc);
        esRow.set(99);
        save();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
