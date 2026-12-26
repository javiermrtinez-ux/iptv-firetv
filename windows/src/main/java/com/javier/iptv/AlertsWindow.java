package com.javier.iptv;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;

/** Avisos de una lista, de un dispositivo o de este equipo: cuándo y de qué. */
final class AlertsWindow {
    private static final int MAX = 10; // el servidor rechaza más

    interface Done {
        /** @param follow null si no se elige aquí; @param reset volver a los de la lista. */
        void save(String when, String follow, boolean reset);
    }

    private final Map<String, Boolean> times = new LinkedHashMap<>();
    private final Set<String> follows;
    private final JPanel box = Ui.clear(null);
    private final Ui.Text wrong = new Ui.Text(" ", Theme.text(13), () -> Theme.bad);
    private final JDialog window;

    /**
     * @param follow lo que se sigue, separado por saltos de línea; null si no se elige aquí
     * @param own tiene avisos propios y se puede volver a los de la lista
     * @param extra lo que se añade debajo, o null
     */
    AlertsWindow(Window over, String title, String about, String when, String follow, boolean own, JComponent extra, Btn test, Done done) {
        for (String s : new String[] {"1440", "10:00", "15"}) times.put(s, false);
        for (String s : when.split(",")) if (!s.isEmpty()) times.put(s, true);
        follows = follow == null ? null : new LinkedHashSet<>(List.of(follow.split("\n")));
        if (follows != null) follows.remove("");
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        JPanel hold = Ui.clear(new BorderLayout());
        hold.add(box, BorderLayout.NORTH);
        JPanel all = Ui.clear(new BorderLayout(0, 8));
        JScrollPane scroll = Ui.scroll(hold, 34);
        scroll.setPreferredSize(new Dimension(420, follows == null ? 210 : 330));
        all.add(scroll, BorderLayout.CENTER);
        JPanel under = Ui.clear(null);
        under.setLayout(new BoxLayout(under, BoxLayout.Y_AXIS));
        if (extra != null) under.add(extra);
        under.add(wrong);
        FollowPicker.left(extra, wrong);
        all.add(under, BorderLayout.SOUTH);
        List<Btn> buttons = new ArrayList<>();
        if (test != null) buttons.add(test);
        JDialog[] d = new JDialog[1];
        if (own) buttons.add(new Btn(Btn.Kind.NORMAL, null, "Usar los de la lista", () -> {
            d[0].dispose();
            done.save("", null, true);
        }));
        buttons.add(new Btn(Btn.Kind.PRIMARY, null, "Guardar", () -> {
            Set<String> chosen = on();
            if (chosen.size() > MAX) {
                wrong.setText("Como mucho, " + MAX + " avisos");
                return;
            }
            d[0].dispose();
            done.save(String.join(",", chosen), follows == null ? null : String.join("\n", follows), false);
        }));
        fill();
        window = d[0] = Forms.window(over, title, about, all, buttons.toArray(new Btn[0]));
    }

    void show() { window.setVisible(true); }

    private Set<String> on() {
        Set<String> out = new LinkedHashSet<>();
        times.forEach((k, v) -> {
            if (v) out.add(k);
        });
        return out;
    }

    private void fill() {
        box.removeAll();
        head("Cuándo");
        List<String> order = new ArrayList<>(times.keySet());
        order.sort((a, b) -> Times.order(a) - Times.order(b));
        for (String rule : order) line(FollowPicker.check(Times.rule(rule), times.get(rule), yes -> times.put(rule, yes)));
        Btn add = new Btn(Btn.Kind.CHIP, null, "Añadir otro aviso", null);
        add.addActionListener(e -> more(add));
        line(add);
        if (follows != null) {
            head("De qué");
            for (String id : follows) {
                JCheckBox c = FollowPicker.check(id.substring(id.indexOf('/') + 1), true, yes -> {});
                c.addActionListener(e -> {
                    follows.remove(id);
                    fill();
                });
                line(c);
            }
            line(new Btn(Btn.Kind.CHIP, null, "Elegir equipos y torneos", () -> {
                Set<String> chosen = FollowPicker.choose(window, follows);
                if (chosen == null) return;
                follows.clear();
                follows.addAll(chosen);
                fill();
            }));
        }
        box.revalidate();
        box.repaint();
    }

    private void head(String text) {
        Ui.Text t = new Ui.Text(text, Theme.strong(14), () -> Theme.fg);
        t.setBorder(BorderFactory.createEmptyBorder(box.getComponentCount() == 0 ? 0 : 18, 0, 6, 0));
        line(t);
    }

    private void line(JComponent c) {
        c.setAlignmentX(0);
        box.add(c);
    }

    private void more(Btn from) {
        JPopupMenu menu = new JPopupMenu();
        for (String s : new String[] {"2880", "720", "360", "180", "120", "60", "30", "5", "09:00", "12:00", "16:00", "20:00"}) {
            if (!times.getOrDefault(s, false)) menu.add(Ui.item(Times.rule(s), false, () -> turnOn(s)));
        }
        menu.add(Ui.item("El mismo día a otra hora…", false, () -> {
            Forms.Field hour = Forms.field("Hora, por ejemplo 17:30", "");
            if (Forms.fill(window, "¿A qué hora?", "", "Añadir", () -> hour.text().matches("([01]?\\d|2[0-3]):[0-5]\\d") ? "" : "Escríbela como 17:30", hour)) {
                turnOn(hour.text().length() == 4 ? "0" + hour.text() : hour.text());
            }
        }));
        menu.show(from, 0, from.getHeight() + 4);
    }

    private void turnOn(String rule) {
        times.put(rule, true);
        fill();
    }
}
