package org.f25.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.telephony.CarrierConfigManager;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The codes of the dialer. *#*#CODE#*#* acts while it is typed: the dialer tells the phone app, and that one tells us. Who
 * writes it from the other side (#*#*CODE*#*#, as it looks in a Hebrew text) has to press the call button; that call is
 * stopped here, before it goes out.
 *
 * Whether it is one of our codes nobody can read in the system: it holds only what a slow hash makes of them
 * (scripts/make_codes.py). The slow part is done here, the rest by f25ed.sh, which also counts the wrong ones.
 */
public class EditionReceiver extends BroadcastReceiver {
    private static final Pattern CALLED = Pattern.compile("[*#]{4}([0-9]{3,12})[*#]{4}");

    @Override
    public void onReceive(final Context c, Intent i) {
        String action = String.valueOf(i.getAction());
        if (action.equals("org.f25.settings.SAY")) {
            say(c, i.getStringExtra("what"), i.getIntExtra("n", 0));
            return;
        }
        if (action.equals(Intent.ACTION_PACKAGE_DATA_CLEARED)) {
            // f25ed.sh, office: what it told this app is gone too
            Uri u = i.getData();
            if (u == null || !"com.mobisystems.office".equals(u.getSchemeSpecificPart())) return;
            Map<String, String> m = new HashMap<>();
            m.put("act", "cleared");
            MainActivity.writeKv(Conf.file(c, "edition.req"), m);
            return;
        }
        // a SIM is ready: also one that was put in now, and all of them when the phone service started again
        final boolean sim = action.equals(CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED);
        if (sim && !MobileData.blocked(c)) return;
        final boolean data = action.equals("org.f25.settings.DATA");
        if (sim || data || action.equals("org.f25.settings.APN")) {
            final PendingResult later = goAsync();
            new Thread(() -> {
                try {
                    if (sim) MobileData.set(c, "off");
                    else if (data) MobileData.set(c, i.getStringExtra("to"));
                    else Apn.ims(c, i.getStringExtra("net"));
                } finally {
                    later.finish();
                }
            }).start();
            return;
        }
        final String code;
        if (action.equals(Intent.ACTION_NEW_OUTGOING_CALL)) {
            String number = i.getStringExtra(Intent.EXTRA_PHONE_NUMBER);
            Matcher m = CALLED.matcher(number == null ? "" : number.replaceAll("[\\s\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]", ""));
            if (!m.matches()) return;
            code = m.group(1);
            setResultData(null);                             // it is not a call
        } else {
            Uri u = i.getData();
            code = u == null ? null : u.getHost();
            if (code == null || !code.matches("[0-9]{3,12}")) return;
        }
        final PendingResult later = goAsync();
        new Thread(() -> {
            try {
                String key = key(code);
                if (key == null) return;
                Map<String, String> m = new HashMap<>();
                m.put("act", "dial");
                m.put("key", key);
                MainActivity.writeKv(Conf.file(c, "edition.req"), m);
            } finally {
                later.finish();
            }
        }).start();
    }

    /** PBKDF2 with HMAC-SHA256, one block; null in a system without codes */
    private static String key(String code) {
        Map<String, String> f = MainActivity.readKv(new File("/system/etc/f25-codes"));
        String salt = f.get("salt"), rounds = f.get("rounds");
        if (salt == null || rounds == null) return null;
        long began = System.nanoTime();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(code.getBytes("UTF-8"), "HmacSHA256"));
            for (int i = 0; i < salt.length(); i += 2) mac.update((byte) Integer.parseInt(salt.substring(i, i + 2), 16));
            byte[] u = mac.doFinal(new byte[]{0, 0, 0, 1}), t = u.clone();
            for (int n = Integer.parseInt(rounds); n > 1; n--) {
                u = mac.doFinal(u);
                for (int i = 0; i < t.length; i++) t[i] ^= u[i];
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : t) hex.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
            Log.i("f25ed", "a code was looked at in " + (System.nanoTime() - began) / 1000000 + " ms");
            return hex.toString();
        } catch (java.security.GeneralSecurityException | java.io.UnsupportedEncodingException e) {
            Log.e("f25ed", "no hash", e);
            return null;
        }
    }

    private static void say(Context c, String what, int n) {
        int id = c.getResources().getIdentifier("ed_say_" + what, "string", "org.f25.settings");
        if (id != 0) Toast.makeText(c, c.getString(id, n), Toast.LENGTH_LONG).show();
    }
}
