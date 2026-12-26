package com.javier.iptv;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reconoce el país y el canal a partir de los nombres que pone el proveedor. */
public final class Texts {
    public static final String OTHER = "Otros";
    private static final Map<String, String> CODES = new HashMap<>();
    private static final Map<String, String> WORDS = new LinkedHashMap<>();
    /** Los continentes, en el orden en que se enseñan, y el de cada país. */
    static final List<String> CONTINENTS = new ArrayList<>();
    private static final Map<String, String> CONTINENT = new HashMap<>();
    /** Códigos que abarcan muchos países: si el texto nombra además uno concreto, manda ese. */
    private static final String REGIONS = "Árabe Latinoamérica África Balcanes";
    // "ES | Deportes", "|ES| Cine", "[ES] ...", "ES: La 1", "ES - ...", "ES▎..."
    private static final Pattern CODE =
            Pattern.compile("^[^\\p{L}\\p{N}]*([A-Z]{2,3})\\s*[^\\p{L}\\p{N}\\s&+.'].*|^[^\\p{L}\\p{N}]*(ES|UK|FR|IT|PT|US) .*");

    static {
        // Un título de continente y, debajo, sus países: nombre, códigos y maneras de escribirlo. Lo que abarca varios
        // países va al final del suyo, para que "AR| EGYPT" sea Egipto y no el mundo árabe
        String[][] all = {
            {"Europa"},
            {"España", "ES ESP SPA", "espana,spain,spanish"},
            {"Reino Unido", "UK GB ENG", "united kingdom,reino unido,england,great britain"},
            {"Irlanda", "IE IRL", "ireland,irlanda,irlande"},
            {"Francia", "FR FRA", "francia,france,french"},
            {"Alemania", "DE GER DEU", "alemania,germany,deutschland"},
            {"Italia", "IT ITA", "italia,italy"},
            {"Portugal", "PT POR PRT", "portugal"},
            {"Países Bajos", "NL NLD", "netherlands,holland,holanda,nederland"},
            {"Bélgica", "BE BEL", "belgium,belgica,belgique"},
            {"Luxemburgo", "LU LUX", "luxembourg,luxemburgo"},
            {"Suiza", "CH SUI", "switzerland,suiza,schweiz"},
            {"Austria", "AT AUT", "austria,osterreich"},
            {"Polonia", "PL POL", "poland,polonia,polska"},
            {"Rumanía", "RO ROU ROM", "romania,rumania"},
            {"Moldavia", "MD MDA", "moldova,moldavia"},
            {"Turquía", "TR TUR", "turkey,turquia,turkiye,turkie"},
            {"Grecia", "GR GRE", "greece,grecia,greec,greek"},
            {"Chipre", "CY CYP", "cyprus,chipre"},
            {"Malta", "MT MLT", "malta"},
            {"Suecia", "SE SWE", "sweden,suecia"},
            {"Noruega", "NO NOR", "norway,noruega"},
            {"Dinamarca", "DK DEN", "denmark,dinamarca"},
            {"Finlandia", "FI FIN", "finland,finlandia"},
            {"Islandia", "ISL", "iceland,islandia"},
            {"Estonia", "EE EST", "estonia"},
            {"Letonia", "LV LVA", "latvia,letonia"},
            {"Lituania", "LT LTU", "lithuania,lituania"},
            {"Albania", "AL ALB", "albania,kosova,kosovo"},
            {"Croacia", "HR CRO HRV", "croatia,croacia,hrvatska"},
            {"Serbia", "RS SRB", "serbia,srbija"},
            {"Eslovenia", "SI SLO SVN", "slovenia,eslovenia"},
            {"Eslovaquia", "SK SVK", "slovakia,eslovaquia"},
            {"Macedonia del Norte", "MK MKD", "makdonia,macedonia"},
            {"Montenegro", "MNE", "montenegro"},
            {"Bosnia", "BA BIH", "bosnia"},
            {"Rusia", "RU RUS", "russia,rusia"},
            {"Ucrania", "UA UKR", "ukraine,ucrania"},
            {"Bielorrusia", "BY BLR", "belarus,bielorrusia"},
            {"Bulgaria", "BG BUL", "bulgaria"},
            {"Hungría", "HU HUN", "hungary,hungria"},
            {"Chequia", "CZ CZE", "czech,czesh,chequia"},
            {"Armenia", "ARM", "armenia"},
            {"Georgia", "GEO", "georgia"},
            {"Azerbaiyán", "AZ AZE", "azerbaijan,azerbaiyan"},
            {"Balcanes", "EXYU", "ex yu,exyu,balkan"},
            {"América"},
            {"Estados Unidos", "US USA", "united states,estados unidos"},
            {"Canadá", "CA CAN", "canada"},
            {"México", "MX MEX", "mexico"},
            {"Argentina", "ARG", "argentina"},
            {"Colombia", "CO COL", "colombia"},
            {"Chile", "CL CHL", "chile,chili"},
            {"Perú", "PE PER", "peru"},
            {"Brasil", "BR BRA", "brasil,brazil"},
            {"Paraguay", "PY", "paraguay"},
            {"Ecuador", "EC ECU", "ecuador"},
            {"Venezuela", "VE VEN", "venezuela"},
            {"Uruguay", "UY URU", "uruguay"},
            {"Bolivia", "BO BOL", "bolivia"},
            {"Panamá", "PAN", "panama"},
            {"Costa Rica", "CR CRI", "costa rica"},
            {"Guatemala", "GT GTM", "guatemala"},
            {"Honduras", "HN HND", "honduras"},
            {"El Salvador", "SV SLV", "el salvador"},
            {"Nicaragua", "NI NIC", "nicaragua"},
            {"Rep. Dominicana", "DO DOM", "dominicana,dominican republic"},
            {"Puerto Rico", "PR PRI", "puerto rico"},
            {"Cuba", "CU CUB", "cuba"},
            {"Haití", "HT HTI", "haiti"},
            {"Jamaica", "JM JAM", "jamaica"},
            {"Latinoamérica", "LAT LATAM", "latino,latinoamerica,latam,telemundo"},
            {"Asia"},
            {"India", "IN IND", "india"},
            {"Pakistán", "PK PAK", "pakistan"},
            {"Bangladés", "BD BGD", "bangladesh,banglades"},
            {"Sri Lanka", "LK LKA", "sri lanka"},
            {"Nepal", "NP NPL", "nepal"},
            {"Afganistán", "AFG", "afghanistan,afganistan"},
            {"Irán", "IR IRN", "iran"},
            {"Kurdistán", "KU KRD KURD", "kurdistan,kurdish"},
            {"Tayikistán", "TJ TJK", "tajikistan,tayikistan"},
            {"Uzbekistán", "UZ UZB", "uzbekistan"},
            {"Kazajistán", "KZ KAZ", "kazakhstan,kazajistan"},
            {"Turkmenistán", "TKM", "turkmenistan"},
            {"Kirguistán", "KG KGZ", "kyrgyzstan,kirguistan"},
            {"China", "CN CHN", "china"},
            {"Taiwán", "TW TWN", "taiwan"},
            {"Hong Kong", "HK HKG", "hong kong"},
            {"Japón", "JP JPN", "japan,japon"},
            {"Corea del Sur", "KR KOR", "korea,corea"},
            {"Mongolia", "MNG", "mongolia"},
            {"Filipinas", "PH PHL", "philippines,filipinas"},
            {"Vietnam", "VN VNM", "vietnam"},
            {"Tailandia", "TH THA", "thailand,tailandia"},
            {"Malasia", "MY MYS", "malaysia,malasia"},
            {"Singapur", "SG SGP", "singapore,singapur"},
            {"Indonesia", "IDN", "indonesia"},
            {"Israel", "IL ISR", "israel"},
            {"Irak", "IQ IRQ", "iraq,irak"},
            {"Líbano", "LB LBN", "lebanon,libano"},
            {"Siria", "SY SYR", "syria,siria"},
            {"Palestina", "PS PLS PSE", "palestine,palestina"},
            {"Jordania", "JO JOR", "jordan,jordania"},
            {"Arabia Saudí", "KSA SAU", "saudi,saudi arabia,arabia saudi"},
            {"Emiratos Árabes", "AE UAE", "emirates,emarat,emiratos"},
            {"Catar", "QA QAT", "qatar,catar"},
            {"Kuwait", "KW KWT", "kuwait"},
            {"Baréin", "BH BHR", "bahrain,barein"},
            {"Omán", "OM OMN", "oman"},
            {"Yemen", "YE YEM", "yemen"},
            {"África"},
            {"Marruecos", "MA MAR", "morocco,marruecos,maroc"},
            {"Argelia", "DZ DZA", "algeria,algerie,argelia"},
            {"Túnez", "TN TUN", "tunisia,tunisie,tunez"},
            {"Libia", "LY LBY", "libya,libia"},
            {"Egipto", "EG EGY", "egypt,egipto"},
            {"Sudán", "SDN", "sudan"},
            {"Senegal", "SN SEN", "senegal"},
            {"Camerún", "CM CMR", "cameroon,cameroun,camerun"},
            {"Costa de Marfil", "CI CIV", "cote d ivoire,ivory coast,costa de marfil"},
            {"Malí", "ML MLI", "mali"},
            {"Guinea", "GN GIN", "guinea,guinee"},
            {"Congo", "CG COG COD", "congo"},
            {"Gabón", "GA GAB", "gabon"},
            {"Ghana", "GH GHA", "ghana"},
            {"Nigeria", "NG NGA", "nigeria"},
            {"Etiopía", "ET ETH", "ethiopia,etiopia"},
            {"Eritrea", "ERI", "eritrea"},
            {"Somalia", "SO SOM", "somalia"},
            {"Kenia", "KE KEN", "kenya,kenia"},
            {"Uganda", "UG UGA", "uganda"},
            {"Tanzania", "TZ TZA", "tanzania"},
            {"Ruanda", "RW RWA", "rwanda,ruanda"},
            {"Angola", "AO AGO", "angola"},
            {"Mozambique", "MZ MOZ", "mozambique"},
            {"Sudáfrica", "ZA ZAF RSA", "south africa,sudafrica"},
            {"África", "AF AFR", "africa,afrique"},
            {"Oceanía"},
            {"Australia", "AU AUS", "australia"},
            {"Nueva Zelanda", "NZ NZL", "new zealand,nueva zelanda"},
            {"Varios"},
            {"Árabe", "AR ARA", "arabic,arabe,arab"},
        };
        for (String[] c : all) {
            if (c.length == 1) {
                CONTINENTS.add(c[0]);
                continue;
            }
            CONTINENT.put(c[0], CONTINENTS.get(CONTINENTS.size() - 1));
            for (String code : c[1].split(" ")) CODES.put(code, c[0]);
            for (String w : c[2].split(",")) WORDS.put(w, c[0]);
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
        String coded = null;
        if (m.matches()) {
            coded = CODES.get(m.group(1) != null ? m.group(1) : m.group(2));
            if (coded != null && !REGIONS.contains(coded)) return coded;
        }
        String n = norm(text);
        for (Map.Entry<String, String> e : WORDS.entrySet()) {
            if (n.contains(" " + e.getKey() + " ")) return coded != null && REGIONS.contains(e.getValue()) ? coded : e.getValue();
        }
        return coded != null ? coded : OTHER;
    }

    /** El continente de un país, o el último ("Varios") para lo que no es de uno solo. */
    static String continent(String country) {
        String c = CONTINENT.get(country);
        return c != null ? c : CONTINENTS.get(CONTINENTS.size() - 1);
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
}
