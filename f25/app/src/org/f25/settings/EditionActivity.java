package org.f25.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Which phone this will be: open, blocked by choice, or kosher. It is the home screen of a new phone until the choice is
 * made; later it opens only by a code in the dialer. It only asks: f25ed.sh, which runs as root, checks the code and does
 * the blocking, and tells what is in force in the file "edition".
 */
public class EditionActivity extends CardsActivity {
    static final int OPEN = 1, CUSTOM = 2, MEDIA = 3, KOSHER = 4;

    /** the names of the blocks in f25ed.sh, in the groups of the page */
    private static final Object[][] GROUPS = {
            {R.string.ed_group_net, "no_net", "no_wifi", "no_data", "no_hotspot", "no_bluetooth", "no_vpn"},
            {R.string.ed_group_apps, "no_play", "no_apk", "no_install", "no_gms", "no_browser", "no_uninstall"},
            {R.string.ed_group_media, "no_sms", "no_camera", "no_gallery", "no_recorder", "no_files"},
            {R.string.ed_group_system, "no_usb", "no_accounts", "no_reset"},
    };

    private static final int PAGE_CHOOSE = 0, PAGE_CUSTOM = 1, PAGE_CODES = 2, PAGE_WORKING = 3;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Boolean> picked = new LinkedHashMap<>();
    private final Map<String, Switch> switches = new HashMap<>();
    private int at = PAGE_CHOOSE, edition;
    private String menuCode = "", devCode = "";
    private String typedMenu = "", typedAgain = "", typedDev = "";

    /** a new phone speaks Hebrew before anybody chose a language */
    @Override
    protected void attachBaseContext(Context c) {
        if (fresh(c)) {
            Locale hebrew = new Locale("iw", "IL");
            Locale.setDefault(hebrew);                       // decides on which side texts begin
            Configuration k = new Configuration(c.getResources().getConfiguration());
            k.setLocale(hebrew);
            c = c.createConfigurationContext(k);
        }
        super.attachBaseContext(c);
    }

    private static Map<String, String> state(Context c) {
        return MainActivity.readKv(Conf.file(c, "edition"));
    }

    private static boolean fresh(Context c) {
        return "1".equals(state(c).get("fresh"));
    }

    /** the name of the edition that was chosen for this phone; null where nobody chose */
    static String chosen(Context c) {
        String e = state(c).get("edition");
        return e != null && e.matches("[1-4]") ? title(c, Integer.parseInt(e)) : null;
    }

    static String title(Context c, int edition) {
        int[] t = {R.string.ed_open, R.string.ed_open, R.string.ed_custom, R.string.ed_media, R.string.ed_kosher};
        return c.getString(t[Math.max(0, Math.min(t.length - 1, edition))]);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Map<String, String> m = state(this);
        for (Object[] g : GROUPS) for (int i = 1; i < g.length; i++) picked.put((String) g[i], "1".equals(m.get(g[i])));
        if (b != null) {
            at = b.getInt("at");
            edition = b.getInt("edition");
            for (String k : picked.keySet()) picked.put(k, b.getBoolean(k));
        }
        if (!fresh(this) && !"open".equals(m.get("phase")) && at != PAGE_WORKING) finish();   // only the code opens it
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("at", at);
        b.putInt("edition", edition);
        for (Map.Entry<String, Boolean> e : picked.entrySet()) b.putBoolean(e.getKey(), e.getValue());
    }

    @Override
    void build() {
        switch (at) {
            case PAGE_CUSTOM:
                custom();
                break;
            case PAGE_CODES:
                codes();
                break;
            case PAGE_WORKING:
                working();
                break;
            default:
                choose();
        }
    }

    private void go(int page) {
        at = page;
        rebuild();
    }

    // ---------------------------------------------------------------- the four phones

    private void choose() {
        TextView t = text(getString(R.string.ed_title), 26, true, primary);
        t.setPadding(dp(4), dp(20), dp(4), dp(4));
        page.addView(t);
        TextView s = text(getString(fresh(this) ? R.string.ed_title_sum : R.string.ed_change_sum, title(this, now())), 15, false, secondary);
        s.setPadding(dp(4), 0, dp(4), dp(12));
        page.addView(s);
        phone(OPEN, R.string.ed_open, R.string.ed_open_sum, 0xFF1E8E3E);
        phone(CUSTOM, R.string.ed_custom, R.string.ed_custom_sum, 0xFF1A73E8);
        phone(MEDIA, R.string.ed_media, R.string.ed_media_sum, 0xFFE37400);
        phone(KOSHER, R.string.ed_kosher, R.string.ed_kosher_sum, 0xFF5F6368);
    }

    private int now() {
        try {
            return Integer.parseInt(state(this).get("edition"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void phone(int which, int title, int summary, int colour) {
        card(0);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setFocusable(true);
        View dot = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(4));
        g.setColor(colour);
        dot.setBackground(g);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(46));
        dlp.setMarginEnd(dp(14));
        root.addView(dot, dlp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(getString(title), 19, true, primary));
        texts.addView(text(getString(summary), 14, false, secondary));
        root.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        root.setForeground(getDrawable(tv.resourceId));
        root.setOnClickListener(v -> {
            edition = which;
            if (which == CUSTOM) go(PAGE_CUSTOM);
            else next();
        });
    }

    // ---------------------------------------------------------------- blocking by choice

    private void custom() {
        heading(R.string.ed_custom, R.string.ed_custom_hint);
        switches.clear();
        for (Object[] g : GROUPS) {
            card((Integer) g[0]);
            for (int i = 1; i < g.length; i++) {
                final String name = (String) g[i];
                int title = getResources().getIdentifier("ed_" + name, "string", getPackageName());
                Switch s = toggle(title, 0, picked.get(name), on -> {
                    picked.put(name, on);
                    follow();
                });
                switches.put(name, s);
            }
        }
        follow();
        LinearLayout bar = buttons();
        big(bar, R.string.ed_back, false, v -> go(PAGE_CHOOSE));
        big(bar, R.string.ed_next, true, v -> {
            if (!picked.containsValue(true)) Toast.makeText(this, R.string.ed_nothing, Toast.LENGTH_LONG).show();
            else next();
        });
    }

    /** without internet there is no Wi-Fi and no mobile data; without installing there are no APK files and no store */
    private void follow() {
        cover("no_net", "no_wifi", "no_data", "no_hotspot", "no_vpn", "no_browser");
        cover("no_install", "no_apk");
        cover("no_gms", "no_play");
    }

    private void cover(String big, String... small) {
        boolean on = picked.get(big);
        for (String s : small) {
            Switch w = switches.get(s);
            if (w == null) continue;
            w.setEnabled(!on);
            if (on) w.setChecked(true);
        }
    }

    // ---------------------------------------------------------------- codes

    private void next() {
        if ("1".equals(state(this).get("code"))) sure();
        else go(PAGE_CODES);
    }

    private void codes() {
        heading(R.string.ed_codes, R.string.ed_codes_sum);
        card(R.string.ed_code_menu);
        note(getString(R.string.ed_code_menu_sum));
        final EditText a = digits(R.string.ed_code, typedMenu, s -> typedMenu = s), b = digits(R.string.ed_code_again, typedAgain, s -> typedAgain = s);
        card(R.string.ed_code_dev);
        note(getString(R.string.ed_code_dev_sum));
        final EditText c = digits(R.string.ed_code, typedDev, s -> typedDev = s);
        LinearLayout bar = buttons();
        big(bar, R.string.ed_back, false, v -> go(edition == CUSTOM ? PAGE_CUSTOM : PAGE_CHOOSE));
        big(bar, R.string.ed_next, true, v -> {
            String x = a.getText().toString(), y = b.getText().toString(), z = c.getText().toString();
            if (x.length() < 4) wrong(a, R.string.ed_code_short);
            else if (!x.equals(y)) wrong(b, R.string.ed_code_differs);
            else if (taken(x)) wrong(a, R.string.ed_code_taken);
            else if (z.length() < 4) wrong(c, R.string.ed_code_short);
            else if (z.equals(x)) wrong(c, R.string.ed_code_same);
            else if (taken(z)) wrong(c, R.string.ed_code_taken);
            else {
                menuCode = x;
                devCode = z;
                sure();
            }
        });
    }

    /** codes that Android itself answers to */
    private static boolean taken(String s) {
        return s.matches("4636|7780|2664|0588|0842|225|426|759|8351|8350|7262626|2432546|3646633");
    }

    private void wrong(EditText e, int why) {
        e.setError(getString(why));
        e.requestFocus();
    }

    private interface Typed {
        void now(String s);
    }

    /** the page is built again whenever it is shown: what was typed is kept */
    private EditText digits(int hint, String was, Typed typed) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        e.setText(was);
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                typed.now(s.toString());
            }
        });
        root.addView(e);
        return e;
    }

    // ---------------------------------------------------------------- the decision

    private void sure() {
        StringBuilder s = new StringBuilder(getString(R.string.ed_sure_sum));
        if (edition != OPEN) s.append("\n\n").append(getString(R.string.ed_sure_blocked));
        new AlertDialog.Builder(this).setTitle(getString(R.string.ed_sure, title(this, edition))).setMessage(s)
                .setPositiveButton(R.string.ed_yes, (d, w) -> send()).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void send() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("act", "choose");
        m.put("want", String.valueOf(edition));
        if (edition == CUSTOM) for (Map.Entry<String, Boolean> e : picked.entrySet()) if (e.getValue()) m.put(e.getKey(), "1");
        if (!menuCode.isEmpty()) m.put("new_menu", menuCode);
        if (!devCode.isEmpty()) m.put("new_dev", devCode);
        go(PAGE_WORKING);
        MainActivity.writeKv(Conf.file(this, "edition.req"), m);
        handler.postDelayed(watch, 500);
    }

    private void working() {
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        ProgressBar p = new ProgressBar(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(56));
        lp.setMargins(0, dp(120), 0, dp(24));
        page.addView(p, lp);
        TextView t = text(getString(R.string.ed_working), 20, true, primary), s = text(getString(R.string.ed_working_sum), 15, false, secondary);
        t.setGravity(Gravity.CENTER);
        s.setGravity(Gravity.CENTER);
        page.addView(t);
        page.addView(s);
    }

    private final Runnable watch = new Runnable() {
        private int waited;

        @Override
        public void run() {
            String phase = state(EditionActivity.this).get("phase");
            boolean no = "refused".equals(phase) || "failed".equals(phase) || "need_code".equals(phase);
            if (no || ++waited > 120 && !"working".equals(phase) && !"restarting".equals(phase)) {
                waited = 0;
                Toast.makeText(EditionActivity.this, "refused".equals(phase) ? R.string.ed_refused : R.string.ed_failed, Toast.LENGTH_LONG).show();
                go(PAGE_CHOOSE);
                return;
            }
            handler.postDelayed(this, 500);
        }
    };

    // ---------------------------------------------------------------- pieces

    private void heading(int title, int summary) {
        TextView t = text(getString(title), 24, true, primary);
        t.setPadding(dp(4), dp(16), dp(4), dp(4));
        page.addView(t);
        TextView s = text(getString(summary), 14, false, secondary);
        s.setPadding(dp(4), 0, dp(4), dp(8));
        page.addView(s);
    }

    private LinearLayout buttons() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.END);
        bar.setPadding(0, dp(10), 0, 0);
        page.addView(bar);
        return bar;
    }

    private void big(LinearLayout bar, int label, boolean main, View.OnClickListener tap) {
        TextView t = text(getString(label), 17, true, main ? 0xFFFFFFFF : accent);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(26), dp(12), dp(26), dp(12));
        t.setFocusable(true);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(26));
        g.setColor(main ? 0xFF1A73E8 : 0);
        t.setBackground(g);
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        t.setForeground(getDrawable(tv.resourceId));
        t.setOnClickListener(tap);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(8));
        bar.addView(t, lp);
    }

    @Override
    public void onBackPressed() {
        if (at == PAGE_WORKING) return;
        if (at == PAGE_CODES) go(edition == CUSTOM ? PAGE_CUSTOM : PAGE_CHOOSE);
        else if (at == PAGE_CUSTOM) go(PAGE_CHOOSE);
        else if (!fresh(this)) finish();                     // a new phone has nowhere to go back to
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(watch);
        if (isFinishing() && at != PAGE_WORKING && !fresh(this)) {
            Map<String, String> m = new HashMap<>();
            m.put("act", "close");
            MainActivity.writeKv(Conf.file(this, "edition.req"), m);
        }
        super.onDestroy();
    }
}
