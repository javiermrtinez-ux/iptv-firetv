package com.javier.iptv;

import android.app.Activity;
import android.app.ActivityManager;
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
    /** La ventana de confirmar de Android que no se pudo enseñar porque la app no estaba delante. */
    private static Intent pending;
    /** Tras dar el permiso de instalar, la actualización sigue sola si se vuelve en este tiempo. */
    private static final long ASKED = 10 * 60000L;

    private interface Progress { void at(long done, long total); }

    /** Los pasos de una actualización, que la ventana enseña de principio a fin para que se sepa por dónde va. */
    private static final String[] STEPS = {"Buscar la versión en tu servidor", "Descargarla", "Comprobar la descarga",
            "Confirmar en la ventana de Android", "Instalar"};
    private static final int FIND = 0, DOWNLOAD = 1, VERIFY = 2, CONFIRM = 3, INSTALL = 4;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static TextView steps, detail;
    private static ProgressBar bar;
    private static int stage;
    /** La pantalla desde la que se actualiza: en ella se dice cómo ha acabado. */
    private static Activity host;

    /** Pasa al paso "now": los anteriores salen con ✓, este con ▶ y los que faltan con ○. Debajo, lo que hay que saber de él. */
    private static void stage(int now, String about) {
        MAIN.post(() -> {
            stage = now;
            if (steps == null) return;
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < STEPS.length; i++) {
                b.append(i == 0 ? "" : "\n").append(i < now ? "✓  " : i == now ? "▶  " : "○  ").append(STEPS[i]);
            }
            steps.setText(b);
            detail.setText(about);
            bar.setIndeterminate(now != DOWNLOAD); // solo la descarga sabe cuánto le falta
        });
    }

    /**
     * Cómo ha acabado, dicho en una ventana que hay que cerrar: un mensaje breve se pierde y deja la duda. Si la app
     * no está delante, sale al volver a ella.
     */
    static void result(Context c, String title, String message) {
        close();
        new Store(c).setUpdateResult(title + "\n" + message);
        Activity a = host;
        if (a != null) a.runOnUiThread(() -> tell(a));
    }

    private static void tell(Activity a) {
        Store store = new Store(a);
        String result = store.updateResult();
        int line = result.indexOf('\n');
        if (line < 0 || a.isFinishing() || a.isDestroyed()) return;
        store.setUpdateResult("");
        new AlertDialog.Builder(a).setTitle(result.substring(0, line)).setMessage(result.substring(line + 1))
                .setPositiveButton("Entendido", null).show();
    }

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

    /** Dice, si hay algo que decir, cómo acabó la última actualización. */
    static void finished(Activity a) {
        welcome(a);
        tell(a);
    }

    /** Al volver a la app, lo que se dejó a medias sigue solo. */
    static void resume(Activity a) {
        host = a;
        welcome(a);
        tell(a);
        Store store = new Store(a);
        long asked = store.updateAsked();
        if (asked != 0) {
            // Vuelve de los ajustes, de dar el permiso de instalar: sigue sola, sin pulsar Actualizar otra vez. Si no lo
            // ha dado, se sigue igual y es Android quien lo pide al instalar (desde Android 17 pregunta cada vez).
            store.setUpdateAsked(0);
            if (System.currentTimeMillis() - asked <= ASKED && available(a)) start(a, true);
        } else if (pending != null) {
            Intent ask = pending;
            pending = null;
            try {
                a.startActivity(ask);
            } catch (RuntimeException e) {
                // Android ya no la tiene
            }
        } else if (committed >= 0 && stage == CONFIRM) {
            // Vuelve de la ventana de Android: si ha dicho que sí, ya está instalando; si no, Android lo cuenta enseguida
            stage(INSTALL, "Android está instalando la versión nueva. Tarda hasta un minuto y no hay que tocar nada: Mi IPTV se "
                    + "cerrará y se abrirá sola. Si no se abre, ábrela tú: te dirá que ya está actualizada.");
        }
    }

    /**
     * Android pide confirmar la instalación. Con la app en segundo plano (la descarga tarda y se ha salido de ella)
     * no deja abrir su ventana: se guarda y sale al volver.
     */
    static void confirm(Context c, Intent ask) {
        ActivityManager.RunningAppProcessInfo me = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(me);
        ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        pending = me.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ? null : ask;
        try {
            c.startActivity(ask);
        } catch (RuntimeException e) {
            pending = ask;
        }
        stage(CONFIRM, pending == null ? "Android pregunta si quieres actualizar Mi IPTV: pulsa Actualizar (o Instalar) en su ventana."
                : "Ya está descargada. Vuelve a Mi IPTV: Android te preguntará si quieres actualizarla.");
    }

    /** Pregunta al servidor si hay versión nueva: la ofrece o cuenta que no la hay, para que no quede la duda. */
    static void check(Activity a) {
        Toast.makeText(a, "Buscando versión nueva…", Toast.LENGTH_SHORT).show();
        Store store = new Store(a);
        new Thread(() -> {
            boolean reached = true;
            try {
                Server.sync(store);
            } catch (Exception e) {
                reached = false;
            }
            final boolean ok = reached;
            a.runOnUiThread(() -> {
                if (a.isDestroyed()) return;
                if (available(a)) {
                    store.setUpdateLater(0);
                    offer(a);
                } else {
                    new AlertDialog.Builder(a).setTitle(ok ? "No hay versión nueva" : "Sin conexión con el servidor")
                            .setMessage(ok ? "Tienes la " + installedName(a) + ", la última que hay en tu servidor. Si acaba de salir "
                                    + "otra, el servidor tarda un rato en recogerla: prueba de nuevo en unos minutos."
                                    : "No se ha podido preguntar. Revisa la conexión e inténtalo otra vez.")
                            .setPositiveButton("Entendido", null).show();
                }
            });
        }).start();
    }

    /** Al abrir la app recién actualizada se dice, para que quede claro que ha terminado. */
    static void welcome(Activity a) {
        Store store = new Store(a);
        int to = store.updatingTo();
        if (to == 0 || installed(a) < to) return; // nada pendiente, o todavía instalándose
        store.setUpdatingTo(0);
        Alerts.clearUpdated(a);
        store.setUpdateResult("Actualización terminada\nMi IPTV ya está en la versión " + installedName(a) + ".");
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

    static void start(Activity a) { start(a, false); }

    /** asked: ya se le ha mandado a los ajustes a dar el permiso de instalar; no se le manda otra vez. */
    private static void start(Activity a, boolean asked) {
        if (busy) return;
        if (!asked && Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a).setTitle("Permiso para actualizar")
                    .setMessage("En la pantalla siguiente, permite a Mi IPTV instalar aplicaciones y vuelve atrás: "
                            + "la descarga empezará sola.")
                    .setPositiveButton("Continuar", (d, i) -> askPermission(a))
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        busy = true;
        cancelled = false;
        // Una ventana con su barra, para que se vea por dónde va: la descarga puede tardar
        String version = new Store(a).latestName();
        View view = a.getLayoutInflater().inflate(R.layout.update, null);
        steps = view.findViewById(R.id.updateStep);
        detail = view.findViewById(R.id.updateDetail);
        bar = view.findViewById(R.id.updateBar);
        host = a;
        Context c = a.getApplicationContext();
        progress = new AlertDialog.Builder(a).setTitle("Actualizando a la versión " + version).setView(view).setCancelable(false)
                .setNegativeButton("Cancelar", (d, i) -> cancel(c)).show();
        stage(FIND, "Preguntando a tu servidor cuál es la última versión…");
        new Thread(() -> {
            String error = null;
            try {
                // Si entretanto se ha publicado otra versión, la huella guardada ya no vale: se pregunta de nuevo
                try {
                    Server.sync(new Store(c));
                } catch (IOException | RuntimeException e) {
                    // Sin servidor se intenta con lo que se sabía
                }
                stage(DOWNLOAD, "Conectando…");
                long[] told = {0};
                install(c, (done, total) -> {
                    long now = System.currentTimeMillis();
                    if (now - told[0] < 150 && done < total) return;
                    told[0] = now;
                    MAIN.post(() -> {
                        if (bar == null || stage != DOWNLOAD) return;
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
                if (message == null) return; // descargada y comprobada: sigue Android, que pide confirmar y la instala
                if (message.isEmpty()) close(); // la ha cancelado él
                else result(c, "No se ha actualizado", message + ". Sigues con la versión " + installedName(c) + ".");
            });
        }).start();
    }

    static boolean cancelled() { return cancelled; }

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
        pending = null;
        try {
            if (progress != null) progress.dismiss();
        } catch (RuntimeException e) {
            // Su pantalla ya no está
        }
        progress = null;
        steps = detail = null;
        bar = null;
    }

    private static void askPermission(Activity a) {
        new Store(a).setUpdateAsked(System.currentTimeMillis());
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
                stage(VERIFY, "Comprobando que ha llegado entera y que es la de tu servidor…");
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
            stage(CONFIRM, "Descargada y comprobada. Android va a preguntarte si quieres actualizar Mi IPTV…");
        } finally {
            http.disconnect();
            if (!sent) {
                installer.abandonSession(id);
                new Store(c).setUpdatingTo(0);
            }
        }
    }
}
