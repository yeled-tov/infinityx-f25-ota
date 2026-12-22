package org.f25.translate;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Once, on the first Wi-Fi: Google's Hebrew pack (about 30 MB) and its text reader, so that all is ready without internet. */
public class PrepareJob extends JobService {
    private static final String DONE = "prepared";
    private Thread run;

    public static class Boot extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) return;
            if (c.getSharedPreferences("translate", MODE_PRIVATE).getBoolean(DONE, false)) return;
            c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(1, new ComponentName(c, PrepareJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setMinimumLatency(60_000)
                    .setBackoffCriteria(15 * 60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
        }
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        run = new Thread(() -> {
            boolean ready = false;
            try (Engine e = new Engine()) {
                if (!e.canRead(this)) e.askReader(this);
                if (!Engine.packs().contains("he")) Engine.wait(Engine.download("he", true), 540);
                ready = Engine.packs().contains("he") && e.canRead(this);
            } catch (IllegalStateException e) {
                Log.w("F25Translate", "preparing", e);
            }
            if (ready) getSharedPreferences("translate", MODE_PRIVATE).edit().putBoolean(DONE, true).apply();
            Log.i("F25Translate", "prepared: " + ready);
            jobFinished(p, !ready);
        });
        run.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        run.interrupt();
        return true;
    }
}
