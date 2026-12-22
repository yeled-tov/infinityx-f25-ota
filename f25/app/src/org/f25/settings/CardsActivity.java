package org.f25.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** A page of rounded cards, the look of all F25 settings. A page fills itself in build(), again whenever it is shown. */
abstract class CardsActivity extends Activity {
    protected int accent, primary, secondary;
    protected LinearLayout page, root;                 // the scrolling column, and the card being filled
    private ScrollView scroll;

    interface Pick {
        void picked(int which);
    }

    interface Switched {
        void to(boolean on);
    }

    /** card(...) and then the rows of that card, and so on */
    abstract void build();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        accent = attrColor(android.R.attr.colorAccent);
        primary = attrColor(android.R.attr.textColorPrimary);
        secondary = attrColor(android.R.attr.textColorSecondary);
    }

    @Override
    protected void onResume() {
        super.onResume();
        rebuild();
    }

    /** another page in the same window: it begins at its top */
    protected final void rebuildFromTop() {
        scroll = null;
        rebuild();
    }

    protected final void rebuild() {
        final int y = scroll == null ? 0 : scroll.getScrollY();
        scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(page);
        build();
        setContentView(scroll);
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, y);
            }
        });
    }

    protected final int dp(int v) {
        return dp(this, v);
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    private int attrColor(int attr) {
        TypedArray a = obtainStyledAttributes(new int[]{attr});
        int c = a.getColor(0, 0xFF808080);
        a.recycle();
        return c;
    }

    protected final TextView text(CharSequence s, float sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(color);
        t.setTextDirection(View.TEXT_DIRECTION_LOCALE);      // also when a Hebrew line begins with an English word
        return t;
    }

    /** title 0 = a card without one */
    protected final void card(int title) {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(24));
        g.setColor((accent & 0x00FFFFFF) | 0x1C000000);
        root.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(10));
        page.addView(root, lp);
        if (title == 0) return;
        TextView t = text(getString(title), 18, true, accent);
        t.setPadding(0, 0, 0, dp(8));
        root.addView(t);
    }

    protected final TextView note(CharSequence s) {
        TextView t = text(s, 13, false, secondary);
        t.setPadding(0, dp(2), 0, dp(8));
        root.addView(t);
        return t;
    }

    /** a title with a line under it; opens something when it can be tapped */
    protected final LinearLayout row(CharSequence title, CharSequence summary, View.OnClickListener tap) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(8));
        box.addView(text(tap == null ? title : title + "  \u203a", 16, false, primary));
        if (summary != null && summary.length() > 0) box.addView(text(summary, 13, false, secondary));
        if (tap != null) {
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            box.setBackgroundResource(tv.resourceId);
            box.setOnClickListener(tap);
        }
        root.addView(box);
        return box;
    }

    protected final void open(CharSequence title, CharSequence summary, final Class<?> page) {
        row(title, summary, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(CardsActivity.this, page));
            }
        });
    }

    protected final Switch toggle(int title, int summary, boolean on, final Switched to) {
        Switch s = new Switch(this);
        s.setText(title);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        s.setChecked(on);
        s.setPadding(0, dp(6), 0, dp(2));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean now) {
                to.to(now);
            }
        });
        root.addView(s);
        if (summary != 0) note(getString(summary));
        return s;
    }

    protected final RadioGroup radios(String[] labels, int chosen, final Pick pick) {
        RadioGroup g = new RadioGroup(this);
        final int[] ids = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(ids[i] = View.generateViewId());
            b.setText(labels[i]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            g.addView(b, new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (chosen >= 0 && chosen < ids.length) g.check(ids[chosen]);
        g.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int id) {
                for (int i = 0; i < ids.length; i++) if (ids[i] == id) pick.picked(i);
            }
        });
        root.addView(g);
        return g;
    }

    protected final Button button(int label, View.OnClickListener tap) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(tap);
        root.addView(b);
        return b;
    }
}
