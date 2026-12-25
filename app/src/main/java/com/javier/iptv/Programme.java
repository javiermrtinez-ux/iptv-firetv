package com.javier.iptv;

import java.util.ArrayList;
import java.util.List;

/** Un programa de la guía. */
public final class Programme {
    public String channel = "", where = "", title = "", detail = "", type = "";
    public long start, stop;
    /** Puede ser un partido o una carrera de lo que se sigue. */
    public boolean live;
    /** Lo que echan después en el mismo canal; solo al pedir lo de una hora. */
    public String next = "";
    public long nextStart;

    /** Otros canales de la guía que dan lo mismo a la vez. */
    public final List<String> others = new ArrayList<>();

    /** "Movistar Plus+ y 2 más". */
    String place() { return where + (others.isEmpty() ? "" : " y " + others.size() + " más"); }

    String key() { return start + "|" + channel; }

    /**
     * De lo que queda por acabar en un canal, lo de ahora y lo siguiente. Algunas guías solapan programas:
     * "después" es lo primero que aún no ha empezado.
     */
    static Programme[] nowNext(List<Programme> found, long time) {
        Programme[] out = new Programme[2];
        for (Programme p : found) {
            if (p.start <= time) {
                if (out[0] == null) out[0] = p;
            } else if (out[1] == null) {
                out[1] = p;
            }
        }
        return out;
    }
}
