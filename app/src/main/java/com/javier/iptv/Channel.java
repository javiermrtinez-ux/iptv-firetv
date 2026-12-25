package com.javier.iptv;

public final class Channel {
    public final String name, group, url, guideId, country, logo;

    public Channel(String name, String group, String url, String guideId, String country) {
        this(name, group, url, guideId, country, "");
    }

    /** Con la dirección del logo que traiga la lista, o vacío. */
    public Channel(String name, String group, String url, String guideId, String country, String logo) {
        this.name = name;
        this.group = group;
        this.url = url;
        this.guideId = guideId;
        this.country = country;
        this.logo = logo;
    }

    /** Clave para favoritos: no usa la URL porque contiene usuario y contraseña. */
    public String key() {
        return group + "|" + name;
    }
}
