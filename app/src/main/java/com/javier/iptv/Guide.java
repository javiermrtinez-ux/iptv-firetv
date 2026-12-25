package com.javier.iptv;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.io.StringReader;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Lee la guía XMLTV sin cargarla entera en memoria y busca en ella los partidos que se siguen. */
public final class Guide {
    /** Recibe la guía según se lee: primero los canales y después los programas. */
    public interface Sink {
        /** Un canal de la guía que está en la lista, quizá en varias calidades. */
        void channel(String id, String name, List<Channel> mine);

        void programme(Programme p);

        /** La dirección del logo de un canal ya presentado, si la guía lo trae. */
        default void icon(String id, String src) {}
    }

    private Guide() {}

    private static final long HOUR = 3600000L;
    /** Hasta cuándo un partido repetido se toma por el mismo. */
    private static final long AGAIN = 40 * HOUR;
    // "Jornada 17: Newcastle - Manchester City T26/27 · Premier League" o "Premier League T26/27 · Jornada 17: ..."
    private static final Pattern SEASON = Pattern.compile("(.*?) T\\d{1,4}(?:/\\d{2})?(?: E\\d+)?(?: · (.*))?");
    private static final Pattern COMPETITION = Pattern.compile("(\\p{L}.{2,40}?) \\d{2}/\\d{2}\\b.*", Pattern.DOTALL);

    /** "Competición: equipo - equipo", escriba como escriba la guía la jornada y la temporada. */
    static String clean(String title, String detail) {
        String t = title.replaceFirst("^DIRECTO ", "").replace(" @ ", " - ");
        Matcher m = SEASON.matcher(t);
        if (m.matches()) {
            String a = m.group(1), b = m.group(2);
            if (b == null) return a;
            if (Follow.versus(a)) return b + ": " + a.replaceFirst("^[^:]*: ", "");
            if (Follow.versus(b)) return a + ": " + b.replaceFirst("^[^:]*: ", "");
            return title.startsWith("DIRECTO ") ? b + ": " + a : a + ": " + b; // prueba y torneo, o serie y capítulo
        }
        int half = t.indexOf(" · ");
        if (half > 0 && Texts.norm(t.substring(0, half)).endsWith(Texts.norm(t.substring(half)))) return t.substring(0, half);
        Matcher c = COMPETITION.matcher(detail);
        return c.matches() && Follow.versus(t) && !t.contains(":") ? c.group(1) + ": " + t : t;
    }

    /** Tipo para los filtros, a partir de lo que ponga cada guía. */
    static String type(String category) {
        String c = Texts.norm(category);
        String[][] all = {{"Deportes", "deporte sport football futbol baloncesto"}, {"Noticias", "informacion informativo noticia news"},
                {"Infantil", "infantil kids child animacion"}, {"Documentales", "documental cultura"}, {"Series", "serie telenovela"},
                {"Cine", "cine pelicula movie film cortometraje"}};
        for (String[] t : all) for (String w : t[1].split(" ")) if (c.contains(" " + w)) return t[0];
        return "";
    }

    /**
     * Enlaza por tvg-id y, si no, por el nombre del canal. En la guía abierta solo los directos pueden ser
     * partidos, y se incluyen los de canales que no están en la lista. Devuelve los programas de la lista.
     */
    public static int read(InputStream raw, List<Channel> channels, long from, long to, boolean open, Sink sink)
            throws IOException {
        return read(raw, channels, from, to, open, new HashMap<String, String>(), sink);
    }

    /** Lo elegido a mano (canal de la guía y canal de la lista, por su nombre reducido) manda sobre lo automático. */
    public static int read(InputStream raw, List<Channel> channels, long from, long to, boolean open,
            Map<String, String> chosen, Sink sink) throws IOException {
        Map<String, List<Channel>> byId = new HashMap<>(), byName = new HashMap<>();
        for (Channel c : channels) {
            if (!c.guideId.isEmpty()) link(byId, c.guideId.toLowerCase(Locale.ROOT), c);
            String name = Texts.channelKey(c.name);
            if (!name.isEmpty()) link(byName, name, c);
        }
        int[] count = new int[2]; // de la lista, y en total
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT);
        DefaultHandler handler = new DefaultHandler() {
            private final StringBuilder text = new StringBuilder();
            private final Map<String, String> names = new HashMap<>();
            private final Set<String> told = new HashSet<>();
            private final Map<String, String> icons = new HashMap<>();
            private boolean on, searched, listing;
            private String id, category;
            private Programme p;

            @Override
            public void startElement(String u, String l, String q, Attributes a) {
                text.setLength(0);
                if (q.equals("channel")) {
                    id = a.getValue("id");
                    on = listing = id != null;
                    if (on) match(id);
                } else if (q.equals("icon") && listing) {
                    String src = a.getValue("src");
                    if (src != null && (src.startsWith("https://") || src.startsWith("http://"))) icons.put(id, src);
                } else if (q.equals("programme")) {
                    listing = false;
                    if (!searched) search();
                    id = a.getValue("channel");
                    p = new Programme();
                    category = "";
                    p.start = time(a.getValue("start"));
                    p.stop = time(a.getValue("stop"));
                    if (p.stop < p.start) p.stop = p.start + 2 * HOUR;
                    // Lo ya emitido hace falta para no tomar una repetición por el partido
                    on = id != null && (mine() != null || open) && p.start <= to && p.stop >= from - AGAIN;
                }
            }

            private List<Channel> mine() { return byId.get(id.toLowerCase(Locale.ROOT)); }

            @Override
            public void characters(char[] c, int s, int n) {
                if (on) text.append(c, s, n);
            }

            @Override
            public void endElement(String u, String l, String q) {
                if (!on) return;
                String t = text.toString().trim();
                if (q.equals("display-name")) {
                    if (!names.containsKey(id)) names.put(id, t);
                    match(t);
                } else if (q.equals("channel")) {
                    if (mine() != null) channel();
                    on = listing = false;
                } else if (q.equals("title") && p.title.isEmpty()) p.title = t;
                else if (q.equals("sub-title")) p.detail = (t + ". " + p.detail).trim();
                else if (q.equals("desc")) p.detail = (p.detail + " " + (t.length() > 160 ? t.substring(0, 160) : t)).trim();
                else if (q.equals("category") && category.isEmpty()) category = t;
                else if (q.equals("programme")) {
                    programme();
                    on = false;
                }
            }

            private void channel() {
                if (!told.add(id)) return;
                sink.channel(id, name(), mine());
                if (icons.containsKey(id)) sink.icon(id, icons.get(id));
            }

            private String name() {
                String name = names.get(id);
                return (name == null ? id : name).replaceFirst(" (U|F)?HD$", "");
            }

            private void programme() {
                boolean mine = mine() != null;
                p.type = type(category);
                p.live = open ? p.title.startsWith("DIRECTO ") || id.startsWith("DAZN ") && !SEASON.matcher(p.title).matches()
                        : p.type.equals("Deportes") || Follow.versus(p.title) || Follow.versus(p.detail) || Follow.race(p.title);
                boolean filler = Texts.channelKey(p.title).equals(Texts.channelKey(name())); // solo repite el nombre del canal
                if (p.title.isEmpty() || filler || !p.live && (!mine || p.stop < from)) return;
                p.title = clean(p.title, p.detail);
                if (!p.live) p.detail = "";
                p.channel = id;
                p.where = name();
                if (mine) channel(); // hay guías que no presentan sus canales
                sink.programme(p);
                count[1]++;
                if (mine && p.stop >= from) count[0]++;
            }

            private void match(String name) {
                String key = Texts.channelKey(name), mine = chosen.get(key);
                List<Channel> found = byName.get(mine != null ? mine : key);
                if (found == null) return;
                String country = country(name);
                for (Channel c : found) {
                    if (mine != null || country.equals(c.country) || c.country.equals(Texts.OTHER) || country.equals(Texts.OTHER)) {
                        link(byId, id.toLowerCase(Locale.ROOT), c);
                    }
                }
            }

            private String country(String name) {
                String country = Texts.country(name);
                return open && country.equals(Texts.OTHER) ? "España" : country;
            }

            /** Acabada la lista de canales de la guía, segunda búsqueda para los que no han coincidido. */
            private void search() {
                searched = true;
                Map<String, String> alone = new HashMap<>();
                Set<Channel> linked = new HashSet<>();
                for (Map.Entry<String, String> e : names.entrySet()) {
                    List<Channel> found = byId.get(e.getKey().toLowerCase(Locale.ROOT));
                    if (found != null) linked.addAll(found);
                    else if (!chosen.containsKey(Texts.channelKey(e.getValue()))) {
                        alone.put(e.getKey(), open && Texts.country(e.getValue()).equals(Texts.OTHER) ? "ES: " + e.getValue() : e.getValue());
                    }
                }
                List<Channel> free = new ArrayList<>();
                for (Channel c : channels) if (!linked.contains(c)) free.add(c);
                for (Map.Entry<String, List<Channel>> e : Finder.loose(alone, free).entrySet()) {
                    for (Channel c : e.getValue()) link(byId, e.getKey().toLowerCase(Locale.ROOT), c);
                }
            }

            private long time(String s) {
                if (s == null) return 0;
                try {
                    return format.parse(s.trim().length() <= 14 ? s.trim() + " +0000" : s.trim()).getTime();
                } catch (ParseException e) {
                    return 0;
                }
            }

            @Override
            public InputSource resolveEntity(String p, String s) {
                return new InputSource(new StringReader("")); // nunca abre direcciones externas
            }
        };
        PushbackInputStream in = new PushbackInputStream(raw, 2);
        int a = in.read(), b = in.read();
        if (b >= 0) in.unread(b);
        if (a >= 0) in.unread(a);
        try {
            SAXParserFactory.newInstance().newSAXParser()
                    .parse(a == 0x1f && b == 0x8b ? new GZIPInputStream(in) : in, handler);
        } catch (SAXException e) {
            // Guías mal formadas: se aprovecha lo leído hasta el error
            if (count[1] == 0) throw new IOException("Guía no válida");
        } catch (javax.xml.parsers.ParserConfigurationException e) {
            throw new IOException("Guía no válida");
        }
        return count[0];
    }

    /** De los programas que pueden serlo, los partidos de lo que se sigue, por orden y sin repeticiones. */
    public static List<Match> matches(List<Programme> live, Map<String, List<Channel>> links, List<Follow> follows, long from) {
        List<Match> all = new ArrayList<>();
        for (Programme p : live) {
            for (Follow f : follows) {
                if (!f.matches(p.title, p.detail)) continue;
                String shown = p.title;
                if (!Follow.versus(p.title) && Follow.versus(p.detail)) {
                    shown = p.title + ": " + p.detail.replaceAll("(?i)\\b(vs?)\\.", "$1").split("\\. |\n")[0];
                }
                Match m = new Match(p.start, p.stop, shown, f.name);
                m.where = p.where;
                List<Channel> on = links.get(p.channel);
                if (on != null) m.channels.addAll(on);
                all.add(m);
                break;
            }
        }
        return merge(all, from);
    }

    private static void link(Map<String, List<Channel>> map, String key, Channel c) {
        List<Channel> l = map.get(key);
        if (l == null) map.put(key, l = new ArrayList<>());
        if (!l.contains(c)) l.add(c);
    }

    /** Junta los canales que dan el mismo partido y quita las repeticiones de las horas siguientes. */
    private static List<Match> merge(List<Match> all, long from) {
        Collections.sort(all, (x, y) -> x.start != y.start ? Long.compare(x.start, y.start) : x.title.compareTo(y.title));
        List<Match> kept = new ArrayList<>(), out = new ArrayList<>();
        for (Match m : all) {
            Match first = null;
            for (Match k : kept) {
                long later = m.start - k.start;
                if (later < (Follow.versus(m.title) ? AGAIN : 1) && Teams.same(k.title, m.title)) first = k;
            }
            if (first == null) kept.add(m);
            else if (m.start - first.start <= HOUR) {
                if (m.channels.isEmpty()) continue;
                boolean other = false;
                for (Channel c : m.channels) other |= !first.channels.contains(c) && first.channels.add(c);
                if (first.where.isEmpty() || first.channels.size() == m.channels.size()) first.where = m.where;
                else if (other) first.more++;
            }
        }
        for (Match m : kept) if (m.stop >= from) out.add(m);
        return out;
    }
}
