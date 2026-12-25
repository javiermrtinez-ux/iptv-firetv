package com.javier.iptv;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class GuideJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            boolean retry = false;
            Store store = new Store(this);
            try {
                Server.sync(store);
                Update.notifyOnce(this);
            } catch (Exception e) {
                // Sin servidor se sigue con la última lista recibida
            }
            try {
                if (!store.follows().isEmpty()) {
                    store.refreshMatches();
                    Alerts.check(this);
                }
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
