-- RadarWay on-device POI index — schema version 1
-- See docs/search-architecture.md §3 for the design rationale.
-- Built offline from a Geofabrik France extract (osmium tags-filter + build_poi_index.py).

PRAGMA page_size = 4096;
PRAGMA journal_mode = DELETE;      -- single-file, read-only on device
PRAGMA user_version = 1;           -- schema version checked by SqlitePoiIndex

CREATE TABLE meta (
  key   TEXT PRIMARY KEY NOT NULL,
  value TEXT NOT NULL
) WITHOUT ROWID;
-- Rows written by the builder:
--   schema_version = '1'
--   data_date      = 'YYYY-MM-DD'            (Geofabrik extract date)
--   source         = 'geofabrik france-latest.osm.pbf'
--   generator      = 'radarway-search-index 1.0'
--   poi_count      = '<n>'
--   license        = 'ODbL-1.0 (c) OpenStreetMap contributors'

CREATE TABLE categories (
  id       INTEGER PRIMARY KEY,
  code     TEXT    NOT NULL UNIQUE,   -- 'fuel', 'charging', 'parking', 'pharmacy', ...
  label_fr TEXT    NOT NULL           -- 'Station service', 'Pharmacie', ...
);

CREATE TABLE pois (
  id        INTEGER PRIMARY KEY,      -- rowid; referenced by pois_rtree & poi_categories
  osm_type  TEXT    NOT NULL CHECK (osm_type IN ('n','w','r')),
  osm_id    INTEGER NOT NULL,
  name      TEXT    NOT NULL DEFAULT '',
  name_norm TEXT    NOT NULL DEFAULT '',  -- SearchText.normalize(name)
  brand     TEXT    NOT NULL DEFAULT '',
  operator  TEXT    NOT NULL DEFAULT '',
  address   TEXT    NOT NULL DEFAULT '',  -- "12 rue X, 89100 Sens" or ''
  lat       REAL    NOT NULL,
  lon       REAL    NOT NULL,
  text_norm TEXT    NOT NULL DEFAULT '',  -- normalize(name + brand + operator + address)
  tags      TEXT    NOT NULL DEFAULT '{}',-- compact JSON, whitelisted keys only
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

-- Indexes actually used by the on-device queries: the R*Tree above (radius + corridor) and the
-- lat/lon fallback below. (A name_norm prefix index and an osm_id index were dropped: no query
-- reads them and they cost ~80 MB on the France index.)
CREATE INDEX idx_pois_lat_lon    ON pois(lat, lon);   -- fallback if R*Tree is unavailable
