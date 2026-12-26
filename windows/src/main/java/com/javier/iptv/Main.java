package com.javier.iptv;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;

/** Arranque: una sola ventana abierta a la vez y los fallos, a un registro sin direcciones. */
public final class Main {
    private static File folder;
    private static FileLock lock; // se suelta al cerrar el programa

    private Main() {}

    static MainWindow window;

    public static void main(String[] args) throws Exception {
        String local = System.getenv("LOCALAPPDATA");
        folder = new File(System.getProperty("datos", local != null ? local + "\\Lemonade" : System.getProperty("user.home") + "/.lemonade"));
        folder.mkdirs();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> log("Fallo en " + t.getName(), e));
        lock = FileChannel.open(new File(folder, "abierta").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock();
        Context context = new Context(folder);
        System.setProperty("sun.awt.noerasebackground", "true"); // sin parpadeos en el vídeo al cambiar de tamaño
        SwingUtilities.invokeAndWait(() -> {
            Theme.apply(context);
            // Los menús y las ayudas, en su propia ventana: si no, quedarían por debajo del vídeo
            JPopupMenu.setDefaultLightWeightPopupEnabled(false);
            ToolTipManager.sharedInstance().setLightWeightPopupEnabled(false);
            if (lock == null) {
                if (!wake()) JOptionPane.showMessageDialog(null, "Lemonade ya está abierta. Búscala en la barra de tareas.", "Lemonade", JOptionPane.INFORMATION_MESSAGE);
                System.exit(0);
            }
            window = new MainWindow(context, folder);
            window.open(args.length > 0 && args[0].equals("--fondo"));
            listen(window::front);
        });
    }

    /** Si se abre otra vez, la que ya está abierta se pone delante: puede estar solo junto al reloj. */
    private static void listen(Runnable front) {
        try {
            ServerSocket door = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
            Files.writeString(new File(folder, "puerta").toPath(), String.valueOf(door.getLocalPort()));
            Thread t = new Thread(() -> {
                while (true) try (Socket s = door.accept()) {
                    s.getOutputStream().write('L');
                    Ui.later(front);
                } catch (IOException e) {
                    return;
                }
            }, "puerta");
            t.setDaemon(true);
            t.start();
        } catch (IOException e) {
            log("Puerta", e);
        }
    }

    private static boolean wake() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), Integer.parseInt(Files.readString(new File(folder, "puerta").toPath()).trim())), 2000);
            s.setSoTimeout(2000);
            return s.getInputStream().read() == 'L';
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    static String version() {
        try (java.io.InputStream in = Main.class.getResourceAsStream("/version.txt")) {
            String v = new String(in.readAllBytes()).trim();
            return v.endsWith(".0") ? "de prueba" : v;
        } catch (IOException e) {
            return "de prueba";
        }
    }

    /** El VLC que viene con el programa, al lado del .exe; null fuera del instalado, y entonces vale el del equipo. */
    static File vlcFolder() { return beside("vlc"); }

    /** Algo que se instala al lado del programa; null si no está. */
    static File beside(String name) {
        String exe = System.getProperty("jpackage.app-path");
        File f = exe == null ? null : new File(new File(exe).getParentFile(), name.replace('/', File.separatorChar));
        return f != null && f.exists() ? f : null;
    }

    /** Los mensajes de error pueden traer la dirección de la lista, con el usuario y la contraseña: se quitan. */
    static synchronized void log(String what, Throwable e) {
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        String text = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS) + " " + version() + " " + what + "\n"
                + w.toString().replaceAll("\\w+://\\S+", "(dirección)") + "\n";
        System.err.print(text);
        try {
            Path file = new File(folder, "registro.txt").toPath();
            if (Files.exists(file) && Files.size(file) > 500_000) Files.delete(file);
            Files.writeString(file, text, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | UncheckedIOException x) {
            // Sin sitio donde apuntarlo
        }
    }
}
