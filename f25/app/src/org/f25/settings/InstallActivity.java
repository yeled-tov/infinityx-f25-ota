package org.f25.settings;

import android.app.AlertDialog;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Installing apps on a phone where that is blocked: opened by its code in the dialer, and closed again when this page is
 * left. The files come from a computer on the cable, a card or a USB stick. f25ed.sh finds them, hands one over for a look,
 * and installs it as root; the blocks for everybody else stay as they are.
 */
public class InstallActivity extends CardsActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String files = null;                             // what was found, as f25ed.sh wrote it
    private String busy;                                     // the file that is being looked at or installed
    private boolean installing;
    private int waited;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!EditionActivity.isBlocked(this, "apps")) {
            finish();
            return;
        }
        Conf.file(this, "apks").delete();
        Conf.file(this, "app").delete();
        ask("act", "apps_list");
        handler.postDelayed(watch, 500);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (isFinishing()) ask("act", "apps_close");
        super.onDestroy();
    }

    private void ask(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        MainActivity.writeKv(Conf.file(this, "edition.req"), m);
    }

    private final Runnable watch = new Runnable() {
        private int n;

        @Override
        public void run() {
            if (!EditionActivity.isBlocked(InstallActivity.this, "apps")) {     // the hour is over
                finish();
                return;
            }
            if (busy != null) answer();
            else {
                File f = Conf.file(InstallActivity.this, "apks");
                String now = f.exists() ? MainActivity.readText(f, 65536) : files;
                if (now != null && !now.equals(files)) {
                    files = now;
                    rebuild();
                }
                if (++n % 8 == 0) ask("act", "apps_list");
            }
            handler.postDelayed(this, 500);
        }
    };

    private void look(String path) {
        busy = path;
        installing = false;
        waited = 0;
        Conf.file(this, "app").delete();
        ask("act", "apps_look", "path", path);
        rebuildFromTop();
    }

    /** f25ed.sh answered about the file: it is here to be looked at, or it was installed */
    private void answer() {
        File f = Conf.file(this, "app");
        if (!f.exists()) {
            if (++waited > 600) end(R.string.in_failed);
            return;
        }
        Map<String, String> m = MainActivity.readKv(f);
        f.delete();
        if (installing) {
            String done = String.valueOf(m.get("done"));
            end("ok".equals(done) ? R.string.in_done : "hidden".equals(done) ? R.string.in_hidden : done.contains("OLDER_SDK") ? R.string.in_newer
                    : done.contains("NO_MATCHING_ABIS") ? R.string.in_other_phone : done.contains("UPDATE_INCOMPATIBLE") ? R.string.in_signature
                    : done.contains("DOWNGRADE") ? R.string.in_older : done.contains("STORAGE") ? R.string.in_space
                    : done.contains("MISSING_SPLIT") ? R.string.in_part : R.string.in_failed);
            return;
        }
        String apk = new File(f.getParentFile(), "app.apk").getPath();
        PackageManager pm = getPackageManager();
        PackageInfo p = m.get("path") == null ? null : pm.getPackageArchiveInfo(apk, 0);
        if (p == null || p.applicationInfo == null) {
            end(R.string.in_not_app);
            return;
        }
        p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = apk;
        final String name = p.applicationInfo.loadLabel(pm).toString(), pkg = p.packageName;
        Drawable icon = p.applicationInfo.loadIcon(pm);
        new AlertDialog.Builder(this).setIcon(icon).setTitle(name).setMessage(getString(R.string.in_ask, String.valueOf(p.versionName)))
                .setPositiveButton(R.string.in_yes, (d, w) -> {
                    installing = true;
                    waited = 0;
                    ask("act", "apps_put", "package", pkg);
                    rebuildFromTop();
                })
                .setNegativeButton(android.R.string.cancel, (d, w) -> stop())
                .setOnCancelListener(d -> stop()).show();
        waited = Integer.MIN_VALUE;                          // the person decides now, however long it takes
    }

    private void stop() {
        busy = null;
        rebuildFromTop();
    }

    private void end(int what) {
        stop();
        new AlertDialog.Builder(this).setMessage(what).setPositiveButton(android.R.string.ok, null).show();
    }

    @Override
    void build() {
        heading(R.string.in_title, R.string.in_sum);
        if (busy != null) {
            card(0);
            root.addView(new ProgressBar(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
            TextView t = text(getString(installing ? R.string.in_installing : R.string.in_looking), 17, true, primary);
            t.setGravity(Gravity.CENTER);
            root.addView(t);
            note(new File(busy).getName());
            return;
        }
        card(R.string.in_how);
        note(getString(R.string.in_how_sum));
        card(R.string.in_files);
        int n = 0;
        for (String line : (files == null ? "" : files).split("\n")) {
            int at = line.indexOf(' ');
            if (at < 1 || !line.substring(0, at).matches("[0-9]+")) continue;
            final String path = line.substring(at + 1);
            row(new File(path).getName(), Formatter.formatShortFileSize(this, Long.parseLong(line.substring(0, at))) + " · "
                    + getString(path.startsWith("/data/media/") ? R.string.in_phone : R.string.in_card), v -> look(path));
            n++;
        }
        if (n == 0) note(getString(files == null ? R.string.in_searching : R.string.in_none));
        big(buttons(), R.string.in_close, true, v -> finish());
    }
}
