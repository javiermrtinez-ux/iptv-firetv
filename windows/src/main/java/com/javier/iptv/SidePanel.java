package com.javier.iptv;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.Container;
import java.awt.Component;
import javax.swing.JPanel;

/** El canal que se ve: el vídeo y, debajo, lo que echan y los botones. A pantalla completa solo queda el vídeo. */
final class SidePanel extends JPanel {
    private final Player player;
    private final Ui.Text name = new Ui.Text(" ", Theme.strong(18), () -> Theme.fg);
    private final Ui.Text now = new Ui.Text(" ", Theme.text(14), () -> Theme.fg), until = new Ui.Text("", Theme.text(13), () -> Theme.muted);
    private final Ui.Text later = new Ui.Text("Después", Theme.strong(13), () -> Theme.muted);
    /** Lo que viene, de lo que da la guía. */
    private final Ui.Text[] next = {line(), line(), line()};
    private final Ui.Text state = new Ui.Text(" ", Theme.strong(13), () -> Theme.warn);
    private final Ui.Progress progress = new Ui.Progress();
    private final Btn close;
    final Controls controls;
    private boolean full;

    SidePanel(Player player, Controls controls) {
        this.player = player;
        this.controls = controls;
        setOpaque(false);
        close = Btn.icon(Btn.Kind.FLAT, "close", "Cerrar el canal", player::stop);
        name.setName("Canal en marcha");
        state.setName("Estado del canal");
        for (Component c : new Component[] {player.screen, name, close, now, until, progress, state, controls, later}) add(c);
        for (Component c : next) add(c);
        player.screen.setVisible(false);
        setLayout(new Places());
    }

    private static Ui.Text line() { return new Ui.Text("", Theme.text(14), () -> Theme.fg); }

    void full(boolean on) {
        full = on;
        for (Component c : getComponents()) if (c != player.screen) c.setVisible(!on);
        if (!on) update(null, null);
        revalidate();
    }

    /** coming: lo que queda por acabar en el canal según la guía, o null para dejar lo que hay. */
    void update(java.util.List<Programme> coming, Boolean favorite) {
        Channel c = player.channel();
        player.screen.setVisible(c != null);
        if (!full) for (Component k : getComponents()) if (k != player.screen) k.setVisible(c != null);
        if (c != null) {
            name.setText(c.name);
            state.setText(player.message.isEmpty() ? " " : player.message);
        }
        if (coming != null) {
            long time = System.currentTimeMillis();
            Programme[] guide = Programme.nowNext(coming, time);
            now.setText(guide[0] == null ? " " : guide[0].title);
            until.setText(guide[0] == null ? "" : "hasta " + Times.hour(guide[0].stop));
            int n = 0;
            for (Programme p : coming) if (p.start > time && n < next.length) next[n++].setText(Times.hour(p.start) + "   " + p.title);
            later.setText(n == 0 ? "" : "Después");
            while (n < next.length) next[n++].setText("");
            progress.show(guide[0], time);
        }
        if (favorite != null) controls.update(favorite);
        revalidate();
        repaint();
    }

    @Override
    protected void paintComponent(Graphics old) {
        Graphics2D g = Theme.smooth(old);
        int w = getWidth(), h = getHeight();
        if (full) {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, w, h);
        } else {
            g.setColor(Theme.card);
            g.fillRoundRect(0, 0, w, h, 20, 20);
            g.setColor(Theme.line);
            g.draw(new java.awt.geom.RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 20, 20));
            if (player.channel() == null) {
                String[] say = {"Elige un canal", "Un clic lo pone aquí; doble clic, a pantalla completa"};
                g.setFont(Theme.strong(18));
                g.setColor(Theme.fg);
                g.drawString(say[0], (w - g.getFontMetrics().stringWidth(say[0])) / 2, h / 2 - 8);
                g.setFont(Theme.text(13));
                g.setColor(Theme.muted);
                g.drawString(say[1], (w - g.getFontMetrics().stringWidth(say[1])) / 2, h / 2 + 16);
            }
        }
        g.dispose();
    }

    private final class Places implements LayoutManager {
        @Override
        public void layoutContainer(Container p) {
            int w = getWidth(), h = getHeight();
            if (full) {
                player.screen.setBounds(0, 0, w, h);
                return;
            }
            int in = 12, wide = w - 2 * in, tall = Math.min(wide * 9 / 16, Math.max(90, h - 220));
            player.screen.setBounds(in, in, wide, tall);
            int y = in + tall + 14;
            close.setBounds(w - in - 34, y - 4, 34, 34);
            name.setBounds(in + 4, y, wide - 48, 26);
            y += 30;
            int right = until.getPreferredSize().width;
            now.setBounds(in + 4, y, wide - right - 20, 20);
            until.setBounds(w - in - 4 - right, y, right, 20);
            y += 26;
            progress.setBounds(in + 4, y, wide - 8, 4);
            y += 12;
            state.setBounds(in + 4, y, wide - 8, 18);
            y += 26;
            controls.setBounds(in + 2, y, wide - 4, 44);
            y += 60;
            later.setBounds(in + 4, y, wide - 8, 20);
            for (Component c : next) c.setBounds(in + 4, y += 26, wide - 8, 20);
        }

        @Override public Dimension preferredLayoutSize(Container p) { return new Dimension(430, 480); }

        @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(380, 330); }

        @Override public void addLayoutComponent(String s, Component c) {}

        @Override public void removeLayoutComponent(Component c) {}
    }
}
