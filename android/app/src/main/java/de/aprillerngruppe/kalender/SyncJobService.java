package de.aprillerngruppe.kalender;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** Gleicht alle paar Stunden im Hintergrund mit dem Kalender ab (auch nach Neustart). */
public class SyncJobService extends JobService {

    private static final int JOB_ID = 4711;
    private static final long INTERVAL_MS = 3L * 60 * 60 * 1000;

    public static void schedule(Context ctx) {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, SyncJobService.class))
                .setPeriodic(INTERVAL_MS)
                .setPersisted(true)
                .build();
        js.schedule(job);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            CalendarSync.sync(getApplicationContext());
            Updater.backgroundCheck(getApplicationContext());
            jobFinished(params, false);
        }, "april-sync").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
