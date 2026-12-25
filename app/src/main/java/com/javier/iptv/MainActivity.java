package com.javier.iptv;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {
    private static final String ALL = "Todos los canales";
    private static final String FAV = "★ Favoritos";

    private Store store;
    private View setup, browser, progress;
    private EditText url, search;
    private TextView status;
    private ListView groupList, channelList;
    private ArrayAdapter<String> groupAdapter, channelAdapter;

    private List<Channel> all = new ArrayList<>();
    private List<Channel> shown = new ArrayList<>();
    private Set<String> favorites;
    private String group = ALL;
    private boolean loading;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        store = new Store(this);
        favorites = store.favorites();
        setup = findViewById(R.id.setup);
        browser = findViewById(R.id.browser);
        progress = findViewById(R.id.progress);
        url = findViewById(R.id.url);
        search = findViewById(R.id.search);
        status = findViewById(R.id.status);
        groupList = findViewById(R.id.groups);
        channelList = findViewById(R.id.channels);
        groupAdapter = new ArrayAdapter<>(this, R.layout.row, new ArrayList<String>());
        channelAdapter = new ArrayAdapter<>(this, R.layout.row, new ArrayList<String>());
        arrange(getResources().getConfiguration());
        groupList.setAdapter(groupAdapter);
        channelList.setAdapter(channelAdapter);

        findViewById(R.id.save).setOnClickListener(v -> {
            String u = url.getText().toString().replaceAll("\\s+", "");
            String problem = M3uParser.problem(u);
            if (problem != null) {
                toast(problem);
                return;
            }
            load(u, false);
        });
        findViewById(R.id.reload).setOnClickListener(v -> load(store.url(), false));
        findViewById(R.id.change).setOnClickListener(v -> showSetup());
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

        if (store.url().isEmpty()) showSetup();
        else load(store.url(), true);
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

    private void showSetup() {
        browser.setVisibility(View.GONE);
        setup.setVisibility(View.VISIBLE);
        url.requestFocus();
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
                if (message != null) {
                    toast(message);
                    if (all.isEmpty()) showSetup();
                    return;
                }
                store.setUrl(address);
                url.setText("");
                showChannels(list);
            });
        }).start();
    }

    private void showChannels(List<Channel> list) {
        all = list;
        Set<String> names = new LinkedHashSet<>();
        names.add(FAV);
        names.add(ALL);
        for (Channel c : all) names.add(c.group);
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
        if (setup.getVisibility() == View.VISIBLE && !all.isEmpty()) {
            setup.setVisibility(View.GONE);
            browser.setVisibility(View.VISIBLE);
            groupList.requestFocus();
        } else if (channelList.hasFocus()) {
            groupList.requestFocus();
        } else {
            super.onBackPressed();
        }
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
