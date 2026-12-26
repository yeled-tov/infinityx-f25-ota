package org.f25.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.TypedArray;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Key settings": short / long / double press actions for the side key and every key of the keypad.
 * Writes keys.conf in the app's device-protected files dir; f25keys (root, started by init) reads it.
 */
public class KeysActivity extends Activity {

    /** keypad keys: Linux scancode and label */
    private static final int[] F25_CODES = {249, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 522, 523, 169, 172, 158, 28, 103, 108, 105, 106, 114};
    private static final int[] F25_LABELS = {R.string.key_side, R.string.key_1, R.string.key_2, R.string.key_3, R.string.key_4,
            R.string.key_5, R.string.key_6, R.string.key_7, R.string.key_8, R.string.key_9, R.string.key_0, R.string.key_star,
            R.string.key_pound, R.string.key_call, R.string.key_home, R.string.key_back, R.string.key_ok, R.string.key_up,
            R.string.key_down, R.string.key_left, R.string.key_right, R.string.key_voldown};
    private static final int[] F21_CODES = {139, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 227, 523, 231, 158, 352, 103, 108, 105, 106};
    /** the same keys on the newer F21 */
    private static final int[] RED_CODES = {139, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 522, 523, 28, 158, 353, 103, 108, 105, 106};
    private static final int[] F21_LABELS = {R.string.key_menu, R.string.key_1, R.string.key_2, R.string.key_3, R.string.key_4,
            R.string.key_5, R.string.key_6, R.string.key_7, R.string.key_8, R.string.key_9, R.string.key_0, R.string.key_star,
            R.string.key_pound, R.string.key_call, R.string.key_back, R.string.key_ok, R.string.key_up, R.string.key_down,
            R.string.key_left, R.string.key_right};
    private static final int[] CODES = Phone.RED ? RED_CODES : Phone.F21 ? F21_CODES : F25_CODES, LABELS = Phone.F21 ? F21_LABELS : F25_LABELS;

    /** actions understood by f25keys / f25d */
    private static final String[] ACTIONS = {"", "none", "screen", "ringer_vibrate", "ringer_silent", "ringer_cycle", "torch",
            "camera", "screenshot", "app", "call", "assistant", "notifications", "quick_settings", "home", "back", "recents",
            "play_pause", "next", "previous", "volume_up", "volume_down", "mute", "dnd", "wifi", "bluetooth", "data"};
    private static final int[] ACTION_LABELS = {R.string.act_default, R.string.act_none, R.string.act_screen,
            R.string.act_ringer_vibrate, R.string.act_ringer_silent, R.string.act_ringer_cycle, R.string.act_torch,
            R.string.act_camera, R.string.act_screenshot, R.string.act_app, R.string.act_call, R.string.act_assistant,
            R.string.act_notifications, R.string.act_quick_settings, R.string.act_home, R.string.act_back,
            R.string.act_recents, R.string.act_play_pause, R.string.act_next, R.string.act_previous, R.string.act_volume_up,
            R.string.act_volume_down, R.string.act_mute, R.string.act_dnd, R.string.act_wifi, R.string.act_bluetooth,
            R.string.act_data};
    private static final String[] PRESS = {"short", "long", "double"};
    private static final int[] PRESS_LABELS = {R.string.press_short, R.string.press_long, R.string.press_double};
    private static final int PICK_CONTACT = 1;

    private final Map<Integer, String[]> map = new LinkedHashMap<>();
    private int longMs = 500, doubleMs = 300, lightMs = 5000;
    private static final int LONG = 0, DOUBLE = 1;
    /** the light of the keypad: how long after a key */
    private static final int[] LIGHT_MS = {0, 2000, 5000, 10000};
    /** the F21 has no volume keys: there the keys up and down are, unless they were given back to moving in menus */
    private boolean arrowsMove;
    private File confFile, statusFile;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int accent, secondary;
    private LinearLayout page, root;
    private TextView stateView, lastView;
    private final Map<Integer, TextView> summaries = new LinkedHashMap<>();
    private int pickCode, pickPress;
    private EditText pendingNumber;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Context de = createDeviceProtectedStorageContext();
        File dir = de.getFilesDir();
        dir.mkdirs();
        confFile = new File(dir, "keys.conf");
        statusFile = new File(dir, "keys.status");
        accent = attrColor(android.R.attr.colorAccent);
        secondary = attrColor(android.R.attr.textColorSecondary);
        load();
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    // ---------------------------------------------------------------- file

    private static String readText(File f) {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && out.size() < 65536) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private void load() {
        for (String line : readText(confFile).split("\n")) {
            String[] p = line.trim().split("\\s+", 4);
            if (p.length == 2 && p[0].equals("long_ms")) longMs = num(p[1], longMs);
            else if (p.length == 2 && p[0].equals("double_ms")) doubleMs = num(p[1], doubleMs);
            else if (p.length == 2 && p[0].equals("light_ms")) lightMs = num(p[1], lightMs);
            else if (p.length == 2 && p[0].equals("arrows")) arrowsMove = p[1].equals("move");
            else if (p.length >= 3) {
                int code = num(p[0], -1);
                int press = indexOf(PRESS, p[1]);
                if (code <= 0 || press < 0) continue;
                String[] a = slots(code);
                a[press] = p[2] + (p.length == 4 ? " " + p[3] : "");
            }
        }
    }

    private String[] slots(int code) {
        String[] a = map.get(code);
        if (a == null) {
            a = new String[3];
            map.put(code, a);
        }
        return a;
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        sb.append("long_ms ").append(longMs).append('\n');
        sb.append("double_ms ").append(doubleMs).append('\n');
        if (lightMs != 5000) sb.append("light_ms ").append(lightMs).append('\n');
        if (arrowsMove) sb.append("arrows move\n");
        for (Map.Entry<Integer, String[]> e : map.entrySet()) {
            for (int i = 0; i < 3; i++) {
                String v = e.getValue()[i];
                if (v != null && !v.isEmpty()) sb.append(e.getKey()).append(' ').append(PRESS[i]).append(' ').append(v).append('\n');
            }
        }
        File tmp = new File(confFile.getParentFile(), "keys.conf.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException ignored) {
            return;
        }
        tmp.renameTo(confFile);
    }

    private static int num(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return -1;
    }

    // ---------------------------------------------------------------- labels

    private String keyLabel(int code) {
        int i = -1;
        for (int k = 0; k < CODES.length; k++) if (CODES[k] == code) i = k;
        return i >= 0 ? getString(LABELS[i]) : getString(R.string.key_code, code);
    }

    private String actionLabel(String v) {
        if (v == null || v.isEmpty()) return getString(R.string.act_default);
        String[] p = v.split(" ", 2);
        if (p[0].equals("app") && p.length == 2) {
            ComponentName cn = ComponentName.unflattenFromString(p[1]);
            String name = p[1];
            if (cn != null) {
                try {
                    name = getPackageManager().getApplicationLabel(
                            getPackageManager().getApplicationInfo(cn.getPackageName(), 0)).toString();
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }
            return getString(R.string.act_app_named, name);
        }
        if (p[0].equals("call") && p.length == 2) return getString(R.string.act_call_named, p[1]);
        int i = indexOf(ACTIONS, p[0]);
        return i >= 0 ? getString(ACTION_LABELS[i]) : v;
    }

    private String summary(int code) {
        String[] a = map.get(code);
        StringBuilder sb = new StringBuilder();
        if (a != null) {
            for (int i = 0; i < 3; i++) {
                if (a[i] == null || a[i].isEmpty()) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(getString(PRESS_LABELS[i])).append(": ").append(actionLabel(a[i]));
            }
        }
        return sb.length() > 0 ? sb.toString() : getString(R.string.keys_unchanged);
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

    private void card(int title) {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(14), dp(18), dp(12));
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

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(page);

        card(R.string.keys_title);
        TextView hint = text(getString(R.string.keys_hint), 13, false, secondary);
        root.addView(hint);
        stateView = text("", 14, true, 0);
        stateView.setPadding(0, dp(10), 0, 0);
        root.addView(stateView);
        lastView = text("", 13, false, secondary);
        lastView.setPadding(0, dp(4), 0, 0);
        root.addView(lastView);

        if (Phone.F21) {
            card(R.string.keys_arrows);
            root.addView(text(getString(R.string.keys_arrows_hint), 13, false, secondary));
            choice(new String[]{getString(R.string.keys_arrows_volume), getString(R.string.keys_arrows_move)}, arrowsMove ? 1 : 0,
                    new Chosen() {
                        @Override
                        public void at(int i) {
                            arrowsMove = i == 1;
                            save();
                        }
                    });
        }

        // on the F25 it is Android that lights the keypad (f25d.sh, lamp_apply); on the F21 f25keys, if it found the lamp
        if (!Phone.F21 || readText(statusFile).contains("light=1")) {
            card(R.string.keys_light);
            root.addView(text(getString(R.string.keys_light_hint), 13, false, secondary));
            String[] names = new String[LIGHT_MS.length];
            int now = LIGHT_MS.length - 1;
            for (int i = LIGHT_MS.length - 1; i >= 0; i--) {
                names[i] = LIGHT_MS[i] == 0 ? getString(R.string.keys_light_never) : getString(R.string.keys_light_s, LIGHT_MS[i] / 1000);
                if (lightMs <= LIGHT_MS[i]) now = i;
            }
            choice(names, now, new Chosen() {
                @Override
                public void at(int i) {
                    lightMs = LIGHT_MS[i];
                    save();
                }
            });
        }

        card(R.string.keys_list);
        for (int i = 0; i < CODES.length; i++) keyRow(CODES[i]);

        card(R.string.keys_timing);
        timing(R.string.keys_long_ms, 300, 1000, 50, LONG);
        timing(R.string.keys_double_ms, 200, 600, 50, DOUBLE);
        Button reset = new Button(this);
        reset.setText(R.string.keys_reset_all);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(KeysActivity.this)
                        .setMessage(R.string.keys_reset_confirm)
                        .setPositiveButton(R.string.keys_reset_ok, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                map.clear();
                                save();
                                refresh();
                            }
                        })
                        .setNegativeButton(R.string.dlg_cancel, null)
                        .show();
            }
        });
        root.addView(reset);
        return scroll;
    }

    private void keyRow(final int code) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, dp(10));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        box.setBackgroundResource(tv.resourceId);
        box.addView(text(keyLabel(code), 16, false, 0));
        TextView s = text(summary(code), 13, false, secondary);
        summaries.put(code, s);
        box.addView(s);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePress(code);
            }
        });
        root.addView(box);
    }

    private interface Chosen {
        void at(int i);
    }

    private void choice(String[] names, int now, final Chosen then) {
        RadioGroup g = new RadioGroup(this);
        g.setPadding(0, dp(6), 0, 0);
        for (int i = 0; i < names.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(i + 1);
            b.setText(names[i]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            b.setMinHeight(dp(44));
            g.addView(b, new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        g.check(now + 1);
        g.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int id) {
                if (id > 0) then.at(id - 1);
            }
        });
        root.addView(g);
    }

    private void timing(final int title, final int min, int max, final int step, final int what) {
        final TextView label = text("", 15, false, 0);
        label.setPadding(0, dp(8), 0, 0);
        root.addView(label);
        SeekBar bar = new SeekBar(this);
        bar.setMax((max - min) / step);
        int cur = what == LONG ? longMs : doubleMs;
        bar.setProgress((cur - min) / step);
        label.setText(getString(title, cur));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                label.setText(getString(title, min + p * step));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                int v = min + s.getProgress() * step;
                if (what == LONG) longMs = v;
                else doubleMs = v;
                save();
            }
        });
        root.addView(bar);
    }

    private void refresh() {
        for (Map.Entry<Integer, TextView> e : summaries.entrySet()) e.getValue().setText(summary(e.getKey()));
    }

    // ---------------------------------------------------------------- dialogs

    private void choosePress(final int code) {
        final String[] a = slots(code);
        String[] items = new String[4];
        for (int i = 0; i < 3; i++) items[i] = getString(PRESS_LABELS[i]) + ": " + actionLabel(a[i]);
        items[3] = getString(R.string.keys_reset_key);
        new AlertDialog.Builder(this)
                .setTitle(keyLabel(code))
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 3) {
                            map.remove(code);
                            save();
                            refresh();
                        } else {
                            chooseAction(code, which);
                        }
                    }
                })
                .show();
    }

    /** an action for something that is blocked in this phone is not offered */
    private boolean offered(String act) {
        switch (act) {
            case "wifi": return !EditionActivity.isBlocked(this, "no_wifi", "no_net");
            case "data": return !EditionActivity.isBlocked(this, "no_data", "no_net");
            case "bluetooth": return !EditionActivity.isBlocked(this, "no_bluetooth");
            case "camera": return !EditionActivity.isBlocked(this, "no_camera");
            case "assistant": return !EditionActivity.isBlocked(this, "no_gms", "no_search");
            default: return true;
        }
    }

    private void chooseAction(final int code, final int press) {
        final List<String> acts = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < ACTIONS.length; i++) {
            if (!offered(ACTIONS[i])) continue;
            acts.add(ACTIONS[i]);
            names.add(getString(ACTION_LABELS[i]));
        }
        String[] items = names.toArray(new String[0]);
        String cur = slots(code)[press];
        int checked = cur == null ? 0 : Math.max(0, acts.indexOf(cur.split(" ", 2)[0]));
        new AlertDialog.Builder(this)
                .setTitle(keyLabel(code) + " · " + getString(PRESS_LABELS[press]))
                .setSingleChoiceItems(items, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        String act = acts.get(which);
                        if (act.equals("app")) chooseApp(code, press);
                        else if (act.equals("call")) chooseNumber(code, press);
                        else set(code, press, act);
                    }
                })
                .setNegativeButton(R.string.dlg_cancel, null)
                .show();
    }

    private void set(int code, int press, String value) {
        slots(code)[press] = value.isEmpty() ? null : value;
        String[] a = map.get(code);
        if (a != null && a[0] == null && a[1] == null && a[2] == null) map.remove(code);
        save();
        refresh();
    }

    private void chooseApp(final int code, final int press) {
        PackageManager pm = getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        final List<ResolveInfo> apps = new ArrayList<>(pm.queryIntentActivities(i, 0));
        final List<String> labels = new ArrayList<>();
        final Collator col = Collator.getInstance();
        final Map<ResolveInfo, String> names = new LinkedHashMap<>();
        for (ResolveInfo r : apps) names.put(r, r.loadLabel(pm).toString());
        Collections.sort(apps, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo x, ResolveInfo y) {
                return col.compare(names.get(x), names.get(y));
            }
        });
        for (ResolveInfo r : apps) labels.add(names.get(r));
        new AlertDialog.Builder(this)
                .setTitle(R.string.act_app)
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        ResolveInfo r = apps.get(which);
                        set(code, press, "app " + r.activityInfo.packageName + "/" + r.activityInfo.name);
                    }
                })
                .setNegativeButton(R.string.dlg_cancel, null)
                .show();
    }

    private void chooseNumber(final int code, final int press) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText num = new EditText(this);
        num.setInputType(InputType.TYPE_CLASS_PHONE);
        num.setHint(R.string.keys_number_hint);
        num.setGravity(Gravity.START);
        String cur = slots(code)[press];
        if (cur != null && cur.startsWith("call ")) num.setText(cur.substring(5));
        box.addView(num);
        Button pick = new Button(this);
        pick.setText(R.string.keys_pick_contact);
        box.addView(pick);
        pickCode = code;
        pickPress = press;
        pendingNumber = num;
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_PICK,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI), PICK_CONTACT);
                } catch (RuntimeException ignored) {
                }
            }
        });
        new AlertDialog.Builder(this)
                .setTitle(R.string.act_call)
                .setView(box)
                .setPositiveButton(R.string.keys_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String n = num.getText().toString().replaceAll("[^0-9+*#]", "");
                        if (!n.isEmpty()) set(code, press, "call " + n);
                    }
                })
                .setNegativeButton(R.string.dlg_cancel, null)
                .show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_CONTACT || res != RESULT_OK || data == null || data.getData() == null || pendingNumber == null) return;
        Uri uri = data.getData();
        try (Cursor c = getContentResolver().query(uri,
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (c != null && c.moveToFirst()) pendingNumber.setText(c.getString(0));
        } catch (RuntimeException ignored) {
        }
    }

    // ---------------------------------------------------------------- status

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            Map<String, String> st = new LinkedHashMap<>();
            for (String line : readText(statusFile).split("\n")) {
                int eq = line.indexOf('=');
                if (eq > 0) st.put(line.substring(0, eq), line.substring(eq + 1).trim());
            }
            String state = st.get("state");
            int res;
            if (state == null) res = R.string.keys_state_none;
            else if (state.equals("grabbed")) res = R.string.keys_state_active;
            else if (state.equals("busy")) res = R.string.keys_state_busy;
            else if (state.equals("nodevice")) res = R.string.keys_state_nodevice;
            else res = R.string.keys_state_idle;
            stateView.setText(res);
            stateView.setTextColor(state != null && state.equals("busy") ? 0xFFD32F2F : accent);
            String last = st.get("last");
            if (last != null) {
                String[] p = last.split(" ");
                int code = num(p[0], 0);
                lastView.setText(code > 0 ? getString(R.string.keys_last, keyLabel(code)) : getString(R.string.keys_last_none));
            } else {
                lastView.setText(R.string.keys_last_none);
            }
            handler.postDelayed(this, 1000);
        }
    };
}
