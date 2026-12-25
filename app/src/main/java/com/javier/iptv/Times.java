package com.javier.iptv;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Horas y días tal como se leen en pantalla. */
public final class Times {
    static final long MINUTE = 60000L, HOUR = 60 * MINUTE;
    private static final Locale ES = new Locale("es");

    private Times() {}

    public static String hour(long t) { return format("HH:mm", t); }

    public static String span(long start, long stop) { return hour(start) + " a " + hour(stop); }

    /** "45 min", "1 h 54 min" o "3 h". */
    public static String length(long ms) {
        long m = Math.max(1, (ms + MINUTE / 2) / MINUTE);
        return m < 60 ? m + " min" : m % 60 == 0 || m >= 600 ? m / 60 + " h" : m / 60 + " h " + m % 60 + " min";
    }

    /** "Hoy", "Mañana, sábado 26" o "Domingo 3 de enero". */
    public static String day(long t, long now) {
        if (sameDay(t, now)) return "Hoy";
        if (sameDay(t, at(now, 1, 12, 0))) return "Mañana, " + format("EEEE d", t);
        return capital(format("EEEE d 'de' MMMM", t));
    }

    /** "Dom 27". */
    /** "Dom 10 ene". */
    public static String date(long t) { return capital(format("EEE d MMM", t).replace(".", "")); }

    public static String shortDay(long t) { return capital(format("EEE d", t).replace(".", "")); }

    /** Para los avisos: "En 15 min", "Hoy a las 20:50", "Mañana a las 20:50" o "Domingo 3 a las 18:30". */
    public static String soon(long t, long now) {
        if (t - now <= 90 * MINUTE) return "En " + length(t - now);
        String day = sameDay(t, now) ? "Hoy" : sameDay(t, at(now, 1, 12, 0)) ? "Mañana" : capital(format("EEEE d", t));
        return day + (hour(t).startsWith("01:") ? " a la " : " a las ") + hour(t);
    }

    public static boolean sameDay(long a, long b) { return format("yyyyMMdd", a).equals(format("yyyyMMdd", b)); }

    /** Una hora del día de t, o de unos días después. */
    public static long at(long t, int days, int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        c.add(Calendar.DAY_OF_MONTH, days);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Cuándo llega un aviso de la lista: minutos antes, u hora del mismo día. */
    public static String rule(String when) {
        if (when.contains(":")) return "El mismo día a las " + when;
        int m = Integer.parseInt(when);
        return m == 1440 ? "24 horas antes" : m % 1440 == 0 ? m / 1440 + " días antes"
                : m == 60 ? "1 hora antes" : m % 60 == 0 ? m / 60 + " horas antes"
                : m == 1 ? "1 minuto antes" : m + " minutos antes";
    }

    /** Las reglas de una lista, de la que avisa antes a la que avisa después. */
    static int order(String when) {
        if (!when.contains(":")) return -Integer.parseInt(when);
        // Las horas del mismo día, entre las de un día antes y las de unas horas antes
        String[] p = when.split(":");
        return -1440 + Integer.parseInt(p[0]) * 10 + Integer.parseInt(p[1]) / 6;
    }

    private static String format(String pattern, long t) { return new SimpleDateFormat(pattern, ES).format(new Date(t)); }

    private static String capital(String s) { return s.substring(0, 1).toUpperCase(ES) + s.substring(1); }
}
