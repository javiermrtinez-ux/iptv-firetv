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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Lee la guía XMLTV sin cargarla entera en memoria y guarda solo los partidos que se siguen. */
public final class Guide {
    private Guide() {}

    private static final long HOUR = 3600000L;
    // "Jornada 17: Newcastle - Manchester City T26/27 · Premier League" o "Premier League T26/27 · Jornada 17: ..."
    private static final Pattern SEASON = Pattern.compile("(.*?) T\\d{2,4}(?:/\\d{2})?(?: E\\d+)?(?: · (.*))?");
    private static final Pattern COMPETITION = Pattern.compile("(\\p{L}.{2,40}?) \\d{2}/\\d{2}\\b.*", Pattern.DOTALL);

    public static List<Match> find(InputStream raw, List<Channel> channels, List<Follow> follows,
            long from, long to) throws IOException {
        return find(raw, channels, follows, from, to, new long[2], false);
    }

    /** "Competición: equipo - equipo", escriba como escriba la guía la jornada y la temporada. */
    static String clean(String title, String detail) {
        String t = title.replaceFirst("^DIRECTO ", "").replace(" @ ", " - ");
        Matcher m = SEASON.matcher(t);
        if (m.matches()) {
            String a = m.group(1), b = m.group(2);
            if (b == null) return a;
            if (Follow.versus(a)) return b + ": " + a.replaceFirst("^[^:]*: ", "");
            return Follow.versus(b) ? a + ": " + b.replaceFirst("^[^:]*: ", "") : b + ": " + a;
        }
        Matcher c = COMPETITION.matcher(detail);
        return c.matches() && Follow.versus(t) && !t.contains(":") ? c.group(1) + ": " + t : t;
    }

    /**
     * Enlaza por tvg-id y, si no, por el nombre del canal. Deja en seen cuántos programas trae la guía para
     * esos canales, sean o no partidos, y hasta cuándo llega. En la guía abierta solo valen los directos, y
     * se incluyen los partidos de canales que no están en la lista.
     */
    static List<Match> find(InputStream raw, List<Channel> channels, List<Follow> follows,
            long from, long to, long[] seen, boolean open) throws IOException {
        Map<String, List<Channel>> byId = new HashMap<>(), byName = new HashMap<>();
        for (Channel c : channels) {
            if (!c.guideId.isEmpty()) link(byId, c.guideId.toLowerCase(Locale.ROOT), c);
            String name = Texts.channelKey(c.name);
            if (!name.isEmpty()) link(byName, name, c);
        }
        List<Match> all = new ArrayList<>();
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT);
        DefaultHandler handler = new DefaultHandler() {
            private final StringBuilder text = new StringBuilder();
            private boolean on;
            private String id, title, detail;
            private long start, stop;
            private final Map<String, String> names = new HashMap<>();

            @Override
            public void startElement(String u, String l, String q, Attributes a) {
                text.setLength(0);
                if (q.equals("channel")) {
                    id = a.getValue("id");
                    on = id != null;
                    if (on) name(id);
                } else if (q.equals("programme")) {
                    id = a.getValue("channel");
                    title = detail = "";
                    start = time(a.getValue("start"));
                    stop = time(a.getValue("stop"));
                    if (stop < start) stop = start + 2 * HOUR;
                    boolean mine = id != null && byId.containsKey(id.toLowerCase(Locale.ROOT));
                    // Lo ya emitido hace falta para no tomar una repetición por el partido
                    on = id != null && (mine || open) && start <= to && stop >= from - 40 * HOUR;
                    if (on && mine && stop >= from) {
                        seen[0]++;
                        seen[1] = Math.max(seen[1], start);
                    }
                }
            }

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
                    name(t);
                }
                else if (q.equals("title") && title.isEmpty()) title = t;
                else if (q.equals("sub-title")) detail = (t + ". " + detail).trim();
                else if (q.equals("desc")) detail = (detail + " " + (t.length() > 160 ? t.substring(0, 160) : t)).trim();
                else if (q.equals("programme")) {
                    boolean live = title.startsWith("DIRECTO ") || id.startsWith("DAZN ") && !SEASON.matcher(title).matches();
                    if (live || !open) {
                        title = clean(title, detail);
                        for (Follow f : follows) {
                            if (f.matches(title, detail)) {
                                add(f);
                                break;
                            }
                        }
                    }
                    on = false;
                } else if (q.equals("channel")) on = false;
            }

            private void name(String name) {
                List<Channel> found = byName.get(Texts.channelKey(name));
                if (found == null) return;
                String country = Texts.country(name);
                if (open && country.equals(Texts.OTHER)) country = "España";
                for (Channel c : found) {
                    if (country.equals(c.country) || c.country.equals(Texts.OTHER) || country.equals(Texts.OTHER)) {
                        link(byId, id.toLowerCase(Locale.ROOT), c);
                    }
                }
            }

            private void add(Follow f) {
                String shown = title, d = detail.replaceAll("(?i)\\b(vs?)\\.", "$1");
                if (!Follow.versus(title) && Follow.versus(detail)) {
                    shown = title + ": " + d.split("\\. |\n")[0];
                }
                Match m = new Match(start, stop, shown, f.name);
                String shownOn = names.get(id);
                m.where = (shownOn == null ? id : shownOn).replaceFirst(" (U|F)?HD$", "");
                List<Channel> on = byId.get(id.toLowerCase(Locale.ROOT));
                if (on != null) m.channels.addAll(on);
                all.add(m);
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
            if (all.isEmpty()) throw new IOException("Guía no válida");
        } catch (javax.xml.parsers.ParserConfigurationException e) {
            throw new IOException("Guía no válida");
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
                if (later < (Follow.versus(m.title) ? 40 * HOUR : 1) && Teams.same(k.title, m.title)) first = k;
            }
            if (first == null) kept.add(m);
            else if (m.start - first.start <= HOUR) {
                for (Channel c : m.channels) if (!first.channels.contains(c)) first.channels.add(c);
            }
        }
        for (Match m : kept) if (m.stop >= from) out.add(m);
        return out;
    }
}
