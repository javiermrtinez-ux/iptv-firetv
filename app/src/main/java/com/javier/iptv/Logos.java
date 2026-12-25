package com.javier.iptv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Escudos incluidos en la app por herramientas/logos.py. Si falta alguno, no pasa nada. */
final class Logos {
    private static final Map<String, String> LEAGUES = new HashMap<>();
    private static final Map<String, Bitmap> CACHE = new HashMap<>();
    private static Teams teams;

    private Logos() {}

    static Bitmap team(Context c, String name) {
        load(c);
        return image(c, teams.find(name));
    }

    /** Escudo de lo que se sigue: competición o equipo. */
    static Bitmap follow(Context c, String name) {
        load(c);
        String file = LEAGUES.get(name);
        return image(c, file != null ? file : teams.find(name));
    }

    static int sport(String sport) {
        return sport.startsWith("Fútbol") ? R.drawable.sport_soccer : sport.equals("Baloncesto") ? R.drawable.sport_basketball
                : sport.equals("Motor") ? R.drawable.sport_motorsports : sport.equals("Tenis") ? R.drawable.sport_tennis
                : R.drawable.sport_team;
    }

    private static synchronized void load(Context c) {
        if (teams != null) return;
        Teams t = new Teams();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                c.getAssets().open("logos/indice.tsv"), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = line.split("\t");
                if (f.length < 3) continue;
                for (String name : f[2].split("\\|")) {
                    if (f[0].equals("liga")) LEAGUES.put(name, f[1]);
                    else t.add(name, f[1]);
                }
            }
        } catch (IOException e) {
            // Compilación sin escudos: se ve igual que antes
        }
        teams = t;
    }

    private static synchronized Bitmap image(Context c, String file) {
        if (file == null) return null;
        if (CACHE.containsKey(file)) return CACHE.get(file);
        Bitmap b = null;
        try (InputStream in = c.getAssets().open("logos/" + file)) {
            b = BitmapFactory.decodeStream(in);
        } catch (IOException e) {
            // Sin escudo
        }
        CACHE.put(file, b);
        return b;
    }
}
