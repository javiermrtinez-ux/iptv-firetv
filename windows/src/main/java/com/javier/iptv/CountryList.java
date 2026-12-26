package com.javier.iptv;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;

/** Para elegir país: arriba España y todos, y debajo los continentes, que se despliegan al pulsarlos. */
final class CountryList extends JList<String> {
    static final int TALL = 38;
    private static final char CONTINENT = '\u0001';

    private final TreeMap<String, Integer> count = new TreeMap<>(Collator.getInstance(new Locale("es")));
    private final String current;
    private final int total;
    private String open;

    CountryList(List<Channel> channels, String current, Consumer<String> chosen) {
        this.current = current;
        total = channels.size();
        for (Channel c : channels) count.merge(c.country, 1, Integer::sum);
        open = current.equals(Store.HOME) || !count.containsKey(current) ? "" : Texts.continent(current);
        setName("Países");
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFixedCellHeight(TALL);
        setFixedCellWidth(100);
        setBackground(Theme.card);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setCellRenderer(new Row());
        fill();
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                int i = e.getY() / TALL;
                if (e.getY() < 0 || i >= getModel().getSize()) return;
                String name = getModel().getElementAt(i);
                if (name.charAt(0) != CONTINENT) {
                    chosen.accept(name);
                    return;
                }
                open = open.equals(name.substring(1)) ? "" : name.substring(1);
                fill();
            }
        });
    }

    private void fill() {
        List<String> items = new ArrayList<>();
        if (count.containsKey(Store.HOME)) items.add(Store.HOME);
        items.add(Store.ALL_COUNTRIES);
        for (String continent : Texts.CONTINENTS) {
            List<String> mine = countries(continent);
            if (mine.isEmpty()) continue;
            items.add(CONTINENT + continent);
            if (open.equals(continent)) items.addAll(mine);
        }
        setListData(items.toArray(new String[0]));
    }

    /** Los de un continente que están en la lista, sin España, que ya está arriba; lo que no se sabe de dónde es, al final. */
    private List<String> countries(String continent) {
        List<String> mine = new ArrayList<>();
        for (String c : count.keySet()) if (!c.equals(Store.HOME) && Texts.continent(c).equals(continent)) mine.add(c);
        if (mine.remove(Texts.OTHER)) mine.add(Texts.OTHER);
        return mine;
    }

    void reveal() {
        for (int i = 0; i < getModel().getSize(); i++) if (getModel().getElementAt(i).equals(current)) ensureIndexIsVisible(i);
    }

    @Override public boolean getScrollableTracksViewportWidth() { return true; }

    private final class Row extends JComponent implements ListCellRenderer<String> {
        private String name;

        @Override
        public Component getListCellRendererComponent(JList<? extends String> list, String name, int index, boolean selected, boolean focus) {
            this.name = name;
            return this;
        }

        @Override public Dimension getPreferredSize() { return new Dimension(100, TALL); }

        @Override
        protected void paintComponent(Graphics old) {
            Graphics2D g = Theme.smooth(old);
            int w = getWidth(), n = 0;
            boolean title = name.charAt(0) == CONTINENT, on = name.equals(current);
            String text = title ? name.substring(1) : name;
            if (title) for (String c : countries(text)) n += count.get(c);
            else n = name.equals(Store.ALL_COUNTRIES) ? total : count.get(name);
            if (on) {
                g.setColor(Theme.fg);
                g.fillRoundRect(4, 2, w - 8, TALL - 4, 14, 14);
            }
            String right = n + (title ? open.equals(text) ? "  ▲" : "  ▼" : "");
            int wide = (int) Math.ceil(Theme.width(right, Theme.text(12)));
            int x = title || name.equals(Store.HOME) || name.equals(Store.ALL_COUNTRIES) ? 16 : 32;
            Theme.draw(g, right, Theme.text(12), on ? Theme.onFg : Theme.muted, w - 16 - wide, 24, wide + 2);
            Theme.draw(g, text, title || on ? Theme.strong(14) : Theme.text(14), on ? Theme.onFg : Theme.fg, x, 24, w - x - 28 - wide);
            g.dispose();
        }
    }
}
