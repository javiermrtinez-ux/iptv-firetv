package com.javier.iptv;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;

/** La parrilla: un canal por fila y las horas a lo ancho. Un clic elige un programa; doble clic lo pone. */
final class Timeline extends JComponent implements Scrollable {
    interface Listener {
        void chosen(Programme p);

        void open(Programme p);
    }

    static final class Line {
        final String channel, name;
        final List<Programme> programmes = new ArrayList<>();
        boolean fits;

        Line(String channel, String name) {
            this.channel = channel;
            this.name = name;
        }
    }

    static final int HOUR = 280, ROW = 58, SIDE = 210, TOP = 30;

    private List<Line> lines = new ArrayList<>();
    private long from, to;
    private String type = "", query = "";
    private Programme chosen, over;
    /** El logo de cada canal de la guía. */
    Map<String, String> icons = new HashMap<>();
    private final JComponent names = new Names(), hours = new Hours();

    Timeline(Listener listener) {
        setName("Parrilla");
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                Programme p = at(e.getPoint());
                if (p == null || e.getButton() != MouseEvent.BUTTON1) return;
                choose(p);
                if (e.getClickCount() == 2) listener.open(p);
                else listener.chosen(p);
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                Programme p = at(e.getPoint());
                if (p == over) return;
                over = p;
                setToolTipText(p == null ? null : p.title + " (" + Times.span(p.start, p.stop) + ")");
                setCursor(Cursor.getPredefinedCursor(p == null ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                over = null;
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    JScrollPane scroll() {
        JScrollPane s = Ui.scroll(this, ROW);
        s.setRowHeaderView(names);
        s.setColumnHeaderView(hours);
        s.getRowHeader().setOpaque(false);
        s.getColumnHeader().setOpaque(false);
        // La rueda con mayúsculas mueve las horas; sin ella, los canales
        s.getHorizontalScrollBar().setUnitIncrement(HOUR / 2);
        return s;
    }

    void show(List<Line> lines, long from, long to, String type, String query) {
        this.lines = lines;
        this.from = from;
        this.to = to;
        this.type = type;
        this.query = query;
        revalidate();
        names.revalidate();
        hours.revalidate();
        repaint();
        names.repaint();
        hours.repaint();
    }

    List<Line> lines() { return lines; }

    void choose(Programme p) {
        chosen = p;
        repaint();
    }

    void toStart() { scrollRectToVisible(new Rectangle(0, 0, 1, 1)); }

    private int x(long time) { return (int) ((time - from) * HOUR / Times.HOUR); }

    /** Donde cae un programa, para las pruebas y para saber qué se ha pulsado. */
    Rectangle place(int row, Programme p) {
        int a = Math.max(0, x(p.start)), b = Math.min(getWidth(), x(p.stop));
        return new Rectangle(a, row * ROW, Math.max(2, b - a), ROW);
    }

    private Programme at(Point p) {
        int row = p.y / ROW;
        if (p.y < 0 || row >= lines.size()) return null;
        Programme found = null; // si dos se pisan, el último, que es el que queda encima
        for (Programme q : lines.get(row).programmes) if (place(row, q).contains(p)) found = q;
        return found;
    }

    private boolean fits(Programme p) {
        return (type.isEmpty() || p.type.equals(type)) && (query.isEmpty() || Texts.norm(p.title + " " + p.where).contains(query));
    }

    @Override
    protected void paintComponent(Graphics old) {
        Graphics2D g = Theme.smooth(old);
        Rectangle clip = g.getClipBounds();
        long now = System.currentTimeMillis();
        for (int row = Math.max(0, clip.y / ROW); row < lines.size() && row * ROW < clip.y + clip.height; row++) {
            for (Programme p : lines.get(row).programmes) {
                Rectangle r = place(row, p);
                if (!r.intersects(clip)) continue;
                boolean live = p.start <= now && p.stop > now, on = p == chosen, fits = fits(p);
                int w = Math.max(2, r.width - 4), h = ROW - 6;
                g.setColor(on ? Theme.fg : p == over ? Theme.line : live ? Theme.hover : Theme.card);
                g.fillRoundRect(r.x + 2, r.y + 3, w, h, 12, 12);
                if (!on) {
                    g.setColor(Theme.line);
                    g.draw(new java.awt.geom.RoundRectangle2D.Float(r.x + 2.5f, r.y + 3.5f, Math.max(1, w - 1), h - 1, 12, 12));
                }
                // El título se lee aunque el programa empiece antes de lo que se ve
                int left = Math.max(r.x, clip(r)) + 12, wide = r.x + r.width - left - 10;
                if (wide < 14) continue;
                Theme.draw(g, p.title, live ? Theme.strong(13) : Theme.text(13), on ? Theme.onFg : fits ? Theme.fg : Theme.muted, left, r.y + 26, wide);
                Theme.draw(g, Times.hour(p.start), Theme.text(12), on ? Theme.onFg : Theme.muted, left, r.y + 43, wide);
            }
        }
        if (now >= from && now < to) {
            g.setColor(Theme.bar);
            g.fillRect(x(now) - 1, clip.y, 2, clip.height);
        }
        g.dispose();
    }

    private int clip(Rectangle r) { return getVisibleRect().x; }

    @Override public Dimension getPreferredSize() { return new Dimension((int) ((to - from) * HOUR / Times.HOUR), lines.size() * ROW); }

    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }

    @Override public int getScrollableUnitIncrement(Rectangle v, int way, int by) { return way == javax.swing.SwingConstants.VERTICAL ? ROW : HOUR / 2; }

    @Override public int getScrollableBlockIncrement(Rectangle v, int way, int by) { return way == javax.swing.SwingConstants.VERTICAL ? v.height - ROW : v.width / 2; }

    @Override public boolean getScrollableTracksViewportWidth() { return false; }

    @Override public boolean getScrollableTracksViewportHeight() { return false; }

    @Override public javax.swing.JToolTip createToolTip() { return Ui.plain(super.createToolTip()); }

    private final class Names extends JComponent {
        @Override public Dimension getPreferredSize() { return new Dimension(SIDE, lines.size() * ROW); }

        @Override
        protected void paintComponent(Graphics old) {
            Graphics2D g = Theme.smooth(old);
            Rectangle clip = g.getClipBounds();
            for (int row = Math.max(0, clip.y / ROW); row < lines.size() && row * ROW < clip.y + clip.height; row++) {
                Line l = lines.get(row);
                Pictures.draw(g, icons.get(l.channel), l.name, 8, row * ROW + 10, 54, 36);
                Theme.draw(g, l.name, Theme.strong(13), Theme.fg, 72, row * ROW + 33, SIDE - 80);
            }
            g.dispose();
        }
    }

    private final class Hours extends JComponent {
        @Override public Dimension getPreferredSize() { return new Dimension(Timeline.this.getPreferredSize().width, TOP); }

        @Override
        protected void paintComponent(Graphics old) {
            Graphics2D g = Theme.smooth(old);
            for (long t = from; t < to; t += 30 * Times.MINUTE) Theme.draw(g, Times.hour(t), Theme.text(12), Theme.muted, x(t) + 6, 20, 60);
            long now = System.currentTimeMillis();
            if (now >= from && now < to) {
                int x = Math.max(0, x(now) - 24);
                g.setColor(Theme.bar);
                g.fillRoundRect(x, 4, 48, 22, 11, 11);
                Theme.draw(g, Times.hour(now), Theme.strong(12), Theme.dark ? new java.awt.Color(0x171717) : java.awt.Color.WHITE, x + 8, 20, 40);
            }
            g.dispose();
        }
    }
}
