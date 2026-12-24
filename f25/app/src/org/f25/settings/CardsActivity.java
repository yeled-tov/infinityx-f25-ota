package org.f25.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** A page of rounded cards, the look of all F25 settings. A page fills itself in build(), again whenever it is shown. */
abstract class CardsActivity extends Activity {
    protected static final int GOOD = 0xFF1E8E3E, BAD = 0xFFD93025, NOTE = 0xFFE37400;

    protected int accent, primary, secondary;
    protected LinearLayout page, root;                 // the scrolling column, and the card being filled
    private ScrollView scroll;
    private int place, landed = -1;                    // where the user is; where the page could be put (-1: not yet)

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
        place = 0;
        rebuild();
    }

    protected final void rebuild() {
        // a page that is short for a moment (it is asking, or working) does not lose the place of the user
        if (scroll != null && landed >= 0 && scroll.getScrollY() != landed) place = scroll.getScrollY();
        landed = -1;
        final ScrollView s = scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(page);
        build();
        setContentView(scroll);
        s.post(new Runnable() {
            @Override
            public void run() {
                s.scrollTo(0, place);
                if (s == scroll) landed = s.getScrollY();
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

    /** a line with a sign: good, bad, or worth knowing */
    protected final void mark(int colour, String title, String more) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(24), dp(24));
        lp.setMarginEnd(dp(12));
        View b = badge(colour == GOOD ? R.drawable.ic_ed_done : R.drawable.ic_ed_lock, colour, 24);
        row.addView(b, lp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 15, false, primary));
        if (!more.isEmpty()) texts.addView(text(more, 12, false, colour == BAD ? BAD : secondary));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(row);
    }

    // ---------------------------------------------------------------- the pages of the editions

    protected final GradientDrawable round(int colour, int corner) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(corner));
        g.setColor(colour);
        return g;
    }

    /** a white icon on a coloured square */
    protected final ImageView badge(int icon, int colour, int size) {
        ImageView v = new ImageView(this);
        v.setImageResource(icon);
        v.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
        int pad = dp(size) * 27 / 100;
        v.setPadding(pad, pad, pad, pad);
        v.setBackground(round(colour, size / 3));
        return v;
    }

    protected final void heading(int title, int summary) {
        TextView t = text(getString(title), 24, true, primary);
        t.setPadding(dp(4), dp(16), dp(4), dp(4));
        page.addView(t);
        if (summary == 0) return;
        TextView s = text(getString(summary), 14, false, secondary);
        s.setPadding(dp(4), 0, dp(4), dp(8));
        page.addView(s);
    }

    protected final LinearLayout buttons() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.END);
        bar.setPadding(0, dp(10), 0, 0);
        page.addView(bar);
        return bar;
    }

    protected final void big(LinearLayout bar, int label, boolean main, View.OnClickListener tap) {
        TextView t = text(getString(label), 17, true, main ? 0xFFFFFFFF : accent);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(26), dp(12), dp(26), dp(12));
        t.setFocusable(true);
        t.setBackground(round(main ? 0xFF1A73E8 : 0, 26));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        t.setForeground(getDrawable(tv.resourceId));
        t.setOnClickListener(tap);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(8));
        bar.addView(t, lp);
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
