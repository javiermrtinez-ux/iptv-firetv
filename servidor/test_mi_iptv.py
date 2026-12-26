import hashlib
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import apk
import mi_iptv
from cryptography.fernet import Fernet

PASSWORD = "una clave de prueba"
URL = "http://ejemplo.test:8080/get.php?username=u1&password=p1"


class ServiceTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.key = Fernet.generate_key()
        mi_iptv.set_password(self.tmp.name, PASSWORD)
        self.app = mi_iptv.App(self.tmp.name, self.key, self.tmp.name)
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), mi_iptv.handler(self.app))
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.tmp.cleanup()

    def call(self, path, body=None, token="", raw=None, device=""):
        data = raw if raw is not None else None if body is None else json.dumps(body).encode()
        req = urllib.request.Request("http://127.0.0.1:%d%s" % (self.server.server_port, path), data,
                                     {"Authorization": "Bearer " + token, "X-Device": device})
        try:
            with urllib.request.build_opener(urllib.request.ProxyHandler({})).open(req) as r:
                return r.status, json.load(r)
        except urllib.error.HTTPError as e:
            with e:
                return e.code, json.load(e)

    def admin(self):
        return self.call("/api/login", {"password": PASSWORD})[1]["token"]

    def device(self, name="Tele"):
        return self.call("/api/register", {"name": name})[1]["token"]

    def test_full_flow(self):
        tv, admin = self.device(), self.admin()
        _, me = self.call("/api/me", token=tv)
        self.assertEqual("pending", me["status"])
        self.assertNotIn("url", me)
        _, s = self.call("/api/admin/list", {"name": "Casa", "url": URL}, admin)
        lista = s["lists"][0]
        self.assertEqual("ejemplo.test", lista["host"])
        dev = s["devices"][0]
        self.assertEqual(me["code"], dev["code"])
        self.call("/api/admin/device", {"id": dev["id"], "status": "approved", "list": lista["id"]}, admin)
        self.assertEqual(URL, self.call("/api/me", token=tv)[1]["url"])
        # Cambiar la URL llega a quien la usa; cambiar solo el nombre la conserva
        self.call("/api/admin/list", {"id": lista["id"], "name": "Casa", "url": URL + "2"}, admin)
        self.call("/api/admin/list", {"id": lista["id"], "name": "Piso", "url": ""}, admin)
        self.assertEqual(URL + "2", self.call("/api/me", token=tv)[1]["url"])
        self.assertEqual(409, self.call("/api/admin/list/delete", {"id": lista["id"]}, admin)[0])
        # Tras reiniciar sigue todo
        again = mi_iptv.App(self.tmp.name, self.key)
        self.assertEqual(URL + "2", again.me(tv)["url"])
        self.call("/api/admin/device", {"id": dev["id"], "status": "blocked"}, admin)
        self.assertNotIn("url", self.call("/api/me", token=tv)[1])
        self.call("/api/admin/device/delete", {"id": dev["id"]}, admin)
        status, out = self.call("/api/me", token=tv)
        self.assertEqual((401, "unknown_device"), (status, out["code"]))

    def test_odd_names(self):
        self.assertEqual(200, self.call("/api/register", raw=b'{"name": "Tele \\ud800\\u202e\\u0007 sal\\u00f3n"}')[0])
        self.assertEqual(400, self.call("/api/register", raw=b'{"name": "\\ud800\\u200b"}')[0])
        status, s = self.call("/api/admin/state", token=self.admin())
        self.assertEqual((200, ["Tele salón"]), (status, [d["name"] for d in s["devices"]]))
        # Uno guardado por una versión anterior tampoco deja al administrador sin entrar
        next(iter(self.app.data["devices"].values()))["name"] = "\ud800"
        self.assertEqual(200, self.call("/api/admin/state", token=self.admin())[0])

    def test_login_not_locked_out(self):
        tv, other = self.device(), self.device("Otro")
        self.call("/api/login", {"password": PASSWORD, "device": tv})
        self.app.all_logins = mi_iptv.Limiter(0, 900)  # agotado por otros
        self.assertEqual(429, self.call("/api/login", {"password": PASSWORD})[0])
        self.assertEqual(429, self.call("/api/login", {"password": PASSWORD, "device": other})[0])
        self.assertEqual(200, self.call("/api/login", {"password": PASSWORD, "device": tv})[0])
        for _ in range(6):
            status = self.call("/api/login", {"password": "no es esta", "device": tv})[0]
        self.assertEqual(429, status)

    def test_assign_many(self):
        a, b, c, admin = self.device("a"), self.device("b"), self.device("c"), self.admin()
        lists = {x["name"]: x["id"] for n in ("uno", "dos")
                 for x in self.call("/api/admin/list", {"name": n, "url": URL + n}, admin)[1]["lists"]}
        ids = {d["name"]: d["id"] for d in self.call("/api/admin/state", token=admin)[1]["devices"]}
        self.call("/api/admin/list/devices", {"id": lists["uno"], "devices": ids["a"] + "," + ids["b"]}, admin)
        self.call("/api/admin/list/devices", {"id": lists["dos"], "devices": ids["b"]}, admin)
        self.assertEqual(URL + "uno", self.call("/api/me", token=a)[1]["url"])
        self.assertEqual(URL + "dos", self.call("/api/me", token=b)[1]["url"])
        self.assertEqual("pending", self.call("/api/me", token=c)[1]["status"])
        self.call("/api/admin/list/devices", {"id": lists["uno"], "devices": ""}, admin)
        self.assertNotIn("url", self.call("/api/me", token=a)[1])
        for body in ({"id": "x", "devices": ""}, {"id": lists["uno"], "devices": "x"}):
            self.assertEqual(404, self.call("/api/admin/list/devices", body, admin)[0])

    def test_alerts_per_list(self):
        tv, admin = self.device(), self.admin()
        lists = self.call("/api/admin/list", {"name": "Casa", "url": URL}, admin)[1]["lists"]
        casa, device = lists[0]["id"], self.call("/api/admin/state", token=admin)[1]["devices"][0]["id"]
        self.call("/api/admin/list/devices", {"id": casa, "devices": device}, admin)
        self.assertEqual({"when": "1440,10:00,15", "follow": "", "own": False, "list": "1440,10:00,15"},
                         self.call("/api/me", token=tv)[1]["alerts"])
        wanted = {"when": "60,09:30", "follow": "Fútbol · Equipos/Athletic Club\nMis equipos/Bilbao Basket"}
        status, state = self.call("/api/admin/list/alerts", {"id": casa, **wanted}, admin)
        self.assertEqual((200, "60,09:30"), (status, state["lists"][0]["when"]))
        self.call("/api/admin/list", {"id": casa, "name": "Casa 2"}, admin)
        self.assertEqual({**wanted, "own": False, "list": "60,09:30"}, self.call("/api/me", token=tv)[1]["alerts"])
        self.assertEqual(200, self.call("/api/admin/list/alerts", {"id": casa, "when": "", "follow": ""}, admin)[0])
        self.assertEqual({"when": "", "follow": "", "own": False, "list": ""}, self.call("/api/me", token=tv)[1]["alerts"])
        for when, follow in (("0", ""), ("25:00", ""), ("15,x", ""), ("15", "sin barra"), ("15", 3), (",".join(["15"] * 11), "")):
            self.assertEqual(400, self.call("/api/admin/list/alerts", {"id": casa, "when": when, "follow": follow}, admin)[0], when)
        self.assertEqual(404, self.call("/api/admin/list/alerts", {"id": "x", "when": "15", "follow": ""}, admin)[0])

    def test_follow_shared_by_list(self):
        tv, movil, otro, admin = self.device(), self.device("Móvil"), self.device("Otro"), self.admin()
        lists = {x["name"]: x["id"] for n in ("Casa", "Piso")
                 for x in self.call("/api/admin/list", {"name": n, "url": URL + n}, admin)[1]["lists"]}
        ids = {d["name"]: d["id"] for d in self.call("/api/admin/state", token=admin)[1]["devices"]}
        self.assertEqual(403, self.call("/api/follow", {"follow": "Motor/MotoGP"}, movil)[0])  # sin aprobar
        self.call("/api/admin/list/devices", {"id": lists["Casa"], "devices": ids["Tele"] + "," + ids["Móvil"]}, admin)
        self.call("/api/admin/list/devices", {"id": lists["Piso"], "devices": ids["Otro"]}, admin)
        follow = lambda token: self.call("/api/me", token=token)[1]["alerts"]["follow"]
        # Lo que sigue el móvil lo ve la tele, que está en su lista, y no el de la otra
        status, me = self.call("/api/follow", {"follow": "Motor/MotoGP\nFútbol · Equipos/Arsenal"}, movil)
        self.assertEqual((200, "Motor/MotoGP\nFútbol · Equipos/Arsenal"), (status, me["alerts"]["follow"]))
        self.assertEqual(["Motor/MotoGP\nFútbol · Equipos/Arsenal", ""], [follow(tv), follow(otro)])
        # Y lo que quita la tele deja de verlo el móvil; cuándo avisar no cambia
        self.call("/api/alerts", {"when": "30"}, movil)
        self.assertEqual(200, self.call("/api/follow", {"follow": "Motor/MotoGP"}, tv)[0])
        self.assertEqual(("Motor/MotoGP", "30"), (follow(movil), self.call("/api/me", token=movil)[1]["alerts"]["when"]))
        # Con lo suyo puesto por el administrador, un dispositivo cambia lo suyo y no lo de la lista
        self.call("/api/admin/device/alerts", {"id": ids["Tele"], "when": "15", "follow": "Motor/Fórmula 1"}, admin)
        self.call("/api/follow", {"follow": ""}, tv)
        self.assertEqual(["", "Motor/MotoGP"], [follow(tv), follow(movil)])
        for body in ({}, {"follow": "sin barra"}, {"follow": 3}):
            self.assertEqual(400, self.call("/api/follow", body, movil)[0], body)
        self.assertEqual(401, self.call("/api/follow", {"follow": ""}, admin)[0])

    def test_stars_shared_by_list(self):
        tv, movil, otro, admin = self.device(), self.device("Móvil"), self.device("Otro"), self.admin()
        lists = {x["name"]: x["id"] for n in ("Casa", "Piso")
                 for x in self.call("/api/admin/list", {"name": n, "url": URL + n}, admin)[1]["lists"]}
        ids = {d["name"]: d["id"] for d in self.call("/api/admin/state", token=admin)[1]["devices"]}
        self.assertEqual(403, self.call("/api/stars", {"on": "Tele"}, movil)[0])  # sin aprobar
        self.call("/api/admin/device", {"id": ids["Otro"], "status": "approved"}, admin)
        self.assertEqual(409, self.call("/api/stars", {"on": "Tele"}, otro)[0])  # sin lista
        self.assertNotIn("stars", self.call("/api/me", token=otro)[1])
        self.call("/api/admin/list/devices", {"id": lists["Casa"], "devices": ids["Tele"] + "," + ids["Móvil"]}, admin)
        self.call("/api/admin/list/devices", {"id": lists["Piso"], "devices": ids["Otro"]}, admin)
        stars = lambda token: self.call("/api/me", token=token)[1]["stars"]
        self.assertEqual("", stars(tv))
        # Lo que marca cada uno se suma, y llega a los de su lista y no a los de la otra
        mixed = "ES| VARIOS\u00022"
        self.assertEqual((200, "Tele\n" + mixed), (lambda r: (r[0], r[1]["stars"]))(self.call("/api/stars", {"on": "Tele\n" + mixed}, movil)))
        self.call("/api/stars", {"on": "ES| CINE\nTele"}, tv)
        self.assertEqual(["Tele\n" + mixed + "\nES| CINE"] * 2 + [""], [stars(tv), stars(movil), stars(otro)])
        self.call("/api/stars", {"on": "Deportes", "off": "Tele\nNo está"}, movil)
        self.assertEqual(mixed + "\nES| CINE\nDeportes", stars(tv))
        # Cambiar el nombre de la lista no las borra
        self.call("/api/admin/list", {"id": lists["Casa"], "name": "Casa 2"}, admin)
        self.assertEqual(mixed + "\nES| CINE\nDeportes", stars(tv))
        for body in ({}, {"on": 3}, {"on": "x" * 201}, {"on": "\n".join(map(str, range(201)))}):
            self.assertEqual(400, self.call("/api/stars", body, movil)[0], body)
        self.assertEqual(401, self.call("/api/stars", {"on": "Tele"}, admin)[0])

    def test_alerts_per_device(self):
        tv, movil, admin = self.device(), self.device("Móvil"), self.admin()
        casa = self.call("/api/admin/list", {"name": "Casa", "url": URL}, admin)[1]["lists"][0]["id"]
        ids = {d["name"]: d["id"] for d in self.call("/api/admin/state", token=admin)[1]["devices"]}
        self.assertEqual(403, self.call("/api/alerts", {"when": "30"}, movil)[0])  # sin aprobar
        self.call("/api/admin/list/devices", {"id": casa, "devices": ",".join(ids.values())}, admin)
        self.call("/api/admin/list/alerts", {"id": casa, "when": "60", "follow": "Motor/MotoGP"}, admin)

        def got(token):
            a = self.call("/api/me", token=token)[1]["alerts"]
            return a["when"], a["follow"], a["own"]

        # El propio dispositivo cambia cuándo; lo que sigue la lista se mantiene
        status, me = self.call("/api/alerts", {"when": "30,09:00"}, movil)
        self.assertEqual((200, "30,09:00", "60"), (status, me["alerts"]["when"], me["alerts"]["list"]))
        self.assertEqual(("30,09:00", "Motor/MotoGP", True), got(movil))
        self.assertEqual(("60", "Motor/MotoGP", False), got(tv))
        # El administrador cambia los dos en un solo dispositivo
        wanted = {"when": "5", "follow": "Baloncesto/NBA"}
        state = self.call("/api/admin/device/alerts", {"id": ids["Tele"], **wanted}, admin)[1]
        shown = {d["name"]: (d["when"], d["follow"], d["own"]) for d in state["devices"]}
        self.assertEqual({"Tele": ("5", "Baloncesto/NBA", True), "Móvil": ("30,09:00", "Motor/MotoGP", True)}, shown)
        self.assertEqual(("5", "Baloncesto/NBA", True), got(tv))
        # Los cambios de la lista llegan a lo que el dispositivo no ha tocado
        self.call("/api/admin/list/alerts", {"id": casa, "when": "120", "follow": "Motor/Fórmula 1"}, admin)
        self.assertEqual(("30,09:00", "Motor/Fórmula 1", True), got(movil))
        self.assertEqual(("5", "Baloncesto/NBA", True), got(tv))
        # Volver a los de la lista
        self.assertEqual(200, self.call("/api/alerts", {"reset": "1"}, movil)[0])
        self.assertEqual(("120", "Motor/Fórmula 1", False), got(movil))
        self.call("/api/admin/device/alerts", {"id": ids["Tele"], "reset": "1"}, admin)
        self.assertEqual(("120", "Motor/Fórmula 1", False), got(tv))
        self.assertNotIn("alerts", json.dumps(self.app.data["devices"]))
        for body in ({"when": "0"}, {"when": 3}, {}, {"when": "15,x"}):
            self.assertEqual(400, self.call("/api/alerts", body, movil)[0], body)
        self.assertEqual(401, self.call("/api/alerts", {"when": "15"}, admin)[0])
        self.assertEqual(404, self.call("/api/admin/device/alerts", {"id": "x", "when": "15", "follow": ""}, admin)[0])
        self.assertEqual(400, self.call("/api/admin/device/alerts", {"id": ids["Tele"], "when": "15"}, admin)[0])

    def test_vpn(self):
        tv, admin = self.device(), self.admin()
        self.assertEqual(400, self.call("/api/admin/vpn", {"name": "x", "config": "hola"}, admin)[0])
        self.assertEqual(400, self.call("/api/admin/vpn", {"user": "x"}, admin)[0])
        config = "client\nremote vpn.ejemplo.test 1194\n<key>\nclaveprivada\n</key>\n"
        _, s = self.call("/api/admin/vpn", {"name": "casa.ovpn", "config": config, "user": "u", "password": "p9x"}, admin)
        self.assertEqual("vpn.ejemplo.test", s["vpn"]["host"])
        self.assertNotIn("claveprivada", json.dumps(s))
        self.assertNotIn("p9x", json.dumps(s))
        self.assertEqual(403, self.call("/api/vpn", token=tv)[0])
        self.assertEqual(401, self.call("/api/vpn")[0])
        self.call("/api/admin/device", {"id": s["devices"][0]["id"], "status": "approved"}, admin)
        first = self.call("/api/me", token=tv)[1]["vpn"]
        self.assertEqual(config, self.call("/api/vpn", token=tv)[1]["config"])
        self.call("/api/admin/vpn", {"password": "otra"}, admin)
        self.assertNotEqual(first, self.call("/api/me", token=tv)[1]["vpn"])
        self.assertEqual({"config": config, "user": "u", "password": "otra"}, self.call("/api/vpn", token=tv)[1])
        self.call("/api/admin/vpn/delete", {}, admin)
        self.assertEqual("", self.call("/api/me", token=tv)[1]["vpn"])
        self.assertEqual(404, self.call("/api/vpn", token=tv)[0])

    def test_nothing_readable_on_disk(self):
        tv, admin = self.device(), self.admin()
        self.call("/api/admin/list", {"name": "Casa", "url": URL}, admin)
        self.assertNotIn("p1", json.dumps(self.call("/api/admin/state", token=admin)[1]["lists"]))
        for name in os.listdir(self.tmp.name):
            path = os.path.join(self.tmp.name, name)
            self.assertEqual(0o600, os.stat(path).st_mode & 0o777)
            with open(path, "rb") as f:
                data = f.read()
            for secret in ("ejemplo.test", PASSWORD, tv, admin):
                self.assertNotIn(secret.encode(), data)

    def test_admin_needs_session(self):
        tv = self.device()
        for path in ("state", "device", "device/delete", "list", "list/delete", "list/devices", "list/alerts", "device/alerts", "vpn", "vpn/delete", "logout"):
            for token in ("", "x", tv):
                body = None if path == "state" else {}
                self.assertEqual(401, self.call("/api/admin/" + path, body, token)[0], path)
        self.assertEqual(401, self.call("/api/me", token=self.admin())[0])

    def test_sessions_end(self):
        a, b = self.admin(), self.admin()
        self.call("/api/admin/logout", {}, a)
        self.assertEqual(401, self.call("/api/admin/state", token=a)[0])
        self.assertEqual(200, self.call("/api/admin/state", token=b)[0])
        mi_iptv.set_password(self.tmp.name, "otra clave distinta")
        self.assertEqual(401, self.call("/api/admin/state", token=b)[0])

    def test_limits(self):
        for _ in range(5):
            self.assertEqual(403, self.call("/api/login", {"password": "mal"})[0])
        self.assertEqual(429, self.call("/api/login", {"password": PASSWORD})[0])
        for _ in range(10):
            self.assertEqual(200, self.call("/api/register", {"name": "x"})[0])
        self.assertEqual(429, self.call("/api/register", {"name": "x"})[0])

    def test_apk_update(self):
        files, seen = {}, []

        class GitHub(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def do_GET(self):
                seen.append(self.headers.get("Authorization"))
                data = files[self.path]
                self.send_response(200)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

        hub = ThreadingHTTPServer(("127.0.0.1", 0), GitHub)
        threading.Thread(target=hub.serve_forever, daemon=True).start()
        self.addCleanup(hub.server_close)
        self.addCleanup(hub.shutdown)
        base = "http://127.0.0.1:%d" % hub.server_port

        def publish(code, data, digest=None):
            files["/v"] = json.dumps({"code": code, "name": "0.3.%d" % code,
                                      "sha256": digest or hashlib.sha256(data).hexdigest()}).encode()
            files["/a"] = data
            files["/latest"] = json.dumps({"assets": [{"name": "version.json", "url": base + "/v"},
                                                      {"name": "iptv.apk", "url": base + "/a"}]}).encode()

        def run():
            return apk.update(self.tmp.name, "secreto", base + "/latest")

        tv = self.call("/api/register", {"name": "Tele"})[1]["token"]
        self.assertIsNone(self.call("/api/me", token=tv)[1]["app"])
        publish(7, b"PK uno")
        self.assertEqual("0.3.7", run())
        self.assertEqual({"Bearer secreto"}, set(seen))
        self.assertEqual({"code": 7, "name": "0.3.7", "sha256": hashlib.sha256(b"PK uno").hexdigest()},
                         self.call("/api/me", token=tv)[1]["app"])
        self.assertIsNone(run())
        publish(8, b"PK dos", "0" * 64)
        self.assertRaises(ValueError, run)
        self.assertEqual(7, self.call("/api/me", token=tv)[1]["app"]["code"])
        publish(6, b"PK viejo")
        self.assertIsNone(run())
        with open(os.path.join(self.tmp.name, "iptv.apk"), "rb") as f:
            self.assertEqual(b"PK uno", f.read())
        # El instalador de Windows va aparte, en su carpeta
        exe = b"MZ instalador"
        files["/v"] = json.dumps({"code": 3, "name": "0.1.3", "sha256": hashlib.sha256(exe).hexdigest()}).encode()
        files["/a"] = exe
        files["/windows"] = json.dumps({"assets": [{"name": "version.json", "url": base + "/v"},
                                                   {"name": "Lemonade-Windows.exe", "url": base + "/a"}]}).encode()
        folder = os.path.join(self.tmp.name, "windows")
        self.assertEqual("0.1.3", apk.windows(folder, "", base + "/windows"))
        self.assertIsNone(apk.windows(folder, "", base + "/windows"))
        with open(os.path.join(folder, "Lemonade-Windows.exe"), "rb") as f:
            self.assertEqual(exe, f.read())
        self.assertEqual(7, self.call("/api/me", token=tv)[1]["app"]["code"])

    def test_calendar(self):
        files = {"/c?ref=main": json.dumps([{"name": n, "type": t} for n, t in (
                     ("2024-25", "dir"), ("2025-26", "dir"), ("2026-27", "dir"), ("actualizar.py", "file"))]).encode(),
                 "/c/2025-26/uefa.cl.json?ref=main": b'{"matches": [1]}',
                 "/c/2026-27/uefa.cl.json?ref=main": b'{"matches": [2]}'}

        class GitHub(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def do_GET(self):
                self.send_response(200 if self.path in files else 404)
                self.end_headers()
                self.wfile.write(files.get(self.path, b""))

        hub = ThreadingHTTPServer(("127.0.0.1", 0), GitHub)
        threading.Thread(target=hub.serve_forever, daemon=True).start()
        self.addCleanup(hub.server_close)
        self.addCleanup(hub.shutdown)
        api = "http://127.0.0.1:%d/c" % hub.server_port
        folder = os.path.join(self.tmp.name, "calendario")
        os.mkdir(folder)
        url = "/api/calendario/2026-27/uefa.cl.json"
        self.assertEqual(404, self.call(url)[0])
        self.assertTrue(apk.calendar(folder, "", api))
        self.assertEqual((200, {"matches": [2]}), self.call(url)[:2])
        self.assertEqual(404, self.call("/api/calendario/2024-25/uefa.cl.json")[0])
        self.assertEqual(404, self.call("/api/calendario/../version.json")[0])
        self.assertFalse(apk.calendar(folder, "", api))
        # Uno roto no pisa al bueno
        files["/c/2026-27/uefa.cl.json?ref=main"] = b'{"matches": []}'
        self.assertRaises(ValueError, apk.calendar, folder, "", api, 0)
        self.assertEqual({"matches": [2]}, self.call(url)[1])

    def test_same_device_after_reinstall(self):
        admin, a, b = self.admin(), "a" * 64, "b" * 64
        register = lambda hw: self.call("/api/register", {"name": "Tele", "device": hw})[1]["token"]
        first = register(a)
        s = self.call("/api/admin/list", {"name": "Casa", "url": URL}, admin)[1]
        self.call("/api/admin/device", {"id": s["devices"][0]["id"], "status": "approved", "name": "Salón",
                                        "list": s["lists"][0]["id"]}, admin)
        second = register(a)
        self.assertEqual(401, self.call("/api/me", token=first)[0])
        me = self.call("/api/me", token=second)[1]
        self.assertEqual(("Salón", URL), (me["name"], me["url"]))
        # Bloqueado sigue bloqueado aunque reinstale
        self.call("/api/admin/device", {"id": s["devices"][0]["id"], "status": "blocked"}, admin)
        self.assertEqual("blocked", self.call("/api/me", token=register(a))[1]["status"])
        # Registro antiguo sin identificador: lo aporta al actualizar la app
        old = self.device()
        self.call("/api/me", token=old, device=b)
        register(b)
        self.assertEqual(401, self.call("/api/me", token=old)[0])
        devices = self.call("/api/admin/state", token=admin)[1]["devices"]
        self.assertEqual(2, len(devices))
        self.assertNotIn("hardware", devices[0])
        # Sin identificador válido nunca se mezclan
        for bad in ("", "x", 5, None):
            register(bad)
        self.assertEqual(6, len(self.call("/api/admin/state", token=admin)[1]["devices"]))

    def test_admin_device_is_approved(self):
        self.call("/api/admin/list", {"name": "Casa", "url": URL}, self.admin())
        mine, other = self.device("Móvil"), self.device("Tele")
        self.assertEqual(403, self.call("/api/login", {"password": "otra clave cualquiera", "device": mine})[0])
        self.assertEqual("pending", self.call("/api/me", token=mine)[1]["status"])
        self.call("/api/login", {"password": PASSWORD, "device": mine})
        self.assertEqual(URL, self.call("/api/me", token=mine)[1]["url"])
        self.assertEqual("pending", self.call("/api/me", token=other)[1]["status"])

    def test_bad_input(self):
        admin = self.admin()
        for url in ("ftp://a/b", "http://", "http://a b", "", 5):
            self.assertEqual(400, self.call("/api/admin/list", {"name": "a", "url": url}, admin)[0], url)
        for raw in (b"{", b"[]", b'{"id":{}}', b'{"id":[]}'):
            self.assertEqual(400, self.call("/api/admin/device", raw=raw, token=admin)[0], raw)
        self.assertEqual(413, self.call("/api/register", raw=b"x" * 70000)[0])
        self.assertEqual(400, self.call("/api/register", {"name": " "})[0])
        self.assertEqual(404, self.call("/api/otra")[0])


if __name__ == "__main__":
    unittest.main()
