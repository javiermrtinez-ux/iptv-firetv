package com.javier.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    static final String ALL = "Todos los canales";
    static final String FAV = "★ Favoritos";

    private Store store;
    private View setup, browser, progress;
    private EditText search, setupName;
    private Button retry;
    private Button countryButton;
    private TextView status, setupTitle, setupText, setupCode;
    private ListView groupList, channelList;
    private android.widget.Button folderBack;
    /** En el móvil: hay una carpeta abierta y se ven sus canales; si no, el listado de carpetas. */
    private boolean opened;
    /** Canales de cada carpeta que echan algo en directo ahora mismo. */
    private Map<String, Integer> lives = new HashMap<>();
    /** Las carpetas del país elegido, por tipos. */
    private Folders folders = new Folders(new ArrayList<>(), false);
    /** Si ya se ha abierto la app desde que está en memoria: al volver a pintarse sigue donde estaba, no empieza otra vez. */
    private static boolean begun;
    /** Falta ponerla en lo que se haya elegido para abrirla, y el canal que hay que poner al hacerlo. */
    private boolean beginning;
    private Channel startChannel;
    private Rows<String> groupRows;
    private Rows<Channel> channelRows;
    private MiniPlayer mini;
    private List<String> groups = new ArrayList<>();

    private List<Channel> everything = new ArrayList<>(); // toda la lista
    private Map<String, String> icons = new HashMap<>(); // el logo de cada canal, por su dirección
    private Map<String, Programme> onAir = new HashMap<>(); // lo que echa ahora cada canal, por su dirección
    private boolean airBusy;
    private boolean guideBusy, guideAgain;
    private List<Channel> all = new ArrayList<>(); // los del país elegido
    private List<Channel> shown = new ArrayList<>();
    private Set<String> favorites, starred;
    private String group = ALL, shownCountry = "";
    private boolean loading, syncing, visible;
    /** Por qué no hay canales, para decirlo donde iría el número, y si hay que volver a pedir la lista al acabar el intento en marcha. */
    private String problem = "";
    private boolean reload, vpnOn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::sync;
    private final Runnable air = this::loadAir;

    @Override
    protected void attachBaseContext(Context base) { super.attachBaseContext(Look.wrap(base)); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Un fallo guardado que no llegó a enseñarse (pasó con la app en segundo plano) sale al abrirla
        if (Crash.pending(this)) startActivity(new Intent(this, CrashActivity.class));
        // Solo para las pruebas: comprobar que un fallo se enseña en pantalla y sin direcciones
        if (getIntent().getBooleanExtra("fallo", false)) {
            throw new IllegalStateException("Fallo de prueba http://usuario:clave@ejemplo.test/lista?username=u&password=p");
        }
        setContentView(R.layout.main);
        store = new Store(this);
        favorites = store.favorites();
        starred = store.starred();
        setup = findViewById(R.id.setup);
        browser = findViewById(R.id.browser);
        progress = findViewById(R.id.progress);
        setupTitle = findViewById(R.id.setupTitle);
        setupText = findViewById(R.id.setupText);
        setupCode = findViewById(R.id.setupCode);
        setupName = findViewById(R.id.setupName);
        retry = findViewById(R.id.retry);
        search = findViewById(R.id.search);
        status = findViewById(R.id.status);
        groupList = findViewById(R.id.groups);
        channelList = findViewById(R.id.channels);
        folderBack = findViewById(R.id.folderBack);
        folderBack.setOnClickListener(v -> closeFolder());
        beginning = state == null || !begun || state.getBoolean("beginning"); // Android puede rehacer la pantalla antes de que llegue la lista
        begun = true;
        if (!beginning) {
            opened = state.getBoolean("opened");
            group = state.getString("group", ALL);
        }
        groupRows = new Rows<>(this, (name, r) -> {
            if (name.startsWith(KIND)) { // un rótulo: "DEPORTES"
                r.title = name.substring(1).toUpperCase(Locale.ROOT);
                r.label = true;
                if (!name.equals(TOP)) starBadge(r, name.substring(1));
                return;
            }
            r.title = label(name);
            r.active = name.equals(group) && (opened || groupList.getVisibility() == View.VISIBLE && channelList.getVisibility() == View.VISIBLE);
            r.icon = icon(folders, name);
            r.lime = true;
            int n = name.equals(FAV) ? favoritesShown() : name.equals(ALL) ? all.size() : folders.size(name);
            Integer live = lives.get(name);
            if (!name.equals(FAV) && !name.equals(ALL)) starBadge(r, name);
            r.detail = (n == 1 ? "1 canal" : n + " canales") + (live == null ? "" : " · " + live + " en directo");
        });
        channelRows = new Rows<>(this, (c, r) -> {
            r.tile = Rows.initials(c.name);
            String icon = icons.get(c.url);
            r.image = icon != null ? icon : c.logo;
            r.title = c.name;
            r.active = mini.shows(c);
            Programme now = onAir.get(c.url);
            long time = System.currentTimeMillis();
            if (r.active) {
                r.detail = "▶ Viendo ahora";
            } else if (now != null && now.stop > time) {
                r.detail = now.title;
                r.until = "hasta " + Times.hour(now.stop);
                r.progress = (int) (1000 * (time - now.start) / Math.max(1, now.stop - now.start));
            } else {
                r.detail = c.group;
            }
            boolean fav = favorites.contains(c.key());
            r.badge = fav ? "★" : "☆";
            if (fav) {
                r.badgeText = R.color.warn;
                r.badgeBack = R.color.warn_bg;
            }
            r.badgeClick = () -> favorite(c);
        });
        mini = new MiniPlayer(this, store, this::full, this::closeMini);
        arrange(getResources().getConfiguration());
        groupList.setAdapter(groupRows);
        channelList.setAdapter(channelRows);

        retry.setOnClickListener(v -> {
            if (setupName.getVisibility() == View.VISIBLE) request();
            else sync();
        });
        setupName.setOnEditorActionListener((v, action, key) -> {
            request();
            return true;
        });
        findViewById(R.id.admin).setOnClickListener(v -> openAdmin());
        countryButton = findViewById(R.id.country);
        countryButton.setOnClickListener(v -> chooseCountry());
        findViewById(R.id.guideButton).setOnClickListener(v -> startActivity(new Intent(this, GuideActivity.class)));
        findViewById(R.id.searchButton).setOnClickListener(v -> toggleSearch());
        findViewById(R.id.more).setOnClickListener(v -> {
            // Administración y lo suyo solo le salen a quien ya ha entrado como administrador en este dispositivo
            boolean admin = !store.adminToken().isEmpty();
            List<String> options = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            options.add("Actualizar lista");
            actions.add(() -> load(store.url(), false));
            options.add("Al abrir: " + StartPicker.title(store));
            actions.add(() -> {
                if (everything.isEmpty()) toast("Primero tiene que cargarse la lista");
                else new StartPicker(this, store, everything, all, folders).show();
            });
            options.add("Reproductor: " + (store.playerChosen() ? Store.PLAYERS[store.player()] : "automático"));
            actions.add(this::choosePlayer);
            options.add("Aspecto: " + Look.NAMES[Look.chosen(this)]);
            actions.add(this::chooseLook);
            if (admin) {
                options.add("Administración");
                actions.add(this::openAdmin);
            }
            if (admin && !Ui.tv(this)) { // en la tele no hay con qué compartir
                options.add("Compartir nombres de canales");
                actions.add(this::shareNames);
            }
            if (Update.available(this)) {
                options.add("Instalar versión " + store.latestName());
                actions.add(() -> Update.start(this));
            } else {
                options.add("Buscar versión nueva");
                actions.add(() -> Update.check(this));
            }
            options.add("Licencias");
            actions.add(this::licences);
            new AlertDialog.Builder(this).setTitle("Versión " + Update.installedName(this))
                    .setItems(options.toArray(new String[0]), (d, n) -> actions.get(n).run()).show();
        });
        // Entrada discreta para que el administrador entre en un dispositivo que ya ve canales
        findViewById(R.id.more).setOnLongClickListener(v -> {
            openAdmin();
            return true;
        });
        groupList.setOnItemClickListener((p, v, i, id) -> {
            if (groups.get(i).startsWith(KIND)) return;
            chooseGroup(groups.get(i));
            channelList.requestFocus();
        });
        groupList.setOnItemLongClickListener((p, v, i, id) -> starMenu(groups.get(i)));
        // Un toque pone el canal en pequeño sin salir de la lista; otro en el mismo, a pantalla completa
        channelList.setOnItemClickListener((p, v, i, id) -> {
            if (mini.shows(shown.get(i))) {
                full();
            } else {
                startChannel = null;
                mini.show(shown, i);
                placeMini();
            }
        });
        channelList.setOnItemLongClickListener((p, v, i, id) -> {
            favorite(shown.get(i));
            return true;
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) { refresh(); }
        });

        View vpn = findViewById(R.id.vpnButton);
        vpn.setOnClickListener(v -> Vpn.toggle(this));
        vpn.setOnFocusChangeListener((v, focused) -> paintVpn());
        Alerts.schedule(this);
        AdminJob.schedule(this);
        if (store.url().isEmpty()) showSetup("Conectando…", "Un momento");
        else {
            showChannels(new ArrayList<>()); // la pantalla se abre ya, con el botón de la VPN a mano
            load(store.url(), true);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        // En el aparato del administrador se abre antes su pantalla de inicio, que taparía lo que se dijera aquí:
        // lo de la actualización se retoma al volver de ella
        if (!HomeActivity.watching && !store.adminToken().isEmpty()) {
            startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } else {
            Update.resume(this);
        }
        visible = true;
        // El canal que había en pequeño sigue; si se vio otro a pantalla completa, con ese
        if (mini.channel() != null) {
            mini.resume(PlayerActivity.last);
            placeMini();
        }
        PlayerActivity.last = null;
        playStart();
        loadIcons();
        loadAir();
        // El país también se cambia desde la guía
        if (!everything.isEmpty() && !shownCountry.equals(store.country())) showChannels(everything);
        Vpn.listener = this::showVpn;
        showVpn();
        sync();
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        mini.pause();
        Vpn.listener = null;
        handler.removeCallbacks(poll);
        handler.removeCallbacks(air);
    }

    /** Para ajustar la búsqueda en la guía: un archivo con los nombres y grupos de los canales, sin sus direcciones. */
    private void shareNames() {
        new Thread(() -> {
            try {
                int count = store.writeNames(NamesProvider.file(this));
                runOnUiThread(() -> {
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_STREAM, NamesProvider.URI)
                            .putExtra(Intent.EXTRA_SUBJECT, "Canales de Lemonade (" + count + ")")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    send.setClipData(android.content.ClipData.newRawUri(NamesProvider.NAME, NamesProvider.URI));
                    startActivity(Intent.createChooser(send, "Enviar los nombres de " + count + " canales"));
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("No se han podido preparar los nombres"));
            }
        }).start();
    }

    /** Desde el menú: abre el buscador de canales, o lo cierra vaciándolo. */
    private void toggleSearch() {
        boolean open = search.getVisibility() != View.VISIBLE;
        search.setVisibility(open ? View.VISIBLE : View.GONE);
        InputMethodManager keys = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (open) {
            // Un momento después: el teclado no sale hasta que el menú se ha cerrado del todo
            search.postDelayed(() -> {
                search.requestFocus();
                keys.showSoftInput(search, 0);
            }, 250);
        } else {
            search.setText("");
            keys.hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
    }

    /** Verde encendida, rojo apagada y ámbar mientras conecta; con el foco del mando, borde. */
    private void paintVpn() {
        View v = findViewById(R.id.vpnButton);
        int color = getResources().getColor(Vpn.state == Vpn.ON ? R.color.vpn_on : Vpn.state == Vpn.OFF ? R.color.vpn_off : R.color.vpn_wait);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(Ui.dp(this, 20));
        pill.setColor(color);
        pill.setStroke(Ui.dp(this, 3), v.isFocused() ? getResources().getColor(R.color.fg) : color);
        v.setBackground(pill);
    }

    /** El botón de la VPN, arriba junto al logo: un escudo de color. Solo si el administrador ha puesto una VPN. */
    private void showVpn() {
        boolean has = Vpn.ready(this) && !store.vpn().isEmpty();
        if (has) Vpn.listen(this);
        int shown = has ? View.VISIBLE : View.GONE;
        boolean on = Vpn.state == Vpn.ON, off = Vpn.state == Vpn.OFF;
        if (!Vpn.problem.isEmpty()) {
            toast(Vpn.problem);
            Vpn.problem = "";
        }
        android.widget.ImageButton button = findViewById(R.id.vpnButton);
        button.setVisibility(shown);
        button.setImageResource(on ? R.drawable.ic_vpn_on : R.drawable.ic_vpn_off);
        button.setContentDescription(on ? "VPN ON" : off ? "VPN OFF" : "VPN…");
        paintVpn();
        // Si no había canales, puede que la lista solo se pueda bajar con la VPN: en cuanto conecta, se pide otra vez
        if (on && !vpnOn && everything.isEmpty() && !store.url().isEmpty()) {
            if (loading) reload = true;
            else load(store.url(), false);
        }
        vpnOn = on;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == Vpn.CONSENT) Vpn.consent(this, result == RESULT_OK);
    }

    private void openAdmin() { startActivity(new Intent(this, AdminActivity.class)); }

    /** Pregunta al servidor si el dispositivo está aprobado y qué lista le toca. */
    private void sync() {
        handler.removeCallbacks(poll);
        if (syncing) return;
        syncing = true;
        new Thread(() -> {
            Server.Device result = null;
            String error = null;
            boolean nameless = false;
            try {
                result = Server.sync(store);
                AdminJob.check(getApplicationContext());
            } catch (Server.NameNeeded e) {
                nameless = true;
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = "No se puede conectar con el servidor. Revisa la conexión";
            }
            final Server.Device device = result;
            final String message = error;
            final boolean ask = nameless;
            runOnUiThread(() -> {
                syncing = false;
                if (isDestroyed()) return;
                if (ask) {
                    if (store.requester().isEmpty()) askName();
                    else sync(); // lo ha escrito mientras se preguntaba
                    return;
                }
                showVpn();
                if (visible) Update.offer(this);
                if (store.matchesTime() == 0 && !loading && !everything.isEmpty()) Alerts.refresh(this); // avisos nuevos en la lista
                if (device != null) apply(device);
                // Sin servidor se sigue con la última lista recibida
                else if (store.url().isEmpty()) showSetup("Sin conexión con el servidor", message);
                if (!everything.isEmpty() && !starred.equals(store.starred())) showStars(); // puestas en otro aparato
                if (visible) handler.postDelayed(poll, everything.isEmpty() ? 10000 : 30000);
            });
        }).start();
    }

    /** Aparato sin registrar: antes de solicitar acceso, quién lo pide. No se consulta más hasta que lo escriba. */
    private void askName() {
        if (setupName.getVisibility() == View.VISIBLE) return;
        everything = new ArrayList<>();
        Store.playing = new ArrayList<>();
        showSetup("¿Quién eres?", "Escribe tu nombre para que el administrador sepa quién pide acceso.");
        retry.setText("Solicitar acceso");
        setupName.setVisibility(View.VISIBLE);
        setupName.requestFocus();
    }

    private void request() {
        if (setupName.getVisibility() != View.VISIBLE) return; // la tecla Intro llega dos veces: al bajar y al soltar
        String name = setupName.getText().toString().trim().replaceAll("\\s+", " ");
        if (name.length() < 2) {
            toast("Escribe tu nombre");
            return;
        }
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(setupName.getWindowToken(), 0);
        store.setRequester(name);
        retry.requestFocus();
        showSetup("Conectando…", "Un momento");
        sync();
    }

    private void apply(Server.Device d) {
        if (!d.url.isEmpty()) {
            if (d.changed || everything.isEmpty()) load(d.url, true);
            return;
        }
        everything = new ArrayList<>();
        Store.playing = new ArrayList<>();
        if (d.status.equals("approved")) {
            showSetup("Dispositivo aprobado", "Falta que el administrador le asigne una lista.");
        } else if (d.status.equals("blocked")) {
            showSetup("Dispositivo bloqueado", "Habla con el administrador.");
        } else {
            showSetup("Pendiente de aprobar", "Dale este código al administrador. Cuando lo apruebe, los canales aparecerán solos.", d.code);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        arrange(c);
    }

    /** Tele y móvil apaisado: grupos en una columna. Móvil vertical: grupos en una fila de botones. */
    private void arrange(Configuration c) {
        boolean tall = c.orientation == Configuration.ORIENTATION_PORTRAIT;
        float dp = getResources().getDisplayMetrics().density;
        boolean phone = c.smallestScreenWidthDp < 500;
        int side = (int) ((phone ? 16 : 40) * dp), edge = (int) ((phone ? 16 : 24) * dp);
        findViewById(R.id.root).setPadding(side, edge, side, edge);
        setup.getLayoutParams().width = tall ? LinearLayout.LayoutParams.MATCH_PARENT : (int) (420 * dp);
        setup.requestLayout();
        layout();
        placeMini();
    }

    /**
     * Móvil en vertical: o el listado de carpetas, o los canales de la carpeta abierta (o los que se buscan) con un
     * botón para volver a las carpetas. Tele y móvil apaisado: las dos columnas a la vez.
     */
    private void layout() {
        boolean tall = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        boolean folders = tall && !opened && search.getText().toString().trim().isEmpty();
        groupList.setVisibility(!tall || folders ? View.VISIBLE : View.GONE);
        channelList.setVisibility(folders ? View.GONE : View.VISIBLE);
        folderBack.setVisibility(tall && !folders ? View.VISIBLE : View.GONE);
        folderBack.setText(opened ? "‹  Carpetas  ·  " + label(group) : "‹  Carpetas");
        ((LinearLayout.LayoutParams) groupList.getLayoutParams()).rightMargin =
                tall ? 0 : (int) (16 * getResources().getDisplayMetrics().density);
        groupList.requestLayout();
    }

    private static final String KIND = "\u0001";
    /** El rótulo de las carpetas con estrella. */
    private static final String TOP = KIND + "Destacadas";

    static String label(String name) { return name.equals(FAV) ? "Favoritos" : Folders.label(name); }

    /** El icono de una carpeta, en el lima del limón. */
    static int icon(Folders folders, String name) {
        if (name.equals(FAV)) return R.drawable.cat_star;
        return ICONS.get(name.equals(ALL) ? "folder" : Folders.icon(name, folders.kindOf(name)));
    }

    private static final java.util.Map<String, Integer> ICONS = new java.util.HashMap<>();
    static {
        ICONS.put("soccer_ball", R.drawable.cat_soccer_ball);
        ICONS.put("television_simple", R.drawable.cat_television_simple);
        ICONS.put("film_slate", R.drawable.cat_film_slate);
        ICONS.put("newspaper", R.drawable.cat_newspaper);
        ICONS.put("baby", R.drawable.cat_baby);
        ICONS.put("palette", R.drawable.cat_palette);
        ICONS.put("music_notes", R.drawable.cat_music_notes);
        ICONS.put("church", R.drawable.cat_church);
        ICONS.put("folder", R.drawable.cat_folder);
        ICONS.put("trophy", R.drawable.cat_trophy);
        ICONS.put("basketball", R.drawable.cat_basketball);
        ICONS.put("flag_checkered", R.drawable.cat_flag_checkered);
        ICONS.put("tennis_ball", R.drawable.cat_tennis_ball);
        ICONS.put("boxing_glove", R.drawable.cat_boxing_glove);
        ICONS.put("golf", R.drawable.cat_golf);
        ICONS.put("bicycle", R.drawable.cat_bicycle);
        ICONS.put("hockey", R.drawable.cat_hockey);
        ICONS.put("football", R.drawable.cat_football);
        ICONS.put("baseball", R.drawable.cat_baseball);
        ICONS.put("ticket", R.drawable.cat_ticket);
        ICONS.put("map_trifold", R.drawable.cat_map_trifold);
        ICONS.put("popcorn", R.drawable.cat_popcorn);
        ICONS.put("leaf", R.drawable.cat_leaf);
        ICONS.put("cooking_pot", R.drawable.cat_cooking_pot);
        ICONS.put("radio", R.drawable.cat_radio);
    }

    private void starBadge(Rows.Row r, String folder) {
        boolean on = starred.contains(folder);
        r.badge = on ? "★" : "☆";
        if (on) {
            r.badgeText = R.color.warn;
            r.badgeBack = R.color.warn_bg;
        }
        r.badgeClick = () -> star(folder);
    }

    /** La carpeta o el tipo entero pasa a salir arriba, o deja de hacerlo, sin mover la lista de donde está. */
    private void star(String folder) {
        boolean on = store.star(folder);
        showStars();
        toast(label(folder) + (on ? " sale ahora arriba" : " vuelve a su sitio"));
        new Thread(() -> Server.pushStars(store)).start(); // para los demás aparatos de la lista
    }

    private void showStars() {
        starred = store.starred();
        int first = groupList.getFirstVisiblePosition();
        View top = groupList.getChildAt(0);
        int offset = top == null ? 0 : top.getTop() - groupList.getPaddingTop();
        showGroups(names());
        groupList.setSelectionFromTop(first, offset);
    }

    /** Con el mando no se llega a la estrella: manteniendo pulsado OK, o con el botón de menú, se elige qué poner arriba. */
    private boolean starMenu(String folder) {
        if (folder.startsWith(KIND) || folder.equals(FAV) || folder.equals(ALL)) return false;
        String kind = Folders.KINDS[folders.kindOf(folder)];
        String[] both = {folder, kind}, options = {"la carpeta " + label(folder), "todo " + kind};
        for (int i = 0; i < both.length; i++) options[i] = (starred.contains(both[i]) ? "★ Quitar de arriba " : "☆ Poner arriba ") + options[i];
        new AlertDialog.Builder(this).setTitle(label(folder)).setItems(options, (d, i) -> star(both[i])).show();
        return true;
    }

    /** El listado: favoritos, todos, las carpetas con estrella y el resto por tipos, primero los tipos con estrella. */
    private List<String> names() {
        List<String> names = new ArrayList<>();
        names.add(FAV);
        names.add(ALL);
        for (String g : folders.names()) {
            if (!starred.contains(g)) continue;
            if (names.size() == 2) names.add(TOP);
            names.add(g);
        }
        for (boolean first : new boolean[] {true, false}) {
            int before = -1;
            for (String g : folders.names()) { // con un rótulo delante de cada tipo de carpeta
                int kind = folders.kindOf(g);
                if (starred.contains(g) || starred.contains(Folders.KINDS[kind]) != first) continue;
                if (kind != before) names.add(KIND + Folders.KINDS[before = kind]);
                names.add(g);
            }
        }
        return names;
    }

    private int favoritesShown() {
        int n = 0;
        for (Channel c : all) if (favorites.contains(c.key())) n++;
        return n;
    }

    /** Cuántos canales de cada carpeta echan ahora algo en directo, según la guía. */
    private void countLive() {
        Map<String, Integer> found = new HashMap<>();
        long time = System.currentTimeMillis();
        for (Channel c : all) {
            Programme p = onAir.get(c.url);
            if (p == null || !p.live || p.stop <= time) continue;
            for (String g : new String[] {folders.of(c), ALL}) found.put(g, found.containsKey(g) ? found.get(g) + 1 : 1);
            if (favorites.contains(c.key())) found.put(FAV, found.containsKey(FAV) ? found.get(FAV) + 1 : 1);
        }
        lives = found;
        groupRows.notifyDataSetChanged();
    }

    /** La tarjeta del canal en pequeño va sobre la lista si la pantalla está en vertical y a su derecha si es ancha. */
    private void placeMini() {
        boolean tall = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        boolean on = mini.channel() != null;
        ViewGroup tallSlot = findViewById(R.id.miniTall), wideSlot = findViewById(R.id.miniWide), to = tall ? tallSlot : wideSlot;
        View card = mini.card();
        if (card.getParent() != to) {
            // La imagen no sobrevive a la mudanza: se corta y se vuelve a conectar en su sitio nuevo
            if (on) mini.pause();
            if (card.getParent() != null) ((ViewGroup) card.getParent()).removeView(card);
            to.addView(card, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (on && visible) mini.resume(null);
        }
        tallSlot.setVisibility(on && tall ? View.VISIBLE : View.GONE);
        wideSlot.setVisibility(on && !tall ? View.VISIBLE : View.GONE);
        channelRows.notifyDataSetChanged(); // la fila del canal dice "Viendo ahora"
    }

    /** El canal en pequeño pasa a pantalla completa. Antes se corta aquí: muchos proveedores solo dan una conexión. */
    private void full() {
        if (mini.channel() == null) return;
        Store.playing = new ArrayList<>(mini.list());
        int i = mini.index();
        mini.handOver();
        PlayerActivity.last = null;
        startActivity(new Intent(this, PlayerActivity.class).putExtra("index", i).putExtra("mini", true));
    }

    private void closeMini() {
        mini.close();
        placeMini();
    }

    private void chooseGroup(String name) {
        group = name;
        opened = true;
        search.setText(""); // también actualiza la lista
        channelList.setSelection(0);
    }

    /** En el móvil, de los canales de una carpeta al listado de carpetas. */
    private void closeFolder() {
        opened = false;
        search.setText(""); // también actualiza la lista
        search.setVisibility(View.GONE);
    }

    /** El canal elegido para abrir la app se pone solo, en pequeño, cuando esta pantalla es la que se ve. */
    private void playStart() {
        if (startChannel == null || !visible || !store.adminToken().isEmpty() && !HomeActivity.watching) return;
        int i = shown.indexOf(startChannel);
        startChannel = null;
        if (i < 0 || mini.channel() != null) return;
        mini.show(shown, i);
        placeMini();
        channelList.setSelection(i);
        channelList.requestFocus();
    }

    private void showGroups(java.util.Collection<String> names) {
        // La lista se vuelve a recibir a menudo con los mismos grupos: sus botones no se hacen otra vez
        if (new ArrayList<>(names).equals(groups)) {
            groupRows.notifyDataSetChanged();
            return;
        }
        groups = new ArrayList<>(names);
        groupRows.set(groups);
    }

    private void showSetup(String title, String text) { showSetup(title, text, ""); }

    private void showSetup(String title, String text, String code) {
        setupCode.setText(code);
        setupCode.setVisibility(code.isEmpty() ? View.GONE : View.VISIBLE);
        setupName.setVisibility(View.GONE);
        retry.setText("Reintentar");
        setupTitle.setText(title);
        setupText.setText(text);
        if (mini.channel() != null) closeMini();
        browser.setVisibility(View.GONE);
        if (setup.getVisibility() == View.VISIBLE) return;
        setup.setVisibility(View.VISIBLE);
        retry.requestFocus();
    }

    private void load(String address, boolean useCache) {
        if (loading) return;
        loading = true;
        progress.setVisibility(View.VISIBLE);
        if (everything.isEmpty() && browser.getVisibility() == View.VISIBLE) refresh(); // "Cargando la lista…"
        new Thread(() -> {
            List<Channel> result = null;
            String error = null;
            long began = android.os.SystemClock.elapsedRealtime();
            boolean kept = false;
            try {
                if (useCache) result = store.cached();
                kept = result != null && !result.isEmpty();
                if (!kept) result = store.download(address);
            } catch (Store.UserError e) {
                error = e.getMessage();
            } catch (java.net.UnknownHostException e) {
                error = "No se encuentra el servidor. Revisa la dirección o la conexión";
            } catch (java.net.SocketTimeoutException e) {
                error = "El servidor no responde a tiempo";
            } catch (java.net.ConnectException e) {
                error = "No se puede conectar con el servidor";
            } catch (Exception e) {
                // Solo el tipo de error: el mensaje podría contener la dirección
                error = "(" + e.getClass().getSimpleName() + ") No se pudo cargar la lista. Revisa la dirección y la conexión";
            } catch (OutOfMemoryError e) {
                error = "La lista es demasiado grande para este dispositivo";
            }
            final List<Channel> list = result;
            final String message = error;
            final String timing = (kept ? "guardada" : "descargada") + ", " + (android.os.SystemClock.elapsedRealtime() - began) + " ms";
            runOnUiThread(() -> {
                loading = false;
                if (isDestroyed()) return;
                progress.setVisibility(View.GONE);
                if (!address.equals(store.url())) { // cambió durante la descarga
                    if (!store.url().isEmpty()) load(store.url(), true);
                    return;
                }
                if (message != null && reload) { // la VPN conectó a medio intento
                    reload = false;
                    load(address, false);
                    return;
                }
                reload = false;
                if (message != null) {
                    if (everything.isEmpty()) showEmpty(message);
                    else toast(message);
                    return;
                }
                problem = "";
                long painting = android.os.SystemClock.elapsedRealtime();
                showChannels(list);
                // Lo que tarda la lista, para medir la carga en cada aparato (adb logcat -s MiIPTV)
                android.util.Log.i("MiIPTV", "lista de " + list.size() + " canales " + timing + "; en pantalla en "
                        + (android.os.SystemClock.elapsedRealtime() - painting) + " ms");
                Alerts.refresh(this);
            });
        }).start();
    }

    /**
     * Sin canales la pantalla se abre igual: puede que la lista solo se pueda bajar con la VPN, y su botón está aquí.
     * Se vuelve a pedir sola al conectar la VPN y cada pocos segundos.
     */
    private void showEmpty(String message) {
        problem = message;
        if (browser.getVisibility() == View.VISIBLE) refresh();
        else showChannels(new ArrayList<>());
    }

    private void chooseCountry() {
        CountryPicker.show(this, store, everything, () -> {
            group = ALL;
            opened = false;
            showChannels(everything);
        });
    }

    /**
     * Los logos los da la guía, que sabe qué canal de la lista es cada uno de los suyos. Si la guía ya tiene un día
     * se renueva aquí, sin esperar a que se abra, y con ella los logos.
     */
    private void loadIcons() {
        if (guideBusy) {
            guideAgain = true; // la lista ha llegado mientras tanto
            return;
        }
        guideBusy = true;
        boolean listed = !everything.isEmpty();
        Thread t = new Thread(() -> {
            // Todo dentro del mismo intento: si la base de la guía no se puede abrir (sin espacio, dañada), la app
            // sigue sin logos en vez de cerrarse
            try {
                Map<String, String> found = store.icons();
                runOnUiThread(() -> showIcons(found));
                if (listed && store.homeGuideOld()) {
                    store.refreshMatches(false, false);
                    Map<String, String> fresh = store.icons();
                    runOnUiThread(() -> {
                        showIcons(fresh);
                        loadAir();
                    });
                }
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                // Se queda con la guía y los logos que hubiera; se intenta otra vez al volver a esta pantalla
            }
            runOnUiThread(() -> {
                guideBusy = false;
                if (guideAgain && !isDestroyed()) loadIcons();
                guideAgain = false;
            });
        }, "logos-guia");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /**
     * Debajo del nombre de cada canal, lo que echa ahora. Se vuelve a mirar cada minuto mientras la pantalla está
     * delante, para que cambie el programa y avance su barra.
     */
    private void loadAir() {
        handler.removeCallbacks(air);
        if (!visible || airBusy) return;
        airBusy = true;
        Thread t = new Thread(() -> {
            Map<String, Programme> found = new HashMap<>();
            try {
                found = store.onAir();
            } catch (RuntimeException | OutOfMemoryError e) {
                // Sin guía que leer: las filas se quedan con el grupo del canal
            }
            Map<String, Programme> shown = found;
            runOnUiThread(() -> {
                airBusy = false;
                if (isDestroyed() || !visible) return;
                if (!shown.isEmpty() || !onAir.isEmpty()) {
                    onAir = shown;
                    channelRows.notifyDataSetChanged();
                    countLive();
                }
                handler.postDelayed(air, 60000);
            });
        }, "ahora");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private void showIcons(Map<String, String> found) {
        if (found.equals(icons)) return;
        icons = found;
        channelRows.notifyDataSetChanged();
    }

    private void showChannels(List<Channel> list) {
        boolean first = everything.isEmpty() && !list.isEmpty();
        everything = list;
        if (first) loadIcons();
        String[] start = beginning && !list.isEmpty() ? store.start() : null;
        if (start != null) store.setCountry(start[0]);
        String country = store.country();
        all = new ArrayList<>();
        for (Channel c : list) {
            if (country.equals(Store.ALL_COUNTRIES) || c.country.equals(country)) all.add(c);
        }
        if (all.isEmpty() && !list.isEmpty()) {
            // El primer país que haya, o todos si no se reconoce ninguno
            String other = Store.ALL_COUNTRIES;
            for (int i = 0; i < list.size() && other.equals(Store.ALL_COUNTRIES); i++) {
                if (!list.get(i).country.equals(Texts.OTHER)) other = list.get(i).country;
            }
            toast("No reconozco canales de " + country + " en esta lista: muestro " + (other.equals(Store.ALL_COUNTRIES) ? "todos" : other));
            country = other;
            store.setCountry(country);
            for (Channel c : list) if (country.equals(Store.ALL_COUNTRIES) || c.country.equals(country)) all.add(c);
        }
        shownCountry = country;
        countryButton.setText(country);
        folders = new Folders(all, !country.equals(Store.ALL_COUNTRIES));
        List<String> names = names();
        if (beginning && !list.isEmpty()) {
            // Al abrir la app, lo elegido en este aparato; sin elegir nada, o si ya no está en la lista, la primera carpeta
            beginning = false;
            group = start != null && names.contains(start[1]) ? start[1] : names.get(3); // tras favoritos, todos y el primer rótulo
            opened = true;
            if (start != null && !start[2].isEmpty()) {
                for (Channel c : all) if (startChannel == null && c.key().equals(start[2])) startChannel = c;
            }
        }
        if (!list.isEmpty() && (!names.contains(group) || group.startsWith(KIND))) {
            group = ALL;
            opened = false;
        }
        showGroups(names);
        setup.setVisibility(View.GONE);
        browser.setVisibility(View.VISIBLE);
        refresh();
        groupList.requestFocus();
        // Con algo de margen, para que se vean también las de arriba
        groupList.setSelectionFromTop(opened || channelList.getVisibility() == View.VISIBLE ? groups.indexOf(group) : 0, Ui.dp(this, 120));
        playStart();
    }

    private void refresh() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown = new ArrayList<>();
        for (Channel c : all) {
            // Al buscar se mira en todos los grupos
            boolean match = !q.isEmpty() ? c.name.toLowerCase(Locale.ROOT).contains(q)
                    : group.equals(ALL) || (group.equals(FAV) ? favorites.contains(c.key()) : folders.of(c).equals(group));
            if (match) shown.add(c);
        }
        channelRows.set(shown);
        groupRows.notifyDataSetChanged();
        layout();
        status.setMaxLines(everything.isEmpty() ? 4 : 1);
        if (everything.isEmpty()) {
            boolean vpn = findViewById(R.id.vpnButton).getVisibility() == View.VISIBLE;
            status.setText(loading ? "Cargando la lista…" : problem.isEmpty() ? "Sin canales todavía"
                    : "No se pudo cargar la lista: " + problem + (vpn ? ". Si hace falta la VPN, enciéndela arriba: la lista se cargará sola" : ". Se reintenta sola"));
            return;
        }
        status.setText((q.isEmpty() ? "" : "Búsqueda · ") + shown.size()
                + (shown.size() == 1 ? " canal" : " canales")
                + (Ui.tv(this) ? " · Favorito: mantén pulsado OK o pulsa ☰" : " · Toca la estrella para favorito"));
    }

    /** Claro u oscuro. La pantalla se vuelve a pintar con los colores nuevos. */
    /** Licencias de lo que lleva dentro la app, primero la del motor de la VPN. */
    private void licences() {
        String[] names = {"OpenVPN", "GPL-2", "VLC", "Geist", "MaterialIcons", "Phosphor"};
        new AlertDialog.Builder(this).setTitle("Licencias").setItems(names, (d, n) -> {
            String text;
            try (InputStream in = getAssets().open(names[n] + ".txt")) {
                text = Server.read(in);
            } catch (IOException e) {
                text = "No se ha podido abrir";
            }
            new AlertDialog.Builder(this).setTitle(names[n]).setMessage(text).setPositiveButton("Cerrar", null).show();
        }).show();
    }

    private void chooseLook() {
        String[] names = {Ui.tv(this) ? "Automático (oscuro)" : "Automático (como el móvil)", "Claro", "Oscuro"};
        new AlertDialog.Builder(this).setTitle("Aspecto")
                .setSingleChoiceItems(names, Look.chosen(this), (d, n) -> {
                    d.dismiss();
                    if (n == Look.chosen(this)) return;
                    Look.choose(this, n);
                    recreate();
                }).show();
    }

    /** Dos reproductores: el de siempre y el de VLC, para los aparatos en los que el primero se atasca. */
    private void choosePlayer() {
        String[] names = {"Automático (cambia solo si un canal va mal)", "Normal", "VLC", "VLC por software"};
        new AlertDialog.Builder(this).setTitle("Reproductor")
                .setSingleChoiceItems(names, store.playerChosen() ? store.player() + 1 : 0, (d, n) -> {
                    store.setPlayer(n - 1);
                    mini.resume(null); // el canal en pequeño, si lo hay, pasa al reproductor elegido
                    d.dismiss();
                    toast(n == 0 ? "El reproductor se elige solo" : "Los canales se verán con el reproductor " + Store.PLAYERS[n - 1]);
                }).show();
    }

    /** Lo pone o lo quita de favoritos, sin mover la lista de donde está. */
    private void favorite(Channel c) {
        String key = c.key();
        boolean added = favorites.add(key);
        if (!added) favorites.remove(key);
        store.setFavorites(favorites);
        int first = channelList.getFirstVisiblePosition(), selected = channelList.getSelectedItemPosition();
        View top = channelList.getChildAt(0);
        int offset = top == null ? 0 : top.getTop() - channelList.getPaddingTop();
        refresh();
        if (selected >= 0 && selected < shown.size()) channelList.setSelection(selected); // con el mando
        else channelList.setSelectionFromTop(first, offset);
        toast(added ? "Añadido a favoritos" : "Quitado de favoritos");
    }

    /** En la tele, el botón de menú del mando marca como favorito el canal señalado. */
    @Override
    public boolean onKeyDown(int code, android.view.KeyEvent e) {
        int i = channelList == null ? -1 : channelList.getSelectedItemPosition();
        if (code == android.view.KeyEvent.KEYCODE_MENU && i >= 0 && i < shown.size() && channelList.hasFocus()) {
            favorite(shown.get(i));
            return true;
        }
        int g = groupList == null ? -1 : groupList.getSelectedItemPosition();
        if (code == android.view.KeyEvent.KEYCODE_MENU && g >= 0 && g < groups.size() && groupList.hasFocus() && starMenu(groups.get(g))) return true;
        return super.onKeyDown(code, e);
    }

    @Override
    public void onBackPressed() {
        if (mini.channel() != null) {
            closeMini();
        } else if (channelList.hasFocus() && groupList.getVisibility() == View.VISIBLE) {
            groupList.requestFocus();
        } else if (folderBack.getVisibility() == View.VISIBLE) {
            // Del buscador a la carpeta que había abierta, y de ella al listado de carpetas
            if (search.getVisibility() == View.VISIBLE) toggleSearch();
            else closeFolder();
        } else if (!store.adminToken().isEmpty()) {
            HomeActivity.watching = false;
            startActivity(new Intent(this, HomeActivity.class));
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("beginning", beginning);
        state.putBoolean("opened", opened);
        state.putString("group", group);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) HomeActivity.watching = false;
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
