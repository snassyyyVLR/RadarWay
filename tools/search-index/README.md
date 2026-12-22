# RadarWay — offline POI index (tools)

Builds the on-device SQLite index (`radarway-poi-fr.db`, schema v1) that powers French category
search ("station service", "pharmacie", "borne de recharge"…) without any live Overpass call.
Design: [`docs/search-architecture.md`](../../docs/search-architecture.md).

## Files

| File | Purpose |
|---|---|
| `categories.json` | the category table: `id`, `label_fr`, `tier` (1 = driving-relevant core, 2 = dense/optional), `osm_tags` (`key`, optional `values`). Mirrors `nav/FrenchSynonyms.kt` (kept in sync by `SearchCategoriesParityTest`). |
| `schema.sql` | the SQLite DDL (pois, poi_categories, categories, meta, R*Tree + triggers, `pois(lat, lon)` fallback index). |
| `build_poi_index.py` | reads an OSM extract (+ `categories.json`), writes the SQLite file. Needs `pip install osmium`. |

## Pipeline

1. Download the France extract (≈ 4.9 GB, mainland France; DOM extracts are separate):

   ```bash
   curl -L -o france-latest.osm.pbf https://download.geofabrik.de/europe/france/france-latest.osm.pbf
   ```

2. Build the database (`--tier 1` = the shipped Tier A index, `--tier 2` = Tier A+B, omitted = all):

   ```bash
   python build_poi_index.py --input france-latest.osm.pbf \
       --out build/radarway-poi-fr.db --data-date 2026-12-22 --tier 1
   ```

   No `osmium tags-filter` step is needed: the script reads the raw extract through pyosmium's
   `FileProcessor` with a C++ `KeyFilter` over the category tag keys, so only objects carrying one
   of those keys ever reach Python (Corse: 0.9 s instead of 120 s with a `SimpleHandler`).
   Ways are located with `with_locations()` and their POI position is the mean of their nodes;
   relations (multipolygon POIs) are skipped — the target categories are almost all nodes or ways.

3. Sanity check:

   ```bash
   sqlite3 build/radarway-poi-fr.db "select value from meta where key='poi_count'; pragma integrity_check;"
   sqlite3 build/radarway-poi-fr.db "select count(*) from pois p join poi_categories c on c.poi_id=p.id join categories k on k.id=c.category_id where k.code='fuel' and p.lat between 41.9 and 42.1 and p.lon between 8.6 and 8.9;"
   ```

4. Publish as a GitHub release asset (tag prefix `poi-fr-`, separate from the APK releases):

   ```bash
   gzip -9 -k build/radarway-poi-fr.db            # -> radarway-poi-fr.db.gz (~80 MB for Tier A)
   sha256sum radarway-poi-fr.db.gz | tee radarway-poi-fr.db.gz.sha256
   gh release create poi-fr-2026.12 radarway-poi-fr.db.gz radarway-poi-fr.db.gz.sha256 \
     -R snassyyyVLR/RadarWay-Reskin -t "POI index 2026.12 (Tier A, France)" \
     -n "schema v1, Tier A (23 categories, 908 501 POIs), Geofabrik france-latest 2026-12-22"
   ```

   The app (`data/PoiIndexManager.kt`) lists `releases`, picks the newest tag starting with
   `poi-fr-`, downloads `radarway-poi-fr.db.gz` (+ `.sha256`), verifies, gunzips, opens it through
   `SqlitePoiIndex.open` before swapping it in.

## Measured (2026-12-22 Geofabrik extracts, pyosmium 4.4)

| Extract | Tier | POIs | DB | Build | gzip -9 |
|---|---|---|---|---|---|
| Corse (34.5 MB) | all | 22 192 | 4.6 MB | 9 s | — |
| France (4.9 GB) | all (41 categories) | 3 010 558 | 679.7 MB | 31 min | — |
| France (4.9 GB) | 1 (23 categories) | 908 501 | 198.8 MB | 8 min | 80.2 MB |

Tier 2 (not shipped in 2026.12) is dominated by `sport` (1 054 500 — mostly `leisure=pitch`),
`bus_stop` (254 682), `attraction` (248 435), `park_green` (161 778), `restaurant` (92 817).

## Notes

- `normalize()` in the script must stay identical to `nav/SearchText.normalize` (NFD strip marks,
  `œ→oe` / `æ→ae`, lowercase, non-alphanumeric → single space).
- The database is read-only on the device; the app checks `PRAGMA user_version = 1` and
  `meta.schema_version = 1` before using it.
- Only the indexes the queries use are kept: the R*Tree (radius + corridor) and `pois(lat, lon)`
  (fallback when R*Tree is unavailable). A `name_norm` prefix index and an `osm_id` index were
  dropped — nothing read them and they cost ~80 MB on the France index.
