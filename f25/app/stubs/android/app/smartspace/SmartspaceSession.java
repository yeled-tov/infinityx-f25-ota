package android.app.smartspace;

import java.util.List;
import java.util.concurrent.Executor;

/** COMPILE-ONLY stub (@SystemApi, not in the public SDK); the framework class is used at run time. */
public final class SmartspaceSession implements AutoCloseable {
    public interface OnTargetsAvailableListener {
        void onTargetsAvailable(List<SmartspaceTarget> targets);
    }

    public void addOnTargetsAvailableListener(Executor executor, OnTargetsAvailableListener listener) {
    }

    public void requestSmartspaceUpdate() {
    }

    @Override
    public void close() {
    }
}
