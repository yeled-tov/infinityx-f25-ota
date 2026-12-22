package org.f25.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Calendar;
import java.util.Date;
import java.util.Map;

/**
 * "Custom settings": everything we added to the home screen on one page - the clock widget and its transparency, the
 * Hebrew date in the at-a-glance lines, the pinned apps of the app drawer. Opened from the launcher's own settings
 * ("Home settings"), from the clock widget's own menu, and from the F25 settings.
 */
public class HomeSettingsActivity extends Activity {
    private static final int STEP = 5;         // the slider moves in steps of 5%

    private int accent, primary, secondary;
    private LinearLayout page, root;
    private FrameLayout preview;
    private TextView percent, placed, cityName, cityTime;
    private LinearLayout cityRow;
    private Button add;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        accent = attrColor(android.R.attr.colorAccent);
        primary = attrColor(android.R.attr.textColorPrimary);
        secondary = attrColor(android.R.attr.textColorSecondary);
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {   // opened by the launcher as the widget's settings
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        setContentView(buildUi());
        showPreview(ClockWidget.transparency(this));
        if (!GoogleWeather.known(this)) {
            GoogleWeather.refresh(getApplicationContext(), new Runnable() {
                @Override
                public void run() {
                    if (!isDestroyed()) showPreview(ClockWidget.transparency(HomeSettingsActivity.this));
                }
            });
        }
        handler.post(watchPlaced);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(watchPlaced);
        ClockWidget.preview(this);                          // the widget list shows it as it was set here
        super.onPause();
    }

    /** the launcher adds the widget in its own time, after its own question */
    private final Runnable watchPlaced = new Runnable() {
        @Override
        public void run() {
            boolean on = ClockWidget.placed(HomeSettingsActivity.this).length > 0;
            placed.setVisibility(on ? View.VISIBLE : View.GONE);
            add.setVisibility(on ? View.GONE : View.VISIBLE);
            handler.postDelayed(this, 1000);
        }
    };

    // ---------------------------------------------------------------- UI helpers (same look as DrawerAppsActivity)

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
        root.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(24));
        g.setColor((accent & 0x00FFFFFF) | 0x1C000000);
        root.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(10));
        page.addView(root, lp);
        TextView t = text(getString(title), 18, true, accent);
        t.setPadding(0, 0, 0, dp(8));
        root.addView(t);
    }

    private void switchRow(int title, int summary, final String key) {
        Switch s = new Switch(this);
        s.setText(getString(title));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        s.setChecked(!"0".equals(MainActivity.readKv(confFile()).get(key)));     // on unless switched off, as in f25d
        s.setPadding(0, dp(6), 0, dp(2));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                Map<String, String> m = MainActivity.readKv(confFile());
                m.put(key, on ? "1" : "0");
                if (!MainActivity.writeKv(confFile(), m)) {
                    Toast.makeText(HomeSettingsActivity.this, R.string.homeset_no_service, Toast.LENGTH_LONG).show();
                }
            }
        });
        root.addView(s);
        TextView t = text(getString(summary), 13, false, secondary);
        t.setPadding(0, 0, 0, dp(6));
        root.addView(t);
    }

    /** midnight or sunset; with sunset also the city, and when it is there today */
    private void dayChangeRows() {
        root.addView(text(getString(R.string.hebday_title), 16, false, primary));
        RadioGroup when = new RadioGroup(this);
        when.setOrientation(LinearLayout.HORIZONTAL);
        final RadioButton midnight = radio(R.string.hebday_midnight), sunset = radio(R.string.hebday_sunset);
        LinearLayout.LayoutParams half = new RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        when.addView(midnight, half);
        when.addView(sunset, half);
        when.check(HebrewDay.atSunset(this) ? sunset.getId() : midnight.getId());
        root.addView(when);

        cityRow = new LinearLayout(this);
        cityRow.setOrientation(LinearLayout.VERTICAL);
        cityRow.setPadding(0, dp(4), 0, dp(4));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        cityRow.setBackgroundResource(tv.resourceId);
        cityName = text("", 16, false, primary);
        cityRow.addView(cityName);
        cityTime = text("", 13, false, secondary);
        cityRow.addView(cityTime);
        cityRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(HomeSettingsActivity.this)
                        .setTitle(R.string.hebday_city_pick)
                        .setSingleChoiceItems(HebrewDay.cityNames(HomeSettingsActivity.this),
                                HebrewDay.city(HomeSettingsActivity.this), new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int which) {
                                        setDayChange(true, which);
                                        d.dismiss();
                                    }
                                })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
        });
        root.addView(cityRow);
        TextView note = text(getString(R.string.hebday_summary), 13, false, secondary);
        note.setPadding(0, 0, 0, dp(6));
        root.addView(note);
        showCity();
        when.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup g, int id) {
                setDayChange(id == sunset.getId(), HebrewDay.city(HomeSettingsActivity.this));
            }
        });
    }

    private RadioButton radio(int label) {
        RadioButton b = new RadioButton(this);
        b.setId(View.generateViewId());
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        return b;
    }

    private void setDayChange(boolean sunset, int city) {
        if (!HebrewDay.set(this, sunset, city)) {
            Toast.makeText(this, R.string.homeset_no_service, Toast.LENGTH_LONG).show();
        }
        showCity();
        showPreview(ClockWidget.transparency(this));
    }

    private void showCity() {
        cityRow.setVisibility(HebrewDay.atSunset(this) ? View.VISIBLE : View.GONE);
        cityName.setText(getString(R.string.hebday_city, HebrewDay.cityNames(this)[HebrewDay.city(this)]) + "  \u203a");
        Calendar c = Calendar.getInstance();
        long at = HebrewDay.sunset(this).on(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
        cityTime.setText(getString(R.string.hebday_today, DateFormat.getTimeFormat(this).format(new Date(at))));
    }

    /** read and applied by f25d, see MainActivity */
    private File confFile() {
        File dir = createDeviceProtectedStorageContext().getFilesDir();
        dir.mkdirs();
        return new File(dir, "f25.conf");
    }

    // ---------------------------------------------------------------- the page

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(page);

        card(R.string.widget_title);
        FrameLayout wall = new FrameLayout(this);          // a colourful backdrop, to judge the transparency on
        GradientDrawable sky = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF4A7FB5, 0xFFD9A66B, 0xFF6E8F5E});
        sky.setCornerRadius(dp(20));
        wall.setBackground(sky);
        wall.setPadding(dp(4), dp(14), dp(4), dp(14));
        preview = new FrameLayout(this) {
            @Override
            public boolean onInterceptTouchEvent(MotionEvent e) {
                return true;                                // a picture, not buttons
            }
        };
        wall.addView(preview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(80)));
        root.addView(wall);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(14), 0, dp(2));
        head.addView(text(getString(R.string.widget_transparency), 16, false, primary),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        percent = text("", 14, true, accent);
        head.addView(percent);
        root.addView(head);
        SeekBar bar = new SeekBar(this);
        bar.setMax(100 / STEP);
        bar.setProgress(ClockWidget.transparency(this) / STEP);
        bar.setContentDescription(getString(R.string.widget_transparency));
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                showPreview(p * STEP);
                if (user) ClockWidget.setTransparency(HomeSettingsActivity.this, p * STEP);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        root.addView(bar);

        placed = text(getString(R.string.widget_placed), 13, false, secondary);
        placed.setPadding(0, dp(6), 0, dp(4));
        root.addView(placed);
        add = new Button(this);
        add.setText(R.string.widget_add);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Context c = HomeSettingsActivity.this;
                AppWidgetManager m = AppWidgetManager.getInstance(c);
                Bundle look = new Bundle();                 // the launcher's question shows the real thing
                look.putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW,
                        ClockWidget.row(c, ClockWidget.transparency(c)));
                if (!m.isRequestPinAppWidgetSupported()
                        || !m.requestPinAppWidget(ClockWidget.component(c), look, null)) {
                    Toast.makeText(HomeSettingsActivity.this, R.string.widget_add_failed, Toast.LENGTH_LONG).show();
                }
            }
        });
        root.addView(add);
        root.addView(text(getString(R.string.widget_hint), 13, false, secondary));

        card(R.string.sec_hebdate);
        dayChangeRows();
        switchRow(R.string.hebdate_home_title, R.string.hebdate_home_summary, "hebdate_home");
        switchRow(R.string.hebdate_lock_title, R.string.hebdate_lock_summary, "hebdate_lock");

        card(R.string.sec_drawer);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        row.addView(text(getString(R.string.drawer_title) + "  \u203a", 16, false, primary));
        row.addView(text(getString(R.string.drawer_link_summary), 13, false, secondary));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeSettingsActivity.this, DrawerAppsActivity.class));
            }
        });
        root.addView(row);
        return scroll;
    }

    private void showPreview(int transparency) {
        percent.setText(getString(R.string.widget_percent, transparency));
        preview.removeAllViews();
        preview.addView(ClockWidget.row(this, transparency).apply(this, preview));
    }
}
