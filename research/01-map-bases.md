# 01 — Open-source Android map app candidates as the base for a SABRE host ("RadarWay")

**Date:** 2026-12-19 · **Author:** research subagent `map-bases` · **Status:** final
**Question:** which existing open-source Android map app / starter can serve as the base for a lightweight, skinnable French radar + hazard map app that **hosts SABRE plugin APKs** (SABRE protocol v1.2)?
**Out of scope:** legal/regulatory analysis of radar data use in France (covered by other strands). License facts are reported as facts, not as legal advice.

---

## 1. What the host app must do (from the SABRE spec)

Source: [SABRE Protocol v1.2](https://sabre.app/tech) (opened 2026-12-19); ecosystem context from [sabre.app](https://sabre.app/) and [Highway Radar — SABRE plugin docs](https://book.highwayradar.com/features/crowdsourced/sabre_plugin).

- The **host app** exchanges crowd-sourced alert data with **proxy apps** (plugin APKs, package names must start with `app.sabre.`), which do the network I/O against their own servers.
- **All data is exchanged over standard Android broadcast intents** carrying JSON in a `String` extra named `data`; unknown JSON fields must be ignored; JSON is the wire format (YAML in the doc is illustrative only).
- **Broadcasts to a proxy must be explicit**: package name + receiving class `<packageName>.MainBroadcastReceiver` (needed "to overcome broadcast limitations added in Android O"). Broadcasts from proxy to host do not name a target class.
- **Handshake:** the host lists installed apps, keeps those starting with `app.sabre.`, picks one, and sends a handshake containing `protocol_version: 1` and `response_action: "@action_discovery_response"`. The doc shows the action as `ACTION: app.sabre.HANDSHAKE` in the message block and states on the next line that "the action of intent should look like `app.sabre.<plugin_name>.HANDSHAKE`" — a contradiction inside the spec that an implementer must resolve (see §7 gaps).
- **Discovery response** (proxy → host) advertises: `id`, `name`, `version`, `supported_sources` (`id`, `name`), `request_action`, `report_action`, `confirm_action`, `discard_action`, `shutdown_action`, `alternative_startup_activity`.
- **Reporting** requires the driver's position: `lat`, `lon`, and an `alert_id` matching the one received in the alert response. A boolean `test` field (new in v1.2) tells the proxy to simulate the interaction without sending anything. Confirm and discard are **fire-and-forget** (no response; the proxy may toast on failure).
- Android 11+ package visibility means the host must declare visibility of `app.sabre.*` packages (e.g. `<queries>` entries in the manifest, or the `QUERY_ALL_PACKAGES` permission) before it can enumerate them — *inference from the Android platform rules, not stated in the SABRE document*.

**Key architectural consequence:** the SABRE host is a pure Kotlin/Java app-layer component (PackageManager query + BroadcastReceiver + JSON). **"Host a plugin" does not require any plugin framework from the map engine** — none of the candidates below ships an APK-plugin host, so this layer is hand-written regardless of the base chosen. The base only has to provide: a map, marker/overlay drawing, an alert UI (banners, list, sound), theming, and a foreground service.

**No open-source SABRE host app exists.** Host apps named by the spec are JBV1 and Highway Radar (both closed-source). The only open-source SABRE implementation found is a **proxy/plugin**: [`nicglazkov/highway-radar-sabre-plus`](https://github.com/nicglazkov/highway-radar-sabre-plus) — MIT, Android 7.0+ (API 24), package `app.sabre.wzsabre` (a drop-in replacement for the closed `wzsabre` plugin so Highway Radar discovers it automatically), foreground notification while feeding alerts. GitHub repository searches for a SABRE host returned no results (see §6).

---

## 2. Comparison table

| Candidate | License (verified) | Language / UI stack | min / target / compile SDK | Map engine & tiles | Offline maps | Theming / skinning | Plugin / extension architecture | Activity | Fit as RadarWay base |
|---|---|---|---|---|---|---|---|---|---|
| **osmdroid — `OpenStreetMapViewer` sample app** | Apache-2.0 | Java; Android Views + Fragments (`samplefragments/`), no Compose | app: 21 / 30 default (property-overridable) / 34; lib core minSdk 8 | `MapView`; pluggable `TileSource`s (OSM, WMS, Mapsforge `.map`, GeoPackage, shapefile); no bundled map data | Yes — tiles cached on disk and read back; offline tile sources; Mapsforge module | Views + resources; `TileSource`/tile overlay hooks; `Overlay` hierarchy for icons/shapes | None (plain `Overlay`s); SABRE layer is app code | **Archived** 2024-11-20; last release **6.1.20** (2024-08-18) | **Best structural fit** (small Java app, trivial overlays); maintenance risk acceptable if forked/vendored |
| **MapLibre Native Android** | BSD-2-Clause | C++ native core + Java/Kotlin wrapper; sample is "Empty Views Activity" (Views), no Compose sample | 23 / 34 (test 33) / 34; Java 11 source/target | MapLibre GL renderer; vector tiles (MVT), PMTiles, raster; style JSON with layers/sources; sprites | Via style sources / PMTiles / cached tiles (not a turnkey offline world) | Style JSON: data-driven styling, expressions, feature-state, custom sprites; runtime layer styling | Renderer-level "Plugin API" (experimental **C** `mln/plugin/plugin_api.h`, OpenGL ES + Vulkan) — not an APK plugin host | Very active (pushed 2026-12-17) | **Library only, no app**: you write the whole app yourself (~modern styling & 3D); heaviest build (CMake/NDK) |
| **Organic Maps** | Apache-2.0 (`LICENSE` is a symlink → `LICENSES/Apache-2.0.txt`) | C++ core (JNI) + Java Android app; Kotlin enabled only in `app` module | 21 / 36 / 37; NDK 29.0.14206865; Java 17 | Own C++ vector engine; `.mwm` offline maps from OSM data; styles in `data/styles/{default,outdoors,vehicle}` | First-class: offline-first, downloadable country/region maps | Style files (`data/styles/*`) + Android resources; "Dark Mode"; flavors google/web/fdroid/huawei | None | Very active; release `2026.12.02-5-android` (2026-12-02); 16,373 ★ | **Heavy fork**: full offline routing app; overriding branding/attribution is required by README (visible "Organic Maps Project" + link); C++ core, 1,007-file Android module tree |
| **CoMaps** | Apache-2.0 (LICENSE + NOTICE + `data/copyright.html`) | Fork of Organic Maps; C++ core + Android app; Kotlin DSL build; **Java 21** toolchain | 21 / 36 / 36; NDK 28.2.13676358 | Same family as Organic Maps: offline vector `.mwm` maps, OSM data, generated styles (`docs/STYLES.md`) | First-class offline | Same style-generation pipeline; res/values + style files | None | Very active; tags through **v2026.11.07-16**; 681 ★; canonical repo on Codeberg | Same weight class as Organic Maps, but **no public issue tracker on GitHub** (`has_issues: false`) and Windows builds need WSL; only worth it if you want the full offline router |
| **OsmAnd** | **GPLv3** code + **CC-BY-NC-ND 4.0** artwork/UI/UX; publishing to Google Play/Amazon/Apple Store "must be done with written permission" | C++ core (`OsmAndCore` AAR from `master-snapshot`) + Java/Compose/AIDL app | 24 / 36 / 36; Java 17; buildTools 36.0.0 | Own vector engine, offline per-region maps, online tiles, satellite (Bing), GPX overlays | First-class offline; free tier 16 map files | Map styles + themes; limited for third parties via AIDL | In-process **`OsmandPlugin`** classes (`net.osmand.plus.plugins`), compiled into the app — not installable APK plugins | Very active; `versionName 5.6.0`, versionCode 5650 | **Reject** for a proprietary/skinnable app: NC-ND UI + store restriction + 1.5 GB repo + Jenkins signing + snapshot core AAR |
| **OsmAnd AIDL API + `osmand-api-demo`** (alternative integration route) | AIDL API page: "No License issues - available for all possible purposes"; demo repo Java, no SPDX | Java; demo has `OsmAnd-api-sample`, `OsmAnd-map-sample` (AGP 8.10.1, Kotlin 2.1.20, OsmAnd Ivy repo) | n/a (separate app talks to OsmAnd) | OsmAnd's map, driven by intents/AIDL (add map view, points on map, navigate) | Depends on OsmAnd installed | "Limited branding (branded logo/profiles/map styles)" — per OsmAnd API page | None | Demo active (pushed 2026-12-03); 104 ★ | **Not a base**: requires OsmAnd installed, limited UI, no custom overlays/alert UI; only useful as an optional "open in OsmAnd" hook |
| **Other:** `maplibre/maplibre-navigation-android` | MIT | Java; navigation SDK for MapLibre (turn-by-turn, no turnkey app) | not checked | MapLibre | — | — | — | Active (pushed 2026-12-14), 224 ★ | Not a base: routing SDK, no app shell |

---

## 3. Per-candidate notes

### 3.1 osmdroid + `OpenStreetMapViewer` (primary recommendation)

- **Repo:** <https://github.com/osmdroid/osmdroid> · Java · Apache-2.0 · 3,081 ★, 1,012 forks, 306 open issues · **archived** (`archived: true`), last push 2024-11-20.
- **README:** "osmdroid is now archived and will no longer receive updates or new releases"; "almost full/free replacement for Android's MapView (v1 API)"; modular tile-provider system with online/offline tile sources and overlays; the library **does not provide map data/tiles**; community-supported. Latest release **6.1.20 (2024-08-18)**; dev line `6.1.21-SNAPSHOT`; Maven `org.osmdroid:osmdroid-android`.
- **Sample app = the skeleton:** `OpenStreetMapViewer/` — `build.gradle` says `description = 'OpenMap in the Play Store, the example app for using osmdroid'`, `applicationId "org.osmdroid"`, `minSdkVersion 21`, `targetSdkVersion` default 30 (property-overridable), `compileSdk` default 34, `multiDexEnabled = true`; it consumes the in-repo modules `:osmdroid-android`, `:osmdroid-geopackage`, `:osmdroid-mapsforge`, `:osmdroid-wms`, `:osmdroid-shape`, plus appcompat 1.6.1, material 1.11.0, mapsforge 0.21.0, ACRA 4.7.0; Espresso/UIAutomator/Compose-UI-test deps exist for its tests. Its `README.md` is a 37-byte stub ("This is the sample app on Google Play").
- **UI code layout:** `OpenStreetMapViewer/src/main/java/org/osmdroid/` has `ISampleFactory`, `SampleFactory.java`, `samplefragments/BaseSampleFragment.java` (+ `animations`, `tilesources`, `ui`, … sub-packages) — classic **Views + Fragments** sample gallery, not Compose. That is exactly the kind of small, readable app shell a radar overlay app wants: replace the gallery with one map screen.
- **Overlay API (verified by directory listing of `osmdroid-android/src/main/java/org/osmdroid/views/overlay/`):** `Overlay` (base), `Marker`, `ClickableIconOverlay`, `FolderOverlay`, `DefaultOverlayManager`/`OverlayManager`. Icons can be rotated and tapped (`ClickableIconOverlay` is the natural base class for a radar/hazard marker that opens a detail/confirm dialog); `FolderOverlay` groups a layer (e.g. "radars", "hazards") so it can be toggled as one unit.
- **Tile/skin control:** a `TileSource` can point at any XYZ tile server (OSM, French IGN/OSM-FR raster, your own), or at offline tiles; raster **tile overlays** (`TilesOverlay`) can restyle/overlay; `Configuration`/preferences control cache. There is no vector-style theming — skins are Android resources (colors, drawables, layouts), which is simple and keeps APK size tiny.
- **Activity/support:** archived → **no upstream fixes** (API-level compatibility, Android 15/16 edge-to-edge, security bugs). Mitigation: the library is small and Apache-2.0, so vendoring/forking is cheap; and the app can consume `org.osmdroid:osmdroid-android:6.1.20` from Maven Central while owning its own app module. Default `targetSdk 30` is below current Play requirements and must be raised in the fork/skeleton — a known, bounded piece of work.
- **Size/weight:** pure Java, no NDK, no CMake, Android Studio-only build. This is the lightest candidate by a wide margin.

### 3.2 MapLibre Native Android

- **Repo:** <https://github.com/maplibre/maplibre-native> · C++/Java · BSD-2-Clause · 2,357 ★, 728 forks, 700 open issues, very active (pushed 2026-12-17).
- **What it is:** "library for embedding interactive map views with scalable, customizable vector maps onto Android devices". **No turnkey app in the repo** — the getting-started in `platform/android/README.md` tells you to create a new "Empty Views Activity" (Kotlin, Groovy DSL) and add `org.maplibre.gl:android-sdk:<version>` (e.g. 11.8.0) from Maven Central; the "sample" is that minimal activity. `platform/android/app` does not exist (404).
- **Modules:** `MapLibreAndroid/build.gradle.kts`: `minSdk = 23`, `compileSdk = 34`, namespace `org.maplibre.android`, Java 11 source/target; `flavorDimensions += "renderer"` with `opengl`, `vulkan`, `webgpuDawn`, `webgpuWgpu`, `multiBackend` (+ `…WithPluginApi` flavors) and NDK/CMake native builds, CCache; test/lint target 33.
- **Plugin story:** its "Plugin API" is an experimental **C** renderer plugin API (`include/mln/plugin/plugin_api.h`, `-DMLN_WITH_PLUGINS=ON`; OpenGL ES + Vulkan, not WebGPU). It is **not** an APK plugin host — unrelated to SABRE's proxy APKs.
- **Fit:** excellent if RadarWay wants **vector tiles, data-driven styling, smooth rotation/3D and a custom style JSON**, at the cost of writing the entire app (map screen, alert overlay as `SymbolLayer`/`GeoJsonSource`, clustering via `circle`/`symbol` layers) and a C++/NDK toolchain for local builds (Maven artifacts avoid the NDK for the app itself). `minSdk 23` trims extremely old devices. Views API, no Compose in the sample.
- **Verdict:** **strong runner-up**; the right pick only if raster tiles are judged insufficient.

### 3.3 Organic Maps

- **Repo:** <https://github.com/organicmaps/organicmaps> · C++ · **Apache-2.0** (the 23-byte `LICENSE` is a symlink to `LICENSES/Apache-2.0.txt`, full Apache 2.0 text) · 16,373 ★, 1,807 forks, 3,886 open issues · very active; release **`2026.12.02-5-android`** (2026-12-02; APK asset ~66 MB; notes: OSM data as of 2026-12-02, Android Auto fixes, faster map animations, walking route difficulty).
- **README:** "privacy-first offline maps & GPS app for hiking, cycling, biking, and driving"; offline maps, voice turn-by-turn navigation, subway/transit, offline search, KML/KMZ/GPX/GeoJSON import-export, Dark Mode, Wikipedia; "no ads, no tracking, no data collection". Binary map data (`.mwm`) is under a separate `DATA_LICENSE.txt`.
- **Attribution obligation for forks:** README requires forks to visibly mention "Organic Maps Project" with a clickable link to <https://organicmaps.app> in the About/Main Menu; white-label inquiries go to legal@organicmaps.app. A skinnable radar app would carry that notice.
- **Build:** `android/gradle.properties`: `propMinSdkVersion=21`, `propTargetSdkVersion=36`, `propCompileSdkVersion=37`, `propNdkVersion=29.0.14206865`; `common-config.gradle`: Java 17 source/target, `enableKotlin = false` by default (Kotlin allowed per-module via `enableKotlin = true`; `app` enables it); flavors `google` (Play), `web`, `fdroid`, `huawei`. `android/CLAUDE.md` documents structure: `app/` (Activities, Fragments, UI), `sdk/` (JNI wrapper around C++ `Framework`), `libs/car/` (Android Auto), `libs/` (api, branding, downloader, routing, utils); build command `cd android && ./gradlew assembleGoogleDebug -Parm64`; min SDK 21, "target SDK: latest stable", NDK 29+, CMake 3.22.1+.
- **Theming:** map styles are declarative files under `data/styles/{default,outdoors,vehicle}` (style generator + `docs/STYLES.md` family), so a radar skin can restyle the map itself, not just the UI chrome.
- **Fit:** it is an **app, not a library** — using it means maintaining a fork of a multi-million-user product (`sdk/` + `app/`), carrying C++/NDK, Android Auto, wear, and its release machinery; overlays for live radar alerts would be added as `Bookmark`s/custom features in the C++ core path (no generic "draw my live markers" API was verified in this pass). Heavy but real offline search + routing is free.

### 3.4 CoMaps

- **Repo:** <https://github.com/comaps/comaps> (GitHub mirror; **canonical repo is <https://codeberg.org/comaps/comaps>**) · C++ · Apache-2.0 · 681 ★, 83 forks, **`has_issues: false`** (issues disabled on GitHub) · very active; tags `v2026.11.07-16`, `v2026.10.05-19`, `v2026.09.23-2-car`, `v2026.09.08-3-apple`, `v2026.08.31-14`.
- **README:** community-led fork of Organic Maps (originally Maps.ME); offline-first navigable maps; no tracking/ads; "Lightweight: Battery- and space-efficient"; Android/iOS/macOS/Linux; outdoor mode; turn-by-turn voice; bookmarks; offline Wikipedia; transit layer; track recording; KML/KMZ/GPX; dark mode; built-in OSM editor; Android Auto + CarPlay; app IDs `app.comaps.google` / `app.comaps.fdroid`.
- **Build:** Kotlin DSL (`android/app/build.gradle.kts`): `java.toolchain 21`, `ndkVersion = "28.2.13676358"`, `namespace = "app.organicmaps"` (kept for `stripWebReleaseDebugSymbols`), `propMinSdkVersion=21`, `propTargetSdkVersion=36`, `propCompileSdkVersion=36` (`android/gradle.properties`), Kotlin/Java sources still rooted at `app/organicmaps/`. `docs/INSTALL.md`: ≥ 4 GB RAM, 20–30 GB disk, ~2–5 GB download, full repo ~3 GB; `git clone --recurse-submodules --shallow-submodules https://codeberg.org/comaps/comaps.git`; `./configure.sh` builds a Python `.venv`; **Windows 10/11 requires WSL** (or the Visual Studio Developer Command Prompt, non-WSL path); styles and map files are generated (`MAPS.md`, `STYLES.md`).
- **Fit:** identical weight class to Organic Maps (same C++ core, same offline routing). Two extra risks: the GitHub mirror has no issue tracker (development discussion lives on Codeberg, whose API returned 403 to this research tool), and the Windows build requires WSL. Choose over Organic Maps only if avoiding the Organic Maps attribution/white-label clause matters (Apache-2.0 alone, no "Organic Maps Project" notice requirement found in the CoMaps README).

### 3.5 OsmAnd

- **Repo:** <https://github.com/osmandapp/OsmAnd> · Java · **GPLv3** for code and **CC-BY-NC-ND 4.0** for artwork/UI/UX, per `master/LICENSE` (Copyright © 2010–2026 OsmAnd BV) · 6,189 ★, 1,280 forks, 3,575 open issues · very active (`versionName 5.6.0`, versionCode 5650; `minSdk 24`, `targetSdk 36`, `compileSdk 36`, buildTools 36.0.0; Java 17 + Compose + AIDL; flavors `nightlyFree`, `androidFull`, `gplayFree`, `gplayFull`, `huawei`, `opengl`; signing expects `/var/lib/jenkins/osmand_key`; core pulled as `net.osmand:OsmAndCore_android*.jar/ AAR` `master-snapshot`).
- **License restriction (quoted from `LICENSE`):** UI Design and UX work — layout and icons — are under CC-BY-NC-ND 4.0 (`OsmAnd/res` and others); "Publishing applications using the OsmAnd UI/UX code to Google Play, Amazon Market, or Apple Store must be done with written permission." Some artwork is proprietary. Qt integration is LGPL; generated voice files proprietary.
- **Plugin architecture:** `OsmAnd/src/net/osmand/plus/plugins/OsmandPlugin.java` + per-feature packages (`weather`, `srtm`, …) — **in-process plugins compiled into the APK**, enabled/disabled at runtime via `PluginInfoFragment`/`PluginDisabledBottomSheet`. There is no installable-APK plugin mechanism, and nothing SABRE-like.
- **Verdict:** **reject.** Even if GPLv3 were acceptable for open-sourcing RadarWay, the NC-ND UI/UX + written-permission clause blocks a skinned store distribution without OsmAnd's consent; and the codebase is an order of magnitude larger than needed for a radar map.

### 3.6 OsmAnd AIDL API and `osmand-api-demo` (separate integration route)

- The [OsmAnd API / SDK page](https://www.osmand.net/docs/technical/osmand-api-sdk/) lists two Android-only options: the **AIDL API** (pros: "No License issues - available for all possible purposes", "Always supported, versionned & maintained by OsmAnd Team", "Smallest size (2 MB)"; cons: requires OsmAnd installed, limited methods, **limited branding** — branded logo/profiles/map styles, no code/UI passing) and the **Full Library SDK** (70–150 MB, "Strict code License, exactly the same as OsmAnd code itself", "No full documentation", "API is Not stable", server APIs need OsmAnd's consent).
- `osmandapp/osmand-api-demo` (Java, 104 ★, pushed 2026-12-03) holds `OsmAnd-api-sample` and `OsmAnd-map-sample` (AGP 8.10.1, Kotlin 2.1.20, `OsmAndBinariesIvy` repo at builder.osmand.net). The API is not a UI toolkit: it gives you "add map view / points on map / navigate" intents into OsmAnd's own UI.
- **Verdict:** not a base. Could only be an optional "open location in OsmAnd" shortcut in RadarWay.

### 3.7 Other candidates checked

- `maplibre/maplibre-navigation-android` — MIT, Java, 224 ★, active (pushed 2026-12-14). A navigation SDK (routing/guidance) on top of MapLibre, **not** an app shell.
- The MIT SABRE **proxy** `nicglazkov/highway-radar-sabre-plus` is the closest thing to reference code, but it implements the plugin side (`app.sabre.wzsabre`, API 24+, foreground notification, battery-optimisation prompt, requires Highway Radar). Useful to read for intent names/extras and the `test` flag; it is not a host and not a map app.
- No Compose + osmdroid starter template was verified in this pass (not searched further; omdroid's own sample is Views-based). A new Compose screen wrapping `AndroidView { MapView(it) }` is trivial to write and does not change the recommendation.

---

## 4. Ranked recommendation

| Rank | Base | Why |
|---|---|---|
| **1 — Primary** | **osmdroid `OpenStreetMapViewer` sample** (`https://github.com/osmdroid/osmdroid`, directory `OpenStreetMapViewer/`), Apache-2.0 | Smallest working map app in existence that is legally clean: pure Java, Views, minSdk 21, no NDK, Apache-2.0; overlays are a first-class API (`Marker`, `ClickableIconOverlay`, `FolderOverlay`); any raster tile source (OSM FR, IGN, self-hosted) or cached offline tiles; skins = Android resources; the SABRE host is an independent app-layer module. Build risk: **archived since Nov 2024** → fork or consume `org.osmdroid:osmdroid-android:6.1.20` from Maven Central and raise `targetSdk` from the default 30 yourself. |
| **2 — Alternative (offline routing wanted)** | **CoMaps** (`https://codeberg.org/comaps/comaps`, GitHub mirror `comaps/comaps`), Apache-2.0 | Active Apache-2.0 fork of Organic Maps with turn-by-turn, offline `.mwm` maps, Android Auto; no attribution clause found. Cost: C++/NDK, Java 21, Windows needs WSL, issues only on Codeberg. |
| **3 — Alternative (vector styling matter is high)** | **MapLibre Native Android**, BSD-2-Clause | Very active, permissive, best-in-class vector styling/data-driven layers; but it is a **library**: you write the whole app. minSdk 23, Views. |
| **4 — Only if a full offline app shell is truly needed** | **Organic Maps**, Apache-2.0 | Mature, 6M+ users, offline by default; mandatory "Organic Maps Project" notice + link in About/Main Menu; heavy C++ fork. |
| **✗ Reject** | **OsmAnd** | GPLv3 + CC-BY-NC-ND 4.0 UI/UX with written-permission requirement for Play/Amazon/Apple publishing; in-process plugins only; huge codebase. |
| **✗ Not a base** | OsmAnd AIDL API / `osmand-api-demo`; `maplibre-navigation-android`; `highway-radar-sabre-plus` (proxy) | Require OsmAnd installed / routing SDK only / wrong side of the protocol. |

### Concrete starting skeleton

1. **Fork or copy `OpenStreetMapViewer/`** from <https://github.com/osmdroid/osmdroid> (it is the sample app project; its `build.gradle` is the manifest of what a minimal osmdroid app needs).
2. Set `applicationId` to RadarWay's own id (do **not** keep `org.osmdroid`), `minSdk 21`, `targetSdk 34+`, keep `:osmdroid-android` as a project module or switch to `org.osmdroid:osmdroid-android:6.1.20`.
3. Strip the sample gallery (`samplefragments/`, `samples/`, `ISampleFactory`, `SampleFactory`) and keep one `MapView` activity: `MapView` + `MapTileProviderBasic` + a `TileSource` for the base map and optionally an overlay `TileSource` for custom tiles.
4. Add alert rendering as `Overlay` subclasses: `ClickableIconOverlay` (or `Marker`) per radar/hazard, grouped in one `FolderOverlay` per source, registered on `MapView.getOverlays()`; update positions on a timer/`notifyDataSetChanged` path.
5. Add the SABRE host as a plain app module: manifest `<queries>` for `app.sabre.*` packages; `SabreHostService` (foreground) that enumerates packages starting with `app.sabre.`, sends the handshake broadcast **explicitly** to `packageName + ".MainBroadcastReceiver"`, receives the discovery response (dynamic receiver), then calls `request_action`, and sends `report_action`/`confirm_action`/`discard_action` with `{lat, lon, alert_id, test}`; all payloads in the `data` JSON extra; ignore unknown fields.
6. UI: an alert banner + list screen + sound/vibration settings, all as Android resources so a skin is just a resource set.

---

## 5. Evidence table (all pages opened 2026-12-19 unless noted)

| # | Claim | Source (opened) | What it shows |
|---|---|---|---|
| 1 | SABRE v1.2 mechanics, package prefix, explicit-broadcast rule, handshake fields, `test` flag, fire-and-forget | <https://sabre.app/tech> | Full protocol text; also documents the `app.sabre.HANDSHAKE` vs `app.sabre.<plugin_name>.HANDSHAKE` inconsistency |
| 2 | SABRE is Android-only, user installs a plugin APK | <https://sabre.app/> | Protocol overview page |
| 3 | Plugins are normal APKs configured in Highway Radar settings; vote within 500 m / 20 s | <https://book.highwayradar.com/features/crowdsourced/sabre_plugin> | End-user-facing plugin documentation |
| 4 | No open-source SABRE host | GitHub repo search `sabre host radar android`, `platform_search` GitHub `SABRE protocol host app android radar plugin`, GitHub search `sabre+android+protocol` | Empty results / unparsable empty body — search negatives (§6) |
| 5 | MIT SABRE **proxy** reference, package `app.sabre.wzsabre`, API 24+ | <https://github.com/nicglazkov/highway-radar-sabre-plus> | Repo + README |
| 6 | osmdroid archived, Java, Apache-2.0, 3,081 ★, last push 2024-11-20 | <https://api.github.com/repos/osmdroid/osmdroid> | Repo metadata |
| 7 | osmdroid README: archived notice, MapView replacement, tile providers, no map data | <https://raw.githubusercontent.com/osmdroid/osmdroid/master/README.md> | README text |
| 8 | osmdroid latest release `osmdroid-parent-6.1.20`, 2024-08-18 | <https://api.github.com/repos/osmdroid/osmdroid/releases/latest> | Release metadata + asset |
| 9 | `OpenStreetMapViewer` = example app, `applicationId org.osmdroid`, minSdk 21, target default 30, compile 34, modules and deps | <https://raw.githubusercontent.com/osmdroid/osmdroid/master/OpenStreetMapViewer/build.gradle> | Gradle file |
| 10 | Sample is Views + Fragments (`BaseSampleFragment`, `SampleFactory`) | <https://api.github.com/repos/osmdroid/osmdroid/contents/OpenStreetMapViewer/src/main/java/org/osmdroid/samplefragments> | Directory listing |
| 11 | Overlay classes available (`Marker`, `ClickableIconOverlay`, `FolderOverlay`, `OverlayManager`) | <https://api.github.com/repos/osmdroid/osmdroid/contents/osmdroid-android/src/main/java/org/osmdroid/views/overlay> | Directory listing |
| 12 | MapLibre Native: C++, BSD-2-Clause, very active, 2,357 ★ | <https://api.github.com/repos/maplibre/maplibre-native> | Repo metadata |
| 13 | MapLibre Android is a library: create "Empty Views Activity", add `org.maplibre.gl:android-sdk`, Kotlin/Groovy sample, plugin API docs section | <https://raw.githubusercontent.com/maplibre/maplibre-native/main/platform/android/README.md> | README text |
| 14 | MapLibre Android `minSdk 23`, `compileSdk 34`, renderer flavors, C plugin API, NDK/CMake | <https://raw.githubusercontent.com/maplibre/maplibre-native/main/platform/android/MapLibreAndroid/build.gradle.kts> | Module build file |
| 15 | No `platform/android/app` module | <https://api.github.com/repos/maplibre/maplibre-native/contents/platform/android/app> | 404 |
| 16 | Organic Maps: Apache-2.0 via symlink, 16,373 ★, active | <https://api.github.com/repos/organicmaps/organicmaps>, <https://raw.githubusercontent.com/organicmaps/organicmaps/master/LICENSES/Apache-2.0.txt> | Metadata + license text |
| 17 | Organic Maps README: features, attribution requirement for forks, `app.organicmaps`, `.mwm` data license | <https://raw.githubusercontent.com/organicmaps/organicmaps/master/README.md> | README text |
| 18 | Organic Maps release `2026.12.02-5-android` (2026-12-02) | <https://api.github.com/repos/organicmaps/organicmaps/releases/latest> | Release metadata |
| 19 | Organic Maps SDK levels 21/36/37, NDK 29.0.14206865, Java 17 | <https://raw.githubusercontent.com/organicmaps/organicmaps/master/android/gradle.properties>, `.../android/groovy/common-config.gradle` | Properties files |
| 20 | Organic Maps module structure (app/sdk/libs/car), build command, minSdk 21, NDK 29+, CMake 3.22.1+ | <https://raw.githubusercontent.com/organicmaps/organicmaps/master/android/CLAUDE.md> | Agent instructions file in repo |
| 21 | Organic Maps map styles live in `data/styles/{default,outdoors,vehicle}` | <https://api.github.com/repos/organicmaps/organicmaps/contents/data/styles> | Directory listing |
| 22 | CoMaps: Apache-2.0, 681 ★, active, Codeberg canonical, issues disabled | <https://api.github.com/repos/comaps/comaps>, README via raw fetch | Metadata + README text |
| 23 | CoMaps SDK 21/36/36, NDK 28.2.13676358, namespace `app.organicmaps`, Java 21 toolchain, `appId app.comaps` | <https://raw.githubusercontent.com/comaps/comaps/main/android/app/build.gradle.kts>, <https://api.github.com/repos/comaps/comaps/contents/android/gradle.properties> | Build files |
| 24 | CoMaps tags to `v2026.11.07-16`; sources root still `app/organicmaps` | <https://api.github.com/repos/comaps/comaps/tags?per_page=5>, <https://api.github.com/repos/comaps/comaps/contents/android/app/src/main/java/app/organicmaps> | Tags + listing |
| 25 | CoMaps build: WSL on Windows, 20–30 GB disk, `configure.sh` venv, generated styles | <https://raw.githubusercontent.com/comaps/comaps/main/docs/INSTALL.md> | Build docs |
| 26 | OsmAnd: GPLv3 + CC-BY-NC-ND 4.0 UI/UX, store-publishing permission clause, artwork notice | <https://raw.githubusercontent.com/osmandapp/OsmAnd/master/LICENSE> | License text |
| 27 | OsmAnd 5.6.0, minSdk 24, target/compile 36, buildTools 36.0.0, Java 17, Compose + AIDL, flavors, Jenkins signing | <https://raw.githubusercontent.com/osmandapp/OsmAnd/master/OsmAnd/build.gradle>, <https://api.github.com/repos/osmandapp/OsmAnd/contents/versions.gradle> | Build files (`versions.gradle` read via base64) |
| 28 | OsmAnd in-process plugin classes, not APK plugins | <https://api.github.com/repos/osmandapp/OsmAnd/contents/OsmAnd/src/net/osmand/plus/plugins> | Directory listing (`OsmandPlugin.java`, …) |
| 29 | OsmAnd AIDL API "No License issues", limited branding; Full SDK GPLv3, unstable, 70–150 MB | <https://www.osmand.net/docs/technical/osmand-api-sdk/> | Official docs page |
| 30 | `osmand-api-demo` active, Java, 104 ★; sample build uses AGP 8.10.1 / Kotlin 2.1.20 | <https://api.github.com/repos/osmandapp/osmand-api-demo>, `.../contents/OsmAnd-map-sample/build.gradle` | Metadata + build file |
| 31 | `maplibre-navigation-android` exists: MIT, Java, 224 ★ | <https://api.github.com/repos/maplibre/maplibre-navigation-android> | Repo metadata |

---

## 6. Search negatives (recorded so nobody repeats them)

- GitHub repository search `sabre host radar android` → empty/unusable JSON body (73 B); `sabre+android+protocol` → same. `platform_search` GitHub `SABRE protocol host app android radar plugin` → "No results found". `platform_search` GitHub `wzsabre sabre.app plugin` → "No results found".
- Codeberg API `https://codeberg.org/api/v1/repos/comaps/comaps/releases?limit=3` → **403**; GitHub `repos/comaps/comaps/releases/latest` and `releases?per_page=3` → **404** (mirror has no GitHub releases); latest CoMaps version therefore comes from the **tags** endpoint.
- `https://raw.githubusercontent.com/osmdroid/osmdroid/master/OpenStreetMapViewer/README.md` → 37-byte stub; read via the contents API instead.
- `https://raw.githubusercontent.com/osmandapp/OsmAnd/master/versions.gradle` is 123 B and unreadable through the raw proxy; read via the GitHub contents API (base64).
- `https://raw.githubusercontent.com/comaps/comaps/main/gradle.properties` → 404 (file lives at `android/gradle.properties`).
- `https://api.github.com/repos/maplibre/maplibre-native/contents/platform/android/app` → 404 (no app module).
- Organic Maps `android/README.md` → 404 at that path; the actual Android documentation file is `android/CLAUDE.md` (found via listing).

---

## 7. Conflicts, gaps and what would close them

1. **SABRE handshake action string.** The spec shows `ACTION: app.sabre.HANDSHAKE` and, two sentences later, "the action of intent should look like `app.sabre.<plugin_name>.HANDSHAKE`". Because the broadcast is explicit (package name + `MainBroadcastReceiver` class), the plugin-specific form is the one a proxy receiver would register; the host should be written to send the plugin-specific action and the live behaviour confirmed against `highway-radar-sabre-plus`'s `AndroidManifest.xml` (not opened in this pass).
2. **No proxy/host compatibility test performed.** Wire-level details (extra keys beyond `lat/lon/alert_id/test`, e.g. handshake `package_name`/`response_action` in the request, and the fetch-response schema) were only partially readable in the fetched page (middle of the document was pruned). The report/confirm/discard sections and the `test` flag were read verbatim; the fetch-response JSON schema should be re-read before implementation.
3. **osmdroid archived** — activity facts are exact (last release 2024-08-18, repo archived). Not verified: whether any maintained fork exists or whether 6.1.20 still compiles cleanly against AGP 8.x / `targetSdk 34+` (no build was attempted here). That is the first spike for implementation.
4. **MapLibre Android sample app** — the repo has no `platform/android/app`; whether a separate official examples repo exists was not verified. The README's getting-started is sufficient to stand up an empty app.
5. **CoMaps last release date** — version tag `v2026.11.07-16` is the newest tag; there is no GitHub release object to date it. CoMaps issues are disabled on GitHub, so responsiveness/roadmap transparency is unknown (Codeberg returned 403 to the fetcher).
6. **Organic Maps overlay API for live custom markers** — not verified in this pass; the `Bookmark`/native-feature path is an inference from the module structure and feature list.
7. **`platform_search`/API searches for a SABRE host** returned nothing, but they are known-noisy (empty JSON bodies). The negative is stated as "not found by these searches", not as proof of non-existence; the SABRE doc's own host list (JBV1, Highway Radar) is the stronger evidence.
8. **Version pin shown in MapLibre docs (`11.8.0`)** is the README example at capture time, not necessarily the latest artifact; check Maven Central before pinning.

---

## 8. Bottom line

Use **osmdroid** (`org.osmdroid:osmdroid-android:6.1.20`, Apache-2.0) inside a **fork of the `OpenStreetMapViewer` sample** as the app skeleton — it is the only candidate that is simultaneously permissive, tiny, pure-Java/Views, and overlay-friendly. Treat its archived status as a bounded maintenance cost: vendor or fork the library and bump `targetSdk`. Build the SABRE host as a self-contained app-layer module (manifest `<queries>`, explicit broadcasts to `app.sabre.*.MainBroadcastReceiver`, JSON in `data`). Keep **CoMaps** (Apache-2.0, active, offline routing) and **MapLibre Native** (BSD-2-Clause, active, vector styling) as fallbacks if requirements grow to offline turn-by-turn or vector-tile styling. **OsmAnd** is ruled out by its GPLv3 + CC-BY-NC-ND 4.0 UI/UX terms and its in-process-only plugin model.
