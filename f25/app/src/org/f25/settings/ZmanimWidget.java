package org.f25.settings;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.widget.RemoteViews;

import java.util.Date;

/**
 * Home screen widget with four times of the day: sunrise, the end of Shma, sunset and the stars; on the eve of Shabbat
 * or a holiday also candle lighting, and on its last day the end of it. The next one is marked. After the stars it shows
 * tomorrow. Its own alarm moves it on; like ClockWidget's it does not wake the phone.
 */
public class ZmanimWidget extends AppWidgetProvider {
    private static final int[] CELLS = {R.id.z_1, R.id.z_2, R.id.z_3, R.id.z_4};
    private static final int[] NAMES = {R.id.z_name_1, R.id.z_name_2, R.id.z_name_3, R.id.z_name_4};
    private static final int[] TIMES = {R.id.z_time_1, R.id.z_time_2, R.id.z_time_3, R.id.z_time_4};

    static ComponentName component(Context c) {
        return new ComponentName(c, ZmanimWidget.class);
    }

    static int[] placed(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(component(c));
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (ClockWidget.TICK.equals(i.getAction())) update(c);
        else super.onReceive(c, i);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        update(c);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        update(c);
    }

    @Override
    public void onDisabled(Context c) {
        c.getSystemService(AlarmManager.class).cancel(tick(c));
    }

    private static PendingIntent tick(Context c) {
        return PendingIntent.getBroadcast(c, 3, new Intent(ClockWidget.TICK).setComponent(component(c)),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void update(Context c) {
        int[] ids = placed(c);
        if (ids.length == 0) return;
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        AppWidgetManager.getInstance(c).updateAppWidget(ids, view(c, now, ClockWidget.transparency(c)));
        for (int d = 0; d < 2; d++) {
            for (long t : Zmanim.of(Zmanim.noon(now, d), HebrewDay.sunset(c))) if (t > now) next = Math.min(next, t);
        }
        if (next != Long.MAX_VALUE) c.getSystemService(AlarmManager.class).setExact(AlarmManager.RTC, next + 1000, tick(c));
    }

    static RemoteViews view(Context c, long now, int transparency) {
        Sunset place = HebrewDay.sunset(c);
        long day = now;
        long[] t = Zmanim.of(day, place);
        if (t[Zmanim.STARS] > 0 && now >= t[Zmanim.STARS]) {
            day = Zmanim.noon(now, 1);
            t = Zmanim.of(day, place);
        }
        String[] names = c.getResources().getStringArray(R.array.zmanim_short);
        String[] label = {names[0], names[1], names[2], names[3]};
        long[] time = {t[Zmanim.SUNRISE], t[Zmanim.SHMA], t[Zmanim.SUNSET], t[Zmanim.STARS]};
        boolean diaspora = HebrewDay.diaspora(c), today = HebrewDate.holy(day, diaspora),
                tomorrow = HebrewDate.holy(Zmanim.noon(day, 1), diaspora);
        if (!today && tomorrow) {                       // the eve: candle lighting instead of sunrise, which has passed
            label[0] = names[1];
            time[0] = time[1];
            label[1] = names[4];
            time[1] = Zmanim.holy(day, place, diaspora, HebrewDay.candles(c), false)[0];
        } else if (today && !tomorrow) {
            label[3] = names[5];
            time[3] = Zmanim.end(day, place, false);
        }

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.zmanim_row);
        v.setInt(R.id.w_bg, "setImageAlpha", 255 * (100 - transparency) / 100);
        int next = -1;
        for (int i = 3; i >= 0; i--) if (time[i] > now) next = i;
        for (int i = 0; i < 4; i++) {
            v.setTextViewText(NAMES[i], label[i]);
            v.setTextViewText(TIMES[i], time[i] < 0 ? "\u2013" : DateFormat.getTimeFormat(c).format(new Date(time[i])));
            v.setInt(CELLS[i], "setBackgroundResource", i == next ? R.drawable.widget_chip : 0);
        }
        String when = day == now ? HebrewDay.cityName(c) : c.getString(R.string.zmanim_tomorrow, HebrewDay.cityName(c));
        v.setTextViewText(R.id.z_place, when);
        v.setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(c, 4,
                new Intent(c, ZmanimActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return v;
    }
}
