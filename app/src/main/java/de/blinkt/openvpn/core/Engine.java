package de.blinkt.openvpn.core;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

/**
 * Lo que hace al arrancar la aplicación original de OpenVPN para Android (ICSOpenVPNApplication), que aquí no se usa.
 * Está en este paquete porque el motor solo deja preparar la escucha de su estado desde dentro.
 */
public final class Engine {
    private static StatusListener status;

    private Engine() {}

    /** Canales de sus notificaciones y escucha del estado. Arranca el proceso del motor. */
    public static synchronized void start(Context c) {
        if (status != null) return;
        if (Build.VERSION.SDK_INT >= 26) channels(c);
        // Al pulsar "Desconectar" en su notificación, que corte sin el diálogo de la app original
        Preferences.getDefaultSharedPreferences(c).edit().putBoolean("disableconfirmation", true).apply();
        // Los ajustes que la app original lee de las restricciones de empresa; sin ellos su servicio no arranca
        GlobalPreferences.setInstance(false, false, false);
        status = new StatusListener();
        status.init(c);
    }

    private static void channels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        String[][] all = {
                {OpenVPNService.NOTIFICATION_CHANNEL_BG_ID, "VPN conectada", String.valueOf(NotificationManager.IMPORTANCE_MIN)},
                {OpenVPNService.NOTIFICATION_CHANNEL_NEWSTATUS_ID, "Cambios de la VPN", String.valueOf(NotificationManager.IMPORTANCE_LOW)},
                {OpenVPNService.NOTIFICATION_CHANNEL_USERREQ_ID, "Peticiones de la VPN", String.valueOf(NotificationManager.IMPORTANCE_HIGH)},
        };
        for (String[] ch : all) nm.createNotificationChannel(new NotificationChannel(ch[0], ch[1], Integer.parseInt(ch[2])));
    }
}
