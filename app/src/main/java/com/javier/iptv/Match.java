package com.javier.iptv;

import java.util.ArrayList;
import java.util.List;

public final class Match {
    public final long start, stop;
    public final String title, follow;
    public final List<Channel> channels = new ArrayList<>();

    public Match(long start, long stop, String title, String follow) {
        this.start = start;
        this.stop = stop;
        this.title = title;
        this.follow = follow;
    }

    public String key() { return start + "|" + Texts.norm(title); }
}
