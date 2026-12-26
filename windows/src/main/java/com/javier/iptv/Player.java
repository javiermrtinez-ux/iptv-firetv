package com.javier.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import com.sun.jna.NativeLibrary;
import java.awt.Canvas;
import java.awt.Color;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.Timer;
import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery;
import uk.co.caprica.vlcj.media.MediaStatistics;
import uk.co.caprica.vlcj.media.VideoTrackInfo;
import uk.co.caprica.vlcj.player.base.MediaPlayer;
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter;
import uk.co.caprica.vlcj.player.base.TrackDescription;
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer;

/**
 * El reproductor de VLC, con las mismas reglas que en Android: reconecta si se corta o si la imagen se queda parada.
 * Todo lo que se lee desde aquí se cambia en el hilo de la pantalla; las órdenes a VLC van en un hilo aparte y en orden.
 */
final class Player {
    /** Lo que guarda antes de enseñar, para aguantar los tirones de la red. */
    private static final int CACHE = 2000;
    private static final int MAX_RETRIES = 5;

    static final class Track {
        final int id;
        final String name;
        final boolean on;

        Track(int id, String name, boolean on) {
            this.id = id;
            this.name = name;
            this.on = on;
        }
    }

    final Canvas screen = new Canvas();
    /** Lo que hay que contar debajo del nombre: "Conectando…", un fallo… Vacío si va bien. */
    String message = "";
    boolean paused, failed;
    int volume;
    boolean muted;

    private final SharedPreferences prefs;
    private final Store store;
    private final Runnable changed;
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vlc");
        t.setDaemon(true);
        return t;
    });
    private final Timer reconnect = new Timer(2000, e -> connect()), stable = new Timer(10000, e -> retries()),
            watch = new Timer(2000, e -> watchPicture());
    private List<Channel> list = new ArrayList<>();
    private int index = -1, retries, freezes;
    /** Cada conexión lleva su número: lo que VLC cuente de una anterior no vale. */
    private int turn;
    private volatile int live;
    private volatile boolean video;
    private boolean started, moved;
    private long frames, lastFrame, lastFreeze;
    private MediaPlayerFactory factory;
    private volatile EmbeddedMediaPlayer vlc;

    Player(Context context, Store store, Runnable changed) {
        this.store = store;
        this.changed = changed;
        prefs = context.getSharedPreferences("iptv", Context.MODE_PRIVATE);
        volume = prefs.getInt("volume", 100);
        screen.setBackground(Color.BLACK);
        reconnect.setRepeats(false);
        stable.setRepeats(false);
    }

    Channel channel() { return index < 0 ? null : list.get(index); }

    boolean shows(Channel c) { return index >= 0 && list.get(index).url.equals(c.url); }

    void play(List<Channel> channels, int which) {
        list = new ArrayList<>(channels);
        index = which;
        tune();
    }

    void step(int by) {
        if (index < 0) return;
        int n = list.size();
        index = ((index + by) % n + n) % n;
        tune();
    }

    /** En directo, seguir después de una pausa es volver a conectar. */
    void toggle() {
        if (index < 0) return;
        if (paused || failed) {
            tune();
            return;
        }
        paused = true;
        message = "En pausa";
        reconnect.stop();
        watch.stop();
        work.execute(() -> vlc.controls().setPause(true));
        changed.run();
    }

    /** Cierra la conexión: muchos proveedores solo permiten una a la vez. */
    void stop() {
        index = -1;
        turn++;
        message = "";
        paused = failed = false;
        reconnect.stop();
        watch.stop();
        stable.stop();
        work.execute(() -> {
            live = 0;
            if (vlc != null) vlc.controls().stop();
        });
        changed.run();
    }

    /** Al cerrar el programa: espera un momento a que la conexión se cierre de verdad. */
    void release() {
        stop();
        work.execute(() -> {
            if (vlc == null) return;
            vlc.release();
            factory.release();
        });
        work.shutdown();
        try {
            work.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void volume(int v) {
        volume = Math.max(0, Math.min(100, v));
        muted = false;
        prefs.edit().putInt("volume", volume).apply();
        sound();
        changed.run();
    }

    void mute() {
        muted = !muted;
        sound();
        changed.run();
    }

    private void sound() {
        int v = muted ? 0 : volume;
        work.execute(() -> {
            if (vlc != null) vlc.audio().setVolume(v);
        });
    }

    private void retries() { retries = 0; }

    private void tune() {
        retries = freezes = 0;
        paused = failed = false;
        stable.stop();
        message = "Conectando…";
        changed.run();
        connect();
    }

    private void connect() {
        reconnect.stop();
        if (index < 0) return;
        int now = ++turn;
        String url = list.get(index).url;
        started = moved = false;
        frames = 0;
        lastFrame = System.currentTimeMillis();
        work.execute(() -> {
            try {
                open();
                live = 0;
                vlc.controls().stop();
                video = false;
                live = now;
                vlc.media().play(url, ":network-caching=" + CACHE, ":http-reconnect");
            } catch (RuntimeException | LinkageError e) {
                Main.log("VLC no arranca", e);
                Ui.later(() -> {
                    if (now != turn) return;
                    failed = true;
                    message = "El reproductor VLC no arranca en este equipo";
                    changed.run();
                });
            }
        });
        watch.restart();
    }

    /** La primera vez, en el hilo de VLC: cargarlo tarda y no debe congelar la ventana. */
    private void open() {
        if (vlc != null) return;
        File own = Main.vlcFolder();
        if (own != null) {
            NativeLibrary.addSearchPath("libvlccore", own.getPath());
            NativeLibrary.addSearchPath("libvlc", own.getPath());
        }
        // Las emisiones de IPTV traen a menudo el reloj mal y paquetes descolocados: sin fiarse de ellos va más suave
        factory = new MediaPlayerFactory((NativeDiscovery) null, "--no-ts-trust-pcr", "--no-ts-cc-check", "--audio-time-stretch",
                "--no-video-title-show", "--no-snapshot-preview", "--stats", "--quiet");
        factory.application().setUserAgent(Store.USER_AGENT, Store.USER_AGENT);
        EmbeddedMediaPlayer p = factory.mediaPlayers().newEmbeddedMediaPlayer();
        p.videoSurface().set(factory.videoSurfaces().newVideoSurface(screen));
        // El ratón y el teclado los atiende la ventana, no VLC
        p.input().enableMouseInputHandling(false);
        p.input().enableKeyInputHandling(false);
        p.events().addMediaPlayerEventListener(new MediaPlayerEventAdapter() {
            private void tell(Runnable what) {
                int from = live;
                if (from == 0) return;
                Ui.later(() -> {
                    if (from == turn && index >= 0) what.run();
                });
            }

            @Override
            public void buffering(MediaPlayer m, float full) {
                tell(() -> {
                    if (paused) return;
                    String say = full >= 100 ? "" : started ? "Cargando…" : "Conectando…";
                    if (full >= 100) started = true;
                    if (!say.equals(message)) {
                        message = say;
                        changed.run();
                    }
                });
            }

            @Override
            public void playing(MediaPlayer m) {
                tell(() -> {
                    sound();
                    stable.restart(); // solo se olvidan los fallos tras 10 s estables, para no reconectar sin fin
                });
            }

            @Override public void videoOutput(MediaPlayer m, int count) { video = count > 0; }

            @Override public void finished(MediaPlayer m) { tell(() -> retry("emisión cortada")); }

            @Override public void error(MediaPlayer m) { tell(() -> retry("el canal no responde")); }
        });
        vlc = p;
    }

    private void retry(String reason) {
        stable.stop();
        if (paused) return;
        if (retries++ < MAX_RETRIES) {
            message = "Reconectando…";
            reconnect.restart();
        } else {
            failed = true;
            watch.stop();
            message = "No se puede reproducir (" + reason + ")";
        }
        changed.run();
    }

    /**
     * Si con el canal en marcha pasan 4 s sin pintar nada, se vuelve a conectar. Tres veces seguidas como mucho, por si
     * es una radio con foto fija.
     */
    private void watchPicture() {
        int from = turn;
        work.execute(() -> {
            if (vlc == null || live != from) return;
            keepTracks();
            MediaStatistics s = vlc.media().info() == null ? null : vlc.media().info().statistics();
            boolean on = vlc.status().isPlaying() && video;
            long painted = s == null ? 0 : s.picturesDisplayed();
            Ui.later(() -> {
                if (from == turn && index >= 0 && !paused) still(on, painted);
            });
        });
    }

    private void still(boolean on, long painted) {
        long now = System.currentTimeMillis();
        boolean still = painted == frames;
        frames = painted;
        if (!on || !still || !moved || !message.isEmpty()) {
            moved |= !still;
            lastFrame = now;
            return;
        }
        if (now - lastFrame < 4000) return;
        if (now - lastFreeze > 60000) freezes = 0;
        lastFreeze = lastFrame = now;
        if (freezes++ >= 3) return;
        message = "Recuperando la imagen…";
        changed.run();
        connect();
    }

    /** Los idiomas del sonido o los subtítulos del canal, con nombres que no se repiten. Solo en el hilo de VLC. */
    private List<Track> tracks(boolean subtitles) {
        List<Track> out = new ArrayList<>();
        int now = subtitles ? vlc.subpictures().track() : vlc.audio().track();
        for (TrackDescription t : subtitles ? vlc.subpictures().trackDescriptions() : vlc.audio().trackDescriptions()) {
            if (t.id() < 0) continue; // la de "ninguna"
            // VLC las llama "Track 1 - [Spanish]"
            String s = t.description() == null ? "" : t.description();
            int a = s.lastIndexOf('['), b = s.lastIndexOf(']');
            String base = b > a && a >= 0 ? Texts.language(s.substring(a + 1, b)) : "", name;
            if (base.isEmpty()) base = "Pista " + (out.size() + 1);
            name = base;
            for (int n = 2; named(out, name) != null; n++) name = base + " " + n;
            out.add(new Track(t.id(), name, t.id() == now));
        }
        return out;
    }

    private static Track named(List<Track> all, String name) {
        for (Track t : all) if (t.name.equals(name)) return t;
        return null;
    }

    /** Pone el idioma y los subtítulos elegidos, si el canal los trae. */
    private void keepTracks() {
        for (boolean subtitles : new boolean[] {false, true}) {
            String want = subtitles ? store.subtitles() : store.audio();
            Track t = want.isEmpty() ? null : named(tracks(subtitles), want);
            if (t != null && !t.on) choose(subtitles, t.id);
        }
    }

    private void choose(boolean subtitles, int id) {
        if (subtitles) vlc.subpictures().setTrack(id);
        else vlc.audio().setTrack(id);
    }

    interface Tracks { void show(List<Track> sound, List<Track> subtitles, String tech); }

    /** Lee las pistas y los datos técnicos del canal y los entrega en el hilo de la pantalla. */
    void askTracks(Tracks to) {
        work.execute(() -> {
            if (vlc == null) return;
            List<Track> sound = tracks(false), subtitles = tracks(true);
            String tech = tech();
            Ui.later(() -> to.show(sound, subtitles, tech));
        });
    }

    /** Se recuerda: los demás canales que traigan ese idioma o esos subtítulos salen igual. null quita los subtítulos. */
    void choose(boolean subtitles, Track t) {
        if (subtitles) store.setSubtitles(t == null ? "" : t.name);
        else store.setAudio(t.name);
        work.execute(() -> choose(subtitles, t == null ? -1 : t.id));
    }

    /** "h264 1920×1080 50 fps · 3 imágenes perdidas de 9000". */
    private String tech() {
        if (vlc.media().info() == null) return "";
        StringBuilder b = new StringBuilder();
        for (VideoTrackInfo v : vlc.media().info().videoTracks()) {
            b.append(v.codecName()).append(' ').append(v.width()).append('×').append(v.height());
            if (v.frameRateBase() > 0) b.append(' ').append(Math.round(v.frameRate() / (float) v.frameRateBase())).append(" fps");
            break;
        }
        MediaStatistics s = vlc.media().info().statistics();
        if (s != null && b.length() > 0) b.append(" · ").append(s.picturesLost()).append(" imágenes perdidas de ").append(s.picturesLost() + s.picturesDisplayed());
        return b.toString();
    }
}
