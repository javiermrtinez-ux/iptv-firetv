package com.javier.iptv;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Lleva por la VPN solo lo de este programa; el resto del equipo sigue como estaba. Cada conexión sale desde la
 * dirección que ha dado la VPN, y Windows la manda por ella. VLC no sabe hacer eso: pide el canal a esta misma máquina
 * con la dirección de verdad dentro de la ruta, y de aquí sale por la VPN.
 */
final class Relay extends ProxySelector {
    private static final int TIMEOUT = 15000, IDLE = 60000, PLAYLIST = 4 << 20;
    private static final Pattern LINK = Pattern.compile("https?://[^\\s\"',]+", Pattern.CASE_INSENSITIVE);

    private final InetAddress from, dns;
    private final ServerSocket door;
    private final String secret = Long.toHexString(new SecureRandom().nextLong());
    private final ProxySelector before = ProxySelector.getDefault();
    private final Map<Socket, Boolean> open = new ConcurrentHashMap<>();
    private final Map<String, InetAddress> known = new ConcurrentHashMap<>();
    private volatile boolean closed;

    /** @param dns el servidor de nombres que da la VPN; null si no da ninguno, y entonces vale el del equipo. */
    Relay(InetAddress from, InetAddress dns) throws IOException {
        this.from = from;
        this.dns = dns;
        door = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        ProxySelector.setDefault(this);
        thread("vpn-puerta", () -> {
            while (!closed) {
                Socket s = door.accept();
                thread("vpn-paso", () -> attend(s));
            }
        });
    }

    void close() {
        closed = true;
        ProxySelector.setDefault(before);
        shut(door);
        for (Socket s : open.keySet()) shut(s);
    }

    /** Dónde tiene que pedir VLC un canal para que vaya por la VPN. */
    String address(String url) {
        Matcher m = Pattern.compile("(?i)(https?)://([^/?#]+)([^#]*)").matcher(url);
        if (!m.matches() || local(host(m.group(2)))) return url;
        String rest = m.group(3).startsWith("/") ? m.group(3) : "/" + m.group(3);
        return "http://127.0.0.1:" + door.getLocalPort() + "/" + secret + "/" + m.group(1).toLowerCase(Locale.ROOT) + "/" + m.group(2) + rest;
    }

    private static String host(String authority) {
        String h = authority.substring(authority.indexOf('@') + 1);
        return h.startsWith("[") ? h.substring(1, Math.max(1, h.indexOf(']'))) : h.replaceAll(":\\d+$", "");
    }

    private static boolean local(String host) { return host.equals("localhost") || host.startsWith("127."); }

    // Lo que pide el propio programa (lista, guía, servidor): Java pregunta aquí por dónde ir

    @Override
    public List<Proxy> select(URI uri) {
        String host = uri.getHost();
        if (host == null || local(host)) return List.of(Proxy.NO_PROXY);
        return List.of(new Proxy(Proxy.Type.SOCKS, door.getLocalSocketAddress()));
    }

    @Override public void connectFailed(URI uri, SocketAddress to, IOException e) {}

    private void attend(Socket s) throws IOException {
        open.put(s, true);
        Socket out = null;
        try {
            s.setSoTimeout(IDLE);
            InputStream in = new BufferedInputStream(s.getInputStream());
            in.mark(1);
            int first = in.read();
            in.reset();
            if (first == 5) {
                out = socks(in, s.getOutputStream());
                if (out != null) both(s, in, out);
            } else if (first > 0) {
                web(in, s.getOutputStream());
            }
        } finally {
            shut(s);
            shut(out);
        }
    }

    private Socket socks(InputStream in, OutputStream back) throws IOException {
        in.read();
        in.readNBytes(in.read());
        back.write(new byte[] {5, 0});
        byte[] ask = in.readNBytes(4);
        if (ask.length < 4 || ask[1] != 1) return null;
        String host = ask[3] == 3 ? new String(in.readNBytes(in.read()), StandardCharsets.US_ASCII)
                : InetAddress.getByAddress(in.readNBytes(ask[3] == 4 ? 16 : 4)).getHostAddress();
        int port = in.read() << 8 | in.read();
        try {
            Socket out = connect(host, port);
            back.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
            return out;
        } catch (IOException e) {
            back.write(new byte[] {5, (byte) (e instanceof UnknownHostException ? 4 : 5), 0, 1, 0, 0, 0, 0, 0, 0});
            return null;
        }
    }

    private Socket connect(String host, int port) throws IOException {
        Socket out = new Socket(Proxy.NO_PROXY);
        open.put(out, true);
        try {
            out.bind(new InetSocketAddress(from, 0));
            out.connect(new InetSocketAddress(find(host), port), TIMEOUT);
            out.setSoTimeout(IDLE);
            return out;
        } catch (IOException | RuntimeException e) {
            shut(out);
            throw e instanceof IOException x ? x : new IOException(e);
        }
    }

    private void both(Socket s, InputStream in, Socket out) throws IOException {
        // Con una descarga larga en un sentido, en el otro no se dice nada: solo se corta si callan los dos
        s.setSoTimeout(0);
        out.setSoTimeout(0);
        thread("vpn-ida", () -> {
            try (OutputStream to = out.getOutputStream()) {
                in.transferTo(to);
            } finally {
                shut(out);
            }
        });
        out.getInputStream().transferTo(s.getOutputStream());
    }

    // Lo que pide VLC: GET /secreto/http/servidor:puerto/lo-que-sea

    private void web(InputStream in, OutputStream back) throws IOException {
        String head = head(in);
        Matcher m = Pattern.compile("(GET|HEAD) /" + secret + "/(https?)/([^/\\s]+)(/\\S*) HTTP/1\\.[01]\r\n(.*)", Pattern.DOTALL).matcher(head);
        if (!m.matches()) {
            answer(back, "403 Forbidden");
            return;
        }
        boolean safe = m.group(2).equals("https");
        String authority = m.group(3), host = host(authority), user = authority.contains("@") ? authority.substring(0, authority.indexOf('@')) : "";
        String place = authority.substring(authority.indexOf('@') + 1);
        Matcher p = Pattern.compile(".*:(\\d+)").matcher(place);
        Socket out = null;
        try {
            out = connect(host, p.matches() ? Integer.parseInt(p.group(1)) : safe ? 443 : 80);
            if (safe) out = secure(out, host);
            StringBuilder ask = new StringBuilder(m.group(1) + " " + m.group(4) + " HTTP/1.1\r\nHost: " + place + "\r\nConnection: close\r\n");
            if (!user.isEmpty()) {
                String plain = java.net.URLDecoder.decode(user.replace("+", "%2B"), StandardCharsets.UTF_8);
                ask.append("Authorization: Basic ").append(java.util.Base64.getEncoder().encodeToString(plain.getBytes(StandardCharsets.UTF_8))).append("\r\n");
            }
            for (String line : m.group(5).split("\r\n")) if (!line.matches("(?i)(host|connection|accept-encoding|proxy-.*):.*") && !line.isEmpty()) ask.append(line).append("\r\n");
            out.getOutputStream().write(ask.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1));
            InputStream from = new BufferedInputStream(out.getInputStream());
            String got = head(from);
            if (got.isEmpty()) throw new IOException("sin respuesta");
            URI base = base(safe, place, m.group(4));
            got = replace(got, "(?im)^(location:\\s*)(\\S+)", x -> x.group(1) + absolute(base, x.group(2)));
            // Las listas HLS llevan dentro más direcciones, que también tienen que pasar por aquí
            boolean playlist = got.matches("(?is).*\ncontent-type:[^\r\n]*mpegurl.*") || m.group(4).matches("(?i)[^?]*\\.m3u8(\\?.*)?") && got.matches("(?s)HTTP/1\\.\\d 200.*");
            if (!playlist || m.group(1).equals("HEAD")) {
                back.write(got.getBytes(StandardCharsets.ISO_8859_1));
                from.transferTo(back);
                return;
            }
            byte[] text = got.matches("(?is).*\ntransfer-encoding:\\s*chunked.*") ? pieces(from) : from.readNBytes(PLAYLIST);
            String body = replace(new String(text, StandardCharsets.UTF_8), LINK.pattern(), x -> address(x.group()));
            body = replace(body, "(?m)^/[^\\s]*", x -> absolute(base, x.group()));
            body = replace(body, "URI=\"(/[^\"]*)\"", x -> "URI=\"" + absolute(base, x.group(1)) + "\"");
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            String kept = got.trim().replaceAll("(?im)^(content-length|transfer-encoding|connection):.*\r?\n?", "").trim();
            back.write((kept + "\r\nContent-Length: " + data.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            back.write(data);
        } catch (IOException e) {
            answer(back, "502 Bad Gateway"); // si ya había empezado a contestar, VLC lo toma por un corte
        } finally {
            shut(out);
        }
    }

    private static URI base(boolean safe, String place, String path) throws IOException {
        try {
            return new URI((safe ? "https://" : "http://") + place + path.replaceAll("\\?.*", "").replaceAll("[^\\w/.%~-]", "_"));
        } catch (java.net.URISyntaxException e) {
            throw new IOException("ruta");
        }
    }

    private String absolute(URI base, String to) {
        if (to.matches("(?i)https?://.*")) return address(to);
        String root = base.getScheme() + "://" + base.getRawAuthority();
        if (to.startsWith("//")) return address(base.getScheme() + ":" + to);
        if (to.startsWith("/")) return address(root + to);
        String path = base.getRawPath();
        return address(root + path.substring(0, path.lastIndexOf('/') + 1) + to);
    }

    private interface Change { String of(Matcher m); }

    private static String replace(String text, String what, Change how) {
        return Pattern.compile(what, Pattern.CASE_INSENSITIVE).matcher(text).replaceAll(r -> Matcher.quoteReplacement(how.of((Matcher) r)));
    }

    private static void answer(OutputStream back, String status) throws IOException {
        back.write(("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
    }

    private Socket secure(Socket plain, String host) throws IOException {
        SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, plain.getPort(), true);
        open.put(s, true);
        SSLParameters p = s.getSSLParameters();
        p.setEndpointIdentificationAlgorithm("HTTPS");
        s.setSSLParameters(p);
        s.startHandshake();
        return s;
    }

    private static String head(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c, end = 0; end < 4 && b.size() < 65536 && (c = in.read()) >= 0; ) {
            b.write(c);
            end = c == (end % 2 == 0 ? '\r' : '\n') ? end + 1 : c == '\r' ? 1 : 0;
        }
        return b.toString(StandardCharsets.ISO_8859_1);
    }

    private static byte[] pieces(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        while (all.size() < PLAYLIST) {
            StringBuilder size = new StringBuilder();
            for (int c; (c = in.read()) >= 0 && c != '\n'; ) size.append((char) c);
            int n;
            try {
                n = Integer.parseInt(size.toString().replaceAll(";.*", "").trim(), 16);
            } catch (NumberFormatException e) {
                throw new IOException("trozos");
            }
            if (n == 0) break;
            all.write(in.readNBytes(Math.min(n, PLAYLIST)));
            in.readNBytes(2);
        }
        return all.toByteArray();
    }

    // Nombres: con los de la VPN, que hay proveedores de internet que esconden algunos

    private InetAddress find(String host) throws IOException {
        if (host.matches("[\\d.]+") || host.contains(":")) return InetAddress.getByName(host);
        InetAddress a = known.get(host);
        if (a != null) return a;
        try {
            a = dns == null ? null : ask(host);
        } catch (IOException | RuntimeException e) {
            // No contesta: el del equipo
        }
        if (a == null) {
            for (InetAddress x : InetAddress.getAllByName(host)) if (x.getAddress().length == 4) a = x;
            if (a == null) throw new UnknownHostException(host);
        }
        known.put(host, a);
        return a;
    }

    private InetAddress ask(String host) throws IOException {
        ByteArrayOutputStream q = new ByteArrayOutputStream();
        int id = new SecureRandom().nextInt(65536);
        q.write(new byte[] {(byte) (id >> 8), (byte) id, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0});
        for (String part : java.net.IDN.toASCII(host).split("\\.")) {
            q.write(part.length());
            q.write(part.getBytes(StandardCharsets.US_ASCII));
        }
        q.write(new byte[] {0, 0, 1, 0, 1});
        try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(from, 0))) {
            s.setSoTimeout(2500);
            s.connect(dns, 53);
            s.send(new DatagramPacket(q.toByteArray(), q.size()));
            byte[] b = new byte[1500];
            DatagramPacket p = new DatagramPacket(b, b.length);
            s.receive(p);
            if ((b[0] & 255) != id >> 8 || (b[1] & 255) != (id & 255)) return null;
            int at = q.size();
            for (int n = (b[6] & 255) << 8 | b[7] & 255; n > 0 && at + 12 < p.getLength(); n--) {
                while (b[at] != 0 && (b[at] & 0xC0) != 0xC0) at += (b[at] & 255) + 1;
                at += b[at] == 0 ? 1 : 2;
                int type = (b[at] & 255) << 8 | b[at + 1] & 255, length = (b[at + 8] & 255) << 8 | b[at + 9] & 255;
                at += 10;
                if (type == 1 && length == 4) return InetAddress.getByAddress(new byte[] {b[at], b[at + 1], b[at + 2], b[at + 3]});
                at += length;
            }
        }
        return null;
    }

    private interface Work { void run() throws IOException; }

    private static void thread(String name, Work what) {
        Thread t = new Thread(() -> {
            try {
                what.run();
            } catch (IOException e) {
                // Se ha cerrado uno de los dos lados
            }
        }, name);
        t.setDaemon(true);
        t.start();
    }

    private void shut(java.io.Closeable c) {
        if (c == null) return;
        open.remove(c);
        try {
            c.close();
        } catch (IOException e) {
            // Ya estaba cerrada
        }
    }
}
