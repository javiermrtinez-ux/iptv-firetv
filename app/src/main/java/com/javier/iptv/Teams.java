package com.javier.iptv;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Separa los equipos de un partido y busca su escudo aunque cada guía escriba el nombre a su manera. */
public final class Teams {
    private static final Pattern MATCH = Pattern.compile(
            "^(?:(.*\\S)\\s*[:|]\\s+)?(.*?\\p{L}.*?)\\s+(?:[-–—]|vs?\\.?|contra)\\s+(.*?\\p{L}.*?)\\s*(?:\\([^)]*\\))?$",
            Pattern.CASE_INSENSITIVE);
    // Palabras que unas guías ponen y otras no
    private static final String NOISE = " fc cf cd ud rcd rc sd ca sc ac as ssc cp afc club de el la the balompie ";
    private static final String[][] ALIAS = {
            {"psg", "paris saint germain"}, {"paris sg", "paris saint germain"}, {"man city", "manchester city"},
            {"man united", "manchester united"}, {"man utd", "manchester united"}, {"napoles", "napoli"},
            {"at madrid", "atletico madrid"}, {"atleti", "atletico madrid"}, {"barca", "barcelona"},
            {"espanyol", "espanyol barcelona"}, {"bayern", "bayern munich"}, {"inter de milan", "inter milan"},
            {"paris", "paris saint germain"}, {"paris fc", "paris fc"}, {"marsella", "olympique marseille"},
            {"oporto", "porto"}, {"brujas", "brugge kv"}, {"club brugge", "brugge kv"}, {"club brujas", "brugge kv"}, {"sporting cp", "sporting cp"},
            {"sporting de portugal", "sporting cp"}, {"sporting de lisboa", "sporting cp"},
            // Podría ser el de Gijón
            {"sporting", ""},
    };

    private final Map<String, String> exact = new HashMap<>();
    private final Map<String, String> found = new HashMap<>();

    /** {competición, local, visitante}, o null si el título no es un partido. */
    public static String[] split(String title) {
        Matcher m = MATCH.matcher(title.trim());
        if (!m.matches()) return null;
        return new String[] {m.group(1) == null ? "" : m.group(1), m.group(2).trim(), m.group(3).trim()};
    }

    /** El mismo partido aunque un nombre esté más completo que otro o se cambie el orden. */
    static boolean same(String a, String b) {
        if (Texts.norm(a).equals(Texts.norm(b))) return true;
        String[] x = split(a), y = split(b);
        return x != null && y != null
                && (alike(x[1], y[1]) && alike(x[2], y[2]) || alike(x[1], y[2]) && alike(x[2], y[1]));
    }

    private static boolean alike(String a, String b) {
        String x = " " + key(a) + " ", y = " " + key(b) + " ";
        return x.contains(y) || y.contains(x);
    }

    static String key(String name) {
        StringBuilder all = new StringBuilder(), b = new StringBuilder();
        for (String w : Texts.norm(name).trim().split(" ")) {
            all.append(all.length() == 0 ? "" : " ").append(w);
            if (!NOISE.contains(" " + w + " ")) b.append(b.length() == 0 ? "" : " ").append(w);
        }
        String full = all.toString(), k = b.length() == 0 ? full : b.toString();
        for (String[] a : ALIAS) if (a[0].equals(full)) return a[1];
        for (String[] a : ALIAS) if (a[0].equals(k)) return a[1];
        return k;
    }

    public void add(String name, String file) { exact.put(key(name), file); }

    /** Coincidencia exacta o, si no, el único equipo cuyo nombre contiene todas las palabras. Ante la duda, null. */
    public String find(String name) {
        String k = key(name);
        if (k.isEmpty()) return null;
        if (exact.containsKey(k)) return exact.get(k);
        if (found.containsKey(k)) return found.get(k);
        List<String> hits = new ArrayList<>();
        for (Map.Entry<String, String> e : exact.entrySet()) {
            boolean all = true;
            for (String w : k.split(" ")) all &= (" " + e.getKey() + " ").contains(" " + w + " ");
            if (all && !hits.contains(e.getValue())) hits.add(e.getValue());
        }
        String hit = hits.size() == 1 ? hits.get(0) : null;
        found.put(k, hit);
        return hit;
    }
}
