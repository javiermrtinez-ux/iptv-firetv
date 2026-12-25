package com.javier.iptv;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reconoce país y tipo de contenido a partir de los nombres que pone el proveedor. */
public final class Texts {
    public static final String OTHER = "Otros";
    private static final Map<String, String> CODES = new HashMap<>();
    private static final Map<String, String> WORDS = new HashMap<>();
    // "ES | Deportes", "|ES| Cine", "[ES] ...", "ES: La 1", "ES - ...", "ES▎..."
    private static final Pattern CODE =
            Pattern.compile("^[^\\p{L}\\p{N}]*([A-Z]{2,3})\\s*[^\\p{L}\\p{N}\\s&+.'].*|^[^\\p{L}\\p{N}]*(ES|UK|FR|IT|PT|US) .*");

    static {
        String[][] all = {
            {"España", "ES ESP SPA", "espana spain spanish"},
            {"Reino Unido", "UK GB ENG", "united kingdom,reino unido,england"},
            {"Francia", "FR FRA", "francia france french"},
            {"Alemania", "DE GER DEU", "alemania germany deutschland"},
            {"Italia", "IT ITA", "italia italy"},
            {"Portugal", "PT POR PRT", "portugal"},
            {"Países Bajos", "NL NLD", "netherlands holland holanda"},
            {"Bélgica", "BE BEL", "belgium belgica belgique"},
            {"Suiza", "CH SUI", "switzerland suiza"},
            {"Austria", "AT AUT", "austria"},
            {"Polonia", "PL POL", "poland polonia polska"},
            {"Rumanía", "RO ROU ROM", "romania rumania"},
            {"Turquía", "TR TUR", "turkey turquia turkiye"},
            {"Grecia", "GR GRE", "greece grecia"},
            {"Suecia", "SE SWE", "sweden suecia"},
            {"Noruega", "NO NOR", "norway noruega"},
            {"Dinamarca", "DK DEN", "denmark dinamarca"},
            {"Finlandia", "FI FIN", "finland finlandia"},
            {"Estados Unidos", "US USA", "united states,estados unidos"},
            {"Canadá", "CA CAN", "canada"},
            {"México", "MX MEX", "mexico"},
            {"Argentina", "ARG", "argentina"},
            {"Colombia", "CO COL", "colombia"},
            {"Chile", "CL CHL", "chile"},
            {"Perú", "PE PER", "peru"},
            {"Brasil", "BR BRA", "brasil brazil"},
            {"Latinoamérica", "LAT LATAM", "latino latinoamerica latam"},
            {"Árabe", "AR ARA", "arabic arabe arab"},
            {"Marruecos", "MA MAR", "morocco marruecos maroc"},
        };
        for (String[] c : all) {
            for (String code : c[1].split(" ")) CODES.put(code, c[0]);
            for (String w : c[2].split(c[2].contains(",") ? "," : " ")) WORDS.put(w, c[0]);
        }
    }

    private Texts() {}

    /** Minúsculas, sin acentos ni signos, con un espacio a cada lado para buscar palabras enteras. */
    public static String norm(String s) {
        String t = Normalizer.normalize(s, Normalizer.Form.NFD).toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(" ");
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) continue;
            if (Character.isLetterOrDigit(c)) b.append(c);
            else if (b.charAt(b.length() - 1) != ' ') b.append(' ');
        }
        if (b.charAt(b.length() - 1) != ' ') b.append(' ');
        return b.toString();
    }

    static String country(String text) {
        Matcher m = CODE.matcher(text);
        if (m.matches()) {
            String code = m.group(1) != null ? m.group(1) : m.group(2);
            if (CODES.containsKey(code)) return CODES.get(code);
        }
        String n = norm(text);
        for (Map.Entry<String, String> e : WORDS.entrySet()) {
            if (n.contains(" " + e.getKey() + " ")) return e.getValue();
        }
        return OTHER;
    }

    /** Orden de los grupos: deportes, generales, cine, noticias, infantil, documentales, música y resto. */
    public static int category(String group) {
        String n = norm(group);
        String[] kinds = {
            "deporte sport futbol football soccer dazn liga champions nba formula motogp ppv evento",
            "general tdt nacional autonomic entreten entertain",
            "cine movie film pelicula cinema serie",
            "noticia news informa",
            "infantil kids nino child",
            "document cultura discovery",
            "music radio",
        };
        for (int i = 0; i < kinds.length; i++) {
            for (String k : kinds[i].split(" ")) if (n.contains(" " + k)) return i;
        }
        return kinds.length;
    }
}
