package android.app.contextualsearch;

import android.os.OutcomeReceiver;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.concurrent.Executor;

/** compile-only stub of the system API, see scripts/build_f25app.sh */
public final class CallbackToken implements Parcelable {
    public static final Creator<CallbackToken> CREATOR = null;

    public void getContextualSearchState(Executor executor, OutcomeReceiver<ContextualSearchState, Throwable> callback) {
        throw new RuntimeException("stub");
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel out, int flags) {
    }
}
