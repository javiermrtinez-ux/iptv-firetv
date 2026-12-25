#!/usr/bin/env python3
"""Trae la última APK publicada en GitHub a la carpeta web. Lo ejecuta mi-iptv-apk.timer.

Con el repositorio privado necesita un token de solo lectura en /etc/mi-iptv-github (ver README.md).
"""
import hashlib
import json
import os
import sys
import urllib.error
import urllib.request

API = "https://api.github.com/repos/javiermrtinez-ux/iptv-firetv/releases/latest"
MAX_APK = 100 * 1024 * 1024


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


def update(folder, token="", api=API):
    """Devuelve la versión instalada, o None si ya estaba al día."""
    assets = {a["name"]: a["url"] for a in json.loads(get(api, "application/vnd.github+json", token, 1 << 20))["assets"]}
    if "version.json" not in assets or "iptv.apk" not in assets:
        raise ValueError("La última versión publicada no trae los archivos esperados")
    raw = get(assets["version.json"], "application/octet-stream", token, 4096)
    new = json.loads(raw)
    try:
        with open(os.path.join(folder, "version.json"), encoding="utf-8") as f:
            current = json.load(f)["code"]
    except (OSError, ValueError, KeyError):
        current = 0
    if new["code"] <= current and os.path.exists(os.path.join(folder, "iptv.apk")):
        return None
    apk = get(assets["iptv.apk"], "application/octet-stream", token, MAX_APK)
    if apk[:2] != b"PK" or hashlib.sha256(apk).hexdigest() != new["sha256"]:
        raise ValueError("La APK descargada no coincide con la publicada")
    replace(folder, "iptv.apk", apk)
    replace(folder, "version.json", raw)
    return new["name"]


def main():
    try:
        with open("/etc/mi-iptv-github", encoding="utf-8") as f:
            token = f.read().strip()
    except FileNotFoundError:
        token = ""
    try:
        name = update("/var/www/mi-iptv", token)
    except (OSError, ValueError, KeyError) as e:
        detail = e.code if isinstance(e, urllib.error.HTTPError) else e if type(e) is ValueError else type(e).__name__
        sys.exit("No se pudo comprobar la APK: %s" % detail)
    print("APK %s lista" % name if name else "La APK ya está al día")


if __name__ == "__main__":
    main()
