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
   (fixed cameras) or ±5000 m (ETVM average-speed section cameras). A chain that ends early is
   straight-line extrapolated only for fixed cameras (≤ 1500 m).
4. Zones on the same road axis (polylines ≤ 150 m apart, axis angle within 35°) are merged
   into one: the member polylines are unioned along the corridor (farthest endpoint pair as
   axis, sweep in order, overlapping parts not duplicated; branch zones stitched at the
   closest approach, with an out-and-back spur if a branch holds a radar that would otherwise
   be off the path). `id` = first radar number, `ids` = all merged radars, `kind` = `section`
   if any merged radar is ETVM, `half_m` = 1500 or 5000.
5. Output is compact JSON, 5-decimal lat/lon, consecutive duplicate points removed. If the file
   exceeds 6 MB, dense polylines are thinned (every 2nd interior point) without dropping
   coverage.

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

## Measured stats (run 2026-12-26, 3309 radars)

| Metric | Value |
|---|---|
| Radars in CSV | 3309 (66 ETVM, 3243 fixed types) |
| Radars covered | 3248 (98.16 %) |
| Radars skipped (no classed road within 40 m) | 61 |
| Zones before merge | 3248 |
| Merged groups / radars inside them | 392 / 968 |
| Final zones | 2672 (2619 fixed, 53 section) |
| Points total | 112 423 |
| Polyline length | min 1534 m, mean 3382 m, median 3000 m, max 30 818 m |
| Fixed zones | every one ≥ 2999 m |
| Section zones (ETVM) | median 9 999 m, mean 9 774 m; 33 of 53 ≥ 9 km, 6 under 5 km (road chain ends inside the response) |
| Radar → nearest zone polyline | max 188 m for any merged radar, max 159 m for a zone's own radar |
| Asset size | 2 353 446 bytes (2.25 MB), compact JSON, 5-decimal lat/lon |
| Overpass requests (cold cache) | 42 batch queries (batch 80, 350 m) + 6 section queries (6 km) |

`generated` in the asset is `2026-12-26`.

### Measured run notes / deviations

- The public Overpass instances throttle per IP (~21 s per request on 2026-12-26, kumi 504).
  The full build was therefore run with `--batch 80` (42 queries, ~16 min); the default `--batch 15`
  would take ~80 min under that throttle. Both give the same result per radar.
- Section (ETVM) cameras are queried in a separate pass with a 6 km radius (6 queries of 12
  radars). With the 350 m radius the continuation ways in the response stop ~1.5 km from the
  radar and sections are not extrapolated, which gave a 3.3 km median section instead of the
  ~10 km target.
- Merged groups are the union of the member polylines along the corridor (farthest endpoint
  pair as axis, sweep in order, overlapping parts not duplicated). Where a member zone is a
  branch (two roads touching within 150 m), the path switches to the branch that keeps the most
  merged radars on the polyline, and any remaining branch with a radar gets an out-and-back spur
  so every merged radar lies within 200 m of its zone polyline.
- `--limit N` writes to `tools/zones/cache/smoke-control-zones.json` unless `--out` is passed,
  so a smoke test cannot clobber the shipped asset.
