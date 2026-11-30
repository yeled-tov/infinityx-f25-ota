package org.f25.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "Pinned apps in the app drawer": the apps in the top row of the launcher's app drawer, chosen and ordered by
 * the user (served to the launcher by PinnedAppsService). Also opened by the launcher's own "Suggestions" entry.
 */
public class DrawerAppsActivity extends Activity {

    private int accent, secondary;
    private LinearLayout page, root, listBox;
    private TextView slotsView;
    private Button clearButton;
    private List<ComponentName> pins = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        accent = attrColor(android.R.attr.colorAccent);
        secondary = attrColor(android.R.attr.textColorSecondary);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        pins = Pins.load(this);
        refresh();
    }

    // ---------------------------------------------------------------- UI helpers (same look as KeysActivity)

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

        card(R.string.drawer_title);
        root.addView(text(getString(R.string.drawer_hint), 13, false, secondary));
        slotsView = text("", 13, false, secondary);
        slotsView.setPadding(0, dp(6), 0, 0);
        root.addView(slotsView);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(0, dp(8), 0, dp(4));
        root.addView(listBox);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button choose = new Button(this);
        choose.setText(R.string.drawer_choose);
        choose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseApps();
            }
        });
        clearButton = new Button(this);
        clearButton.setText(R.string.drawer_clear);
        clearButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pins.clear();
                commit();
            }
        });
        buttons.addView(choose, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3));
        buttons.addView(clearButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        root.addView(buttons);
        return scroll;
    }

    private String label(ComponentName cn) {
        PackageManager pm = getPackageManager();
        try {
            ActivityInfo ai = pm.getActivityInfo(cn, 0);
            return ai.loadLabel(pm).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return getString(R.string.drawer_missing, cn.getPackageName());
        }
    }

    private Drawable icon(ComponentName cn) {
        try {
            return getPackageManager().getActivityIcon(cn);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private TextView smallButton(String s, int description, boolean enabled, View.OnClickListener l) {
        TextView t = text(s, 18, false, enabled ? accent : (secondary & 0x00FFFFFF) | 0x55000000);
        t.setGravity(Gravity.CENTER);
        t.setContentDescription(getString(description));
        t.setEnabled(enabled);
        if (enabled) {
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
            t.setBackgroundResource(tv.resourceId);
            t.setOnClickListener(l);
        }
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return t;
    }

    private void refresh() {
        int slots = Pins.slots(this);
        slotsView.setVisibility(slots > 0 ? View.VISIBLE : View.GONE);
        if (slots > 0) slotsView.setText(getString(R.string.drawer_slots, slots));
        clearButton.setEnabled(!pins.isEmpty());
        listBox.removeAllViews();
        if (pins.isEmpty()) {
            TextView t = text(getString(R.string.drawer_empty), 15, false, 0);
            t.setPadding(0, dp(6), 0, dp(6));
            listBox.addView(t);
            return;
        }
        for (int i = 0; i < pins.size(); i++) {
            final int pos = i;
            ComponentName cn = pins.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            ImageView iv = new ImageView(this);
            Drawable d = icon(cn);
            if (d != null) iv.setImageDrawable(d);
            row.addView(iv, new LinearLayout.LayoutParams(dp(32), dp(32)));
            TextView name = text((i + 1) + ".  " + label(cn), 16, slots > 0 && i < slots, 0);
            if (slots > 0 && i >= slots) name.setTextColor(secondary);
            name.setPadding(dp(10), 0, dp(4), 0);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(smallButton("▲", R.string.drawer_up, i > 0, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Collections.swap(pins, pos, pos - 1);
                    commit();
                }
            }));
            row.addView(smallButton("▼", R.string.drawer_down, i < pins.size() - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Collections.swap(pins, pos, pos + 1);
                    commit();
                }
            }));
            row.addView(smallButton("✕", R.string.drawer_remove, true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pins.remove(pos);
                    commit();
                }
            }));
            listBox.addView(row);
        }
    }

    private void commit() {
        Pins.save(this, pins);
        refresh();
    }

    private void chooseApps() {
        final PackageManager pm = getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        final List<ComponentName> apps = new ArrayList<>();
        final Map<ComponentName, String> names = new HashMap<>();
        for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
            ComponentName cn = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
            if (names.containsKey(cn)) continue;
            apps.add(cn);
            names.put(cn, r.loadLabel(pm).toString());
        }
        final Collator col = Collator.getInstance();
        Collections.sort(apps, new Comparator<ComponentName>() {
            @Override
            public int compare(ComponentName x, ComponentName y) {
                return col.compare(names.get(x), names.get(y));
            }
        });
        String[] labels = new String[apps.size()];
        final boolean[] checked = new boolean[apps.size()];
        for (int k = 0; k < apps.size(); k++) {
            labels[k] = names.get(apps.get(k));
            checked[k] = pins.contains(apps.get(k));
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.drawer_choose)
                .setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which, boolean on) {
                        checked[which] = on;
                    }
                })
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        // keep the order of apps that stay pinned, add new ones at the end (alphabetically)
                        List<ComponentName> next = new ArrayList<>();
                        for (ComponentName cn : pins) {
                            int k = apps.indexOf(cn);
                            if (k < 0 || checked[k]) next.add(cn);   // k < 0: not launchable now, leave it
                        }
                        for (int k = 0; k < apps.size(); k++) {
                            if (checked[k] && !next.contains(apps.get(k))) next.add(apps.get(k));
                        }
                        pins = next;
                        commit();
                    }
                })
                .setNegativeButton(R.string.dlg_cancel, null)
                .show();
    }
}
