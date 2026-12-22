#!/usr/bin/env python3
"""Build the shared RadarWay traffic sheet from TomTom Traffic Flow vector tiles.

Why a "sheet": every RadarWay client (the Valhalla traffic feed, the app) must NOT call TomTom
itself — the API key is per-project and the request quota is small. One poller (this script, run
from a timer on server1) fetches the TomTom vector flow tiles, decodes them into a compact
segment list and publishes ONE shared file (sheet.json.gz + manifest.json). All consumers read
that file. Requests are spread over the day by the plan's ``min_age_seconds`` + a daily budget.

Source endpoint (TomTom Traffic API v4, vector flow tiles, "relative" type = current speed /
free-flow speed, 0.0 .. 1.0):
    https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf?key=KEY
        &tags=[road_type,traffic_level,traffic_road_coverage,road_closure,road_category]

Usage
    python tomtom_sheet.py --key-file ~/.dsh/secrets/tomtom-api.txt --out ./out --once
    python tomtom_sheet.py --key-file ... --out /srv/traffic-sheet --loop

The API key is never logged and never written into the output directory.
"""
from __future__ import annotations

import argparse
import datetime as dt
import gzip
import io
import json
import math
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

HOSTS = ["api.tomtom.com", "a.api.tomtom.com", "b.api.tomtom.com", "c.api.tomtom.com", "d.api.tomtom.com"]
TAGS = "[road_type,traffic_level,traffic_road_coverage,road_closure,road_category]"
USER_AGENT = "RadarWay-traffic-sheet/1.0"
# Bump when decode_tile() output changes: cached decoded tiles are then refetched instead of
# being reused through a 304, because they were decoded with the previous geometry rules.
DECODER_VERSION = 3

# Metropolitan France (mainland). DOM extracts are separate layers if ever needed.
FRANCE_BBOX = (-5.5, 41.0, 10.0, 51.6)  # min_lon, min_lat, max_lon, max_lat

# Coarse France outlines (lon, lat). The France rectangle also covers southern England, Belgium,
# Germany, Switzerland, Italy and Spain: tiles outside the country are dropped so no request and
# no sheet segment is spent on roads the Valhalla extract does not contain.
P_FRANCE_MAINLAND = [
    (-4.8, 48.4), (-4.0, 48.75), (-1.9, 49.7), (0.2, 49.5), (1.6, 50.9), (2.6, 51.12),
    (4.2, 50.0), (5.6, 49.5), (7.6, 49.1), (8.2, 49.0), (7.6, 47.6), (7.0, 47.4),
    (6.9, 46.1), (7.0, 45.2), (6.9, 44.3), (7.6, 43.8), (5.3, 43.2), (3.0, 42.5),
    (1.7, 42.4), (0.7, 42.7), (-1.8, 43.3), (-1.5, 44.5), (-1.1, 45.6), (-2.2, 47.2),
    (-3.5, 47.7), (-4.8, 48.4),
]
P_CORSICA = [(8.4, 41.4), (9.62, 42.1), (9.5, 43.0), (8.6, 42.5), (8.4, 41.4)]
POLYGONS = {"france": [P_FRANCE_MAINLAND, P_CORSICA]}

DEFAULT_PLAN = {
    # TomTom freemium gives 50 000 tile requests/day (traffic vector tiles are tile requests;
    # only the non-tile APIs share the 2 500/day pool). Stay ~10 % under the tile allowance.
    "max_requests_per_day": 45000,
    # Minimum seconds between two sheet writes (the sheet is rebuilt from the decoded tiles).
    "compose_interval_seconds": 120,
    "layers": [
        {
            # Motorways / trunk / primary nationwide: the roads where traffic moves an ETA.
            "name": "france-z8",
            "zoom": 8,
            "bbox": list(FRANCE_BBOX),
            "polygons": "france",
            # Never re-fetch a tile that was fetched less than this ago (paces the daily budget).
            # 56 tiles x 144 fetches/day = 8 064 requests/day.
            "min_age_seconds": 600,
        },
        # Finer zoom for the region around the user's home area (Sens / Yonne, A6 & A19 corridor):
        # every road class. 36 tiles x 720 fetches/day = 25 920 requests/day.
        {
            "name": "yonne-z10",
            "zoom": 10,
            "bbox": [2.3, 47.7, 4.0, 48.7],
            "min_age_seconds": 120,
        },
    ],
}


# -- tile maths ---------------------------------------------------------------------------------
def lonlat_to_tile(lat: float, lon: float, zoom: int) -> tuple[int, int]:
    n = 2 ** zoom
    x = int((lon + 180.0) / 360.0 * n)
    lat_r = math.radians(lat)
    y = int((1.0 - math.asinh(math.tan(lat_r)) / math.pi) / 2.0 * n)
    return max(0, min(n - 1, x)), max(0, min(n - 1, y))


def tile_to_lonlat(x: int, y: int, zoom: int, px: float, py: float, extent: int = 4096) -> tuple[float, float]:
    """Convert tile-local coordinates (0..extent, origin top-left) to (lon, lat)."""
    n = 2 ** zoom
    lon = (x + px / extent) / n * 360.0 - 180.0
    my = math.pi * (1.0 - 2.0 * (y + py / extent) / n)
    lat = math.degrees(math.atan(math.sinh(my)))
    return lon, lat


def point_in_poly(lon: float, lat: float, poly) -> bool:
    inside = False
    n = len(poly)
    for i in range(n):
        x1, y1 = poly[i]
        x2, y2 = poly[(i + 1) % n]
        if ((y1 > lat) != (y2 > lat)) and (lon < (x2 - x1) * (lat - y1) / (y2 - y1) + x1):
            inside = not inside
    return inside


def tile_hits_polygons(x: int, y: int, zoom: int, polygons, min_share: float = 0.25) -> bool:
    """True when at least min_share of the tile (5x5 sample grid) lies inside the polygons."""
    need = max(1, int(min_share * 25 + 0.9999))
    hits = 0
    for i in range(5):
        for j in range(5):
            lon, lat = tile_to_lonlat(x, y, zoom, 400 + i * 820, 400 + j * 820)
            for poly in polygons:
                if point_in_poly(lon, lat, poly):
                    hits += 1
                    break
            if hits >= need:
                return True
    return False


def tiles_for_bbox(bbox, zoom: int, polygons=None) -> list[tuple[int, int]]:
    min_lon, min_lat, max_lon, max_lat = bbox
    x0, y0 = lonlat_to_tile(max_lat, min_lon, zoom)
    x1, y1 = lonlat_to_tile(min_lat, max_lon, zoom)
    out = []
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if polygons and not tile_hits_polygons(x, y, zoom, polygons):
                continue
            out.append((x, y))
    return out


# -- decode one pbf tile into segments ---------------------------------------------------------
def decode_tile(raw: bytes, zoom: int, tx: int, ty: int, polygons=None) -> list[dict]:
    import mapbox_vector_tile

    try:
        # y_coord_down: mapbox_vector_tile flips the y axis to "up" by default, which would
        # mirror every segment inside its tile. Keep the MVT convention (y grows downward).
        layers = mapbox_vector_tile.decode(raw, default_options={"y_coord_down": True})
    except Exception:
        return []
    layer = layers.get("Traffic flow") or (next(iter(layers.values())) if layers else None)
    if not layer:
        return []
    extent = layer.get("extent") or 4096
    out: list[dict] = []
    for feature in layer.get("features", []):
        props = feature.get("properties") or {}
        geom = feature.get("geometry") or {}
        gtype = geom.get("type")
        coords = geom.get("coordinates") or []
        lines = []
        if gtype == "LineString":
            lines = [coords]
        elif gtype == "MultiLineString":
            lines = coords
        for line in lines:
            pts = []
            for p in line:
                if not (isinstance(p, (list, tuple)) and len(p) >= 2):
                    continue
                lon, lat = tile_to_lonlat(tx, ty, zoom, p[0], p[1], extent)
                pts.append([round(lat, 5), round(lon, 5)])
            if len(pts) < 2:
                continue
            if polygons:
                mid = pts[len(pts) // 2]
                if not any(point_in_poly(mid[1], mid[0], poly) for poly in polygons):
                    continue  # foreign road in a border tile
            rel = props.get("traffic_level")
            try:
                rel = float(rel)
            except (TypeError, ValueError):
                rel = None
            out.append(
                {
                    "c": props.get("road_category") or props.get("road_type") or "",
                    "r": rel,
                    "v": props.get("traffic_road_coverage") or "",
                    "x": 1 if props.get("road_closure") else 0,
                    "p": pts,
                }
            )
    return out


# -- fetch --------------------------------------------------------------------------------------
class Fetcher:
    def __init__(self, key: str):
        self.key = key
        self.requests = 0

    def fetch(self, zoom: int, x: int, y: int, etag: str | None) -> tuple[int, bytes | None, str | None]:
        """Returns (http_status, body_or_None_when_304/error, new_etag)."""
        host = HOSTS[self.requests % len(HOSTS)]
        query = urllib.parse.urlencode({"key": self.key, "tags": TAGS}, safe="[]")
        url = f"https://{host}/traffic/map/4/tile/flow/relative/{zoom}/{x}/{y}.pbf?{query}"
        headers = {"User-Agent": USER_AGENT, "Accept-Encoding": "gzip"}
        if etag:
            headers["If-None-Match"] = etag
        req = urllib.request.Request(url, headers=headers)
        self.requests += 1
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                body = resp.read()
                if resp.headers.get("Content-Encoding") == "gzip":
                    body = gzip.decompress(body)
                return resp.status, body, resp.headers.get("ETag")
        except urllib.error.HTTPError as e:
            if e.code == 304:
                return 304, None, etag
            if e.code == 429:
                return 429, None, etag
            return e.code, None, etag
        except Exception:
            return 0, None, etag


def read_key(path: str) -> str:
    if os.path.exists(path):
        with open(path, encoding="utf-8") as fh:
            key = fh.read().strip()
            if key:
                return key
    env = os.environ.get("TOMTOM_API_KEY", "").strip()
    if env:
        return env
    raise SystemExit(f"no TomTom API key: {path} is empty/missing and TOMTOM_API_KEY is unset")


def load_json(path: str, default):
    try:
        with open(path, encoding="utf-8") as fh:
            return json.load(fh)
    except Exception:
        return default


def save_json_atomic(path: str, value) -> None:
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as fh:
        json.dump(value, fh, separators=(",", ":"))
    os.replace(tmp, path)


def compose_sheet(out_dir: str, layer_tiles: dict, sheet_path: str) -> None:
    """Write the shared sheet by concatenating the decoded tile arrays (no JSON parse)."""
    tmp = sheet_path + ".tmp"
    seen: set = set()
    with gzip.open(tmp, "wt", encoding="utf-8", compresslevel=6) as fh:
        fh.write('{"generated_at":%d,"segments":[' % int(time.time()))
        first = True
        for keys in layer_tiles.values():
            for (z, x, y) in keys:
                if (z, x, y) in seen:  # a tile covered by two layers is emitted once
                    continue
                seen.add((z, x, y))
                p = os.path.join(out_dir, "decoded", str(z), str(x), f"{y}.json")
                try:
                    with open(p, encoding="utf-8") as tf:
                        raw = tf.read().strip()
                except OSError:
                    continue
                body = raw[1:-1] if raw.startswith("[") and raw.endswith("]") else ""
                if not body:
                    continue
                if not first:
                    fh.write(",")
                first = False
                fh.write(body)
        fh.write("]}")
    os.replace(tmp, sheet_path)


def refresh(args: argparse.Namespace) -> int:
    plan = load_json(args.plan, DEFAULT_PLAN) if args.plan else DEFAULT_PLAN
    os.makedirs(args.out, exist_ok=True)
    state_path = os.path.join(args.out, "state.json")
    state = load_json(state_path, {})
    today = dt.datetime.now(dt.timezone.utc).date().isoformat()
    if state.get("date") != today:
        state = {"date": today, "used": 0, "tiles": state.get("tiles", {})}
    tiles_state: dict = state.setdefault("tiles", {})
    if state.get("decoder_version") != DECODER_VERSION:
        # Decoded tiles on disk came from an older decoder: drop the ETags so every tile is
        # re-downloaded (and re-decoded) instead of being answered with 304 Not Modified.
        for info in tiles_state.values():
            info.pop("etag", None)
        state["decoder_version"] = DECODER_VERSION
    budget = int(plan.get("max_requests_per_day", 45000))
    fetcher = Fetcher(read_key(args.key_file))

    # All candidate tiles across layers: (age, layer, z, x, y)
    now = time.time()
    candidates = []
    layer_tiles = {}
    layer_polys = {}
    for layer in plan["layers"]:
        z = int(layer["zoom"])
        bbox = layer.get("bbox", FRANCE_BBOX)
        polys = POLYGONS.get(layer["polygons"]) if layer.get("polygons") else None
        layer_polys[layer["name"]] = polys
        keys = [(z, x, y) for (x, y) in tiles_for_bbox(bbox, z, polys)]
        layer_tiles[layer["name"]] = keys
        min_age = float(layer.get("min_age_seconds", 3600))
        for k in keys:
            info = tiles_state.get(f"{z}/{k[1]}/{k[2]}", {})
            age = now - float(info.get("fetched_at", 0))
            if age >= min_age:
                candidates.append((age, layer["name"], k))
    candidates.sort(key=lambda c: -c[0])
    if args.max_requests:
        budget = min(budget, args.max_requests)

    fetched = failed = not_modified = 0
    for age, layer_name, (z, x, y) in candidates:
        if state.get("used", 0) >= budget:
            break
        if fetcher.requests >= budget:  # safety net (budget vs used mismatch)
            break
        key = f"{z}/{x}/{y}"
        info = tiles_state.get(key, {})
        status, body, etag = fetcher.fetch(z, x, y, info.get("etag"))
        state["used"] = int(state.get("used", 0)) + 1
        if status == 200 and body is not None:
            segs = decode_tile(body, z, x, y, layer_polys.get(layer_name))
            os.makedirs(os.path.join(args.out, "decoded", str(z), str(x)), exist_ok=True)
            save_json_atomic(os.path.join(args.out, "decoded", str(z), str(x), f"{y}.json"), segs)
            tiles_state[key] = {"fetched_at": time.time(), "etag": etag, "segments": len(segs)}
            fetched += 1
        elif status == 304:
            tiles_state[key] = {**info, "fetched_at": time.time()}
            not_modified += 1
        elif status == 429:
            failed += 1
            state["used"] = budget  # stop for today: quota exhausted / rate limited
            break
        else:
            failed += 1
        save_json_atomic(state_path, state)

    # Compose the shared sheet from every decoded tile on disk, at most every
    # compose_interval_seconds (the decoded tiles are the hot path; the sheet is the snapshot).
    sheet_path = os.path.join(args.out, "sheet.json.gz")
    compose_interval = float(plan.get("compose_interval_seconds", 120))
    wrote_sheet = False
    if fetched or not os.path.exists(sheet_path):
        if not os.path.exists(sheet_path) or now - float(state.get("sheet_built_at", 0)) >= compose_interval:
            compose_sheet(args.out, layer_tiles, sheet_path)
            state["sheet_built_at"] = time.time()
            wrote_sheet = True

    segments = 0
    seen: set = set()
    manifest_layers = {}
    for name, keys in layer_tiles.items():
        for (z, x, y) in keys:
            if (z, x, y) in seen:
                continue
            seen.add((z, x, y))
            segments += int(tiles_state.get(f"{z}/{x}/{y}", {}).get("segments", 0))
        fresh = sum(1 for (z, x, y) in keys if f"{z}/{x}/{y}" in tiles_state)
        manifest_layers[name] = {
            "zoom": keys[0][0] if keys else None,
            "tiles": len(keys),
            "tiles_fetched": fresh,
        }

    save_json_atomic(state_path, state)
    manifest = {
        "generated_at": int(time.time()),
        "iso_time": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
        "source": "tomtom-traffic-flow-relative",
        "attribution": "© TomTom",
        "segments": segments,
        "requests_used_today": state.get("used", 0),
        "requests_budget": budget,
        "updated_tiles": fetched,
        "not_modified_tiles": not_modified,
        "failed_tiles": failed,
        "layers": manifest_layers,
        "sheet_built_at": int(state.get("sheet_built_at", 0)),
        "sheet_written": wrote_sheet,
        "sheet_bytes": os.path.getsize(sheet_path) if os.path.exists(sheet_path) else 0,
    }
    save_json_atomic(os.path.join(args.out, "manifest.json"), manifest)
    print(json.dumps(manifest), flush=True)
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--key-file", default=os.path.expanduser("~/.dsh/secrets/tomtom-api.txt"))
    ap.add_argument("--out", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "out"))
    ap.add_argument("--plan", default=None, help="JSON plan file (default: built-in plan)")
    ap.add_argument("--max-requests", type=int, default=0, help="cap this run (default: plan budget)")
    ap.add_argument("--loop", action="store_true", help="keep refreshing forever (timer-less mode)")
    ap.add_argument("--sleep", type=int, default=60, help="seconds between refreshes with --loop")
    ap.add_argument("--once", action="store_true")
    args = ap.parse_args()
    if args.loop:
        while True:
            try:
                refresh(args)
            except Exception as exc:  # keep the loop alive
                print("refresh failed:", exc, file=sys.stderr, flush=True)
            time.sleep(args.sleep)
    return refresh(args)


if __name__ == "__main__":
    sys.exit(main())
