#!/usr/bin/env python3
"""Trae a la carpeta web la última APK, el último instalador de Windows y el calendario. Lo ejecuta mi-iptv-apk.timer.

Con el repositorio privado necesita un token de solo lectura en /etc/mi-iptv-github: lo guarda acceso.sh.
"apk.py comprobar" dice si se puede leer todo, sin cambiar nada.
"""
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request

REPO = "https://api.github.com/repos/javiermrtinez-ux/iptv-firetv"
API = REPO + "/releases/latest"
WINDOWS = REPO + "/releases/tags/windows"
CALENDAR = REPO + "/contents/calendario"
TOKEN = "/etc/mi-iptv-github"
MAX_APK = 150 * 1024 * 1024


def get(url, kind, token, limit):
    req = urllib.request.Request(url, headers={"Accept": kind, "User-Agent": "mi-iptv"})
    if token:
        # No se reenvía al almacén de archivos al que redirige GitHub
        req.add_unredirected_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(req, timeout=60) as r:
        data = r.read(limit + 1)
    if len(data) > limit:
        raise ValueError("Archivo demasiado grande")
    return data


def replace(folder, name, data):
    tmp = os.path.join(folder, "." + name)
    with open(tmp, "wb") as f:
        f.write(data)
    os.chmod(tmp, 0o644)
    os.replace(tmp, os.path.join(folder, name))


def update(folder, token="", api=API, file="iptv.apk", start=b"PK"):
    """Devuelve la versión instalada, o None si ya estaba al día."""
    assets = {a["name"]: a["url"] for a in json.loads(get(api, "application/vnd.github+json", token, 1 << 20))["assets"]}
    if "version.json" not in assets or file not in assets:
        raise ValueError("La última versión publicada no trae los archivos esperados")
    raw = get(assets["version.json"], "application/octet-stream", token, 4096)
    new = json.loads(raw)
    try:
        with open(os.path.join(folder, "version.json"), encoding="utf-8") as f:
            current = json.load(f)["code"]
    except (OSError, ValueError, KeyError):
        current = 0
    if new["code"] <= current and os.path.exists(os.path.join(folder, file)):
        return None
    data = get(assets[file], "application/octet-stream", token, MAX_APK)
    if not data.startswith(start) or hashlib.sha256(data).hexdigest() != new["sha256"]:
        raise ValueError("El archivo descargado no coincide con el publicado")
    replace(folder, file, data)
    replace(folder, "version.json", raw)
    return new["name"]


def windows(folder, token="", api=WINDOWS):
    os.makedirs(folder, mode=0o755, exist_ok=True)
    return update(folder, token, api, "Lemonade-Windows.exe", b"MZ")


def calendar(folder, token="", api=CALENDAR, every=6 * 3600):
    """Calendario propio de las dos últimas temporadas. Cambia una vez al día: se mira cada seis horas."""
    mark = os.path.join(folder, "mirado")
    if os.path.exists(mark) and time.time() - os.path.getmtime(mark) < every:
        return False
    listed = json.loads(get(api + "?ref=main", "application/vnd.github+json", token, 1 << 20))
    seasons = sorted(e["name"] for e in listed if e["type"] == "dir" and re.fullmatch(r"\d{4}-\d{2}", e["name"]))
    for season in seasons[-2:]:
        data = get("%s/%s/uefa.cl.json?ref=main" % (api, season), "application/vnd.github.raw+json", token, 1 << 20)
        if not json.loads(data).get("matches"):
            raise ValueError("El calendario no trae partidos")
        os.makedirs(os.path.join(folder, season), mode=0o755, exist_ok=True)
        replace(os.path.join(folder, season), "uefa.cl.json", data)
    replace(folder, "mirado", b"")
    return True


def check(token):
    """Lee lo mismo que usa el servidor, sin guardar nada."""
    req = urllib.request.Request(REPO, headers={"User-Agent": "mi-iptv"})
    if token:
        req.add_unredirected_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(req, timeout=60) as r:
        private = json.load(r)["private"]
        ends = r.headers.get("github-authentication-token-expiration")
    for what, url in (("la APK", API), ("Windows", WINDOWS)):
        assets = {a["name"]: a["url"] for a in json.loads(get(url, "application/vnd.github+json", token, 1 << 20))["assets"]}
        json.loads(get(assets["version.json"], "application/octet-stream", token, 4096))
        print("Se puede leer", what)
    get(CALENDAR + "?ref=main", "application/vnd.github+json", token, 1 << 20)
    print("Se puede leer el calendario")
    if ends:
        print("La clave caduca el", ends)
    print("El repositorio es privado: el acceso funciona." if private else
          "El repositorio todavía es público: repite esta comprobación cuando lo pases a privado.")


def explain(e):
    return e.code if isinstance(e, urllib.error.HTTPError) else e if type(e) is ValueError else type(e).__name__


def main():
    try:
        with open(TOKEN, encoding="utf-8") as f:
            token = f.read().strip()
    except FileNotFoundError:
        token = ""
    if sys.argv[1:] == ["comprobar"]:
        try:
            check(token)
        except (OSError, ValueError, KeyError) as e:
            sys.exit("No se puede leer el repositorio: %s" % explain(e))
        return
    failed = ""
    # Cada una por su lado: que falle una no deja a la otra sin actualizar
    try:
        name = update("/var/www/mi-iptv", token)
        print("APK %s lista" % name if name else "La APK ya está al día")
    except (OSError, ValueError, KeyError) as e:
        failed = "No se pudo comprobar la APK: %s" % explain(e)
    try:
        name = windows("/var/www/mi-iptv/windows", token)
        print("Windows %s listo" % name if name else "Windows ya está al día")
    except (OSError, ValueError, KeyError) as e:
        print("No se pudo comprobar la versión de Windows: %s" % explain(e))
    try:
        folder = "/var/www/mi-iptv/calendario"
        os.makedirs(folder, mode=0o755, exist_ok=True)
        if calendar(folder, token):
            print("Calendario al día")
    except (OSError, ValueError, KeyError, TypeError, AttributeError) as e:
        print("No se pudo traer el calendario: %s" % explain(e))
    if failed:
        sys.exit(failed)


if __name__ == "__main__":
    main()
