# 04 — Android mapping SDK, tile sources and skinning architecture for a SABRE host ("RadarWay")

**Date:** 2026-12-19 · **Author:** research subagent `sdk-skinning` · **Status:** final
**Question:** which Android mapping SDK and tile/style source should back a skinnable "one base app + N skins" radar/hazard host, and by what mechanism (Gradle product flavors, runtime theming, remote manifest, Play feature delivery) should the skins be built?
**Out of scope:** legal/regulatory analysis of radar data use in France; app-level open-source app candidates (covered by [`01-map-bases.md`](./01-map-bases.md)).

---

## 1. What the map layer must deliver (from the SABRE spec)

Source: [SABRE Protocol v1.2](https://sabre.app/tech) (opened 2026-12-19); protocol details as extracted in [`01-map-bases.md`](./01-map-bases.md) §1 and §7.

- The host app **displays** alert batches (`lat`, `lon`, `heading_deg`, `type`, `alert_source`, `alert_id`, `speed_limit` …) and **submits** user position (`lat`, `lon`) plus `alert_id` back through broadcast intents. The map layer therefore needs: fast marker/annotation churn from a live feed (positions refresh every few seconds), direction-aware markers (`heading_deg` degrees clockwise from true north), clusters, a follow-the-driver camera, street-level zoom with French road names, and light/dark theming that survives night driving.
- The host may **also ship a proxy** (package name must start with `app.sabre.`, "followed by a plugin name") — see §5 for the consequences for per-skin `applicationId`s.
- Android 11+ package-visibility rules apply to host discovery (`<queries>` for `app.sabre.*`), independently of the map SDK chosen.
- Consequence: the base app is UI-heavy around the map (banners, list, sound, voting), so the *rest of the app's* styling matters as much as the map engine. That is the skinning half of this brief.

**Source note:** the Android SDK material below was gathered from official documentation, Maven metadata and repository READMEs opened 2026-12-19; a few facts could only be read as search-result snippets and are marked *snippet-only* where used.

---

## 2. SDK comparison table

| SDK | License (verified) | Rendering / tiles | Offline | Styling & theming | Markers / annotation API | Current version (2026-12-19) | Gradle coordinate & repo | minSdk | Constraints | Attribution / credits |
|---|---|---|---|---|---|---|---|---|---|---|
| **MapLibre Native Android** | BSD-2-Clause, `maplibre/maplibre-native`, not archived, 2,357 ★ | **Vector tiles** (fully client-side style), also raster sources; renderers OpenGL ES, Vulkan, experimental WebGPU; default artifact is Vulkan — "Most apps should use the default artifact" — while OpenGL ES is billed as "Any device" / "Longest track record" ([Artifacts](https://maplibre.org/maplibre-native/android/examples/artifacts/)) | Built-in: `OfflineManager` entry point for offline regions ([API](https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.offline/-offline-manager/index.html)); PMTiles source documented | Runtime **style JSON** (URL or inline); layers, filters, expressions, feature-state; annotations, marker-symbol layer, clustering, data-driven styling, draggable markers, GeoJSON sources, animated image sources | Full annotation API + style layers (`SymbolLayer`, `CircleLayer` with clustering, feature state) — docs pages listed under [Android Examples](https://maplibre.org/maplibre-native/android/examples/) | **13.8.0** stable; 13.5.5 maintenance; `2026.11.2-globe` prerelease series | `org.maplibre.gl:android-sdk:<version>` from `mavenCentral()`; flavors `-opengl`, `-vulkan`, `-vulkan-opengl`, `-with-plugin-api`, `-debug` ([Artifacts](https://maplibre.org/maplibre-native/android/examples/artifacts/)) | 23 (`MapLibreAndroid/build.gradle.kts`) | Quickstart page still pins `11.8.0` (stale); default artifact is now Vulkan — **choose `android-sdk-opengl` (or `-vulkan-opengl`) for max device coverage**; "plugin API" is an experimental C renderer plugin interface, **not** an APK plugin host | Map attribution + logo configurable (`MapLibreMapOptions`, [Configuration](https://maplibre.org/maplibre-native/android/examples/configuration/)); OpenFreeMap auto-adds "© OpenFreeMap © OpenMapTiles Data from OpenStreetMap" |
| **osmdroid** | Apache-2.0 | **Raster tiles only** (no vector tiles); built-in tile-source providers | Offline tile cache (tile folder), no packaged offline regions | Overlays + `ItemizedOverlay`/marker classes; no runtime style language; theming is app-side only | Rich class-based overlay API (`Marker`, `Polygon`, `Polyline`, `MyLocationNewOverlay`, `ItemizedIconOverlay`) | 6.1.20 (2024-08-18); **repo archived**) | `org.osmdroid:osmdroid-android:<version>` from `mavenCentral()` | API 8 (module README) | [GitHub repo](https://github.com/osmdroid/osmdroid) metadata `archived: true`, last push 2024-11-20; README: "now archived and will no longer receive updates or new releases"; "We do NOT provide map data, map tiles, imagery" | App must show "© OpenStreetMap contributors" per tile policy; map data licensing: ODbL |
| **Mapbox Maps SDK for Android** | NOASSERTION (GitHub licence field), `mapbox/mapbox-maps-android` | Vector tiles, OpenGL ES default; "Vulkan rendering backend (Public Preview)" from 11.24.1 | Offline via tile packs; "cumulative number of unique tile packs cannot exceed 750" | Full style JSON + Mapbox Studio; runtime style imports; extensive annotation API | Annotations/plugins, clustering | 11.37.1 (install guide, `android-ndk27` artifact example) | `com.mapbox.maps:android*` **not on Maven Central** (404) → Mapbox Maven repo + public token (`mapbox_access_token`) | Not stated on opened pages | MAU-based pricing; token required; vendor repo; ToS page opened but body unreadable (see §7) | Mapbox logo/attribution |
| **Google Maps SDK for Android** | Proprietary (GMS) | Raster tile streaming from Google; no client-side style language; cloud-based maps styling via map ID + JSON | **No offline map API documented**: no SDK offline guide exists (docs path returns 404); cloud-based styling only | Limited: cloud-based map styling (map ID), JSON styling; "Styling does not affect indoor maps" | Markers, advanced markers, shapes, ground/tile overlays, clustering utility | 20.1.0 (`dl.google.com` metadata `release=20.1.0`) | `com.google.android.gms:play-services-maps:20.1.0` from Google Maven; API key in manifest | 23 (docs: "minSdk is set to 23 or higher", compileSdk 34+) | Requires Google Play services on device; key + billing account; **EEA billing addresses: "Product availability, functionality and terms may differ"** | Google logo mandatory; no removal |
| **HERE SDK** | Proprietary; two editions — **Explore** (self-serve Base Plan) and **Navigate** (contract/sales only) | HERE Rendering Engine: true 3D maps, multiple map view instances, 3D camera, map scheme switches | Navigate only: "offline map data as downloadable countries or regions", offline search and routing | Map customization tool chain + style schemes (both editions include the Rendering Engine) | Markers, map objects, location indicators (SDK API) | 4.29.0.0 | Maven + HERE artifactory; Java AAR; Kotlin AAR **beta**; `com.here.sdk.navigation` not on Maven Central (404) | Not captured on opened pages | OAuth 2.0 credentials (`credentials.properties`, `here.client.id`), "always tied to the Application ID" → **one HERE registration per applicationId**; `HERE_NOTICE` "must be included in any app created with the HERE SDK"; pricing is signup (Explore) or sales (Navigate) | HERE attribution + `HERE_NOTICE` |
| **TomTom Maps & Navigation SDK for Android** | Proprietary | Online map data service + onboard NDS fallback ("uses online data whenever it can… falls back to onboard data"); map display renders from onboard region store | Navigate SDK: onboard region store, offline/hybrid; "If your users are reliably connected, the online source alone is enough" | "Map styling according to your preferences" (product page); style editor exists in product family | Navigation/map markers & route display (SDK API) | 2.7.2 | `com.tomtom.sdk:init:$version` via `repositories.tomtom.com/artifactory/maven`; `missingDimensionStrategy("tomtom-sdk-version", "complete")` | 26; ABIs `arm64-v8a`, `x86_64` | API key from my.tomtom.com (`gradle.properties`); SDK **price not published**; Traffic Incidents API free tier 2.5K/month details; Connected Services API "Contact Sales"; legacy Maps SDK v1.26.3 exists (*snippet-only*) | TomTom attribution in map |

### 2.1 What the table means for RadarWay

- Only **MapLibre** and **osmdroid** are open-source; only **MapLibre** has both vector styling and built-in offline in the open-source camp. **osmdroid** is the smallest dependency with the simplest API but raster-only and archived.
- **Mapbox, Google, HERE and TomTom** are proprietary, key-gated and priced per MAU or per request/plan — and **HERE credentials are "always tied to the Application ID"** (documented), which directly collides with a per-skin `applicationId` scheme (§5). Mapbox needs a public token, Google and TomTom an API key; those are per-account/project rather than documented as per-application-ID.
- **Google Maps** cannot do offline regions and cannot restyle the vector map client-side with a free-form style — a poor fit for a night-driving, radar-alert app that wants per-skin colours year-round and offline fallback on French roads.
- **TomTom** is the most credible proprietary pick because Traffic Incidents/Flow vector tiles are free up to 200K requests/month and the SDK works offline — but the Maps & Navigation SDK itself has no published price and requires an API key + `minSdk 26`.

---

## 3. Tile / style sources

| Source | Cost / key | Licence & attribution | Offline use | Closed-source? | RadarWay verdict |
|---|---|---|---|---|---|
| **OpenFreeMap** (public instance) | Free, no key, no registration, no limits | OpenFreeMap code MIT; data OSM (ODbL); "unmodified OpenMapTiles schema"; attribution "© OpenFreeMap © OpenMapTiles Data from OpenStreetMap" auto-added with MapLibre | Explicitly allows **app offline downloads ≤3,000 tiles and ≤50 MB**; ≤4 parallel requests; unique User-Agent; weekly planet downloads for self-hosting; no SLA | No (`hyperknot/openfreemap`) | **Default recommendation**: zero-friction, per-skin style switching by choosing a style URL (Positron/Bright/Liberty/Dark/Fiord/3D) |
| **MapTiler Cloud** | Free $0 (non-commercial, MapTiler logo on map); Flex $30/month + extra traffic; Custom prepaid (99.9% SLA) | OSM data; MapTiler logo on free plan | Online; self-hosting with own tileserver is the offline route | No | Fallback when an SLA or a commercial licence is required (Flex $30) |
| **Stadia Maps** | Free $0 = 200,000 credits/month, basic APIs, **commercial use not allowed**; Starter $20/mo (1M credits, commercial OK); Standard $80/mo; Professional $250/mo | OSM data; attribution per Stadia terms | Online | No | Not cheaper than MapTiler at entry; credit system, not a tile-only bill |
| **Mapbox** (tiles + SDK) | Free to 25,000 MAU, then $4.00/1,000 (25k–125k), $3.20 (125k–250k), $2.40 (250k–1.25M), sales beyond; "A user counts as soon as they view a map"; reinstall = new MAU; offline separately priced and 750 tile-pack cap | Mapbox | Offline tile packs, 750 pack cap | No | Highest revenue risk for a free consumer app |
| **Protomaps / PMTiles** | Hosted API free for non-commercial, commercial = GitHub Sponsor; or **self-host one `.pmtiles` file** (no server) | PMTiles spec CC0/public domain; reference impl BSD-3; basemaps BSD-3-Clause + data licence | **Best offline story**: one archive file shipped or downloaded, served via HTTP range requests; MapLibre plugin | No | Strong option for "offline-first skins": ship a France `.pmtiles` per skin |
| **tileserver-gl** (self-hosted) | Self-hosted, BSD-2-Clause | Server-side rendering by MapLibre GL Native; "Vector and raster maps with GL styles" | Self-hosted only | No | The server half of a self-hosted stack (own VPS + OpenMapTiles data) |
| **OSM raster tile servers** (`tile.openstreetmap.org`) | Free | "© OpenStreetMap contributors" visible, identifying User-Agent, cache ≥7 days, no bulk download/prefetch, no hard-coded URL | **No bulk downloading** under policy | No | Development only |
| **OSM vector tile servers** (policy) | Free, no SLA | Attribution bottom-right, valid User-Agent or `X-Requested-With` = Application ID, cache ≥7 days | "**Bulk downloading is prohibited**" including "downloading for offline usage" | No | **Not usable for offline radar maps** — must use OpenFreeMap/PMTiles/paid |

**Map data licence (all sources):** OpenStreetMap is "licensed under the Open Data Commons Open Database License (ODbL)"; attribution must be displayed and "make clear that the data is available under the Open Database License" ([openstreetmap.org/copyright](https://www.openstreetmap.org/copyright)). Every skin therefore inherits the OSM credit even when it re-brands the app.

---

## 4. Recommendation: MapLibre Native Android over osmdroid

**Recommendation: MapLibre Native Android (`org.maplibre.gl:android-sdk`, stable 13.8.0) + OpenFreeMap styles by default, with a Protomaps PMTiles France archive for the offline skin.**

Grounds, each from a primary source opened this session:

1. **It is maintained.** `maplibre/maplibre-native` is BSD-2-Clause, not archived, 2,357 ★ and was pushed 2026-12-17 with stable releases 13.8.0 / maintenance 13.5.5. osmdroid's own README says the project is "now archived and will no longer receive updates or new releases" (repo metadata `archived: true`, last push 2024-11-20, last release 6.1.20 on 2024-08-18). A framework app that ships N skins cannot build on an engine that will never get an Android 16/17 fix or a security patch.
2. **Vector styling is the skinning mechanism.** MapLibre renders a runtime **style JSON** — per-skin colours, fonts, and layer visibility become a style file (or style URL) per skin instead of N raster tile sets. osmdroid has no vector/style layer at all; every skin change would mean a new tile provider or overlay code.
3. **Offline is built in.** `OfflineManager` is documented as "the main entry point for offline-related functionality. It'll help you list and create offline regions", and the Android examples include a PMTiles source. This pairs with OpenFreeMap's explicit offline allowance (≤3,000 tiles, ≤50 MB per download) and Protomaps' single-file archive — no OSM policy conflict, since the OSM vector tile policy prohibits bulk/offline downloading.
4. **Install surface is clean.** `mavenCentral()` + one coordinate, `minSdk 23`; artifacts are split by renderer so the **OpenGL ES** build ("Any device") can be chosen over the now-default Vulkan build. No token, no vendor Maven repository, no per-applicationId registration (unlike Mapbox/HERE).
5. **Markers/annotations are first-class** — symbol and circle layers with clustering, feature-state for highlighting a selected alert, draggable markers, GeoJSON sources for the alert feed.

**When osmdroid still wins:** if time-to-first-APK dominates (a working raster map in an afternoon, tiny API, Apache-2.0), and the team accepts no upstream maintenance. It is the right engine for a throwaway prototype, not for a product with skins and a shelf life.

**Divergence from [`01-map-bases.md`](./01-map-bases.md):** that strand names **osmdroid + `OpenStreetMapViewer` as the primary recommendation** (§3.1, §4). The two are not in conflict once the decision axis is stated: 01 chooses the *fastest path from an existing open-source app base* to a first SABRE host APK; 04 chooses the *engine for a long-lived skinnable framework app*. Resolution: start the prototype on osmdroid if the team needs a demo this week, but the product build should target MapLibre, because the skinning requirement (per-skin styles) and the offline requirement are both native MapLibre capabilities that osmdroid cannot provide.

---

## 5. Skinning architecture

### 5.1 What "a skin" means for RadarWay

A skin is a branded variant: app name, launcher icon, colour palette, string overrides, optionally a different tile style, and a separate Play listing/package. The spec calls for "one base app + multiple skins", i.e. **build-time variation** with a shared codebase. Android offers four mechanisms; they are not mutually exclusive.

### 5.2 Option A — Gradle product flavors (recommended primary mechanism)

Primary source: [Configure build variants](https://developer.android.com/build/build-variants) (opened 2026-12-19).

- Declare `flavorDimensions += "skin"` and one flavor per skin. Android's own doc is explicit that "All flavors must belong to a named flavor dimension" (the classic build error), that "Gradle doesn't combine product flavors that belong to the same flavor dimension", and that **"The order in which you list the dimensions determines their priority, from highest to lowest, when Gradle merges variant sources and configurations."**
- Give each flavor its own `applicationId` (or `applicationIdSuffix`), which is exactly the documented use: "This lets you use `applicationId` to give each product flavor a unique ID for packaging and distribution without having to change your source code." Android notes you still keep the `package` attribute in `main/AndroidManifest.xml` for the namespace/R class.
- Per-skin branding lives in `src/<flavor>/res` (icons, colours, `strings.xml`, app name) and optionally `src/<flavor>/assets` (style JSON). The doc's own guidance: "you can define basic functionality in the `main/` source set and use product flavor source sets to change the branding of your app for different clients."
- **Two dimensions** are needed for a free/paid split: `flavorDimensions += listOf("skin", "tier")` — dimension order fixes merge priority, and naming matters because variant-aware dependency resolution matches library flavors by dimension name.
- This is production-grade: MapLibre's own Android module uses `flavorDimensions += "renderer"` with `opengl`/`vulkan`/`webgpuDawn`/`webgpuWgpu`/`multiBackend` flavors and `src/<flavor>` — i.e. the renderer choice itself is a build-time, process-lifetime decision made with exactly this mechanism ([MapLibre build flavors](https://maplibre.org/maplibre-native/docs/book/platforms/android/android-build-flavors.html)).
- **Trade-offs:** one APK per skin (no shared install), build time grows with the variant matrix, and `flavorDimensions` names leak into library-matching rules.
- **SABRE constraint:** the spec requires proxy packages to start with `app.sabre.`. A per-skin `applicationId` breaks that prefix, so either (a) all skins share one `applicationId` and the proxy is common, or (b) each skin ships its own `app.sabre.<skin>` proxy and registers it. This is the single biggest architectural decision the flavor scheme forces; it is independent of the map SDK.
- **Credential constraint:** HERE credentials "are always tied to the Application ID", so each skinned `applicationId` needs its own HERE registration. Mapbox public tokens are per-account but the SDK asks for the token at `MapLibre.getInstance`/`MapboxOptions.accessToken` time — one token can serve all flavors, but the token is embedded per APK.

### 5.3 Option B — runtime theming inside one APK (Material 3 tokens)

Primary source: [Dynamic color in Android](https://developer.android.com/develop/ui/views/theming/dynamic-colors) (opened 2026-12-19).

- Material 3 **design tokens allow "semantically assign[ing] color roles, rather than a set value"** — a skin can be a token map (primary, on-primary, surface, …) swapped at runtime without rebuilding resources.
- Android 12+ dynamic colour derives a scheme from the user's wallpaper: `DynamicColors.applyToActivitiesIfAvailable(this)` in `Application.onCreate`, or theme `parent="ThemeOverlay.Material3.DynamicColors.DayNight"`; "Your app still uses the same tokens to access these colors". Five key colours expand to a 13-tone palette and light/dark schemes; variants (Tonal Spot, Neutral/Vibrant Tonal/Expressive) are Android 13+.
- **Fit:** wallpaper-derived dynamic colour **conflicts with brand-controlled skin palettes** — apply it only as an opt-in theme, not unconditionally. Tokens are the right way to express a skin's colours at runtime, but runtime theming alone cannot change the app name, launcher icon, or package; those need Option A.
- **Trade-offs:** one APK serves all skins (instant skin switch, smallest store surface), but Play listing, icon and name remain single; a skin switch is a settings action, not a new product.

### 5.4 Option C — remote JSON skin manifest

- No primary Android documentation exists for a "skin manifest" concept, and none was found; this is a **design inference**, not a documented pattern.
- The shape that fits the existing constraints: a JSON document fetched at startup (and cached) listing skin id, palette tokens, tile style URL, feature flags; unknown fields ignored. That forward-compatibility rule is exactly what SABRE already mandates ("unknown JSON fields must be ignored by both sides"), so the app would be consistent with its own wire protocol.
- Tile-policy guidance reinforces it: OSM's raster policy forbids hard-coding the tile URL, and MapLibre takes a style URL per map, so a manifest-driven style URL is the natural per-skin switch.
- **Trade-off:** remote content is untrusted input — validate against a schema, cache the last-good manifest, and never let it select arbitrary code or credentials.

### 5.5 Option D — Play Feature Delivery (dynamic feature modules)

Primary source: [Play Feature Delivery overview](https://developer.android.com/guide/playcore/feature-delivery) (opened 2026-12-19).

- `dynamic-feature` modules can carry skin bundles delivered `<dist:on-demand />` ("not available at install time, but your app may request to download it later") or `<dist:install-time>`; the base module lists them in `android.dynamicFeatures`, and feature modules inherit signing, `minifyEnabled`, `versionCode`/`versionName` and must omit them.
- Constraints from the doc: minSdk API 21+; "Installing 50 or more feature modules… might lead to performance issues"; "Limit the number of modules you configure as removable for install-time delivery to 10 or fewer"; instant-enabled modules cannot combine with `<dist:on-demand/>`.
- **Fit:** useful only for the *asset* half of a skin (extra icons/themes/style JSON downloaded per user choice) and only when distributed through Play with App Bundles. It **cannot** change `applicationId`, app name, or launcher icon — so it is a complement to Option A/B, not a replacement. Not usable for sideloaded/off-store APKs.

### 5.6 Option E — what the skin architecture must not break

- **SABRE discovery:** proxy package prefix `app.sabre.` is a hard requirement; host discovery via `<queries>` on Android 11+ is per-application. A per-skin `applicationId` therefore multiplies (or breaks) the proxy story — decide this before flavoring.
- **Map SDK credentials:** HERE is bound to the application ID; Mapbox needs a token per APK; TomTom needs an API key per build; MapLibre + OpenFreeMap needs neither, which is a further argument for MapLibre in a multi-skin product.
- **OSM/ODbL attribution:** must remain visible on every skin regardless of palette; MapLibre/OpenFreeMap add it automatically only if not suppressed — do not hide the attribution view in a skin.
- **Offline data budget:** OpenFreeMap's ≤3,000 tiles / ≤50 MB per download is per download, so a skin that ships an offline France region should use the PMTiles single-file route rather than downloading tiles one by one.

### 5.7 Recommended combination

1. **One Gradle module, `flavorDimensions += "skin"` (plus `"tier"` if free/paid), one flavor per skin** — separate `applicationId` only if each skin is its own Play product; otherwise a single `applicationId` and skin selected at runtime by manifest.
2. **Per-skin `src/<flavor>/res` for name/icon/colours/strings**, `src/<flavor>/assets/skin.json` for the palette + style URL + flags (Option C shape, but shipped as a build-time asset first).
3. **Material 3 tokens** as the app-side colour contract so the same code renders any skin (Option B), with wallpaper dynamic colour **off by default**.
4. **MapLibre + OpenFreeMap style per skin**, PMTiles archive for the offline skin.
5. **Keep SABRE proxy package `app.sabre.*` fixed across skins** unless each skin is a separate Play product with its own registered proxy.

---

## 6. Radar / alert app prior art (verified only)

- **Highway Radar** ([highwayradar.com](https://highwayradar.com/), opened 2026-12-19) — "an application to help drivers be aware of road hazards, cameras, and speed traps… collects traffic-related information from multiple sources and provides notices on potential risks on the road." Crowd-sourced alerts, audible voice/beeper warnings, ADS-B aircraft alerts, heat maps; "Speed and red-light cameras… available in the USA and Canada only"; Play id `com.highwayradar.app`. Closed source.
- **SABRE plugin concept** ([book.highwayradar.com — SABRE plugin](https://book.highwayradar.com/features/crowdsourced/sabre_plugin), opened 2026-12-19): "SABRE stands for Special Activity Broadcast Receiving Engine"; "SABRE plugin is a typical Android application, exchanging data with Highway Radar"; plugins implement any crowdsource protocol "without needing Highway Radar to support them directly"; "The main benefit… is the ability to submit crowdsourced reports, and vote for them."
- **Open-source SABRE proxy example:** [`nicglazkov/highway-radar-sabre-plus`](https://github.com/nicglazkov/highway-radar-sabre-plus) — MIT, Android 7.0+ (API 24), package `app.sabre.wzsabre`, a drop-in replacement for the closed `wzsabre` plugin (Waze CHP/Caltrans alerts). The only open-source SABRE implementation found; useful as the reference for how a proxy registers and advertises itself.
- **OsmAnd live alerts / speed cameras** — mentioned in search results only (*snippet-only*; not opened this session). **Open-source radar-alert Android apps:** a GitHub repository search for "radar speed camera alerts android open source" returned no results — a recorded negative, not proof of absence.
- **No open-source SABRE host exists**; the hosts named by the spec are JBV1 and Highway Radar, both closed-source.

---

## 7. Conflicts, gaps and what would close them

| Topic | Status | What would close it |
|---|---|---|
| 01 vs 04 recommendation | [`01-map-bases.md`](./01-map-bases.md) recommends osmdroid + `OpenStreetMapViewer` as the base; this brief recommends MapLibre for the product engine | Stated in §4 as a scope difference (prototype path vs product engine); no further action needed unless the lead wants one engine only |
| Stadia Maps tiers | Opened and extracted 2026-12-19: Free $0 (200k credits, no commercial), Starter $20/mo, Standard $80/mo, Professional $250/mo | Resolved |
| Mapbox ToS clauses | Pricing/offline pages opened; the ToS page returned navigation chrome with no body | Re-fetch ToS via a JS-capable route; not a blocker for a free-tier analysis |
| Mapbox `mapbox-maps-android` licence | GitHub `license.spdx_id` = NOASSERTION/Other; the repo README/guide does not state an OSI licence (SDK is proprietary under Mapbox terms) | Read the repo `LICENSE` file directly; treat as proprietary |
| Mapbox minSdk / dedicated offline pricing | Not surfaced on the pages opened | Mapbox docs "system requirements" page + sales contact |
| Google "$200 credit" and "Unlimited" Maps SDK cell | Pricing page lists `Maps SDK 6DE1-4D9C-5B67 Essentials Unlimited` — meaning not explained on the page (dynamic maps are metered, the mobile SDK itself is not) | Google Maps Platform pricing FAQ |
| TomTom Maps & Navigation SDK price; offline "Contact Sales" | SDK price unpublished on the product/pricing pages; the offline quickstart returns a JS shell (len 9) so "offline functionality… only available upon request" stays *snippet-only* | Sales contact; docs rendered in a browser |
| TomTom map-styling doc page | 404 on `docs.tomtom.com/navigation/android/guides/map-display/map-styles`; styling claim rests on the product page "Map styling according to your preferences" | Correct URL from docs.tomtom.com navigation index |
| TomTom legacy Maps SDK v1.26.3 | Snippet-only | Not needed for the recommendation |
| HERE pricing numbers | Explore = self-serve Base Plan signup, Navigate = contract only; no public price | HERE sales |
| tileserver-gl README/LICENSE | Opened 2026-12-19: BSD-2-Clause (Copyright 2023 MapTiler.com; 2016 Klokan Technologies), README states MapLibre GL Native server-side rendering | Resolved |
| Protomaps pricing page | `protomaps.com/pricing` 404; hosted API is "free for non-commercial use… commercial use, become a GitHub Sponsor" | Protomaps FAQ / sales |
| OSM vector tile policy | "Bulk downloading is prohibited" incl. offline — decisive against OSM tile servers for offline radar maps | Resolved |
| Hero radar prior art | No open-source radar-alert Android app verified; OsmAnd camera layer snippet-only | Optional follow-up, not on the critical path |

---

## 8. Bottom line

- **Engine: MapLibre Native Android** (`org.maplibre.gl:android-sdk` 13.8.0; pick `android-sdk-opengl` for device coverage; minSdk 23; Maven Central). BSD-2-Clause, actively released, vector tiles, runtime style JSON = per-skin styling, built-in offline regions + PMTiles, no token.
- **Tiles/styles: OpenFreeMap** as the free, keyless default (offline ≤3,000 tiles / ≤50 MB per download; styles Positron/Bright/Liberty/Dark/Fiord/3D; attribution auto-added), **Protomaps PMTiles** for a France archive shipped per skin, **MapTiler Flex $30/mo** if an SLA/commercial licence is required. Never OSM vector tiles offline.
- **Skinning: Gradle product flavors with a named `flavorDimensions` ("skin", optionally "tier")**, per-flavor `applicationId`/`applicationIdSuffix` and `src/<flavor>/res` for name/icon/colours/strings; Material 3 design tokens as the runtime colour contract (wallpaper dynamic colour off by default); a build-time `skin.json` (manifest shape) for palette/style URL/flags; Play Feature Delivery only for optional asset packs on App Bundles.
- **Decide first:** whether each skin is its own `applicationId` (per-skin Play listing, per-skin HERE registration) or all skins share one package — the latter keeps the `app.sabre.*` proxy requirement simple.
- **osmdroid** stays a legitimate prototype shortcut (Apache-2.0, trivial) but is archived and raster-only; do not build the product's skinning on it.

---

## 9. Evidence index (pages opened 2026-12-19 unless noted)

| # | Claim | Source |
|---|---|---|
| 1 | SABRE v1.2 protocol, proxy package prefix `app.sabre.`, host/proxy roles | <https://sabre.app/tech> |
| 2 | MapLibre repo: BSD-2-Clause, not archived, 2,357 ★, pushed 2026-12-17 | <https://github.com/maplibre/maplibre-native> |
| 3 | MapLibre artifact flavors; `android-sdk` default = Vulkan; OpenGL ES = "Any device"; OpenGL ES baseline | <https://maplibre.org/maplibre-native/android/examples/artifacts/> |
| 4 | MapLibre Quickstart: `mavenCentral()`, `org.maplibre.gl:android-sdk:<version>`; docs pin 11.8.0 (stale) | <https://maplibre.org/maplibre-native/android/examples/getting-started/> |
| 5 | MapLibre `MapView` configuration, attribution/logo options | <https://maplibre.org/maplibre-native/android/examples/configuration/> |
| 6 | MapLibre `minSdk 23`, flavors, `resourcePrefix`, plugin API = C | `platform/android/MapLibreAndroid/build.gradle.kts` in repo |
| 7 | MapLibre renderer flavors as build variants; OpenGL ES/Vulkan requirements | <https://maplibre.org/maplibre-native/docs/book/platforms/android/android-build-flavors.html> |
| 8 | MapLibre `OfflineManager` = "main entry point for offline-related functionality… list and create offline regions" (13.8.0) | <https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.offline/-offline-manager/index.html> |
| 9 | MapLibre Maven Central metadata: latest/release `2026.11.2-globe`; versions 13.7.1, 13.8.0, 2026.10.19-globe, 2026.11.2-globe | <https://repo1.maven.org/maven2/org/maplibre/gl/android-sdk/maven-metadata.xml> |
| 10 | MapLibre Compose wrapper, BSD-3-Clause, 617 ★ | <https://github.com/maplibre/maplibre-compose> |
| 11 | osmdroid README "now archived and will no longer receive updates or new releases"; Apache-2.0; 6.1.20; no tiles | <https://github.com/osmdroid/osmdroid> |
| 12 | osmdroid Maven metadata: last version 6.1.20, lastUpdated 20240818 | <https://repo1.maven.org/maven2/org/osmdroid/osmdroid-android/maven-metadata.xml> |
| 13 | Mapbox Android install guide: `com.mapbox.maps:android-ndk27:11.37.1`, Maven repo + public token, `mapbox_access_token` string resource | <https://docs.mapbox.com/android/maps/guides/install/> |
| 14 | Mapbox pricing: MAU tiers (25,000 free then $4.00/$3.20/$2.40 per 1,000), "A user counts as soon as they view a map" | <https://www.mapbox.com/pricing> |
| 15 | Mapbox offline guide: tile packs, 750-pack cap | <https://docs.mapbox.com/android/maps/guides/offline/> |
| 16 | Google Maps Platform pricing: Dynamic Maps 10,000 free then $7.00…; Maps SDK "Unlimited"; EEA notice | <https://developers.google.com/maps/billing-and-pricing/pricing> |
| 17 | Google Android setup: `play-services-maps:20.1.0`, minSdk 23, compileSdk 34+, Play services | <https://developers.google.com/maps/documentation/android-sdk/config> |
| 18 | Google styling: JSON with cloud-based maps styling / map ID | <https://developers.google.com/maps/documentation/android-sdk/styling> |
| 19 | Google offline docs path 404 (no offline map API documented) | <https://developers.google.com/maps/documentation/android-sdk/offline> |
| 20 | HERE editions: Explore vs Navigate (offline maps/search/routing), Rendering Engine 3D features, v4.29.0.0 | <https://docs.here.com/here-sdk/docs/android-introduction-editions.md> |
| 21 | HERE getting started: credentials tied to Application ID, `HERE_NOTICE`, Maven/artifactory | <https://docs.here.com/here-sdk/docs/android-get-started.md> |
| 22 | TomTom pricing: free monthly requests per API; vector tiles 200K, Traffic Flow & Incidents vector tiles 200K, Traffic Incidents Details 2.5K; Connected Services "Contact Sales" | <https://developer.tomtom.com/pricing> |
| 23 | TomTom product page: map styling, Android/iOS, 30-second traffic updates, offline and hybrid | <https://www.tomtom.com/products/navigation-sdk/> |
| 24 | TomTom setup: minSdk 26, ABI filters, version 2.7.2, `com.tomtom.sdk:init`, maven repo, API key | <https://docs.tomtom.com/navigation/android/getting-started/project-setup> |
| 25 | TomTom map data overview: online + onboard NDS fallback, offline region store | <https://docs.tomtom.com/navigation/android/guides/map-data/overview> |
| 26 | OpenFreeMap: free, no key, offline ≤3,000 tiles/≤50 MB, styles list, attribution, MIT (LICENSE.md) | <https://openfreemap.org/> · <https://github.com/hyperknot/openfreemap> |
| 27 | MapTiler pricing: Free $0 non-commercial + logo; Flex $30/month; Custom 99.9% SLA | <https://www.maptiler.com/cloud/pricing/> |
| 28 | Stadia Maps pricing: Free 200k credits no commercial; Starter $20; Standard $80; Professional $250 | <https://stadiamaps.com/pricing/> |
| 29 | OSM raster tile policy: attribution, User-Agent, cache ≥7 days, no bulk download, no hard-coded URL | <https://operations.osmfoundation.org/policies/tiles/> |
| 30 | OSM vector tile policy: no SLA, attribution, cache, "Bulk downloading is prohibited" incl. offline | <https://operations.osmfoundation.org/policies/vector/> |
| 31 | OSM licence: ODbL, attribution + "make clear that the data is available under the Open Database License" | <https://www.openstreetmap.org/copyright> |
| 32 | Protomaps: one-file maps, PMTiles spec, self-host, HTTP range requests; hosted API free non-commercial / GitHub Sponsor | <https://protomaps.com/> · <https://protomaps.com/api> |
| 33 | PMTiles licence: spec CC0/public domain, reference impl BSD-3 | `protomaps/PMTiles` `LICENSE` |
| 34 | tileserver-gl: BSD-2-Clause; "Vector and raster maps with GL styles. Server-side rendering by MapLibre GL Native" | <https://github.com/maptiler/tileserver-gl> |
| 35 | Material 3 dynamic colour: tokens, `DynamicColors.applyToActivitiesIfAvailable`, ThemeOverlay, 5 key colours → 13 tones, A12/A13 variants | <https://developer.android.com/develop/ui/views/theming/dynamic-colors> |
| 36 | Build variants: `applicationIdSuffix`, product flavors, `flavorDimensions`, "All flavors must belong to a named flavor dimension", dimension order = priority, per-flavor branding | <https://developer.android.com/build/build-variants> |
| 37 | Play Feature Delivery: `dynamic-feature`, `<dist:on-demand/>`, `<dist:install-time>`, 50-module guidance, ≤10 removable install-time | <https://developer.android.com/guide/playcore/feature-delivery> |
| 38 | Highway Radar product description, US/Canada camera note, closed source | <https://highwayradar.com/> |
| 39 | SABRE plugin concept, "Special Activity Broadcast Receiving Engine", report/vote benefit | <https://book.highwayradar.com/features/crowdsourced/sabre_plugin> |
| 40 | Open-source SABRE proxy: MIT, Android 7.0+, package `app.sabre.wzsabre`, drop-in for `wzsabre` | <https://github.com/nicglazkov/highway-radar-sabre-plus> |
| 41 | Sibling strand: osmdroid + OpenStreetMapViewer primary recommendation, SABRE §1/§7 | [`01-map-bases.md`](./01-map-bases.md) |
