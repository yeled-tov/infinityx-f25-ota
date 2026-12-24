package org.f25.settings;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.widget.Toast;

/**
 * An invisible step between a tap on the clock widget and the app it opens. The app is looked up at that moment and not
 * when the widget is drawn, so replacing or removing a calendar never leaves a dead button behind.
 */
public class WidgetTapActivity extends Activity {
    static final String CLOCK = "org.f25.settings.TAP_CLOCK", CALENDAR = "org.f25.settings.TAP_CALENDAR",
            HEBREW = "org.f25.settings.TAP_HEBREW", WEATHER = "org.f25.settings.TAP_WEATHER";

    private static final String HEBREW_CALENDAR = "com.lionscribe.hebdate";
    private static final String GOOGLE_CALENDAR = "com.google.android.calendar";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String what = getIntent().getAction();
        if (WEATHER.equals(what)) {
            GoogleWeather.open(this, new GoogleWeather.Opened() {
                @Override
                public void opened(boolean ok) {
                    done(ok, R.string.widget_weather_none);
                }
            });
        } else if (CLOCK.equals(what)) {
            done(clock(), R.string.widget_app_none);
        } else {
            // a phone that was just flashed has no calendar of any kind: the times of the Jewish day are always there
            done(HEBREW.equals(what) && app(HEBREW_CALENDAR) || calendar()
                    || start(new Intent(this, ZmanimActivity.class)), R.string.widget_app_none);
        }
    }

    private void done(boolean ok, int problem) {
        if (!ok) Toast.makeText(getApplicationContext(), problem, Toast.LENGTH_LONG).show();
        finish();
    }

    private boolean start(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private boolean app(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        return i != null && start(i);
    }

    private boolean calendar() {
        return app(GOOGLE_CALENDAR)
                || start(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR));
    }

    /** the clock app itself (its last page), whichever app handles alarms on this phone */
    private boolean clock() {
        Intent alarms = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
        ResolveInfo r = getPackageManager().resolveActivity(alarms, 0);
        return r != null && app(r.activityInfo.packageName) || start(alarms);
    }
}
