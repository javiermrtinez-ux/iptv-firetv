package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Ventanas para elegir torneos y equipos, para un dispositivo o para toda una lista. */
final class FollowPicker {
    interface Target {
        Set<String> get();

        void set(Set<String> on);

        /** Al cerrar la ventana. */
        void done();
    }

    private final Activity activity;
    private final Target target;

    FollowPicker(Activity activity, Target target) {
        this.activity = activity;
        this.target = target;
    }

    void show() {
        Set<String> sports = new LinkedHashSet<>();
        for (Follow f : Follow.CATALOG) sports.add(f.sport);
        sports.add(Follow.CUSTOM);
        String[] names = sports.toArray(new String[0]);
        Set<String> on = target.get();
        Rows<String> rows = new Rows<>(activity, (name, r) -> {
            int n = 0;
            for (String id : on) if (id.startsWith(name + "/")) n++;
            r.title = name;
            r.icon = Logos.sport(name);
            if (n > 0) r.badge = String.valueOf(n);
        });
        rows.set(Arrays.asList(names));
        new AlertDialog.Builder(activity).setTitle("¿Qué quieres seguir?")
                .setAdapter(rows, (d, i) -> items(names[i]))
                .setPositiveButton("Listo", null).show();
    }

    void items(String sport) {
        Set<String> on = target.get();
        List<Follow> all = new ArrayList<>();
        if (sport.equals(Follow.CUSTOM)) {
            for (Follow f : Follow.selected(on)) if (f.sport.equals(sport)) all.add(f);
        }
        for (Follow f : Follow.CATALOG) if (f.sport.equals(sport)) all.add(f);
        if (all.isEmpty()) { // Mis equipos, sin ninguno todavía
            addTeam();
            return;
        }
        Rows<Follow> rows = new Rows<>(activity, (f, r) -> {
            r.title = f.name;
            r.logo = Logos.follow(activity, f.name);
            if (r.logo == null) r.icon = Logos.sport(sport);
            if (on.contains(f.id)) {
                r.badge = "✓ Siguiendo";
                r.badgeText = R.color.ok;
                r.badgeBack = R.color.ok_bg;
            }
        });
        rows.set(all);
        AlertDialog.Builder b = new AlertDialog.Builder(activity).setTitle(sport)
                .setAdapter(rows, null)
                .setPositiveButton("Listo", (d, w) -> target.done())
                .setNegativeButton("Volver", (d, w) -> {
                    target.done();
                    show();
                })
                .setOnCancelListener(d -> target.done());
        if (sport.equals(Follow.CUSTOM)) b.setNeutralButton("Añadir equipo", (d, w) -> addTeam());
        // Pulsar marca o desmarca y se guarda al momento, sin cerrar la ventana
        b.show().getListView().setOnItemClickListener((l, v, i, x) -> {
            String id = all.get(i).id;
            if (!on.remove(id)) on.add(id);
            target.set(on);
            rows.notifyDataSetChanged();
        });
    }

    private void addTeam() {
        EditText e = new EditText(activity);
        e.setSingleLine();
        e.setHint("Nombre tal como sale en la guía");
        new AlertDialog.Builder(activity).setTitle("Añadir equipo de fútbol u otro deporte").setView(e)
                .setPositiveButton("Añadir", (d, w) -> {
                    String team = e.getText().toString().trim();
                    if (Texts.norm(team).trim().length() < 3) {
                        Toast.makeText(activity, "Escribe al menos 3 letras", Toast.LENGTH_LONG).show();
                        return;
                    }
                    Set<String> on = target.get();
                    on.add(Follow.custom(team.length() > 60 ? team.substring(0, 60) : team).id);
                    target.set(on);
                    target.done();
                }).setNegativeButton("Cancelar", null).show();
    }
}
