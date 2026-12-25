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
import java.util.zip.GZIPInputStream;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Lee la guía XMLTV sin cargarla entera en memoria y guarda solo los partidos que se siguen. */
public final class Guide {
    private Guide() {}

    public static List<Match> find(InputStream raw, List<Channel> channels, List<Follow> follows,
            long from, long to) throws IOException {
        return find(raw, channels, follows, from, to, new long[2]);
    }

    /** Deja en seen cuántos programas trae la guía para esos canales, sean o no partidos, y hasta cuándo llega. */
    static List<Match> find(InputStream raw, List<Channel> channels, List<Follow> follows,
            long from, long to, long[] seen) throws IOException {
        Map<String, List<Channel>> byId = new HashMap<>();
        for (Channel c : channels) {
            if (c.guideId.isEmpty()) continue;
            String id = c.guideId.toLowerCase(Locale.ROOT);
            List<Channel> l = byId.get(id);
            if (l == null) byId.put(id, l = new ArrayList<>());
            l.add(c);
        }
        Map<String, Match> found = new HashMap<>();
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT);
        DefaultHandler handler = new DefaultHandler() {
            private final StringBuilder text = new StringBuilder();
            private List<Channel> on;
            private long start, stop;
            private String title, detail;

            @Override
            public void startElement(String u, String l, String q, Attributes a) {
                text.setLength(0);
                if (!q.equals("programme")) return;
                String id = a.getValue("channel");
                on = id == null ? null : byId.get(id.toLowerCase(Locale.ROOT));
                title = detail = "";
                if (on == null) return;
                start = time(a.getValue("start"));
                stop = time(a.getValue("stop"));
                if (stop < start) stop = start + 7200000;
                if (start > to || stop < from) on = null;
                else {
                    seen[0]++;
                    seen[1] = Math.max(seen[1], start);
                }
            }

            @Override
            public void characters(char[] c, int s, int n) {
                if (on != null) text.append(c, s, n);
            }

            @Override
            public void endElement(String u, String l, String q) {
                if (on == null) return;
                String t = text.toString().trim();
                if (q.equals("title") && title.isEmpty()) title = t;
                else if (q.equals("sub-title")) detail = (t + ". " + detail).trim();
                else if (q.equals("desc")) detail = (detail + " " + (t.length() > 160 ? t.substring(0, 160) : t)).trim();
                else if (q.equals("programme")) {
                    for (Follow f : follows) {
                        if (f.matches(title, detail)) {
                            add(f);
                            break;
                        }
                    }
                    on = null;
                }
            }

            private void add(Follow f) {
                String shown = title, d = detail.replaceAll("(?i)\\b(vs?)\\.", "$1");
                if (!Follow.versus(title) && Follow.versus(detail)) {
                    shown = title + ": " + d.split("\\. |\n")[0];
                }
                Match m = new Match(start, stop, shown, f.name);
                Match old = found.get(m.key());
                if (old == null) found.put(m.key(), old = m);
                for (Channel c : on) if (!old.channels.contains(c)) old.channels.add(c);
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
            if (found.isEmpty()) throw new IOException("Guía no válida");
        } catch (javax.xml.parsers.ParserConfigurationException e) {
            throw new IOException("Guía no válida");
        }
        List<Match> out = new ArrayList<>(found.values());
        Collections.sort(out, (x, y) -> x.start != y.start ? Long.compare(x.start, y.start) : x.title.compareTo(y.title));
        return out;
    }
}
