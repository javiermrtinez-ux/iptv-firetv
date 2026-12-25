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
    /** Del calendario y no de la guía: "Jornada 19". Todavía sin canal. */
    public String note = "";
    /** Solo se sabe el día, y puede moverse. */
    public boolean rough;
    /** Si es una jornada entera, sus partidos, uno por línea. */
    public String games = "";
    public final List<Channel> channels = new ArrayList<>();

    public Match(long start, long stop, String title, String follow) {
        this.start = start;
        this.stop = stop;
        this.title = title;
        this.follow = follow;
    }

    /** "Movistar Plus+ y 2 más". */
    public String place() { return where + (more > 0 ? " y " + more + " más" : ""); }

    /** Sale del calendario de la liga y no de la guía de la tele. */
    public boolean planned() { return !note.isEmpty(); }

    public String key() { return start + "|" + Texts.norm(title); }
}
