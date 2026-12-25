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

/** Avisos que reciben todos los móviles de una lista: cuándo y de qué. */
public class ListAlertsActivity extends Activity {
    private static final List<String> USUAL = Arrays.asList("1440", "10:00", "15");
    /** Se rechazan más en el servidor. */
    private static final int MAX = 10;

    private final Map<String, Boolean> times = new LinkedHashMap<>(), follows = new LinkedHashMap<>();
    private Store store;
    private boolean saving;

    static Intent open(Context c, JSONObject list, int devices) {
        return new Intent(c, ListAlertsActivity.class).putExtra("id", list.optString("id")).putExtra("name", list.optString("name"))
                .putExtra("when", list.optString("when", "1440,10:00,15")).putExtra("follow", list.optString("follow"))
                .putExtra("devices", devices);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.list_alerts);
        store = new Store(this);
        int n = getIntent().getIntExtra("devices", 0);
        Ui.text(findViewById(android.R.id.content), R.id.message, getIntent().getStringExtra("name")
                + (n == 0 ? " · todavía no la usa ningún dispositivo" : n == 1 ? " · los recibe su dispositivo" : " · los reciben sus " + n + " dispositivos"));
        for (String s : USUAL) times.put(s, false);
        for (String s : getIntent().getStringExtra("when").split(",")) if (!s.isEmpty()) times.put(s, true);
        for (String s : getIntent().getStringExtra("follow").split("\n")) if (!s.isEmpty()) follows.put(s, true);
        findViewById(R.id.save).setOnClickListener(v -> save());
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
        add(box, "Añadir equipo o torneo", "También cuenta lo que siga cada dispositivo", v -> new FollowPicker(this, new FollowPicker.Target() {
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

    private void save() {
        Set<String> when = on(times), follow = on(follows);
        if (when.size() > MAX) {
            toast("Como mucho, " + MAX + " avisos");
            return;
        }
        if (saving) return;
        saving = true;
        JSONObject body = Server.json("id", getIntent().getStringExtra("id"), "when", android.text.TextUtils.join(",", when),
                "follow", android.text.TextUtils.join("\n", follow));
        new Thread(() -> {
            String problem = null;
            try {
                Server.call("/api/admin/list/alerts", store.adminToken(), body);
            } catch (Store.UserError e) {
                problem = e.getMessage();
            } catch (Exception e) {
                problem = "No se puede conectar con el servidor. Revisa la conexión";
            }
            final String error = problem;
            runOnUiThread(() -> {
                saving = false;
                if (isDestroyed()) return;
                toast(error != null ? error : "Guardado. Cada móvil lo recibe al abrir la app o en unas horas");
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
