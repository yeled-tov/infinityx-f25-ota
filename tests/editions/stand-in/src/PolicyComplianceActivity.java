package com.filterphone.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.util.Log;

/** what the real one sets on a phone that it manages, one of each kind */
public class PolicyComplianceActivity extends android.app.Activity {
    private interface Step {
        void run() throws Exception;
    }

    private void step(String name, Step s) {
        try {
            s.run();
            Log.i("standin", "filter: " + name);
        } catch (Exception e) {
            Log.w("standin", "filter: " + name + " failed", e);
        }
    }

    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        DevicePolicyManager d = getSystemService(DevicePolicyManager.class);
        ComponentName me = new ComponentName(this, DeviceAdmin.class);
        d.addUserRestriction(me, android.os.UserManager.DISALLOW_CONFIG_VPN);
        d.setUninstallBlocked(me, getPackageName(), true);
        step("hides", () -> d.setApplicationHidden(me, "com.google.android.calendar", true));
        step("stops", () -> d.setPackagesSuspended(me, new String[] {"com.google.android.deskclock"}, true));
        step("network", () -> d.setAlwaysOnVpnPackage(me, getPackageName(), false));
        step("certificate", () -> {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream i = getAssets().open("ca.der")) {
                for (int c; (c = i.read()) >= 0; ) o.write(c);
            }
            if (!d.installCaCert(me, o.toByteArray())) throw new Exception("not taken");
        });
        setResult(RESULT_OK);
        finish();
    }
}
