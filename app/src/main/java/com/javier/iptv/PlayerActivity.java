package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.style.RelativeSizeSpan;
import android.view.Display;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PlayerActivity extends Activity implements Playback.Listener {
    private static final int MAX_RETRIES = 5;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideInfo = () -> this.bar.setVisibility(View.GONE);
    private final Runnable hideTech = () -> this.tech.setVisibility(View.GONE);
    private final Runnable reconnect = this::play;
    private final Runnable watch = this::watchPicture;
    /** Cuántas imágenes iban pintadas y cuándo se pintó la última, y cuántas veces seguidas se ha quedado parada. */
    private long frames, lastFrame, lastFreeze;
    private int freezes;
    private boolean moved, matchScreen;
    /** Para los datos técnicos: tropiezos desde que se puso el canal. */
    private int waits, reconnections, stalls;
    /** Para los datos técnicos: cuándo se pidió el canal, lo que tardó en arrancar y el procesador gastado hasta entonces. */
    private long opened, startup = -1, cpu, base;
    /** Mira diez veces por segundo si ya se ha pintado la primera imagen del canal, para saber lo que tarda en arrancar. */
    private final Runnable first = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            if (player == null || now - opened > 60000) return;
            if (player.frames() > base) startup = now - opened;
            else handler.postDelayed(this, 100);
        }
    };
    /** Hay un canal en pantalla: los trabajos pesados de fondo esperan, que en un Fire TV se notan en la imagen. */
    static volatile boolean showing;
    /** El último canal que se ha visto aquí: al volver a la lista sigue en pequeño. */
    static Channel last;
    private Playback player;
    private FrameLayout view;
    private TextView info, tech;
    private View bar;
    private ImageButton playPause;
    private boolean paused, touchingBar;
    private AlertDialog choosing;
    private Store store;
    /** Lo que echan ahora y después en el canal, para la barra; vacío si la guía no lo tiene. */
    private String guide = "";
    /** Si la barra enseña solo el nombre del canal, sin un aviso debajo. */
    private boolean plain;
    private GestureDetector gestures;
    private int index, retries, kind;
    /** Los reproductores que ya han ido mal con este canal, para no dar vueltas entre ellos. */
    private int tried;
    /** El reproductor al que se acaba de cambiar aún no ha demostrado que va bien: entonces se recuerda. */
    private boolean unproven;
    /** Imágenes pintadas y perdidas, y la hora, al empezar el tramo en el que se mira si el canal va a tirones. */
    private long spanFrames, spanLost, spanAt;
    private static final int START = 12000, SPAN = 30000, TOO_MANY_LOST = 20;

    /** Abre un canal suelto, desde un partido o una notificación. */
    static Intent open(Context c, Channel ch) {
        return new Intent(c, PlayerActivity.class).putExtra("name", ch.name).putExtra("url", ch.url);
    }

    @Override
    protected void attachBaseContext(Context base) { super.attachBaseContext(Look.wrap(base)); }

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
        store = new Store(this);
        view = findViewById(R.id.player);
        info = findViewById(R.id.info);
        tech = findViewById(R.id.tech);
        bar = findViewById(R.id.bar);
        playPause = findViewById(R.id.playPause);
        playPause.setOnClickListener(v -> toggle());
        findViewById(R.id.previous).setOnClickListener(v -> tune(-1));
        findViewById(R.id.next).setOnClickListener(v -> tune(1));
        findViewById(R.id.tracks).setOnClickListener(v -> chooseTracks());
        // Los botones son para el dedo: ImageButton se pone a sí mismo el foco aunque el diseño diga que no, y entonces OK
        // con el mando pulsaba «canal anterior» en vez de pausar o reintentar
        for (int id : new int[] {R.id.previous, R.id.playPause, R.id.next, R.id.tracks}) findViewById(id).setFocusable(false);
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
        matchScreen = Ui.tv(this); // la tele se pone sola al ritmo del canal
        showing = true;
        kind = new Store(this).player();
        // Si viene de verlo en pequeño en la lista, sigue con ese mismo reproductor, sin conectar otra vez
        player = Playback.Handover.take(Store.playing.get(index).url, kind);
        if (player != null) {
            player.move(view, this);
            tune(0, false);
            return;
        }
        // El reproductor se elige en Más; si el de VLC no arranca en este aparato, vale el de siempre
        try {
            player = kind == 0 ? new ExoPlayback(this, view, this) : new VlcPlayback(this, view, this, kind == 2);
        } catch (RuntimeException | LinkageError e) {
            player = new ExoPlayback(this, view, this);
            kind = 0;
        }
        tune(0);
    }

    /** Al volver a la lista el canal sigue allí en pequeño: la conexión se suelta ya, sin esperar a onStop. */
    @Override
    protected void onPause() {
        super.onPause();
        if (isFinishing()) close();
    }

    @Override
    protected void onStop() {
        super.onStop();
        close();
    }

    /** Al salir se cierra la conexión: muchos proveedores solo permiten una a la vez. */
    private void close() {
        handler.removeCallbacksAndMessages(null);
        showing = false;
        if (choosing != null) choosing.dismiss();
        if (player != null) {
            // Al volver a la lista, donde el canal sigue en pequeño, se le deja el reproductor en marcha
            if (isFinishing() && !paused && getIntent().getBooleanExtra("mini", false) && player.playing()) {
                Playback.Handover.leave(player, Store.playing.get(index).url, kind);
            } else {
                player.release();
            }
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

    private void tune(int step) { tune(step, true); }

    /** connect: falso cuando el reproductor ya viene con el canal en marcha. */
    private void tune(int step, boolean connect) {
        int n = Store.playing.size();
        index = ((index + step) % n + n) % n;
        if (step != 0) {
            guide = "";
            tried = 0;
        }
        retries = 0;
        freezes = 0;
        waits = reconnections = stalls = 0;
        hideTech.run();
        paused = false;
        last = Store.playing.get(index);
        showInfo(last.name, true);
        loadGuide();
        if (connect) {
            play();
            return;
        }
        opened = SystemClock.elapsedRealtime();
        startup = 0;
        spanAt = 0;
        cpu = android.os.Process.getElapsedCpuTime();
        moved = false;
        frames = player.frames();
        handler.removeCallbacks(watch);
        handler.postDelayed(watch, 4000);
    }

    private void play() {
        handler.removeCallbacks(reconnect);
        if (player == null) return;
        moved = false;
        opened = SystemClock.elapsedRealtime();
        startup = -1;
        cpu = android.os.Process.getElapsedCpuTime();
        player.open(Store.playing.get(index).url);
        base = player.frames();
        spanAt = 0;
        handler.removeCallbacks(first);
        handler.postDelayed(first, 100);
        frames = player.frames(); // desde aquí se cuenta si la imagen avanza
        handler.removeCallbacks(watch);
        handler.postDelayed(watch, 4000);
    }

    /**
     * En algunos aparatos y emisiones la imagen se queda congelada y el sonido sigue. Si con el canal en marcha
     * pasan 4 s sin pintar nada, se vuelve a conectar. Tres veces seguidas como mucho, por si es una radio con foto fija.
     */
    private void watchPicture() {
        handler.postDelayed(watch, 2000);
        if (player != null) Tracks.keep(player, store);
        long now = SystemClock.elapsedRealtime(), painted = player == null ? 0 : player.frames();
        boolean still = painted == frames;
        frames = painted;
        if (smooth(now, painted)) return;
        // En la tele, la pantalla al ritmo del canal; mientras cambia no se pinta y no cuenta como imagen parada
        if (matchScreen && moved && !still && matchScreen(player.fps())) moved = false;
        // Parado o cargando no cuenta, ni un reproductor que no dice cuántas imágenes lleva
        if (player == null || paused || !player.playing() || !player.video() || !still || !moved) {
            moved |= !still;
            lastFrame = now;
            return;
        }
        if (now - lastFrame < 4000) return;
        if (now - lastFreeze > 60000) freezes = 0;
        lastFreeze = now;
        lastFrame = now;
        stalls++;
        if (stalls >= 2 && optimize(true)) return; // se para una y otra vez: con otro reproductor puede ir bien
        if (freezes++ >= 3) return;
        showInfo(Store.playing.get(index).name + "\nRecuperando la imagen…", true);
        play();
    }

    /**
     * Pide a la tele el ritmo que le va al canal, si no lo tiene ya. Devuelve si lo ha pedido: la pantalla se queda
     * en negro un par de segundos. Al salir del reproductor el aparato vuelve solo a su ritmo de siempre.
     */
    private boolean matchScreen(float fps) {
        if (Build.VERSION.SDK_INT < 23) return false;
        Display display = getWindowManager().getDefaultDisplay();
        Display.Mode now = display.getMode();
        Display.Mode[] all = display.getSupportedModes();
        float[] rates = new float[all.length];
        for (int i = 0; i < all.length; i++) {
            boolean sameSize = all[i].getPhysicalWidth() == now.getPhysicalWidth() && all[i].getPhysicalHeight() == now.getPhysicalHeight();
            rates[i] = sameSize ? all[i].getRefreshRate() : 0;
        }
        float want = Screen.pick(now.getRefreshRate(), rates, fps);
        WindowManager.LayoutParams p = getWindow().getAttributes();
        for (int i = 0; want > 0 && i < all.length; i++) {
            if (rates[i] != want) continue;
            if (p.preferredDisplayModeId == all[i].getModeId()) return false; // ya pedido: el aparato no ha querido o está en ello
            p.preferredDisplayModeId = all[i].getModeId();
            getWindow().setAttributes(p);
            return true;
        }
        return false;
    }

    /** Lo que echan ahora y después, si la guía tiene el canal: sale en la barra, debajo del nombre. */
    private void loadGuide() {
        Channel c = last;
        new Thread(() -> {
            Programme[] p = Programme.nowNext(store.around(c.url), System.currentTimeMillis());
            String now = p[0] == null ? "" : "Ahora · " + p[0].title + " · hasta las " + Times.hour(p[0].stop);
            String next = p[1] == null ? "" : "Después · " + Times.hour(p[1].start) + " · " + p[1].title;
            handler.post(() -> {
                if (player == null || c != last) return;
                guide = now.isEmpty() || next.isEmpty() ? now + next : now + "\n" + next;
                if (plain && bar.getVisibility() == View.VISIBLE) info.setText(named(c.name));
            });
        }).start();
    }

    /** El nombre del canal y, debajo y más pequeño, lo que echan. */
    private CharSequence named(String name) {
        if (guide.isEmpty()) return name;
        SpannableString s = new SpannableString(name + "\n" + guide);
        s.setSpan(new RelativeSizeSpan(0.72f), name.length(), s.length(), 0);
        return s;
    }

    /** Idioma del sonido y subtítulos del canal que se ve: con el botón de la barra o, en el mando, con el de menú. */
    private void chooseTracks() {
        if (player == null) return;
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (Playback.Track t : Tracks.of(player, false)) {
            labels.add("Sonido: " + t.name + (t.on ? "  ✓" : ""));
            actions.add(() -> {
                store.setAudio(t.name);
                player.choose(false, t.id);
            });
        }
        List<Playback.Track> subtitles = Tracks.of(player, true);
        boolean reading = false;
        for (Playback.Track t : subtitles) reading |= t.on;
        labels.add(subtitles.isEmpty() ? "Subtítulos: este canal no trae" : "Subtítulos: no" + (reading ? "" : "  ✓"));
        actions.add(() -> {
            store.setSubtitles("");
            player.choose(true, -1);
        });
        for (Playback.Track t : subtitles) {
            labels.add("Subtítulos: " + t.name + (t.on ? "  ✓" : ""));
            actions.add(() -> {
                store.setSubtitles(t.name);
                player.choose(true, t.id);
            });
        }
        choosing = new AlertDialog.Builder(this).setTitle("Sonido y subtítulos")
                .setItems(labels.toArray(new String[0]), (d, n) -> {
                    if (player == null) return;
                    actions.get(n).run();
                    // Se recuerda: los demás canales que traigan ese idioma o esos subtítulos salen igual
                    showInfo(Store.playing.get(index).name + "\n" + labels.get(n).replace("  ✓", "")
                            + (subtitles.isEmpty() && n == labels.size() - 1 ? "" : "\nTambién en los demás canales"), true);
                }).show();
    }

    /**
     * Mira si el canal va bien con este reproductor y, si no, cambia a otro. Devuelve si ha cambiado. Va mal si a los
     * 12 s no ha pintado nada, o si en medio minuto pierde una de cada cinco imágenes (se ve a tirones).
     */
    private boolean smooth(long now, long painted) {
        if (player == null || paused) return false;
        if (startup < 0 && now - opened > START && (!player.playing() || player.video())) {
            if (optimize(true)) return true;
            opened = now; // no queda otro: que no lo intente cada dos segundos
        }
        if (startup < 0) return false;
        long lost = player.lost();
        if (spanAt == 0 || painted < spanFrames) {
            spanAt = now;
            spanFrames = painted;
            spanLost = lost;
        } else if (now - spanAt >= SPAN) {
            long shown = painted - spanFrames, missed = lost - spanLost;
            spanAt = 0;
            if (shown + missed >= 250 && missed * 100 / (shown + missed) > TOO_MANY_LOST) return optimize(true);
            if (unproven && shown > 0) { // medio minuto fino: este es el que le va al aparato
                unproven = false;
                store.setPlayerAuto(kind);
            }
        }
        return false;
    }

    /**
     * Cambia al siguiente reproductor que no haya ido mal con este canal, y lo dice sin tecnicismos. No lo hace si el
     * reproductor se eligió a mano en el menú. Devuelve si ha cambiado. remember: si va bien, se queda como el de este
     * aparato; no cuando el cambio es porque el canal no conecta, que suele ser cosa del canal y no del reproductor.
     */
    private boolean optimize(boolean remember) {
        if (player == null || store.playerChosen()) return false;
        tried |= 1 << kind;
        int all = (1 << Store.PLAYERS.length) - 1;
        if ((tried & all) == all) return false;
        player.release(); // VLC pinta en la misma pantalla: primero se va el que hay
        player = null;
        for (int i = 1; i < Store.PLAYERS.length && player == null; i++) {
            int next = (kind + i) % Store.PLAYERS.length;
            if ((tried & 1 << next) != 0) continue;
            try {
                player = next == 0 ? new ExoPlayback(this, view, this) : new VlcPlayback(this, view, this, next == 2);
                kind = next;
            } catch (RuntimeException | LinkageError e) {
                tried |= 1 << next; // este aparato no puede con él
            }
        }
        boolean changed = player != null;
        if (!changed) { // no ha arrancado ninguno más: sigue con el de siempre
            player = new ExoPlayback(this, view, this);
            kind = 0;
        }
        unproven = changed && remember;
        retries = 0;
        freezes = 0;
        stalls = 0;
        if (changed) {
            android.util.Log.i("MiIPTV", "optimizando el rendimiento: reproductor " + Store.PLAYERS[kind]);
            showInfo(Store.playing.get(index).name + "\nOptimizando el rendimiento…", true);
        }
        play();
        return changed;
    }

    private void retry(String reason) {
        if (paused || player == null) return; // al seguir se conecta de nuevo; y al salir ya no es cosa de esta pantalla
        String name = Store.playing.get(index).name;
        reconnections++;
        if (retries++ < MAX_RETRIES) {
            showInfo(name + "\nReconectando…", false);
            handler.postDelayed(reconnect, 2000);
        } else if (optimize(false)) {
            // con otro reproductor
        } else {
            showInfo(name + "\nNo se puede reproducir (" + reason + ")\nPulsa OK o toca la pantalla para reintentar", false);
        }
    }

    @Override
    public void onReady() {
        if (player != null && !paused) showInfo(Store.playing.get(index).name, true);
    }

    @Override
    public void onWaiting() { waits++; }

    @Override
    public void onEnded() { retry("emisión cortada"); }

    @Override
    public void onPlaying(boolean playing) {
        // Solo se olvidan los fallos tras 10 s estables, para no reconectar sin fin
        handler.removeCallbacks(stable);
        if (playing) handler.postDelayed(stable, 10000);
    }

    private final Runnable stable = () -> this.retries = 0;

    @Override
    public void onError(String reason) { retry(reason); }

    /**
     * Formato, descodificador y tropiezos del canal. Con OK o un toque se ven 15 s arriba a la izquierda:
     * sirven para saber qué falla en cada aparato sin tenerlo delante.
     */
    private void showTech() {
        // Lo que cuesta este reproductor en este aparato: lo que tardó en arrancar el canal, el procesador que gasta la app
        // desde entonces (100 % es un núcleo entero) y la memoria que ocupa
        long time = Math.max(1, SystemClock.elapsedRealtime() - opened);
        String cost = "\nArranque " + (startup < 0 ? "…" : String.format(java.util.Locale.ROOT, "%.1f s", startup / 1000f))
                + " · procesador " + (android.os.Process.getElapsedCpuTime() - cpu) * 100 / time + " %"
                + " · memoria " + android.os.Debug.getPss() / 1024 + " MB";
        tech.setText(player.tech() + "\nPantalla a " + Math.round(getWindowManager().getDefaultDisplay().getRefreshRate()) + " Hz" + cost + "\nEsperas " + waits + " · reconexiones " + reconnections + " · imagen parada " + stalls);
        tech.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideTech);
        handler.postDelayed(hideTech, 15000);
    }

    private void showInfo(String text, boolean autoHide) {
        plain = text.indexOf('\n') < 0;
        info.setText(plain ? named(text) : text);
        bar.setVisibility(View.VISIBLE);
        boolean stopped = paused || failed();
        playPause.setImageResource(stopped ? R.drawable.ic_play : R.drawable.ic_pause);
        playPause.setContentDescription(stopped ? "Reproducir" : "Pausar");
        handler.removeCallbacks(hideInfo);
        if (autoHide) handler.postDelayed(hideInfo, plain && !guide.isEmpty() ? 7000 : 4000); // con más que leer, más rato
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
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_CAPTIONS:
                chooseTracks();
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
