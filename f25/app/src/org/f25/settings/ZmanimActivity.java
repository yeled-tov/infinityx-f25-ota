package org.f25.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.DialogInterface;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Date;

/** All times of the Jewish day in the chosen city, and the coming Shabbat or holiday. Opened from its widget too. */
public class ZmanimActivity extends CardsActivity {
    private int offset;                                  // days from today

    @Override
    void build() {
        long now = System.currentTimeMillis(), day = Zmanim.noon(now, offset);
        Sunset place = HebrewDay.sunset(this);

        card(0);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(step("\u2039", R.string.zmanim_prev, -1));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER);
        TextView heb = text(HebrewDate.dateString(day), 18, true, accent),
                date = text(DateFormat.format(getString(R.string.widget_date_format), day), 14, false, secondary);
        heb.setGravity(Gravity.CENTER);
        date.setGravity(Gravity.CENTER);
        mid.addView(heb);
        mid.addView(date);
        head.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(step("\u203a", R.string.zmanim_next, 1));
        root.addView(head);
        row(getString(R.string.hebday_city, HebrewDay.cityName(this)), null, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickCity(ZmanimActivity.this, new Runnable() {
                    @Override
                    public void run() {
                        rebuild();
                    }
                });
            }
        });

        card(R.string.zmanim_title);
        long[] t = Zmanim.of(day, place);
        String[] names = getResources().getStringArray(R.array.zmanim_names);
        int next = -1;
        for (int i = 0; offset == 0 && i < t.length; i++) if (t[i] > now && (next < 0 || t[i] < t[next])) next = i;
        for (int i = 0; i < t.length; i++) line(names[i], t[i] < 0 ? "\u2013" : time(t[i]), i == next);

        long[] holy = Zmanim.holy(day, place, HebrewDay.diaspora(this), HebrewDay.candles(this), false);
        if (holy != null) {
            card(R.string.zmanim_holy);
            line(getString(R.string.zmanim_candles, HebrewDay.candles(this)), weekday(holy[0]) + time(holy[0]), false);
            line(getString(R.string.zmanim_out), weekday(holy[1]) + time(holy[1]), false);
            line(getString(R.string.zmanim_out_tam), time(Zmanim.end(holy[1], place, true)), false);
        }

        card(0);
        if (ZmanimWidget.placed(this).length == 0) {
            button(R.string.zmanim_add, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppWidgetManager m = AppWidgetManager.getInstance(ZmanimActivity.this);
                    if (!m.isRequestPinAppWidgetSupported()
                            || !m.requestPinAppWidget(ZmanimWidget.component(ZmanimActivity.this), null, null)) {
                        Toast.makeText(ZmanimActivity.this, R.string.widget_add_failed, Toast.LENGTH_LONG).show();
                    }
                }
            });
        }
        note(getString(R.string.zmanim_note));
    }

    private void line(String name, String time, boolean next) {
        LinearLayout l = new LinearLayout(this);
        l.setPadding(0, dp(7), 0, dp(7));
        l.addView(text(name, 16, next, next ? accent : primary),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        l.addView(text(time, 16, true, next ? accent : primary));
        root.addView(l);
    }

    private String time(long t) {
        return DateFormat.getTimeFormat(this).format(new Date(t));
    }

    private static String weekday(long t) {
        return DateFormat.format("EEE", t) + " ";
    }

    private TextView step(String sign, int label, final int by) {
        TextView t = text(sign, 28, true, accent);
        t.setContentDescription(getString(label));
        t.setPadding(dp(14), dp(4), dp(14), dp(8));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                offset += by;
                rebuild();
            }
        });
        return t;
    }

    static void pickCity(final Activity a, final Runnable done) {
        new AlertDialog.Builder(a).setTitle(R.string.zmanim_city_pick)
                .setSingleChoiceItems(HebrewDay.cityNames(a), HebrewDay.city(a), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        HebrewDay.set(a, HebrewDay.atSunset(a), which);
                        d.dismiss();
                        done.run();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }
}
