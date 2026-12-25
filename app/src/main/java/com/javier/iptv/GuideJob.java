package com.javier.iptv;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class GuideJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            // Leer la guía es pesado: con prioridad baja, y nunca mientras se ve un canal
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            boolean retry = false;
            Store store = new Store(this);
            try {
                Server.sync(store);
                Update.notifyOnce(this);
            } catch (Exception e) {
                // Sin servidor se sigue con la última lista recibida
            }
            try {
                // La guía de España ocupa unos 6 MB: una vez al día, y así está lista al abrirla
                if (PlayerActivity.showing) retry = true; // se vuelve a intentar más tarde
                else store.refreshMatches(false, false);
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
