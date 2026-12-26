package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ListView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Ventana para elegir un país: arriba España y todos, y debajo los continentes, que se despliegan al pulsarlos. */
final class CountryPicker {
    interface Pick { void country(String name); }

    private static final char CONTINENT = '\u0001';

    private final String current;
    private final int total;
    private final TreeMap<String, Integer> count = new TreeMap<>(Collator.getInstance(new Locale("es")));
    private final List<String> items = new ArrayList<>();
    private String open;

    private CountryPicker(String current, List<Channel> channels) {
        this.current = current;
        total = channels.size();
        for (Channel c : channels) count.put(c.country, count.containsKey(c.country) ? count.get(c.country) + 1 : 1);
        open = current.equals(Store.HOME) || !count.containsKey(current) ? "" : Texts.continent(current);
    }

    /** El de los canales y la guía: queda guardado. */
    static void show(Activity activity, Store store, List<Channel> channels, Runnable chosen) {
        show(activity, "País", store.country(), channels, name -> {
            store.setCountry(name);
            chosen.run();
        });
    }

    static void show(Activity activity, String title, String current, List<Channel> channels, Pick pick) {
        CountryPicker p = new CountryPicker(current, channels);
        Rows<String> rows = new Rows<>(activity, p::fill);
        p.list();
        rows.set(p.items);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title).setAdapter(rows, null).show();
        ListView view = dialog.getListView();
        view.setSelection(Math.max(0, p.items.indexOf(current)));
        view.setOnItemClickListener((l, v, i, id) -> {
            String name = p.items.get(i);
            if (name.charAt(0) != CONTINENT) {
                dialog.dismiss();
                pick.country(name);
                return;
            }
            p.open = p.open.equals(name.substring(1)) ? "" : name.substring(1);
            p.list();
            rows.notifyDataSetChanged();
            view.setSelection(p.items.indexOf(name));
        });
    }

    private void list() {
        items.clear();
        if (count.containsKey(Store.HOME)) items.add(Store.HOME);
        items.add(Store.ALL_COUNTRIES);
        for (String continent : Texts.CONTINENTS) {
            List<String> mine = countries(continent);
            if (mine.isEmpty()) continue;
            items.add(CONTINENT + continent);
            if (open.equals(continent)) items.addAll(mine);
        }
    }

    /** Los de un continente que están en la lista, por orden alfabético; lo que no se sabe de dónde es, al final. */
    private List<String> countries(String continent) {
        List<String> mine = new ArrayList<>();
        for (String c : count.keySet()) if (Texts.continent(c).equals(continent)) mine.add(c);
        if (mine.remove(Texts.OTHER)) mine.add(Texts.OTHER);
        return mine;
    }

    private void fill(String name, Rows.Row r) {
        if (name.charAt(0) == CONTINENT) {
            String continent = name.substring(1);
            List<String> mine = countries(continent);
            int n = 0;
            for (String c : mine) n += count.get(c);
            r.title = continent;
            r.header = true;
            r.detail = (continent.equals("Varios") ? "" : mine.size() == 1 ? "1 país · " : mine.size() + " países · ") + channels(n);
            r.badge = open.equals(continent) ? "▲" : "▼";
            return;
        }
        r.title = name;
        r.detail = channels(name.equals(Store.ALL_COUNTRIES) ? total : count.get(name));
        // España también sale en su continente: con sangría solo ahí
        r.child = !name.equals(Store.ALL_COUNTRIES) && !name.equals(Store.HOME);
        r.active = name.equals(current);
    }

    static String channels(int n) { return n == 1 ? "1 canal" : String.format(new Locale("es"), "%,d canales", n); }
}
