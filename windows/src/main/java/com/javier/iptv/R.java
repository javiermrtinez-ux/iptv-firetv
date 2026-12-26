package com.javier.iptv;

/** Las direcciones que en Android van en los recursos. Las pruebas ponen las suyas con -D. */
public final class R {
    private R() {}

    public static final class string {
        static final int server = 0, open_guide = 1, calendar = 2, own_calendar = 3;

        private string() {}
    }

    public static String text(int id) {
        switch (id) {
            case string.server: return System.getProperty("servidor", "https://tv.dutifri.com");
            case string.open_guide: return System.getProperty("guia", "https://raw.githubusercontent.com/davidmuma/EPG_dobleM/master/guiatv_sincolor.xml.gz");
            case string.calendar: return System.getProperty("calendario", "https://raw.githubusercontent.com/openfootball/football.json/master/");
            default: return System.getProperty("calendarioPropio", "https://raw.githubusercontent.com/javiermrtinez-ux/iptv-firetv/main/calendario/");
        }
    }
}
