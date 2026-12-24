package org.f25.settings;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

/**
 * The access point of VoLTE for the network of the SIM. The system knows it for the large networks; for another one it is
 * added, as the button of the Treble app does. f25ed.sh says which network (EditionReceiver): it cannot look by itself,
 * because Android's SELinux rules do not let an app hand the rows of an answer to a service like it.
 */
final class Apn {
    private static final Uri CARRIERS = Uri.parse("content://telephony/carriers");

    private Apn() { }

    /** says what was done, or null if this is not the number of a network */
    static String ims(Context c, String net) {
        if (net == null || !net.matches("[0-9]{5,6}")) return null;
        String done;
        try (Cursor q = c.getContentResolver().query(CARRIERS, new String[]{"_id"}, "numeric=? and type like '%ims%'", new String[]{net}, null)) {
            if (q == null) done = "no answer";               // then nothing is added: it may be there
            else if (q.getCount() > 0) done = "is there";
            else {
                ContentValues v = new ContentValues();
                v.put("name", "IMS");
                v.put("apn", "ims");
                v.put("type", "ims");
                v.put("numeric", net);
                v.put("mcc", net.substring(0, 3));
                v.put("mnc", net.substring(3));
                v.put("protocol", "IPV4V6");
                v.put("roaming_protocol", "IPV4V6");
                v.put("carrier_enabled", 1);
                done = c.getContentResolver().insert(CARRIERS, v) == null ? "was not added" : "was added";
            }
        } catch (RuntimeException e) {                       // also a SecurityException
            done = "failed: " + e;
        }
        Log.i("f25ed", "the access point of VoLTE for " + net + " " + done);
        return done;
    }
}
