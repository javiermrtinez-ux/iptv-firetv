package com.javier.iptv;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Dialog;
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
import android.graphics.Typeface;
import android.view.View;
import android.widget.Button;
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
    private static AlertDialog open;
    private static Dialog progress;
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

    /** Lo que va pasando por dentro; en pantalla se cuenta en tres pasos: descargar, confirmar e instalar. */
    private static final int FIND = 0, DOWNLOAD = 1, VERIFY = 2, CONFIRM = 3, INSTALL = 4;
    private static final String[] STEPS = {"Descargar", "Confirmar", "Instalar"};
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static TextView title, percent, status, detail;
    private static final TextView[] steps = new TextView[3];
    private static ProgressBar bar;
    private static Button again;
    private static int stage;
    /** La pregunta de Android, por si se cierra sin contestar y hay que enseñarla otra vez. */
    private static Intent question;
    /** La pantalla desde la que se actualiza: en ella se dice cómo ha acabado. */
    private static Activity host;

    /** La pantalla entera de la actualización, con el aspecto de la app. */
    private static Dialog screen(Activity a) {
        Dialog d = new Dialog(a, R.style.AppTheme);
        d.setContentView(R.layout.update);
        d.setCancelable(false);
        return d;
    }

    /** Pasa a otro momento de la actualización: título, número grande, barra y cuál de los tres pasos toca. */
    private static void stage(int now, String about) {
        MAIN.post(() -> {
            stage = now;
            if (title == null) return;
            int step = now <= VERIFY ? 0 : now == CONFIRM ? 1 : 2;
            title.setText(step == 0 ? "Actualizando Lemonade" : step == 1 ? "Falta tu confirmación" : "Instalando");
            percent.setVisibility(step == 0 ? View.VISIBLE : View.GONE);
            status.setVisibility(step == 0 ? View.VISIBLE : View.GONE);
            if (now == FIND) percent.setText("0 %");
            if (now == VERIFY) percent.setText("100 %");
            status.setText(now == FIND ? "Buscando la versión" : now == DOWNLOAD ? "Descargando" : "Comprobando la descarga");
            detail.setText(about);
            bar.setIndeterminate(now == FIND || now == INSTALL); // solo la descarga sabe cuánto le falta
            if (now > DOWNLOAD) bar.setProgress(1000);
            for (int i = 0; i < steps.length; i++) {
                steps[i].setText((i < step ? "✓ " : (i + 1) + " ") + STEPS[i]);
                steps[i].setTextColor(steps[i].getResources().getColor(i <= step ? R.color.fg : R.color.muted));
                steps[i].setTypeface(null, i == step ? Typeface.BOLD : Typeface.NORMAL);
            }
            again.setVisibility(now == CONFIRM ? View.VISIBLE : View.GONE);
        });
    }

    /**
     * Cómo ha acabado, dicho en una pantalla que hay que cerrar: un mensaje breve se pierde y deja la duda. Si la app
     * no está delante, sale al volver a ella.
     */
    static void result(Context c, String title, String message) {
        close();
        new Store(c).setUpdateResult(title + "\n" + message);
        Activity a = host;
        if (a != null) a.runOnUiThread(() -> tell(a));
    }

    /** Verde si se ha actualizado y rojo si no, con el motivo y un botón para intentarlo otra vez. */
    private static void tell(Activity a) {
        Store store = new Store(a);
        String result = store.updateResult();
        int line = result.indexOf('\n');
        if (line < 0 || a.isFinishing() || a.isDestroyed()) return;
        store.setUpdateResult("");
        boolean done = result.startsWith(DONE);
        Dialog d = screen(a);
        d.setCancelable(true);
        d.findViewById(R.id.updateLogo).setVisibility(View.GONE);
        TextView mark = d.findViewById(R.id.updateMark);
        mark.setVisibility(View.VISIBLE);
        mark.setText(done ? "✓" : "✕");
        mark.getBackground().mutate().setTint(a.getResources().getColor(done ? R.color.bar : R.color.bad));
        ((TextView) d.findViewById(R.id.updateTitle)).setText(result.substring(0, line));
        ((TextView) d.findViewById(R.id.updateVersions)).setText(result.substring(line + 1));
        for (int id : new int[] {R.id.updatePercent, R.id.updateStatus, R.id.updateDetail, R.id.updateBar, R.id.updateSteps}) {
            d.findViewById(id).setVisibility(View.GONE);
        }
        Button main = d.findViewById(R.id.updateMain), other = d.findViewById(R.id.updateOther);
        main.setVisibility(View.VISIBLE);
        main.setText(done ? "Seguir" : "Reintentar");
        main.setOnClickListener(v -> {
            d.dismiss();
            if (!done && available(a)) start(a);
        });
        other.setVisibility(done ? View.GONE : View.VISIBLE);
        other.setText("Cerrar");
        other.setOnClickListener(v -> d.dismiss());
        d.show();
        main.requestFocus();
    }

    private static final String DONE = "Actualizada";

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
            stage(INSTALL, "Tarda hasta un minuto y no hay que tocar nada. Lemonade se cerrará y se abrirá sola; si no se "
                    + "abre, ábrela tú y te dirá que ya está actualizada.");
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
        question = ask;
        pending = me.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ? null : ask;
        try {
            c.startActivity(ask);
        } catch (RuntimeException e) {
            pending = ask;
        }
        stage(CONFIRM, "Android te pregunta si quieres actualizar Lemonade: pulsa Actualizar (o Instalar) en su ventana. "
                + "Si después sale un aviso de Google Play Protect, toca «Instalar de todas formas».\n\n"
                + "Si no ves la pregunta, pulsa el botón de abajo.");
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
        store.setUpdateResult(DONE + "\nLemonade está en la versión " + installedName(a));
    }

    /** Ventana al abrir la app. "Ahora no" la aplaza un día; en Más sigue estando el botón. */
    static void offer(Activity a) {
        Store store = new Store(a);
        if (busy || open != null && open.isShowing() || !available(a)
                || System.currentTimeMillis() - store.updateLater() < LATER) return;
        open = new AlertDialog.Builder(a).setTitle("Hay una versión nueva")
                .setMessage("Tienes la " + installedName(a) + ". Nueva: " + store.latestName() + ".\n\n1. Se descarga (un minuto).\n"
                        + "2. Android te pregunta: pulsa Actualizar.\n3. La app se cierra y se abre sola, ya actualizada.\n\n"
                        + "Conservas tus favoritos y ajustes.")
                .setPositiveButton("Actualizar", (d, i) -> start(a))
                .setNegativeButton("Ahora no", (d, i) -> store.setUpdateLater(System.currentTimeMillis()))
                .show();
    }

    static void start(Activity a) { start(a, false); }

    /** asked: ya se le ha mandado a los ajustes a dar el permiso de instalar; no se le manda otra vez. */
    private static void start(Activity a, boolean asked) {
        if (busy) return;
        if (!asked && Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a).setTitle("Permiso para actualizar")
                    .setMessage("En la pantalla siguiente, permite a Lemonade instalar aplicaciones y vuelve atrás: "
                            + "la descarga empezará sola.")
                    .setPositiveButton("Continuar", (d, i) -> askPermission(a))
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        busy = true;
        cancelled = false;
        // A pantalla entera, para que se vea por dónde va: la descarga puede tardar
        host = a;
        Context c = a.getApplicationContext();
        progress = screen(a);
        title = progress.findViewById(R.id.updateTitle);
        percent = progress.findViewById(R.id.updatePercent);
        status = progress.findViewById(R.id.updateStatus);
        detail = progress.findViewById(R.id.updateDetail);
        bar = progress.findViewById(R.id.updateBar);
        steps[0] = progress.findViewById(R.id.updateStep1);
        steps[1] = progress.findViewById(R.id.updateStep2);
        steps[2] = progress.findViewById(R.id.updateStep3);
        ((TextView) progress.findViewById(R.id.updateVersions)).setText("De la " + installedName(a) + " a la " + new Store(a).latestName());
        again = progress.findViewById(R.id.updateMain);
        again.setText("Mostrar la pregunta otra vez");
        again.setOnClickListener(v -> {
            try {
                if (question != null) a.startActivity(question);
            } catch (RuntimeException e) {
                // Android ya no la tiene: enseguida dice cómo ha acabado
            }
        });
        Button stop = progress.findViewById(R.id.updateOther);
        stop.setText("Cancelar");
        stop.setOnClickListener(v -> cancel(c));
        progress.show();
        stop.requestFocus();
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
                        percent.setText(total > 0 ? done * 100 / total + " %" : "");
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
        if (committed < 0) { // descargando: lo nota el hilo de la descarga, que recoge
            if (detail != null) detail.setText("Cancelando…");
            return;
        }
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
        title = percent = status = detail = null;
        bar = null;
        again = null;
        question = null;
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
            stage(CONFIRM, "Descargada y comprobada. Android va a preguntarte si quieres actualizar Lemonade…");
        } finally {
            http.disconnect();
            if (!sent) {
                installer.abandonSession(id);
                new Store(c).setUpdatingTo(0);
            }
        }
    }
}
