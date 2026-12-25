package com.javier.iptv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Logos de los canales: se bajan una vez, se guardan en el aparato un mes y se pintan cuando llegan. */
final class Icons {
    private static final long KEEP = 30L * 24 * 3600 * 1000;
    private static final int BIGGEST = 600_000, SIDE = 192;
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<String, Bitmap>(8 << 20) {
        @Override
        protected int sizeOf(String url, Bitmap b) { return b.getByteCount(); }
    };
    private static final Set<String> FAILED = Collections.synchronizedSet(new HashSet<String>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "logos");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Icons() {}

    /** Pone el logo en su recuadro; mientras llega, y si no llega, se queda lo que hay en su lugar (las iniciales). */
    static void show(ImageView view, View instead, String url) {
        view.setTag(url);
        Bitmap ready = url.isEmpty() ? null : MEMORY.get(url);
        put(view, instead, ready);
        if (ready != null || url.isEmpty() || FAILED.contains(url)) return;
        Context c = view.getContext().getApplicationContext();
        POOL.execute(() -> {
            if (!url.equals(view.getTag())) return; // la fila ya enseña otro canal
            Bitmap b = load(c, url);
            if (b == null) {
                FAILED.add(url);
                return;
            }
            MEMORY.put(url, b);
            MAIN.post(() -> {
                if (url.equals(view.getTag())) put(view, instead, b);
            });
        });
    }

    private static void put(ImageView view, View instead, Bitmap b) {
        view.setVisibility(b == null ? View.GONE : View.VISIBLE);
        if (instead != null) instead.setVisibility(b == null ? View.VISIBLE : View.GONE);
        if (b == null) return;
        view.setBackgroundResource(R.drawable.plate_dark); // casi todos son blancos, pensados para fondo oscuro
        view.setImageTintList(null);
        view.setImageBitmap(b);
    }

    private static Bitmap load(Context c, String url) {
        try {
            File dir = new File(c.getCacheDir(), "logos");
            dir.mkdirs();
            File file = new File(dir, Integer.toHexString(url.hashCode()) + "-" + url.length());
            if (!file.exists() || System.currentTimeMillis() - file.lastModified() > KEEP) {
                try {
                    download(url, file);
                } catch (IOException e) {
                    if (!file.exists()) return null; // si no se puede renovar, vale el guardado
                }
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 2 * SIDE) o.inSampleSize *= 2;
            return BitmapFactory.decodeFile(file.getPath(), o);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    private static void download(String url, File to) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        http.setConnectTimeout(8000);
        http.setReadTimeout(10000);
        File part = new File(to.getPath() + ".part");
        try (InputStream in = http.getInputStream(); OutputStream out = new FileOutputStream(part)) {
            if (http.getResponseCode() != 200) throw new IOException("HTTP " + http.getResponseCode());
            byte[] buffer = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buffer)) > 0) {
                if ((total += n) > BIGGEST) throw new IOException("demasiado grande");
                out.write(buffer, 0, n);
            }
        } finally {
            http.disconnect();
        }
        if (!part.renameTo(to)) throw new IOException("no se pudo guardar");
    }
}
