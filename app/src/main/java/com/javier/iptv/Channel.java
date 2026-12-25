package com.javier.iptv;

public final class Channel {
    public final String name, group, url;

    public Channel(String name, String group, String url) {
        this.name = name;
        this.group = group;
        this.url = url;
    }

    /** Clave para favoritos: no usa la URL porque contiene usuario y contraseña. */
    public String key() {
        return group + "|" + name;
    }
}
