package com.javier.iptv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;

/** Avisos de todos los móviles de una lista, de un solo dispositivo o de este mismo: cuándo y de qué. */
public class ListAlertsActivity extends Activity {
    private static final List<String> USUAL = Arrays.asList("1440", "10:00", "15");
    /** Se rechazan más en el servidor. */
    private static final int MAX = 10;

    private final Map<String, Boolean> times = new LinkedHashMap<>(), follows = new LinkedHashMap<>();
    private Store store;
    private boolean saving;

    /** De quién son: de una lista, de un dispositivo que elige el administrador o de este. */
    private static final int LIST = 0, DEVICE = 1, SELF = 2;
    private int mode;

    static Intent open(Context c, JSONObject list, int devices) {
        return new Intent(c, ListAlertsActivity.class).putExtra("id", list.optString("id")).putExtra("name", list.optString("name"))
                .putExtra("when", list.optString("when", "1440,10:00,15")).putExtra("follow", list.optString("follow"))
                .putExtra("devices", devices);
    }

    /** Los de un dispositivo, que empiezan siendo los de su lista. */
    static Intent device(Context c, JSONObject device, String list) {
        return new Intent(c, ListAlertsActivity.class).putExtra("mode", DEVICE).putExtra("id", device.optString("id"))
                .putExtra("name", device.optString("name")).putExtra("when", device.optString("when"))
                .putExtra("follow", device.optString("follow")).putExtra("own", device.optBoolean("own")).putExtra("list", list);
    }

    /** Los de este dispositivo: solo cuándo, porque lo que sigue se elige con Seguir. */
    static Intent self(Context c, Store store) {
        return new Intent(c, ListAlertsActivity.class).putExtra("mode", SELF).putExtra("when", store.alertTimes())
                .putExtra("follow", "").putExtra("own", store.ownAlerts());
    }

    @Override
    protected void attachBaseContext(Context base) { super.attachBaseContext(Look.wrap(base)); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.list_alerts);
        store = new Store(this);
        mode = getIntent().getIntExtra("mode", LIST);
        int n = getIntent().getIntExtra("devices", 0);
        boolean own = getIntent().getBooleanExtra("own", false);
        View all = findViewById(android.R.id.content);
        String name = getIntent().getStringExtra("name");
        Ui.text(all, R.id.title, mode == LIST ? "Avisos de la lista" : mode == DEVICE ? "Avisos del dispositivo" : "Mis avisos");
        Ui.text(all, R.id.message, mode == LIST ? name + (n == 0 ? " · todavía no la usa ningún dispositivo"
                : n == 1 ? " · los recibe su dispositivo" : " · los reciben sus " + n + " dispositivos")
                : mode == DEVICE ? name + (own ? " · tiene avisos propios" : " · ahora usa los de la lista " + getIntent().getStringExtra("list"))
                : own ? "Los has elegido tú para este móvil" : "Son los que ha puesto el administrador. Cámbialos solo para este móvil");
        if (mode == SELF) {
            findViewById(R.id.followsTitle).setVisibility(View.GONE);
            findViewById(R.id.follows).setVisibility(View.GONE);
            View battery = findViewById(R.id.battery);
            battery.setVisibility(View.VISIBLE);
            battery.setOnClickListener(v -> battery());
        }
        android.widget.Button reset = findViewById(R.id.reset);
        reset.setVisibility(mode != LIST && own ? View.VISIBLE : View.GONE);
        reset.setText(mode == SELF ? "Usar los de mi lista" : "Usar los de su lista");
        reset.setOnClickListener(v -> send(true));
        for (String s : USUAL) times.put(s, false);
        for (String s : getIntent().getStringExtra("when").split(",")) if (!s.isEmpty()) times.put(s, true);
        for (String s : getIntent().getStringExtra("follow").split("\n")) if (!s.isEmpty()) follows.put(s, true);
        findViewById(R.id.save).setOnClickListener(v -> send(false));
        View test = findViewById(R.id.test);
        test.setVisibility(Alerts.supported(this) ? View.VISIBLE : View.GONE);
        test.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
            else Alerts.test(this);
        });
        showTimes();
        showFollows();
    }

    private void showTimes() {
        LinearLayout box = findViewById(R.id.times);
        box.removeAllViews();
        List<String> order = new ArrayList<>(times.keySet());
        Collections.sort(order, (a, b) -> Times.order(a) - Times.order(b));
        for (String rule : order) {
            boolean day = rule.contains(":");
            String detail = day ? "Un resumen con todos los partidos del día" : rule.equals("1440") ? "El día anterior, a la hora del partido"
                    : "Con enlace para ver el canal";
            row(box, null, Times.rule(rule), detail, times, rule);
        }
        add(box, "Añadir otro aviso", "Elige cuánto antes o a qué hora", v -> addTime());
    }

    private void showFollows() {
        LinearLayout box = findViewById(R.id.follows);
        box.removeAllViews();
        for (String id : follows.keySet()) {
            String sport = id.substring(0, id.indexOf('/')), name = id.substring(id.indexOf('/') + 1);
            boolean team = sport.endsWith("Equipos") || sport.equals(Follow.CUSTOM);
            row(box, Logos.follow(this, name), name, team ? "Todos sus partidos"
                    : sport.equals("Motor") ? "Todas las carreras" : "Todos los partidos", follows, id);
        }
        add(box, "Añadir equipo o torneo", mode == LIST ? "También cuenta lo que siga cada dispositivo" : "Además de lo que siga él mismo", v -> new FollowPicker(this, new FollowPicker.Target() {
            @Override
            public Set<String> get() { return on(follows); }

            @Override
            public void set(Set<String> on) {
                for (String id : follows.keySet()) follows.put(id, false);
                for (String id : on) follows.put(id, true);
            }

            @Override
            public void done() { showFollows(); }
        }).show());
    }

    private static Set<String> on(Map<String, Boolean> all) {
        Set<String> out = new LinkedHashSet<>();
        for (Map.Entry<String, Boolean> e : all.entrySet()) if (e.getValue()) out.add(e.getKey());
        return out;
    }

    private void row(LinearLayout box, Bitmap logo, String title, String detail, Map<String, Boolean> state, String key) {
        View v = line(box, logo, title, detail);
        ImageView toggle = v.findViewById(R.id.toggle);
        Runnable show = () -> {
            toggle.setImageResource(state.get(key) ? R.drawable.switch_on : R.drawable.switch_off);
            toggle.setContentDescription(state.get(key) ? "Activado" : "Desactivado");
        };
        show.run();
        v.findViewById(R.id.add).setVisibility(View.GONE);
        v.setOnClickListener(x -> {
            state.put(key, !state.get(key));
            show.run();
        });
    }

    private void add(LinearLayout box, String title, String detail, View.OnClickListener click) {
        View v = line(box, null, title, detail);
        v.findViewById(R.id.toggle).setVisibility(View.GONE);
        ImageView plus = v.findViewById(R.id.add);
        plus.setColorFilter(Ui.color(this, R.color.fg));
        v.setOnClickListener(click);
    }

    private View line(LinearLayout box, Bitmap logo, String title, String detail) {
        View v = getLayoutInflater().inflate(R.layout.row_switch, box, false);
        Ui.logo(v, R.id.logo, logo);
        Ui.text(v, R.id.title, title);
        Ui.text(v, R.id.detail, detail);
        box.addView(v);
        return v;
    }

    private void addTime() {
        List<String> options = new ArrayList<>(Arrays.asList("2880", "720", "360", "180", "120", "60", "30", "5", "09:00", "12:00", "16:00", "20:00"));
        options.removeAll(on(times));
        String[] labels = new String[options.size() + 1];
        for (int i = 0; i < options.size(); i++) labels[i] = Times.rule(options.get(i));
        labels[options.size()] = "El mismo día a otra hora…";
        new AlertDialog.Builder(this).setTitle("¿Cuándo avisar?").setItems(labels, (d, i) -> {
            if (i < options.size()) turnOn(options.get(i));
            else new TimePickerDialog(this, (p, h, m) -> turnOn(String.format(Locale.ROOT, "%02d:%02d", h, m)), 10, 0, true).show();
        }).show();
    }

    private void turnOn(String rule) {
        times.put(rule, true);
        showTimes();
    }

    private void battery() {
        try {
            startActivity(new Intent(Build.VERSION.SDK_INT >= 23
                    ? android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS : android.provider.Settings.ACTION_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
        }
    }

    /** Guarda lo elegido o, con reset, vuelve a lo que tenga la lista. */
    private void send(boolean reset) {
        Set<String> when = on(times), follow = on(follows);
        if (when.size() > MAX) {
            toast("Como mucho, " + MAX + " avisos");
            return;
        }
        if (saving) return;
        saving = true;
        String id = getIntent().getStringExtra("id"), times = android.text.TextUtils.join(",", when);
        JSONObject body = reset ? Server.json("id", id == null ? "" : id, "reset", "1")
                : mode == SELF ? Server.json("when", times)
                : Server.json("id", id, "when", times, "follow", android.text.TextUtils.join("\n", follow));
        new Thread(() -> {
            String problem = null;
            try {
                if (mode == SELF) {
                    JSONObject mine = Server.call("/api/alerts", store.deviceToken(), body).optJSONObject("alerts");
                    if (mine != null) store.setAlerts(mine);
                    Alerts.schedule(getApplicationContext());
                } else {
                    Server.call(mode == LIST ? "/api/admin/list/alerts" : "/api/admin/device/alerts", store.adminToken(), body);
                }
            } catch (Store.UserError e) {
                problem = e.getMessage();
            } catch (Exception e) {
                problem = "No se puede conectar con el servidor. Revisa la conexión";
            }
            final String error = problem;
            runOnUiThread(() -> {
                saving = false;
                if (isDestroyed()) return;
                toast(error != null ? error : mode == SELF ? (reset ? "Vuelves a los avisos de tu lista" : "Guardado")
                        : mode == DEVICE ? "Guardado. Le llega al abrir la app o en unas horas"
                        : "Guardado. Cada móvil lo recibe al abrir la app o en unas horas");
                if (error == null) finish();
            });
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] result) {
        if (result.length == 0) return;
        if (result[0] == 0) Alerts.test(this);
        else toast("Sin permiso no podré avisarte. Actívalo en los ajustes de la app");
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
