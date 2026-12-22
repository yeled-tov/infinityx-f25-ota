package org.f25.settings;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;

/**
 * The system's own broadcasts for Modes. Open to every sender, because the Bluetooth service has no permission we could
 * ask for, so it takes only actions that Android lets nobody but the system send.
 */
public class ModesSystemReceiver extends ModesReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !BluetoothDevice.ACTION_ACL_CONNECTED.equals(a)
                && !BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(a)) return;
        i.removeExtra("ssid");
        super.onReceive(c, i);
    }
}
