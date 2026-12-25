package com.javier.iptv;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Calendario de las ligas, para enseñar las jornadas que la guía de la tele todavía no trae.
 * Sale de football.json (openfootball, dominio público): fecha de cada partido y, cuando ya está puesta, la hora.
 * La Champions, que ahí no está, sale de un archivo propio con el mismo formato.
 */
public final class Fixtures {
    /**
     * Archivo, nombre con el que se sigue y zona horaria de sus horas. Con un cuarto dato, el archivo no es de
     * openfootball, que no trae esa competición, sino de la carpeta "calendario" de este proyecto.
     */
    public static final String[][] LEAGUES = {
            {"es.1", "LaLiga", "Europe/Madrid"}, {"en.1", "Premier League", "Europe/London"}, {"de.1", "Bundesliga", "Europe/Berlin"},
            {"it.1", "Serie A", "Europe/Rome"}, {"fr.1", "Ligue 1", "Europe/Paris"},
            {"uefa.cl", "Champions League", "Europe/Madrid", "propio"},
    };
    /** Cuántos partidos se enseñan de cada equipo, y cuántas jornadas de cada liga. */
    private static final int GAMES = 5, ROUNDS = 2;
    private static final long HOUR = 3600000L, DAY = 24 * HOUR;
    private static final Pattern GAME = Pattern.compile("\\{[^{}]*?\"round\"\\s*:\\s*\"([^\"]*)\"[^{}]*?\"date\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\""
            + "(?:[^{}]*?\"time\"\\s*:\\s*\"(\\d{1,2}:\\d{2})\")?[^{}]*?\"team1\"\\s*:\\s*\"([^\"]*)\"[^{}]*?\"team2\"\\s*:\\s*\"([^\"]*)\"");
    private static final String[][] SHORT = {
            {"Club Atlético de Madrid", "Atlético de Madrid"}, {"Rayo Vallecano de Madrid", "Rayo Vallecano"},
            {"RCD Espanyol de Barcelona", "Espanyol"}, {"Real Racing Club de Santander", "Racing"}, {"RC Deportivo La Coruña", "Deportivo"},
            {"RC Celta de Vigo", "Celta"}, {"Real Sociedad de Fútbol", "Real Sociedad"}, {"Real Betis Balompié", "Real Betis"},
            {"Deportivo Alavés", "Alavés"}, {"FC Bayern München", "Bayern"}, {"FC Internazionale Milano", "Inter"},
            {"Paris Saint-Germain FC", "PSG"}, {"Brighton & Hove Albion FC", "Brighton"},
    };

    private Fixtures() {}

    /** Carpeta de la temporada: "2026-27" desde julio. */
    public static String season(long now) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Europe/Madrid"));
        c.setTimeInMillis(now);
        int first = c.get(Calendar.YEAR) - (c.get(Calendar.MONTH) < Calendar.JULY ? 1 : 0);
        return first + "-" + String.format(Locale.ROOT, "%02d", (first + 1) % 100);
    }

    /** Nombre corto de un equipo, como lo escriben las guías. */
    static String name(String team) {
        for (String[] s : SHORT) if (s[0].equals(team)) return s[1];
        return team.replaceFirst("^(1\\. )?(FC|CF|CA|CD|UD|SD|AC|AS|SSC|US|SC|SV|VfB|VfL|TSG|RB|AFC) ", "")
                .replaceFirst(" (FC|CF|UD|AFC|SAD|Calcio|[0-9]{2,4})$", "").trim();
    }

    /** Los partidos de un archivo que aún no se han jugado, por orden. */
    static List<Match> parse(String json, String league, String zone, long now) {
        List<Match> out = new ArrayList<>();
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
        day.setTimeZone(TimeZone.getTimeZone(zone));
        Matcher m = GAME.matcher(json);
        while (m.find()) {
            boolean rough = m.group(3) == null;
            long start;
            try {
                start = day.parse(m.group(2) + " " + (rough ? "12:00" : m.group(3))).getTime();
            } catch (ParseException e) {
                continue;
            }
            // Sin hora, el día entero; y un margen porque la jornada puede empezar el viernes
            long stop = rough ? start + 12 * HOUR : start + 2 * HOUR;
            if (stop < now) continue;
            Match game = new Match(start, stop, league + ": " + name(m.group(4)) + " - " + name(m.group(5)), league);
            game.note = m.group(1).replaceFirst("^Matchday ", "Jornada ");
            game.rough = rough;
            game.where = m.group(4) + "|" + m.group(5); // nombres completos, para reconocer a quién se sigue
            out.add(game);
        }
        Collections.sort(out, (a, b) -> Long.compare(a.start, b.start));
        return out;
    }

    /**
     * Lo que viene de lo que se sigue y la guía no trae: los próximos partidos de cada equipo y las próximas
     * jornadas de cada liga. files: archivo de la liga y su contenido. known: lo ya encontrado en la guía.
     */
    public static List<Match> upcoming(Map<String, String> files, List<Follow> follows, List<Match> known, long now) {
        Map<String, Match> out = new LinkedHashMap<>();
        for (String[] league : LEAGUES) {
            String json = files.get(league[0]);
            if (json == null) continue;
            List<Match> all = parse(json, league[1], league[2], now);
            for (Follow f : follows) {
                int left = GAMES;
                if (f.sport.endsWith("Torneos") && f.name.equals(league[1])) {
                    for (Match round : rounds(all, league[1])) {
                        boolean told = false; // la guía ya trae partidos de esa jornada
                        for (Match k : known) told |= (k.follow.equals(f.name) || f.matches(k.title, "")) && k.start > round.start - 2 * DAY && k.start < round.stop + 2 * DAY;
                        if (!told && !out.containsKey(round.key())) out.put(round.key(), round);
                    }
                    continue;
                }
                for (Match game : all) {
                    String[] teams = game.where.split("\\|");
                    if (left == 0 || !f.named(teams[0]) && !f.named(teams[1])) continue;
                    left--;
                    if (in(known, game) || out.containsKey(game.key())) continue;
                    Match shown = new Match(game.start, game.stop, game.title, f.name);
                    shown.note = game.note;
                    shown.rough = game.rough;
                    out.put(game.key(), shown);
                }
            }
        }
        List<Match> sorted = new ArrayList<>(out.values());
        Collections.sort(sorted, (a, b) -> a.start != b.start ? Long.compare(a.start, b.start) : a.title.compareTo(b.title));
        return sorted;
    }

    /** Una línea por jornada: "LaLiga: Jornada 19", con cuántos partidos y desde qué día. */
    private static List<Match> rounds(List<Match> all, String league) {
        Map<String, List<Match>> by = new LinkedHashMap<>();
        for (Match game : all) {
            List<Match> l = by.get(game.note);
            if (l == null) by.put(game.note, l = new ArrayList<>());
            l.add(game);
        }
        List<Match> out = new ArrayList<>();
        for (Map.Entry<String, List<Match>> e : by.entrySet()) {
            List<Match> games = e.getValue();
            if (games.size() < 4) continue; // los sueltos son aplazados
            Match first = games.get(0);
            Match round = new Match(first.start, games.get(games.size() - 1).stop, league + " · " + e.getKey(), league);
            round.note = games.size() + " partidos";
            StringBuilder lines = new StringBuilder();
            for (Match game : games) {
                round.rough |= game.rough; // con que falte una hora, la jornada aún puede moverse
                lines.append(game.rough ? "" : Times.date(game.start) + ", " + Times.hour(game.start) + " · ")
                        .append(game.title.substring(league.length() + 2)).append('\n');
            }
            round.games = lines.toString().trim();
            out.add(round);
        }
        Collections.sort(out, (a, b) -> Long.compare(a.start, b.start));
        return out.size() > ROUNDS + 1 ? out.subList(0, ROUNDS + 1) : out; // una de más, por si la primera ya está en la guía
    }

    /** Si la guía ya trae ese partido: mismos días y los dos equipos en el título. */
    private static boolean in(List<Match> known, Match game) {
        String[] teams = Teams.split(game.title);
        for (Match k : known) {
            if (Math.abs(k.start - game.start) > 3 * DAY) continue;
            String title = Texts.norm(k.title);
            if (teams != null && shares(title, teams[1]) && shares(title, teams[2])) return true;
        }
        return false;
    }

    private static boolean shares(String title, String team) {
        for (String w : Teams.key(team).split(" ")) if (w.length() >= 4 && title.contains(" " + w + " ")) return true;
        return false;
    }
}
