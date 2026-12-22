package org.f25.settings;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

/**
 * Home screen widget: clock, Gregorian date, Hebrew date and Google's weather. Every part opens its own app
 * (WidgetTapActivity). It does not use the launcher's at-a-glance, so it works with that switched off.
 *
 * The clock and the Gregorian date run by themselves in the launcher (TextClock). The Hebrew date changes at midnight
 * and the weather every quarter of an hour, both with alarms that do not wake the phone: one that came due while it
 * slept fires the moment it wakes, before anyone can look at the widget. f25d's nudge at boot (HebDateReceiver) sets
 * them again, since alarms do not survive a restart.
 */
public class ClockWidget extends AppWidgetProvider {
    static final String TICK = "org.f25.settings.WIDGET_TICK";
    static final int DEFAULT_TRANSPARENCY = 30;

    // ---------------------------------------------------------------- settings

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("widget", Context.MODE_PRIVATE);
    }

    /** 0 = solid background, 100 = none */
    static int transparency(Context c) {
        return Math.max(0, Math.min(100, prefs(c).getInt("transparency", DEFAULT_TRANSPARENCY)));
    }

    static void setTransparency(Context c, int percent) {
        prefs(c).edit().putInt("transparency", percent).apply();
        update(c);
    }

    static ComponentName component(Context c) {
        return new ComponentName(c, ClockWidget.class);
    }

    static int[] placed(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(component(c));
    }

    // ---------------------------------------------------------------- events

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        refresh(c);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        update(c);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (TICK.equals(i.getAction())) refresh(c);
        else super.onReceive(c, i);
    }

    @Override
    public void onDisabled(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.cancel(tick(c, 1));
        am.cancel(tick(c, 2));
        GoogleWeather.release(c);
    }

    /** Shows what is known right away, sets the alarms and asks for the weather. */
    private void refresh(final Context c) {
        update(c);
        schedule(c);
        final PendingResult result = goAsync();
        GoogleWeather.refresh(c.getApplicationContext(), new Runnable() {
            @Override
            public void run() {
                update(c);
                if (result != null) result.finish();
            }
        });
    }

    /** For the other receivers of the app: does nothing when no widget is placed. */
    static void nudge(Context c) {
        if (placed(c).length > 0) c.sendBroadcast(new Intent(TICK).setComponent(component(c)));
    }

    private static PendingIntent tick(Context c, int request) {
        return PendingIntent.getBroadcast(c, request, new Intent(TICK).setComponent(component(c)),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void schedule(Context c) {
        if (placed(c).length == 0) return;
        AlarmManager am = c.getSystemService(AlarmManager.class);
        Calendar midnight = Calendar.getInstance();
        midnight.add(Calendar.DAY_OF_MONTH, 1);
        midnight.set(Calendar.HOUR_OF_DAY, 0);
        midnight.set(Calendar.MINUTE, 0);
        midnight.set(Calendar.SECOND, 1);
        midnight.set(Calendar.MILLISECOND, 0);
        am.setExact(AlarmManager.RTC, midnight.getTimeInMillis(), tick(c, 1));
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES, tick(c, 2));
    }

    // ---------------------------------------------------------------- the picture

    static void update(Context c) {
        int[] ids = placed(c);
        if (ids.length > 0) AppWidgetManager.getInstance(c).updateAppWidget(ids, views(c, transparency(c)));
    }

    /** the launcher picks the layout that fits the size the user gave the widget */
    private static RemoteViews views(Context c, int transparency) {
        Map<SizeF, RemoteViews> m = new HashMap<>();
        m.put(new SizeF(200, 40), row(c, transparency));
        m.put(new SizeF(200, 140), fill(c, R.layout.widget_tall, transparency));
        return new RemoteViews(m);
    }

    /** the one-row layout; also the preview on the settings screen */
    static RemoteViews row(Context c, int transparency) {
        return fill(c, R.layout.widget_row, transparency);
    }

    private static RemoteViews fill(Context c, int layout, int transparency) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        long now = System.currentTimeMillis();
        v.setInt(R.id.w_bg, "setImageAlpha", 255 * (100 - transparency) / 100);
        v.setTextViewText(R.id.w_heb, HebrewDate.dateString(now) + " \u00b7 " + HebrewDate.shortParsha(now));
        if (GoogleWeather.known(c)) {
            Bitmap icon = GoogleWeather.icon(c);
            if (icon != null) v.setImageViewBitmap(R.id.w_icon, icon);
            else v.setImageViewResource(R.id.w_icon, R.drawable.ic_weather);
            String today = GoogleWeather.today(c);
            v.setTextViewText(R.id.w_temp, GoogleWeather.temperature(c));
            v.setTextViewText(R.id.w_today, today);
            v.setViewVisibility(R.id.w_today, today.isEmpty() ? View.GONE : View.VISIBLE);
            v.setContentDescription(R.id.w_weather, GoogleWeather.temperature(c) + ", " + today);
        } else {
            v.setImageViewResource(R.id.w_icon, R.drawable.ic_weather);
            v.setTextViewText(R.id.w_temp, c.getString(R.string.widget_no_temp));
            v.setViewVisibility(R.id.w_today, View.GONE);
            v.setContentDescription(R.id.w_weather, c.getString(R.string.widget_weather));
        }
        tap(c, v, R.id.w_clock, WidgetTapActivity.CLOCK);
        tap(c, v, R.id.w_greg, WidgetTapActivity.CALENDAR);
        tap(c, v, R.id.w_heb, WidgetTapActivity.HEBREW);
        tap(c, v, R.id.w_today, WidgetTapActivity.WEATHER);
        tap(c, v, R.id.w_weather, WidgetTapActivity.WEATHER);
        return v;
    }

    private static void tap(Context c, RemoteViews v, int view, String what) {
        Intent i = new Intent(what).setClass(c, WidgetTapActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        v.setOnClickPendingIntent(view, PendingIntent.getActivity(c, 0, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }
}
