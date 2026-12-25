package com.javier.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Segunda búsqueda de los canales de la guía dentro de la lista, para los que no coinciden letra por letra:
 * las mismas palabras en otro orden o con alguna de más, siempre con el mismo número y sin dudas entre dos.
 */
public final class Finder {
    /** Palabras que unos ponen y otros no. */
    private static final String WEAK = " canal channel tv television televisio la el los las de del the y en por plus ";
    /** Parecido mínimo cuando a un nombre le sobra alguna palabra. */
    private static final double ENOUGH = 0.75;

    private Finder() {}

    /** Un nombre reducido a sus palabras y sus números. */
    static final class Name {
        final Set<String> words = new TreeSet<>();
        final List<String> numbers = new ArrayList<>();
        /** Palabras con cifras, que distinguen un canal de otro: "7TV Andalucía" no es "Andalucía TV". */
        final Set<String> coded = new TreeSet<>();
        int letters;

        Name(String raw) {
            for (String w : Texts.channelWords(raw)) {
                if (w.matches("[0-9]+")) {
                    if (!w.equals("1")) numbers.add(w); // "DAZN 1" y "DAZN"
                } else if (!WEAK.contains(" " + w + " ") && words.add(w)) {
                    letters += w.length();
                    if (w.matches(".*[0-9].*")) coded.add(w);
                }
            }
            Collections.sort(numbers);
        }

        /** Las palabras que cuentan, seguidas; si no queda ninguna, lo que se dé. */
        String joined(String otherwise) {
            StringBuilder b = new StringBuilder();
            for (String w : words) b.append(w);
            return b.length() == 0 ? otherwise : b.toString();
        }

        /** De 0 a 1: iguales, o uno dentro del otro con poco de más. */
        double like(Name o) {
            if (!numbers.equals(o.numbers) || !coded.equals(o.coded) || words.isEmpty() || o.words.isEmpty()) return 0;
            if (words.equals(o.words)) return 1;
            Name small = letters <= o.letters ? this : o, big = small == this ? o : this;
            if (!big.words.containsAll(small.words)) return 0;
            double part = small.letters / (double) big.letters;
            return part >= ENOUGH ? part : 0;
        }
    }

    private static final class Pair {
        final String guide, key;
        final double score;

        Pair(String guide, String key, double score) {
            this.guide = guide;
            this.key = key;
            this.score = score;
        }
    }

    /**
     * Para los canales de la guía que se quedaron sin canal (identificador y nombre) busca entre los de la lista
     * que tampoco tienen guía. Cada uno se usa una sola vez y, si hay empate, no se enlaza ninguno.
     */
    public static Map<String, List<Channel>> loose(Map<String, String> guide, List<Channel> free) {
        if (guide.isEmpty() || free.isEmpty()) return new HashMap<>();
        Map<String, List<Channel>> byKey = new LinkedHashMap<>(); // las calidades de un mismo canal van juntas
        Map<String, Name> names = new HashMap<>();
        Map<String, Set<String>> byWord = new HashMap<>();
        for (Channel c : free) {
            String key = Texts.channelKey(c.name) + "|" + c.country;
            List<Channel> same = byKey.get(key);
            if (same == null) {
                byKey.put(key, same = new ArrayList<>());
                Name n = new Name(c.name);
                names.put(key, n);
                for (String w : n.words) {
                    Set<String> keys = byWord.get(w);
                    if (keys == null) byWord.put(w, keys = new HashSet<>());
                    keys.add(key);
                }
            }
            same.add(c);
        }
        // En la guía un mismo canal puede venir dos veces: "M+ LaLiga" y "M+ LaLiga HDR"
        Map<String, List<String>> twins = new HashMap<>();
        Map<String, String> shown = new HashMap<>();
        for (Map.Entry<String, String> g : guide.entrySet()) {
            Name n = new Name(g.getValue());
            String sign = n.words + "|" + n.numbers + "|" + Texts.country(g.getValue());
            List<String> ids = twins.get(sign);
            if (ids == null) twins.put(sign, ids = new ArrayList<>());
            ids.add(g.getKey());
            shown.put(sign, g.getValue());
        }
        List<Pair> pairs = new ArrayList<>();
        for (Map.Entry<String, String> g : shown.entrySet()) {
            Name n = new Name(g.getValue());
            String country = Texts.country(g.getValue());
            Set<String> near = new HashSet<>();
            for (String w : n.words) if (byWord.containsKey(w)) near.addAll(byWord.get(w));
            for (String key : near) {
                String theirs = byKey.get(key).get(0).country;
                boolean fits = country.equals(theirs) || country.equals(Texts.OTHER) || theirs.equals(Texts.OTHER);
                double score = fits ? n.like(names.get(key)) : 0;
                if (score > 0) pairs.add(new Pair(g.getKey(), key, score));
            }
        }
        Collections.sort(pairs, (a, b) -> a.score != b.score ? Double.compare(b.score, a.score)
                : !a.guide.equals(b.guide) ? a.guide.compareTo(b.guide) : a.key.compareTo(b.key));
        Map<String, List<Channel>> out = new HashMap<>();
        Set<String> used = new HashSet<>();
        for (Pair p : pairs) {
            if (out.containsKey(p.guide) || used.contains(p.key)) continue;
            boolean doubt = false;
            for (Pair o : pairs) {
                if (o != p && o.score == p.score && (o.guide.equals(p.guide) != o.key.equals(p.key))
                        && !out.containsKey(o.guide) && !used.contains(o.key)) doubt = true;
            }
            if (doubt) continue;
            out.put(p.guide, byKey.get(p.key));
            used.add(p.key);
        }
        Map<String, List<Channel>> all = new HashMap<>();
        for (Map.Entry<String, List<Channel>> e : out.entrySet()) {
            for (String id : twins.get(e.getKey())) all.put(id, e.getValue());
        }
        return all;
    }

    /** Los de la lista que más se parecen a un canal de la guía, para elegir a mano. Uno por canal, no por calidad. */
    public static List<Channel> suggest(String guide, List<Channel> list, int max) {
        Name name = new Name(guide);
        String key = name.joined(Texts.channelKey(guide));
        Map<String, Double> scores = new HashMap<>();
        Map<String, Channel> first = new LinkedHashMap<>();
        for (Channel c : list) {
            String k = Texts.channelKey(c.name);
            if (k.isEmpty() || first.containsKey(k)) continue;
            Name n = new Name(c.name);
            double score = dice(key, n.joined(k));
            for (String w : n.words) if (name.words.contains(w)) score += 0.1;
            if (score < 0.4) continue;
            if (n.numbers.equals(name.numbers)) score += 0.15; // entre parecidos, antes el del mismo número
            first.put(k, c);
            scores.put(k, score);
        }
        List<String> order = new ArrayList<>(first.keySet());
        Collections.sort(order, (a, b) -> Double.compare(scores.get(b), scores.get(a)));
        List<Channel> out = new ArrayList<>();
        for (String k : order) if (out.size() < max) out.add(first.get(k));
        return out;
    }

    /** Parecido de dos textos por sus parejas de letras. */
    static double dice(String a, String b) {
        if (a.length() < 2 || b.length() < 2) return a.equals(b) ? 1 : 0;
        Map<String, Integer> pairs = new HashMap<>();
        for (int i = 0; i + 1 < a.length(); i++) {
            String p = a.substring(i, i + 2);
            pairs.put(p, pairs.containsKey(p) ? pairs.get(p) + 1 : 1);
        }
        int same = 0;
        for (int i = 0; i + 1 < b.length(); i++) {
            String p = b.substring(i, i + 2);
            Integer left = pairs.get(p);
            if (left != null && left > 0) {
                same++;
                pairs.put(p, left - 1);
            }
        }
        return 2.0 * same / (a.length() + b.length() - 2);
    }
}
