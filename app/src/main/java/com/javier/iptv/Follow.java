package com.javier.iptv;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Catálogo de torneos y equipos, y reglas para reconocerlos en la guía. */
public final class Follow {
    public static final String CUSTOM = "Mis equipos";

    public final String id, sport, name;
    private final String[] keys, not;

    private Follow(String sport, String name, String keys, String not) {
        this.id = sport + "/" + name;
        this.sport = sport;
        this.name = name;
        this.keys = keys.split(",");
        this.not = not.isEmpty() ? new String[0] : not.split(",");
    }

    private static final String BASKET = "baloncesto,basket,basketball,euroliga,euroleague,acb,liga endesa,nba";
    private static final String OTHER_SPORTS = BASKET + ",balonmano,handball,ehf,voleibol,volleyball,hockey,rugby,futsal,futbol sala,"
            + "futures,infantil";
    private static final String NOT_LIVE = "resumen,resumenes,highlights,repeticion,replay,redifusion,diferido,previa,preview,"
            + "mejores momentos,rewind,magazine,rueda de prensa,post partido,postpartido,documental,classics";
    public static final List<Follow> CATALOG = new ArrayList<>();

    private static void add(String sport, String name, String keys, String not) {
        CATALOG.add(new Follow(sport, name, keys, not));
    }

    static {
        String f = "Fútbol · Torneos";
        String no = OTHER_SPORTS + ",femenina,femenino,women,youth,juvenil";
        add(f, "Champions League", "champions league,liga de campeones,champions", no + ",afc,caf,concacaf");
        add(f, "Europa League", "europa league", no);
        add(f, "Conference League", "conference league", no);
        add(f, "LaLiga", "laliga,la liga,laliga ea sports", no + ",hypermotion,smartbank,segunda,saudi");
        add(f, "LaLiga Hypermotion", "hypermotion,segunda division", no);
        add(f, "Copa del Rey", "copa del rey", no);
        add(f, "Supercopa de España", "supercopa de espana,supercopa", no + ",italia,portugal");
        add(f, "Premier League", "premier league", no + ",rusia,russian");
        add(f, "Serie A", "serie a", no + ",brasil,brasileirao,ecuador");
        add(f, "Bundesliga", "bundesliga", no + ",2 bundesliga");
        add(f, "Ligue 1", "ligue 1", no);
        add(f, "Champions femenina", "women s champions league,champions league femenina,champions femenina,uefa women", OTHER_SPORTS);
        f = "Fútbol · Equipos";
        no = OTHER_SPORTS;
        add(f, "Real Madrid", "real madrid,r madrid", no);
        add(f, "FC Barcelona", "barcelona,barca", no + ",barcelona sc,barcelona guayaquil");
        add(f, "Atlético de Madrid", "atletico de madrid,atletico madrid,at madrid", no);
        add(f, "Athletic Club", "athletic club,athletic bilbao,athletic de bilbao", no);
        add(f, "Real Sociedad", "real sociedad", no);
        add(f, "Real Betis", "betis", no);
        add(f, "Sevilla", "sevilla", no);
        add(f, "Valencia", "valencia", no);
        add(f, "Villarreal", "villarreal", no);
        add(f, "Celta", "celta", no);
        add(f, "Selección española", "espana,spain", no);
        add(f, "Manchester City", "manchester city,man city", no);
        add(f, "Manchester United", "manchester united,man united,man utd", no);
        add(f, "Liverpool", "liverpool", no);
        add(f, "Arsenal", "arsenal", no);
        add(f, "Chelsea", "chelsea", no);
        add(f, "Bayern", "bayern", no);
        add(f, "Borussia Dortmund", "dortmund", no);
        add(f, "PSG", "psg,paris saint germain,paris sg", no);
        add(f, "Inter", "inter,inter milan,inter de milan,internazionale", no + ",inter miami");
        add(f, "AC Milan", "ac milan,milan", no + ",inter milan,inter de milan");
        add(f, "Juventus", "juventus", no);
        add(f, "Nápoles", "napoli,napoles", no);
        f = "Baloncesto";
        add(f, "Euroliga", "euroliga,euroleague", "");
        add(f, "Liga Endesa (ACB)", "liga endesa,acb", "");
        add(f, "NBA", "nba", "wnba");
        f = "Motor";
        add(f, "Fórmula 1", "formula 1,f1", "");
        add(f, "MotoGP", "motogp", "");
        f = "Tenis";
        add(f, "Grand Slam", "roland garros,wimbledon,us open,open de australia,australian open,abierto de australia", "golf");
        add(f, "ATP y Masters", "atp,masters 1000,copa davis", "golf");
    }

    public static Follow custom(String team) {
        return new Follow(CUSTOM, team, Texts.norm(team).trim(), "");
    }

    /** Marcados del catálogo más los equipos escritos a mano. */
    public static List<Follow> selected(Collection<String> ids) {
        List<Follow> out = new ArrayList<>();
        for (Follow f : CATALOG) if (ids.contains(f.id)) out.add(f);
        for (String id : ids) {
            if (id.startsWith(CUSTOM + "/")) out.add(custom(id.substring(CUSTOM.length() + 1)));
        }
        return out;
    }

    private static boolean any(String text, String[] words) {
        for (String w : words) if (!w.isEmpty() && text.contains(" " + w + " ")) return true;
        return false;
    }

    /** Si es este equipo, con el nombre completo que le da el calendario: "RC Celta de Vigo", pero no "Espanyol de Barcelona". */
    boolean named(String team) {
        if (!sport.endsWith("Equipos") && !sport.equals(CUSTOM)) return false;
        String t = Teams.key(team);
        if (t.equals(Teams.key(name))) return true;
        for (String k : keys) {
            String key = Teams.key(k);
            if (t.equals(k) || t.startsWith(k + " ")) return true; // "Bayern München"
            if (!key.isEmpty() && (t.equals(key) || t.startsWith(key + " ") || t.equals("real " + key))) return true;
        }
        return false;
    }

    /** Motor y tenis no tienen dos equipos en el título. */
    static boolean race(String title) {
        String t = Texts.norm(title);
        for (Follow f : CATALOG) if ((f.sport.equals("Motor") || f.sport.equals("Tenis")) && any(t, f.keys)) return true;
        return false;
    }

    /** "Equipo A - Equipo B", "A vs B", "A v B". */
    static boolean versus(String s) {
        return !s.contains(" GP ") && s.matches("(?is).*\\p{L}.*(\\s[-–—]\\s|\\s(vs?|contra)\\.?\\s).*\\p{L}.*");
    }

    /**
     * El nombre tiene que estar en el título; si solo sale en la descripción, el programa debe
     * parecer un partido. Así no se cuelan las tertulias que solo mencionan al equipo.
     */
    boolean matches(String title, String detail) {
        String t = Texts.norm(title), all = Texts.norm(title + " " + detail);
        if (any(all, not) || any(t, NOT_LIVE.split(","))) return false;
        boolean league = sport.endsWith("Torneos") || sport.equals("Baloncesto");
        boolean race = sport.equals("Motor") || sport.equals("Tenis");
        if (race) return any(t, keys);
        if (league) return any(all, keys) && (versus(title) || versus(detail));
        // Algunas guías acortan el nombre: "Granada - Athletic"
        String[] teams = Teams.split(title);
        String key = Teams.key(name);
        for (int i = 1; teams != null && i < 3; i++) {
            if (Teams.key(teams[i]).equals(key)) return true;
            // El filial es otro equipo: "Athletic Club B"
            String side = Texts.norm(teams[i]);
            if (side.endsWith(" b ")) t = t.replace(side, " ");
        }
        return any(t, keys) && versus(title) || any(Texts.norm(detail), keys) && versus(detail)
                && any(t, new String[] {"futbol", "football", "laliga", "liga", "champions", "league", "copa", "uefa", "mundial"});
    }
}
