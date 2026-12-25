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
    static final String ALL_COUNTRIES = "Todos los países";
    private final File cache;

    Store(Context c) {
        Server.init(c);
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
        prefs.edit().remove("approved").remove("url").remove("cacheUrl").remove("vpn").remove("matches").remove("matchesTime").commit();
        cache.delete();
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

    /** Conserva solo los avisos enviados que aún importan. */
    void setSent(Set<String> sent, List<Match> matches, String today) {
        Set<String> keep = new HashSet<>();
        if (sent.contains(today)) keep.add(today);
        for (Match m : matches) if (sent.contains(m.key())) keep.add(m.key());
        prefs.edit().putStringSet("sent", keep).apply();
    }

    /** Programas revisados en la última guía, y hasta cuándo llegaba. */
    long guideCount() { return prefs.getLong("guideCount", 0); }

    long guideEnd() { return prefs.getLong("guideEnd", 0); }

    long matchesTime() { return prefs.getLong("matchesTime", 0); }

    List<Match> matches() {
        List<Match> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("matches", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Match m = new Match(o.getLong("start"), o.getLong("stop"), o.getString("title"), o.getString("follow"));
                m.where = o.optString("where");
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

    /** Busca lo que se sigue: para España en la guía abierta y, si no hay nada, en la del proveedor. */
    void refreshMatches() throws IOException {
        List<Follow> follows = Follow.selected(follows());
        List<Match> found = Collections.emptyList();
        long[] seen = new long[2];
        if (!follows.isEmpty()) {
            List<Channel> mine = new ArrayList<>();
            boolean all = country().equals(ALL_COUNTRIES);
            for (Channel c : cached()) if (all || c.country.equals(country())) mine.add(c);
            IOException problem = null;
            boolean read = false;
            for (boolean open : new boolean[] {true, false}) {
                String address = open ? openGuide : M3uParser.guideUrl(url());
                if (!found.isEmpty() || address.isEmpty() || open && !all && !country().equals("España")) continue;
                long now = System.currentTimeMillis();
                long[] count = new long[2];
                try (Remote r = open(address)) {
                    found = Guide.find(r.in, mine, follows, now, now + 14 * 24 * 3600000L, count, open);
                    read = true;
                    if (count[0] > seen[0]) seen = count;
                } catch (IOException e) {
                    problem = e;
                }
            }
            if (!read) throw problem != null ? problem : new UserError("No sé dónde está la guía de esta lista");
            if (found.isEmpty() && seen[0] == 0) throw new UserError("La guía no trae programación para los canales de tu lista");
        }
        JSONArray a = new JSONArray();
        try {
            for (Match m : found) {
                JSONArray cs = new JSONArray();
                for (Channel c : m.channels) {
                    if (cs.length() < 12) cs.put(new JSONArray().put(c.name).put(c.group).put(c.url));
                }
                a.put(new JSONObject().put("start", m.start).put("stop", m.stop).put("title", m.title)
                        .put("follow", m.follow).put("channels", cs).put("where", m.where));
            }
        } catch (JSONException e) {
            throw new IOException("JSON");
        }
        prefs.edit().putString("matches", a.toString()).putLong("matchesTime", System.currentTimeMillis())
                .putLong("guideCount", seen[0]).putLong("guideEnd", seen[1]).apply();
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
