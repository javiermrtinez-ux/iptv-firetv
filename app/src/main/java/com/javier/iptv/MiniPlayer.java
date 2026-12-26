package com.javier.iptv;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * El canal en pequeño dentro de la lista: se sigue viendo mientras se elige otro.
 * Solo hay una conexión a la vez: se corta antes de pasar a pantalla completa y al dejar la lista.
 */
final class MiniPlayer implements Playback.Listener {
    private static final int RETRIES = 4;

    private final Activity activity;
    private final Store store;
    private final View card;
    private final FrameLayout frame;
    private final TextView state, name, now, next;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable connect = this::connect, guide = this::guide;
    private Playback player;
    /** Con cuál de los reproductores se está viendo, de Store.PLAYERS. */
    private int kind;
    private List<Channel> list = new ArrayList<>();
    private int index = -1, retries;

    /** Un toque en la tarjeta lo pasa a pantalla completa; el aspa lo quita. */
    MiniPlayer(Activity activity, Store store, Runnable full, Runnable close) {
        this.activity = activity;
        this.store = store;
        card = activity.getLayoutInflater().inflate(R.layout.mini, null);
        frame = card.findViewById(R.id.miniVideo);
        state = card.findViewById(R.id.miniState);
        name = card.findViewById(R.id.miniName);
        now = card.findViewById(R.id.miniNow);
        next = card.findViewById(R.id.miniNext);
        boolean tv = Ui.tv(activity);
        card.setOnClickListener(v -> full.run());
        card.findViewById(R.id.miniHint).setVisibility(tv ? View.VISIBLE : View.GONE);
        View x = card.findViewById(R.id.miniClose);
        x.setVisibility(tv ? View.GONE : View.VISIBLE); // en la tele se quita con Atrás
        x.setOnClickListener(v -> close.run());
    }

    View card() { return card; }

    /** El canal que hay en pequeño, o null. */
    Channel channel() { return index < 0 ? null : list.get(index); }

    /** Si es el canal que hay en pequeño. En algunas listas dos canales comparten dirección: cuenta también el nombre. */
    boolean shows(Channel c) { return index >= 0 && same(list.get(index), c); }

    private static boolean same(Channel a, Channel b) { return a.url.equals(b.url) && a.name.equals(b.name); }

    /** Los canales entre los que se cambia luego a pantalla completa, y por cuál va. */
    List<Channel> list() { return list; }

    int index() { return index; }

    void show(List<Channel> from, int i) {
        list = new ArrayList<>(from);
        index = i;
        retries = 0;
        name.setText(channel().name);
        now.setText(channel().group);
        next.setVisibility(View.GONE);
        guide();
        handler.removeCallbacks(connect);
        release();
        state.setText("Conectando…");
        handler.postDelayed(connect, 300); // un respiro para que la conexión anterior se cierre
    }

    /** Al volver a la lista sigue con lo último que se vio, aunque se cambiara de canal a pantalla completa. */
    void resume(Channel last) {
        if (index < 0) return;
        if (last != null) {
            int i = 0;
            while (i < list.size() && !same(list.get(i), last)) i++;
            if (i == list.size()) list.add(last);
            index = i;
        }
        show(list, index);
    }

    /** Deja el reproductor en marcha para la pantalla completa, que sigue con él sin conectar otra vez. */
    void handOver() {
        handler.removeCallbacksAndMessages(null);
        if (player != null && "En directo".contentEquals(state.getText())) Playback.Handover.leave(player, channel().url, kind);
        else if (player != null) player.release();
        player = null;
        frame.setKeepScreenOn(false);
    }

    /** Corta la conexión sin olvidar el canal. */
    void pause() {
        handler.removeCallbacksAndMessages(null);
        release();
    }

    void close() {
        pause();
        index = -1;
    }

    private void release() {
        if (player != null) player.release();
        player = null;
        frame.setKeepScreenOn(false);
        frame.removeAllViews();
    }

    private void connect() {
        if (index < 0) return;
        release();
        frame.setKeepScreenOn(true);
        kind = store.player();
        // Si se vuelve de verlo a pantalla completa, sigue con ese mismo reproductor, sin conectar otra vez
        player = Playback.Handover.take(channel().url, kind);
        if (player != null) {
            player.move(frame, this);
            onReady();
            return;
        }
        // El mismo reproductor que a pantalla completa; si el de VLC no arranca en este aparato, vale el de siempre
        try {
            player = kind == 0 ? new ExoPlayback(activity, frame, this) : new VlcPlayback(activity, frame, this, kind == 2);
        } catch (RuntimeException | LinkageError e) {
            player = new ExoPlayback(activity, frame, this);
            kind = 0;
        }
        player.open(channel().url);
    }

    /** Lo que echan ahora y después, si la guía tiene el canal; se repasa cada minuto. */
    private void guide() {
        handler.removeCallbacks(guide);
        Channel c = channel();
        if (c == null) return;
        new Thread(() -> {
            List<Programme> found = store.around(c.url);
            handler.post(() -> {
                if (c == channel()) paint(c, found);
            });
        }).start();
        handler.postDelayed(guide, 60_000);
    }

    private void paint(Channel c, List<Programme> found) {
        Programme[] both = Programme.nowNext(found, System.currentTimeMillis());
        Programme first = both[0], second = both[1];
        now.setText(first == null ? c.group : "Ahora · " + first.title + " · hasta las " + Times.hour(first.stop));
        next.setText(second == null ? "" : "Después · " + Times.hour(second.start) + " · " + second.title);
        next.setVisibility(second == null ? View.GONE : View.VISIBLE);
    }

    private void retry() {
        if (index < 0 || player == null) return;
        release();
        boolean again = retries++ < RETRIES;
        state.setText(again ? "Reconectando…" : "No se puede ver");
        if (again) handler.postDelayed(connect, 3000);
    }

    @Override
    public void onReady() {
        retries = 0;
        state.setText("En directo");
        // El idioma elegido en el reproductor vale también aquí; las pistas pueden tardar un momento en saberse
        tracks.run();
        handler.postDelayed(tracks, 3000);
    }

    private final Runnable tracks = this::keepTracks;

    private void keepTracks() {
        if (player != null) Tracks.keep(player, store);
    }

    @Override public void onWaiting() {}

    @Override public void onEnded() { retry(); }

    @Override public void onError(String reason) { retry(); }

    @Override public void onPlaying(boolean playing) {}
}
