package org.f25.settings;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Settings screen for the Qin F25 build. It only writes /data/user_de/0/org.f25.settings/files/f25.conf
 * ("key=number" lines); the f25d service (root, started by init) validates and applies the values and
 * writes back "status" with the phone's stock values and what was applied.
 */
public class MainActivity extends Activity {

    // hands-free speech enhancement field values (see f25d.sh)
    private static final String[] NR_DB = {"23", "20.5", "18", "15.5", "13", "10.5", "8", null}; // field 0..7, 7 = off
    private static final String[] EXP_DB = {"3", "9", "12", "15"};                              // field 0..3
    private static final int[] AGC_ORDER = {1, 3, 2, 0};                                        // slider position to field value
    private static final int ES_MIN = 3, ES_STEP = 2, ES_POSITIONS = 14;                        // field 3..29

    private final Map<String, Integer> conf = new LinkedHashMap<>();
    private final Map<String, String> status = new LinkedHashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private File confFile, statusFile;
    private TextView statusView;
    private int stockNr = 1, stockExp = 3, stockMic = 6, stockAgc = 1, stockEs = 13;
    private Row nrRow, expRow, micRow, agcRow, esRow;
    private long savedAt;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Context de = createDeviceProtectedStorageContext();
        File dir = de.getFilesDir();
        dir.mkdirs();
        confFile = new File(dir, "f25.conf");
        statusFile = new File(dir, "status");
        readStatus();
        readConf();
        setContentView(buildUi());
    }

    // ---------------------------------------------------------------- data

    private static Map<String, String> readKv(File f) {
        Map<String, String> m = new LinkedHashMap<>();
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n = in.read(buf);
            if (n <= 0) return m;
            for (String line : new String(buf, 0, n, StandardCharsets.UTF_8).split("\n")) {
                int eq = line.indexOf('=');
                if (eq > 0) m.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (IOException ignored) {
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
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : conf.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        File tmp = new File(confFile.getParentFile(), "f25.conf.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            statusView.setText(e.toString());
            return;
        }
        tmp.renameTo(confFile);
        savedAt = System.currentTimeMillis();
        statusView.setText(R.string.status_saved);
        handler.removeCallbacks(checkStatus);
        handler.postDelayed(checkStatus, 1500);
    }

    private final Runnable checkStatus = new Runnable() {
        private int tries;

        @Override
        public void run() {
            readStatus();
            long applied = num(status.get("applied"), 0) * 1000L;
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

    // ---------------------------------------------------------------- UI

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
        if (color != 0) t.setTextColor(color);
        return t;
    }

    private LinearLayout root;

    private void header(int res) {
        TextView t = text(getString(res), 15, true, attrColor(android.R.attr.colorAccent));
        t.setPadding(0, dp(24), 0, dp(8));
        root.addView(t);
    }

    private void hint(int res) {
        TextView t = text(getString(res), 13, false, attrColor(android.R.attr.textColorSecondary));
        t.setPadding(0, 0, 0, dp(8));
        root.addView(t);
    }

    /** one slider: title, "now / phone default", bar, min and max labels */
    private class Row {
        final TextView value;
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
            root.addView(text(getString(title), 16, false, 0));
            value = text("", 13, false, attrColor(android.R.attr.textColorSecondary));
            root.addView(value);
            bar = new SeekBar(MainActivity.this);
            bar.setMax(positions - 1);
            bar.setPadding(dp(8), dp(8), dp(8), dp(4));
            root.addView(bar);
            LinearLayout ends = new LinearLayout(MainActivity.this);
            ends.setOrientation(LinearLayout.HORIZONTAL);
            TextView lo = text(minLabel, 12, false, attrColor(android.R.attr.textColorSecondary));
            TextView hi = text(maxLabel, 12, false, attrColor(android.R.attr.textColorSecondary));
            hi.setGravity(Gravity.END);
            ends.addView(lo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ends.addView(hi, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ends.setPadding(dp(8), 0, dp(8), dp(12));
            root.addView(ends);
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
            value.setText(getString(R.string.now, labeler.label(field)) + "   ·   "
                    + getString(R.string.stock, labeler.label(stockField)));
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
        s.setPadding(0, dp(8), 0, 0);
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

    private void linkRow(int title, int summary, final String... actions) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(8));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        box.setBackgroundResource(tv.resourceId);
        box.addView(text(getString(title), 16, false, 0));
        box.addView(text(getString(summary), 13, false, attrColor(android.R.attr.textColorSecondary)));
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

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(32));
        scroll.addView(root);

        statusView = text("", 13, true, attrColor(android.R.attr.colorAccent));
        statusView.setPadding(0, dp(8), 0, 0);

        header(R.string.sec_speaker);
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
        root.addView(statusView);

        header(R.string.sec_calls);
        switchRow(R.string.ims_title, R.string.ims_summary, "ims_fix");
        linkRow(R.string.volte_title, R.string.volte_summary,
                Settings.ACTION_DATA_ROAMING_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS);
        linkRow(R.string.wfc_title, R.string.wfc_summary,
                "android.settings.WIFI_CALLING_SETTINGS", Settings.ACTION_DATA_ROAMING_SETTINGS);

        header(R.string.sec_other);
        switchRow(R.string.cts_title, R.string.cts_summary, "cts");
        switchRow(R.string.pcs_title, R.string.pcs_summary, "pcs_fix");
        return scroll;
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
