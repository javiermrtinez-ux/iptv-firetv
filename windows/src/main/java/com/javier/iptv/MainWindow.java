package com.javier.iptv;

import android.content.Context;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.awt.KeyboardFocusManager;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import uk.co.caprica.vlcj.player.embedded.fullscreen.FullScreenStrategy;
import uk.co.caprica.vlcj.player.embedded.fullscreen.adaptive.AdaptiveFullScreenStrategy;

/** La ventana: canales o guía a la izquierda y el canal que se ve a la derecha, o solo el canal a pantalla completa. */
final class MainWindow {
    static final String ALL = "Todos los canales", FAV = "★ Favoritos";

    private final Context context;
    private final Store store;
    private final JFrame frame = new JFrame("Lemonade");
    private final Player player;
    private final SidePanel side;
    private final Overlay overlay;
    private final FullScreenStrategy fullScreen;
    private final GuideView guide;
    private final ChannelList channels;
    private final GroupList groups = new GroupList(this::groupChosen, this::starFolder);
    private final JTextField search = new JTextField();
    private final Btn channelsTab, guideTab, country;
    private final JPanel top = Ui.clear(null), setup, browser = Ui.clear(new BorderLayout(14, 0));
    private final CardLayout cards = new CardLayout();
    private final JPanel body = Ui.clear(cards);
    private final Ui.Text status = new Ui.Text(" ", Theme.text(13), () -> Theme.muted);
    private final Ui.Text setupTitle = new Ui.Text("", Theme.strong(24), () -> Theme.fg), setupCode = new Ui.Text("", Theme.strong(44), () -> Theme.fg);
    private final Ui.Text setupText = new Ui.Text("", Theme.text(15), () -> Theme.muted);
    private final JTextField setupName = new JTextField(new javax.swing.text.PlainDocument() {
        @Override
        public void insertString(int at, String s, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
            if (s != null) super.insertString(at, s.substring(0, Math.min(s.length(), Math.max(0, 24 - getLength()))), a);
        }
    }, "", 0);
    private final Ui.Text setupWrong = new Ui.Text(" ", Theme.text(13), () -> Theme.bad);
    private final Btn setupRetry = new Btn(Btn.Kind.PRIMARY, null, "Reintentar", this::retry);
    private final ExecutorService lists = background("lista"), guides = background("guia");
    private final Timer poll = new Timer(30000, e -> sync()), minute = new Timer(60000, e -> everyMinute());

    private List<Channel> everything = new ArrayList<>(), mine = new ArrayList<>();
    private Map<String, Integer> sizes = new HashMap<>();
    private Set<String> favorites, starred;
    private Folders folders = new Folders(new ArrayList<>(), false);
    private boolean beginning = true;
    private String group = ALL, problem = "";
    private boolean syncing, loading, full, guideShown, setupShown = true, filling, guideBusy;
    private volatile long guideTried;
    private Channel last;

    private final Vpn vpn;
    private final Alerts alerts;
    private final Tray tray;
    private final Update update;
    private final AdminView admin;
    private final Btn vpnButton = new Btn(Btn.Kind.NORMAL, null, "VPN OFF", null), updateButton = new Btn(Btn.Kind.PRIMARY, null, "Actualizar", null);
    private final ExecutorService errands = background("recados");
    private Update.Version newer;
    private boolean adminShown, told;
    private int vpnWas;
    private long looked, asked;

    MainWindow(Context context, java.io.File folder) {
        this.context = context;
        Pictures.context = context;
        store = new Store(context);
        favorites = store.favorites();
        starred = store.starred();
        player = new Player(context, store, this::playerChanged);
        vpn = new Vpn(store, folder, new Vpn.Host() {
            @Override
            public boolean install() {
                boolean[] yes = new boolean[1];
                try {
                    javax.swing.SwingUtilities.invokeAndWait(() -> yes[0] = Forms.ask(frame, "Instalar la VPN",
                            "Solo la primera vez: Windows pedirá permiso para instalar OpenVPN, el programa oficial que hace la conexión. Tarda alrededor de un minuto.", "Instalar"));
                } catch (InterruptedException | java.lang.reflect.InvocationTargetException e) {
                    return false;
                }
                return yes[0];
            }

            @Override public void changed() { vpnChanged(); }
        });
        player.route = vpn::address;
        vpnButton.addActionListener(e -> vpn.toggle());
        vpnButton.setName("VPN");
        update = new Update(store, folder, this::quit);
        updateButton.addActionListener(e -> {
            if (newer != null) update.start(frame, newer);
        });
        updateButton.setVisible(false);
        tray = new Tray(this::front, this::quit);
        alerts = new Alerts(store, (title, text, open) -> Ui.later(() -> tray.notify(title, text, () -> {
            if (setupShown) return;
            if (adminShown) admin(false);
            if (open.isEmpty()) showFollowed();
            else player.play(open, 0);
        })));
        admin = new AdminView(store, frame, this::sync, () -> admin(false));
        side = new SidePanel(player, new Controls(player, false, this::favoriteShown, this::toggleFull));
        overlay = new Overlay(frame, player, new Controls(player, true, this::favoriteShown, this::toggleFull));
        fullScreen = new AdaptiveFullScreenStrategy(frame);
        guide = new GuideView(store, new GuideView.Host() {
            @Override public void play(List<Channel> channels) { player.play(channels, 0); }

            @Override public void work(Runnable r) { guides.execute(r); }

            @Override public void followed() { sync(); }
        });
        channels = new ChannelList(player, new ChannelList.Listener() {
            @Override public void play(int index) { player.play(channels.channels, index); }

            @Override public void full() { if (player.channel() != null) toggleFull(); }

            @Override public void favorite(Channel c) { MainWindow.this.favorite(c); }
        });
        Pictures.arrived = () -> {
            channels.repaint();
            guide.repaint();
        };
        channelsTab = new Btn(Btn.Kind.CHIP, null, "Canales", () -> tab(false));
        guideTab = new Btn(Btn.Kind.CHIP, null, "Guía", () -> tab(true));
        country = new Btn(Btn.Kind.NORMAL, null, store.country(), this::chooseCountry);
        country.setName("País");
        setup = setup();
        build();
        playerChanged();
    }

    private static ExecutorService background(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    private void build() {
        search.putClientProperty("JTextField.placeholderText", "Buscar");
        search.putClientProperty("JTextField.leadingIcon", Theme.icon("search", 18, new java.awt.Color(0x8A8A8A)));
        search.putClientProperty("JTextField.showClearButton", true);
        search.setName("Buscar");
        search.setPreferredSize(new Dimension(320, 40));
        search.setMaximumSize(new Dimension(420, 40));
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { searched(); }

            @Override public void removeUpdate(DocumentEvent e) { searched(); }

            @Override public void changedUpdate(DocumentEvent e) {}
        });
        ImageIcon lemon = new ImageIcon(new ImageIcon(getClass().getResource("/logo.png")).getImage());
        JLabel logo = new JLabel() {
            @Override public Dimension getPreferredSize() { return new Dimension(38, 38); }

            @Override public Dimension getMaximumSize() { return getPreferredSize(); }

            @Override
            protected void paintComponent(java.awt.Graphics old) {
                java.awt.Graphics2D g = Theme.smooth(old);
                g.drawImage(lemon.getImage(), 0, 0, 38, 38, null);
                g.dispose();
            }
        };
        Btn menu = Btn.icon(Btn.Kind.NORMAL, "menu", "Más", null);
        menu.addActionListener(e -> more(menu));
        // Como mantener pulsado en el móvil: la entrada del administrador no se enseña a los demás
        menu.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON3) enterAdmin();
            }
        });
        top.setLayout(new BoxLayout(top, BoxLayout.X_AXIS));
        for (Component c : new Component[] {logo, Box.createHorizontalStrut(16), channelsTab, Box.createHorizontalStrut(8), guideTab,
                Box.createHorizontalStrut(20), search, Box.createHorizontalGlue(), updateButton, Box.createHorizontalStrut(8), vpnButton, Box.createHorizontalStrut(8), country, Box.createHorizontalStrut(8), menu}) top.add(c);

        Ui.Card left = new Ui.Card(new BorderLayout()), middle = new Ui.Card(new BorderLayout());
        left.setBorder(BorderFactory.createEmptyBorder(8, 2, 8, 4));
        middle.setBorder(BorderFactory.createEmptyBorder(8, 2, 8, 4));
        left.setPreferredSize(new Dimension(250, 100));
        left.add(Ui.scroll(groups, 42));
        JScrollPane list = Ui.scroll(channels, 66);
        list.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        middle.add(list);
        JPanel center = Ui.clear(new BorderLayout(0, 8));
        center.add(Ui.pad(status, 0, 6, 0, 0), BorderLayout.NORTH);
        center.add(middle, BorderLayout.CENTER);
        browser.add(left, BorderLayout.WEST);
        browser.add(center, BorderLayout.CENTER);

        body.add(setup, "aviso");
        body.add(browser, "canales");
        body.add(guide, "guia");
        body.add(admin, "admin");
        JPanel root = new JPanel(new Places());
        root.add(top);
        root.add(body);
        root.add(side);
        frame.setContentPane(root);
        frame.setMinimumSize(new Dimension(1000, 640));
        List<java.awt.Image> icons = new ArrayList<>();
        java.awt.Image icon = new ImageIcon(getClass().getResource("/icon.png")).getImage();
        for (int size : new int[] {16, 24, 32, 48, 64, 128}) icons.add(new ImageIcon(icon.getScaledInstance(size, size, java.awt.Image.SCALE_SMOOTH)).getImage());
        frame.setIconImages(icons);

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                player.screen.requestFocusInWindow();
                if (e.getClickCount() == 2 && e.getButton() == MouseEvent.BUTTON1) toggleFull();
            }

            @Override
            public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                player.volume(player.volume - 5 * e.getWheelRotation());
                overlay.wake();
            }
        };
        player.screen.addMouseListener(mouse);
        player.screen.addMouseWheelListener(mouse);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this::key);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (!background() || !tray.ready()) {
                    quit();
                    return;
                }
                if (full) toggleFull();
                remember();
                if (player.channel() != null) player.stop();
                frame.setVisible(false);
                if (told) return;
                told = true;
                tray.notify("Lemonade sigue abierta", "Está junto al reloj para avisarte de tus partidos. Con el botón derecho puedes salir", null);
            }
        });
    }

    private void quit() {
        if (full) toggleFull();
        if (frame.isVisible()) remember();
        frame.setVisible(false);
        tray.remove();
        player.release();
        try {
            vpn.stop().join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.exit(0);
    }

    /** Delante, aunque estuviera solo junto al reloj. */
    void front() {
        if (!frame.isVisible()) {
            frame.setVisible(true);
            Theme.titleBar(frame);
        }
        frame.setExtendedState(frame.getExtendedState() & ~JFrame.ICONIFIED);
        frame.toFront();
    }

    /** Si avisa también con la ventana cerrada. */
    private boolean background() { return context.getSharedPreferences("iptv", Context.MODE_PRIVATE).getBoolean("background", false); }

    // VPN, avisos, versiones nuevas y administración

    private void showFollowed() {
        show(true);
        guide.tab(true);
    }

    private void vpnChanged() {
        vpnButton.setText(vpn.state == Vpn.ON ? "VPN ON" : vpn.state == Vpn.OFF ? "VPN OFF" : "VPN…");
        vpnButton.setToolTipText(vpn.state == Vpn.ON ? "Lemonade va por la VPN. Pulsa para quitarla" : vpn.state == Vpn.OFF ? "Pulsa para que Lemonade vaya por la VPN" : "Conectando. Pulsa para cancelar");
        vpnButton.tint(vpn.state == Vpn.ON ? Theme.bar : vpn.state == Vpn.OFF ? Theme.bad : Theme.warn);
        vpnButton.setVisible(vpn.available() || vpn.state != Vpn.OFF);
        top.revalidate();
        boolean moved = (vpnWas == Vpn.ON) != (vpn.state == Vpn.ON);
        vpnWas = vpn.state;
        if (moved) {
            player.reconnect();
            sync();
            if (everything.isEmpty() && !store.url().isEmpty()) load(store.url(), true);
        }
        if (!vpn.problem.isEmpty()) {
            String why = vpn.problem;
            vpn.problem = "";
            Ui.later(() -> Forms.tell(frame, "VPN sin conectar", why));
        }
    }

    /** Cada medio minuto, también sin ventana. */
    private void errands() {
        long now = System.currentTimeMillis();
        boolean versions = now - looked > 3 * Times.HOUR, devices = now - asked > 5 * Times.MINUTE && !adminShown && !store.adminToken().isEmpty();
        if (versions) looked = now;
        if (devices) asked = now;
        errands.execute(() -> {
            try {
                alerts.check(now);
                if (versions) {
                    Update.Version v = Update.find();
                    if (v != null) Ui.later(() -> offer(v));
                }
                if (devices) {
                    String fresh = Alerts.newDevices(store, Server.call("/api/admin/state", store.adminToken(), null));
                    if (!fresh.isEmpty()) Ui.later(() -> tray.notify("Dispositivo nuevo pendiente", fresh, () -> admin(true)));
                }
            } catch (java.io.IOException e) {
                // Sin conexión: a la siguiente
            } catch (RuntimeException e) {
                Main.log("Recados", e);
            }
        });
    }

    private void offer(Update.Version v) {
        newer = v;
        updateButton.setText("Actualizar a la " + v.name());
        updateButton.setVisible(true);
        top.revalidate();
        if (store.notifiedCode() == v.code()) return;
        store.setNotifiedCode(v.code());
        if (!frame.isVisible()) tray.notify("Lemonade " + v.name() + " disponible", "Ábrela para actualizar", null);
    }

    private void lookForUpdate() {
        looked = System.currentTimeMillis();
        errands.execute(() -> {
            Update.Version v = Update.find();
            Ui.later(() -> {
                if (v == null) Forms.tell(frame, "Nada nuevo", "La versión " + Main.version() + " es la última, o no hay conexión para saberlo.");
                else {
                    offer(v);
                    update.start(frame, v);
                }
            });
        });
    }

    private void enterAdmin() {
        AdminView.login(store, frame, () -> {
            admin(true);
            sync(); // entrar aprueba este equipo
        });
    }

    private void admin(boolean on) {
        if (on && store.adminToken().isEmpty()) return;
        if (on && full) toggleFull();
        adminShown = on;
        if (on) {
            guide.closed();
            channelsTab.active(false);
            guideTab.active(false);
            cards.show(body, "admin");
            admin.open();
        } else {
            admin.closed();
            if (setupShown) cards.show(body, "aviso");
            else show(false);
        }
        controls(on || !setupShown);
        search.setVisible(!on && !setupShown);
        country.setVisible(!on && !setupShown);
        frame.getContentPane().revalidate();
        frame.getContentPane().repaint();
    }

    private void myAlerts() {
        boolean[] back = {background()};
        javax.swing.JCheckBox stay = FollowPicker.check("Avisar también con Lemonade cerrada (se queda junto al reloj)", back[0], yes -> back[0] = yes);
        boolean own = store.ownAlerts();
        new AlertsWindow(frame, "Mis avisos", own ? "Los has elegido tú para este equipo" : "Son los de tu lista. Cámbialos solo para este equipo",
                store.alertTimes(), null, own, stay, new Btn(Btn.Kind.NORMAL, null, "Probar", () -> tray.notify("Aviso de prueba", "Así llegarán los avisos de tus partidos", null)),
                (when, follow, reset) -> {
                    context.getSharedPreferences("iptv", Context.MODE_PRIVATE).edit().putBoolean("background", back[0]).apply();
                    Tray.startWithWindows(back[0]);
                    if (!reset && when.equals(store.alertTimes())) return;
                    errands.execute(() -> {
                        String wrong = "";
                        try {
                            org.json.JSONObject mine = Server.call("/api/alerts", store.deviceToken(), reset ? Server.json("reset", "1") : Server.json("when", when)).optJSONObject("alerts");
                            if (mine != null) store.setAlerts(mine);
                        } catch (Store.UserError e) {
                            wrong = e.getMessage();
                        } catch (java.io.IOException e) {
                            wrong = "No se puede conectar con el servidor. Revisa la conexión";
                        }
                        String why = wrong;
                        if (!why.isEmpty()) Ui.later(() -> Forms.tell(frame, "No se ha guardado", why));
                    });
                }).show();
    }

    /** Pendiente de aprobar, bloqueado o sin servidor. */
    private JPanel setup() {
        Ui.Card card = new Ui.Card(null);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(34, 40, 34, 40));
        setupTitle.setName("Aviso");
        setupCode.setName("Código");
        setupName.setName("Tu nombre");
        setupName.putClientProperty("JTextField.placeholderText", "Tu nombre");
        setupName.setPreferredSize(new Dimension(320, 42));
        setupName.setMaximumSize(new Dimension(320, 42));
        setupName.addActionListener(e -> retry());
        setupName.setVisible(false);
        setupWrong.setVisible(false);
        JPanel retry = Ui.clear(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0), setupRetry,
                Box.createHorizontalStrut(8), new Btn(Btn.Kind.NORMAL, null, "Soy el administrador", this::enterAdmin));
        for (Component c : new Component[] {setupTitle, Box.createVerticalStrut(10), setupText, Box.createVerticalStrut(18), setupCode, setupName, setupWrong,
                Box.createVerticalStrut(18), retry}) {
            if (c instanceof javax.swing.JComponent) ((javax.swing.JComponent) c).setAlignmentX(0);
            card.add(c);
        }
        return Ui.clear(new GridBagLayout(), card);
    }

    /** Equipo sin registrar: antes de solicitar acceso, quién lo pide. No se consulta más hasta que lo escriba. */
    private void askName() {
        if (setupName.isVisible()) return;
        everything = new ArrayList<>();
        showSetup("¿Quién eres?", "Escribe tu nombre para que el administrador sepa quién pide acceso.", "");
        setupRetry.setText("Solicitar acceso");
        setupWrong.setText(" ");
        setupName.setVisible(true);
        setupWrong.setVisible(true);
        setupName.requestFocusInWindow();
    }

    private void retry() {
        if (setupName.isVisible()) {
            String name = setupName.getText().trim().replaceAll("\\s+", " ");
            if (name.length() < 2) {
                setupWrong.setText("Escribe tu nombre");
                return;
            }
            store.setRequester(name);
            showSetup("Conectando…", "Un momento", "");
        }
        sync();
    }

    /** @param hidden solo junto al reloj, para avisar. */
    void open(boolean hidden) {
        android.content.SharedPreferences p = context.getSharedPreferences("iptv", Context.MODE_PRIVATE);
        Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(p.getInt("width", 1360), screen.width), Math.min(p.getInt("height", 820), screen.height));
        frame.setLocationRelativeTo(null);
        if (p.getBoolean("maximized", false)) frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        showSetup("Conectando…", "Un momento", "");
        if (!hidden || !tray.ready()) front();
        if (!store.url().isEmpty()) load(store.url(), true);
        minute.start();
        vpnChanged();
        sync();
        new Timer(30000, e -> errands()).start();
        Ui.later(() -> {
            errands();
            update.finished(frame, this::lookForUpdate);
        });
    }

    private void remember() {
        boolean max = (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) == JFrame.MAXIMIZED_BOTH;
        android.content.SharedPreferences.Editor e = context.getSharedPreferences("iptv", Context.MODE_PRIVATE).edit().putBoolean("maximized", max);
        if (!max) e.putInt("width", frame.getWidth()).putInt("height", frame.getHeight());
        e.apply();
    }

    // Qué se ve

    private void tab(boolean guideNow) {
        if (adminShown) admin(false);
        show(guideNow);
    }

    private void show(boolean guideNow) {
        if (setupShown) return;
        if (adminShown) {
            adminShown = false;
            admin.closed();
            search.setVisible(true);
            country.setVisible(true);
        }
        guideShown = guideNow;
        channelsTab.active(!guideNow);
        guideTab.active(guideNow);
        cards.show(body, guideNow ? "guia" : "canales");
        if (guideNow) guide.open();
        else {
            guide.closed();
            refresh();
        }
        frame.getContentPane().revalidate();
        frame.getContentPane().repaint();
    }

    private void showSetup(String title, String text, String code) {
        setupTitle.setText(title);
        setupText.setText("<html><div style='width:300px'>" + text + "</div></html>");
        setupCode.setText(code.isEmpty() ? "" : String.join(" ", code.split("")));
        setupCode.setVisible(!code.isEmpty());
        setupName.setVisible(false);
        setupWrong.setVisible(false);
        setupRetry.setText("Reintentar");
        if (player.channel() != null) player.stop();
        setupShown = true;
        guide.closed();
        if (!adminShown) {
            cards.show(body, "aviso");
            controls(false);
        }
        frame.getContentPane().revalidate();
        frame.getContentPane().repaint();
    }

    private void controls(boolean on) {
        for (Component c : new Component[] {channelsTab, guideTab, search, country}) c.setVisible(on);
    }

    private void showBrowser() {
        if (!setupShown) return;
        setupShown = false;
        if (adminShown) return; // ya se verá al salir de Administración
        controls(true);
        show(false);
        channels.requestFocusInWindow();
    }

    // Servidor y lista, como en Android

    /** Pregunta al servidor si el equipo está aprobado y qué lista le toca. */
    private void sync() {
        poll.stop();
        if (syncing) return;
        syncing = true;
        new Thread(() -> {
            Server.Device result = null;
            String error = "";
            boolean nameless = false;
            try {
                result = Server.sync(store);
            } catch (Server.NameNeeded e) {
                nameless = true;
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (java.io.IOException | RuntimeException e) {
                Main.log("Servidor", e);
                error = "No se puede conectar con el servidor. Revisa la conexión";
            }
            Server.Device device = result;
            String message = error;
            boolean ask = nameless;
            Ui.later(() -> {
                syncing = false;
                if (ask) {
                    if (store.requester().isEmpty()) askName();
                    else sync(); // lo ha escrito mientras se preguntaba
                    return;
                }
                if (device != null && !vpn.available() && vpn.state != Vpn.OFF) vpn.stop(); // la han quitado, o a este equipo
                vpnButton.setVisible(vpn.available() || vpn.state != Vpn.OFF);
                if (device != null && !starred.equals(store.starred())) { // marcadas en otro aparato de su lista
                    starred = store.starred();
                    if (!everything.isEmpty()) showGroups();
                }
                if (device != null) apply(device);
                // Sin servidor se sigue con la última lista recibida
                else if (store.url().isEmpty()) showSetup("Sin conexión con el servidor", message, "");
                poll.setInitialDelay(everything.isEmpty() ? 10000 : 30000);
                poll.restart();
            });
        }, "servidor").start();
    }

    private void apply(Server.Device d) {
        if (!d.url.isEmpty()) {
            if (d.changed || everything.isEmpty()) load(d.url, true);
            return;
        }
        everything = new ArrayList<>();
        if (d.status.equals("approved")) showSetup("Equipo aprobado", "Falta que el administrador le asigne una lista.", "");
        else if (d.status.equals("blocked")) showSetup("Equipo bloqueado", "Habla con el administrador.", "");
        else showSetup("Pendiente de aprobar", "Apruébalo en Administración y asígnale una lista. Los canales aparecerán aquí solos.", d.code);
    }

    private void load(String address, boolean useCache) {
        if (loading) return;
        loading = true;
        showBrowser();
        refresh();
        lists.execute(() -> {
            List<Channel> result = null;
            String error = "";
            try {
                if (useCache) result = store.cached();
                if (result == null || result.isEmpty()) result = store.download(address);
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (java.net.UnknownHostException e) {
                error = "no se encuentra su servidor";
            } catch (java.net.SocketTimeoutException e) {
                error = "su servidor no responde a tiempo";
            } catch (java.net.ConnectException e) {
                error = "no se puede conectar con su servidor";
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                Main.log("Lista", e);
                error = e.getClass().getSimpleName(); // el mensaje podría contener la dirección
            }
            List<Channel> list = result;
            String message = error;
            Ui.later(() -> {
                loading = false;
                if (!address.equals(store.url())) { // cambió durante la descarga
                    if (!store.url().isEmpty()) load(store.url(), true);
                    return;
                }
                problem = message;
                if (list == null || list.isEmpty()) {
                    if (everything.isEmpty()) refresh();
                    else JOptionPane.showMessageDialog(frame, "No se pudo actualizar la lista: " + message + ".\nSigues con la que tenías.",
                            "Lemonade", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                showChannels(list);
                guideTried = 0; // lista nueva: su guía se busca ya
                loadGuide();
            });
        });
    }

    private void showChannels(List<Channel> list) {
        everything = list;
        String[] start = beginning && !list.isEmpty() ? store.start() : null;
        if (start != null) store.setCountry(start[0]);
        String where = store.country();
        mine = new ArrayList<>();
        for (Channel c : list) if (where.equals(Store.ALL_COUNTRIES) || c.country.equals(where)) mine.add(c);
        if (mine.isEmpty() && !list.isEmpty()) { // no se reconoce ninguno de ese país: se enseñan todos
            where = Store.ALL_COUNTRIES;
            store.setCountry(where);
            mine = new ArrayList<>(list);
        }
        country.setText(where);
        folders = new Folders(mine, !where.equals(Store.ALL_COUNTRIES));
        sizes = new HashMap<>();
        for (String f : folders.names()) sizes.put(f, folders.size(f));
        sizes.put(ALL, mine.size());
        countFavorites();
        if (start != null && !start[1].isEmpty()) group = start[1];
        showGroups();
        showBrowser();
        refresh();
        top.revalidate();
        if (list.isEmpty()) return;
        beginning = false;
        // Abierta solo junto al reloj no se pone nada
        if (start == null || start[2].isEmpty() || !frame.isVisible() || player.channel() != null) return;
        for (int i = 0; i < channels.channels.size(); i++) {
            if (!channels.channels.get(i).key().equals(start[2])) continue;
            player.play(channels.channels, i);
            return;
        }
    }

    /** Favoritos, todos, las carpetas con estrella y el resto por tipos, primero los tipos con estrella. */
    private void showGroups() {
        List<String> names = new ArrayList<>(List.of(FAV, ALL));
        for (String f : folders.names()) {
            if (!starred.contains(f)) continue;
            if (names.size() == 2) names.add(GroupList.HEADER + "Destacadas");
            names.add(f);
        }
        for (boolean first : new boolean[] {true, false}) {
            int before = -1;
            for (String f : folders.names()) {
                int kind = folders.kindOf(f);
                if (starred.contains(f) || starred.contains(Folders.KINDS[kind]) != first) continue;
                if (kind != before) names.add(GroupList.HEADER + Folders.KINDS[before = kind]);
                names.add(f);
            }
        }
        if (!names.contains(group)) group = ALL;
        filling = true;
        Map<String, String> icons = new HashMap<>();
        for (String f : folders.names()) icons.put(f, Folders.icon(f, folders.kindOf(f)));
        groups.show(names, icons, sizes, starred, group);
        filling = false;
    }

    /** La estrella de una carpeta o de un tipo entero: sale arriba. */
    private void starFolder(String folder) {
        store.star(folder);
        errands.execute(() -> Server.pushStars(store)); // para los demás aparatos de su lista
        starred = store.starred();
        showGroups();
    }

    private void countFavorites() {
        int n = 0;
        for (Channel c : mine) if (favorites.contains(c.key())) n++;
        sizes.put(FAV, n);
    }

    private void groupChosen() {
        if (filling) return;
        group = groups.getSelectedValue();
        search.setText("");
        refresh();
        channels.scrollRectToVisible(new Rectangle(0, 0, 1, 1));
    }

    private void searched() {
        if (guideShown) guide.search(search.getText());
        else refresh();
    }

    private void refresh() {
        String q = search.getText().trim().toLowerCase(Locale.ROOT), plain = Texts.norm(q).trim();
        List<Channel> shown = new ArrayList<>();
        for (Channel c : mine) {
            // Al buscar se mira en todos los grupos, con acentos o sin ellos
            boolean match = !q.isEmpty() ? c.name.toLowerCase(Locale.ROOT).contains(q) || !plain.isEmpty() && Texts.norm(c.name).contains(plain)
                    : group.equals(ALL) || (group.equals(FAV) ? favorites.contains(c.key()) : folders.of(c).equals(group));
            if (match) shown.add(c);
        }
        channels.favorites = favorites;
        channels.show(shown);
        groups.repaint();
        if (everything.isEmpty()) {
            status.setText(loading ? "Cargando la lista…" : problem.isEmpty() ? "Sin canales todavía" : "No se pudo cargar la lista: " + problem
                    + (store.vpn().isEmpty() ? ". Se reintenta sola" : ". Si tu lista necesita VPN, pulsa el botón VPN. Se reintenta sola"));
        } else if (shown.isEmpty()) {
            status.setText(!q.isEmpty() ? "Ningún canal se llama así" : group.equals(FAV) ? "Aún no tienes favoritos: pulsa la estrella de un canal" : "Sin canales");
        } else {
            status.setText((q.isEmpty() ? "" : "Búsqueda · ") + shown.size() + (shown.size() == 1 ? " canal" : " canales"));
        }
    }

    // Guía de fondo: logos y lo que echan ahora

    private void loadGuide() {
        if (guideBusy) return;
        guideBusy = true;
        guides.execute(() -> {
            try {
                readAir();
                // Si falla, no se insiste cada minuto con una descarga tan grande
                if (store.homeGuideOld() && System.currentTimeMillis() - guideTried > 30 * Times.MINUTE) {
                    guideTried = System.currentTimeMillis();
                    store.refreshMatches(false, false);
                    readAir();
                }
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                Main.log("Guía de fondo", e); // se queda con lo que hubiera
            }
            Ui.later(() -> guideBusy = false);
        });
    }

    private void readAir() {
        Map<String, String> icons = store.icons();
        Map<String, Programme> air = store.onAir();
        Ui.later(() -> {
            channels.icons = icons;
            channels.onAir = air;
            channels.repaint();
            showProgramme();
        });
    }

    private void everyMinute() {
        if (everything.isEmpty()) return;
        loadGuide();
        guide.minute();
        showProgramme();
    }

    private void showProgramme() {
        Channel c = player.channel();
        if (c == null) return;
        new Thread(() -> {
            List<Programme> coming = store.around(c.url);
            Ui.later(() -> {
                if (player.channel() != c) return;
                side.update(coming, null);
                overlay.guide(Programme.nowNext(coming, System.currentTimeMillis()));
            });
        }, "programa").start();
    }

    // Reproductor

    private void playerChanged() {
        Channel c = player.channel();
        boolean fav = c != null && favorites.contains(c.key());
        if (c == null && full) toggleFull();
        side.update(c != last ? new ArrayList<>() : null, fav);
        overlay.controls.update(fav);
        if (c != last) {
            last = c;
            frame.setTitle(c == null ? "Lemonade" : c.name + " · Lemonade");
            overlay.guide(new Programme[2]);
            showProgramme();
            channels.reveal();
            overlay.wake();
            frame.getContentPane().revalidate();
        }
        overlay.update();
        channels.repaint();
    }

    private void toggleFull() {
        if (!full && player.channel() == null) return;
        full = !full;
        top.setVisible(!full);
        body.setVisible(!full);
        side.full(full);
        if (full) {
            fullScreen.enterFullScreenMode();
            overlay.start();
        } else {
            overlay.stop();
            fullScreen.exitFullScreenMode();
            playerChanged();
        }
        frame.getContentPane().revalidate();
        frame.getContentPane().repaint();
        player.screen.requestFocusInWindow();
    }

    private void favoriteShown() {
        if (player.channel() != null) favorite(player.channel());
    }

    private void favorite(Channel c) {
        if (!favorites.remove(c.key())) favorites.add(c.key());
        store.setFavorites(favorites);
        countFavorites();
        if (group.equals(FAV) && search.getText().isEmpty()) refresh();
        channels.favorites = favorites;
        channels.repaint();
        groups.repaint();
        playerChanged();
    }

    /** Los atajos, salvo mientras se escribe en el buscador o hay un menú o un aviso abierto. */
    private boolean key(KeyEvent e) {
        if (e.getID() != KeyEvent.KEY_PRESSED || KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() != frame) return false;
        int code = e.getKeyCode();
        if (e.isControlDown() && code == KeyEvent.VK_F && !setupShown && !full) {
            search.requestFocusInWindow();
            search.selectAll();
            return true;
        }
        if (javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length > 0) return false;
        Component focus = e.getComponent();
        if (code == KeyEvent.VK_ESCAPE) {
            if (full) toggleFull();
            else if (focus == search) {
                search.setText("");
                channels.requestFocusInWindow();
            } else return false;
            return true;
        }
        if (focus instanceof JTextComponent || e.isControlDown() || e.isAltDown()) return false;
        if (code == KeyEvent.VK_ENTER && focus == channels && channels.getSelectedIndex() >= 0) {
            if (player.shows(channels.getSelectedValue())) toggleFull();
            else player.play(channels.channels, channels.getSelectedIndex());
            return true;
        }
        if (player.channel() == null) return false;
        boolean arrows = full || focus == player.screen;
        if (code == KeyEvent.VK_F || code == KeyEvent.VK_F11) toggleFull();
        else if (code == KeyEvent.VK_SPACE) player.toggle();
        else if (code == KeyEvent.VK_M) player.mute();
        else if (code == KeyEvent.VK_PAGE_UP && arrows || code == KeyEvent.VK_UP && arrows) player.step(-1);
        else if (code == KeyEvent.VK_PAGE_DOWN && arrows || code == KeyEvent.VK_DOWN && arrows) player.step(1);
        else if (code == KeyEvent.VK_LEFT && arrows) player.volume(player.volume - 5);
        else if (code == KeyEvent.VK_RIGHT && arrows) player.volume(player.volume + 5);
        else return false;
        overlay.wake();
        return true;
    }

    // Menús

    private void chooseCountry() {
        JPopupMenu menu = new JPopupMenu();
        CountryList list = new CountryList(everything, store.country(), name -> {
            menu.setVisible(false);
            store.setCountry(name);
            group = ALL;
            showChannels(everything);
            if (guideShown) guide.country();
        });
        JScrollPane scroll = Ui.scroll(list, CountryList.TALL);
        scroll.setPreferredSize(new Dimension(300, 460));
        menu.add(scroll);
        menu.show(country, country.getWidth() - 308, country.getHeight() + 6);
        list.reveal();
    }

    /** Con qué se abre Lemonade en este equipo: se elige entre lo que se está viendo ahora. */
    private javax.swing.JMenu startMenu() {
        String[] now = store.start();
        String where = store.country(), folder = group.equals(ALL) || group.equals(FAV) ? group : Folders.label(group);
        javax.swing.JMenu menu = new javax.swing.JMenu("Al abrir: " + (now == null ? "todos los canales" : now[3]));
        menu.add(startItem("Todos los canales", null));
        if (!where.equals(Store.HOME)) menu.add(startItem(Store.HOME + " (sugerido)", new String[] {Store.HOME, "", "", Store.HOME}));
        menu.add(startItem("El país: " + where, new String[] {where, "", "", where}));
        if (!group.equals(ALL)) menu.add(startItem("La carpeta: " + folder, new String[] {where, group, "", folder + " (" + where + ")"}));
        Channel c = player.channel();
        if (c != null) {
            boolean here = where.equals(Store.ALL_COUNTRIES) || c.country.equals(where);
            menu.add(startItem("El canal: " + c.name, new String[] {here ? where : c.country, ALL, c.key(), c.name}));
        }
        return menu;
    }

    private JMenuItem startItem(String text, String[] start) {
        return Ui.item(text, java.util.Arrays.equals(start, store.start()), () -> store.setStart(start));
    }

    private void more(Component from) {
        JPopupMenu menu = new JPopupMenu();
        if (!store.url().isEmpty()) {
            menu.add(Ui.item("Actualizar la lista", false, () -> load(store.url(), false)));
            menu.add(Ui.item("Mis avisos", false, this::myAlerts));
            if (!everything.isEmpty()) menu.add(startMenu());
        }
        if (!store.adminToken().isEmpty()) menu.add(Ui.item("Administración", false, () -> admin(true)));
        menu.addSeparator();
        for (int i = 0; i < Theme.NAMES.length; i++) {
            int look = i;
            menu.add(Ui.item("Aspecto " + Theme.NAMES[i], Theme.chosen(context) == i, () -> Theme.choose(context, look)));
        }
        menu.addSeparator();
        menu.add(Ui.item("Atajos del teclado", false, () -> JOptionPane.showMessageDialog(frame,
                "F o doble clic: pantalla completa\nEsc: salir de pantalla completa\nEspacio: pausa\nM: quitar el sonido\n"
                        + "Flechas arriba y abajo, sobre el vídeo: cambiar de canal\nFlechas a los lados o rueda, sobre el vídeo: volumen\nCtrl + F: buscar",
                "Atajos del teclado", JOptionPane.PLAIN_MESSAGE)));
        menu.add(Ui.item("Buscar versión nueva", false, this::lookForUpdate));
        menu.add(Ui.item("Salir", false, this::quit));
        menu.add(new JMenuItem("Versión " + Main.version())).setEnabled(false);
        menu.show(from, from.getWidth() - menu.getPreferredSize().width, from.getHeight() + 6);
    }

    /**
     * El sitio de cada parte. El vídeo no cambia nunca de panel, solo de tamaño: si cambiara, Windows le daría otra
     * ventana y VLC tendría que conectar otra vez.
     */
    private final class Places implements LayoutManager {
        @Override
        public void layoutContainer(Container p) {
            int w = p.getWidth(), h = p.getHeight(), in = 20;
            if (full) {
                side.setBounds(0, 0, w, h);
                return;
            }
            top.setBounds(in, 14, w - 2 * in, 42);
            int y = 70, tall = h - y - in;
            // En la guía la parrilla aprovecha todo el ancho si no se está viendo nada
            boolean right = !setupShown && (!guideShown && !adminShown || player.channel() != null);
            int wide = right ? Math.max(380, Math.min(620, w * (guideShown ? 34 : 37) / 100)) : 0;
            side.setVisible(right);
            side.setBounds(w - in - wide, y, wide, tall);
            body.setBounds(in, y, w - 2 * in - (right ? wide + 14 : 0), tall);
        }

        @Override public Dimension preferredLayoutSize(Container p) { return new Dimension(1360, 780); }

        @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(900, 560); }

        @Override public void addLayoutComponent(String s, Component c) {}

        @Override public void removeLayoutComponent(Component c) {}
    }
}
