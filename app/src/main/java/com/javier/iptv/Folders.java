package com.javier.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Las carpetas de canales, ordenadas por tipo. El tipo sale del nombre que les pone el proveedor, en cualquier idioma;
 * si no lo dice, de lo que son la mayoría de sus canales. Las que mezclan de todo ("BULGARIA", 143 canales) se
 * reparten por el nombre de cada canal.
 */
public final class Folders {
    public static final int SPORT = 0, TV = 1, CINEMA = 2, NEWS = 3, KIDS = 4, DOCS = 5, MUSIC = 6, FAITH = 7, OTHER = 8;
    /** Los tipos, en el orden en que se enseñan. */
    public static final String[] KINDS =
            {"Deportes", "Tele", "Cine y series", "Noticias", "Infantil", "Documentales y ocio", "Música", "Religión", "Otros"};
    /** Separa el nombre de la carpeta del tipo, en las que se han repartido. */
    private static final char PART = '\u0002';
    /** Con menos canales, una carpeta que mezcla de todo se deja entera; y con menos de un tipo, no se le hace la suya. */
    private static final int BIG = 30, FEW = 3;

    /**
     * Qué palabras dicen de qué tipo es, en el orden en que mandan: "SPORT NEWS" es deporte y "NAT GEO KIDS", infantil.
     * Van separadas por comas; con asterisco valen también las que empiezan así.
     */
    private static final Object[][] WORDS = {
        {SPORT, "sport*,spor,sporu,deport*,desport*,multideport*,esport*,urheilu*,idrott*,futbol*,football*,foot,footbal*,fotbal*,fodbold*,"
            + "fussball*,calcio,voetbal*,futebol*,futsal*,nogomet*,pilka,jalkapallo,soccer*,basket*,balonces*,koszyk*,hockey*,hokej*,tennis*,"
            + "tenis*,padel,golf,golftv,rugby*,cricket*,motogp,moto gp,motor,motors*,formula 1,formula1,f1,nascar,nba,nfl,nhl,mlb,mls,ufc,wwe,mma,"
            + "fight*,boxing,boxeo,kickbox*,laliga*,la liga,liga,ligue*,bundesliga*,champions,campeones,eredivisie,premier league,serie a,serie b,"
            + "federacion,hypermotion,dazn*,espn*,eurosport*,beinsport*,tudn,tyc,olympic*,olimpi*,racing,cycling,ciclismo,wrestling,"
            + "supersport*,alkass,thmanyah,thamanya,ssc,спорт*,футбол*,хоккей*,матч*,رياضة,الرياضة,رياضية,الرياضية,ورزش*,ספורט,σπορ,αθλητ*,"
            + "ποδοσφαιρ*,खेल,the thao,bong da,olahraga,bola,体育,體育,足球,スポーツ,サッカー,스포츠,축구,กีฬา"},
        {KIDS, "infantil*,kids*,nino*,child*,kinder*,bambin*,crianca*,enfant*,jeunesse,junior*,jr,cocuk*,dzieci*,detsk*,deti,djec*,decj*,decij*,"
            + "copii*,gyerek*,barn,borne,lapset,lasten,femij*,peques,dibujos,cartoon*,disney*,nick,nickelodeon*,nicktoons*,nickjr,boomerang*,"
            + "boomrang*,boing*,baby*,cbeebies,cbbc,pocoyo,gulli*,tiji,piwi*,panda*,spacetoon,toyor*,duck tv,ducktv,minimax*,minimini*,kika,clan,"
            + "dreamworks*,toon*,anime*,дет*,малыш*,мульт*,اطفال,الاطفال,كرتون,کودک,ילדים,παιδικ*,बच्च*,anak,thieu nhi,儿童,少儿,兒童,キッズ,アニメ,"
            + "어린이,เด็ก"},
        {FAITH, "relig*,islam*,quran*,coran,kuran,koran,sunna*,iqraa,majd,almajd,catholic*,catolic*,christian*,cristian*,church*,iglesia*,ewtn,"
            + "god tv,gospel*,bible*,bibel*,biblia*,evangel*,hosanna,bethel*,novo tempo,nuevo tempo,padre pio,diyanet,makkah,madinah,vatican*,"
            + "jesus*,radio maria,3abn,hope channel,rede vida,cancao nova,православ*,قران,القران,اسلام*,الاسلام*"},
        {MUSIC, "music*,muzi*,musik*,musiq*,zene*,hudba,hudobn*,glazba,glasba,radio*,mtv*,vevo*,trace,mezzo*,stingray*,vh1*,mcm*,melody*,"
            + "mazzika,4fun*,4music,deejay*,kiss kiss,concert*,konzert*,concierto*,clubbing*,dance*,karaoke*,cancion*,музык*,музик*,موسيق*,اغاني,"
            + "μουσικ*,음악,뮤직,音乐,音樂,音楽"},
        {NEWS, "notici*,news*,info*,inform*,actualidad,actualites,nachrichten,nieuws*,nyhet*,nyhed*,uutis*,uudised,wiadomosci,zpravy,spravy,"
            + "vijesti,vesti,stiri*,hirek,hirado,haber*,lajme,notizie,telegiornale,tg 24,tg24,tg com,tgcom*,cnn*,cnbc*,msnbc*,bloomberg*,"
            + "euronews*,aljazeera,al jazeera,alarabiya,al arabiya,alhadath,al hadath,france 24,france24,24 horas,24h,bfm*,lci,cnews*,telesur,"
            + "press tv,trt world,i24*,tvn24*,business*,econom*,negocios,weather*,meteo*,wetter*,новост*,новини,вести,ειδησεις,اخبار,الاخبار,"
            + "الاخبارية,خبر,khabar,samachar,समाचार,berita,tin tuc,新闻,新聞,ニュース,뉴스,ข่าว"},
        {DOCS, "document*,dokument*,doku*,docu*,docs,doc,belgesel*,discovery*,ddiscovery*,natgeo*,nat geo*,national geo*,nat wild,history*,"
            + "histor*,histoire*,geschichte*,nature*,natur,naturaleza,natyra,shkence*,animal*,animaux,planete*,wild*,odisea,odyssey*,science*,ciencia*,wissen*,"
            + "explor*,crime investigation*,investigation*,dmax*,da vinci*,davinci*,cultur*,kultur*,ocio,aficiones,estilo de vida,lifestyle*,travel*,"
            + "viaj*,viagens,voyage*,reise*,cocina*,kitchen*,cuisine*,gourmet*,gurme,food*,cook*,tlc,hgtv*,hunt*,caza,pesca,fishing*,peche,chasse,"
            + "outdoor*,garden*,bbc earth*,learning*,educa*,наука,природа,путешеств*,охот*,рыбал*,документ*,познават*,история,وثائق*,الوثائقية,"
            + "مستند*,ντοκιμαντερ*,纪录,紀錄,ドキュメンタリー,다큐,สารคดี"},
        {CINEMA, "cine*,kino*,film*,movie*,pelicula*,pelis,serie*,serial*,dizi*,sinema*,elokuva*,leffa*,drama*,novela*,telenovela*,comedy*,"
            + "comedi*,komed*,action*,accion,acao,aksiyon,thriller*,terror,horror*,western*,romance*,romant*,estreno*,premiere*,hbo*,axn*,amc*,starz,"
            + "showtime*,paramount*,warner*,tcm*,calle 13,13th street,13eme rue,13 ulica,syfy*,scifi,sci fi,sc fi,netflix*,prime video,"
            + "hollywood*,bollywood*,nollywood*,box office,boxoffice,sky atlantic,tvcine*,aflam*,кино*,фильм*,филм*,сериал*,افلام,الافلام,فيلم,"
            + "مسلسل*,دراما,سینما*,סרטים,ταινι*,σινεμα,फिल्म*,phim*,电影,電影,影院,电视剧,映画,ドラマ,영화,드라마,หนัง"},
        {TV, "general*,tdt,nacional*,national*,autonomic*,entreten*,entertain*,divertiss*,unterhalt*,allgemein*,algemeen*,genel,geral,emgeral,"
            + "ulusal,regiona*,local,locales,lokal*,variet*,intratten*,intra,viihde*,underhold*,rozrywk*,ogoln*,общ*,развлек*,γενικ*,ψυχαγωγ*,"
            + "منوعات,ترفيه*,综艺,综合,綜藝,綜合"},
        {SPORT, "ppv,evento*,event*"}, // lo último: en "DISNEY+ PPV" manda lo otro
    };

    /** El color y el icono de cada tipo, en el orden de KINDS. Los iconos son los de res/drawable que empiezan por cat_. */
    public static final int[] COLORS = {0xFF1F9D55, 0xFF2F6FED, 0xFF7A4FE0, 0xFFD6455D, 0xFFD9730D, 0xFF0F8F9C, 0xFFC2419B, 0xFFB58105, 0xFF6B7280};
    public static final String[] ICONS =
            {"soccer_ball", "television_simple", "film_slate", "newspaper", "baby", "palette", "music_notes", "church", "folder"};
    /** Las carpetas de un tema tienen su propio icono: tipo, icono y palabras, como en WORDS. */
    private static final Object[][] TOPICS = {
        {SPORT, "basketball", "basket*,balonces*,koszyk*,nba,acb,euroliga,euroleague"},
        {SPORT, "flag_checkered", "f1,formula 1,formula1,moto*,nascar,racing"},
        {SPORT, "tennis_ball", "tennis*,tenis*,padel"},
        {SPORT, "boxing_glove", "ufc,wwe,mma,fight*,box*,kickbox*,wrestling"},
        {SPORT, "golf", "golf*"},
        {SPORT, "bicycle", "cycling,ciclismo"},
        {SPORT, "hockey", "hockey*,hokej*,nhl"},
        {SPORT, "football", "nfl,rugby*"},
        {SPORT, "baseball", "mlb"},
        {SPORT, "trophy", "champions,campeones,copa,cup,olympic*,olimpi*"},
        {SPORT, "ticket", "ppv,event*"},
        {TV, "map_trifold", "autonomic*,regiona*,local*,lokal*"},
        {CINEMA, "popcorn", "netflix*,hbo*,prime video,paramount*"},
        {DOCS, "leaf", "natur*,animal*,wild*,hunt*,caza,pesca,fishing*"},
        {DOCS, "cooking_pot", "cocina*,kitchen*,cuisine*,gourmet*,food*,cook*"},
        {MUSIC, "radio", "radio*"},
    };

    /** El icono de una carpeta de ese tipo: el de su tema si lo tiene, o el del tipo. */
    public static String icon(String folder, int kind) {
        String n = Texts.norm(label(folder));
        for (Object[] t : TOPICS) {
            if ((Integer) t[0] != kind) continue;
            for (String w : ((String) t[2]).split(",")) {
                if (n.contains(w.endsWith("*") ? " " + w.substring(0, w.length() - 1) : " " + w + " ")) return (String) t[1];
            }
        }
        return ICONS[kind];
    }

    /** Cada palabra con su puesto en WORDS: las enteras, los principios de palabra y las de idiomas sin espacios. */
    private static final Map<String, Integer> WHOLE = new HashMap<>(), START = new HashMap<>(), INSIDE = new HashMap<>();
    /** Las de varias palabras, con el espacio de delante y, si no son un principio, el de detrás. */
    private static final Map<String, Integer> PHRASES = new HashMap<>();

    static {
        for (int i = 0; i < WORDS.length; i++) {
            for (String word : ((String) WORDS[i][1]).split(",")) {
                boolean start = word.endsWith("*");
                String w = Texts.norm(word).trim();
                if (w.isEmpty()) continue;
                Map<String, Integer> in = unspaced(w.charAt(0)) ? INSIDE : w.indexOf(' ') > 0 ? PHRASES : start ? START : WHOLE;
                String key = in == PHRASES ? " " + w + (start ? "" : " ") : w;
                if (!in.containsKey(key)) in.put(key, i);
            }
        }
    }

    /** Tailandés, chino, japonés y coreano (también descompuesto): no separan las palabras, o las pegan entre sí. */
    private static boolean unspaced(char c) { return c >= 0x0E00 && c < 0x0E80 || c >= 0x1100 && c < 0x1200 || c >= 0x2E80; }

    /** De qué tipo es una carpeta o un canal por su nombre, u OTHER si no lo dice. */
    public static int kind(String name) {
        String n = Texts.norm(name);
        int best = WORDS.length;
        boolean plain = true;
        for (String w : n.trim().split(" ")) {
            best = first(best, WHOLE.get(w));
            for (int end = Math.min(2, w.length()); end <= w.length(); end++) best = first(best, START.get(w.substring(0, end)));
            plain &= w.isEmpty() || w.charAt(0) < 0x0E00 && w.charAt(w.length() - 1) < 0x0E00;
        }
        for (Map.Entry<String, Integer> p : PHRASES.entrySet()) if (p.getValue() < best && n.contains(p.getKey())) best = p.getValue();
        if (!plain) for (Map.Entry<String, Integer> p : INSIDE.entrySet()) if (p.getValue() < best && n.contains(p.getKey())) best = p.getValue();
        return best == WORDS.length ? OTHER : (Integer) WORDS[best][0];
    }

    private static int first(int best, Integer found) { return found != null && found < best ? found : best; }

    private final List<String> names = new ArrayList<>();
    private final Map<String, Integer> kinds = new HashMap<>(), sizes = new HashMap<>();
    private final Map<Channel, String> where = new HashMap<>();

    /** split: si las que mezclan de todo se reparten; con los canales de todos los países a la vez saldrían demasiadas. */
    public Folders(List<Channel> channels, boolean split) {
        Map<String, List<Channel>> groups = new HashMap<>();
        for (Channel c : channels) {
            List<Channel> mine = groups.get(c.group);
            if (mine == null) groups.put(c.group, mine = new ArrayList<>());
            mine.add(c);
        }
        for (Map.Entry<String, List<Channel>> g : groups.entrySet()) {
            int kind = kind(g.getKey());
            if (kind != OTHER) put(g.getKey(), kind, g.getValue());
            else share(g.getKey(), g.getValue(), split);
        }
        Collections.sort(names, (a, b) -> !kinds.get(a).equals(kinds.get(b)) ? kinds.get(a) - kinds.get(b) : a.compareToIgnoreCase(b));
    }

    /** El nombre no dice de qué es: del tipo de la mitad o más de sus canales, o, si mezcla de todo, repartida. */
    private void share(String group, List<Channel> all, boolean split) {
        List<List<Channel>> byKind = new ArrayList<>();
        for (int i = 0; i < KINDS.length; i++) byKind.add(new ArrayList<Channel>());
        for (Channel c : all) byKind.get(kind(c.name)).add(c);
        for (int i = 0; i < OTHER; i++) {
            if (byKind.get(i).size() * 2 >= all.size()) {
                put(group, i, all);
                return;
            }
        }
        // Lo que tiene país y mezcla de todo es la tele de ese país
        int rest = Texts.country(group).equals(Texts.OTHER) && all.get(0).country.equals(Texts.OTHER) ? OTHER : TV;
        List<Channel> left = new ArrayList<>();
        for (int i = 0; i < KINDS.length; i++) {
            List<Channel> some = byKind.get(i);
            if (split && all.size() >= BIG && i != TV && i != OTHER && some.size() >= FEW) put(group + PART + i, i, some);
            else left.addAll(some);
        }
        if (!left.isEmpty()) put(group, rest, left);
    }

    private void put(String folder, int kind, List<Channel> channels) {
        names.add(folder);
        kinds.put(folder, kind);
        sizes.put(folder, channels.size());
        for (Channel c : channels) where.put(c, folder);
    }

    /** Las carpetas, por tipos y dentro de cada uno por orden alfabético. */
    public List<String> names() { return names; }

    public int kindOf(String folder) {
        Integer k = kinds.get(folder);
        return k == null ? OTHER : k;
    }

    public int size(String folder) {
        Integer n = sizes.get(folder);
        return n == null ? 0 : n;
    }

    /** En qué carpeta está un canal. */
    public String of(Channel c) {
        String f = where.get(c);
        return f == null ? c.group : f;
    }

    /** El nombre de una carpeta sin lo que le pone el proveedor delante: "ES| M+ LALIGA" es "M+ LALIGA". */
    public static String label(String folder) {
        int part = folder.indexOf(PART);
        String group = part < 0 ? folder : folder.substring(0, part);
        String clean = group.replaceFirst("^(\\p{Lu}{2,3}|ASIA|LATAM)\\s*[|:]\\s*|^\\p{Lu}{2}\\s+-\\s+", "").trim();
        if (clean.isEmpty()) clean = group;
        return part < 0 ? clean : clean + " · " + KINDS[Integer.parseInt(folder.substring(part + 1))];
    }
}
