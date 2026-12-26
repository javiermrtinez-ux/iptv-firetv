package com.javier.iptv;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.Timer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Aprobar dispositivos y gestionar las listas y la VPN que usan, como en la app del móvil. */
final class AdminView extends JPanel {
    private static final int DEVICES = 0, LISTS = 1, VPN = 2;

    private final Store store;
    private final Frame frame;
    private final Runnable changed, left;
    private final JPanel tabs = Ui.clear(new Ui.Wrap()), rows = Ui.clear(null);
    private final Ui.Text message = new Ui.Text(" ", Theme.text(14), () -> Theme.muted);
    private final Btn action = new Btn(Btn.Kind.PRIMARY, null, "Añadir lista", this::act);
    private final Timer poll = new Timer(10000, e -> refresh());
    private JSONArray devices = new JSONArray(), lists = new JSONArray();
    private JSONObject vpn = new JSONObject();
    private int tab, changes; // descarta respuestas anteriores al último cambio
    private boolean loaded, visible;

    /** @param changed algo ha cambiado y puede afectar a este equipo; @param left ya no hay sesión de administrador. */
    AdminView(Store store, Frame frame, Runnable changed, Runnable left) {
        super(new BorderLayout(0, 4));
        this.store = store;
        this.frame = frame;
        this.changed = changed;
        this.left = left;
        setOpaque(false);
        JPanel top = Ui.clear(new BorderLayout(), tabs);
        JPanel right = Ui.clear(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 8), action, new Btn(Btn.Kind.NORMAL, null, "Cerrar sesión", this::logout));
        top.add(right, BorderLayout.EAST);
        JPanel head = Ui.clear(new BorderLayout(), Ui.pad(message, 2, 12, 6, 12));
        head.add(top, BorderLayout.NORTH);
        add(head, BorderLayout.NORTH);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        JPanel hold = Ui.clear(new BorderLayout());
        hold.add(rows, BorderLayout.NORTH);
        JScrollPane scroll = Ui.scroll(hold, 40);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        add(scroll, BorderLayout.CENTER);
        message.setName("Administración");
        render();
    }

    /** Pide la contraseña si no hay sesión. "then" se llama solo si se entra. */
    static void login(Store store, Frame over, Runnable then) {
        if (!store.adminToken().isEmpty()) {
            then.run();
            return;
        }
        Forms.Field password = Forms.secret("Contraseña");
        if (!Forms.fill(over, "Administrador", "", "Entrar", () -> password.text().isEmpty() ? "Escribe la contraseña" : "", password)) return;
        ask(() -> Server.json("token", Server.login(store, password.text())), r -> {
            store.setAdminToken(r.optString("token"));
            then.run();
        }, e -> Forms.tell(over, "No has entrado", explain(e)));
    }

    void open() {
        visible = true;
        poll.start();
        refresh();
    }

    void closed() {
        visible = false;
        poll.stop();
    }

    private static void ask(Store store, String path, JSONObject body, String token, Consumer<JSONObject> done, Consumer<Exception> failed) {
        ask(() -> Server.call(path, token, body), done, failed);
    }

    private interface Call { JSONObject get() throws IOException; }

    private static void ask(Call call, Consumer<JSONObject> done, Consumer<Exception> failed) {
        new Thread(() -> {
            try {
                JSONObject r = call.get();
                Ui.later(() -> done.accept(r));
            } catch (IOException | RuntimeException e) {
                Ui.later(() -> failed.accept(e));
            }
        }, "administración").start();
    }

    private void refresh() {
        int asked = changes;
        ask(store, "/api/admin/state", null, store.adminToken(), r -> {
            if (asked == changes) show(r);
        }, e -> {
            if (!lost(e)) message.setText(explain(e));
        });
    }

    private void send(String path, JSONObject body, Consumer<JSONObject> done) {
        changes++;
        ask(store, path, body, store.adminToken(), r -> {
            changes++;
            done.accept(r);
            changed.run();
        }, e -> {
            changes++;
            if (!lost(e)) Forms.tell(frame, "No se ha guardado", explain(e));
        });
    }

    /** La sesión ha caducado o se ha cambiado la contraseña. */
    private boolean lost(Exception e) {
        if (!(e instanceof Server.Refused r) || !r.code.equals("login")) return false;
        if (store.adminToken().isEmpty()) return true;
        store.setAdminToken("");
        left.run();
        Forms.tell(frame, "Sesión cerrada", "Vuelve a entrar como administrador");
        return true;
    }

    private static String explain(Exception e) {
        return e instanceof Store.UserError ? e.getMessage() : "No se puede conectar con el servidor. Revisa la conexión";
    }

    private void logout() {
        send("/api/admin/logout", new JSONObject(), r -> {
            store.setAdminToken("");
            left.run();
        });
    }

    private void show(JSONObject state) {
        devices = state.optJSONArray("devices", new JSONArray());
        lists = state.optJSONArray("lists", new JSONArray());
        vpn = state.optJSONObject("vpn", new JSONObject());
        loaded = true;
        Alerts.newDevices(store, state); // ya los está viendo: no hace falta avisar
        render();
    }

    // Lo que se ve

    private void render() {
        String[] names = {"Dispositivos  " + devices.length(), "Listas  " + lists.length(), "VPN"};
        for (int i = 0; i < names.length; i++) {
            if (tabs.getComponentCount() <= i) {
                int chosen = i;
                tabs.add(new Btn(Btn.Kind.CHIP, null, names[i], () -> {
                    tab = chosen;
                    render();
                }));
            }
            Btn b = (Btn) tabs.getComponent(i);
            b.setText(names[i]);
            b.active(i == tab);
        }
        tabs.revalidate();
        rows.removeAll();
        action.setVisible(loaded && tab != DEVICES);
        if (tab == DEVICES) {
            int pending = 0;
            for (Object o : devices) {
                if (is((JSONObject) o, "pending")) pending++;
                device((JSONObject) o, false);
            }
            message.setText(!loaded ? "Cargando…" : devices.isEmpty() ? "Todavía no hay dispositivos"
                    : pending == 0 ? "Pulsa un dispositivo para cambiarlo" : "Pendientes de aprobar: " + pending);
        } else if (tab == LISTS) {
            for (Object o : lists) {
                JSONObject x = (JSONObject) o;
                List<JSONObject> using = using(x.optString("id"));
                row(x.optString("name"), x.optString("host"), using.size() == 1 ? "1 dispositivo" : using.size() + " dispositivos", Theme.muted, false, c -> listMenu(x, c));
                for (JSONObject d : using) device(d, true);
            }
            List<JSONObject> none = using("");
            if (!none.isEmpty()) row("Sin lista", "Aprobados, pero no ven nada", "", Theme.muted, false, null);
            for (JSONObject d : none) device(d, true);
            action.setText("Añadir lista");
            message.setText(lists.isEmpty() ? "Todavía no hay listas" : "Pulsa una lista para elegir sus dispositivos");
        } else {
            boolean set = vpn.has("name");
            if (set) row(vpn.optString("name"), vpn.optString("host") + " · subido " + ago(vpn.optLong("updated")),
                    vpn.optBoolean("login") ? "Con usuario" : "Sin usuario", Theme.muted, false, this::vpnMenu);
            action.setText(set ? "Cambiar archivo" : "Subir .ovpn");
            message.setText(set ? "La misma para todos los dispositivos aprobados" : "Sube el archivo .ovpn de tu VPN");
        }
        revalidate();
        repaint();
    }

    private void device(JSONObject d, boolean child) {
        String list = listName(d.optString("list")), seen = "visto " + ago(d.optLong("seen"));
        String detail = is(d, "pending") ? "Código " + d.optString("code") + " · " + seen : is(d, "blocked") ? "Sin acceso · " + seen
                : (child ? "" : (list.isEmpty() ? "Sin lista" : list) + " · ") + seen + (d.optBoolean("own") ? " · avisos propios" : "");
        row(d.optString("name"), detail, is(d, "pending") ? "Pendiente" : is(d, "blocked") ? "Bloqueado" : "Activo",
                is(d, "pending") ? Theme.warn : is(d, "blocked") ? Theme.bad : Theme.bar, child, c -> deviceMenu(d, c));
    }

    private void row(String title, String detail, String badge, Color color, boolean child, Consumer<Component> click) {
        Ui.Card card = new Ui.Card(new BorderLayout(16, 0));
        card.setBorder(BorderFactory.createEmptyBorder(11, 18, 11, 18));
        JPanel text = Ui.clear(null);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(new Ui.Text(title, Theme.strong(15), () -> Theme.fg));
        text.add(new Ui.Text(detail, Theme.text(13), () -> Theme.muted));
        card.add(text, BorderLayout.CENTER);
        card.add(new Ui.Text(badge, Theme.strong(13), () -> color), BorderLayout.EAST);
        card.setName("Fila " + title);
        if (click != null) {
            card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mouseReleased(MouseEvent e) { click.accept(card); }
            };
            card.addMouseListener(mouse);
            // Los textos con ayuda se quedan el ratón
            for (Component c : new Component[] {text.getComponent(0), text.getComponent(1), card.getComponent(1)}) c.addMouseListener(mouse);
        }
        JPanel out = Ui.pad(card, 0, child ? 44 : 8, 8, 8);
        out.setAlignmentX(0);
        out.setMaximumSize(new Dimension(Integer.MAX_VALUE, 72));
        rows.add(out);
    }

    private static boolean is(JSONObject d, String status) { return d.optString("status").equals(status); }

    /** Dispositivos aprobados que usan una lista; con "" los que no tienen ninguna. */
    private List<JSONObject> using(String list) {
        List<JSONObject> out = new ArrayList<>();
        for (Object o : devices) if (is((JSONObject) o, "approved") && ((JSONObject) o).optString("list").equals(list)) out.add((JSONObject) o);
        return out;
    }

    private String listName(String id) {
        for (Object o : lists) if (((JSONObject) o).optString("id").equals(id)) return ((JSONObject) o).optString("name");
        return "";
    }

    private static String ago(long seconds) {
        long minutes = Math.max(0, System.currentTimeMillis() / 1000 - seconds) / 60;
        return minutes < 2 ? "ahora" : minutes < 120 ? "hace " + minutes + " min"
                : minutes < 2880 ? "hace " + minutes / 60 + " h" : "hace " + minutes / 1440 + " días";
    }

    // Dispositivos

    private static void menu(Component from, Object... pairs) {
        JPopupMenu m = new JPopupMenu();
        for (int i = 0; i < pairs.length; i += 2) m.add(Ui.item((String) pairs[i], false, (Runnable) pairs[i + 1]));
        m.show(from, 16, from.getHeight() - 4);
    }

    private void deviceMenu(JSONObject d, Component from) {
        String id = d.optString("id"), name = d.optString("name");
        boolean approved = is(d, "approved");
        List<Object> all = new ArrayList<>(List.of(approved ? "Cambiar lista" : "Aprobar y asignar lista", (Runnable) () -> assign(id, name)));
        if (approved && !d.optString("list").isEmpty()) all.addAll(List.of("Avisos", (Runnable) () -> new AlertsWindow(frame, "Avisos de " + name,
                d.optBoolean("own") ? "Tiene avisos propios" : "Ahora usa los de la lista " + listName(d.optString("list")),
                d.optString("when"), d.optString("follow"), d.optBoolean("own"), null, null,
                (when, follow, reset) -> send("/api/admin/device/alerts", reset ? Server.json("id", id, "reset", "1")
                        : Server.json("id", id, "when", when, "follow", follow), this::show)).show()));
        all.addAll(List.of("Cambiar nombre", (Runnable) () -> {
            Forms.Field f = Forms.field("Nombre", name);
            if (Forms.fill(frame, "Nombre del dispositivo", "", "Guardar", () -> f.text().isEmpty() ? "Ponle un nombre" : "", f)) {
                send("/api/admin/device", Server.json("id", id, "name", f.text()), this::show);
            }
        }));
        if (!is(d, "blocked")) all.addAll(List.of(approved ? "Bloquear" : "Rechazar y bloquear",
                (Runnable) () -> send("/api/admin/device", Server.json("id", id, "status", "blocked"), this::show)));
        all.addAll(List.of("Eliminar", (Runnable) () -> {
            if (Forms.ask(frame, "¿Eliminar " + name + "?", "Si vuelve a abrir la app, tendrá que decir su nombre y aparecerá otra vez como pendiente.", "Eliminar")) {
                send("/api/admin/device/delete", Server.json("id", id), this::show);
            }
        }));
        menu(from, all.toArray());
    }

    private void assign(String device, String name) {
        if (lists.isEmpty()) {
            tab = LISTS;
            render();
            editList(null);
            return;
        }
        JPanel box = Ui.clear(null);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        JDialog[] d = new JDialog[1];
        for (Object o : lists) {
            JSONObject x = (JSONObject) o;
            Btn b = new Btn(Btn.Kind.NORMAL, null, x.optString("name"), () -> {
                d[0].dispose();
                send("/api/admin/device", Server.json("id", device, "status", "approved", "list", x.optString("id")), this::show);
            });
            b.setName("Lista " + x.optString("name"));
            b.setAlignmentX(0);
            box.add(b);
            box.add(javax.swing.Box.createVerticalStrut(8));
        }
        d[0] = Forms.window(frame, "¿Qué lista le asignas?", name, box, new Btn(Btn.Kind.NORMAL, null, "Cancelar", () -> d[0].dispose()));
        d[0].setVisible(true);
    }

    // Listas

    private void act() {
        if (tab == LISTS) editList(null);
        else pickVpn();
    }

    private void listMenu(JSONObject x, Component from) {
        String id = x.optString("id"), name = x.optString("name");
        int n = using(id).size();
        menu(from, "Elegir dispositivos", (Runnable) () -> chooseDevices(x),
                "Avisos", (Runnable) () -> new AlertsWindow(frame, "Avisos de la lista " + name,
                        n == 0 ? "Todavía no la usa ningún dispositivo" : n == 1 ? "Los recibe su dispositivo" : "Los reciben sus " + n + " dispositivos",
                        x.optString("when"), x.optString("follow"), false, null, null,
                        (when, follow, reset) -> send("/api/admin/list/alerts", Server.json("id", id, "when", when, "follow", follow), this::show)).show(),
                "Cambiar nombre o dirección", (Runnable) () -> editList(x),
                "Eliminar", (Runnable) () -> {
                    if (Forms.ask(frame, "¿Eliminar la lista " + name + "?", "Habrá que volver a escribir su dirección para recuperarla.", "Eliminar")) {
                        send("/api/admin/list/delete", Server.json("id", id), this::show);
                    }
                });
    }

    /** Varios a la vez. Marcar uno pendiente también lo aprueba. */
    private void chooseDevices(JSONObject x) {
        Set<String> on = new LinkedHashSet<>();
        JPanel box = Ui.clear(null);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        for (Object o : devices) {
            JSONObject d = (JSONObject) o;
            if (is(d, "blocked")) continue;
            String other = listName(d.optString("list")), id = d.optString("id");
            boolean mine = is(d, "approved") && d.optString("list").equals(x.optString("id"));
            if (mine) on.add(id);
            JComponent c = FollowPicker.check(d.optString("name") + (is(d, "pending") ? " (pendiente)" : mine || other.isEmpty() ? "" : " (ahora: " + other + ")"), mine, yes -> {
                if (yes) on.add(id);
                else on.remove(id);
            });
            c.setAlignmentX(0);
            box.add(c);
        }
        JDialog[] w = new JDialog[1];
        w[0] = Forms.window(frame, "Dispositivos con " + x.optString("name"), "", box, new Btn(Btn.Kind.NORMAL, null, "Cancelar", () -> w[0].dispose()),
                new Btn(Btn.Kind.PRIMARY, null, "Guardar", () -> {
                    w[0].dispose();
                    send("/api/admin/list/devices", Server.json("id", x.optString("id"), "devices", String.join(",", on)), this::show);
                }));
        w[0].setVisible(true);
    }

    /** Con null crea una lista nueva. */
    private void editList(JSONObject x) {
        Forms.Field name = Forms.field("Nombre", x == null ? "" : x.optString("name"));
        Forms.Field url = Forms.field(x == null ? "Dirección" : "Dirección nueva (vacío: no cambia)", "");
        boolean ok = Forms.fill(frame, x == null ? "Lista nueva" : "Cambiar lista", "", "Guardar", () -> {
            String address = url.text().replaceAll("\\s+", ""), problem = null;
            if (name.text().isEmpty()) problem = "Ponle un nombre";
            else if (x == null || !address.isEmpty()) problem = M3uParser.problem(address);
            return problem == null ? "" : problem;
        }, name, url);
        if (!ok) return;
        JSONObject body = Server.json("name", name.text(), "url", url.text().replaceAll("\\s+", ""));
        if (x != null) body.put("id", x.optString("id"));
        send("/api/admin/list", body, this::show);
    }

    // VPN

    private void vpnMenu(Component from) {
        menu(from, "Cambiar archivo", (Runnable) this::pickVpn, "Usuario y contraseña", (Runnable) this::vpnLogin, "Eliminar", (Runnable) () -> {
            if (Forms.ask(frame, "¿Eliminar la VPN?", "Dejará de estar en todos los dispositivos.", "Eliminar")) send("/api/admin/vpn/delete", new JSONObject(), this::show);
        });
    }

    private void vpnLogin() {
        Forms.Field user = Forms.field("Usuario (vacío si no lleva)", ""), password = Forms.secret("Contraseña");
        if (Forms.fill(frame, "Usuario de la VPN", "", "Guardar", () -> "", user, password)) {
            send("/api/admin/vpn", Server.json("user", user.text(), "password", password.text()), this::show);
        }
    }

    private void pickVpn() {
        FileDialog d = new FileDialog(frame, "Elige el archivo .ovpn", FileDialog.LOAD);
        d.setFile("*.ovpn");
        d.setVisible(true);
        if (d.getFile() != null) uploadVpn(new File(d.getDirectory(), d.getFile()));
    }

    void uploadVpn(File file) {
        String config;
        try {
            if (file.length() > 50000) {
                Forms.tell(frame, "Ese archivo no vale", "Es demasiado grande para ser un .ovpn");
                return;
            }
            config = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Forms.tell(frame, "No se pudo leer el archivo", file.getName());
            return;
        }
        send("/api/admin/vpn", Server.json("name", file.getName(), "config", config), r -> {
            show(r);
            if (!vpn.optBoolean("login") && config.matches("(?s).*(^|\n)\\s*auth-user-pass.*")) vpnLogin();
        });
    }
}
