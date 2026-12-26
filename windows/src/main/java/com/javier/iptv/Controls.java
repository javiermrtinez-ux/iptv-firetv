package com.javier.iptv;

import java.awt.Component;
import java.awt.Dimension;
import java.util.List;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSlider;

/** Los botones del reproductor: los hay debajo del vídeo y, a pantalla completa, sobre él. */
final class Controls extends JPanel {
    private final Player player;
    private final Btn pause, sound, tracks, star, full;
    private final JSlider volume = new JSlider(0, 100);
    private boolean showing;

    Controls(Player player, boolean over, Runnable favorite, Runnable screen) {
        this.player = player;
        setOpaque(false);
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        Btn.Kind kind = over ? Btn.Kind.DARK : Btn.Kind.FLAT;
        add(Btn.icon(kind, "previous", "Canal anterior", () -> player.step(-1)));
        add(Box.createHorizontalStrut(6));
        add(pause = Btn.icon(over ? Btn.Kind.DARK_PRIMARY : Btn.Kind.PRIMARY, "pause", "Pausa", player::toggle));
        add(Box.createHorizontalStrut(6));
        add(Btn.icon(kind, "next", "Canal siguiente", () -> player.step(1)));
        add(Box.createHorizontalStrut(over ? 18 : 10));
        add(sound = Btn.icon(kind, "sound", "Quitar el sonido", player::mute));
        volume.setOpaque(false);
        volume.setFocusable(false);
        volume.setName("Volumen");
        volume.setPreferredSize(new Dimension(over ? 120 : 84, 30));
        volume.setMaximumSize(volume.getPreferredSize());
        if (over) volume.putClientProperty("FlatLaf.style", "thumbColor: #fff; trackValueColor: #fff; trackColor: #666; hoverThumbColor: #ddd; pressedThumbColor: #ddd");
        volume.addChangeListener(e -> {
            if (!showing) player.volume(volume.getValue());
        });
        add(volume);
        if (over) add(Box.createHorizontalStrut(12));
        else add(Box.createHorizontalGlue());
        add(tracks = Btn.icon(kind, "subtitles", "Idioma y subtítulos", this::chooseTracks));
        add(Box.createHorizontalStrut(6));
        add(star = Btn.icon(kind, "star_off", "Añadir a favoritos", favorite));
        add(Box.createHorizontalStrut(6));
        add(full = Btn.icon(kind, over ? "small" : "full", over ? "Salir de pantalla completa" : "Pantalla completa", screen));
        // El teclado lo reparte la ventana: que la barra espaciadora no pulse el último botón tocado
        for (Component c : getComponents()) c.setFocusable(false);
    }

    void update(boolean favorite) {
        boolean stopped = player.paused || player.failed;
        pause.icon(stopped ? "play" : "pause", player.failed ? "Reintentar" : stopped ? "Seguir" : "Pausa");
        sound.icon(player.muted || player.volume == 0 ? "mute" : "sound", player.muted ? "Poner el sonido" : "Quitar el sonido");
        star.icon(favorite ? "star" : "star_off", favorite ? "Quitar de favoritos" : "Añadir a favoritos");
        star.active(favorite);
        showing = true;
        volume.setValue(player.muted ? 0 : player.volume);
        showing = false;
    }

    private void chooseTracks() {
        player.askTracks((sound, subtitles, tech) -> {
            if (!tracks.isShowing()) return;
            JPopupMenu menu = new JPopupMenu();
            for (Player.Track t : sound) add(menu, "Sonido: " + t.name, t.on, () -> player.choose(false, t));
            if (sound.size() > 0) menu.addSeparator();
            boolean reading = false;
            for (Player.Track t : subtitles) reading |= t.on;
            if (subtitles.isEmpty()) menu.add(new JMenuItem("Este canal no trae subtítulos")).setEnabled(false);
            else add(menu, "Sin subtítulos", !reading, () -> player.choose(true, null));
            for (Player.Track t : subtitles) add(menu, "Subtítulos: " + t.name, t.on, () -> player.choose(true, t));
            if (!tech.isEmpty()) {
                menu.addSeparator();
                menu.add(Ui.item(tech, false, () -> {})).setEnabled(false);
            }
            menu.show(tracks, 0, -menu.getPreferredSize().height - 6);
        });
    }

    private static void add(JPopupMenu menu, String text, boolean on, Runnable action) {
        menu.add(Ui.item(text, on, action));
    }
}
