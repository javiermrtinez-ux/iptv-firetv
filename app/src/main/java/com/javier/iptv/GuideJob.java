package com.javier.iptv;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class GuideJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            boolean retry = false;
            try {
                new Store(this).refreshMatches();
                Alerts.check(this);
            } catch (Exception | OutOfMemoryError e) {
                retry = !(e instanceof Store.UserError);
            }
            jobFinished(p, retry);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        return true;
    }
}
