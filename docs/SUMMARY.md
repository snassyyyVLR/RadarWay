# RadarWay — summary (v0.26-hotfix-10)

**Artifact (0.26-hotfix-10):** two editions, same code base —
`dist/RadarWay-0.26-hotfix-10-{arm64-v8a,armeabi-v7a,x86_64,universal}.apk` + debug
`dist/RadarWay-dev-0.26-hotfix-10.apk` (the default **full** build) and
`dist/RadarWay-0.26-hotfix-10-legal-{arm64-v8a,armeabi-v7a,x86_64,universal}.apk` + debug
`dist/RadarWay-legal-dev-0.26-hotfix-10.apk` (**Serein**: `com.radarway.app.legal`, label "Serein").
versionName `0.26-hotfix-10` · versionCode 53 · minSdk 23 · target/compileSdk 36. See `RELEASES.md`.

## v0.26-hotfix-10 — Android Auto crash fix: SearchTemplate "loading state but a list is set"

Hotfix on 0.26-hotfix-9 ("crashes when using nav / looking up a destination"): the destination
search screen failed as soon as a query was in flight. `CarSearchScreen` always built its
template with `.setLoading(searching)` **and** `.setItemList(...)`, and the Car App Library
rejects that combination — `SearchTemplate.Builder.build()` throws
`IllegalArgumentException("Template is in a loading state but a list is set")` (verified in the
`androidx.car.app:app:1.7.0` bytecode), which reached the host as a failure response on the
first keystroke.

- **Fix**: while a query is searching and no results are shown yet the template sets only
  `setLoading(true)` (no item list); otherwise it sets the list (with the "Searching…" no-items
  message when applicable). `onGetTemplate()` also got the same `MessageTemplate` safety net as
  the root screen.
- **Hardening of the new 0.26-hotfix-9 screens**: `CarFuelScreen` / `CarOptionsScreen`
  `onGetTemplate()` wrapped in the same fallback; `CarFuelScreen` no longer uses a header
  end-action for "Start" — a first row "Start navigation / Démarrer la navigation" (with the
  destination name) always starts navigation, even while fuel prices are still loading.
- 5 new regression tests (`CarScreensTemplateTest`): the SearchTemplate loading+list combination
  is rejected by the library, loading alone and list alone are accepted, and the fuel / options
  / navigation templates the screens build are accepted — 947 tests / 82 suites per edition,
  0 failed.

## v0.26-hotfix-9 — Android Auto polish: turn-board overlap fixed, full-screen map in idle, fuel prices (map + pre-start screen), Options screen

Hotfix on 0.26-hotfix-8, from the user's photos (nav board overlap, idle map half blank) and
feedback (no fuel prices on AA, no quick mute/avoid options).

- **Turn board overlap fixed**: the then-row and the ETA row overlapped (the drawing never
  advanced past the then row). The vertical rows now come from a pure `CarTurnBoardLayout.rows`
  (distance chip/line → instruction lines → THEN row → ETA row, each starting after the previous
  ended); unit-tested that rows never overlap and collapse cleanly when absent.
- **Map fills the whole surface again**: the snapshot spec is sized and centred on the
  **surface** (surface centre), not on the host's visible area — in idle the host reports a
  smaller visible area (its "RadarWay / Search a destination" card side) and the old spec only
  covered that part, leaving half the map blank (while traffic lines ran over the background).
  The projection/HUD still anchor on the visible area, so multi-view centring is unchanged.
- **Fuel prices on AA**:
  - on-map plates ("Gazole 1.879") from `DriveEngine.fuelMapStations` (logged on change);
  - new `CarFuelScreen` (ListTemplate) shown after picking a destination, before navigation
    starts (when the My Car energy uses fuel prices): cheapest stations along the route (raised
    by the primary fuel, up to 3) + nearest stations around the driver (up to 4), each with
    every enabled fuel's price — the car counterpart of the phone's pre-start fuel dialog.
    Header "Start" / tapping a station starts navigation; Back cancels.
- **Options screen** (`CarOptionsScreen`, ListTemplate with toggles, pushed from the main strip
  "Options" action): alert sounds, alert voice, guidance voice, vibration (what to mute),
  avoid tolls, avoid road closures, lowest-risk route — writes the same `AppSettings` as the
  phone. Echoes the phone's switch names.
- **Main strip back to short titled actions** ("Search" or "Stop", plus "Options"): the host
  does not render icon-only main-strip actions at all (hotfix-8 photos showed no host buttons);
  the ETA already lives inside the turn board, so the top-right pills no longer cover our HUD.
- 3 new unit tests (turn-board rows, titled main actions accepted incl. French labels, fuel
  price line) — 942 tests / 81 suites per edition, 0 failed. Built 10 APKs; **not verified on
  a head unit** here. Note: on-map fuel plates honour `AppSettings.fuelPriceOnMap` (on by
  default; off = no plates) and hide for an electric My Car; traffic colours honour
  `AppSettings.trafficColoursOnMap` (off by default).

## v0.26-hotfix-8 — Android Auto crash fix: NavigationTemplate requires a main action strip (was "Navigation unavailable")

Hotfix on 0.26-hotfix-7. The head unit showed the fallback "Navigation unavailable / Stop"
screen: 0.26-hotfix-7 removed the main action strip to get the host's "Stop | Search | Mute"
pills off the HUD corner, but `NavigationTemplate.Builder.build()` requires one and throws
`IllegalStateException("Action strip for this template must be set")` (verified in the
`androidx.car.app:app:1.7.0` bytecode), which `onGetTemplate()`'s safety net turned into the
fallback `MessageTemplate`.

- **Main action strip restored, icon-only** (`CarMapActions.mainStrip`): one small Search icon
  button (plus Stop while navigating) — `ACTIONS_CONSTRAINTS_NAVIGATION` allows 4 actions / 4
  titles and accepts icon-only custom actions with icons. No titled pills on the HUD corner.
- **Map action strip** back to Pan + Zoom in + Zoom out + Recenter (zoom buttons return).
- **ETA moved into the turn board** (like the phone's navigation board): a divider + row
  `"10 min · 8.6 km · ETA 18:56"` ("arrivée" in French) at the bottom of the Signage board;
  the separate top-right ETA plate is gone, so the top-right corner only holds the host's
  small icon buttons and nothing of ours sits there. `CarHudLayout` metrics updated
  (`etaDurationText`, `etaDetailText`, no `etaMaxWidth` — the board is capped at 60 % width).
- 2 new unit tests in `CarMapActionsTest`: a `NavigationTemplate` without a main action strip
  is rejected by the library, and an icon-only main strip is accepted — 939 tests / 81 suites
  per edition, 0 failed. Release + debug APKs built for both editions; **still not verified on
  a head unit** here.

## v0.26-hotfix-7 — Android Auto: corners HUD in Signage plates, host strips gone, drag prefetch, traffic + fuel on the car map, multi-view centring

Hotfix on 0.26-hotfix-6, from the user's second drive (photo of the head unit): lag while
dragging, "still not Signage", turn card not top-left, ETA tucked under the host "Search" pill,
"then" English with a French instruction, speed dock touching the host recenter button, and
"no fuel prices, no traffic on map". Android Auto `car/` + one additive `DriveEngine` flow.

- **Host chrome out of the HUD's way** (`RadarWayCarScreen`, `CarMapActions`, `CarIcons`): the
  titled main action strip ("Stop | Search | Mute" pills that sat on the top-right corner) is
  gone; Search (magnifier), Recenter and — while navigating — Stop (X) are icon-only actions in
  the map strip (Pan + up to 3 icons, the 4-action limit). The four screen corners now belong
  to the HUD.
- **HUD anchored to the real screen corners** (`CarHudLayout`, `CarProjection`, `CarSnapshot`):
  the layout now uses the host's **visible area** (the whole surface on this head unit; the
  small window in multi-view) instead of `stableArea` (which excluded the action-strip row,
  which is why the turn card floated a quarter of the way down). `visibleArea` / `stableArea` /
  surface size are logged on every change (`RadarWayCar`).
- **Signage HUD** (`CarSurfaceRenderer`): the phone's plate language on the surface — ink
  plates #171B1F with cream #EDE6D6 outline + hard offset shadow, small radii, sign-blue
  instruction board #6E9BFF with ink text #04123A, cream text #F2ECDD / dim #B9AF9C, level
  colours D93025 / E8641B / E9B100 / 1E8E4E, Roboto Black/sans-serif-black type hierarchy:
  - top-left **turn board**: blue board, dark tile with cream glyph, big distance, instruction,
    divider and a small uppercase "THEN / PUIS" label + next glyph + next instruction inside the
    same plate; OFF ROUTE / HORS ITINÉRAIRE error chip instead of the distance;
  - top-right **ETA plate**: "ETA / ARRIVÉE" label, arrival clock, "8.6 km · 10 min";
  - bottom-left **alert banner**: ink plate, level-coloured tile (red/orange/yellow/green) with
    ink outline, uppercase title, distance; bottom-right **speed dock**: ink plate with speed
    (red over limit) + km/h + the round European speed-limit roundel (white disc, red ring, ink
    number, "—" when unknown); attribution strip below the panels.
- **"then" in the directions language**: `CarNav.thenWord(directionsLanguage)` → "puis" for fr,
  "then" en, "dann", "luego", "poi", "depois", "dan", "potem" — matches the Valhalla instruction.
- **Drag lag**: manual camera uses a **38 % overscan** (vs 16 % in follow) and a fresh snapshot
  is **prefetched** when the last 30 % of the margin is reached (the old bitmap stays on screen
  until the new one lands); no re-render of the frame when pose/camera/state did not change
  (pose threshold 0.25 m / 0.5° + frame signature), the frame ticker skips redraws while
  parked; the base-map blit is clipped to the visible area; text wrap/measure and the turn /
  ETA / speed layouts are cached between frames; Path objects are reused. `draw()` logs
  `lock/blit/overlays/hud/post/total ms` when a frame exceeds 14 ms or every 40 frames, and
  every snapshot logs its size + latency.
- **Traffic and fuel on the car map** (`CarMapLayers`, `CarFrame`, `DriveEngine`):
  - `DriveEngine.trafficMapSegments` — additive StateFlow of the same `TrafficData.near`
    selection the phone map draws (empty while `AppSettings.trafficColoursOnMap` is off);
    the car surface draws those segments under the route in the phone colours
    (FREE 2E9E5B / SLOW F2A03D / JAM E53935 / CLOSED 8E1B1B), bbox-culled before projection;
  - fuel: the existing `DriveEngine.fuelMapStations` flow (empty when `fuelPriceOnMap` is off
    or the car is electric) → `CarMapLayers.fuelMarkers` (first enabled fuel the station sells
    leads, same "Gazole 1.879" label as the phone, nearest 12) → Signage chips on the surface.
  - Both settings are honoured as-is (the toggles are off by default for traffic: with
    Settings › Map › traffic colours off, no traffic data exists to draw).
- **Multi-view centring**: `CarProjection` / `CarView` anchor on the visible area's centre (the
  car at 62 % of the visible height); snapshot coverage, blit transform and HUD all use that
  area, so the cursor is centred in a 720×400 / 400×720 split window and in an offset window
  of a full-display surface (unit-tested).
- 11 new unit tests (`CarMapLayersTest`, viewport anchoring, manual overscan / prefetch,
  visible-area snapshot coverage, `thenWord`, frame pass-through, strip cap) — 937 tests /
  81 suites per edition, 0 failed. Release + debug APKs built for both editions; **no head
  unit in this environment** — the visual result needs a drive check (the user is the visual
  tester); draw timings are in logcat under `RadarWayCar`.

## v0.26-hotfix-6 — Android Auto: smooth interpolated cursor, reusable overscan snapshot, coherent surface HUD

Hotfix on 0.26-hotfix-5, from the user's driving report ("laggy", "no on-road interpolation so the
cursor teleports", "ugly + UI all over the place, Then text in the wrong spot"). Android Auto /
`car/` only — the phone UI, engine and navigation behaviour are unchanged.

- **Base map no longer re-rendered per GPS fix** (`CarSurfaceRenderer` + pure `CarSnapshot`):
  one `MapSnapshotter` is created and re-used for the whole session (MapLibre's supported reuse
  pattern — `setCameraPosition` + `start`, style parsed once), and released on screen destroy.
  Each snapshot covers the surface **plus a 16 % overscan margin** and is rendered at most
  1600 px on its long side (was a fresh full-surface 2320×1358 ≈ 12 MB bitmap per request).
  Every frame the bitmap is blitted translated / rotated / scaled so it stays aligned with the
  live view (`CarSnapshots.transform`); a new snapshot is only requested when the live view
  leaves the covered area, or the bearing (7°) / scale (×1.22) drifted too far — seconds of
  driving between snapshots instead of every fix, and the map moves continuously between them.
  Guards: one request in flight, 3 s retry back-off on failure, cancelled on release.
- **Smooth cursor** (pure `CarCursor.kt`: `RouteTrack` + `CarCursorAnimator`, unit-tested):
  a 25 fps render loop samples the pose between the 1 Hz fixes. While navigating the cursor is
  snapped onto the route polyline and advances **along it** by `speed × dt`, heading from the
  route tangent (averaged ±4 m so corners turn smoothly), falling back to dead-reckoning
  along the last heading off-route / free driving, tapering to a stop after 3 s. Each new fix
  keeps the predicted pose and decays the correction over 0.7 s (no 1 Hz jump); first fix /
  teleports (> 1 km) snap. The camera anchor and arc-length route drawing use the same pose.
- **Cheaper frame rebuild** (`CarMapFrame`): markers are pre-filtered by bounding box before
  any haversine, and `CarMarkerCache` memoises the 20 km marker selection on the radar/alert
  list identity + a ≈ 500 m position cell (was rebuilt on every one of the 10+ flow emissions).
- **HUD laid out as one coherent panel system** (`CarHudLayout` metrics, pure):
  - top-left **turn card**: manoeuvre tile + distance + instruction (≤ 2 lines); the **"then …"
    next manoeuvre is now a second row inside the same card** (subtle divider, small arrow
    glyph, left-aligned under the instruction) — no longer floating under the ETA chip;
  - top-right **ETA chip**: arrival clock over "distance · duration", sized to content and
    capped so the turn card stops short of it;
  - bottom-left alert banner, bottom-right speed-limit roundel + speed, one attribution strip
    below the panels; every size / margin / radius / text size derives from the surface's
    smaller side and the host safe area.
- 23 new unit tests (`CarCursorTest`, `CarSnapshotTest`, `CarHudLayoutTest`, `CarFramesTest`
  cache) — 926 tests / 80 suites per edition, 0 failed. Release + debug APKs built for both
  editions; **not verified on a head unit** (none attached in this environment) — the surface
  rendering and snapshot reuse need a drive check; the phone side logs snapshot timings and
  fixes under `RadarWayCar`.

## v0.26-hotfix-5 — Android Auto crash: the map action strip carried titles the Car App Library
does not allow ("RadarWay has encountered an unexpected error")

Hotfix on 0.26-hotfix-4. The head unit was not drawing a broken map: the host's own error
screen ("RadarWay has encountered an unexpected error", Exit) was on screen — the phone-side
car app answered the template request with a failure.

- **Cause**: 0.26-hotfix-4 added `NavigationTemplate.Builder.setMapActionStrip(...)` with
  `Action.PAN` + Zoom in / Zoom out / Recenter actions that had **titles**.
  `setMapActionStrip` validates the strip against
  `ActionsConstraints.ACTIONS_CONSTRAINTS_MAP`, which allows 4 actions and **zero actions with
  a custom title** (`maxCustomTitles = 0`, inherited from the conservative constraints). The
  first titled action throws `IllegalArgumentException("Action list exceeded max number of 0
  actions with custom titles")`; out of `onGetTemplate()` the library turns any exception into
  a `FailureResponse` for the host, which is what the head unit showed. `ActionStrip.Builder
  .addAction` only checks text length, so the throw came at `setMapActionStrip`, outside the
  old `try/catch` that wrapped the strip builder.
  Verified against the app's own `androidx.car.app:app:1.7.0` classes with a JVM probe
  (`new ActionsConstraints.ACTIONS_CONSTRAINTS_MAP.validateOrThrow(PAN + 3 titled actions)`
  → that exact message; `PAN` alone → OK; `maxCustomTitles=0` for the map constraints).
- **Fix**: the map strip is built by the new `car/CarMapActions` with **icon-only** actions
  (Pan, Zoom in, Zoom out, Recenter — the same icons as before, no titles). `withMapActionStrip`
  now guards `setMapActionStrip` (a rejected strip is logged and dropped, the map stays), and
  `onGetTemplate()` itself is wrapped: any failure there falls back to a plain
  `MessageTemplate` instead of handing the host a failure response.
- 2 new unit tests in `CarMapActionsTest` (a titled action in the map strip is rejected by the
  library; the strip `CarMapActions.strip(...)` builds has no titles and passes `setMapActionStrip`)
  — 903 tests / 77 suites per edition, 0 failed.

## v0.26-hotfix-4 — Android Auto: own HUD on the map (turn card, ETA, alert banner, speed dock), viewport radar markers, TTS works again, pan / pinch zoom

Hotfix on 0.26-hotfix-3, from the photos of the head unit in use:

- Why the car screen still looked broken: on this head unit the host renders **no** navigation
  card, no action strip and no lane guidance in navigation mode — its only chrome is the
  destination travel-estimate card at the bottom-left. The app's overlays collided with that card
  and with the MapLibre logo / attribution pill the snapshot itself drew in the bottom corners.
  0.26-hotfix-4 draws the whole HUD on the surface inside the host's safe area
  (`SurfaceCallback.onVisibleAreaChanged` / `onStableAreaChanged`), and the snapshot is requested
  with `withLogo(false)` / `withAttribution(false)`:
  - top-left **turn card**: manoeuvre arrow glyph (Valhalla type → `drawManeuverGlyph`), distance
    ("350 m") and the instruction on up to two lines;
  - top-right **ETA pill** ("18:56 · 8.6 km · 10 min") with a "then …" line for the next manoeuvre;
  - bottom-left **alert banner** (red camera / blue police / orange hazard, glyph + title +
    distance) from the nearest proximity state (`CarFrames.alertOf` → `CarAlert`), plus a
    level-coloured ring around the alerting marker on the map;
  - bottom-right **speed dock**: speed-limit roundel + current speed ("53 km/h", red while over
    the limit), dark outline so it stays readable over bright roads;
  - one small attribution line ("© OpenStreetMap · OpenFreeMap").
  The template no longer passes `setDestinationTravelEstimate` (that host card covered the
  bottom-left); the app's ETA pill replaces it.
- **Map overlays were offset from the base map**: the snapshot camera target was the quantised
  car position drawn at the screen centre, while `CarProjection` drew that point at 0.62 ×
  height (a 12 % height vertical shift, ~155 m at 1.8 m/px). `CarProjection.centreFor` now puts
  the camera target 0.12 × height × m/px ahead of the car, so the snapshot target sits at the
  screen centre and the car at `CAR_Y_FRACTION`; `CarView` resolves one view for both.
- **Radars / alerts were invisible on the map**: markers were filtered to 1.5 km around the car
  (the nearest fixed radar to Évry is 1.8 km away) while the map shows 2–3 km. The frame now
  carries everything within 20 km and the renderer draws what the viewport shows — camera = red
  disc + lens, police = blue, hazard = orange + "!".
- **TTS never spoke**: the manifest had no Android 11+ `<queries>` entry for
  `android.intent.action.TTS_SERVICE`, so TextToSpeech could not bind to the phone's engine
  (init failed → every `speak` was a no-op). Added, with init / language failure logging. A
  route-start line is spoken when voice guidance is on — "Itinéraire : 8,5 kilomètres,
  10 minutes." (`routeStartSentence`, 8 languages) — when the first tick has no more urgent cue.
- **Map interaction**: `SurfaceCallback.onScroll` pans (Car App deltas are scroll distances:
  content moves by −delta), `onScale` pinch-zooms around the focus clamped to 0.5–20 m/px,
  `onClick` returns to the car, and the **map action strip** carries `Action.PAN` (required by
  the host before it forwards any gesture) plus Zoom in / Zoom out / Recenter buttons (bitmap
  icons in `car/CarIcons.kt`). Manual camera freezes centre / zoom / bearing; follow mode resumes
  on Recenter, on a map tap, when a route starts, or once the car drove 150 m
  (`CarCamera.autoRecentered`). Pinch-rotate is not part of the Car App surface API — the map
  stays heading-up.
- Route line: night blue (#6E9BFF) with a dark casing, widths scaled with the surface, a
  destination disc at the last route point.
- 14 new unit tests: `CarCameraTest`, `CarProjectionTest` (centreFor / panned / zoomedAround),
  `CarFramesTest` (alert banner, HUD texts, 20 km horizon), `VoiceGuidanceTest`
  (routeStartSentence) — 901 tests / 76 suites per edition, 0 failed.

## v0.26-hotfix-3 — Android Auto map renders (MapSnapshotter on the main thread) · overlays aligned to the snapshot · phone-like speed dock + cursor size

Hotfix on 0.26-hotfix-2 (Android Auto / Car App screen):

- **The car map was black because the MapLibre snapshot was never created**:
  `MapSnapshotter`'s constructor and `start()` call `ThreadUtils.checkThread("Mbgl-MapSnapshotter")`
  (verified in the 13.8.0 bytecode) — they must run on the main thread — while
  `CarSurfaceRenderer.draw()` runs on the render worker, so constructing the snapshotter threw
  `IllegalStateException`, the catch swallowed it and the surface stayed on the background
  colour (only the canvas overlays — cursor, speed sign, attribution — were visible).
  `CarSurfaceRenderer` now posts the snapshot request to the main looper (`startSnapshot`),
  logs snapshotter errors, and keeps the bitmap swap + redraw callback.
- **Overlays align with the snapshot**: the snapshot camera is quantised (0.0004° ≈ 45 m,
  15° heading, 0.25 zoom) so it is not re-rendered on every fix; the overlays used the raw GPS
  centre/heading/zoom and drifted from the map (up to ~22 m and 7.5°). Both now use the same
  quantised `MapView` (`CarProjection.metersPerPixelForZoom` = inverse of `zoomFor`), and the
  cursor is drawn at the projected GPS position instead of a fixed anchor. Zoom quantisation
  also stops small speed changes from requesting a snapshot every second.
- **Phone-like HUD on the car surface**: bottom-left now shows the speed-limit roundel **and**
  the current speed (`53 km/h`, red while over the limit), like the phone dock; cursor size
  back up to a readable 0.036 × the smaller surface side (the 0.022 of the last hotfix left a
  ~29 px arrow on a 1280×720 head unit).
- Why not the exact phone UI: Android Auto only accepts Car App Library templates and a drawn
  map surface (the old "draw your own interface" AA SDK is proprietary and unmaintained), so
  the car screen mirrors the phone map on the surface (map, route, alerts, cursor, speed dock)
  inside the host's NavigationTemplate chrome; the rest stays the host's UI by design.

## v0.26-hotfix-2 — Android Auto service label/icon declared explicitly (launcher listing is gated by the installer, not the manifest)

Hotfix on 0.26-hotfix-1:

- **Android Auto declaration** — the manifest has carried everything Android Auto needs for a
  navigation template app since 0.18: exported `CarAppService`
  (`com.radarway.app.car.RadarWayCarAppService`) with the `androidx.car.app.CarAppService`
  action + `androidx.car.app.category.NAVIGATION` category, `res/xml/automotive_app_desc.xml`
  (`<uses name="template"/>`) referenced from `com.google.android.gms.car.application`,
  `androidx.car.app.minCarApiLevel = 1`, `androidx.car.app.NAVIGATION_TEMPLATES` +
  `androidx.car.app.ACCESS_SURFACE`, and the `app` + `app-projected` Car App Library
  dependencies. This hotfix adds the explicit `android:label` and `android:icon` on the
  service element (the host reads the launcher label/icon from there; it previously fell back
  to the application's).
- Why the app still does not show in Android Auto's "Customize launcher": Android Auto hides
  **sideloaded** navigation-category apps. Two things are needed outside the app:
  1. Android Auto developer settings → **Unknown sources** on (Version ×10 → ⋮ → Developer
     settings);
  2. the package must be recorded as installed by the Play Store — `adb install -r -i
     com.android.vending <apk>` (or KingInstaller with the "Google installer"/root method on
     HyperOS / Android 15+, or a root `pm install-create -i com.android.vending` session on
     Android 17), then force-stop Android Auto so it rescans. An in-app update reinstalls
     through the system installer and resets that record.

## v0.26-hotfix-1 — POI search works without SQLite R*Tree (route-corridor + name queries) · smaller Android Auto cursor

Hotfix on 0.26 (bug fixes only):

- **POI search crashed on phones whose SQLite has no R*Tree module** (`no such module: rtree`):
  `SqlitePoiIndex` probes `pois_rtree` on open and sets `useRTree = false`, but only
  `queryCategory` and `openingHoursNear` looked at that flag — the route-corridor query
  (`queryCategoryAlong`, i.e. any POI category search with a route already planned) and
  `searchByName` still ran SQL joining `pois_rtree`, which SQLite cannot even compile without
  the module. New R*Tree-free variants with the same columns, result set and bind order:
  `PoiIndexQueries.categoryAlongBboxSql` (drives from `poi_categories` → `pois`, matching the
  `route_boxes` temp table against `pois(lat, lon)`) and `SQL_SEARCH_BY_NAME_BBOX`; both are
  used when `useRTree` is false. Validated against the real index databases: the bbox variant
  returns the same ids as the rtree join (and answered in ~40–60 ms).
- **`PlaceSearch` never surfaces an index error**: an index call that throws counts as "no
  answer" (not as a failure of the search) — the Photon fallback still runs, and when nothing
  answers the UI reports "Search failed — check your connection" instead of dumping the SQL.
  Tests: `PlaceSearchTest` (failing index with a corridor query / with a category query),
  `PoiIndexQueriesTest` (the two R*Tree-free queries, bind order), plus a SQL validation run
  against the real POI index databases.
- **Android Auto cursor no longer huge**: the car surface overlays were scaled by the surface
  HEIGHT; on a tall/portrait Android Auto surface (phone-screen AA) that drew a giant cursor,
  speed sign and texts next to the snapshot's fixed-size labels. `CarSurfaceRenderer` now
  scales every overlay (cursor, markers, manoeuvre ring, speed sign, attribution, hint) by the
  SMALLER side of the surface (landscape head units: unchanged, height is the smaller side)
  and the cursor is slightly smaller (0.022 instead of 0.026 of that unit).

## v0.26 — predictive control-hotspot heatmap (full) · free-roam snap no longer predicts turns

- **Predictive control-hotspot heatmap (full edition only; Serein logs nothing and shows
  nothing)**:
  - *Local log* (`core/Hotspots.kt` `HotspotEvent`, `data/HotspotStore.kt` DataStore
    `radarway_hotspot_log`, `data/HotspotCodec.kt`): every SABRE police / camera report the app
    receives is recorded on the phone — position, report time (receipt time if the alert has
    none), kind, road name, dedupe key. Deduplicated by report id, newest 4 000 kept, never
    uploaded. `DriveEngine` records from the SABRE fetch loop (`Hotspots.eventFromAlert`).
  - *Clustering* (`Hotspots.clusters`): greedy leader clusters within 120 m, each with the
    most frequent road name + flat 7 × 24 (Monday × hour) histogram; `isFrequentAt(slot)` =
    ≥ 2 reports in the ±1 h window (`FREQUENT_MIN`); `weeklyPeak()` / `busyWindow()` give the
    "Sa 07–09" windows; `aggregate` sums the whole log.
  - *Heatmap screen* (`ui/HotspotScreen.kt`, `Overlay.HOTSPOTS`, SIREN tile on the map HUD in
    the full build): reports logged + first date, a 7 × 24 density grid of the whole log,
    then the spots nearest-first (road, distance, police/camera counts, own week strip, busiest
    window); "Clear history" with confirmation.
  - *Route hint*: the route planner shows `HotspotRouteHintCard` for the selected route's first
    spot within 50 m that is frequent at the current weekday × hour — "Often controlled ~7–9 ·
    D 606 · In 2.4 km along this route".
  - *Time-aware risk* (`RiskModel.routeRiskPer100Km(..., hotspots, slot)`,
    `routeHotspotHits`, `HOTSPOT_POINTS = 12`): every frequent hotspot within 250 m of the
    route adds risk at departure time, so LOWEST_RISK prefers roads not under control now;
    `DriveEngine.riskPointsOn` also returns the active hotspot positions, so the lowest-risk
    re-routing excludes them too. Empty log / legal edition = unchanged scoring.
- **Free-roam bogus "turn prediction" fixed (both editions)**: the free-roam snap-to-road picked
  the nearest OSM way regardless of direction and then replaced the cursor/map heading with that
  road's bearing — at town intersections the crossing street could win (GPS lag/noise) and the
  arrow + bearing-up map swung 90° onto the side street; on a straight at speed a crossing or
  parallel way could do the same. `SnapMath.snapToRoads(..., headingDeg, maxAngleDeg = 45)` now
  only accepts roads whose travel direction agrees with the driver's heading, and free roam keeps
  the driver's own heading after snapping (the road only supplies a heading when none is known).
  Tests: `SnapMathTest`.

## v0.25-hotfix-1 — purple control zones, opening hours like fuel prices, no walking snap, instant traffic

Hotfix on 0.25 (fixes and tweaks, no new feature surface):

- **Control-zone band is purple** (`RadarWayMapController`: `ZONE_COLOR_DAY` `#8B3FD9`, night
  `#C084FC`, opacity 0.55 / 0.5) — the amber band read as a road colour. Still below the base
  labels, the route and the markers.
- **Opening hours actually appear, fuel-prices style**: the remote geocoders (Photon, Nominatim)
  never ship `opening_hours`, so the hours only ever showed for category searches answered by
  the offline index. Now `PoiIndex.openingHoursNear(near, radius)` (`SqlitePoiIndex` +
  `PoiIndexQueries.SQL_OPENING_HOURS_NEAR[_RTREE]`, nearest tagged POI within the radius)
  backfills every search result within 60 m, and the chosen destination gets an
  `OpeningHoursCard` on the route planner (same `GlassPanel` sign card as the destination fuel
  prices, new `CLOCK` glyph) when a tagged POI sits within 80 m.
- **Walking GPS is never snapped to the road**: free-mode snapping now requires driving speed
  (`MIN_SNAP_SPEED_KMH = 12`); while walking navigation (already unsnapped) nothing changes.
- **Traffic loads without moving**: the sheet downloaded by the previous run is cached in the
  app cache (`traffic-sheet.json.gz`) and parsed/drawn first (no network wait, no GPS movement
  needed); while no sheet is loaded yet the loop polls the manifest every 15 s and ticks every
  3 s (was a 20 s tick + 2 min manifest gate, which only re-triggered on a location update).
  Traffic lines are wider and more opaque (3.5 / 6 / 8.5 px at z10 / 14 / 17, opacity 0.9 / 0.85).

## v0.25 — traffic colours actually draw, clean control zones, vehicle speed limits, opening hours, walking mode

- **Traffic colours fixed (both editions).** 0.24 parsed the ~29 MB TomTom sheet with org.json
  on the main thread: the DOM took ~338 MB (measured on the desktop JVM) → OutOfMemoryError on
  the phone, swallowed by the loop's `catch (Throwable)`, so the layer stayed empty.
  `TrafficSheet.parseSheetData` is now a single-pass scanner filling flat arrays (~20 MB for
  175 539 segments / 1.08 M points; 0.4 s on the JVM) and runs on `Dispatchers.IO`; the client
  parses straight from the gzip stream (no 29 MB string, no DOM). `TrafficData.near` picks the
  1 500 nearest segments within 30 km in ~60 ms (also off the main thread). The sheet is
  re-downloaded when the manifest's `generated_at` changes and at most every 5 min (was every
  2 min, ~5.7 MB each time). `rw-traffic` is inserted **below the base map labels** (above the
  base roads) so labels stay readable; widths 3 / 5 / 7 px at z10 / 14 / 17, opacity 0.7 night /
  0.8 day.
- **Control zones (Serein) rebuilt clean** (`tools/zones/build_control_zones.py`, asset
  regenerated from the Overpass cache): the walk never retraces (a closed loop ends it; both
  sides of a zone share one visited-vertex set), straight continuation is capped at 300 m (was
  1 500 m), and merging only appends a member at an end of the current corridor (join ≤ 25 m,
  turn ≤ 40°, advance ≥ 30 m, its radar ≤ 200 m from the path); duplicates (radar ≤ 60 m from
  the path) are absorbed — no straight jumps, no out-and-back spurs. New asset: 2 878 zones
  (2 825 fixed, 53 section — 3 248 radars, 98.2 %), **0 repeated vertices** (was 1 161), no
  gap > 2 km (max 1 560 m), radar → polyline max 141 m; `--verify` now fails on repeated
  vertices or a gap > 2 km. Fixed zones follow the real OSM road (median 1.9 km, mean 2.1 km)
  instead of a nominal 3 km half road / half straight line. Map: single amber band (the no-op
  fill layer is gone), 5 / 8 / 11 px at z10 / 14 / 17, opacity 0.5 day / 0.45 night, drawn
  above the traffic colours and **below the base labels, the route and the markers** (it used
  to be drawn over the route line).
- **Vehicle-adaptive speed limits** (`core/VehicleSpeedLimits.kt`; `RoadGeometry` reads
  `maxspeed:hgv` / `maxspeed:bus` (+ `:forward` / `:backward`); `WaySpeedResolver.resolve(...,
  vehicle)`; `SpeedLimitProvider.lookup(point, vehicle)` fed by `settings.vehicleProfile`):
  effective limit = lower of the posted limit (or the vehicle tag when the way carries one) and
  the vehicle's statutory ceiling — truck (> 3.5 t, R413-8): 90 motorway, 90 up to 12 t on
  trunk / dual carriageway (80 above 12 t), 80 other roads, 50 built-up; bus (R413-10): 100
  motorway / dual carriageway up to 10 t (90 above), 90 other roads, 50 built-up. Car and van
  unchanged (posted limit only). New sources "OpenStreetMap (vehicle)" and "Code de la route
  (vehicle class)".
- **POI opening hours** (`core/OpeningHours.kt`, `Place.openingHours`, POI index selects
  `p.tags`; 300 473 POIs carry `opening_hours` in the full index, 169 977 in tier-1): shown
  under the address on search result rows, weekday codes translated (Mo→Lu … Su→Di), `24/7` →
  `24h/24`.
- **Walking mode**: dock shows remaining distance + "On foot" instead of the speedometer and the
  speed-limit roundel (no over-limit flag); walking navigation skips the speed-limit
  lookup/prefetch, evaluates no proximity alerts (no beeps, no voice, no zone chime), never
  feeds Driver Score and uses a fixed 17.2 zoom instead of the road-class driving zoom.

## v0.24 — French UI + legal edition legality fixes + traffic colours

- **French UI language** (`ui/UiStrings.kt`, `AppSettings.uiLanguage`): Settings › Interface
  language — System (follows the device locale: a French phone is French), English, Français.
  Every user-visible string of the main UI carries its French translation at the call site
  (`s.t("Settings", "Réglages")` via `LocalUiStrings`, `UiText.t` for engine/services/car code):
  map HUD (status chips, hazard banner, proximity panel, speed HUD, nav banner, update dialog),
  Settings (all categories incl. Fuel prices / My Car / Vehicle / Driving Score), route planner
  (trip editor, search, route cards incl. FASTEST/SHORTEST/FUEL_SAVING/LOWEST_RISK labels),
  Report screen, onboarding, sheets and dialogs, Android Auto screens, engine nav messages and
  notifications. Routing/voice language stays its own setting (`DirectionsLanguage`).
- **Legal edition ("Serein") — zones are ROAD SECTIONS, not circles**
  (`core/ControlZones.kt`, `tools/zones/build_control_zones.py` → `app/src/legal/assets/data/control-zones-fr.json`,
  generated from the official radar points + OSM roads): a section of the camera's OSM road
  (≈ 3 km for fixed cameras, ≈ 10 km for average-speed sections, merged along the same road
  axis), drawn as an amber road band on the map (LineString layer), no disc centred on the
  camera, the displayed geometry contains no camera point. SABRE camera reports become a
  straight road section along their heading. Proximity is measured to the section (0 on the
  25 m road corridor); radars without a road section produce no zone.
- **Legal edition — no proximity rings** (the RED/ORANGE/YELLOW/GREEN rings are not drawn and
  their Settings switch is hidden; `showRings` also refuses them defensively).
- **Legal edition — one neutral chime at zone entry**: while approaching a zone nothing beeps;
  entering it (on the section) plays ONE neutral chime; no repeat and no urgent ramp while
  inside; silent again until the next zone entry.
- **Legal edition renamed "Serein"** (no "radar" in the name): app label `app_name` "Serein"
  (full build stays "RadarWay"), and every legal-build string naming the app (notifications,
  About, onboarding, Android Auto) uses the app label. Application id `.legal` unchanged.
- **Traffic density colours on the map** (`data/TrafficClient.kt`, `core/Traffic.kt`,
  `MapMarkers.buildTrafficFeatureCollection`, `rw-traffic` layer, Settings › Map "Traffic
  colours on the map", off by default): reads the shared TomTom flow sheet served at
  `https://traffic.snassyyy.eu` (manifest polled every 2 min; the ~5.7 MB gzip sheet is only
  downloaded when `generated_at` changed), keeps the segments within 30 km of the driver
  (nearest first, max 1 500) and colours them green / orange / red / dark red by relative speed
  and closures. Both editions.
- 0.23 legal fixes kept: MOBILE_CAMERA off, generic "Zone de contrôle" alert/voice, the
  flavour-aware updater, both editions built/signed/published.

## v0.23 — France-legal edition ("RadarWay Legal": zones de contrôle, no camera points) alongside the full build

- **Two editions from one code base** (`app/build.gradle.kts` product flavours on the `edition`
  dimension): `full` — the default RadarWay build, behaviour unchanged; `legal` — "RadarWay
  Legal" (`applicationIdSuffix ".legal"`, app name "RadarWay Legal", `BuildConfig.LEGAL_ZONES =
  true`, off in the full build). `packageReleaseApk` copies both editions to `dist/`
  (`RadarWay-<v>-<abi>.apk` and `RadarWay-<v>-legal-<abi>.apk`), `packageDevApk` copies both
  debug APKs (`RadarWay-dev-<v>.apk`, `RadarWay-legal-dev-<v>.apk`); unit tests run per flavour
  (`testFullDebugUnitTest` / `testLegalDebugUnitTest`).
- **Zones instead of camera points** (`core/ControlZones.kt`): in the legal edition every
  official CSV radar and every camera-category SABRE report becomes ONE generic
  `ControlZone` — a 400 m area around a fixed / mobile / red-light camera point, 2 000 m for
  average-speed section cameras (ETVM / SECTION_CONTROL); overlapping zones are merged
  (centres closer than 0.6 × (r1 + r2)). Each zone turns into the single
  `AlertType.ZONE_CONTROL` alert "Zone de contrôle" (`source = zone_control`,
  `SabreAlert.zoneRadiusMeters`, no camera kind, no speed limit). Nothing shows ETF / ETT / ETVM
  / ETFR / SECTION_CONTROL in the map, the dialog or the speech in that build.
- **Proximity, beeps and voice**: the proximity distance is measured to the zone boundary
  (0 while inside the zone → RED the whole crossing, never a countdown to a camera point); the
  beeper repeats calmly at `beepRepeatSeconds` while inside instead of the 200 ms urgent ramp;
  the voice says the generic zone label in every alert language ("Zone de contrôle dans {d}."
  FR, "Speed control zone in {d}." EN, plus de/es/it/pt/nl/pl) with no speed limit.
- **MOBILE_CAMERA off** in the legal edition: the report screen does not offer it, the engine
  refuses it, and incoming camera reports (fixed / mobile / section) are folded into zones.
  POLICE_VISIBLE / POLICE_HIDING alerts and reporting and every other hazard type are unchanged
  (police duplicates near an official radar stay hidden as before).
- **Map** (`MapMarkers.buildZoneFeatureCollection`, `RadarWayMapController.showZones`):
  the legal edition draws the zones as translucent amber areas (`rw-zones-fill` /
  `rw-zones-line`), never camera pins; alert feature building skips zone alerts; the
  `ZONE_CONTROL` type has its own generic icon (Lucide radar, + `design/incident-icons/zone_control.svg`).
- **Risk score / route risk**: the legal edition feeds no radar points into the risk model —
  only the zone alerts (police reports unchanged).
- **Flavour-aware updater**: `UpdateInfo.pickApk(abis, legal)` — a release carries both
  editions; the legal build only accepts `-legal-` assets and the full build ignores them
  (a legal install can never pull the full APK and vice versa).
- 33 new tests (22 `ControlZonesTest`, 7 `ZoneMapMarkersTest`, 3 `LegalZoneAlertTest`,
  1 legal `pickApk` test) → 851 per flavour, 66 suites. Not verified on a device yet.

## v0.22 — Vehicle profile: truck & bus routing (height/weight limits, hazmat, bus access)

- **Settings › Vehicle** (`core/VehicleProfile.kt`, `ui/SettingsScreen.kt` `VehicleSection`):
  vehicle type — **Car** (unchanged `auto` costing), **Van**, **Truck** (Valhalla `truck`
  costing with real restrictions) or **Bus** (`bus` costing, bus access on the roads). Choosing
  a type loads its preset (`VehicleProfile.preset`); Van / Truck expose the dimensions: height
  1.5–5.0 m, width 1.6–3.0 m, length 3.0–25.0 m, gross weight 1–60 t, axle load 0.5–16 t,
  axle count 2–8 and a **Hazmat** switch (hazmat restrictions on the way). All values are
  clamped (`clamped()`) and stored in `AppSettings` (`vehicleType`, `vehicleHeightM`, …, keys in
  `SettingsCodec`); `settings.vehicleProfile` builds the clamped profile.
- **Router** (`nav/ValhallaRouter.kt` `vehicle: VehicleProfile`): driving requests use
  `costing` = the profile's model and send the truck options in
  `costing_options.truck` (`height, width, length, weight, axle_load, axle_count, hazmat`);
  Van/Truck use `truck`, Bus uses `bus` (no dimension options — the bus costing has none), a
  car keeps `auto`. The usual driving options now live in the same block (`use_tolls`,
  `exclude_tolls`, `shortest`, `use_highways`) and `date_time` is unchanged; walking stays
  `pedestrian`. The engine binds the profile to the router whenever settings change.
- **Route screen**: a yellow vehicle chip next to the ROUTES header when a heavy profile is
  active, e.g. `Truck 4.0 m · 19.0 t` (plus `· hazmat`), `Bus`.
- **Live-checked against the self-hosted Valhalla 3.9.3** (`valhalla.snassyyy.eu`, no hosting
  change needed — truck and bus costing were already enabled; the public fallback supports them
  too): a 4.0 m truck detours around the 3.5 m Avenue Pierre Mendès France ramp in Paris
  (0.204 km vs 0.081 km for a 3.2 m truck / car), `hazmat` changes Paris→Sens routing (119.6 km
  vs 127.6 km), `exclude_tolls` + `shortest` and `date_time` are accepted with `truck`/`bus`.
- 15 new tests (8 `VehicleProfileTest`, 5 router request-JSON tests, 2 `SettingsCodecTest`) →
  818 total, 63 suites. Not tested on a real truck/bus drive.

## v0.21-hotfix-2 — hotfix (fuel popup only when relevant; bigger, fixed-size map plates)

- **No fuel info when the trip has nothing fuel-related**: the destination-station card (route
  planner) and the destination section of the pre-start popup now appear ONLY when the
  destination itself is a fuel station (`FuelPrices.looksLikeFuelPlace` + nearest feed record
  within 1.5 km — a bakery 200 m from a station no longer shows that station's prices).
- **The fuel popup only opens when it has something to say**: a fuel-station destination or a
  trip ≥ the configured long-trip threshold (`fuelLongTripHours`). Short trips to ordinary
  destinations start navigation directly; the "Near you" section is gone (it was noise on short
  routes and did not match the requested feature: prices when going to a station + cheapest
  stations on long trips).
- **Map price plates are readable while driving**: fixed `iconSize` 0.8 (≈ 166×83 plate units,
  ~1.8× the previous 0.44 at zoom 14) — the zoom-dependent size resizing is gone (it resized
  awkwardly during zoom), replaced by an `iconOpacity` fade below zoom 11.5. The number of
  plates shown is capped at 25 (nearest stations).
- 803 unit tests (62 suites), 0 failed.

## v0.21-hotfix-1 — hotfix (fuel popup in the Signage style, flicker fix, station-accurate prices, app-style map plates)

- **Fuel popup uses the app's own Signage panels** (`ui/FuelPriceUi.kt`): the Material
  `AlertDialog` is replaced by the app's bottom-sheet pattern (scrim + `GlassPanel` plate with
  ink outline and hard shadow, uppercase black title, close button, `RWSectionLabel` sections,
  `RWPrimaryButton` Start + plate Cancel), matching the Spoken directions sheet.
- **No more flicker**: the fetch effect was keyed on the live GPS origin, so every location tick
  cancelled the request and reset the sheet to "loading". The departure is now captured once
  when the sheet opens (`remember(option)`) and the effect is keyed on the route option only.
- **Station-accurate prices**: each section shows STATION CARDS — a station's place and its
  price for EVERY enabled fuel, with "—" where the station does not sell that fuel (previously
  a row per fuel silently listed a different station for each fuel).
- **Near you = nearest**, not cheapest: the three nearest stations within 10 km of the departure
  that sell an enabled fuel (nearest first). **Along the route** (trips ≥ the configured hours)
  = cheapest stations ranked by the car's primary fuel, with all enabled fuels listed.
- **Destination fuel station matches reliably**: a destination whose name looks like a fuel
  station (`FuelPrices.looksLikeFuelPlace`: "station service", fuels, brands…) is matched to the
  nearest official record within 1.5 km (OSM and the feed place the station a few hundred metres
  apart — the old 250 m radius silently dropped the destination section and showed other
  stations); any other landmark must be within 250 m. The sheet's destination section and the
  route-screen card use the same resolved station.
- **Map price labels are app-style sign plates**: no more raw glyph text. `MapSymbols`
  draws a Signage plate bitmap per price (white by day / dark by night, ink outline + hard
  shadow, price in bold ink, small uppercase fuel name), registered at runtime by the map
  controller and shown as icon markers (`rw_fuel_<fuel>_<price>`), hidden below zoom 11.5.
- 5 new/updated tests (FuelPlaceMatchTest 2, FuelMapMarkersTest 8) → 803 total, 62 suites.

## v0.21 — Fuel prices from the official open-data feed: pre-trip popup, map labels, destination station, My Car

- **Data** (`data/FuelPriceClient.kt`, `core/FuelPrices.kt`): keyless official French feed —
  data.economie.gouv.fr Opendatasoft Explore v2.1, dataset
  `prix-des-carburants-en-france-flux-instantane-v2` (six fuels: Gazole, SP95, SP98, E10, E85,
  GPLc; ~9 800 stations). One GET per probe (`within_distance(geom, geom'POINT(lon lat)', Rkm)`,
  `limit=100`, only the fields used); an along-route search probes sampled points every ≥ 25 km
  of the polyline (≤ 14 probes, 4 in flight, merged by station id; the API rejects
  `LINESTRING` corridors). Pure parsing/selection: polyline projection (along-route / off-route
  metres), cheapest per fuel, nearest station, price formatting — `FuelPricesTest`,
  `FuelPriceClientTest`.
- **Pre-start fuel popup** (`ui/FuelPriceUi.kt` `FuelTripDialog`, wired in `ui/NavigationScreen.kt`):
  "Start navigation" on a driving trip opens a dialog (Start / Cancel) that loads in the
  background: the fuel station the trip is going to (when the destination is within 250 m of a
  station → its prices), for trips estimated at ≥ `fuelLongTripHours` (default 3 h, 1–12
  configurable) the cheapest station per enabled fuel along the route, and always the cheapest
  station per enabled fuel within 10 km of the departure. Start stays available while loading or
  when the API fails. Walking and Electric skip the dialog.
- **Destination fuel station** (`FuelStationPricesRow`): when the destination is a fuel station,
  the route planner shows a card with the station's prices for the enabled fuels.
- **Prices on the map** (`AppSettings.fuelPriceOnMap`, default on): the engine fetches stations
  within 10 km of the driver — only after 2.5 km of travel and at most every 45 s, nothing while
  the switch is off — and `RadarWayMapController` renders a `rw_fuel` layer (label
  `Gazole 1.879`, hidden below zoom 11.5, max 40 nearest stations — `FuelMapMarkersTest`);
  since 0.21-hotfix-1 the labels are Signage plate bitmaps instead of glyph text).
- **Settings › Fuel prices**: toggle chips for the six fuel types (all enabled by default,
  disable any), "Prices on the map" switch, "Along-route stations from" stepper (1–12 h).
- **Settings › My Car** (`core/CarEnergy.kt`, `AppSettings.carEnergy`): energy — Diesel, Petrol
  SP95 / SP98 / E10, E85, LPG, Hybrid (E10 primary), Electric. Its primary fuel is listed FIRST
  in the fuel popup sections and is the price shown on the map labels (the other enabled fuels
  stay as secondary rows / fallbacks); Electric hides the fuel popup, the destination card and
  the map prices.
- 39 new tests (14 `FuelPricesTest`, 17 `FuelPriceClientTest`, 5 `FuelMapMarkersTest`,
  3 SettingsCodec fuel tests) → 798 total, 61 suites. Live-checked against the feed (Paris:
  291 stations within 15.5 km, 100 returned, ~0.7 s). Map labels / popup rendering not verified
  on a device yet.

## v0.20-hotfix-1 — hotfix (Driver Score grade scale: S top tier, no E)

- **New grade bands** (`core/DriverScore.kt` `DriverScoreGrade.gradeFor`): the American school
  scale plus a for-fun top tier **S**: S ≥ 97, A 90–96, B 80–89, C 70–79, D 60–69, F < 60. The
  **E band is removed** (everything under 60 is now F). S is shown in its own gold ink in the
  trip-end dialog (`ui/DrivingScoreScreen.kt` `gradeColor`); the leaderboard uses the same scale
  for the average grade.
- Nothing else changes: score formula, penalty caps, smoothness and event thresholds, averages,
  stores and UI flows are those of 0.20.
- Grade unit tests updated to the new boundaries (still 759 unit tests, 58 suites).

## v0.20 — Driver Score (opt-in local driver profiles, trip grades, comparison, leaderboard)

- **Opt-in, local only.** Off by default (`AppSettings.driverScoreEnabled`, Settings › Driving
  Score); while the switch is off nothing is recorded. No account, no server: profiles, trip
  summaries and averages live in their own local DataStore file (`radarway_driver_score`,
  `data/DriverScoreStore.kt` + `data/DriverScoreCodec.kt`), never in the `AppSettings` JSON.
- **Driver profiles** (`core/DriverScore.kt`): any number of local profiles (name + colour),
  created, renamed and deleted in Settings › Driving Score, plus one persisted "current driver".
  All profiles are scored with the same formula and the same grade thresholds.
- **Trip score 0–100 → letter S/A/B/C/D/F** (`core/DriverScoreMath.kt` `DriverScoreTracker`, pure and
  JVM-tested): the score starts at 100 and subtracts three capped penalties — the formula floor
  is 10 because the penalties cap at 40 + 35 + 15:
  - **Overspeed** (max 40): time-weighted excess above `limit + tolerance` (`Σ excess km/h × s`,
    full penalty when the trip is driven 15 km/h over the tolerance the whole time — a short
    burst costs proportionally little; not a binary flag). Unknown speed or limit never
    penalises; fix gaps > 5 s are ignored.
  - **Harsh events** (max 35): weighted events per moving hour (accelerations and brakings 1,
    corners 0.7; full penalty at 12/h; 15 min exposure floor so a short trip with one event is
    not crushed).
  - **Smoothness** (max 15): mean |Δspeed| per second between fixes — free up to 1 km/h/s, full
    at 5 km/h/s.
  - Grades: S ≥ 97, A 90–96, B 80–89, C 70–79, D 60–69, F < 60 (`DriverScoreGrade.gradeFor`;
    E removed in 0.20-hotfix-1).
- **Harsh manoeuvre detection** (`core/HarshEventDetector.kt` + `location/DriveMotionSensor.kt`):
  the device's rotation vector turns the linear acceleration into the world frame (east/north),
  projected onto the GPS course → longitudinal (accelerate / brake) and lateral (corner)
  components; sustained thresholds 2.5 / 3.0 / 3.2 m/s² for 400 ms, 2 s cooldown, only above
  20 km/h. The sensor listeners are registered only while a scored trip runs (opt-in on) and
  unregistered on stop — no Play Services, no extra location requests, no wake locks, location
  stays at its 1 s high-accuracy cadence (no stationary low-power downgrade).
- **Trip lifecycle** (`drive/DriveEngine.kt`): a trip starts when a driving navigation starts or
  when free driving moves above 20 km/h with the opt-in on and a current driver; it ends on
  arrival, on stopping navigation, after 3 min stationary in free driving, when the service is
  destroyed, or when the opt-in is switched off. Only the summary (times, distance, moving
  seconds, score, overspeed totals, event counts) is written once at finalise; trips under 30 s
  moving and under 300 m are dropped. Raw GPS traces are never stored.
- **Trip-end popup** (`ui/DrivingScoreScreen.kt` `TripReviewDialog`, hosted by `MainActivity`):
  the trip's letter grade, score, distance/time and harsh-event counts, with **Keep**,
  **Wasn't me** → assign to another profile, or **Discard trip**.
- **Settings › Driving Score** (`DrivingScoreSection`): the switch, the profile list (colour dot,
  current chip, rename, delete-with-confirmation), "Add driver" (name + colour palette), an A/B
  comparison table of two chosen profiles (all-time, this week, this month averages; calendar
  week from Monday, calendar month, local time — `DriverScoreStats.compute`), and the
  **Leaderboard** button opening the separate leaderboard screen (rank, average · grade, trip
  count — all-time average order, `DriverScoreStats.ranked`). The score flows are collected only
  inside the Driving Score / leaderboard / trip-review composables (`DriverStateHost`,
  `TripReviewHost`), not in the `RadarWayApp` root.
- 51 new tests (18 scoring + aggregates, 15 harsh detector, 18 codec/settings) → 759 total,
  58 suites. Real-drive calibration of the event thresholds is not verified on a car yet.

## v0.19 — radar/police beeps only near the limit; duplicate reports around radars greyed out

- **Beeps gated by speed, for radars and police** (`audio/ProximityEngine.kt` `BeeperPolicy.onTick`,
  driven from `DriveEngine` with the filtered speed and the road limit): with "Beep radars &
  police only near the speed limit" on (the former "Cameras beep only when speeding" switch,
  default on), CAMERA and POLICE alerts only beep when the driver's speed is within
  `overspeedToleranceKmh` (default 5 km/h → 75+ in an 80 zone) of the allowed speed — the alert's
  own limit first (official radar VMA, SABRE `speed_limit`), else the current road's OSM limit.
  Unknown speed or limit never silences the alert; other categories are untouched; opening the
  gate inside the beep zone announces immediately, dropping back below it mutes again.
- **Duplicate SABRE reports around official radars are hidden**
  (`core/AlertShadowing.kt`, `SabreAlert.hidden`): a SABRE police or camera report within 150 m
  of a shown official radar is flagged hidden — it no longer appears in the hazard banner, the
  proximity panel, the beeper, spoken alerts, the risk score or the route risk/avoidance, but is
  still drawn on the map as a **grey** marker (new `rw_type_<code>_hidden` icons, no proximity
  ring, `hidden: true` in the feature properties). The flag is recomputed whenever radars or
  alerts change and clears when the radar list goes away.
- 11 new/rewritten tests (`CameraBeepGateTest`, `AlertShadowingTest`), 708 total, 55 suites.

## v0.18-hotfix-1 — hotfix (lowest-risk route really avoids the radars; in-app updater works again + startup prompt)

- **Bug**: the "Lowest risk" option only picked the least-risky among Valhalla's own alternatives
  — near-fastest variants of the same corridor. When every alternative passed the same speed
  camera, the driver still got a camera even though a radar-free detour existed (reported from
  real drives: a radar on two routes with a known clean path).
- **Fix — risk-aware re-routing** (`nav/RiskRoute.kt`): when the best candidate within the 35 %
  detour budget still passes a radar or a SABRE police alert, the planner calls Valhalla again
  with those hit locations as `exclude_locations` (the mechanism road closures already use),
  up to 3 rounds, excluding up to 25 points (the router's cap). Each round adds the new candidates
  to the option pool; the loop stops at a risk-free best candidate, when the router produces no
  new candidate, or when the budget is used. `RouteMath.buildOptions` then picks the radar-free
  candidate for `LOWEST_RISK` as before. Only runs when "Lowest risk route" is enabled and the
  best candidate actually has hits — a clean route costs no extra request.
- **`RiskModel.routeHits(...)`**: the radars / police alerts a route passes (same 200 m samples,
  150 m radar corridor, 250 m police corridor, de-duplicated by id) with their positions —
  `routeRiskPer100Km` is now built on it, so the hits and the score can never disagree.
  `DriveEngine.riskPointsOn(candidate)` feeds them to the planner.
- Verified on the live Valhalla (Paris→Auxerre, radar CSV of the app): base alternatives risk
  4.8 / 2.9 → after the rounds 2.0 with 25 exclusions, 10 candidates; a route with no radar at
  all (Sens→Auxerre) stays untouched.
- **Bug — in-app update check never found anything** since 0.17: the settings JSON stores
  `updateCheckUrl`, and any build up to 0.17-hotfix-2 saved the **old `RadarWay-Reskin`
  repository** URL (private → HTTP 404 without a token) into it; changing the default did not
  help because the stored value won. `SettingsCodec` now migrates a stored URL that still points
  at `/RadarWay-Reskin/` back to the current default, which is the main
  `snassyyyVLR/RadarWay` releases list. Releases live in `RadarWay` only from now on.
- **Startup update prompt**: when the update check finds a newer version, the app now shows an
  `AlertDialog` ("Update available — vX" + release notes, **Download** / **Later**) once per
  version per run; the compact banner on the map stays as before. (Until this build is installed
  once by hand, old installs are stuck on the stale URL — install 0.18-hotfix-1 manually one
  time and the in-app update check works again.)
- 12 new unit tests (697 total, 54 suites).

## v0.18 — Android Auto port (full navigation experience)

- **Car navigation screen** (`car/RadarWayCarScreen.kt`): one `NavigationTemplate` driven by the
  app-scoped `DriveEngine`. While navigating the host gets a `RoutingInfo` with the current
  manoeuvre (Valhalla type → Car App `Maneuver.TYPE_*`, lanes → `Lane`/`LaneDirection` shapes,
  distance to the turn), the next step, and a `TravelEstimate` (remaining distance + arrival time +
  remaining seconds); idle it shows a `MessageInfo` prompt ("Say or search a destination").
  Action strip: **Stop**, **Search**, **Mute** (toggles the beep / vibration / alert-voice settings).
  `NavigationManager` is told `navigationStarted` / `navigationEnded`, gets `updateTrip(Trip)` on
  every HUD change (destination, current step, current road), and its `onStopNavigation` callback
  stops the engine's navigation.
- **Car map surface** (`car/CarSurfaceRenderer.kt`): the Car App SDK has no `MapSurface`, so the
  surface is drawn with plain `Canvas`: a MapLibre `MapSnapshotter` renders the same Signage night
  style as the phone map (bundled Liberty JSON via `SignageStyle`), refreshed only when the car
  moved ~45 m, turned 15° or the scale changed (one request in flight at a time); on top go the
  route polyline, the next manoeuvre dot, alert markers (camera = red, police = blue, hazard =
  orange, within 1.5 km), the heading-up car cursor and the speed-limit sign (red when
  overspeeding). No map surface / no GPS degrades to the remaining overlays.
- **In-car destination search** (`car/CarSearchScreen.kt`): `SearchTemplate` with the phone's
  `PlaceSearch` (offline POI index for category terms, Photon/Nominatim for names, biased to the
  current position, 350 ms debounce); with fewer than 2 characters it lists Home, Work and recent
  destinations. Picking a row plans the route with the phone pipeline (Valhalla → calibrated
  `RouteMath.buildOptions` → fastest) and calls `engine.startNavigation`, then pops back to the map.
- **Pure, unit-tested logic**: `car/CarNav.kt` (Valhalla → Car App manoeuvre & lane mapping —
  roundabouts CCW for France, distance/duration/arrival-clock formatting, step cue text),
  `car/CarProjection.kt` (heading-up equirectangular projection, zoom ↔ metres-per-pixel,
  speed-scaled map scale), `car/CarMapFrame.kt` (marker list with horizon, monotonic route
  progress index, frame builder). 23 new tests (685 total, 53 suites).
- `DriveEngine.onActivityStarted()` is called from the car screen too, so location updates and the
  foreground service run while only the car UI is showing.

## v0.17-hotfix-3 — hotfix (updater reads the RadarWay releases list, skips `poi-fr-*` data releases)

- **In-app updater / index download point at `snassyyyVLR/RadarWay`**:
  `AppSettings.DEFAULT_UPDATE_CHECK_URL` →
  `api.github.com/repos/snassyyyVLR/RadarWay/releases?per_page=30` and
  `PoiIndexReleases.DEFAULT_RELEASES_URL` → the same list. The repository is public, so the update
  check works without a built-in token (`UPDATE_TOKEN` is empty in this build); the Settings token
  field stays as an optional override for rate limits.
- **Releases list instead of `/releases/latest`**: the same repository also publishes the POI index
  as `poi-fr-*` releases, and `/releases/latest` returns the newest release of any kind — a newer
  index release would hide the newest app release. `UpdateChecker.parse` now accepts the GitHub
  releases array and picks the highest app version (tags starting with a digit after the optional
  `v`; drafts, pre-releases and `poi-fr-*` skipped). Unit tests added (662 tests, 51 suites).
- Releases moved to `RadarWay`: `v0.17-hotfix-1` (history), `poi-fr-2026.12` (POI index) and this
  `v0.17-hotfix-3`. A copy of `v0.17-hotfix-3` is also published in the old `RadarWay-Reskin`
  repository so installs that still point there see the update, then switch to `RadarWay`.

## v0.17-hotfix-2 — superseded by 0.17-hotfix-3

- First build pointing the updater at `RadarWay` (`/releases/latest`); superseded because a newer
  `poi-fr-*` index release would shadow the app release under that endpoint. APKs removed.

## v0.17-hotfix-1 — hotfix (POI index download)

- **Settings → About & licences → Download index failed** in 0.17: the release lookup sent
  `Accept: application/octet-stream` to the GitHub releases list (GitHub answers **415**) and the
  `.sha256` asset was fetched without following GitHub's 302 to the signed storage URL (the
  `Accept` mix made GitHub answer with JSON metadata instead of the file). Now the releases list
  is fetched as JSON (`Accept: application/vnd.github+json`) and release assets go through
  `UpdateDownloader.openWithRedirects` (octet-stream, redirect followed, token dropped on the host
  change). Verified against the live `poi-fr-2026.12` release: list 200 JSON → asset 302 →
  signed URL 200 with the digest. `PoiIndexManagerTest` added.

## v0.17 — French search refactor: intent router, offline POI index, no live Overpass

- **`nav/SearchText.kt`** — one folding everywhere: NFD strip marks, `œ→oe` / `æ→ae`,
  lower-case, punctuation → single space, LIKE escaping; also splits a trailing location hint
  ("pharmacie près de Sens" → body + `sens`), strips proximity fillers ("à proximité", "près de moi")
  and leading politeness ("je cherche une").
- **`nav/FrenchSynonyms.kt`** — 41-category FR/EN synonym table mapping category terms to OSM tags
  (`fuel` → `amenity=fuel`, `charging` → `amenity=charging_station`, …), with guards
  (`poste de secours` stays a named query) and longest-whole-word matching;
  `SearchCategories` is now a thin delegating view over it (same results as before for the legacy
  call sites in `PhotonClient` / `PlaceRanking`).
- **`nav/IntentRouter.kt`** — `SearchIntent`: `Category(categoryIds, nameFilter, locationHint, pure)`
  / `Named` / `TooShort`. "boulangerie Marie" → bakery + name filter `marie`,
  "pharmacie près de Sens" → pharmacy + hint `sens`, "station service" → fuel, brands and
  addresses stay `Named`.
- **`nav/PoiIndex.kt` + `nav/PoiIndexQueries.kt` + `data/SqlitePoiIndex.kt`** — read-only SQLite
  reader over the R*Tree (`bboxAround`, corridor boxes + `route_boxes` temp table, name filter,
  exact haversine / polyline distance in Kotlin, de-dup + sort), `NoPoiIndex` when no file,
  `data/ManagedPoiIndex.kt` re-opens when the file changes, `PRAGMA user_version` + `meta`
  validation, R*Tree capability probe with a `pois(lat, lon)` fallback.
- **`nav/PlaceSearch.kt`** — routes via `IntentRouter`: category + index installed → answered
  by the index with **zero network calls** (a location hint costs one Photon lookup and becomes the
  search centre); named/address or no index → Photon (+ Nominatim 3+ chars). A residual name filter
  that matches nothing is dropped once; empty index result is a success ("nothing found"), not a
  failure. **Live Overpass is gone from the search path** (`OverpassPoiClient` deleted; the speed
  limit lookup keeps its own OSM/Overpass client).
- **`data/PoiIndexManager.kt` + `PoiIndexReleases`** — newest `poi-fr-*` GitHub release → download
  `radarway-poi-fr.db.gz`, verify `.sha256`, gunzip, validate with `SqlitePoiIndex.open`, atomic
  swap, delete; Settings → About & licences → **Offline places index** (data date + POI count,
  Download/Update/Delete, "Use the offline index" switch `AppSettings.offlinePoiIndexEnabled`).
- **`tools/search-index/`** — `categories.json` (41 categories, `tier` 1/2), `schema.sql`
  (POIs + R*Tree + triggers), `build_poi_index.py` (pyosmium `FileProcessor` + C++ `KeyFilter`:
  130× faster than a `SimpleHandler`), `README.md`. Measured on the 2026-12-22 Geofabrik France
  extract (4.9 GB, 31 min): all tiers 3 010 558 POIs / 680 MB; Tier A build ~0.9 M POIs.
- 658 unit tests (51 suites) green, including `IntentRouterTest`, `SearchTextTest`,
  `PoiIndexQueriesTest`, `PoiIndexReleasesTest`, `SearchCategoriesParityTest`
  (`categories.json` ↔ `FrenchSynonyms`) and the rewritten `PlaceSearchTest` (local-index path,
  location hint, corridor, no-index fallback).

## Traffic feed — TomTom shared sheet → Valhalla (tooling, 2026-12-22; no APK change)

- **`tools/traffic/tomtom_sheet.py`** — the only TomTom caller: polls the **Traffic Flow vector
  tiles** ("relative" = current / free-flow speed), decodes them to a compact segment list and
  publishes **one shared sheet** (`sheet.json.gz` + `manifest.json`) so neither Valhalla nor the app
  ever queries TomTom. Freemium = 50 000 tile requests/day; `DEFAULT_PLAN` = `france-z8` (56 tiles,
  `min_age` 600 s) + `yonne-z10` (36 tiles, 120 s) ≈ 34 000 req/day (75 % of a 45 000 budget),
  sheet ≈ 6.3 MB gz / 210 000 segments. Decoded tiles cached on disk + `If-None-Match`; sheet
  rewritten at most every 120 s when a tile changed; France polygon filter (the bbox otherwise pulls
  southern England, Belgium, Germany, Switzerland, Italy, Spain); `--loop --sleep 60` for a systemd
  service.
- **`tools/traffic/build_valhalla_traffic.py`** — sheet → Valhalla **predicted-traffic CSV**
  (`<level>/<tile 3+3>.csv`, rows `edge_id,freeflow,constrained`, uint8 km/h): one sample per
  congested segment (`relative < 0.85`), batched `/locate` (25 locations/request) + a
  point → graph-edge cache, heading ±75° and ≤ 35 m snap; `freeflow = base speed`,
  `constrained = clamp(base × relative, 5, base)`.
- Two bugs found and fixed: `mapbox_vector_tile.decode()` flips y by default (every segment was
  mirrored inside its tile — median snap 110 m → 3.5 m with `y_coord_down: True`); Valhalla
  `/locate` answers a **JSON array**, not an object. On a France-only subset: 1 539 congested
  segments → 784 graph edges in 54 locate requests.
- **Live on server1** (hosted by the infra agent, 2026-12-22): `/srv/radarway-traffic/{tools,sheet,venv}`
  + key at `/etc/radarway/tomtom-api.txt`; `radarway-traffic-poller.service` runs the sheet poller
  (`--loop --sleep 60`, 211 404 segments / 92 requests / 6.3 MB); `radarway-traffic-ingest.timer`
  runs the chain every 30 min: CSV build (~3 s, warm locate cache, 166 `/locate` calls) → reset
  `valhalla_tiles` to the pristine pre-traffic copy → `valhalla_add_predicted_traffic -c
  /custom_files/valhalla.json -t /custom_files/traffic_csv` (22 760 directed edges) → rebuild the
  tile tar + `docker restart valhalla` (~15 s, RAM peak 6.6 GB). The pristine reset is needed
  because the CSV only carries congested edges: without it an edge that cleared up would keep its
  old constrained speed.
- **Verified on the public endpoint** (Paris→Sens, 126.6 km): `date_time` 03:00 = 6 318 s,
  08:00 / 16:30 / none = 7 423 s — `GraphTile::GetSpeed` uses `constrained_flow_speed` 07–19 local
  and `free_flow_speed` at night, so the Settings switch now moves the ETA (+17 % here).
- Not done: no app-side traffic overlay and no static URL for `sheet.json.gz` (offered by infra if
  wanted); no live `traffic.tar` (Valhalla ships no builder for it).

## v0.16-hotfix-1 — hotfix

- Settings → Navigation → **Traffic-aware routing** switch (`AppSettings.trafficAwareRouting`, default on): controls whether driving route requests carry `date_time` (time-dependent routing in Valhalla); wired via `ValhallaRouter.trafficAware` + a DriveEngine settings collector; hint text + unit tests.

## v0.16 additions — self-hosted Valhalla, direction filter, ETA calibration

- **Self-hosted Valhalla** (`nav/ValhallaRouter.kt`): default endpoint `https://valhalla.snassyyy.eu/route`
  (France tiles, Valhalla 3.9.3, server1), public `valhalla1.openstreetmap.de` kept as automatic fallback;
  driving requests carry `date_time` (type 1, local `YYYY-MM-DDTHH:MM`) for time-dependent routing.
- **Opposite-direction alert filter** (`core/DirectionMath.kt`): SABRE heading within 90° when present,
  else bearing within 100° while moving (≥ 5 m/s); wired before `proximityEngine.evaluate` in DriveEngine.
- **Learned ETA calibration** (`nav/EtaCalibration.kt`): EWMA (α 0.3, ratio 0.5..2.0, trips ≥ 240 s, factor
  clamped 0.8..1.35), stored in `AppSettings.etaFactor` / `etaSamples`, applied via
  `RouteMath.calibrate(…, timeFactor)` / `buildOptions(timeFactor = …)` (planner + reroute) and recorded at
  arrival in DriveEngine.
- 613 unit tests green (46 suites).

## v0.15-hotfix-1 — hotfix

- Alert info card auto-closes after an accepted **STILL THERE** / **NOT HERE** answer (one tap less while driving): `onHere` / `onNotHere` return `Boolean`; the sheet callbacks clear `selectedAlertKey` on success.

## v0.15 additions — "Signage" theme (UI candidate C)

- **Palette** (`ui/Theme.kt`): daylight = paper `#EAE6DC`, white plates, ink `#101418` (outline/text), sign blue `#1E4FD8`, yellow `#FFD23F`, red `#D93025`, green `#1E8E4E`; night = inverted Signage (ink `#0F1214`/`#171B1F`, cream `#F2ECDD` outline & text, blue `#6E9BFF`). `LevelColors` moved to the signage colours; `DynamicTheme` day weather tint softened so paper stays a light background.
- **Design system** (`ui/Design.kt`): `GlassPanel` = sign plate (solid, 2 dp ink border, 3 dp hard ink shadow; `color = primary` → blue board), `RoundGlyphButton` = 46 dp square tile, `RWChip` = uppercase tag, `RWPrimaryButton` = blue plate, `RWSectionLabel` = uppercase ink heading, `SignShadowBox` for custom plates.
- **HUD** (`MainActivity.kt`): top = status tags + tile column; bottom stack = Now Playing plate, hazard card (level-coloured icon tile + 52 dp HERE / NOT HERE plates), nearby-alerts plate, dock (38 sp speed, limit roundel, blue "WHERE TO?" plate when free driving / ETA block when navigating); navigation card = sign-blue board with white manoeuvre tile, 34 sp distance, STOP plate, THEN row, lanes, ETA; collapsed hazard chip = rotated diamond with 2 dp ink outline.
- **Map** (`map/SignageStyle.kt` new, wired in `RadarWayMapController`): paper day style and ink night style (Liberty JSON transform, buildings below roads), sign-blue route + white casing / `#6E9BFF` at night, new cursor disc, pins, radar badges and alert roundels (`MapSymbols`, `MapMarkers`); 10 `SignageStyleTest` cases.
- **Screens**: Settings, Plan a route, Quick report, alert info sheet, spoken directions, onboarding and Now Playing restyled to plates / ink borders / hard shadows; sign switches 44×26.
- **Now Playing layering fix**: banner + handle moved into the bottom HUD stack and composed before the overlays/sheets/scrims → no longer painted over Settings / Report / Navigate / alert sheet / voice sheet / onboarding.
- **Report header fix**: the local `SignButton` helpers (ReportScreen + NavigationScreen) hugged their label with a wrap-content Surface — before, `fillMaxSize()` made the "← CATEGORIES" plate grab the whole row, squeezing the group title to a vertical 1-character column and leaving a huge blank gap.
- **System bars**: dark icons by day, light at night; window background = paper / ink (`values` / `values-night` `colors.xml`).
- 576 unit tests green (44 suites).

## v0.14-hotfix-1 — hotfix

- **Album cover in the Now Playing banner**: `NowPlaying.art` (Bitmap from `MediaSessionHub.artworkOf`,
  `METADATA_KEY_ALBUM_ART` else `METADATA_KEY_ART`, downscaled ≤ 192 px), rendered 54 dp / 12 dp radius on
  the left, music-note fallback when the player has no artwork.
- **Banner redesign**: title row + collapse chevron; cover · artist · `elapsed / total` with progress bar ·
  compact previous / play-pause / next. Verified on the phone over adb (YT Music Morphe).
- **UI candidates** (`design/`): `ui-candidate-b.html` "Night drive" (solid surfaces, bottom dock, driver card),
  `ui-candidate-c.html` "Signage" (daylight paper map, road-sign plates), `ui-candidate-d.html` "Reach"
  (ergonomics: bottom thumb zone, ≥ 56 px targets, shape-coded alerts); renders `ui-b-01.png`, `ui-c-01.png`, `ui-d-01.png`.

## v0.14 additions

- Music / Now Playing: `media/MediaSessionHub.kt` (MediaSessionManager active-sessions listener, metadata/playback callbacks, transport controls, `bannerToken` on track change, position/duration + extrapolation), `media/MediaListenerService.kt` (Notification access entry, manifest service), `media/NowPlaying.kt` (`NowPlaying`, `TransportActions.fromMask`, `NowPlayingFormat`), `ui/NowPlayingBanner.kt` (`NowPlayingBanner` with timestamps + progress bar + collapse, `NowPlayingHandle` pill above the speed card), setting `nowPlayingBanner` (Settings → Music card with Notification-access status/Allow button).
- Hazards: `HazardBanner` shows ~6 s on nearest police/camera change (free driving) or when the new `HazardSideChip` is tapped, then collapses to the chip on the left edge; `ProximityPanel` is now a single compact row (nearest alert + count + mute, tap opens the alert info card).
- 566 unit tests green.

## v0.13-hotfix-2 — hotfix

- Turn arrow redrawn as a polygon along the route geometry: `map/TurnArrowShape.arrowPolygon` (shaft 2.2 w behind the vertex + 0.9 w corner + 1.5 w head at 1.7 w width), `MapMarkers.buildTurnArrowFeatureCollection`, `RadarWayMapController.showTurnArrow(geometry, maneuverIndex, zoom)` with `routeWidthDp`/`metersPerPixel`, fill + outline layers on `SOURCE_MANEUVER` (symbol icon layer removed), `NavHud.maneuverIndex`, MainActivity cursor loop passes the live route geometry + eased auto zoom. Verified on device via adb.

## v0.13-hotfix-1 — hotfix

- On-road turn arrows: chunky 96 px glyph (30 px stroke, wider arrowhead, dark halo); `RadarWayMapController.attach(..., density)` sizes the icon as route width (dp) × density ÷ stroke so the white arrow matches the route width exactly; anchor centred, rotated to the approach heading.

## v0.13 additions

- Spoken directions sheet on the map: `ui/SpokenDirectionsSheet.kt` (`SpokenDirectionsPanel`), `VoiceMode` + `AppSettings.voiceMode` / `withVoiceMode`, `voiceLessChatty`; `VoiceAnnouncer.onProgress(..., lessChatty)` skips the far cue.
- Alert info card: `core/AlertInfoFormat.kt`, `ui/AlertInfoSheet.kt`, tap handler in `RadarWayMapController.onAlertTap` (dedupe key from `properties.id`), `DriveEngine.alertByKey`, wired in MainActivity (scrim + sheet).
- Avoid road closures: `avoidRoadClosures` setting (Settings → Navigation), `AlertType.isRoadClosure`, `nav/ClosureMath.kt`, `RouteQuery.excludeLocations` → Valhalla `exclude_locations`, planner filtering, in-nav automatic re-route (`DriveEngine.rerouteActive`).
- POI search: `nav/SearchCategories.kt` expanded keyword/category table + `photonTag`, `nav/OverpassPoiClient.kt` text clauses (name/brand/operator, accent-flexible regex, brand/operator name fallback, larger pool), `PhotonClient` `osm_tag`, `PlaceRanking` keeps category POIs.
- Dynamic zoom: `map/AutoZoom.kt` (limit-driven zoom buckets, eased), `followCamera` honours the explicit zoom, cursor loop passes the eased zoom.
- Bigger on-road turn arrows (MapSymbols 1.7× glyph + layer icon size).
- Theme: single night flag + dynamic palette resolved in `RadarWayApp` (UI and map agree); `SunMath.season` + seasonal tint in `DynamicTheme`.
- On-road fixes: no stationary low-power location downgrade; `NavMath.progress` off-route distance to segments (not vertices); `core/SpeedFilter.kt` rejects GPS speed spikes; `ui/ManeuverGlyph.kt` renders Material Symbols on a 960 viewport (+960 Y translation) so banner/steps/lane arrows appear; maneuver SVG viewBox fixed.
- 552 unit tests green.

## v0.12 additions

- In-app update download & install: `UpdateChecker` keeps every `.apk` asset (`apiUrl`, `size`), `pickApk(SupportedAbis)`; `data/UpdateDownloader.kt` streams the APK (token-authenticated GitHub asset API, redirects without forwarding auth to storage hosts, progress, size check, `.part` temp file); `update/ApkInstaller.kt` opens the system installer via FileProvider (`res/xml/file_paths.xml`, `REQUEST_INSTALL_PACKAGES`, unknown-sources settings fallback); DriveEngine exposes `updateDownload`/`downloadUpdate()`; update banner + Settings → About show progress and "Install vX".
- Voice alerts: `AlertVoiceAnnouncer` announces camera/police once, at the YELLOW threshold passed by the engine (`settings.yellowDistanceMeters`), no far/near tiers; settings hint updated.
- Search: `PlaceSearch` retries empty/failed sources once (injectable `retryDelayMs`), returns `SearchOutcome(places, anySourceSucceeded, allSourcesFailed)`; planner shows "Search failed — check your connection" + Retry button (`searchNonce`), 20 s outer timeout; `PlaceSearchTest` (8 cases).
- Navigation HUD/map: banner shows the upcoming manoeuvre (instruction + arrow + distance aligned), THEN row has a glyph; on-road white turn arrow (`MapSymbols.createManeuverIcon` transparent + halo, `rotation` property, `TurnArrowMath.approachHeadingDeg`, live `engine.navHud.value` in the cursor loop, de-duplicated `showManeuverMarker`).
- Home/Work: editable/removable shortcuts (search result buttons, SAVED PLACES list with Change/Remove, RECENT SEARCHES only in search; planner shows only Home/Work chips; Home/Work picks no longer add to recents).
- Battery: cursor/map loop wrapped in `repeatOnLifecycle(STARTED)`, snapping skipped when not moving, relevance filter cached (20 m / 20° / list identity), risk snapshot only on 25 m movement or input change, weather poll only on the Dynamic theme.
- 482 unit tests green.

## v0.11 additions

- Application-scoped `DriveEngine` (+ `RadarWayApplication`): all background loops moved out of Compose/MainActivity; foreground service keeps them alive; PiP on Home while navigating (HUD hidden in PiP).
- Lane guidance (`nav/LaneGuidance.kt`) parsed from Valhalla intersections: lane arrows + exit sign in the NavBanner, on-map turn-arrow marker (`RadarWayMapController.showManeuverMarker`).
- Alternative routes on the map (deep blue, tappable → switch route) + compared ETA on route cards.
- Search: `SearchCategories` (FR/EN category → Overpass tag filters), corridor search along the route (`OverpassPoiClient.searchAlong`), `RecentPlacesStore` (Home/Work/recents chips in the planner).
- Report screen: 3 category cards → expand → tap type → sends and closes.
- Hazard banner "Confirmed/Reported … ago"; voice alerts (`nav/AlertVoice.kt`, 800 m/300 m tiers, camera speed limit, opt-in outside navigation), TTS audio-focus ducking, reroute/recalculated announcements.
- Battery/motion: `DriverLocationProvider.setLowPowerMode` (5 s/balanced after 30 s < 2 km/h, back at 7 km/h); notification only re-posted when changed.
- Themes: `ThemeMode` AUTO = sunset (`core/SunMath.kt`), new DYNAMIC palette from day phase + Open-Meteo weather (`data/WeatherClient.kt`, `DynamicTheme`), night screen dimming.
- Radar: `AlertType.SECTION_CONTROL` (average-speed cameras) + icon; dataset verified current (gouv 2025-12-30, identical hash).
- Android Auto: `car/RadarWayCarAppService` + `RadarWayCarSession` (NavigationTemplate, Car App Library), manifest + `automotive_app_desc`.
- 459 unit tests green.

## v0.10 additions — foreground service, POI search, voice, release builds

- **Foreground service** (`service/DriveService.kt` + `DriveNotification.kt`): the app keeps
  tracking in the background; persistent notification with instruction / status / speed (1 Hz,
  silent channel), Stop action, tap opens the app. MainActivity no longer stops the location
  provider in `onStop`; manifest gains `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`,
  `POST_NOTIFICATIONS` and the `location`-typed service.
- **Keep screen on** while the app is open (`FLAG_KEEP_SCREEN_ON`, setting `keepScreenOn`).
- **Onboarding** (`ui/OnboardingScreen.kt`): first-run permission/status cards for precise
  location, notifications and battery optimisation; `settings.onboardingDone` gates it.
- **Search** — `PlaceSearch` (Photon + Nominatim + new `OverpassPoiClient`), `PlaceRanking`
  (name match ≫ kind bonus ≫ distance; "Sens" → city first), `Place.kind` / `Place.importance`.
- **Voice guidance (TTS, opt-in)** — `VoiceAnnouncer` (tiers 450 m / 150 m / now / arrival, French
  by default, per-language templates) + `TtsSpeaker` (best-quality voice ranking, per-language
  voice list, picker + test in Settings).
- **Directions language** setting (`DirectionsLanguage`: fr-FR, en-US, de-DE, es-ES, it-IT, pt-PT,
  nl-NL, pl-PL) wired to `ValhallaRouter.language` and the voice guidance.
- **Update check** — `UpdateChecker` / `VersionMath` (GitHub latest release JSON or manifest),
  banner on the map, "Check for updates" in Settings › About (`settings.updateCheckUrl`).
- **Release engineering** — env-driven release signing, R8 + resource shrinking, ABI splits,
  `packageReleaseApk` task; signed release APKs 12–16 MB per ABI.
- **Planner feedback fixes** — trip card back to the 0.9 glass look with a new "Add a stop" pill;
  route option cards back to the compact 0.8 design.

**Artifact (this fork, 0.9):** [`dist/RadarWay-dev-0.9.apk`](../dist/RadarWay-dev-0.9.apk)
`com.radarway.app.dev` · versionName `0.9-dev` · versionCode 10 · minSdk 23 · targetSdk/compileSdk 36 · debug-signed · SHA-256 `FDA6D6A1FD0980464868592CF017E6B32F45E365ED12E1127D98684EB52DA366`. See `RELEASES.md`.

**Hotfix 0.9-hotfix-1:** the planned trip card went back to the 0.8 look (solid 18 dp card, dots,
Change/Edit text buttons, outlined Add a stop / Use my location) — the FROM / STOP / TO rows stay
tappable. APK `dist/RadarWay-dev-0.9-hotfix-1.apk` (versionCode 11), SHA-256 `FCEF9E6E…F23DE5`.
## v0.9 additions — UI redesign (Waze × Google Maps)

- **Design system** (`ui/Design.kt`): `GlassPanel`, `RoundGlyphButton`, `RWChip`, `RWSectionLabel`,
  `RWPrimaryButton`, `TripFieldRow` + `RW` tokens (22 dp cards, 16 dp panels, pill buttons). All
  colours come from `MaterialTheme.colorScheme`, so day and night themes both work.
- **Planner** (`ui/NavigationScreen.kt`): the trip editor is one glass card with tappable FROM /
  STOP / TO rows (tap a row → search that field; the separate search bar is gone), "+ Add stop" /
  "Use my location" at its foot; Drive/Walk segmented pill; Avoid tolls / Lowest risk chips;
  **auto-routing** (250 ms debounce, generation counter drops stale answers, GPS drift < 50 m does
  not re-route) plus a manual Find/Refresh button; Google-Maps-style route cards (big duration,
  distance, "via …", kind chip, toll chip via `TollMath`, risk chip, accent border when selected);
  collapsible steps; full-width pill "Start navigation".
- **Map HUD** (`MainActivity.kt`): "Where to?" search pill at the top (replaced the bottom
  Navigate button), Waze-style nav banner (56 dp manoeuvre badge, 26 sp distance, instruction,
  THEN row, duration/dist/ETA row, Stop pill, OFF ROUTE chip), glass status chips for SABRE / risk /
  permissions / mock, round recenter/report/settings buttons, Google-Maps-like speed cluster
  (speed + road name + speed-limit sign, red when overspeeding), restyled nearby-alerts card and
  hazard banner.
- **Manoeuvre glyph**: Valhalla start types 1–3 draw the straight arrow instead of the ring glyph
  (looked like an empty circle in the banner).
- **Settings + Quick report reskinned**: glass category cards with rotating chevrons, chips and
  pill steppers, report type tiles — every callback and string unchanged.

## v0.8 additions (from on-road testing)

- **Toll estimate rewritten** (`nav/TollMath.kt`): a toll section is measured on its *named* toll
  road (Valhalla also flags the roundabout/slip manoeuvre that enters it — excluded), sections
  under 500 m are ignored (that stray flag was the false "Tolls ≈ 1 €"), price = max(0.20 €,
  km × 0.096 €/km) from the APRR 2026-02 tariff grid on data.gouv.fr (median class-1 rate
  0.093–0.105 €/km; p10–p90 0.085–0.14 → still an "≈" estimate). No badge for toll-free routes,
  plain "Tolls · 13 km" below 1 km of toll road. `summary.has_toll` only as a fallback when no
  manoeuvre carries the flag.
- **Alert relevance filter** (`core/AlertRelevance.kt`): while navigating only alerts within 55 m
  of the active route (plus 180 m near a turn vertex) and not behind the driver are evaluated; free
  driving keeps alerts within 55 m of the current OSM road or in a ±45° / 400 m forward cone. A
  hazard 500 m away on another road no longer produces a panel entry or a beep.
- **Per-alert mute**: the one-tap mute now silences that single alert until it leaves the
  proximity list (then it unmutes). The per-type switches in Settings stay as they were.
- **Grouping**: alerts of the same `AlertType` within 75 m are merged into the nearest one with a
  "×N" count (no transitive chaining).
- **Accelerating beeps** (`BeeperPolicy.repeatIntervalMs`): the repeat interval shrinks
  quadratically with distance — 10 s at the edge of the 500 m beep zone, ≈2 s at 300 m, 0.2 s
  inside 150 m. Proximity tick is now 100 ms (risk snapshot still every 500 ms).
- **Beep volume**: MEDIA stream is raised to max while a beep/ringtone plays and restored ~2.5 s
  later (the user's volume is never left at max).
- **Walking navigation**: rotation-vector compass (`core/CompassMath.kt`,
  `location/DeviceHeadingSensor.kt`) with declination correction drives the bearing-up map and
  cursor arrow while walking; GPS speed/heading still used for driving.
- **Google Play Services fused location**: new Settings › Location toggle (default on, silently
  falls back to `android.location` when Play Services is absent) — `play-services-location 21.4.0`.
- **Cursor smoothing**: `DriverCursorAnimator` now glides at constant velocity over the observed
  fix cadence and dead-reckons (speed × time, tapered, max 2.5 s) between fixes instead of
  stop-start smoothstep; no wiggle on stationary jitter.
- **Speed limits**: `SpeedLimitProvider` keeps a 64-cell LRU of OSM ways with geometry, resolves
  the limit by distance to the road polyline (≤35 m, explicit `maxspeed` beats implicit), falls
  back to French implicit defaults per class (130/110/80/50/20/30) so untagged D-roads are no
  longer "unknown", tries two Overpass mirrors then the OSM API, and `prefetch(points)` warms the
  cells 1.5 km ahead of the driver (route while navigating, heading otherwise) every 5 s.
- **Day/night theme**: Settings › Map & display: Automatic (system) / Day / Night — light Compose
  palette (`Theme.kt`) + Liberty's own daylight colours with the same geometry fixes
  (`NightStyle.buildDayStyleJson`), switchable at runtime (`RadarWayMapController.setNightMode`).

**Artifact (hotfix):** [`dist/RadarWay-dev-0.8-hotfix-1.apk`](../dist/RadarWay-dev-0.8-hotfix-1.apk)
`com.radarway.app.dev` · versionName `0.8-hotfix-1-dev` · versionCode 9 · minSdk 23 · targetSdk/compileSdk 36 · debug-signed · SHA-256 `8E1417DD9F66DDB2D9DBDE93E0642C1F81359073FC466FFC9E4207BC2800D418`.
Hotfix over the 0.8 build (`dist/RadarWay-dev-0.8.1.apk`, versionCode 8): same code, renamed
build — the new version string follows the versioning rule in `AGENTS.md` (hotfix = `-hotfix-N`).

- **Built-up speed default**: the Overpass request also fetches `landuse` polygons and `place`
  nodes; untagged primary/secondary/tertiary/unclassified roads inside a built-up area default to
  50 km/h (80 outside), explicit `maxspeed` tags always win.
- **Waze-style rotation**: the map is bearing-up whenever a heading exists (not only while
  navigating); the camera bearing chases the heading with ~180 ms lag so the arrow leads slightly.
  Settings › Map & display › "Rotate map with heading" can turn it off.

## v0.7 additions (icon set, POIs, search, location, routing)

### Icon set (open licences, generated from the web)
- **Incident icons**: one Lucide icon (ISC) per `AlertType` (siren, binoculars, car-front, circle-alert,
  triangle-alert, traffic-cone, cloud-alert, package, circle-dashed, rabbit, car, truck, paw-print,
  signpost, cloud-fog/hail/rain/snow/drizzle, waves, cloud-rain-wind, tornado, thermometer-sun, wind,
  ban, droplet, snowflake, construction, cctv, camera, list-end, circle-help). SVG sources in
  `design/incident-icons/`, generated Kotlin table `ui/IncidentIconPaths.kt`.
- **UI glyphs** (Lucide): navigate, settings, recenter, report, bell, gauge, route, map, siren, info,
  sliders, chevron, check, x, plus, minus, refresh, volume, mute.
- **Manoeuvre arrows**: Material Symbols Outlined (Apache-2.0) — turn left/right/slight/sharp,
  U-turns, roundabouts, ramps, merge, straight, start, flag. `design/maneuver-icons/`, `ui/ManeuverIconPaths.kt`.
- **Map markers**: alerts now use per-type markers `rw_type_<code>[_<level>]` (type icon on a
  category-coloured disc + level ring) instead of letter glyphs; official radar badges use the
  Lucide **cctv** icon + kind code; the driver cursor is the Lucide **navigation** arrow (rotated to
  heading); map buttons use Lucide glyphs. Generator: `tools/icons/fetch-icons.mjs`.

### Map
- **POI layers restored** (parking, fuel, post office, shops…) and recoloured for the dark base.
- **Attributions removed from the visible UI** (map strip, planner footer) and collected in
  **Settings → About & licences** (ODbL / Licence Ouverte / Lucide ISC / Material Symbols Apache-2.0 /
  Valhalla / Photon / Nominatim / SABRE).
- Street names keep white text + dark halo; 2D-building maxzoom lift unchanged.

### Search & planner (now Waze-style)
- Primary search is **Photon** (komoot, keyless: addresses + POIs), Nominatim fallback (Photon is
  known to be thin on POIs — to revisit). Debounced 300 ms, 5 s hard timeout, `searching` always
  cleared in `finally`.
- **Full-screen search mode**: tapping the search bar (or Change / Edit / + Add a stop) switches the
  planner to a search-only list with From / Stop / To target chips, a status line
  (“Searching… / Nothing found / Closest first · N results”) and results directly under the field;
  Done/Back returns. `windowSoftInputMode=adjustResize` + `imePadding` keep results above the keyboard.
- **FROM defaults to “Your location”**, can be changed to any address; **stops** reachable again
  (up to 2, removable); results are distance-badged from the trip start and sorted closest-first.
- **Loading card** (“Looking for the best routes…”) while routing; HTTP + JSON + risk scoring run on
  `Dispatchers.Default`/`IO`; `RiskModel.routeRiskPer100Km` now uses a spatial grid (3×3 sampling
  cells) instead of checking every radar × every sample — long routes no longer freeze the UI.
- **Avoid tolls**: `use_tolls=0` + `exclude_tolls=true`, and any tolled candidate is dropped from
  the options when a toll-free candidate exists (Valhalla used to leak toll routes through its
  alternates). **Toll price estimate** (“Tolls ≈ 12 €”) from Valhalla’s per-manoeuvre `toll` flags
  × 0.095 €/km average. **Fuel-saving stays**, no litres shown anymore (unitless `fuelUseIndex`).
- **Routing failures**: primary request retried once, then a final retry without `exclude_tolls`
  (older Valhalla builds reject unknown costing options); error text now includes the cause and
  HTTP status. Verified on device: routes compute again after reinstall.

### Location / cursor (root cause of “cursor doesn’t move, speed 0, no rotation”)
- The provider registered only **one** provider (GPS, or network when GPS was missing). If the app
  only had **Approximate location** (coarse) permission, only cell/Wi-Fi network fixes arrived:
  static position, speed 0, no bearing.
- Now **GPS + network are both registered**; speed is derived from displacement when the provider
  reports 0; heading is derived from movement; **Approximate location only → tap to enable Precise
  location** status chip opens the system app settings page (Precise location is required for GPS
  movement/heading). Returning to the app re-registers providers (permission upgrade picked up).

### Alerts, beeps, settings
- **Here / Not here** are clean tonal buttons with ✓ / ✕ glyphs (banner and nearby list) plus
  answered states; **one-tap mute** per alert type (mute glyph on the banner and each nearby row,
  “(muted)” label, message points to Settings → Per-alert behaviour).
- **Beeps audible in vibrate-only mode**: tones use `STREAM_MUSIC`; system ringtones are routed
  with `USAGE_MEDIA` audio attributes.
- **Test-sound button** sits beside the sound picker (no longer overlapping); Settings has
  **collapsible icon categories** (Alerts & beeps, Driving aids, Navigation, Map & display, SABRE
  plugins, Per-alert behaviour, About & licences) with proper top spacing.
- Pluralised “1 alert”; restoration of accessibility descriptions on map buttons (Lucide glyphs).

### Known gaps after v0.7
- POI coverage with Photon is thin (user feedback) — next: Overpass when healthy / mirror, or another source.
- Toll price is a coarse estimate; no live traffic (dropped, no reliable keyless source).
- ETA calibration still the single 0.72 driving factor; not verified while driving.
## v0.5 additions

### "Here" / "Not Here" (SABRE confirm / discard)
- The **hazard banner** (police / speed camera inside the rings) and every row of the
  **Nearby alerts** panel now carry **Here** and **Not Here** answers for SABRE-origin alerts
  (`SabreHost.confirm` / `SabreHost.discard` → `confirm_action` / `discard_action` with the alert id
  and the live position). Official CSV radars and alerts the plugin marked
  `is_response_accepted: false` do not get the buttons.
- After answering, the buttons are replaced by "✓ Marked as here" / "✗ Marked as not there" and a
  short banner confirms the action; failures (no plugin, no GPS, plugin without confirm/discard
  action) are reported in the same banner.

### Planner trip model (stops and a manual departure address)
- **FROM defaults to "Your location"** (labelled as such, with the GPS position as a faint caption
  instead of raw coordinates in the title). **Change** turns the search box into a departure-address
  search; **Use my location** restores GPS.
- **Stops are reachable again**: the 0.4 layout hid the search block once a destination was picked,
  taking the "Add a stop" button with it. The planner now always shows the search box with
  **From / Stop / To** target chips, an always-visible **+ Add a stop** button (up to 2 stops), and
  each stop can be removed from the trip card.
- Search results (addresses + POIs) are sorted and distance-badged relative to the trip **start**
  (manual departure address when set, else GPS), and the same start is sent to Valhalla.
## What changed in run 2

### Map & style
- **Night navigation style built from the bundled Liberty JSON** (`map/NightStyle.kt`, asset
  `assets/style/liberty.json`): dark ground/water/land cover, vivid tier-coloured roads with dark
  casings and RadarWay's widened zoom-interpolated widths, light labels with dark halos, white
  street names with a 1.8 px halo (readable on bright roads), POI clutter and the paper-looking
  low-zoom raster removed.
- **Buildings**: moved *below* the road network in the layer order so they never cover roads or
  markers; **2D mode** hides the extrusion and lifts Liberty's flat `building` layer `maxzoom`
  (14 → 24) so footprints stay visible at every driving zoom; **3D mode** keeps extrusions below
  the roads. Toggle: *Settings → Map → Always use 2D buildings*.
- **Every RadarWay layer now sits on top of the style** (rings fill/line, route alt/casing/line,
  destination pin, driver whisker, alerts, radars, cursor) — nothing can draw over the cursor or
  the markers any more. MapLibre's compass and attribution widgets are disabled (the HUD's own
  attribution strip carries the credits) so nothing overlaps the buttons.
- **Cursor**: real arrow icon (was hidden under buildings and tiny) at 1.0–1.7× zoom-scaled size,
  short 45 m heading whisker, heading rotated on the map plane.
- **Icons rescaled**: radar badges 0.9→1.55×, alerts 0.8→1.4×, destination pin added.
- **Proximity rings**: RED/ORANGE/YELLOW/GREEN rings drawn around the driver (polygons, colour by
  level, 72 points, rebuilt only when the centre moves ≥ 1.5 m or radii change), toggle
  *Settings → Map → Show proximity rings*.
- **Snap to road** (*Settings → Map → Snap to road (driving)*, default on): cursor + heading are
  projected onto the nearest drivable OSM road (from the same OSM lookup used for speed limits,
  ≤ 30 m, footways/cycleways excluded) while free-driving, or onto the active route while driving
  navigation; never while walking.

### SABRE — now actually working with WzSabre 2.3 (verified on device)
- Reply receivers were registered `RECEIVER_NOT_EXPORTED` → Android 13+ drops the plugin's reply.
  Now `RECEIVER_EXPORTED` (body-validated by `package_name` + sender check on API 34+).
- Handshake now uses `app.sabre.<plugin>.HANDSHAKE` first (WzSabre 2.3 only declares the prefixed
  actions), then the generic action; sends `host_package`/`host_name` and a `response_action` extra.
- Discovery probes the generic action, the `app.sabre.wzsabre.HANDSHAKE` action and the known
  `app.sabre.wzsabre` package (manifest `<queries>` updated).
- **Auto-start**: when the first handshake times out, the app launches `<pkg>.AltStartupActivity`
  (with `callback_app`/`callback_component`) or the plugin's launcher activity, waits 1.6 s and
  retries; *Settings → SABRE → Start / connect* retries manually.
- **Fetch parse fix**: `error_message: null` was read via `optString` as the string `"null"` and
  rejected every valid batch. Now parsed as a nullable string. Verified live: **WzSabre · 24 alerts**.
- Fetch timeout raised to 35 s (WzSabre's first Waze fetch routinely takes 15–30 s).

### Driving aids
- **Speed limit** from OpenStreetMap: Overpass first (`out tags center geom`), automatic fallback to
  the OSM API `map` call for a ~150 m box when Overpass is down (it answered 502/timeout during
  testing). Failed lookups are no longer cached. Verified live: **50 · Rue des Treilles**.
- **Speed HUD**: big current speed, round speed-limit sign (red ring, "?" when unknown), road name
  only (no "Limit from OSM" hint).
- **Overspeed**: brightness to max + N screen flashes (default 3, 1–6 in Settings), tolerance
  configurable (default 5 km/h), once per overspeed event (`OverspeedGuard`), brightness restored.
- **Speed cameras only beep while speeding** (`cameraBeepOnlyWhenSpeeding`, default on): camera
  alerts are muted unless the driver is over the limit (`BeeperPolicy.onTick(..., cameraBeepAllowed)`).
- **Test beep buttons**: *Settings → Beeper → Test beep* and a speaker button on every per-alert row.
- **Hazard banner**: full-width coloured banner when a police report or a speed camera is inside the
  proximity rings (type, street, distance).
- **Risk counter** (HUD, *Show risk counter* toggle): nearby radars ×5 (cap 40), police alerts ×12
  (cap 36), police encounters ×6 (cap 18), camera passes ×4 (cap 12), +15 while speeding → 0–100
  with Low / Moderate / High / Very high; route risk: radars ×8, police ×15 per 100 km.
- **HUD cleanup**: top strip shows only SABRE status + Risk (GPS appears only when there is a
  problem); 3 round buttons (recenter, report, settings) and a full-width **Navigate** button.

### Navigation
- **Planner redesign** (`ui/NavigationScreen.kt`): Drive/Walk chips, trip card with FROM / stops /
  TO, Waze-style search-as-you-type (350 ms debounce), **POI search via Overpass** (`nav/PoiSearch.kt`)
  merged with Nominatim, closest results first, **distance shown on every result**, clean addresses
  ("14 Rue Henri Faure" / "89140 Évry", "Bakery · Rue des Treilles · Sergines").
- **Four options** (fastest, shortest, fuel saving, lowest police/radar risk — toggleable), multiple
  stops (up to 2), avoid tolls, full step list with **manoeuvre glyphs** (custom Canvas-drawn turn
  icons for all Valhalla manoeuvre types), selectable route cards.
- **Time estimates calibrated**: Valhalla's `auto` costing estimates ~36 km/h on un-tagged French
  D-roads (16.4 min vs 12/11 min real on Sergines → Évry); driving durations and steps are scaled by
  `RouteMath.DRIVING_TIME_FACTOR = 0.72` (walking untouched). Fuel-saving and lowest-risk options are
  capped at 1.35× the fastest duration so they can no longer offer a 49-minute "saving" on a
  12-minute trip.
- **Navigation HUD**: manoeuvre glyph + distance + instruction, "THEN …" preview, clean
  `11 min · 4.2 km · ETA 14:32` row, Stop; bearing-up camera, off-route reroute after 4 s, arrival
  detection, route drawn with casing + alternatives + destination pin; snap to route while driving.

### Quick reporting
- `ui/ReportScreen.kt` rebuilt Waze-style: **one tap sends** (no confirmation dialog), compact
  "Opposite way" / "Test (dry run)" chips, category filter, every reportable SABRE type as a
  one-tap tile with category icon, live "N sent" badge and snackbar feedback.

## Dataset
- `assets/data/radars-fixes-france.csv` — "Liste des radars fixes en France", Ministère de
  l'Intérieur, Licence Ouverte 2.0, **latest official publication (2025-12-30)**; the data.gouv.fr
  API was re-checked today and has no newer CSV (annual release), 3 309 rows.

## Verification
| Check | Result |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | BUILD SUCCESSFUL — **225 tests, 0 failures** (incl. NightStyleTest 11, NavMathTest 10, RouteMathTest 10, RiskModelTest 15, OverspeedGuardTest 15, SpeedLimitProviderTest 25, SabreFetchReplyTest 6, PoiSearchTest 8, CameraBeepGateTest 4, ValhallaRouterTest 20, GeocodingClientTest 11, SabreHostTest 10, …) |
| `.\gradlew.bat packageDevApk` | `dist/RadarWay-dev-0.4.apk` |
| Device (Motorola, Android 16, ADB) | installed and exercised: SABRE handshake + fetch → **WzSabre · 24 alerts** (was 0 / "Plugin not responding"); speed limit **50 · Rue des Treilles** via OSM API fallback; night style with 2D buildings; proximity rings; snapped cursor arrow; HUD with plugin + risk only; no compass/attribution overlap |
| Screenshots reviewed | map HUD, nav planner, quick report |

## What was dropped, and why (honest note)
- **Live traffic** was prototyped (Waze live-map source, map colour layer, delay maths, reroute,
  GitHub Action to pre-fetch tiles, in-app relay) and then **removed**: the Waze live-map endpoint
  returned 403 from every network I could test, the community repo suggested (JMoore335) is a
  2016 scraping script around an unmaintained `waze-server.jar`, and you asked not to ship a
  feature that doesn't work. No keyless, reliable traffic source is available; Waze-type alerts
  (stopped vehicles, hazards) continue to arrive through WzSabre and feed the map, the risk model
  and the banners. Re-adding traffic later is a `TrafficProvider` + one map layer + delay applied
  to `RouteCandidate.durationSeconds` — all noted in the code history options below.

## Remaining limitations
- Navigation ETA is calibrated free-flow (no live traffic); `0.72` is a single calibration point.
- Not verified: end-to-end navigation on a moving vehicle (device is stationary), report sending to
  Waze via WzSabre (needs a real report — UI was exercised), walking navigation UI.
- Location updates stop in background (no foreground service).
- No offline maps (tiles streamed from OpenFreeMap).
- Radar CSV refresh (`refreshFromNetwork`) exists but has no Settings button.
- SABRE confirm/discard have no UI yet; reports are fire-and-forget.

## Backlog for the next session (from device testing, v0.7)

1. **False "Tolls ≈ 1 €" badge on toll-free routes**: a 39.5 km route around Sergines with no toll
   road still shows `Tolls ≈ 1 €`. `hasTolls = summary.has_toll || tollMeters > 0` (ValhallaRouter:274)
   and the badge shows whenever `hasTolls` is true (NavigationScreen:955). ≈ 1 € means ~10 km of
   manoeuvres came back with `"toll": true` — either Valhalla flags a short toll-booth approach, or the
   flag is spurious. Fix: require a real minimum (`tollMeters ≥ 1000 m`) and/or `summary.has_toll`,
   hide the badge when the estimate is 0 €, and mirror the stricter flag in
   `RouteModels:193` (ETA calibration picks the first toll-free route and is skewed too). Add tests in
   `RouteMathTest`.
2. **POI search coverage**: Photon is thin on POIs ("proxy", "magasin", "épicerie de minuit"…).
   Investigate alternatives: Overpass (when not 502 — retry/mirror list), Pelias, OSM POI name
   search via Nominatim with `amenity`/`shop` filters, or combining the vector-tile POI layer.
3. **Location permission upgrade**: verify on device that "Approximate location only" chip appears
   when only coarse is granted and that granting Precise location makes the cursor move with speed
   and heading (GPS + network now both registered, speed/heading derived from displacement).
4. **Toll price accuracy**: 0.095 €/km estimate; consider per-motorway pricing or hiding the price
   and showing only "Tolls".
5. **ETA calibration**: re-check the 0.72 driving factor on 2–3 reference trips.
6. Verify Here / Not here and one-tap mute against WzSabre live; confirm beeps now play in
   vibrate-only mode.

## Suggested next steps (run 3)
1. Drive-test navigation: camera bearing-up, reroute, ETA calibration with two or three reference
   trips (adjust `DRIVING_TIME_FACTOR` per road class if needed).
2. Foreground service for background operation; notification with next instruction.
3. SABRE: confirm/discard on alert tap, detail sheet, WzSabre live report test.
4. Traffic via a licensed API behind a small user-owned backend if wanted (tile/JSON contract
   already designed).
5. Offline maps (OpenFreeMap offline regions or PMTiles per skin), ABI splits + R8 for a smaller
   release APK, release signing.
