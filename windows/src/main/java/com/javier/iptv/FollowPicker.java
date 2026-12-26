package com.javier.iptv;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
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
import javax.swing.JScrollPane;

/** Todos los torneos y equipos en una ventana, para este equipo o para toda una lista. */
final class FollowPicker {
    private final Set<String> on;
    private final JPanel box = Ui.clear(null);
    private boolean saved;

    private FollowPicker(Set<String> on) { this.on = new LinkedHashSet<>(on); }

    /** Lo elegido, o null si se cancela. */
    static Set<String> choose(Window over, Set<String> now) {
        FollowPicker p = new FollowPicker(now);
        p.box.setLayout(new BoxLayout(p.box, BoxLayout.Y_AXIS));
        p.fill();
        JDialog[] d = new JDialog[1];
        Btn add = new Btn(Btn.Kind.NORMAL, null, "Añadir otro equipo", () -> {
            Forms.Field name = Forms.field("Nombre tal como sale en la guía", "");
            if (!Forms.fill(d[0], "Añadir equipo", "De fútbol o de otro deporte", "Añadir",
                    () -> Texts.norm(name.text()).trim().length() < 3 ? "Escribe al menos 3 letras" : "", name)) return;
            String team = name.text();
            p.on.add(Follow.custom(team.length() > 60 ? team.substring(0, 60) : team).id);
            p.fill();
        });
        Btn save = new Btn(Btn.Kind.PRIMARY, null, "Guardar", () -> {
            p.saved = true;
            d[0].dispose();
        });
        JPanel hold = Ui.clear(new BorderLayout());
        hold.add(p.box, BorderLayout.NORTH);
        JScrollPane scroll = Ui.scroll(hold, 34);
        scroll.setPreferredSize(new Dimension(420, 430));
        d[0] = Forms.window(over, "¿Qué quieres seguir?", "", scroll, add, new Btn(Btn.Kind.NORMAL, null, "Cancelar", () -> d[0].dispose()), save);
        d[0].setVisible(true);
        return p.saved ? p.on : null;
    }

    private void fill() {
        box.removeAll();
        Map<String, List<Follow>> sports = new LinkedHashMap<>();
        for (Follow f : Follow.selected(on)) if (f.sport.equals(Follow.CUSTOM)) sports.computeIfAbsent(f.sport, k -> new java.util.ArrayList<>()).add(f);
        for (Follow f : Follow.CATALOG) sports.computeIfAbsent(f.sport, k -> new java.util.ArrayList<>()).add(f);
        sports.forEach((sport, all) -> {
            Ui.Text t = new Ui.Text(sport, Theme.strong(14), () -> Theme.fg);
            t.setBorder(BorderFactory.createEmptyBorder(box.getComponentCount() == 0 ? 0 : 16, 0, 6, 0));
            line(t);
            for (Follow f : all) {
                line(check(f.name, on.contains(f.id), yes -> {
                    if (yes) on.add(f.id);
                    else on.remove(f.id);
                }));
            }
        });
        box.revalidate();
        box.repaint();
    }

    private void line(JComponent c) {
        c.setAlignmentX(0);
        box.add(c);
    }

    interface Turned { void to(boolean on); }

    static JCheckBox check(String text, boolean on, Turned turned) {
        JCheckBox c = Ui.plain(new JCheckBox());
        c.setText(text);
        c.setSelected(on);
        c.setName(text);
        c.setOpaque(false);
        c.setIconTextGap(10);
        c.setBorder(BorderFactory.createEmptyBorder(6, 2, 6, 2));
        c.addActionListener(e -> turned.to(c.isSelected()));
        return c;
    }

    static void left(Component... all) {
        for (Component c : all) if (c instanceof JComponent j) j.setAlignmentX(0);
    }
}
