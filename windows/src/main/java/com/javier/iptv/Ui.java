package com.javier.iptv;

import android.content.Context;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;

/** Piezas sueltas de las pantallas. */
final class Ui {
    private Ui() {}

    /**
     * Swing toma por una página web cualquier texto que empiece por una etiqueta. Los nombres de canales, programas y
     * dispositivos vienen de fuera: se pintan siempre tal cual. Hay que llamarlo antes de poner el texto.
     */
    static <T extends JComponent> T plain(T c) {
        c.putClientProperty("html.disable", true);
        return c;
    }

    static boolean tv(Context c) { return false; }

    /** Una tarjeta con esquinas redondas y borde fino. */
    static final class Card extends JPanel {
        Card(java.awt.LayoutManager layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics old) {
            Graphics2D g = Theme.smooth(old);
            g.setColor(Theme.card);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 20, 20);
            g.setColor(Theme.line);
            g.draw(new java.awt.geom.RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 20, 20));
            g.dispose();
        }
    }

    /** Un texto con su letra y su color, que cambia solo al cambiar el aspecto. Se corta si no cabe. */
    static final class Text extends JLabel {
        private final Supplier<Color> color;
        private boolean lines;

        Text(String text, java.awt.Font font, Supplier<Color> color) {
            plain(this);
            this.color = color;
            setFont(font);
            super.setText(text);
        }

        /** Un texto largo, en las líneas que haga falta para ese ancho. */
        Text lines(int width, String text) {
            lines = true;
            putClientProperty("html.disable", null);
            super.setText("<html><div style='width:" + width + "px'>" + Forms.escape(text) + "</div></html>");
            return this;
        }

        @Override public Color getForeground() { return color == null ? super.getForeground() : color.get(); }

        @Override
        public void setText(String s) {
            super.setText(s);
            setToolTipText(s == null || s.isEmpty() ? null : s);
        }

        @Override public JToolTip createToolTip() { return plain(super.createToolTip()); }

        @Override public Dimension getMinimumSize() { return new Dimension(0, super.getMinimumSize().height); }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            if (isPreferredSizeSet() || lines) return d;
            Insets in = getInsets();
            return new Dimension((int) Math.ceil(Theme.width(getText(), getFont())) + in.left + in.right + 1, d.height);
        }

        @Override
        protected void paintComponent(Graphics old) {
            if (lines) {
                super.paintComponent(old);
                return;
            }
            Graphics2D g = Theme.smooth(old);
            Insets in = getInsets();
            java.awt.FontMetrics m = g.getFontMetrics(getFont());
            Theme.draw(g, getText(), getFont(), getForeground(), in.left, in.top + (getHeight() - in.top - in.bottom - m.getHeight()) / 2 + m.getAscent(),
                    getWidth() - in.left - in.right);
            g.dispose();
        }
    }

    /** Lo que ya ha pasado de un programa. */
    static final class Progress extends JComponent {
        private double part = -1;

        void show(Programme p, long now) {
            part = p == null || p.stop <= p.start ? -1 : Math.min(1, Math.max(0, (now - p.start) / (double) (p.stop - p.start)));
            repaint();
        }

        @Override public Dimension getPreferredSize() { return new Dimension(80, 4); }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, 4); }

        @Override
        protected void paintComponent(Graphics old) {
            if (part < 0) return;
            Graphics2D g = Theme.smooth(old);
            bar(g, 0, 0, getWidth(), part);
            g.dispose();
        }
    }

    static void bar(Graphics2D g, int x, int y, int width, double part) {
        g.setColor(Theme.line);
        g.fillRoundRect(x, y, width, 4, 4, 4);
        g.setColor(Theme.bar);
        g.fillRoundRect(x, y, Math.max(4, (int) (width * part)), 4, 4, 4);
    }

    /** Botones en fila que pasan a la siguiente línea si no caben. */
    static final class Wrap extends FlowLayout {
        Wrap() { super(LEFT, 8, 8); }

        @Override
        public Dimension preferredLayoutSize(Container c) {
            int width = c.getWidth() > 0 ? c.getWidth() : c.getParent() != null && c.getParent().getWidth() > 0 ? c.getParent().getWidth() : 10000;
            int x = 0, height = 0, row = 0, widest = 0;
            for (Component k : c.getComponents()) {
                if (!k.isVisible()) continue;
                Dimension d = k.getPreferredSize();
                if (x > 0 && x + getHgap() + d.width > width - 2 * getHgap()) {
                    height += row + getVgap();
                    x = row = 0;
                }
                x += (x > 0 ? getHgap() : 0) + d.width;
                row = Math.max(row, d.height);
                widest = Math.max(widest, x);
            }
            return new Dimension(widest + 2 * getHgap(), height + row + 2 * getVgap());
        }

        @Override public Dimension minimumLayoutSize(Container c) { return new Dimension(100, preferredLayoutSize(c).height); }
    }

    /** Una línea de un menú, con su marca si es la que está puesta. */
    static javax.swing.JMenuItem item(String text, boolean on, Runnable action) {
        javax.swing.JMenuItem i = plain(new javax.swing.JMenuItem(on ? Theme.icon("check", 16, Theme.fg) : null));
        i.setText(text);
        i.addActionListener(e -> action.run());
        return i;
    }

    static JPanel clear(java.awt.LayoutManager layout, Component... all) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        for (Component c : all) p.add(c);
        return p;
    }

    static JPanel pad(Component c, int top, int left, int bottom, int right) {
        JPanel p = clear(new BorderLayout(), c);
        p.setBorder(BorderFactory.createEmptyBorder(top, left, bottom, right));
        return p;
    }

    static JScrollPane scroll(Component c, int step) {
        JScrollPane s = new JScrollPane(c);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setViewportBorder(null);
        s.setOpaque(false);
        s.getViewport().setOpaque(false);
        s.getVerticalScrollBar().setUnitIncrement(step);
        s.getHorizontalScrollBar().setUnitIncrement(step);
        return s;
    }

    /** Trabajo fuera de la pantalla y, al acabar, su resultado en ella. */
    static void later(Runnable r) { SwingUtilities.invokeLater(r); }
}
