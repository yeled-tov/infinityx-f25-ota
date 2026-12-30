package org.f25.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which phone this will be: open, filtered, blocked by choice, or kosher. It is the home screen of a new phone until the
 * choice is made; later it opens only by its code in the dialer (EditionReceiver). It only asks: f25ed.sh, which runs as root, checks the
 * code and does the blocking, and tells what is in force in the file "edition".
 *
 * The same page is also built as an app of its own, to show it to people (f25/demo): that one has no
 * permission at all, writes no request, and ends with a picture of the phone that would have come out.
 */
public class EditionActivity extends CardsActivity {
    static final int OPEN = 1, CUSTOM = 2, MEDIA = 3, KOSHER = 4, FILTERED = 5, SHOP = 6;
    static final String FILTER = "filter", STORE = "store";

    /** the names of the blocks in f25ed.sh, in the groups of the page */
    private static final Object[][] GROUPS = {
            {R.string.ed_group_net, "no_net", "no_wifi", "no_data", "no_roaming", "no_hotspot", "no_bluetooth", "no_vpn"},
            {R.string.ed_group_apps, "no_play", "no_apk", "no_install", "no_uninstall", "no_gms", "no_browser", "no_youtube", "no_search"},
            {R.string.ed_group_media, "no_sms", "no_camera", "no_gallery", "no_recorder", "no_files"},
            {R.string.ed_group_system, "no_usb", "no_accounts", "no_location", "no_time", "no_reset"},
    };
    /** the first one of a line takes the others with it */
    private static final String[][] COVERS = {
            {"no_net", "no_wifi", "no_data", "no_roaming", "no_hotspot", "no_vpn", "no_browser", "no_youtube", "no_search"},
            {"no_data", "no_roaming"},
            {"no_install", "no_apk"},
            {"no_gms", "no_play", "no_search"},
    };
    /** what the kosher phones block; the same as preset() in f25ed.sh (tests/editions/unit.sh compares them) */
    private static final String PRESET_3 = "no_net no_wifi no_data no_hotspot no_vpn no_play no_apk no_install no_gms no_browser no_accounts no_uninstall no_reset";
    private static final String PRESET_4 = "no_net no_wifi no_data no_hotspot no_vpn no_play no_apk no_install no_gms no_browser no_sms no_camera no_gallery no_usb no_accounts no_uninstall no_reset";

    private static final int PAGE_CHOOSE = 0, PAGE_CUSTOM = 1, PAGE_WORKING = 3, PAGE_SURE = 4, PAGE_GET = 5, PAGE_WIFI = 6,
            PAGE_RESULT = 7, PAGE_SMS = 8, PAGE_NUMBER = 9, PAGE_BACK = 10, PAGE_PLAYER = 11;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Boolean> picked = new LinkedHashMap<>();
    private final Map<String, Switch> switches = new HashMap<>();
    private int at = PAGE_CHOOSE, edition;
    private boolean noSms;                                   // the kosher phone with a camera: with messages or without
    private boolean player;                                  // the other kosher phone: with a player or without
    private String dealer;                                   // the shop for kosher apps: the number of the marketer
    private boolean onlyNumber;                              // and only that is changed, not the phone

    /** a new phone speaks Hebrew before anybody chose a language */
    @Override
    protected void attachBaseContext(Context c) {
        if (fresh(c) || "1".equals(state(c).get("filter_first"))) {
            Locale hebrew = new Locale("iw", "IL");
            Locale.setDefault(hebrew);                       // decides on which side texts begin
            Configuration k = new Configuration(c.getResources().getConfiguration());
            k.setLocale(hebrew);
            c = c.createConfigurationContext(k);
        }
        super.attachBaseContext(c);
    }

    /** the app that only shows how it looks */
    private static boolean demo(Context c) {
        return !"org.f25.settings".equals(c.getPackageName());
    }

    private static Map<String, String> state(Context c) {
        return demo(c) ? new HashMap<String, String>() : MainActivity.readKv(Conf.file(c, "edition"));
    }

    private static boolean fresh(Context c) {
        return demo(c) || "1".equals(state(c).get("fresh"));
    }

    /** the name of the edition that was chosen for this phone; null where nobody chose */
    static String chosen(Context c) {
        String e = state(c).get("edition");
        return e != null && e.matches("[1-6]") ? title(c, Integer.parseInt(e)) : null;
    }

    /** is one of these (by their names in f25ed.sh) blocked in this phone? */
    static boolean isBlocked(Context c, String... items) {
        Map<String, String> m = state(c);
        for (String i : items) if ("1".equals(m.get(i))) return true;
        return false;
    }

    /** no way to the internet at all */
    static boolean offline(Context c) {
        return isBlocked(c, "no_net") || isBlocked(c, "no_wifi") && isBlocked(c, "no_data");
    }

    /** the name of a block, as in the list of them */
    static int label(Context c, String item) {
        return c.getResources().getIdentifier("ed_" + (FILTER.equals(item) || STORE.equals(item) ? "item_" + item : item), "string", "org.f25.settings");
    }

    static String title(Context c, int edition) {
        int[] t = {R.string.ed_open, R.string.ed_open, R.string.ed_custom, R.string.ed_media, R.string.ed_kosher, R.string.ed_filter, R.string.ed_store};
        return c.getString(t[Math.max(0, Math.min(t.length - 1, edition))]);
    }

    private static int colour(int edition) {
        return new int[]{0xFF1E8E3E, 0xFF1E8E3E, 0xFF1A73E8, 0xFFE37400, 0xFF5F6368, 0xFF00838F, 0xFF7B1FA2}[edition];
    }

    private static int icon(int edition) {
        return new int[]{R.drawable.ic_ed_open, R.drawable.ic_ed_open, R.drawable.ic_ed_custom, R.drawable.ic_ed_media, R.drawable.ic_ed_kosher,
                R.drawable.ic_ed_filter, R.drawable.ic_ed_store}[edition];
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Map<String, String> m = state(this);
        picked.put(FILTER, "1".equals(m.get(FILTER)));
        for (Object[] g : GROUPS) for (int i = 1; i < g.length; i++) picked.put((String) g[i], "1".equals(m.get(g[i])));
        if (b != null) {
            at = b.getInt("at");
            edition = b.getInt("edition");
            noSms = b.getBoolean("noSms");
            player = b.getBoolean("player");
            dealer = b.getString("dealer");
            onlyNumber = b.getBoolean("onlyNumber");
            for (String k : picked.keySet()) picked.put(k, b.getBoolean(k));
        }
        if (again()) at = PAGE_GET;
        else if ("working".equals(m.get("phase")) || "restarting".equals(m.get("phase"))) {      // as after a factory reset
            at = PAGE_WORKING;
            handler.postDelayed(watch, 500);
        } else if (!fresh(this) && !"open".equals(m.get("phase")) && at != PAGE_WORKING) finish();   // only the code opens it
        else if ("1".equals(m.get("back")) && (at == PAGE_CHOOSE || at == PAGE_BACK)) {
            at = PAGE_BACK;
            handler.postDelayed(returned, 1000);
        } else if (at == PAGE_BACK) at = PAGE_CHOOSE;
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("at", at);
        b.putInt("edition", edition);
        b.putBoolean("noSms", noSms);
        b.putBoolean("player", player);
        b.putString("dealer", dealer);
        b.putBoolean("onlyNumber", onlyNumber);
        for (Map.Entry<String, Boolean> e : picked.entrySet()) b.putBoolean(e.getKey(), e.getValue());
    }

    @Override
    void build() {
        switch (at) {
            case PAGE_CUSTOM:
                custom();
                break;
            case PAGE_SMS:
                sms();
                break;
            case PAGE_PLAYER:
                player();
                break;
            case PAGE_NUMBER:
                number();
                break;
            case PAGE_SURE:
                sure();
                break;
            case PAGE_GET:
                get();
                break;
            case PAGE_WIFI:
                wifi();
                break;
            case PAGE_WORKING:
                working();
                break;
            case PAGE_RESULT:
                result();
                break;
            case PAGE_BACK:
                back();
                break;
            default:
                choose();
        }
    }

    private void go(int page) {
        at = page;
        rebuildFromTop();
    }

    // ---------------------------------------------------------------- the six phones

    private void choose() {
        if (demo(this)) {
            TextView d = text(getString(R.string.ed_demo), 13, true, 0xFFFFFFFF);
            d.setGravity(Gravity.CENTER);
            d.setPadding(dp(12), dp(7), dp(12), dp(7));
            d.setBackground(round(0xFF3C4043, 18));
            page.addView(d);
        }
        TextView t = text(getString(R.string.ed_title), 26, true, primary);
        t.setPadding(dp(4), dp(14), dp(4), dp(2));
        page.addView(t);
        TextView s = text(getString(fresh(this) ? R.string.ed_title_sum : R.string.ed_change_sum, title(this, now())), 14, false, secondary);
        s.setPadding(dp(4), 0, dp(4), dp(8));
        page.addView(s);
        phone(OPEN, R.string.ed_open_sum);
        if (canFilter()) phone(FILTERED, R.string.ed_filter_sum);
        if (demo(this) || STORE_FILE.exists()) phone(SHOP, R.string.ed_store_sum);
        phone(CUSTOM, R.string.ed_custom_sum);
        phone(MEDIA, R.string.ed_media_sum);
        phone(KOSHER, R.string.ed_kosher_sum);
        if (!fresh(this) && now() == SHOP) {
            String n = DealerService.number(this);
            tile(R.drawable.ic_ed_store, colour(SHOP), getString(R.string.ed_dealer), n.isEmpty() ? getString(R.string.ed_dealer_none) : getString(R.string.ed_dealer_now, n), v -> {
                onlyNumber = true;
                go(PAGE_NUMBER);
            });
        }
        // the shop is here, by its code: it can see that the phone is what it should be
        if (!fresh(this) && now() > 0) {
            tile(R.drawable.ic_ed_done, 0xFF5F6368, getString(R.string.ck_title), getString(R.string.ck_sum), v -> startActivity(new Intent(this, CheckActivity.class)));
        }
    }

    private boolean canFilter() {
        return demo(this) || FILTER_FILE.exists();
    }

    private int now() {
        try {
            return Integer.parseInt(state(this).get("edition"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void phone(int which, int summary) {
        tile(icon(which), colour(which), title(this, which), getString(summary), v -> {
            edition = which;
            if (which == CUSTOM) go(PAGE_CUSTOM);
            else if (which == MEDIA) go(PAGE_SMS);
            else if (which == KOSHER) go(PAGE_PLAYER);
            else if (which == SHOP) {
                onlyNumber = false;
                go(PAGE_NUMBER);
            }
            else next();
        });
    }

    /** a big coloured card that is one choice */
    private void tile(int icon, int colour, String title, String summary, View.OnClickListener l) {
        card(0);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setFocusable(true);
        root.setPadding(dp(14), dp(12), dp(14), dp(12));
        root.setBackground(round((colour & 0x00FFFFFF) | 0x1F000000, 24));
        ((LinearLayout.LayoutParams) root.getLayoutParams()).setMargins(0, dp(4), 0, dp(6));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(48), dp(48));
        blp.setMarginEnd(dp(14));
        root.addView(badge(icon, colour, 48), blp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 18, true, primary));
        texts.addView(text(summary, 13, false, secondary));
        root.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        root.setForeground(getDrawable(tv.resourceId));
        root.setOnClickListener(l);
    }

    /** the kosher phone comes with a player or without. The player itself is an app that the shop put in, with the flashing program */
    private void player() {
        heading(R.string.ed_kosher, R.string.ed_player_ask);
        tile(R.drawable.ic_note, colour(MEDIA), getString(R.string.ed_player_yes), getString(R.string.ed_player_yes_sum), v -> {
            player = true;
            next();
        });
        tile(R.drawable.ic_ed_no_player, colour(KOSHER), getString(R.string.ed_player_no), getString(R.string.ed_player_no_sum), v -> {
            player = false;
            next();
        });
        if (!demo(this) && !"1".equals(state(this).get("music"))) {
            card(0);
            note(getString(R.string.ed_player_none));
        }
        big(buttons(), R.string.ed_back, false, v -> go(PAGE_CHOOSE));
    }

    /** the kosher phone with a camera comes with text messages or without */
    private void sms() {
        heading(R.string.ed_media, R.string.ed_sms_ask);
        tile(R.drawable.ic_ed_sms, colour(MEDIA), getString(R.string.ed_sms_yes), getString(R.string.ed_sms_yes_sum), v -> {
            noSms = false;
            next();
        });
        tile(R.drawable.ic_ed_no_sms, colour(KOSHER), getString(R.string.ed_sms_no), getString(R.string.ed_sms_no_sum), v -> {
            noSms = true;
            next();
        });
        big(buttons(), R.string.ed_back, false, v -> go(PAGE_CHOOSE));
    }

    /**
     * The number of the marketer: who signs up on this phone is signed up as a customer of this marketer. DealerService writes
     * it into the page of the shop for kosher apps.
     */
    private void number() {
        heading(R.string.ed_dealer, R.string.ed_dealer_ask);
        card(0);
        if (dealer == null) dealer = DealerService.number(this);
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});      // the shop takes a longer one for the code of a friend
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setGravity(Gravity.CENTER);
        e.setTextSize(30);
        e.setText(dealer);
        e.setSelection(dealer.length());
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { dealer = s.toString(); }
        });
        root.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        note(getString(R.string.ed_dealer_note));
        LinearLayout bar = buttons();
        big(bar, R.string.ed_back, false, v -> go(PAGE_CHOOSE));
        big(bar, onlyNumber ? R.string.ed_dealer_save : R.string.ed_next, true, v -> {
            if (!onlyNumber) {
                next();
                return;
            }
            DealerService.again(this);
            long before = Conf.file(this, "edition").lastModified();
            ask("act", "dealer", "dealer", dealer);
            v.setEnabled(false);
            handler.postDelayed(() -> saved(before, 20), 300);
        });
        e.requestFocus();
    }

    /** says that the number was saved only when it was: the time of the menu may be over */
    private void saved(long before, int left) {
        if (isFinishing() || isDestroyed()) return;
        boolean answered = Conf.file(this, "edition").lastModified() != before;
        if (!answered && left > 0) {
            handler.postDelayed(() -> saved(before, left - 1), 400);
            return;
        }
        if (answered && !"refused".equals(state(this).get("phase"))) {
            Toast.makeText(this, R.string.ed_dealer_saved, Toast.LENGTH_LONG).show();
            if (at == PAGE_NUMBER) go(PAGE_CHOOSE);
            return;
        }
        new AlertDialog.Builder(this).setMessage(answered ? R.string.ed_refused : R.string.ed_failed)
                .setPositiveButton(android.R.string.ok, null).setOnDismissListener(d -> finish()).show();
    }

    /** the page before the decision */
    private int before() {
        return edition == CUSTOM ? PAGE_CUSTOM : edition == MEDIA ? PAGE_SMS : edition == KOSHER ? PAGE_PLAYER : edition == SHOP ? PAGE_NUMBER : PAGE_CHOOSE;
    }

    // ---------------------------------------------------------------- blocking by choice

    private int label(String item) {
        return label(this, item);
    }

    private Switch block(String name, int summary) {
        Switch s = toggle(label(name), summary, picked.get(name), on -> {
            picked.put(name, on);
            follow();
        });
        switches.put(name, s);
        return s;
    }

    private void custom() {
        heading(R.string.ed_custom, R.string.ed_custom_hint);
        switches.clear();
        if (canFilter()) {
            card(R.string.ed_group_filter);
            block(FILTER, R.string.ed_item_filter_sum);
        }
        for (Object[] g : GROUPS) {
            card((Integer) g[0]);
            for (int i = 1; i < g.length; i++) block((String) g[i], 0);
        }
        follow();
        LinearLayout bar = buttons();
        big(bar, R.string.ed_back, false, v -> go(PAGE_CHOOSE));
        big(bar, R.string.ed_next, true, v -> {
            if (!picked.containsValue(true)) Toast.makeText(this, R.string.ed_nothing, Toast.LENGTH_LONG).show();
            else next();
        });
    }

    /** without internet there is no Wi-Fi, no mobile data and nothing to filter; without installing there are no APK files */
    private void follow() {
        Map<String, Boolean> free = new HashMap<>();
        for (String[] c : COVERS) {
            boolean on = picked.get(c[0]);
            for (int i = 1; i < c.length; i++) {
                free.put(c[i], !on && !Boolean.FALSE.equals(free.get(c[i])));
                Switch w = switches.get(c[i]);
                if (on && w != null && !w.isChecked()) w.setChecked(true);
            }
        }
        for (Map.Entry<String, Boolean> e : free.entrySet()) if (switches.get(e.getKey()) != null) switches.get(e.getKey()).setEnabled(e.getValue());
        Switch f = switches.get(FILTER);
        if (f == null) return;
        f.setEnabled(!picked.get("no_net"));
        if (picked.get("no_net") && f.isChecked()) f.setChecked(false);
    }

    /** what this choice blocks, without what goes without saying */
    private List<String> blocked() {
        List<String> all = new ArrayList<>();
        if (edition == MEDIA || edition == KOSHER) all.addAll(Arrays.asList((edition == MEDIA ? PRESET_3 : PRESET_4).split(" ")));
        if (edition == MEDIA && noSms) all.add("no_sms");
        if (edition == KOSHER && player) all.remove("no_usb");           // music comes over the cable, or on a card
        if (edition == CUSTOM) for (Map.Entry<String, Boolean> e : picked.entrySet()) if (e.getValue() && !FILTER.equals(e.getKey())) all.add(e.getKey());
        List<String> out = new ArrayList<>(all);
        for (String[] c : COVERS) if (all.contains(c[0])) for (int i = 1; i < c.length; i++) out.remove(c[i]);
        return out;
    }

    private boolean filtered() {
        return edition == FILTERED || edition == CUSTOM && picked.get(FILTER);
    }

    // ---------------------------------------------------------------- the decision

    private void next() {
        go(PAGE_SURE);
    }

    private void sure() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, dp(20), 0, dp(10));
        page.addView(badge(icon(edition), colour(edition), 64), lp);
        TextView t = text(getString(R.string.ed_sure, title(this, edition)), 23, true, primary);
        t.setGravity(Gravity.CENTER);
        page.addView(t);
        StringBuilder s = new StringBuilder(getString(R.string.ed_sure_sum));
        if (edition != OPEN) s.append(' ').append(getString(R.string.ed_sure_blocked));
        TextView w = text(s, 14, false, secondary);
        w.setGravity(Gravity.CENTER);
        w.setPadding(dp(8), dp(4), dp(8), dp(8));
        page.addView(w);
        changes();
        list();
        LinearLayout bar = buttons();
        big(bar, R.string.ed_back, false, v -> go(before()));
        big(bar, R.string.ed_yes, true, v -> {
            if (filtered() || edition == SHOP) {
                step = "";
                go(PAGE_GET);
            } else send();
        });
    }

    /** on a phone that is in use: who manages it now and will be let go, and who will manage it */
    private void changes() {
        Map<String, String> m = state(this);
        if ("1".equals(m.get("fresh")) || demo(this)) return;
        String now = m.containsKey("owner") ? m.get("owner") : "1".equals(m.get(FILTER)) ? FILTER : "1".equals(m.get(STORE)) ? STORE : "";
        String then = filtered() ? FILTER : edition == SHOP ? STORE : "";
        if (now.equals(then)) return;
        card(R.string.ed_change);
        if (!now.isEmpty()) note(getString(R.string.ed_release, manager(now)));
        if (!then.isEmpty()) note(getString(R.string.ed_accounts_stay, manager(then)));
    }

    private String manager(String who) {
        return getString(STORE.equals(who) ? R.string.ed_store_name : R.string.ed_filter_name);
    }

    /** the card that says what is blocked */
    private void list() {
        card(R.string.ed_blocked);
        List<String> out = blocked();
        if (filtered()) out.add(0, FILTER);
        if (edition == SHOP) out.add(0, STORE);
        if (out.isEmpty()) note(getString(R.string.ed_nothing_blocked));
        for (String item : out) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
            lp.setMarginEnd(dp(12));
            row.addView(badge(FILTER.equals(item) ? R.drawable.ic_ed_filter : STORE.equals(item) ? R.drawable.ic_ed_store : R.drawable.ic_ed_lock, FILTER.equals(item) ? colour(FILTERED) : colour(edition), 22), lp);
            row.addView(text(getString(label(item)), 15, false, primary));
            root.addView(row);
        }
        if (!blocked().isEmpty()) note(getString(R.string.ed_not_shown));
    }

    private void send() {
        go(PAGE_WORKING);
        if (demo(this)) {
            handler.postDelayed(() -> go(PAGE_RESULT), 2500);
            return;
        }
        Map<String, String> m = new LinkedHashMap<>();
        m.put("act", "choose");
        m.put("want", String.valueOf(edition));
        if (edition == CUSTOM) for (Map.Entry<String, Boolean> e : picked.entrySet()) if (e.getValue()) m.put(e.getKey(), "1");
        if (edition == MEDIA && noSms) m.put("no_sms", "1");
        if (edition == KOSHER && player) m.put("player", "1");
        if (edition == SHOP) {
            m.put("dealer", dealer);
            DealerService.again(this);
        }
        ask(m);
        handler.postDelayed(watch, 500);
    }

    private void ask(Map<String, String> m) {
        MainActivity.writeKv(Conf.file(this, "edition.req"), m);
    }

    private void ask(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        ask(m);
    }

    /** the computer that flashed this phone puts back what was on it (f25ed.sh, back_open); the choice comes after that */
    private void back() {
        waiting(R.string.ed_back_title, R.string.ed_back_sum);
        LinearLayout b = buttons();
        b.setGravity(Gravity.CENTER);
        big(b, R.string.ed_back_skip, false, v -> new AlertDialog.Builder(this).setMessage(R.string.ed_back_sure)
                .setPositiveButton(R.string.ed_back_yes, (d, w) -> ask("act", "back_stop")).setNegativeButton(R.string.ed_back, null).show());
    }

    private final Runnable returned = new Runnable() {
        @Override
        public void run() {
            if (at != PAGE_BACK) return;
            if ("1".equals(state(EditionActivity.this).get("back"))) handler.postDelayed(this, 1000);
            else go(PAGE_CHOOSE);
        }
    };

    private void working() {
        waiting(R.string.ed_working, R.string.ed_working_sum);
    }

    private void waiting(int title, int sum) {
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        ProgressBar p = new ProgressBar(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(56));
        lp.setMargins(0, dp(120), 0, dp(24));
        page.addView(p, lp);
        TextView t = text(getString(title), 20, true, primary), s = text(getString(sum), 15, false, secondary);
        t.setGravity(Gravity.CENTER);
        s.setGravity(Gravity.CENTER);
        page.addView(t);
        page.addView(s);
    }

    private final Runnable watch = new Runnable() {
        private int waited;

        @Override
        public void run() {
            Map<String, String> m = state(EditionActivity.this);
            String phase = m.get("phase");
            boolean no = "refused".equals(phase) || "failed".equals(phase) || "filter_failed".equals(phase)
                    || "release_failed".equals(phase);
            if (no || ++waited > 120 && !"working".equals(phase) && !"restarting".equals(phase)) {
                waited = 0;
                int why = "refused".equals(phase) ? R.string.ed_refused : "release_failed".equals(phase) ? R.string.ed_release_failed
                        : !"filter_failed".equals(phase) ? R.string.ed_failed : "accounts".equals(m.get("why")) ? R.string.ed_accounts : shop() ? R.string.ed_store_failed : R.string.ed_filter_failed;
                go(again() ? PAGE_GET : PAGE_CHOOSE);
                new AlertDialog.Builder(EditionActivity.this).setMessage(why).setPositiveButton(android.R.string.ok, null).show();
                return;
            }
            handler.postDelayed(this, 500);
        }
    };

    // ---------------------------------------------------------------- the filter, or the shop for kosher apps: f25ed.sh downloads and installs it

    static final File STORE_FILE = new File("/system/etc/f25-store"), FILTER_FILE = new File("/system/etc/f25-filter");

    private static final String[] STEPS = {"offline", "downloading", "checking", "installing"};
    private String step = "", why = "";
    private int percent;
    private boolean asked;

    /** after a factory reset of a phone that was sold with a filter: it is installed again before anything else */
    private boolean again() {
        Map<String, String> m = state(this);
        return "1".equals(m.get("filter_first")) && !"open".equals(m.get("phase"));      // the shop's code opens the choice
    }

    /** is it the shop for kosher apps, and not the filter? */
    private boolean shop() {
        return again() ? "1".equals(state(this).get(STORE)) : edition == SHOP;
    }

    private void get() {
        boolean shop = shop();
        heading(shop ? R.string.ed_get_store : R.string.ed_get, shop ? again() ? R.string.ed_get_store_again : R.string.ed_get_store_sum
                : again() ? R.string.ed_get_again : R.string.ed_get_sum);
        card(0);
        int now = Math.max(0, Arrays.asList(STEPS).indexOf(step));
        int[] names = {R.string.ed_step_net, R.string.ed_step_get, shop ? R.string.ed_step_check_store : R.string.ed_step_check,
                shop ? R.string.ed_step_put_store : R.string.ed_step_put};
        for (int i = 0; i < names.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
            lp.setMarginEnd(dp(14));
            if (i < now) row.addView(badge(R.drawable.ic_ed_done, colour(OPEN), 28), lp);
            else if (i == now && !"error".equals(step)) row.addView(new ProgressBar(this), lp);
            else {
                View empty = new View(this);
                empty.setBackground(round((secondary & 0x00FFFFFF) | 0x33000000, 14));
                row.addView(empty, lp);
            }
            String name = getString(names[i]);
            if (i == 1 && now == 1) name += "  " + percent + "%";
            row.addView(text(name, 16, i == now, i <= now ? primary : secondary));
            root.addView(row);
        }
        if ("error".equals(step)) {
            note(getString(!"bad".equals(why) ? R.string.ed_failed : shop ? R.string.ed_bad_store : R.string.ed_bad_file));
            wide(R.string.ed_try_again, v -> fetch());
        } else if ("offline".equals(step) && !demo(this)) {
            note(getString(R.string.ed_no_net_now));
            wide(R.string.ed_wifi, v -> {
                Conf.file(this, "wifi").delete();
                ask("act", "wifi_scan");
                go(PAGE_WIFI);
            });
        }
        LinearLayout bar = buttons();
        if (again()) big(bar, R.string.ed_call, false, v -> startActivity(new Intent(Intent.ACTION_DIAL)));
        else big(bar, R.string.ed_back, false, v -> stop());
        if (!asked) fetch();
    }

    private void stop() {
        asked = false;
        handler.removeCallbacks(look);
        if (!demo(this)) ask("act", "filter_stop");
        go(PAGE_CHOOSE);
    }

    private void fetch() {
        asked = true;
        step = "offline";
        percent = 0;
        if (!demo(this)) {
            Conf.file(this, "filter").delete();
            ask("act", "filter_get", "from", shop() ? STORE : FILTER);
        }
        handler.removeCallbacks(look);
        handler.postDelayed(look, 700);
        if (at == PAGE_GET) handler.post(this::rebuild);
    }

    /** follows the download; when the file is here it looks who signed it */
    private final Runnable look = new Runnable() {
        @Override
        public void run() {
            if (demo(EditionActivity.this)) {
                pretend();
                return;
            }
            Map<String, String> m = MainActivity.readKv(Conf.file(EditionActivity.this, "filter"));
            String s = m.get("step");
            int p = number(m.get("pct"));
            if ("ready".equals(s)) {
                show("checking", 100);
                if (genuine(new File(Conf.file(EditionActivity.this, "filter").getParentFile(), "filter.apk"))) {
                    show("installing", 100);
                    asked = false;
                    if (again()) {
                        go(PAGE_WORKING);
                        if (shop()) DealerService.again(EditionActivity.this);
                        ask("act", "filter_again");
                        handler.postDelayed(watch, 500);
                    } else send();
                } else {
                    why = "bad";
                    show("error", 0);
                }
                return;
            }
            if ("error".equals(s)) why = String.valueOf(m.get("why"));
            if (s != null) show(s, p);
            if (!"error".equals(s)) handler.postDelayed(this, 700);
        }
    };

    private void show(String s, int p) {
        if (s.equals(step) && p == percent) return;
        step = s;
        percent = p;
        if (at == PAGE_WIFI && !"offline".equals(s)) at = PAGE_GET;
        if (at == PAGE_GET) rebuild();
    }

    private void pretend() {
        if ("offline".equals(step)) show("downloading", 0);
        else if ("downloading".equals(step) && percent < 100) show(step, Math.min(100, percent + 17));
        else if ("downloading".equals(step)) show("checking", 100);
        else if ("checking".equals(step)) show("installing", 100);
        else {
            asked = false;
            send();
            return;
        }
        handler.postDelayed(look, "downloading".equals(step) ? 350 : 1100);
    }

    private static int number(String s) {
        return s != null && s.matches("[0-9]{1,3}") ? Integer.parseInt(s) : 0;
    }

    /** signed by its maker, whose certificate the builder of the system wrote into f25-filter or f25-store */
    private boolean genuine(File apk) {
        Map<String, String> want = MainActivity.readKv(shop() ? STORE_FILE : FILTER_FILE);
        PackageInfo p = getPackageManager().getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (p == null || p.signingInfo == null || !p.packageName.equals(want.get("package"))) {
            Log.w("f25ed", "refused: " + (p == null ? "not an app" : p.packageName + (p.signingInfo == null ? ", not signed" : ", another app")) + ", " + apk.length() + " bytes");
            return false;
        }
        Signature[] by = p.signingInfo.getApkContentsSigners();
        if (by == null || by.length != 1) {
            Log.w("f25ed", "refused: signed by " + (by == null ? 0 : by.length));
            return false;
        }
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(by[0].toByteArray())) hex.append(String.format(Locale.ROOT, "%02x", b));
            if (hex.toString().equals(want.get("cert"))) return true;
            Log.w("f25ed", "refused: signed by " + hex);
            return false;
        } catch (java.security.NoSuchAlgorithmException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- Wi-Fi, without the settings: there is no way out of here

    private static final Pattern NETWORK = Pattern.compile("^\\s*[0-9a-fA-F:]{17}\\s+\\d+\\s+(-?\\d+)\\S*\\s+\\S+\\s+(.*?)\\s+(\\[.*)$");
    private long networks = -1;

    private void wifi() {
        heading(R.string.ed_wifi, R.string.ed_no_net_now);
        card(0);
        final Map<String, String> kinds = new LinkedHashMap<>();
        TreeMap<Integer, String> strong = new TreeMap<>();
        String all = MainActivity.readText(Conf.file(this, "wifi"), 65536);
        for (String line : all.split("\n")) {
            Matcher m = NETWORK.matcher(line);
            if (!m.matches() || m.group(2).isEmpty() || strong.containsValue(m.group(2))) continue;
            int level = -Integer.parseInt(m.group(1)) * 100;
            while (strong.containsKey(level)) level++;
            String f = m.group(3);
            if (f.contains("EAP")) continue;                 // needs a certificate and a name
            strong.put(level, m.group(2));
            kinds.put(m.group(2), f.contains("PSK") ? "wpa2" : f.contains("SAE") ? "wpa3" : f.contains("OWE") ? "owe" : "open");
        }
        networks = Conf.file(this, "wifi").lastModified();
        if (strong.isEmpty()) note(getString(R.string.ed_wifi_looking));
        for (final String name : strong.values()) row(name, null, v -> join(name, kinds.get(name)));
        big(buttons(), R.string.ed_back, false, v -> go(PAGE_GET));
        handler.removeCallbacks(scan);
        handler.postDelayed(scan, 2000);
    }

    private final Runnable scan = new Runnable() {
        private int n;

        @Override
        public void run() {
            if (at != PAGE_WIFI) return;
            if (Conf.file(EditionActivity.this, "wifi").lastModified() != networks) rebuild();     // also asks for the next look
            else {
                if (++n % 5 == 0) ask("act", "wifi_scan");
                handler.postDelayed(this, 2000);
            }
        }
    };

    private void join(final String name, final String kind) {
        if ("open".equals(kind) || "owe".equals(kind)) {
            joined(name, kind, "");
            return;
        }
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(22), dp(4), dp(22), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this).setTitle(getString(R.string.ed_wifi_pass, name)).setView(box)
                .setPositiveButton(R.string.ed_wifi_join, (d, w) -> joined(name, kind, e.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null).show();
        e.requestFocus();
    }

    private void joined(String name, String kind, String pass) {
        ask("act", "wifi_join", "ssid", name, "kind", kind, "pass", pass);
        Toast.makeText(this, R.string.ed_wifi_joining, Toast.LENGTH_LONG).show();
        go(PAGE_GET);
    }

    // ---------------------------------------------------------------- the demonstration: the phone that would have come out

    private static final String KOSHER_APPS = " com.android.dialer com.google.android.dialer com.android.contacts com.google.android.contacts"
            + " com.android.deskclock com.google.android.deskclock com.android.calculator2 com.google.android.calculator com.android.settings"
            + " com.android.stk org.lineageos.recorder com.chiller3.bcr com.android.documentsui com.google.android.documentsui ";
    private static final String MEDIA_APPS = " org.lineageos.aperture com.google.android.apps.googlecamera.fishfood com.android.camera2 org.lineageos.glimpse"
            + " com.google.android.apps.photos com.android.gallery3d com.android.messaging com.google.android.apps.messaging ";

    private boolean stays(String p) {
        if (edition == KOSHER) return KOSHER_APPS.contains(" " + p + " ");
        if (edition == MEDIA && noSms && p.contains("messaging")) return false;
        if (edition == MEDIA) return (KOSHER_APPS + MEDIA_APPS).contains(" " + p + " ");
        if (edition != CUSTOM) return true;
        String[][] gone = {
                {"no_play", "com.android.vending"}, {"no_youtube", ".youtube"}, {"no_search", "googlequicksearchbox", "apps.bard", "searchlite"},
                {"no_browser", "chrome", "browser", "firefox", "jelly", "opera"}, {"no_camera", "camera", "aperture"},
                {"no_gallery", "apps.photos", "gallery", "glimpse"}, {"no_recorder", "recorder"}, {"no_files", "documentsui"}, {"no_sms", "messaging"},
        };
        for (String[] g : gone) if (picked.get(g[0])) for (int i = 1; i < g.length; i++) if (p.contains(g[i])) return false;
        return true;
    }

    private void result() {
        heading(R.string.ed_demo_result, 0);
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(10), dp(12), dp(10), dp(14));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{colour(edition), 0xFF202124});
        g.setCornerRadius(dp(26));
        g.setStroke(dp(3), 0xFF202124);
        screen.setBackground(g);
        TextView name = text(title(this, edition), 17, true, 0xFFFFFFFF);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, 0, 0, dp(8));
        screen.addView(name);
        PackageManager pm = getPackageManager();
        TreeMap<String, ResolveInfo> apps = new TreeMap<>();
        int gone = 0;
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (r.activityInfo.packageName.equals(getPackageName())) continue;
            if (stays(r.activityInfo.packageName)) apps.put(r.loadLabel(pm).toString(), r);
            else gone++;
        }
        List<View> cells = new ArrayList<>();
        if (filtered()) cells.add(cell(badge(R.drawable.ic_ed_filter, colour(FILTERED), 42), "FilterPhone"));
        if (edition == SHOP) cells.add(cell(badge(R.drawable.ic_ed_store, colour(SHOP), 42), getString(R.string.ed_store_name)));
        if (edition == MEDIA || edition == KOSHER && player) cells.add(cell(badge(R.drawable.ic_note, colour(MEDIA), 42), getString(R.string.player)));
        for (Map.Entry<String, ResolveInfo> e : apps.entrySet()) {
            if (cells.size() >= 16) break;
            ImageView v = new ImageView(this);
            v.setImageDrawable(e.getValue().loadIcon(pm));
            cells.add(cell(v, e.getKey()));
        }
        LinearLayout line = null;
        for (int i = 0; i < cells.size(); i++) {
            if (i % 4 == 0) {
                line = new LinearLayout(this);
                line.setWeightSum(4);
                screen.addView(line);
            }
            line.addView(cells.get(i), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        page.addView(screen);
        if (gone > 0) {
            TextView t = text(getString(R.string.ed_demo_gone, gone), 13, false, secondary);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(6), 0, dp(4));
            page.addView(t);
        }
        list();
        big(buttons(), R.string.ed_demo_again, true, v -> {
            for (String k : picked.keySet()) picked.put(k, false);
            go(PAGE_CHOOSE);
        });
    }

    private View cell(ImageView icon, String name) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(2), dp(7), dp(2), dp(5));
        c.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView t = text(name, 11, false, 0xFFFFFFFF);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(3), 0, 0);
        c.addView(t);
        return c;
    }

    // ---------------------------------------------------------------- pieces

    /** a button inside a card */
    private void wide(int label, View.OnClickListener tap) {
        LinearLayout line = new LinearLayout(this);
        line.setPadding(0, dp(10), 0, 0);
        root.addView(line);
        big(line, label, true, tap);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) line.getChildAt(0).getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.setMarginStart(0);
    }

    @Override
    public void onBackPressed() {
        if (at == PAGE_WORKING) return;
        if (at == PAGE_SURE) go(before());
        else if (at == PAGE_WIFI) go(PAGE_GET);
        else if (at == PAGE_GET) {
            if (!again()) stop();                            // after a reset the filter comes first
        } else if (at == PAGE_CUSTOM || at == PAGE_SMS || at == PAGE_PLAYER || at == PAGE_NUMBER || at == PAGE_RESULT) go(PAGE_CHOOSE);
        else if (!fresh(this) || demo(this)) finish();       // a new phone has nowhere to go back to
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (isFinishing() && at != PAGE_WORKING && !fresh(this) && !again()) ask("act", "close");
        super.onDestroy();
    }
}
