package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Ventana para elegir el país de los canales y de la guía. */
final class CountryPicker {
    private CountryPicker() {}

    static void show(Activity activity, Store store, List<Channel> channels, Runnable chosen) {
        TreeMap<String, Integer> count = new TreeMap<>(Collator.getInstance(new Locale("es")));
        for (Channel c : channels) {
            Integer n = count.get(c.country);
            count.put(c.country, n == null ? 1 : n + 1);
        }
        List<String> names = new ArrayList<>(count.keySet());
        if (names.remove(Texts.OTHER)) names.add(Texts.OTHER);
        names.add(0, Store.ALL_COUNTRIES);
        String[] labels = new String[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = names.get(i) + " (" + (i == 0 ? channels.size() : count.get(names.get(i))) + ")";
        }
        new AlertDialog.Builder(activity).setTitle("País")
                .setSingleChoiceItems(labels, names.indexOf(store.country()), (d, i) -> {
                    store.setCountry(names.get(i));
                    d.dismiss();
                    chosen.run();
                }).show();
    }
}
