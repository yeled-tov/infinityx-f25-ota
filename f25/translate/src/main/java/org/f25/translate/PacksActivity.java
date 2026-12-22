package org.f25.translate;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.nl.translate.TranslateLanguage;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Google's language packs: which are on the phone, and getting or deleting one. */
public class PacksActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> coming = new HashSet<>();
    private Set<String> packs = new HashSet<>();
    private List<String> codes = new ArrayList<>();
    private final Rows rows = new Rows();

    /** Hebrew and English, then what is on the phone, then the others, by name */
    static List<String> sorted(Set<String> packs) {
        List<String> all = new ArrayList<>(TranslateLanguage.getAllLanguages());
        Collator c = Collator.getInstance();
        Collections.sort(all, (a, b) -> {
            int x = rank(a, packs), y = rank(b, packs);
            return x != y ? x - y : c.compare(Engine.name(a), Engine.name(b));
        });
        return all;
    }

    private static int rank(String code, Set<String> packs) {
        return code.equals("he") ? 0 : code.equals("en") ? 1 : packs.contains(code) ? 2 : 3;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle(R.string.packs);
        ListView list = new ListView(this);
        TextView about = new TextView(this);
        about.setText(R.string.packs_about);
        about.setPadding(dp(20), dp(14), dp(20), dp(14));
        about.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        list.addHeaderView(about, null, false);
        list.setAdapter(rows);
        list.setOnItemClickListener((a, v, i, id) -> {
            if (i > 0) tapped(codes.get(i - 1));
        });
        list.setFitsSystemWindows(true);
        setContentView(list);
        load();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void load() {
        new Thread(() -> {
            try {
                Set<String> p = Engine.packs();
                main.post(() -> {
                    packs = p;
                    codes = sorted(p);
                    rows.notifyDataSetChanged();
                });
            } catch (IllegalStateException e) {
                Log.w("F25Translate", "packs", e);
            }
        }).start();
    }

    private void tapped(String code) {
        if (code.equals("en") || coming.contains(code)) return;
        if (packs.contains(code)) {
            new AlertDialog.Builder(this).setMessage(getString(R.string.delete_ask, Engine.name(code)))
                    .setPositiveButton(R.string.delete, (d, w) -> Engine.delete(code).addOnCompleteListener(t -> load()))
                    .setNegativeButton(android.R.string.cancel, null).show();
            return;
        }
        coming.add(code);
        rows.notifyDataSetChanged();
        Engine.download(code, false).addOnCompleteListener(t -> {
            coming.remove(code);
            if (!t.isSuccessful()) {
                Log.w("F25Translate", "download " + code, t.getException());
                Toast.makeText(getApplicationContext(), R.string.download_failed, Toast.LENGTH_LONG).show();
            }
            load();
        });
    }

    private final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return codes.size();
        }

        @Override
        public Object getItem(int i) {
            return codes.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            LinearLayout row = (LinearLayout) old;
            if (row == null) {
                row = new LinearLayout(PacksActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(52));
                row.setPadding(dp(20), 0, dp(20), 0);
                TextView name = new TextView(PacksActivity.this), state = new TextView(PacksActivity.this);
                name.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
                state.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
                row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                row.addView(state);
            }
            String c = codes.get(i);
            ((TextView) row.getChildAt(0)).setText(Engine.name(c));
            ((TextView) row.getChildAt(1)).setText(coming.contains(c) ? R.string.coming : c.equals("en") ? R.string.built_in
                    : packs.contains(c) ? R.string.here : R.string.get);
            return row;
        }
    }
}
