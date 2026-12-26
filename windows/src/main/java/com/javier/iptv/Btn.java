package com.javier.iptv;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.Icon;
import javax.swing.JButton;

/** Botón de la app: blanco con borde, negro si es el principal, redondo si solo lleva icono sobre el vídeo. */
final class Btn extends JButton {
    enum Kind { NORMAL, PRIMARY, CHIP, FLAT, DARK, DARK_PRIMARY }

    private final Kind kind;
    private String icon;
    private boolean active;
    private Color tint;

    Btn(Kind kind, String icon, String text, Runnable action) {
        Ui.plain(this);
        setText(text);
        this.kind = kind;
        this.icon = icon;
        setOpaque(false);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (action != null) addActionListener(e -> action.run());
    }

    /** Solo icono: "hint" es lo que se lee al pasar por encima. */
    static Btn icon(Kind kind, String icon, String hint, Runnable action) {
        Btn b = new Btn(kind, icon, "", action);
        b.setToolTipText(hint);
        b.setName(hint);
        b.getAccessibleContext().setAccessibleName(hint);
        return b;
    }

    void icon(String name, String hint) {
        icon = name;
        setToolTipText(hint);
        setName(hint);
        getAccessibleContext().setAccessibleName(hint);
        repaint();
    }

    /** El color del texto, para decir cómo está algo; null, el normal. */
    void tint(Color c) {
        tint = c;
        repaint();
    }

    void active(boolean on) {
        active = on;
        repaint();
    }

    private boolean round() { return kind == Kind.DARK || kind == Kind.DARK_PRIMARY || kind == Kind.FLAT; }

    @Override
    public Dimension getPreferredSize() {
        int h = kind == Kind.CHIP ? 34 : 40;
        if (getText().isEmpty()) return new Dimension(h, h);
        int text = (int) Math.ceil(Theme.width(getText(), Theme.strong(kind == Kind.CHIP ? 13 : 14))) + 1;
        return new Dimension(text + (kind == Kind.CHIP ? 28 : 32) + (icon == null ? 0 : 26), h);
    }

    @Override public javax.swing.JToolTip createToolTip() { return Ui.plain(super.createToolTip()); }

    @Override public Dimension getMinimumSize() { return getPreferredSize(); }

    @Override public Dimension getMaximumSize() { return getPreferredSize(); }

    @Override
    protected void paintComponent(Graphics old) {
        Graphics2D g = Theme.smooth(old);
        boolean over = getModel().isRollover() && isEnabled(), down = getModel().isPressed();
        boolean main = kind == Kind.PRIMARY || kind == Kind.CHIP && active;
        Color back, front, edge = null;
        if (kind == Kind.DARK_PRIMARY) {
            back = over ? new Color(0xDDDDDD) : Color.WHITE;
            front = new Color(0x171717);
        } else if (kind == Kind.DARK) {
            back = new Color(255, 255, 255, over ? 70 : 36);
            front = Color.WHITE;
        } else if (main) {
            back = over ? mix(Theme.fg, Theme.bg) : Theme.fg;
            front = Theme.onFg;
        } else {
            back = over || kind == Kind.FLAT ? Theme.hover : Theme.card;
            front = active ? Theme.warn : Theme.fg;
            if (kind == Kind.FLAT && active) back = Theme.warnBg;
            else if (kind == Kind.FLAT && over) back = Theme.line;
            else if (kind != Kind.FLAT) edge = Theme.line;
        }
        if (tint != null) front = tint;
        if (isFocusOwner() && kind != Kind.DARK && kind != Kind.DARK_PRIMARY) edge = Theme.muted;
        int w = getWidth(), h = getHeight(), arc = round() || kind == Kind.CHIP ? h : 14, in = down ? 1 : 0;
        g.setColor(back);
        g.fillRoundRect(in, in, w - 2 * in, h - 2 * in, arc, arc);
        if (edge != null) {
            g.setColor(edge);
            g.draw(new java.awt.geom.RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, arc, arc));
        }
        int size = kind == Kind.CHIP ? 16 : 20, x = getText().isEmpty() ? (w - size) / 2 : kind == Kind.CHIP ? 14 : 16;
        if (icon != null) {
            Icon i = Theme.icon(icon, size, isEnabled() ? front : Theme.off);
            i.paintIcon(this, g, x, (h - size) / 2);
            x += size + 6;
        }
        if (!getText().isEmpty()) {
            java.awt.Font f = Theme.strong(kind == Kind.CHIP ? 13 : 14);
            FontMetrics m = g.getFontMetrics(f);
            Theme.draw(g, getText(), f, isEnabled() ? front : Theme.muted, x, (h - m.getHeight()) / 2 + m.getAscent(), w - x - 4);
        }
        g.dispose();
    }

    private static Color mix(Color a, Color b) {
        return new Color((a.getRed() * 5 + b.getRed()) / 6, (a.getGreen() * 5 + b.getGreen()) / 6, (a.getBlue() * 5 + b.getBlue()) / 6);
    }
}
