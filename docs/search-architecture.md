# RadarWay — Search Architecture Refactor (design & audit)

Status: **implemented in v0.17** (steps 1–7 below; step 8 fuel prices still optional/not built).
The audit sections keep the line numbers of the pre-refactor code (app 0.15-hotfix-1); the
"§6 Migration steps" list is kept as the record of what each step changed.
Measured on the 2026-12-22 Geofabrik France extract: all 41 categories = 3 010 558 POIs / 679.7 MB;
the shipped Tier A index (23 categories, `--tier 1`) = 908 501 POIs / 198.8 MB / 80.2 MB gzip,
published as release `poi-fr-2026.12`. Tier A vs B split is the `tier` field of
`tools/search-index/categories.json`; the `name_norm` and `osm_id` indexes of §3.1 were dropped
(unused by every query, ~80 MB). The `sqlite3` schema in §3.1 is otherwise the shipped `schema.sql`.
Fork: `RadarWay-Reskin` (working tree `/srv/nas` on shared-nas is unrelated; this is the Android repo).
Scope: replace the live Overpass + Photon category search with a French intent router and an
on-device SQLite spatial index built offline from the Geofabrik France extract; keep Photon /
Géoplateforme for named places and addresses.

Every claim below about "today's code" cites the file and line numbers in
`app/src/main/java/com/radarway/app/` (abbreviated `nav/…`, `ui/…`, `data/…`, `core/…`) and
`app/src/test/java/com/radarway/app/` as read on 2026-12-22 in this fork (app version
`0.15-hotfix-1`, `versionCode 23`, `minSdk 23`, `app/build.gradle.kts` `defaultConfig`).

---

## 1. Audit of the current search entry point

### 1.1 Call chain (search field → results)

```
NavigationScreen.kt:419  LaunchedEffect(query, searchTarget, searchNonce)
  ├─ :420  trimmed = query.trim().take(80)
  ├─ :421  < 2 chars → clear state, return (no network)
  ├─ :428  delay(300)                               // debounce per keystroke
  ├─ :433  near = startLatLon                        // startPlace ?: GPS origin (:204)
  ├─ :436  corridor = (selected ?: first) route option geometry   // only when a route exists
  ├─ :439  withTimeoutOrNull(20_000) { placeSearch.search(trimmed, near, 12, corridor) }
  │    PlaceSearch.kt:61  search(query, near, limit=12, corridor)
  │      ├─ :68  <2 chars → empty outcome
  │      ├─ :75  coroutineScope {
  │      │     :76  photon.search(text, near, 15)                 // ALWAYS
  │      │     :79  geocoding.search(text, 8)                     // if len >= 3 (NOMINATIM_MIN_QUERY)
  │      │     :86  poi.search(text, near, 15_000, 30)            // if near != null
  │      │          poi.searchAlong(text, corridor, 2_000, 30)    // else if corridor non-empty
  │      │          skipped otherwise
  │      │     :95  await ALL three outcomes                      // no progressive display
  │      │     :100 PlaceRanking.rank(text, near, all, 12)
  │      │   per source: querySource(:112) = attempt(:121) withTimeoutOrNull(6_000)
  │      │                → if empty: delay(350) → attempt again (even when genuinely 0 results)
  │      └─ SearchOutcome(places, anySourceSucceeded, allSourcesFailed)
  ├─ :440  outcome == null || allSourcesFailed → "Search failed — check your connection"
  ├─ :445  places empty → "Nothing found for \"…\""
  └─ :684  results rendered; :628 Retry button bumps searchNonce (:175, :631)
```

Singletons are created in `drive/DriveEngine.kt:127-128` (`geocoding = GeocodingClient()`,
`photon = PhotonClient()`) and passed into `NavigationScreen` (`:154-155`); `PlaceSearch` is
`remember`ed per composition with a default `OverpassPoiClient()` (`ui/NavigationScreen.kt:194`,
`nav/PlaceSearch.kt:47`).

HTTP layer: `nav/Http.kt:24-36` (`HttpURLConnection`, blocking, called on `Dispatchers.IO`).

Endpoints and transport timeouts:

| Client | Endpoint | connect / read timeout | per-source timeout in PlaceSearch | retry |
|---|---|---|---|---|
| Photon (`nav/PhotonClient.kt:21-29`) | `https://photon.komoot.io/api/` (demo server, keyless) | 6 000 / 8 000 ms | 6 000 ms (`PlaceSearch.kt:122,132`) | once after 350 ms if empty/error/timeout |
| Nominatim (`nav/GeocodingClient.kt:23-26`) | `https://nominatim.openstreetmap.org/search` | 8 000 / 10 000 ms | 6 000 ms | once after 350 ms |
| Overpass (`nav/OverpassPoiClient.kt:35-44`) | 3 public mirrors, tried **sequentially** | 5 000 / 8 000 ms per mirror; QL `[timeout:8]` (:125, :151) | 6 000 ms | once after 350 ms |

### 1.2 What happens for each query type today

| Query | `SearchCategories.match` | Photon request | Nominatim | Overpass request | Notes |
|---|---|---|---|---|---|
| `Sens` (town) | `null` | `q=Sens&lat&lon&limit=15&lang=fr` | yes | `nwr[name/brand/operator ~ regex]` around 15 km (if position) | 3 network calls |
| `TotalEnergies` (brand) | `null` (`SearchCategoriesTest.kt:169-180` pins it) | no `osm_tag` | yes | text regex on name/brand/operator + POI-key filter | brand match comes only from Photon/Overpass |
| `station service` | **`fuel`** — keywords at `SearchCategories.kt:37-42` (incl. `station service`, `station services`, `station-service`, `station essence`, `essence`, `carburant`, `gpl`, no `gazole`/`diesel`) | `q=station+service&osm_tag=amenity%3Afuel&lat&lon` (`PhotonClient.kt:61-65`) | **yes** (no category awareness) | `nwr["amenity"="fuel"](around:15000,…)` — tag-only, no name regex (`OverpassPoiClient.kt:157-169`, `isPureCategoryQuery` true) | see §1.4 |
| `station service à proximité` | `fuel`, **not pure** (`isPureCategoryQuery` false) | same `q` + `osm_tag` | yes | tag filter **OR** full-text regex on name/brand/operator for the whole phrase (`:160-167`, `:271-276`) | text clause is dead weight |
| `boulangerie Marie` | `bakery`, not pure | `q=boulangerie+Marie&osm_tag=shop%3Abakery` | yes | tag union text (`:164`) | test pins both (`OverpassPoiClientTest.kt:239-250`) |
| `Carrefour` | `null` | no `osm_tag` | yes | name/brand/operator regex | |

Category path: `SearchCategories` holds 38 `PoiCategory` entries (`SearchCategories.kt:32-423`,
`id`/`label`/`overpassFilter`/`keywords`/`extraOverpassFilters`/`photonTag`). Matching is
accent-folded, lowercase, punctuation → space (`normalize` :429-433), with plural variants
(`variants` :436-447), whole-word containment (`matchesWord` :492-496) and longest-keyword-wins
(`match` :455-472). Exactly one category is returned per query.

Corridor path: `NavigationScreen.kt:436-438` passes the selected route geometry as `corridor`;
`PlaceSearch.kt:87-89` calls `OverpassPoiClient.searchAlong`, which re-samples the polyline every
`radiusM` m (`sampleCorridor` :176-216, radius 2 000 m → ~1 point per 2 km), caps the sample count
at 200 (`MAX_CORRIDOR_POINTS` :295) and emits one `nwr[filter](around:R,lat,lon)` clause per sample
per filter (`buildCorridorQuery` :130-154). For a 300 km trip at 2 km step that is ~150 samples ×
(1–2 category filters) = 150–300 `around` clauses in **one GET URL**; results are sorted by
distance to the nearest sample and cut to `limit` (`searchAlong` :85-89).

### 1.3 Where the latency comes from (verified from code, not measured)

1. **No progressive rendering.** `PlaceSearch.search` awaits all three sources (`PlaceSearch.kt:95`)
   before returning; the UI shows nothing until the slowest source answers or times out. A 200 ms
   Photon answer is held hostage by a hanging Overpass mirror.
2. **Retry on empty doubles slow calls.** `querySource` (`:112-118`) retries *any* source whose
   first attempt returned an empty list — including a successful "no matches in radius" answer.
   Worst-case per source: 6 000 ms + 350 ms + 6 000 ms = **12 350 ms** (`SOURCE_TIMEOUT_MS=6_000`,
   `RETRY_DELAY_MS=350`, `:132-133`). Outer UI guard is 20 000 ms (`NavigationScreen.kt:439`), so
   the real seen latency for a slow category query is up to 12.35 s + 300 ms debounce.
3. **Overpass mirror loop is cut short.** `fetchQuery` (`OverpassPoiClient.kt:93-112`) tries
   endpoints sequentially; each transport attempt allows 5 s connect + 8 s read, and the QL asks
   Overpass for `[timeout:8]` — but the surrounding `PlaceSearch` 6 s `withTimeoutOrNull` aborts
   the whole `search` call before a slow first mirror's 8 s could ever be reached, so mirrors 2
   and 3 are often never tried. A second attempt (retry) repeats the same story.
4. **Overpass overload by design.** One around-query per keystroke-debounce over 15 km with
   `out tags center min(4×limit, 200)` (`outCap` :119-120, `OUT_CAP_FACTOR=4`, `MAX_OUT_CAP=200`)
   against free public mirrors that rate-limit (429, gateway errors are explicitly handled at
   :179, :103-106) and §"demo server" policy of Photon ("occasional searches" — see §1.4).
5. **Nominatim runs on every ≥3-char query, including category queries** (`PlaceSearch.kt:79-84`),
   adding load and a third parallel request class with a 6 s budget, despite never being
   category-aware.
6. **Panel text/ranking cost is negligible** — `PlaceRanking` is pure in-memory (`nav/PlaceRanking.kt`).

### 1.4 Concrete failure modes for `station service`

Walk-through with the real code:

- `SearchCategories.match("station service")` → `fuel` (`keywords` at `SearchCategories.kt:37-42`).
  `isPureCategoryQuery("station service")` is true (variant of keyword, :484-490), so Overpass gets
  **only** `nwr["amenity"="fuel"](around:15000,…)` — the tag mapping the review asks for already
  exists on the Overpass side.
- **Photon** receives `q=station+service&limit=15&lang=fr&osm_tag=amenity%3Afuel&lat=…&lon=…`
  (`PhotonClient.kt:53-71`). Per Photon's API docs (fetched 2026-12-22,
  `docs/api-v1.md`): "to search for all places named `berlin` with tag of `tourism=museum`, one
  should construct url as follows: `/api?q=berlin&osm_tag=tourism:museum`". `osm_tag` is a filter
  applied **on top of** the `q` full-text match; `q` is mandatory unless using the newer
  `include`/`exclude` category filters. `osm_tag` is also marked *deprecated* in the docs.
  Consequence: Photon only returns `amenity=fuel` features whose indexed text matches "station
  service" (e.g. a POI literally named "Station Service …"), not `TotalEnergies`, `Leclerc`,
  `Intermarché` fuel points whose `name`/`brand` does not contain the phrase. That is exactly the
  reported miss. (Verified from Photon's docs; the live demo response itself was not queried in
  this session — see §7.)
- **How the miss shows up even when Overpass answers:** Photon results and Overpass results are
  merged and scored by `PlaceRanking.score` (`PlaceRanking.kt:78-114`): a POI earns
  `CATEGORY_POI_BONUS = 400` + `POI_BONUS = 80` (`:40`, `:80`), minus distance (1 pt/km, capped at
  100 km, `:42-44`). A street/town whose *name* literally contains "station service" earns
  `CONTAINS_BONUS 350` + kind bonus (or `PREFIX_BONUS 600`), so a literal name match outranks a
  highlighted fuel station (`PlaceRankingTest.kt:118-133` pins this "literal name first" rule).
  And when Overpass is slow/timed out/failed, only Photon flavours remain — few stations.
- **Other French gaps** in the current keyword table (review requirement vs `SearchCategories.kt`):
  `gazole` and `diesel` are absent from `fuel` (:37-42); `garage`, `dépanneur`, `camping`,
  `aéroport` have no category at all (grep of `SearchCategories.kt`); `poste` also matches
  "poste de secours" (first-aid) because only whole-word containment is checked (:492-496);
  postcode/`à proximité`/`près de` words are not stripped — `"station service à proximité"` is
  classified correctly by substring (whole-word match inside the padded query) but the extra words
  make it "not pure" and add a dead full-text clause to Overpass and a longer `q` to Photon.
- **Brand-only / unnamed stations:** Overpass parsing already falls back `name → brand →
  operator → ref → category label` (`OverpassPoiClient.kt:244`, test
  `OverpassPoiClientTest.kt:151-167`), but Photon's `parseResponse` has **no** brand fallback
  (`PhotonClient.kt:102-128`): a brand-only fuel station from Photon is titled with its kind
  (`kindLabel`) instead of the brand. And supermarket forecourt stations are often mapped only on
  the supermarket polygon or missing `amenity=fuel` entirely → neither source finds them.
- **Photon demo-server policy** (fetched 2026-12-22 from `komoot/photon` README): "It is okay to
  also use this server in projects where you have very occasional searches to make. For anything
  else, please set up your own instance." RadarWay queries it on every debounced keystroke for
  every user — a policy/availability risk, not a code bug.

### 1.5 Tests that pin today's behaviour (must be updated deliberately, not deleted blindly)

| File | What it pins |
|---|---|
| `app/src/test/java/com/radarway/app/nav/PlaceSearchTest.kt` | retry-on-empty for each source (`:58-80`, `:82-105`, `:155-172`, `:174-195`); failing source retried once (`:107-129`); no retry when first attempt non-empty (`:131-153`); short query calls nothing (`:197-228`); skipped sources not counted failed (`:230-258`); `PlaceSearch` ctor signature (`:51-56`) |
| `…/nav/SearchCategoriesTest.kt` | exact FR/EN keyword→category map (`:17-115`), accents/plurals (`:118-132`), longest-match (`:135-155`), extra-word queries (`:158-166`), brand queries return `null` (`:169-180`), **exact 38 categories** (`:258`) and the literal Overpass fragment of every category (`:193-234`), `photonTag` regex `[a-z_]+:[a-z_]+` (`:237-254`) |
| `…/nav/OverpassPoiClientTest.kt` | QL shape, `[timeout:8]`, `out tags center`, `around` clauses, endpoint fallback (`:184-208`, `:401-427`), category tag-only query (`:228-236`, `:252-269`), category+text union (`:238-250`), corridor sampling and multi-clause corridor query (`:325-399`), parse name fallback (`:103-167`) |
| `…/nav/PhotonClientTest.kt` | URL contains `q`, `lang=fr`, `lat/lon`, `limit` and `osm_tag` for category queries (`:43-70`), `osm_tag` kept with extra words (`:72-77`), no `osm_tag` for named/brand queries (`:79-85`), deterministic URL (`:87-96`), response parsing/kind mapping (`:106-158`) |
| `…/nav/PlaceRankingTest.kt` | scoring constants, city-over-POI, category POI bonus (`:96-115`), **literal name still beats category POI** (`:117-133`), dedupe radii (`:141-163`) |
| `…/nav/GeocodingClientTest.kt` | Nominatim URL/parsing (not read in detail; unchanged by this design) |

History context (`docs/SUMMARY.md`): Photon became primary search in v0.7 (`:212-214`, 300 ms
debounce), POI coverage with Photon was already reported thin (`:254`, `:403-405`), Overpass was
added in v0.10 (`:94`), `SearchCategories` + corridor search in v0.12 (`:75`), and the retry /
`SearchOutcome` layer in v0.14 (`:64`).

---

## 2. Proposed architecture

### 2.1 Components

| Component | File (new / changed) | Pure JVM-testable? | Responsibility |
|---|---|---|---|
| `SearchText` | new `nav/SearchText.kt` | yes | accent/case folding (NFD + strip marks, `œ→oe`, `æ→ae`), lowercase, punctuation→space, whitespace collapse, LIKE-escape, filler stripping. Single implementation used by router, index reader, ingestion parity tests |
| `FrenchSynonyms` | new `nav/FrenchSynonyms.kt` | yes | the category table: `id`, French label, structured `OsmTag(key, values)`, normalized FR/EN terms, optional guard phrases (`poste de secours`) |
| `IntentRouter` | new `nav/IntentRouter.kt` | yes | `route(raw: String): SearchIntent` — `Category(categoryIds, nameFilter?, locationHint?, explicitRadiusM?)`, `Named(text)`, `TooShort` |
| `PoiIndex` (interface) | new `nav/PoiIndex.kt` | yes | `queryCategory`, `queryCategoryAlong`, `searchByName`, `status()`; `NoPoiIndex` object for "not installed" |
| `PoiIndexQueries` | new `nav/PoiIndexQueries.kt` | yes | pure builders: bbox from (lat, lon, radius), corridor → list of bboxes, folded LIKE pattern with ESCAPE, the SQL text constants, candidate caps |
| `CorridorSampler` | extracted from `nav/OverpassPoiClient.sampleCorridor` (`:176-216`) | yes | shared by corridor index queries and tests |
| `SqlitePoiIndex` | new `data/SqlitePoiIndex.kt` (Android glue) | no (device test) | framework `SQLiteDatabase` (no Room, no new dependency; `minSdk 23`); opens the DB read-only, runs the queries on `Dispatchers.IO`, maps rows to `Place` |
| `PoiIndexManager` | new `data/PoiIndexManager.kt` | helpers yes, I/O no | first-run download, sha-256 verification, atomic swap, weekly update check, delete index; reuses `UpdateDownloader` |
| `PlaceSearch` | changed `nav/PlaceSearch.kt` | yes | routes the query, picks local index vs Photon vs legacy Overpass, merges & ranks |
| `PlaceRanking` | changed `nav/PlaceRanking.kt` | yes | accepts the matched category id from the router instead of calling `SearchCategories.match` again (`:103`); category queries become distance-first when results come from the index |
| `AppSettings` | changed `core/AppSettings.kt` | yes | `offlinePoiIndexEnabled: Boolean = true`, `poiIndexReleasePrefix = "poi-fr-"`, `poiIndexWifiOnly = true`, `lastPoiIndexCheckEpochMs` |
| `SearchCategories` | kept as-is initially, later a thin view over `FrenchSynonyms` | yes | parity for ingestion filters (`overpassFilter` → osmium expressions) |

### 2.2 Data flow

```
user types ──300 ms debounce──► IntentRouter.route(text)
                                  │
        ┌─────────────────────────┼──────────────────────────────────┐
        ▼                         ▼                                  ▼
  Category(ids,              Category + locationHint          Named(text)
  nameFilter?, hint?)        (e.g. "pharmacie près de Sens")   ("Sens", "14 rue…",
        │                         │                             "TotalEnergies")
        │                         ├─ one Photon call for the hint       │
        │                         │  (limit 1, biased near user)         │
        │                         ▼                                      ▼
        │                   resolve hint → LatLon            ┌── Photon (primary, concurrent)
        │                                                      ├── local index searchByName
        ▼                                                      │   (radius 15 km, text_norm LIKE)   [optional]
  index installed? ── no ──► LEGACY path (Photon + Nominatim + Overpass, unchanged)
        │ yes
        ▼
  SqlitePoiIndex.queryCategory(ids, near, 15_000, cap=400)     if corridor active:
  or queryCategoryAlong(ids, corridor, 2_000, cap=800)         per-sample bboxes → dedupe
        │
        ├─ nameFilter != null → keep rows whose text_norm LIKE %filter%  (accent-folded)
        ├─ 0 rows & nameFilter != null → drop nameFilter retry
        ├─ 0 rows after both → Photon(full text) as fallback (non-empty → return)
        ▼
  Kotlin: exact haversine / distance-to-corridor filter → PlaceRanking.rank(intent, near, places, 12)
        ▼
  SearchOutcome(places, anySourceSucceeded, allSourcesFailed)
```
Network calls for a category query **with the index installed: zero** (except an optional single
Photon call when the query contains a location hint). Named/address queries keep Photon (+
Nominatim fallback, or Géoplateforme BAN — open question Q3). Live Overpass is **never** called
when the index is present; it is only the legacy fallback when the flag is on and no DB exists.

### 2.3 What runs on device vs build time

On device: intent routing (pure Kotlin, µs), SQLite bbox+category query (ms), haversine filter and
ranking (ms), optional Photon HTTP for named queries and location hints; index download/update on
Wi-Fi. Build time (CI/desktop, Python + osmium): PBF download, category filtering, SQLite build
with R*Tree, sha-256, release upload.

### 2.4 Migration / back-compat strategy

- **Feature flag** `AppSettings.offlinePoiIndexEnabled` (default `true`). Effective only when
  `PoiIndex.status().available` is true (file present, `PRAGMA user_version` = supported schema,
  `meta.schema_version` matches). Otherwise `PlaceSearch` runs the exact current code path —
  existing behaviour and tests keep passing.
- **No index yet (fresh install, offline, download declined):** category queries fall back to
  the legacy path (Photon+Nominatim+Overpass) until the next launch; or, if the product decision
  is "no public Overpass ever" (open question Q1), fall back to Photon only and accept lower
  category recall until the DB is downloaded. Recommended: keep Overpass behind the flag only for
  the transition releases, then delete it (step 7).
- **Rollback:** deleting `filesDir/poi/poi-index.db` (or turning the flag off) restores the old
  path immediately; the manager keeps the previous DB until the new one passes
  `PRAGMA integrity_check` + `meta.data_date` read.
- **Corrupt/partial download:** `.part` file + sha-256 + `PRAGMA integrity_check` before rename;
  any failure leaves the old DB untouched.
- **`SearchOutcome` semantics:** local index present and empty → `anySourceSucceeded = true`,
  `allSourcesFailed = false` → UI shows `Nothing found for "…"` (`NavigationScreen.kt:445`), not
  "Search failed — check your connection" (`:442`).

---

## 3. On-device SQLite index — exact schema

### 3.1 DDL (schema version 1)

```sql
PRAGMA page_size = 4096;
PRAGMA journal_mode = DELETE;      -- single-file, read-only on device
PRAGMA user_version = 1;           -- schema version checked by SqlitePoiIndex

CREATE TABLE meta (
  key   TEXT PRIMARY KEY NOT NULL,
  value TEXT NOT NULL
) WITHOUT ROWID;
-- rows written by the builder:
--   schema_version = '1'
--   data_date      = '2026-12-20'            (Geofabrik extract date, ISO-8601)
--   source         = 'geofabrik france-latest.osm.pbf'
--   generator      = 'radarway-search-index 1.0'
--   poi_count      = '<n>'
--   license        = 'ODbL-1.0 (© OpenStreetMap contributors)'

CREATE TABLE categories (
  id       INTEGER PRIMARY KEY,
  code     TEXT    NOT NULL UNIQUE,   -- 'fuel', 'charging', 'parking', 'pharmacy', …
  label_fr TEXT    NOT NULL           -- 'Station service', 'Pharmacie', …
);

CREATE TABLE pois (
  id        INTEGER PRIMARY KEY,      -- rowid; referenced by pois_rtree & poi_categories
  osm_type  TEXT    NOT NULL CHECK (osm_type IN ('n','w','r')),
  osm_id    INTEGER NOT NULL,
  name      TEXT    NOT NULL DEFAULT '',
  name_norm TEXT    NOT NULL DEFAULT '',  -- SearchText.fold(name)
  brand     TEXT    NOT NULL DEFAULT '',
  operator  TEXT    NOT NULL DEFAULT '',
  address   TEXT    NOT NULL DEFAULT '',  -- "12 rue X, 89100 Sens" or '' (best effort)
  lat       REAL    NOT NULL,
  lon       REAL    NOT NULL,
  text_norm TEXT    NOT NULL DEFAULT '',  -- fold(name + ' ' + brand + ' ' + operator + ' ' + address)
  tags      TEXT    NOT NULL DEFAULT '{}',-- compact JSON, whitelisted keys only (see below)
  UNIQUE (osm_type, osm_id)
);

CREATE TABLE poi_categories (
  poi_id      INTEGER NOT NULL REFERENCES pois(id),
  category_id INTEGER NOT NULL REFERENCES categories(id),
  PRIMARY KEY (category_id, poi_id)
) WITHOUT ROWID;

-- Spatial index (coordinates in degrees; points only => min = max)
CREATE VIRTUAL TABLE pois_rtree USING rtree(
  id,
  min_lat, max_lat,
  min_lon, max_lon
);

CREATE TRIGGER pois_ai AFTER INSERT ON pois BEGIN
  INSERT INTO pois_rtree(id, min_lat, max_lat, min_lon, max_lon)
  VALUES (new.id, new.lat, new.lat, new.lon, new.lon);
END;
CREATE TRIGGER pois_ad AFTER DELETE ON pois BEGIN
  DELETE FROM pois_rtree WHERE id = old.id;
END;
CREATE TRIGGER pois_au AFTER UPDATE OF lat, lon ON pois BEGIN
  UPDATE pois_rtree SET min_lat = new.lat, max_lat = new.lat,
                        min_lon = new.lon, max_lon = new.lon
  WHERE id = new.id;
END;

CREATE INDEX idx_pois_name_norm ON pois(name_norm);   -- prefix searches / dedupe aids
CREATE INDEX idx_pois_osm        ON pois(osm_id);
CREATE INDEX idx_pois_lat_lon    ON pois(lat, lon);   -- fallback if R*Tree is unavailable
```

Optional keyword index (only if LIKE timings are unacceptable, see §3.4):

```sql
CREATE VIRTUAL TABLE pois_fts USING fts4(text_norm, tokenize=simple);
-- rowid = pois.id; populated by the builder after pois inserts (no triggers)
```

`tags` whitelist (JSON object, keys absent when empty): `name`, `brand`, `operator`, `ref`,
`addr:housenumber`, `addr:street`, `addr:postcode`, `addr:city`, `opening_hours`, `phone`,
`website`, `wheelchair`, `fuel:diesel`, `fuel:octane_95`, `fuel:e10`, `fuel:e85`, `fuel:lpg`,
`fuel:adblue`, `charging:output`, `socket:*` (one summary key `sockets`), `station`, `operator:wikidata`?
(no — keep it minimal; target ≤ 120 bytes typical).

### 3.2 Optional fuel tables (government dataset, §5.4)

```sql
CREATE TABLE fuel_stations (
  id            TEXT PRIMARY KEY,      -- prix-carburants station id
  poi_id        INTEGER REFERENCES pois(id),   -- null when no OSM POI matched
  brand         TEXT NOT NULL DEFAULT '',
  name          TEXT NOT NULL DEFAULT '',
  address       TEXT NOT NULL DEFAULT '',
  postcode      TEXT NOT NULL DEFAULT '',
  city          TEXT NOT NULL DEFAULT '',
  lat           REAL NOT NULL,
  lon           REAL NOT NULL,
  updated_at    TEXT NOT NULL,         -- ISO-8601 timestamp from the feed
  automated_24h INTEGER NOT NULL DEFAULT 0,
  services_json TEXT NOT NULL DEFAULT '[]'
);
CREATE VIRTUAL TABLE fuel_stations_rtree USING rtree(id, min_lat, max_lat, min_lon, max_lon);
CREATE TABLE fuel_prices (
  station_id  TEXT NOT NULL REFERENCES fuel_stations(id) ON DELETE CASCADE,
  fuel        TEXT NOT NULL,           -- 'gazole','sp95','sp98','e10','e85','gplc'
  price_eur_l REAL,                    -- NULL when unavailable
  updated_at  TEXT NOT NULL,
  PRIMARY KEY (station_id, fuel)
) WITHOUT ROWID;
CREATE TABLE fuel_poi_link (
  poi_id     INTEGER PRIMARY KEY REFERENCES pois(id),
  station_id TEXT NOT NULL REFERENCES fuel_stations(id),
  method     TEXT NOT NULL             -- 'link' | 'proximity80m' | 'brand+proximity250m'
) WITHOUT ROWID;
```

Fuel rows are tiny (~11 k stations, ≤ 6 prices each → ~3 MB, not compressed in the size estimate
below). Because prices change daily, recommend a **separate small `fuel-prices.db`** refreshed
daily (see §6 step 8), not baked into the monthly POI index.

### 3.3 On-disk size estimate for France

**These are estimates**, not measurements (the extract was not downloaded in this session; counts
should be replaced by `SELECT COUNT(*) FROM pois` after the first real build).

Per-row assumption (SQLite 4 KiB pages, ~15 % page overhead, average strings):

| Part | Bytes / POI |
|---|---|
| `pois` fixed columns (rowid, osm_type, osm_id, lat, lon, small ints) | ~70 |
| strings `name`+`name_norm`+`brand`+`operator`+`address`+`text_norm` (avg ~60 chars; 30–40 % of fuel POIs unnamed) | ~90 |
| `tags` JSON (whitelist, ≤ 8 keys) | ~70 |
| `pois_rtree` row | ~48 |
| `poi_categories` row (avg 1.2 categories/POI) | ~12 |
| indexes (`name_norm`, `osm_id`, `lat,lon`) | ~60 |
| **total** | **~350 B / POI** |

Estimated counts for metropolitan France (order of magnitude from tag density, to be verified):

| Tier | Categories | Est. POIs | Est. DB size |
|---|---|---|---|
| A — driving-relevant core (`fuel` 12k, `charging` 45k, `parking` 110k, `pharmacy` 22k, hospital/clinic 6k, doctors/dentist 40k, veterinary 5k, toilets 25k, supermarket 22k, bakery/pastry 35k, convenience 25k, car_wash 10k, car_repair/tyres/parts 25k, post 12k, atm+bank 55k, police 5k, fire 6k, townhall 35k, train_station 3k, hotel 30k, camp_site 8k, aerodrome 0.7k) | ~0.54 M | **~170–210 MB** |
| B — dense / optional (restaurant 130k, fast_food 45k, cafe/bar 60k, tobacco 25k, education 35k, museum/attraction 15k, `historic` all 80k, sport 35k, park/garden 50k, hardware 5k, laundry 6k, hairdresser/beauty 45k, butcher 18k, florist 8k, clothes 30k, market 6k, `highway=bus_stop` 250k) | ~0.84 M | **~250–300 MB** |
| A + B | ~1.38 M | **~430–520 MB** |

Compressed release asset (`zstd -19` or `gzip -9`): expect roughly 25–35 % of raw, i.e.
**~55–75 MB (Tier A)** and **~120–175 MB (Tier A+B)** download, with a peak of 2× the DB size on
disk during an update (download + unpack before swap). `bus_stop` (~250 k rows) and `historic`
(~80 k) are the two biggest single contributors; Tier A for v1 and Tier B behind a settings
toggle (or regional packs) is the recommended split.

### 3.4 Example queries

**(a) Radius query** — e.g. `station service` around Sens (48.1972, 3.2833), 15 km. Bbox computed
in Kotlin (`PoiIndexQueries.bbox`): `dLat = r/111_320`, `dLon = r/(111_320 · cos(lat0))`.

```sql
SELECT p.id, p.osm_type, p.osm_id, p.name, p.brand, p.operator, p.address, p.lat, p.lon, p.tags
FROM pois_rtree r
JOIN pois p            ON p.id = r.id
JOIN poi_categories pc ON pc.poi_id = p.id
WHERE r.max_lat >= :minLat AND r.min_lat <= :maxLat
  AND r.max_lon >= :minLon AND r.min_lon <= :maxLon
  AND pc.category_id = :categoryId
LIMIT :candidateCap;          -- 400 for 12 results at 15 km; Kotlin filters exact radius + sorts
```

Tighten in SQL (equirectangular, no trig functions needed — SQLite's math functions are not
guaranteed on `minSdk 23`):

```sql
  AND (
    (p.lat - :lat0) * (p.lat - :lat0)
    + ((p.lon - :lon0) * :cosLat0) * ((p.lon - :lon0) * :cosLat0)
  ) <= :radiusDeg2            -- (:radiusM / 111_320.0)^2, :cosLat0 precomputed in Kotlin
```

**(b) Along-route bbox query** — corridor sampled by `CorridorSampler` every 2 000 m, each sample
becomes one bbox; query all boxes in one statement (or a `TEMP TABLE route_boxes` created per
call), then exact point-to-polyline distance in Kotlin:

```sql
WITH boxes(min_lat, max_lat, min_lon, max_lon) AS (
  VALUES (?,?,?,?), (?,?,?,?), …
)
SELECT DISTINCT p.id, p.osm_type, p.osm_id, p.name, p.brand, p.operator, p.address, p.lat, p.lon, p.tags
FROM boxes b
JOIN pois_rtree r ON r.max_lat >= b.min_lat AND r.min_lat <= b.max_lat
                 AND r.max_lon >= b.min_lon AND r.min_lon <= b.max_lon
JOIN pois p            ON p.id = r.id
JOIN poi_categories pc ON pc.poi_id = p.id
WHERE pc.category_id = :categoryId;
```

To keep SQLite's variable limit (999 on older Android builds) safe for long routes, create
`CREATE TEMP TABLE route_boxes(min_lat REAL, max_lat REAL, min_lon REAL, max_lon REAL)` once per
connection and `INSERT` the samples (chunked), then join it. `boxes` is then capped in Kotlin by
nearest-sample distance and `limit`.

**(c) Accent-folded name filter** — `boulangerie Marie` → category `bakery`, nameFilter `marie`:

```sql
SELECT p.*
FROM pois_rtree r
JOIN pois p            ON p.id = r.id
JOIN poi_categories pc ON pc.poi_id = p.id
WHERE r.max_lat >= :minLat AND r.min_lat <= :maxLat
  AND r.max_lon >= :minLon AND r.min_lon <= :maxLon
  AND pc.category_id = :categoryId
  AND p.text_norm LIKE '%' || :foldedTerm || '%' ESCAPE '\';
```

`:foldedTerm` is produced by `SearchText.fold` + escaping `\`, `%`, `_` (`ESCAPE '\'`). Because
`name_norm`/`text_norm` are already folded by the same function ("Pâtisserie" → "patisserie",
"Épicerie" → "epicerie", "Cœur" → "coeur"), the index never needs SQLite's ICU/`lower()`.
Always scope the LIKE with the spatial bbox (a full-table LIKE over 1.4 M rows costs hundreds of
ms on a phone; inside a 15 km box it scans a few hundred rows). Optional FTS4 variant:

```sql
SELECT p.* FROM pois_fts f
JOIN pois p            ON p.id = f.rowid
JOIN poi_categories pc ON pc.poi_id = p.id
WHERE pois_fts MATCH :ftsQuery          -- e.g. "boulangerie* marie*"
  AND pc.category_id = :categoryId
  AND p.lat BETWEEN :minLat AND :maxLat AND p.lon BETWEEN :minLon AND :maxLon;
```

**(d) Brand / unnamed-station lookup** — `totalenergies` / `leclerc` named query against the
index (`text_norm` = name+brand+operator folded), scoped to the radius, plus optional join to
`fuel_poi_link`/`fuel_prices` for the price label.

---

## 4. French synonym dictionary

### 4.1 Normalisation rules (`nav/SearchText.kt`)

```kotlin
object SearchText {
    // NFD → strip \p{M}; then ligatures & letters NFD does not decompose; lowercase; non-alnum → space; collapse
    private val MARKS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val LIGATURES = mapOf('œ' to "oe", 'æ' to "ae", 'ß' to "ss")

    fun fold(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(nfd.length)
        for (ch in nfd) {
            val rep = LIGATURES[ch.lowercaseChar()]
            if (rep != null) sb.append(rep) else sb.append(ch)
        }
        return sb.toString().replace(MARKS, "").lowercase(Locale.ROOT)
    }

    fun normalize(input: String): String = fold(input).replace(NON_ALNUM, " ").trim()

    /** Remove request fillers; returns the remaining tokens and whether a "near me" hint was present. */
    fun stripFillers(normalized: String): FillerResult { … }

    /** Escape %, _ and \ for `LIKE ? ESCAPE '\'`. */
    fun likeTerm(normalized: String): String =
        normalized.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
```

Filler phrases removed (whole words, before category matching):

- proximity / self-reference: `a proximite`, `pres de moi`, `autour de moi`, `a cote`,
  `a cote de moi`, `proche de moi`, `le plus proche`, `les plus proches`, `au plus proche`,
  `dans le coin`, `du coin`, `near me`, `nearby`, `around me`, `closest`
- opening the "location hint" branch (not a name filter): `pres de`, `pres du`, `pres d`,
  `a cote de`, `vers`, `du cote de`, `near`, `vers le` → everything after it is a place hint to
  geocode once via Photon (e.g. `pharmacie pres de Sens` → category `pharmacy`, hint `"Sens"`).
- leading politeness/article fillers dropped only when they leave a non-empty remainder:
  `je cherche`, `trouve moi`, `trouver`, `ou est`, `un`, `une`, `des`, `le`, `la`, `les`, `de`,
  `du`, `d`, `l`.

### 4.2 Ready-to-use Kotlin structure

```kotlin
// nav/FrenchSynonyms.kt
data class OsmTag(val key: String, val values: List<String> = emptyList()) {
    /** Osmium tags-filter expression, e.g. "nwr/amenity=fuel" or "nwr/shop=bakery,pastry". */
    fun osmiumExpr(): String =
        if (values.isEmpty()) "nwr/$key" else "nwr/$key=${values.joinToString(",")}"
    /** Overpass QL fragment used today by SearchCategories, e.g. '["amenity"="fuel"]'. */
    fun overpassFilter(): String =
        if (values.isEmpty()) """["$key"]"""
        else if (values.size == 1) """["$key"="${values[0]}"]"""
        else """["$key"~"^(${values.joinToString("|")})$"]"""
}

data class SynonymCategory(
    val id: String,                      // stable id, same as SearchCategories.id
    val labelFr: String,                 // 'Station service'
    val osmTags: List<OsmTag>,           // primary filter + extra unions (was overpassFilter/extraOverpassFilters)
    val terms: List<String>,             // raw French/English terms; normalized at init via SearchText.normalize
    val guards: List<String> = emptyList() // phrases that must NOT resolve to this category (e.g. "poste de secours")
)

object FrenchSynonyms {
    val ALL: List<SynonymCategory> = listOf(
        SynonymCategory(
            id = "fuel",
            labelFr = "Station service",
            osmTags = listOf(
                OsmTag("amenity", listOf("fuel")),
                // supermarket forecourts tagged on the shop instead of a separate fuel POI
                OsmTag("shop", listOf("supermarket", "convenience")) // widened by the router only with fuel terms
            ),
            terms = listOf(
                "station service", "station services", "station de service", "station-service",
                "station essence", "station d essence", "station a essence", "pompe a essence",
                "pompe essence", "essence", "carburant", "carburants", "gazole", "gasoil",
                "diesel", "fuel", "gas", "gas station", "gasoline", "petrol", "petrol station",
                "sp95", "sp98", "e10", "e85", "gpl", "aire de service", "aire de repos"
            )
        ),
        SynonymCategory(
            id = "charging",
            labelFr = "Borne de recharge",
            osmTags = listOf(OsmTag("amenity", listOf("charging_station"))),
            terms = listOf(
                "borne", "bornes", "borne recharge", "borne de recharge", "bornes recharge",
                "bornes de recharge", "recharge", "rechargement", "recharge electrique",
                "borne electrique", "bornes electriques", "electrique", "vehicule electrique",
                "voiture electrique", "station de recharge", "superchargeur", "supercharger",
                "charging", "charging station"
            )
        ),
        SynonymCategory("parking", "Parking", listOf(OsmTag("amenity", listOf("parking"))),
            listOf("parking", "parkings", "stationnement", "park", "parking lot", "parking public",
                "parc de stationnement", "aire de stationnement", "parking relais", "park and ride")),
        SynonymCategory("pharmacy", "Pharmacie", listOf(OsmTag("amenity", listOf("pharmacy"))),
            listOf("pharmacie", "pharmacies", "pharmacy", "drugstore", "chemist", "pharmacie de garde")),
        SynonymCategory("hospital", "Hôpital / clinique",
            listOf(OsmTag("amenity", listOf("hospital", "clinic"))),
            listOf("hopital", "hopitaux", "hospital", "clinique", "clinics", "urgences", "chu",
                "centre hospitalier", "emergency room")),
        SynonymCategory("doctors", "Médecin",
            listOf(OsmTag("amenity", listOf("doctors", "dentist"))),
            listOf("docteur", "docteurs", "medecin", "medecins", "doctor", "doctors",
                "cabinet medical", "generaliste", "dentiste", "dentistes", "dentist")),
        SynonymCategory("veterinary", "Vétérinaire", listOf(OsmTag("amenity", listOf("veterinary"))),
            listOf("veterinaire", "veterinaires", "vet", "veterinary", "clinique veterinaire")),
        SynonymCategory("toilets", "Toilettes publiques", listOf(OsmTag("amenity", listOf("toilets"))),
            listOf("toilette", "toilettes", "toilet", "toilets", "wc", "restroom", "sanitaires",
                "toilette publique", "toilettes publiques")),
        SynonymCategory("bakery", "Boulangerie",
            listOf(OsmTag("shop", listOf("bakery", "pastry"))),
            listOf("boulangerie", "boulangeries", "boulanger", "bakery", "pain", "patisserie",
                "patisseries", "pastry", "viennoiserie")),
        SynonymCategory("supermarket", "Supermarché",
            listOf(OsmTag("shop", listOf("supermarket"))),
            listOf("supermarche", "supermarches", "supermarket", "hypermarche", "hypermarches",
                "grande surface", "grandes surfaces", "superstore")),
        SynonymCategory("convenience", "Supérette / épicerie",
            listOf(OsmTag("shop", listOf("convenience", "grocery", "general"))),
            listOf("epicerie", "epiceries", "superette", "superettes", "convenience",
                "convenience store", "magasin", "alimentation", "alimentation generale",
                "grocery", "epicier", "proxi", "proxy")),
        SynonymCategory("restaurant", "Restaurant",
            listOf(OsmTag("amenity", listOf("restaurant"))),
            listOf("restaurant", "restaurants", "resto", "restauration", "manger", "pizzeria",
                "pizza", "kebab", "tacos", "sushi", "brasserie", "creperie", "burger", "grill")),
        SynonymCategory("fast_food", "Restauration rapide",
            listOf(OsmTag("amenity", listOf("fast_food"))),
            listOf("fast food", "fastfood", "snack", "snacks", "mcdo", "mcdonald", "kfc",
                "burger king", "subway", "quick", "drive", "a emporter")),
        SynonymCategory("cafe_bar", "Café / bar",
            listOf(OsmTag("amenity", listOf("cafe", "bar", "pub"))),
            listOf("cafe", "cafes", "bar", "bars", "pub", "pubs", "bistrot", "bistro",
                "salon de the", "coffee", "cafeteria")),
        SynonymCategory("tobacco_press", "Tabac / presse",
            listOf(OsmTag("shop", listOf("tobacco", "newsagent", "kiosk"))),
            listOf("tabac", "tabacs", "buraliste", "buralistes", "presse", "bar tabac",
                "kiosque", "kiosk", "journaux", "maison de la presse")),
        SynonymCategory("hotel", "Hôtel",
            listOf(OsmTag("tourism", listOf("hotel", "guest_house", "motel", "hostel"))),
            listOf("hotel", "hotels", "auberge", "motel", "hostel", "auberge de jeunesse",
                "chambre d hote", "gite", "gites", "bed and breakfast", "hebergement")),
        SynonymCategory("camping", "Camping",
            listOf(OsmTag("tourism", listOf("camp_site", "caravan_site"))),
            listOf("camping", "campings", "camping car", "camping-car", "aire de camping car",
                "camp site", "campsite", "caravane")),
        SynonymCategory("atm", "Distributeur",
            listOf(OsmTag("amenity", listOf("atm"))),
            listOf("distributeur", "distributeurs", "distributeur de billets", "atm", "dab",
                "cash", "retrait", "retrait d argent", "billets")),
        SynonymCategory("bank", "Banque", listOf(OsmTag("amenity", listOf("bank"))),
            listOf("banque", "banques", "bank", "agence bancaire")),
        SynonymCategory("car_wash", "Lavage auto",
            listOf(OsmTag("amenity", listOf("car_wash"))),
            listOf("lavage", "lavage auto", "station de lavage", "car wash", "carwash",
                "laverie auto", "nettoyage auto")),
        SynonymCategory("car_repair", "Garage / dépanneur",
            listOf(
                OsmTag("shop", listOf("car_repair", "tyres", "car_parts")),
                // towing is weakly tagged in OSM; these catch the common depanneur tags
                OsmTag("service:vehicle", listOf("repair", "tyres")),
                OsmTag("emergency", listOf("yes"))          // only with car_repair terms, see router
            ),
            terms = listOf("garage", "garages", "garagiste", "mecanicien", "mecano",
                "reparation auto", "reparation voiture", "depanneur", "depannage", "depannage auto",
                "remorquage", "car repair", "mechanic", "towing", "breakdown")),
        SynonymCategory("postal", "Bureau de poste",
            listOf(OsmTag("amenity", listOf("post_office"))),
            listOf("poste", "la poste", "post office", "bureau de poste", "bureaux de poste"),
            guards = listOf("poste de secours", "poste de police", "poste electrique")),
        SynonymCategory("laundry", "Laverie",
            listOf(OsmTag("shop", listOf("laundry", "dry_cleaning"))),
            listOf("laverie", "laverie automatique", "laundromat", "laundry", "pressing",
                "dry cleaning", "teinturerie", "blanchisserie")),
        SynonymCategory("train_station", "Gare",
            listOf(OsmTag("railway", listOf("station", "halt"))),
            listOf("gare", "gares", "gare sncf", "gare ferroviaire", "train station",
                "railway station", "station de train", "train")),
        SynonymCategory("airport", "Aéroport",
            listOf(OsmTag("aeroway", listOf("aerodrome"))),
            listOf("aeroport", "aeroports", "airport", "aerodrome", "terminal")),
        // … remaining existing categories (bus_stop, education, attraction, sport, park_green,
        // hardware, hairdresser, butcher, florist, clothes, police, fire_station, town_hall,
        // cinema, library, market) copied 1:1 from SearchCategories.ALL with their osmTags.
    )
}
```

The full table is the union of the 38 existing `SearchCategories.ALL` entries
(`nav/SearchCategories.kt:32-423`) with the terms below, plus five new entries (`camping`,
`car_repair`, `airport`) and the new fuel terms (`gazole`, `gasoil`, `diesel`, `sp95`, `sp98`,
`e10`, `e85`). `SearchCategoriesTest.kt:258` (`assertEquals(38, ALL.size)`) and the
`filtersAreExpectedOverpassFragments` test must be updated with the new count/fragments.

### 4.3 Required-term coverage check

| Required French term | Category id | OSM tag(s) | Today's status |
|---|---|---|---|
| station service | fuel | `amenity=fuel` | present (`SearchCategories.kt:38`) |
| essence | fuel | `amenity=fuel` | present |
| carburant | fuel | `amenity=fuel` | present |
| gazole / diesel | fuel | `amenity=fuel` | **missing today** |
| recharge / borne / électrique | charging | `amenity=charging_station` | present (`:45-56`) |
| pharmacie | pharmacy | `amenity=pharmacy` | present (`:111-117`) |
| parking | parking | `amenity=parking` | present (`:57-66`) |
| supermarché | supermarket | `shop=supermarket` | present (`:88-98`) |
| boulangerie | bakery | `shop=bakery,pastry` | present (`:78-87`) |
| restaurant | restaurant | `amenity=restaurant` | present (`:149-159`) |
| hôpital | hospital | `amenity=hospital,clinic` | present (`:118-127`) |
| médecin | doctors | `amenity=doctors,dentist` | present (`:128-138`) |
| garage / dépanneur | car_repair | `shop=car_repair,tyres,car_parts` | **missing today** |
| laverie | laundry (auto → car_wash) | `shop=laundry,dry_cleaning` | present (`:293-302`) |
| banque | bank | `amenity=bank` | present (`:213-219`) |
| tabac | tobacco_press | `shop=tobacco,newsagent,kiosk` | present (`:182-191`) |
| poste | postal | `amenity=post_office` | present (`:230-238`); guard `poste de secours` added |
| gare | train_station | `railway=station,halt` | present (`:344-353`) |
| aéroport | airport | `aeroway=aerodrome` | **missing today** |
| hôtel | hotel | `tourism=hotel,guest_house,motel,hostel` | present (`:192-202`) |
| camping | camping | `tourism=camp_site,caravan_site` | **missing today** |

### 4.4 Intent router (`nav/IntentRouter.kt`)

```kotlin
sealed interface SearchIntent {
    data object TooShort : SearchIntent
    data class Named(val text: String) : SearchIntent
    data class Category(
        val categoryIds: List<String>,   // longest-term category first; usually one id
        val nameFilter: String?,         // residual tokens, folded, e.g. "marie" in "boulangerie Marie"
        val locationHint: String?,       // e.g. "Sens" in "pharmacie près de Sens"
        val pure: Boolean,               // no residual tokens
    ) : SearchIntent
}

object IntentRouter {
    fun route(raw: String): SearchIntent {
        val norm = SearchText.normalize(raw)
        if (norm.length < 2) return SearchIntent.TooShort
        val (body, hint) = SearchText.splitLocationHint(norm)   // "pres de …", "a cote de …", "vers …"
        val stripped = SearchText.stripFillers(body)
        // longest whole-word term wins; guards ("poste de secours") cancel the match
        val hit = FrenchSynonyms.matchLongest(stripped)
            ?: return SearchIntent.Named(raw.trim())
        val residual = stripped.withWholeWords(hit.matchedTerm)  // remove matched term + fillers
            .trim()
        return SearchIntent.Category(
            categoryIds = listOf(hit.category.id),
            nameFilter = residual.ifEmpty { null },
            locationHint = hint,
            pure = residual.isEmpty()
        )
    }
}
```

Router rules:

1. Longest whole-word term wins (`"bar tabac"` → tobacco, `"gare routière"` → bus_stop,
   `"hôtel de ville"` → town_hall, `"laverie auto"` → car_wash, `"poste de secours"` → guard
   cancels `postal` → `Named`).
2. Residual tokens become `nameFilter` (`"boulangerie Marie"` → `bakery` +
   `"marie"`; `"station service A6"` → `fuel` + `"a6"`; `"pharmacie du centre"` → `pharmacy` +
   `"centre"`).
3. "près de / à côté de / vers `<place>`" becomes `locationHint`, resolved by one Photon call
   (limit 1), then the index is queried around that point with the normal 15 km radius.
4. No category term → `Named` (Photon + local brand/name index).
5. Brand-only queries (`Carrefour`, `Leclerc`, `TotalEnergies`, `Intermarché`, `Lidl`, `8 à 8`)
   stay `Named`; the local index adds a folded `text_norm LIKE` brand pass around the user so
   they now also find brand POIs offline instead of relying on Overpass text regexes.

---

## 5. Ingestion pipeline

### 5.1 Source data (verified 2026-12-22)

- Geofabrik France extract: `https://download.geofabrik.de/europe/france/france-latest.osm.pbf`
  — **4.8 GB**, updated daily ("all OSM data up to 13 hours ago"). The page states: *"the France
  file only contains France Metropolitaine (mainland France)"*; DOM/TOM are separate subregion
  extracts (Guadeloupe, Guyane, Martinique, Mayotte, Réunion, Saint-Pierre-et-Miquelon — the
  last one is a separate download page). v1 targets metropolitan France; DOM packs can be built
  the same way later.
- License: ODbL (© OpenStreetMap contributors) — attribution already handled by
  `data/Attribution.kt`; add the index to the About attribution text.
- Fuel prices (optional): `prix-carburants.gouv.fr` open-data feed / data.economie.gouv.fr
  dataset (exact URL + field names to be confirmed at implementation time, §7), Licence Ouverte
  / Etalab 2.0.

### 5.2 Filter commands (osmium-tool)

The filter list is generated from the single category table (§4.2) so the index and the router
can never drift. Equivalent hand-written command:

```bash
# osmium-tool ≥ 1.14; -R keeps referenced way nodes so centroids can be computed;
# -O = no history/progress noise is not needed, omit if your build differs.
osmium tags-filter france-latest.osm.pbf -R -o france-poi.osm.pbf \
  nwr/amenity=fuel,charging_station,parking,toilets,pharmacy,hospital,clinic,doctors,dentist,veterinary,restaurant,fast_food,cafe,bar,pub,atm,bank,car_wash,post_office,school,college,university,police,fire_station,townhall,cinema,library,marketplace \
  nwr/shop=bakery,pastry,supermarket,convenience,grocery,general,tobacco,newsagent,kiosk,doityourself,hardware,paint,laundry,dry_cleaning,hairdresser,beauty,butcher,seafood,deli,florist,garden_centre,clothes,shoes,fashion,department_store,car_repair,tyres,car_parts \
  nwr/tourism=hotel,guest_house,motel,hostel,museum,attraction,viewpoint,monument,camp_site,caravan_site \
  nwr/leisure=sports_centre,fitness_centre,pitch,stadium,swimming_pool,park,playground,garden \
  nwr/railway=station,halt \
  nwr/highway=bus_stop \
  nwr/aeroway=aerodrome \
  nwr/historic \
  nwr/service:vehicle=repair,tyres \
  nwr/emergency=yes

osmium fileinfo -e france-poi.osm.pbf     # sanity check: counts, bounding box
```

Notes to verify against the installed osmium version: comma-separated value lists
(`key=v1,v2`) and `-R` (`--add-referenced`) behaviour; if comma lists are unsupported, emit one
expression per value (the generator can always do that). `nwr/emergency=yes` is broad — the
`car_repair` filter only uses `emergency=yes` when combined with `shop=car_repair`/towing
terms, so in the index it is attached only to POIs that already matched `car_repair` (or
dropped if too noisy — open question Q4).

### 5.3 Python builder outline (`tools/search-index/build_poi_index.py`)

```python
#!/usr/bin/env python3
"""Build radarway-poi-fr.db from a Geofabrik France extract (filtered or raw)."""
import argparse, json, sqlite3, sys, datetime, osmium

def load_categories(path):
    # [{"id": "fuel", "label_fr": "Station service",
    #   "osm_tags": [{"key": "amenity", "values": ["fuel"]}], ...}, ...]
    return json.load(open(path, encoding="utf-8"))

def match_categories(tags, cats):
    """Return the list of category ids whose (key, values) filter matches the OSM tags."""
    out = []
    for c in cats:
        for t in c["osm_tags"]:
            v = tags.get(t["key"])
            if v is None:
                continue
            if not t["values"] or v in t["values"]:
                out.append(c["id"]); break
    return out

TAG_WHITELIST = {
    "name", "brand", "operator", "ref", "addr:housenumber", "addr:street", "addr:postcode",
    "addr:city", "opening_hours", "phone", "website", "wheelchair", "station",
    "fuel:diesel", "fuel:octane_95", "fuel:e10", "fuel:e85", "fuel:lpg", "fuel:adblue",
}

def address_of(tags):
    street = " ".join(x for x in (tags.get("addr:housenumber"), tags.get("addr:street")) if x).strip()
    city = " ".join(x for x in (tags.get("addr:postcode"), tags.get("addr:city")) if x).strip()
    return ", ".join(x for x in (street, city) if x)

class Handler(osmium.SimpleHandler):
    def __init__(self, conn, cats, counts):
        super().__init__(); self.conn = conn; self.cats = cats; self.counts = counts
        self.batch = []
    def node(self, n):
        self._emit("n", n.id, n.location.lat, n.location.lon, n.tags)
    def way(self, w):                       # needs apply_file(..., locations=True) or -R input
        pts = [nd.location for nd in w.nodes if nd.location.valid()]
        if pts:
            self._emit("w", w.id, sum(p.lat for p in pts)/len(pts),
                       sum(p.lon for p in pts)/len(pts), w.tags)
    def relation(self, r):
        # resolve member centroids via a pre-pass or osmium.osm.area(...); bounds centre fallback
        ...
    def _emit(self, otype, oid, lat, lon, tags):
        cat_ids = match_categories(tags, self.cats)
        if not cat_ids: return
        name = tags.get("name", "").strip()
        brand = tags.get("brand", "").strip()
        operator = tags.get("operator", "").strip()
        if not (name or brand or operator):
            # keep unnamed POIs: display label falls back to the category label at query time
            pass
        folded = fold(" ".join(filter(None, [name, brand, operator, address_of(tags)])))
        trimmed = {k: tags[k] for k in TAG_WHITELIST if k in tags}
        self.batch.append((otype, oid, name, fold(name), brand, operator, address_of(tags),
                           lat, lon, folded, json.dumps(trimmed, ensure_ascii=False, separators=(",", ":")),
                           cat_ids))
        if len(self.batch) >= 5000: self.flush()
    def flush(self):
        cur = self.conn.cursor()
        for (otype, oid, name, name_norm, brand, operator, addr, lat, lon, text_norm, tags, cat_ids) in self.batch:
            cur.execute("INSERT INTO pois(osm_type,osm_id,name,name_norm,brand,operator,address,lat,lon,text_norm,tags)"
                        " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                        (otype, oid, name, name_norm, brand, operator, addr, lat, lon, text_norm, tags))
            pid = cur.lastrowid
            cur.executemany("INSERT OR IGNORE INTO poi_categories(poi_id,category_id) VALUES (?,?)",
                            [(pid, CATEGORY_ROWID[c]) for c in cat_ids])
        self.conn.commit(); self.batch.clear()

def fold(s):  # MUST match nav/SearchText.fold (NFD strip marks, ligatures, lowercase)
    import unicodedata, re
    s = s.replace("œ", "oe").replace("Œ", "OE").replace("æ", "ae").replace("Æ", "AE")
    s = unicodedata.normalize("NFD", s)
    s = "".join(ch for ch in s if unicodedata.category(ch) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", s.lower()).strip()

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", required=True)          # france-poi.osm.pbf
    ap.add_argument("--categories", default="tools/search-index/categories.json")
    ap.add_argument("--out", default="build/radarway-poi-fr.db")
    ap.add_argument("--data-date", required=True)      # e.g. 2026-12-20 (from osmium fileinfo)
    args = ap.parse_args()
    conn = sqlite3.connect(args.out)
    conn.executescript(open("tools/search-index/schema.sql", encoding="utf-8").read())  # §3.1 DDL
    cats = load_categories(args.categories)
    for i, c in enumerate(cats, start=1):
        conn.execute("INSERT INTO categories(id,code,label_fr) VALUES (?,?,?)", (i, c["id"], c["label_fr"]))
    global CATEGORY_ROWID
    CATEGORY_ROWID = {c["id"]: i for i, c in enumerate(cats, start=1)}
    handler = Handler(conn, cats, {})
    handler.apply_file(args.input, locations=True)
    handler.flush()
    conn.execute("INSERT INTO meta(key,value) VALUES ('schema_version','1'),('data_date',?),"
                 "('source','geofabrik france-latest.osm.pbf'),('generator','radarway-search-index 1.0'),"
                 "('license','ODbL-1.0 (c) OpenStreetMap contributors')", (args.data_date,))
    conn.execute("INSERT INTO meta(key,value) SELECT 'poi_count', CAST(COUNT(*) AS TEXT) FROM pois")
    conn.executescript("ANALYZE; PRAGMA optimize; VACUUM;")
    conn.close()

if __name__ == "__main__":
    main()
```

(Outline only: the relation centroid pass, the pyosmium `locations=True` / `area()` API details
and the exact osmium-version flags must be verified against the installed versions — §7.
`tools/search-index/schema.sql` is the DDL from §3.1 with `PRAGMA` lines included.)

### 5.4 Fuel-price ingestion (optional, step 8)

Script `tools/search-index/build_fuel_prices.py`:

1. Download the government open-data fuel feed (`prix-carburants.gouv.fr` / data.economie.gouv.fr
   — exact endpoint and XML/CSV field names to confirm, §7); keep only stations with coordinates.
2. Build the small `fuel-prices.db` (§3.2): `fuel_stations`, `fuel_prices`, rtree.
3. Link to OSM: exact match on OSM `ref`/`brand`+name when present; else nearest
   `pois` row with `category=fuel` within **80 m** with same brand, else nearest within **250 m**
   with same brand (`fuel_poi_link.method`). Append fuel `name`/`brand`/address as display
   fallbacks for unnamed OSM rows at query time.
4. Publish as its own release asset `radarway-fuel-fr.db.gz` (+ `.sha256`), tag prefix `fuel-fr-`.
   On device, the index query for `fuel` merges `fuel_stations` within the same bbox; the UI
   shows "Gazole 1,72 € · SP95 1,79 € (maj 21/12)" only when `updated_at` is ≤ 7 days old.

### 5.5 Where the DB is published

- GitHub release on **`snassyyyVLR/RadarWay-Reskin`** (the app's existing release repo — see
  `core/AppSettings.kt:252` default update URL and `RELEASES.md:294`, read-only fine-grained PAT
  for `Contents` baked at build time as `BuildConfig.UPDATE_TOKEN`, `app/build.gradle.kts`
  `defaultConfig`).
- Tag: `poi-fr-<YYYY.MM>` (e.g. `poi-fr-2026.12`), title `POI index 2026.12`, separate from the
  APK releases (`v0.15`, …). Assets:
  - `radarway-poi-fr-2026.12.db.zst` (or `.gz`), `radarway-poi-fr-2026.12.db.zst.sha256`
  - optional `radarway-poi-fr-2026.12-meta.json` (`schema_version`, `data_date`, `poi_count`,
    `sha256`, `tier`)
- Build/publish commands:

```bash
gzip -9 -k build/radarway-poi-fr.db
sha256sum build/radarway-poi-fr.db.gz > build/radarway-poi-fr.db.gz.sha256
gh release create poi-fr-2026.12 \
  build/radarway-poi-fr.db.gz build/radarway-poi-fr.db.gz.sha256 \
  -R snassyyyVLR/RadarWay-Reskin -t "POI index 2026.12" \
  -n "OSM France extract 2026-12-20, schema v1, $(sqlite3 build/radarway-poi-fr.db 'select count(*) from pois') POIs"
```

- **Important code caveat:** `UpdateChecker.parseAssets` (`data/UpdateChecker.kt:155-169`) keeps
  **only `.apk` assets** (`if (!name.endsWith(".apk", ignoreCase = true)) continue`, line 161),
  and the app's `releases/latest` call would return the newest *any* release. The index manager
  therefore needs its own release lookup (`GET /repos/snassyyyVLR/RadarWay-Reskin/releases?per_page=30`,
  pick the newest with `tag_name` starting `poi-fr-`), not the APK `UpdateChecker`.

### 5.6 Device download / install (reuse existing patterns)

`data/PoiIndexManager.kt`:

- Lookup: `releases?per_page=30` with `Authorization: Bearer BuildConfig.UPDATE_TOKEN`
  (`Accept: application/vnd.github+json`), filter by tag prefix `poi-fr-`, pick asset
  `radarway-poi-fr-*.db.gz` + `.sha256` and its `size`/`url` (API asset URL).
- Download: reuse `UpdateDownloader.openWithRedirects(url, token)` /
  `UpdateDownloader.downloadTo(file, url, token, expectedSizeBytes)` (`data/UpdateDownloader.kt:57-114`,
  `:157-192`) — it already streams to `.part`, drops `Authorization` on cross-host redirect to the
  signed storage URL (`keepAuthAcrossRedirect` :145-149) and enforces the expected size.
- Space check before download via `StatFs(filesDir)`: need ≥ compressed + uncompressed + 10 %.
- Install: gunzip/zstd-stream to `poi-index.db.part` → verify sha-256 while streaming →
  open read-only, `PRAGMA user_version` == 1, `SELECT value FROM meta WHERE key='schema_version'`
  == 1, `PRAGMA quick_check` ok → close → `renameTo(poi-index.db)` (previous DB deleted after
  rename). Never write the DB while the app is reading it: swap at app start or after closing the
  current connection.
- Wi-Fi-only default (`ConnectivityManager`), manual "Download/Update" button in Settings, status
  line "Index France · 20/12/2026 · 0,54 M POIs · 190 Mo".

### 5.7 Update policy

- Extract cadence: monthly (Geofabrik updates daily; POI moves are slow). Build on the 1st
  weekend of the month, or when the app-side `data_date` is > 35 days old.
- App check: on app start, at most once every 7 days (`lastPoiIndexCheckEpochMs`), only on
  unmetered network unless the user taps "Check now"; never blocks search; the current DB keeps
  working while a download runs.
- Schema bump (`user_version = 2`): app ignores DBs with an unknown newer `user_version` and
  falls back to the legacy path; the manager downloads the matching schema.
- Fuel prices DB: daily check (separate small asset, `fuel-fr-<YYYY.MM.DD>`), latest wins.

---

## 6. Migration steps (small, ordered, each independently shippable)

**Step 1 — shared text & corridor helpers (pure, no behaviour change)**
- Files: new `nav/SearchText.kt`, new `nav/CorridorSampler.kt`; `OverpassPoiClient` delegates
  `sampleCorridor`/`buildTextRegex` to them (or keeps thin wrappers).
- Tests: new `SearchTextTest` (accents é/è/ê/ë, ç, œ, apostrophes `d'`, hyphens,
  `total energies` vs `TotalEnergies`, LIKE escaping, filler stripping); existing
  `OverpassPoiClientTest` unchanged and green.
- Acceptance: `gradlew testDebugUnitTest` green; no network classes touched.

**Step 2 — French synonym table + intent router**
- Files: new `nav/FrenchSynonyms.kt`, `nav/IntentRouter.kt`; `SearchCategories.match` becomes a
  delegating adapter over `FrenchSynonyms` (same results for existing queries).
- Add missing categories (`car_repair`, `camping`, `airport`) and fuel terms (`gazole`, `gasoil`,
  `diesel`, `sp95`, `sp98`, `e10`, `e85`); guard `poste de secours`.
- Tests: new `IntentRouterTest` (every required term in §4.3; `station service à proximité` →
  fuel/pure; `boulangerie Marie` → bakery + `marie`; `pharmacie près de Sens` → pharmacy +
  hint `Sens`; `Carrefour`/`TotalEnergies` → Named; `poste de secours` → Named;
  `bar tabac`, `hôtel de ville`, `laverie auto`, `gare routière` still map correctly).
  Update `SearchCategoriesTest` count (`:258`) and the fragment list for new categories.
- Acceptance: JVM tests green; no change to `PlaceSearch` yet (UI identical).

**Step 3 — offline ingestion tooling + schema**
- Files: new `tools/search-index/categories.json`, `schema.sql`, `build_poi_index.py`,
  `build_fuel_prices.py` (stub), `README.md`; new JVM test `SearchCategoriesParityTest` that
  reads `../tools/search-index/categories.json` and asserts the same ids/tags as
  `FrenchSynonyms.ALL`.
- Acceptance: run on `corse-latest.osm.pbf` (33 MB) → `sqlite3 build/radarway-corse.db
  "select count(*) from pois; pragma integrity_check"` → `ok`; `count(*) > 0`; the sample SQL in
  §3.4 returns rows for `fuel` near Ajaccio and none outside the bbox; build time < 30 s.

**Step 4 — on-device index reader**
- Files: new `nav/PoiIndex.kt`, `nav/PoiIndexQueries.kt` (pure), `data/SqlitePoiIndex.kt`
  (framework SQLite, read-only, `Dispatchers.IO`).
- Tests: `PoiIndexQueriesTest` (bbox math incl. high-latitude guard, corridor boxes count/merge,
  LIKE escaping, SQL has no interpolation); device check via emulator (`adb push` Corse DB to
  `files/poi/poi-index.db`, run a debug query or a small instrumentation test).
- Acceptance: query `fuel` 15 km around a known point returns ≥ 1 POI in < 100 ms on emulator;
  `PoiIndex.status()` reports `available=true`, `data_date`, `poi_count`; missing file →
  `available=false`.

**Step 5 — PlaceSearch integration behind flag**
- Files: `nav/PlaceSearch.kt` (new ctor params with defaults: `poiIndex: PoiIndex = NoPoiIndex`,
  `router: IntentRouter`, `remotePoi` default = existing `OverpassPoiClient()` so existing tests
  compile unchanged), `nav/PlaceRanking.kt` (rank category queries distance-first when results
  come from the index; keep old behaviour for Photon/Overpass merge), `core/AppSettings.kt`
  (`offlinePoiIndexEnabled`), `ui/NavigationScreen.kt` (pass the index; status text
  "Index local" vs legacy).
- Tests: new `PlaceSearchLocalTest` (fake `PoiIndex`): category + index → Photon and Overpass
  never called; named → Photon only (+ legacy Nominatim rule); category without index → legacy
  path (existing `PlaceSearchTest` stays green); local empty + index → `anySourceSucceeded=true`,
  `allSourcesFailed=false`; locationHint triggers exactly one Photon call; `station service`
  end-to-end returns all fake fuel POIs regardless of name.
- Acceptance: existing 8 `PlaceSearchTest` cases + new ones green; on emulator, category search
  in airplane mode returns POIs from the Corse DB; named search still uses Photon.

**Step 6 — index manager, download, Settings UI**
- Files: new `data/PoiIndexManager.kt`, `core/AppSettings.kt` (URLs/flags),
  `ui/SettingsScreen.kt` (status, size, Download/Update/Delete, Wi-Fi-only toggle),
  `drive/DriveEngine.kt` (expose manager state).
- Tests: `PoiIndexManagerTest` (release selection by tag prefix, asset pick by suffix, sha-256
  verify, version compare `2026.12 > 2026.11`); reuse `UpdateDownloader` tests.
- Acceptance: download from a test release with the baked token on emulator, swap succeeds, old
  DB deleted after rename; a corrupted `.gz` leaves the old DB intact and reports an error.

**Step 7 — remove live Overpass from runtime**
- Files: `nav/PlaceSearch.kt` (drop `OverpassPoiClient` from the default path; with the flag on,
  category queries use index only, with the flag off or no DB use Photon-only or legacy per Q1);
  delete `nav/OverpassPoiClient.kt` and `OverpassPoiClientTest.kt` once nothing references them
  (move `sampleCorridor` tests to `CorridorSamplerTest`); keep `overpassFilter` only as the
  ingestion filter source or rename to `osmTags`.
- Acceptance: `rg -i "overpass" app/src/main` has no endpoint URLs; full unit test suite green;
  `docs/SUMMARY.md` updated, version bump per `AGENTS.md`.

**Step 8 (optional) — fuel prices enrichment**
- Files: `tools/search-index/build_fuel_prices.py`, `data/FuelPriceStore.kt` (optional reader),
  `PlaceRanking`/UI price label in `ui/NavigationScreen.kt` search rows.
- Tests: fuel link method selection, price freshness (< 7 days), fuel table queries on a small
  fixture DB.
- Acceptance: `station service` rows show "Gazole …" for stations present in the feed, unnamed
  supermarket stations from the feed appear as fuel results even with no OSM `amenity=fuel`.

### Risks and mitigations

| Risk | Mitigation |
|---|---|
| Index too large for phones / mobile data | Tier A for v1 (~170–210 MB disk, ~55–75 MB download est.); Wi-Fi-only default; show size before download; regional packs later; Tier B toggle |
| Download/update fails or DB corrupts | `.part` + sha-256 + `PRAGMA quick_check` + `user_version` before swap; old DB kept on failure; legacy fallback flag |
| Release asset unreadable (private repo) | Reuse existing read-only `UPDATE_TOKEN` + `UpdateDownloader.openWithRedirects` (already handles auth-drop on redirect); token never logged |
| R*Tree / FTS4 unavailable on some `minSdk 23` devices | Runtime capability probe at index open (`SELECT count(*) FROM pois_rtree LIMIT 1` in a try/catch); fallback query on `pois(lat, lon)` index; FTS4 strictly optional |
| Wrong classification ("poste de secours", "station de lavage") | Guards + longest-term rule; unit tests per ambiguity; legacy "Named" fallback when unsure |
| OSM tagging gaps (supermarket fuel stations not tagged `amenity=fuel`) | Government fuel feed (§5.4) adds stations by coordinates/brand; `shop=supermarket` + fuel terms widened only in the router when a fuel term is present |
| Private data / PII | PBF is the public Geofabrik extract without user metadata (Geofabrik note on the France page); index contains only public POI tags |
| Regression of named/address search | Named path keeps Photon/Nominatim; tests pin it; flag-off restores legacy |
| Photon demo-server policy ("occasional searches") | Open question Q3 (self-host Photon on snassyyy infra like `valhalla.snassyyy.eu`, or Géoplateforme); category queries no longer hit Photon at all, cutting its load |

### Open questions for the user

1. **Overpass when no index is installed:** keep the legacy Overpass fallback during the
   transition (recommended), or drop public Overpass immediately and degrade to Photon-only until
   the DB is downloaded?
2. **Index scope/Tier:** is a France-wide Tier A index (~170–210 MB on disk, ~55–75 MB download,
   estimates) acceptable, or should v1 ship regional packs (13 metropolitan regions + DOM), or
   A+B (~430–520 MB on disk)?
3. **Named geocoder:** keep Photon demo server, switch to Géoplateforme BAN (`https://geopf.fr`),
   or self-host Photon on snassyyy infra (like `valhalla.snassyyy.eu`)?
4. **`car_repair` / `dépanneur` tagging:** is `shop=car_repair|tyres|car_parts` +
   `service:vehicle=*` enough for "garage/dépanneur", or do you want `emergency=yes` included
   (noisier)?
5. **Fuel prices:** separate daily `fuel-prices.db` (recommended) or bundled in the monthly
   index? Show prices in the result list, or just availability?
6. **Brand queries** (`Leclerc`, `TotalEnergies`): should they search the local index by brand
   first (offline, fast) or stay Photon-only as today (`SearchCategoriesTest.kt:169-180` pins
   them as `Named`)?
7. **Release channel for the data:** separate tag prefix `poi-fr-*` on `RadarWay-Reskin`
   (recommended) or a dedicated data repository?

---

## 7. Unknowns / unverified

- **Live Photon demo behaviour** for `q=station service&osm_tag=amenity:fuel`: not called in
  this session (only the API docs were read; the docs establish that `q` + `osm_tag` is a
  conjunction and that `osm_tag` is deprecated). The exact result set must be checked with one
  curl before/after the change.
- **POI counts and DB sizes** in §3.3 are estimates from tag-density reasoning, not measured on
  the extract (the 4.8 GB PBF was not downloaded). Replace with measured counts after Step 3.
- **SQLite capabilities on `minSdk 23`–36 framework SQLite** (R*Tree, FTS4, `WITH … VALUES`):
  believed available (R*Tree and FTS4 are standard in Android's bundled SQLite, `WITH` since
  SQLite 3.8.3 / API 21), but not executed on a device in this session; add the runtime probe
  + fallback index in Step 4. SQLite math functions are *not* assumed (the radius filter uses
  plain arithmetic and a Kotlin-precomputed `cos(lat0)`).
- **osmium tags-filter syntax**: comma-separated value lists (`key=v1,v2`) and the `-R` flag
  behaviour were not executed here; verify with `osmium tags-filter --help` on the build machine
  and fall back to one expression per value if needed.
- **pyosmium API details** (`apply_file(..., locations=True)`, relation/area centroid helper)
  depend on the installed version; the outline in §5.3 is not runnable as-is.
- **Fuel open-data endpoint/fields** (`prix-carburants.gouv.fr` / data.economie.gouv.fr) were not
  fetched; the dataset URL, format (XML flux vs CSV) and licence text must be confirmed at
  implementation time.
- **GitHub release asset limits/rate limits** for a ~100–200 MB asset on a private repo: expected
  fine (GitHub allows up to 2 GiB per release asset) but not exercised here.
- **Real on-device latency** of R*Tree bbox + category join and of the folded LIKE on a 1.4 M-row
  DB is unmeasured (expected tens of ms inside a bbox; hundreds of ms for an unscoped full scan).
- **Fork vs base drift**: this audit read the fork tree at `RadarWay-Reskin`; `docs/` contained
  only `SUMMARY.md` (no prior search design doc).
- **No build/test was run** for this document (documentation-only deliverable; per instructions
  no app code was modified).
