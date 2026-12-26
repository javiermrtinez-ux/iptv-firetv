package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import java.util.ArrayList;
import java.util.List;

/** Con qué se abre la app en este aparato: un país, una carpeta o un canal. */
final class StartPicker {
    private final Activity activity;
    private final Store store;
    private final List<Channel> everything, mine;
    private final Folders folders;

    /** everything: toda la lista; mine y folders: los canales del país que se está viendo y sus carpetas. */
    StartPicker(Activity activity, Store store, List<Channel> everything, List<Channel> mine, Folders folders) {
        this.activity = activity;
        this.store = store;
        this.everything = everything;
        this.mine = mine;
        this.folders = folders;
    }

    /** Lo elegido, para el menú. */
    static String title(Store store) {
        String[] s = store.start();
        return s == null ? "lo primero" : !s[2].isEmpty() ? s[3]
                : s[1].isEmpty() ? s[0] : MainActivity.label(s[1]) + " (" + s[0] + ")";
    }

    void show() {
        String[] now = store.start();
        boolean home = false;
        for (Channel c : everything) home |= c.country.equals(Store.HOME);
        List<String> options = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        int checked = now == null ? 0 : -1;
        options.add("Lo primero de la lista");
        actions.add(() -> save(null));
        if (home) {
            if (now != null && now[0].equals(Store.HOME) && now[1].isEmpty()) checked = 1;
            options.add(Store.HOME + " (sugerido)");
            actions.add(() -> save(new String[] {Store.HOME, "", "", ""}));
        }
        String[] labels = {"Otro país", "Una carpeta", "Un canal"};
        Runnable[] picks = {this::country, () -> folder(false), () -> folder(true)};
        int kind = now == null || checked == 1 ? -1 : now[1].isEmpty() ? 0 : now[2].isEmpty() ? 1 : 2;
        for (int i = 0; i < labels.length; i++) {
            if (i == kind) checked = options.size();
            options.add(labels[i] + (i == kind ? ": " + title(store) : "…"));
            actions.add(picks[i]);
        }
        new AlertDialog.Builder(activity).setTitle("Al abrir la app")
                .setSingleChoiceItems(options.toArray(new String[0]), checked, (d, i) -> {
                    d.dismiss();
                    actions.get(i).run();
                }).show();
    }

    private void country() {
        String[] now = store.start();
        CountryPicker.show(activity, "Abrir con el país", now == null ? store.country() : now[0], everything,
                name -> save(new String[] {name, "", "", ""}));
    }

    /** Las carpetas del país que se está viendo; con channel, para elegir luego uno de sus canales. */
    private void folder(boolean channel) {
        List<String> names = new ArrayList<>();
        names.add(MainActivity.FAV);
        names.add(MainActivity.ALL);
        names.addAll(folders.names());
        Rows<String> rows = new Rows<>(activity, (name, r) -> {
            r.title = MainActivity.label(name);
            r.icon = MainActivity.icon(folders, name);
            r.lime = true;
            if (folders.size(name) > 0) r.detail = CountryPicker.channels(folders.size(name));
        });
        rows.set(names);
        new AlertDialog.Builder(activity).setTitle("Carpetas de " + store.country())
                .setAdapter(rows, (d, i) -> {
                    if (channel) channel(names.get(i));
                    else save(new String[] {store.country(), names.get(i), "", ""});
                }).show();
    }

    private void channel(String folder) {
        List<Channel> all = new ArrayList<>();
        java.util.Set<String> favorites = store.favorites();
        for (Channel c : mine) {
            if (folder.equals(MainActivity.ALL) || (folder.equals(MainActivity.FAV) ? favorites.contains(c.key()) : folders.of(c).equals(folder))) all.add(c);
        }
        if (all.isEmpty()) {
            Ui.toast(activity, "Todavía no tienes favoritos");
            return;
        }
        String[] names = new String[all.size()];
        for (int i = 0; i < names.length; i++) names[i] = all.get(i).name;
        new AlertDialog.Builder(activity).setTitle(MainActivity.label(folder))
                .setItems(names, (d, i) -> save(new String[] {store.country(), folder, all.get(i).key(), all.get(i).name})).show();
    }

    private void save(String[] start) {
        store.setStart(start);
        Ui.toast(activity, "Al abrir la app: " + title(store));
    }
}
