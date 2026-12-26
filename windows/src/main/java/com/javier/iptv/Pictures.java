package com.javier.iptv;

import android.content.Context;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;

/** Logos de los canales: se bajan una vez, se guardan un mes y se pintan cuando llegan. */
final class Pictures {
    private static final long KEEP = 30L * 24 * 3600 * 1000;
    private static final int BIGGEST = 600_000, SIDE = 160;
    private static final Map<String, BufferedImage> MEMORY = Collections.synchronizedMap(
            new LinkedHashMap<String, BufferedImage>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) { return size() > 600; }
            });
    private static final Set<String> ASKED = Collections.synchronizedSet(new HashSet<>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "logos");
        t.setDaemon(true);
        return t;
    });
    static Context context;
    /** Repinta lo que haya en pantalla cuando llega alguno. */
    static Runnable arrived = () -> {};

    private Pictures() {}

    /** El logo sobre una placa oscura (casi todos son blancos) o, si no hay o aún no ha llegado, las iniciales. */
    static void draw(Graphics2D g, String url, String name, int x, int y, int w, int h) {
        BufferedImage b = url == null || url.isEmpty() ? null : MEMORY.get(url);
        g.setColor(b != null ? new Color(0x1C1C1C) : Theme.hover);
        g.fillRoundRect(x, y, w, h, 12, 12);
        if (b != null) {
            double s = Math.min((w - 8.0) / b.getWidth(), (h - 8.0) / b.getHeight());
            int iw = (int) Math.round(b.getWidth() * s), ih = (int) Math.round(b.getHeight() * s);
            g.drawImage(b, x + (w - iw) / 2, y + (h - ih) / 2, iw, ih, null);
            return;
        }
        String two = initials(name);
        Font f = Theme.strong(13);
        FontMetrics m = g.getFontMetrics(f);
        Theme.draw(g, two, f, Theme.fg, x + (int) (w - Theme.width(two, f)) / 2, y + (h - m.getHeight()) / 2 + m.getAscent(), w);
        if (url != null && !url.isEmpty() && ASKED.add(url)) POOL.execute(() -> {
            BufferedImage loaded = load(url);
            if (loaded == null) return;
            MEMORY.put(url, loaded);
            ASKED.remove(url); // si sale de la memoria se vuelve a leer del disco; los que fallan no se repiten
            Ui.later(arrived);
        });
    }

    static String initials(String name) {
        StringBuilder b = new StringBuilder();
        for (String w : Texts.channelWords(name)) if (b.length() < 2) b.appendCodePoint(w.codePointAt(0));
        return b.length() == 0 ? "TV" : b.toString().toUpperCase(java.util.Locale.ROOT);
    }

    private static BufferedImage load(String url) {
        try {
            Path dir = new File(context.getCacheDir(), "logos").toPath();
            Files.createDirectories(dir);
            Path file = dir.resolve(Integer.toHexString(url.hashCode()) + "-" + url.length());
            if (!Files.exists(file) || System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() > KEEP) {
                try {
                    download(url, dir, file);
                } catch (IOException e) {
                    if (!Files.exists(file)) return null; // si no se puede renovar, vale el guardado
                }
            }
            BufferedImage b = ImageIO.read(file.toFile());
            if (b == null || b.getWidth() > 4000 || b.getHeight() > 4000) return null;
            // A la mitad cada vez: de un salto quedan dentados
            while (Math.max(b.getWidth(), b.getHeight()) > 2 * SIDE) b = scale(b, b.getWidth() / 2, b.getHeight() / 2);
            return b;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static BufferedImage scale(BufferedImage b, int w, int h) {
        BufferedImage out = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = Theme.smooth(out.getGraphics());
        g.setComposite(AlphaComposite.Src);
        g.drawImage(b, 0, 0, out.getWidth(), out.getHeight(), null);
        g.dispose();
        return out;
    }

    private static void download(String url, Path dir, Path to) throws IOException {
        URL u = new URL(url);
        if (!u.getProtocol().equals("http") && !u.getProtocol().equals("https")) throw new IOException("Dirección");
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", Store.USER_AGENT);
        Path tmp = Files.createTempFile(dir, "baja", ".tmp");
        try (InputStream in = c.getInputStream()) {
            byte[] all = in.readNBytes(BIGGEST + 1);
            if (all.length > BIGGEST) throw new IOException("Demasiado grande");
            Files.write(tmp, all);
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
            c.disconnect();
        }
    }
}
