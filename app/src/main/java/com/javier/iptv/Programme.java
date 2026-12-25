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
}
