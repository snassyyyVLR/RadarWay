#!/usr/bin/env python3
"""Build app/src/legal/assets/data/control-zones-fr.json.

Turns the official French radar list (radars-fixes-france.csv) into road-section
"zones de contrôle" along OpenStreetMap roads:

  1. one Overpass batch query per group of radars (ways within 350 m; ETVM section
     cameras 6 km so their 10 km section can follow the road),
  2. nearest way to the radar point (equirectangular projection, <= 40 m snap),
  3. polyline section of up to +/-1500 m (fixed cameras) or +/-5000 m (ETVM average-speed
     section cameras) walked along connected ways, never retraced (a closed loop ends the
     walk) and with at most EXTRAP_MAX_M of straight continuation when the road geometry
     stops (the walk covers what the fetched ways cover: ~1.7 km of road on average),
  4. zones overlapping on the same road corridor (<= 25 m join, <= 40 deg turn, direction
     preserved) merged into one continuous path; anything that would need a jump or a
     back-and-forth stays a zone of its own.

Stdlib only. Raw Overpass responses are cached under tools/zones/cache/<sha1(query)[:20]>.json
so a rerun resumes without re-querying.

Usage:
  python tools/zones/build_control_zones.py                 # full build + summary
  python tools/zones/build_control_zones.py --limit 30      # smoke test (writes cache/smoke-control-zones.json)
  python tools/zones/build_control_zones.py --verify        # sanity-check the existing asset
"""
from __future__ import annotations

import argparse
import csv
import gzip
import hashlib
import json
import math
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter, defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CSV_PATH = ROOT / "app" / "src" / "main" / "assets" / "data" / "radars-fixes-france.csv"
OUT_PATH = ROOT / "app" / "src" / "legal" / "assets" / "data" / "control-zones-fr.json"
CACHE_DIR = HERE / "cache"

ENDPOINTS = [
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
]
USER_AGENT = "RadarWay-zones-builder/1.0"
SOURCE = "OSM (ODbL) via Overpass + radars-fixes-france.csv"
HIGHWAY_RE = (
    "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential"
    "|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"
)
# Lower rank wins ties: motorway > trunk > primary > secondary > tertiary > unclassified > residential > *_link
CLASS_RANK = {
    "motorway": 0, "trunk": 1, "primary": 2, "secondary": 3, "tertiary": 4,
    "unclassified": 5, "residential": 6,
    "motorway_link": 7, "trunk_link": 7, "primary_link": 7, "secondary_link": 7, "tertiary_link": 7,
}

NEAR_M = 350.0
MAX_SNAP_M = 40.0
FIXED_HALF_M = 1500
SECTION_HALF_M = 5000
# Section (ETVM) cameras need a ~10 km zone. Continuation ways may only come from the same
# Overpass response, so their response is queried with a wider radius; 350 m only reaches ~1.5 km.
SECTION_NEAR_M = 6000.0
# Fixed-camera sections may also continue straight for a short distance when the fetched road
# geometry stops; keeping it short means the amber band stays on the road instead of cutting
# across fields for a kilometre.
EXTRAP_MAX_M = 300.0
MERGE_DIST_M = 150.0
MERGE_ANGLE_DEG = 35.0
MAX_TURN_DEG = 120.0
MAX_CHAIN_WAYS = 300
BACKOFF_S = (10, 30, 60)  # sleeps between the 4 attempts of one query
M_PER_DEG = math.pi / 180.0 * 6371008.8
SIZE_TARGET_BYTES = 6_000_000


# --------------------------------------------------------------------------- CSV

def clean(s: str) -> str:
    return s.replace("\ufeff", "").strip().strip('"').strip()


def load_radars(path: Path) -> list[dict]:
    raw = path.read_bytes()
    text = None
    for enc in ("utf-8-sig", "cp1252", "latin-1"):
        try:
            text = raw.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    if text is None:
        raise SystemExit(f"cannot decode {path}")
    radars: list[dict] = []
    seen: set[str] = set()
    reader = csv.reader(text.splitlines(), delimiter=";")
    next(reader, None)  # header
    for row in reader:
        if not row or len(row) < 6:
            continue
        if row[0].lstrip().startswith("\ufeff"):
            row[0] = row[0].replace("\ufeff", "")
        num = clean(row[0])
        kind = clean(row[1]).upper()
        lat_s = clean(row[4]).replace("+", "")
        lon_s = clean(row[5]).replace("+", "")
        try:
            lat = float(lat_s)
            lon = float(lon_s)
        except ValueError:
            continue
        if not (math.isfinite(lat) and math.isfinite(lon)):
            continue
        if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
            continue
        if not num or num in seen:
            continue
        seen.add(num)
        radars.append({
            "num": num,
            "kind": "section" if kind == "ETVM" else "fixed",
            "lat": round(lat, 7),
            "lon": round(lon, 7),
        })
    return radars


def num_key(num: str):
    return (0, int(num), "") if num.isdigit() else (1, 0, num)


# --------------------------------------------------------------------------- Overpass

def build_query(batch: list[dict], radius: float = NEAR_M) -> str:
    parts = [
        f'way(around:{int(radius)},{r["lat"]:.7f},{r["lon"]:.7f})["highway"~"{HIGHWAY_RE}"];'
        for r in batch
    ]
    return "[out:json][timeout:90];(" + "".join(parts) + ");out geom;"


def cache_key(query: str) -> str:
    return hashlib.sha1(query.encode("utf-8")).hexdigest()[:20]


class Fetcher:
    """Single-flight Overpass client with on-disk cache, endpoint fallback and 429/5xx backoff."""

    def __init__(self, cache_dir: Path, sleep_s: float = 1.5, force: bool = False):
        self.cache_dir = cache_dir
        self.sleep_s = sleep_s
        self.force = force
        self.last_request = 0.0
        self.requests = 0

    def _throttle(self) -> None:
        if self.last_request:
            wait = self.sleep_s - (time.monotonic() - self.last_request)
            if wait > 0:
                time.sleep(wait)

    def _request(self, endpoint: str, query: str) -> dict:
        self._throttle()
        self.last_request = time.monotonic()
        self.requests += 1
        body = urllib.parse.urlencode({"data": query}).encode("utf-8")
        req = urllib.request.Request(
            endpoint,
            data=body,
            method="POST",
            headers={
                "User-Agent": USER_AGENT,
                "Content-Type": "application/x-www-form-urlencoded",
                "Accept": "application/json",
            },
        )
        with urllib.request.urlopen(req, timeout=150) as resp:
            raw = resp.read()
            if (resp.headers.get("Content-Encoding") or "").lower() == "gzip":
                raw = gzip.decompress(raw)
        doc = json.loads(raw.decode("utf-8"))
        if not isinstance(doc, dict) or not isinstance(doc.get("elements"), list):
            raise ValueError("response has no elements list")
        if doc.get("remark"):
            raise ValueError(f"overpass remark: {str(doc['remark'])[:160]}")
        return doc, raw

    def get(self, query: str) -> tuple[dict, bool]:
        path = self.cache_dir / f"{cache_key(query)}.json"
        if not self.force and path.exists():
            try:
                doc = json.loads(path.read_text(encoding="utf-8"))
                if isinstance(doc, dict) and isinstance(doc.get("elements"), list) and not doc.get("remark"):
                    return doc, True
            except (OSError, ValueError):
                pass  # corrupt cache entry -> refetch
        last_err = "no attempt"
        for attempt in range(4):
            for endpoint in ENDPOINTS:
                try:
                    doc, raw = self._request(endpoint, query)
                    self.cache_dir.mkdir(parents=True, exist_ok=True)
                    tmp = path.with_suffix(".json.tmp")
                    tmp.write_bytes(raw)
                    tmp.replace(path)
                    return doc, False
                except urllib.error.HTTPError as e:
                    last_err = f"{endpoint}: HTTP {e.code}"
                    if e.code == 400:
                        detail = ""
                        try:
                            detail = e.read()[:300].decode("utf-8", "replace")
                        except Exception:
                            pass
                        raise RuntimeError(f"Overpass rejected query (HTTP 400) {detail}") from None
                except (urllib.error.URLError, TimeoutError, OSError, ValueError) as e:
                    last_err = f"{endpoint}: {e}"
            print(f"  query attempt {attempt + 1}/4 failed: {last_err}", flush=True)
            if attempt < 3:
                time.sleep(BACKOFF_S[attempt])
        raise RuntimeError(last_err)


def fetch_batch(fetcher: Fetcher, batch: list[dict], stats: dict,
                radius: float = NEAR_M) -> list[tuple[dict, dict | None]]:
    query = build_query(batch, radius)
    try:
        doc, cached = fetcher.get(query)
        stats["queries"] += 1
        if cached:
            stats["cache_hits"] += 1
        return [(r, doc) for r in batch]
    except RuntimeError as e:
        if len(batch) <= 1:
            print(f"  ! radar {batch[0]['num']}: Overpass failed, skipped: {e}", flush=True)
            stats["query_failures"] += 1
            return [(batch[0], None)]
        mid = len(batch) // 2
        print(f"  ! batch of {len(batch)} failed ({e}); splitting", flush=True)
        return (fetch_batch(fetcher, batch[:mid], stats, radius)
                + fetch_batch(fetcher, batch[mid:], stats, radius))


# --------------------------------------------------------------------------- geometry

class Frame:
    """Equirectangular local metric frame around (lat0, lon0)."""

    __slots__ = ("lat0", "lon0", "kx", "ky")

    def __init__(self, lat0: float, lon0: float):
        self.lat0 = lat0
        self.lon0 = lon0
        self.ky = M_PER_DEG
        self.kx = M_PER_DEG * max(0.02, math.cos(math.radians(lat0)))

    def xy(self, lat: float, lon: float) -> tuple[float, float]:
        return ((lon - self.lon0) * self.kx, (lat - self.lat0) * self.ky)

    def ll(self, x: float, y: float) -> tuple[float, float]:
        return (self.lat0 + y / self.ky, self.lon0 + x / self.kx)


class Way:
    __slots__ = ("idx", "id", "hw", "ref", "name", "nodes", "xy",
                 "lat_min", "lat_max", "lon_min", "lon_max")


def parse_ways(doc: dict) -> list[Way]:
    ways: list[Way] = []
    for el in doc.get("elements", []):
        if el.get("type") != "way":
            continue
        tags = el.get("tags") or {}
        hw = tags.get("highway")
        if hw not in CLASS_RANK:
            continue
        geom = el.get("geometry") or []
        nodes: list[tuple[float, float]] = []
        ok = True
        for g in geom:
            try:
                nodes.append((float(g["lat"]), float(g["lon"])))
            except (KeyError, TypeError, ValueError):
                ok = False
                break
        if not ok or len(nodes) < 2:
            continue
        w = Way()
        w.idx = len(ways)
        try:
            w.id = int(el.get("id", 0))
        except (TypeError, ValueError):
            w.id = 0
        w.hw = hw
        w.ref = str(tags.get("ref") or "").strip()
        w.name = str(tags.get("name") or "").strip()
        w.nodes = nodes
        w.xy = None
        lats = [p[0] for p in nodes]
        lons = [p[1] for p in nodes]
        w.lat_min, w.lat_max = min(lats), max(lats)
        w.lon_min, w.lon_max = min(lons), max(lons)
        ways.append(w)
    return ways


def build_end_index(ways: list[Way]) -> dict[tuple[int, int], list[tuple[int, int]]]:
    idx: dict[tuple[int, int], list[tuple[int, int]]] = defaultdict(list)
    for w in ways:
        idx[(round(w.nodes[0][0] * 1e6), round(w.nodes[0][1] * 1e6))].append((w.idx, 0))
        idx[(round(w.nodes[-1][0] * 1e6), round(w.nodes[-1][1] * 1e6))].append((w.idx, 1))
    return idx


def endpoints_at(end_index, ways: list[Way], p: tuple[float, float]) -> list[tuple[int, int]]:
    q0 = round(p[0] * 1e6)
    q1 = round(p[1] * 1e6)
    out: list[tuple[int, int]] = []
    for d0 in (-1, 0, 1):
        for d1 in (-1, 0, 1):
            lst = end_index.get((q0 + d0, q1 + d1))
            if not lst:
                continue
            for wi, end in lst:
                w = ways[wi]
                q = w.nodes[0] if end == 0 else w.nodes[-1]
                if abs(q[0] - p[0]) <= 1.0001e-6 and abs(q[1] - p[1]) <= 1.0001e-6:
                    out.append((wi, end))
    return list(dict.fromkeys(out))


def way_xy(w: Way, frame: Frame) -> list[tuple[float, float]]:
    if w.xy is None:
        w.xy = [frame.xy(p[0], p[1]) for p in w.nodes]
    return w.xy


def project_xy(px: float, py: float, pts: list[tuple[float, float]]):
    """Closest point on polyline: returns (d2, seg_index, t) or None for degenerate polyline."""
    best_d2 = None
    best_k = 0
    best_t = 0.0
    for k in range(len(pts) - 1):
        ax, ay = pts[k]
        bx, by = pts[k + 1]
        dx = bx - ax
        dy = by - ay
        l2 = dx * dx + dy * dy
        if l2 <= 1e-12:
            continue
        t = ((px - ax) * dx + (py - ay) * dy) / l2
        if t < 0.0:
            t = 0.0
        elif t > 1.0:
            t = 1.0
        qx = ax + t * dx
        qy = ay + t * dy
        d2 = (px - qx) ** 2 + (py - qy) ** 2
        if best_d2 is None or d2 < best_d2:
            best_d2 = d2
            best_k = k
            best_t = t
    if best_d2 is None:
        return None
    return best_d2, best_k, best_t


def choose_way(radar: dict, ways: list[Way], frame: Frame):
    lat, lon = radar["lat"], radar["lon"]
    mlat = (MAX_SNAP_M + 2.0) / frame.ky
    mlon = (MAX_SNAP_M + 2.0) / frame.kx
    best = None  # (dist, rank, way_id, way, seg_k, t)
    for w in ways:
        if (w.lat_max < lat - mlat or w.lat_min > lat + mlat
                or w.lon_max < lon - mlon or w.lon_min > lon + mlon):
            continue
        res = project_xy(0.0, 0.0, way_xy(w, frame))
        if res is None:
            continue
        d = math.sqrt(res[0])
        if d > MAX_SNAP_M:
            continue
        rank = CLASS_RANK[w.hw]
        if best is None:
            best = (d, rank, w.id, w, res[1], res[2])
            continue
        bd, br, bid = best[0], best[1], best[2]
        if d < bd - 0.05 or (d <= bd + 0.05 and (rank < br or (rank == br and w.id < bid))):
            best = (d, rank, w.id, w, res[1], res[2])
    if best is None:
        return None
    return best[3], best[4], best[5], best[0]


def walk_side(is_section: bool, way: Way, k: int, t: float, direction: int, half: float,
              ways: list[Way], end_index, frame: Frame, seen_vertices: set | None = None):
    """Walk from the projection point along the road network in one direction.

    Returns (points[start=projection ... end], chain_ended_before_half). The walk never
    retraces itself: reaching a vertex already on the path (a roundabout or any closed loop
    road) ends it there — and ends it without the straight-line extrapolation, so the section
    never jumps off the road it followed. [seen_vertices] is shared by both sides of one zone so
    the second side stops where the first one already drew the road.
    """
    allow_extrap = not is_section
    a = way.nodes[k]
    b = way.nodes[k + 1]
    proj_ll = (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
    pts: list[tuple[float, float]] = [proj_ll]
    acc = 0.0
    visited = {way.idx}
    if seen_vertices is None:
        seen_vertices = set()
    seen_vertices.add((round(proj_ll[0] * 1e5), round(proj_ll[1] * 1e5)))
    cur = way
    seq = cur.nodes[k + 1:] if direction > 0 else cur.nodes[:k + 1][::-1]
    steps = 0
    while True:
        for p in seq:
            prev = pts[-1]
            px, py = frame.xy(prev[0], prev[1])
            qx, qy = frame.xy(p[0], p[1])
            d = math.hypot(qx - px, qy - py)
            if d < 1e-9:
                continue
            pkey = (round(p[0] * 1e5), round(p[1] * 1e5))
            if pkey in seen_vertices:
                # Closed loop (roundabout, ring road): stop; never retrace, never extrapolate.
                return pts, True
            if acc + d >= half:
                if acc + d > half:
                    f = (half - acc) / d
                    pts.append((prev[0] + (p[0] - prev[0]) * f, prev[1] + (p[1] - prev[1]) * f))
                else:
                    pts.append(p)
                return pts, False
            pts.append(p)
            seen_vertices.add(pkey)
            acc += d
        # Reached the far end of the current way: look for a continuation.
        end_pt = pts[-1]
        inc = None
        if len(pts) >= 2:
            ax, ay = frame.xy(pts[-2][0], pts[-2][1])
            bx, by = frame.xy(end_pt[0], end_pt[1])
            vx, vy = bx - ax, by - ay
            n = math.hypot(vx, vy)
            if n > 1e-9:
                inc = (vx / n, vy / n)
        if inc is None:
            q0, q1 = (cur.nodes[-2], cur.nodes[-1]) if direction > 0 else (cur.nodes[1], cur.nodes[0])
            ax, ay = frame.xy(q0[0], q0[1])
            bx, by = frame.xy(q1[0], q1[1])
            vx, vy = bx - ax, by - ay
            n = math.hypot(vx, vy)
            inc = (vx / n, vy / n) if n > 1e-9 else None
        cand = []
        if inc is not None and steps < MAX_CHAIN_WAYS:
            for wi, end in endpoints_at(end_index, ways, end_pt):
                if wi in visited:
                    continue
                cw = ways[wi]
                if end == 0:
                    nxt = cw.nodes[1]
                    order = cw.nodes[1:]
                else:
                    nxt = cw.nodes[-2]
                    order = cw.nodes[:-1][::-1]
                ax, ay = frame.xy(end_pt[0], end_pt[1])
                bx, by = frame.xy(nxt[0], nxt[1])
                vx, vy = bx - ax, by - ay
                n = math.hypot(vx, vy)
                if n <= 1e-9:
                    continue
                out = (vx / n, vy / n)
                cosang = inc[0] * out[0] + inc[1] * out[1]
                cosang = 1.0 if cosang > 1.0 else -1.0 if cosang < -1.0 else cosang
                ang = math.degrees(math.acos(cosang))
                if ang > MAX_TURN_DEG + 1e-9:
                    continue
                cand.append((ang, CLASS_RANK[cw.hw], cw.id, cw, order))
        chosen = None
        if cand:
            ref, name, hw = cur.ref, cur.name, cur.hw
            tiers = []
            if ref:
                tiers.append([c for c in cand if c[3].ref == ref])
            if name:
                tiers.append([c for c in cand if c[3].name == name])
            tiers.append([c for c in cand if c[3].hw == hw])
            for tier in tiers:
                if tier:
                    chosen = min(tier, key=lambda c: (c[0], c[1], c[2]))
                    break
        if chosen is None:
            if allow_extrap and inc is not None:
                rem = half - acc
                if rem > 1e-6:
                    ext = min(rem, EXTRAP_MAX_M)
                    ex, ey = frame.xy(end_pt[0], end_pt[1])
                    pts.append(frame.ll(ex + inc[0] * ext, ey + inc[1] * ext))
            return pts, True
        _, _, _, cw, order = chosen
        visited.add(cw.idx)
        cur = cw
        seq = order
        steps += 1


def polyline_len_m(pts) -> float:
    if len(pts) < 2:
        return 0.0
    frame = Frame(pts[0][0], pts[0][1])
    total = 0.0
    px, py = frame.xy(pts[0][0], pts[0][1])
    for p in pts[1:]:
        qx, qy = frame.xy(p[0], p[1])
        total += math.hypot(qx - px, qy - py)
        px, py = qx, qy
    return total


def build_zone(radar: dict, ways: list[Way], end_index) -> dict | None:
    if not ways:
        return None
    frame = Frame(radar["lat"], radar["lon"])
    for w in ways:
        w.xy = None
    chosen = choose_way(radar, ways, frame)
    if chosen is None:
        return None
    way, k, t, dist = chosen
    is_section = radar["kind"] == "section"
    half = SECTION_HALF_M if is_section else FIXED_HALF_M
    seen_vertices: set = set()
    left_pts, left_end = walk_side(is_section, way, k, t, -1, float(half), ways, end_index, frame, seen_vertices)
    right_pts, right_end = walk_side(is_section, way, k, t, +1, float(half), ways, end_index, frame, seen_vertices)
    poly = list(reversed(left_pts)) + right_pts[1:]
    rounded: list[tuple[float, float]] = []
    for la, lo in poly:
        q = (round(la, 5) + 0.0, round(lo, 5) + 0.0)
        if not rounded or rounded[-1] != q:
            rounded.append(q)
    if len(rounded) < 2:
        return None
    return {
        "num": radar["num"],
        "kind": radar["kind"],
        "half_m": half,
        "lat": radar["lat"],
        "lon": radar["lon"],
        "pts": rounded,
        "len": polyline_len_m(rounded),
        "snap_m": dist,
        "extended": bool(left_end or right_end),
    }


# --------------------------------------------------------------------------- merging

def axis_angle(pts) -> float | None:
    lat0 = (pts[0][0] + pts[-1][0]) * 0.5
    kx = max(0.02, math.cos(math.radians(lat0)))
    dx = (pts[-1][1] - pts[0][1]) * kx
    dy = pts[-1][0] - pts[0][0]
    if abs(dx) < 1e-12 and abs(dy) < 1e-12:
        return None
    return math.degrees(math.atan2(dx, dy)) % 180.0


def angle_diff(a: float, b: float) -> float:
    d = abs(a - b) % 180.0
    return min(d, 180.0 - d)


def pt_seg_dist2(px, py, ax, ay, bx, by):
    dx = bx - ax
    dy = by - ay
    l2 = dx * dx + dy * dy
    if l2 <= 1e-12:
        return (px - ax) ** 2 + (py - ay) ** 2
    t = ((px - ax) * dx + (py - ay) * dy) / l2
    t = 0.0 if t < 0.0 else 1.0 if t > 1.0 else t
    qx = ax + t * dx
    qy = ay + t * dy
    return (px - qx) ** 2 + (py - qy) ** 2


def seg_seg_dist2(p1, p2, q1, q2):
    # Proper intersection -> 0
    def cross(ax, ay, bx, by, cx, cy):
        return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
    d1 = cross(q1[0], q1[1], q2[0], q2[1], p1[0], p1[1])
    d2 = cross(q1[0], q1[1], q2[0], q2[1], p2[0], p2[1])
    d3 = cross(p1[0], p1[1], p2[0], p2[1], q1[0], q1[1])
    d4 = cross(p1[0], p1[1], p2[0], p2[1], q2[0], q2[1])
    if ((d1 > 0 and d2 < 0) or (d1 < 0 and d2 > 0)) and ((d3 > 0 and d4 < 0) or (d3 < 0 and d4 > 0)):
        return 0.0
    return min(
        pt_seg_dist2(p1[0], p1[1], q1[0], q1[1], q2[0], q2[1]),
        pt_seg_dist2(p2[0], p2[1], q1[0], q1[1], q2[0], q2[1]),
        pt_seg_dist2(q1[0], q1[1], p1[0], p1[1], p2[0], p2[1]),
        pt_seg_dist2(q2[0], q2[1], p1[0], p1[1], p2[0], p2[1]),
    )


def polylines_near(a_pts, b_pts, limit: float) -> bool:
    lat0 = sum(p[0] for p in a_pts) / len(a_pts)
    lon0 = sum(p[1] for p in a_pts) / len(a_pts)
    frame = Frame(lat0, lon0)
    A = [frame.xy(p[0], p[1]) for p in a_pts]
    B = [frame.xy(p[0], p[1]) for p in b_pts]
    bx0 = min(p[0] for p in B)
    bx1 = max(p[0] for p in B)
    by0 = min(p[1] for p in B)
    by1 = max(p[1] for p in B)
    lim = limit
    lim2 = lim * lim
    bb = []
    for j in range(len(B) - 1):
        q1, q2 = B[j], B[j + 1]
        bb.append((min(q1[0], q2[0]), max(q1[0], q2[0]), min(q1[1], q2[1]), max(q1[1], q2[1])))
    for i in range(len(A) - 1):
        p1, p2 = A[i], A[i + 1]
        sx0 = min(p1[0], p2[0])
        sx1 = max(p1[0], p2[0])
        sy0 = min(p1[1], p2[1])
        sy1 = max(p1[1], p2[1])
        if sx0 > bx1 + lim or sx1 < bx0 - lim or sy0 > by1 + lim or sy1 < by0 - lim:
            continue
        for j in range(len(B) - 1):
            qx0, qx1, qy0, qy1 = bb[j]
            if sx0 > qx1 + lim or sx1 < qx0 - lim or sy0 > qy1 + lim or sy1 < qy0 - lim:
                continue
            if seg_seg_dist2(p1, p2, B[j], B[j + 1]) <= lim2:
                return True
    return False


def find_merge_pairs(zones: list[dict]) -> list[tuple[int, int]]:
    """Pairs (i, j) of zones on the same axis, <=150 m apart."""
    cell = 0.004
    grid: dict[tuple[int, int], list[int]] = defaultdict(list)
    for zi, z in enumerate(zones):
        pts = z["pts"]
        los = [p[1] for p in pts]
        las = [p[0] for p in pts]
        lat_c = (min(las) + max(las)) * 0.5
        dlat = MERGE_DIST_M / 111320.0 + 1e-4
        dlon = MERGE_DIST_M / (111320.0 * max(0.05, math.cos(math.radians(lat_c)))) + 1e-4
        y0 = math.floor((min(las) - dlat) / cell)
        y1 = math.floor((max(las) + dlat) / cell)
        x0 = math.floor((min(los) - dlon) / cell)
        x1 = math.floor((max(los) + dlon) / cell)
        for cy in range(y0, y1 + 1):
            for cx in range(x0, x1 + 1):
                grid[(cy, cx)].append(zi)
    pairs: set[tuple[int, int]] = set()
    for cell_zones in grid.values():
        if len(cell_zones) < 2:
            continue
        zs = sorted(set(cell_zones))
        for a in range(len(zs)):
            za = zs[a]
            for b in range(a + 1, len(zs)):
                pairs.add((za, zs[b]))
    angle_ok: dict[int, float | None] = {zi: axis_angle(z["pts"]) for zi, z in enumerate(zones)}
    out: list[tuple[int, int]] = []
    for i, j in sorted(pairs):
        ai = angle_ok[i]
        aj = angle_ok[j]
        if ai is None or aj is None:
            continue
        if angle_diff(ai, aj) > MERGE_ANGLE_DEG:
            continue
        if polylines_near(zones[i]["pts"], zones[j]["pts"], MERGE_DIST_M):
            out.append((i, j))
    return out


def haversine_m(a, b) -> float:
    lat1, lon1 = math.radians(a[0]), math.radians(a[1])
    lat2, lon2 = math.radians(b[0]), math.radians(b[1])
    dlat = lat2 - lat1
    dlon = lon2 - lon1
    h = math.sin(dlat / 2.0) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2.0) ** 2
    return 2.0 * 6371008.8 * math.asin(min(1.0, math.sqrt(h)))


JOIN_M = 25.0              # a continuation must touch the current corridor end this closely
EXTEND_MIN_M = 30.0         # a continuation must advance at least this far beyond the current end
COVERED_RADAR_M = 60.0      # member whose radar already lies on the corridor -> duplicate, absorbed
MAX_JOIN_TURN_DEG = 40.0    # direction change accepted when continuing a corridor
RADAR_ON_ZONE_M = 200.0     # a radar counts as covered when within this distance of the zone
MAX_GAP_M = 2000.0          # longest straight stretch accepted between two vertices of a section


def project_to_polyline(fr: Frame, lat: float, lon: float, pts):
    """(distance m, segment index, t) of the closest point on the polyline, or None."""
    px, py = fr.xy(lat, lon)
    best = None
    for k in range(len(pts) - 1):
        ax, ay = fr.xy(pts[k][0], pts[k][1])
        bx, by = fr.xy(pts[k + 1][0], pts[k + 1][1])
        dx = bx - ax
        dy = by - ay
        l2 = dx * dx + dy * dy
        if l2 <= 1e-12:
            t = 0.0
        else:
            t = ((px - ax) * dx + (py - ay) * dy) / l2
            t = 0.0 if t < 0.0 else 1.0 if t > 1.0 else t
        qx = ax + t * dx
        qy = ay + t * dy
        d2 = (px - qx) ** 2 + (py - qy) ** 2
        if best is None or d2 < best[0]:
            best = (d2, k, t)
    if best is None:
        return None
    return math.sqrt(best[0]), best[1], best[2]


def _dedupe_path(pts):
    out = []
    for p in pts:
        if not out or out[-1] != p:
            out.append(p)
    return out


def _apply_tail(path, tail, at_end: bool):
    """Path with the continuation [tail] (tail[0] = join point, outward) added at one end."""
    if at_end:
        return path + (tail[1:] if tail[0] == path[-1] else tail)
    ext = list(reversed(tail))
    if ext[-1] == path[0]:
        return ext[:-1] + path
    return ext + path


def _best_extension(path, remaining, at_end: bool):
    """Best (member, tail) continuing [path] at one end, or None.

    Only a member that touches the current end (<= JOIN_M), leaves it in the same direction
    (<= MAX_JOIN_TURN_DEG) and advances beyond it (>= EXTEND_MIN_M) qualifies, and its radar has
    to stay on the resulting corridor (<= RADAR_ON_ZONE_M): the union is a continuous road walk,
    never a straight jump and never a back-and-forth spur.
    """
    if len(path) < 2:
        return None
    anchor = path[-1] if at_end else path[0]
    ref = path[-2] if at_end else path[1]
    fr = Frame(anchor[0], anchor[1])
    ax, ay = fr.xy(anchor[0], anchor[1])
    rx, ry = fr.xy(ref[0], ref[1])
    dx, dy = ax - rx, ay - ry
    n = math.hypot(dx, dy)
    if n <= 1e-9:
        return None
    dx /= n
    dy /= n
    min_cos = math.cos(math.radians(MAX_JOIN_TURN_DEG))
    best = None  # ((advance, -join), member, tail)
    for m in remaining:
        pts = m["pts"]
        res = project_to_polyline(fr, anchor[0], anchor[1], pts)
        if res is None:
            continue
        join, k, t = res
        if join > JOIN_M:
            continue
        a, b = pts[k], pts[k + 1]
        proj = (round(a[0] + (b[0] - a[0]) * t, 5) + 0.0, round(a[1] + (b[1] - a[1]) * t, 5) + 0.0)
        for tail in ([proj] + list(pts[k + 1:]), [proj] + list(reversed(pts[:k + 1]))):
            j = 1
            while j < len(tail) and tail[j] == tail[0]:
                j += 1
            if j >= len(tail):
                continue
            advance = max((fr.xy(p[0], p[1])[0] - ax) * dx + (fr.xy(p[0], p[1])[1] - ay) * dy
                          for p in tail)
            if advance < EXTEND_MIN_M:
                continue
            nx, ny = fr.xy(tail[j][0], tail[j][1])
            px, py = fr.xy(tail[0][0], tail[0][1])
            seg = math.hypot(nx - px, ny - py)
            if seg <= 1e-9:
                continue
            cosang = ((nx - px) * dx + (ny - py) * dy) / seg
            if cosang < min_cos:
                continue
            cand = _apply_tail(path, tail, at_end)
            if dist_radar_to_polyline(m["lat"], m["lon"], cand)[0] > RADAR_ON_ZONE_M:
                continue
            score = (advance, -join)
            if best is None or score > best[0]:
                best = (score, m, tail)
    return (best[1], best[2]) if best else None


def corridor_path(pending: list[dict]) -> tuple[list[tuple[float, float]], list[dict]]:
    """Grows one continuous road-corridor path out of the longest pending member section.

    Members are attached only at the two ends of the path, by the rules of [_best_extension];
    a member whose radar already lies on the path (a section that overlaps a covered stretch) is
    absorbed as a duplicate. Everything else stays pending for the next path. Every used member
    keeps its radar within RADAR_ON_ZONE_M of the returned path.
    """
    seed = max(pending, key=lambda z: (polyline_len_m(z["pts"]), num_key(z["num"])))
    path = _dedupe_path(list(seed["pts"]))
    used = [seed]
    remaining = [m for m in pending if m is not seed]
    while True:
        progressed = False
        for at_end in (True, False):
            while True:
                ext = _best_extension(path, remaining, at_end)
                if ext is None:
                    break
                member, tail = ext
                path = _dedupe_path(_apply_tail(path, tail, at_end))
                used.append(member)
                remaining.remove(member)
                progressed = True
        for m in list(remaining):
            if dist_radar_to_polyline(m["lat"], m["lon"], path)[0] <= COVERED_RADAR_M:
                used.append(m)
                remaining.remove(m)
                progressed = True
        if not progressed:
            break
    return path, used


def make_zone(members: list[dict], path=None) -> dict:
    ms = sorted(members, key=lambda z: num_key(z["num"]))
    kind = "section" if any(z["kind"] == "section" for z in ms) else "fixed"
    half = SECTION_HALF_M if kind == "section" else FIXED_HALF_M
    if path is not None:
        pts = path
    elif len(ms) == 1:
        pts = ms[0]["pts"]
    else:
        pts = _dedupe_path([pt for z in ms for pt in z["pts"]])
    return {
        "num": ms[0]["num"],
        "id": "zone:" + ms[0]["num"],
        "ids": ["zone:" + z["num"] for z in ms],
        "kind": kind,
        "half_m": half,
        "pts": pts,
        "len": polyline_len_m(pts),
    }


def merge_zones(zones: list[dict]) -> tuple[list[dict], int, int]:
    n = len(zones)
    parent = list(range(n))

    def find(x: int) -> int:
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    pairs = find_merge_pairs(zones)
    for i, j in pairs:
        ri, rj = find(i), find(j)
        if ri != rj:
            parent[rj] = ri
    groups: dict[int, list[int]] = defaultdict(list)
    for i in range(n):
        groups[find(i)].append(i)
    out: list[dict] = []
    merged_groups = 0
    merged_radars = 0
    for idxs in groups.values():
        members = [zones[i] for i in idxs]
        if len(members) == 1:
            out.append(make_zone(members))
            continue
        merged_groups += 1
        merged_radars += len(members)
        pending = list(members)
        while pending:
            path, used = corridor_path(pending)
            out.append(make_zone(used, path))
            used_ids = {id(m) for m in used}
            pending = [m for m in pending if id(m) not in used_ids]
    out.sort(key=lambda z: num_key(z["num"]))
    return out, merged_groups, merged_radars


# --------------------------------------------------------------------------- output

def build_doc(zones: list[dict], generated: str) -> dict:
    return {
        "version": 1,
        "generated": generated,
        "source": SOURCE,
        "zones": [
            {
                "id": z["id"],
                "ids": z["ids"],
                "kind": z["kind"],
                "half_m": z["half_m"],
                "pts": [[p[0], p[1]] for p in z["pts"]],
            }
            for z in zones
        ],
    }


def serialize(doc: dict) -> bytes:
    return json.dumps(doc, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def shrink_to_fit(zones: list[dict], generated: str, target: int = SIZE_TARGET_BYTES):
    dropped = 0
    doc = build_doc(zones, generated)
    raw = serialize(doc)
    while len(raw) > target:
        changed = False
        for z in zones:
            pts = z["pts"]
            if len(pts) <= 6:
                continue
            new = list(pts[::2])
            if new[-1] != pts[-1]:
                new.append(pts[-1])
            if len(new) >= 2 and len(new) < len(pts):
                dropped += len(pts) - len(new)
                z["pts"] = new
                z["len"] = polyline_len_m(new)
                changed = True
        if not changed:
            break
        doc = build_doc(zones, generated)
        raw = serialize(doc)
    return doc, raw, dropped


# --------------------------------------------------------------------------- verify

def dist_radar_to_polyline(lat: float, lon: float, pts):
    """Returns (min distance to polyline segments, min distance to vertices), metres."""
    frame = Frame(lat, lon)
    P = [frame.xy(p[0], p[1]) for p in pts]
    vbest = min(math.hypot(x, y) for x, y in P)
    if len(P) < 2:
        return vbest, vbest
    best = float("inf")
    for i in range(len(P) - 1):
        ax, ay = P[i]
        bx, by = P[i + 1]
        d2 = pt_seg_dist2(0.0, 0.0, ax, ay, bx, by)
        if d2 < best:
            best = d2
    return math.sqrt(best), vbest


def verify(out_path: Path, radars: list[dict]) -> int:
    errors: list[str] = []
    if not out_path.exists():
        print(f"VERIFY FAIL: {out_path} does not exist")
        return 1
    raw = out_path.read_bytes()
    try:
        doc = json.loads(raw.decode("utf-8"))
    except ValueError as e:
        print(f"VERIFY FAIL: invalid JSON: {e}")
        return 1
    if doc.get("version") != 1:
        errors.append(f"version is {doc.get('version')!r}, expected 1")
    if doc.get("source") != SOURCE:
        errors.append(f"unexpected source {doc.get('source')!r}")
    if not isinstance(doc.get("generated"), str):
        errors.append("generated is not a string")
    zones = doc.get("zones")
    if not isinstance(zones, list):
        print("VERIFY FAIL: zones is not a list")
        return 1
    by_num = {r["num"]: r for r in radars}
    total = len(radars)
    kind_counts: Counter = Counter()
    half_counts: Counter = Counter()
    lengths: list[float] = []
    zone_ids: set[str] = set()
    all_ids: list[str] = []
    pts_total = 0
    bad_pts = 0
    short_polys = 0
    dup_zone_ids = 0
    min_vertex_dist = float("inf")
    max_radar_poly_dist = 0.0
    max_any_radar_dist = 0.0
    far_radars = 0
    repeated_vertices = 0
    max_gap_m = 0.0
    gaps_over_limit = 0
    for zi, z in enumerate(zones):
        if not isinstance(z, dict):
            errors.append(f"zone #{zi} is not an object")
            continue
        for key in ("id", "ids", "kind", "half_m", "pts"):
            if key not in z:
                errors.append(f"zone #{zi} missing {key}")
        zid = z.get("id")
        if zid in zone_ids:
            dup_zone_ids += 1
        zone_ids.add(zid)
        ids = z.get("ids") or []
        if not ids or ids[0] != zid:
            errors.append(f"zone {zid}: ids[0] != id")
        kind_counts[z.get("kind")] += 1
        half_counts[z.get("half_m")] += 1
        pts = z.get("pts") or []
        pts_total += len(pts)
        if len(pts) < 2:
            short_polys += 1
        prev = None
        for p in pts:
            if not (isinstance(p, list) and len(p) == 2 and all(isinstance(v, (int, float)) for v in p)):
                bad_pts += 1
                continue
            if not (-90.0 <= p[0] <= 90.0 and -180.0 <= p[1] <= 180.0):
                bad_pts += 1
            if prev is not None and prev == p:
                bad_pts += 1
            prev = p
        if len(pts) >= 2 and all(isinstance(p, list) and len(p) == 2 for p in pts):
            lengths.append(polyline_len_m(pts))
            # Geometry hygiene: a section never passes twice through the same vertex (no
            # out-and-back spurs) and never jumps further than MAX_GAP_M between two vertices.
            seen_v = set()
            prev_v = None
            for p in pts:
                key = (p[0], p[1])
                if key in seen_v:
                    repeated_vertices += 1
                seen_v.add(key)
                if prev_v is not None:
                    gap = haversine_m(prev_v, key)
                    if gap > max_gap_m:
                        max_gap_m = gap
                    if gap > MAX_GAP_M:
                        gaps_over_limit += 1
                prev_v = key
            rid = zid.split(":", 1)[1] if isinstance(zid, str) and ":" in zid else ""
            r = by_num.get(rid)
            if r is None:
                errors.append(f"zone {zid}: radar {rid} not in CSV")
            else:
                d_poly, d_vert = dist_radar_to_polyline(r["lat"], r["lon"], pts)
                min_vertex_dist = min(min_vertex_dist, d_vert)
                max_radar_poly_dist = max(max_radar_poly_dist, d_poly)
            for x in ids:
                num = x.split(":", 1)[1] if isinstance(x, str) and x.startswith("zone:") else None
                if num is None or num not in by_num:
                    errors.append(f"zone {zid}: bad id {x!r}")
                    continue
                all_ids.append(num)
                if num != rid:
                    rr = by_num[num]
                    d_poly, _ = dist_radar_to_polyline(rr["lat"], rr["lon"], pts)
                    max_any_radar_dist = max(max_any_radar_dist, d_poly)
                    if d_poly > 200.0:
                        far_radars += 1
                else:
                    max_any_radar_dist = max(max_any_radar_dist, d_poly if r is not None else 0.0)
    id_counts = Counter(all_ids)
    dup_ids = sum(c - 1 for c in id_counts.values() if c > 1)
    if dup_ids:
        errors.append(f"{dup_ids} radar ids appear in more than one zone")
    covered = len(id_counts)
    skipped = total - covered
    coverage = (100.0 * covered / total) if total else 0.0
    sizes = sorted(lengths)
    stats = {
        "file": str(out_path),
        "file_bytes": len(raw),
        "total_radars": total,
        "zones": len(zones),
        "radars_covered": covered,
        "radars_skipped": skipped,
        "coverage_pct": round(coverage, 2),
        "merged_groups": sum(1 for z in zones if isinstance(z, dict) and len(z.get("ids") or []) > 1),
        "merged_radars": sum(len(z.get("ids") or []) for z in zones if isinstance(z, dict) and len(z.get("ids") or []) > 1),
        "kinds": dict(kind_counts),
        "half_m": dict(half_counts),
        "points_total": pts_total,
        "polyline_len_m": {
            "min": round(sizes[0], 1) if sizes else 0,
            "mean": round(sum(sizes) / len(sizes), 1) if sizes else 0,
            "median": round(sizes[len(sizes) // 2], 1) if sizes else 0,
            "max": round(sizes[-1], 1) if sizes else 0,
        },
        "min_vertex_dist_to_radar_m": round(min_vertex_dist, 2) if min_vertex_dist != float("inf") else None,
        "max_radar_to_polyline_m": round(max_radar_poly_dist, 2),
        "max_any_radar_to_polyline_m": round(max_any_radar_dist, 2),
        "radars_over_200m_from_zone": far_radars,
        "repeated_vertices": repeated_vertices,
        "max_consecutive_gap_m": round(max_gap_m, 1),
        "gaps_over_limit": gaps_over_limit,
        "bad_pts": bad_pts,
        "short_polylines": short_polys,
        "dup_zone_ids": dup_zone_ids,
        "errors": errors[:20],
    }
    print("--- verify ---")
    for k, v in stats.items():
        print(f"{k}: {v}")
    ok = (not errors and bad_pts == 0 and short_polys == 0 and dup_zone_ids == 0
          and far_radars == 0 and repeated_vertices == 0 and gaps_over_limit == 0 and len(zones) > 0)
    if total and coverage < 85.0:
        print(f"WARNING: coverage {coverage:.2f}% is below 85%")
    print("VERIFY", "OK" if ok else "FAIL")
    return 0 if ok else 1


# --------------------------------------------------------------------------- main

def build(args) -> int:
    t0 = time.time()
    all_radars = load_radars(Path(args.csv))
    radars = all_radars[: args.limit] if args.limit and args.limit > 0 else all_radars
    if args.out:
        out_path = Path(args.out)
    elif args.limit and args.limit > 0:
        out_path = CACHE_DIR / "smoke-control-zones.json"
    else:
        out_path = OUT_PATH
    generated = time.strftime("%Y-%m-%d")
    print(f"radars: {len(radars)} of {len(all_radars)} | batch={args.batch} | sleep={args.sleep}s | out={out_path}", flush=True)

    fetcher = Fetcher(CACHE_DIR, sleep_s=args.sleep, force=args.force)
    stats = {"queries": 0, "cache_hits": 0, "query_failures": 0}
    zones: list[dict] = []
    skipped: list[tuple[str, str]] = []
    parsed: dict[int, tuple[list[Way], dict]] = {}

    def process_pairs(pairs: list[tuple[dict, dict | None]]) -> None:
        for radar, doc in pairs:
            if doc is None:
                skipped.append((radar["num"], "overpass-failed"))
                continue
            key = id(doc)
            if key not in parsed:
                ways = parse_ways(doc)
                parsed[key] = (ways, build_end_index(ways))
            ways, end_index = parsed[key]
            z = build_zone(radar, ways, end_index)
            if z is None:
                skipped.append((radar["num"], "no-road"))
                continue
            zones.append(z)

    # Main pass: 350 m radius responses (section cameras are deferred to the wider-radius pass,
    # but stay in the batch queries so the cached query texts remain stable).
    batches = [radars[i:i + args.batch] for i in range(0, len(radars), args.batch)]
    section_radars: list[dict] = []
    done = 0
    for bi, batch in enumerate(batches, 1):
        pairs = fetch_batch(fetcher, batch, stats)
        fixed_pairs = []
        for radar, doc in pairs:
            if radar["kind"] == "section":
                section_radars.append(radar)
            else:
                fixed_pairs.append((radar, doc))
        process_pairs(fixed_pairs)
        done += len(batch)
        elapsed = time.time() - t0
        rate = done / elapsed if elapsed > 0 else 0
        eta = (len(radars) - done) / rate if rate > 0 else 0
        print(
            f"[{bi}/{len(batches)}] {done}/{len(radars)} radars | zones={len(zones)} skipped={len(skipped)} "
            f"| queries={stats['queries']} cache_hits={stats['cache_hits']} http={fetcher.requests} "
            f"| {elapsed:.0f}s elapsed, ~{eta:.0f}s left",
            flush=True,
        )

    # Section (ETVM) pass: 6 km radius so the walk can follow the road up to 5 km each side.
    sec_batches = [section_radars[i:i + args.section_batch]
                   for i in range(0, len(section_radars), args.section_batch)]
    for si, sbatch in enumerate(sec_batches, 1):
        pairs = fetch_batch(fetcher, sbatch, stats, SECTION_NEAR_M)
        process_pairs(pairs)
        print(
            f"[section {si}/{len(sec_batches)}] {len(section_radars)} section radars | zones={len(zones)} "
            f"skipped={len(skipped)} | queries={stats['queries']} cache_hits={stats['cache_hits']} "
            f"http={fetcher.requests} | {time.time() - t0:.0f}s elapsed",
            flush=True,
        )

    zones_in = len(zones)
    if args.no_merge:
        final = [make_zone([z]) for z in zones]
        merged_groups = 0
        merged_radars = 0
    else:
        print(f"merging {zones_in} zones ...", flush=True)
        final, merged_groups, merged_radars = merge_zones(zones)
    doc, raw, dropped = shrink_to_fit(final, generated)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(raw)
    elapsed = time.time() - t0
    covered = sum(len(z["ids"]) for z in final)
    print("--- build summary ---")
    print(f"radars_total: {len(all_radars)} | radars_processed: {len(radars)}")
    print(f"radars_covered: {covered} | radars_skipped: {len(skipped)} | coverage_pct: {100.0 * covered / max(1, len(radars)):.2f}")
    print(f"skip_reasons: {dict(Counter(reason for _, reason in skipped))}")
    print(f"zones_before_merge: {zones_in} | merged_groups: {merged_groups} | radars_in_merged_groups: {merged_radars} | zones_final: {len(final)}")
    print(f"section_zones: {sum(1 for z in final if z['kind'] == 'section')} | fixed_zones: {sum(1 for z in final if z['kind'] == 'fixed')}")
    print(f"points_total: {sum(len(z['pts']) for z in final)} | points_dropped_for_size: {dropped}")
    lens = [z["len"] for z in final]
    if lens:
        print(f"polyline_len_m: min={min(lens):.1f} mean={sum(lens) / len(lens):.1f} max={max(lens):.1f}")
    print(f"queries: {stats['queries']} (cache_hits={stats['cache_hits']}) | http_requests: {fetcher.requests} | query_failures: {stats['query_failures']}")
    print(f"elapsed_s: {elapsed:.1f} | file: {out_path} | file_bytes: {len(raw)}")
    if skipped[:10]:
        print("skipped sample:", skipped[:10])
    if args.limit and not args.out:
        print("(--limit run: verify against the limited radar list)")
        return verify(out_path, radars)
    return verify(out_path, radars)


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description="Build RadarWay France-legal control zones (road sections) from OSM + radar CSV.")
    ap.add_argument("--limit", type=int, default=0, help="only process the first N radars (smoke test); "
                                                         "default output then goes to tools/zones/cache/smoke-control-zones.json")
    ap.add_argument("--batch", type=int, default=15, help="radars per Overpass query (default 15)")
    ap.add_argument("--section-batch", type=int, default=12,
                    help="ETVM radars per wider-radius (6 km) Overpass query (default 12)")
    ap.add_argument("--sleep", type=float, default=1.5, help="seconds between Overpass queries (default 1.5)")
    ap.add_argument("--csv", default=str(CSV_PATH), help="radar CSV path")
    ap.add_argument("--out", default="", help="output JSON path (default: legal asset, or cache/smoke-... with --limit)")
    ap.add_argument("--force", action="store_true", help="ignore cached Overpass responses")
    ap.add_argument("--no-merge", action="store_true", help="skip the zone merge step")
    ap.add_argument("--verify", action="store_true", help="only verify the existing output file")
    args = ap.parse_args(argv)
    if args.verify:
        out_path = Path(args.out) if args.out else OUT_PATH
        return verify(out_path, load_radars(Path(args.csv)))
    return build(args)


if __name__ == "__main__":
    sys.exit(main())
