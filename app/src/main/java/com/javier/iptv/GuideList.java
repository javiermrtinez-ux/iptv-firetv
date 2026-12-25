package com.javier.iptv;

import android.content.Context;
import android.content.res.Configuration;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Guía en el móvil: tarjetas con lo de ahora, y lista por horas para otros días. */
final class GuideList extends BaseAdapter implements GuideActivity.Screen {
    /** Título de un bloque; en verde, lo que se está emitiendo. */
    private static final class Head {
        final String text;
        final boolean now;

        Head(String text, boolean now) {
            this.text = text;
            this.now = now;
        }
    }

    private static final int HEAD = 0, NOW = 1, LATER = 2, GAME = 3, QUIET = 4;

    private final GuideActivity a;
    private final ListView list;
    private final EditText query;
    private List<Object> rows = new ArrayList<>();
    private boolean cards; // tarjetas sueltas, o una sola con líneas
    private boolean results; // de una búsqueda
    private String shown = ""; // para no perder la posición al refrescar

    GuideList(GuideActivity a) {
        this.a = a;
        list = a.findViewById(R.id.list);
        list.setAdapter(this);
        list.setOnItemClickListener((p, v, i, id) -> open(rows.get(i)));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            Object item = rows.get(i);
            if (item instanceof Programme) a.choose(((Programme) item).title, a.store.guide().links(((Programme) item).channel));
            else if (item instanceof Match && !((Match) item).planned()) a.choose(((Match) item).title, ((Match) item).channels, (Match) item);
            return true;
        });
        query = a.findViewById(R.id.query);
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int x, int b, int c) {}
            @Override public void afterTextChanged(Editable e) {
                a.query = e.toString().trim();
                a.reload();
            }
        });
        a.findViewById(R.id.search).setOnClickListener(v -> search(query.getVisibility() != View.VISIBLE));
        a.findViewById(R.id.alerts).setOnClickListener(v -> a.alertHelp());
        ((TextView) a.findViewById(R.id.country)).setText(a.store.country());
    }

    private void search(boolean on) {
        query.setVisibility(on ? View.VISIBLE : View.GONE);
        a.show(!on, R.id.timesScroll);
        ((TextView) a.findViewById(R.id.search)).setText(on ? "Cerrar" : "Buscar");
        InputMethodManager keys = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (on) {
            query.requestFocus();
            keys.showSoftInput(query, 0);
        } else {
            keys.hideSoftInputFromWindow(query.getWindowToken(), 0);
            query.setText("");
        }
    }

    @Override
    public List<GuideActivity.Moment> moments() {
        List<GuideActivity.Moment> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        out.add(new GuideActivity.Moment("Ahora", 0, false));
        for (int hour : new int[] {20, 22}) {
            long t = Times.at(now, 0, hour, 0);
            if (t > now) out.add(new GuideActivity.Moment(Times.hour(t), t, false));
        }
        out.addAll(a.days());
        return out;
    }

    @Override
    public Runnable load(GuideDb db) {
        GuideActivity.Moment m = a.moment;
        String type = a.type, text = a.query;
        long now = System.currentTimeMillis();
        List<Object> found = new ArrayList<>();
        boolean loose = text.isEmpty() && !m.day;
        String heading = "";
        int place = 0;
        if (db != null && loose) {
            found.addAll(db.at(m.at(), type, ""));
        } else if (db != null && m.day && text.isEmpty()) {
            long day = Times.at(m.time, 0, 6, 0); // el día de la tele acaba de madrugada
            List<Programme> all = together(db.between(day, Times.at(m.time, 1, 6, 0), type, ""));
            while (place < all.size() && all.get(place).start < m.time) place++;
            if (place == all.size()) place = 0;
            found.addAll(all);
            heading = Times.day(m.time, now);
        } else if (db != null) {
            found.addAll(db.at(now, type, text));
            if (!found.isEmpty()) found.add(0, new Head("Ahora", true));
            String day = "";
            for (Programme p : together(db.between(now, now + 14 * 24 * Times.HOUR, type, text))) {
                if (!Times.day(p.start, now).equals(day)) found.add(new Head(day = Times.day(p.start, now), false));
                found.add(p);
                if (found.size() > 400) break;
            }
        }
        String title = heading, key = m.label + type + text;
        int first = place;
        return () -> {
            a.say(found.isEmpty() ? a.waiting() : title);
            set(found, loose || !text.isEmpty(), !text.isEmpty());
            if (!key.equals(shown)) list.post(() -> list.setSelectionFromTop(first, 0)); // después de colocar las filas nuevas
            shown = key;
        };
    }

    /** Lo mismo a la misma hora en varios canales, en una sola fila. */
    private static List<Programme> together(List<Programme> all) {
        Map<String, Programme> seen = new HashMap<>();
        List<Programme> out = new ArrayList<>();
        for (Programme p : all) {
            Programme same = seen.get(p.start + p.title);
            if (same != null) {
                same.others.add(p.channel);
                continue;
            }
            seen.put(p.start + p.title, p);
            out.add(p);
        }
        return out;
    }

    private void set(List<Object> rows, boolean cards, boolean results) {
        this.rows = rows;
        this.results = results;
        this.cards = cards;
        list.setBackgroundResource(cards || rows.isEmpty() ? 0 : R.drawable.card);
        list.setDivider(cards ? null : a.getDrawable(R.drawable.divider));
        list.setDividerHeight(cards ? 0 : 1);
        notifyDataSetChanged();
    }

    @Override
    public void matches(List<Match> matches, List<Follow> quiet) {
        List<Object> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        String day = "";
        for (Match m : matches) {
            boolean live = m.start <= now && !m.planned();
            String name = m.planned() ? "Más adelante, según el calendario" : live ? "Ahora" : Times.day(m.start, now);
            if (!name.equals(day)) out.add(new Head(day = name, live));
            out.add(m);
        }
        if (!quiet.isEmpty()) out.add(new Head("Sin partidos en la guía por ahora", false));
        out.addAll(quiet);
        set(out, true, false);
        if (!shown.equals("mine")) list.setSelection(0);
        shown = "mine";
    }

    @Override
    public void tab(boolean mine) {
        boolean searching = query.getVisibility() == View.VISIBLE;
        if (mine && searching) search(false);
        a.show(!mine, R.id.timesScroll);
        shown = "";
    }

    /** En horizontal, los botones van a la izquierda para que quepa la lista. */
    @Override
    public void arrange(Configuration c) {
        boolean wide = c.orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout root = a.findViewById(R.id.root);
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout.LayoutParams left = (LinearLayout.LayoutParams) a.findViewById(R.id.controls).getLayoutParams();
        left.width = wide ? Ui.dp(a, 330) : LinearLayout.LayoutParams.MATCH_PARENT;
        LinearLayout.LayoutParams right = (LinearLayout.LayoutParams) a.findViewById(R.id.content).getLayoutParams();
        right.width = wide ? 0 : LinearLayout.LayoutParams.MATCH_PARENT;
        right.height = wide ? LinearLayout.LayoutParams.MATCH_PARENT : 0;
        right.leftMargin = wide ? Ui.dp(a, 16) : 0;
        right.topMargin = wide ? 0 : Ui.dp(a, 14);
        root.requestLayout();
    }

    private void open(Object item) {
        if (item instanceof Match) a.openMatch((Match) item);
        else if (item instanceof Follow) a.picker().items(((Follow) item).sport);
        else if (item instanceof Programme) act((Programme) item);
    }

    /** Lo que se emite se ve; de lo demás se avisa. */
    private void act(Programme p) {
        if (p.start <= System.currentTimeMillis()) {
            a.watch(p);
            return;
        }
        a.bell(p);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return rows.size(); }

    @Override public Object getItem(int i) { return rows.get(i); }

    @Override public long getItemId(int i) { return i; }

    @Override public int getViewTypeCount() { return 5; }

    @Override
    public int getItemViewType(int i) {
        Object item = rows.get(i);
        if (item instanceof Head) return HEAD;
        if (item instanceof Match) return GAME;
        if (item instanceof Follow) return QUIET;
        // Al buscar, lo que ya se emite sale como tarjeta y lo demás por horas
        return cards && (!results || ((Programme) item).start <= System.currentTimeMillis()) ? NOW : LATER;
    }

    @Override public boolean isEnabled(int i) { return !(rows.get(i) instanceof Head); }

    @Override public boolean areAllItemsEnabled() { return false; }

    @Override
    public View getView(int i, View old, ViewGroup parent) {
        int kind = getItemViewType(i);
        int[] layouts = {R.layout.row_head, R.layout.row_now, R.layout.row_later, R.layout.row_game, R.layout.row};
        View v = old != null ? old : a.getLayoutInflater().inflate(layouts[kind], parent, false);
        long now = System.currentTimeMillis();
        if (kind == HEAD) {
            Head h = (Head) rows.get(i);
            ((TextView) v).setText(h.text);
            ((TextView) v).setTextColor(Ui.color(a, h.now ? R.color.ok : R.color.muted));
        } else if (kind == NOW) {
            now(v, (Programme) rows.get(i), now);
        } else if (kind == LATER) {
            later(v, (Programme) rows.get(i));
        } else if (kind == GAME) {
            game(v, (Match) rows.get(i), now);
        } else {
            Follow f = (Follow) rows.get(i);
            android.graphics.Bitmap logo = Logos.follow(a, f.name);
            Ui.text(v, R.id.tile, logo == null ? Rows.initials(f.name) : "");
            Ui.logo(v, R.id.logo, logo);
            Ui.text(v, R.id.title, f.name);
            Ui.text(v, R.id.detail, "");
            Ui.text(v, R.id.badge, "");
        }
        return v;
    }

    private void now(View v, Programme p, long now) {
        Ui.text(v, R.id.where, Ui.line(a, p.where, Times.span(p.start, p.stop)));
        Ui.text(v, R.id.title, p.title);
        Ui.text(v, R.id.next, p.next.isEmpty() ? "" : Times.hour(p.nextStart) + " · " + p.next);
        boolean live = p.start <= now, on = a.bells.contains(p.key());
        progress(v.findViewById(R.id.bar), p.start, p.stop, now);
        Button b = v.findViewById(R.id.watch);
        b.setText(live ? "Ver ahora" : on ? "Te aviso" : "Avísame");
        b.setBackgroundResource(live || on ? R.drawable.btn_primary : R.drawable.btn);
        b.setTextColor(Ui.color(a, live || on ? R.color.on_fg : R.color.fg));
        Ui.icon(b, live ? R.drawable.ic_watch : on ? R.drawable.ic_bell_on : R.drawable.ic_bell, live || on ? R.color.on_fg : R.color.fg);
        b.setOnClickListener(x -> act(p));
    }

    private void later(View v, Programme p) {
        boolean on = a.bells.contains(p.key());
        Ui.text(v, R.id.hour, Times.hour(p.start));
        Ui.text(v, R.id.until, "a " + Times.hour(p.stop));
        Ui.text(v, R.id.title, p.title);
        Ui.text(v, R.id.where, Ui.line(a, p.place(), p.type));
        Ui.text(v, R.id.told, on ? "Te avisaré 15 min antes" : "");
        ImageButton b = v.findViewById(R.id.bell);
        b.setActivated(on);
        b.setImageResource(on ? R.drawable.ic_bell_on : R.drawable.ic_bell);
        b.setColorFilter(Ui.color(a, on ? R.color.on_fg : R.color.fg));
        b.setContentDescription(on ? "Quitar el aviso" : "Avísame");
        b.setOnClickListener(x -> act(p));
        v.setBackgroundResource(cards ? R.drawable.card : 0);
    }

    private void game(View v, Match m, long now) {
        boolean live = m.start <= now && !m.planned();
        String[] teams = Teams.split(m.title);
        String cup = teams == null ? "" : teams[0];
        if (!m.games.isEmpty()) Ui.text(v, R.id.where, Ui.line(a, m.note, "toca para verlos"));
        else if (m.planned()) Ui.text(v, R.id.where, Ui.line(a, m.note, (cup.isEmpty() ? "" : cup + " · ") + "canal por confirmar"));
        else Ui.text(v, R.id.where, Ui.line(a, m.channels.isEmpty() ? m.where + " · toca para buscarlo en tu lista" : m.place(),
                Times.span(m.start, m.stop) + (cup.isEmpty() ? "" : " · " + cup)));
        teams(a, v, m, teams);
        v.findViewById(R.id.card).setBackgroundResource(live ? R.drawable.card_now : R.drawable.card);
        progress(v.findViewById(R.id.bar), m.start, m.stop, now);
        Button b = v.findViewById(R.id.watch);
        b.setVisibility(live && !m.channels.isEmpty() ? View.VISIBLE : View.GONE);
        b.setText("Ver ahora");
        Ui.icon(b, R.drawable.ic_watch, R.color.on_fg);
        b.setOnClickListener(x -> a.watch(m));
        v.findViewById(R.id.when).setVisibility(live ? View.GONE : View.VISIBLE);
        Ui.text(v, R.id.hour, m.rough ? Times.date(m.start).substring(4) : Times.hour(m.start));
        Ui.text(v, R.id.until, m.rough ? "Día por confirmar" : m.planned() ? Times.date(m.start)
                : Times.sameDay(m.start, now) ? "En " + Times.length(m.start - now) : "");
    }

    /** Los dos equipos con su escudo, o el nombre de la carrera. */
    static void teams(Context c, View v, Match m, String[] teams) {
        Ui.text(v, R.id.title, teams == null ? m.title : teams[1]);
        Ui.logo(v, R.id.logo, teams == null ? Logos.follow(c, m.follow) : Logos.team(c, teams[1]));
        ((TextView) v.findViewById(R.id.title)).setMaxLines(teams == null ? 2 : 1);
        v.findViewById(R.id.second).setVisibility(teams == null ? View.GONE : View.VISIBLE);
        if (teams == null) return;
        Ui.text(v, R.id.title2, teams[2]);
        Ui.logo(v, R.id.logo2, Logos.team(c, teams[2]));
    }

    static void progress(ProgressBar bar, long start, long stop, long now) {
        bar.setVisibility(start <= now && stop > now ? View.VISIBLE : View.GONE);
        bar.setProgress((int) (1000 * (now - start) / Math.max(1, stop - start)));
    }
}
