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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Dirección de la lista, favoritos y copia local. Todo queda en el almacenamiento privado de la app. */
final class Store {
    static final String USER_AGENT = "MiIPTV/0.1";
    /** Canales que se están viendo, para cambiar de canal desde el reproductor. */
    static List<Channel> playing = new ArrayList<>();

    private final SharedPreferences prefs;
    private final File cache;

    Store(Context c) {
        prefs = c.getSharedPreferences("iptv", Context.MODE_PRIVATE);
        cache = new File(c.getFilesDir(), "canales.m3u");
    }

    String url() { return prefs.getString("url", ""); }

    void setUrl(String url) { prefs.edit().putString("url", url).apply(); }

    Set<String> favorites() { return new HashSet<>(prefs.getStringSet("fav", new HashSet<String>())); }

    void setFavorites(Set<String> f) { prefs.edit().putStringSet("fav", new HashSet<>(f)).apply(); }

    List<Channel> cached() throws IOException {
        if (!cache.exists()) return new ArrayList<>();
        try (Reader r = new InputStreamReader(new FileInputStream(cache), StandardCharsets.UTF_8)) {
            return M3uParser.parse(r);
        }
    }

    /** Los mensajes de error nunca incluyen la dirección, porque lleva la contraseña. */
    List<Channel> download(String address) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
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
                List<Channel> list;
                try (InputStream in = c.getInputStream()) {
                    list = M3uParser.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
                }
                if (list.isEmpty()) throw new UserError("La lista no contiene canales en directo");
                save(list);
                return list;
            } finally {
                c.disconnect();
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

    static final class UserError extends IOException {
        UserError(String m) { super(m); }
    }
}
