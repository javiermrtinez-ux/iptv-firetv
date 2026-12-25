package com.javier.iptv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** Estado de la VPN. Empieza siempre desconectada. El motor todavía no está integrado: solo existe la simulación. */
final class Vpn {
    static final int OFF = 0, CONNECTING = 1, ON = 2;

    static int state = OFF;
    static Runnable listener;

    private Vpn() {}

    /** Mientras no haya motor, la app publicada no enseña nada de la VPN. */
    static boolean ready(Context c) { return c.getResources().getBoolean(R.bool.vpn_demo); }

    static void toggle() {
        set(state == OFF ? CONNECTING : OFF);
        if (state == CONNECTING) {
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (state == CONNECTING) set(ON);
            }, 1500);
        }
    }

    private static void set(int value) {
        state = value;
        if (listener != null) listener.run();
    }
}
