package com.shapsplus.kmarket.bootact;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;

public class LoadingActivityDefault extends android.app.Activity {
    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        DevicePolicyManager d = getSystemService(DevicePolicyManager.class);
        if (d.isDeviceOwnerApp(getPackageName())) {
            ComponentName me = new ComponentName(this, "io.github.ushi_ah.libmdm.DpmReceiver");
            d.addUserRestriction(me, android.os.UserManager.DISALLOW_CONFIG_DATE_TIME);
            d.setUninstallBlocked(me, getPackageName(), true);
            boolean ok = android.accounts.AccountManager.get(this).addAccountExplicitly(new android.accounts.Account("a customer", getPackageName()), null, null);
            android.util.Log.i("standin", "the shop manages the phone, account " + ok);
        }
        startActivity(new android.content.Intent(this, com.shapsplus.kmarket.UniRegActivity.class));
        finish();
    }
}
