package com.javier.iptv;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;

/** Favoritos, todos los canales y los grupos de la lista, con cuántos canales tiene cada uno. */
final class GroupList extends JList<String> {
    // No HEIGHT: ese nombre ya lo tienen todos los componentes, con otro valor
    private static final int TALL = 42;

    private Map<String, Integer> sizes = Map.of();
    private int over = -1;

    GroupList(Runnable chosen) {
        setName("Grupos");
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFixedCellHeight(TALL);
        setFixedCellWidth(100);
        setOpaque(false);
        setCellRenderer(new Row());
        addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && getSelectedIndex() >= 0) chosen.run();
        });
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) { hover(e.getY() / TALL); }

            @Override public void mouseExited(MouseEvent e) { hover(-1); }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private void hover(int i) {
        if (i == over) return;
        over = i;
        repaint();
    }

    void show(List<String> names, Map<String, Integer> sizes, String chosen) {
        this.sizes = sizes;
        setListData(names.toArray(new String[0]));
        setSelectedValue(chosen, false);
    }

    @Override public boolean getScrollableTracksViewportWidth() { return true; }

    private final class Row extends JComponent implements ListCellRenderer<String> {
        private String name;
        private boolean on, hover;

        @Override
        public Component getListCellRendererComponent(JList<? extends String> list, String name, int index, boolean selected, boolean focus) {
            this.name = name;
            on = selected;
            hover = index == over;
            return this;
        }

        @Override public Dimension getPreferredSize() { return new Dimension(100, TALL); }

        @Override
        protected void paintComponent(Graphics old) {
            Graphics2D g = Theme.smooth(old);
            int w = getWidth();
            if (on || hover) {
                g.setColor(on ? Theme.fg : Theme.hover);
                g.fillRoundRect(6, 2, w - 12, TALL - 4, 14, 14);
            }
            String n = String.valueOf(sizes.getOrDefault(name, 0));
            int right = (int) Math.ceil(Theme.width(n, Theme.text(12)));
            Theme.draw(g, n, Theme.text(12), on ? Theme.onFg : Theme.muted, w - 18 - right, 26, right + 2);
            Theme.draw(g, name, on ? Theme.strong(14) : Theme.text(14), on ? Theme.onFg : Theme.fg, 18, 26, w - 18 - 30 - right);
            g.dispose();
        }
    }
}
