package com.javier.iptv;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.Timer;

/** A pantalla completa: la barra con el canal y los botones, que sale al mover el ratón y se quita sola. */
final class Overlay {
    private static final Cursor NONE = Toolkit.getDefaultToolkit().createCustomCursor(
            new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), new Point(0, 0), "ninguno");
    private final Player player;
    private final JWindow window;
    private final Ui.Text name = new Ui.Text("", Theme.strong(20), () -> Color.WHITE), detail = new Ui.Text("", Theme.text(14), () -> new Color(0xD0D0D0));
    final Controls controls;
    private final Timer look = new Timer(100, e -> watch());
    private Point last;
    private long until;
    private String guide = "";

    Overlay(Frame owner, Player player, Controls controls) {
        this.player = player;
        this.controls = controls;
        window = new JWindow(owner);
        window.setFocusableWindowState(false);
        window.setName("Barra del reproductor");
        boolean clear = owner.getGraphicsConfiguration().getDevice().isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
        JPanel all = new JPanel(new BorderLayout(28, 0)) {
            @Override
            protected void paintComponent(Graphics old) {
                Graphics2D g = Theme.smooth(old);
                g.setColor(new Color(18, 18, 18, clear ? 225 : 255));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), clear ? 28 : 0, clear ? 28 : 0);
                g.dispose();
            }
        };
        all.setOpaque(false);
        all.setBorder(BorderFactory.createEmptyBorder(14, 22, 14, 18));
        JPanel text = Ui.clear(null);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(name);
        text.add(detail);
        all.add(text, BorderLayout.CENTER);
        all.add(controls, BorderLayout.EAST);
        window.setContentPane(all);
        if (clear) window.setBackground(new Color(0, 0, 0, 0));
    }

    void guide(Programme[] p) {
        guide = p[0] == null ? "" : p[0].title + " · hasta las " + Times.hour(p[0].stop);
        if (p[1] != null) guide += (guide.isEmpty() ? "" : "   ·   ") + "Después, " + Times.hour(p[1].start) + " · " + p[1].title;
        if (look.isRunning()) update();
    }

    void start() {
        last = null;
        look.start();
        wake();
    }

    void stop() {
        look.stop();
        window.setVisible(false);
        player.screen.setCursor(Cursor.getDefaultCursor());
    }

    boolean on() { return look.isRunning(); }

    /** La enseña unos segundos: al mover el ratón o al cambiar de canal. */
    void wake() {
        if (!look.isRunning()) return;
        until = System.currentTimeMillis() + 3000;
        update();
    }

    void update() {
        Channel c = player.channel();
        if (c == null || !look.isRunning()) return;
        name.setText(c.name);
        detail.setText(!player.message.isEmpty() ? player.message : guide.isEmpty() ? c.group.isEmpty() ? " " : c.group : guide);
        if (!player.message.isEmpty()) until = Math.max(until, System.currentTimeMillis() + 1500);
        if (!player.screen.isShowing()) return;
        Point at = player.screen.getLocationOnScreen();
        int w = Math.min(player.screen.getWidth() - 40, 1080);
        Dimension d = window.getContentPane().getPreferredSize();
        window.setBounds(at.x + (player.screen.getWidth() - w) / 2, at.y + player.screen.getHeight() - d.height - 36, w, d.height);
        player.screen.setCursor(Cursor.getDefaultCursor());
        if (!window.isVisible()) window.setVisible(true);
        window.repaint();
    }

    private void watch() {
        PointerInfo info = MouseInfo.getPointerInfo();
        Point p = info == null ? null : info.getLocation();
        if (p != null && !p.equals(last)) {
            boolean moved = last != null;
            last = p;
            if (moved) wake();
        }
        if (!window.isVisible() || System.currentTimeMillis() < until) return;
        boolean inside = p != null && new Rectangle(window.getLocation(), window.getSize()).contains(p);
        if (inside || player.paused || player.failed || !player.message.isEmpty()) return;
        window.setVisible(false);
        player.screen.setCursor(NONE);
    }
}
