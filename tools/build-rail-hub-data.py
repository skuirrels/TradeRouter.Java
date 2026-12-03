#!/usr/bin/env python3
"""Write traderouter/src/main/resources/io/github/skuirrels/traderouter/data/rail-hubs.json, the US freight rail hubs,
from the BTS NTAD Intermodal Freight Facilities Rail TOFC/COFC: the terminals where trailers and containers move
between rail and road or ship (a work of the US government, public domain).

Each terminal keeps NTAD's own fields (terminal name, city, state, railroads as NTAD writes them, position) and gains
the UN/LOCODE of the city it serves:
- the code whose name is the metro city of a "Chicago, IL - Corwith" terminal name, in that state, else the code named
  as the terminal's own city in its state, matched without diacritics, case or full stops, with St, Ste, Ft and Mt
  written out, and never an airport entry ("Apt");
  where several share the name, the nearest placed one within 60 km, else the only one, else the one with most
  functions when one has more than the rest; for the terminal's own city a code placed farther than 60 km is another
  place of that name and is never taken (Port Elizabeth, NJ is not the Elizabeth Marine Terminal), while a metro city
  may lie farther (Rochelle is Chicago's);
- failing both, the nearest port or airport city within 40 km, a city that is both counting as 30 km nearer and one
  that is either as 15 km nearer.
Names and subdivisions come from the pinned UNECE release; positions from the embedded unlocode.json.gz and its
reviewed supplement, as TradeRouter places codes.

Usage: tools/build-rail-hub-data.py NTAD_JSON RELEASE_ZIP
NTAD_JSON is the feature service's answer, saved with:
  curl -o ntad.json 'https://services.arcgis.com/xOi1kZaI0eWDREZv/arcgis/rest/services/NTAD_Intermodal_Freight_Facilities_Rail_TOFC_COFC/FeatureServer/0/query?where=1%3D1&outFields=*&orderByFields=OBJECTID&resultRecordCount=2000&f=json'
Both inputs are pinned by SHA-256, and the output is deterministic.
"""

from __future__ import annotations

import argparse
import csv
import gzip
import hashlib
import io
import json
import math
import re
import unicodedata
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "traderouter/src/main/resources/io/github/skuirrels/traderouter/data"
OUTPUT = DATA / "rail-hubs.json"
NTAD_SNAPSHOTS = {
    # NTAD Intermodal Freight Facilities Rail TOFC/COFC, 241 terminals, read 3 December 2026.
    "82cdf01ce20d96cb442e160c935d362ce5fecec04ffffe995c3a8662f07dbb34": "NTAD TOFC/COFC 2026-12-03",
}
RELEASES = {
    # UNECE 2025-1 production archive, as tools/merge-unlocode-release.py pins it.
    "ad409fc7149b10f98d61190c34d9daf78b78bb8b31464cc66de1a89d09b01b5d": "UNECE 2025-1",
}
PARTS = [f"release/csv/UNLOCODE CodeListPart{n}.csv" for n in (1, 2, 3)]
AIRPORT = re.compile(r"\b(apt|airport)\b", re.IGNORECASE)
NAMED_KM = 60
CITY_KM = 40


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


ABBREVIATIONS = {"st": "saint", "ste": "sainte", "ft": "fort", "mt": "mount"}


# A name without diacritics, case or full stops, its abbreviated words written out (NTAD's "St. Paul" is UNECE's Saint Paul).
def folded(text: str) -> str:
    plain = "".join(c for c in unicodedata.normalize("NFKD", text) if not unicodedata.combining(c)).casefold()
    return " ".join(ABBREVIATIONS.get(word, word) for word in plain.replace(".", " ").split())


def distance_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    p1, p2 = math.radians(lat1), math.radians(lat2)
    a = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(lon2 - lon1) / 2) ** 2
    return 6371.0088 * 2 * math.asin(math.sqrt(a))


# US codes from the release: name without diacritics, subdivision and functions.
def us_codes(release: Path) -> dict[str, dict]:
    codes: dict[str, dict] = {}
    with zipfile.ZipFile(release) as archive:
        for part in PARTS:
            for row in csv.reader(io.TextIOWrapper(archive.open(part), encoding="utf-8")):
                if len(row) < 11 or row[1] != "US" or len(row[2]) != 3 or row[0].strip() == "X":
                    continue
                codes["US" + row[2]] = {"name": row[4] or row[3], "subdivision": row[5], "function": row[6]}
    return codes


# Positions as TradeRouter places codes: the embedded list, then its reviewed supplement.
def positions() -> dict[str, tuple[float, float]]:
    placed = {row[0]: (row[3], row[2]) for row in json.load(gzip.open(DATA / "unlocode.json.gz"))
              if row[0].startswith("US") and row[2] is not None and row[3] is not None}
    for row in json.load(gzip.open(DATA / "unlocode-supplement.json.gz")):
        if row["code"].startswith("US"):
            placed[row["code"]] = (row["lat"], row["lon"])
    return placed


class Locator:
    def __init__(self, codes: dict[str, dict], placed: dict[str, tuple[float, float]]):
        self.codes, self.placed = codes, placed
        self.by_name: dict[str, list[str]] = {}
        for code, location in codes.items():
            self.by_name.setdefault(folded(location["name"]), []).append(code)

    # A metro city may lie beyond NAMED_KM of the terminal; the terminal's own city may not.
    def named(self, city: str, state: str, lat: float, lon: float, metro: bool = False) -> str | None:
        found = sorted(code for code in self.by_name.get(folded(city), [])
                       if self.codes[code]["subdivision"] == state and not AIRPORT.search(self.codes[code]["name"]))
        near = sorted((distance_km(lat, lon, *self.placed[code]), code) for code in found if code in self.placed)
        if near and near[0][0] <= NAMED_KM:
            return near[0][1]
        if not metro:
            found = [code for code in found if code not in self.placed]
        if len(found) == 1:
            return found[0]
        ranked = sorted(found, key=lambda code: (-self.functions(code), code))
        return ranked[0] if len(ranked) > 1 and self.functions(ranked[0]) > self.functions(ranked[1]) else None

    def functions(self, code: str) -> int:
        return len(re.sub(r"[-0B]", "", self.codes[code]["function"]))

    def city(self, lat: float, lon: float) -> str | None:
        scored = []
        for code, (code_lat, code_lon) in self.placed.items():
            location = self.codes.get(code)
            if not location or not re.search("[14]", location["function"]) or AIRPORT.search(location["name"]):
                continue
            km = distance_km(lat, lon, code_lat, code_lon)
            if km <= CITY_KM:
                scored.append((km - 15 * ("1" in location["function"]) - 15 * ("4" in location["function"]), code))
        return min(scored)[1] if scored else None


def text(value) -> str | None:
    value = re.sub(r"\s+", " ", value or "").strip()
    return value or None


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("ntad_json", type=Path)
    parser.add_argument("release_zip", type=Path)
    args = parser.parse_args()
    for path, pins in ((args.ntad_json, NTAD_SNAPSHOTS), (args.release_zip, RELEASES)):
        digest = sha256(path)
        if digest not in pins:
            parser.error(f"{path} (SHA-256 {digest}) is not a reviewed input; add it after review")

    locator = Locator(us_codes(args.release_zip), positions())
    hubs = []
    for feature in sorted(json.loads(args.ntad_json.read_text())["features"], key=lambda f: f["attributes"]["OBJECTID"]):
        row = feature["attributes"]
        terminal, city, state = text(row.get("TERMINAL")) or "", text(row.get("CITY")) or "", text(row.get("STATE")) or ""
        lat, lon = round(float(row["LAT"]), 5), round(float(row["LON"]), 5)
        metro = re.match(r"^(.+?), ([A-Z]{2})(?: - .+)?$", terminal)
        code = ((locator.named(metro[1], metro[2], lat, lon, metro=True) if metro else None)
                or locator.named(city, state, lat, lon) or locator.city(lat, lon))
        hubs.append({"id": f"ntad-{row['OBJECTID']}", "name": terminal, "country": "US", "code": code,
                     "city": city or None, "state": state or None, "railroads": text(row.get("RAIL_CO")), "lon": lon, "lat": lat})

    OUTPUT.write_text("[\n" + ",\n".join("  " + json.dumps(hub, ensure_ascii=False) for hub in hubs) + "\n]\n", encoding="utf-8")
    unplaced = [hub["id"] for hub in hubs if not hub["code"]]
    print(f"{len(hubs)} rail hubs, {len({hub['code'] for hub in hubs if hub['code']})} codes, {len(unplaced)} without a code {unplaced}")


if __name__ == "__main__":
    main()
