package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.Set;

/** En las teles, donde no llegan notificaciones, la campana avisa en pantalla con la app abierta. */
public class App extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private Activity front;

    @Override
    public void onCreate() {
        super.onCreate();
        // El motor de la VPN corre en un proceso aparte, que también pasa por aquí
        if (process().endsWith(":openvpn")) {
            if (Build.VERSION.SDK_INT >= 24) de.blinkt.openvpn.core.Engine.start(this);
            return;
        }
        if (process().endsWith(":fallo")) return; // la pantalla que enseña un fallo no vigila los suyos
        Crash.watch(this);
        new Store(this).playerToAutomatic();
        if (Ui.tv(this)) registerActivityLifecycleCallbacks(this);
    }

    private static String process() {
        if (Build.VERSION.SDK_INT >= 28) return getProcessName();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/self/cmdline"))) {
            String line = r.readLine();
            return line == null ? "" : line.trim().replace("\u0000", "");
        } catch (java.io.IOException e) {
            return "";
        }
    }

    private void tick() {
        handler.removeCallbacks(tick);
        if (front == null || front.isFinishing()) return;
        Store store = new Store(this);
        long now = System.currentTimeMillis();
        for (Programme p : store.bells()) {
            String key = p.start + "|bell|" + p.channel;
            Set<String> sent = store.sent();
            if (p.start - Alerts.BELL > now || !sent.add(key)) continue;
            store.setSent(sent);
            show(p, now);
            break; // el siguiente, en la próxima vuelta
        }
        handler.postDelayed(tick, 20000);
    }

    private void show(Programme p, long now) {
        Activity a = front;
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle(p.title)
                .setMessage((p.start > now ? Times.soon(p.start, now) : "Ya ha empezado") + " · " + p.where)
                .setNegativeButton("Cerrar", null);
        List<Channel> on = GuideDb.anyLinks(this, p.channel);
        if (!on.isEmpty()) {
            b.setPositiveButton("Ver canal", (d, w) -> {
                if (a instanceof PlayerActivity) a.finish();
                a.startActivity(PlayerActivity.open(a, on.get(0)));
            });
        }
        b.show();
    }

    @Override
    public void onActivityResumed(Activity a) {
        front = a;
        handler.postDelayed(tick, 2000);
    }

    @Override
    public void onActivityPaused(Activity a) {
        if (front == a) front = null;
        handler.removeCallbacks(tick);
    }

    @Override public void onActivityCreated(Activity a, Bundle b) {}

    @Override public void onActivityStarted(Activity a) {}

    @Override public void onActivityStopped(Activity a) {}

    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}

    @Override public void onActivityDestroyed(Activity a) {}
}
