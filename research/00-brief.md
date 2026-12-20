# 00 — RadarWay: technical research brief (synthesis and decisions)

**Date:** 2026-12-19 · **Author:** root agent (`lead`) · **Status:** final synthesis of strands `01`–`04`
**Scope:** Android framework app for France that shows fixed/mobile speed cameras ("radars") and road hazards, under a skin system, optionally interworking with SABRE hosts. **Legal/regulatory analysis is out of scope** (user is aware of the regulations). Licence strings are quoted as published, not interpreted.
**Access date for every source:** 2026-12-19.

**Strand files (the evidence base):**
[`01-map-bases.md`](01-map-bases.md) — candidate Android base apps · [`02-sabre-ecosystem.md`](02-sabre-ecosystem.md) — SABRE hosts, plugins, protocol, Android constraints · [`03-french-data-sources.md`](03-french-data-sources.md) — French radar/hazard data, formats, licences · [`04-sdk-and-skinning.md`](04-sdk-and-skinning.md) — map SDKs, tile providers, skinning architecture.

---

## 1. Executive summary

1. **SABRE is a bridge, not a framework.** SABRE (Special Activity Broadcast Receiving Engine, [sabre.app/tech](https://sabre.app/tech)) is an Android broadcast-intent protocol v1.2 between a *host* (Highway Radar `com.highwayradar.app`, JBV1 `com.johnboysoftware.jbv1`, spec also names Vela `app.vela`) and a *plugin/proxy* whose package starts with `app.sabre.`. It carries alerts only: no cameras format, no road network, no data source. RadarWay must own its data layer and treat SABRE as an optional integration surface — **host role** (consume an existing proxy such as WzSabre) and/or **plugin role** (publish RadarWay alerts into Highway Radar/JBV1 under an `app.sabre.<name>` package).
2. **Data layer for France is doable without SABRE.** Fixed cameras: official data.gouv CSV ("Liste des radars fixes en France", Lov2, annual, 3 309 rows, 7 type codes incl. red-light/level-crossing/average-speed, WGS84, no direction). Enrichment: OSM `highway=speed_camera` via Overpass/Geofabrik (ODbL, 3 953 FR elements, 63 % `maxspeed`, 42 % direction). Live road events: Bison Futé/TIPI `content.xml` (DATEX II v2, Lov2, continuous, no key, DIR network only). Weather: Météo-France Vigilance archive JSON (Lov2, department-level only). **No official mobile-radar feed exists**; crowd data reaches an app only via SABRE proxies (WzSabre et al. → Waze) whose terms are unstated — do not depend on it.
3. **No open-source SABRE host or open-source French radar app was found.** The closest reference code is the MIT SABRE *proxy* [nicglazkov/highway-radar-sabre-plus](https://github.com/nicglazkov/highway-radar-sabre-plus). RadarWay is therefore a new Android app; the map base question is about the SDK/skeleton, not about forking a finished app.
4. **Map engine: MapLibre Native Android** (`org.maplibre.gl:android-sdk` 13.8.0, BSD-2-Clause, minSdk 23, Maven Central, OpenGL ES flavor) for the product; **osmdroid** (Apache-2.0, 6.1.20, archived 2024-11-20) only as a one-afternoon prototype shortcut if a demo is needed first. Strand `01` (base app for fastest first APK) and `04` (engine for a long-lived skinnable product) differ in scope, not in facts.
5. **Skinning: Gradle product flavors** (`flavorDimensions += "skin"`) with per-flavor `res`/`assets`, Material 3 tokens as the runtime colour contract, optional `tier` dimension. **Decide first:** one shared `applicationId` vs per-skin `applicationId` — this decides whether RadarWay ships one `app.sabre.radarway` proxy for all skins or one proxy per skin. Recommendation: **one shared app package with a runtime-selected skin** for v1 (SABRE proxy prefix stays `app.sabre.radarway`, one proxy, one HERE registration if ever needed); move to per-skin `applicationId` only when a skin must be its own Play listing.

---

## 2. What "framework app + skins" means here (interpretation)

User brief: a framework app whose **skins** detect radars and other road hazards in France, based on SABRE "to use their plugins". Read as three layers:

- **L1 core framework** — map, location, alert store, alert renderer, settings, notification/warning UX, source adapters. Skinnable through resources/tokens.
- **L2 data adapters** — France camera DB (official CSV + OSM), TIPI road events, Vigilance weather, ExCam importer, and a **SABRE adapter** (host-side: talk to a proxy; plugin-side: answer a host).
- **L3 distribution** — one APK per skin or one APK with skins; branding assets; attribution.

**Open question for the user (kept from the request):** is RadarWay meant to be (a) a standalone app that *consumes* SABRE plugins (host), (b) a SABRE *plugin* that feeds Highway Radar/JBV1, or (c) both, with skins on top? The evidence supports (c) as the architecture, because host and plugin code are two small independent modules over the same alert model.

---

## 3. Decision 1 — SABRE role

| Option | What it means | Verdict |
|---|---|---|
| **A. Ignore SABRE** | Pure standalone app with own data | Viable technically, but forfeits the user's stated goal of reusing existing plugins and the crowd data only they carry |
| **B. Host only** | RadarWay implements the host side: discover `app.sabre.*` packages, handshake, fetch alerts, merge into its alert store | **Recommended core** — gets Waze/crowd alerts that have no other legal-ish source, with zero new network protocol |
| **C. Plugin only** | RadarWay ships `app.sabre.radarway` to feed Highway Radar / JBV1 | **Recommended later** — cheap once the alert model exists; gives HR/JBV1 users RadarWay's French data |
| **D. "Base the framework on SABRE"** | Use SABRE as the app's data/plugin framework | **No** — SABRE has no data, no camera format, no road model; it is only the host↔plugin message bus |

**Host-side wire contract (verified, `02` §3):**
- Discovery: enumerate installed `app.sabre.*` packages (Android 11+ `<queries>` on `app.sabre.HANDSHAKE` or `QUERY_ALL_PACKAGES`), send `Intent("app.sabre.HANDSHAKE").setPackage(pkg)` with `data` JSON `{protocol_version: 1, response_action: "@action_discovery_response"}`. Accept both `app.sabre.HANDSHAKE` and `app.sabre.<name>.HANDSHAKE` (spec self-contradiction, lines 33 vs 38–39). Reply arrives on the unique `response_action` and carries `id`, `name`, `version`, `supported_sources`, `request_action`, `report_action`, `confirm_action`, `discard_action`, `shutdown_action`, `alternative_startup_activity`.
- Fetch: `request_action` with `{request_id, lat, lon, radius_m, response_action}`; response carries `n_batches`, `batch_id`, `alerts[]`. Alerts need `alert_source` ∈ `supported_sources` (case-sensitive) and `alert_id` stable across requests.
- Strictness in the field: Highway Radar's parser is strict — SABRE Plus emits exactly the 9 v1.0 fields (`alert_source, alert_id, type, lat, lon, heading_deg, street_name, report_ts, confirm_ts`) and its README says "any extra key makes it reject the whole batch". **Omit `n_confirmations`, `is_response_accepted`, `speed_limit` unless verified against the target host.**
- Heading: `-720.0` = unknown; `0.0` = due north and may be direction-filtered away. France camera DB has no direction → send `-720.0` unless OSM/ExCam direction exists.
- Alert types: use the **official spec names** (including the spec's typos `HARARD_ON_ROAD_CAR_STOPPED`, `HAZRAD_ON_ROAD_CONSTRUCTION` …) — SABRE Plus's `VALID_TYPES` diverges (`HAZARD_ON_ROAD_DEBRIS`, `HAZARD_ON_ROAD_CONGESTION`, …). Mapping for RadarWay: radar visible → `POLICE_VISIBLE`, hidden/mobile → `POLICE_HIDING`, fixed/mobile camera → `FIXED_CAMERA`/`MOBILE_CAMERA` (spec v1.1; HR drops them — cameras belong in ExCam), accident → `ACCIDENT_MINOR`/`ACCIDENT_MAJOR`, stopped vehicle → `HAZARD_ON_ROAD_CAR_STOPPED`/`HAZARD_ON_SHOULDER_CAR_STOPPED`, other road hazard → `HAZARD_ON_ROAD_OBJECT`, weather → `HAZARD_WEATHER_*`. Unknown strings must be tolerated on the host side.
- Plugin side (later): manifest receiver for `app.sabre.HANDSHAKE` + legacy `app.sabre.wzsabre.*` actions, `foregroundServiceType="specialUse"` + FGS subtype, `POST_NOTIFICATIONS`, allowlist `com.highwayradar.app` (and optional user-consent flow for other hosts — SABRE Plus post-v1.11.1 `host_package`/`host_name`), idle shutdown 5 min, `setPackage(host)` on every reply, stable `id`.
- **Security:** protocol has no authentication. Verify `intent.getPackage()` on replies; treat alert JSON as untrusted (bounds on lat/lon/radius/heading, no code loading, no file paths); mirror SABRE Plus defaults if acting as plugin.

**Cost/risk of host role:** Android 12+ foreground-service-start restrictions and Android 15/16 background-start rules make hosts show "plugin not responding" unless the *proxy* escalates (exact alarm → expedited WorkManager) and the user has whitelisted battery optimisation for **both** apps. Host should: (1) keep the proxy alive via `alternative_startup_activity` flow if declared, (2) show a clear "SABRE source unavailable" state, (3) never make SABRE a hard dependency.

---

## 4. Decision 2 — map engine and base app

| Candidate | Licence / state | Verdict |
|---|---|---|
| **MapLibre Native Android** 13.8.0 (`org.maplibre.gl:android-sdk`, minSdk 23, Maven Central; OpenGL ES flavor `-opengl` for device coverage; default artifact is Vulkan) | BSD-2-Clause, active (pushed 2026-12-17), 2 357★ | **Product engine.** Vector tiles, runtime style JSON (per-skin styles), annotations/clustering, `OfflineManager`, PMTiles, no token, no vendor registration |
| **osmdroid** 6.1.20 (Apache-2.0) + fork of `OpenStreetMapViewer` sample | Archived 2024-11-20, last release 2024-08-18, targetSdk 30, raster only | **Prototype only** (fastest working map in an afternoon); vendor + bump targetSdk if used; not the product foundation |
| Google Maps SDK / Mapbox / HERE / TomTom | Proprietary, token/key, per-applicationId registration (HERE), usage restrictions (HERE Limited Plan excludes "Safety Enhancement Alerts" use cases) | Not for a skinnable multi-brand artefact |
| OsmAnd | GPLv3 + CC-BY-NC-ND 4.0 UI/UX with written-permission clause; in-process plugins | Rejected (`01` §3.5) |
| CoMaps / Organic Maps | Apache-2.0, active, C++/NDK | Fallback only; heavier integration |

**Tiles/styles:** OpenFreeMap keyless default (offline ≤3 000 tiles / ≤50 MB per download; styles Positron/Bright/Liberty/Dark/Fiord), Protomaps PMTiles archive shipped per skin for offline France, MapTiler Flex $30/mo only if an SLA is needed; self-host `tileserver-gl` (BSD-2-Clause) is the escape hatch. **Never OSM's own vector tile servers for offline** ("bulk downloading is prohibited"). Attribution (© OpenStreetMap contributors, ODbL) must stay visible in every skin.

**Reconciliation of `01` vs `04`:** `01` answered "smallest legally clean base app for a first APK" → osmdroid sample. `04` answered "engine for a long-lived skinnable product" → MapLibre. Both hold. Plan: if a demo is needed this week, build the vertical slice on MapLibre directly (the API is not harder than osmdroid's for 500 markers); use osmdroid only if MapLibre's native build blocks the first day.

---

## 5. Decision 3 — skin architecture

- **Mechanism:** Gradle product flavors, `flavorDimensions += "skin"` (optionally `"tier"`), per-flavor `src/<flavor>/res` for app name/icon/colours/strings, `src/<flavor>/assets/skin.json` for palette tokens + style URL + feature flags. String/colour resources in `main/` are defaults; flavor `res` overrides. (Official docs: "you can define basic functionality in the main/ source set and use product flavor source sets to change the branding of your app for different clients".)
- **Runtime colour:** Material 3 design tokens; wallpaper dynamic colour **off by default** (conflicts with brand palettes). Optionally ship a manifest shape consistent with SABRE's "ignore unknown fields" rule, but keep it a build-time asset first (remote manifest = untrusted input, validate + cache last-good).
- **What a skin cannot change:** `applicationId` at runtime, app name/icon without a rebuild. Play Feature Delivery only delivers asset packs on App Bundles and cannot change package/name/icon.
- **SABRE constraint (the one that matters):** a proxy package must start with `app.sabre.`. Per-skin `applicationId` therefore either breaks the prefix or requires one proxy per skin. **Recommendation:** one `applicationId` (e.g. `com.radarway.app`) + a single `app.sabre.radarway` proxy module; skins are flavors of the *same* package (`applicationIdSuffix` for debug/QA only). If a partner later needs its own Play listing, introduce a second flavor dimension value with its own `applicationId` and its own `app.sabre.<partner>` proxy — cost: a second Play entry, a second HERE registration (if HERE ever used), no change to the data layer.
- **Credentials:** MapLibre + OpenFreeMap need none; Mapbox/TomTom keys are per-APK; HERE is bound to the application ID — another reason the default stack has no vendor keys.

---

## 6. Data layer for France

| Need | Primary | Licence / cadence | Format, size, coverage | Notes |
|---|---|---|---|---|
| Fixed speed cameras | data.gouv **"Liste des radars fixes en France"** id `6712583387af110196942793`, Ministry of Interior | Lov2, annual, last update 30/12/2025 | CSV `;`, 3 309 rows, 6 cols: `Numéro;Type;Date de mise en service;VMA;Latitude;Longitude` | 7 type codes (ETT 1 492, ETF 605, ETD 554, ETFR 496, ETPN 69, ETVM 66, ETU 27); `VMA` = `NA` on 678 rows; 103 rows overseas; **no direction, no road name**; 2024 layout differs (column order/date format) — parser must accept both |
| Camera enrichment | OSM `highway=speed_camera` (Overpass / Geofabrik) | ODbL, live; 3 953 FR elements (3 952 nodes + 1 relation) as of 2026-12-19 17:50Z | 63 % `maxspeed`, 42 % `direction` bearing, `ref`, `enforcement` | Merge on proximity + bearing; direction-aware arrows; attribution required |
| Legacy/historical enrichment | data.gouv community "Radars automatiques" id `5b3f9369c751df4bbdb0a1ea` | Lov2, **stale since 2018** | CSV with `direction, equipement, route, longueur_troncon_km, vitesse_*` | Not authoritative; useful only for fields the official file lacks (road, direction) |
| ExCam camera DB | Highway Radar **ExCam spec** ([highwayradar.com/excam](https://highwayradar.com/excam), opened 2026-12-19) + WzSabre world DB (`wzsabre.rocks/cameras.download`, meta date 2026-10-18) | Format: open, free, backward-compatible; **DB licence/provenance: none stated** | XZ JSON-lines, 123 145 features world, **12 519** in France bbox, `dir` on 10.3 %, `flg` bitmask documented (bit0 speed … bit13 ANPR) | ExCam spec **is** published (bits 0–13, `_meta`, `_link` online variant) — `03` §8.3's "not a published spec" is superseded by this opened page; WzSabre DB has mojibake street names and bbox fringe (DE/BE/CH), 6 rows at 10 km/h |
| Live road events | **TIPI / Bison Futé** `http://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/content.xml` | Lov2, continuous, no key | DATEX II v2 XML, 1.45 MB; snapshot 2026-12-19 18:24 had 171 situations / 268 records (MaintenanceWorks 49, VehicleObstruction 37, Accident 6, WeatherRelatedRoadConditions 11…) | **Non-conceded (DIR) network only** — motorway concessionaires (SANEF, APRR…) publish separately |
| Weather | **Météo-France Vigilance** archive `files.data.gouv.fr/meteofrance/data/vigilance/metropole/<YYYY>/<MM>/<DD>/<HHMMSS>/` (`CDP_CARTE_EXTERNE.json`, `CDP_TEXTES_VIGILANCE.json`) | Lov2, open, daily folders | JSON, department colour map + text bulletins | Department-level only; resolve latest `HHMMSS` folder yourself; portal API needs an account |
| Commercial incidents | HERE Traffic v7 `/v7/incidents`, TomTom Traffic Incidents, Mapbox `driving-traffic` incidents | Commercial keys; HERE Limited Plan excludes "Safety Enhancement Alerts" use cases | — | Optional, for concession-authority coverage; Mapbox incidents are route-scoped only |
| Waze | Waze Data Feed (GeoRSS, 2-min, ≤5 000 events) | Waze for Cities partner only | — | Not self-service; the only Waze path in an Android app is a SABRE proxy |
| Not usable | Sytadin (Île-de-France, link-only terms, no API), Infotrafic (`infotrafic.gouv.fr` DNS-dead; `.com` JS shell) | — | — | — |

**Mobile radars:** no official feed exists (official dataset is explicitly "radars automatiques fixes"). They surface only via crowd sources (SABRE proxies) — display them if SABRE is enabled, never as a core promise.

**Data pipeline (inference, not yet built):** weekly CI job downloads the official CSV + an OSM extract → normalise to one internal `Camera` record (`id, lat, lon, type, vma, dir[], source, confidence`) → export an `cameras.excam` per app release (so the app can also feed Highway Radar's ExCam consumer path) and a Room/SQLite table for the app. TIPI `content.xml` polled at ~2–5 min while driving (only when SABRE/crowd source enabled), cached.

---

## 7. Android platform constraints and implementation risks

- **Manifest:** `<queries>` for `com.highwayradar.app` + `<intent><action android:name="app.sabre.HANDSHAKE"/></intent>`; `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_FINE_LOCATION`/`ACCESS_COARSE_LOCATION`, `POST_NOTIFICATIONS` (API 33+), `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` (if a proxy/service is shipped), `RECEIVE_BOOT_COMPLETED` only if the proxy ships.
- **BFSL (Android 12+, tightened in 15/16):** a background `BroadcastReceiver` cannot start a foreground service from a SABRE broadcast. SABRE Plus's escalation chain is the reference: `startForegroundService()` → exact alarm (`SCHEDULE_EXACT_ALARM` API 31–32, `USE_EXACT_ALARM` 33+) → expedited `OneTimeWorkRequest` → `ServiceStartWorker`. A host must show a "plugin not responding" state; `USE_EXACT_ALARM` is Play-restricted (sideloading is the realistic distribution for plugins).
- **Battery optimisation:** whitelisting required for host and proxy; `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` + onboarding screen.
- **FGS type:** `specialUse` (no runtime prerequisites, Play Console justification) vs `dataSync` (6 h/24 h cap on targetSdk 35+, not launchable from `BOOT_COMPLETED`).
- **HR quirks:** HR caches the first plugin's package/name/id (maintainer claim, CHANGELOG 1.9.2/1.9.3/1.9.6) and keeps firing `app.sabre.wzsabre.REQUEST`; HR's own camera DB is US/Canada-only → France must come from RadarWay's data; HR 3.2 parser strict (extra key rejects the batch); `supported_sources` mismatch can crash HR (NPE/IOOB).
- **JBV1:** enabling a SABRE plugin disables its "query other users" feature; plugin-based CSA API is "forced" since 2026 (RDForum extracts). JBV1 is an alternative host, not a requirement.
- **Vela Maps:** SABRE Plus pins `app.vela` by signing certificate, but public Vela source has zero SABRE references → SABRE host lives in a non-public build or the pin is anticipatory. Do not plan around Vela.
- **Waze via WzSabre:** emulates Waze's private mobile protocol with an anonymous session — fragile, ToS-sensitive, breaks without notice. Treat as best-effort, feature-flagged, never a core source.
- **iOS:** Highway Radar iOS exists (Jan 2026); SABRE is Android-intent based → no cross-platform path. RadarWay is Android-only.

---

## 8. Recommended architecture (modules)

```
:app            Compose/Views UI, map (MapLibre), settings, skins (flavor res + skin.json)
:core-model     Alert, Camera, RoadEvent, Source enums, SABRE type mapping
:core-data      Room DB, official CSV importer, OSM/ExCam importer, TIPI DATEX client, Vigilance client, tile/style config
:core-sabre-host  discovery (<queries>), handshake, fetch, reply receiver, alert merge, "SABRE unavailable" state
:sabre-proxy    (optional, separate applicationId app.sabre.radarway) FGS, receiver, ExCam/alert export, allowlist
:skin-*         (optional) flavor-specific res/assets only
```

Build: Kotlin, AGP + Gradle wrapper, `flavorDimensions += "skin"`; minSdk 23 (MapLibre floor), targetSdk 36 (current Play requirement as of 2026 — verify before release); JDK 17; no NDK.

---

## 9. Phased plan

| Phase | Deliverable | Verification |
|---|---|---|
| P0 (1–2 days) | Skeleton app: MapLibre `MapView` + Compose, OpenFreeMap style, location permission flow, hard-coded 10 cameras from the official CSV | App builds, map renders, markers at the 10 coordinates, attribution visible |
| P1 (3–5 days) | Official CSV + ExCam importer → Room DB; camera markers with direction arrows (OSM bearing where present); cluster + follow-driver camera; alert sheet | Unit tests on CSV parser (both 2024/2025 layouts, `NA` VMA, overseas filter); 3 309 rows load; marker count matches |
| P2 (3–5 days) | Skins: 2 flavors, tokens, `skin.json`; verify a second APK with different name/icon/colours | `assembleSkinA` / `assembleSkinB` produce two APKs with distinct labels/icons |
| P3 (3–5 days) | TIPI DATEX client + Vigilance client + alert cards; 5-min polling only while driving | Snapshot parse test against the 2026-12-19 `content.xml` (171 situations / 268 records); offline fixture |
| P4 (3–5 days) | SABRE host module: discovery, handshake, fetch, merge; feature flag; "no plugin found" state | adb against SABRE Plus (`app.sabre.wzsabre`) on a device/emulator, or unit tests with a fake proxy receiver; logcat tags `SABREProxy SABREService CHPSource` |
| P5 (later) | `app.sabre.radarway` proxy APK (ExCam export + RadarWay alerts into HR/JBV1) | Install alongside HR, handshake, fetch returns `n_batches`/`alerts[]`; 9-field strict JSON verified |

Each phase ends with `./gradlew test` + `assembleDebug` and an on-device smoke check where a device is available; no phase claims "works" from a build log alone.

---

## 10. Open questions and gaps

1. **User-owned:** host, plugin, or both? (See §2.) The architecture supports all three; the first sprint differs.
2. **`applicationId` policy:** one shared package + runtime skin (recommended) vs one package per skin (per-skin Play listing) — needs a product decision before P2.
3. **Device verification not possible in this environment:** no Android SDK/emulator was built or run; all Android/SABRE claims rest on opened docs/source, not on execution. Needs a device or emulator with Highway Radar + SABRE Plus installed.
4. **Highway Radar discovery allowlist:** does HR enumerate all `app.sabre.*` or only `app.sabre.wzsabre`? Not testable without a device.
5. **WzSabre licence for the ExCam DB:** no licence text on wzsabre.rocks; redistribution rights unclear → ship our own ExCam built from official CSV + OSM, do not redistribute WzSabre's DB.
6. **HR Play Store availability in France** and **HR 3.2 exact accepted field set** — not verified from an opened page (Play fetch blocked).
7. **Official radar documentation PDF** (`…-v2.pdf`, 461 245 B) and the **2026** edition of the official CSV were not opened; the 12-2025 file is the latest confirmed.
8. **The `cahier des charges.txt` in the workspace is empty** — no written spec exists to check these decisions against.
9. **Snippet-only items** (labelled in the strand files): TomTom incident schema, Mapbox incident field list, HERE pricing, Waze for Cities eligibility, Infotrafic leads, TomTom map styling, OsmAnd camera layer.

---

## 11. Sources

All opened 2026-12-19 unless noted; the full evidence tables with per-claim sources are in the strand files (§1 links). Principal primary sources:

- SABRE protocol v1.2 — [sabre.app/tech](https://sabre.app/tech)
- Highway Radar — [highwayradar.com](https://highwayradar.com/), [SABRE plugin page](https://book.highwayradar.com/features/crowdsourced/sabre_plugin.html), [ExCam spec](https://highwayradar.com/excam)
- SABRE Plus proxy — [nicglazkov/highway-radar-sabre-plus](https://github.com/nicglazkov/highway-radar-sabre-plus)
- WzSabre — [wzsabre.rocks](https://wzsabre.rocks/), `/cameras`, `/cameras.download`
- JBV1 — [jbv1app.com](https://jbv1app.com/) (no SABRE mention on homepage)
- Official radar dataset — [data.gouv.fr/liste-des-radars-fixes-en-france](https://www.data.gouv.fr/fr/datasets/liste-des-radars-fixes-en-france/) (API id `6712583387af110196942793`)
- Community dataset — [data.gouv.fr/radars-automatiques](https://www.data.gouv.fr/fr/datasets/radars-automatiques/)
- TIPI/Bison Futé — [content.xml](http://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/content.xml)
- Météo-France Vigilance — [data.gouv dataservice](https://www.data.gouv.fr/fr/dataservices/api-bulletin-vigilance/), archive `files.data.gouv.fr/meteofrance/data/vigilance/metropole/`
- OSM Overpass — [overpass-api.de](https://overpass-api.de/api/interpreter), tag [highway=speed_camera](https://wiki.openstreetmap.org/wiki/Tag:highway%3Dspeed_camera)
- MapLibre — [maplibre-native](https://github.com/maplibre/maplibre-native), [artifacts](https://maplibre.org/maplibre-native/android/examples/artifacts/), [getting started](https://maplibre.org/maplibre-native/android/examples/getting-started/), [OfflineManager](https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.offline/-offline-manager/index.html), [Maven metadata](https://repo1.maven.org/maven2/org/maplibre/gl/android-sdk/maven-metadata.xml)
- osmdroid — [osmdroid](https://github.com/osmdroid/osmdroid), [Maven metadata](https://repo1.maven.org/maven2/org/osmdroid/osmdroid-android/maven-metadata.xml)
- OpenFreeMap — [openfreemap.org](https://openfreemap.org/) · Protomaps — [protomaps.com](https://protomaps.com/) · tileserver-gl — [github.com/maptiler/tileserver-gl](https://github.com/maptiler/tileserver-gl)
- Android build variants — [developer.android.com/build/build-variants](https://developer.android.com/build/build-variants) · FGS start restrictions — [restrictions-bg-start](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) · Dynamic color — [dynamic-colors](https://developer.android.com/develop/ui/views/theming/dynamic-colors) · Play Feature Delivery — [feature-delivery](https://developer.android.com/guide/playcore/feature-delivery)
- HERE Traffic API — [docs.here.com/traffic-api](https://docs.here.com/traffic-api/docs/incidents-here-traffic-api-v7-concepts) · TomTom — [docs.tomtom.com/pricing](https://docs.tomtom.com/pricing) · Mapbox Directions — [docs.mapbox.com/api/navigation/directions](https://docs.mapbox.com/api/navigation/directions/) · Waze Data Feed — [support.google.com/waze/partners](https://support.google.com/waze/partners/answer/10618035?hl=en)

**Scratch files:** `research/_tmp/` (downloaded CSVs, `content.xml` snapshot, ExCam probe, cloned repos, RDForum extracts) was deleted after synthesis; figures labelled "recomputed" in `02`/`03` were computed against those files on 2026-12-19 and cannot be re-run from the workspace. The source URLs in `03` §3.2 are the reproducible inputs.

**Blocked / unopenable:** `rdforum.org/threads/104240` (login 403), `rdforum.org/threads/102737` (403), WzSabre APK `/download` (served as binary, not fetched), Play Store Highway Radar listing (truncated), Mapbox ToS body (navigation chrome only), `infotrafic.gouv.fr` (DNS dead), `sytadin.fr` robots.txt (404). None of these is used as evidence.
