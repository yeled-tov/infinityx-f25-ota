package org.f25.settings;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Does this phone really block what was chosen? Nothing here is taken from what f25ed.sh wrote when it blocked: this page
 * asks Android itself about every block, tries to reach the internet, and has f25ed.sh look afresh at what only root can
 * see (its firewall, the hidden apps, the copy that survives a reset). Opened from the menu behind the shop's code.
 */
public class CheckActivity extends CardsActivity {
    private static final String[] YOUTUBE = {"com.google.android.youtube", "com.google.android.apps.youtube.music", "com.google.android.apps.youtube.kids"};
    private static final String[] SEARCH = {"com.google.android.googlequicksearchbox", "com.google.android.apps.bard", "com.google.android.apps.searchlite"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Map<String, String> facts;                       // the answer of f25ed.sh; empty when none came
    private Boolean reached;                                 // was there a way to the internet?
    private volatile int rowsLeft;                           // blocked rows that Settings itself does not leave out; -1: no answer
    private int waited, wrong, round;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        look();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void look() {
        facts = null;
        reached = null;
        waited = 0;
        final int mine = ++round;
        Conf.file(this, "check").delete();
        MainActivity.writeKv(Conf.file(this, "edition.req"), java.util.Collections.singletonMap("act", "check"));
        new Thread(() -> {
            final int left = rowsLeft();
            final boolean yes = reach("8.8.8.8", 53) || reach("1.1.1.1", 443) || reach("2606:4700:4700::1111", 443);
            handler.post(() -> {
                if (mine != round) return;
                rowsLeft = left;
                reached = yes;
            });
        }).start();
        handler.removeCallbacks(wait);
        handler.postDelayed(wait, 400);
    }

    private final Runnable wait = new Runnable() {
        @Override
        public void run() {
            File f = Conf.file(CheckActivity.this, "check");
            if (facts == null && f.exists()) facts = MainActivity.readKv(f);
            if (facts == null && ++waited > 75) facts = new java.util.HashMap<>();      // half a minute
            if (facts != null && reached != null) rebuildFromTop();
            else handler.postDelayed(this, 400);
        }
    };

    /** The search of the settings asks Settings which rows it leaves out; a Settings without our change would not know ours. */
    private int rowsLeft() {
        java.util.Set<String> out = new java.util.HashSet<>();
        try (Cursor q = getContentResolver().query(Uri.parse("content://com.android.settings/settings/non_indexables_key"), null, null, null, null)) {
            if (q == null) return -1;
            while (q.moveToNext()) out.add(q.getString(0));
        } catch (RuntimeException e) {                       // also a SecurityException
            android.util.Log.e("f25ed", "Settings does not say which rows it leaves out", e);
            return -1;
        }
        String ours = Settings.Global.getString(getContentResolver(), "f25_hide");
        int left = 0;
        for (String row : (ours == null ? "" : ours).split(",")) if (!row.isEmpty() && !out.contains(row)) left++;
        return left;
    }

    private static boolean reach(String address, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(address, port), 4000);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- what Android says

    private boolean restricted(String... all) {
        UserManager u = (UserManager) getSystemService(USER_SERVICE);
        for (String r : all) if (!u.hasUserRestriction(r)) return false;
        return true;
    }

    private boolean off(String setting) {
        return Settings.Global.getInt(getContentResolver(), setting, 0) == 0;
    }

    private boolean here(String app) {
        try {
            getPackageManager().getPackageInfo(app, 0);      // not found while it is hidden
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean gone(String... apps) {
        if (!here("com.android.settings")) return false;     // then this app sees no others, and "not found" says nothing
        for (String a : apps) if (here(a)) return false;
        return true;
    }

    private boolean nobody(Intent does) {
        return getPackageManager().queryIntentActivities(does, PackageManager.MATCH_ALL).isEmpty();
    }

    private boolean nobody(String category) {
        return nobody(new Intent(Intent.ACTION_MAIN).addCategory(category));
    }

    private boolean says(String fact) {
        return "1".equals(facts.get(fact));
    }

    /** is this block (by its name in f25ed.sh) in force? */
    private boolean holds(String item) {
        switch (item) {
            case EditionActivity.FILTER: return says("filter");
            case EditionActivity.STORE: return says("store");
            case "no_net": return !reached && says("wall");
            case "no_wifi": return restricted("no_config_wifi", "no_change_wifi_state") && off(Settings.Global.WIFI_ON) && says("wall") && !"0".equals(facts.get("chip"));
            case "no_data": return MobileData.isLocked(this) && !MobileData.isOn(this) && says("wall");
            case "no_roaming": return restricted("no_data_roaming");
            case "no_hotspot": return restricted("no_config_tethering") && says("through");
            case "no_bluetooth": return restricted("no_bluetooth") && off(Settings.Global.BLUETOOTH_ON);
            case "no_vpn": return restricted("no_config_vpn");
            case "no_play": return gone("com.android.vending");
            case "no_apk": return restricted("no_install_unknown_sources", "no_install_unknown_sources_globally");
            case "no_install": return restricted("no_install_apps", "no_install_unknown_sources");
            case "no_uninstall": return restricted("no_uninstall_apps");
            case "no_gms": return says("gms") && gone("com.android.vending");
            case "no_browser":
                return gone("com.android.chrome") && nobody(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.example.com")).addCategory(Intent.CATEGORY_BROWSABLE));
            case "no_youtube": return gone(YOUTUBE);
            case "no_search": return gone(SEARCH);
            case "no_sms": return restricted("no_sms") && nobody(Intent.CATEGORY_APP_MESSAGING);
            case "no_camera": return restricted("no_camera") && nobody(new Intent(MediaStore.ACTION_IMAGE_CAPTURE));
            case "no_gallery": return gone("org.lineageos.glimpse", "com.google.android.apps.photos") && nobody(Intent.CATEGORY_APP_GALLERY);
            case "no_recorder": return gone("org.lineageos.recorder") && nobody(new Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION));
            case "no_files": return gone("com.android.documentsui", "com.google.android.documentsui");
            case "no_usb": return restricted("no_usb_file_transfer", "no_physical_media");
            case "no_accounts": return restricted("no_modify_accounts");
            case "no_location": return restricted("no_share_location") && !((LocationManager) getSystemService(LOCATION_SERVICE)).isLocationEnabled();
            case "no_time": return restricted("no_config_date_time");
            case "no_reset": return restricted("no_factory_reset");
            default: return false;
        }
    }

    // ---------------------------------------------------------------- the page

    @Override
    void build() {
        heading(R.string.ck_title, 0);
        if (facts == null || reached == null) {
            card(0);
            root.addView(new ProgressBar(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
            TextView t = text(getString(R.string.ck_running), 17, true, primary);
            t.setGravity(Gravity.CENTER);
            root.addView(t);
            return;
        }
        Map<String, String> chosen = MainActivity.readKv(Conf.file(this, "edition"));
        int edition = number(chosen.get("edition"));
        wrong = 0;

        card(0);
        LinearLayout top = root;                           // filled at the end, when everything was looked at

        List<String> items = new ArrayList<>();
        for (String k : chosen.keySet()) if ((k.startsWith("no_") || k.equals(EditionActivity.FILTER) || k.equals(EditionActivity.STORE)) && "1".equals(chosen.get(k))) items.add(k);
        if (!items.isEmpty()) card(R.string.ed_blocked);
        for (String item : items) {
            boolean ok = holds(item);
            line(ok, getString(EditionActivity.label(this, item)), !ok ? getString(R.string.ck_not) : item.equals("no_net") ? getString(R.string.ck_net)
                    : item.equals("no_gms") ? getString(R.string.ck_gms) : "");
        }

        card(R.string.ck_always);
        if ("1".equals(chosen.get("dev"))) line(false, getString(R.string.ck_dev_open), "");
        else if (edition >= 2) line(restricted("no_debugging_features") && off(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) && off(Settings.Global.ADB_ENABLED),
                getString(R.string.ck_dev), "");
        if (edition >= 2) {
            line(restricted("no_safe_boot", "no_add_user", "no_add_managed_profile"), getString(R.string.ck_safe), "");
            int rows = number(facts.get("rows"));
            line(rows > 0 && rowsLeft == 0 && "0".equals(facts.get("tiles")), getString(R.string.ck_rows), getString(R.string.ck_rows_sum, rows));
            int parts = number(facts.get("parts"));
            line(parts > 0 && "0".equals(facts.get("parts_left")), getString(R.string.ck_parts, parts), getString(R.string.ck_parts_sum));
            if (facts.containsKey("chip") && says("chip")) line(true, getString(R.string.ck_chip), "");
            if (number(facts.get("hidden")) > 0) line("0".equals(facts.get("shown")), getString(R.string.ck_hidden, number(facts.get("hidden"))), "");
        }
        line(says("keep"), getString(R.string.ck_keep), "");

        if (facts.containsKey("ims")) {
            card(R.string.ck_volte);
            line(says("ims"), getString(says("ims") ? R.string.ck_ims : R.string.ck_ims_no), "");
            // no SIM and no reception are not a fault of the phone
            if (says("ims_on")) mark(GOOD, getString(R.string.ck_ims_on), "");
            else if (!String.valueOf(facts.get("sim")).contains("LOADED")) mark(NOTE, getString(R.string.ck_no_sim), getString(R.string.ck_no_sim_sum));
            else mark(NOTE, getString(R.string.ck_ims_off), getString(R.string.ck_ims_off_sum));
        }

        card(R.string.ck_root);
        boolean is = "0".equals(facts.get("uid"));
        line(is, getString(is ? R.string.ck_root_ok : R.string.ck_root_no),
                is ? getString(says("magisk") ? R.string.ck_magisk : R.string.ck_no_magisk, String.valueOf(facts.get("domain"))) : "");

        if (edition >= 2) {
            card(R.string.ck_left);
            PackageManager pm = getPackageManager();
            TreeSet<String> names = new TreeSet<>();
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) names.add(r.loadLabel(pm).toString());
            note(android.text.TextUtils.join(", ", names));
        }

        top.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(56));
        lp.setMargins(0, dp(4), 0, dp(8));
        top.addView(badge(wrong == 0 ? R.drawable.ic_ed_done : R.drawable.ic_ed_lock, wrong == 0 ? GOOD : BAD, 56), lp);
        TextView t = text(wrong == 0 ? getString(edition >= 2 ? R.string.ck_good : R.string.ck_good_open)
                : getResources().getQuantityString(R.plurals.ck_bad, wrong, wrong), 19, true, primary);
        t.setGravity(Gravity.CENTER);
        top.addView(t);
        TextView e = text(EditionActivity.title(this, edition), 14, false, secondary);
        e.setGravity(Gravity.CENTER);
        top.addView(e);

        big(buttons(), R.string.ck_again, true, v -> {
            look();
            rebuildFromTop();
        });
    }

    private void line(boolean ok, String title, String more) {
        if (!ok) wrong++;
        mark(ok ? GOOD : BAD, title, more);
    }

    private static int number(String s) {
        return s != null && s.matches("[0-9]{1,6}") ? Integer.parseInt(s) : 0;
    }
}
