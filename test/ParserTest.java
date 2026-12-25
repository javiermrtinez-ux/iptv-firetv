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

    public static void main(String[] x) throws Exception {
        teams();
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
            {"SPAIN SPORTS", "España"}, {"UK | SKY", "Reino Unido"}, {"FR - TF1", "Francia"}, {"US| ESPN", "Estados Unidos"}, {"LAT | Cine", "Latinoamérica"}, {"HBO | Cine", "Otros"}, {"Cine", "Otros"}, {"ES DEPORTES", "España"}, {"DE TODO", "Otros"}, {"NO DISPONIBLE", "Otros"}};
        for (String[] k : c) {
            String got = M3uParser.parse(new StringReader("#EXTINF:-1 group-title=\"" + k[0] + "\",X\nhttp://h/1")).get(0).country;
            if (!got.equals(k[1])) System.out.println("PAIS " + k[0] + " -> " + got);
        }
        guide();
        openGuide();
        times();
        StringBuilder big = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < 200000; i++) big.append("#EXTINF:-1 group-title=\"G").append(i % 90).append("\",C").append(i)
            .append("\nhttp://h/").append(i % 10 == 0 ? "" : "movie/").append("u/p/").append(i).append('\n');
        long t = System.nanoTime();
        eq(M3uParser.parse(new StringReader(big.toString())).size(), 20000);
        System.out.println("OK, lista de 200.000 entradas en " + (System.nanoTime() - t) / 1000000 + " ms");
    }
}
