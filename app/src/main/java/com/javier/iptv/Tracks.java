package com.javier.iptv;

import java.util.ArrayList;
import java.util.List;

/** El idioma del sonido y los subtítulos de un canal, por su nombre, y los elegidos, que se recuerdan de un canal a otro. */
final class Tracks {
    private Tracks() {}

    /** Las pistas, con nombres que no se repiten: dos en español salen como "Español" y "Español 2". */
    static List<Playback.Track> of(Playback player, boolean subtitles) {
        List<Playback.Track> out = new ArrayList<>();
        for (Playback.Track t : player.tracks(subtitles)) {
            String name = t.name;
            for (int n = 2; named(out, name) != null; n++) name = t.name + " " + n;
            out.add(new Playback.Track(t.id, name, t.on));
        }
        return out;
    }

    static Playback.Track named(List<Playback.Track> all, String name) {
        for (Playback.Track t : all) if (t.name.equals(name)) return t;
        return null;
    }

    /** Pone el idioma y los subtítulos elegidos si el canal los trae: al cambiar de canal y tras una reconexión. */
    static void keep(Playback player, Store store) {
        for (int kind = 0; kind < 2; kind++) {
            String want = kind == 0 ? store.audio() : store.subtitles();
            Playback.Track t = want.isEmpty() ? null : named(of(player, kind == 1), want);
            if (t != null && !t.on) player.choose(kind == 1, t.id);
        }
    }
}
