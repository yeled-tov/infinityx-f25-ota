package org.f25.settings;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What a bank's app sees when it looks for root. This version works with root of its own, which no app can see; the page
 * looks the way such an app does. On a phone whose owner also put Magisk on it there is something to hide: Magisk does
 * that itself (its DenyList), here one only chooses from whom. f25d.sh asks Magisk and tells it (root_state, root_set).
 */
public class RootActivity extends CardsActivity {
    private static final String[] SU = {"/system/bin/su", "/system/xbin/su", "/system_ext/bin/su", "/product/bin/su", "/vendor/bin/su", "/odm/bin/su", "/sbin/su",
            "/debug_ramdisk/su", "/data/local/su", "/data/local/bin/su", "/data/local/xbin/su", "/system/app/Superuser.apk", "/system/bin/magisk", "/sbin/magisk", "/data/adb/magisk"};
    private static final String[] APPS = {"com.topjohnwu.magisk", "eu.chainfire.supersu", "com.noshufou.android.su", "com.koushikdutta.superuser", "me.weishu.kernelsu", "me.phh.superuser"};
    /** Google's own, which look for root for everybody else (Play Integrity, Wallet) */
    private static final List<String> GOOGLE = Arrays.asList("com.google.android.gms", "com.google.android.gsf", "com.android.vending");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Map<String, String> state;                   // what f25d answered; empty = no answer
    private Map<String, String> apps;                    // label -> package
    private int waited;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ask("root_req");
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void ask(String request) {
        state = null;
        waited = 0;
        Conf.file(this, "root").delete();
        Conf.request(this, request);
        handler.removeCallbacks(wait);
        handler.postDelayed(wait, 300);
    }

    private final Runnable wait = new Runnable() {
        @Override
        public void run() {
            File f = Conf.file(RootActivity.this, "root");
            if (f.exists()) state = MainActivity.readKv(f);
            else if (++waited > 600) state = Collections.emptyMap();
            if (state == null) handler.postDelayed(this, 300);
            else rebuild();
        }
    };

    // ---------------------------------------------------------------- what an app sees

    private static String property(String name) {
        try {
            Process p = new ProcessBuilder("/system/bin/getprop", name).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String s = r.readLine();
                return s == null ? "" : s;
            }
        } catch (IOException e) {
            return "";
        }
    }

    private static boolean suRuns() {
        try {
            new ProcessBuilder("su", "-v").start().destroy();
            return true;
        } catch (IOException e) {
            return false;                                // no such program
        }
    }

    private boolean here(String app) {
        try {
            getPackageManager().getPackageInfo(app, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean on(String setting) {
        return Settings.Global.getInt(getContentResolver(), setting, 0) == 1;
    }

    // ---------------------------------------------------------------- the page

    @Override
    void build() {
        card(R.string.rh_title);
        note(getString(R.string.rh_hint));
        boolean files = suRuns(), app = false;
        for (String f : SU) files |= new File(f).exists();
        for (String a : APPS) app |= here(a);
        boolean release = "release-keys".equals(Build.TAGS) && "user".equals(Build.TYPE) && !"1".equals(property("ro.debuggable"));
        boolean locked = "green".equals(property("ro.boot.verifiedbootstate")) && !"0".equals(property("ro.boot.flash.locked"));
        // the page itself is not one of the apps that Magisk hides from
        boolean hides = state != null && "1".equals(state.get("on")) && !list("hidden").isEmpty();
        mark(files ? NOTE : GOOD, getString(files ? R.string.rh_su : R.string.rh_su_no), files && hides ? getString(R.string.rh_su_sum) : "");
        mark(app ? NOTE : GOOD, getString(app ? R.string.rh_app : R.string.rh_app_no), app ? getString(R.string.rh_app_sum) : "");
        mark(locked ? GOOD : BAD, getString(locked ? R.string.rh_boot : R.string.rh_boot_no), "");
        mark(release ? GOOD : BAD, getString(release ? R.string.rh_build : R.string.rh_build_no), "");
        boolean debug = on(Settings.Global.ADB_ENABLED), dev = on(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED);
        if (debug || dev) mark(NOTE, getString(debug ? R.string.rh_debug : R.string.rh_dev), getString(R.string.rh_debug_sum));

        if (state == null) {
            card(0);
            root.addView(new ProgressBar(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
            return;
        }
        String magisk = state.get("magisk");
        if (magisk == null || magisk.isEmpty()) return;    // nothing else to hide

        final Set<String> hidden = list("hidden"), allowed = list("allowed");
        boolean asked = "1".equals(state.get("asked")) && !hidden.isEmpty(), works = asked && "1".equals(state.get("on")), restart = asked && "1".equals(state.get("restart"));
        card(R.string.rh_magisk);
        if (restart) mark(NOTE, getString(R.string.rh_restart), "");
        else if (works) mark(GOOD, getString(R.string.rh_on, magisk), "");
        else if (asked) mark(BAD, getString(R.string.rh_fails, magisk), getString(R.string.rh_fails_sum));
        else mark(NOTE, getString(R.string.rh_off, magisk), getString(R.string.rh_off_sum));
        final Map<String, String> all = installed();
        if (restart) button(R.string.rh_restart_now, v -> Conf.request(this, "reboot_req"));
        button(R.string.rh_all, v -> {
            Set<String> want = new HashSet<>(all.values());
            want.addAll(GOOGLE);
            want.removeAll(allowed);
            want.addAll(hidden);
            put(want);
        });

        card(R.string.rh_from);
        for (Map.Entry<String, String> e : all.entrySet()) {
            final String p = e.getValue();
            Switch s = new Switch(this);
            s.setText(e.getKey());
            s.setTextSize(16);
            s.setPadding(0, dp(6), 0, dp(6));
            s.setChecked(hidden.contains(p));
            s.setOnCheckedChangeListener((v, to) -> {
                Set<String> want = new HashSet<>(hidden);
                if (to) want.add(p);
                else want.remove(p);
                put(want);
            });
            root.addView(s);
            if (allowed.contains(p) && !hidden.contains(p)) note(getString(R.string.rh_uses));
        }
    }

    private Set<String> list(String key) {
        String s = state.get(key);
        return s == null || s.isEmpty() ? new HashSet<String>() : new HashSet<>(Arrays.asList(s.split(",")));
    }

    private void put(Collection<String> want) {
        List<String> lines = new ArrayList<>();
        for (String p : new TreeSet<>(want)) lines.addAll(processes(p));
        MainActivity.writeKv(Conf.file(this, "root.want"), Collections.singletonMap("hide", String.join(",", lines)));
        ask("root_set");
        rebuild();
    }

    /** all that an app runs in, as Magisk names it: "app|process", and "isolated|process:service" for one without rights */
    private Set<String> processes(String app) {
        Set<String> r = new TreeSet<>();
        r.add(app + "|" + app);
        // one kind after the other: all of them together may be too much for one answer
        for (int kind : new int[] {PackageManager.GET_ACTIVITIES, PackageManager.GET_SERVICES, PackageManager.GET_RECEIVERS, PackageManager.GET_PROVIDERS}) {
            PackageInfo i;
            try {
                i = getPackageManager().getPackageInfo(app, kind | PackageManager.MATCH_DISABLED_COMPONENTS);
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                continue;
            }
            for (ComponentInfo[] all : new ComponentInfo[][] {i.activities, i.services, i.receivers, i.providers}) {
                if (all == null) continue;
                for (ComponentInfo c : all) {
                    if (c.processName == null) continue;
                    int flags = c instanceof ServiceInfo ? ((ServiceInfo) c).flags : 0;
                    if ((flags & ServiceInfo.FLAG_ISOLATED_PROCESS) == 0) r.add(app + "|" + c.processName);
                    else if ((flags & ServiceInfo.FLAG_USE_APP_ZYGOTE) != 0) r.add("isolated|" + c.processName + "_zygote");
                    else r.add("isolated|" + c.processName + ":" + c.name);
                }
            }
        }
        return r;
    }

    /** the apps of the user, and Google's; not Magisk itself */
    private Map<String, String> installed() {
        if (apps != null) return apps;
        PackageManager pm = getPackageManager();
        apps = new TreeMap<>(Collator.getInstance(Locale.getDefault()));
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            ApplicationInfo a = r.activityInfo.applicationInfo;
            boolean google = a.packageName.startsWith("com.google.") || GOOGLE.contains(a.packageName);
            if ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && !google || Arrays.asList(APPS).contains(a.packageName)) continue;
            String label = String.valueOf(a.loadLabel(pm));
            if (apps.containsKey(label) && !a.packageName.equals(apps.get(label))) label += " (" + a.packageName + ")";
            apps.put(label, a.packageName);
        }
        for (String g : GOOGLE) {
            try {                                        // Google's services have no icon, and they are the ones that look
                if (!apps.containsValue(g)) apps.put(String.valueOf(pm.getApplicationInfo(g, 0).loadLabel(pm)), g);
            } catch (PackageManager.NameNotFoundException e) {
                // not on this phone
            }
        }
        return apps;
    }
}
