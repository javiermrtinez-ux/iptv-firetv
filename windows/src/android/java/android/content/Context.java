package android.content;

import com.javier.iptv.R;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** Lo que la lógica compartida pide a Android, resuelto en el PC: carpetas, direcciones y preferencias. */
public final class Context {
    public static final int MODE_PRIVATE = 0;

    private final File folder;
    private final Map<String, SharedPreferences> all = new HashMap<>();

    public Context(File folder) {
        this.folder = folder;
        getCacheDir().mkdirs();
    }

    public Context getApplicationContext() { return this; }

    public Object getContentResolver() { return null; }

    public File getFilesDir() { return folder; }

    public File getCacheDir() { return new File(folder, "cache"); }

    public String getString(int id) { return R.text(id); }

    public synchronized SharedPreferences getSharedPreferences(String name, int mode) {
        return all.computeIfAbsent(name, n -> new SharedPreferences(new File(folder, n + ".json")));
    }
}
