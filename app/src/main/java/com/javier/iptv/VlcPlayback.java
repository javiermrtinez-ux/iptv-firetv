package com.javier.iptv;

import android.content.Context;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import java.util.ArrayList;
import java.util.List;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.util.HWDecoderUtil;
import org.videolan.libvlc.util.VLCVideoLayout;

/**
 * El reproductor de VLC, el que llevan muchas apps de IPTV: lee las emisiones con su propio código y, si el
 * descodificador del aparato no puede con un canal, lo descodifica él.
 */
final class VlcPlayback implements Playback, MediaPlayer.EventListener {
    /** Lo que guarda antes de enseñar, para aguantar los tirones de la red. */
    private static final int CACHE = 2000;

    private final LibVLC vlc;
    private final MediaPlayer player;
    private final VLCVideoLayout view;
    private final ProgressBar wait;
    private final ViewGroup into;
    private final Listener listener;
    /** Sin el descodificador del aparato: más trabajo para el procesador, pero no depende de un chip que se atasque. */
    private final boolean software;
    private Media media;
    private boolean ready, video;
    private long shown, lost;

    VlcPlayback(Context context, FrameLayout into, Listener listener, boolean software) {
        this.into = into;
        this.listener = listener;
        this.software = software;
        List<String> options = new ArrayList<>();
        options.add("--network-caching=" + CACHE);
        // Las emisiones de IPTV traen a menudo el reloj mal y paquetes descolocados: sin fiarse de ellos va más suave
        options.add("--no-ts-trust-pcr");
        options.add("--no-ts-cc-check");
        options.add("--audio-time-stretch");
        // En los aparatos de Amazon el propio VLC manda usar OpenSL ES: con la salida de sonido normal la imagen se descompasa
        if (HWDecoderUtil.getAudioOutputFromDevice() == HWDecoderUtil.AudioOutput.OPENSLES) options.add("--aout=opensles");
        options.add("--http-reconnect");
        vlc = new LibVLC(context.getApplicationContext(), options);
        vlc.setUserAgent(Store.USER_AGENT, Store.USER_AGENT);
        player = new MediaPlayer(vlc);
        view = new VLCVideoLayout(context);
        view.setFocusable(false);
        into.addView(view, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        wait = new ProgressBar(context);
        wait.setVisibility(View.GONE);
        into.addView(wait, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        player.attachViews(view, null, false, false);
        player.setEventListener(this);
    }

    @Override
    public void open(String url) {
        ready = false;
        video = false;
        shown = lost = 0;
        wait.setVisibility(View.VISIBLE);
        player.stop();
        Media old = media;
        media = new Media(vlc, Uri.parse(url));
        media.setHWDecoderEnabled(!software, false); // el del aparato y, si no puede, el suyo
        media.addOption(":network-caching=" + CACHE);
        media.addOption(":http-reconnect");
        player.setMedia(media);
        if (old != null) old.release();
        player.play();
    }

    @Override public void pause() { player.pause(); }

    @Override public boolean playing() { return player.isPlaying(); }

    @Override public boolean video() { return video; }

    @Override
    public long frames() {
        IMedia.Stats s = media == null ? null : media.getStats();
        if (s != null) {
            shown = s.displayedPictures;
            lost = s.lostPictures;
        }
        return shown;
    }

    @Override
    public float fps() {
        IMedia.VideoTrack t = player.getCurrentVideoTrack();
        return t != null && t.frameRateNum > 0 && t.frameRateDen > 0 ? t.frameRateNum / (float) t.frameRateDen : 0;
    }

    @Override
    public String tech() {
        StringBuilder b = new StringBuilder(software ? "Reproductor VLC por software · " : "Reproductor VLC · ");
        IMedia.VideoTrack t = player.getCurrentVideoTrack();
        if (t == null) b.append("sin imagen");
        else {
            b.append(t.codec).append(' ').append(t.width).append('×').append(t.height);
            if (fps() > 0) b.append(' ').append(Math.round(fps())).append(" fps");
        }
        frames();
        return b.append("\nImágenes perdidas ").append(lost).append(" de ").append(lost + shown).toString();
    }

    @Override
    public List<Track> tracks(boolean subtitles) {
        List<Track> out = new ArrayList<>();
        MediaPlayer.TrackDescription[] all = subtitles ? player.getSpuTracks() : player.getAudioTracks();
        if (all == null) return out;
        int now = subtitles ? player.getSpuTrack() : player.getAudioTrack();
        for (MediaPlayer.TrackDescription t : all) {
            if (t.id < 0) continue; // la de "ninguna"
            // VLC las llama "Track 1 - [Spanish]"
            int a = t.name == null ? -1 : t.name.lastIndexOf('['), b = t.name == null ? -1 : t.name.lastIndexOf(']');
            String name = b > a && a >= 0 ? Texts.language(t.name.substring(a + 1, b)) : "";
            out.add(new Track(t.id, name.isEmpty() ? "Pista " + (out.size() + 1) : name, t.id == now));
        }
        return out;
    }

    @Override
    public void choose(boolean subtitles, int id) {
        if (subtitles) player.setSpuTrack(id);
        else player.setAudioTrack(id);
    }

    @Override
    public void release() {
        player.setEventListener(null);
        player.stop();
        player.detachViews();
        player.release();
        if (media != null) media.release();
        vlc.release();
        into.removeView(view);
        into.removeView(wait);
    }

    @Override
    public void onEvent(MediaPlayer.Event e) {
        switch (e.type) {
            case MediaPlayer.Event.Buffering:
                boolean full = e.getBuffering() >= 100f;
                wait.setVisibility(full ? View.GONE : View.VISIBLE);
                if (full && !ready) {
                    ready = true;
                    listener.onReady();
                } else if (!full && ready) {
                    ready = false;
                    listener.onWaiting();
                }
                break;
            case MediaPlayer.Event.Playing:
                listener.onPlaying(true);
                break;
            case MediaPlayer.Event.Paused:
            case MediaPlayer.Event.Stopped:
                listener.onPlaying(false);
                break;
            case MediaPlayer.Event.Vout:
                video = e.getVoutCount() > 0;
                break;
            case MediaPlayer.Event.EndReached:
                wait.setVisibility(View.GONE);
                listener.onEnded();
                break;
            case MediaPlayer.Event.EncounteredError:
                wait.setVisibility(View.GONE);
                listener.onError("VLC");
                break;
            default:
                break;
        }
    }
}
