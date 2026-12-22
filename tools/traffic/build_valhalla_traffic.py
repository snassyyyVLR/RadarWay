#!/usr/bin/env python3
"""Turn the shared traffic sheet (tomtom_sheet.py) into Valhalla predicted-traffic CSV.

Valhalla's ``valhalla_add_predicted_traffic`` reads a directory tree mirroring the routing tiles:
``<csvroot>/<level>/<tile_id 6 digits split 3+3>.csv`` with rows
``edge_id,freeflow_speed,constrained_speed[,historical_speeds]`` where ``edge_id`` is a GraphId
string ``level/tile_id/id`` (see docs/search-architecture.md / Valhalla "historical traffic").

We don't know Valhalla's graph ids from TomTom's vector flow tiles, so every congested segment is
sampled and each sample is sent to Valhalla's ``/locate`` endpoint (the self-hosted instance:
loopback on server1, or the public URL) which answers with the graph edges at that point
(``edge_id`` = level/tile_id/id, ``edge.speeds.default`` = base speed, ``heading``,
``distance``). The edge whose heading matches the TomTom segment direction is the one that
gets the speed. ``/locate`` takes a batch of locations per request (verbose is required to get
edges back) and the point -> edge mapping is cached so a refresh only locates new points.

Mapping (TomTom "relative" flow = current speed / free-flow speed, 0..1):
    freeflow_speed    = Valhalla base speed of the edge (km/h, integer)
    constrained_speed = clamp(freeflow_speed * relative, MIN_SPEED, freeflow_speed)

Segments with relative >= SKIP_RELATIVE (no congestion) are not written: edges without a CSV row
keep their normal speed. Rows are merged per edge (mean relative of the samples). The two speeds
are uint8 km/h in Valhalla: whole numbers only.

Usage
    python build_valhalla_traffic.py --sheet out/sheet.json.gz --out csvroot \
        --valhalla-url http://127.0.0.1:8002 --cache locate-cache.json \
        [--max-segments N] [--limit-jobs N] [--batch 25] [--workers 4]
"""
from __future__ import annotations

import argparse
import gzip
import json
import math
import os
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor

SKIP_RELATIVE = 0.85     # >= 85 % of free flow: no useful correction
MIN_SPEED_KPH = 5.0      # never write an absurd 0 km/h
SNAP_DISTANCE_M = 35.0   # /locate distance threshold
HEADING_TOLERANCE_DEG = 75.0
SAMPLE_STEP_M = 400.0    # sample spacing along a segment
MAX_SAMPLES_PER_SEGMENT = 3


def haversine_m(a, b):
    r = 6371008.8
    lat1, lon1, lat2, lon2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(h)))


def bearing_deg(a, b):
    lat1, lon1, lat2, lon2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    dl = lon2 - lon1
    y = math.sin(dl) * math.cos(lat2)
    x = math.cos(lat1) * math.sin(lat2) - math.sin(lat1) * math.cos(lat2) * math.cos(dl)
    return (math.degrees(math.atan2(y, x)) + 360.0) % 360.0


def angle_diff(a, b):
    d = (a - b + 180.0) % 360.0 - 180.0
    return abs(d)


def sample_points(points):
    """(lat, lon, heading_deg) samples along the polyline, ~SAMPLE_STEP_M apart."""
    seg_len = [haversine_m(points[i], points[i + 1]) for i in range(len(points) - 1)]
    total = sum(seg_len)
    if total <= 0:
        return []
    if total <= SAMPLE_STEP_M or MAX_SAMPLES_PER_SEGMENT == 1:
        mid = len(points) // 2
        a, b = points[max(0, mid - 1)], points[min(len(points) - 1, mid + 1)]
        return [(points[mid][0], points[mid][1], bearing_deg(a, b) if a != b else 0.0)]
    count = min(MAX_SAMPLES_PER_SEGMENT, max(2, int(total / SAMPLE_STEP_M)))
    out = []
    for k in range(count):
        target = total * (k + 0.5) / count
        acc = 0.0
        for i, ln in enumerate(seg_len):
            if acc + ln >= target or i == len(seg_len) - 1:
                t = 0.0 if ln <= 0 else max(0.0, min(1.0, (target - acc) / ln))
                lat = points[i][0] + (points[i + 1][0] - points[i][0]) * t
                lon = points[i][1] + (points[i + 1][1] - points[i][1]) * t
                out.append((lat, lon, bearing_deg(points[i], points[i + 1])))
                break
            acc += ln
    return out


def locate_batch(base_url: str, points: list[tuple[float, float]]) -> list:
    """POST one batch of points to /locate; returns one edge list per input point."""
    payload = json.dumps(
        {"locations": [{"lat": lat, "lon": lon} for lat, lon in points],
         "costing": "auto", "verbose": True}
    ).encode("utf-8")
    req = urllib.request.Request(base_url.rstrip("/") + "/locate", data=payload,
                                 headers={"Content-Type": "application/json",
                                          "User-Agent": "RadarWay-traffic-feed/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            data = json.loads(r.read().decode("utf-8"))
    except Exception:
        return [[] for _ in points]
    if isinstance(data, dict):  # older Valhalla answered one object, not an array
        data = [data]
    out = []
    for res in data:
        out.append(res.get("edges", []) if isinstance(res, dict) else [])
    while len(out) < len(points):
        out.append([])
    return out[: len(points)]


def graph_id(edge: dict) -> str | None:
    e = edge.get("edge_id") or {}
    if not all(k in e for k in ("level", "tile_id", "id")):
        return None
    return f"{e['level']}/{e['tile_id']}/{e['id']}"


def match_edge(edges_at: list, heading: float):
    """Best edge at the sample point: near enough and pointing the same way."""
    best = None
    for e in edges_at:
        dist = float(e.get("distance", 9999.0))
        if dist > SNAP_DISTANCE_M:
            continue
        hdiff = angle_diff(heading, float(e.get("heading", 0.0)))
        if hdiff > HEADING_TOLERANCE_DEG:
            continue
        score = dist + hdiff
        if best is None or score < best[0]:
            best = (score, e)
    if best is None:
        return None
    gid = graph_id(best[1])
    base = float(((best[1].get("edge") or {}).get("speeds") or {}).get("default", 0.0))
    if not gid or base <= 0:
        return None
    return [gid, base]


def csv_path(csvroot: str, gid: str) -> str:
    level, tile, _ = gid.split("/")
    t6 = str(int(tile)).zfill(6)
    return os.path.join(csvroot, level, t6[:3], f"{t6[3:]}.csv")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--sheet", required=True)
    ap.add_argument("--out", required=True, help="csv root for valhalla_add_predicted_traffic")
    ap.add_argument("--valhalla-url", default="http://127.0.0.1:8002")
    ap.add_argument("--cache", default="", help="json file caching sample point -> [graph_id, base]")
    ap.add_argument("--max-segments", type=int, default=0)
    ap.add_argument("--limit-jobs", type=int, default=0, help="stop after N congested jobs")
    ap.add_argument("--batch", type=int, default=25, help="locations per /locate request")
    ap.add_argument("--workers", type=int, default=4)
    args = ap.parse_args()

    with gzip.open(args.sheet, "rt", encoding="utf-8") as fh:
        sheet = json.load(fh)
    segments = sheet.get("segments", [])
    if args.max_segments:
        segments = segments[: args.max_segments]

    cache: dict[str, list] = {}
    if args.cache and os.path.exists(args.cache):
        try:
            with open(args.cache, encoding="utf-8") as fh:
                cache = json.load(fh)
        except Exception:
            cache = {}

    # One sample per congested segment; sample point + heading identifies the lookup.
    jobs = []   # (rel, key)
    points: dict[str, tuple[float, float, float]] = {}
    for seg in segments:
        rel = seg.get("r")
        if rel is None or rel >= SKIP_RELATIVE or rel < 0:
            continue
        samples = sample_points(seg["p"])
        if not samples:
            continue
        lat, lon, heading = samples[0]
        key = f"{lat:.5f},{lon:.5f},{int(round(heading))}"
        points.setdefault(key, (lat, lon, heading))
        jobs.append((float(rel), key))
        if args.limit_jobs and len(jobs) >= args.limit_jobs:
            break

    missing = [k for k in points if k not in cache]
    batches = [missing[i:i + args.batch] for i in range(0, len(missing), max(1, args.batch))]

    def run_batch(batch):
        res = locate_batch(args.valhalla_url, [(points[k][0], points[k][1]) for k in batch])
        return batch, res

    located = 0
    with ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
        for batch, results in pool.map(run_batch, batches):
            for k, edges_at in zip(batch, results):
                located += 1
                cache[k] = match_edge(edges_at, points[k][2]) or []

    if args.cache:
        os.makedirs(os.path.dirname(os.path.abspath(args.cache)), exist_ok=True)
        tmp = args.cache + ".tmp"
        with open(tmp, "w", encoding="utf-8") as fh:
            json.dump(cache, fh, separators=(",", ":"))
        os.replace(tmp, args.cache)

    # graph_id -> [base speed, sum of relative, count]
    edges: dict[str, list] = {}
    for rel, key in jobs:
        hit = cache.get(key)
        if not hit:
            continue
        gid, base = hit[0], float(hit[1])
        acc = edges.setdefault(gid, [base, 0.0, 0.0])
        acc[1] += rel
        acc[2] += 1.0

    by_file: dict[str, list[str]] = {}
    for gid, (base, rel_sum, n) in edges.items():
        rel = rel_sum / max(1.0, n)
        # Valhalla parses both speeds as uint8 km/h: whole numbers only.
        freeflow = int(max(MIN_SPEED_KPH, min(255.0, round(base))))
        constrained = int(max(MIN_SPEED_KPH, min(freeflow, round(base * rel))))
        line = f"{gid},{freeflow},{constrained}"
        by_file.setdefault(csv_path(args.out, gid), []).append(line)

    os.makedirs(args.out, exist_ok=True)
    for path, lines in by_file.items():
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as fh:
            fh.write("\n".join(sorted(lines)) + "\n")

    summary = {
        "segments": len(segments),
        "jobs": len(jobs),
        "unique_points": len(points),
        "cached": len(points) - len(missing),
        "located": located,
        "requests": len(batches),
        "edges": len(edges),
        "files": len(by_file),
    }
    print(json.dumps(summary), flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
