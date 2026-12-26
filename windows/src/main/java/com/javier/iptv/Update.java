package com.javier.iptv;

import java.awt.Dimension;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import javax.swing.BoxLayout;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import org.json.JSONObject;

/**
 * Versiones nuevas: del servidor propio y, si no la tiene, de GitHub. Se descarga, se comprueba y la pone el instalador;
 * al acabar, haya ido bien o mal, la app se abre y lo dice.
 */
final class Update {
    private static final String FROM = System.getProperty("actualizaciones", "https://tv.dutifri.com/windows/ "
            + "https://github.com/javiermrtinez-ux/iptv-firetv/releases/download/windows/");
    private static final int MAX = 200 << 20;
    /** La parte pública de la firma de la APK (secreto FIRMA): solo GitHub puede firmar versiones, ver windows/firmar.sh. */
    private static final String KEY = ""
            + "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAr+8wKk7yI2EGSkSaBd97UfIk3AzA4ZpfPXXABMac5O81gVGzpW7fzTf8"
            + "3ACb41UIcFeWSXegGLZ2BPOHxinoS3fnjp2tu0vc+i50Ych8iXDzmUEO8x8zNJ7Eq1mgM9ubVI9+Q9ur8rVTnkcBObu9jfn0CUtj"
            + "b93xlWpCzxzTBU9akegymnLpi7nOd0rREx1o1XOhBJgsE8uan4acXgZHsn7bQEVztSrqv+JUc95g3rjjtKecBLpNdoFptmZ3/mz9"
            + "/DBzmth38U2iEh8MNMqJEZkls6qnQDDxc4Z4SKAUTxKjtm30WaBwQ5TP9dcEdFAYKPrUAcaK4oSUx764rSPqTHp0fYiPaSUoajgM"
            + "6KzQvBLnLuq2+71MxPG4mntFeOOjuGXR8KqYeYDExGKo7mLUJW1mCd1Bjo4lrDLF24K03ytitc2m09TIRfsaPshsMeE0UUGnCg9w"
            + "/sblMO0hReIF4tGnEgernzoNfaPlimTFlwcrTeqwDf5+jdBW/nMwZLTXAgMBAAE=";

    record Version(int code, String name, String sum, String from) {}

    private final Store store;
    private final File folder;
    private final Runnable quit;
    private boolean busy;
    private volatile boolean cancelled;

    Update(Store store, File data, Runnable quit) {
        this.store = store;
        this.folder = new File(data, "actualizar");
        this.quit = quit;
    }

    static int code() {
        String v = Main.version();
        return v.matches("\\d+\\.\\d+\\.\\d+") ? Integer.parseInt(v.substring(v.lastIndexOf('.') + 1)) : Integer.MAX_VALUE;
    }

    /** La más nueva que haya publicada, o null si ya se tiene o no se puede saber. */
    static Version find() {
        Version best = null;
        for (String from : FROM.trim().split("\\s+")) {
            try {
                HttpURLConnection c = open(from + "version.json");
                try (InputStream in = c.getInputStream()) {
                    JSONObject o = new JSONObject(new String(in.readNBytes(4096), StandardCharsets.UTF_8));
                    Version v = new Version(o.getInt("code"), o.getString("name"), o.getString("sha256"), from);
                    if (!signed(v, o.optString("firma"), KEY)) throw new IOException("Versión sin firmar");
                    if (v.code > code() && (best == null || v.code > best.code)) best = v;
                }
            } catch (IOException | RuntimeException e) {
                // El servidor todavía no la tiene, o no hay conexión: se mira en el siguiente
            }
        }
        return best;
    }

    /** Que el archivo esté en el servidor no basta: tiene que llevar la firma, que en el servidor no está. */
    static boolean signed(Version v, String signature, String key) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(key))));
            s.update(("lemonade-windows\n" + v.code + "\n" + v.name + "\n" + v.sum + "\n").getBytes(StandardCharsets.UTF_8));
            return s.verify(Base64.getDecoder().decode(signature));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", Store.USER_AGENT);
        if (c.getResponseCode() != 200) throw new IOException("Respuesta " + c.getResponseCode());
        return c;
    }

    /** Cómo acabó la última, si se acaba de hacer una. */
    void finished(Window over, Runnable retry) {
        int wanted = store.updatingTo();
        if (wanted == 0) return;
        store.setUpdatingTo(0);
        clean();
        if (code() >= wanted) Forms.tell(over, "Actualizada", "Ya tienes la versión " + Main.version());
        else if (Forms.ask(over, "No se ha actualizado", "El instalador no ha podido cambiar los archivos. Sigues con la versión " + Main.version()
                + ", que funciona igual.", "Reintentar")) retry.run();
    }

    private void clean() {
        File[] old = folder.listFiles();
        if (old != null) for (File f : old) f.delete();
    }

    /** Pregunta, descarga con su progreso y deja paso al instalador. */
    void start(Window over, Version v) {
        if (busy || !Forms.ask(over, "Versión " + v.name + " disponible", "Tienes la " + Main.version()
                + ". Se descarga, Lemonade se cierra y se vuelve a abrir sola cuando esté instalada.", "Actualizar")) return;
        busy = true;
        cancelled = false;
        JProgressBar bar = new JProgressBar(0, 1000);
        bar.setPreferredSize(new Dimension(380, 8));
        Ui.Text step = new Ui.Text("Descargando 0 %", Theme.strong(15), () -> Theme.fg);
        step.setName("Paso");
        JPanel box = Ui.clear(null);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        FollowPicker.left(step, bar);
        box.add(step);
        box.add(javax.swing.Box.createVerticalStrut(10));
        box.add(bar);
        JDialog[] d = new JDialog[1];
        d[0] = Forms.window(over, "Actualizando Lemonade", "1. Descargar   2. Comprobar   3. Instalar", box,
                new Btn(Btn.Kind.NORMAL, null, "Cancelar", () -> d[0].dispose()));
        d[0].addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { cancelled = true; }
        });
        new Thread(() -> {
            String problem = "";
            try {
                File exe = download(v, done -> Ui.later(() -> {
                    bar.setValue(done);
                    step.setText(done < 1000 ? "Descargando " + done / 10 + " %" : "Comprobando la descarga");
                }));
                if (cancelled) return;
                Ui.later(() -> step.setText("Instalando. Lemonade se cierra y vuelve sola"));
                Thread.sleep(1200);
                if (cancelled) return;
                install(v, exe);
                Ui.later(quit);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Store.UserError e) {
                problem = e.getMessage();
            } catch (IOException | RuntimeException e) {
                Main.log("Actualización", e);
                problem = "La descarga no ha terminado. Revisa la conexión";
            } finally {
                String why = problem;
                Ui.later(() -> {
                    busy = false;
                    boolean dropped = cancelled;
                    if (why.isEmpty() || dropped) return;
                    d[0].dispose();
                    if (Forms.ask(over, "No se ha actualizado", why + ". Sigues con la versión " + Main.version() + ".", "Reintentar")) start(over, v);
                });
            }
        }, "actualización").start();
        d[0].setVisible(true);
    }

    private interface Progress { void at(int thousandths); }

    private File download(Version v, Progress progress) throws IOException {
        folder.mkdirs();
        clean();
        File exe = new File(folder, "Lemonade-Windows.exe");
        HttpURLConnection c = open(v.from + exe.getName());
        long size = c.getContentLengthLong(), done = 0;
        MessageDigest sum;
        try {
            sum = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(exe.toPath())) {
            byte[] b = new byte[65536];
            for (int n, last = -1; (n = in.read(b)) > 0 && !cancelled; ) {
                out.write(b, 0, n);
                sum.update(b, 0, n);
                if ((done += n) > MAX) throw new Store.UserError("El archivo publicado no es el esperado");
                int at = size > 0 ? (int) Math.min(999, done * 1000 / size) : 0;
                if (at != last) progress.at(last = at);
            }
        }
        if (cancelled) return exe;
        progress.at(1000);
        if (!HexFormat.of().formatHex(sum.digest()).equalsIgnoreCase(v.sum)) {
            exe.delete();
            throw new Store.UserError("La descarga ha llegado dañada");
        }
        return exe;
    }

    /** El instalador espera a que este programa se cierre, instala y lo vuelve a abrir (ver instalador.iss). */
    private void install(Version v, File exe) throws IOException {
        if (System.getProperty("jpackage.app-path") == null) throw new Store.UserError("Esta copia no está instalada");
        store.setUpdatingTo(v.code);
        new ProcessBuilder(exe.getPath(), "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/actualiza=1",
                "/LOG=" + new File(folder.getParentFile(), "instalador.log").getPath()).directory(folder.getParentFile())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    }
}
