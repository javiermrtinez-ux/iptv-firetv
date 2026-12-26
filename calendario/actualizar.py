#!/usr/bin/env python3
"""
Pone al día el calendario de la Champions con los datos de football-data.org.

La app lee calendario/<temporada>/uefa.cl.json, con el mismo formato que football.json de
openfootball y las horas de Madrid. Este programa lo vuelve a escribir entero a partir de la
competición "CL" de football-data.org, cuyo plan gratuito la incluye.

Uso:  FOOTBALL_DATA_KEY=... python3 calendario/actualizar.py

Sin clave no hace nada. Si la respuesta no trae ningún partido por jugar, deja el archivo como está.
"""
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone
from zoneinfo import ZoneInfo

MADRID = ZoneInfo("Europe/Madrid")
API = "https://api.football-data.org/v4/competitions/CL/matches?season=%d"
RONDAS = {
    "PLAYOFFS": "Eliminatoria previa a octavos", "LAST_16": "Octavos de final", "QUARTER_FINALS": "Cuartos de final",
    "SEMI_FINALS": "Semifinales", "FINAL": "Final",
}
# Nombres que la app no sabría acortar sola (Fixtures.name quita "FC", "CF" y parecidos).
NOMBRES = {
    "Sport Lisboa e Benfica": "Benfica", "Sporting Clube de Portugal": "Sporting CP", "FC Internazionale Milano": "Inter",
    "Club Atlético de Madrid": "Atlético de Madrid", "Paris Saint-Germain FC": "Paris Saint-Germain",
    "FC Bayern München": "Bayern München", "RB Leipzig": "Leipzig", "Bayer 04 Leverkusen": "Bayer Leverkusen",
    "Real Betis Balompié": "Real Betis", "FK Bodø/Glimt": "Bodø/Glimt", "Galatasaray SK": "Galatasaray",
    "Fenerbahçe SK": "Fenerbahçe", "Feyenoord Rotterdam": "Feyenoord", "SK Slavia Praha": "Slavia Praha",
    "ŠK Slovan Bratislava": "Slovan Bratislava", "PAE AEK": "AEK Athens", "Racing Club de Lens": "Lens", "LASK Linz": "LASK",
    "Club Brugge KV": "Club Brugge", "FK Shakhtar Donetsk": "Shakhtar Donetsk", "Sabah FK": "Sabah", "Viking FK": "Viking",
    "Lille OSC": "Lille",
}


def temporada(ahora):
    """Año en que empieza la temporada: desde julio, el año en curso."""
    local = ahora.astimezone(MADRID)
    return local.year - (1 if local.month < 7 else 0)


def carpeta(primero):
    return "%d-%02d" % (primero, (primero + 1) % 100)


def ronda(partido):
    fase = partido.get("stage") or ""
    if fase in ("LEAGUE_STAGE", "GROUP_STAGE", "REGULAR_SEASON") and partido.get("matchday"):
        return "Jornada %d" % partido["matchday"]
    if fase in RONDAS:
        return RONDAS[fase]
    previa = "QUALIF" in fase or "PRELIM" in fase or fase.startswith("PLAYOFF_ROUND")
    return "Fase previa" if previa else fase.replace("_", " ").capitalize()


def equipo(e):
    nombre = ((e or {}).get("name") or "").strip()
    return NOMBRES.get(nombre, nombre)


def convertir(respuesta, primero):
    """El archivo de la app a partir de la respuesta de football-data.org."""
    partidos = []
    for p in respuesta.get("matches", []):
        casa, fuera = equipo(p.get("homeTeam")), equipo(p.get("awayTeam"))
        if not casa or not fuera or not p.get("utcDate"):
            continue  # eliminatoria sin sortear
        if p.get("status") in ("CANCELLED", "POSTPONED"):
            continue
        hora = datetime.fromisoformat(p["utcDate"].replace("Z", "+00:00")).astimezone(MADRID)
        uno = {"round": ronda(p), "date": hora.strftime("%Y-%m-%d")}
        if p.get("status") != "SCHEDULED" or "T00:00:00" not in p["utcDate"]:  # con el día puesto y la hora aún sin fijar
            uno["time"] = hora.strftime("%H:%M")
        uno["team1"], uno["team2"] = casa, fuera
        partidos.append((hora, uno))
    partidos.sort(key=lambda par: (par[0], par[1]["team1"]))
    return {
        "name": "UEFA Champions League %d/%02d" % (primero, (primero + 1) % 100),
        "source": "https://www.football-data.org/",
        "note": "Horas de Madrid. Mismo formato que football.json de openfootball. Lo actualiza solo calendario/actualizar.py.",
        "matches": [uno for _, uno in partidos],
    }


def por_jugar(archivo, ahora):
    hoy = ahora.astimezone(MADRID).strftime("%Y-%m-%d")
    return sum(1 for p in archivo["matches"] if p["date"] >= hoy)


def main():
    clave = os.environ.get("FOOTBALL_DATA_KEY", "").strip()
    if not clave:
        print("Sin FOOTBALL_DATA_KEY: no se toca el calendario.")
        return 0
    ahora = datetime.now(timezone.utc)
    primero = temporada(ahora)
    pedido = urllib.request.Request(API % primero, headers={"X-Auth-Token": clave, "User-Agent": "calendario"})
    try:
        with urllib.request.urlopen(pedido, timeout=60) as r:
            respuesta = json.load(r)
    except urllib.error.HTTPError as e:
        print("football-data.org ha contestado %d: %s" % (e.code, e.read(300).decode("utf-8", "replace")))
        return 1 if e.code in (400, 401, 403) else 0  # clave mala: que se vea; lo demás, mañana
    except (urllib.error.URLError, OSError, ValueError) as e:
        print("No se ha podido leer football-data.org: %s" % e)
        return 0
    nuevo = convertir(respuesta, primero)
    if not por_jugar(nuevo, ahora):
        print("La respuesta no trae partidos por jugar (%d en total): se deja el archivo como está." % len(nuevo["matches"]))
        return 0
    destino = os.path.join(os.path.dirname(os.path.abspath(__file__)), carpeta(primero), "uefa.cl.json")
    os.makedirs(os.path.dirname(destino), exist_ok=True)
    texto = json.dumps(nuevo, ensure_ascii=False, indent=1) + "\n"
    try:
        with open(destino, encoding="utf-8") as f:
            if f.read() == texto:
                print("Sin cambios: %d partidos." % len(nuevo["matches"]))
                return 0
    except OSError:
        pass
    with open(destino, "w", encoding="utf-8") as f:
        f.write(texto)
    print("Calendario actualizado: %d partidos, %d por jugar." % (len(nuevo["matches"]), por_jugar(nuevo, ahora)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
