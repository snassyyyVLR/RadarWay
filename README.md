# RadarWay

Native Android driving assistant (Kotlin + Jetpack Compose + MapLibre): navigation, speed-camera
and hazard alerts, traffic-aware ETAs and French place search — built around open data and the
SABRE plugin ecosystem (WzSabre / SABRE Plus).

This repository is **the app**. It started as the reskin fork of the pre-redesign base app, which
is now kept separately as
[`snassyyyVLR/RadarWay-Framework`](https://github.com/snassyyyVLR/RadarWay-Framework).
Releases (APKs, POI index) and the in-app update check live in this repository only.

## What it does

- **Map & UI** — MapLibre GL with the OpenFreeMap Liberty style repainted in the "Signage" theme
  (`ui/Theme.kt`, `map/NightStyle.kt`, `map/SignageStyle`): daylight paper / night ink, sign-blue
  accents; driver cursor with heading whisker, proximity rings, radar and alert markers.
- **Alerts** — official French speed-camera CSV plus live SABRE plugin alerts (WzSabre bridge:
  handshake, fetch, report, confirm/discard, source filters). Alerts on the opposite carriageway
  are filtered out (`core/DirectionMath.kt`); close same-type alerts are grouped.
- **Proximity engine** — 4 colour rings (red/orange/yellow/green), per-type beeps and sounds,
  per-alert one-tap mute, distance-accelerating repeat, vibrate patterns and a media-volume boost,
  voice announcements (`nav/AlertVoice.kt`).
- **Navigation** — Valhalla routing: self-hosted `https://valhalla.snassyyy.eu/route` with the
  public `valhalla1.openstreetmap.de` fallback; `date_time` on every driving request so the
  predicted traffic built into the tiles (TomTom flow sheet → `valhalla_add_predicted_traffic`)
  moves the ETA and route choice (Settings → Navigation → *Traffic-aware routing*); four route
  flavours (fastest, shortest, fuel-saving, lowest risk), turn-by-turn banner, lane guidance,
  off-route / closure rerouting, toll estimate (`nav/TollMath.kt`), learned ETA calibration
  (`nav/EtaCalibration.kt`).
- **Search** — French intent router (`nav/SearchText.kt`, `nav/FrenchSynonyms.kt`,
  `nav/IntentRouter.kt`): category terms map to OSM tags, "pharmacie près de Sens" splits a
  location hint, "boulangerie Marie" keeps a name filter. Category searches are answered by an
  on-device SQLite POI index (`data/SqlitePoiIndex.kt`, R*Tree, built offline with
  `tools/search-index/build_poi_index.py` from the Geofabrik France extract, downloaded as a
  `poi-fr-*` release) with zero network calls; named places and addresses use Photon + Nominatim.
- **Speed limits** — OSM `maxspeed` tags resolved by distance to the road polyline, French class
  defaults when untagged, Overpass mirrors + OSM API fallback, LRU cache and look-ahead prefetch.
- **Location** — platform `LocationManager` or Play Services fused location, rotation-vector
  compass heading, smoothed cursor with dead reckoning (`map/DriverCursorAnimator.kt`), background
  foreground service.
- **Music banner** — Now Playing card (media session, controls, album cover).
- **Settings & updates** — thresholds, sounds, SABRE sources, theme, language/voice, traffic-aware
  routing, offline place index, in-app update check / APK download.

## Build & test

Requirements: JDK 17, Android SDK platform 36 + build-tools 36, Gradle wrapper (bundled).
The `.toolchain/` folder (JDK/SDK/Gradle home) is local and git-ignored.

```powershell
.\gradlew.bat testDebugUnitTest packageDevApk      # 658 unit tests, debug APK -> dist/RadarWay-dev-<version>.apk
.\gradlew.bat packageReleaseApk                    # signed per-ABI release APKs -> dist/RadarWay-<version>-<abi>.apk
```

Release signing reads `RADARWAY_KEYSTORE_FILE`, `RADARWAY_KEYSTORE_PASSWORD`,
`RADARWAY_KEY_ALIAS`, `RADARWAY_KEY_PASSWORD` from the environment (never from the repo); the
update token is injected as `RADARWAY_UPDATE_TOKEN`. See `AGENTS.md`.

## Repository layout

| Path | Contents |
|---|---|
| `app/src/main/java/com/radarway/app/core/` | pure models: `AppSettings`, `Geo`, `DirectionMath`, `AlertRelevance`, `RiskModel`, `OverspeedGuard`, SABRE protocol |
| `app/src/main/java/com/radarway/app/audio/` | `ProximityEngine`, `BeeperPolicy`, `AlertBeeper` |
| `app/src/main/java/com/radarway/app/nav/` | Valhalla client, route models/math, `TollMath`, `EtaCalibration`, `SearchText`/`FrenchSynonyms`/`IntentRouter`, `PoiIndex*`, Photon/Nominatim |
| `app/src/main/java/com/radarway/app/data/` | radar CSV repository, settings store/codec, `SpeedLimitProvider`, `SqlitePoiIndex`/`PoiIndexManager`, updates |
| `app/src/main/java/com/radarway/app/drive/` | `DriveEngine` (state, navigation loop, alerts, search, updates) |
| `app/src/main/java/com/radarway/app/ui/` | Compose screens: map/navigation, settings, report, sheets, theme |
| `app/src/main/java/com/radarway/app/map/`, `location/`, `sabre/`, `media/`, `service/`, `car/` | MapLibre glue, location providers, SABRE host/transport, media session, foreground service, Android Auto entry |
| `app/src/test/` | JUnit tests for every pure module (658 tests, 51 suites) |
| `tools/traffic/` | TomTom shared traffic sheet poller + Valhalla predicted-traffic CSV builder |
| `tools/search-index/` | offline POI index builder (`categories.json`, `schema.sql`, `build_poi_index.py`) |
| `docs/SUMMARY.md` | running changelog / state of the prototype |
| `docs/search-architecture.md` | search refactor design + audit |
| `RELEASES.md` | release table (APK sizes, hashes, what changed) |
| `design/`, `research/` | icon sources + generator, research notes |

## Versioning

`versionCode` +1 per published APK. Feature updates bump the minor (`0.17`); fix-only rebuilds of
a delivered version append `-hotfix-N` (`0.17-hotfix-1`) — see `AGENTS.md` and `RELEASES.md`.

## Data sources and licences

OpenStreetMap data (ODbL) · Geofabrik France extract (ODbL) for the POI index · TomTom Traffic
Flow tiles (© TomTom, shared sheet on server1) · Valhalla routing (self-hosted, OSM data) ·
OpenFreeMap Liberty style · Photon & Nominatim geocoding · official radar dataset (data.gouv.fr,
Licence Ouverte 2.0) · SABRE plugin protocol (WzSabre) · APRR 2026 tariff grid (data.gouv.fr) for
the toll estimate · Lucide icons (ISC) · Material Symbols (Apache-2.0).

The project itself has no `LICENSE` file yet.
