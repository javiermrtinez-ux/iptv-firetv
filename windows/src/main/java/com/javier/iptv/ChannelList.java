package com.javier.iptv;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.AbstractListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;

/** Los canales: logo, nombre, lo que echan ahora y la estrella. Un clic lo pone; doble clic, a pantalla completa. */
final class ChannelList extends JList<Channel> {
    interface Listener {
        void play(int index);

        void full();

        void favorite(Channel c);
    }

    // No HEIGHT: ese nombre ya lo tienen todos los componentes, con otro valor
    private static final int TALL = 66, STAR = 56;

    List<Channel> channels = List.of();
    Map<String, Programme> onAir = new HashMap<>();
    Map<String, String> icons = new HashMap<>();
    Set<String> favorites = Set.of();
    private final Player player;
    private int over = -1;
    private boolean overStar;

    ChannelList(Player player, Listener listener) {
        this.player = player;
        setName("Canales");
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFixedCellHeight(TALL);
        setFixedCellWidth(300);
        setOpaque(false);
        setCellRenderer(new Row());
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int i = at(e.getPoint());
                if (i < 0 || e.getButton() != MouseEvent.BUTTON1) return;
                if (star(e.getPoint())) listener.favorite(channels.get(i));
                else if (e.getClickCount() == 2) listener.full();
                else if (e.getClickCount() == 1 && !player.shows(channels.get(i))) listener.play(i);
            }

            @Override public void mouseMoved(MouseEvent e) { hover(at(e.getPoint()), star(e.getPoint())); }

            @Override public void mouseExited(MouseEvent e) { hover(-1, false); }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private int at(Point p) {
        int i = p.y / TALL;
        return p.y >= 0 && i < channels.size() ? i : -1;
    }

    private boolean star(Point p) { return p.x > getWidth() - STAR; }

    private void hover(int i, boolean star) {
        if (i == over && star == overStar) return;
        over = i;
        overStar = star;
        setCursor(Cursor.getPredefinedCursor(i < 0 ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
        repaint();
    }

    void show(List<Channel> list) {
        channels = list;
        setModel(new AbstractListModel<>() {
            @Override public int getSize() { return list.size(); }

            @Override public Channel getElementAt(int i) { return list.get(i); }
        });
    }

    @Override public boolean getScrollableTracksViewportWidth() { return true; }

    private final class Row extends JComponent implements ListCellRenderer<Channel> {
        private Channel c;
        private int index;
        private boolean chosen;

        @Override
        public Component getListCellRendererComponent(JList<? extends Channel> list, Channel c, int index, boolean selected, boolean focus) {
            this.c = c;
            this.index = index;
            chosen = selected && list.isFocusOwner();
            return this;
        }

        @Override public Dimension getPreferredSize() { return new Dimension(300, TALL); }

        @Override
        protected void paintComponent(Graphics old) {
            Graphics2D g = Theme.smooth(old);
            int w = getWidth();
            boolean on = player.shows(c);
            if (on || index == over || chosen) {
                g.setColor(Theme.hover);
                g.fillRoundRect(6, 3, w - 12, TALL - 6, 14, 14);
            }
            if (chosen) {
                g.setColor(Theme.fg);
                g.draw(new java.awt.geom.RoundRectangle2D.Float(6.5f, 3.5f, w - 13, TALL - 7, 14, 14));
            } else if (index > 0 && index != over && !on) {
                g.setColor(Theme.line);
                g.fillRect(16, 0, w - 32, 1);
            }
            String icon = icons.get(c.url);
            Pictures.draw(g, icon != null ? icon : c.logo, c.name, 16, 13, 60, 40);
            int x = 90, wide = w - x - STAR - 8;
            Programme now = onAir.get(c.url);
            long time = System.currentTimeMillis();
            boolean known = now != null && now.stop > time;
            Theme.draw(g, c.name, on ? Theme.strong(15) : Theme.text(15), Theme.fg, x, known ? 24 : 30, wide);
            if (known) {
                String until = "hasta " + Times.hour(now.stop);
                int right = (int) Math.ceil(Theme.width(until, Theme.text(12)));
                Theme.draw(g, now.title, Theme.text(13), Theme.fg, x, 43, wide - right - 12);
                Theme.draw(g, until, Theme.text(12), Theme.muted, x + wide - right, 43, right + 2);
                Ui.bar(g, x, 51, wide, (time - now.start) / (double) Math.max(1, now.stop - now.start));
            } else {
                Theme.draw(g, Folders.label(c.group), Theme.text(13), Theme.muted, x, 48, wide);
            }
            boolean fav = favorites.contains(c.key());
            int sx = w - STAR + 4, sy = (TALL - 36) / 2;
            if (fav || index == over && overStar) {
                g.setColor(fav ? Theme.warnBg : Theme.line);
                g.fillRoundRect(sx, sy, 36, 36, 12, 12);
            }
            Theme.icon(fav ? "star" : "star_off", 20, fav ? Theme.warn : Theme.muted).paintIcon(this, g, sx + 8, sy + 8);
            g.dispose();
        }
    }

    /** Deja a la vista el canal que se está viendo. */
    void reveal() {
        for (int i = 0; i < channels.size(); i++) {
            if (!player.shows(channels.get(i))) continue;
            setSelectedIndex(i);
            Rectangle r = getCellBounds(i, i);
            if (r != null && !getVisibleRect().contains(r)) scrollRectToVisible(r);
            return;
        }
    }
}
