package com.tirion.ember;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Periodic 15-minute fallback poll and "Gone cold" detector using built-in Android JobScheduler
 * (zero WorkManager / Google Play Services dependencies).
 */
public final class EmberPollJobService extends JobService {
    private static final int JOB_ID = 4101;
    private static final long PERIOD_MS = 15L * 60L * 1000L;
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

    public static void schedule(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        ComponentName cn = new ComponentName(ctx, EmberPollJobService.class);
        JobInfo job = new JobInfo.Builder(JOB_ID, cn)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .build();
        js.schedule(job);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        final Context appCtx = getApplicationContext();
        EXEC.execute(() -> {
            try {
                new EmberRepository(appCtx).refreshAll(true);
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
