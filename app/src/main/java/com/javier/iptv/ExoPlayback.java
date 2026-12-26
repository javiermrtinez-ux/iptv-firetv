package com.javier.iptv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import android.content.Context;
import android.view.ViewGroup;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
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

/** El reproductor de siempre: ExoPlayer, con los descodificadores del aparato. */
@OptIn(markerClass = UnstableApi.class)
final class ExoPlayback implements Playback, Player.Listener {
    private final ExoPlayer player;
    private PlayerView view;
    private ViewGroup into;
    private Listener listener;
    private volatile long frames;
    /** En directo casi nunca viene dicho a cuántas imágenes por segundo va el canal: se mide con lo que se pinta. */
    private final long[] gaps = new long[31];
    private int gap;
    private long lastUs;
    private volatile float measured;
    private String decoder = "";
    private boolean ready;

    ExoPlayback(Context context, ViewGroup into, Listener listener) {
        this.into = into;
        this.listener = listener;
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
        // Con el contexto de la aplicación: el reproductor puede pasar de una pantalla a otra y no debe retener ninguna
        Context app = context.getApplicationContext();
        player = new ExoPlayer.Builder(app)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http, extractors))
                .setLoadControl(load)
                // Si el descodificador del aparato falla con un canal, prueba con el siguiente
                .setRenderersFactory(new DefaultRenderersFactory(app).setEnableDecoderFallback(true))
                .build();
        player.setVideoFrameMetadataListener((shownUs, releaseNs, format, media) -> frame(shownUs));
        player.addListener(this);
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onVideoDecoderInitialized(EventTime time, String name, long at, long took) {
                decoder = name;
            }
        });
        place();
    }

    /** La imagen, en la pantalla donde toca ahora. */
    private void place() {
        view = new PlayerView(into.getContext());
        view.setUseController(false);
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
        view.setFocusable(false);
        into.addView(view, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        view.setPlayer(player);
    }

    @Override
    public void move(ViewGroup to, Listener l) {
        listener = l;
        view.setPlayer(null);
        into.removeView(view);
        into = to;
        place();
    }

    @Override
    public void open(String url) {
        ready = false;
        measured = 0;
        player.stop();
        player.setMediaItem(MediaItem.fromUri(url));
        player.prepare();
        player.play();
    }

    @Override public void pause() { player.pause(); }

    @Override public boolean playing() { return player.isPlaying(); }

    @Override public boolean video() { return player.getVideoFormat() != null; }

    @Override public long frames() { return frames; }

    @Override
    public long lost() {
        DecoderCounters c = player.getVideoDecoderCounters();
        if (c == null) return 0;
        c.ensureUpdated();
        return c.droppedBufferCount + c.skippedOutputBufferCount;
    }

    /** Con el tiempo entre una imagen y la siguiente; la mediana, para que no cuenten las que se pierden. */
    private void frame(long shownUs) {
        frames++;
        long d = shownUs - lastUs;
        lastUs = shownUs;
        if (d <= 0 || d > 200_000) return;
        gaps[gap++] = d;
        if (gap < gaps.length) return;
        gap = 0;
        long[] sorted = gaps.clone();
        Arrays.sort(sorted);
        measured = 1_000_000f / sorted[sorted.length / 2];
    }

    @Override
    public float fps() {
        Format video = player.getVideoFormat();
        return video != null && video.frameRate > 0 ? video.frameRate : measured;
    }

    @Override
    public String tech() {
        Format video = player.getVideoFormat(), audio = player.getAudioFormat();
        StringBuilder b = new StringBuilder("Reproductor normal · ");
        if (video == null) b.append("sin imagen");
        else {
            b.append(kind(video.sampleMimeType)).append(' ').append(video.width).append('×').append(video.height);
            if (fps() > 0) b.append(' ').append(Math.round(fps())).append(" fps");
        }
        if (audio != null) b.append(" · ").append(kind(audio.sampleMimeType));
        if (!decoder.isEmpty()) b.append('\n').append(decoder);
        DecoderCounters c = player.getVideoDecoderCounters();
        if (c != null) {
            c.ensureUpdated();
            int lost = c.droppedBufferCount + c.skippedOutputBufferCount;
            b.append("\nImágenes perdidas ").append(lost).append(" de ").append(lost + c.renderedOutputBufferCount);
        }
        return b.toString();
    }

    private static String kind(String mime) {
        if (mime == null) return "?";
        String[][] names = {{"video/avc", "H.264"}, {"video/hevc", "H.265"}, {"video/mpeg2", "MPEG-2"}, {"audio/mp4a-latm", "AAC"},
                {"audio/mpeg-L2", "MP2"}, {"audio/mpeg", "MP3"}, {"audio/ac3", "AC-3"}, {"audio/eac3", "E-AC-3"}};
        for (String[] n : names) if (n[0].equals(mime)) return n[1];
        return mime.substring(mime.indexOf('/') + 1);
    }

    /** El id de una pista: el grupo en el que viene y su puesto dentro de él. */
    @Override
    public List<Track> tracks(boolean subtitles) {
        int type = subtitles ? C.TRACK_TYPE_TEXT : C.TRACK_TYPE_AUDIO;
        List<Track> out = new ArrayList<>();
        List<Tracks.Group> groups = player.getCurrentTracks().getGroups();
        for (int g = 0; g < groups.size(); g++) {
            Tracks.Group group = groups.get(g);
            if (group.getType() != type) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format f = group.getTrackFormat(i);
                String name = Texts.language(f.language);
                if (name.isEmpty() && f.label != null) name = f.label;
                out.add(new Track(g * 1000 + i, name.isEmpty() ? "Pista " + (out.size() + 1) : name, group.isTrackSelected(i)));
            }
        }
        return out;
    }

    @Override
    public void choose(boolean subtitles, int id) {
        int type = subtitles ? C.TRACK_TYPE_TEXT : C.TRACK_TYPE_AUDIO;
        List<Tracks.Group> groups = player.getCurrentTracks().getGroups();
        TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(type);
        if (id < 0 || id / 1000 >= groups.size()) b.setTrackTypeDisabled(type, subtitles);
        else {
            b.setTrackTypeDisabled(type, false)
                    .setOverrideForType(new TrackSelectionOverride(groups.get(id / 1000).getMediaTrackGroup(), id % 1000));
        }
        player.setTrackSelectionParameters(b.build());
    }

    @Override
    public void release() {
        view.setPlayer(null);
        player.release();
        into.removeView(view);
    }

    @Override
    public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_ENDED) listener.onEnded();
        else if (state == Player.STATE_READY) {
            ready = true;
            listener.onReady();
        } else if (state == Player.STATE_BUFFERING && ready) {
            ready = false;
            listener.onWaiting();
        }
    }

    @Override public void onIsPlayingChanged(boolean playing) { listener.onPlaying(playing); }

    @Override public void onPlayerError(PlaybackException e) { listener.onError(e.getErrorCodeName()); }
}
