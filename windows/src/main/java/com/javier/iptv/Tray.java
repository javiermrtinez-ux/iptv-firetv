package com.javier.iptv;

import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.io.IOException;
import javax.swing.ImageIcon;

/** El icono junto al reloj: de él salen los avisos de Windows, y con él se vuelve a abrir si se cierra la ventana. */
final class Tray {
    private static final String RUN = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private TrayIcon icon;
    private Runnable click;

    Tray(Runnable open, Runnable quit) {
        if (!SystemTray.isSupported()) return;
        PopupMenu menu = new PopupMenu();
        MenuItem show = new MenuItem("Abrir Lemonade"), exit = new MenuItem("Salir");
        show.addActionListener(e -> open.run());
        exit.addActionListener(e -> quit.run());
        menu.add(show);
        menu.add(exit);
        TrayIcon t = new TrayIcon(new ImageIcon(getClass().getResource("/icon.png")).getImage(), "Lemonade", menu);
        t.setImageAutoSize(true);
        // El mismo suceso para el doble clic en el icono y para pulsar un aviso
        t.addActionListener(e -> {
            Runnable r = click;
            click = null;
            open.run();
            if (r != null) r.run();
        });
        try {
            SystemTray.getSystemTray().add(t);
            icon = t;
        } catch (AWTException e) {
            Main.log("Icono junto al reloj", e);
        }
    }

    boolean ready() { return icon != null; }

    void notify(String title, String text, Runnable whenClicked) {
        if (icon == null) return;
        click = whenClicked;
        icon.displayMessage(title, text, TrayIcon.MessageType.NONE);
    }

    void remove() {
        if (icon != null) SystemTray.getSystemTray().remove(icon);
    }

    /** Que se abra sola, sin ventana, al encender el equipo. */
    static void startWithWindows(boolean on) {
        String exe = System.getProperty("jpackage.app-path");
        if (exe == null) return;
        try {
            (on ? new ProcessBuilder("reg", "add", RUN, "/v", "Lemonade", "/t", "REG_SZ", "/d", "\\\"" + exe + "\\\" --fondo", "/f")
                    : new ProcessBuilder("reg", "delete", RUN, "/v", "Lemonade", "/f"))
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            Main.log("Arranque con Windows", e);
        }
    }
}
