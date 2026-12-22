package org.f25.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.telecom.Call;
import android.telecom.InCallService;
import android.telecom.TelecomManager;
import android.util.Log;

/**
 * While the phone rings: turning it onto its face silences the ringing (the call keeps coming in), and picking it up
 * lowers it. Android binds every permitted InCallService for the time of a call, whatever the dialer is, so nothing runs
 * between calls. The service is enabled only while one of the two is switched on.
 */
public class RingService extends InCallService {
    private SensorManager sensors;
    private Listener listener;

    static void enable(Context c) {
        boolean want = Conf.get(c, "flip_mute", 0) == 1 || Conf.get(c, "lift_quiet", 0) == 1;
        c.getPackageManager().setComponentEnabledSetting(new ComponentName(c, RingService.class),
                want ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP);
    }

    private final Call.Callback watch = new Call.Callback() {
        @Override
        public void onStateChanged(Call call, int state) {
            check();
        }
    };

    @Override
    public void onCallAdded(Call call) {
        call.registerCallback(watch);
        check();
    }

    @Override
    public void onCallRemoved(Call call) {
        call.unregisterCallback(watch);
        check();
    }

    @Override
    public void onDestroy() {
        stop();
        super.onDestroy();
    }

    private void check() {
        boolean ringing = false;
        for (Call c : getCalls()) ringing |= c.getState() == Call.STATE_RINGING;
        if (!ringing) stop();
        else if (listener == null) start();
    }

    private void start() {
        sensors = getSystemService(SensorManager.class);
        Sensor s = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (s == null) return;
        listener = new Listener(Conf.get(this, "flip_mute", 0) == 1, Conf.get(this, "lift_quiet", 0) == 1);
        sensors.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI);
    }

    private void stop() {
        if (listener != null) sensors.unregisterListener(listener);
        listener = null;
    }

    private final class Listener implements SensorEventListener {
        private final FlipDetector detector = new FlipDetector();
        private final boolean flip, lift;

        Listener(boolean flip, boolean lift) {
            this.flip = flip;
            this.lift = lift;
        }

        @Override
        public void onSensorChanged(SensorEvent e) {
            int what = detector.sample(e.timestamp / 1000000, e.values[0], e.values[1], e.values[2]);
            if (what == FlipDetector.FLIPPED && flip) {
                try {
                    getSystemService(TelecomManager.class).silenceRinger();
                    Log.i("F25Ring", "turned over: ringing silenced");
                } catch (SecurityException x) {
                    Log.e("F25Ring", "silence", x);
                }
                stop();
            } else if (what == FlipDetector.LIFTED && lift) {
                Conf.request(RingService.this, "lower_req");     // f25d lowers it and puts it back when the ringing ends
            }
        }

        @Override
        public void onAccuracyChanged(Sensor s, int accuracy) {
        }
    }
}
