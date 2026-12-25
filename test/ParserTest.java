import com.javier.iptv.*;
import java.io.*;
import java.util.*;

public class ParserTest {
    static void eq(Object a, Object b) { if (!a.equals(b)) throw new AssertionError("esperado " + b + ", obtenido " + a); }

    public static void main(String[] x) throws Exception {
        String s = "\uFEFF#EXTM3U\r\n"
            + "#EXTINF:-1 tvg-id=\"a\" tvg-name=\"Uno\" tvg-logo=\"http://h/l,1.png\" group-title=\"ES | Cine, TV\",Canal Uno, HD\r\nhttp://h:80/u/p/1\r\n"
            + "#EXTINF:-1 tvg-name=\"Dos\" group-title=\"\",\nhttp://h/live/u/p/2.ts\n"
            + "#EXTINF:-1 group-title=\"Pelis\",Peli\nhttp://h/movie/u/p/3.mkv\n"
            + "#EXTINF:-1 group-title=\"Series\",Serie\nhttp://h/series/u/p/4.mp4\n"
            + "#EXTINF:-1,Tres\n#EXTGRP:Noticias\n#EXTVLCOPT:x=1\nhttps://h/5.m3u8?t=1\n"
            + "http://h/suelta\n";
        List<Channel> l = M3uParser.parse(new StringReader(s));
        eq(l.size(), 3);
        eq(l.get(0).name, "Canal Uno, HD"); eq(l.get(0).group, "ES | Cine, TV"); eq(l.get(0).url, "http://h:80/u/p/1");
        eq(l.get(1).name, "Dos"); eq(l.get(1).group, "Sin grupo");
        eq(l.get(2).group, "Noticias");
        StringWriter w = new StringWriter(); M3uParser.write(l, w);
        List<Channel> again = M3uParser.parse(new StringReader(w.toString()));
        eq(again.size(), 3); eq(again.get(0).key(), l.get(0).key()); eq(again.get(2).url, l.get(2).url);
        String b = "http://h:1/get.php?username=";
        eq(M3uParser.problem(b).contains("usuario"), true);
        eq(M3uParser.problem(b + "u&password=&type=m3u_plus").contains("contraseña"), true);
        eq(M3uParser.problem(b + "u&password=p&type=m3u_plus&output=mpegts") == null, true);
        eq(M3uParser.problem("https://h/lista.m3u") == null, true);
        StringBuilder big = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < 200000; i++) big.append("#EXTINF:-1 group-title=\"G").append(i % 90).append("\",C").append(i)
            .append("\nhttp://h/").append(i % 10 == 0 ? "" : "movie/").append("u/p/").append(i).append('\n');
        long t = System.nanoTime();
        eq(M3uParser.parse(new StringReader(big.toString())).size(), 20000);
        System.out.println("OK, lista de 200.000 entradas en " + (System.nanoTime() - t) / 1000000 + " ms");
    }
}
