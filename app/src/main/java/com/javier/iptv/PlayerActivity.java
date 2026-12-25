package com.javier.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.ui.PlayerView;
import java.util.Collections;

@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends Activity implements Player.Listener {
    private static final int MAX_RETRIES = 5;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideInfo = () -> this.bar.setVisibility(View.GONE);
    private final Runnable hideTech = () -> this.tech.setVisibility(View.GONE);
    private final Runnable reconnect = this::play;
    private final Runnable watch = this::watchPicture;
    /** Cuándo se pintó la última imagen, y cuántas veces seguidas se ha quedado parada. */
    private volatile long lastFrame;
    private long lastFreeze;
    private int freezes;
    /** Para los datos técnicos: descodificador en uso y tropiezos desde que se puso el canal. */
    private String decoder = "";
    private int waits, reconnections, stalls;
    private boolean ready;
    /** Hay un canal en pantalla: los trabajos pesados de fondo esperan, que en un Fire TV se notan en la imagen. */
    static volatile boolean showing;
    private ExoPlayer player;
    private PlayerView view;
    private TextView info, tech;
    private View bar;
    private ImageButton playPause;
    private boolean paused, touchingBar;
    private GestureDetector gestures;
    private int index, retries;

    /** Abre un canal suelto, desde un partido o una notificación. */
    static Intent open(Context c, Channel ch) {
        return new Intent(c, PlayerActivity.class).putExtra("name", ch.name).putExtra("url", ch.url);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String single = getIntent().getStringExtra("url");
        if (single != null) {
            Store.playing = Collections.singletonList(
                    new Channel(getIntent().getStringExtra("name"), "", single, "", ""));
        }
        if (Store.playing.isEmpty()) {
            finish();
            return;
        }
        setContentView(R.layout.player);
        view = findViewById(R.id.player);
        info = findViewById(R.id.info);
        tech = findViewById(R.id.tech);
        bar = findViewById(R.id.bar);
        playPause = findViewById(R.id.playPause);
        playPause.setOnClickListener(v -> toggle());
        findViewById(R.id.previous).setOnClickListener(v -> tune(-1));
        findViewById(R.id.next).setOnClickListener(v -> tune(1));
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                confirm();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (player == null || Math.abs(vy) < Math.abs(vx)) return false;
                tune(vy < 0 ? 1 : -1);
                return true;
            }
        });
        int start = state != null ? state.getInt("index") : getIntent().getIntExtra("index", 0);
        index = Math.max(0, Math.min(start, Store.playing.size() - 1));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("index", index);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (view == null) return;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(Store.USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000);
        DefaultExtractorsFactory extractors = new DefaultExtractorsFactory()
                .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
                        | DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS);
        // Arranca pronto, pero tras un corte espera a tener 10 s guardados para no ir a trompicones
        DefaultLoadControl load = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(30000, 60000, 3000, 10000)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http, extractors))
                .setLoadControl(load)
                // Si el descodificador del aparato falla con un canal, prueba con el siguiente
                .setRenderersFactory(new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .build();
        showing = true;
        player.setVideoFrameMetadataListener((shownUs, releaseNs, format, media) -> lastFrame = SystemClock.elapsedRealtime());
        player.addListener(this);
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onVideoDecoderInitialized(EventTime time, String name, long at, long took) {
                decoder = name;
            }
        });
        view.setPlayer(player);
        tune(0);
    }

    /** Al salir se cierra la conexión: muchos proveedores solo permiten una a la vez. */
    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacksAndMessages(null);
        showing = false;
        if (player != null) {
            view.setPlayer(null);
            player.release();
            player = null;
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
    }

    /** Móvil: un toque muestra u oculta los botones; deslizar arriba o abajo cambia de canal. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (gestures == null) return super.dispatchTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            android.graphics.Rect r = new android.graphics.Rect();
            touchingBar = bar.getVisibility() == View.VISIBLE && bar.getGlobalVisibleRect(r)
                    && r.contains((int) e.getX(), (int) e.getY());
        }
        return touchingBar ? super.dispatchTouchEvent(e) : gestures.onTouchEvent(e);
    }

    /** Ya no lo intenta más por su cuenta. */
    private boolean failed() { return retries > MAX_RETRIES; }

    /** Toque en la pantalla. */
    private void confirm() {
        if (player == null) return;
        if (failed()) tune(0);
        else if (bar.getVisibility() == View.VISIBLE && !paused) {
            hideInfo.run();
            hideTech.run();
        } else {
            showInfo(Store.playing.get(index).name, true);
            showTech();
        }
    }

    /** En directo, seguir después de una pausa es volver a conectar. */
    private void toggle() {
        if (player == null) return;
        if (paused || failed()) {
            tune(0);
            return;
        }
        paused = true;
        hideTech.run();
        handler.removeCallbacks(reconnect);
        player.pause();
        showInfo(Store.playing.get(index).name + "\nEn pausa", false);
    }

    private void tune(int step) {
        int n = Store.playing.size();
        index = ((index + step) % n + n) % n;
        retries = 0;
        freezes = 0;
        waits = reconnections = stalls = 0;
        hideTech.run();
        paused = false;
        showInfo(Store.playing.get(index).name, true);
        play();
    }

    private void play() {
        handler.removeCallbacks(reconnect);
        if (player == null) return;
        ready = false;
        player.stop();
        player.setMediaItem(MediaItem.fromUri(Store.playing.get(index).url));
        player.prepare();
        player.play();
        handler.removeCallbacks(watch);
        handler.postDelayed(watch, 4000);
    }

    /**
     * En algunos aparatos y emisiones la imagen se queda congelada y el sonido sigue. Si con el canal en marcha
     * pasan 4 s sin pintar nada, se vuelve a conectar. Tres veces seguidas como mucho, por si es una radio con foto fija.
     */
    private void watchPicture() {
        handler.postDelayed(watch, 2000);
        long now = SystemClock.elapsedRealtime();
        if (player == null || paused || !player.isPlaying() || player.getVideoFormat() == null) {
            lastFrame = now; // parado o cargando no cuenta
            return;
        }
        if (now - lastFrame < 4000) return;
        if (now - lastFreeze > 60000) freezes = 0;
        lastFreeze = now;
        lastFrame = now;
        stalls++;
        if (freezes++ >= 3) return;
        showInfo(Store.playing.get(index).name + "\nRecuperando la imagen…", true);
        play();
    }

    private void retry(String reason) {
        if (paused) return; // al seguir se conecta de nuevo
        String name = Store.playing.get(index).name;
        reconnections++;
        if (retries++ < MAX_RETRIES) {
            showInfo(name + "\nReconectando…", false);
            handler.postDelayed(reconnect, 2000);
        } else {
            showInfo(name + "\nNo se puede reproducir (" + reason + ")\nPulsa OK o toca la pantalla para reintentar", false);
        }
    }

    @Override
    public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_ENDED) {
            retry("emisión cortada");
        } else if (state == Player.STATE_READY) {
            ready = true;
            if (!paused) showInfo(Store.playing.get(index).name, true);
        } else if (state == Player.STATE_BUFFERING && ready) {
            ready = false; // se ha quedado sin datos con el canal ya en marcha
            waits++;
        }
    }

    @Override
    public void onIsPlayingChanged(boolean playing) {
        // Solo se olvidan los fallos tras 10 s estables, para no reconectar sin fin
        handler.removeCallbacks(stable);
        if (playing) handler.postDelayed(stable, 10000);
    }

    private final Runnable stable = () -> this.retries = 0;

    @Override
    public void onPlayerError(PlaybackException e) {
        retry(e.getErrorCodeName());
    }

    /**
     * Formato, descodificador y tropiezos del canal. Con OK o un toque se ven 15 s arriba a la izquierda:
     * sirven para saber qué falla en cada aparato sin tenerlo delante.
     */
    private void showTech() {
        Format video = player.getVideoFormat(), audio = player.getAudioFormat();
        StringBuilder b = new StringBuilder();
        if (video == null) b.append("Sin imagen");
        else {
            b.append(kind(video.sampleMimeType)).append(' ').append(video.width).append('×').append(video.height);
            if (video.frameRate > 0) b.append(' ').append(Math.round(video.frameRate)).append(" fps");
        }
        if (audio != null) b.append(" · ").append(kind(audio.sampleMimeType));
        if (!decoder.isEmpty()) b.append('\n').append(decoder);
        DecoderCounters c = player.getVideoDecoderCounters();
        if (c != null) {
            c.ensureUpdated();
            int lost = c.droppedBufferCount + c.skippedOutputBufferCount;
            b.append("\nImágenes perdidas ").append(lost).append(" de ").append(lost + c.renderedOutputBufferCount);
        }
        b.append("\nEsperas ").append(waits).append(" · reconexiones ").append(reconnections).append(" · imagen parada ").append(stalls);
        tech.setText(b);
        tech.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideTech);
        handler.postDelayed(hideTech, 15000);
    }

    private static String kind(String mime) {
        if (mime == null) return "?";
        String[][] names = {{"video/avc", "H.264"}, {"video/hevc", "H.265"}, {"video/mpeg2", "MPEG-2"}, {"audio/mp4a-latm", "AAC"},
                {"audio/mpeg-L2", "MP2"}, {"audio/mpeg", "MP3"}, {"audio/ac3", "AC-3"}, {"audio/eac3", "E-AC-3"}};
        for (String[] n : names) if (n[0].equals(mime)) return n[1];
        return mime.substring(mime.indexOf('/') + 1);
    }

    private void showInfo(String text, boolean autoHide) {
        info.setText(text);
        bar.setVisibility(View.VISIBLE);
        boolean stopped = paused || failed();
        playPause.setImageResource(stopped ? R.drawable.ic_play : R.drawable.ic_pause);
        playPause.setContentDescription(stopped ? "Reproducir" : "Pausar");
        handler.removeCallbacks(hideInfo);
        if (autoHide) handler.postDelayed(hideInfo, 4000);
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (player == null) return super.onKeyDown(code, e);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                tune(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                tune(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // Con el mando: OK muestra los botones y otro OK pausa o reproduce
                if (bar.getVisibility() == View.VISIBLE) toggle();
                else confirm();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                toggle();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (paused) toggle();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (!paused) toggle();
                return true;
            default:
                return super.onKeyDown(code, e);
        }
    }
}
