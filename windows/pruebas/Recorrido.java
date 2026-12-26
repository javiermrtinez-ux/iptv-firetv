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
            java.io.PrintStream to = new java.io.PrintStream(new java.io.FileOutputStream(log, true), true, "UTF-8");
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
                String part = System.getProperty("parte", "");
                if (part.equals("actualizar")) update();
                else if (part.equals("vpn")) vpn();
                else if (part.equals("gestion")) {
                    start();
                    click(row(6, 200));
                    plays("Canal Dos");
                    management();
                    end();
                }
                else run();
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
        start();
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

        // Estrella en un tipo y en una carpeta: salen arriba
        javax.swing.JList<?> folders = (javax.swing.JList<?>) named("Grupos");
        until("los tipos", 5, () -> folders.getModel().getElementAt(2).equals("\u0001Deportes"));
        click(at(folders, folders.getWidth() - 20, 42 * row(folders, "\u0001Noticias") + 20));
        until("el tipo arriba", 5, () -> folders.getModel().getElementAt(2).equals("\u0001Noticias"));
        click(at(folders, folders.getWidth() - 20, 42 * row(folders, "ES | Cine") + 20));
        until("la carpeta arriba", 5, () -> folders.getModel().getElementAt(3).equals("ES | Cine"));
        until("sin cambiar de carpeta", 5, () -> list().channels.size() == 16);
        Thread.sleep(300);
        shot("07b-estrellas");
        click(at(folders, 80, 42 * 3 + 20));
        until("los de cine", 5, () -> list().channels.size() == 3);
        click(at(folders, 80, 62));
        until("todos después", 5, () -> list().channels.size() == 16);

        // Las estrellas son de la lista: llegan al servidor, y las que cambia otro aparato, aquí
        until("las estrellas en el servidor", 10, () -> get("/estrellas").equals("Noticias|ES | Cine"));
        get("/otras-estrellas");
        until("las de otro aparato", 45, () -> folders.getModel().getElementAt(2).equals("\u0001Infantil"));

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

        // Con qué se abre: el canal que se ve, aunque luego se cambie de país y de canal
        click(center(named("Más")));
        until("el menú", 5, () -> menu() != null);
        SwingUtilities.invokeAndWait(() -> ((javax.swing.JMenu) find(c -> c instanceof javax.swing.JMenu)).getItem(2).doClick());
        key(KeyEvent.VK_ESCAPE);
        click(center(shown("Cerrar el canal")));
        until("ya no se ve", 10, () -> get("/viendo").equals("0"));
        java.lang.reflect.Field beginning = MainWindow.class.getDeclaredField("beginning"), all = MainWindow.class.getDeclaredField("everything");
        java.lang.reflect.Method show = MainWindow.class.getDeclaredMethod("showChannels", java.util.List.class);
        for (java.lang.reflect.AccessibleObject o : new java.lang.reflect.AccessibleObject[] {beginning, all, show}) o.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            try {
                beginning.set(Main.window, true);
                show.invoke(Main.window, all.get(Main.window));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        plays("Deportes Uno HD");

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

        management();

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

        end();
    }

    private static void start() throws Exception {
        until("quién lo pide", 60, () -> shown("Tu nombre") != null);
        need(get("/equipos").equals("[]"), "sin nombre no se registra nada");
        click(center(button("Solicitar acceso")));
        until("que falta el nombre", 5, () -> find(c -> c instanceof JLabel l && l.isShowing() && "Escribe tu nombre".equals(l.getText())) != null);
        click(center(shown("Tu nombre")));
        type("ana");
        Thread.sleep(300);
        shot("00-nombre");
        key(KeyEvent.VK_ENTER);
        until("el código", 60, () -> named("Código") instanceof JLabel l && l.isShowing() && !l.getText().isEmpty());
        Thread.sleep(500);
        shot("01-pendiente");
        String who = get("/aprobar");
        need(who.startsWith("[\"ana \\u00b7 "), "el nombre llega al servidor, y llega " + who);
        until("los canales", 60, () -> list() != null && list().isShowing() && list().channels.size() == 16);
    }

    private static void management() throws Exception {
        relay();
        alerts();
        admin();
    }

    private static void end() {
        System.out.println("RECORRIDO BIEN");
        Window w = SwingUtilities.getWindowAncestor(list());
        w.dispatchEvent(new java.awt.event.WindowEvent(w, java.awt.event.WindowEvent.WINDOW_CLOSING));
    }

    /** El paso de la VPN sin VPN: sale desde otra dirección de esta máquina, con un servidor de nombres de mentira. */
    private static void relay() throws Exception {
        java.net.DatagramSocket names = new java.net.DatagramSocket(new java.net.InetSocketAddress("127.0.0.3", 53));
        Thread t = new Thread(() -> {
            byte[] b = new byte[512];
            while (true) try {
                java.net.DatagramPacket p = new java.net.DatagramPacket(b, b.length);
                names.receive(p);
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                o.write(b, 0, p.getLength());
                o.write(new byte[] {(byte) 0xC0, 12, 0, 1, 0, 1, 0, 0, 0, 9, 0, 4, 127, 0, 0, 1});
                byte[] a = o.toByteArray();
                a[2] |= (byte) 0x80;
                a[7] = 1;
                names.send(new java.net.DatagramPacket(a, a.length, p.getSocketAddress()));
            } catch (java.io.IOException e) {
                return;
            }
        });
        t.setDaemon(true);
        t.start();
        Relay r = new Relay(java.net.InetAddress.getByName("127.0.0.2"), java.net.InetAddress.getByName("127.0.0.3"));
        try {
            String list = read(r.address("http://prueba.lemonade:9000/salta?a=1"));
            String[] l = list.split("\n");
            need(list.startsWith("#EXTM3U") && l.length == 5, "la lista HLS llega entera por el paso");
            String base = r.address("http://prueba.lemonade:9000/hls/");
            need(l[2].equals("uno.ts") && l[3].equals(base + "dos.ts") && l[4].equals(base + "tres.ts"), "sus direcciones también van por el paso");
            need(read(base + "uno.ts").equals("/hls/uno.ts"), "un trozo del canal llega");
            need(read("http://prueba.lemonade:9000/hls/java").equals("/hls/java"), "lo que pide el programa va por el paso");
            need(((java.net.HttpURLConnection) new URL(base.replaceAll("(:\\d+/)\\w+", "$1otro") + "uno.ts").openConnection()).getResponseCode() == 403,
                    "sin el secreto no se pasa");
            need(r.address("http://127.0.0.1:1/x").equals("http://127.0.0.1:1/x"), "lo de esta máquina no va por la VPN");
        } finally {
            r.close();
            names.close();
        }
        need(get("/viendo") != null, "al cerrar el paso todo sigue como antes");
        String clean = Vpn.clean("client\nremote a 1194\nredirect-gateway def1\nup c:\\x.exe\nauth-user-pass pass.txt\n<ca>\nup\n</ca>\n# nota\nroute 1.2.3.4\n");
        need(clean.equals("client\nremote a 1194\nauth-user-pass\n<ca>\nup\n</ca>\n"), "del .ovpn se quita lo que afecta al resto del equipo");
    }

    private static String read(String url) throws Exception {
        try (java.io.InputStream in = new URL(url).openStream()) {
            return new String(in.readAllBytes(), "UTF-8");
        }
    }

    /** Un partido a menos de 15 minutos, varios a la vez y una campana: cada aviso, una sola vez. */
    private static void alerts() throws Exception {
        java.util.List<String> got = new java.util.ArrayList<>();
        Store store = new Store(Pictures.context);
        long now = System.currentTimeMillis();
        String kept = prefs().getString("matches", "[]");
        String sent = "[{\"start\":" + (now + 10 * 60000) + ",\"stop\":" + (now + 7200000) + ",\"title\":\"Betis - Celta\",\"follow\":\"LaLiga\",\"where\":\"Canal\",\"channels\":[]}]";
        prefs().edit().putString("matches", sent).apply();
        Programme p = new Programme();
        p.channel = "g1";
        p.where = "Canal Uno";
        p.title = "El gran concurso";
        p.start = now + 14 * 60000;
        p.stop = now + 3600000;
        store.toggleBell(p);
        Alerts a = new Alerts(store, (title, text, open) -> got.add(title + " / " + text));
        a.check(now);
        a.check(now + 30000);
        System.out.println(got);
        need(got.stream().filter(s -> s.startsWith("Betis - Celta / En 10 min")).count() == 1, "el partido avisa una vez");
        need(got.stream().filter(s -> s.startsWith("El gran concurso / En 14 min · Canal Uno")).count() == 1, "la campana avisa una vez");
        store.toggleBell(p);
        prefs().edit().putString("matches", kept).apply();

        click(center(named("Más")));
        until("el menú", 5, () -> menu() != null);
        click(center(item("Mis avisos")));
        until("mis avisos", 5, () -> text("Título de la ventana").equals("Mis avisos"));
        click(center(shown("1 hora antes") != null ? shown("1 hora antes") : button("Añadir otro aviso")));
        until("los momentos", 5, () -> menu() != null);
        click(center(item("1 hora antes")));
        Thread.sleep(400);
        shot("24-mis-avisos");
        click(center(button("Guardar")));
        until("el aviso guardado", 10, () -> store.ownAlerts() && store.alertTimes().contains("60"));
    }

    private static void admin() throws Exception {
        get("/otro");
        java.awt.Point p = center(named("Más"));
        robot.mouseMove(p.x, p.y);
        robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
        until("la contraseña", 5, () -> shown("Contraseña") != null);
        Thread.sleep(500);
        type("clave de prueba");
        key(KeyEvent.VK_ENTER);
        until("Administración", 15, () -> text("Administración").equals("Pendientes de aprobar: 1"));
        Thread.sleep(500);
        shot("25-administracion");
        click(center(shown("Fila Tele del salón")));
        until("sus opciones", 5, () -> menu() != null);
        click(center(item("Aprobar y asignar lista")));
        until("las listas", 5, () -> shown("Lista Demo") != null);
        Thread.sleep(300);
        shot("26-asignar-lista");
        click(center(shown("Lista Demo")));
        until("aprobada", 10, () -> text("Administración").equals("Pulsa un dispositivo para cambiarlo"));
        need(!get("/estado").contains("pending"), "el servidor la tiene aprobada");
        click(center(find(c -> c instanceof AbstractButton b && b.isShowing() && b.getText().startsWith("Listas"))));
        until("las listas", 5, () -> shown("Fila Demo") != null);
        click(center(button("Añadir lista")));
        until("lista nueva", 5, () -> shown("Dirección") != null);
        Thread.sleep(400);
        type("casa");
        key(KeyEvent.VK_ENTER);
        until("dice lo que falta", 5, () -> text("Falta").startsWith("La dirección debe"));
        shot("27-lista-nueva");
        key(KeyEvent.VK_ESCAPE);
        until("cerrada", 5, () -> dialogs() == 0);
        click(center(shown("Fila Demo")));
        until("sus opciones", 5, () -> menu() != null);
        click(center(item("Avisos")));
        until("los avisos de la lista", 5, () -> button("Elegir equipos y torneos") != null);
        Thread.sleep(300);
        click(center(button("Elegir equipos y torneos")));
        until("los equipos", 5, () -> shown("Europa League") != null);
        click(center(shown("Europa League")));
        shot("28-equipos");
        click(center(button("Guardar")));
        Thread.sleep(400);
        shot("29-avisos-lista");
        click(center(button("Guardar")));
        until("guardado en la lista", 10, () -> get("/estado").contains("Europa League"));
        need(dialogs() == 0, "sin avisos de error");
        click(center(button("Canales")));
        until("de vuelta a los canales", 5, () -> list().isShowing());
        plays("Canal Dos");
    }

    /** Con un OpenVPN de verdad en otra máquina: un canal que solo existe al otro lado, y el resto del equipo, fuera. */
    private static void vpn() throws Exception {
        start();
        need(!named("VPN").isVisible(), "sin VPN en el servidor no sale el botón");
        get("/vpn");
        until("la lista de la prueba", 90, () -> list().channels.size() == 2 && named("VPN").isVisible());
        need(!reaches(), "el canal no existe fuera de la VPN");
        click(center(named("VPN")));
        until("la pregunta de instalar", 20, () -> button("Instalar") != null);
        Thread.sleep(400);
        shot("30-instalar-vpn");
        click(center(button("Instalar")));
        vpnState("VPN ON", 240);
        click(row(1, 200));
        plays("Solo por la VPN");
        shot("31-canal-por-la-vpn");
        need(!reaches(), "el resto del equipo no va por la VPN");
        click(center(named("VPN")));
        vpnState("VPN OFF", 10);
        until("sin VPN el canal se corta", 60, () -> !text("Estado del canal").isBlank());
        get("/clave-mala");
        click(row(0, 200));
        plays("Sin VPN");
        click(center(named("VPN")));
        until("la clave mala se dice", 60, () -> text("Texto de la ventana").contains("rechaza el usuario"));
        shot("32-vpn-clave-mala");
        key(KeyEvent.VK_ESCAPE);
        vpnState("VPN OFF", 5);
        plays("Sin VPN");
        end();
    }

    private static void vpnState(String text, int seconds) throws Exception {
        until(text, seconds, () -> {
            if (dialogs() > 0 && text("Título de la ventana").equals("VPN sin conectar")) {
                System.out.println("La app dice: " + text("Texto de la ventana"));
                throw new IllegalStateException("La VPN no conecta");
            }
            return ((AbstractButton) named("VPN")).getText().equals(text);
        });
    }

    private static boolean reaches() {
        try (java.net.Socket s = new java.net.Socket(java.net.Proxy.NO_PROXY)) {
            s.connect(new java.net.InetSocketAddress("10.99.0.1", 9001), 4000);
            return true;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /** Se abre la versión anterior, se actualiza con el botón y se comprueba la que vuelve sola: es este mismo recorrido. */
    private static void update() throws Exception {
        if (Update.code() < Integer.getInteger("nueva")) {
            until("la versión nueva", 60, () -> find(c -> c instanceof AbstractButton b && b.isShowing() && b.getText().startsWith("Actualizar a la")) != null);
            Thread.sleep(500);
            click(center(find(c -> c instanceof AbstractButton b && b.isShowing() && b.getText().startsWith("Actualizar a la"))));
            until("la pregunta", 5, () -> button("Actualizar") != null);
            Thread.sleep(300);
            shot("33-actualizar");
            click(center(button("Actualizar")));
            until("la descarga", 10, () -> !text("Paso").isEmpty());
            shot("34-actualizando");
            until("la descarga entera", 60, () -> text("Paso").startsWith("Instalando"));
            Thread.sleep(60000); // el programa se cierra antes
            throw new AssertionError("No se ha cerrado para instalar");
        }
        until("dice que se ha actualizado", 30, () -> text("Título de la ventana").equals("Actualizada"));
        Thread.sleep(500);
        shot("35-actualizada");
        key(KeyEvent.VK_ESCAPE);
        end();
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

    private static int row(javax.swing.JList<?> list, String name) {
        for (int i = 0; i < list.getModel().getSize(); i++) if (name.equals(list.getModel().getElementAt(i))) return i;
        throw new AssertionError("No está: " + name);
    }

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

    /** El que se ve; de las ventanas ya cerradas queda rastro. */
    private static String text(String name) { return (shown(name) != null ? shown(name) : named(name)) instanceof JLabel l ? l.getText() : ""; }

    private static Component find(java.util.function.Predicate<Component> wanted) {
        Window front = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        Component there = front == null ? null : find(front, wanted); // con dos ventanas abiertas, la de delante
        if (there != null) return there;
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
