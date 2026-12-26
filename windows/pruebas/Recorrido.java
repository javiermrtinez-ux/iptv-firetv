package com.javier.iptv;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

/**
 * Recorre el programa instalado como lo haría una persona, con ratón y teclado de verdad, y guarda una captura de cada
 * pantalla. Se engancha desde fuera (-javaagent): el programa que se entrega no lleva nada de esto.
 */
public final class Recorrido {
    private static File out;
    private static Robot robot;

    public static void premain(String folder) {
        out = new File(folder);
        out.mkdirs();
        String log = System.getProperty("recorrido.log");
        if (log != null) try { // un programa de ventanas no tiene consola donde escribir
            java.io.PrintStream to = new java.io.PrintStream(new java.io.FileOutputStream(log), true, "UTF-8");
            System.setOut(to);
            System.setErr(to);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        new Thread(() -> {
            int code = 1;
            try {
                robot = new Robot();
                robot.setAutoDelay(40);
                run();
                code = 0;
            } catch (Throwable e) {
                e.printStackTrace();
                try {
                    shot("error");
                } catch (Exception x) {
                    x.printStackTrace();
                }
            }
            if (code != 0) Runtime.getRuntime().halt(code);
        }, "recorrido").start();
    }

    private static void run() throws Exception {
        until("el código", 60, () -> named("Código") instanceof JLabel l && l.isShowing() && !l.getText().isEmpty());
        Thread.sleep(500);
        shot("01-pendiente");
        System.out.println("Equipo: " + get("/aprobar"));

        until("los canales", 60, () -> list() != null && list().isShowing() && list().channels.size() == 16);
        until("lo que echan", 60, () -> list().onAir.size() >= 15);
        Thread.sleep(500);
        shot("02-canales");

        click(row(0, 200));
        plays("Deportes Uno HD");
        shot("03-canal-en-la-ventana");
        need(get("/viendo").equals("1"), "una sola conexión, y hay " + get("/viendo"));

        // Pantalla completa con doble clic en el vídeo, sin volver a conectar
        doubleClick(center(screen()));
        until("pantalla completa", 10, () -> full());
        Thread.sleep(700);
        robot.mouseMove(300, 300);
        robot.mouseMove(340, 320);
        Thread.sleep(700);
        moving("a pantalla completa");
        shot("04-pantalla-completa-barra");
        Thread.sleep(4500);
        need(!bar().isVisible(), "la barra se quita sola");
        shot("05-pantalla-completa");
        need(get("/viendo").equals("1"), "la pantalla completa no abre otra conexión");
        key(KeyEvent.VK_DOWN);
        plays("Deportes Dos ᶠʰᵈ");
        key(KeyEvent.VK_ESCAPE);
        until("volver a la ventana", 10, () -> !full());
        Thread.sleep(1000);
        moving("de vuelta en la ventana");

        // Pausa y seguir
        key(KeyEvent.VK_SPACE);
        until("la pausa", 5, () -> text("Estado del canal").equals("En pausa"));
        key(KeyEvent.VK_SPACE);
        plays("Deportes Dos ᶠʰᵈ");

        // Idiomas
        click(center(shown("Idioma y subtítulos")));
        until("el menú de idiomas", 10, () -> menu() != null);
        Thread.sleep(400);
        shot("06-idiomas");
        need(menuHas("Sonido: Inglés"), "sale el sonido en inglés");
        key(KeyEvent.VK_ESCAPE);

        // Favoritos
        click(row(2, list().getWidth() - 30));
        click(row(5, list().getWidth() - 30));
        click(at(named("Grupos"), 80, 20));
        until("dos favoritos", 5, () -> list().channels.size() == 2);
        Thread.sleep(400);
        shot("07-favoritos");
        click(at(named("Grupos"), 80, 62));
        until("todos otra vez", 5, () -> list().channels.size() == 16);

        // Buscar sin acento
        click(center(named("Buscar")));
        type("futbol");
        until("el buscador", 5, () -> list().channels.size() == 1);
        Thread.sleep(300);
        shot("08-buscar");
        key(KeyEvent.VK_ESCAPE);
        until("fin de la búsqueda", 5, () -> list().channels.size() == 16);

        // País
        click(center(named("País")));
        until("los países", 5, () -> menu() != null);
        Thread.sleep(300);
        shot("09-pais");
        key(KeyEvent.VK_ESCAPE);

        // Guía
        click(center(button("Guía")));
        until("la parrilla", 60, () -> ((Timeline) named("Parrilla")).lines().size() >= 15);
        Thread.sleep(700);
        shot("10-guia-con-canal");
        click(center(shown("Cerrar el canal")));
        until("sin conexión", 10, () -> get("/viendo").equals("0"));
        Timeline t = (Timeline) named("Parrilla");
        Programme second = t.lines().get(1).programmes.get(1);
        Rectangle p = t.place(1, second);
        click(at(t, p.x + 30, p.y + 25));
        Thread.sleep(700);
        shot("11-guia-programa");
        click(center(button("Cine")));
        until("solo cine", 10, () -> t.lines().size() == 2 || t.lines().size() == 3);
        Thread.sleep(400);
        shot("12-guia-cine");
        click(center(button("Todo")));
        click(center(button("Mañana")));
        Thread.sleep(1200);
        shot("13-guia-manana");
        click(center(button("Lo que sigo")));
        Thread.sleep(1200);
        shot("14-lo-que-sigo");
        click(center(button("Ver ahora")));
        plays("Deportes Uno HD");
        shot("15-partido");

        // Oscuro
        click(center(button("Canales")));
        click(center(named("Más")));
        until("el menú", 5, () -> menu() != null);
        Thread.sleep(300);
        shot("16-menu");
        click(center(item("Aspecto oscuro")));
        Thread.sleep(1500);
        moving("tras cambiar el aspecto");
        shot("17-oscuro");
        click(center(button("Guía")));
        Thread.sleep(1200);
        shot("18-guia-oscuro");
        click(center(button("Canales")));

        // La lista se descarga otra vez encima de la guardada
        click(center(named("Más")));
        until("el menú", 5, () -> menu() != null);
        click(center(item("Actualizar la lista")));
        Thread.sleep(3000);
        need(dialogs() == 0, "la lista se actualiza sin avisos");

        // Un canal caído lo dice y se puede seguir con otro
        get("/caer");
        click(row(1, 200));
        until("el aviso de canal caído", 60, () -> text("Estado del canal").startsWith("No se puede reproducir"));
        shot("19-canal-caido");
        click(row(0, 200));
        plays("Deportes Uno HD");

        // El reproductor falla en este equipo: se pasa solo al siguiente modo, se dice y se recuerda
        decisions();
        Player.Mode good = Player.MODES[0], broken = new Player.Mode(good.start(), new String[] {":codec=none"});
        Player.MODES[0] = broken;
        click(row(3, 200));
        until("optimizando", 40, () -> text("Estado del canal").equals("Optimizando el rendimiento…"));
        shot("20-optimizando");
        plays("Fútbol 24h");
        until("se recuerda el modo", 60, () -> prefs().getInt("modo", 0) == 1);
        click(row(4, 200));
        plays("Ajeno Sport 3");

        // Ningún modo puede: se dice y no se sigue probando
        Player.Mode soft = Player.MODES[1], third = Player.MODES[2];
        Player.MODES[1] = broken;
        Player.MODES[2] = new Player.Mode(third.start(), broken.media());
        click(row(5, 200));
        until("ningún modo puede", 90, () -> text("Estado del canal").startsWith("No se puede reproducir (este equipo"));
        until("sin conexión tras rendirse", 10, () -> get("/viendo").equals("0"));
        shot("21-ningun-modo");
        Player.MODES[1] = soft;
        Player.MODES[2] = new Player.Mode(third.start(), third.media());
        // El tercero, con otra salida de vídeo: se arranca VLC de nuevo en la misma ventana
        Player.MODES[1] = broken;
        click(row(6, 200));
        until("el tercer modo", 40, () -> text("Estado del canal").equals("Optimizando el rendimiento…"));
        plays("Canal Dos");
        Player.MODES[0] = good;
        Player.MODES[1] = soft;

        // El administrador cambia la lista por una del tamaño de la de verdad
        get("/grande");
        until("la lista grande", 90, () -> list().channels.size() == 8151);
        Thread.sleep(1000);
        long began = System.nanoTime();
        SwingUtilities.invokeAndWait(() -> list().ensureIndexIsVisible(8000));
        SwingUtilities.invokeAndWait(() -> {});
        System.out.println("Lista grande: saltar al final " + (System.nanoTime() - began) / 1000000 + " ms");
        moving("con la lista grande");
        shot("22-lista-grande");

        // Bloqueado: se corta y no queda nada
        get("/bloquear");
        until("el bloqueo", 60, () -> text("Aviso").equals("Equipo bloqueado"));
        until("sin conexión", 10, () -> get("/viendo").equals("0"));
        shot("23-bloqueado");

        System.out.println("RECORRIDO BIEN");
        Window w = SwingUtilities.getWindowAncestor(list());
        w.dispatchEvent(new java.awt.event.WindowEvent(w, java.awt.event.WindowEvent.WINDOW_CLOSING));
    }

    // Comprobaciones

    private static android.content.SharedPreferences prefs() {
        return Pictures.context.getSharedPreferences("iptv", android.content.Context.MODE_PRIVATE);
    }

    /** Lo que cuesta provocar de verdad: imágenes perdidas, parones y fallos que no son del equipo. */
    private static void decisions() {
        Tuning t = new Tuning(3, 0);
        t.channel("a");
        t.connect(0);
        need(t.sample(60000, 0, 0, 0, true, true) == Tuning.Verdict.NOTHING, "sin datos no se culpa al equipo");
        need(t.sample(60000, 9, 0, 0, false, true) == Tuning.Verdict.NOTHING, "una radio no cuenta como fallo");
        t.connect(0);
        t.sample(2000, 10, 50, 0, true, true);
        need(t.sample(32000, 99, 850, 100, true, true) == Tuning.Verdict.GOOD, "perder un 11 % se aguanta");
        t.sample(34000, 100, 900, 100, true, true);
        need(t.sample(64000, 200, 1500, 250, true, true) == Tuning.Verdict.BAD, "perder un 20 % no");
        t.connect(0);
        t.sample(2000, 10, 50, 0, true, true);
        t.sample(30000, 99, 60, 500, true, false);
        need(t.sample(34000, 100, 160, 505, true, true) == Tuning.Verdict.NOTHING, "minimizada no cuenta");
        need(!t.froze(100), "un parón sin datos es de la red");
        need(!t.froze(200) && t.froze(300), "al segundo parón con datos se cambia");
        need(t.next("a") && t.mode == 1 && t.next("a") && t.mode == 2 && !t.next("a"), "prueba cada modo una vez");
        t.channel("a");
        need(!t.froze(400) && !t.froze(500), "no vuelve a empezar con ese canal");
    }

    /** El canal está puesto, sin avisos, y en la pantalla se ve una imagen que se mueve. */
    private static void plays(String name) throws Exception {
        until("que se vea " + name, 40, () -> text("Canal en marcha").equals(name) && text("Estado del canal").isBlank() || full() && screen().isShowing()
                && SwingUtilities.getWindowAncestor(list()) instanceof javax.swing.JFrame f && f.getTitle().startsWith(name));
        moving(name);
    }

    /** Se mira la pantalla de verdad, no lo que diga VLC. */
    private static void moving(String when) throws Exception {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end) {
            BufferedImage a = video();
            Thread.sleep(400);
            BufferedImage b = video();
            Set<Integer> colors = new HashSet<>();
            int changed = 0;
            for (int x = 4; x < a.getWidth(); x += 9) for (int y = 4; y < a.getHeight() * 3 / 4; y += 9) {
                colors.add(a.getRGB(x, y) & 0xE0E0E0);
                if (a.getRGB(x, y) != b.getRGB(x, y)) changed++;
            }
            if (colors.size() > 6 && changed > 5) return;
        }
        throw new AssertionError("No se ve el vídeo en movimiento: " + when);
    }

    private static BufferedImage video() {
        Component s = screen();
        return robot.createScreenCapture(new Rectangle(s.getLocationOnScreen(), s.getSize()));
    }

    private static boolean full() {
        Component s = screen();
        return s.isShowing() && s.getSize().equals(Toolkit.getDefaultToolkit().getScreenSize()) && s.getLocationOnScreen().equals(new Point(0, 0));
    }

    private static void need(boolean ok, String what) {
        if (!ok) throw new AssertionError("Se esperaba: " + what);
        System.out.println("bien: " + what);
    }

    interface Check { boolean ok() throws Exception; }

    private static void until(String what, int seconds, Check check) throws Exception {
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = new boolean[1];
            Exception[] failed = new Exception[1];
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ok[0] = check.ok();
                } catch (Exception e) {
                    failed[0] = e;
                }
            });
            if (failed[0] != null) throw failed[0];
            if (ok[0]) {
                System.out.println("bien: " + what);
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("No llega: " + what);
    }

    // Piezas de la pantalla

    private static ChannelList list() { return (ChannelList) named("Canales"); }

    private static Component screen() { return find(c -> c instanceof java.awt.Canvas); }

    private static Component bar() { return find(c -> c instanceof Window && "Barra del reproductor".equals(c.getName())); }

    private static Component menu() { return find(c -> c instanceof javax.swing.JPopupMenu && c.isShowing()); }

    private static boolean menuHas(String text) { return item(text) != null; }

    private static Component item(String text) {
        return find(c -> c instanceof javax.swing.JMenuItem i && i.isShowing() && i.getText().equals(text));
    }

    private static int dialogs() {
        int n = 0;
        for (Window w : Window.getWindows()) if (w instanceof javax.swing.JDialog && w.isShowing()) n++;
        return n;
    }

    private static Component button(String text) { return find(c -> c instanceof AbstractButton b && b.isShowing() && text.equals(b.getText())); }

    private static Component named(String name) { return find(c -> name.equals(c.getName())); }

    private static Component shown(String name) { return find(c -> name.equals(c.getName()) && c.isShowing()); }

    private static String text(String name) { return named(name) instanceof JLabel l ? l.getText() : ""; }

    private static Component find(java.util.function.Predicate<Component> wanted) {
        for (Window w : Window.getWindows()) {
            Component c = find(w, wanted);
            if (c != null) return c;
        }
        return null;
    }

    private static Component find(Component c, java.util.function.Predicate<Component> wanted) {
        if (wanted.test(c)) return c;
        if (c instanceof Container k) for (Component x : k.getComponents()) {
            Component f = find(x, wanted);
            if (f != null) return f;
        }
        return null;
    }

    private static Point row(int i, int x) { return at(list(), x, i * 66 + 33); }

    private static Point at(Component c, int x, int y) {
        if (c instanceof JComponent j) {
            try {
                SwingUtilities.invokeAndWait(() -> j.scrollRectToVisible(new Rectangle(x, y - 10, 1, 20)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        Point p = c.getLocationOnScreen();
        return new Point(p.x + x, p.y + y);
    }

    private static Point center(Component c) {
        if (c == null) throw new AssertionError("Falta un botón");
        Point p = c.getLocationOnScreen();
        return new Point(p.x + c.getWidth() / 2, p.y + c.getHeight() / 2);
    }

    // Manos

    private static void click(Point p) throws Exception {
        robot.mouseMove(p.x, p.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        Thread.sleep(600); // más que un doble clic
    }

    private static void doubleClick(Point p) {
        robot.mouseMove(p.x, p.y);
        for (int i = 0; i < 2; i++) {
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        }
    }

    private static void key(int code) throws Exception {
        robot.keyPress(code);
        robot.keyRelease(code);
        Thread.sleep(300);
    }

    private static void type(String s) throws Exception {
        for (char c : s.toCharArray()) key(KeyEvent.getExtendedKeyCodeForChar(c));
    }

    private static void shot(String name) throws Exception {
        ImageIO.write(robot.createScreenCapture(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize())), "png", new File(out, name + ".png"));
        System.out.println("captura " + name);
    }

    private static String get(String path) throws Exception {
        try (java.io.InputStream in = new URL("http://127.0.0.1:9000" + path).openStream()) {
            return new String(in.readAllBytes(), "UTF-8");
        }
    }
}
