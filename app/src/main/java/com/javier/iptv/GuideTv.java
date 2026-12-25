package com.javier.iptv;

import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Guía en la tele: parrilla por horas que se recorre con el mando, y tarjetas con lo que se sigue. */
final class GuideTv extends BaseAdapter implements GuideActivity.Screen {
    private static final long LOADED = 12 * Times.HOUR;

    private final GuideActivity a;
    private final TimelineView timeline;
    private final GridView grid;
    private final Button infoButton, heroButton;
    private List<Match> next = new ArrayList<>();
    private String shown = "";

    GuideTv(GuideActivity a) {
        this.a = a;
        timeline = a.findViewById(R.id.timeline);
        infoButton = a.findViewById(R.id.infoButton);
        heroButton = a.findViewById(R.id.heroButton);
        timeline.listener = new TimelineView.Listener() {
            @Override
            public void focused(Programme p, boolean active) { info(p, active); }

            @Override
            public void pressed(Programme p) {
                if (p.start <= System.currentTimeMillis()) a.watch(p);
                else a.bell(p);
                timeline.bells = a.bells;
                timeline.invalidate();
                info(p, true);
            }
        };
        infoButton.setOnClickListener(v -> {
            if (timeline.selected() != null) timeline.listener.pressed(timeline.selected());
        });
        grid = a.findViewById(R.id.grid);
        grid.setAdapter(this);
        grid.setOnItemClickListener((p, v, i, id) -> a.openMatch(next.get(i)));
        a.findViewById(R.id.refresh).setOnClickListener(v -> a.refresh(true));
        ((TextView) a.findViewById(R.id.country)).setText(a.store.country());
        info(null, false);
    }

    @Override
    public List<GuideActivity.Moment> moments() {
        List<GuideActivity.Moment> out = new ArrayList<>();
        long now = System.currentTimeMillis(), night = Times.at(now, 0, 22, 0);
        out.add(new GuideActivity.Moment("Ahora", 0, false));
        if (night > now) out.add(new GuideActivity.Moment("22:00", night, false));
        out.add(a.days().get(0));
        out.add(new GuideActivity.Moment("Elegir día", -1, true));
        return out;
    }

    @Override
    public Runnable load(GuideDb db) {
        GuideActivity.Moment m = a.moment;
        String type = a.type, key = m.at() / Times.HOUR + m.label + m.time + type;
        long from = m.at() - m.at() % (30 * Times.MINUTE);
        List<TimelineView.Line> lines = new ArrayList<>();
        if (db != null) {
            TimelineView.Line line = null;
            for (Programme p : db.grid(from, from + LOADED)) {
                if (line == null || !line.channel.equals(p.channel)) lines.add(line = new TimelineView.Line(p.channel, p.where));
                line.programmes.add(p);
                // Con un filtro, solo los canales que dan algo de eso pronto
                line.fits |= type.isEmpty() || p.type.equals(type) && p.start < from + 3 * Times.HOUR;
            }
            for (int i = lines.size() - 1; i >= 0; i--) if (!lines.get(i).fits) lines.remove(i);
        }
        return () -> {
            a.say(lines.isEmpty() ? a.waiting() : "");
            timeline.bells = a.bells;
            timeline.show(lines, from, from + LOADED, m.at(), type, key.equals(shown));
            shown = key;
            View focused = a.getCurrentFocus();
            if (!lines.isEmpty() && (focused == null || focused.getId() == R.id.tabAll)) timeline.requestFocus();
        };
    }

    private void info(Programme p, boolean active) {
        View v = a.findViewById(R.id.info);
        v.setVisibility(p == null ? View.INVISIBLE : View.VISIBLE);
        if (p == null) return;
        long now = System.currentTimeMillis();
        boolean live = p.start <= now && p.stop > now, on = a.bells.contains(p.key());
        String day = Times.sameDay(p.start, now) ? "" : Times.day(p.start, now) + ", ";
        Ui.text(v, R.id.infoWhere, Ui.line(a, p.where, day + Times.span(p.start, p.stop)
                + (live ? " · quedan " + Times.length(p.stop - now) : "") + (p.type.isEmpty() ? "" : " · " + p.type)));
        Ui.text(v, R.id.infoTitle, p.title);
        GuideList.progress(v.findViewById(R.id.infoBar), p.start, p.stop, now);
        Ui.text(v, R.id.infoNote, live || p.stop <= now ? "" : on ? "Te avisaré 15 min antes si tienes la app abierta" : "Se avisa en pantalla si estás viendo la app");
        infoButton.setVisibility(p.stop <= now ? View.INVISIBLE : View.VISIBLE);
        infoButton.setText(live ? "Ver ahora" : on ? "Quitar aviso" : "Avísame");
        Ui.icon(infoButton, live ? R.drawable.ic_watch : on ? R.drawable.ic_bell_on : R.drawable.ic_bell, R.color.on_fg);
        infoButton.setActivated(active);
    }

    @Override
    public void matches(List<Match> matches, List<Follow> quiet) {
        long now = System.currentTimeMillis();
        next = new ArrayList<>(matches);
        View hero = a.findViewById(R.id.hero);
        hero.setVisibility(matches.isEmpty() ? View.GONE : View.VISIBLE);
        if (!matches.isEmpty()) hero(hero, next.remove(0), now);
        StringBuilder names = new StringBuilder();
        for (Follow f : quiet) names.append(names.length() == 0 ? "Sin partidos por ahora: " : ", ").append(f.name);
        Ui.text(a.findViewById(R.id.minePage), R.id.heading, !next.isEmpty() ? "Próximos partidos" : names);
        notifyDataSetChanged();
        View focused = a.getCurrentFocus();
        if (focused == null || focused.getId() == R.id.tabMine) (!matches.isEmpty() ? heroButton.isShown() ? heroButton : grid : a.findViewById(R.id.follow)).requestFocus();
    }

    /** El que se está jugando o, si no, el primero que viene. */
    private void hero(View v, Match m, long now) {
        boolean live = m.start <= now && !m.planned();
        String[] teams = Teams.split(m.title);
        String cup = teams == null || teams[0].isEmpty() ? "" : " · " + teams[0];
        if (m.planned()) Ui.text(v, R.id.heroWhere, Ui.line(a, m.note, (m.rough ? "Hacia el " + Times.date(m.start).toLowerCase(java.util.Locale.ROOT)
                + ", día por confirmar" : Times.date(m.start) + " a las " + Times.hour(m.start)) + cup + " · canal por confirmar"));
        else Ui.text(v, R.id.heroWhere, Ui.line(a, Alerts.channels(m), (live ? "" : Times.day(m.start, now) + ", ") + Times.span(m.start, m.stop)
                + (live ? " · quedan " + Times.length(m.stop - now) : " · empieza en " + Times.length(m.start - now)) + cup));
        Ui.text(v, R.id.heroTitle, teams == null ? m.title : teams[1]);
        Ui.text(v, R.id.heroTitle2, teams == null ? "" : teams[2]);
        Ui.logo(v, R.id.heroLogo, teams == null ? Logos.follow(a, m.follow) : Logos.team(a, teams[1]));
        Ui.logo(v, R.id.heroLogo2, teams == null ? null : Logos.team(a, teams[2]));
        GuideList.progress(v.findViewById(R.id.heroBar), m.start, m.stop, now);
        heroButton.setVisibility(m.planned() ? View.GONE : View.VISIBLE);
        heroButton.setText(m.channels.isEmpty() ? "Buscar el canal" : live ? "Ver ahora" : "Ver canal");
        Ui.icon(heroButton, R.drawable.ic_watch, R.color.on_fg);
        heroButton.setOnClickListener(x -> a.watch(m));
    }

    @Override
    public void tab(boolean mine) {
        a.show(!mine, R.id.allPage);
        a.show(mine, R.id.minePage);
    }

    @Override public void arrange(Configuration c) {}

    @Override public int getCount() { return next.size(); }

    @Override public Object getItem(int i) { return next.get(i); }

    @Override public long getItemId(int i) { return i; }

    @Override
    public View getView(int i, View old, ViewGroup parent) {
        View v = old != null ? old : a.getLayoutInflater().inflate(R.layout.card_game, parent, false);
        Match m = next.get(i);
        long now = System.currentTimeMillis();
        String[] teams = Teams.split(m.title);
        boolean today = Times.sameDay(m.start, now);
        Ui.text(v, R.id.day, m.planned() ? m.note + (m.rough ? " · día por confirmar" : "") : m.start <= now ? "Ahora"
                : today ? "Hoy, en " + Times.length(m.start - now) : Times.day(m.start, now));
        String big = m.rough ? Times.date(m.start).substring(4) : Times.hour(m.start);
        android.text.SpannableStringBuilder hour = new android.text.SpannableStringBuilder(big)
                .append(m.rough ? "" : m.planned() ? "  " + Times.date(m.start) : " a " + Times.hour(m.stop));
        hour.setSpan(new android.text.style.RelativeSizeSpan(0.52f), big.length(), hour.length(), 0);
        hour.setSpan(new android.text.style.ForegroundColorSpan(Ui.color(a, R.color.muted)), big.length(), hour.length(), 0);
        Ui.text(v, R.id.hour, hour);
        GuideList.teams(a, v, m, teams);
        Ui.text(v, R.id.where, !m.games.isEmpty() ? "Pulsa para ver los partidos" : m.planned() ? "Canal por confirmar" : Alerts.channels(m));
        Ui.text(v, R.id.cup, teams == null || teams[0].isEmpty() ? m.follow : teams[0]);
        return v;
    }
}
