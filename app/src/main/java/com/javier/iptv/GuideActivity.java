package com.javier.iptv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Guía de todos los canales y de lo que se sigue. La tele y el móvil la pintan distinto. */
public class GuideActivity extends Activity {
    static final String[] TYPES = {"Todo", "Deportes", "Cine", "Series", "Noticias", "Infantil", "Documentales"};

    /** Momento elegido arriba: ahora, una hora de hoy o un día. */
    static final class Moment {
        final String label;
        final long time; // 0: ahora
        final boolean day;

        Moment(String label, long time, boolean day) {
            this.label = label;
            this.time = time;
            this.day = day;
        }

        long at() { return time == 0 ? System.currentTimeMillis() : time; }
    }

    interface Screen {
        List<Moment> moments();

        /** Lee en segundo plano lo elegido; lo que devuelve se ejecuta en la pantalla. */
        Runnable load(GuideDb db);

        void matches(List<Match> matches, List<Follow> quiet);

        void tab(boolean mine);

        void arrange(Configuration c);
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable minute = this::everyMinute;
    Store store;
    boolean mine;
    Moment moment = new Moment("Ahora", 0, false);
    String type = "", query = "";
    /** En "Lo que sigo", ver solo un equipo o torneo. */
    private String only = "";
    Set<String> bells = new HashSet<>();
    private Screen screen;
    private TextView message;
    private View progress;
    private boolean loading, again;
    private String error;
    private int asked; // descarta lecturas anteriores a la última elección

    @Override
    protected void attachBaseContext(Context base) { super.attachBaseContext(Look.wrap(base)); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.guide);
        store = new Store(this);
        message = findViewById(R.id.message);
        progress = findViewById(R.id.progress);
        remember();
        screen = findViewById(R.id.timeline) != null ? new GuideTv(this) : new GuideList(this);
        findViewById(R.id.tabAll).setOnClickListener(v -> tab(false));
        findViewById(R.id.tabMine).setOnClickListener(v -> tab(true));
        findViewById(R.id.country).setOnClickListener(v -> chooseCountry());
        findViewById(R.id.follow).setOnClickListener(v -> picker().show());
        showMoments();
        screen.arrange(getResources().getConfiguration());
        tab(getIntent().getBooleanExtra("mine", false));
        if (store.guideOld() || store.matchesTime() == 0 && !store.allFollows().isEmpty()) refresh(false);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("mine", false)) tab(true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        handler.postDelayed(minute, Times.MINUTE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacks(minute);
    }

    /** Las barras avanzan y los programas cambian con la pantalla abierta. */
    private void everyMinute() {
        if (mine || moment.time == 0) reload();
        handler.postDelayed(minute, Times.MINUTE);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        screen.arrange(c);
    }

    private void remember() {
        bells = new HashSet<>();
        for (Programme p : store.bells()) bells.add(p.key());
    }

    static void mark(LinearLayout row, View chosen) {
        for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).setActivated(row.getChildAt(i) == chosen);
    }

    void showMoments() {
        LinearLayout times = findViewById(R.id.times);
        times.removeAllViews();
        for (Moment m : screen.moments()) {
            TextView chip = Ui.chip(times, m.label, null);
            chip.setActivated(m.label.equals(moment.label));
            chip.setOnClickListener(v -> {
                if (m.time < 0) {
                    chooseDay(times, v);
                    return;
                }
                moment = m;
                mark(times, v);
                reload();
            });
        }
    }

    /** Días que alcanza la guía. */
    List<Moment> days() {
        List<Moment> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 1; i < 14; i++) {
            long t = Times.at(now, i, 20, 30);
            out.add(new Moment(i == 1 ? "Mañana" : Times.shortDay(t), t, true));
        }
        return out;
    }

    private void chooseDay(LinearLayout times, View chip) {
        List<Moment> days = days();
        String[] names = new String[days.size()];
        for (int i = 0; i < names.length; i++) names[i] = Times.day(days.get(i).time, System.currentTimeMillis());
        new AlertDialog.Builder(this).setTitle("¿Qué día?").setItems(names, (d, i) -> {
            moment = days.get(i);
            mark(times, i == 0 ? times.getChildAt(times.getChildCount() - 2) : chip);
            reload();
        }).show();
    }

    void tab(boolean mine) {
        this.mine = mine;
        findViewById(R.id.tabAll).setActivated(!mine);
        findViewById(R.id.tabMine).setActivated(mine);
        show(!mine, R.id.times, R.id.timesScroll, R.id.country, R.id.search);
        showTypes();
        show(mine, R.id.follow, R.id.refresh);
        show(mine && Alerts.supported(this), R.id.alerts);
        screen.tab(mine);
        reload();
    }

    void show(boolean on, int... ids) {
        for (int id : ids) {
            View v = findViewById(id);
            if (v != null) v.setVisibility(on ? View.VISIBLE : View.GONE);
        }
    }

    /** Fila de filtros: tipos de programa en la guía y, en lo que se sigue, cada equipo o torneo. */
    private void showTypes() {
        LinearLayout types = findViewById(R.id.types);
        boolean follows = mine && findViewById(R.id.timeline) == null; // en la tele la fila está en la parrilla
        List<String> names = new ArrayList<>(Arrays.asList(TYPES));
        if (follows) {
            names = new ArrayList<>(Arrays.asList("Todo"));
            for (Follow f : Follow.selected(store.allFollows())) names.add(f.name);
            if (!names.contains(only)) only = "";
        }
        if (mine && !follows) return;
        show(names.size() > 2, R.id.types, R.id.typesScroll);
        String chosen = follows ? only : type;
        types.removeAllViews();
        for (String t : names) {
            TextView chip = Ui.chip(types, t, v -> {
                if (follows) only = t.equals("Todo") ? "" : t;
                else type = t.equals("Todo") ? "" : t;
                mark(types, v);
                reload();
            });
            chip.setActivated(t.equals(chosen.isEmpty() ? "Todo" : chosen));
        }
    }

    /** Si un partido es de ese equipo o torneo, aunque se haya encontrado por otro. */
    private boolean about(Match m, List<Follow> follows, String name) {
        if (name.isEmpty() || m.follow.equals(name)) return true;
        for (Follow f : follows) if (f.name.equals(name)) return f.matches(m.title, "");
        return false;
    }

    /** Vuelve a pintar con lo que hay guardado. */
    void reload() {
        int turn = ++asked;
        if (mine) {
            List<Match> matches = new ArrayList<>(), all = store.matches();
            List<Follow> follows = Follow.selected(store.allFollows()), quiet = new ArrayList<>(follows);
            all.addAll(store.fixtures()); // detrás de lo que ya tiene canal
            for (Match m : all) {
                if (m.stop < System.currentTimeMillis()) continue;
                if (about(m, follows, only)) matches.add(m);
                // Un partido puede contar para varios: el torneo y los dos equipos
                for (Follow f : new ArrayList<>(quiet)) if (f.name.equals(m.follow) || f.matches(m.title, "")) quiet.remove(f);
            }
            if (!only.isEmpty()) quiet.clear();
            say(error != null ? error : !matches.isEmpty() ? "" : store.allFollows().isEmpty() ? "Pulsa Seguir y elige torneos o equipos"
                    : loading ? "Buscando en la guía…" : "Ningún partido de lo que sigues en los próximos días");
            screen.matches(matches, quiet);
            return;
        }
        boolean ready = store.guideReady();
        if (!ready) say(waiting());
        new Thread(() -> {
            GuideDb db = ready ? store.guide() : null; // la guardada es de otra lista u otro país
            Runnable shown = screen.load(db);
            runOnUiThread(() -> {
                if (turn == asked && !isDestroyed()) shown.run();
            });
        }).start();
    }

    /** Qué decir cuando no hay programas que enseñar. */
    String waiting() {
        return error != null ? error : loading ? "Descargando la guía de tus canales. La primera vez puede tardar un par de minutos"
                : !store.guideReady() ? "Todavía no hay guía" : "Nada en la guía con lo que has elegido";
    }

    void say(CharSequence text) {
        message.setText(text);
        message.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
        message.setOnClickListener(error == null ? null : v -> refresh(true));
    }

    /** Descarga la guía si ya tiene un día, o ahora mismo si se pide, y busca lo que se sigue. */
    void refresh(boolean now) {
        if (loading) {
            again = true; // cambió la selección durante la descarga
            return;
        }
        loading = true;
        again = false;
        error = null;
        progress.setVisibility(View.VISIBLE);
        reload();
        new Thread(() -> {
            String problem = null;
            try {
                store.refreshMatches(true, now);
                Alerts.check(getApplicationContext());
            } catch (Store.UserError e) {
                problem = e.getMessage();
            } catch (Exception e) {
                problem = "No se pudo descargar la guía (" + e.getClass().getSimpleName() + "). Pulsa para reintentar";
            } catch (OutOfMemoryError e) {
                problem = "La guía es demasiado grande para este dispositivo";
            }
            final String text = problem;
            runOnUiThread(() -> {
                loading = false;
                if (isDestroyed()) return;
                error = text;
                progress.setVisibility(View.GONE);
                reload();
                if (again) refresh(false);
            });
        }).start();
    }

    private void chooseCountry() {
        new Thread(() -> {
            List<Channel> all;
            try {
                all = store.cached();
            } catch (Exception e) {
                all = new ArrayList<>();
            }
            final List<Channel> channels = all;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                CountryPicker.show(this, store, channels, () -> {
                    ((TextView) findViewById(R.id.country)).setText(store.country());
                    refresh(false);
                });
            });
        }).start();
    }

    FollowPicker picker() {
        return new FollowPicker(this, new FollowPicker.Target() {
            @Override
            public Set<String> get() { return store.allFollows(); }

            @Override
            public void set(Set<String> on) { store.follow(on); }

            @Override
            public void done() {
                new Thread(() -> Server.pushFollows(store)).start(); // para los demás dispositivos de la lista
                if (!store.allFollows().isEmpty()) askPermission();
                Alerts.schedule(GuideActivity.this);
                showTypes();
                refresh(false);
            }
        });
    }

    private void askPermission() {
        if (Alerts.supported(this) && Build.VERSION.SDK_INT >= 33) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    /** Pone el canal; con subir y bajar canal se cambia entre las calidades y los demás que lo dan. */
    void watch(List<Channel> channels) {
        if (channels.isEmpty()) return;
        Store.playing = new ArrayList<>(channels);
        startActivity(new Intent(this, PlayerActivity.class).putExtra("index", 0));
    }

    void watch(Programme p) {
        List<Channel> all = store.guide().links(p.channel);
        for (String other : p.others) all.addAll(store.guide().links(other));
        watch(all);
    }

    void watch(Match m) {
        if (m.channels.isEmpty()) link(m);
        else watch(m.channels);
    }

    /** El canal que da el partido no se ha reconocido en la lista: se elige entre los que más se parecen y se recuerda. */
    private void link(Match m) {
        new Thread(() -> {
            List<Channel> near;
            try {
                near = Finder.suggest(m.where, store.mine(), 12);
            } catch (Exception e) {
                near = new ArrayList<>();
            }
            final List<Channel> options = near;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (options.isEmpty()) {
                    toast("Lo da " + m.where + " y en tu lista no hay ninguno que se le parezca");
                    return;
                }
                String[] names = new String[options.size()];
                for (int i = 0; i < names.length; i++) names[i] = options.get(i).name;
                new AlertDialog.Builder(this).setTitle("¿Cuál es " + m.where + " en tu lista?")
                        .setItems(names, (d, i) -> remember(m, options.get(i)))
                        .setNegativeButton("Ninguno", null).show();
            });
        }).start();
    }

    private void remember(Match m, Channel channel) {
        new Thread(() -> {
            String problem = null;
            try {
                store.choose(m.where, channel);
            } catch (Exception e) {
                problem = "No se pudo guardar";
            }
            final String text = problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                toast(text != null ? text : "Hecho. " + m.where + " será " + channel.name + " también en los próximos partidos");
                reload();
            });
        }).start();
    }

    /** Elegir a mano entre todos los que lo dan. */
    void choose(String title, List<Channel> channels) { choose(title, channels, null); }

    /** En un partido se puede además corregir el canal, si la guía se ha confundido. */
    void choose(String title, List<Channel> channels, Match wrong) {
        if (channels.isEmpty()) return;
        String[] names = new String[channels.size() + (wrong == null ? 0 : 1)];
        for (int i = 0; i < channels.size(); i++) names[i] = channels.get(i).name;
        if (wrong != null) names[channels.size()] = "No es ninguno: buscar " + wrong.where + " en mi lista";
        new AlertDialog.Builder(this).setTitle(title).setItems(names, (d, i) -> {
            if (i == channels.size()) {
                link(wrong);
                return;
            }
            Store.playing = new ArrayList<>(channels);
            startActivity(new Intent(this, PlayerActivity.class).putExtra("index", i));
        }).show();
    }

    void openMatch(Match m) {
        if (m.planned() && !m.games.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(m.title).setMessage(m.games).setPositiveButton("Cerrar", null).show();
        } else if (m.planned()) toast(m.rough ? "Falta que la liga ponga día y hora. Cuando la guía lo anuncie saldrá aquí con su canal"
                : "Cuando la guía lo anuncie saldrá aquí con su canal, y te avisaré");
        else if (m.start <= System.currentTimeMillis() || m.channels.isEmpty()) watch(m);
        else choose(m.title, m.channels, m);
    }

    /** Pone o quita la campana de un programa. */
    boolean bell(Programme p) {
        boolean on = store.toggleBell(p);
        remember();
        if (on) askPermission();
        Alerts.schedule(this);
        return on;
    }

    /** Cuándo avisan a este móvil de lo que sigue. */
    void alertHelp() { startActivity(ListAlertsActivity.self(this, store)); }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] result) {
        boolean ok = result.length > 0 && result[0] == 0;
        if (!ok && result.length > 0) toast("Sin permiso no podré avisarte. Actívalo en los ajustes de la app");
    }

    void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
