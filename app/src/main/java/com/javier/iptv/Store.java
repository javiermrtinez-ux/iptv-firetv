package com.javier.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Dirección de la lista, favoritos y copia local. Todo queda en el almacenamiento privado de la app. */
final class Store {
    static final String USER_AGENT = "MiIPTV/0.1";
    /** Canales que se están viendo, para cambiar de canal desde el reproductor. */
    static List<Channel> playing = new ArrayList<>();

    private final SharedPreferences prefs;
    private final String openGuide, calendar, ownCalendar;
    private final Context context;
    private static final Object DOWNLOAD = new Object();
    /** La búsqueda de partidos va de una en una: si dos se cruzan, la que empezó antes no pisa a la que ya ve lo recién seguido. */
    private static final Object MATCHES = new Object();
    static final String ALL_COUNTRIES = "Todos los países";
    /** El país cuya guía se guarda sola una vez al día; la de los demás se descarga cuando se pide. */
    static final String HOME = "España";
    /** Algo menos de un día, para que el repaso de cada seis horas no la deje para el siguiente. */
    private static final long DAILY = 20 * Times.HOUR;
    private final File cache;

    Store(Context c) {
        Server.init(c);
        context = c.getApplicationContext();
        openGuide = c.getString(R.string.open_guide);
        calendar = c.getString(R.string.calendar);
        ownCalendar = c.getString(R.string.own_calendar);
        prefs = c.getSharedPreferences("iptv", Context.MODE_PRIVATE);
        // La guía guardada antes de que hubiera logos se da por vieja, para que se baje otra vez con ellos
        if (prefs.getInt("guideVersion", 0) < 1) prefs.edit().putInt("guideVersion", 1).remove("guideTime").remove("otherTime").apply();
        cache = new File(c.getFilesDir(), "canales2.m3u"); // v2: con país y guía
        new File(c.getFilesDir(), "canales.m3u").delete();
    }

    /** Lista asignada por el administrador; vacía si no hay o si el dispositivo no está aprobado. */
    String url() { return approved() ? prefs.getString("url", "") : ""; }

    void setUrl(String url) { prefs.edit().putString("url", url).apply(); }

    /** Versión de la VPN del administrador; vacía si no hay. */
    String vpn() { return prefs.getString("vpn", ""); }

    void setVpn(String version) { prefs.edit().putString("vpn", version).apply(); }

    /** Última versión de la app publicada en el servidor. */
    int latestCode() { return prefs.getInt("appCode", 0); }

    String latestName() { return prefs.getString("appName", ""); }

    String latestSum() { return prefs.getString("appSum", ""); }

    void setLatest(int code, String name, String sum) {
        prefs.edit().putInt("appCode", code).putString("appName", name).putString("appSum", sum).apply();
    }

    int notifiedCode() { return prefs.getInt("appNotified", 0); }

    void setNotifiedCode(int code) { prefs.edit().putInt("appNotified", code).apply(); }

    /** La versión que se está instalando desde la app, para decir al volver que ya está; 0 si ninguna. */
    int updatingTo() { return prefs.getInt("appUpdating", 0); }

    void setUpdatingTo(int code) { prefs.edit().putInt("appUpdating", code).commit(); }

    /** Cómo acabó la última actualización (título y explicación), hasta que se enseña; vacío si no hay nada que decir. */
    String updateResult() { return prefs.getString("appResult", ""); }

    void setUpdateResult(String text) { prefs.edit().putString("appResult", text).commit(); }

    /** Cuándo se mandó a los ajustes a dar el permiso de instalar, para seguir sola al volver; 0 si no. */
    long updateAsked() { return prefs.getLong("appAsked", 0); }

    void setUpdateAsked(long time) { prefs.edit().putLong("appAsked", time).commit(); }

    long updateLater() { return prefs.getLong("appLater", 0); }

    /** El idioma del sonido elegido en el reproductor ("Inglés"), para los canales que lo traigan; vacío si ninguno. */
    String audio() { return prefs.getString("audio", ""); }

    void setAudio(String name) { prefs.edit().putString("audio", name).apply(); }

    /** Los subtítulos elegidos, igual; vacío si no se quieren. */
    String subtitles() { return prefs.getString("subtitles", ""); }

    void setSubtitles(String name) { prefs.edit().putString("subtitles", name).apply(); }

    void setUpdateLater(long time) { prefs.edit().putLong("appLater", time).apply(); }

    boolean approved() { return prefs.getBoolean("approved", false); }

    void setApproved() { prefs.edit().putBoolean("approved", true).apply(); }

    /** Al bloquear o quitar el dispositivo no queda nada de la lista en él. */
    void forgetList() {
        prefs.edit().remove("approved").remove("url").remove("cacheUrl").remove("vpn").remove("matches").remove("matchesTime")
                .remove("listWhen").remove("listFollow").remove("ownWhen").remove("chosen").remove("bells").remove("guideKey").remove("otherKey").remove("start").remove("folder").commit();
        cache.delete();
        GuideDb.get(context).clear();
        GuideDb.other(context).clear();
    }

    String deviceToken() { return prefs.getString("device", ""); }

    void setDeviceToken(String t) { prefs.edit().putString("device", t).commit(); }

    /** Quién pide acceso con este aparato: lo escribe una vez y se olvida al quedar registrado. */
    String requester() { return prefs.getString("requester", ""); }

    void setRequester(String name) { prefs.edit().putString("requester", name).commit(); }

    String adminToken() { return prefs.getString("admin", ""); }

    void setAdminToken(String t) { prefs.edit().putString("admin", t).apply(); }

    Set<String> knownDevices() { return new HashSet<>(prefs.getStringSet("known", new HashSet<String>())); }

    void setKnownDevices(Set<String> ids) { prefs.edit().putStringSet("known", new HashSet<>(ids)).apply(); }

    Set<String> favorites() { return new HashSet<>(prefs.getStringSet("fav", new HashSet<String>())); }

    void setFavorites(Set<String> f) { prefs.edit().putStringSet("fav", new HashSet<>(f)).apply(); }

    /** Las carpetas y los tipos de carpeta (de Folders.KINDS) que salen arriba: las mismas en todos los de la lista. */
    Set<String> starred() { return new HashSet<>(prefs.getStringSet("starred", new HashSet<String>())); }

    /** La marca o la desmarca. Devuelve si queda marcada. */
    synchronized boolean star(String folder) {
        Set<String> all = starred(), pending = starsPending();
        boolean on = all.add(folder);
        if (!on) all.remove(folder);
        pending.remove((on ? "-" : "+") + folder);
        pending.add((on ? "+" : "-") + folder);
        prefs.edit().putStringSet("starred", all).putStringSet("starsPending", pending).apply();
        return on;
    }

    /** Lo marcado ("+carpeta") y desmarcado ("-carpeta") que falta por subir. De entrada, lo de antes de compartirse. */
    synchronized Set<String> starsPending() {
        Set<String> pending = prefs.getStringSet("starsPending", null);
        if (pending != null) return new HashSet<>(pending);
        pending = new HashSet<>();
        for (String s : starred()) pending.add("+" + s);
        return pending;
    }

    /** Si el servidor las guarda por lista; uno sin actualizar no, y se quedan en este aparato. */
    boolean starsShared() { return prefs.getBoolean("starsShared", false); }

    /** Las de la lista según el servidor (null si no las guarda), que ya tiene lo de sent; encima, lo que aún falte por subir. */
    synchronized void setStars(String stars, Set<String> sent) {
        if (stars == null) {
            prefs.edit().putBoolean("starsShared", false).apply();
            return;
        }
        Set<String> all = new HashSet<>(), pending = starsPending();
        for (String s : stars.split("\n")) if (!s.isEmpty()) all.add(s);
        pending.removeAll(sent);
        for (String s : pending) {
            if (s.startsWith("+")) all.add(s.substring(1));
            else all.remove(s.substring(1));
        }
        prefs.edit().putBoolean("starsShared", true).putStringSet("starred", all).putStringSet("starsPending", pending).apply();
    }

    static final String[] PLAYERS = {"normal", "VLC", "VLC por software"};

    /**
     * Con qué reproductor se ven los canales, de PLAYERS. Se elige en cada aparato; mientras no se elija, VLC en la
     * tele (en un Fire TV el normal va a tirones) y el normal en el móvil.
     */
    int player() {
        return Math.max(0, Math.min(PLAYERS.length - 1, prefs.getInt("player", prefs.getInt("playerAuto", Ui.tv(context) ? 1 : 0))));
    }

    /** which: de PLAYERS, o -1 para que el aparato elija solo el que mejor le va. */
    void setPlayer(int which) {
        if (which < 0) prefs.edit().remove("player").apply();
        else prefs.edit().putInt("player", which).apply();
    }

    /** Con qué se abre la app en este aparato: país, carpeta y clave y nombre del canal, vacíos los que no se fijan; null si nada. */
    String[] start() {
        String[] s = prefs.getString("start", "").split("\n", -1);
        return s.length == 4 ? s : null;
    }

    void setStart(String[] start) {
        SharedPreferences.Editor e = prefs.edit().remove("folder"); // hasta la 0.3.124, la última carpeta abierta
        if (start == null) e.remove("start").apply();
        else e.putString("start", start[0] + "\n" + start[1] + "\n" + start[2] + "\n" + start[3]).apply();
    }

    /** Si el reproductor lo ha elegido a mano: entonces no se cambia solo. */
    boolean playerChosen() { return prefs.contains("player"); }

    /** El reproductor al que se cambió solo porque el anterior iba mal, y que ha ido bien en este aparato. */
    void setPlayerAuto(int which) { prefs.edit().putInt("playerAuto", which).apply(); }

    /**
     * Antes el reproductor solo se elegía a mano, y lo elegido eran sobre todo pruebas: una vez, al llegar la elección
     * automática, se vuelve a ella. Quien quiera uno fijo lo elige de nuevo en el menú.
     */
    void playerToAutomatic() {
        if (prefs.getBoolean("playerAutoAsked", false)) return;
        prefs.edit().remove("player").putBoolean("playerAutoAsked", true).apply();
    }

    List<Channel> cached() throws IOException {
        // Si la lista asignada ha cambiado, la copia ya no vale
        if (!cache.exists() || !url().equals(prefs.getString("cacheUrl", ""))) return new ArrayList<>();
        try (Reader r = new InputStreamReader(new FileInputStream(cache), StandardCharsets.UTF_8)) {
            return M3uParser.parse(r);
        }
    }

    String country() { return prefs.getString("country", HOME); }

    void setCountry(String c) { prefs.edit().putString("country", c).apply(); }

    Set<String> follows() { return new HashSet<>(prefs.getStringSet("follow", new HashSet<String>())); }

    /** Cambia lo que se sigue: vale ya en este dispositivo y queda pendiente de subir, para toda su lista. */
    void follow(Set<String> all) {
        prefs.edit().putStringSet("follow", new HashSet<>(all)).putString("listFollow", "").putBoolean("followPending", true)
                .remove("matchesTime").apply();
    }

    boolean followPending() { return prefs.getBoolean("followPending", false); }

    /** El servidor ya lo tiene: desde ahora llega con lo de la lista, como a los demás dispositivos. */
    void followShared(JSONObject alerts) {
        prefs.edit().remove("follow").remove("followPending").apply();
        if (alerts != null) setAlerts(alerts);
    }

    /** El servidor no lo admite (sin actualizar, o el dispositivo sin lista): se queda solo en este y se prueba más tarde. */
    void followRefused() { prefs.edit().remove("followPending").putLong("followRefused", System.currentTimeMillis()).apply(); }

    boolean followLater() { return System.currentTimeMillis() - prefs.getLong("followRefused", 0) < 6 * 3600000L; }

    Set<String> sent() { return new HashSet<>(prefs.getStringSet("sent", new HashSet<String>())); }

    /** Cada aviso enviado empieza por su hora; los de hace días ya no importan. */
    void setSent(Set<String> sent) {
        Set<String> keep = new HashSet<>();
        for (String s : sent) {
            int bar = s.indexOf('|');
            if (bar > 0 && s.substring(0, bar).matches("\\d+")
                    && Long.parseLong(s.substring(0, bar)) > System.currentTimeMillis() - 48 * Times.HOUR) keep.add(s);
        }
        prefs.edit().putStringSet("sent", keep).apply();
    }

    /** 0 si ha cambiado lo que se sigue desde la última búsqueda. */
    long matchesTime() { return prefs.getLong("matchesTime", 0); }

    /** Avisos de este dispositivo: los suyos o, si no ha elegido, los que pone el administrador para toda la lista. */
    void setAlerts(JSONObject alerts) {
        String when = alerts.optString("when"), follow = alerts.optString("follow");
        SharedPreferences.Editor e = prefs.edit().putBoolean("ownWhen", alerts.optBoolean("own"));
        if (!when.equals(alertTimes()) || !follow.equals(prefs.getString("listFollow", ""))) {
            e.putString("listWhen", when).putString("listFollow", follow).remove("matchesTime");
        }
        e.apply();
    }

    /** Si este dispositivo ha elegido cuándo le avisan. */
    boolean ownAlerts() { return prefs.getBoolean("ownWhen", false); }

    /** Minutos antes u hora del mismo día, separados por comas. */
    String alertTimes() { return prefs.getString("listWhen", "1440,10:00,15"); }

    /** Lo que se sigue en este dispositivo y lo que sigue toda la lista. */
    Set<String> allFollows() {
        Set<String> all = follows();
        for (String id : prefs.getString("listFollow", "").split("\n")) if (!id.isEmpty()) all.add(id);
        return all;
    }

    /** Programas sueltos de los que avisar, marcados con la campana. */
    List<Programme> bells() {
        return saved("bells", o -> {
            Programme p = new Programme();
            p.channel = o.getString("channel");
            p.where = o.getString("where");
            p.title = o.getString("title");
            p.start = o.getLong("start");
            p.stop = o.getLong("stop");
            return p.stop > System.currentTimeMillis() ? p : null;
        });
    }

    private interface Item<T> {
        /** null si ya no vale. */
        T read(JSONObject o) throws JSONException;
    }

    /** Una lista guardada como texto. Si algo no se entiende, vacía. */
    private <T> List<T> saved(String name, Item<T> reader) {
        List<T> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(name, "[]"));
            for (int i = 0; i < a.length(); i++) {
                T item = reader.read(a.getJSONObject(i));
                if (item != null) out.add(item);
            }
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    /** Pone o quita la campana. Devuelve si queda puesta. */
    boolean toggleBell(Programme chosen) {
        JSONArray a = new JSONArray();
        boolean was = false;
        List<Programme> all = bells();
        for (Programme p : all) was |= p.key().equals(chosen.key());
        if (!was) all.add(chosen);
        try {
            for (Programme p : all) {
                if (was && p.key().equals(chosen.key())) continue;
                a.put(new JSONObject().put("channel", p.channel).put("where", p.where).put("title", p.title)
                        .put("start", p.start).put("stop", p.stop));
            }
        } catch (JSONException e) {
            return was;
        }
        prefs.edit().putString("bells", a.toString()).apply();
        return !was;
    }

    List<Match> matches() {
        return saved("matches", o -> {
            Match m = new Match(o.getLong("start"), o.getLong("stop"), o.getString("title"), o.getString("follow"));
            m.where = o.optString("where");
            m.more = o.optInt("more");
            JSONArray cs = o.getJSONArray("channels");
            for (int k = 0; k < cs.length(); k++) {
                JSONArray c = cs.getJSONArray(k);
                m.channels.add(new Channel(c.getString(0), c.getString(1), c.getString(2), "", ""));
            }
            return m;
        });
    }

    /** País y lista para los que vale la programación guardada. */
    private boolean home() { return country().equals(HOME); }

    private String guideKey(boolean home) { return (home ? HOME : country()) + "|" + url().hashCode(); }

    /** Si la guardada, la de España o la del país elegido, es de esta lista y este país. */
    private boolean ready(boolean home) { return prefs.getString(home ? "guideKey" : "otherKey", "").equals(guideKey(home)); }

    private boolean old(boolean home) {
        return !ready(home) || System.currentTimeMillis() - prefs.getLong(home ? "guideTime" : "otherTime", 0) > DAILY;
    }

    /** El logo de cada canal de la lista que la guía conoce, por la dirección del canal. */
    Map<String, String> icons() {
        Map<String, String> out = new HashMap<>(GuideDb.other(context).icons());
        out.putAll(GuideDb.get(context).icons());
        return out;
    }

    /** Lo que echa ahora cada canal de la lista, por su dirección, lo tenga la guía de España o la del país elegido. */
    Map<String, Programme> onAir() {
        Map<String, Programme> out = new HashMap<>(GuideDb.other(context).now());
        out.putAll(GuideDb.get(context).now());
        return out;
    }

    /** Lo que queda por acabar en un canal, lo tenga la guía de España o la del país elegido. */
    List<Programme> around(String url) {
        List<Programme> found = GuideDb.get(context).around(url);
        return found.isEmpty() ? GuideDb.other(context).around(url) : found;
    }

    /** La guía que se enseña: la de España o la del país elegido. */
    GuideDb guide() { return home() ? GuideDb.get(context) : GuideDb.other(context); }

    boolean guideReady() { return ready(home()); }

    /** Si al abrir la guía hay algo que descargar. */
    boolean guideOld() { return homeGuideOld() || !home() && old(false); }

    /** Si la de España, que es la que se renueva sola, ya tiene un día. Con otro país solo hace falta si se sigue algo. */
    boolean homeGuideOld() { return old(true) && (home() || !allFollows().isEmpty()); }

    /**
     * Renueva la guía de España si ya tiene un día y vuelve a buscar en ella lo que se sigue. Con "shown", que es
     * cuando se abre la guía, descarga también la del país elegido. Con "now", aunque no haya pasado el día.
     */
    void refreshMatches(boolean shown, boolean now) throws IOException {
        synchronized (DOWNLOAD) {
            boolean also = shown && !home() && (now || old(false));
            try {
                if (now ? home() || !allFollows().isEmpty() : homeGuideOld()) downloadGuide(true);
            } catch (IOException e) {
                if (!also) throw e; // una lista sin canales de España: vale con la del país elegido
            }
            if (also) downloadGuide(false);
        }
        try {
            downloadCalendar();
        } catch (IOException e) {
            // Vale el de ayer: las jornadas no cambian tanto
        }
        findMatches();
    }

    private File calendarFile(String league) { return new File(context.getFilesDir(), "calendario-" + league + ".json"); }

    /** Una vez al día, y solo si se sigue fútbol. */
    private void downloadCalendar() throws IOException {
        boolean football = false;
        for (Follow f : Follow.selected(allFollows())) football |= f.sport.startsWith("Fútbol") || f.sport.equals(Follow.CUSTOM);
        long now = System.currentTimeMillis();
        // "calendarTime2": al añadir la Champions, para que se baje sin esperar al día siguiente
        if (!football || calendar.isEmpty() || now - prefs.getLong("calendarTime2", 0) < 24 * Times.HOUR) return;
        for (String[] league : Fixtures.LEAGUES) {
            File tmp = new File(context.getFilesDir(), "calendario.tmp");
            String from = league.length > 3 ? ownCalendar : calendar;
            try (Remote r = open(from + Fixtures.season(now) + "/" + league[0] + ".json"); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[16384];
                int n, total = 0;
                while ((n = r.in.read(buffer)) > 0 && (total += n) < 3000000) out.write(buffer, 0, n);
            } catch (UserError e) {
                continue; // esa liga no está esta temporada
            }
            if (!replace(tmp, calendarFile(league[0]))) tmp.delete();
        }
        prefs.edit().putLong("calendarTime2", now).apply();
    }

    /** Próximas jornadas de lo que se sigue que la guía todavía no trae. */
    List<Match> fixtures() {
        return saved("fixtures", o -> {
            Match m = new Match(o.getLong("start"), o.getLong("stop"), o.getString("title"), o.getString("follow"));
            m.note = o.getString("note");
            m.rough = o.getBoolean("rough");
            m.games = o.optString("games");
            return m.stop > System.currentTimeMillis() ? m : null;
        });
    }

    private void saveFixtures(List<Follow> follows, List<Match> known) throws IOException {
        Map<String, String> files = new HashMap<>();
        for (String[] league : Fixtures.LEAGUES) {
            File f = calendarFile(league[0]);
            if (!f.exists()) continue;
            byte[] all = new byte[(int) f.length()];
            try (java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(f))) {
                in.readFully(all);
            }
            files.put(league[0], new String(all, StandardCharsets.UTF_8));
        }
        JSONArray a = new JSONArray();
        try {
            for (Match m : Fixtures.upcoming(files, follows, known, System.currentTimeMillis())) {
                a.put(new JSONObject().put("start", m.start).put("stop", m.stop).put("title", m.title).put("follow", m.follow)
                        .put("note", m.note).put("rough", m.rough).put("games", m.games));
            }
        } catch (JSONException e) {
            throw new IOException("JSON");
        }
        prefs.edit().putString("fixtures", a.toString()).apply();
    }

    private void findMatches() throws IOException {
        synchronized (MATCHES) {
            List<Match> found = Collections.emptyList();
            List<Follow> follows = Follow.selected(allFollows());
            if (!follows.isEmpty()) {
                GuideDb db = ready(true) ? GuideDb.get(context) : guide();
                found = Guide.matches(db.live(), db.links(), follows, System.currentTimeMillis());
            }
            saveFixtures(follows, found);
            saveMatches(found);
        }
    }

    /** Canales de la guía enlazados a mano con uno de la lista, los dos por su nombre reducido. */
    Map<String, String> chosen() {
        Map<String, String> out = new HashMap<>();
        try {
            JSONObject o = new JSONObject(prefs.getString("chosen", "{}"));
            for (java.util.Iterator<String> i = o.keys(); i.hasNext();) {
                String k = i.next();
                out.put(k, o.getString(k));
            }
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    /**
     * Escribe "nombre, tabulador, grupo" de cada canal, sin repetir y nunca la dirección, que lleva usuario y contraseña.
     * Primero los del país elegido; del resto, hasta un tope para que el archivo se pueda enviar.
     */
    int writeNames(File to) throws IOException {
        List<Channel> all = cached();
        java.util.LinkedHashSet<String> lines = new java.util.LinkedHashSet<>();
        for (Channel c : mine()) lines.add(nameLine(c));
        for (Channel c : all) {
            if (lines.size() >= 30000) break;
            lines.add(nameLine(c));
        }
        try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(to), StandardCharsets.UTF_8)) {
            for (String line : lines) w.write(line + "\n");
        }
        return lines.size();
    }

    private static String nameLine(Channel c) {
        return (c.name + "\t" + c.group).replace('\n', ' ').replace('\r', ' ');
    }

    /** Canales del país elegido, que son los que se buscan en la guía. */
    List<Channel> mine() throws IOException { return channels(country()); }

    private List<Channel> channels(String country) throws IOException {
        List<Channel> mine = new ArrayList<>();
        boolean all = country.equals(ALL_COUNTRIES);
        for (Channel c : cached()) if (all || c.country.equals(country)) mine.add(c);
        return mine;
    }

    /**
     * El canal de la guía "where" es este de la lista, con todas sus calidades. Vale desde ya para los partidos
     * y se recuerda; su programación completa llega con la siguiente descarga de la guía.
     */
    void choose(String where, Channel channel) throws IOException {
        String key = Texts.channelKey(channel.name);
        List<Channel> same = new ArrayList<>();
        for (Channel c : mine()) if (Texts.channelKey(c.name).equals(key)) same.add(c);
        if (same.isEmpty()) same.add(channel);
        Map<String, String> all = chosen();
        all.put(Texts.channelKey(where), key);
        synchronized (DOWNLOAD) {
            GuideDb.get(context).link(where, same);
            prefs.edit().putString("chosen", new JSONObject(all).toString()).remove("guideTime").commit();
        }
        findMatches();
    }

    /** Para España, la guía abierta; si no reconoce ningún canal o es otro país, la del proveedor. */
    private void downloadGuide(boolean home) throws IOException {
        String country = home ? HOME : country();
        List<Channel> mine = channels(country);
        boolean all = country.equals(ALL_COUNTRIES);
        if (mine.isEmpty()) throw new UserError("Primero hay que cargar la lista de canales");
        String key = guideKey(home);
        GuideDb db = home ? GuideDb.get(context) : GuideDb.other(context);
        IOException problem = null;
        for (boolean open : new boolean[] {true, false}) {
            String address = open ? openGuide : M3uParser.guideUrl(url());
            if (address.isEmpty() || open && !all && !home) continue;
            long now = System.currentTimeMillis();
            // Primero se baja entera y luego se lee del aparato: guardarla se para mientras hay un canal en pantalla,
            // y con la conexión abierta todo ese rato el servidor la cortaba y la guía se quedaba sin renovar
            File whole = new File(context.getCacheDir(), "guia.tmp");
            try {
                try (Remote r = open(address); FileOutputStream out = new FileOutputStream(whole)) {
                    byte[] buffer = new byte[65536];
                    long total = 0;
                    for (int n; (n = r.in.read(buffer)) > 0; out.write(buffer, 0, n)) {
                        if ((total += n) > 200L << 20) throw new UserError("La guía es demasiado grande para este dispositivo");
                    }
                }
                int found;
                try (InputStream in = new java.io.BufferedInputStream(new FileInputStream(whole), 65536)) {
                    found = db.replace(in, mine, now, now + 14 * 24 * 3600000L, open, chosen());
                }
                if (found == 0) continue;
                prefs.edit().putString(home ? "guideKey" : "otherKey", key).putLong(home ? "guideTime" : "otherTime", now).apply();
                return;
            } catch (IOException e) {
                problem = e;
            } finally {
                whole.delete();
            }
        }
        if (problem != null) throw problem;
        throw new UserError("No encuentro los canales de tu lista en ninguna guía");
    }

    private void saveMatches(List<Match> found) throws IOException {
        JSONArray a = new JSONArray();
        try {
            for (Match m : found) {
                JSONArray cs = new JSONArray();
                for (Channel c : m.channels) {
                    if (cs.length() < 12) cs.put(new JSONArray().put(c.name).put(c.group).put(c.url));
                }
                a.put(new JSONObject().put("start", m.start).put("stop", m.stop).put("title", m.title)
                        .put("follow", m.follow).put("channels", cs).put("where", m.where).put("more", m.more));
            }
        } catch (JSONException e) {
            throw new IOException("JSON");
        }
        prefs.edit().putString("matches", a.toString()).putLong("matchesTime", System.currentTimeMillis()).apply();
    }

    /** Respuesta abierta; al cerrarla se corta la conexión. */
    private static final class Remote implements java.io.Closeable {
        final HttpURLConnection connection;
        final InputStream in;

        Remote(HttpURLConnection connection, InputStream in) {
            this.connection = connection;
            this.in = in;
        }

        @Override
        public void close() { connection.disconnect(); }
    }

    List<Channel> download(String address) throws IOException {
        List<Channel> list;
        try (Remote r = open(address)) {
            list = M3uParser.parse(new InputStreamReader(r.in, StandardCharsets.UTF_8));
        }
        if (list.isEmpty()) throw new UserError("La lista no contiene canales en directo");
        save(list);
        prefs.edit().putString("cacheUrl", address).apply();
        return list;
    }

    /** Los mensajes de error nunca incluyen la dirección, porque lleva la contraseña. */
    private Remote open(String address) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            boolean ok = false;
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setRequestProperty("User-Agent", USER_AGENT);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    url = new URL(url, c.getHeaderField("Location"));
                    continue;
                }
                if (code != 200) {
                    throw new UserError(code == 401 || code == 403
                            ? "El servidor rechaza el acceso (error " + code + "). Revisa usuario, contraseña y caducidad"
                            : "El servidor respondió con el error " + code);
                }
                Remote r = new Remote(c, c.getInputStream());
                ok = true;
                return r;
            } finally {
                if (!ok) c.disconnect();
            }
        }
        throw new UserError("Demasiadas redirecciones");
    }

    private void save(List<Channel> list) throws IOException {
        File tmp = new File(cache.getPath() + ".tmp");
        try (Writer w = new java.io.BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
            M3uParser.write(list, w);
        }
        if (!replace(tmp, cache)) throw new UserError("No se pudo guardar la lista");
    }

    /** En Android el cambio pisa el archivo anterior; en Windows, donde también se usa esta clase, antes hay que quitarlo. */
    private static boolean replace(File from, File to) { return from.renameTo(to) || to.delete() && from.renameTo(to); }

    static class UserError extends IOException {
        UserError(String m) { super(m); }
    }
}
