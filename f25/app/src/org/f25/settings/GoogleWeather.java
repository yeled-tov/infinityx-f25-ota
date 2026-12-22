package org.f25.settings;

import android.app.Activity;
import android.app.smartspace.SmartspaceAction;
import android.app.smartspace.SmartspaceConfig;
import android.app.smartspace.SmartspaceManager;
import android.app.smartspace.SmartspaceSession;
import android.app.smartspace.SmartspaceTarget;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/**
 * The weather of the Google app: what it shows, and the way into its weather screen.
 *
 * Data: the system's smartspace service, the channel Google itself feeds the at-a-glance with (temperature, today's
 * high / low, condition, picture). It does not depend on the launcher's own at-a-glance being switched on.
 *
 * Tap: Google's weather screen is not exported, and the link that comes with the smartspace data asks for a permission
 * only the Pixel launcher defines. Google's at-a-glance WIDGET does open it, so we keep one instance of that widget (an
 * app widget host with no window, like a launcher's) and press its weather button. That button is also the second
 * source of data when smartspace has nothing.
 */
final class GoogleWeather {
    private static final String TAG = "F25Weather";
    private static final ComponentName WIDGET = new ComponentName("com.google.android.googlequicksearchbox",
            "com.google.android.apps.gsa.staticplugins.smartspace.widget.SmartspaceWidgetProvider");
    private static final int HOST = 25;
    private static final int FEATURE_WEATHER = 1;             // SmartspaceTarget.FEATURE_WEATHER
    private static final long ANSWER_MS = 6000;
    private static final long STALE_MS = 3 * 60 * 60 * 1000L; // older than this is not "the weather now"
    private static final int ICON_PX = 108;

    private GoogleWeather() {
    }

    // ---------------------------------------------------------------- what was last heard

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("weather", Context.MODE_PRIVATE);
    }

    private static File iconFile(Context c) {
        return new File(c.getFilesDir(), "weather.png");
    }

    static boolean known(Context c) {
        long age = System.currentTimeMillis() - prefs(c).getLong("time", 0);
        return age > -60000 && age < STALE_MS;
    }

    /** "14°C" */
    static String temperature(Context c) {
        return prefs(c).getString("temp", "");
    }

    /** "22° / 9° · mostly clear", or only the condition */
    static String today(Context c) {
        return prefs(c).getString("today", "");
    }

    static Bitmap icon(Context c) {
        return BitmapFactory.decodeFile(iconFile(c).getPath());
    }

    private static void store(Context c, CharSequence temp, CharSequence today, Drawable icon) {
        if (icon != null) {
            Bitmap b = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
            icon.setBounds(0, 0, ICON_PX, ICON_PX);
            icon.draw(new Canvas(b));
            File tmp = new File(c.getFilesDir(), "weather.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (Exception e) {
                Log.w(TAG, "icon", e);
            }
            tmp.renameTo(iconFile(c));
        }
        prefs(c).edit().putString("temp", temp.toString()).putString("today", today == null ? "" : today.toString())
                .putLong("time", System.currentTimeMillis()).commit();
    }

    // ---------------------------------------------------------------- asking again

    /** Asks for the current weather; done runs on the main thread, once, whether or not there was an answer. */
    static void refresh(final Context c, final Runnable done) {
        final Handler main = new Handler(Looper.getMainLooper());
        final SmartspaceSession[] session = new SmartspaceSession[1];
        final boolean[] over = new boolean[1];
        final Runnable finish = new Runnable() {
            @Override
            public void run() {
                if (over[0]) return;
                over[0] = true;
                main.removeCallbacksAndMessages(null);
                try {
                    if (session[0] != null) session[0].close();
                } catch (Throwable t) {
                    Log.w(TAG, "close", t);
                }
                done.run();
            }
        };
        try {
            SmartspaceManager m = (SmartspaceManager) c.getSystemService("smartspace");
            session[0] = m.createSmartspaceSession(new SmartspaceConfig.Builder(c, "home").build());
            session[0].addOnTargetsAvailableListener(c.getMainExecutor(),
                    new SmartspaceSession.OnTargetsAvailableListener() {
                        @Override
                        public void onTargetsAvailable(List<SmartspaceTarget> targets) {
                            if (!over[0] && fromSmartspace(c, targets)) finish.run();
                        }
                    });
            session[0].requestSmartspaceUpdate();
        } catch (Throwable t) {                               // a system API: never let a change in it break the widget
            Log.w(TAG, "smartspace", t);
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                fromWidget(c);
                finish.run();
            }
        }, session[0] == null ? 0 : ANSWER_MS);
    }

    private static boolean fromSmartspace(Context c, List<SmartspaceTarget> targets) {
        try {
            for (SmartspaceTarget t : targets) {
                SmartspaceAction a = t.getHeaderAction();
                if (t.getFeatureType() != FEATURE_WEATHER || a == null || !degrees(a.getTitle())) continue;
                CharSequence today = a.getContentDescription();
                try {                                         // "today, 22°C / 9°C · mostly clear", or once more only the temperature
                    CharSequence s = t.getTemplateData().getSubtitleItem().getText().getText();
                    if (degrees(s) && !tidy(s).equals(tidy(a.getTitle()))) today = tidy(s);
                } catch (Throwable ignored) {
                }
                store(c, a.getTitle(), today, a.getIcon() == null ? null : a.getIcon().loadDrawable(c));
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "targets", t);
        }
        return false;
    }

    /** "22°C / 9°C" to "22° / 9°", each number kept in one piece inside right-to-left text */
    static String tidy(CharSequence s) {
        return s.toString().replaceAll("[\\u200e\\u200f]*([-\u2212]?)[\\u200e\\u200f]*(\\d+)[\\u200e\\u200f]*\u00b0[CF]?",
                "\u2066$1$2\u00b0\u2069");
    }

    private static boolean degrees(CharSequence s) {
        return s != null && s.toString().indexOf('\u00b0') >= 0;
    }

    // ---------------------------------------------------------------- our instance of Google's widget

    /** Google's widget as it looks now, or null (no Google app, or binding refused). */
    private static AppWidgetHostView hosted(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            AppWidgetHost host = new AppWidgetHost(c.getApplicationContext(), HOST);
            int id = prefs(c).getInt("widget", 0);
            AppWidgetProviderInfo info = id == 0 ? null : m.getAppWidgetInfo(id);
            if (info == null) {
                host.deleteHost();                            // never leave an instance nobody uses behind
                id = host.allocateAppWidgetId();
                Bundle size = new Bundle();
                size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 380);
                size.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 380);
                size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 100);
                size.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 100);
                if (!m.bindAppWidgetIdIfAllowed(id, WIDGET, size)) {
                    host.deleteAppWidgetId(id);
                    Log.w(TAG, "Google's widget is not available");
                    return null;
                }
                prefs(c).edit().putInt("widget", id).commit();
                info = m.getAppWidgetInfo(id);
            }
            return host.createView(c, id, info);
        } catch (Throwable t) {
            Log.w(TAG, "host", t);
            return null;
        }
    }

    /** Makes sure Google's widget is there and filled before the first tap. */
    static void prepare(Context c) {
        hosted(c);
    }

    /** The last widget of ours is gone: Google's goes too. */
    static void release(Context c) {
        try {
            new AppWidgetHost(c.getApplicationContext(), HOST).deleteHost();
        } catch (Throwable t) {
            Log.w(TAG, "release", t);
        }
        prefs(c).edit().remove("widget").commit();
    }

    /** The round button with the temperature: a clickable view with a "°" text, outside the scrolling part. */
    private static View button(View v) {
        if (v instanceof AdapterView) return null;
        if (v.hasOnClickListeners() && text(v) != null) return v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                View b = button(((ViewGroup) v).getChildAt(i));
                if (b != null) return b;
            }
        }
        return null;
    }

    private static CharSequence text(View v) {
        if (v instanceof TextView && degrees(((TextView) v).getText())) return ((TextView) v).getText();
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                CharSequence s = text(((ViewGroup) v).getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    private static ImageView picture(View v) {
        if (v instanceof ImageView && v.getContentDescription() != null && ((ImageView) v).getDrawable() != null) {
            return (ImageView) v;
        }
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                ImageView p = picture(((ViewGroup) v).getChildAt(i));
                if (p != null) return p;
            }
        }
        return null;
    }

    private static void fromWidget(Context c) {
        View w = hosted(c), b = w == null ? null : button(w);
        if (b == null) return;
        ImageView p = picture(b);
        store(c, text(b), p == null ? null : p.getContentDescription(), p == null ? null : p.getDrawable());
    }

    /**
     * Opens Google's weather screen. Google fills a new widget only a moment after it was created, so when there is no
     * button yet we look again for a few seconds. done runs once; its argument tells whether the screen was opened.
     */
    static void open(final Activity a, final Opened done) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Runnable() {
            private int tries;

            @Override
            public void run() {
                View w = hosted(a), b = w == null ? null : button(w);
                if (b != null) done.opened(b.performClick());
                else if (w == null || ++tries > 16) done.opened(false);
                else main.postDelayed(this, 250);
            }
        }.run();
    }

    interface Opened {
        void opened(boolean ok);
    }
}
