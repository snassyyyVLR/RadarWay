# RadarWay traffic feed (TomTom → shared sheet → Valhalla)

Two scripts, one shared artifact:

| File | Role |
|---|---|
| `tomtom_sheet.py` | Polls TomTom **Traffic Flow vector tiles** ("relative" = current speed / free-flow speed), decodes them into a compact segment list and writes **one shared sheet** (`sheet.json.gz` + `manifest.json`). The only thing that talks to TomTom. |
| `build_valhalla_traffic.py` | Reads the sheet, maps every congested segment to a Valhalla graph edge through the local `/locate` endpoint and writes the per-tile **predicted-traffic CSV** tree `valhalla_add_predicted_traffic` consumes. |

Nothing in the app calls TomTom: the API key stays on the host that runs the poller.

## Why a sheet and why vector tiles

* TomTom freemium = **50 000 tile requests / day** (+ 2 500 non-tile). Traffic flow vector tiles
  count as tile requests — a single z8/z10 tile carries ~600–9 000 road segments, so one request
  refreshes a whole region instead of one call per road.
* The sheet is written once and read by every consumer (Valhalla feed, app). Decoded tiles are
  cached on disk and re-fetched with `If-None-Match`, so an unchanged tile costs one conditional
  request and no re-decode.

## Default plan (`DEFAULT_PLAN` in `tomtom_sheet.py`)

| Layer | Tiles | `min_age` | Requests/day |
|---|---|---|---|
| `france-z8` — motorways/trunk/primary nationwide (France polygon only) | 56 | 600 s | 8 064 |
| `yonne-z10` — every road class around Sens / Yonne (A6 & A19) | 36 | 120 s | 25 920 |

≈ 34 000 requests/day (75 % of the 45 000 budget), sheet ≈ 6.3 MB gz / 210 000 segments.
Run `--loop --sleep 60` (systemd service) so both layers refresh at their `min_age`; the sheet is
re-written at most every `compose_interval_seconds` (120 s) when tiles changed.

## Run

```powershell
# poller (server1, systemd service):
python tomtom_sheet.py --key-file /etc/radarway/tomtom-api.txt --out /srv/radarway-traffic/sheet --loop --sleep 60

# one-shot, bounded (safe test):
python tomtom_sheet.py --out ./out --max-requests 4 --plan ./test-plan.json --once
```

`tomtom_sheet.py` needs `mapbox-vector-tile` (`pip install mapbox-vector-tile`).

## Sheet → Valhalla predicted traffic

```bash
# 1. CSV tree (one /locate call per 25 congested segments, point → edge cached)
python build_valhalla_traffic.py --sheet sheet.json.gz --out csvroot \
    --valhalla-url http://127.0.0.1:8002 --cache locate-cache.json --batch 25 --workers 4

# 2. write the speeds into the routing tiles, then restart the service
valhalla_add_predicted_traffic -c /path/to/valhalla.json -t csvroot
systemctl restart valhalla   # (whatever unit serves the tiles)
```

Valhalla facts this relies on (checked in `valhalla/valhalla` master):

* CSV row = `edge_id,freeflow,constrained[,2016 five-minute base64 speeds]`; the 4th column is
  optional. `edge_id` is `level/tile_id/id`, file path `<csvroot>/<level>/<tile_id 6 digits as 3+3>.csv`.
  Speeds are **uint8 km/h → whole numbers only**.
* `GraphTile::GetSpeed`: with `date_time` and no live `traffic.tar`/predicted profile it uses
  `constrained_flow_speed` between 07:00 and 19:00 local and `free_flow_speed` otherwise — so a
  CSV with the two columns already makes `date_time` move the ETA in daytime.
* `/locate` answers a **JSON array** (one object per input location); edges are only returned with
  `verbose: true`; `edge.speeds.default` is km/h.

## Things that bit (keep them)

* `mapbox_vector_tile.decode()` flips y by default (`y_coord_down=False`): every segment came out
  mirrored inside its tile and only ~10 % snapped within 35 m. Decode with
  `default_options={"y_coord_down": True}` — median snap distance drops to ≈ 4 m.
* The France rectangle includes southern England, Belgium, Germany, Switzerland, Italy and Spain:
  tiles are filtered with a coarse France polygon (and segments whose midpoint is outside it), and
  a country-tile that is mostly foreign is dropped.
* Bump `DECODER_VERSION` in `tomtom_sheet.py` whenever the decode changes: cached decoded tiles are
  otherwise reused through `304 Not Modified`.
* If the routing tiles are rebuilt, delete `locate-cache.json` (graph ids / base speeds change).

## Deployment (server1, since 2026-12-22)

* `/srv/radarway-traffic/tools/` = this folder, venv `/srv/radarway-traffic/venv`, key
  `/etc/radarway/tomtom-api.txt` (0600), sheet `/srv/radarway-traffic/sheet/`.
* `radarway-traffic-poller.service` (enabled): `tomtom_sheet.py --key-file /etc/radarway/tomtom-api.txt
  --out /srv/radarway-traffic/sheet --loop --sleep 60`.
* `radarway-traffic-ingest.timer` every 30 min (00/30): `build_valhalla_traffic.py --valhalla-url
  http://127.0.0.1:8002 --cache /srv/radarway-traffic/locate-cache.json` → restore `valhalla_tiles`
  from the pristine pre-traffic copy → `valhalla_add_predicted_traffic -c /custom_files/valhalla.json
  -t /custom_files/traffic_csv -j 4` → tile tar rebuild → `docker restart valhalla` → wait for `/status`.
  The reset matters: the CSV only lists congested edges, so without it an edge that cleared up would
  keep its old constrained speed forever.
* Logs: `journalctl -u radarway-traffic-ingest`, `journalctl -u radarway-traffic-poller`.
* After a base tile rebuild: refresh the pristine copy and delete `locate-cache.json`.
* Verified: Paris→Sens 126.6 km — `date_time` 03:00 = 6 318 s, 08:00 / 16:30 / none = 7 423 s.
