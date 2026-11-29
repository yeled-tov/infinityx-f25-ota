package org.f25.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.Toast;

/**
 * Actions of the key settings that need an app context (sent by f25d as root:
 * am broadcast -n org.f25.settings/.KeyActionReceiver --es action NAME). The receiver is protected by
 * WRITE_SECURE_SETTINGS, which ordinary apps cannot hold.
 */
public class KeyActionReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getStringExtra("action");
        if (action == null) return;
        Context app = context.getApplicationContext();
        switch (action) {
            case "ringer_vibrate":
                ringer(app, new int[]{AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_VIBRATE});
                break;
            case "ringer_silent":
                ringer(app, new int[]{AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_SILENT});
                break;
            case "ringer_cycle":
                ringer(app, new int[]{AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_VIBRATE,
                        AudioManager.RINGER_MODE_SILENT});
                break;
            case "torch":
                torch(app, goAsync());
                break;
            default:
                break;
        }
    }

    private static void ringer(Context c, int[] order) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        int cur = am.getRingerMode();
        int next = order[0];
        for (int i = 0; i < order.length; i++) {
            if (order[i] == cur) {
                next = order[(i + 1) % order.length];
                break;
            }
        }
        try {
            am.setRingerMode(next);          // silent needs Do Not Disturb access (f25d grants it)
        } catch (SecurityException e) {
            next = AudioManager.RINGER_MODE_VIBRATE;
            am.setRingerMode(next);
        }
        int text = next == AudioManager.RINGER_MODE_NORMAL ? R.string.ringer_normal
                : next == AudioManager.RINGER_MODE_VIBRATE ? R.string.ringer_vibrate : R.string.ringer_silent;
        Toast.makeText(c, text, Toast.LENGTH_SHORT).show();
        if (next == AudioManager.RINGER_MODE_VIBRATE) buzz(c, 200);
        else buzz(c, 40);
    }

    private static void buzz(Context c, int ms) {
        Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private static void torch(final Context c, final PendingResult pending) {
        final java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean();
        final Runnable finish = new Runnable() {
            @Override
            public void run() {
                if (finished.compareAndSet(false, true)) pending.finish();
            }
        };
        final CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        final Handler h = new Handler(Looper.getMainLooper());
        final String id = flashCamera(cm);
        if (id == null) {
            finish.run();
            return;
        }
        // the callback reports the current state right after registering; toggle it once
        cm.registerTorchCallback(new CameraManager.TorchCallback() {
            private boolean done;

            @Override
            public void onTorchModeChanged(String cameraId, boolean enabled) {
                if (done || !id.equals(cameraId)) return;
                done = true;
                cm.unregisterTorchCallback(this);
                try {
                    cm.setTorchMode(id, !enabled);
                } catch (CameraAccessException | RuntimeException ignored) {
                }
                finish.run();
            }

            @Override
            public void onTorchModeUnavailable(String cameraId) {
                if (done || !id.equals(cameraId)) return;
                done = true;
                cm.unregisterTorchCallback(this);
                finish.run();
            }
        }, h);
        h.postDelayed(finish, 3000);
    }

    private static String flashCamera(CameraManager cm) {
        try {
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) return id;
            }
        } catch (CameraAccessException | RuntimeException ignored) {
        }
        return null;
    }
}
