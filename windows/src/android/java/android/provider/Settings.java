package android.provider;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Settings {
    private Settings() {}

    public static final class Secure {
        public static final String ANDROID_ID = "android_id";

        private Secure() {}

        /** El identificador de esta instalación de Windows: no cambia al reinstalar la app. Vacío si no se puede leer. */
        public static String getString(Object resolver, String name) {
            String out = registry("HKLM\\SOFTWARE\\Microsoft\\Cryptography", "MachineGuid");
            Matcher m = Pattern.compile("[0-9a-fA-F-]{36}").matcher(out);
            return m.find() ? m.group() : "";
        }
    }

    /** Un valor del registro de Windows, tal como lo escribe reg.exe; vacío si no está o no es Windows. */
    public static String registry(String key, String value) {
        if (!System.getProperty("os.name").startsWith("Windows")) return "";
        try {
            Process p = new ProcessBuilder("reg", "query", key, "/v", value, "/reg:64").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes());
            return p.waitFor() == 0 ? out : "";
        } catch (java.io.IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }
}
