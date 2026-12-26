package com.javier.iptv;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Si la app se cierra por un fallo, lo guarda y lo enseña en pantalla. En un móvil o una tele sin cable
 * es la única forma de saber qué ha pasado: basta una foto de esa pantalla.
 */
final class Crash {
    private static final String FILE = "fallo.txt";
    private static final int LONGEST = 6000;

    private Crash() {}

    static void watch(Context app) {
        Thread.UncaughtExceptionHandler usual = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            boolean shown = false;
            try {
                String report = report(app, thread, error);
                try {
                    save(app, report);
                } catch (IOException e) {
                    // Sin sitio para guardarlo (el fallo puede venir de ahí): viaja con la orden de abrir la pantalla
                }
                // La pantalla del fallo corre en un proceso aparte: este se cierra enseguida
                app.startActivity(new Intent(app, CrashActivity.class).putExtra("fallo", report)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                shown = true;
            } catch (Throwable e) {
                // Sin pantalla del fallo, que Android haga lo de siempre
            }
            if (!shown && usual != null) usual.uncaughtException(thread, error);
            Process.killProcess(Process.myPid());
            System.exit(10);
        });
    }

    private static String report(Context c, Thread thread, Throwable error) {
        String text = "Lemonade " + Update.installedName(c) + " · Android " + Build.VERSION.RELEASE + " (" + Build.VERSION.SDK_INT + ") · "
                + Build.MANUFACTURER + " " + Build.MODEL + " · " + c.getFilesDir().getUsableSpace() / 1048576 + " MB libres\n"
                + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date()) + " · hilo " + thread.getName() + "\n\n"
                + "CAUSA: " + clean(cause(error)) + "\n\n"
                + clean(Log.getStackTraceString(error));
        return text.length() > LONGEST ? text.substring(0, LONGEST) + "\n…" : text;
    }

    /** El fallo de fondo y por dónde pasó en la app: es lo que hace falta ver y en la traza entera queda al final. */
    private static String cause(Throwable error) {
        Throwable root = error;
        for (int i = 0; i < 20 && root.getCause() != null && root.getCause() != root; i++) root = root.getCause();
        StringBuilder out = new StringBuilder(String.valueOf(root));
        int shown = 0;
        for (StackTraceElement e : root.getStackTrace()) {
            if (shown == 8) break;
            if (shown < 3 || e.getClassName().startsWith("com.javier.iptv")) {
                out.append("\n  ").append(e);
                shown++;
            }
        }
        return out.toString();
    }

    private static void save(Context c, String text) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file(c))) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    /** Los mensajes de error pueden llevar la dirección de la lista, con su usuario y su clave: fuera. */
    static String clean(String text) {
        return text.replaceAll("[A-Za-z][A-Za-z0-9+.-]*://[^\\s\"')]+", "[dirección oculta]")
                .replaceAll("(?i)(user(name)?|pass(word)?|token|key)=[^&\\s]+", "$1=…");
    }

    private static File file(Context c) { return new File(c.getFilesDir(), FILE); }

    /** Hay un fallo guardado que aún no se ha enseñado. */
    static boolean pending(Context c) { return file(c).exists(); }

    static String read(Context c) {
        try (InputStream in = new FileInputStream(file(c))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    static void forget(Context c) { file(c).delete(); }
}
