package android.service.appprediction;

import android.app.Service;
import android.app.prediction.AppPredictionContext;
import android.app.prediction.AppPredictionSessionId;
import android.app.prediction.AppTarget;
import android.app.prediction.AppTargetEvent;
import android.app.prediction.AppTargetId;
import android.content.Intent;
import android.os.CancellationSignal;
import android.os.IBinder;

import java.util.List;
import java.util.function.Consumer;

/**
 * COMPILE-ONLY stub of a @SystemApi class that is missing from the public SDK android.jar. It is never packaged
 * (build_f25app.sh compiles stubs/ separately and only puts src/ into classes.dex); at run time the framework's
 * real class is used. Names, parameter types and final/abstract flags match framework.jar of Android 17
 * (checked on the phone): onBind and updatePredictions are final there, so subclasses must not override them.
 */
public abstract class AppPredictionService extends Service {
    public void onCreatePredictionSession(AppPredictionContext context, AppPredictionSessionId sessionId) {
    }

    public abstract void onAppTargetEvent(AppPredictionSessionId sessionId, AppTargetEvent event);

    public abstract void onLaunchLocationShown(AppPredictionSessionId sessionId, String launchLocation,
            List<AppTargetId> targetIds);

    public abstract void onSortAppTargets(AppPredictionSessionId sessionId, List<AppTarget> targets,
            CancellationSignal cancellationSignal, Consumer<List<AppTarget>> callback);

    public void onStartPredictionUpdates() {
    }

    public void onStopPredictionUpdates() {
    }

    public abstract void onRequestPredictionUpdate(AppPredictionSessionId sessionId);

    public void onDestroyPredictionSession(AppPredictionSessionId sessionId) {
    }

    public final void updatePredictions(AppPredictionSessionId sessionId, List<AppTarget> targets) {
    }

    @Override
    public final IBinder onBind(Intent intent) {
        return null;
    }
}
