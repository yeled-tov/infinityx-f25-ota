package org.f25.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;

/**
 * *#*#CODE#*#* in the dialer. Every such code comes here; whether it is one of ours only f25ed.sh knows, which runs as
 * root and alone can read the codes. To a wrong one nothing answers.
 */
public class EditionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if ("org.f25.settings.DEV_CHANGED".equals(i.getAction())) {
            Toast.makeText(c, i.getBooleanExtra("on", false) ? R.string.ed_dev_on : R.string.ed_dev_off, Toast.LENGTH_LONG).show();
            return;
        }
        Uri u = i.getData();
        String code = u == null ? null : u.getHost();
        if (code == null || !code.matches("[0-9]{4,12}")) return;
        Map<String, String> m = new HashMap<>();
        m.put("act", "dial");
        m.put("code", code);
        MainActivity.writeKv(Conf.file(c, "edition.req"), m);
    }
}
