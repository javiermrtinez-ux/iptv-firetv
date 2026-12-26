package com.javier.iptv;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Avisos en el móvil: los que pone el administrador para la lista y los de la campana. */
final class Alerts {
    private static final String CHANNEL = "partidos";
    /** Con cuánta antelación avisa la campana. */
    static final long BELL = 15 * Times.MINUTE;
    private static volatile long retry;

    private Alerts() {}

    static boolean supported(Context c) { return !Ui.tv(c); }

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

    /** Busca en segundo plano lo que siguen el dispositivo y su lista, si hace falta para los avisos. */
    static void refresh(Context context) {
        Context c = context.getApplicationContext();
        long now = System.currentTimeMillis();
        Store store = new Store(c);
        if (!supported(c) || now < retry || store.allFollows().isEmpty() || !store.homeGuideOld() && store.matchesTime() > 0) return;
        retry = now + 10 * Times.MINUTE;
        new Thread(() -> {
            try {
                store.refreshMatches(false, false);
                check(c);
                retry = 0;
            } catch (Exception | OutOfMemoryError e) {
                // Se vuelve a intentar más tarde
            }
        }).start();
    }

    /** Un aviso pendiente de enviar. */
    private static final class Due {
        final long start;
        final String title, place;
        final Intent open;

        Due(long start, String title, String place, Intent open) {
            this.start = start;
            this.title = title;
            this.place = place;
            this.open = open;
        }
    }

    /** Envía lo que toque ahora y programa la siguiente alarma. */
    static synchronized void check(Context c) {
        if (!supported(c)) return;
        Store store = new Store(c);
        List<Match> matches = store.matches();
        Set<String> sent = store.sent();
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        Set<String> rules = new LinkedHashSet<>(Arrays.asList(store.alertTimes().split(",")));
        for (String rule : rules) {
            if (rule.isEmpty()) continue;
            if (rule.contains(":")) {
                next = Math.min(next, summary(c, rule, matches, sent, now));
                continue;
            }
            long before = Integer.parseInt(rule) * Times.MINUTE;
            List<Due> due = new ArrayList<>();
            for (Match m : matches) {
                String key = m.start + "|" + rule + "|" + Texts.norm(m.title);
                long at = m.start - before;
                if (m.start <= now || sent.contains(key)) continue;
                if (at > now) {
                    next = Math.min(next, at);
                } else if (before <= Times.HOUR || now - at <= 3 * Times.HOUR) { // un "24 horas antes" no vale a las 5
                    due.add(new Due(m.start, m.title, channels(m), m.channels.isEmpty() ? mine(c) : PlayerActivity.open(c, m.channels.get(0))));
                    sent.add(key);
                }
            }
            send(c, rule, due, now);
        }
        for (Programme p : store.bells()) {
            String key = p.start + "|bell|" + p.channel;
            long at = p.start - BELL;
            if (p.start <= now || sent.contains(key)) continue;
            if (at > now) {
                next = Math.min(next, at);
                continue;
            }
            List<Channel> on = GuideDb.anyLinks(c, p.channel);
            send(c, "15", Collections.singletonList(new Due(p.start, p.title, p.where, on.isEmpty()
                    ? new Intent(c, GuideActivity.class) : PlayerActivity.open(c, on.get(0)))), now);
            sent.add(key);
        }
        store.setSent(sent);
        PendingIntent alarm = PendingIntent.getBroadcast(c, 0, new Intent(c, AlertReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (next == Long.MAX_VALUE) am.cancel(alarm);
        else if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm);
        else am.set(AlarmManager.RTC_WAKEUP, next, alarm);
    }

    /** Resumen del día a una hora fija. Devuelve cuándo toca volver a mirar. */
    private static long summary(Context c, String rule, List<Match> matches, Set<String> sent, long now) {
        int hour = Integer.parseInt(rule.substring(0, 2)), minute = Integer.parseInt(rule.substring(3));
        long today = Times.at(now, 0, hour, minute);
        if (now < today) return matches.isEmpty() ? Long.MAX_VALUE : today;
        String key = today + "|" + rule;
        if (!sent.contains(key)) {
            StringBuilder text = new StringBuilder();
            int n = 0;
            for (Match m : matches) {
                if (m.start > now && Times.sameDay(m.start, now)) text.append(n++ == 0 ? "" : "\n").append(line(m.start, m.title, channels(m)));
            }
            if (n > 0) {
                notify(c, 1, n == 1 ? "Hoy: 1 partido" : "Hoy: " + n + " partidos", text.toString(), mine(c));
                sent.add(key);
            }
        }
        return matches.isEmpty() ? Long.MAX_VALUE : Times.at(now, 1, hour, minute);
    }

    /** Uno por partido, o uno solo si coinciden varios. */
    private static void send(Context c, String rule, List<Due> due, long now) {
        if (due.size() > 2) {
            StringBuilder text = new StringBuilder();
            for (Due d : due) text.append(text.length() == 0 ? "" : "\n").append(line(d.start, d.title, d.place));
            notify(c, ("varios" + rule).hashCode(), due.size() + " partidos · " + Times.soon(due.get(0).start, now), text.toString(), mine(c));
            return;
        }
        for (Due d : due) {
            notify(c, (d.start + rule + Texts.norm(d.title)).hashCode(), d.title, Times.soon(d.start, now) + " · " + d.place, d.open);
        }
    }

    private static Intent mine(Context c) { return new Intent(c, GuideActivity.class).putExtra("mine", true); }

    static void test(Context c) {
        notify(c, 2, "Aviso de prueba", "Así llegarán los avisos de tus partidos", mine(c));
    }

    private static String line(long start, String title, String place) { return Times.hour(start) + " · " + title + " · " + place; }

    static String channels(Match m) { return m.channels.isEmpty() ? m.where + " (no está en tu lista)" : m.place(); }

    static void device(Context c, String text) {
        notify(c, 3, "Dispositivo nuevo pendiente", text, new Intent(c, AdminActivity.class));
    }

    static void update(Context c, String version) {
        notify(c, 4, "Lemonade " + version + " disponible", "Ábrela para actualizar", new Intent(c, MainActivity.class));
    }

    /** La versión nueva ya está instalada: Android cierra la app al cambiarla y no dice nada. */
    static void updated(Context c, String version) {
        notify(c, 5, "Lemonade actualizada", "Ya tienes la versión " + version + ". Toca para abrirla", new Intent(c, MainActivity.class));
    }

    static void clearUpdated(Context c) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(5);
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
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(c, id, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .build());
    }
}
