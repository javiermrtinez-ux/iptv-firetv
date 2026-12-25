#!/usr/bin/env python3
"""Prepara los escudos que van dentro de la APK. No se guardan en el repositorio: son marcas de sus dueños.

Fuentes: github.com/luukhopman/football-logos (clubes de 25 ligas europeas), github.com/tv-logo/tv-logos
(NBA y banderas) y thesportsdb.com (competiciones y ACB). Con --sin-web omite thesportsdb.com.
"""
import io
import os
import subprocess
import sys
import tempfile
import urllib.request

from PIL import Image, ImageDraw

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app/src/main/assets/logos")
CLUBS = ("luukhopman/football-logos", "2a3978f0b4730645c205d855a4bda54c161183e9", ["logos"])
TV = ("tv-logo/tv-logos", "d32e347bb7c4c640dceec23957802ad9182f58a6", ["misc/sports/basketball", "misc/flags"])
WEB = "https://r2.thesportsdb.com/images/media/"
LEAGUES = {
    "Champions League": "facv1u1742998896", "Europa League": "mlsr7d1718774547", "Conference League": "ymfo5j1718775759",
    "LaLiga": "ja4it51687628717", "LaLiga Hypermotion": "r7u6821688425700", "Copa del Rey": "2ikh3a1671782958",
    "Supercopa de España": "sp4q7d1641378531", "Premier League": "gasy9d1737743125", "Serie A": "67q3q21679951383",
    "Bundesliga": "teqh1b1679952008", "Ligue 1": "9f7z9d1742983155", "Champions femenina": "facv1u1742998896",
    "Euroliga": "7xjtuy1554397263", "Liga Endesa (ACB)": "4n3h6z1572778356", "NBA": "frdjqy1536585083",
    "Fórmula 1": "g8cofl1513623681", "MotoGP": "gg3c201768486075", "Grand Slam": "q7aej51769857150",
    "ATP y Masters": "q7aej51769857150",
}
TEAMS = {
    "Unicaja|Unicaja Málaga|Baloncesto Málaga": "xp0jou1792766377", "Basket Zaragoza|Casademont Zaragoza": "yrames1721554095",
    "Baskonia|Saski Baskonia": "p4x3o61767366090", "Básquet Coruña|Leyma Coruña": "10iz0v1691223542",
    "Bàsquet Girona": "lfmc951632570105", "Bàsquet Manresa|Baxi Manresa": "vm1il61792765973",
    "BC Andorra|MoraBanc Andorra": "4oyjtu1538210898", "Bilbao Basket|Surne Bilbao": "v7bo1i1664476071",
    "CB Canarias|La Laguna Tenerife": "vpchdl1698244853", "CB Breogán|Río Breogán": "qzfhcs1645212147",
}
FLAGS = {
    "spain": "Selección española|España|Spain", "france": "Francia|France", "germany": "Alemania|Germany", "italy": "Italia|Italy",
    "portugal": "Portugal", "netherlands": "Países Bajos|Netherlands", "switzerland": "Suiza|Switzerland", "austria": "Austria",
    "poland": "Polonia|Poland", "norway": "Noruega|Norway", "sweden": "Suecia|Sweden", "denmark": "Dinamarca|Denmark",
    "finland": "Finlandia|Finland", "turkey": "Turquía|Turkey", "mexico": "México", "canada": "Canadá",
    "united-states": "Estados Unidos|USA", "iceland": "Islandia|Iceland",
}


def visible(im):
    """Los logos blancos no se ven sobre el recuadro claro de la app: esos llevan fondo oscuro."""
    alpha = im.getchannel("A").point(lambda a: 255 * (a > 128))
    r, g, b, _ = im.split()
    white = sum(1 for p, a in zip(zip(r.tobytes(), g.tobytes(), b.tobytes()), alpha.tobytes()) if a and min(p) > 215)
    if white < 0.7 * alpha.histogram()[255]:
        return im
    out = Image.new("RGBA", (96, 96))
    ImageDraw.Draw(out).rounded_rectangle((0, 0, 95, 95), 16, fill="#1B2559")
    im.thumbnail((76, 76), Image.LANCZOS)
    out.alpha_composite(im, ((96 - im.width) // 2, (96 - im.height) // 2))
    return out


def checkout(source, folder):
    repo, commit, paths = source
    git = lambda *a: subprocess.run(["git", "-C", folder, *a], check=True, stdout=subprocess.DEVNULL)
    subprocess.run(["git", "init", "-q", folder], check=True)
    git("remote", "add", "origin", "https://github.com/" + repo)
    git("config", "core.quotepath", "off")
    git("sparse-checkout", "set", "--no-cone", *("/" + p + "/" for p in paths))
    git("fetch", "-q", "--depth", "1", "--filter=blob:none", "origin", commit)
    git("checkout", "-q", "FETCH_HEAD")


def main():
    os.makedirs(OUT, exist_ok=True)
    for old in os.listdir(OUT):
        os.remove(os.path.join(OUT, old))
    index = []

    def add(kind, names, data):
        im = Image.open(data).convert("RGBA")
        im = im.crop(im.getbbox())
        im.thumbnail((96, 96), Image.LANCZOS)
        im = visible(im)
        file = "%03d.png" % len(index)
        im.quantize(128, method=Image.Quantize.FASTOCTREE).save(os.path.join(OUT, file), optimize=True)
        index.append("\t".join((kind, file, names)))

    with tempfile.TemporaryDirectory() as clubs, tempfile.TemporaryDirectory() as tv:
        checkout(CLUBS, clubs)
        checkout(TV, tv)
        for folder, _, files in sorted(os.walk(os.path.join(clubs, "logos"))):
            for f in sorted(files):
                if f.endswith(".png"):
                    add("equipo", f[:-4], os.path.join(folder, f))
        nba = os.path.join(tv, "misc/sports/basketball")
        for f in sorted(os.listdir(nba)):
            if f.endswith(".png"):
                add("equipo", f[:-4].replace("-", " "), os.path.join(nba, f))
        for f, names in FLAGS.items():
            add("equipo", names, os.path.join(tv, "misc/flags", f + "-flag.png"))
    if "--sin-web" not in sys.argv:
        for kind, folder, items in (("liga", "league", LEAGUES), ("equipo", "team", TEAMS)):
            for names, file in items.items():
                req = urllib.request.Request(WEB + folder + "/badge/" + file + ".png/small", headers={"User-Agent": "mi-iptv-build"})
                with urllib.request.urlopen(req, timeout=30) as r:
                    add(kind, names, io.BytesIO(r.read()))
    with open(os.path.join(OUT, "indice.tsv"), "w", encoding="utf-8") as f:
        f.write("\n".join(index) + "\n")
    size = sum(os.path.getsize(os.path.join(OUT, f)) for f in os.listdir(OUT))
    print(len(index), "escudos,", size // 1024, "KB")


main()
