package com.javier.iptv;

/**
 * A qué ritmo conviene poner la pantalla de la tele para un canal. Los canales de aquí van a 25 o 50 imágenes
 * por segundo y un Fire TV saca 60: sin cambiarlo, la imagen va a saltitos aunque no se pierda ninguna.
 */
public final class Screen {
    private Screen() {}

    /** Si a ese ritmo de pantalla cada imagen dura un número entero de refrescos. */
    public static boolean fits(float rate, float fps) {
        int times = Math.round(rate / fps);
        return times >= 1 && Math.abs(rate - times * fps) < 0.6f;
    }

    /** El ritmo que conviene de entre los que admite la pantalla, o 0 si el de ahora ya vale o no hay ninguno mejor. */
    public static float pick(float now, float[] rates, float fps) {
        if (fps < 10 || fits(now, fps)) return 0;
        float best = 0;
        for (float r : rates) if (r < 61 && r > best && fits(r, fps)) best = r;
        return best;
    }
}
