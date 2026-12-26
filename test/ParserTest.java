import com.javier.iptv.*;
import java.io.*;
import java.util.*;

public class ParserTest {
    static void eq(Object a, Object b) { if (!a.equals(b)) throw new AssertionError("esperado " + b + ", obtenido " + a); }

    static String p(String ch, String at, String t, String d) {
        return "<programme start=\"202612" + at + "00 +0100\" stop=\"20261225235900 +0100\" channel=\"" + ch + "\"><title lang=\"es\">" + t + "</title><desc>" + d + "</desc></programme>\n";
    }

    static List<Match> matches(byte[] data, List<Channel> list, List<String> ids, long from, long to, boolean open) throws Exception {
        Map<String, List<Channel>> links = new HashMap<>();
        List<Programme> live = new ArrayList<>();
        Guide.read(new ByteArrayInputStream(data), list, from, to, open, new Guide.Sink() {
            @Override public void channel(String id, String name, List<Channel> mine) { links.put(id, mine); }
            @Override public void programme(Programme p) { if (p.live) live.add(p); }
        });
        return Guide.matches(live, links, Follow.selected(ids), from);
    }

    static void guide() throws Exception {
        List<Channel> l = M3uParser.parse(new StringReader("#EXTINF:-1 tvg-id=\"Mov.es\" group-title=\"ES | Deportes\",M+ Champions HD\nhttp://h/1\n"
            + "#EXTINF:-1 tvg-id=\"mov.es\" group-title=\"ES | Deportes\",M+ Champions 4K\nhttp://h/2\n#EXTINF:-1 tvg-id=\"dep.es\" group-title=\"ES | Deportes\",Teledeporte\nhttp://h/3\n"));
        String x = "<?xml version=\"1.0\"?><!DOCTYPE tv SYSTEM \"xmltv.dtd\"><tv>"
            + p("mov.es", "252100", "UEFA Champions League: Real Madrid - Bayern", "Fase liga")
            + p("mov.es", "251800", "Fútbol: Liga de Campeones", "Arsenal vs. PSG. Jornada 7")
            + p("mov.es", "251500", "Resumen Champions League: Inter - Milan", "")
            + p("dep.es", "251600", "El Chiringuito", "Tertulia sobre el Real Madrid - Barcelona")
            + p("dep.es", "251700", "Champions League de balonmano: Barcelona - Kiel", "")
            + p("dep.es", "251900", "Fórmula 1: GP de España", "Carrera")
            + p("no.es", "252100", "Champions League: A - B", "")
            + p("mov.es", "302100", "Champions League: C - D", "") + "</tv>";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMddHHmm Z");
        long from = f.parse("202612251000 +0100").getTime(), to = from + 48L * 3600000;
        List<String> ids = Arrays.asList("Fútbol · Torneos/Champions League", "Fútbol · Equipos/Real Madrid", "Fútbol · Equipos/FC Barcelona", "Motor/Fórmula 1");
        java.io.ByteArrayOutputStream z = new java.io.ByteArrayOutputStream();
        try (OutputStream g = new java.util.zip.GZIPOutputStream(z)) { g.write(x.getBytes("UTF-8")); }
        for (byte[] data : new byte[][] {x.getBytes("UTF-8"), z.toByteArray()}) {
            List<Match> m = matches(data, l, ids, from, to, false);
            StringBuilder got = new StringBuilder();
            for (Match k : m) got.append(k.title).append('/').append(k.channels.size()).append(';');
            eq(got.toString(), "Fútbol: Liga de Campeones: Arsenal vs PSG/2;Fórmula 1: GP de España/1;UEFA Champions League: Real Madrid - Bayern/2;");
        }
    }

    static void times() throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"));
        long now = new java.text.SimpleDateFormat("yyyyMMddHHmm").parse("202612251845").getTime(), min = 60000L;
        eq(Times.length(45 * min), "45 min");
        eq(Times.length(114 * min), "1 h 54 min");
        eq(Times.length(180 * min), "3 h");
        eq(Times.day(now, now), "Hoy");
        eq(Times.day(Times.at(now, 1, 13, 20), now), "Mañana, sábado 26");
        eq(Times.day(Times.at(now, 9, 18, 30), now), "Domingo 3 de enero");
        eq(Times.shortDay(Times.at(now, 2, 12, 0)), "Dom 27");
        eq(Times.soon(now + 15 * min, now), "En 15 min");
        eq(Times.soon(Times.at(now, 0, 20, 50), now), "Hoy a las 20:50");
        eq(Times.soon(Times.at(now, 1, 1, 0), now), "Mañana a la 01:00");
        eq(Times.rule("1440") + "|" + Times.rule("10:00") + "|" + Times.rule("60") + "|" + Times.rule("2880") + "|" + Times.rule("15"),
                "24 horas antes|El mismo día a las 10:00|1 hora antes|2 días antes|15 minutos antes");
    }

    /** Listas sin tvg-id y una guía abierta con sus propios nombres de canal. */
    static void openGuide() throws Exception {
        String[][] same = {{"ES: M+ LALIGA FHD", "M+ LaLiga HD"}, {"ES| MOVISTAR LA LIGA 1 4K", "M+ LaLiga"}, {"ES: DAZN 1 ᴴᴰ", "DAZN 1 HD"},
            {"Movistar Plus+ HD", "Movistar Plus"}, {"[ES] TVE 1", "La 1 HD"}, {"laSexta", "La Sexta HD"}, {"M. Liga de Campeones", "M+ Champions"}};
        java.lang.reflect.Method key = Texts.class.getDeclaredMethod("channelKey", String.class);
        key.setAccessible(true);
        for (String[] k : same) eq(key.invoke(null, k[0]), key.invoke(null, k[1]));
        for (String[] k : new String[][] {{"M+ LaLiga", "M+ LaLiga 2"}, {"DAZN 1", "DAZN LaLiga"}, {"La 1", "La 2"}, {"M+ LaLiga 11", "M+ LaLiga 1"}}) {
            if (key.invoke(null, k[0]).equals(key.invoke(null, k[1]))) throw new AssertionError(k[0] + " = " + k[1]);
        }
        List<Channel> l = M3uParser.parse(new StringReader("#EXTINF:-1 tvg-id=\"\" group-title=\"ES | X\",ES: M+ LALIGA FHD\nhttp://h/1\n"
            + "#EXTINF:-1 group-title=\"ES | X\",ES: DAZN 1\nhttp://h/2\n#EXTINF:-1 group-title=\"PT | X\",DAZN 1\nhttp://h/3\n"));
        String x = "<tv><channel id=\"M+ LaLiga HD\"><display-name>M+ LaLiga</display-name></channel><channel id=\"DAZN 1 HD\"/>"
            + "<channel id=\"PT | DAZN 1\"/><channel id=\"DAZN Otro\"/>"
            + p("M+ LaLiga HD", "261800", "DIRECTO Dieciseisavos: Granada - Athletic T26/27 · Copa del Rey", "")
            + p("DAZN 1 HD", "261810", "DIRECTO Dieciseisavos: Granada CF - Athletic Club T26/27 · Copa del Rey", "")
            + p("M+ LaLiga HD", "270200", "DIRECTO Dieciseisavos: Granada - Athletic T26/27 · Copa del Rey", "")
            + p("M+ LaLiga HD", "261200", "LALIGA EA SPORTS T26/27 · Jornada 17: Athletic Club - Real Betis", "")
            + p("M+ LaLiga HD", "261300", "Resúmenes LALIGA T26/27 · Jornada 17: Athletic Club - Real Betis", "")
            + p("DAZN Otro", "271830", "R. Racing Club vs Athletic Club", "LaLiga 26/27")
            + p("DAZN Otro", "272030", "Athletic Club B vs Zamora", "Primera Federación 26/27")
            + p("DAZN Otro", "272130", "Próximo evento el 28/12", "Espacio reservado") + "</tv>";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMddHHmm Z");
        long from = f.parse("202612261000 +0100").getTime();
        StringBuilder got = new StringBuilder();
        for (Match k : matches(x.getBytes("UTF-8"), l, Arrays.asList("Fútbol · Equipos/Athletic Club"), from, from + 72L * 3600000, true)) {
            got.append(k.title).append('/').append(k.channels.size()).append('/').append(k.where).append(';');
        }
        eq(got.toString(), "Copa del Rey: Granada - Athletic/2/M+ LaLiga;LaLiga: R. Racing Club vs Athletic Club/0/DAZN Otro;");
    }

    static void teams() {
        eq(Arrays.asList(Teams.split("UEFA Champions League: Real Madrid - Bayern")), Arrays.asList("UEFA Champions League", "Real Madrid", "Bayern"));
        eq(Arrays.asList(Teams.split("Fútbol: Liga de Campeones: Arsenal vs PSG")), Arrays.asList("Fútbol: Liga de Campeones", "Arsenal", "PSG"));
        eq(Arrays.asList(Teams.split("Girona FC vs. Sevilla (Directo)")), Arrays.asList("", "Girona FC", "Sevilla"));
        for (String t : new String[] {"Fórmula 1: GP de España", "El Chiringuito", "Informativo 24-25"}) eq(Teams.split(t) == null, true);
        Teams t = new Teams();
        for (String n : new String[] {"Real Madrid", "Atlético de Madrid", "FC Barcelona", "RCD Espanyol Barcelona", "Real Betis Balompié",
            "Paris Saint-Germain", "Paris FC", "Manchester City", "Manchester United", "Bayern Munich", "SSC Napoli", "Real Sociedad"}) t.add(n, n);
        String[][] c = {{"R. Madrid", null}, {"Real Madrid CF", "Real Madrid"}, {"Atlético Madrid", "Atlético de Madrid"}, {"Barcelona", "FC Barcelona"},
            {"Barça", "FC Barcelona"}, {"Betis", "Real Betis Balompié"}, {"PSG", "Paris Saint-Germain"}, {"Man City", "Manchester City"},
            {"Manchester", null}, {"Bayern", "Bayern Munich"}, {"Nápoles", "SSC Napoli"}, {"Espanyol", "RCD Espanyol Barcelona"}, {"Real", null}, {"Unión Rayo", null}};
        for (String[] k : c) if (!Objects.equals(t.find(k[0]), k[1])) throw new AssertionError(k[0] + " -> " + t.find(k[0]));
    }

    /** De qué tipo es cada carpeta, en varios idiomas, y el reparto de las que mezclan de todo. */
    static void folders() throws Exception {
        String[][] names = {{"Deportes", "ES| MULTIDEPORTES", "PT| PORTUGAL DESPORTO", "EU| TURKEY SPOR", "ES| DAZN SERIE A", "AR| BEINSPORT HD", "EU| FRANCE LIGUE1", "Спорт", "AR| الرياضة", "スポーツ", "스포츠", "ES| PPV EVENT"},
            {"Tele", "ES| TDT ESPANA", "EU| GERMANY UNTERHALTUNG", "EU| NL ALGEMEEN", "EU| TURKEY GENEL"},
            {"Cine y series", "ES| CINE & SERIES", "EU| TURKEY SINEMA", "Фильмы", "AR| أفلام", "电影频道", "ES| SPAIN NETFLIX"},
            {"Noticias", "EU| SKY IT NOTIZIE", "EU| TURKEY HABER", "Новости"}, {"Infantil", "EU| GERMANY KINDER", "EU| SKY IT BAMBINI", "EU| PORTUGAL CRIANÇAS", "EU| TURKEY COCUK", "NAT GEO KIDS"},
            {"Documentales y ocio", "EU| GERMANY DOKUMENTARFILM", "EU| TURKEY BELGESEL", "ES| AFICIONES/ESTILO DE VIDA"}, {"Música", "EU| NL MUZIEK", "ES| MUSICALES"},
            {"Religión", "AR| ISLAMIC"}, {"Otros", "ES| SPAIN 4k", "EU| BULGARIA", "VARIOS"}};
        for (String[] n : names) for (int i = 1; i < n.length; i++) {
            if (!Folders.KINDS[Folders.kind(n[i])].equals(n[0])) throw new AssertionError(n[i] + " -> " + Folders.KINDS[Folders.kind(n[i])]);
        }
        String[][] icons = {{"ES| M+ LALIGA", "soccer_ball"}, {"ES| M+ LIGA DE CAMPEONES", "trophy"}, {"ES| DANZ F1  MOTO GP", "flag_checkered"}, {"ES| LIGA ACB BASKET", "basketball"},
            {"ES| PPV EVENT", "ticket"}, {"ES| AUTONOMICOS", "map_trifold"}, {"ES| TDT ESPANA", "television_simple"}, {"ES| SPAIN NETFLIX", "popcorn"}, {"ES| CINE & SERIES", "film_slate"}, {"VARIOS", "folder"}};
        for (String[] i : icons) eq(Folders.icon(i[0], Folders.kind(i[0])), i[1]);
        StringBuilder m = new StringBuilder();
        String[] shows = {"BG - RING SPORT", "BG - KINO NOVA", "BG - BTV", "BG - NOVA TV", "BG - NICK JR"};
        for (int i = 0; i < 40; i++) m.append("#EXTINF:-1 group-title=\"EU| BULGARIA\",").append(shows[i % 5]).append(' ').append(i).append("\nhttp://h/").append(i).append('\n');
        for (int i = 0; i < 4; i++) m.append("#EXTINF:-1 group-title=\"BG| MAX\",BG - MAX SPORT ").append(i).append("\nhttp://h/m").append(i).append('\n');
        List<Channel> all = M3uParser.parse(new StringReader(m.toString()));
        for (boolean split : new boolean[] {true, false}) {
            Folders f = new Folders(all, split);
            StringBuilder got = new StringBuilder();
            int total = 0;
            for (String n : f.names()) {
                got.append(Folders.KINDS[f.kindOf(n)]).append('>').append(Folders.label(n)).append('=').append(f.size(n)).append(' ');
                total += f.size(n);
            }
            eq(total, all.size());
            eq(got.toString(), split ? "Deportes>MAX=4 Deportes>BULGARIA · Deportes=8 Tele>BULGARIA=16 Cine y series>BULGARIA · Cine y series=8 Infantil>BULGARIA · Infantil=8 "
                    : "Deportes>MAX=4 Tele>BULGARIA=40 ");
        }
    }

    /** Los nombres que ponen los proveedores, y la segunda búsqueda cuando no coinciden letra por letra. */
    static void finder() throws Exception {
        String[][] same = {{"ES: MOVISTAR+ LA LIGA 3 [HEVC]", "M+ LaLiga 3"}, {"ES: M+ LALIGA TV 2 UHD (BACKUP)", "M+ LaLiga 2"},
            {"ES: DAZN LALIGA EA SPORTS 1", "DAZN LaLiga"}, {"ES: M+ L. CAMPEONES 2 HD", "M+ Liga de Campeones 2"}, {"ES: LIGA DE CAMPEONES 4", "M+ Liga de Campeones 4"},
            {"ES: #VAMOS HD", "M+ Vamos"}, {"|ES| LA 1 TVE ᴴᴰ", "La 1"}, {"ES: TELE 5", "Telecinco"}, {"ES: SEXTA HD", "La Sexta"}, {"ES: CANAL 24 HORAS", "24 Horas"},
            {"ES: 13 TV", "TRECE"}, {"ES: HOLLYWOOD HD", "Canal Hollywood"}, {"ES: NATIONAL GEOGRAPHIC HD", "Nat Geo"}, {"ES: DISNEY CHANNEL", "Disney"},
            {"ES: EUROSPORT", "Eurosport 1"}, {"ES ▎M+ LALIGA 1", "M+ LaLiga"}, {"ES: LALIGA HYPERMOTION 2", "LaLiga TV Hypermotion 2"},
            // Sacados de una lista de verdad: letras de adorno, de qué operador viene la señal, erratas
            {"ES - ᴏʀᴀɴɢᴇ | M+ LALIGA ʰᵈ", "M+ LaLiga"}, {"ES - DAZN  LALIGA ᴏʀᴀɴɢᴇ", "DAZN LaLiga"}, {"M+ | DAZN BALONCESTO 2ᶠʰᵈ", "DAZN Baloncesto 2"},
            {"ᴹ⁺ | DAZN MOTO GP", "DAZN MotoGP"}, {"ES - M+ LALIGA ᶠʰᵈ | SAT", "M+ LaLiga"}, {"ES - TELEDEPORTES FHD", "Teledeporte"},
            {"ES - LALIGA  HYPERMOTION M2 ᶠʰᵈ", "LaLiga TV Hypermotion 2"}, {"ES - BAR LALIGA TV BAR 3", "LaLiga TV BAR 3"},
            {"ES - FAN-playTV 4 FHD", "FANPLAY TV Primera Federación 4"}, {"ES - NAT  WILD  ᶠʰᵈ", "Nat Geo Wild"}, {"ES - M+ DOCU ʰᵈ", "M+ Documentales"},
            {"ES - M+ LIGA DE CAMPEONES ˢᵈ  ( LOW)", "M+ Liga de Campeones"}};
        for (String[] k : same) eq(Texts.channelKey(k[0]), Texts.channelKey(k[1]));
        String[][] other = {{"DSPORTS", "DSPORTS+"}, {"Sport TV +", "Sport TV 1"}, {"STAR Channel", "Star TVE"}, {"DAZN F1", "DAZN"}, {"La 1", "La"},
            {"LaLiga TV BAR", "M+ LaLiga"}, {"DAZN LaLiga", "M+ LaLiga"}, {"Canal Cocina", "Canal Sur"}, {"M+ Deportes", "M+ Deportes 2"},
            {"Comedia (Rakuten TV)", "ES - COMEDIA HD"}, {"Canal Extremadura SAT", "Canal Extremadura"}, {"ES - FAN-playTV FHD | LINEAL", "ES - FAN-playTV 1 FHD"}};
        for (String[] k : other) if (Texts.channelKey(k[0]).equals(Texts.channelKey(k[1]))) throw new AssertionError(k[0] + " = " + k[1]);

        List<Channel> list = M3uParser.parse(new StringReader("#EXTINF:-1 group-title=\"ES | X\",ES: LALIGA TV M+ 2\nhttp://h/1\n"
            + "#EXTINF:-1 group-title=\"ES | X\",ES: LALIGA TV M+ 2 FHD\nhttp://h/2\n#EXTINF:-1 group-title=\"ES | X\",ES: M+ LALIGA HYPERMOTION\nhttp://h/3\n"
            + "#EXTINF:-1 group-title=\"ES | X\",ES: DAZN\nhttp://h/4\n#EXTINF:-1 group-title=\"PT | X\",PT: ELEVEN SPORTS 2\nhttp://h/5\n"));
        Map<String, String> guide = new HashMap<>();
        String[][] names = {{"a", "ES: M+ LaLiga 2"}, {"a2", "ES: M+ LaLiga 2 HDR"}, {"b", "ES: LaLiga TV Hypermotion"}, {"c", "ES: DAZN F1"},
            {"d", "ES: DAZN LaLiga"}, {"e", "ES: Eleven Sports 2"}, {"f", "ES: M+ LaLiga 3"}};
        for (String[] n : names) guide.put(n[0], n[1]);
        Map<String, List<Channel>> found = Finder.loose(guide, list);
        StringBuilder got = new StringBuilder();
        for (String id : new java.util.TreeSet<>(found.keySet())) got.append(id).append('=').append(found.get(id).size()).append(found.get(id).get(0).url).append(' ');
        // Las dos calidades con las dos entradas de la guía; DAZN a secas no es DAZN F1; el de Portugal no es el de España
        eq(got.toString().trim(), "a=2http://h/1 a2=2http://h/1 b=1http://h/3");
        eq(Finder.loose(guide, new ArrayList<Channel>()).size(), 0);
        // Una palabra con cifras distingue: "7TV Andalucía" no es "Andalucía TV"; "Extremadura" sí es "Canal Extremadura"
        List<Channel> local = M3uParser.parse(new StringReader("#EXTINF:-1 group-title=\"ES| AUTONOMICOS\",ES - 7TV ANDALUCIA\nhttp://h/1\n"
            + "#EXTINF:-1 group-title=\"ES| AUTONOMICOS\",ES - EXTREMADURA\nhttp://h/2\n"));
        guide.clear(); guide.put("a", "ES: Andalucía TV"); guide.put("b", "ES: Canal Extremadura");
        found = Finder.loose(guide, local);
        eq(found.containsKey("a"), false); eq(found.get("b").get(0).url, "http://h/2");

        List<Channel> near = Finder.suggest("DAZN LaLiga 2", M3uParser.parse(new StringReader("#EXTINF:-1,ES: LA 1\nhttp://h/1\n"
            + "#EXTINF:-1,ES: DAZN LIGA 2 HD\nhttp://h/2\n#EXTINF:-1,ES: DAZN LIGA 2 FHD\nhttp://h/3\n#EXTINF:-1,ES: DAZN LIGA 1\nhttp://h/4\n"
            + "#EXTINF:-1,ES: COCINA\nhttp://h/5\n")), 5);
        eq(near.size(), 2); eq(near.get(0).url, "http://h/2"); eq(near.get(1).url, "http://h/4");
    }

    /** Próximas jornadas del calendario, sin repetir lo que ya trae la guía. */
    static void fixtures() throws Exception {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm");
        f.setTimeZone(java.util.TimeZone.getTimeZone("Europe/Madrid")); // las horas del calendario son las de cada liga
        long now = f.parse("2026-12-25 14:00").getTime();
        eq(Fixtures.season(now), "2026-27"); eq(Fixtures.season(f.parse("2027-07-01 10:00").getTime()), "2027-28");
        StringBuilder json = new StringBuilder("{\"name\": \"Liga\", \"matches\": [");
        String[][] games = {{"17", "2026-12-20", "21:00", "Athletic Club", "Real Betis Balompié"}, {"18", "2027-01-03", null, "Real Racing Club de Santander", "Athletic Club"},
            {"18", "2027-01-03", null, "RCD Espanyol de Barcelona", "Sevilla FC"}, {"18", "2027-01-03", null, "Getafe CF", "Elche CF"}, {"18", "2027-01-04", null, "Valencia CF", "CA Osasuna"},
            {"19", "2027-01-09", "21:00", "Athletic Club", "Villarreal CF"}, {"19", "2027-01-10", null, "FC Barcelona", "Real Madrid CF"}, {"19", "2027-01-10", null, "Levante UD", "Málaga CF"},
            {"19", "2027-01-10", null, "Sevilla FC", "Getafe CF"}, {"20", "2027-01-17", null, "Getafe CF", "Athletic Club"}};
        for (String[] g : games) {
            json.append("{\"round\": \"Matchday ").append(g[0]).append("\",\n \"date\": \"").append(g[1]).append("\",")
                .append(g[2] == null ? "" : " \"time\": \"" + g[2] + "\",").append(" \"team1\": \"").append(g[3]).append("\", \"team2\": \"").append(g[4])
                .append("\"").append(g[0].equals("17") ? ", \"score\": {\"ft\": [1, 0]}" : "").append("},");
        }
        Map<String, String> files = new HashMap<>();
        files.put("es.1", json + "]}");
        List<Match> known = new ArrayList<>();
        known.add(new Match(f.parse("2027-01-03 18:30").getTime(), f.parse("2027-01-03 20:30").getTime(), "LaLiga: R. Racing Club vs Athletic Club", "Athletic Club"));
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("ddMM HH:mm");
        day.setTimeZone(f.getTimeZone());
        StringBuilder got = new StringBuilder();
        for (Match m : Fixtures.upcoming(files, Follow.selected(Arrays.asList("Fútbol · Equipos/Athletic Club", "Fútbol · Equipos/FC Barcelona",
                "Fútbol · Torneos/LaLiga", "Mis equipos/Osasuna")), known, now)) {
            got.append(day.format(new java.util.Date(m.start))).append(m.rough ? "~" : " ").append(m.title).append(" (").append(m.note).append(", ").append(m.follow).append(")\n");
        }
        // Ni el jugado, ni el que ya está en la guía, ni el Espanyol por llamarse "de Barcelona"; de la liga, las jornadas que la guía no trae
        eq(got.toString(), "0401 12:00~LaLiga: Valencia - Osasuna (Jornada 18, Osasuna)\n"
            + "0901 21:00~LaLiga · Jornada 19 (4 partidos, LaLiga)\n0901 21:00 LaLiga: Athletic Club - Villarreal (Jornada 19, Athletic Club)\n"
            + "1001 12:00~LaLiga: Barcelona - Real Madrid (Jornada 19, FC Barcelona)\n1701 12:00~LaLiga: Getafe - Athletic Club (Jornada 20, Athletic Club)\n");

        // El calendario propio de la Champions, que se escribe a mano: que se lea entero y reconozca a los equipos
        java.io.File own = new java.io.File("calendario/2026-27/uefa.cl.json");
        if (own.exists()) {
            files.clear();
            files.put("uefa.cl", new String(java.nio.file.Files.readAllBytes(own.toPath()), "UTF-8"));
            got.setLength(0);
            for (Match m : Fixtures.upcoming(files, Follow.selected(Arrays.asList("Fútbol · Torneos/Champions League", "Fútbol · Equipos/Real Madrid")),
                    new ArrayList<Match>(), now)) {
                got.append(day.format(new java.util.Date(m.start))).append(m.rough ? "~" : " ").append(m.title).append(" (").append(m.note).append(", ").append(m.follow).append(")\n");
            }
            eq(got.toString(), "1901 18:45 Champions League · Jornada 7 (18 partidos, Champions League)\n"
                + "1901 21:00 Champions League: Real Madrid - LASK (Jornada 7, Real Madrid)\n"
                + "2701 21:00 Champions League · Jornada 8 (18 partidos, Champions League)\n"
                + "2701 21:00 Champions League: Shakhtar Donetsk - Real Madrid (Jornada 8, Real Madrid)\n");
        }
    }

    public static void main(String[] x) throws Exception {
        teams();
        folders();
        finder();
        fixtures();
        String s = "\uFEFF#EXTM3U\r\n"
            + "#EXTINF:-1 tvg-id=\"a\" tvg-name=\"Uno\" tvg-logo=\"http://h/l,1.png\" group-title=\"ES | Cine, TV\",Canal Uno, HD\r\nhttp://h:80/u/p/1\r\n"
            + "#EXTINF:-1 tvg-name=\"Dos\" group-title=\"\",\nhttp://h/live/u/p/2.ts\n"
            + "#EXTINF:-1 group-title=\"Pelis\",Peli\nhttp://h/movie/u/p/3.mkv\n"
            + "#EXTINF:-1 group-title=\"Series\",Serie\nhttp://h/series/u/p/4.mp4\n"
            + "#EXTINF:-1,Tres\n#EXTGRP:Noticias\n#EXTVLCOPT:x=1\nhttps://h/5.m3u8?t=1\n"
            + "http://h/suelta\n";
        List<Channel> l = M3uParser.parse(new StringReader(s));
        eq(l.size(), 3);
        eq(l.get(0).name, "Canal Uno, HD"); eq(l.get(0).group, "ES | Cine, TV"); eq(l.get(0).url, "http://h:80/u/p/1");
        eq(l.get(1).name, "Dos"); eq(l.get(1).group, "Sin grupo");
        eq(l.get(2).group, "Noticias");
        StringWriter w = new StringWriter(); M3uParser.write(l, w);
        List<Channel> again = M3uParser.parse(new StringReader(w.toString()));
        eq(again.size(), 3); eq(again.get(0).key(), l.get(0).key()); eq(again.get(2).url, l.get(2).url);
        String b = "http://h:1/get.php?username=";
        eq(M3uParser.problem(b).contains("usuario"), true);
        eq(M3uParser.problem(b + "u&password=&type=m3u_plus").contains("contraseña"), true);
        eq(M3uParser.problem(b + "u&password=p&type=m3u_plus&output=mpegts") == null, true);
        eq(M3uParser.problem("https://h/lista.m3u") == null, true);
        eq(M3uParser.guideUrl("http://h:1/get.php?username=u&password=p&type=m3u_plus&output=mpegts"), "http://h:1/xmltv.php?username=u&password=p");
        String[][] c = {{"ES | Deportes", "España"}, {"|ES| CINE", "España"}, {"[ES] TDT", "España"}, {"ES: La 1", "España"}, {"ES▎DAZN", "España"},
            {"SPAIN SPORTS", "España"}, {"UK | SKY", "Reino Unido"}, {"FR - TF1", "Francia"}, {"US| ESPN", "Estados Unidos"}, {"LAT | Cine", "Latinoamérica"}, {"HBO | Cine", "Otros"}, {"Cine", "Otros"}, {"ES DEPORTES", "España"}, {"DE TODO", "Otros"}, {"NO DISPONIBLE", "Otros"},
            {"EU| SPAIN NOTICIAS", "España"}, {"AL| ALBANIA", "Albania"}, {"EU| HUNGARY", "Hungría"}, {"ASIA| IRAN", "Irán"}, {"LA| BRAZIL", "Brasil"},
            {"AR| EGYPT", "Egipto"}, {"AR| OSN", "Árabe"}, {"AF| SENEGAL", "Senegal"}, {"AF| DSTV AFRIQUE", "África"}, {"EU| SERBIA", "Serbia"}, {"ASIA| TAJIKISTAN", "Tayikistán"}, {"EU| EX-YU FULL CHANNELS", "Balcanes"}};
        for (String[] k : c) {
            String got = M3uParser.parse(new StringReader("#EXTINF:-1 group-title=\"" + k[0] + "\",X\nhttp://h/1")).get(0).country;
            if (!got.equals(k[1])) throw new AssertionError("PAIS " + k[0] + " -> " + got);
        }
        guide();
        openGuide();
        times();
        screen();
        languages();
        StringBuilder big = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < 200000; i++) big.append("#EXTINF:-1 group-title=\"G").append(i % 90).append("\",C").append(i)
            .append("\nhttp://h/").append(i % 10 == 0 ? "" : "movie/").append("u/p/").append(i).append('\n');
        long t = System.nanoTime();
        eq(M3uParser.parse(new StringReader(big.toString())).size(), 20000);
        System.out.println("OK, lista de 200.000 entradas en " + (System.nanoTime() - t) / 1000000 + " ms");
    }

    /** Los idiomas de las pistas, con el código de la emisión o con el nombre que les da VLC. */
    static void languages() {
        eq(Texts.language("spa"), "Español");
        eq(Texts.language("ENG"), "Inglés");
        eq(Texts.language("Spanish; Castilian"), "Español");
        eq(Texts.language("qaa"), "Versión original");
        eq(Texts.language("und"), "");
        eq(Texts.language(null), "");
        eq(Texts.language("Japanese"), "Japanese");
    }

    /** La pantalla de la tele al ritmo del canal: 50 Hz para los de 25 y 50 imágenes, y nada si ya casa. */
    static void screen() {
        float[] fire = {60f, 59.94f, 50f, 24f, 23.976f}, only60 = {60f};
        eq(Screen.pick(60f, fire, 25f), 50f);
        eq(Screen.pick(60f, fire, 50f), 50f);
        eq(Screen.pick(59.94f, fire, 25.01f), 50f);
        eq(Screen.pick(60f, fire, 30f), 0f);
        eq(Screen.pick(60f, fire, 29.97f), 0f);
        eq(Screen.pick(50f, fire, 25f), 0f);
        eq(Screen.pick(50f, fire, 30f), 60f);
        eq(Screen.pick(60f, fire, 24f), 24f);
        eq(Screen.pick(60f, only60, 25f), 0f);
        eq(Screen.pick(60f, fire, 0f), 0f);
        eq(Screen.pick(60f, new float[] {120f, 100f, 60f, 50f, 0f}, 25f), 50f);
    }
}
