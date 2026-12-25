package com.javier.iptv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Próximos partidos de lo que se sigue, y selector de torneos y equipos. */
public class MatchesActivity extends Activity {
    private Store store;
    private Rows<Object> adapter; // partidos y, después, lo que se sigue y no tiene ninguno
    private TextView message;
    private View progress;
    private List<Object> rows = new ArrayList<>();
    private boolean loading, again;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.matches);
        store = new Store(this);
        message = findViewById(R.id.message);
        progress = findViewById(R.id.progress);
        adapter = new Rows<>(this, R.layout.row_match, (item, r) -> {
            if (item instanceof Follow) {
                String name = ((Follow) item).name;
                r.title = name;
                r.logo = Logos.follow(this, name);
                if (r.logo == null) r.icon = Logos.sport(((Follow) item).sport);
                r.detail = loading ? "Buscando partidos…" : "Sin partidos en la guía por ahora";
                return;
            }
            Match m = (Match) item;
            long now = System.currentTimeMillis();
            boolean live = m.start <= now;
            r.tile = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(m.start));
            String[] teams = Teams.split(m.title);
            if (teams == null) {
                r.title = m.title;
                r.logo = Logos.follow(this, m.follow);
            } else {
                r.title = teams[1];
                r.title2 = teams[2];
                r.logo = Logos.team(this, teams[1]);
                r.logo2 = Logos.team(this, teams[2]);
            }
            r.detail = (teams == null || teams[0].isEmpty() ? "" : teams[0] + " · ") + Alerts.channels(m);
            r.badge = live ? "Ahora" : Alerts.sameDay(m.start, now) ? "Hoy"
                    : new SimpleDateFormat("EEE d", new Locale("es")).format(new Date(m.start));
            if (live) {
                r.badgeText = R.color.ok;
                r.badgeBack = R.color.ok_bg;
            }
        });
        ListView list = findViewById(R.id.matches);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            Object item = rows.get(i);
            if (item instanceof Match) openMatch((Match) item);
            else chooseItems(((Follow) item).sport);
        });
        findViewById(R.id.follow).setOnClickListener(v -> chooseSport());
        findViewById(R.id.refresh).setOnClickListener(v -> refresh());
        View alerts = findViewById(R.id.alerts);
        alerts.setVisibility(Alerts.supported(this) ? View.VISIBLE : View.GONE);
        alerts.setOnClickListener(v -> alertHelp());
        show(null);
        if (store.follows().isEmpty()) chooseSport();
        else if (System.currentTimeMillis() - store.matchesTime() > 3 * 3600000L) refresh();
    }

    private void openMatch(Match m) {
        if (m.channels.isEmpty()) {
            toast("Lo da " + m.where + ", que no encuentro en tu lista");
            return;
        }
        if (m.channels.size() == 1) {
            startActivity(PlayerActivity.open(this, m.channels.get(0)));
            return;
        }
        String[] names = new String[m.channels.size()];
        for (int i = 0; i < names.length; i++) names[i] = m.channels.get(i).name;
        new AlertDialog.Builder(this).setTitle(m.title)
                .setItems(names, (d, i) -> startActivity(PlayerActivity.open(this, m.channels.get(i)))).show();
    }

    private void chooseSport() {
        Set<String> sports = new LinkedHashSet<>();
        for (Follow f : Follow.CATALOG) sports.add(f.sport);
        sports.add(Follow.CUSTOM);
        String[] names = sports.toArray(new String[0]);
        Set<String> on = store.follows();
        Rows<String> rows = new Rows<>(this, (name, r) -> {
            int n = 0;
            for (String id : on) if (id.startsWith(name + "/")) n++;
            r.title = name;
            r.icon = Logos.sport(name);
            if (n > 0) r.badge = String.valueOf(n);
        });
        rows.set(java.util.Arrays.asList(names));
        new AlertDialog.Builder(this).setTitle("¿Qué quieres seguir?")
                .setAdapter(rows, (d, i) -> chooseItems(names[i]))
                .setPositiveButton("Listo", null).show();
    }

    private void chooseItems(String sport) {
        Set<String> on = store.follows();
        List<String> ids = new ArrayList<>(), names = new ArrayList<>();
        for (Follow f : Follow.selected(on)) {
            if (sport.equals(Follow.CUSTOM) && f.sport.equals(sport)) {
                ids.add(f.id);
                names.add(f.name);
            }
        }
        for (Follow f : Follow.CATALOG) {
            if (f.sport.equals(sport)) {
                ids.add(f.id);
                names.add(f.name);
            }
        }
        if (ids.isEmpty()) { // Mis equipos, sin ninguno todavía
            addTeam();
            return;
        }
        List<Integer> places = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) places.add(i);
        Rows<Integer> rows = new Rows<>(this, (i, r) -> {
            r.title = names.get(i);
            r.logo = Logos.follow(this, names.get(i));
            if (r.logo == null) r.icon = Logos.sport(sport);
            if (on.contains(ids.get(i))) {
                r.badge = "✓ Siguiendo";
                r.badgeText = R.color.ok;
                r.badgeBack = R.color.ok_bg;
            }
        });
        rows.set(places);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(sport)
                .setAdapter(rows, null)
                .setPositiveButton("Listo", (d, w) -> saveFollows())
                .setNegativeButton("Volver", (d, w) -> {
                    saveFollows();
                    chooseSport();
                })
                .setOnCancelListener(d -> saveFollows());
        if (sport.equals(Follow.CUSTOM)) {
            b.setNeutralButton("Añadir equipo", (d, w) -> addTeam());
        }
        // Pulsar marca o desmarca y se guarda al momento, sin cerrar la ventana
        b.show().getListView().setOnItemClickListener((l, v, i, x) -> {
            if (!on.remove(ids.get(i))) on.add(ids.get(i));
            store.setFollows(on);
            rows.notifyDataSetChanged();
        });
    }

    private void addTeam() {
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setHint("Nombre tal como sale en la guía");
        new AlertDialog.Builder(this).setTitle("Añadir equipo de fútbol u otro deporte").setView(e)
                .setPositiveButton("Añadir", (d, w) -> {
                    String team = e.getText().toString().trim();
                    if (Texts.norm(team).trim().length() < 3) {
                        toast("Escribe al menos 3 letras");
                        return;
                    }
                    Set<String> on = store.follows();
                    on.add(Follow.custom(team).id);
                    store.setFollows(on);
                    saveFollows();
                }).setNegativeButton("Cancelar", null).show();
    }

    /** Pide el permiso de avisos y busca los partidos de lo que se acaba de marcar. */
    private void saveFollows() {
        if (!store.follows().isEmpty() && Alerts.supported(this) && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        Alerts.schedule(this);
        refresh();
    }

    private void refresh() {
        if (loading) {
            again = true; // cambió la selección durante la descarga
            return;
        }
        loading = true;
        again = false;
        progress.setVisibility(View.VISIBLE);
        show(null);
        new Thread(() -> {
            String error = null;
            try {
                store.refreshMatches();
                Alerts.check(getApplicationContext());
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = "No se pudo descargar la guía (" + e.getClass().getSimpleName() + ")";
            } catch (OutOfMemoryError e) {
                error = "La guía es demasiado grande para este dispositivo";
            }
            final String text = error;
            runOnUiThread(() -> {
                loading = false;
                if (isDestroyed()) return;
                progress.setVisibility(View.GONE);
                show(text);
                if (again) refresh();
            });
        }).start();
    }

    private void show(String error) {
        rows = new ArrayList<>();
        List<Follow> quiet = Follow.selected(store.follows());
        long now = System.currentTimeMillis();
        for (Match m : store.matches()) {
            if (m.stop < now) continue;
            rows.add(m);
            // Un partido puede contar para varios: el torneo y los dos equipos
            for (Follow f : new ArrayList<>(quiet)) {
                if (f.name.equals(m.follow) || f.matches(m.title, "")) quiet.remove(f);
            }
        }
        boolean none = rows.isEmpty();
        rows.addAll(quiet);
        adapter.set(rows);
        message.setText(error != null ? error
                : store.follows().isEmpty() ? "Pulsa Seguir y elige torneos o equipos"
                : loading ? "Buscando en la guía…"
                : none && store.guideCount() > 0 ? "Ningún partido de lo que sigues entre los " + store.guideCount()
                        + " programas de tus canales. La guía llega hasta el "
                        + new SimpleDateFormat("EEEE d", new Locale("es")).format(new Date(store.guideEnd()))
                : none ? "Pulsa Actualizar para buscar en la guía"
                : "Próximos partidos de lo que sigues · " + store.country());
    }

    private void alertHelp() {
        new AlertDialog.Builder(this).setTitle("Avisos en el móvil")
                .setMessage("Resumen a partir de las 9:00 y aviso unos 15 minutos antes de cada partido.\n\n"
                        + "Si no llegan, pon Mi IPTV como \"Sin restricciones\" en los ajustes de batería.")
                .setPositiveButton("Probar aviso", (d, w) -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 2);
                    } else {
                        Alerts.test(this);
                    }
                })
                .setNeutralButton("Batería", (d, w) -> {
                    try {
                        startActivity(new Intent(Build.VERSION.SDK_INT >= 23
                                ? Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS : Settings.ACTION_SETTINGS));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                })
                .setNegativeButton("Cerrar", null).show();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] result) {
        boolean ok = result.length > 0 && result[0] == 0;
        if (!ok && result.length > 0) toast("Sin permiso no podré avisarte. Actívalo en los ajustes de la app");
        else if (ok && code == 2) Alerts.test(this);
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
