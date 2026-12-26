package com.javier.iptv;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONException;
import org.json.JSONObject;

/** Conexión con el servidor propio, siempre por HTTPS. */
final class Server {
    private static String base = "", device = "";

    static final class Device {
        String status, code, url;
        boolean changed;
    }

    /** Error explicado por el servidor. */
    static final class Refused extends Store.UserError {
        final String code;

        Refused(String message, String code) {
            super(message);
            this.code = code;
        }
    }

    /** Antes de solicitar acceso hay que decir quién lo pide: sin eso no se registra nada en el servidor. */
    static final class NameNeeded extends Store.UserError {
        NameNeeded() { super("Falta el nombre de quien pide acceso"); }
    }

    private Server() {}

    static void init(Context c) {
        base = c.getString(R.string.server);
        if (device.isEmpty()) device = hardware(c);
    }

    /**
     * Android no deja leer la MAC. Este identificador también es propio de cada aparato y no cambia al
     * reinstalar la app, solo al restablecerlo de fábrica. Se manda su huella, no el original.
     */
    private static String hardware(Context c) {
        String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (id == null || id.isEmpty() || id.equals("9774d56d682e549c")) return ""; // repetido en algunos modelos antiguos
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(("mi-iptv:" + id).getBytes(StandardCharsets.UTF_8))) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            return "";
        }
    }

    /**
     * Sube lo que se sigue en este dispositivo para que valga en todos los de su lista. Lo que se seguía antes de
     * compartirse se suma a lo de la lista. Sin conexión se queda pendiente para la próxima consulta.
     */
    static synchronized void pushFollows(Store store) {
        Set<String> mine = store.follows();
        boolean pending = store.followPending();
        if (store.deviceToken().isEmpty() || !pending && (mine.isEmpty() || store.followLater())) return;
        Set<String> all = new TreeSet<>(pending ? mine : store.allFollows());
        try {
            JSONObject me = call("/api/follow", store.deviceToken(), json("follow", TextUtils.join("\n", all)));
            store.followShared(me.optJSONObject("alerts"));
        } catch (Refused e) {
            store.followRefused();
        } catch (IOException e) {
            // Sin conexión: sigue pendiente
        }
    }

    /** Sube las estrellas de carpetas que se han puesto o quitado aquí, para que valgan en todos los de su lista. */
    static synchronized void pushStars(Store store) {
        Set<String> sent = store.starsPending();
        if (sent.isEmpty() || !store.starsShared() || store.deviceToken().isEmpty()) return;
        List<String> on = new ArrayList<>(), off = new ArrayList<>();
        for (String s : sent) (s.startsWith("+") ? on : off).add(s.substring(1));
        try {
            JSONObject me = call("/api/stars", store.deviceToken(), json("on", TextUtils.join("\n", on), "off", TextUtils.join("\n", off)));
            store.setStars(stars(me), sent);
        } catch (IOException e) {
            // Sin conexión, o no las admite: siguen pendientes
        }
    }

    private static String stars(JSONObject me) { return me.has("stars") ? me.optString("stars") : null; }

    /** Registra el dispositivo si hace falta y guarda la lista que tenga asignada. */
    static synchronized Device sync(Store store) throws IOException {
        JSONObject me;
        try {
            if (store.deviceToken().isEmpty()) register(store);
            pushFollows(store);
            me = call("/api/me", store.deviceToken(), null);
        } catch (Refused e) {
            if (!e.code.equals("unknown_device")) throw e;
            // Eliminado por el administrador: para volver a la cola de pendientes, que diga otra vez quién es
            store.forgetList();
            store.setDeviceToken("");
            register(store);
            me = call("/api/me", store.deviceToken(), null);
        }
        JSONObject app = me.optJSONObject("app");
        if (app != null) store.setLatest(app.optInt("code"), app.optString("name"), app.optString("sha256"));
        Device d = new Device();
        d.status = me.optString("status");
        d.code = me.optString("code");
        d.url = me.optString("url");
        if (!d.status.equals("approved")) {
            store.forgetList();
            return d;
        }
        d.changed = !d.url.equals(store.url());
        store.setApproved();
        store.setUrl(d.url);
        store.setVpn(me.optString("vpn"));
        JSONObject alerts = me.optJSONObject("alerts");
        if (alerts != null) store.setAlerts(alerts);
        store.setStars(stars(me), new HashSet<>());
        pushStars(store);
        return d;
    }

    /**
     * Entra como administrador; devuelve su sesión. El servidor aprueba el aparato donde entra, así que si aún no está
     * registrado se registra con la contraseña ya comprobada y se entra otra vez, ahora con él.
     */
    static synchronized String login(Store store, String password) throws IOException {
        String token = call("/api/login", "", json("password", password, "device", store.deviceToken())).optString("token");
        if (!store.deviceToken().isEmpty()) return token;
        store.setRequester("Administrador");
        register(store);
        String second = call("/api/login", "", json("password", password, "device", store.deviceToken())).optString("token");
        call("/api/admin/logout", token, new JSONObject());
        return second;
    }

    /** El nombre del aparato en Administración: quién lo pide y el modelo. */
    private static void register(Store store) throws IOException {
        if (store.requester().isEmpty()) throw new NameNeeded();
        String model = Build.MODEL.startsWith(Build.MANUFACTURER) ? Build.MODEL : Build.MANUFACTURER + " " + Build.MODEL;
        String name = store.requester() + " · " + model;
        String token = call("/api/register", "", json("name", name.length() > 60 ? name.substring(0, 60) : name, "device", device))
                .optString("token");
        if (token.isEmpty()) throw new Store.UserError("Respuesta del servidor no válida");
        store.setDeviceToken(token);
        store.setRequester("");
    }

    /** Pares clave, valor. */
    static JSONObject json(String... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) o.put(pairs[i], pairs[i + 1]);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return o;
    }

    static HttpURLConnection open(String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", Store.USER_AGENT);
        return c;
    }

    /** GET si no hay cuerpo, POST si lo hay. */
    static JSONObject call(String path, String token, JSONObject body) throws IOException {
        HttpURLConnection c = open(path);
        try {
            if (!token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
            if (path.equals("/api/me")) c.setRequestProperty("X-Device", device);
            if (body != null) {
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(data.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(data);
                }
            }
            int status = c.getResponseCode();
            JSONObject o;
            try (InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream()) {
                o = new JSONObject(read(in));
            } catch (JSONException e) {
                throw new Store.UserError("El servidor respondió con el error " + status);
            }
            if (status != 200) throw new Refused(o.optString("error", "Error " + status), o.optString("code"));
            return o;
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
