package com.javier.iptv;

/** Un reproductor de canales: el de siempre (ExoPlayer) o el de VLC, que aguanta mejor algunas emisiones. */
interface Playback {
    /** Una pista de sonido (un idioma) o de subtítulos de la emisión. */
    final class Track {
        final int id;
        final String name;
        /** Si es la que suena o la que se lee ahora. */
        final boolean on;

        Track(int id, String name, boolean on) {
            this.id = id;
            this.name = name;
            this.on = on;
        }
    }

    /** Lo que el reproductor cuenta a la pantalla, siempre en el hilo principal. */
    interface Listener {
        /** El canal ya está en marcha. */
        void onReady();

        /** Se ha quedado sin datos con el canal ya en marcha. */
        void onWaiting();

        void onEnded();

        void onError(String reason);

        void onPlaying(boolean playing);
    }

    /**
     * Se muda a otra pantalla sin cortar la conexión: del recuadro de la lista a la pantalla completa, o al revés.
     * Desde ahí cuenta lo que pasa a "listener".
     */
    void move(android.view.ViewGroup into, Listener listener);

    /** Corta lo que hubiera y conecta de nuevo. */
    void open(String url);

    void pause();

    boolean playing();

    /** Si la emisión lleva imagen. */
    boolean video();

    /** Imágenes pintadas, para notar si la imagen se queda parada con el sonido en marcha. */
    long frames();

    /** Imágenes que no ha llegado a pintar: muchas, y el canal se ve a tirones. */
    long lost();

    /** Imágenes por segundo de la emisión, o 0 si aún no se sabe. */
    float fps();

    /** Formato, descodificador e imágenes perdidas, en una o varias líneas. */
    String tech();

    /** Los idiomas del sonido, o los subtítulos, que trae el canal en marcha. */
    java.util.List<Track> tracks(boolean subtitles);

    /** Cambia de idioma o de subtítulos; con subtítulos, un id negativo los quita. */
    void choose(boolean subtitles, int id);

    /** Al salir se cierra la conexión: muchos proveedores solo permiten una a la vez. */
    void release();

    /**
     * El reproductor en marcha que una pantalla deja a la siguiente. Si nadie lo recoge enseguida, o lo que se va a
     * ver es otro canal o con otro reproductor, se cierra: no se queda ninguna conexión abierta sin pantalla.
     */
    final class Handover {
        private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
        private static final Runnable DROP = Handover::drop;
        private static Playback player;
        private static String url;
        private static int kind;

        private Handover() {}

        static void leave(Playback p, String address, int which) {
            drop();
            player = p;
            url = address;
            kind = which;
            MAIN.postDelayed(DROP, 4000);
        }

        /** El que se dejó, si es justo ese canal con ese reproductor; si no, null. */
        static Playback take(String address, int which) {
            Playback p = player;
            if (p == null || !address.equals(url) || which != kind) {
                drop();
                return null;
            }
            MAIN.removeCallbacks(DROP);
            player = null;
            return p;
        }

        static void drop() {
            MAIN.removeCallbacks(DROP);
            if (player != null) player.release();
            player = null;
        }
    }
}
