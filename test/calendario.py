#!/usr/bin/env python3
"""Prueba de calendario/actualizar.py con una respuesta de ejemplo de football-data.org."""
import os
import sys
from datetime import datetime, timezone

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "calendario"))
import actualizar  # noqa: E402


def partido(fecha, casa, fuera, fase="LEAGUE_STAGE", jornada=7, estado="TIMED"):
    return {"utcDate": fecha, "status": estado, "stage": fase, "matchday": jornada,
            "homeTeam": {"name": casa}, "awayTeam": {"name": fuera}}


RESPUESTA = {"matches": [
    partido("2027-01-19T20:00:00Z", "FC Internazionale Milano", "Real Madrid CF"),
    partido("2027-01-19T17:45:00Z", "FK Bodø/Glimt", "Club Atlético de Madrid"),
    partido("2027-03-09T00:00:00Z", "Arsenal FC", "FC Porto", "LAST_16", None, "SCHEDULED"),
    partido("2027-04-06T19:00:00Z", None, None, "QUARTER_FINALS", None, "SCHEDULED"),
    partido("2026-08-11T18:00:00Z", "Viking FK", "Sabah FK", "QUALIFICATION_ROUND_3", None, "FINISHED"),
    partido("2027-01-20T20:00:00Z", "Lille OSC", "Liverpool FC", estado="POSTPONED"),
    partido("2027-05-29T19:00:00Z", "Arsenal FC", "Real Madrid CF", "FINAL", None),
]}


def main():
    assert actualizar.temporada(datetime(2026, 12, 26, tzinfo=timezone.utc)) == 2026
    assert actualizar.temporada(datetime(2027, 6, 30, tzinfo=timezone.utc)) == 2026
    assert actualizar.temporada(datetime(2027, 7, 1, tzinfo=timezone.utc)) == 2027
    assert actualizar.carpeta(2026) == "2026-27" and actualizar.carpeta(2099) == "2099-00"
    archivo = actualizar.convertir(RESPUESTA, 2026)
    assert archivo["name"] == "UEFA Champions League 2026/27"
    vistos = [(p["round"], p["date"], p.get("time"), p["team1"], p["team2"]) for p in archivo["matches"]]
    assert vistos == [
        ("Fase previa", "2026-08-11", "20:00", "Viking FK", "Sabah FK"),              # verano: UTC+2
        ("Jornada 7", "2027-01-19", "18:45", "Bodø/Glimt", "Atlético de Madrid"),      # invierno: UTC+1
        ("Jornada 7", "2027-01-19", "21:00", "Inter", "Real Madrid CF"),
        ("Octavos de final", "2027-03-09", None, "Arsenal FC", "FC Porto"),            # sin hora todavía
        ("Final", "2027-05-29", "21:00", "Arsenal FC", "Real Madrid CF"),
    ], vistos
    assert actualizar.por_jugar(archivo, datetime(2026, 12, 26, tzinfo=timezone.utc)) == 4
    assert actualizar.por_jugar(archivo, datetime(2027, 6, 1, tzinfo=timezone.utc)) == 0
    os.environ.pop("FOOTBALL_DATA_KEY", None)
    assert actualizar.main() == 0  # sin clave no toca nada
    print("calendario: bien")


if __name__ == "__main__":
    main()
