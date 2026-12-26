package com.javier.iptv;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.KeyStroke;

/** Ventanas pequeñas con el aspecto de la app: preguntar, escribir y avisar. */
final class Forms {
    private Forms() {}

    /** Una ventana con título, contenido y botones; Esc la cierra. */
    static JDialog window(Window over, String title, String about, JComponent content, Btn... buttons) {
        JDialog d = new JDialog(over, "Lemonade", java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JPanel all = new JPanel(new BorderLayout(0, 18));
        all.setBackground(Theme.card);
        all.setBorder(BorderFactory.createEmptyBorder(26, 28, 22, 28));
        JPanel head = Ui.clear(null);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        Ui.Text t = new Ui.Text(title, Theme.strong(19), () -> Theme.fg);
        t.setName("Título de la ventana");
        head.add(t);
        if (!about.isEmpty()) {
            head.add(Box.createVerticalStrut(8));
            Ui.Text a = new Ui.Text("<html><div style='width:320px'>" + escape(about) + "</div></html>", Theme.text(14), () -> Theme.muted);
            a.setName("Texto de la ventana");
            head.add(a);
        }
        all.add(head, BorderLayout.NORTH);
        if (content != null) all.add(content, BorderLayout.CENTER);
        JPanel row = Ui.clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        for (Btn b : buttons) row.add(b);
        if (buttons.length > 0) all.add(row, BorderLayout.SOUTH);
        d.setContentPane(all);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        d.pack();
        if (d.getWidth() < 430) d.setSize(430, d.getHeight());
        d.setLocationRelativeTo(over);
        Theme.titleBar(d);
        return d;
    }

    static String escape(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>"); }

    static void tell(Window over, String title, String text) {
        JDialog[] d = new JDialog[1];
        Btn ok = new Btn(Btn.Kind.PRIMARY, null, "Entendido", () -> d[0].dispose());
        d[0] = window(over, title, text, null, ok);
        d[0].getRootPane().setDefaultButton(ok);
        d[0].setVisible(true);
    }

    static boolean ask(Window over, String title, String text, String yes) {
        JDialog[] d = new JDialog[1];
        boolean[] said = new boolean[1];
        Btn ok = new Btn(Btn.Kind.PRIMARY, null, yes, () -> {
            said[0] = true;
            d[0].dispose();
        });
        d[0] = window(over, title, text, null, new Btn(Btn.Kind.NORMAL, null, "Cancelar", () -> d[0].dispose()), ok);
        d[0].getRootPane().setDefaultButton(ok);
        d[0].setVisible(true);
        return said[0];
    }

    static final class Field {
        final JTextField box;
        private final String name;

        private Field(String name, String value, boolean secret) {
            this.name = name;
            box = secret ? new JPasswordField(value) : new JTextField(value);
            box.setName(name);
            box.setPreferredSize(new Dimension(380, 40));
        }

        String text() { return box instanceof JPasswordField p ? new String(p.getPassword()) : box.getText().trim(); }
    }

    static Field field(String name, String value) { return new Field(name, value, false); }

    static Field secret(String name) { return new Field(name, "", true); }

    /** Al guardar, "check" dice qué falta, o vacío si está bien; así la ventana no se cierra ni pierde lo escrito. */
    static boolean fill(Window over, String title, String about, String save, Supplier<String> check, Field... fields) {
        JPanel box = Ui.clear(null);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        for (Field f : fields) {
            Ui.Text label = new Ui.Text(f.name, Theme.text(13), () -> Theme.muted);
            label.setBorder(BorderFactory.createEmptyBorder(0, 0, 5, 0));
            for (Component c : new Component[] {label, f.box, Box.createVerticalStrut(12)}) {
                if (c instanceof JComponent j) j.setAlignmentX(0);
                box.add(c);
            }
        }
        Ui.Text wrong = new Ui.Text(" ", Theme.text(13), () -> Theme.bad);
        wrong.setName("Falta");
        box.add(wrong);
        JDialog[] d = new JDialog[1];
        boolean[] said = new boolean[1];
        Btn ok = new Btn(Btn.Kind.PRIMARY, null, save, () -> {
            String problem = check.get();
            wrong.setText(problem.isEmpty() ? " " : problem);
            if (!problem.isEmpty()) return;
            said[0] = true;
            d[0].dispose();
        });
        d[0] = window(over, title, about, box, new Btn(Btn.Kind.NORMAL, null, "Cancelar", () -> d[0].dispose()), ok);
        d[0].getRootPane().setDefaultButton(ok);
        Ui.later(fields[0].box::requestFocusInWindow);
        d[0].setVisible(true);
        return said[0];
    }
}
