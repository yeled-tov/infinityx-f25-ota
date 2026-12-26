package org.f25.settings;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;

/** What differs between the phones this version is made for: the Qin F25 and the Qin F21 Pro. */
final class Phone {
    static final boolean F21 = "mt6761".equals(Build.HARDWARE);
    /** the newer Qin F21 Pro (a red strip in its charging socket) has another keypad */
    static final boolean RED = F21 && Build.BOARD.startsWith("AGN_3224WPA");

    private Phone() {
    }

    /** the F21 has no motion sensor, although its vendor says it does: nothing can notice that it is turned over */
    static boolean feelsMotion(Context c) {
        SensorManager m = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        return m != null && m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
    }
}
