package com.javier.iptv;

import java.util.HashSet;
import java.util.Set;

/**
 * Decide cuándo un modo de reproducir no puede con el canal y cuál toca probar. Solo cuenta lo que es culpa del equipo:
 * si no llegan datos, falla el canal o la red y cambiar de modo no arregla nada.
 */
final class Tuning {
    /** Estimaciones: se pueden ajustar. */
    static final long START = 12000, WINDOW = 30000;
    static final int FREEZES = 2, LOST_PERCENT = 15;

    enum Verdict { NOTHING, GOOD, BAD }

    private final int modes;
    int mode;
    private final Set<Integer> tried = new HashSet<>();
    /** Canales con los que ya se probó todo: no se vuelve a empezar cada vez que se ponen. */
    private final Set<String> hopeless = new HashSet<>();
    private int freezes;
    private long began, windowAt, windowShown, windowLost, readAtStill, shownBefore;
    private boolean painted, given;

    Tuning(int modes, int saved) {
        this.modes = modes;
        mode = saved >= 0 && saved < modes ? saved : 0;
    }

    /** Se pone un canal, elegido por la persona. */
    void channel(String url) {
        given = hopeless.contains(url);
        tried.clear();
        freezes = 0;
    }

    void connect(long now) {
        began = now;
        windowAt = 0;
        painted = false;
        shownBefore = readAtStill = 0;
    }

    /**
     * Cada par de segundos, con el canal en marcha.
     *
     * @param read bytes recibidos en esta conexión
     * @param picture el canal trae vídeo (una radio no)
     * @param visible la ventana se ve: minimizada, perder imágenes es normal
     */
    Verdict sample(long now, long read, long shown, long lost, boolean picture, boolean visible) {
        if (shown != shownBefore) readAtStill = read;
        shownBefore = shown;
        painted |= shown > 0;
        if (!painted) return picture && read > 0 && now - began >= START ? Verdict.BAD : Verdict.NOTHING;
        if (windowAt == 0 || !visible) {
            windowAt = now;
            windowShown = shown;
            windowLost = lost;
            return Verdict.NOTHING;
        }
        if (now - windowAt < WINDOW) return Verdict.NOTHING;
        long s = shown - windowShown, l = lost - windowLost;
        windowAt = 0;
        if (s + l <= 0 || given) return Verdict.NOTHING;
        return l * 100 > LOST_PERCENT * (s + l) ? Verdict.BAD : Verdict.GOOD;
    }

    /** La imagen se ha parado. true si es la segunda vez y seguían llegando datos. */
    boolean froze(long read) { return !given && read > readAtStill && ++freezes >= FREEZES; }

    /** Pasa al siguiente modo sin probar. false si no queda ninguno para este canal. */
    boolean next(String url) {
        tried.add(mode);
        freezes = 0;
        if (given) return false;
        for (int i = 1; i < modes; i++) {
            int m = (mode + i) % modes;
            if (tried.contains(m)) continue;
            mode = m;
            return true;
        }
        given = true;
        hopeless.add(url);
        return false;
    }

    /** La persona pide reintentar: se vuelve a probar todo. */
    void again(String url) { hopeless.remove(url); }
}
