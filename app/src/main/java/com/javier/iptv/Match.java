package com.javier.iptv;

import java.util.ArrayList;
import java.util.List;

public final class Match {
    public final long start, stop;
    public final String title, follow;
    /** Canal que da la guía cuando no se reconoce ninguno de la lista. */
    public String where = "";
    /** En cuántos canales más lo dan. */
    public int more;
    public final List<Channel> channels = new ArrayList<>();

    public Match(long start, long stop, String title, String follow) {
        this.start = start;
        this.stop = stop;
        this.title = title;
        this.follow = follow;
    }

    /** "Movistar Plus+ y 2 más". */
    public String place() { return where + (more > 0 ? " y " + more + " más" : ""); }

    public String key() { return start + "|" + Texts.norm(title); }
}
