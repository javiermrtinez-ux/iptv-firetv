package com.javier.iptv;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/** La guía de todos los canales, en parrilla, y los próximos partidos de lo que sigue la lista. */
final class GuideView extends JPanel {
    private static final String[] TYPES = {"Todo", "Deportes", "Cine", "Series", "Noticias", "Infantil", "Documentales"};
    private static final long LOADED = 24 * Times.HOUR;

    interface Host {
        void play(List<Channel> channels);

        /** Trabajo largo en segundo plano, de uno en uno. */
        void work(Runnable r);

        /** Ha cambiado lo que se sigue: hay que subirlo para toda la lista. */
        void followed();
    }

    private final Store store;
    private final Host host;
    private final Timeline timeline;
    private final JScrollPane scroll;
    private final JPanel moments = Ui.clear(new Ui.Wrap()), types = Ui.clear(new Ui.Wrap());
    private final CardLayout cards = new CardLayout();
    private final JPanel pages = Ui.clear(cards), matches = Ui.clear(null);
    private final Btn all, mine, watch, retry, bell, pick;
    private final Ui.Text title = new Ui.Text(" ", Theme.strong(17), () -> Theme.fg), where = new Ui.Text(" ", Theme.text(13), () -> Theme.muted);
    private final Ui.Text message = new Ui.Text(" ", Theme.text(14), () -> Theme.muted);
    private final JPanel info = new Ui.Card(new BorderLayout(16, 0));
    private boolean loading, again, follows, visible;
    private String type = "", query = "", error, shown = "";
    private long moment; // 0: ahora
    private Programme chosen;
    private int asked;

    GuideView(Store store, Host host) {
        super(new BorderLayout(0, 4));
        this.store = store;
        this.host = host;
        setOpaque(false);
        timeline = new Timeline(new Timeline.Listener() {
            @Override public void chosen(Programme p) { info(p); }

            @Override public void open(Programme p) { watch(p); }
        });
        scroll = timeline.scroll();
        all = new Btn(Btn.Kind.CHIP, null, "Todos los canales", () -> tab(false));
        mine = new Btn(Btn.Kind.CHIP, null, "Lo que sigo", () -> tab(true));
        retry = new Btn(Btn.Kind.NORMAL, null, "Actualizar la guía", () -> refresh(true));
        retry.setName("Actualizar la guía");
        watch = new Btn(Btn.Kind.PRIMARY, "play", "Ver ahora", () -> watch(chosen));
        bell = new Btn(Btn.Kind.NORMAL, "bell", "Avisarme", this::ring);
        pick = new Btn(Btn.Kind.NORMAL, null, "Elegir qué sigo", this::pick);
        JPanel top = Ui.clear(new BorderLayout(), Ui.clear(new Ui.Wrap(), all, mine));
        top.add(Ui.clear(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 8), pick, retry), BorderLayout.EAST);
        JPanel head = Ui.clear(null);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        info.setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 14));
        JPanel text = Ui.clear(null);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(where);
        text.add(Box.createVerticalStrut(3));
        text.add(title);
        info.add(text, BorderLayout.CENTER);
        info.add(Ui.clear(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0), bell, watch), BorderLayout.EAST);
        for (Component c : new Component[] {top, moments, types, Ui.pad(info, 4, 8, 6, 8), Ui.pad(message, 6, 12, 6, 12)}) {
            ((javax.swing.JComponent) c).setAlignmentX(0);
            head.add(c);
        }
        add(head, BorderLayout.NORTH);
        matches.setLayout(new BoxLayout(matches, BoxLayout.Y_AXIS));
        Ui.Card grid = new Ui.Card(new BorderLayout());
        grid.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        grid.add(scroll);
        pages.add(grid, "parrilla");
        pages.add(Ui.scroll(Ui.clear(new BorderLayout()), 40), "sigo");
        JPanel hold = (JPanel) ((JScrollPane) pages.getComponent(1)).getViewport().getView();
        hold.add(matches, BorderLayout.NORTH);
        add(pages, BorderLayout.CENTER);
        for (String t : TYPES) {
            Btn[] b = new Btn[1];
            b[0] = new Btn(Btn.Kind.CHIP, null, t, () -> {
                type = t.equals("Todo") ? "" : t;
                mark(types, b[0]);
                reload();
            });
            b[0].active(t.equals("Todo"));
            types.add(b[0]);
        }
        showMoments();
        info(null);
    }

    private static void mark(JPanel row, Btn on) {
        for (Component c : row.getComponents()) ((Btn) c).active(c == on);
    }

    private void showMoments() {
        moments.removeAll();
        long now = System.currentTimeMillis(), night = Times.at(now, 0, 21, 30);
        moment("Ahora", 0);
        if (night > now) moment("Esta noche", night);
        for (int i = 1; i < 8; i++) {
            long t = Times.at(now, i, 0, 0);
            moment(i == 1 ? "Mañana" : Times.shortDay(t), t);
        }
        moment = 0;
        ((Btn) moments.getComponent(0)).active(true);
    }

    private void moment(String name, long time) {
        Btn[] b = new Btn[1];
        b[0] = new Btn(Btn.Kind.CHIP, null, name, () -> {
            moment = time;
            mark(moments, b[0]);
            reload();
        });
        moments.add(b[0]);
    }

    /** Al abrirla: enseña lo guardado y, si ya tiene un día, la renueva. */
    void open() {
        visible = true;
        showMoments(); // puede llevar abierta desde ayer
        tab(follows);
        if (store.guideOld() || store.matchesTime() == 0 && !store.allFollows().isEmpty()) refresh(false);
    }

    void closed() { visible = false; }

    void search(String text) {
        query = Texts.norm(text).trim();
        if (visible) reload();
    }

    void country() { refresh(false); }

    void tab(boolean mine) {
        follows = mine;
        all.active(!mine);
        this.mine.active(mine);
        moments.setVisible(!mine);
        types.setVisible(!mine);
        pick.setVisible(mine);
        info.getParent().setVisible(!mine && chosen != null);
        cards.show(pages, mine ? "sigo" : "parrilla");
        reload();
    }

    /** Cada minuto avanza la raya de la hora y cambia lo que se está emitiendo. */
    void minute() {
        if (visible) reload();
    }

    private void say(String text) {
        message.setText(text.isEmpty() ? " " : text);
        message.getParent().setVisible(!text.isEmpty());
    }

    private void reload() {
        int turn = ++asked;
        if (follows) {
            showMatches();
            return;
        }
        boolean ready = store.guideReady();
        String t = type, q = query;
        long at = moment == 0 ? System.currentTimeMillis() : moment, from = at - at % (30 * Times.MINUTE);
        new Thread(() -> {
            List<Timeline.Line> lines = new ArrayList<>();
            Map<String, String> icons = new HashMap<>();
            if (ready) try {
                GuideDb db = store.guide();
                Timeline.Line line = null;
                for (Programme p : db.grid(from, from + LOADED)) {
                    if (line == null || !line.channel.equals(p.channel)) lines.add(line = new Timeline.Line(p.channel, p.where));
                    line.programmes.add(p);
                    // Con un filtro, solo los canales que dan algo de eso pronto; al buscar, en todo el día
                    line.fits |= (t.isEmpty() || p.type.equals(t) && p.start < from + 6 * Times.HOUR)
                            && (q.isEmpty() || Texts.norm(p.title + " " + p.where).contains(q));
                }
                lines.removeIf(l -> !l.fits);
                Map<String, String> byUrl = db.icons();
                db.links().forEach((id, channels) -> {
                    String icon = byUrl.get(channels.get(0).url);
                    if (icon != null) icons.put(id, icon);
                });
            } catch (RuntimeException e) {
                Main.log("Guía", e);
            }
            Ui.later(() -> {
                if (turn != asked) return;
                timeline.icons = icons;
                timeline.show(lines, from, from + LOADED, t, q);
                String key = moment + t + q + store.country();
                if (!key.equals(shown) && !lines.isEmpty()) {
                    timeline.toStart();
                    shown = key;
                }
                say(!lines.isEmpty() ? loading ? "Actualizando la guía…" : error != null ? error : "" : waiting());
            });
        }, "parrilla").start();
    }

    private String waiting() {
        return loading ? "Descargando la guía de tus canales. La primera vez puede tardar un par de minutos" : error != null ? error
                : !store.guideReady() ? "Todavía no hay guía" : "Nada en la guía con lo que has elegido";
    }

    private void info(Programme p) {
        chosen = p;
        info.getParent().setVisible(p != null && !follows);
        if (p == null) return;
        long now = System.currentTimeMillis();
        boolean live = p.start <= now && p.stop > now;
        String day = Times.sameDay(p.start, now) ? "" : Times.day(p.start, now) + ", ";
        where.setText(p.where + " · " + day + Times.span(p.start, p.stop) + (live ? " · quedan " + Times.length(p.stop - now) : "")
                + (p.type.isEmpty() ? "" : " · " + p.type));
        title.setText(p.title);
        bell.setVisible(p.start > now);
        bell.setText(rings(p) ? "Con aviso" : "Avisarme");
        bell.active(rings(p));
        watch.setText(live ? "Ver ahora" : "Ver el canal");
        info.revalidate();
        info.repaint();
    }

    private boolean rings(Programme p) {
        for (Programme b : store.bells()) if (b.key().equals(p.key())) return true;
        return false;
    }

    /** La campana: avisa un cuarto de hora antes. */
    private void ring() {
        if (chosen == null) return;
        store.toggleBell(chosen);
        info(chosen);
    }

    private void pick() {
        java.util.Set<String> on = FollowPicker.choose(javax.swing.SwingUtilities.getWindowAncestor(this), store.allFollows());
        if (on == null) return;
        store.follow(on);
        host.followed();
        refresh(false);
    }

    private void watch(Programme p) {
        if (p == null) return;
        List<Channel> found = store.guide().links(p.channel);
        if (!found.isEmpty()) host.play(found);
    }

    /** Descarga la guía si ya tiene un día, o ahora mismo si se pide, y busca lo que se sigue. */
    void refresh(boolean now) {
        if (loading) {
            again = true;
            return;
        }
        loading = true;
        again = false;
        error = null;
        retry.setEnabled(false);
        reload();
        host.work(() -> {
            String problem = null;
            try {
                store.refreshMatches(true, now);
            } catch (Store.UserError e) {
                problem = e.getMessage();
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                Main.log("Descarga de la guía", e);
                problem = "No se pudo descargar la guía (" + e.getClass().getSimpleName() + "). Pulsa «Actualizar la guía» para reintentar";
            }
            String text = problem;
            Ui.later(() -> {
                loading = false;
                error = text;
                retry.setEnabled(true);
                reload();
                if (again) refresh(false);
            });
        });
    }

    private void showMatches() {
        long now = System.currentTimeMillis();
        List<Match> found = new ArrayList<>(store.matches());
        found.addAll(store.fixtures()); // detrás de lo que ya tiene canal
        found.removeIf(m -> m.stop < now || !query.isEmpty() && !Texts.norm(m.title + " " + m.where).contains(query));
        matches.removeAll();
        String day = "";
        for (Match m : found) {
            String d = m.rough ? "Día por confirmar" : m.start <= now ? "Ahora" : Times.day(m.start, now);
            if (!d.equals(day)) {
                Ui.Text t = new Ui.Text(d, Theme.strong(15), () -> Theme.fg);
                t.setBorder(BorderFactory.createEmptyBorder(day.isEmpty() ? 6 : 18, 12, 8, 0));
                matches.add(t);
                day = d;
            }
            matches.add(match(m, now));
        }
        matches.revalidate();
        matches.repaint();
        say(error != null ? error : loading ? "Buscando en la guía…" : !found.isEmpty() ? ""
                : store.allFollows().isEmpty() ? "Todavía no sigues nada. Pulsa «Elegir qué sigo»"
                : "Ningún partido de lo que sigues en los próximos días");
    }

    private Component match(Match m, long now) {
        Ui.Card card = new Ui.Card(new BorderLayout(18, 0));
        card.setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 14));
        String[] teams = Teams.split(m.title);
        Ui.Text hour = new Ui.Text(m.rough ? Times.date(m.start) : Times.hour(m.start), Theme.strong(m.rough ? 14 : 22), () -> Theme.fg);
        hour.setPreferredSize(new Dimension(92, 40));
        JPanel text = Ui.clear(null);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(new Ui.Text(teams == null ? m.title : teams[1] + " – " + teams[2], Theme.strong(16), () -> Theme.fg));
        String cup = teams == null || teams[0].isEmpty() ? m.follow : teams[0];
        text.add(new Ui.Text(cup + " · " + (m.planned() ? m.note + " · canal por confirmar" : m.place()), Theme.text(13), () -> Theme.muted));
        card.add(hour, BorderLayout.WEST);
        card.add(text, BorderLayout.CENTER);
        if (!m.channels.isEmpty()) {
            card.add(new Btn(m.start <= now ? Btn.Kind.PRIMARY : Btn.Kind.NORMAL, "play", m.start <= now ? "Ver ahora" : "Ver el canal",
                    () -> host.play(m.channels)), BorderLayout.EAST);
        }
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 68));
        JPanel out = Ui.pad(card, 0, 8, 8, 8);
        out.setAlignmentX(0);
        out.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));
        return out;
    }
}
