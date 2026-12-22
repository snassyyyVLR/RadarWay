# RadarWay

Native Android driving assistant (Kotlin + Jetpack Compose + MapLibre): a navigation and
speed-camera / hazard alert app built around open data and the SABRE plugin ecosystem
(WzSabre / SABRE Plus). This repository is the **base app** — the framework the product is built
on. The reskinned UI fork lives in `snassyyyVLR/RadarWay-Reskin` (private).

## What it does

- **Map** — MapLibre GL with the OpenFreeMap Liberty style, repainted by `map/NightStyle.kt`
  (dark night palette + a day variant), buildings below roads, POI layers, radar/alert markers,
  driver cursor with heading whisker, proximity rings, route drawing.
- **Alerts** — official French speed-camera CSV plus live SABRE plugin alerts (WzSabre bridge:
  handshake, alert fetch, report, confirm/discard, source filters). Relevance filter keeps only
  alerts on the active route (or current OSM road + forward cone when free driving); close
  same-type alerts are grouped (`×N`).
- **Proximity engine** — pure JVM logic: 4 colour rings (red/orange/yellow/green), per-type beeps
  and sounds, per-alert one-tap mute (until the alert is passed), distance-accelerating repeat
  (up to 200 ms blasts within 150 m), vibrate patterns, media-volume boost during beeps.
- **Navigation** — Valhalla routing (alternatives, avoid-tolls, walk mode), four route flavours
  (fastest, shortest, fuel-saving, lowest risk), turn-by-turn banner, off-route detection and
  rerouting, ETA calibration, toll estimate (`nav/TollMath.kt`, based on the APRR tariff grid).
- **Speed limits** — OpenStreetMap `maxspeed` tags resolved by distance to the road polyline,
  French implicit defaults (50 in built-up areas / 80 outside, 130 / 110 on motorways / trunk),
  two Overpass mirrors + OSM API fallback, 64-cell LRU cache and look-ahead prefetch along the
  route.
- **Location** — platform `LocationManager` or optionally Google Play Services fused location
  (Settings toggle, graceful fallback), rotation-vector compass heading with declination for
  walking navigation, smoothed cursor with dead reckoning (`map/DriverCursorAnimator.kt`).
- **Settings** — thresholds, beep distance/repeat, per-alert sounds, SABRE plugin/sources, map and
  theme options, day/night/auto theme, location backend; persisted as forgiving JSON.

## Build

Requirements: JDK 17, Android SDK platform 36 + build-tools 36, Gradle wrapper (bundled).

```powershell
./gradlew.bat testDebugUnitTest packageDevApk
```

- `testDebugUnitTest` — pure-JVM unit tests (324 as of 0.8-hotfix-1).
- `packageDevApk` — debug build copied to `dist/RadarWay-dev-<versionName>.apk` (application id
  `com.radarway.app.dev`). The `.toolchain/` folder (JDK/SDK/Gradle home) is local and ignored.

## Repository layout

| Path | Contents |
|---|---|
| `app/src/main/java/com/radarway/app/core/` | pure models: `AppSettings`, `Geo`, `SnapMath`, `AlertRelevance`, `CompassMath`, `RiskModel`, `OverspeedGuard`, SABRE protocol |
| `app/src/main/java/com/radarway/app/audio/` | `ProximityEngine`, `BeeperPolicy`, `AlertBeeper` (ToneGenerator / ringtone / vibration, volume boost) |
| `app/src/main/java/com/radarway/app/nav/` | Valhalla client, `RouteModels`/`RouteMath`, `TollMath`, `NavMath`, Photon/Nominatim geocoding |
| `app/src/main/java/com/radarway/app/data/` | radar CSV repository/parser, `SettingsStore`/`SettingsCodec`, `SpeedLimitProvider`, `RoadGeometry` |
| `app/src/main/java/com/radarway/app/location/` | `DriverLocationProvider` (platform + fused), `DeviceHeadingSensor` |
| `app/src/main/java/com/radarway/app/map/` | `RadarWayMapController`, `NightStyle`, `DriverCursorAnimator`, markers/symbols |
| `app/src/main/java/com/radarway/app/sabre/` | SABRE host, transport, messages, plugin inventory/launcher |
| `app/src/main/java/com/radarway/app/ui/` | Compose screens: navigation planner, settings, report; icons, theme |
| `app/src/test/` | JUnit tests for every pure module |
| `docs/SUMMARY.md` | running changelog / state of the prototype |
| `AGENTS.md` | working conventions (versioning, build commands) |
| `design/`, `tools/`, `research/` | icon sources + generator, research notes |

## Versioning

`versionCode` +1 per published APK. Feature updates bump the minor (`0.9`); fix-only rebuilds of a
delivered version append `-hotfix-N` (`0.9-hotfix-1`) — see `AGENTS.md`.

## Data sources and licences

OpenStreetMap data (ODbL) via Overpass / OSM API · OpenFreeMap Liberty style · Valhalla routing
(`valhalla1.openstreetmap.de`) · Photon & Nominatim geocoding · official radar dataset
(data.gouv.fr, Licence Ouverte) · SABRE plugin protocol (WzSabre) · APRR 2026 tariff grid
(data.gouv.fr) for the toll estimate · Lucide icons (ISC) · Material Symbols (Apache-2.0).

The project itself has no `LICENSE` file yet.
