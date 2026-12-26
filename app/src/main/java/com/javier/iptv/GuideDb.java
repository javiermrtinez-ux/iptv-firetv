package com.javier.iptv;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/**
 * Programación guardada en el dispositivo, para consultarla sin tenerla entera en memoria. Hay dos: la de España,
 * que se renueva sola una vez al día y es donde se busca lo que se sigue, y la del país que se pida en la guía.
 */
final class GuideDb extends SQLiteOpenHelper {
    private static final String COLUMNS = "p.channel, p.start, p.stop, p.title, p.type, p.place";
    private static GuideDb home, other;

    private GuideDb(Context c, String file) {
        super(c, file, null, 1);
        setWriteAheadLoggingEnabled(true); // se puede leer mientras se guarda la nueva
    }

    /** La de España. */
    static synchronized GuideDb get(Context c) {
        if (home == null) home = new GuideDb(c.getApplicationContext(), "guia.db");
        return home;
    }

    /** La de otro país, que solo se descarga cuando se pide. */
    static synchronized GuideDb other(Context c) {
        if (other == null) other = new GuideDb(c.getApplicationContext(), "guia-pais.db");
        return other;
    }

    /** Los canales de la lista que dan un canal de una u otra guía, para los avisos de la campana. */
    static List<Channel> anyLinks(Context c, String channel) {
        List<Channel> found = get(c).links(channel);
        return found.isEmpty() ? other(c).links(channel) : found;
    }

    /** Los logos llegaron después: su tabla se añade a las bases que ya había. */
    @Override
    public void onOpen(SQLiteDatabase db) {
        if (!db.isReadOnly()) db.execSQL("CREATE TABLE IF NOT EXISTS icon (channel TEXT PRIMARY KEY, src TEXT)");
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE channel (id TEXT PRIMARY KEY, name TEXT, place INTEGER)");
        db.execSQL("CREATE TABLE link (channel TEXT, name TEXT, category TEXT, url TEXT)");
        db.execSQL("CREATE TABLE programme (channel TEXT, start INTEGER, stop INTEGER, title TEXT, detail TEXT, type TEXT,"
                + " live INTEGER, place TEXT, search TEXT)");
        db.execSQL("CREATE INDEX by_channel ON programme (channel, start)");
        db.execSQL("CREATE INDEX by_start ON programme (start)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int from, int to) {}

    /** Cambia toda la programación por la que se lee. Si no trae nada de la lista, se queda la anterior. */
    int replace(InputStream in, List<Channel> list, long from, long to, boolean open, Map<String, String> chosen) throws IOException {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            for (String t : new String[] {"channel", "link", "programme", "icon"}) db.delete(t, null, null);
            SQLiteStatement channel = db.compileStatement("INSERT OR IGNORE INTO channel VALUES (?, ?, ?)");
            SQLiteStatement link = db.compileStatement("INSERT INTO link VALUES (?, ?, ?, ?)");
            SQLiteStatement programme = db.compileStatement("INSERT INTO programme VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
            SQLiteStatement icon = db.compileStatement("INSERT OR REPLACE INTO icon VALUES (?, ?)");
            int count = Guide.read(in, list, from, to, open, chosen, new Guide.Sink() {
                private int place;

                @Override
                public void channel(String id, String name, List<Channel> mine) {
                    channel.bindString(1, id);
                    channel.bindString(2, name);
                    channel.bindLong(3, place++);
                    channel.executeInsert();
                    for (Channel c : mine) {
                        link.bindString(1, id);
                        link.bindString(2, c.name);
                        link.bindString(3, c.group);
                        link.bindString(4, c.url);
                        link.executeInsert();
                    }
                }

                @Override
                public void icon(String id, String src) {
                    icon.bindString(1, id);
                    icon.bindString(2, src);
                    icon.executeInsert();
                }

                @Override
                public void programme(Programme p) {
                    // Con un canal en pantalla la descarga espera: en un Fire TV le quita fluidez a la imagen
                    while (PlayerActivity.showing) SystemClock.sleep(300);
                    programme.bindString(1, p.channel);
                    programme.bindLong(2, p.start);
                    programme.bindLong(3, p.stop);
                    programme.bindString(4, p.title);
                    programme.bindString(5, p.detail);
                    programme.bindString(6, p.type);
                    programme.bindLong(7, p.live ? 1 : 0);
                    programme.bindString(8, p.where);
                    programme.bindString(9, Texts.norm(p.title + " " + p.where));
                    programme.executeInsert();
                }
            });
            // Si la guía trae dos veces el mismo canal de la lista, en la parrilla se queda el que tiene más programación
            Set<String> seen = new HashSet<>();
            try (Cursor c = db.rawQuery("SELECT l.channel, (SELECT COUNT(*) FROM programme p WHERE p.channel = l.channel) n,"
                    + " (SELECT GROUP_CONCAT(url, ' ') FROM (SELECT url FROM link x WHERE x.channel = l.channel ORDER BY url))"
                    + " FROM link l GROUP BY l.channel ORDER BY n DESC, l.channel", null)) {
                while (c.moveToNext()) if (!seen.add(c.getString(2))) db.delete("channel", "id = ?", new String[] {c.getString(0)});
            }
            if (count > 0) db.setTransactionSuccessful();
            return count;
        } finally {
            db.endTransaction();
        }
    }

    /** Enlaza a mano un canal de la guía, por el nombre con que sale en los partidos, con canales de la lista. */
    void link(String where, List<Channel> channels) {
        SQLiteDatabase db = getWritableDatabase();
        List<String> ids = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT DISTINCT channel FROM programme WHERE place = ?", new String[] {where})) {
            while (c.moveToNext()) ids.add(c.getString(0));
        }
        db.beginTransactionNonExclusive();
        try {
            for (String id : ids) {
                db.delete("link", "channel = ?", new String[] {id});
                for (Channel c : channels) {
                    db.execSQL("INSERT INTO link VALUES (?, ?, ?, ?)", new Object[] {id, c.name, c.group, c.url});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Las direcciones de los canales llevan la contraseña: no se quedan si se quita la lista. */
    void clear() {
        for (String t : new String[] {"channel", "link", "programme"}) getWritableDatabase().delete(t, null, null);
    }

    /** El logo que la guía tiene para cada canal de la lista, por la dirección del canal. */
    Map<String, String> icons() {
        Map<String, String> out = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT l.url, i.src FROM link l JOIN icon i ON i.channel = l.channel", null)) {
            while (c.moveToNext()) out.put(c.getString(0), c.getString(1));
        }
        return out;
    }

    /** Lo que queda por acabar en un canal de la lista, por su dirección y en orden; vacío si la guía no lo tiene. */
    List<Programme> around(String url) {
        List<Programme> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT p.start, p.stop, p.title FROM link l JOIN programme p ON p.channel = l.channel"
                + " WHERE l.url = ? AND p.stop > ? ORDER BY p.start LIMIT 4", new String[] {url, String.valueOf(System.currentTimeMillis())})) {
            while (c.moveToNext()) {
                Programme p = new Programme();
                p.start = c.getLong(0);
                p.stop = c.getLong(1);
                p.title = c.getString(2);
                out.add(p);
            }
        } catch (RuntimeException e) {
            // La guía se está renovando: sin programa
        }
        return out;
    }

    /**
     * Lo que echa ahora cada canal de la lista, por su dirección. Si dos programas se pisan vale el último que
     * empieza, como en la guía. No mira más de doce horas atrás, para no recorrer todo lo ya emitido.
     */
    Map<String, Programme> now() {
        Map<String, Programme> out = new HashMap<>();
        long time = System.currentTimeMillis();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT l.url, p.start, p.stop, p.title, p.live FROM programme p JOIN link l ON l.channel = p.channel"
                + " WHERE p.start <= ? AND p.start > ? AND p.stop > ? ORDER BY p.start",
                new String[] {String.valueOf(time), String.valueOf(time - 12 * 3600000L), String.valueOf(time)})) {
            while (c.moveToNext()) {
                Programme p = new Programme();
                p.start = c.getLong(1);
                p.stop = c.getLong(2);
                p.title = c.getString(3);
                p.live = c.getInt(4) == 1;
                out.put(c.getString(0), p);
            }
        } catch (RuntimeException e) {
            // La guía se está renovando: sin programa
        }
        return out;
    }

    /** Los canales de la lista que corresponden a cada canal de la guía. */
    Map<String, List<Channel>> links() {
        Map<String, List<Channel>> out = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT channel, name, category, url FROM link ORDER BY rowid", null)) {
            while (c.moveToNext()) {
                List<Channel> l = out.get(c.getString(0));
                if (l == null) out.put(c.getString(0), l = new ArrayList<>());
                l.add(new Channel(c.getString(1), c.getString(2), c.getString(3), "", ""));
            }
        }
        return out;
    }

    /** Los canales de la lista que dan un canal de la guía. */
    List<Channel> links(String channel) {
        List<Channel> out = links().get(channel);
        return out == null ? new ArrayList<Channel>() : out;
    }

    /** Lo que puede ser un partido, también en canales que no están en la lista. */
    List<Programme> live() {
        List<Programme> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLUMNS + ", p.detail FROM programme p WHERE p.live = 1", null)) {
            while (c.moveToNext()) {
                Programme p = programme(c);
                p.detail = c.getString(6);
                out.add(p);
            }
        }
        return out;
    }

    /** Qué echa cada canal a una hora, y qué viene después. */
    List<Programme> at(long time, String type, String query) {
        String t = String.valueOf(time);
        List<Programme> out = select(", (SELECT n.start || ' ' || n.title FROM programme n WHERE n.channel = p.channel"
                + " AND n.start >= p.stop ORDER BY n.start LIMIT 1)", "p.start <= " + t + " AND p.stop > " + t, "h.place", type, query);
        // Si dos se pisan, vale el último que empieza
        List<Programme> one = new ArrayList<>();
        for (Programme p : out) {
            int last = one.size() - 1;
            if (last >= 0 && one.get(last).channel.equals(p.channel)) {
                if (p.start > one.get(last).start) one.set(last, p);
            } else {
                one.add(p);
            }
        }
        return one;
    }

    /** Lo que empieza entre dos horas, por orden de comienzo. */
    List<Programme> between(long from, long to, String type, String query) {
        return select("", "p.start >= " + from + " AND p.start < " + to, "p.start, h.place", type, query);
    }

    /** Para la parrilla: todo lo que se emite entre dos horas, canal por canal. */
    List<Programme> grid(long from, long to) {
        return select("", "p.start < " + to + " AND p.stop > " + from, "h.place, p.start", "", "");
    }

    private List<Programme> select(String extra, String when, String order, String type, String query) {
        List<String> args = new ArrayList<>();
        String where = when;
        if (!type.isEmpty()) {
            where += " AND p.type = ?";
            args.add(type);
        }
        String q = Texts.norm(query).trim();
        if (!q.isEmpty()) { // norm no deja comodines de LIKE
            where += " AND p.search LIKE ?";
            args.add("%" + q + "%");
        }
        List<Programme> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLUMNS + extra + " FROM programme p JOIN channel h ON h.id = p.channel"
                + " WHERE " + where + " ORDER BY " + order + " LIMIT 20000", args.toArray(new String[0]))) {
            while (c.moveToNext()) {
                Programme p = programme(c);
                if (!extra.isEmpty() && c.getString(6) != null) {
                    String[] next = c.getString(6).split(" ", 2);
                    p.nextStart = Long.parseLong(next[0]);
                    p.next = next[1];
                }
                out.add(p);
            }
        }
        return out;
    }

    private static Programme programme(Cursor c) {
        Programme p = new Programme();
        p.channel = c.getString(0);
        p.start = c.getLong(1);
        p.stop = c.getLong(2);
        p.title = c.getString(3);
        p.type = c.getString(4);
        p.where = c.getString(5);
        return p;
    }
}
