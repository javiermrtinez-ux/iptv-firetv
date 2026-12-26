package com.javier.iptv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
    private static final int DEVICES = 0, LISTS = 1, VPN = 2, PICK_VPN = 7;
    private JSONArray devices = new JSONArray(), lists = new JSONArray();
    private JSONObject vpn = new JSONObject();
    private Button action;
    private LinearLayout tabs;
    private int tab = DEVICES;
    private boolean loaded;
    private boolean visible;
    private int changes; // descarta respuestas anteriores al último cambio
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;

    @Override
    protected void attachBaseContext(Context base) { super.attachBaseContext(Look.wrap(base)); }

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
            JSONObject x = adapter.getItem(i);
            if (x == vpn) vpnMenu();
            else if (x.has("status")) deviceMenu(x);
            else if (x.has("id")) listMenu(x);
        });
        action = findViewById(R.id.action);
        tabs = findViewById(R.id.tabs);
        render();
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
                .setPositiveButton("Entrar", (d, w) -> send(() -> Server.json("token", Server.login(store, e.getText().toString())), r -> {
                    store.setAdminToken(r.optString("token"));
                    AdminJob.schedule(this);
                    if (Build.VERSION.SDK_INT >= 33 && Alerts.supported(this)) {
                        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
                        return; // sigue al responder
                    }
                    home();
                }))
                .setNegativeButton("Volver", (d, w) -> finish()).show();
    }

    /** Tras entrar, a elegir entre ver la tele y administrar. */
    private void home() {
        HomeActivity.watching = false;
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] result) {
        if (code == 1) home();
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

    private interface Request { JSONObject run() throws Exception; }

    private void send(String path, JSONObject body, Done done) {
        String token = store.adminToken();
        send(() -> Server.call(path, token, body), done);
    }

    private void send(Request request, Done done) {
        changes++;
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            JSONObject result = null;
            Exception failure = null;
            try {
                result = request.run();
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
        vpn = state.optJSONObject("vpn");
        if (vpn == null) vpn = new JSONObject();
        loaded = true;
        AdminJob.remember(store, state); // ya los está viendo: no hace falta avisar
        render();
    }

    private void render() {
        List<JSONObject> rows = new ArrayList<>();
        int pending = 0;
        for (int i = 0; i < devices.length(); i++) if (is(devices.optJSONObject(i), "pending")) pending++;
        showTabs();
        action.setVisibility(tab == DEVICES || !loaded ? View.GONE : View.VISIBLE);
        if (tab == DEVICES) {
            for (int i = 0; i < devices.length(); i++) rows.add(devices.optJSONObject(i));
            message.setText(!loaded ? "" : rows.isEmpty() ? "Todavía no hay dispositivos"
                    : pending == 0 ? "Pulsa un dispositivo para cambiarlo" : "Pendientes de aprobar: " + pending);
        } else if (tab == LISTS) {
            for (int i = 0; i < lists.length(); i++) {
                rows.add(lists.optJSONObject(i));
                rows.addAll(using(lists.optJSONObject(i).optString("id")));
            }
            List<JSONObject> none = using("");
            if (!none.isEmpty()) {
                rows.add(Server.json("name", "Sin lista"));
                rows.addAll(none);
            }
            action.setText("Añadir lista");
            action.setOnClickListener(v -> editList(null));
            message.setText(lists.length() == 0 ? "Todavía no hay listas" : "Pulsa una lista para elegir sus dispositivos");
        } else {
            boolean set = vpn.has("name");
            if (set) rows.add(vpn);
            action.setText(set ? "Cambiar archivo" : "Subir .ovpn");
            action.setOnClickListener(v -> pickVpn());
            message.setText(set ? "La misma para todos los dispositivos aprobados" : "Sube el archivo .ovpn de tu VPN");
        }
        adapter.set(rows);
    }

    private void showTabs() {
        String[] names = {"Dispositivos  " + devices.length(), "Listas  " + lists.length(), "VPN"};
        int count = Vpn.ready(this) ? 3 : 2;
        float dp = getResources().getDisplayMetrics().density;
        for (int i = 0; i < count; i++) {
            TextView t = (TextView) tabs.getChildAt(i);
            if (t == null) { // solo la primera vez, para no perder el foco del mando
                t = new TextView(this);
                t.setTextSize(14);
                t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
                t.setTextColor(getResources().getColorStateList(R.color.chip_text));
                t.setBackgroundResource(R.drawable.chip);
                t.setGravity(android.view.Gravity.CENTER);
                t.setPadding((int) (16 * dp), 0, (int) (16 * dp), 0);
                t.setFocusable(true);
                int chosen = i;
                t.setOnClickListener(v -> {
                    tab = chosen;
                    render();
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (int) (40 * dp));
                p.rightMargin = (int) (8 * dp);
                tabs.addView(t, p);
            }
            t.setText(names[i]);
            t.setActivated(i == tab);
        }
    }

    private static boolean is(JSONObject d, String status) { return d.optString("status").equals(status); }

    /** Dispositivos aprobados que usan una lista; con "" los que no tienen ninguna. */
    private List<JSONObject> using(String list) {
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; i < devices.length(); i++) {
            JSONObject d = devices.optJSONObject(i);
            if (is(d, "approved") && d.optString("list").equals(list)) out.add(d);
        }
        return out;
    }

    private void fill(JSONObject d, Rows.Row r) {
        if (d == vpn) {
            r.tile = "VPN";
            r.title = d.optString("name");
            r.detail = d.optString("host") + " · subido " + ago(d.optLong("updated"));
            r.badge = d.optBoolean("login") ? "Con usuario" : "Sin usuario";
            return;
        }
        if (!d.has("status")) {
            int n = using(d.optString("id")).size();
            r.header = true;
            r.tile = d.has("id") ? Rows.initials(d.optString("name")) : "–";
            r.title = d.optString("name");
            r.detail = d.optString("host");
            r.badge = n == 1 ? "1 dispositivo" : n + " dispositivos";
            return;
        }
        r.child = tab == LISTS;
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
            r.detail = (r.child ? "Visto " + ago(d.optLong("seen")) : (list.isEmpty() ? "Sin lista" : list) + seen)
                    + (d.optBoolean("own") ? " · avisos propios" : "");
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
        boolean alerts = approved && !d.optString("list").isEmpty();
        List<String> options = new ArrayList<>(Arrays.asList(approved ? "Cambiar lista" : "Aprobar y asignar lista", "Cambiar nombre",
                approved ? "Bloquear" : "Rechazar y bloquear", "Eliminar"));
        if (alerts) options.add(1, d.optBoolean("own") ? "Avisos (propios)" : "Avisos");
        new AlertDialog.Builder(this).setTitle(d.optString("name")).setItems(options.toArray(new String[0]), (x, i) -> {
            if (alerts && i == 1) {
                startActivity(ListAlertsActivity.device(this, d, listName(d.optString("list"))));
                return;
            }
            if (alerts && i > 1) i--;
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

    private void listMenu(JSONObject x) {
        String id = x.optString("id");
        new AlertDialog.Builder(this).setTitle(x.optString("name"))
                .setItems(new String[] {"Elegir dispositivos", "Avisos", "Cambiar nombre o dirección", "Eliminar"}, (d, i) -> {
                    if (i == 0) chooseDevices(x);
                    else if (i == 1) startActivity(ListAlertsActivity.open(this, x, using(id).size()));
                    else if (i == 2) editList(x);
                    else send("/api/admin/list/delete", Server.json("id", id), this::show);
                }).show();
    }

    /** Varios a la vez. Marcar uno pendiente también lo aprueba. */
    private void chooseDevices(JSONObject x) {
        List<String> names = new ArrayList<>(), ids = new ArrayList<>();
        Set<String> on = new LinkedHashSet<>();
        for (int i = 0; i < devices.length(); i++) {
            JSONObject d = devices.optJSONObject(i);
            if (is(d, "blocked")) continue;
            String other = listName(d.optString("list")), id = d.optString("id");
            boolean mine = is(d, "approved") && d.optString("list").equals(x.optString("id"));
            if (mine) on.add(id);
            ids.add(id);
            names.add(d.optString("name") + (is(d, "pending") ? " (pendiente)" : mine || other.isEmpty() ? "" : " (ahora: " + other + ")"));
        }
        if (ids.isEmpty()) {
            toast("Todavía no hay dispositivos");
            return;
        }
        boolean[] checked = new boolean[ids.size()];
        for (int i = 0; i < checked.length; i++) checked[i] = on.contains(ids.get(i));
        new AlertDialog.Builder(this).setTitle("Dispositivos con " + x.optString("name"))
                .setMultiChoiceItems(names.toArray(new String[0]), checked, (d, i, c) -> {
                    if (c) on.add(ids.get(i));
                    else on.remove(ids.get(i));
                })
                .setPositiveButton("Guardar", (d, w) -> send("/api/admin/list/devices",
                        Server.json("id", x.optString("id"), "devices", android.text.TextUtils.join(",", on)), this::show))
                .setNegativeButton("Cancelar", null).show();
    }

    private void vpnMenu() {
        new AlertDialog.Builder(this).setTitle("VPN")
                .setItems(new String[] {"Cambiar archivo", "Usuario y contraseña", "Eliminar"}, (d, i) -> {
                    if (i == 0) pickVpn();
                    else if (i == 1) vpnLogin();
                    else send("/api/admin/vpn/delete", new JSONObject(), this::show);
                }).show();
    }

    private void vpnLogin() {
        EditText user = field("Usuario (vacío si no lleva)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText password = field("Contraseña", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setTitle("Usuario de la VPN").setView(box(user, password))
                .setPositiveButton("Guardar", (d, w) -> send("/api/admin/vpn",
                        Server.json("user", user.getText().toString().trim(), "password", password.getText().toString()), this::show))
                .setNegativeButton("Cancelar", null).show();
    }

    private void pickVpn() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_VPN);
        } catch (android.content.ActivityNotFoundException e) {
            toast("Este dispositivo no deja elegir archivos. Hazlo desde el móvil");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK_VPN || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String name = "vpn.ovpn";
        try (Cursor c = getContentResolver().query(uri, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0 && out.size() <= 50000; ) out.write(b, 0, n);
        } catch (Exception e) {
            toast("No se pudo leer el archivo");
            return;
        }
        if (out.size() > 50000) {
            toast("Ese archivo es demasiado grande para ser un .ovpn");
            return;
        }
        send("/api/admin/vpn", Server.json("name", name, "config", new String(out.toByteArray(), StandardCharsets.UTF_8)), r -> {
            show(r);
            if (!vpn.optBoolean("login")) vpnLogin();
        });
    }

    /** Con null crea una lista nueva. */
    private void editList(JSONObject x) {
        EditText name = field("Nombre", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText url = field(x == null ? "http://…" : "Dirección nueva (vacío: no cambia)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        if (x != null) name.setText(x.optString("name"));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(x == null ? "Lista nueva" : "Cambiar lista")
                .setView(box(name, url)).setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null);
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
