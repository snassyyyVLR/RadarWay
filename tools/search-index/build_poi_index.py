#!/usr/bin/env python3
"""Build the RadarWay on-device POI index (SQLite, schema v1) from an OSM extract.

Input: a Geofabrik France extract, ideally pre-filtered with ``osmium tags-filter`` (see
README.md); the raw extract works too, it is just much slower. Needs ``osmium``
(pip install osmium) and the standard library.

Usage:
    python build_poi_index.py --input france-poi.osm.pbf \
        --out build/radarway-poi-fr.db --data-date 2026-12-21

The category table (categories.json) is the single source of truth for what goes into the
index; it is kept in sync with nav/FrenchSynonyms.kt by the SearchCategoriesParityTest.
"""
from __future__ import annotations

import argparse
import datetime as _dt
import json
import os
import re
import sqlite3
import sys
import time
import unicodedata

try:
    import osmium
except ImportError:  # pragma: no cover - helpful message instead of a stack trace
    print("error: the 'osmium' Python package is required (pip install osmium)", file=sys.stderr)
    sys.exit(2)

HERE = os.path.dirname(os.path.abspath(__file__))
TAG_WHITELIST = (
    "name", "brand", "operator", "ref", "addr:housenumber", "addr:street", "addr:postcode",
    "addr:city", "opening_hours", "phone", "website", "wheelchair", "station",
    "fuel:diesel", "fuel:octane_95", "fuel:octane_98", "fuel:e10", "fuel:e85", "fuel:lpg",
    "fuel:adblue", "socket:type2", "socket:ccs", "socket:chademo", "socket:type2_combo",
)

_NON_ALNUM = re.compile(r"[^a-z0-9]+")
_LIGATURES = {"œ": "oe", "Œ": "OE", "æ": "ae", "Æ": "AE", "ß": "ss"}


def normalize(text: str) -> str:
    """Same folding as nav/SearchText.normalize: NFD strip marks, ligatures, [a-z0-9], spaces."""
    for src, dst in _LIGATURES.items():
        text = text.replace(src, dst)
    decomposed = unicodedata.normalize("NFD", text)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return _NON_ALNUM.sub(" ", stripped.lower()).strip()


def load_categories(path: str) -> list[dict]:
    with open(path, encoding="utf-8") as fh:
        cats = json.load(fh)
    # Accept both {"categories": [...]} and a bare list.
    return cats["categories"] if isinstance(cats, dict) else cats


def match_categories(tags, cats: list[dict]) -> list[str]:
    """Category ids whose OsmTag (key, values) filters match a feature's tags."""
    out: list[str] = []
    for cat in cats:
        for tag in cat["osm_tags"]:
            value = tags.get(tag["key"])
            if value is None:
                continue
            if not tag.get("values") or value in tag["values"]:
                out.append(cat["id"])
                break
    return out


def address_of(tags) -> str:
    street = " ".join(x for x in (tags.get("addr:housenumber"), tags.get("addr:street")) if x).strip()
    city = " ".join(x for x in (tags.get("addr:postcode"), tags.get("addr:city")) if x).strip()
    return ", ".join(x for x in (street, city) if x)


class _Writer:
    """Turns OSM objects into POI rows (shared by the fast and the fallback reader)."""

    def __init__(self, conn: sqlite3.Connection, categories: list[dict], category_rowid: dict[str, int]):
        self.conn = conn
        self.cur = conn.cursor()
        self.categories = categories
        self.category_rowid = category_rowid
        self.batch = 0
        self.total = 0

    def emit(self, otype: str, oid: int, lat: float, lon: float, tags) -> None:
        if lat != lat or lon != lon:
            return
        cat_ids = match_categories(tags, self.categories)
        if not cat_ids:
            return
        name = (tags.get("name") or "").strip()
        brand = (tags.get("brand") or "").strip()
        operator = (tags.get("operator") or "").strip()
        address = address_of(tags)
        text_norm = normalize(" ".join(x for x in (name, brand, operator, address) if x))
        kept = {k: tags[k] for k in TAG_WHITELIST if k in tags}
        tags_json = json.dumps(kept, ensure_ascii=False, separators=(",", ":"))
        self.cur.execute(
            "INSERT OR IGNORE INTO pois(osm_type, osm_id, name, name_norm, brand, operator,"
            " address, lat, lon, text_norm, tags) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            (otype, oid, name, normalize(name), brand, operator, address, lat, lon, text_norm, tags_json),
        )
        poi_id = self.cur.lastrowid
        if poi_id is None:
            return
        self.cur.executemany(
            "INSERT OR IGNORE INTO poi_categories(poi_id, category_id) VALUES (?,?)",
            [(poi_id, self.category_rowid[c]) for c in cat_ids],
        )
        self.batch += 1
        self.total += 1
        if self.batch >= 5000:
            self.conn.commit()
            self.batch = 0
            print(f"  {self.total} POIs…", flush=True)

    def flush(self) -> None:
        self.conn.commit()
        self.batch = 0


def category_keys(categories: list[dict]) -> list[str]:
    """Every OSM tag key the category table looks at (the C++ KeyFilter pre-selection)."""
    return sorted({t["key"] for c in categories for t in c["osm_tags"]})


def run_fast(path: str, writer: _Writer, categories: list[dict]) -> None:
    """pyosmium FileProcessor + C++ KeyFilter: only objects carrying a category key ever reach
    Python (~100x faster than a SimpleHandler that sees every node of the extract)."""
    keys = category_keys(categories)
    fp = osmium.FileProcessor(path).with_filter(osmium.filter.KeyFilter(*keys)).with_locations()
    for obj in fp:
        if obj.is_node():
            loc = obj.location
            if loc.valid():
                writer.emit("n", obj.id, loc.lat, loc.lon, obj.tags)
        elif obj.is_way():
            pts = [nd.location for nd in obj.nodes if nd.location.valid()]
            if not pts:
                continue
            lat = sum(p.lat for p in pts) / len(pts)
            lon = sum(p.lon for p in pts) / len(pts)
            writer.emit("w", obj.id, lat, lon, obj.tags)


class _Handler(osmium.SimpleHandler):
    """Fallback for pyosmium builds without osmium.FileProcessor/osmium.filter."""

    def __init__(self, writer: _Writer):
        super().__init__()
        self.writer = writer

    def node(self, n):  # noqa: N802 (osmium API name)
        self.writer.emit("n", n.id, n.location.lat, n.location.lon, n.tags)

    def way(self, w):  # noqa: N802
        pts = [nd.location for nd in w.nodes if nd.location.valid()]
        if not pts:
            return
        lat = sum(p.lat for p in pts) / len(pts)
        lon = sum(p.lon for p in pts) / len(pts)
        self.writer.emit("w", w.id, lat, lon, w.tags)

    def relation(self, r):  # noqa: N802
        # Area centroids need osmium.area / a second pass; the POI categories in the index are
        # almost all nodes or ways. Relations are skipped on purpose (documented in README.md).
        return


def run_objects(path: str, writer: _Writer, categories: list[dict]) -> None:
    """Reads [path] with the fast path when available, else with the SimpleHandler."""
    if hasattr(osmium, "FileProcessor") and hasattr(osmium, "filter"):
        run_fast(path, writer, categories)
        return
    handler = _Handler(writer)
    handler.apply_file(path, locations=True)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--input", required=True, help="OSM extract (.osm.pbf), filtered or raw")
    ap.add_argument("--categories", default=os.path.join(HERE, "categories.json"))
    ap.add_argument("--schema", default=os.path.join(HERE, "schema.sql"))
    ap.add_argument("--out", default="build/radarway-poi-fr.db")
    ap.add_argument("--data-date", default=None, help="Geofabrik extract date (YYYY-MM-DD)")
    ap.add_argument("--source", default="geofabrik france-latest.osm.pbf")
    ap.add_argument(
        "--tier",
        type=int,
        default=0,
        help="keep categories with categories.json tier <= N (1 = Tier A core, 2 = + dense Tier B; 0 = all)",
    )
    args = ap.parse_args()

    started = time.time()
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    if os.path.exists(args.out):
        os.remove(args.out)

    categories = load_categories(args.categories)
    if args.tier > 0:
        categories = [c for c in categories if int(c.get("tier", 1)) <= args.tier]
    conn = sqlite3.connect(args.out)
    conn.executescript(open(args.schema, encoding="utf-8").read())
    for i, cat in enumerate(categories, start=1):
        conn.execute(
            "INSERT INTO categories(id, code, label_fr) VALUES (?,?,?)",
            (i, cat["id"], cat.get("label_fr", cat["id"])),
        )
    category_rowid = {cat["id"]: i for i, cat in enumerate(categories, start=1)}
    conn.commit()

    handler = _Writer(conn, categories, category_rowid)
    print(f"reading {args.input} ({len(categories)} categories)…", flush=True)
    run_objects(args.input, handler, categories)
    handler.flush()

    data_date = args.data_date or _dt.date.today().isoformat()
    conn.executemany(
        "INSERT INTO meta(key, value) VALUES (?,?)",
        [
            ("schema_version", "1"),
            ("data_date", data_date),
            ("source", args.source),
            ("generator", "radarway-search-index 1.0"),
            ("tier", str(args.tier)),
            ("license", "ODbL-1.0 (c) OpenStreetMap contributors"),
        ],
    )
    conn.execute(
        "INSERT INTO meta(key, value) SELECT 'poi_count', CAST(COUNT(*) AS TEXT) FROM pois"
    )
    conn.commit()
    conn.executescript("ANALYZE; PRAGMA optimize; VACUUM;")
    conn.close()

    size_mb = os.path.getsize(args.out) / (1024 * 1024)
    print(f"done: {handler.total} POIs in {size_mb:.1f} MB, {time.time() - started:.0f} s -> {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
