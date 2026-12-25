package com.javier.iptv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Alarma de avisos, reinicio del móvil y actualización de la app. */
public class AlertReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) {
            PendingResult waiting = goAsync();
            Update.replaced(c.getApplicationContext(), waiting::finish);
        }
        Alerts.schedule(c);
        AdminJob.schedule(c);
    }
}
