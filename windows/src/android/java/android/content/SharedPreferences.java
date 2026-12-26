package android.content;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Preferencias en un archivo JSON. Se escribe aparte y se cambia de golpe: un corte de luz no lo deja a medias. */
public final class SharedPreferences {
    private final Path file;
    private JSONObject data = new JSONObject();

    SharedPreferences(File file) {
        this.file = file.toPath();
        try {
            data = new JSONObject(Files.readString(this.file));
        } catch (NoSuchFileException e) {
            // Primera vez
        } catch (IOException | JSONException e) {
            // Dañado: se empieza de nuevo y el servidor reconoce el equipo
        }
    }

    public synchronized String getString(String key, String other) { return data.optString(key, other); }

    public synchronized boolean contains(String key) { return data.has(key); }

    public synchronized int getInt(String key, int other) { return data.optInt(key, other); }

    public synchronized long getLong(String key, long other) { return data.optLong(key, other); }

    public synchronized boolean getBoolean(String key, boolean other) { return data.optBoolean(key, other); }

    public synchronized Set<String> getStringSet(String key, Set<String> other) {
        JSONArray a = data.optJSONArray(key);
        if (a == null) return other;
        Set<String> out = new HashSet<>();
        for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        return out;
    }

    public Editor edit() { return new Editor(); }

    private synchronized void save(Map<String, Object> changes) {
        changes.forEach((k, v) -> data.put(k, v)); // null lo quita
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, data.toString());
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public final class Editor {
        private final Map<String, Object> changes = new HashMap<>();

        private Editor put(String key, Object value) {
            changes.put(key, value);
            return this;
        }

        public Editor putString(String key, String v) { return put(key, v); }

        public Editor putInt(String key, int v) { return put(key, v); }

        public Editor putLong(String key, long v) { return put(key, v); }

        public Editor putBoolean(String key, boolean v) { return put(key, v); }

        public Editor putStringSet(String key, Set<String> v) { return put(key, new JSONArray(v)); }

        public Editor remove(String key) { return put(key, null); }

        public void apply() { save(changes); }

        public boolean commit() {
            save(changes);
            return true;
        }
    }
}
