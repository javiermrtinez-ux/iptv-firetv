package com.javier.iptv;

import android.content.Context;
import android.content.res.Configuration;

/** El aspecto, claro u oscuro. Se elige en cada aparato; mientras no se elija, oscuro en la tele y el del móvil en el móvil. */
final class Look {
    static final String[] NAMES = {"automático", "claro", "oscuro"};

    private Look() {}

    static int chosen(Context c) { return Math.min(NAMES.length - 1, c.getSharedPreferences("iptv", Context.MODE_PRIVATE).getInt("look", 0)); }

    static void choose(Context c, int look) { c.getSharedPreferences("iptv", Context.MODE_PRIVATE).edit().putInt("look", look).apply(); }

    /** El contexto con el que una pantalla saca sus colores: se le pasa a attachBaseContext. */
    static Context wrap(Context base) {
        int look = chosen(base);
        if (look == 0 && !Ui.tv(base)) return base;
        Configuration c = new Configuration(base.getResources().getConfiguration());
        c.uiMode = c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK | (look == 1 ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        return base.createConfigurationContext(c);
    }
}
