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
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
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
    private static AlertDialog open, progress;
    /** Descargando o instalando: hasta que Android dice cómo ha ido no se ofrece ni se empieza otra vez. */
    private static boolean busy;
    private static volatile boolean cancelled;
    /** La instalación que ya está en manos de Android, o -1. */
    private static volatile int committed = -1;

    private interface Progress { void at(long done, long total); }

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

    /**
     * Android acaba de cambiar la app por la versión nueva: se abre sola. Desde Android 10 el sistema no siempre deja;
     * si a los pocos segundos no se ha abierto, queda un aviso en el móvil.
     */
    static void replaced(Context c, Runnable done) {
        Store store = new Store(c);
        if (store.updatingTo() == 0) { // instalada a mano: Android ya enseña su botón de abrir
            done.run();
            return;
        }
        try {
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            // No ha dejado: queda el aviso
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (store.updatingTo() != 0 && Alerts.supported(c)) Alerts.updated(c, installedName(c));
            done.run();
        }, 4000);
    }

    /** Al abrir la app recién actualizada se dice, para que quede claro que ha terminado. */
    static void welcome(Activity a) {
        Store store = new Store(a);
        int to = store.updatingTo();
        if (to == 0 || installed(a) < to) return; // nada pendiente, o todavía instalándose
        store.setUpdatingTo(0);
        Alerts.clearUpdated(a);
        Toast.makeText(a, "Mi IPTV actualizada a la versión " + installedName(a), Toast.LENGTH_LONG).show();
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
        cancelled = false;
        // Una ventana con su barra, para que se vea por dónde va: la descarga puede tardar
        String version = new Store(a).latestName();
        View view = a.getLayoutInflater().inflate(R.layout.update, null);
        TextView step = view.findViewById(R.id.updateStep), detail = view.findViewById(R.id.updateDetail);
        ProgressBar bar = view.findViewById(R.id.updateBar);
        step.setText("Descargando la versión " + version);
        Context c = a.getApplicationContext();
        AlertDialog window = new AlertDialog.Builder(a).setTitle("Actualizando Mi IPTV").setView(view).setCancelable(false)
                .setNegativeButton("Cancelar", (d, i) -> cancel(c)).show();
        progress = window;
        new Thread(() -> {
            String error = null;
            try {
                // Si entretanto se ha publicado otra versión, la huella guardada ya no vale: se pregunta de nuevo
                try {
                    Server.sync(new Store(c));
                } catch (IOException | RuntimeException e) {
                    // Sin servidor se intenta con lo que se sabía
                }
                long[] told = {0};
                install(c, (done, total) -> {
                    long now = System.currentTimeMillis();
                    if (now - told[0] < 150 && done < total) return;
                    told[0] = now;
                    a.runOnUiThread(() -> {
                        if (total > 0) bar.setProgress((int) (done * 1000 / total));
                        detail.setText(total > 0 ? mb(done) + " de " + mb(total) + " MB" : mb(done) + " MB");
                    });
                });
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = cancelled ? "" : "No se pudo descargar la versión nueva. Inténtalo más tarde";
            }
            final String message = error;
            a.runOnUiThread(() -> {
                if (message != null) {
                    close();
                    if (!message.isEmpty()) Toast.makeText(c, message, Toast.LENGTH_LONG).show();
                } else if (window.isShowing()) {
                    // Descargada y comprobada: ahora Android pide confirmar y la instala
                    // y la barra sigue moviéndose: la instalación tarda y no dice por dónde va
                    step.setText("Instalando la versión " + version);
                    bar.setIndeterminate(true);
                    detail.setText("Confírmalo en la ventana de Android. Después tarda hasta un minuto: Mi IPTV se cerrará y se abrirá "
                            + "sola con la versión nueva. Si no se abre, ábrela tú: ya estará actualizada.");
                }
            });
        }).start();
    }

    private static long mb(long bytes) { return Math.round(bytes / 1048576.0); }

    /** Cancelar: corta la descarga o, si ya está en manos de Android, retira la instalación. */
    private static void cancel(Context c) {
        cancelled = true;
        if (committed < 0) return; // descargando: lo nota el hilo de la descarga, que recoge
        try {
            c.getPackageManager().getPackageInstaller().abandonSession(committed);
        } catch (RuntimeException e) {
            // Ya había terminado
        }
        new Store(c).setUpdatingTo(0);
        close();
    }

    /** La instalación se ha cancelado, ha fallado o ha terminado: la ventana de la barra se quita. */
    static void close() {
        busy = false;
        committed = -1;
        try {
            if (progress != null) progress.dismiss();
        } catch (RuntimeException e) {
            // Su pantalla ya no está
        }
        progress = null;
    }

    private static void askPermission(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
        } catch (ActivityNotFoundException e) {
            new AlertDialog.Builder(a).setMessage("Actívalo a mano en los ajustes del dispositivo, en \"Instalar aplicaciones desconocidas\".")
                    .setPositiveButton("Entendido", null).show();
        }
    }

    private static void install(Context c, Progress progress) throws IOException, NoSuchAlgorithmException {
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
                long done = 0, total = http.getContentLength();
                for (int n; (n = in.read(b)) > 0; ) {
                    if (cancelled) throw new IOException("cancelada");
                    sum.update(b, 0, n);
                    out.write(b, 0, n);
                    progress.at(done += n, total);
                }
                session.fsync(out);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : sum.digest()) hex.append(String.format("%02x", b));
            if (!hex.toString().equals(new Store(c).latestSum())) {
                throw new Store.UserError("La descarga no está completa. Inténtalo en unos minutos");
            }
            new Store(c).setUpdatingTo(new Store(c).latestCode());
            // Android escribe el resultado en el intent, por eso tiene que ser modificable
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, new Intent(c, UpdateReceiver.class), flags).getIntentSender());
            sent = true;
            committed = id;
        } finally {
            http.disconnect();
            if (!sent) {
                installer.abandonSession(id);
                new Store(c).setUpdatingTo(0);
            }
        }
    }
}
