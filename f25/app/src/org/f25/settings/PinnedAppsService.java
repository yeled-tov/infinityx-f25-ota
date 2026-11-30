package org.f25.settings;

import android.app.prediction.AppPredictionContext;
import android.app.prediction.AppPredictionSessionId;
import android.app.prediction.AppTarget;
import android.app.prediction.AppTargetEvent;
import android.app.prediction.AppTargetId;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.CancellationSignal;
import android.os.Process;
import android.os.UserHandle;
import android.service.appprediction.AppPredictionService;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The phone's app prediction service (framework config_defaultAppPredictionService points here, see
 * scripts/fix_overlays.py). The launcher shows what this service returns:
 *   "home"    - the top row of the app drawer: exactly the apps the user pinned in DrawerAppsActivity, in order.
 *               Nothing pinned = nothing returned, and the launcher hides the row.
 *   "hotseat" - suggested apps in empty dock slots: none (the dock shows only what the user put there).
 *   anything else ("widgets", the share sheet ...) - none; the share sheet falls back to its own ranking.
 * Before this, Google's Android System Intelligence answered with machine-learned suggestions that changed all
 * the time. Runs in the settings app's process, so the settings screen can push a change at once.
 */
public class PinnedAppsService extends AppPredictionService {
    private static final String TAG = "F25Pins";
    static final String SURFACE_HOME = "home";

    private static PinnedAppsService sInstance;

    private final Map<AppPredictionSessionId, String> surfaces = new HashMap<>();
    private final Map<AppPredictionSessionId, Integer> counts = new HashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
    }

    @Override
    public void onDestroy() {
        if (sInstance == this) sInstance = null;
        super.onDestroy();
    }

    @Override
    public void onCreatePredictionSession(AppPredictionContext context, AppPredictionSessionId sessionId) {
        String surface = context.getUiSurface();
        int count = context.getPredictedTargetCount();
        synchronized (surfaces) {
            surfaces.put(sessionId, surface);
            counts.put(sessionId, count);
        }
        if (SURFACE_HOME.equals(surface)) Pins.setSlots(this, count);
        Log.i(TAG, "session " + surface + " for " + context.getPackageName() + " (" + count + " targets)");
    }

    @Override
    public void onDestroyPredictionSession(AppPredictionSessionId sessionId) {
        synchronized (surfaces) {
            surfaces.remove(sessionId);
            counts.remove(sessionId);
        }
    }

    @Override
    public void onRequestPredictionUpdate(AppPredictionSessionId sessionId) {
        push(sessionId);
    }

    @Override
    public void onAppTargetEvent(AppPredictionSessionId sessionId, AppTargetEvent event) {
    }

    @Override
    public void onLaunchLocationShown(AppPredictionSessionId sessionId, String launchLocation,
            List<AppTargetId> targetIds) {
    }

    @Override
    public void onSortAppTargets(AppPredictionSessionId sessionId, List<AppTarget> targets,
            CancellationSignal cancellationSignal, Consumer<List<AppTarget>> callback) {
        callback.accept(targets);   // keep the caller's order
    }

    private void push(AppPredictionSessionId sessionId) {
        String surface;
        int count;
        synchronized (surfaces) {
            surface = surfaces.get(sessionId);
            Integer n = counts.get(sessionId);
            count = n == null ? 0 : n;
        }
        List<AppTarget> out = new ArrayList<>();
        if (SURFACE_HOME.equals(surface)) {
            PackageManager pm = getPackageManager();
            UserHandle me = Process.myUserHandle();
            for (ComponentName cn : Pins.load(this)) {
                if (count > 0 && out.size() >= count) break;
                try {
                    pm.getActivityInfo(cn, 0);   // skip apps that were uninstalled since
                } catch (PackageManager.NameNotFoundException e) {
                    continue;
                }
                out.add(new AppTarget.Builder(new AppTargetId("f25pin:" + cn.flattenToShortString()),
                        cn.getPackageName(), me).setClassName(cn.getClassName()).setRank(out.size()).build());
            }
        }
        updatePredictions(sessionId, out);
    }

    private void pushAllHome() {
        List<AppPredictionSessionId> ids = new ArrayList<>();
        synchronized (surfaces) {
            for (Map.Entry<AppPredictionSessionId, String> e : surfaces.entrySet()) {
                if (SURFACE_HOME.equals(e.getValue())) ids.add(e.getKey());
            }
        }
        for (AppPredictionSessionId id : ids) push(id);
    }

    /** the pinned list changed: update the launcher now (if the system has the service bound) */
    static void refreshAll() {
        PinnedAppsService s = sInstance;
        if (s != null) s.pushAllHome();
    }
}
