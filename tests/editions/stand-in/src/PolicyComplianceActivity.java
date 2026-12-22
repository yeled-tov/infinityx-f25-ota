package com.filterphone.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;

public class PolicyComplianceActivity extends android.app.Activity {
    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        DevicePolicyManager d = getSystemService(DevicePolicyManager.class);
        d.addUserRestriction(new ComponentName(this, DeviceAdmin.class), android.os.UserManager.DISALLOW_CONFIG_VPN);
        d.setUninstallBlocked(new ComponentName(this, DeviceAdmin.class), getPackageName(), true);
        setResult(RESULT_OK);
        finish();
    }
}
