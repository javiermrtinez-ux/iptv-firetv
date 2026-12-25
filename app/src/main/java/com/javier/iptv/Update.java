package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Versiones nuevas: las publica el servidor propio y Android pide confirmar la instalación. */
final class Update {
    private static final long LATER = 24 * 3600000L;
    private static AlertDialog open;
    private static boolean busy;

    private Update() {}

    static boolean available(Context c) { return new Store(c).latestCode() > installed(c); }

    private static int installed(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return Integer.MAX_VALUE;
        }
    }

    /** "0.3.48", para enseñarla en Más. */
    static String installedName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** Aviso en el móvil, una vez por versión. En la tele se avisa al abrir la app. */
    static void notifyOnce(Context c) {
        Store store = new Store(c);
        if (!Alerts.supported(c) || !available(c) || store.notifiedCode() == store.latestCode()) return;
        Alerts.update(c, store.latestName());
        store.setNotifiedCode(store.latestCode());
    }

    /** Ventana al abrir la app. "Luego" la aplaza un día; en Más sigue estando el botón. */
    static void offer(Activity a) {
        Store store = new Store(a);
        if (busy || open != null && open.isShowing() || !available(a)
                || System.currentTimeMillis() - store.updateLater() < LATER) return;
        open = new AlertDialog.Builder(a).setTitle("Hay una versión nueva")
                .setMessage("Mi IPTV " + store.latestName() + ". Se instala encima: conservas tus favoritos y ajustes.")
                .setPositiveButton("Actualizar", (d, i) -> start(a))
                .setNegativeButton("Luego", (d, i) -> store.setUpdateLater(System.currentTimeMillis()))
                .show();
    }

    static void start(Activity a) {
        if (busy) return;
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a).setTitle("Permiso para actualizar")
                    .setMessage("Solo hace falta una vez: activa Mi IPTV en la pantalla siguiente y vuelve atrás.")
                    .setPositiveButton("Continuar", (d, i) -> askPermission(a))
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        busy = true;
        Toast.makeText(a, "Descargando la versión nueva…", Toast.LENGTH_LONG).show();
        Context c = a.getApplicationContext();
        new Thread(() -> {
            String error = null;
            try {
                install(c);
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = "No se pudo descargar la versión nueva. Inténtalo más tarde";
            }
            final String message = error;
            a.runOnUiThread(() -> {
                busy = false;
                if (message != null) Toast.makeText(c, message, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private static void askPermission(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
        } catch (ActivityNotFoundException e) {
            new AlertDialog.Builder(a).setMessage("Actívalo a mano en los ajustes del dispositivo, en \"Instalar aplicaciones desconocidas\".")
                    .setPositiveButton("Entendido", null).show();
        }
    }

    private static void install(Context c) throws IOException, NoSuchAlgorithmException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo old : installer.getMySessions()) installer.abandonSession(old.getSessionId());
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int id = installer.createSession(params);
        boolean sent = false;
        HttpURLConnection http = Server.open("/iptv.apk");
        try (PackageInstaller.Session session = installer.openSession(id)) {
            if (http.getResponseCode() != 200) throw new IOException();
            MessageDigest sum = MessageDigest.getInstance("SHA-256");
            try (InputStream in = http.getInputStream(); OutputStream out = session.openWrite("iptv.apk", 0, -1)) {
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b)) > 0; ) {
                    sum.update(b, 0, n);
                    out.write(b, 0, n);
                }
                session.fsync(out);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : sum.digest()) hex.append(String.format("%02x", b));
            if (!hex.toString().equals(new Store(c).latestSum())) {
                throw new Store.UserError("La descarga no está completa. Inténtalo en unos minutos");
            }
            // Android escribe el resultado en el intent, por eso tiene que ser modificable
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, new Intent(c, UpdateReceiver.class), flags).getIntentSender());
            sent = true;
        } finally {
            http.disconnect();
            if (!sent) installer.abandonSession(id);
        }
    }
}
