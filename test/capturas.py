"""Recorre la app en un emulador y guarda una captura de cada pantalla. Todo son datos de ejemplo."""
import hashlib
import http.server
import json
import os
import re
import secrets
import subprocess
import sys
import tempfile
import threading
import struct
import time
import zlib
import urllib.request
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "servidor"))
import mi_iptv
from cryptography.fernet import Fernet

KIND, OUT = sys.argv[1], sys.argv[2]
PASSWORD = "ejemplo" + secrets.token_hex(6)
LIST_URL = "http://10.0.2.2:9000/get.php?username=demo&password=demo"
VPN = ""  # la prepara vpn_server()
CHANNELS = [
    ("ES | Deportes", ["Deportes Uno HD", "Deportes Dos HD", "Motor Total", "Fútbol 24h", "Ajeno Sport 3"]),
    ("ES | Generales", ["Canal Uno", "Canal Dos", "Canal Tres HD", "Canal Cuatro"]),
    ("ES | Cine", ["Cine Estreno", "Cine Clásico", "Series Plus"]),
    ("ES | Noticias", ["Noticias 24h", "Info Directo"]),
    ("ES | Infantil", ["Peques TV", "Dibujos HD"]),
    ("UK | Sports", ["Sports One", "Sports Two"]),
]
BIG = 8151  # canales de la lista grande
OTHERS = ("Tele del salón", "Fire Stick dormitorio", "Tablet antigua", "Tele nueva")
ADMIN = ""
os.makedirs(OUT, exist_ok=True)


PROGRAMMES = {
    "Deportes": ("Deportes", ["Resúmenes de la jornada", "El tercer tiempo", "Leyendas del deporte", "Tertulia de vestuario"]),
    "Generales": ("Entretenimiento", ["Cocina de temporada", "El gran concurso", "Informativo de la noche", "Viaje al norte"]),
    "Cine": ("Cine, Aventuras", ["La isla perdida", "Noche en la ciudad", "El último tren", "Verano azul marino"]),
    "Noticias": ("Información, Informativo", ["Noticias en directo", "Economía al día", "El tiempo", "Entrevista abierta"]),
    "Infantil": ("Infantil", ["Los piratas del parque", "Robots amigos", "La clase de música", "Cuentos de animales"]),
}


def guide():
    """Guía inventada con la forma de la abierta: canales por nombre y partidos marcados con DIRECTO."""
    stamp = lambda h: time.strftime("%Y%m%d%H%M%S +0000", time.gmtime(time.time() + h * 3600))
    # El primero acaba en 12 minutos, para probar el aviso en pantalla de lo que viene después
    games = {"Deportes Uno HD": (-1.5, 0.2, "Real Madrid - Bayern"), "Deportes Dos HD": (2.9, 4.9, "Arsenal - PSG"),
             "Fútbol 24h": (26, 28, "Inter - Barcelona"), "Canal Ajeno HD": (50, 52, "Chelsea - Juventus")}
    names, shows = [], []

    def show(channel, start, stop, title, category):
        shows.append('<programme channel="%s" start="%s" stop="%s"><title>%s</title><category>%s</category></programme>'
                     % (channel, stamp(start), stamp(stop), title, category))

    channels = [(g[5:], n) for g, all in CHANNELS if g.startswith("ES") for n in all] + [("", "Canal Ajeno HD")]
    for i, (group, name) in enumerate(channels):
        names.append('<channel id="g%d"><display-name>%s</display-name><icon src="http://10.0.2.2:9000/logo/g%d.png" /></channel>'
                     % (i, name.replace(" HD", " FHD"), i))
        start, stop, title = games.get(name, (99, 99, ""))
        if title:
            show("g%d" % i, start, stop, "DIRECTO Jornada 7: %s T26/27 · Champions League" % title, "Deportes, Fútbol")
        if group:
            category, titles = PROGRAMMES[group]
            at, k = -0.3 - i % 3 * 0.2 if start > 0 else stop, i
            while at < 72:
                end = at + (0.5, 1, 1.75)[k % 3]
                if at < start < end:
                    end = start
                if not start <= at < stop:
                    show("g%d" % i, at, end, titles[k % 4], category)
                at, k = stop if at == start else end, k + 1
    return "<tv>" + "".join(names) + "".join(shows) + "</tv>"


def vpn_server():
    """Servidor OpenVPN de verdad en esta máquina, que el emulador ve como 10.0.2.2. Devuelve el .ovpn del cliente."""
    import datetime
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

    def pem(key):
        return key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()).decode()

    def cert(name, key, issuer, signer, usage=None):
        now = datetime.datetime.now(datetime.timezone.utc)
        b = (x509.CertificateBuilder().subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, name)]))
             .issuer_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, issuer)])).public_key(key.public_key())
             .serial_number(x509.random_serial_number()).not_valid_before(now - datetime.timedelta(days=1))
             .not_valid_after(now + datetime.timedelta(days=30))
             .add_extension(x509.BasicConstraints(ca=usage is None, path_length=None), critical=True))
        if usage is None:
            b = b.add_extension(x509.KeyUsage(True, False, False, False, False, True, True, False, False), critical=True)
        else:
            b = (b.add_extension(x509.KeyUsage(True, False, True, False, True, False, False, False, False), critical=True)
                 .add_extension(x509.ExtendedKeyUsage([usage]), critical=False))
        return b.sign(signer, hashes.SHA256()).public_bytes(serialization.Encoding.PEM).decode()

    ca, server, client = (ec.generate_private_key(ec.SECP256R1()) for _ in range(3))
    ca_pem = cert("Prueba Lemonade", ca, "Prueba Lemonade", ca)
    folder = "/tmp/vpn"
    os.makedirs(folder, exist_ok=True)
    files = {"ca.crt": ca_pem, "server.crt": cert("servidor", server, "Prueba Lemonade", ca, ExtendedKeyUsageOID.SERVER_AUTH),
             "server.key": pem(server),
             "check.sh": '#!/bin/sh\n[ "$(sed -n 1p "$1")" = demo ] && [ "$(sed -n 2p "$1")" = clave-demo ]\n',
             "server.conf": "port 1194\nproto tcp\ndev tun\ntopology subnet\nserver 10.9.0.0 255.255.255.0\nca ca.crt\ncert server.crt\n"
                            "key server.key\ndh none\nauth-user-pass-verify /tmp/vpn/check.sh via-file\nscript-security 2\n"
                            "keepalive 10 60\nverb 3\n"}
    for name, text in files.items():
        with open(os.path.join(folder, name), "w") as f:
            f.write(text)
    os.chmod(folder + "/check.sh", 0o755)
    subprocess.run(["sudo", "openvpn", "--cd", folder, "--config", "server.conf", "--daemon", "--log", folder + "/server.log"], check=True)
    return ("client\ndev tun\nproto tcp\nremote 10.0.2.2 1194\nnobind\nremote-cert-tls server\nauth-user-pass\nverb 3\n"
            "<ca>\n%s</ca>\n<cert>\n%s</cert>\n<key>\n%s</key>\n"
            % (ca_pem, cert("cliente", client, "Prueba Lemonade", ca, ExtendedKeyUsageOID.CLIENT_AUTH), pem(client)))


def vpn_log():
    return subprocess.run(["sudo", "cat", "/tmp/vpn/server.log"], capture_output=True, text=True).stdout


def vpn(name):
    """Conecta de verdad con el servidor, lo comprueba en él, y desconecta."""
    tap("VPN OFF")
    try:
        find("VPN ON", 120)
    except SystemExit:
        print(vpn_log()[-4000:], flush=True)
        log = adb("logcat", "-d").decode(errors="replace").splitlines()
        keep = re.compile(r"MiIPTV-VPN|OpenVPN|ovpn|AndroidRuntime: (FATAL|\s+at|Caused|Process)|F DEBUG| Vpn |tun0")
        skip = re.compile(r"AccessibilityNodeInfoDumper|uiautomator|Finsky|NotificationService|ToastPresenter")
        print("\n".join(l[:400] for l in log if keep.search(l) and not skip.search(l))[-30000:], flush=True)
        for cmd in (["ps", "-A"], ["dumpsys", "connectivity"], ["run-as", "com.javier.iptv", "ls", "-la", "cache", "files"]):
            try:
                out = adb("shell", *cmd).decode(errors="replace")
                print("$", " ".join(cmd), "\n" + "\n".join(l for l in out.splitlines() if cmd[0] == "run-as" or re.search(r"javier|ovpn|VPN|vpn", l))[:3000], flush=True)
            except Exception as e:
                print("$", " ".join(cmd), e, flush=True)
        raise
    shot(name)
    if "Peer Connection Initiated" not in vpn_log():
        raise SystemExit("La app dice que hay VPN, pero el servidor no ha visto la conexión")
    tap("VPN ON")
    find("VPN OFF", 60)
    end = time.time() + 60
    while "client-instance exiting" not in vpn_log() and "Connection reset" not in vpn_log():
        if time.time() > end:
            print(vpn_log()[-3000:], flush=True)
            raise SystemExit("La app dice que ha cortado la VPN, pero el servidor la sigue viendo")
        time.sleep(2)
    print("VPN conectada y cortada de verdad", flush=True)


LOGOS = set()  # los logos que la app ha pedido


def logo():
    """Un logo blanco de 16 x 8, como los de la guía abierta, que son para fondo oscuro."""
    rows = b"".join(b"\x00" + b"\xff" * 64 for _ in range(8))
    chunk = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 8, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def logos():
    """La guía se baja sola al cargar la lista y con ella llegan los logos de los canales."""
    end = time.time() + 90
    while not LOGOS and time.time() < end:
        time.sleep(1)
    assert LOGOS, "la app no ha pedido ningún logo"
    time.sleep(2)


def calendar():
    """Calendario inventado con la forma del abierto: una jornada sin hora y otra con ella."""
    day = lambda d: time.strftime("%Y-%m-%d", time.gmtime(time.time() + d * 86400))
    games = [("Matchday 20", day(-3), "16:00", "Arsenal FC", "Everton FC"), ("Matchday 21", day(9), None, "Arsenal FC", "Chelsea FC"),
             ("Matchday 22", day(16), "17:30", "Liverpool FC", "Arsenal FC"), ("Matchday 22", day(16), "15:00", "Fulham FC", "Leeds United FC")]
    return json.dumps({"name": "Liga inventada", "matches": [
        {"round": r, "date": d, **({"time": t} if t else {}), "team1": a, "team2": b} for r, d, t, a, b in games]}, indent=1)


BROKEN = False  # los canales del proveedor inventado dejan de dar señal


class Provider(http.server.BaseHTTPRequestHandler):
    """Proveedor inventado: lista, guía y una emisión de prueba."""

    def log_message(self, *a):
        pass

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/get.php" and "grande" in self.path:  # del tamaño de una lista de verdad, para medir la carga
            data = "#EXTM3U\n" + "".join(
                '#EXTINF:-1 tvg-id="" tvg-logo="http://10.0.2.2:9000/logo/%d.png" group-title="ES | Grupo %d",ES - Canal %d HD\nhttp://10.0.2.2:9000/live/%d.ts\n'
                % (i % 900, i % 206, i, i) for i in range(BIG))
        elif path == "/get.php":
            data = "#EXTM3U\n" + "".join(
                '#EXTINF:-1 tvg-id="" group-title="%s",%s\nhttp://10.0.2.2:9000/live/%d.ts\n' % (g, n, i)
                for g, names in CHANNELS for i, n in enumerate(names))
        elif path == "/xmltv.php":
            data = "<tv></tv>"  # como el proveedor real, que no enlaza sus canales con la guía
        elif path == "/guia.xml":
            data = guide()
        elif path.startswith("/logo/"):
            LOGOS.add(path)
            data = logo()
        elif re.fullmatch(r"/calendario/\d{4}-\d\d/en\.1\.json", path):
            data = calendar()
        elif path.startswith("/calendario/"):
            self.send_error(404)  # como el abierto con las ligas que no tiene
            return
        elif BROKEN:
            self.send_error(404)  # el canal no da señal
            return
        else:
            with open("/tmp/emision.ts", "rb") as f:
                data = f.read()
        data = data if isinstance(data, bytes) else data.encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        try:
            self.wfile.write(data)
        except OSError:
            pass


def service(app):
    """El servicio más la APK, que en el servidor real entrega nginx."""

    class Handler(mi_iptv.handler(app)):
        def do_GET(self):
            if self.path != "/iptv.apk":
                return super().do_GET()
            with open(os.path.join(app.web, "iptv.apk"), "rb") as f:
                data = f.read()
            self.send_response(200)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            # A trozos y con pausas: da tiempo a ver la barra de la descarga, y la pantalla se está quieta
            # entre trozo y trozo, que es cuando la prueba puede leerla
            for at in range(0, len(data), 8 << 20):
                self.wfile.write(data[at:at + (8 << 20)])
                self.wfile.flush()
                time.sleep(3)

    return Handler


def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True, timeout=60).stdout


def nodes():
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/v.xml")
        return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/v.xml")).iter("node"))
    except (subprocess.SubprocessError, ET.ParseError):
        return []


def find(text, seconds=40):
    end = time.time() + seconds
    while time.time() < end:
        for n in nodes():
            if re.fullmatch(text, n.get("text") or n.get("content-desc") or ""):
                return n
        time.sleep(1)
    shot("error")
    raise SystemExit("No aparece: " + text)


def tap(text, hold=False):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(text).get("bounds")))
    x, y = str((x1 + x2) // 2), str((y1 + y2) // 2)
    adb("shell", "input", *(("swipe", x, y, x, y, "900") if hold else ("tap", x, y)))
    time.sleep(1.5)


def write(text):
    adb("shell", "input text '%s'" % text.replace(" ", "%s"))
    time.sleep(0.5)


def write_password():
    """Al salir el teclado la ventana se mueve y a veces se pierde lo escrito: no se sigue hasta que está entero."""
    tap("Contraseña")
    for _ in range(3):
        write(PASSWORD)
        for _ in range(5):
            typed = [n.get("text") or "" for n in nodes() if n.get("password") == "true"]
            if typed and len(typed[0]) == len(PASSWORD) and typed[0] != "Contraseña":
                return
            time.sleep(1)
        print("contraseña incompleta:", [len(t) for t in typed], flush=True)
        keys("123", *["67"] * (len(PASSWORD) + 2))  # al final y borrar
    raise SystemExit("la contraseña no se queda escrita")


def back():
    adb("shell", "input", "keyevent", "4")
    time.sleep(1.5)


def keys(*codes):
    """Botones del mando."""
    for code in codes:
        adb("shell", "input", "keyevent", code)
        time.sleep(0.5)


def shot(name):
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))
    print("captura", name, flush=True)


def api(path, body, token=""):
    req = urllib.request.Request("http://127.0.0.1:8787" + path, body and json.dumps(body).encode(), {"Authorization": "Bearer " + token})
    with urllib.request.urlopen(req) as r:
        return json.load(r)


def scroll_to(text):
    """Baja por la lista hasta que aparece."""
    for _ in range(6):
        if any(re.fullmatch(text, n.get("text") or "") for n in nodes()):
            return
        adb("shell", "input swipe 540 1500 540 700 400")
        time.sleep(1)
    find(text, 5)


def follow():
    tap("Seguir")
    find("¿Qué quieres seguir\\?")
    if KIND == "movil":
        shot("12-seguir-deportes")
    tap("Fútbol · Torneos")
    tap("Champions League")
    tap("Copa del Rey")
    find("✓ Siguiendo")
    if KIND == "movil":
        shot("12b-seguir-torneos")
    tap("Listo")


def guide_phone():
    tap("Guía")
    find("Ver ahora", 90)
    time.sleep(1)
    shot("11-guia-ahora")
    tap("Cine")
    find("La isla perdida|Noche en la ciudad|El último tren|Verano azul marino")
    shot("11b-guia-cine")
    tap("Todo")
    tap("Mañana")
    find("2[0-3]:[0-5]\\d")  # el día se abre por la noche, no de madrugada
    tap("Avísame")
    find("Te avisaré 15 min antes")
    shot("11c-guia-manana")
    tap("Buscar")
    tap("Programa, equipo o canal")
    write("arsenal")
    find("Arsenal .*|.*Arsenal - PSG")
    shot("11d-guia-buscar")
    tap("Cerrar")
    tap("Lo que sigo")
    follow()
    find("Real Madrid")
    find("Chelsea")
    shot("13-lo-que-sigo")
    # Filtro por lo que se sigue
    tap("Copa del Rey")
    find("Ningún partido de lo que sigues en los próximos días")
    tap("Todo")
    find("Real Madrid")
    # Un canal de la guía que no está con ese nombre en la lista se elige a mano y se recuerda
    scroll_to("Canal Ajeno · toca para buscarlo en tu lista.*")
    tap("Canal Ajeno · toca para buscarlo en tu lista.*")
    find("¿Cuál es Canal Ajeno en tu lista\\?")
    if any(re.fullmatch("Canal Uno|Deportes Uno HD", n.get("text") or "") for n in nodes()):
        raise SystemExit("Sugiere canales que no se parecen")
    shot("13b-buscar-canal")
    tap("Ajeno Sport 3")
    find("Canal Ajeno · \\d\\d:\\d\\d a .*")
    # Las jornadas que la guía todavía no trae salen del calendario
    scroll_to("Más adelante, según el calendario")
    scroll_to("Jornada 22 · .*")
    find("Jornada 21 · .*")
    find("Día por confirmar")
    shot("13c-proximas-jornadas")
    adb("shell", "input swipe 540 700 540 1700 200")
    adb("shell", "input swipe 540 700 540 1700 200")
    time.sleep(1)
    # Cada móvil puede cambiar cuándo le avisan
    tap("Avisos")
    find("Mis avisos")
    find("Son los que ha puesto el administrador.*")
    shot("14-mis-avisos")
    tap("3 horas antes")
    tap("Guardar")
    find("Lo que sigo")
    own = lambda: next((d["when"], d["own"]) for d in api("/api/admin/state", None, ADMIN)["devices"] if d["status"] == "approved" and d["name"] not in OTHERS)
    if own() != ("1440,10:00,15", True):
        raise SystemExit("Los avisos del móvil no se han guardado: %s" % (own(),))
    tap("Avisos")
    find("Los has elegido tú para este móvil")
    tap("Usar los de mi lista")
    find("Lo que sigo")
    if own() != ("1440,10:00,180,15", False):
        raise SystemExit("El móvil no ha vuelto a los avisos de su lista: %s" % (own(),))
    tap("Seguir")
    tap("Mis equipos")
    find("Nombre tal como sale en la guía")
    shot("14b-mis-equipos")
    back()
    adb("shell", "cmd uimode night yes")
    time.sleep(3)
    find("Lo que sigo")
    shot("14c-guia-oscuro")
    adb("shell", "cmd uimode night no")
    time.sleep(3)
    back()


def guide_tv():
    tap("Guía")
    find("Deportes Uno, .*Real Madrid - Bayern", 90)
    time.sleep(1)
    shot("3-guia")
    keys("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT")
    shot("3b-guia-mando")
    keys("KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_UP", "KEYCODE_DPAD_UP")
    find("Deportes Uno, .*Real Madrid - Bayern")
    keys("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_CENTER")
    find("Quitar aviso|Ver canal") # si empieza en menos de 15 minutos, el aviso sale al momento y tapa el botón
    shot("3c-guia-avisame")
    find("Ver canal", 60)
    shot("3d-aviso-en-pantalla")
    back()
    tap("Lo que sigo")
    follow()
    find("Próximos partidos")
    shot("3e-lo-que-sigo")
    find("Jornada 21 · día por confirmar")
    find("Canal por confirmar")
    back()


def notified(text):
    """El aviso de la lista tiene que llegar al móvil sin tocar nada más."""
    end = time.time() + 90
    while text not in adb("shell", "dumpsys notification --noredact").decode(errors="replace"):
        if time.time() > end:
            shot("error")
            raise SystemExit("No ha llegado el aviso: " + text)
        time.sleep(3)
    adb("shell", "cmd statusbar expand-notifications")
    time.sleep(2)
    shot("18-aviso-de-la-lista")
    adb("shell", "cmd statusbar collapse")
    time.sleep(1)


def tech(name, player="normal"):
    """Con OK salen arriba los datos técnicos del canal: reproductor, formato, imágenes pintadas y tropiezos."""
    text = r"(?s)Reproductor %s · .*Imágenes perdidas \d+ de [1-9]\d*\nPantalla a \d+ Hz\n.*Esperas \d+ · reconexiones \d+ · imagen parada \d+" % player
    adb("shell", "input keyevent 23")
    time.sleep(2)
    if not any(re.fullmatch(text, n.get("text") or "") for n in nodes()):
        adb("shell", "input tap 900 300")  # en el móvil, un toque: la primera tecla solo saca la pantalla del modo táctil
    seen = find(text).get("text")
    print("DATOS", KIND, name, "|", " | ".join(seen.split("\n")), flush=True)
    if "sin imagen" in seen:  # pasa si el reproductor heredado del canal en pequeño no llega a pintar en la pantalla nueva
        sys.exit("El canal se oye pero no se ve: " + seen.split("\n")[0])
    shot(name)


def viewing():
    return any((n.get("text") or "") == "▶ Viendo ahora" for n in nodes())


def watch(channel, name=None):
    """Un toque pone el canal en pequeño sin salir de la lista; otro en el mismo canal, a pantalla completa."""
    if not viewing():
        tap(channel)
        find("▶ Viendo ahora")
        find("En directo", 60)  # ya se ve en pequeño
        if name:
            time.sleep(3)
            shot(name)
    tap(channel)


def light():
    """Si el fondo de la pantalla es claro: el punto del borde izquierdo, a media altura."""
    raw = adb("exec-out", "screencap")
    w, h = struct.unpack("<II", raw[:8])
    at = len(raw) - w * h * 4 + (h // 2 * w + 4) * 4
    return sum(raw[at:at + 3]) > 380


def painted():
    """Si a media altura de la pantalla hay imagen y no solo negro: la emisión de prueba son barras de colores."""
    raw = adb("exec-out", "screencap")
    w, h = struct.unpack("<II", raw[:8])
    row = len(raw) - w * h * 4 + h // 2 * w * 4
    return sum(max(raw[row + x * 4:row + x * 4 + 3]) > 90 for x in range(w // 10, w, w // 10)) >= 5


def look(name, other, usual):
    """El aspecto se elige en Más y la pantalla se vuelve a pintar con él; al final queda como estaba."""
    before = light()
    tap("Más")
    tap("Aspecto: automático")
    tap(other)
    find("Deportes Uno HD")
    assert light() != before, "el aspecto no ha cambiado"
    shot(name)
    tap("Más")
    tap("Aspecto: " + other.lower())
    tap(usual)
    find("Deportes Uno HD")
    assert light() == before, "el aspecto no ha vuelto"
    tap("Más")
    tap("Licencias")
    tap("OpenVPN")
    find("(?s).*puede pedir el código fuente.*")  # la licencia del motor de la VPN obliga a decirlo
    back()


def mini_off():
    """Al volver de pantalla completa el canal sigue en pequeño, y Atrás lo quita sin salir de la lista."""
    find("En directo", 60)
    end = time.time() + 20
    while not viewing() and time.time() < end:  # con imagen en marcha, leer la pantalla falla a veces
        time.sleep(2)
    if not viewing():
        shot("error")
        raise SystemExit("el canal no sigue en pequeño al volver")
    back()
    find("Deportes Uno HD")
    assert not viewing(), "Atrás no ha quitado el canal en pequeño"


def crash(name):
    """Si la app se cierra por un fallo, enseña el motivo en pantalla, sin direcciones ni claves, y deja abrirla otra vez."""
    # Con otra acción: si la orden es igual a la que abrió la app, Android solo la trae al frente
    adb("shell", "am start -n com.javier.iptv/.MainActivity -a com.javier.iptv.PRUEBA --ez fallo true")
    find("Lemonade se ha cerrado por un fallo", 40)
    text = " ".join((n.get("text") or "") for n in nodes())
    assert "IllegalStateException" in text and "[dirección oculta]" in text and "usuario:clave" not in text and "password=p" not in text, text[:800]
    shot(name)
    tap("Abrir Lemonade de nuevo")
    if find("Ver TV|Deportes Uno HD", 60).get("text") == "Ver TV":
        tap("Ver TV")
    find("Deportes Uno HD", 60)


def open_folder(name="Todos los canales"):
    """En el móvil los canales van en carpetas: se vuelve al listado, si hay una abierta, y se abre otra."""
    if find(re.escape(name) + "|‹  Carpetas.*", 90).get("text") != name:
        tap("‹  Carpetas.*")
        find(name)
    shot("0-carpetas")
    tap(name)


def country():
    """Los países van por continentes, que se despliegan; España y todos, arriba."""
    tap("España")
    find("Europa")
    shot("09-pais")
    tap("Europa")
    find("Reino Unido")
    shot("09a-pais-europa")
    tap("Reino Unido")
    find("Sports")  # la carpeta de los canales de ese país
    tap("Reino Unido")
    tap("España")
    open_folder()
    find(r"16 canales.*")


def stars(name, chosen, token):
    """La estrella pone arriba un tipo de carpeta o una carpeta; con el mando, manteniendo pulsado. Vale para toda la lista."""
    other = api("/api/register", {"name": "Otro de la lista"})["token"]
    other_id = next(d["id"] for d in api("/api/admin/state", None, token)["devices"] if d["name"] == "Otro de la lista")
    api("/api/admin/device", {"id": other_id, "status": "approved", "list": chosen}, token)

    def until(what, ready):
        end = time.time() + 60  # la app pregunta al servidor cada 30 s
        while not ready():
            assert time.time() < end, what
            time.sleep(1)

    order = lambda: [n.get("text") for n in nodes() if n.get("text") in ("DESTACADAS", "DEPORTES", "TELE", "CINE Y SERIES", "NOTICIAS", "INFANTIL")]
    if KIND == "movil":
        back()
    for hold, option, first in (("Generales", "☆ Poner arriba todo Tele", ["TELE", "DEPORTES"]),
                                ("Cine", "☆ Poner arriba la carpeta Cine", ["DESTACADAS", "TELE"]),
                                ("Cine", "★ Quitar de arriba la carpeta Cine", ["TELE", "DEPORTES"]),
                                ("Generales", "★ Quitar de arriba todo Tele", ["DEPORTES", "TELE"])):
        tap(hold, hold=True)
        find(re.escape(option))
        if option.startswith("☆ Poner arriba la carpeta"):
            shot(name + "-opciones")
        tap(re.escape(option))
        time.sleep(1)
        if first[0] == "DESTACADAS":
            shot(name)
        assert order()[:2] == first, "%s: %s" % (option, order())
        if option == "☆ Poner arriba todo Tele":
            until("La estrella no llega a los demás", lambda: api("/api/me", None, other)["stars"] == "Tele")
    until("Quitar la estrella no llega a los demás", lambda: api("/api/me", None, other)["stars"] == "")
    api("/api/stars", {"on": "Noticias"}, other)
    until("La estrella de otro aparato no llega", lambda: order()[:1] == ["NOTICIAS"])
    api("/api/stars", {"off": "Noticias"}, other)
    until("La estrella que quita otro aparato no se va", lambda: order()[:1] == ["DEPORTES"])
    api("/api/admin/device/delete", {"id": other_id}, token)
    if KIND == "movil":
        tap("☆")  # la primera estrella es la del rótulo de deportes
        find("★")
        tap("★")
        open_folder()


def restart():
    adb("shell", "am force-stop com.javier.iptv")
    adb("shell", "am", "start", "-W", "-n", "com.javier.iptv/.MainActivity")


def start(name):
    """Con qué se abre la app en este aparato: primero un canal, que se pone solo, y luego la carpeta con todos."""
    tap("Más")
    tap("Al abrir: lo primero")
    find(r"España \(sugerido\)")
    shot(name)
    tap("Un canal…")
    find("Carpetas de España")
    shot(name + "-carpetas")
    tap("Cine")
    tap("Cine Clásico")
    restart()
    if find("Ver TV|▶ Viendo ahora", 90).get("text") == "Ver TV":
        tap("Ver TV")
    find("▶ Viendo ahora", 60)
    find("En directo", 60)
    find("Cine Estreno")  # se ha abierto en la carpeta del canal
    shot(name + "-canal")
    back()
    assert not viewing(), "Atrás no ha quitado el canal en pequeño"
    tap("Más")
    tap("Al abrir: Cine Clásico")
    tap("Una carpeta…")
    tap("Todos los canales")
    if KIND == "movil":
        back()  # de los canales de la carpeta al listado de carpetas
        find("DEPORTES")
        open_folder()
    else:
        tap("Todos los canales")
    find("Deportes Uno HD")


def ask_access():
    """Quien pide acceso dice su nombre; hasta entonces el aparato no llega al servidor."""
    if KIND != "tele":  # en la tele la casilla ya tiene el foco y el teclado sale solo
        tap("Tu nombre")
    write("Ana Prueba")
    keys("66")  # la tecla de enviar del teclado
    find("Pendiente de aprobar", 60)


def unnamed(app):
    """El administrador entra sin dar nombre y su aparato queda aprobado; si se elimina, hay que decir quién es."""
    tap("Soy el administrador")
    write_password()
    tap("(?i)entrar")
    find("Ver TV", 60)
    devices = app.state()["devices"]
    assert [d["status"] for d in devices] == ["approved"] and devices[0]["name"].startswith("Administrador · "), devices
    tap("Administración")
    tap("Cerrar sesión")
    find("Dispositivo aprobado", 60)
    app.delete_device({"id": devices[0]["id"]})
    find("¿Quién eres\\?", 60)


def smoke(folder_):
    """En un Android reciente, como el de los móviles de verdad: cada pantalla se abre y un canal se ve.

    No repite el recorrido entero: es para cazar lo que cambia de un Android a otro (la 0.3.85 no abría en Android 17)."""
    token = api("/api/login", {"password": PASSWORD})["token"]
    lists = api("/api/admin/list", {"name": "Lista casa", "url": LIST_URL}, token)
    api("/api/admin/device", {"id": lists["devices"][0]["id"], "status": "approved", "list": lists["lists"][0]["id"]}, token)
    find("Deportes Uno HD", 90)  # sin elegir nada, la app se abre con la primera carpeta
    back()
    find("DEPORTES")  # las carpetas van agrupadas por tipo, con su rótulo
    find(r"5 canales.*")
    open_folder()
    find("Deportes Uno HD", 90)
    find(r"hasta \d{1,2}:\d{2}", 90)  # debajo del canal, lo que echa ahora
    shot("1-canales")
    tap("Guía")
    find("Ver ahora", 90)
    shot("2-guia")
    back()
    find("Deportes Uno HD")
    watch("Deportes Uno HD", "3-canal-en-pequeno")
    end = time.time() + 40
    while not painted() and time.time() < end:
        time.sleep(2)
    shot("4-reproductor")
    assert painted(), "a pantalla completa no se ve el canal"
    # Si el canal deja de conectar, la app prueba sola con sus otros reproductores, sin nombrarlos, y si ninguno puede
    # lo dice; al volver la señal, el canal se ve otra vez
    global BROKEN
    BROKEN = True
    adb("shell", "logcat -c")
    adb("shell", "input keyevent 19")  # al canal siguiente
    find(r"(?s).*No se puede reproducir.*", 240)
    shot("4b-sin-senal")
    changes = adb("shell", "logcat -d -s MiIPTV:I").decode(errors="replace").count("optimizando el rendimiento")
    assert changes == 2, "con el canal sin señal debía probar sus otros dos reproductores y ha cambiado %d veces" % changes
    BROKEN = False
    adb("shell", "input keyevent 23")
    end = time.time() + 60
    while not painted() and time.time() < end:
        time.sleep(2)
    assert painted(), "al volver la señal el canal no se ve"
    back()
    mini_off()
    tap("Más")
    find(r"Versión 0\.3\.\d+")
    shot("5-mas")
    # Sin versión nueva en el servidor se puede preguntar, y lo dice claro
    tap("Buscar versión nueva")
    find("No hay versión nueva", 30)
    shot("5b-sin-version-nueva")
    tap("(?i)entendido")
    # El aspecto oscuro, elegido en el menú y también cuando es el móvil el que está en oscuro
    look("7-oscuro", "Oscuro", r"Automático \(como el móvil\)")
    assert light(), "en automático, con el móvil en claro, la app no está clara"
    adb("shell", "cmd uimode night yes")
    time.sleep(4)
    find("Deportes Uno HD")
    dark = not light()
    shot("8-oscuro-del-movil")
    adb("shell", "cmd uimode night no")
    assert dark, "con el móvil en oscuro la app sigue clara"
    time.sleep(4)
    find("Deportes Uno HD")
    crash("6-fallo")
    update(folder_)


def players(name, first, language):
    """Los otros dos reproductores se eligen en Más y el canal se ve con cada uno: tienen que pintar imágenes."""
    now = "automático"  # mientras no se elija uno a mano, el aparato usa el suyo y cambia solo si un canal va mal
    for label, option in (("normal", "Normal"), ("VLC", "VLC"), ("VLC por software", "VLC por software")):
        if label == first:
            continue
        tap("Más")
        tap("Reproductor: " + now)
        tap(option)
        tap("Más")
        find("Reproductor: " + label)
        back()
        find("En directo", 60)  # el canal en pequeño ha pasado al reproductor elegido
        watch("Deportes Uno HD")
        time.sleep(12)
        tech(name + "-" + label.lower().replace(" ", "-"), label)
        language = tracks(name + "-" + label.lower().replace(" ", "-") + "-idiomas", language)
        back()
        now = label


def now_next(name):
    """A pantalla completa, la barra del canal dice también qué echan ahora y después."""
    line = r"(?s)Deportes Uno HD\nAhora · .+ · hasta las \d{1,2}:\d{2}.*"
    for attempt in range(3):
        # En la tele, OK enseña la barra; en el móvil, un toque (la primera tecla solo saca la pantalla del modo táctil)
        adb("shell", "input keyevent 23" if KIND == "tele" else "input tap 900 300")
        end = time.time() + 6
        while time.time() < end:
            if any(re.fullmatch(line, n.get("text") or "") for n in nodes()):
                shot(name)
                time.sleep(8)  # hasta que la barra se quita: con ella a la vista, otro OK sería una pausa
                return
        time.sleep(3)
    shot("error")
    raise SystemExit("La barra del canal no dice qué echan")


def tracks(name, expected=None):
    """En el reproductor, el botón de menú enseña los idiomas del canal y sus subtítulos, y se cambia de uno a otro.

    Lo elegido se recuerda: expected es lo que se eligió la vez anterior, con otro reproductor. Devuelve lo elegido ahora."""
    on = r"Sonido: (Español|Inglés)  ✓"
    adb("shell", "input keyevent 82")
    find("Sonido y subtítulos")
    now = find(on).get("text")
    assert expected is None or now == expected + "  ✓", "no ha recordado el idioma: " + now
    find("Subtítulos: este canal no trae")
    shot(name)
    other = "Sonido: Inglés" if "Español" in now else "Sonido: Español"
    tap(other)
    end = time.time() + 40
    while True:
        time.sleep(4)
        adb("shell", "input keyevent 82")
        find("Sonido y subtítulos")
        if find(on).get("text") == other + "  ✓":
            break
        assert time.time() < end, "el canal no ha cambiado de idioma"
        back()
    back()
    return other


def pause(name):
    adb("shell", "input keyevent 85")
    find("Reproducir")
    shot(name)
    tap("Reproducir")
    time.sleep(1)
    shot(name.replace("pausa", "botones"))


def measure(list_id, token):
    """Lo que tarda la app con una lista del tamaño de una de verdad: al recibirla y al abrirse con ella ya guardada."""
    adb("logcat", "-c")
    api("/api/admin/list", {"id": list_id, "name": "Lista casa", "url": LIST_URL + "&grande=1"}, token)
    find(r"%d canales.*" % BIG, 120)
    adb("shell", "am force-stop com.javier.iptv")
    opened = adb("shell", "am", "start", "-W", "-n", "com.javier.iptv/.MainActivity").decode()
    began = time.time()
    if find(r"%d canales.*|Ver TV" % BIG, 120).get("text") == "Ver TV":  # en el móvil del administrador, su pantalla de inicio
        tap("Ver TV")
        find(r"%d canales.*" % BIG, 120)
    print("CARGA", KIND, "abrir la app:", " ".join(re.findall(r"(?:TotalTime|WaitTime): \d+", opened)),
          "| canales a la vista a los %.1f s (la prueba mira una vez por segundo)" % (time.time() - began), flush=True)
    shot("carga-lista-grande")
    for line in adb("logcat", "-d", "-s", "MiIPTV:I").decode(errors="replace").splitlines():
        if "lista de" in line:
            print("CARGA", KIND, line.split("MiIPTV", 1)[-1].strip(": "), flush=True)
    print("CARGA", KIND, "memoria:", " ".join(adb("shell", "dumpsys meminfo com.javier.iptv | grep -E 'TOTAL( PSS)?:?' | head -1").decode().split()), flush=True)
    api("/api/admin/list", {"id": list_id, "name": "Lista casa", "url": LIST_URL}, token)
    find("Deportes Uno HD", 120)


def update(folder):
    """Publica la versión 2 y comprueba que la app se actualiza sola a ella."""
    with open("/tmp/iptv-2.apk", "rb") as f:
        data = f.read()
    with open(os.path.join(folder, "iptv.apk"), "wb") as f:
        f.write(data)
    with open(os.path.join(folder, "version.json"), "w") as f:
        json.dump({"code": 2, "name": "0.3.2", "sha256": hashlib.sha256(data).hexdigest()}, f)
    names = {"movil": ("16-version-nueva", "16b-descargando", "17-confirmar-version", "17b-instalando", "17c-actualizada"),
             "tele": ("5-version-nueva", "5b-descargando", "6-confirmar-version", "6b-instalando", "6c-actualizada"),
             "arranque": ("9-version-nueva", "9b-descargando", "9c-confirmar-version", "9d-instalando", "9e-actualizada")}[KIND]
    find("Hay una versión nueva", 60)
    shot(names[0])
    tap("Actualizar")
    if KIND == "arranque":
        # Recién instalada, Android pide antes el permiso de instalar: al volver de darlo la actualización sigue sola
        # y si no lo da (en Android 17 puede dejarlo en "preguntar cada vez"), sigue igual y lo pide Android al instalar
        find("Permiso para actualizar")
        tap("(?i)continuar")
        find("(?i)always allow|allow from this source")
        shot("9a-permiso")
        back()
    # Mientras baja se ve por dónde va
    find(r"\d+ de \d+ MB", 45)
    find("Actualizando Lemonade")  # la pantalla dice por qué paso va
    find(r"\d+ %")
    find("1 Descargar")
    find("3 Instalar")
    shot(names[1])
    confirm = "(?i)actualizar|update|instalar|install"
    first = find(confirm + "|only this time|settings", 90)
    if not re.fullmatch(confirm, first.get("text") or ""):
        # Sin el permiso dado, Android lo pide aquí mismo antes de confirmar
        shot(names[2] + "-permiso")
        tap("(?i)only this time|settings")
        if (first.get("text") or "").lower() == "settings":  # hasta Android 16 manda a los ajustes
            tap("(?i)allow from this source")
            back()
    find(confirm, 60)
    shot(names[2])
    tap(confirm)
    shot(names[3])  # mientras Android instala, la ventana de la app lo dice y su barra sigue moviéndose
    # y no vuelve a ofrecer la versión: pulsar ahí "Actualizar" tiraba la instalación en marcha y empezaba de cero
    assert not any(n.get("text") == "Hay una versión nueva" for n in nodes()), "ofrece la versión otra vez mientras se instala"
    end = time.time() + 90
    while "versionCode=2 " not in adb("shell", "dumpsys package com.javier.iptv").decode():
        if time.time() > end:
            shot("error")
            raise SystemExit("La app no se ha actualizado")
        time.sleep(2)
    print("actualizada a la versión 2", flush=True)
    # Android cierra la app al cambiarla y no dice nada: la app se abre sola o, si el sistema no deja, avisa en el móvil
    told = lambda: "Lemonade actualizada" in adb("shell", "dumpsys notification --noredact").decode(errors="replace")
    front = lambda: "com.javier.iptv/" in adb("shell", "dumpsys activity activities | grep -i resumedactivity || true").decode()
    end = time.time() + 40
    while not told() and not front() and time.time() < end:
        time.sleep(1)
    if front():
        print("la app se ha abierto sola", flush=True)
        shot(names[4])
    elif KIND != "tele":
        assert told(), "al terminar de actualizarse la app ni se abre ni avisa"
        print("la app ha avisado de que está actualizada", flush=True)
        adb("shell", "cmd statusbar expand-notifications")
        time.sleep(2)
        shot(names[4])
        adb("shell", "cmd statusbar collapse")
    if not front():
        adb("shell", "am", "start", "-W", "-n", "com.javier.iptv/.MainActivity")
    # Al abrirse dice que ha terminado, en una ventana que hay que cerrar: que no quede la duda
    find("Actualizada", 60)
    find(r"Lemonade está en la versión 0\.3\.\d+")
    shot(names[4] + "-terminada")
    tap("Seguir")
    find("Ver TV|Deportes Uno HD", 60)
    time.sleep(5)
    assert not told(), "el aviso de actualizada sigue ahí con la app abierta"


def main():
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=25",
                    "-f", "lavfi", "-i", "sine=frequency=300", "-f", "lavfi", "-i", "sine=frequency=600", "-t", "60",
                    "-map", "0:v", "-map", "1:a", "-map", "2:a", "-c:v", "libx264", "-profile:v", "main",
                    "-pix_fmt", "yuv420p", "-g", "25", "-c:a", "aac",
                    # El canal de prueba viene en dos idiomas, para elegir entre ellos en el reproductor
                    "-metadata:s:a:0", "language=spa", "-metadata:s:a:1", "language=eng",
                    "-f", "mpegts", "/tmp/emision.ts"], check=True)
    global VPN
    VPN = vpn_server()
    folder = tempfile.mkdtemp()
    mi_iptv.set_password(folder, PASSWORD)
    app = mi_iptv.App(folder, Fernet.generate_key(), folder)
    for port, h in ((8787, service(app)), (9000, Provider)):
        threading.Thread(target=http.server.ThreadingHTTPServer(("127.0.0.1", port), h).serve_forever, daemon=True).start()

    adb("shell", "settings put global window_animation_scale 0; settings put global transition_animation_scale 0")
    adb("shell", "settings put secure show_ime_with_hard_keyboard 0")
    adb("install", "-r", "/tmp/iptv-1.apk")
    # Cambiar este permiso cierra la app, por eso va antes de abrirla
    if KIND != "arranque":  # en el Android reciente el permiso se da a mano, como en un móvil de verdad
        adb("shell", "appops set com.javier.iptv REQUEST_INSTALL_PACKAGES allow")
    # El permiso de VPN lo da una ventana de Android que el emulador de tele no trae
    adb("shell", "appops set com.javier.iptv ACTIVATE_VPN allow")
    if KIND == "arranque":  # en los Android nuevos el permiso de avisar se pide con una ventana del sistema
        adb("shell", "pm grant com.javier.iptv android.permission.POST_NOTIFICATIONS || true")
        # La primera vez que una app se pone a pantalla completa, Android lo explica en una ventana que se queda con Atrás
        adb("shell", "settings put secure immersive_mode_confirmations confirmed")
    adb("shell", "am", "start", "-W", "-n", "com.javier.iptv/.MainActivity")
    find("¿Quién eres\\?", 90)
    assert not app.state()["devices"], "el aparato se ha registrado sin decir quién lo pide"
    if KIND == "arranque":
        unnamed(app)
    shot({"movil": "00-quien-eres", "tele": "0-quien-eres"}.get(KIND, "0b-quien-eres"))
    ask_access()
    device = app.state()["devices"][0]["name"]
    assert device.startswith("Ana Prueba · "), device
    time.sleep(1)
    if KIND == "arranque":
        print("Android", adb("shell", "getprop", "ro.build.version.release").decode().strip(), flush=True)
        smoke(folder)
        return

    if KIND == "tele":
        shot("1-pendiente")
        token = api("/api/login", {"password": PASSWORD})["token"]
        api("/api/admin/vpn", {"name": "ejemplo.ovpn", "config": VPN, "user": "demo", "password": "clave-demo"}, token)
        # Primero una lista que no se puede bajar: la pantalla se abre igual, con el botón de la VPN, y lo dice
        lists = api("/api/admin/list", {"name": "Lista casa", "url": LIST_URL.replace(":9000", ":9001")}, token)
        api("/api/admin/list/alerts", {"id": lists["lists"][0]["id"], "when": "15", "follow": "Fútbol · Equipos/Arsenal"}, token)
        api("/api/admin/device", {"id": lists["devices"][0]["id"], "status": "approved", "list": lists["lists"][0]["id"]}, token)
        find("No se pudo cargar la lista: .*", 60)
        find("VPN OFF")
        shot("1b-sin-canales")
        # En cuanto la lista se puede bajar, los canales salen solos
        api("/api/admin/list", {"id": lists["lists"][0]["id"], "name": "Lista casa", "url": LIST_URL}, token)
        find("Deportes Uno HD", 60)
        logos()
        find(r"hasta \d{1,2}:\d{2}", 90)  # debajo del canal, lo que echa ahora
        shot("2-canales")
        vpn("2b-vpn-conectada")
        # Este dispositivo no es del administrador: en Más no sale nada de administración
        tap("Más")
        find("Actualizar lista")
        find(r"Versión 0\.3\.\d+") # la versión instalada, para saber cuál tiene cada aparato
        seen = [n.get("text") for n in nodes()]
        assert "Administración" not in seen and "Compartir nombres de canales" not in seen, seen
        shot("2c-mas")
        back()
        look("2d-claro", "Claro", r"Automático \(oscuro\)")
        guide_tv()
        # Lo que se sigue desde este aparato sube al servidor y vale para los demás de su lista
        end = time.time() + 30
        while "Champions League" not in api("/api/admin/state", None, token)["lists"][0]["follow"] and time.time() < end:
            time.sleep(1)
        shared = api("/api/admin/state", None, token)["lists"][0]["follow"]
        assert "Champions League" in shared and "Arsenal" in shared, shared
        watch("Deportes Uno HD", "3b-mini")
        time.sleep(12)
        shot("4-reproductor")
        now_next("4a-reproductor-ahora")
        tech("4b-reproductor-datos", "VLC")  # en la tele, de entrada, VLC
        language = tracks("4b-reproductor-idiomas")
        pause("4-reproductor-pausa")
        back()
        players("4c-reproductor", "VLC", language)
        mini_off()
        crash("4d-fallo")
        start("7-al-abrir")
        stars("8-estrellas", lists["lists"][0]["id"], token)
        measure(lists["lists"][0]["id"], token)
        update(folder)
        return

    shot("01-pendiente")
    # Otros dispositivos de ejemplo para que la pantalla de administrador no salga vacía
    global ADMIN
    ADMIN = token = api("/api/login", {"password": PASSWORD})["token"]
    me = app.state()["devices"][0]["id"]
    for name in OTHERS:
        api("/api/register", {"name": name})
    ids = {d["name"]: d["id"] for d in app.state()["devices"]}
    extra = api("/api/admin/list", {"name": "Lista salón", "url": "http://ejemplo.test/get.php?username=a&password=b"}, token)
    for name in ("Tele del salón", "Fire Stick dormitorio"):
        api("/api/admin/device", {"id": ids[name], "status": "approved", "list": extra["lists"][0]["id"]}, token)
    api("/api/admin/device", {"id": ids["Tablet antigua"], "status": "blocked"}, token)

    tap("Soy el administrador")
    find("Contraseña")
    shot("02-entrar-administrador")
    write_password()
    tap("Entrar|ENTRAR")
    find("Ver TV")
    shot("02b-inicio-administrador")
    tap("Administración")
    find("Pendiente")
    shot("03-administracion")
    tap("Listas .*")
    tap("Añadir lista")
    tap("Nombre")
    write("Lista casa")
    tap("http://…")
    write(LIST_URL)
    shot("04-lista-nueva")
    tap("Guardar|GUARDAR")
    find("Lista casa")
    shot("05-listas-y-dispositivos")
    tap("Lista salón")
    shot("05b-opciones-lista")
    tap("Elegir dispositivos")
    shot("05c-elegir-dispositivos")
    tap("Cancelar|CANCELAR")
    tap("Lista salón")
    tap("Avisos")
    find("Avisos de la lista")
    tap("Añadir otro aviso")
    tap("1 hora antes")
    tap("Añadir equipo o torneo")
    tap("Fútbol · Equipos")
    tap("Real Madrid")
    tap("Listo")
    find("Todos sus partidos")
    shot("05h-avisos-de-la-lista")
    tap("Guardar")
    find("Lista salón")
    saved = next(x for x in api("/api/admin/state", None, token)["lists"] if x["name"] == "Lista salón")
    if sorted(saved["when"].split(",")) != ["10:00", "1440", "15", "60"] or saved["follow"] != "Fútbol · Equipos/Real Madrid":
        raise SystemExit("Los avisos no se han guardado: %s" % saved)
    tap("VPN")
    shot("05d-vpn-sin-archivo")
    api("/api/admin/vpn", {"name": "ejemplo.ovpn", "config": VPN, "user": "demo", "password": "clave-demo"}, token)
    tap("ejemplo.ovpn")
    shot("05f-vpn-opciones")
    tap("Usuario y contraseña")
    shot("05g-vpn-usuario")
    tap("Cancelar|CANCELAR")
    shot("05e-vpn-con-archivo")
    tap("Dispositivos .*")
    tap("Pendiente")
    shot("06-opciones-dispositivo")
    tap("Aprobar y asignar lista")
    shot("07-asignar-lista")
    tap("Lista casa")
    find("Lista casa · .*")
    state = api("/api/admin/state", None, token)
    lists = {x["name"]: x["id"] for x in state["lists"]}
    mine = next(d for d in state["devices"] if d["id"] == me)
    if mine["status"] != "approved":
        raise SystemExit("El dispositivo del administrador no ha quedado aprobado")
    api("/api/admin/device", {"id": mine["id"], "list": lists["Lista casa"]}, token)
    # Avisos de un solo dispositivo, distintos de los de su lista
    tap("Tele del salón")
    if not any((n.get("text") or "") == "Avisos" for n in nodes()):
        tap("Tele del salón")  # la lista se estaba repintando con el cambio anterior y se comió el toque
    shot("07b-opciones-dispositivo-aprobado")
    tap("Avisos")
    find("Avisos del dispositivo")
    find("Tele del salón · ahora usa los de la lista Lista salón")
    tap("15 minutos antes")
    shot("07c-avisos-del-dispositivo")
    tap("Guardar")
    find("Lista salón · .* · avisos propios")
    tele = next(d for d in api("/api/admin/state", None, token)["devices"] if d["name"] == "Tele del salón")
    if (sorted(tele["when"].split(",")), tele["follow"], tele["own"]) != (["10:00", "1440", "60"], "Fútbol · Equipos/Real Madrid", True):
        raise SystemExit("Los avisos del dispositivo no se han guardado: %s" % tele)
    tap("Tele del salón")
    find("Avisos \\(propios\\)")
    back()
    api("/api/admin/list/alerts", {"id": lists["Lista casa"], "when": "1440,10:00,180,15", "follow": "Fútbol · Equipos/Arsenal"}, token)
    back()
    tap("Ver TV")
    open_folder()
    find("Deportes Uno HD")
    # La estrella de cada fila lo pone en favoritos; mantener pulsado sigue valiendo
    tap("☆")
    find("★")
    tap("Deportes Dos HD", hold=True)
    time.sleep(4)
    assert sum(1 for n in nodes() if n.get("text") == "★") == 2, "favoritos"
    logos()
    find(r"hasta \d{1,2}:\d{2}", 90)  # debajo del canal, lo que echa ahora
    shot("08-canales")
    # La lupa abre el buscador y, al pulsarla otra vez, lo cierra y lo vacía
    tap("Buscar canal")
    time.sleep(1)
    write("motor")
    find(r"Búsqueda · 1 canal.*")
    shot("08c-buscar")
    tap("Buscar canal")
    find(r"16 canales.*")
    vpn("08b-vpn-conectada")
    country()
    look("09b-oscuro", "Oscuro", r"Automático \(como el móvil\)")
    tap("Más")
    find("Administración") # aquí sí: en este móvil ha entrado el administrador
    shot("10-mas")
    # Los nombres de los canales para compartir: con su grupo y sin ninguna dirección
    tap("Compartir nombres de canales")
    time.sleep(3)
    names = adb("shell", "run-as", "com.javier.iptv", "cat", "cache/canales.txt").decode()
    assert re.search(r"Deportes Uno HD\t.*Deportes", names) and "://" not in names and "http" not in names, names[:400]
    shot("10b-compartir-canales")
    back()
    notified("Arsenal")
    guide_phone()
    watch("Deportes Uno HD", "14b-mini")
    time.sleep(12)
    shot("15-reproductor")
    now_next("15a-reproductor-ahora")
    tech("15b-reproductor-datos")
    language = tracks("15b-reproductor-idiomas")
    pause("15-reproductor-pausa")
    back()
    players("15c-reproductor", "normal", language)
    mini_off()
    crash("15d-fallo")
    start("19-al-abrir")
    stars("20-estrellas", lists["Lista casa"], token)
    measure(lists["Lista casa"], token)
    update(folder)


main()
