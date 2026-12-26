package com.javier.iptv;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;
import de.blinkt.openvpn.core.ConnectionStatus;
import de.blinkt.openvpn.core.Engine;
import de.blinkt.openvpn.core.IOpenVPNServiceInternal;
import de.blinkt.openvpn.core.OpenVPNService;
import de.blinkt.openvpn.core.ProfileManager;
import de.blinkt.openvpn.core.VPNLaunchHelper;
import de.blinkt.openvpn.core.VpnStatus;
import java.io.StringReader;
import java.util.Collections;
import java.util.HashSet;
import org.json.JSONObject;

/**
 * VPN común que sube el administrador, con el motor de OpenVPN para Android (ics-openvpn, GPLv2).
 * Empieza siempre desconectada y solo lleva el tráfico de esta app.
 */
final class Vpn {
    static final int OFF = 0, CONNECTING = 1, ON = 2;
    /** Petición del permiso de VPN que da Android. */
    static final int CONSENT = 41;

    static int state = OFF;
    static Runnable listener;
    /** Por qué no se ha conectado, para decirlo una vez. */
    static String problem = "";

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean listening;
    private static VpnProfile pending;
    private static long launched, attempt;

    private Vpn() {}

    /** El motor necesita Android 7; en un Fire TV más antiguo no se enseña nada de la VPN. */
    static boolean ready(Context c) { return Build.VERSION.SDK_INT >= 24; }

    /** Sigue el estado del motor. Arranca su proceso, por eso solo se llama cuando hay una VPN configurada. */
    static void listen(Context c) {
        if (listening || !ready(c)) return;
        listening = true;
        Context app = c.getApplicationContext();
        Engine.start(app);
        // En las compilaciones de prueba, lo que va diciendo el motor queda en el registro del sistema
        if ((app.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            VpnStatus.addLogListener(item -> android.util.Log.i("MiIPTV-VPN", item.getString(app)));
        }
        VpnStatus.addStateListener(new VpnStatus.StateListener() {
            @Override
            public void updateState(String name, String message, int text, ConnectionStatus level, Intent intent) {
                main.post(() -> level(app, level));
            }

            @Override
            public void setConnectedVPN(String uuid) {}
        });
    }

    private static void level(Context c, ConnectionStatus level) {
        if (level == ConnectionStatus.LEVEL_CONNECTED) {
            set(ON);
        } else if (level == ConnectionStatus.LEVEL_AUTH_FAILED) {
            fail(c, "La VPN rechaza el usuario o la contraseña. Revísalos en Administración, VPN");
        } else if (level == ConnectionStatus.LEVEL_WAITING_FOR_USER_INPUT) {
            if (pending == null) fail(c, "La VPN pide una clave que no está guardada. Revísala en Administración, VPN");
        } else if (level == ConnectionStatus.LEVEL_NOTCONNECTED) {
            // Al pedir la conexión todavía llega el "desconectada" de antes
            if (state != CONNECTING || System.currentTimeMillis() - launched > 5000) set(OFF);
        } else if (state != OFF || launched > 0 && System.currentTimeMillis() - launched < 5000) {
            set(CONNECTING);
        }
    }

    /** Conecta si está desconectada; si no, corta o cancela. */
    static void toggle(Activity a) {
        Context c = a.getApplicationContext();
        if (state != OFF) {
            stop(c);
            return;
        }
        listen(c);
        problem = "";
        launched = System.currentTimeMillis();
        set(CONNECTING);
        // El motor reintenta sin fin si el servidor no contesta; aquí se corta y se dice
        long mine = launched;
        main.postDelayed(() -> {
            if (state == CONNECTING && attempt == mine) fail(c, "La VPN no contesta. Inténtalo otra vez dentro de un rato");
        }, 45000);
        attempt = mine;
        Store store = new Store(c);
        new Thread(() -> {
            try {
                VpnProfile p = profile(c, Server.call("/api/vpn", store.deviceToken(), null));
                main.post(() -> {
                    if (state != CONNECTING) return; // cancelada mientras se pedía
                    pending = p;
                    Intent ask = VpnService.prepare(a);
                    if (ask == null) {
                        launch(c);
                        return;
                    }
                    try {
                        a.startActivityForResult(ask, CONSENT);
                    } catch (RuntimeException e) {
                        fail(c, "Este dispositivo no deja usar VPN");
                    }
                });
            } catch (Store.UserError e) {
                main.post(() -> fail(c, e.getMessage()));
            } catch (Exception e) {
                String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> fail(c, e instanceof ConfigParser.ConfigParseError ? "El archivo de la VPN no vale: " + why
                        : "No se pudo preparar la VPN. Revisa la conexión"));
            }
        }).start();
    }

    /** Respuesta de Android a la petición del permiso. */
    static void consent(Context c, boolean granted) {
        if (state != CONNECTING || pending == null) return;
        if (granted) launch(c.getApplicationContext());
        else fail(c.getApplicationContext(), "Sin ese permiso no se puede conectar la VPN");
    }

    private static VpnProfile profile(Context c, JSONObject vpn) throws Exception {
        ConfigParser parser = new ConfigParser();
        parser.parseConfig(new StringReader(vpn.optString("config")));
        VpnProfile p = parser.convertProfile();
        p.mName = "Lemonade";
        if (!vpn.optString("user").isEmpty()) {
            p.mUsername = vpn.optString("user");
            p.mPassword = vpn.optString("password");
        }
        // En procesadores de 32 bits (Fire TV, teles) el motor falla al negociar con las claves poscuánticas
        // que ahora se ofrecen primero; se queda con las clásicas, que son las que usan los servidores
        String own = p.mCustomConfigOptions == null ? "" : p.mCustomConfigOptions;
        if (!android.os.Process.is64Bit() && !own.contains("tls-groups")) {
            p.mUseCustomConfig = true;
            p.mCustomConfigOptions = own + "\ntls-groups X25519:secp256r1:secp384r1:secp521r1\n";
        }
        // Solo esta app pasa por la VPN; el resto del dispositivo sigue como estaba
        p.mAllowedAppsVpn = new HashSet<>(Collections.singleton(c.getPackageName()));
        p.mAllowedAppsVpnAreDisallowed = false;
        int wrong = p.checkProfile(c);
        if (wrong != de.blinkt.openvpn.R.string.no_error_found) throw new Store.UserError("El archivo de la VPN no vale: " + c.getString(wrong));
        if (p.needUserPWInput(null, null) != 0) {
            throw new Store.UserError("A la VPN le falta el usuario o la contraseña. Ponlos en Administración, VPN");
        }
        return p;
    }

    private static void launch(Context c) {
        VpnProfile p = pending;
        pending = null;
        launched = System.currentTimeMillis();
        try {
            ProfileManager.setTemporaryProfile(c, p);
            VPNLaunchHelper.startOpenVpn(p, c, "Lemonade", true);
        } catch (RuntimeException e) {
            fail(c, "No se pudo arrancar la VPN (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static void fail(Context c, String why) {
        problem = why;
        stop(c);
    }

    private static void stop(Context c) {
        boolean running = pending == null && (launched > 0 || state != OFF);
        pending = null;
        launched = 0;
        set(OFF);
        if (!running) return;
        ProfileManager.setConnectedVpnProfileDisconnected(c);
        Intent service = new Intent(c, OpenVPNService.class).setAction(OpenVPNService.START_SERVICE);
        c.bindService(service, new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                try {
                    IOpenVPNServiceInternal.Stub.asInterface(binder).stopVPN(false);
                } catch (RemoteException e) {
                    // El motor ya no estaba
                }
                c.unbindService(this);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {}
        }, Context.BIND_AUTO_CREATE);
    }

    private static void set(int value) {
        if (state == value && problem.isEmpty()) return;
        state = value;
        if (listener != null) listener.run();
    }
}
