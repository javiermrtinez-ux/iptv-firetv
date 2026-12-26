package com.javier.iptv;

/** En un Fire TV la guía espera mientras hay un canal en pantalla; a un PC le sobra para las dos cosas. */
final class PlayerActivity {
    static volatile boolean showing;

    private PlayerActivity() {}
}
