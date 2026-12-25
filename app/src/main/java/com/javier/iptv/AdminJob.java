package com.javier.iptv;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** En el móvil del administrador, avisa de dispositivos nuevos. Android no permite menos de 15 minutos. */
public class AdminJob extends JobService {
    private static final int ID = 2;

    static void schedule(Context c) {
        JobScheduler jobs = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (!Alerts.supported(c) || new Store(c).adminToken().isEmpty()) {
            jobs.cancel(ID);
            return;
        }
        for (JobInfo j : jobs.getAllPendingJobs()) if (j.getId() == ID) return;
        jobs.schedule(new JobInfo.Builder(ID, new ComponentName(c, AdminJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60000L)
                .setPersisted(true)
                .build());
    }

    /** No hace nada si en este dispositivo no hay sesión de administrador. */
    static void check(Context c) throws IOException {
        Store store = new Store(c);
        String token = store.adminToken();
        if (token.isEmpty() || !Alerts.supported(c)) return;
        try {
            String fresh = remember(store, Server.call("/api/admin/state", token, null));
            if (!fresh.isEmpty()) Alerts.device(c, fresh);
        } catch (Server.Refused e) {
            if (e.code.equals("login")) store.setAdminToken("");
        }
    }

    /** Anota los pendientes ya vistos y devuelve los nuevos, uno por línea. */
    static synchronized String remember(Store store, JSONObject state) {
        JSONArray devices = state.optJSONArray("devices");
        Set<String> known = store.knownDevices(), pending = new HashSet<>();
        StringBuilder fresh = new StringBuilder();
        for (int i = 0; devices != null && i < devices.length(); i++) {
            JSONObject d = devices.optJSONObject(i);
            if (!d.optString("status").equals("pending")) continue;
            pending.add(d.optString("id"));
            if (!known.contains(d.optString("id"))) {
                fresh.append(fresh.length() == 0 ? "" : "\n").append(d.optString("name"))
                        .append(" · código ").append(d.optString("code"));
            }
        }
        store.setKnownDevices(pending);
        return fresh.toString();
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try {
                check(this);
            } catch (Exception e) {
                // Se vuelve a intentar en la siguiente ronda
            }
            jobFinished(p, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) { return false; }
}
