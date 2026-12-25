package com.javier.iptv;

public final class Channel {
    public final String name, group, url, guideId, country;

    public Channel(String name, String group, String url, String guideId, String country) {
        this.name = name;
        this.group = group;
        this.url = url;
        this.guideId = guideId;
        this.country = country;
    }

    /** Clave para favoritos: no usa la URL porque contiene usuario y contraseña. */
    public String key() {
        return group + "|" + name;
    }
}
