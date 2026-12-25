package com.javier.iptv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lee listas m3u / m3u_plus línea a línea y se queda solo con los canales en directo. */
public final class M3uParser {
    static final String NO_GROUP = "Sin grupo";

    private M3uParser() {}

    public static List<Channel> parse(Reader in) throws IOException {
        List<Channel> out = new ArrayList<>();
        Map<String, String[]> groups = new HashMap<>(); // grupo -> {nombre, país}
        BufferedReader r = new BufferedReader(in);
        String line, name = null, group = null, id = "", logo = "";
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("\uFEFF")) line = line.substring(1);
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                int comma = nameComma(line);
                name = comma < 0 ? "" : line.substring(comma + 1).trim();
                if (name.isEmpty()) name = attr(line, "tvg-name");
                group = attr(line, "group-title");
                id = attr(line, "tvg-id");
                logo = attr(line, "tvg-logo");
                if (!logo.startsWith("http://") && !logo.startsWith("https://")) logo = "";
            } else if (line.startsWith("#EXTGRP:")) {
                if (group == null || group.isEmpty()) group = line.substring(8).trim();
            } else if (!line.startsWith("#")) {
                if (name != null && isLive(line)) {
                    String g = group == null || group.isEmpty() ? NO_GROUP : group;
                    String[] same = groups.get(g);
                    if (same == null) groups.put(g, same = new String[] {g, Texts.country(g)});
                    String country = same[1].equals(Texts.OTHER) ? Texts.country(name) : same[1];
                    out.add(new Channel(name.isEmpty() ? "Canal sin nombre" : name, same[0], line, id, country, logo));
                }
                name = group = null;
            }
        }
        return out;
    }

    public static void write(List<Channel> list, Writer w) throws IOException {
        w.write("#EXTM3U\n");
        for (Channel c : list) {
            w.write("#EXTINF:-1 tvg-id=\"" + c.guideId + "\" tvg-logo=\"" + c.logo.replace('"', ' ') + "\" group-title=\"" + c.group + "\"," + c.name + "\n" + c.url + "\n");
        }
    }

    /** Dirección de la guía (EPG) en servidores con get.php; vacío si no se puede deducir. */
    public static String guideUrl(String url) {
        int i = url.toLowerCase(Locale.ROOT).indexOf("/get.php?");
        if (i < 0) return "";
        StringBuilder q = new StringBuilder();
        for (String p : url.substring(i + 9).split("&")) {
            if (p.startsWith("username=") || p.startsWith("password=")) q.append(q.length() == 0 ? "" : "&").append(p);
        }
        return url.substring(0, i) + "/xmltv.php?" + q;
    }

    /** Devuelve qué falta en la dirección, o null si parece completa. */
    public static String problem(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            return "La dirección debe empezar por http:// o https://";
        }
        if (u.contains("/get.php")) {
            if (!u.matches(".*[?&]username=[^&]+.*")) return "Dirección incompleta: falta el usuario después de username=";
            if (!u.matches(".*[?&]password=[^&]+.*")) return "Dirección incompleta: falta la contraseña después de password=";
        }
        return null;
    }

    static boolean isLive(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        return !(u.contains("/movie/") || u.contains("/series/")
                || u.endsWith(".mp4") || u.endsWith(".mkv") || u.endsWith(".avi"));
    }

    /** Primera coma fuera de comillas; si las comillas están mal cerradas, la última coma. */
    private static int nameComma(String s) {
        boolean quoted = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (c == ',' && !quoted) return i;
        }
        return s.lastIndexOf(',');
    }

    private static String attr(String s, String key) {
        int i = s.indexOf(key + "=\"");
        if (i < 0) return "";
        i += key.length() + 2;
        int end = s.indexOf('"', i);
        return end < 0 ? "" : s.substring(i, end).trim();
    }
}
