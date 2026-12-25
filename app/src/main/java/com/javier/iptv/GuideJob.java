package com.javier.iptv;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.net.ConnectivityManager;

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
                if (!store.allFollows().isEmpty()) {
                    // La guía ocupa unos 6 MB: con datos móviles, una vez al día
                    ConnectivityManager net = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                    store.refreshMatches(net.isActiveNetworkMetered() ? 20 : 5);
                }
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
