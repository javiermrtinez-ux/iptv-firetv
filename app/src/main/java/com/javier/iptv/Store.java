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
import java.util.HashSet;
import java.util.List;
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
    private final String openGuide;
    private final Context context;
    private static final Object DOWNLOAD = new Object();
    static final String ALL_COUNTRIES = "Todos los países";
    private final File cache;

    Store(Context c) {
        Server.init(c);
        context = c.getApplicationContext();
        openGuide = c.getString(R.string.open_guide);
        prefs = c.getSharedPreferences("iptv", Context.MODE_PRIVATE);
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

    long updateLater() { return prefs.getLong("appLater", 0); }

    void setUpdateLater(long time) { prefs.edit().putLong("appLater", time).apply(); }

    boolean approved() { return prefs.getBoolean("approved", false); }

    void setApproved() { prefs.edit().putBoolean("approved", true).apply(); }

    /** Al bloquear o quitar el dispositivo no queda nada de la lista en él. */
    void forgetList() {
        prefs.edit().remove("approved").remove("url").remove("cacheUrl").remove("vpn").remove("matches").remove("matchesTime")
                .remove("listWhen").remove("listFollow").remove("bells").remove("guideKey").commit();
        cache.delete();
        GuideDb.get(context).clear();
    }

    String deviceToken() { return prefs.getString("device", ""); }

    void setDeviceToken(String t) { prefs.edit().putString("device", t).commit(); }

    String adminToken() { return prefs.getString("admin", ""); }

    void setAdminToken(String t) { prefs.edit().putString("admin", t).apply(); }

    Set<String> knownDevices() { return new HashSet<>(prefs.getStringSet("known", new HashSet<String>())); }

    void setKnownDevices(Set<String> ids) { prefs.edit().putStringSet("known", new HashSet<>(ids)).apply(); }

    Set<String> favorites() { return new HashSet<>(prefs.getStringSet("fav", new HashSet<String>())); }

    void setFavorites(Set<String> f) { prefs.edit().putStringSet("fav", new HashSet<>(f)).apply(); }

    List<Channel> cached() throws IOException {
        // Si la lista asignada ha cambiado, la copia ya no vale
        if (!cache.exists() || !url().equals(prefs.getString("cacheUrl", ""))) return new ArrayList<>();
        try (Reader r = new InputStreamReader(new FileInputStream(cache), StandardCharsets.UTF_8)) {
            return M3uParser.parse(r);
        }
    }

    String country() { return prefs.getString("country", "España"); }

    void setCountry(String c) { prefs.edit().putString("country", c).apply(); }

    Set<String> follows() { return new HashSet<>(prefs.getStringSet("follow", new HashSet<String>())); }

    void setFollows(Set<String> f) { prefs.edit().putStringSet("follow", new HashSet<>(f)).remove("matchesTime").apply(); }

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

    /** Avisos que pone el administrador para toda la lista. */
    void setAlerts(String when, String follow) {
        if (when.equals(alertTimes()) && follow.equals(prefs.getString("listFollow", ""))) return;
        prefs.edit().putString("listWhen", when).putString("listFollow", follow).remove("matchesTime").apply();
    }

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
        List<Programme> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("bells", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Programme p = new Programme();
                p.channel = o.getString("channel");
                p.where = o.getString("where");
                p.title = o.getString("title");
                p.start = o.getLong("start");
                p.stop = o.getLong("stop");
                if (p.stop > System.currentTimeMillis()) out.add(p);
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
        List<Match> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("matches", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Match m = new Match(o.getLong("start"), o.getLong("stop"), o.getString("title"), o.getString("follow"));
                m.where = o.optString("where");
                m.more = o.optInt("more");
                JSONArray cs = o.getJSONArray("channels");
                for (int k = 0; k < cs.length(); k++) {
                    JSONArray c = cs.getJSONArray(k);
                    m.channels.add(new Channel(c.getString(0), c.getString(1), c.getString(2), "", ""));
                }
                out.add(m);
            }
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    /** País y lista para los que vale la programación guardada. */
    private String guideKey() { return country() + "|" + url().hashCode(); }

    boolean guideReady() { return prefs.getString("guideKey", "").equals(guideKey()); }

    boolean guideOld(int hours) { return !guideReady() || System.currentTimeMillis() - prefs.getLong("guideTime", 0) > hours * Times.HOUR; }

    /** Descarga la programación si tiene más de esas horas y vuelve a buscar en ella lo que se sigue. */
    void refreshMatches(int hours) throws IOException {
        synchronized (DOWNLOAD) {
            if (guideOld(hours)) downloadGuide();
        }
        List<Match> found = Collections.emptyList();
        List<Follow> follows = Follow.selected(allFollows());
        if (!follows.isEmpty()) {
            GuideDb db = GuideDb.get(context);
            found = Guide.matches(db.live(), db.links(), follows, System.currentTimeMillis());
        }
        saveMatches(found);
    }

    /** Para España, la guía abierta; si no reconoce ningún canal o es otro país, la del proveedor. */
    private void downloadGuide() throws IOException {
        List<Channel> mine = new ArrayList<>();
        boolean all = country().equals(ALL_COUNTRIES);
        for (Channel c : cached()) if (all || c.country.equals(country())) mine.add(c);
        if (mine.isEmpty()) throw new UserError("Primero hay que cargar la lista de canales");
        String key = guideKey();
        IOException problem = null;
        for (boolean open : new boolean[] {true, false}) {
            String address = open ? openGuide : M3uParser.guideUrl(url());
            if (address.isEmpty() || open && !all && !country().equals("España")) continue;
            long now = System.currentTimeMillis();
            try (Remote r = open(address)) {
                if (GuideDb.get(context).replace(r.in, mine, now, now + 14 * 24 * 3600000L, open) == 0) continue;
                prefs.edit().putString("guideKey", key).putLong("guideTime", now).apply();
                return;
            } catch (IOException e) {
                problem = e;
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
        if (!tmp.renameTo(cache)) throw new UserError("No se pudo guardar la lista");
    }

    static class UserError extends IOException {
        UserError(String m) { super(m); }
    }
}
