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
import time
import urllib.request
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "servidor"))
import mi_iptv
from cryptography.fernet import Fernet

KIND, OUT = sys.argv[1], sys.argv[2]
PASSWORD = "ejemplo" + secrets.token_hex(6)
LIST_URL = "http://10.0.2.2:9000/get.php?username=demo&password=demo"
VPN = "client\nremote vpn.ejemplo.test 1194\n"
CHANNELS = [
    ("ES | Deportes", ["Deportes Uno HD", "Deportes Dos HD", "Motor Total", "Fútbol 24h"]),
    ("ES | Generales", ["Canal Uno", "Canal Dos", "Canal Tres HD", "Canal Cuatro"]),
    ("ES | Cine", ["Cine Estreno", "Cine Clásico", "Series Plus"]),
    ("ES | Noticias", ["Noticias 24h", "Info Directo"]),
    ("ES | Infantil", ["Peques TV", "Dibujos HD"]),
    ("UK | Sports", ["Sports One", "Sports Two"]),
]
os.makedirs(OUT, exist_ok=True)


class Provider(http.server.BaseHTTPRequestHandler):
    """Proveedor inventado: lista, guía y una emisión de prueba."""

    def log_message(self, *a):
        pass

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/get.php":
            data = "#EXTM3U\n" + "".join(
                '#EXTINF:-1 tvg-id="" group-title="%s",%s\nhttp://10.0.2.2:9000/live/%d.ts\n' % (g, n, i)
                for g, names in CHANNELS for i, n in enumerate(names))
        elif path == "/xmltv.php":
            data = "<tv></tv>"  # como el proveedor real, que no enlaza sus canales con la guía
        elif path == "/guia.xml":
            stamp = lambda h: time.strftime("%Y%m%d%H%M%S +0000", time.gmtime(time.time() + h * 3600))
            games = [(-0.5, "Deportes Uno", "Real Madrid - Bayern"), (3, "Deportes Dos FHD", "Arsenal - PSG"),
                     (26, "Fútbol 24h", "Inter - Barcelona"), (50, "Canal Ajeno HD", "Chelsea - Juventus")]
            data = "<tv>" + "".join(
                '<channel id="g%d"><display-name>%s</display-name></channel>' % (i, c)
                for i, (h, c, t) in enumerate(games)) + "".join(
                '<programme channel="g%d" start="%s" stop="%s"><title>DIRECTO Jornada 7: %s T26/27 · Champions League</title></programme>'
                % (i, stamp(h), stamp(h + 2), t) for i, (h, c, t) in enumerate(games)) + "</tv>"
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
            self.wfile.write(data)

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


def back():
    adb("shell", "input", "keyevent", "4")
    time.sleep(1.5)


def shot(name):
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))
    print("captura", name, flush=True)


def api(path, body, token=""):
    req = urllib.request.Request("http://127.0.0.1:8787" + path, body and json.dumps(body).encode(), {"Authorization": "Bearer " + token})
    with urllib.request.urlopen(req) as r:
        return json.load(r)


def matches():
    tap("Partidos")
    find("¿Qué quieres seguir\\?")
    if KIND == "movil":
        shot("11-seguir-deportes")
    tap("Fútbol · Torneos")
    tap("Champions League")
    tap("Copa del Rey")
    find("✓ Siguiendo")
    if KIND == "movil":
        shot("12-seguir-torneos")
    tap("Listo")
    find("Ahora")
    shot("13-partidos" if KIND == "movil" else "3-partidos")


def pause(name):
    adb("shell", "input keyevent 85")
    find("Reproducir")
    shot(name)
    tap("Reproducir")
    time.sleep(1)
    shot(name.replace("pausa", "botones"))


def update(folder):
    """Publica la versión 2 y comprueba que la app se actualiza sola a ella."""
    with open("/tmp/iptv-2.apk", "rb") as f:
        data = f.read()
    with open(os.path.join(folder, "iptv.apk"), "wb") as f:
        f.write(data)
    with open(os.path.join(folder, "version.json"), "w") as f:
        json.dump({"code": 2, "name": "0.3.2", "sha256": hashlib.sha256(data).hexdigest()}, f)
    find("Hay una versión nueva", 60)
    shot("16-version-nueva" if KIND == "movil" else "5-version-nueva")
    tap("Actualizar")
    find("(?i)actualizar|update|instalar|install", 60)
    shot("17-confirmar-version" if KIND == "movil" else "6-confirmar-version")
    tap("(?i)actualizar|update|instalar|install")
    end = time.time() + 60
    while "versionCode=2 " not in adb("shell", "dumpsys package com.javier.iptv").decode():
        if time.time() > end:
            shot("error")
            raise SystemExit("La app no se ha actualizado")
        time.sleep(2)
    print("actualizada a la versión 2", flush=True)


def main():
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=25",
                    "-f", "lavfi", "-i", "sine=frequency=300", "-t", "60", "-c:v", "libx264", "-profile:v", "main",
                    "-pix_fmt", "yuv420p", "-g", "25", "-c:a", "aac", "-f", "mpegts", "/tmp/emision.ts"], check=True)
    folder = tempfile.mkdtemp()
    mi_iptv.set_password(folder, PASSWORD)
    app = mi_iptv.App(folder, Fernet.generate_key(), folder)
    for port, h in ((8787, service(app)), (9000, Provider)):
        threading.Thread(target=http.server.ThreadingHTTPServer(("127.0.0.1", port), h).serve_forever, daemon=True).start()

    adb("shell", "settings put global window_animation_scale 0; settings put global transition_animation_scale 0")
    adb("shell", "settings put secure show_ime_with_hard_keyboard 0")
    adb("install", "-r", "/tmp/iptv-1.apk")
    # Cambiar este permiso cierra la app, por eso va antes de abrirla
    adb("shell", "appops set com.javier.iptv REQUEST_INSTALL_PACKAGES allow")
    adb("shell", "am", "start", "-W", "-n", "com.javier.iptv/.MainActivity")
    find("Pendiente de aprobar", 90)
    time.sleep(1)

    if KIND == "tele":
        shot("1-pendiente")
        token = api("/api/login", {"password": PASSWORD})["token"]
        api("/api/admin/vpn", {"name": "ejemplo.ovpn", "config": VPN, "user": "demo"}, token)
        lists = api("/api/admin/list", {"name": "Lista casa", "url": LIST_URL}, token)
        api("/api/admin/device", {"id": lists["devices"][0]["id"], "status": "approved", "list": lists["lists"][0]["id"]}, token)
        find("Deportes Uno HD")
        shot("2-canales")
        tap("Conectar VPN")
        find("VPN conectada")
        shot("2b-vpn-conectada")
        matches()
        back()
        tap("Deportes Uno HD")
        time.sleep(12)
        shot("4-reproductor")
        pause("4-reproductor-pausa")
        back()
        update(folder)
        return

    shot("01-pendiente")
    # Otros dispositivos de ejemplo para que la pantalla de administrador no salga vacía
    token = api("/api/login", {"password": PASSWORD})["token"]
    me = app.state()["devices"][0]["id"]
    for name in ("Tele del salón", "Fire Stick dormitorio", "Tablet antigua", "Tele nueva"):
        api("/api/register", {"name": name})
    ids = {d["name"]: d["id"] for d in app.state()["devices"]}
    extra = api("/api/admin/list", {"name": "Lista salón", "url": "http://ejemplo.test/get.php?username=a&password=b"}, token)
    for name in ("Tele del salón", "Fire Stick dormitorio"):
        api("/api/admin/device", {"id": ids[name], "status": "approved", "list": extra["lists"][0]["id"]}, token)
    api("/api/admin/device", {"id": ids["Tablet antigua"], "status": "blocked"}, token)

    tap("Soy el administrador")
    find("Contraseña")
    shot("02-entrar-administrador")
    tap("Contraseña")
    write(PASSWORD)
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
    tap("VPN")
    shot("05d-vpn-sin-archivo")
    api("/api/admin/vpn", {"name": "ejemplo.ovpn", "config": VPN}, token)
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
    back()
    tap("Ver TV")
    find("Deportes Uno HD")
    tap("Deportes Dos HD", hold=True)
    time.sleep(4)
    shot("08-canales")
    tap("Conectar VPN")
    find("VPN conectada")
    shot("08b-vpn-conectada")
    tap("España")
    shot("09-pais")
    back()
    tap("Más")
    shot("10-mas")
    back()
    matches()
    tap("Avisos")
    shot("14-avisos")
    back()
    tap("Seguir")
    tap("Mis equipos")
    find("Nombre tal como sale en la guía")
    shot("14b-mis-equipos")
    back()
    adb("shell", "cmd uimode night yes")
    time.sleep(3)
    tap("Seguir")
    tap("Fútbol · Equipos")
    tap("Real Madrid")
    shot("14c-equipos-oscuro")
    adb("shell", "cmd uimode night no")
    time.sleep(3)
    back()
    tap("Deportes Uno HD")
    time.sleep(12)
    shot("15-reproductor")
    pause("15-reproductor-pausa")
    back()
    update(folder)


main()
