"""El servicio de verdad y un proveedor inventado, para recorrer la app de Windows. Todo son datos de ejemplo."""
import http.server
import json
import os
import subprocess
import sys
import tempfile
import threading
import time

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(ROOT, "servidor"))
import mi_iptv
from cryptography.fernet import Fernet

HOST = "http://127.0.0.1:9000"
BUILD = os.path.join(ROOT, "windows", "build")
CHANNELS = [
    ("ES | Deportes", ["Deportes Uno HD", "Deportes Dos ᶠʰᵈ", "Motor Total", "Fútbol 24h", "Ajeno Sport 3"]),
    ("ES | Generales", ["Canal Uno", "Canal Dos", "Canal Tres HD", "Canal Cuatro"]),
    ("ES | Cine", ["Cine Estreno", "Cine Clásico", "Series Plus"]),
    ("ES | Noticias", ["Noticias 24h", "Info Directo"]),
    ("ES | Infantil", ["Peques TV", "Dibujos HD"]),
    ("UK | Sports", ["Sports One", "Sports Two"]),
]
PROGRAMMES = {
    "Deportes": ("Deportes", ["Resúmenes de la jornada", "El tercer tiempo", "Leyendas del deporte", "Tertulia de vestuario"]),
    "Generales": ("Entretenimiento", ["Cocina de temporada", "El gran concurso", "Informativo de la noche", "Viaje al norte"]),
    "Cine": ("Cine, Aventuras", ["La isla perdida", "Noche en la ciudad", "El último tren", "Verano azul marino"]),
    "Noticias": ("Información, Informativo", ["Noticias en directo", "Economía al día", "El tiempo", "Entrevista abierta"]),
    "Infantil": ("Infantil", ["Los piratas del parque", "Robots amigos", "La clase de música", "Cuentos de animales"]),
}
BIG = 8151  # como la lista de verdad
STREAM = os.path.join(tempfile.gettempdir(), "emision.ts")
watching = 0  # conexiones abiertas con la emisión


def guide():
    stamp = lambda h: time.strftime("%Y%m%d%H%M%S +0000", time.gmtime(time.time() + h * 3600))
    games = {"Deportes Uno HD": (-0.7, 1.2, "Real Madrid - Bayern"), "Deportes Dos ᶠʰᵈ": (2.9, 4.9, "Arsenal - PSG"),
             "Fútbol 24h": (26, 28, "Inter - Barcelona"), "Canal Ajeno HD": (50, 52, "Chelsea - Juventus")}
    names, shows = [], []

    def show(channel, start, stop, title, category):
        shows.append('<programme channel="%s" start="%s" stop="%s"><title>%s</title><category>%s</category></programme>'
                     % (channel, stamp(start), stamp(stop), title, category))

    channels = [(g[5:], n) for g, every in CHANNELS if g.startswith("ES") for n in every] + [("", "Canal Ajeno HD")]
    for i, (group, name) in enumerate(channels):
        names.append('<channel id="g%d"><display-name>%s</display-name></channel>' % (i, name.replace(" HD", " FHD")))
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


class Provider(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def send(self, data):
        data = data if isinstance(data, bytes) else data.encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path = self.path.split("?")[0]
        lists, devices = app.data["lists"], app.data["devices"]
        if path == "/get.php" and "vpn" in self.path:
            self.send('#EXTM3U\n#EXTINF:-1 group-title="ES | Prueba",Sin VPN\n%s/live/0.ts\n'
                      '#EXTINF:-1 group-title="ES | Prueba",Solo por la VPN\nhttp://10.99.0.1:9001/live.ts\n' % HOST)
        elif path == "/get.php" and "grande" in self.path:
            self.send("#EXTM3U\n" + "".join('#EXTINF:-1 group-title="ES | Grupo %d",ES - Canal %d HD\n%s/live/%d.ts\n' % (i % 206, i, HOST, i)
                                            for i in range(BIG)))
        elif path == "/get.php":
            self.send("#EXTM3U\n" + "".join('#EXTINF:-1 group-title="%s",%s\n%s/live/%d.ts\n' % (g, n, HOST, i)
                                            for i, (g, n) in enumerate((g, n) for g, every in CHANNELS for n in every)))
        elif path == "/guia.xml":
            self.send(guide())
        elif path == "/live/1.ts" and "caido" in state:
            self.send_error(503)
        elif path.startswith("/live/"):
            self.live()
        elif path == "/salta":
            self.send_response(302)
            self.send_header("Location", "http://prueba.lemonade:9000/hls/lista.m3u8")
            self.end_headers()
        elif path == "/hls/lista.m3u8":  # a trozos y con los tres tipos de dirección
            self.send_response(200)
            self.send_header("Content-Type", "application/vnd.apple.mpegurl")
            self.send_header("Transfer-Encoding", "chunked")
            self.end_headers()
            for part in ("#EXTM3U\n#EXT-X-KEY:METHOD=NONE,URI=\"/clave\"\nuno.ts\n/hls/dos", ".ts\nhttp://prueba.lemonade:9000/hls/tres.ts\n"):
                self.wfile.write(b"%x\r\n%s\r\n" % (len(part), part.encode()))
            self.wfile.write(b"0\r\n\r\n")
        elif path.startswith("/hls/"):
            self.send(path)
        elif path.startswith("/nueva/"):  # la versión siguiente, para la prueba de actualizar
            with open(os.path.join(BUILD, "nueva", os.path.basename(path)), "rb") as f:
                self.send(f.read())
        # Mandos de la prueba
        elif path == "/vpn":
            with open(os.path.join(BUILD, "vpn.ovpn"), encoding="utf-8") as f:
                app.data["vpn"] = {"config": f.read(), "name": "prueba.ovpn", "updated": time.time(), "user": "demo", "password": "clave de prueba"}
            with app.lock:
                lists["l1"]["url"] = HOST + "/get.php?username=demo&password=demo&vpn=1"
            self.send("ok")
        elif path == "/clave-mala":
            app.data["vpn"]["password"] = "otra"
            self.send("ok")
        elif path == "/otro":
            app.register({"name": "Tele del salón"}, "127.0.0.9")
            self.send("ok")
        elif path == "/estado":
            self.send(json.dumps(app.state()))
        elif path == "/equipos":
            self.send(json.dumps([d["name"] for d in devices.values()]))
        elif path == "/estrellas":
            self.send(lists["l1"].get("stars", "").replace("\n", "|"))
        elif path == "/otras-estrellas":
            with app.lock:
                lists["l1"]["stars"] = "Infantil"
            self.send("ok")
        elif path == "/aprobar":
            with app.lock:
                lists["l1"] = {"name": "Demo", "url": HOST + "/get.php?username=demo&password=demo",
                               "follow": "Fútbol · Torneos/Champions League"}
                for d in devices.values():
                    d.update(status="approved", list="l1")
            self.send(json.dumps([d["name"] for d in devices.values()]))
        elif path == "/grande":
            with app.lock:
                lists["l1"]["url"] = HOST + "/get.php?username=demo&password=demo&grande=1"
            self.send("ok")
        elif path == "/caer":
            state.add("caido")
            self.send("ok")
        elif path == "/bloquear":
            for d in devices.values():
                d["status"] = "blocked"
            self.send("ok")
        elif path == "/viendo":
            self.send(str(watching))
        else:
            self.send_error(404)

    def live(self):
        """Una emisión en directo: no se acaba y llega a su ritmo."""
        global watching
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        with open(STREAM, "rb") as f:
            data = f.read()
        watching += 1
        try:
            began, sent, size = time.time(), 0, 188 * 100
            while True:
                at = sent % len(data)
                self.wfile.write(data[at:at + size])
                sent += len(data[at:at + size])
                ahead = sent / (len(data) / 60) - (time.time() - began) - 3
                if ahead > 0:
                    time.sleep(ahead)
        except OSError:
            pass
        finally:
            watching -= 1


state = set()
if not os.path.exists(STREAM):
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=25",
                    "-f", "lavfi", "-i", "sine=frequency=300", "-f", "lavfi", "-i", "sine=frequency=600", "-t", "60",
                    "-map", "0:v", "-map", "1:a", "-map", "2:a", "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-g", "25",
                    "-c:a", "aac", "-metadata:s:a:0", "language=spa", "-metadata:s:a:1", "language=eng", "-f", "mpegts", STREAM], check=True)
data = tempfile.mkdtemp()
mi_iptv.set_password(data, "clave de prueba")
app = mi_iptv.App(data, Fernet.generate_key())
threading.Thread(target=http.server.ThreadingHTTPServer(("127.0.0.1", 8787), mi_iptv.handler(app)).serve_forever, daemon=True).start()
print("listo", flush=True)
http.server.ThreadingHTTPServer(("127.0.0.1", 9000), Provider).serve_forever()
