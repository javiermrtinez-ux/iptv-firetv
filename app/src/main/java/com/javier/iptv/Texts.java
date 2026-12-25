package com.javier.iptv;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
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
            {"Latinoamérica", "LAT LATAM", "latino latinoamerica latam telemundo"},
            {"Árabe", "AR ARA", "arabic arabe arab"},
            {"Marruecos", "MA MAR", "morocco marruecos maroc"},
            {"Albania", "AL ALB", "albania kosova kosovo"},
            {"Balcanes", "SRB CRO SLO MK MNE BIH EXYU", "ex yu,exyu,serbia,croatia,croacia,slovenia,makdonia,macedonia,montenegro,bosnia"},
            {"Rusia", "RU RUS", "russia rusia"},
            {"Ucrania", "UA UKR", "ukraine ucrania"},
            {"Bulgaria", "BG BUL", "bulgaria"},
            {"Hungría", "HU HUN", "hungary hungria"},
            {"Chequia", "CZ CZE", "czech czesh chequia"},
            {"Armenia", "ARM", "armenia"},
            {"Georgia", "GEO", "georgia"},
            {"Irán", "IR IRN", "iran kurdistan"},
            {"Afganistán", "AFG", "afghanistan afganistan"},
            {"Pakistán", "PK PAK", "pakistan"},
            {"India", "IN IND", "india"},
            {"Australia", "AU AUS", "australia"},
            {"África", "AF AFR", "africa,afrique,senegal,cameroon,cote d ivoire"},
            {"Paraguay", "PY", "paraguay"},
            {"Ecuador", "EC ECU", "ecuador"},
            {"Venezuela", "VE VEN", "venezuela"},
            {"Uruguay", "UY URU", "uruguay"},
            {"Bolivia", "BO BOL", "bolivia"},
            {"Panamá", "PAN", "panama"},
        };
        for (String[] c : all) {
            for (String code : c[1].split(" ")) CODES.put(code, c[0]);
            for (String w : c[2].split(c[2].contains(",") ? "," : " ")) WORDS.put(w, c[0]);
        }
    }

    private Texts() {}

    private static final Map<String, String> LANGUAGES = new HashMap<>();

    static {
        String[][] all = {{"Español", "es spa esl spanish castilian"}, {"Inglés", "en eng english"}, {"Catalán", "ca cat catalan valencian"},
                {"Euskera", "eu eus baq basque"}, {"Gallego", "gl glg galician"}, {"Francés", "fr fra fre french"},
                {"Alemán", "de deu ger german"}, {"Italiano", "it ita italian"}, {"Portugués", "pt por portuguese"},
                {"Neerlandés", "nl nld dut dutch"}, {"Polaco", "pl pol polish"}, {"Rumano", "ro ron rum romanian"},
                {"Ruso", "ru rus russian"}, {"Turco", "tr tur turkish"}, {"Árabe", "ar ara arabic"},
                {"Versión original", "qaa original"}, {"Audiodescripción", "qad"}, {"Varios idiomas", "mul multiple"},
                {"", "und undetermined zxx"}};
        for (String[] l : all) for (String key : l[1].split(" ")) LANGUAGES.put(key, l[0]);
    }

    /**
     * El idioma de una pista de sonido o de subtítulos, en español. Las emisiones lo dan con su código ("spa", "qaa")
     * y VLC con su nombre en inglés ("Spanish; Castilian"). Lo que no se conoce se deja como viene; sin idioma, vacío.
     */
    public static String language(String code) {
        if (code == null) return "";
        String key = code.trim().toLowerCase(Locale.ROOT).split("[ ;,_-]")[0];
        String name = LANGUAGES.get(key);
        return name != null ? name : code.trim();
    }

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

    private static final String QUALITY = " hd fhd uhd sd qhd hq lq 4k 8k hdr hevc h264 h265 x264 x265 1080 1080p 1080i 720 720p 576p 2160p"
            + " 50fps 60fps fps 10bit raw vip backup bk multi dual audio multiaudio es esp spa spain espana sat low sindelay ";
    /** Letras de adorno con las que algunos proveedores escriben la calidad o de dónde sacan el canal: "ᴏʀᴀɴɢᴇ". */
    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡʏᴢ", PLAIN = "abcdefghijklmnopqrstuvwyz";
    /** De qué operador viene la señal, que no cambia el canal: "ORANGE | M+ LaLiga", "M+ | DAZN F1", "DAZN LaLiga Orange". */
    private static final Pattern SOURCE = Pattern.compile("(?i)^[^\\p{L}\\p{N}]*(orange|m\\+|movistar\\+?)\\s*\\|\\s*|\\s+orange\\s*$");
    /** El número pegado a la calidad: "Baloncesto 2FHD". */
    private static final Pattern GLUED = Pattern.compile(" (\\d{1,2})(?:fhd|uhd|hd|sd) ");
    /** Lo que va entre paréntesis o corchetes suele ser del proveedor: "(Backup)", "[Multi-Audio]". */
    private static final Pattern EXTRA = Pattern.compile("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}");
    /** Maneras de escribir lo mismo, con las palabras ya separadas. */
    private static final String[][] PHRASES = {
            {" la liga ", " laliga "}, {" laliga ea sports ", " laliga "}, {" laliga easports ", " laliga "},
            {" uefa champions league ", " champions "}, {" champions league ", " champions "}, {" liga de campeones ", " champions "},
            {" liga campeones ", " champions "}, {" l campeones ", " champions "}, {" campeones ", " champions "},
            {" national geographic ", " natgeo "}, {" nat geo ", " natgeo "}, {" movistar plus ", " m "}, {" movistar ", " m "},
            {" mov ", " m "}, {" m plus ", " m "}, {" tele 5 ", " telecinco "}, {" la sexta ", " lasexta "}, {" 24 horas ", " 24h "},
            {" 24 h ", " 24h "}, {" antena 3 ", " antena3 "}, {" a3 ", " antena3 "}, {" rtve ", " tve "}, {" tve la ", " la "},
            {" tve 1 ", " la 1 "}, {" tve 2 ", " la 2 "}, {" la 1 tve ", " la 1 "}, {" la 2 tve ", " la 2 "}, {" tve 24h ", " 24h "},
            {" tve teledeporte ", " teledeporte "}, {" tve tdp ", " tdp "},
            {" moto gp ", " motogp "}, {" nat wild ", " natgeo wild "}, {" m docu ", " m documentales "}, {" run time ", " runtime "},
            {" fan playtv ", " fanplay "}, {" fanplay tv primera federacion ", " fanplay "}, {" hypermotion m2 ", " hypermotion 2 "},
            {" hypermotion m3 ", " hypermotion 3 "}, {" bar laliga tv bar ", " laliga tv bar "},
            {" extremadura sat ", " extremadurasat "}, // el de satélite es otro canal, no otra señal del mismo
    };
    private static final String[][] SAME = {
            {"tdp", "teledeporte"}, {"canal24h", "24h"}, {"fdf", "factoriadeficcion"},
            {"t5", "telecinco"}, {"sexta", "lasexta"}, {"la6", "lasexta"}, {"tv13", "trece"}, {"tr3ce", "trece"}, {"13", "trece"},
            {"a3series", "atreseries"}, {"hollywood", "canalhollywood"}, {"vamos", "mvamos"}, {"champions", "mchampions"},
            // Erratas y nombres cortos vistos en listas de verdad
            {"teledeportes", "teledeporte"}, {"astreseries", "atreseries"}, {"axnmovie", "axnmovies"}, {"mclassico", "mclasicos"},
            {"syfy", "scifi"}, {"starcha", "star"}, {"vintv", "vin"}, {"torele", "torole"}, {"deutschew", "dw"},
            {"tennischannl", "tennis"}, {"bbctop", "bbctopgear"}, {"iberalpesca", "iberaliapesca"}, {"runtimecine", "runtimecineyseries"},
            {"canalsurr", "canalsur"}, {"canalsura", "canalsurandalucia"}, {"ib3global", "ib3illesbalears"}, {"tv3cat", "tv3"},
            {"7rm", "la7murcia"}, {"tvreus", "canalreus"}, {"lasestrelasse", "canaldelasestrellas"}, {"interecomonia", "intereconomia"},
            {"lqsa", "infinitypluslqsa"}, {"topseries", "infinitytopseries"}, {"enlacalle", "infinityenlacalle"},
    };

    /**
     * Las palabras que identifican un canal: sin el país, la calidad ni los añadidos del proveedor, y con los
     * nombres que cambian de una lista a otra escritos de una sola manera.
     */
    static List<String> channelWords(String name) {
        StringBuilder plain = new StringBuilder(name);
        for (int i = 0; i < plain.length(); i++) {
            int small = SMALL.indexOf(plain.charAt(i));
            if (small >= 0) plain.setCharAt(i, PLAIN.charAt(small));
        }
        String t = Normalizer.normalize(plain, Normalizer.Form.NFKD);
        Matcher m = CODE.matcher(t);
        if (m.matches()) {
            String code = m.group(1) != null ? m.group(1) : m.group(2);
            if (CODES.containsKey(code)) t = t.substring(t.indexOf(code) + code.length());
        }
        t = SOURCE.matcher(t).replaceAll(" ").replace("(Rakuten TV)", " rakuten "); // "Comedia (Rakuten TV)" no es "Comedia"
        t = t.replace("+", " plus "); // "DSports+" no es "DSports"
        String bare = EXTRA.matcher(t).replaceAll(" ");
        String n = GLUED.matcher(norm(norm(bare).trim().isEmpty() ? t : bare)).replaceAll(" $1 ");
        for (String[] p : PHRASES) n = n.replace(p[0], p[1]);
        List<String> out = new ArrayList<>();
        for (String w : n.trim().split(" ")) {
            if (!w.isEmpty() && !QUALITY.contains(" " + w + " ")) out.add(w);
        }
        return out;
    }

    /** "ES: M+ LaLiga FHD", "Movistar La Liga 4K" y "M+ LaLiga HD" son el mismo canal: deja solo lo que lo identifica. */
    public static String channelKey(String name) {
        List<String> words = channelWords(name);
        boolean tv = words.removeAll(Collections.singleton("tv"));
        if (!join(words).equals("channel")) words.removeAll(Collections.singleton("channel")); // "Disney Channel", "Disney"
        // "DAZN 1" es el mismo que "DAZN", pero "La 1" no es "La"
        int last = words.size() - 1;
        if (last > 0 && words.get(last).equals("1") && join(words.subList(0, last)).length() >= 4) words.remove(last);
        String k = join(words);
        if (tv && k.matches("[0-9]+")) k = "tv" + k;
        k = k.replaceAll("^(mlaliga|mchampions|mdeportes|mvamos|mgolf|daznlaliga|laligahypermotion)1$", "$1");
        String number = k.replaceFirst("^.*?(\\d*)$", "$1"), base = k.substring(0, k.length() - number.length());
        for (String[] s : SAME) {
            if (s[0].equals(k)) return s[1];
            if (s[0].equals(base) && !base.matches("\\d*") && !number.isEmpty()) return s[1] + number; // "Vamos 2", "Champions 3"
        }
        return k;
    }

    private static String join(List<String> words) {
        StringBuilder b = new StringBuilder();
        for (String w : words) b.append(w);
        return b.toString();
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
