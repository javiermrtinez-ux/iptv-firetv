package com.javier.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.formdev.flatlaf.ui.FlatNativeWindowsLibrary;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.font.FontRenderContext;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;

/** Colores, letra e iconos: los mismos de la app de Android, en claro y en oscuro. */
final class Theme {
    static final String[] NAMES = {"automático", "claro", "oscuro"};
    static Color bg, card, fg, muted, line, hover, onFg, bar, off, warn, warnBg, bad;
    static boolean dark;

    private static Font regular, semibold;
    private static final Map<String, Icon> ICONS = new HashMap<>();

    private Theme() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("iptv", Context.MODE_PRIVATE); }

    static int chosen(Context c) { return Math.min(NAMES.length - 1, prefs(c).getInt("look", 0)); }

    static void choose(Context c, int look) {
        prefs(c).edit().putInt("look", look).apply();
        apply(c);
        FlatLaf.updateUI();
        for (Window w : Window.getWindows()) titleBar(w);
    }

    static void apply(Context c) {
        int look = chosen(c);
        // Automático: el que tenga puesto Windows para las aplicaciones
        dark = look == 2 || look == 0 && Settings.registry(
                "HKCU\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme").contains("0x0");
        bg = color(0xF7F7F7, 0x0E0E0E);
        card = color(0xFFFFFF, 0x171717);
        fg = color(0x171717, 0xF5F5F5);
        muted = color(0x6F6F6F, 0xA0A0A0);
        line = color(0xE6E6E6, 0x2B2B2B);
        hover = color(0xF0F0F0, 0x262626);
        onFg = color(0xFFFFFF, 0x171717);
        bar = color(0x22A355, 0x5DD68A);
        off = color(0xCFCFCF, 0x444444);
        warn = color(0x9A5B00, 0xF2BE5C);
        warnBg = color(0xFDF0D5, 0x35270B);
        bad = color(0xC0262D, 0xFF8A8E);
        if (regular == null) {
            regular = font("geist_regular.ttf");
            semibold = font("geist_semibold.ttf");
        }
        FlatLaf.setUseNativeWindowDecorations(false); // la pantalla completa necesita la ventana normal de Windows
        if (dark) FlatDarkLaf.setup();
        else FlatLightLaf.setup();
        UIManager.put("defaultFont", new FontUIResource(text(14)));
        UIManager.put("Panel.background", new ColorUIResource(bg));
        UIManager.put("Component.arc", 12);
        UIManager.put("Component.focusWidth", 0);
        UIManager.put("Component.focusColor", new ColorUIResource(fg));
        UIManager.put("Component.focusedBorderColor", new ColorUIResource(fg));
        UIManager.put("Component.borderColor", new ColorUIResource(line));
        UIManager.put("TextComponent.arc", 12);
        UIManager.put("TextField.background", new ColorUIResource(card));
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.track", new ColorUIResource(card));
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
        UIManager.put("PopupMenu.background", new ColorUIResource(card));
        UIManager.put("PopupMenu.borderColor", new ColorUIResource(line));
        UIManager.put("MenuItem.background", new ColorUIResource(card));
        UIManager.put("MenuItem.selectionBackground", new ColorUIResource(hover));
        UIManager.put("MenuItem.selectionForeground", new ColorUIResource(fg));
        UIManager.put("MenuItem.margin", new java.awt.Insets(7, 10, 7, 10));
        UIManager.put("Slider.thumbColor", new ColorUIResource(fg));
        UIManager.put("Slider.trackValueColor", new ColorUIResource(fg));
        UIManager.put("Slider.trackColor", new ColorUIResource(off));
        UIManager.put("Button.arc", 12);
        UIManager.put("Button.default.background", new ColorUIResource(fg));
        UIManager.put("Button.default.foreground", new ColorUIResource(onFg));
    }

    /** La barra de título de Windows, a juego con el aspecto elegido. */
    static void titleBar(Window w) {
        if (!w.isDisplayable() || !FlatNativeWindowsLibrary.isLoaded()) return;
        FlatNativeWindowsLibrary.dwmSetWindowAttributeBOOL(FlatNativeWindowsLibrary.getHWND(w),
                FlatNativeWindowsLibrary.DWMWA_USE_IMMERSIVE_DARK_MODE, dark);
    }

    private static Color color(int light, int night) { return new Color(dark ? night : light); }

    private static Font font(String file) {
        try (InputStream in = Theme.class.getResourceAsStream("/" + file)) {
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (IOException | java.awt.FontFormatException e) {
            return new Font("Segoe UI", Font.PLAIN, 14);
        }
    }

    static Font text(float size) { return regular.deriveFont(size); }

    static Font strong(float size) { return semibold.deriveFont(size); }

    /** La letra de Windows, para los signos que no tiene la de la app ("ᶠʰᵈ", árabe, chino…). */
    private static Font other(Font f) { return new Font(Font.DIALOG, Font.PLAIN, 1).deriveFont(f.getSize2D()); }

    private static final FontRenderContext LINE = new FontRenderContext(null, true, true);

    static float width(String s, Font f) {
        float w = 0;
        for (int i = 0, end; i < s.length(); i = end) {
            end = run(s, i, f);
            w += (float) (f.canDisplay(s.codePointAt(i)) ? f : other(f)).getStringBounds(s, i, end, LINE).getWidth();
        }
        return w;
    }

    /** Hasta dónde llega un trozo que se pinta todo con la misma letra. */
    private static int run(String s, int from, Font f) {
        boolean own = f.canDisplay(s.codePointAt(from));
        int i = from;
        while (i < s.length() && f.canDisplay(s.codePointAt(i)) == own) i += Character.charCount(s.codePointAt(i));
        return i;
    }

    static Icon icon(String name, int size, Color c) {
        return ICONS.computeIfAbsent(name + size + "#" + c.getRGB(), k -> {
            FlatSVGIcon i = new FlatSVGIcon("iconos/" + name + ".svg", size, size);
            i.setColorFilter(new FlatSVGIcon.ColorFilter(old -> c));
            return i;
        });
    }

    static Graphics2D smooth(Graphics g) {
        Graphics2D out = (Graphics2D) g.create();
        Object text = Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
        if (text instanceof Map) out.addRenderingHints((Map<?, ?>) text);
        else out.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        // Sin ajustar las letras a los píxeles: con Geist, ese ajuste se come los puntos de las íes
        out.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        out.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        out.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        out.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        return out;
    }

    /** Un texto en una línea, cortado con puntos suspensivos si no cabe. */
    static void draw(Graphics2D g, String s, Font f, Color c, int x, int baseline, int width) {
        if (s.isEmpty() || width <= 0) return;
        if (width(s, f) > width) {
            int low = 0, high = s.length(); // cuántas letras caben con los puntos
            while (low < high) {
                int mid = (low + high + 1) / 2;
                if (width(s.substring(0, mid) + "…", f) <= width) low = mid;
                else high = mid - 1;
            }
            if (low > 0 && Character.isHighSurrogate(s.charAt(low - 1))) low--;
            s = s.substring(0, low).trim() + "…";
        }
        g.setColor(c);
        float at = x;
        for (int i = 0, end; i < s.length(); i = end) {
            end = run(s, i, f);
            g.setFont(f.canDisplay(s.codePointAt(i)) ? f : other(f));
            String part = s.substring(i, end);
            g.drawString(part, at, baseline);
            at += (float) g.getFont().getStringBounds(part, LINE).getWidth();
        }
    }
}
