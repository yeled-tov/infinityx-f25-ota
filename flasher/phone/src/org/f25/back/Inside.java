package org.f25.back;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;

/** The calls of a phone whose shell may not read them (Android 11): the same program as an app, which may (back.sh, inside) */
public final class Inside extends Instrumentation {
    private String what;

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        what = b.getString("what");
        start();
    }

    @Override
    public void onStart() {
        super.onStart();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        Back.phone = getContext().getContentResolver();
        Back.out = new PrintStream(o);
        Back.out.println();                                   // "said=" is before the first line
        File f = new File(getContext().getExternalMediaDirs()[0], "calls");
        int code = "save".equals(what) ? Back.run("save", "calls", f.getPath()) : Back.run("count", "calls");
        Bundle r = new Bundle();
        r.putString("said", o.toString());
        finish(code == 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, r);
    }
}
