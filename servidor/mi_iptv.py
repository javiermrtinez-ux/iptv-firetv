#!/usr/bin/env python3
"""Servicio de Mi IPTV: dispositivos y listas en un archivo cifrado. Escucha solo en local, detrás de nginx."""
import getpass
import hashlib
import hmac
import json
import os
import re
import secrets
import sys
import threading
import time
import unicodedata
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from cryptography.fernet import Fernet

DAY = 86400
SESSION_DAYS = 90
PENDING_DAYS = 7
MAX_PENDING = 30
MAX_BODY = 65536
# Minutos antes del partido, u hora del mismo día
DEFAULT_WHEN = "1440,10:00,15"


class Failure(Exception):
    def __init__(self, status, message, code=""):
        super().__init__(message)
        self.status, self.message, self.code = status, message, code


def digest(token):
    return hashlib.sha256(token.encode()).hexdigest()


def hardware_id(value):
    """Identificador que la app calcula para el aparato; vale como contraseña, así que solo se guarda su huella."""
    return digest(value) if isinstance(value, str) and re.fullmatch(r"[0-9a-f]{64}", value) else ""


def write_private(path, data):
    """Escritura atómica: un corte de luz no deja el archivo a medias."""
    tmp = path + ".tmp"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "wb") as f:
        f.write(data)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, path)


def scrypt(password, salt):
    return hashlib.scrypt(password.encode(), salt=salt, n=2 ** 15, r=8, p=1, maxmem=2 ** 26).hex()


def set_password(folder, password):
    if len(password) < 12:
        raise ValueError("Usa al menos 12 caracteres")
    salt = secrets.token_bytes(16)
    record = {"salt": salt.hex(), "hash": scrypt(password, salt)}
    write_private(os.path.join(folder, "admin.json"), json.dumps(record).encode())


class Limiter:
    def __init__(self, amount, seconds):
        self.amount, self.seconds, self.hits = amount, seconds, {}
        self.lock = threading.Lock()

    def check(self, key):
        now = time.time()
        with self.lock:
            self.hits = {k: v for k, v in self.hits.items() if v[-1] > now - self.seconds}
            recent = [t for t in self.hits.get(key, []) if t > now - self.seconds]
            if len(recent) >= self.amount:
                raise Failure(429, "Demasiados intentos. Espera unos minutos")
            self.hits[key] = recent + [now]

    def clear(self, key):
        with self.lock:
            self.hits.pop(key, None)


def text(body, key, limit):
    """Un nombre de una línea. Lo puede escribir un desconocido: sin caracteres de control, invisibles ni a medias."""
    value = body.get(key)
    if isinstance(value, str) and len(value) <= limit:
        value = "".join(c for c in " ".join(value.split()) if unicodedata.category(c)[0] != "C")
        if value.strip():
            return " ".join(value.split())
    raise Failure(400, "Falta un dato o es demasiado largo: " + key)


def alerts(chosen, own=None):
    """Los de la lista, salvo lo que el dispositivo tenga puesto por su cuenta."""
    chosen = chosen or {}
    return {"when": chosen.get("when", DEFAULT_WHEN), "follow": chosen.get("follow", ""), **(own or {})}


def alert_rules(body, keys=("when", "follow")):
    """Cuándo y de qué avisar, ya comprobado. Se separan con comas y con saltos de línea."""
    out = {}
    for key in keys:
        if not isinstance(body.get(key), str):
            raise Failure(400, "Falta cuándo o de qué avisar")
    if "when" in keys:
        when = [x for x in body["when"].split(",") if x]
        if len(when) > 10 or not all(re.fullmatch(r"[1-9]\d{0,3}|([01]\d|2[0-3]):[0-5]\d", x) for x in when):
            raise Failure(400, "Alguno de los avisos no es válido")
        out["when"] = ",".join(when)
    if "follow" in keys:
        follow = [x for x in body["follow"].split("\n") if x]
        if len(follow) > 60 or not all(re.fullmatch(r"[^/\r]{1,40}/[^\r]{1,60}", x) for x in follow):
            raise Failure(400, "Alguno de los equipos o torneos no es válido")
        out["follow"] = "\n".join(follow)
    return out


class App:
    def __init__(self, folder, key, web="/var/www/mi-iptv"):
        self.folder, self.box, self.web = folder, Fernet(key), web
        self.path = os.path.join(folder, "datos.cifrado")
        self.lock = threading.RLock()
        self.registers, self.logins = Limiter(10, 3600), Limiter(5, 900)
        self.all_logins = Limiter(30, 900)
        self.data = {"devices": {}, "lists": {}, "sessions": {}}
        if os.path.exists(self.path):
            with open(self.path, "rb") as f:
                self.data = json.loads(self.box.decrypt(f.read()))

    def save(self):
        write_private(self.path, self.box.encrypt(json.dumps(self.data).encode()))

    # Dispositivos

    def register(self, body, ip):
        name = text(body, "name", 60)
        hardware = hardware_id(body.get("device"))
        self.registers.check(ip)
        now = time.time()
        with self.lock:
            devices = self.data["devices"]
            known = self.by_hardware(hardware)
            if known:
                # El mismo aparato tras reinstalar: conserva nombre, estado y lista
                token = secrets.token_urlsafe(32)
                known.update(token=digest(token), seen=now)
                self.save()
                return {"token": token}
            for i in [i for i, d in devices.items()
                      if d["status"] == "pending" and d["created"] < now - PENDING_DAYS * DAY]:
                del devices[i]
            codes = {d["code"] for d in devices.values() if d["status"] == "pending"}
            if len(codes) >= MAX_PENDING:
                raise Failure(429, "Hay demasiados dispositivos pendientes")
            code = next(c for c in iter(lambda: "%04d" % secrets.randbelow(10000), None) if c not in codes)
            token = secrets.token_urlsafe(32)
            devices[secrets.token_hex(8)] = {
                "token": digest(token), "code": code, "name": name, "status": "pending",
                "list": "", "created": now, "seen": now, "hardware": hardware}
            self.save()
        return {"token": token}

    def by_hardware(self, hardware):
        return next((d for d in self.data["devices"].values() if hardware and d.get("hardware") == hardware), None)

    def me(self, token, device=""):
        wanted = digest(token)
        with self.lock:
            for d in self.data["devices"].values():
                if hmac.compare_digest(d["token"], wanted):
                    d["seen"] = time.time()  # se guarda con el siguiente cambio
                    # Registrado con una versión que no mandaba el identificador
                    if device and not d.get("hardware") and not self.by_hardware(hardware_id(device)):
                        d["hardware"] = hardware_id(device)
                        self.save()
                    out = {"status": d["status"], "code": d["code"], "name": d["name"], "app": self.release()}
                    chosen = self.data["lists"].get(d["list"])
                    if d["status"] == "approved":
                        out["vpn"] = self.vpn_version()
                        if chosen:
                            out["url"] = chosen["url"]
                            out["stars"] = chosen.get("stars", "")
                            out["alerts"] = {**alerts(chosen, d.get("alerts")), "own": "when" in d.get("alerts", {}),
                                             "list": chosen.get("when", DEFAULT_WHEN)}
                    return out
        raise Failure(401, "Dispositivo desconocido", "unknown_device")

    def own_alerts(self, token, body):
        """Cada dispositivo puede elegir cuándo le avisan; con "reset" vuelve a los de su lista."""
        new = None if body.get("reset") else alert_rules(body, ("when",))
        if self.me(token)["status"] != "approved":
            raise Failure(403, "Dispositivo sin aprobar")
        wanted = digest(token)
        with self.lock:
            for d in self.data["devices"].values():
                if hmac.compare_digest(d["token"], wanted):
                    self.set_alerts(d, new, ("when",))
                    self.save()
        return self.me(token)

    def own_follow(self, token, body):
        """Lo que sigue un dispositivo vale para todos los de su lista, salvo que el administrador le haya puesto lo suyo."""
        new = alert_rules(body, ("follow",))
        if self.me(token)["status"] != "approved":
            raise Failure(403, "Dispositivo sin aprobar")
        wanted = digest(token)
        with self.lock:
            for d in self.data["devices"].values():
                if hmac.compare_digest(d["token"], wanted):
                    chosen = self.data["lists"].get(d["list"])
                    if "follow" in d.get("alerts", {}):
                        d["alerts"]["follow"] = new["follow"]
                    elif chosen is not None:
                        chosen["follow"] = new["follow"]
                    else:
                        raise Failure(409, "El dispositivo no tiene lista")
                    self.save()
        return self.me(token)

    def own_stars(self, token, body):
        """Las carpetas con estrella valen para toda la lista. Llega solo lo que cambia, por si dos aparatos tocan a la vez."""
        on, off = ([x for x in body.get(key, "").split("\n") if x] if isinstance(body.get(key, ""), str) else None
                   for key in ("on", "off"))
        if on is None or off is None or not on + off or any(len(x) > 200 for x in on + off):
            raise Failure(400, "Alguna de las carpetas no es válida")
        if self.me(token)["status"] != "approved":
            raise Failure(403, "Dispositivo sin aprobar")
        wanted = digest(token)
        with self.lock:
            d = next((d for d in self.data["devices"].values() if hmac.compare_digest(d["token"], wanted)), None)
            chosen = d and self.data["lists"].get(d["list"])
            if not chosen:
                raise Failure(409, "El dispositivo no tiene lista")
            stars = [x for x in chosen.get("stars", "").split("\n") if x and x not in off]
            stars += [x for x in dict.fromkeys(on) if x not in stars]
            if len(stars) > 200:
                raise Failure(400, "Hay demasiadas carpetas con estrella")
            chosen["stars"] = "\n".join(stars)
            self.save()
        return self.me(token)

    @staticmethod
    def set_alerts(d, new, keys):
        own = {k: v for k, v in d.get("alerts", {}).items() if k not in keys}
        own.update(new or {})
        d.pop("alerts", None)
        if own:
            d["alerts"] = own

    def release(self):
        """Versión de la APK que deja apk.py; None si todavía no hay."""
        try:
            with open(os.path.join(self.web, "version.json"), encoding="utf-8") as f:
                v = json.load(f)
            return {"code": int(v["code"]), "name": str(v["name"]), "sha256": str(v["sha256"])}
        except (OSError, ValueError, KeyError, TypeError):
            return None

    def calendar(self, season, league):
        """Calendario que deja apk.py. Es público: lo piden todas las apps y no lleva nada de nadie."""
        try:
            with open(os.path.join(self.web, "calendario", season, league + ".json"), encoding="utf-8") as f:
                return json.load(f)
        except (OSError, ValueError):
            raise Failure(404, "No existe")

    # Administrador

    def password_record(self):
        try:
            with open(os.path.join(self.folder, "admin.json"), encoding="utf-8") as f:
                return json.load(f)
        except FileNotFoundError:
            raise Failure(503, "Falta crear la contraseña de administrador en el servidor")

    def login(self, body, ip):
        password = body.get("password")
        if not isinstance(password, str) or len(password) > 200:
            raise Failure(400, "Falta la contraseña")
        record = self.password_record()
        self.logins.check(ip)
        # El límite común frena a quien prueba desde muchas direcciones; en un aparato ya aprobado no se aplica, o
        # cualquiera podría dejar al administrador sin entrar a base de fallar
        if not self.approved(body.get("device")):
            self.all_logins.check("todos")
        if not hmac.compare_digest(scrypt(password, bytes.fromhex(record["salt"])), record["hash"]):
            raise Failure(403, "Contraseña incorrecta")
        self.logins.clear(ip)
        token = secrets.token_urlsafe(32)
        now = time.time()
        with self.lock:
            sessions = {k: s for k, s in self.data["sessions"].items() if s["until"] > now}
            sessions[digest(token)] = {"until": now + SESSION_DAYS * DAY, "password": record["salt"]}
            self.data["sessions"] = sessions
            self.trust(body.get("device"))
            self.save()
        return {"token": token}

    def approved(self, device):
        with self.lock:
            return isinstance(device, str) and device.isascii() and any(
                hmac.compare_digest(d["token"], digest(device)) and d["status"] == "approved" for d in self.data["devices"].values())

    def trust(self, device):
        """El aparato donde entra el administrador no espera aprobación, y si solo hay una lista ya la tiene."""
        if not isinstance(device, str) or not device:
            return
        for d in self.data["devices"].values():
            if d["token"] == digest(device) and d["status"] == "pending":
                d["status"] = "approved"
                if not d["list"] and len(self.data["lists"]) == 1:
                    d["list"] = next(iter(self.data["lists"]))

    def require_admin(self, token):
        with self.lock:
            s = self.data["sessions"].get(digest(token))
        # Cambiar la contraseña cierra todas las sesiones
        if not s or s["until"] < time.time() or s["password"] != self.password_record()["salt"]:
            raise Failure(401, "Vuelve a entrar como administrador", "login")

    def logout(self, token):
        with self.lock:
            self.data["sessions"].pop(digest(token), None)
            self.save()
        return {}

    def state(self):
        with self.lock:
            devices = [{"id": i, **{k: d[k] for k in ("code", "name", "status", "list", "created", "seen")},
                        **alerts(self.data["lists"].get(d["list"]), d.get("alerts")), "own": bool(d.get("alerts"))}
                       for i, d in self.data["devices"].items()]
            # La dirección completa no vuelve a salir: lleva usuario y contraseña
            lists = [{"id": i, "name": x["name"], "host": re.sub(r"^\w+://(?:[^/@]*@)?([^/:?]+).*$", r"\1", x["url"]),
                      **alerts(x)}
                     for i, x in self.data["lists"].items()]
        devices.sort(key=lambda d: (d["status"] != "pending", d["name"].lower()))
        lists.sort(key=lambda x: x["name"].lower())
        v = self.data.get("vpn")
        # Tampoco salen el archivo ni las claves de la VPN
        vpn = {"name": v["name"], "updated": v["updated"], "login": bool(v.get("user")),
               "host": re.search(r"(?m)^\s*remote\s+(\S+)", v["config"]).group(1)} if v else {}
        return {"devices": devices, "lists": lists, "vpn": vpn}

    def edit_device(self, body):
        with self.lock:
            d = self.data["devices"].get(body.get("id"))
            if not d:
                raise Failure(404, "Ese dispositivo ya no existe")
            new = dict(d)
            if "name" in body:
                new["name"] = text(body, "name", 60)
            if "status" in body:
                if body["status"] not in ("pending", "approved", "blocked"):
                    raise Failure(400, "Estado no válido")
                new["status"] = body["status"]
            if "list" in body:
                if body["list"] and body["list"] not in self.data["lists"]:
                    raise Failure(404, "Esa lista ya no existe")
                new["list"] = body["list"]
            d.update(new)
            self.save()
        return self.state()

    def delete_device(self, body):
        with self.lock:
            if self.data["devices"].pop(body.get("id"), None):
                self.save()
        return self.state()

    def edit_list(self, body):
        with self.lock:
            i = body.get("id")
            if i is not None and i not in self.data["lists"]:
                raise Failure(404, "Esa lista ya no existe")
            new = dict(self.data["lists"].get(i, {}))
            new["name"] = text(body, "name", 60)
            if i is None or body.get("url"):
                url = body.get("url")
                if not isinstance(url, str) or len(url) > 2000 or not re.fullmatch(r"https?://[^\s/]+\S*", url):
                    raise Failure(400, "La dirección de la lista no es válida")
                new["url"] = url
            self.data["lists"][i or secrets.token_hex(8)] = new
            self.save()
        return self.state()

    def edit_alerts(self, body):
        """Cuándo y de qué avisar a los móviles de una lista."""
        new = alert_rules(body)
        with self.lock:
            chosen = self.data["lists"].get(body.get("id"))
            if not chosen:
                raise Failure(404, "Esa lista ya no existe")
            chosen.update(new)
            self.save()
        return self.state()

    def edit_device_alerts(self, body):
        """Avisos de un solo dispositivo, en lugar de los de su lista; con "reset" vuelve a los de la lista."""
        new = None if body.get("reset") else alert_rules(body)
        with self.lock:
            d = self.data["devices"].get(body.get("id"))
            if not d:
                raise Failure(404, "Ese dispositivo ya no existe")
            self.set_alerts(d, new, ("when", "follow"))
            self.save()
        return self.state()

    def assign_list(self, body):
        """Deja la lista justo en los dispositivos indicados (separados por comas) y los aprueba."""
        with self.lock:
            i, devices = body.get("id"), self.data["devices"]
            wanted = {x for x in str(body.get("devices", "")).split(",") if x}
            if i not in self.data["lists"] or not wanted <= set(devices):
                raise Failure(404, "Esa lista o algún dispositivo ya no existe")
            for key, d in devices.items():
                if key in wanted:
                    d.update(list=i, status="approved")
                elif d["list"] == i:
                    d["list"] = ""
            self.save()
        return self.state()

    def edit_vpn(self, body):
        """Archivo .ovpn común. Sin archivo nuevo, cambia solo usuario y contraseña."""
        with self.lock:
            new = dict(self.data.get("vpn") or {})
            if body.get("config"):
                config = body["config"]
                if not isinstance(config, str) or not re.search(r"(?m)^\s*remote\s+\S+", config) \
                        or not re.search(r"(?m)^\s*(client|tls-client)\b", config):
                    raise Failure(400, "Ese archivo no parece un .ovpn de cliente")
                new.update(config=config, name=text(body, "name", 80), updated=time.time())
            if "config" not in new:
                raise Failure(400, "Falta el archivo .ovpn")
            for key in ("user", "password"):
                if key in body:
                    if not isinstance(body[key], str) or len(body[key]) > 200 or re.search(r"[\r\n]", body[key]):
                        raise Failure(400, "Usuario o contraseña no válidos")
                    new[key] = body[key]
            self.data["vpn"] = new
            self.save()
        return self.state()

    def delete_vpn(self):
        with self.lock:
            if self.data.pop("vpn", None):
                self.save()
        return self.state()

    def vpn(self, token):
        """Lo que necesita un dispositivo aprobado para conectarse."""
        if self.me(token)["status"] != "approved":
            raise Failure(403, "Dispositivo sin aprobar")
        v = self.data.get("vpn")
        if not v:
            raise Failure(404, "No hay VPN configurada")
        return {"config": v["config"], "user": v.get("user", ""), "password": v.get("password", "")}

    def vpn_version(self):
        v = self.data.get("vpn")
        return digest(json.dumps(v, sort_keys=True))[:16] if v else ""

    def delete_list(self, body):
        with self.lock:
            i = body.get("id")
            if any(d["list"] == i for d in self.data["devices"].values()):
                raise Failure(409, "Hay dispositivos que usan esta lista. Asígnales otra antes")
            if self.data["lists"].pop(i, None):
                self.save()
        return self.state()


def handler(app):
    class Handler(BaseHTTPRequestHandler):
        timeout = 20
        server_version, sys_version = "mi-iptv", ""

        def log_message(self, *args):
            pass  # nada de direcciones ni datos en los registros

        def ip(self):
            return self.headers.get("X-Real-IP") or self.client_address[0]

        def token(self):
            value = self.headers.get("Authorization", "")
            return value[7:] if value.startswith("Bearer ") else ""

        def body(self):
            try:
                size = int(self.headers.get("Content-Length") or 0)
            except ValueError:
                raise Failure(400, "Petición no válida")
            if not 0 <= size <= MAX_BODY:
                self.close_connection = True
                raise Failure(413, "Petición demasiado grande")
            try:
                value = json.loads(self.rfile.read(size) or b"{}")
            except ValueError:
                raise Failure(400, "Petición no válida")
            if not isinstance(value, dict) or any(isinstance(v, (dict, list)) for v in value.values()):
                raise Failure(400, "Petición no válida")
            return value

        def route(self, method):
            path = self.path.split("?")[0]
            if method == "GET" and path == "/api/health":
                return {"ok": True}
            if method == "GET" and path == "/api/me":
                return app.me(self.token(), self.headers.get("X-Device", ""))
            calendar = re.fullmatch(r"/api/calendario/([0-9]{4}-[0-9]{2})/([a-z0-9.]{1,20})\.json", path)
            if method == "GET" and calendar:
                return app.calendar(*calendar.groups())
            if method == "GET" and path == "/api/vpn":
                return app.vpn(self.token())
            if method == "POST" and path == "/api/alerts":
                return app.own_alerts(self.token(), self.body())
            if method == "POST" and path == "/api/follow":
                return app.own_follow(self.token(), self.body())
            if method == "POST" and path == "/api/stars":
                return app.own_stars(self.token(), self.body())
            if method == "POST" and path == "/api/register":
                return app.register(self.body(), self.ip())
            if method == "POST" and path == "/api/login":
                return app.login(self.body(), self.ip())
            admin = {
                ("GET", "/api/admin/state"): lambda: app.state(),
                ("POST", "/api/admin/logout"): lambda: app.logout(self.token()),
                ("POST", "/api/admin/device"): lambda: app.edit_device(self.body()),
                ("POST", "/api/admin/device/delete"): lambda: app.delete_device(self.body()),
                ("POST", "/api/admin/device/alerts"): lambda: app.edit_device_alerts(self.body()),
                ("POST", "/api/admin/list"): lambda: app.edit_list(self.body()),
                ("POST", "/api/admin/list/alerts"): lambda: app.edit_alerts(self.body()),
                ("POST", "/api/admin/list/devices"): lambda: app.assign_list(self.body()),
                ("POST", "/api/admin/vpn"): lambda: app.edit_vpn(self.body()),
                ("POST", "/api/admin/vpn/delete"): lambda: app.delete_vpn(),
                ("POST", "/api/admin/list/delete"): lambda: app.delete_list(self.body()),
            }.get((method, path))
            if not admin:
                raise Failure(404, "No existe")
            app.require_admin(self.token())
            return admin()

        def answer(self, method):
            status = 200
            try:
                out = self.route(method)
            except Failure as e:
                status, out = e.status, {"error": e.message, "code": e.code}
            except Exception as e:  # solo el tipo: el mensaje podría llevar datos
                print("Error interno:", type(e).__name__, file=sys.stderr, flush=True)
                status, out = 500, {"error": "Error del servidor", "code": ""}
            data = json.dumps(out).encode()  # en ASCII: ningún texto guardado puede romper la respuesta
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            self.answer("GET")

        def do_POST(self):
            self.answer("POST")

    return Handler


def main():
    folder = os.environ.get("MI_IPTV_DATOS", "/var/lib/mi-iptv")
    if sys.argv[1:] == ["contrasena"]:
        first = getpass.getpass("Contraseña de administrador (12 caracteres o más): ")
        if first != getpass.getpass("Repítela: "):
            sys.exit("No coinciden")
        try:
            set_password(folder, first)
        except ValueError as e:
            sys.exit(str(e))
        print("Guardada. Las sesiones anteriores quedan cerradas.")
        return
    with open(os.environ.get("MI_IPTV_CLAVE", "/etc/mi-iptv/clave"), "rb") as f:
        app = App(folder, f.read().strip())
    port = int(os.environ.get("MI_IPTV_PUERTO", "8787"))
    ThreadingHTTPServer(("127.0.0.1", port), handler(app)).serve_forever()


if __name__ == "__main__":
    main()
