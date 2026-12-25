package com.javier.iptv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Aprobar dispositivos y gestionar las listas que usan. */
public class AdminActivity extends Activity {
    private interface Done { void run(JSONObject result); }

    private Store store;
    private Rows<JSONObject> adapter;
    private TextView message;
    private View progress;
    private JSONArray devices = new JSONArray(), lists = new JSONArray();
    private boolean visible;
    private int changes; // descarta respuestas anteriores al último cambio
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.admin);
        store = new Store(this);
        message = findViewById(R.id.message);
        progress = findViewById(R.id.progress);
        adapter = new Rows<>(this, this::fill);
        ListView list = findViewById(R.id.devices);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            if (i < devices.length()) deviceMenu(devices.optJSONObject(i));
        });
        findViewById(R.id.manageLists).setOnClickListener(v -> chooseList());
        findViewById(R.id.logout).setOnClickListener(v -> logout());
        if (store.adminToken().isEmpty()) login();
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        handler.removeCallbacks(poll);
    }

    private void login() {
        EditText e = field("Contraseña", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setTitle("Administrador").setView(box(e)).setCancelable(false)
                .setPositiveButton("Entrar", (d, w) -> send("/api/login", Server.json("password", e.getText().toString()), r -> {
                    store.setAdminToken(r.optString("token"));
                    AdminJob.schedule(this);
                    if (Build.VERSION.SDK_INT >= 33 && Alerts.supported(this)) {
                        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
                    }
                    refresh();
                }))
                .setNegativeButton("Volver", (d, w) -> finish()).show();
    }

    private void logout() {
        send("/api/admin/logout", new JSONObject(), r -> {
            store.setAdminToken("");
            AdminJob.schedule(this);
            finish();
        });
    }

    /** Lo pendiente se actualiza solo cada 10 segundos con la pantalla abierta. */
    private void refresh() {
        handler.removeCallbacks(poll);
        String token = store.adminToken();
        if (token.isEmpty()) return;
        int asked = changes;
        new Thread(() -> {
            JSONObject result = null;
            Exception failure = null;
            try {
                result = Server.call("/api/admin/state", token, null);
            } catch (Exception e) {
                failure = e;
            }
            final JSONObject state = result;
            final Exception error = failure;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (error != null) message.setText(explain(error));
                else if (asked == changes) show(state);
                if (needsLogin(error)) return;
                if (visible) {
                    handler.removeCallbacks(poll);
                    handler.postDelayed(poll, 10000);
                }
            });
        }).start();
    }

    private void send(String path, JSONObject body, Done done) {
        changes++;
        progress.setVisibility(View.VISIBLE);
        String token = store.adminToken();
        new Thread(() -> {
            JSONObject result = null;
            Exception failure = null;
            try {
                result = Server.call(path, token, body);
            } catch (Exception e) {
                failure = e;
            }
            final JSONObject out = result;
            final Exception error = failure;
            runOnUiThread(() -> {
                changes++;
                if (isDestroyed()) return;
                progress.setVisibility(View.GONE);
                if (error == null) {
                    done.run(out);
                    return;
                }
                toast(explain(error));
                if (!needsLogin(error) && store.adminToken().isEmpty()) login();
            });
        }).start();
    }

    private boolean needsLogin(Exception e) {
        if (!(e instanceof Server.Refused) || !((Server.Refused) e).code.equals("login")) return false;
        store.setAdminToken("");
        login();
        return true;
    }

    private static String explain(Exception e) {
        return e instanceof Store.UserError ? e.getMessage() : "No se puede conectar con el servidor. Revisa la conexión";
    }

    private void show(JSONObject state) {
        devices = state.optJSONArray("devices");
        lists = state.optJSONArray("lists");
        if (devices == null) devices = new JSONArray();
        if (lists == null) lists = new JSONArray();
        AdminJob.remember(store, state); // ya los está viendo: no hace falta avisar
        List<JSONObject> rows = new ArrayList<>();
        int pending = 0;
        for (int i = 0; i < devices.length(); i++) {
            rows.add(devices.optJSONObject(i));
            if (rows.get(i).optString("status").equals("pending")) pending++;
        }
        adapter.set(rows);
        message.setText(rows.isEmpty() ? "Todavía no hay dispositivos"
                : pending == 0 ? "Pulsa un dispositivo para cambiarlo" : "Pendientes de aprobar: " + pending);
    }

    private void fill(JSONObject d, Rows.Row r) {
        String status = d.optString("status"), list = listName(d.optString("list")), seen = " · visto " + ago(d.optLong("seen"));
        r.tile = Rows.initials(d.optString("name"));
        r.title = d.optString("name");
        if (status.equals("pending")) {
            r.detail = "Código " + d.optString("code") + seen;
            r.badge = "Pendiente";
            r.badgeText = R.color.warn;
            r.badgeBack = R.color.warn_bg;
        } else if (status.equals("blocked")) {
            r.detail = "Sin acceso" + seen;
            r.badge = "Bloqueado";
            r.badgeText = R.color.bad;
            r.badgeBack = R.color.bad_bg;
        } else {
            r.detail = (list.isEmpty() ? "Sin lista" : list) + seen;
            r.badge = "Activo";
            r.badgeText = R.color.ok;
            r.badgeBack = R.color.ok_bg;
        }
    }

    private String listName(String id) {
        for (int i = 0; i < lists.length(); i++) {
            if (lists.optJSONObject(i).optString("id").equals(id)) return lists.optJSONObject(i).optString("name");
        }
        return "";
    }

    private static String ago(long seconds) {
        long minutes = Math.max(0, System.currentTimeMillis() / 1000 - seconds) / 60;
        return minutes < 2 ? "ahora" : minutes < 120 ? "hace " + minutes + " min"
                : minutes < 2880 ? "hace " + minutes / 60 + " h" : "hace " + minutes / 1440 + " días";
    }

    private void deviceMenu(JSONObject d) {
        String id = d.optString("id");
        boolean approved = d.optString("status").equals("approved");
        String[] options = {approved ? "Cambiar lista" : "Aprobar y asignar lista", "Cambiar nombre",
                approved ? "Bloquear" : "Rechazar y bloquear", "Eliminar"};
        new AlertDialog.Builder(this).setTitle(d.optString("name")).setItems(options, (x, i) -> {
            if (i == 0) assign(id);
            else if (i == 1) rename(id, d.optString("name"));
            else if (i == 2) send("/api/admin/device", Server.json("id", id, "status", "blocked"), this::show);
            else new AlertDialog.Builder(this).setTitle("¿Eliminar " + d.optString("name") + "?")
                        .setMessage("Si vuelve a abrir la app, aparecerá otra vez como pendiente.")
                        .setPositiveButton("Eliminar", (y, w) ->
                                send("/api/admin/device/delete", Server.json("id", id), this::show))
                        .setNegativeButton("Cancelar", null).show();
        }).show();
    }

    private void assign(String device) {
        if (lists.length() == 0) {
            toast("Primero añade una lista");
            editList(null);
            return;
        }
        JSONArray options = lists;
        String[] names = new String[options.length()];
        for (int i = 0; i < names.length; i++) names[i] = options.optJSONObject(i).optString("name");
        new AlertDialog.Builder(this).setTitle("¿Qué lista le asignas?").setItems(names, (d, i) ->
                send("/api/admin/device", Server.json("id", device, "status", "approved",
                        "list", options.optJSONObject(i).optString("id")), this::show)).show();
    }

    private void rename(String device, String name) {
        EditText e = field("Nombre", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setText(name);
        new AlertDialog.Builder(this).setTitle("Nombre del dispositivo").setView(box(e))
                .setPositiveButton("Guardar", (d, w) -> send("/api/admin/device",
                        Server.json("id", device, "name", e.getText().toString()), this::show))
                .setNegativeButton("Cancelar", null).show();
    }

    private void chooseList() {
        JSONArray options = lists;
        String[] names = new String[options.length() + 1];
        names[0] = "+ Añadir lista";
        for (int i = 1; i < names.length; i++) {
            JSONObject x = options.optJSONObject(i - 1);
            names[i] = x.optString("name") + " (" + x.optString("host") + ")";
        }
        new AlertDialog.Builder(this).setTitle("Listas")
                .setItems(names, (d, i) -> editList(i == 0 ? null : options.optJSONObject(i - 1))).show();
    }

    /** Con null crea una lista nueva. */
    private void editList(JSONObject x) {
        EditText name = field("Nombre", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText url = field(x == null ? "http://…" : "Dirección nueva (vacío: no cambia)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        if (x != null) name.setText(x.optString("name"));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(x == null ? "Lista nueva" : "Cambiar lista")
                .setView(box(name, url)).setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null);
        if (x != null) {
            b.setNeutralButton("Eliminar", (d, w) ->
                    send("/api/admin/list/delete", Server.json("id", x.optString("id")), this::show));
        }
        AlertDialog dialog = b.create();
        dialog.show();
        // Así el diálogo no se cierra ni pierde lo escrito si falta algo
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String address = url.getText().toString().replaceAll("\\s+", "");
            String problem = name.getText().toString().trim().isEmpty() ? "Ponle un nombre"
                    : x != null && address.isEmpty() ? null : M3uParser.problem(address);
            if (problem != null) {
                toast(problem);
                return;
            }
            JSONObject body = Server.json("name", name.getText().toString(), "url", address);
            try {
                if (x != null) body.put("id", x.optString("id"));
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            send("/api/admin/list", body, r -> {
                dialog.dismiss();
                show(r);
            });
        });
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setMaxLines(1);
        return e;
    }

    private View box(View... views) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int side = (int) (20 * getResources().getDisplayMetrics().density);
        l.setPadding(side, side / 2, side, 0);
        for (View v : views) l.addView(v);
        return l;
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
