#!/usr/bin/env python3
"""Trae la última APK y el último instalador de Windows publicados en GitHub a la carpeta web. Lo ejecuta mi-iptv-apk.timer.

Con el repositorio privado necesita un token de solo lectura en /etc/mi-iptv-github (ver README.md).
"""
import hashlib
import json
import os
import sys
import urllib.error
import urllib.request

API = "https://api.github.com/repos/javiermrtinez-ux/iptv-firetv/releases/latest"
WINDOWS = "https://api.github.com/repos/javiermrtinez-ux/iptv-firetv/releases/tags/windows"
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


def explain(e):
    return e.code if isinstance(e, urllib.error.HTTPError) else e if type(e) is ValueError else type(e).__name__


def main():
    try:
        with open("/etc/mi-iptv-github", encoding="utf-8") as f:
            token = f.read().strip()
    except FileNotFoundError:
        token = ""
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
    if failed:
        sys.exit(failed)


if __name__ == "__main__":
    main()
