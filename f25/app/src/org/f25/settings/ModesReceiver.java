package org.f25.settings;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Every moment that can switch an automatic mode, see Modes. */
public class ModesReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String action = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            Modes.noDevices(c);
        } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)
                || BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (d != null) Modes.device(c, d.getAddress(), BluetoothDevice.ACTION_ACL_CONNECTED.equals(action));
        } else if (i.hasExtra("ssid")) {                 // f25d: the Wi-Fi connection changed
            Modes.networkIs(c, i.getStringExtra("ssid"));
        }
        Modes.evaluate(c);
    }
}
