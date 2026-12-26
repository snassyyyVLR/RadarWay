# Control zones (France legal edition)

Generates `app/src/legal/assets/data/control-zones-fr.json`, the road-section "zones de
contrôle" shipped only in the `legal` product flavour. Each zone is a polyline along the OSM
road around one or more official radars — never a circle around the camera point.

## Run

```powershell
python tools/zones/build_control_zones.py --limit 30   # smoke test -> tools/zones/cache/smoke-control-zones.json
python tools/zones/build_control_zones.py              # full build + summary -> app/src/legal/assets/data/control-zones-fr.json
python tools/zones/build_control_zones.py --verify     # sanity-check the existing asset
```

Options: `--batch N` (radars per Overpass query, default 15; use 80 against the current
public-Endpoint throttle), `--section-batch N` (ETVM radars per 6 km query, default 12),
`--sleep S` (seconds between queries, default 1.5), `--force` (ignore the cache), `--no-merge`,
`--out PATH`, `--csv PATH`.
Stdlib only (Python 3.13); no pip packages.

Raw Overpass responses are cached in `tools/zones/cache/<sha1(query)[:20]>.json` (key = exact
query text, so a rerun resumes where it stopped; the cache is git-ignored). `--limit N` writes to
`tools/zones/cache/smoke-control-zones.json` unless `--out` is given, so a smoke test cannot
overwrite the shipped asset.

## Algorithm

1. One Overpass query per batch of radars: all `way(around:350,lat,lon)` with a classed
   `highway` (motorway…residential and their `_link`), `out geom`. Section (ETVM) radars get a
   second pass with `around:6000` so their chain can reach ±5 km. Endpoints:
   `overpass-api.de` then `overpass.kumi.systems`; 429/5xx/timeout fall back to the other
   endpoint, then back off 10/30/60 s (4 attempts); a failed batch is split in half down to
   single radars. At most one request in flight, ~1.5 s between queries. Cached responses are
   reused, so reruns only fetch what is missing.
2. Nearest way: radar projected on every returned way polyline (equirectangular metres at the
   radar latitude); ties go to the higher road class (motorway > trunk > primary > secondary >
   tertiary > unclassified > residential > `*_link`). Snap > 40 m → radar skipped.
3. Section: from the projection point the polyline is walked both ways along connected ways
   (same endpoint within 1e-6°, preferring same `ref`, else same `name`, else same `highway`
   class, straightest continuation, turns > 120° rejected, no way revisited) up to ±1500 m
   (fixed cameras) or ±5000 m (ETVM average-speed section cameras). The walk never retraces:
   reaching a vertex already on the path (roundabout, loop road) ends it, and both sides of one
   zone share that vertex set. A chain that ends early is straight-line extrapolated only for
   fixed cameras and at most 300 m — the section stays on the road, so in practice its length
   is what the fetched OSM ways cover (~1.7 km of road on average instead of the nominal 3 km).
4. Zones on the same road corridor (polylines ≤ 150 m apart, axis angle within 35°) are merged
   into continuous paths: a member is appended only at an end of the current path, within 25 m
   of it, leaving it in the same direction (≤ 40° turn), advancing ≥ 30 m, and keeping its
   radar within 200 m of the path. A member whose radar already lies on the path is absorbed as
   a duplicate. Nothing is ever spliced with a straight jump or an out-and-back spur: whatever
   does not qualify stays a zone of its own. `id` = first radar number, `ids` = all merged
   radars, `kind` = `section` if any merged radar is ETVM, `half_m` = 1500 or 5000.
5. Output is compact JSON, 5-decimal lat/lon, consecutive duplicate points removed. If the file
   exceeds 6 MB, dense polylines are thinned (every 2nd interior point) without dropping
   coverage. `--verify` also fails on a zone that passes twice through the same vertex or has a
   consecutive gap over 2000 m.

## Asset format

```json
{"version":1,"generated":"YYYY-MM-DD","source":"OSM (ODbL) via Overpass + radars-fixes-france.csv",
 "zones":[{"id":"zone:12001","ids":["zone:12001"],"kind":"fixed","half_m":1500,
           "pts":[[lat,lon],[lat,lon]]}]}
```

## Data source and licence

- Radar positions: `app/src/main/assets/data/radars-fixes-france.csv` (official French fixed
  radar list, 3309 rows, semicolon-separated, decoded as cp1252; `ETVM` rows are the
  average-speed section cameras).
- Road geometry: OpenStreetMap via the public Overpass API — © OpenStreetMap contributors,
  ODbL 1.0 (attribution required when the data is displayed).

## Measured stats (run 2026-12-26, 3309 radars — clean-geometry build)

| Metric | Value |
|---|---|
| Radars in CSV | 3309 (66 ETVM, 3243 fixed types) |
| Radars covered | 3248 (98.16 %) |
| Radars skipped (no classed road within 40 m) | 61 |
| Zones before merge | 3248 |
| Merged groups / radars inside them | 306 / 676 |
| Final zones | 2878 (2825 fixed, 53 section) |
| Points total | 111 762 |
| Polyline length | min 312 m, mean 2120 m, median 1943 m, max 20 108 m |
| Section zones (ETVM) | median ~10 km, up to 20 km (chained ETVM sections) |
| Radar → nearest zone polyline | max 141 m (any radar of the zone) |
| Repeated vertices inside a zone | 0 |
| Longest consecutive gap | 1559.9 m (sparse OSM nodes on a straight rural road) |
| Asset size | 2 354 848 bytes (2.25 MB), compact JSON, 5-decimal lat/lon |
| Overpass requests (cold cache) | 42 batch queries (batch 80, 350 m) + 6 section queries (6 km) |

Fixed-camera zones are shorter than the nominal 3 km because the 350 m Overpass queries only
return the road ways near the radar; the 0.24 build filled the rest with up to 1.5 km of
straight-line extrapolation per side, which drew amber bands across fields. The walk now
follows the real road only (plus ≤ 300 m of straight continuation). The 66 ETVM radars keep the
6 km queries and their sections cover their full length.

`generated` in the asset is `2026-12-26`.

### Measured run notes / deviations

- The public Overpass instances throttle per IP (~21 s per request on 2026-12-26, kumi 504).
  The full build was therefore run with `--batch 80` (42 queries, ~16 min cold); the default
  `--batch 15` would take ~80 min under that throttle. Both give the same result per radar.
  With the cached responses a rebuild takes ~20 s.
- Section (ETVM) cameras are queried in a separate pass with a 6 km radius (6 queries of 12
  radars) so their chain can reach ±5 km.
- Merging only appends a member at an end of the current path (join ≤ 25 m, turn ≤ 40°, advance
  ≥ 30 m, radar on the path ≤ 200 m); duplicates (radar within 60 m of the path) are absorbed.
  The 0.24 merge could splice a path with a several-hundred-metre jump, or insert an
  out-and-back spur (1012 repeated vertices across 130 zones) — both are gone.
- `--limit N` writes to `tools/zones/cache/smoke-control-zones.json` unless `--out` is passed,
  so a smoke test cannot clobber the shipped asset.
