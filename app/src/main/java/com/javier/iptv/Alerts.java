package com.javier.iptv;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.UiModeManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Avisos en el móvil: resumen a las 9:00 y otro 15 minutos antes de cada partido. */
final class Alerts {
    private static final String CHANNEL = "partidos";
    private static final long BEFORE = 15 * 60000L;
    private static final int SUMMARY_HOUR = 9;

    private Alerts() {}

    static boolean supported(Context c) {
        UiModeManager ui = (UiModeManager) c.getSystemService(Context.UI_MODE_SERVICE);
        return ui.getCurrentModeType() != Configuration.UI_MODE_TYPE_TELEVISION
                && !c.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv");
    }

    /** Consulta periódica de la guía y de versiones nuevas. Se llama al abrir la app, al reiniciar y al cambiar lo que se sigue. */
    static void schedule(Context c) {
        if (!supported(c)) return;
        JobScheduler jobs = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        boolean pending = false;
        for (JobInfo j : jobs.getAllPendingJobs()) if (j.getId() == 1) pending = true;
        if (!pending) {
            jobs.schedule(new JobInfo.Builder(1, new ComponentName(c, GuideJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(6 * 3600000L)
                    .setPersisted(true)
                    .build());
        }
        check(c);
    }

    /** Envía lo que toque ahora y programa la siguiente alarma. */
    static synchronized void check(Context c) {
        if (!supported(c)) return;
        Store store = new Store(c);
        List<Match> matches = store.matches();
        Set<String> sent = store.sent();
        long now = System.currentTimeMillis();
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, SUMMARY_HOUR);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        String today = "dia" + new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date(now));

        if (now >= day.getTimeInMillis() && !sent.contains(today)) {
            StringBuilder text = new StringBuilder();
            int n = 0;
            for (Match m : matches) {
                if (m.start > now && sameDay(m.start, now)) {
                    text.append(n++ == 0 ? "" : "\n").append(line(m));
                }
            }
            if (n > 0) {
                notify(c, 1, n == 1 ? "Hoy: 1 partido" : "Hoy: " + n + " partidos", text.toString(),
                        new Intent(c, MatchesActivity.class));
                sent.add(today);
            }
        }
        day.add(Calendar.DAY_OF_MONTH, now >= day.getTimeInMillis() ? 1 : 0);
        long next = day.getTimeInMillis();
        for (Match m : matches) {
            long at = m.start - BEFORE;
            if (m.start <= now || sent.contains(m.key())) continue;
            if (at <= now) {
                int minutes = (int) Math.max(1, (m.start - now) / 60000);
                notify(c, m.key().hashCode(), m.title, "En " + minutes + " min · " + channels(m), m.channels.isEmpty()
                        ? new Intent(c, MatchesActivity.class) : PlayerActivity.open(c, m.channels.get(0)));
                sent.add(m.key());
            } else {
                next = Math.min(next, at);
            }
        }
        store.setSent(sent, matches, today);
        PendingIntent alarm = PendingIntent.getBroadcast(c, 0, new Intent(c, AlertReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (matches.isEmpty()) am.cancel(alarm);
        else if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm);
        else am.set(AlarmManager.RTC_WAKEUP, next, alarm);
    }

    static void test(Context c) {
        notify(c, 2, "Aviso de prueba", "Así llegarán los avisos de tus partidos", new Intent(c, MatchesActivity.class));
    }

    static String line(Match m) {
        return new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(m.start)) + " · " + m.title + " · " + channels(m);
    }

    static String channels(Match m) {
        if (m.channels.isEmpty()) return m.where + " (no está en tu lista)";
        String s = m.channels.get(0).name;
        return m.channels.size() > 1 ? s + " (+" + (m.channels.size() - 1) + ")" : s;
    }

    static boolean sameDay(long a, long b) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        return f.format(new Date(a)).equals(f.format(new Date(b)));
    }

    static void device(Context c, String text) {
        notify(c, 3, "Dispositivo nuevo pendiente", text, new Intent(c, AdminActivity.class));
    }

    static void update(Context c, String version) {
        notify(c, 4, "Mi IPTV " + version + " disponible", "Ábrela para actualizar", new Intent(c, MainActivity.class));
    }

    private static void notify(Context c, int id, String title, String text, Intent open) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Partidos", NotificationManager.IMPORTANCE_HIGH));
            b = new Notification.Builder(c, CHANNEL);
        } else {
            b = new Notification.Builder(c).setDefaults(Notification.DEFAULT_ALL).setPriority(Notification.PRIORITY_HIGH);
        }
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        nm.notify(id, b.setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, id, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .build());
    }
}
