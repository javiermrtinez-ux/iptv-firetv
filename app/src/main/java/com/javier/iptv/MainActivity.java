package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

public class MainActivity extends Activity {
    private static final String ALL = "Todos los canales";
    private static final String FAV = "★ Favoritos";

    private Store store;
    private View setup, browser, progress;
    private EditText search;
    private Button countryButton;
    private TextView status, setupTitle, setupText;
    private ListView groupList, channelList;
    private ArrayAdapter<String> groupAdapter, channelAdapter;

    private List<Channel> everything = new ArrayList<>(); // toda la lista
    private List<Channel> all = new ArrayList<>(); // los del país elegido
    private List<Channel> shown = new ArrayList<>();
    private Set<String> favorites;
    private String group = ALL;
    private boolean loading, syncing, visible;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::sync;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        store = new Store(this);
        favorites = store.favorites();
        setup = findViewById(R.id.setup);
        browser = findViewById(R.id.browser);
        progress = findViewById(R.id.progress);
        setupTitle = findViewById(R.id.setupTitle);
        setupText = findViewById(R.id.setupText);
        search = findViewById(R.id.search);
        status = findViewById(R.id.status);
        groupList = findViewById(R.id.groups);
        channelList = findViewById(R.id.channels);
        groupAdapter = new ArrayAdapter<>(this, R.layout.row, new ArrayList<String>());
        channelAdapter = new ArrayAdapter<>(this, R.layout.row, new ArrayList<String>());
        arrange(getResources().getConfiguration());
        groupList.setAdapter(groupAdapter);
        channelList.setAdapter(channelAdapter);

        findViewById(R.id.retry).setOnClickListener(v -> sync());
        findViewById(R.id.admin).setOnClickListener(v -> openAdmin());
        countryButton = findViewById(R.id.country);
        countryButton.setOnClickListener(v -> chooseCountry());
        findViewById(R.id.matchesButton).setOnClickListener(v -> startActivity(new Intent(this, MatchesActivity.class)));
        findViewById(R.id.more).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setItems(new String[] {"Actualizar lista", "Administración"}, (d, i) -> {
                    if (i == 0) load(store.url(), false);
                    else openAdmin();
                }).show());
        groupList.setOnItemClickListener((p, v, i, id) -> {
            group = groupAdapter.getItem(i);
            search.setText("");
            refresh();
            channelList.setSelection(0);
            channelList.requestFocus();
        });
        channelList.setOnItemClickListener((p, v, i, id) -> {
            Store.playing = new ArrayList<>(shown);
            startActivity(new Intent(this, PlayerActivity.class).putExtra("index", i));
        });
        channelList.setOnItemLongClickListener((p, v, i, id) -> {
            String key = shown.get(i).key();
            boolean added = favorites.add(key);
            if (!added) favorites.remove(key);
            store.setFavorites(favorites);
            refresh();
            toast(added ? "Añadido a favoritos" : "Quitado de favoritos");
            return true;
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) { refresh(); }
        });

        Alerts.schedule(this);
        AdminJob.schedule(this);
        if (store.url().isEmpty()) showSetup("Conectando…", "Un momento");
        else load(store.url(), true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        sync();
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        handler.removeCallbacks(poll);
    }

    private void openAdmin() { startActivity(new Intent(this, AdminActivity.class)); }

    /** Pregunta al servidor si el dispositivo está aprobado y qué lista le toca. */
    private void sync() {
        handler.removeCallbacks(poll);
        if (syncing) return;
        syncing = true;
        new Thread(() -> {
            Server.Device result = null;
            String error = null;
            try {
                result = Server.sync(store);
                AdminJob.check(getApplicationContext());
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = "No se puede conectar con el servidor. Revisa la conexión";
            }
            final Server.Device device = result;
            final String message = error;
            runOnUiThread(() -> {
                syncing = false;
                if (isDestroyed()) return;
                if (device != null) apply(device);
                // Sin servidor se sigue con la última lista recibida
                else if (store.url().isEmpty()) showSetup("Sin conexión con el servidor", message);
                if (visible) handler.postDelayed(poll, everything.isEmpty() ? 10000 : 30000);
            });
        }).start();
    }

    private void apply(Server.Device d) {
        if (!d.url.isEmpty()) {
            if (d.changed || everything.isEmpty()) load(d.url, true);
            return;
        }
        everything = new ArrayList<>();
        Store.playing = new ArrayList<>();
        if (d.status.equals("approved")) {
            showSetup("Dispositivo aprobado", "Falta que el administrador le asigne una lista.");
        } else if (d.status.equals("blocked")) {
            showSetup("Dispositivo bloqueado", "Habla con el administrador.");
        } else {
            showSetup("Pendiente de aprobar", "Código de este dispositivo: " + d.code
                    + "\nCuando el administrador lo apruebe, los canales aparecerán solos.");
        }
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        arrange(c);
    }

    /** Tele y móvil apaisado: grupos y canales en columnas. Móvil vertical: uno encima del otro. */
    private void arrange(Configuration c) {
        boolean tall = c.orientation == Configuration.ORIENTATION_PORTRAIT;
        int orientation = tall ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
        int full = LinearLayout.LayoutParams.MATCH_PARENT, wrap = LinearLayout.LayoutParams.WRAP_CONTENT;
        float dp = getResources().getDisplayMetrics().density;
        boolean phone = c.smallestScreenWidthDp < 500;
        int side = (int) ((phone ? 12 : 40) * dp), edge = (int) ((phone ? 12 : 24) * dp);
        findViewById(R.id.root).setPadding(side, edge, side, edge);
        setup.getLayoutParams().width = tall ? full : (int) (600 * dp);
        setup.requestLayout();

        ((LinearLayout) findViewById(R.id.header)).setOrientation(orientation);
        search.setLayoutParams(tall ? new LinearLayout.LayoutParams(full, wrap)
                : new LinearLayout.LayoutParams(0, wrap, 1));
        ((LinearLayout) findViewById(R.id.lists)).setOrientation(orientation);
        LinearLayout.LayoutParams g = tall ? new LinearLayout.LayoutParams(full, 0, 2)
                : new LinearLayout.LayoutParams(0, full, 2);
        if (tall) g.bottomMargin = (int) (12 * dp);
        else g.rightMargin = (int) (20 * dp);
        groupList.setLayoutParams(g);
        channelList.setLayoutParams(tall ? new LinearLayout.LayoutParams(full, 0, 3)
                : new LinearLayout.LayoutParams(0, full, 3));
    }

    private void showSetup(String title, String text) {
        setupTitle.setText(title);
        setupText.setText(text);
        browser.setVisibility(View.GONE);
        if (setup.getVisibility() == View.VISIBLE) return;
        setup.setVisibility(View.VISIBLE);
        findViewById(R.id.retry).requestFocus();
    }

    private void load(String address, boolean useCache) {
        if (loading) return;
        loading = true;
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<Channel> result = null;
            String error = null;
            try {
                if (useCache) result = store.cached();
                if (result == null || result.isEmpty()) result = store.download(address);
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (java.net.UnknownHostException e) {
                error = "No se encuentra el servidor. Revisa la dirección o la conexión";
            } catch (java.net.SocketTimeoutException e) {
                error = "El servidor no responde a tiempo";
            } catch (java.net.ConnectException e) {
                error = "No se puede conectar con el servidor";
            } catch (Exception e) {
                // Solo el tipo de error: el mensaje podría contener la dirección
                error = "(" + e.getClass().getSimpleName() + ") No se pudo cargar la lista. Revisa la dirección y la conexión";
            } catch (OutOfMemoryError e) {
                error = "La lista es demasiado grande para este dispositivo";
            }
            final List<Channel> list = result;
            final String message = error;
            runOnUiThread(() -> {
                loading = false;
                if (isDestroyed()) return;
                progress.setVisibility(View.GONE);
                if (!address.equals(store.url())) { // cambió durante la descarga
                    if (!store.url().isEmpty()) load(store.url(), true);
                    return;
                }
                if (message != null) {
                    if (everything.isEmpty()) showSetup("No se pudo cargar la lista", message);
                    else toast(message);
                    return;
                }
                showChannels(list);
            });
        }).start();
    }

    private void chooseCountry() {
        TreeMap<String, Integer> count = new TreeMap<>(java.text.Collator.getInstance(new Locale("es")));
        for (Channel c : everything) {
            Integer n = count.get(c.country);
            count.put(c.country, n == null ? 1 : n + 1);
        }
        List<String> names = new ArrayList<>(count.keySet());
        if (names.remove(Texts.OTHER)) names.add(Texts.OTHER);
        names.add(0, Store.ALL_COUNTRIES);
        String[] labels = new String[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = names.get(i) + " (" + (i == 0 ? everything.size() : count.get(names.get(i))) + ")";
        }
        new AlertDialog.Builder(this).setTitle("País")
                .setSingleChoiceItems(labels, names.indexOf(store.country()), (d, i) -> {
                    store.setCountry(names.get(i));
                    group = ALL;
                    d.dismiss();
                    showChannels(everything);
                }).show();
    }

    private void showChannels(List<Channel> list) {
        everything = list;
        String country = store.country();
        all = new ArrayList<>();
        for (Channel c : list) {
            if (country.equals(Store.ALL_COUNTRIES) || c.country.equals(country)) all.add(c);
        }
        if (all.isEmpty()) {
            toast("No reconozco canales de " + country + " en esta lista: muestro todos");
            country = Store.ALL_COUNTRIES;
            store.setCountry(country);
            all = new ArrayList<>(list);
        }
        countryButton.setText(country);
        Set<String> found = new LinkedHashSet<>();
        for (Channel c : all) found.add(c.group);
        List<String> sorted = new ArrayList<>(found);
        java.util.Map<String, Integer> kind = new java.util.HashMap<>();
        for (String g : sorted) kind.put(g, Texts.category(g));
        Collections.sort(sorted, (a, b) -> !kind.get(a).equals(kind.get(b))
                ? kind.get(a) - kind.get(b) : a.compareToIgnoreCase(b));
        Set<String> names = new LinkedHashSet<>();
        names.add(FAV);
        names.add(ALL);
        names.addAll(sorted);
        if (!names.contains(group)) group = ALL;
        groupAdapter.clear();
        groupAdapter.addAll(names);
        setup.setVisibility(View.GONE);
        browser.setVisibility(View.VISIBLE);
        refresh();
        groupList.requestFocus();
        groupList.setSelection(groupAdapter.getPosition(group));
    }

    private void refresh() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Channel c : all) {
            boolean fav = favorites.contains(c.key());
            // Al buscar se mira en todos los grupos
            boolean match = !q.isEmpty() ? c.name.toLowerCase(Locale.ROOT).contains(q)
                    : group.equals(ALL) || (group.equals(FAV) ? fav : c.group.equals(group));
            if (match) {
                shown.add(c);
                names.add(fav ? "★ " + c.name : c.name);
            }
        }
        channelAdapter.setNotifyOnChange(false);
        channelAdapter.clear();
        channelAdapter.addAll(names);
        channelAdapter.notifyDataSetChanged();
        status.setText((q.isEmpty() ? group : "Búsqueda") + " · " + shown.size()
                + " canales · Mantén pulsado un canal para marcarlo como favorito");
    }

    @Override
    public void onBackPressed() {
        if (channelList.hasFocus()) {
            groupList.requestFocus();
        } else {
            super.onBackPressed();
        }
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
