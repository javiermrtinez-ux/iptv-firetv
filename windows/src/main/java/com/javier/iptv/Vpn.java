package com.javier.iptv;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.Timer;
import org.json.JSONObject;

/**
 * La VPN común que sube el administrador, con el OpenVPN oficial. Empieza siempre desconectada y solo lleva el tráfico de
 * este programa (ver Relay). OpenVPN necesita un controlador de red: se instala una vez, con permiso de administrador, y
 * desde entonces su servicio la conecta sin volver a pedirlo.
 */
final class Vpn {
    static final int OFF = 0, CONNECTING = 1, ON = 2;
    private static final String PIPE = "\\\\.\\pipe\\openvpn\\service";
    /** Lo que no se deja pasar del .ovpn: mandaría por la VPN todo el equipo, ejecutaría programas o chocaría con lo nuestro. */
    private static final Pattern DROP = Pattern.compile("(?i)(redirect-(gateway|private)|route(-.*)?|dhcp-option|dns|block-outside-dns|block-ipv6|register-dns|"
            + "up|down|up-restart|down-pre|ipchange|tls-verify|auth-user-pass-verify|client-connect|client-disconnect|learn-address|plugin|script-security|"
            + "management.*|log|log-append|status|daemon|service|dev-node|win-sys|ip-win32|cd|chroot|user|group|writepid|config|echo|setenv|iproute|verb|auth-retry)");

    interface Host {
        /** Pregunta si se instala OpenVPN y espera la respuesta. */
        boolean install();

        void changed();
    }

    int state = OFF;
    /** Por qué no se ha conectado, para decirlo una vez. */
    String problem = "";

    private final Store store;
    private final File folder;
    private final Host host;
    private final Timer patience = new Timer(45000, e -> fail("La VPN no contesta. Inténtalo otra vez dentro de un rato"));
    private volatile Relay relay;
    /** Cada intento lleva su número: lo que cuente uno anterior no vale. */
    private volatile int turn;
    private volatile Socket control;

    Vpn(Store store, File folder, Host host) {
        this.store = store;
        this.folder = new File(folder, "vpn");
        this.host = host;
        patience.setRepeats(false);
        Thread t = new Thread(this::sweep, "vpn-limpieza");
        t.setDaemon(true);
        t.start();
    }

    /** Si el programa se cerró de golpe, OpenVPN pudo quedarse en marcha y las claves en el disco. */
    private void sweep() {
        try {
            Files.deleteIfExists(new File(folder, "conexion.ovpn").toPath());
            Path pid = new File(folder, "proceso").toPath();
            if (!Files.exists(pid)) return;
            ProcessHandle.of(Long.parseLong(Files.readString(pid).trim()))
                    .filter(p -> p.info().command().orElse("").toLowerCase().endsWith("openvpn.exe")).ifPresent(ProcessHandle::destroyForcibly);
            Files.delete(pid);
        } catch (IOException | RuntimeException e) {
            Main.log("Limpieza de la VPN", e);
        }
    }

    boolean available() { return !store.vpn().isEmpty(); }

    /** La dirección de un canal tal como hay que dársela a VLC. */
    String address(String url) {
        Relay r = relay;
        return r == null ? url : r.address(url);
    }

    /** Conecta si está desconectada; si no, corta o cancela. */
    void toggle() {
        problem = "";
        if (state != OFF) {
            stop();
            return;
        }
        int mine = ++turn;
        set(CONNECTING);
        Thread t = new Thread(() -> {
            String why = "";
            try {
                connect(mine);
            } catch (Store.UserError e) {
                why = e.getMessage();
            } catch (IOException | RuntimeException e) {
                if (mine == turn) Main.log("VPN", e);
                why = "No se pudo preparar la VPN. Revisa la conexión";
            }
            String text = why;
            Ui.later(() -> {
                if (mine != turn) return;
                if (state == CONNECTING && text.isEmpty()) fail("La VPN se ha cerrado antes de conectar");
                else if (state == ON) fail("La VPN se ha cortado");
                else fail(text);
            });
        }, "vpn");
        t.setDaemon(true);
        t.start();
    }

    private void fail(String why) {
        problem = why;
        stop();
    }

    /** Corta. También al cerrar el programa, para no dejar OpenVPN en marcha. */
    Thread stop() {
        turn++;
        patience.stop();
        Socket c = control;
        control = null;
        Relay r = relay;
        relay = null;
        if (r != null) r.close();
        Thread t = new Thread(() -> {
            if (c == null) return;
            try (c) {
                c.getOutputStream().write("signal SIGTERM\n".getBytes(StandardCharsets.US_ASCII));
                Thread.sleep(1000); // si se cierra antes de que lo lea, sigue conectada
            } catch (IOException | InterruptedException e) {
                // Ya estaba cerrada
            }
        }, "vpn-fin");
        t.start();
        set(OFF);
        return t;
    }

    private void set(int value) {
        state = value;
        host.changed();
    }

    /** Si está el servicio de OpenVPN 2.7: con él no hacen falta permisos para conectar. */
    static boolean installed() {
        return !android.provider.Settings.registry("HKLM\\SYSTEM\\CurrentControlSet\\Services\\OpenVPNServiceInteractive", "ImagePath").isEmpty()
                && !android.provider.Settings.registry("HKLM\\SYSTEM\\CurrentControlSet\\Services\\ovpn-dco", "ImagePath").isEmpty();
    }

    private void install() throws IOException {
        File msi = Main.beside("vpn/OpenVPN.msi");
        if (msi == null) throw new Store.UserError("A esta copia de Lemonade le falta la VPN. Instálala otra vez");
        if (!host.install()) throw new Store.UserError("");
        // El usuario entra en el grupo de OpenVPN por si su cuenta no es de administrador
        String user = System.getenv("USERDOMAIN") + "\\" + System.getenv("USERNAME");
        File script = new File(folder, "instalar.cmd");
        Files.writeString(script.toPath(), "@echo off\r\nchcp 65001 >nul\r\nmsiexec /i \"" + msi.getPath() + "\" /qn /norestart"
                + " ADDLOCAL=OpenVPN,OpenVPN.Service,Drivers,Drivers.OvpnDco,Drivers.TAPWindows6\r\nset result=%errorlevel%\r\n"
                + "net localgroup \"OpenVPN Administrators\" \"" + user + "\" /add >nul 2>&1\r\nexit /b %result%\r\n");
        ProcessBuilder b = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command",
                "try { $p = Start-Process -FilePath $env:LEMONADE_VPN -Verb RunAs -WindowStyle Hidden -Wait -PassThru; exit $p.ExitCode } catch { exit 1223 }");
        b.environment().put("LEMONADE_VPN", script.getPath());
        Process p = b.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        int code;
        try {
            code = p.waitFor();
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
        script.delete();
        if (code == 1223) throw new Store.UserError("Sin ese permiso no se puede instalar la VPN");
        if (code != 0 && code != 3010) throw new Store.UserError("No se pudo instalar la VPN (error " + code + ")");
        if (!installed()) throw new Store.UserError("La VPN se ha instalado, pero falta reiniciar Windows");
    }

    private void connect(int mine) throws IOException {
        folder.mkdirs();
        if (!installed()) {
            install();
            if (mine != turn) return;
        }
        Ui.later(() -> {
            if (mine == turn) patience.restart(); // el permiso puede tardar lo que haga falta; la conexión, no
        });
        JSONObject vpn = Server.call("/api/vpn", store.deviceToken(), null);
        String user = vpn.optString("user"), config = clean(vpn.optString("config"));
        boolean asks = Pattern.compile("(?m)^auth-user-pass$").matcher(config).find();
        if (asks && user.isEmpty()) throw new Store.UserError("A la VPN le falta el usuario o la contraseña. Ponlos en Administración, VPN");
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        Path file = new File(folder, "conexion.ovpn").toPath();
        String key = UUID.randomUUID().toString();
        try {
            Files.writeString(file, config);
            // La ruta por la VPN va con la peor prioridad: solo la usa quien sale desde su dirección, que es este programa
            try (RandomAccessFile pipe = start("--config conexion.ovpn --management 127.0.0.1 " + port + " stdin --management-query-passwords --management-hold"
                    + " --route-nopull --route 0.0.0.0 0.0.0.0 vpn_gateway 9000 --auth-retry none --verb 3 --log registro.txt", key + "\n")) {
                follow(mine, port, key, user, vpn.optString("password"), file);
            }
        } finally {
            Files.deleteIfExists(file); // lleva las claves
            if (mine == turn) Files.deleteIfExists(new File(folder, "proceso").toPath());
        }
    }

    static String clean(String config) {
        StringBuilder out = new StringBuilder();
        String inside = null;
        for (String line : config.split("\r?\n")) {
            String s = line.trim();
            if (inside != null) {
                out.append(line).append('\n');
                if (s.equals("</" + inside + ">")) inside = null;
                continue;
            }
            Matcher block = Pattern.compile("<([\\w-]+)>").matcher(s);
            if (block.matches()) {
                inside = block.group(1);
                out.append(s).append('\n');
                continue;
            }
            String name = s.split("\\s+")[0];
            if (name.startsWith("--")) name = name.substring(2);
            if (s.isEmpty() || s.startsWith("#") || s.startsWith(";") || !name.matches("[\\w-]+") || DROP.matcher(name).matches()) continue;
            out.append(name.equals("auth-user-pass") ? name : s).append('\n');
        }
        return out.toString();
    }

    /** Pide al servicio de OpenVPN que lo arranque: carpeta, opciones y lo que recibe por la entrada, separados por un cero. */
    private RandomAccessFile start(String options, String input) throws IOException {
        RandomAccessFile pipe = null;
        for (int i = 0; pipe == null; i++) try {
            pipe = new RandomAccessFile(PIPE, "rw");
        } catch (IOException e) { // recién instalado tarda un poco; ocupado, también
            if (i == 20) throw new Store.UserError("El servicio de la VPN no está en marcha. Reinicia Windows y prueba otra vez");
            nap(500);
        }
        try {
            pipe.write((folder.getPath() + "\0" + options + "\0" + input + "\0").getBytes(StandardCharsets.UTF_16LE));
            byte[] b = new byte[4096];
            int n = pipe.read(b);
            String[] answer = new String(b, 0, Math.max(0, n), StandardCharsets.UTF_16LE).split("\n", 3);
            if (!answer[0].trim().matches("0x0+")) {
                throw new Store.UserError("OpenVPN no ha arrancado (" + (answer.length > 2 ? answer[2].trim() : answer[0].trim()) + ")");
            }
            Files.writeString(new File(folder, "proceso").toPath(), String.valueOf(Long.decode(answer[1].trim())));
            return pipe;
        } catch (IOException e) {
            pipe.close();
            throw e;
        }
    }

    private static void nap(int ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
    }

    /** Habla con OpenVPN hasta que se cierra. */
    private void follow(int mine, int port, String key, String user, String password, Path file) throws IOException {
        Socket c = null;
        for (int i = 0; c == null; i++) try {
            c = new Socket(InetAddress.getLoopbackAddress(), port);
        } catch (IOException e) {
            if (i == 40) throw new Store.UserError("El archivo de la VPN no vale" + lastLine());
            nap(250);
        }
        try (Socket held = c) {
            if (mine == turn) control = c;
            OutputStream out = c.getOutputStream();
            if (mine != turn) {
                out.write((key + "\nsignal SIGTERM\n").getBytes(StandardCharsets.UTF_8));
                nap(300);
                return;
            }
            out.write((key + "\nstate on\nlog on\nhold release\n").getBytes(StandardCharsets.UTF_8));
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
            InetAddress dns = null;
            for (String line; (line = in.readLine()) != null && mine == turn; ) {
                Matcher push = Pattern.compile("PUSH_REPLY.*?dhcp-option DNS ([\\d.]+)").matcher(line);
                if (push.find()) dns = InetAddress.getByName(push.group(1));
                if (line.startsWith(">HOLD:")) out.write("hold release\n".getBytes(StandardCharsets.US_ASCII));
                else if (line.startsWith(">PASSWORD:Verification Failed: 'Auth'")) {
                    throw new Store.UserError("La VPN rechaza el usuario o la contraseña. Revísalos en Administración, VPN");
                } else if (line.startsWith(">PASSWORD:Need 'Auth'")) {
                    out.write(("username \"Auth\" " + quote(user) + "\npassword \"Auth\" " + quote(password) + "\n").getBytes(StandardCharsets.UTF_8));
                } else if (line.startsWith(">PASSWORD:Need")) {
                    throw new Store.UserError("La VPN pide una clave que no está guardada. Revísala en Administración, VPN");
                } else if (line.startsWith(">FATAL:")) {
                    throw new Store.UserError("La VPN no conecta: " + line.substring(7));
                } else if (line.startsWith(">STATE:")) {
                    String[] f = line.split(",", -1);
                    if (f.length > 3 && f[1].equals("CONNECTED")) {
                        Files.deleteIfExists(file);
                        up(mine, f[3], dns);
                    } else if (f.length > 1 && f[1].equals("RECONNECTING")) {
                        Ui.later(() -> {
                            if (mine != turn) return;
                            Relay r = relay;
                            relay = null;
                            if (r != null) r.close();
                            if (state != ON) return; // aún no había conectado: la espera sigue contando
                            patience.restart();
                            set(CONNECTING);
                        });
                    }
                }
            }
        } catch (java.net.SocketException e) {
            if (mine == turn) throw e; // si no, la hemos cerrado nosotros
        }
    }

    private void up(int mine, String address, InetAddress dns) throws IOException {
        if (address.isEmpty()) throw new Store.UserError("La VPN ha conectado sin dar una dirección");
        Relay fresh = new Relay(InetAddress.getByName(address), dns);
        Ui.later(() -> {
            if (mine != turn) {
                fresh.close();
                return;
            }
            Relay old = relay;
            relay = fresh;
            if (old != null) old.close();
            patience.stop();
            set(ON);
        });
    }

    private static String quote(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }

    private String lastLine() {
        try {
            String last = "";
            for (String s : Files.readString(new File(folder, "registro.txt").toPath(), StandardCharsets.ISO_8859_1).split("\r?\n")) {
                if (s.contains("Options error")) last = s.replaceAll(".*?Options error:", ":");
            }
            return last;
        } catch (IOException e) {
            return "";
        }
    }
}
