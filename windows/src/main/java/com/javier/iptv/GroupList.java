package com.javier.iptv;

import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;

/** Favoritos, todos los canales y las carpetas por tipos, con cuántos canales tiene cada una y su estrella para que salga arriba. */
final class GroupList extends JList<String> {
    // No HEIGHT: ese nombre ya lo tienen todos los componentes, con otro valor
    private static final int TALL = 42, STAR = 38;
    private static final Color LIME = new Color(0xC3EE3D);
    /** Delante de los rótulos, que no se pueden elegir. */
    static final char HEADER = '\u0001';

    private Map<String, Integer> sizes = Map.of();
    private Set<String> starred = Set.of();
    private Map<String, String> icons = Map.of();
    private final Consumer<String> star;
    private int over = -1, before;
    private boolean overStar;

    /** star: recibe la carpeta o el tipo, sin la marca de rótulo. */
    GroupList(Runnable chosen, Consumer<String> star) {
        this.star = star;
        setName("Grupos");
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFixedCellHeight(TALL);
        setFixedCellWidth(100);
        setOpaque(false);
        setCellRenderer(new Row());
        addListSelectionListener(e -> {
            int i = getSelectedIndex();
            if (i < 0) return;
            if (header(getModel().getElementAt(i))) { // con las flechas del teclado se saltan los rótulos
                setSelectedIndex(i > before ? i + 1 : i - 1);
                return;
            }
            before = i;
            if (!e.getValueIsAdjusting()) chosen.run();
        });
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) { hover(e.getY() / TALL, star(e)); }

            @Override public void mouseExited(MouseEvent e) { hover(-1, false); }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private static boolean header(String name) { return name.charAt(0) == HEADER; }

    /** Favoritos, todos y el rótulo de las destacadas no llevan estrella. */
    private static boolean canStar(String name) {
        return !name.equals(MainWindow.FAV) && !name.equals(MainWindow.ALL) && !name.equals(HEADER + "Destacadas");
    }

    private boolean star(MouseEvent e) { return e.getX() > getWidth() - STAR; }

    /** La estrella y los rótulos no cambian de carpeta. */
    @Override
    protected void processMouseEvent(MouseEvent e) {
        int i = e.getY() / TALL;
        String name = i >= 0 && i < getModel().getSize() ? getModel().getElementAt(i) : null;
        boolean press = e.getID() == MouseEvent.MOUSE_PRESSED, on = name != null && canStar(name) && star(e);
        if (press && on && e.getButton() == MouseEvent.BUTTON1) star.accept(header(name) ? name.substring(1) : name);
        if (e.getID() == MouseEvent.MOUSE_EXITED || e.getID() == MouseEvent.MOUSE_ENTERED || name != null && !on && !header(name)) super.processMouseEvent(e);
    }

    @Override
    protected void processMouseMotionEvent(MouseEvent e) {
        if (e.getID() == MouseEvent.MOUSE_MOVED) super.processMouseMotionEvent(e); // arrastrando no se elige
    }

    private void hover(int i, boolean star) {
        if (i == over && star == overStar) return;
        over = i;
        overStar = star;
        repaint();
    }

    /** icons: el dibujo de cada carpeta, de Folders.icon. */
    void show(List<String> names, Map<String, String> icons, Map<String, Integer> sizes, Set<String> starred, String chosen) {
        this.icons = icons;
        this.sizes = sizes;
        this.starred = starred;
        before = names.indexOf(chosen);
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
            boolean title = header(name), mark = canStar(name), fav = mark && starred.contains(title ? name.substring(1) : name);
            if (mark && (fav || hover)) {
                Theme.icon(fav ? "star" : "star_off", 16, fav ? Theme.warn : on ? Theme.onFg : hover && overStar ? Theme.fg : Theme.muted)
                        .paintIcon(this, over(g, on, hover && !title, w), w - STAR + 8, 13);
            } else over(g, on, hover && !title, w);
            if (title) {
                Theme.draw(g, name.substring(1), Theme.strong(12), Theme.muted, 16, 28, w - 16 - STAR);
                g.dispose();
                return;
            }
            // Siempre oscuro, también con el aspecto claro: el lima no se vería sobre blanco
            g.setColor(Theme.dark ? new Color(0x0D0D0D) : new Color(0x151515));
            g.fillRoundRect(13, 6, 30, 30, 10, 10);
            if (Theme.dark || on) {
                g.setColor(new Color(0x333333));
                g.draw(new java.awt.geom.RoundRectangle2D.Float(13.5f, 6.5f, 29, 29, 10, 10));
            }
            Theme.icon("cat_" + icons.getOrDefault(name, name.equals(MainWindow.FAV) ? "star" : "folder"), 18, LIME).paintIcon(this, g, 19, 12);
            String n = String.valueOf(sizes.getOrDefault(name, 0));
            int right = (int) Math.ceil(Theme.width(n, Theme.text(12)));
            Theme.draw(g, n, Theme.text(12), on ? Theme.onFg : Theme.muted, w - STAR - right, 26, right + 2);
            Theme.draw(g, mark ? Folders.label(name) : name.replace("★ ", ""), on ? Theme.strong(14) : Theme.text(14), on ? Theme.onFg : Theme.fg, 53, 26, w - 53 - STAR - 10 - right);
            g.dispose();
        }

        private Graphics2D over(Graphics2D g, boolean on, boolean hover, int w) {
            if (on || hover) {
                g.setColor(on ? Theme.fg : Theme.hover);
                g.fillRoundRect(6, 2, w - 12, TALL - 4, 14, 14);
            }
            return g;
        }
    }
}
