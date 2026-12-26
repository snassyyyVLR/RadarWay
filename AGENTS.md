# RadarWay — working conventions

## Versioning (user rule, 2026-12-20)

Bump `versionCode` by 1 for every APK that is published to `dist/`, so Android always installs it
as an upgrade.

- **Feature update**: `versionName = "0.9"` → `dist/RadarWay-dev-0.9.apk`, and a new
  `## v0.9 additions` section in `docs/SUMMARY.md`.
- **Hotfix on the current version** (bug fix / tweak after a build was already delivered, no new
  feature): keep the base version and append `-hotfix-N`:
  `versionName = "0.9-hotfix-1"`, `0.9-hotfix-2`, … → `dist/RadarWay-dev-0.9-hotfix-1.apk`.
  Mention in the summary that it is a hotfix and what it fixes.
- Never reuse the same `versionName` for two different APKs: a rebuilt artifact with the same
  version string is exactly the confusion this rule prevents. Delete the superseded APK from
  `dist/` once the replacement is delivered (or say explicitly that it is still valid).

## Build & test (offline toolchain, no system JDK/SDK)

```powershell
$root = (Get-Location).Path
$env:JAVA_HOME            = Join-Path $root '.toolchain\jdk\jdk-17.0.21.1+2'
$env:GRADLE_USER_HOME     = Join-Path $root '.toolchain\gradle-home'
$env:ANDROID_HOME         = Join-Path $root '.toolchain\android-sdk'
$env:ANDROID_SDK_ROOT     = $env:ANDROID_HOME
$env:ANDROID_USER_HOME    = Join-Path $root '.toolchain\android-home'
$env:TMP = Join-Path $root '.toolchain\tmp'; $env:TEMP = $env:TMP
& .\gradlew.bat testFullDebugUnitTest testLegalDebugUnitTest packageDevApk --console=plain
```

`packageDevApk` copies each edition's debug APK to `dist/RadarWay-dev-<versionName>.apk` (full)
and `dist/RadarWay-legal-dev-<versionName>.apk` (France-legal edition).
Emulator: `.toolchain\android-sdk\platform-tools\adb.exe` (device `52086a99`).

## Architecture notes

- Pure (JVM-testable) logic lives in `core/`, `nav/RouteMath|TollMath`, `audio/ProximityEngine`,
  `map/DriverCursorAnimator|NightStyle`, `data/*Codec|RoadGeometry`. Android glue is in
  `MainActivity.kt`, `location/`, `map/RadarWayMapController`.
- Limits: `nav/TollMath.kt` (toll distance = named toll manoeuvres only, ≥ 500 m; price =
  max(0.20 €, km × 0.096 €/km) from the APRR 2026-02 grid), `data/SpeedLimitProvider.kt` +
  `data/RoadGeometry.kt` (OSM `maxspeed` tags first; French class defaults — 50 in built-up areas
  vs 80 outside for primary→unclassified — only when untagged).
- Driver Score (0.20): pure maths in `core/DriverScoreMath.kt` (`DriverScoreTracker`,
  `DriverScoreStats`), `core/HarshEventDetector.kt`; models in `core/DriverScore.kt`; own local
  DataStore `radarway_driver_score` (`data/DriverScoreStore.kt`, `data/DriverScoreCodec.kt`), never
  in the `AppSettings` JSON; sensor glue `location/DriveMotionSensor.kt` (registered only while a
  scored trip runs, opt-in `AppSettings.driverScoreEnabled` off by default); trip lifecycle in
  `DriveEngine.startTrip/feedTrip/finalizeTrip`; UI in `ui/DrivingScoreScreen.kt` (the score
  flows are collected only in `MainActivity`'s `DriverStateHost` / `TripReviewHost`, never in the
  `RadarWayApp` root). Never add extra location requests or the removed low-power location mode.
- Fuel prices (0.21): keyless official French feed via Opendatasoft v2.1 in
  `data/FuelPriceClient.kt` (point probes + merged along-route probes; `LINESTRING` corridors are
  rejected by the API), pure selection/parsing in `core/FuelPrices.kt`, My Car energy in
  `core/CarEnergy.kt` (`AppSettings.carEnergy` — primary fuel first in `orderedFuels`), pre-start
  dialog + destination card in `ui/FuelPriceUi.kt`/`ui/NavigationScreen.kt`, map text layer
  `rw_fuel` in `map/RadarWayMapController.kt` (`MapMarkers.buildFuelFeatureCollection`), engine
  map fetch loop throttled to 2.5 km / 45 s behind `AppSettings.fuelPriceOnMap`. Settings:
  §Fuel prices + §My Car in `SettingsScreen.kt`.
- Vehicle profile (0.22): `core/VehicleProfile.kt` (`VehicleType`, `VehicleProfile`,
  `preset`/`clamped`/`costing`/`usesTruckDimensions`), `AppSettings.vehicleType/vehicleHeightM/…/
  vehicleHazmat` + `AppSettings.vehicleProfile`; `ValhallaRouter.vehicle` set by a DriveEngine
  settings collector — car → `auto`, van/truck → `truck` costing with `costing_options.truck`
  dimensions (`height, width, length, weight, axle_load, axle_count, hazmat`), bus → `bus`
  costing (no dimensions). Settings › Vehicle section in `SettingsScreen.kt` (`VehicleSection`,
  glyph `TRUCK`); route screen shows the profile chip in the ROUTES header. Live Valhalla 3.9.3
  supports truck/bus costing as-is (no hosting change).
- France-legal edition (0.23): build flavours `full` (default) and `legal` (`applicationIdSuffix
  ".legal"`, app name "RadarWay Legal", `BuildConfig.LEGAL_ZONES = true` only in `legal`).
  Pure zone logic in `core/ControlZones.kt` (`ControlZone`, `toAlert` → `AlertType.ZONE_CONTROL`,
  `SabreAlert.zoneRadiusMeters`); zone distance/calm beep in `ProximityEngine`; legal alert
  pipeline + `riskRadars()` + MOBILE_CAMERA refusal in `DriveEngine` (behind
  `BuildConfig.LEGAL_ZONES`); zone map areas `MapMarkers.buildZoneFeatureCollection` +
  `RadarWayMapController.showZones` (`SOURCE_ZONES`); generic voice cue `AlertWords.zoneCue`;
  report screen hides MOBILE_CAMERA; `UpdateInfo.pickApk(abis, legal)` keeps each edition on its
  own assets. Packaging: `packageReleaseApk` / `packageDevApk` copy BOTH editions
  (`RadarWay-<v>-<abi>.apk` / `RadarWay-<v>-legal-<abi>.apk`, `RadarWay-dev-<v>.apk` /
  `RadarWay-legal-dev-<v>.apk`); unit tests run per flavour: `testFullDebugUnitTest
  testLegalDebugUnitTest`.
- 0.24: French UI via `ui/UiStrings.kt` (`LocalUiStrings` + `s.t("en","fr")`, `UiText.t` for
  engine/services; `AppSettings.uiLanguage` = system/en/fr, Settings › Interface language).
  Legal edition = "Serein" (app_name resValue) with road-section zones: generated asset
  `app/src/legal/assets/data/control-zones-fr.json` from `tools/zones/build_control_zones.py`
  (official CSV radars + OSM roads via Overpass); `ControlZone(points, halfLengthMeters)`,
  `SabreAlert.zonePath`, proximity = distance to the section − 25 m corridor, map = `rw-traffic`
  style LineString `rw-zones-line` band, no rings (`showRings` refuses in legal), one chime per
  zone entry (`BeeperPolicy` zoneInside set). Traffic colours: `data/TrafficClient.kt`
  (`https://traffic.snassyyy.eu/manifest.json` + `sheet.json.gz`), `core/Traffic.kt`
  (`TrafficSheet` parse/buckets/near), `MapMarkers.buildTrafficFeatureCollection` (`color`
  hex per feature → `Expression.toColor(Expression.get("color"))`), `rw-traffic` layer under
  everything else, engine loop (manifest poll 2 min, sheet only when generated_at changed,
  segments ≤ 30 km of driver, cap 1500), Settings › Map toggle `trafficColoursOnMap`.
- `docs/SUMMARY.md` is the running changelog / state of the prototype: update it with every build.
- 0.25: traffic sheet parsed by a streaming scanner (`TrafficSheet.parseSheetData` → `TrafficData`
  flat arrays, `TrafficClient.sheet()` on Dispatchers.IO, never org.json for the 29 MB sheet; sheet
  refresh ≤ every 5 min; `rw-traffic` + `rw-zones-line` inserted below the base labels via
  `addLayerBelowLabels`). Control zones: `tools/zones/build_control_zones.py` (`--batch 80` matches
  the Overpass cache) walks without retrace, extrapolation ≤ 300 m, corridor append-only merge;
  verify rejects repeated vertices / gap > 2 km. Vehicle speed limits: `core/VehicleSpeedLimits.kt`
  caps truck/bus on top of `maxspeed:hgv`/`maxspeed:bus` (`RoadGeometry`), resolved per
  `settings.vehicleProfile` in `WaySpeedResolver.resolve(..., vehicle)`. POI `opening_hours`:
  `core/OpeningHours.kt`, `Place.openingHours` (`PoiIndexQueries.SELECT_COLUMNS` includes `p.tags`).
  Walking mode: no proximity alerts / speed lookup / Driver Score, `SpeedHud(walking = true)` shows
  remaining distance, fixed `WALKING_ZOOM` 17.2.
- 0.26: control-hotspot heatmap (full edition only): `core/Hotspots.kt` (`HotspotEvent`,
  `Hotspots.clusters/routeHint/aggregate`, `HotspotCluster` 7×24 histogram + `isFrequentAt` /
  `weeklyPeak`), `data/HotspotStore.kt` (DataStore `radarway_hotspot_log`) + `data/HotspotCodec.kt`,
  `DriveEngine` records `Hotspots.eventFromAlert` in the SABRE fetch loop (guarded by
  `!BuildConfig.LEGAL_ZONES`), `hotspotEvents` / `hotspotClusters` flows, `routeRisk` /
  `riskPointsOn` pass hotspots + slot (full only); `ui/HotspotScreen.kt` (`HotspotScreen` via
  `Overlay.HOTSPOTS` + SIREN HUD tile, `HotspotRouteHintCard` in the planner). Free-roam snap:
  `SnapMath.snapToRoads(point, roads, maxDistanceMeters, headingDeg, maxAngleDeg = 45)` — only
  roads within 45° of the heading; MainActivity keeps the driver's heading after free-roam snapping.

## Building from a sibling clone (DSH Windows sandbox)

Inside `RadarWay` the block above runs as-is. From a sibling clone the sandbox only lets the Gradle daemon write inside the main workspace
(`..\RadarWay`), not into this sibling folder: running `gradlew` here fails with
"Cannot create directory ...\.gradle\..." / "Access is denied". Build through a mirror instead:

```powershell
$fork = 'C:\Users\Laptop\Desktop\Projects\Deepseek Harness\RadarWay-Reskin'
$mirror = 'C:\Users\Laptop\Desktop\Projects\Deepseek Harness\RadarWay\.toolchain\fork-build'
robocopy $fork $mirror /E /XD .git .gradle .toolchain build dist /XF local.properties *.log
Copy-Item "$fork\local.properties" "$mirror\local.properties" -Force
# then run the normal build block above from $mirror with JAVA_HOME etc. pointing at ..\RadarWay\.toolchain
```

and copy `$mirror\dist\RadarWay-dev-<versionName>.apk` back into the clone's `dist\`.
The `.toolchain` junction here points at the base workspace toolchain (it is git-ignored).

## Release build (0.10+)

Release signing reads the key from the environment, never from the repo:

```
RADARWAY_KEYSTORE_FILE, RADARWAY_KEYSTORE_PASSWORD, RADARWAY_KEY_ALIAS, RADARWAY_KEY_PASSWORD
```

The local key + those values live in `..\RadarWay\.toolchain\keystore\` (`radarway-release.jks`,
`keystore.properties`, both git-ignored — back them up: losing the key blocks future updates).

```powershell
# load the four variables from keystore.properties, then from the mirror build dir:
.\gradlew.bat packageReleaseApk   # R8 + shrinkResources + ABI splits -> dist/RadarWay-<v>-<abi>.apk
.\gradlew.bat packageDevApk       # debug universal APK -> dist/RadarWay-dev-<v>.apk
```

Splits are on for every variant (armeabi-v7a, arm64-v8a, x86_64 + universal); `packageDevApk`
copies the universal debug APK, `packageReleaseApk` copies each release APK per ABI.
