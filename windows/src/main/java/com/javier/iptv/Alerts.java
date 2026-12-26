package com.javier.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Los avisos, con las mismas reglas que en el móvil: los de la lista o los de este equipo, y los de la campana. */
final class Alerts {
    /** Con cuánta antelación avisa la campana. */
    static final long BELL = 15 * Times.MINUTE;

    interface Host {
        /** @param open canales que se ponen al pulsar el aviso; vacío, abre lo que se sigue. */
        void notify(String title, String text, List<Channel> open);
    }

    private final Store store;
    private final Host host;

    Alerts(Store store, Host host) {
        this.store = store;
        this.host = host;
    }

    private record Due(long start, String title, String place, List<Channel> open) {}

    /** Cada poco: envía lo que toque ahora. */
    void check(long now) {
        if (!store.approved()) return;
        List<Match> matches = store.matches();
        Set<String> sent = store.sent(), before = new LinkedHashSet<>(sent);
        for (String rule : new LinkedHashSet<>(List.of(store.alertTimes().split(",")))) {
            if (rule.isEmpty()) continue;
            if (rule.contains(":")) {
                summary(rule, matches, sent, now);
                continue;
            }
            long early = Integer.parseInt(rule) * Times.MINUTE;
            List<Due> due = new ArrayList<>();
            for (Match m : matches) {
                String key = m.start + "|" + rule + "|" + Texts.norm(m.title);
                long at = m.start - early;
                if (m.start <= now || at > now || sent.contains(key)) continue;
                if (early <= Times.HOUR || now - at <= 3 * Times.HOUR) { // un "24 horas antes" no vale a las 5
                    due.add(new Due(m.start, m.title, m.channels.isEmpty() ? m.where + " (no está en tu lista)" : m.place(), m.channels));
                    sent.add(key);
                }
            }
            send(due, now);
        }
        for (Programme p : store.bells()) {
            String key = p.start + "|bell|" + p.channel;
            if (p.start <= now || p.start - BELL > now || sent.contains(key)) continue;
            send(Collections.singletonList(new Due(p.start, p.title, p.where, store.guide().links(p.channel))), now);
            sent.add(key);
        }
        if (!sent.equals(before)) store.setSent(sent);
    }

    /** Resumen del día a una hora fija; si el equipo estaba apagado a esa hora, al encenderlo. */
    private void summary(String rule, List<Match> matches, Set<String> sent, long now) {
        long today = Times.at(now, 0, Integer.parseInt(rule.substring(0, 2)), Integer.parseInt(rule.substring(3)));
        String key = today + "|" + rule;
        if (now < today || sent.contains(key)) return;
        StringBuilder text = new StringBuilder();
        int n = 0;
        for (Match m : matches) {
            if (m.start > now && Times.sameDay(m.start, now)) text.append(n++ == 0 ? "" : "\n").append(Times.hour(m.start)).append(" · ").append(m.title);
        }
        if (n == 0) return;
        host.notify(n == 1 ? "Hoy: 1 partido" : "Hoy: " + n + " partidos", text.toString(), List.of());
        sent.add(key);
    }

    /** Uno por partido, o uno solo si coinciden varios. */
    private void send(List<Due> due, long now) {
        if (due.size() > 2) {
            StringBuilder text = new StringBuilder();
            for (Due d : due) text.append(text.length() == 0 ? "" : "\n").append(Times.hour(d.start)).append(" · ").append(d.title);
            host.notify(due.size() + " partidos · " + Times.soon(due.get(0).start, now), text.toString(), List.of());
            return;
        }
        for (Due d : due) host.notify(d.title, Times.soon(d.start, now) + " · " + d.place, d.open);
    }

    /** En el equipo del administrador: dispositivos nuevos sin aprobar, uno por línea, que no se hubieran visto ya. */
    static synchronized String newDevices(Store store, JSONObject state) {
        JSONArray devices = state.optJSONArray("devices");
        Set<String> known = store.knownDevices(), pending = new LinkedHashSet<>();
        StringBuilder fresh = new StringBuilder();
        for (int i = 0; devices != null && i < devices.length(); i++) {
            JSONObject d = devices.optJSONObject(i);
            if (!d.optString("status").equals("pending")) continue;
            pending.add(d.optString("id"));
            if (!known.contains(d.optString("id"))) {
                fresh.append(fresh.length() == 0 ? "" : "\n").append(d.optString("name")).append(" · código ").append(d.optString("code"));
            }
        }
        store.setKnownDevices(pending);
        return fresh.toString();
    }
}
