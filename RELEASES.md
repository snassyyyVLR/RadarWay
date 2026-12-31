# RadarWay — releases

RadarWay is the reskinned Android app. It started as the `RadarWay-Reskin` fork of the
pre-redesign base app, which is now kept as `snassyyyVLR/RadarWay-Framework`. Releases are
published here, in `snassyyyVLR/RadarWay`: since 0.17-hotfix-3 the app's update checker and the
POI-index download read `api.github.com/repos/snassyyyVLR/RadarWay/releases` (older builds still
read the fork repository, which keeps a copy of 0.17-hotfix-3 as a bridge). Every release from 0.9
on is listed below.

## 0.26-hotfix-10 — 2026-12-31 (Android Auto crash fix: SearchTemplate loading state with an item list)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-10-arm64-v8a.apk` (16 051 215 B, `88A93988…C33273A0`) · `dist/RadarWay-0.26-hotfix-10-armeabi-v7a.apk` (12 625 603 B, `BDEF8794…8E9658F7`) · `dist/RadarWay-0.26-hotfix-10-x86_64.apk` (16 637 418 B, `8028DA6E…159DC939`) · `dist/RadarWay-0.26-hotfix-10-universal.apk` (52 913 095 B, `91CCA71B…833025DD`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-10-legal-arm64-v8a.apk` (16 702 798 B, `2A3416A8…261CB210`) · `dist/RadarWay-0.26-hotfix-10-legal-armeabi-v7a.apk` (13 277 181 B, `4F39EAEC…67C9DF92`) · `dist/RadarWay-0.26-hotfix-10-legal-x86_64.apk` (17 289 000 B, `B44BB86F…4819A767`) · `dist/RadarWay-0.26-hotfix-10-legal-universal.apk` (53 564 680 B, `2ADF55F0…AB1954F1`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-10.apk` (73 991 183 B, `264DDF30…6D71260D`) · `dist/RadarWay-legal-dev-0.26-hotfix-10.apk` (74 774 965 B, `FFF18B10…6BD30CFE`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-10` · versionCode 53 · minSdk 23 · target/compileSdk 36 |
| Tests | 947 unit tests (82 suites) per edition, 0 failed |

- Crash when looking up a destination: `CarSearchScreen` set `setLoading(true)` together with
  `setItemList(...)`; `SearchTemplate.Builder.build()` throws `IllegalArgumentException("Template
  is in a loading state but a list is set")` on the first keystroke. Fixed: only one of the two
  is set (loading alone while no results yet), with a `MessageTemplate` fallback in
  `onGetTemplate()`.
- `CarFuelScreen` / `CarOptionsScreen` got the same fallback; the fuel screen's "Start" is now
  the first row ("Start navigation / Démarrer la navigation" + destination) instead of a header
  end-action, so navigation can always start even while fuel prices load.
- 5 new regression tests (947 total per edition). Superseded 0.26-hotfix-9 APKs removed from
  `dist/` (still on their GitHub release). Not verified on a head unit.

## 0.26-hotfix-9 — 2026-12-31 (Android Auto polish: turn-board overlap, full map in idle, fuel prices on AA, Options screen)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-9-arm64-v8a.apk` (16 051 220 B, `CE64C503…C426A9F8`) · `dist/RadarWay-0.26-hotfix-9-armeabi-v7a.apk` (12 625 606 B, `4241140B…76302218`) · `dist/RadarWay-0.26-hotfix-9-x86_64.apk` (16 637 422 B, `B147281A…FA580B1D`) · `dist/RadarWay-0.26-hotfix-9-universal.apk` (52 913 112 B, `AA3020F5…5CD6CC0B`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-9-legal-arm64-v8a.apk` (16 702 794 B, `F333ED68…B20E00BE`) · `dist/RadarWay-0.26-hotfix-9-legal-armeabi-v7a.apk` (13 277 180 B, `7A572814…342A6744`) · `dist/RadarWay-0.26-hotfix-9-legal-x86_64.apk` (17 288 993 B, `FBD32190…61A9F321`) · `dist/RadarWay-0.26-hotfix-9-legal-universal.apk` (53 564 679 B, `2607483D…F966B6AB`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-9.apk` (73 991 177 B, `BBD56D73…6FD362D4`) · `dist/RadarWay-legal-dev-0.26-hotfix-9.apk` (74 774 953 B, `B65FF9D8…1CEF86D8`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-9` · versionCode 52 · minSdk 23 · target/compileSdk 36 |
| Tests | 942 unit tests (81 suites) per edition, 0 failed |

- **Turn-board overlap** (then row over the ETA row in the 23:39 photo): vertical rows now come
  from a pure `CarTurnBoardLayout.rows` and the ETA row starts below the then row; unit-tested.
- **Idle map half blank**: the snapshot spec was sized to the host's visible area (smaller in
  idle because of the host's message card); it now always covers the whole surface centred on
  the surface centre. Projection/HUD still anchor on the visible area (multi-view unchanged).
- **Fuel prices on AA**: on-map price plates (logged) + new `CarFuelScreen` before navigation
  starts (cheapest along-route stations + nearest stations, every enabled fuel's price, Start
  in the header, tap a station to start; Back cancels).
- **Options screen**: `CarOptionsScreen` (ListTemplate toggles) from the main strip "Options"
  action — alert sounds, alert voice, guidance voice, vibration, avoid tolls, avoid road
  closures, lowest-risk route (same AppSettings as the phone).
- Main strip back to short titled actions ("Search"/"Stop" + "Options"): the host ignored
  icon-only main-strip actions (hotfix-8 photos showed no host buttons).
- 3 new unit tests (942 total per edition). Superseded 0.26-hotfix-8 APKs removed from
  `dist/` (still on their GitHub release). Not verified on a head unit.

## 0.26-hotfix-8 — 2026-12-30 (Android Auto crash fix: NavigationTemplate requires a main action strip)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-8-arm64-v8a.apk` (16 051 229 B, `4D502E7B…988DAB86`) · `dist/RadarWay-0.26-hotfix-8-armeabi-v7a.apk` (12 625 609 B, `15544685…88BA84B2`) · `dist/RadarWay-0.26-hotfix-8-x86_64.apk` (16 637 424 B, `AC1E73B5…8BC1A996`) · `dist/RadarWay-0.26-hotfix-8-universal.apk` (52 913 110 B, `5120492F…DE0C4D22`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-8-legal-arm64-v8a.apk` (16 702 786 B, `9EAE75F7…634CEEFF`) · `dist/RadarWay-0.26-hotfix-8-legal-armeabi-v7a.apk` (13 277 182 B, `042E2647…44666C35`) · `dist/RadarWay-0.26-hotfix-8-legal-x86_64.apk` (17 288 987 B, `CD056B0B…B5B29257`) · `dist/RadarWay-0.26-hotfix-8-legal-universal.apk` (53 564 671 B, `DE3C31CD…BA6E2155`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-8.apk` (73 974 791 B, `C80995E6…7E88E73D`) · `dist/RadarWay-legal-dev-0.26-hotfix-8.apk` (74 758 576 B, `BFDDB140…053A1FC6`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-8` · versionCode 51 · minSdk 23 · target/compileSdk 36 |
| Tests | 939 unit tests (81 suites) per edition, 0 failed |

- The head unit showed "Navigation unavailable / Stop": 0.26-hotfix-7 removed the main action
  strip from `NavigationTemplate`, whose `build()` requires one (`IllegalStateException("Action
  strip for this template must be set")`), so `onGetTemplate()` fell back to the
  `MessageTemplate`. Restored as an **icon-only** main strip (`CarMapActions.mainStrip`:
  Search, + Stop while navigating), keeping the host's top-right buttons small.
- Map strip back to Pan + Zoom in + Zoom out + Recenter. The ETA moved into the turn board as
  a bottom row ("10 min · 8.6 km · ETA 18:56" / "arrivée"), like the phone's navigation board;
  the separate top-right ETA plate is gone, so the host's top-right strip has nothing of ours
  under it. Signage HUD, drag prefetch, traffic/fuel and multi-view anchoring from
  hotfix-7 are unchanged.
- 2 new unit tests (939 total per edition). Superseded 0.26-hotfix-7 APKs removed from
  `dist/` (still on their GitHub release). Not verified on a head unit.

## 0.26-hotfix-7 — 2026-12-30 (Android Auto: Signage corner HUD, host strips gone, drag prefetch, traffic + fuel, multi-view centring)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-7-arm64-v8a.apk` (16 051 219 B, `0864895D…C5DCF905`) · `dist/RadarWay-0.26-hotfix-7-armeabi-v7a.apk` (12 625 601 B, `C3EA5384…CC58DD7A`) · `dist/RadarWay-0.26-hotfix-7-x86_64.apk` (16 637 413 B, `BE355D01…15DBF15D`) · `dist/RadarWay-0.26-hotfix-7-universal.apk` (52 913 105 B, `FDD5EE2E…855B411F`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-7-legal-arm64-v8a.apk` (16 702 795 B, `E9C6C5F9…28D27390`) · `dist/RadarWay-0.26-hotfix-7-legal-armeabi-v7a.apk` (13 277 176 B, `E85EA316…9769EDB0`) · `dist/RadarWay-0.26-hotfix-7-legal-x86_64.apk` (17 288 989 B, `2720600A…D46A9834`) · `dist/RadarWay-0.26-hotfix-7-legal-universal.apk` (53 564 672 B, `CB738061…1EA9F856`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-7.apk` (73 974 788 B, `8460D480…8D6DA48C`) · `dist/RadarWay-legal-dev-0.26-hotfix-7.apk` (74 758 568 B, `BD3CF060…91362D8A`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-7` · versionCode 50 · minSdk 23 · target/compileSdk 36 |
| Tests | 937 unit tests (81 suites) per edition, 0 failed |

- **Layout**: the titled main action strip ("Stop | Search | Mute" pills over the top-right
  corner) is removed — Search / Recenter / Stop (X) are icon-only map-strip actions. The HUD is
  anchored to the host's **visible area** (true screen corners; the app window in multi-view)
  instead of the stable area, fixing the turn card floating mid-height and the ETA chip tucked
  under the host Search pill. Visible/stable/surface rects are logged on each change.
- **Signage HUD**: phone plate language — ink plates with cream outline + hard offset shadow,
  sign-blue turn board with the "THEN / PUIS" row inside it and the directions-language
  connector, ETA plate (ETA label, clock, distance · duration), level-coloured alert banner
  tile, speed dock with the round European speed-limit sign, ink plate typography (Roboto
  Black), sign palette tokens.
- **Drag lag**: 38 % overscan while the manual camera is active, snapshot prefetch at 30 % of
  the remaining margin, unchanged frames skipped (pose threshold + frame signature), text /
  panel layouts cached, Paths reused, visible-area clip on the blit; per-stage draw timings
  logged when > 14 ms and every 40 frames.
- **Traffic + fuel on the car map**: `DriveEngine.trafficMapSegments` (new additive flow, same
  phone selection, empty while `trafficColoursOnMap` is off) drawn in the phone traffic
  colours under the route; `fuelMapStations` (empty while `fuelPriceOnMap` is off / electric
  car) drawn as "Gazole 1.879" Signage chips, nearest 12.
- **Multi-view**: projection, HUD and snapshot coverage anchor on the visible area's centre so
  the cursor is centred in small split-screen windows.
- 11 new unit tests (937 total per edition). Superseded 0.26-hotfix-6 APKs removed from
  `dist/` (still on their GitHub release). Not verified on a head unit.

## 0.26-hotfix-6 — 2026-12-30 (Android Auto: smooth interpolated on-route cursor, reusable overscan snapshot, coherent HUD)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-6-arm64-v8a.apk` (16 034 836 B, `672CA30F…CEEA7393`) · `dist/RadarWay-0.26-hotfix-6-armeabi-v7a.apk` (12 609 217 B, `05922EF3…02836F7E`) · `dist/RadarWay-0.26-hotfix-6-x86_64.apk` (16 621 028 B, `ECD2326F…DCB990EA`) · `dist/RadarWay-0.26-hotfix-6-universal.apk` (52 896 716 B, `FFBA2632…B4E58E81`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-6-legal-arm64-v8a.apk` (16 686 404 B, `4E83CC1F…7F94383D`) · `dist/RadarWay-0.26-hotfix-6-legal-armeabi-v7a.apk` (13 260 791 B, `8B895FD9…6179363B`) · `dist/RadarWay-0.26-hotfix-6-legal-x86_64.apk` (17 272 596 B, `4FE98CDA…CBF77996`) · `dist/RadarWay-0.26-hotfix-6-legal-universal.apk` (53 548 281 B, `211138F3…C35BE67D`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-6.apk` (73 958 410 B, `E5CA525E…3A1D868C`) · `dist/RadarWay-legal-dev-0.26-hotfix-6.apk` (74 742 186 B, `85D3B9E2…02C0014C`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-6` · versionCode 49 · minSdk 23 · target/compileSdk 36 |
| Tests | 926 unit tests (80 suites) per edition, 0 failed |

- **Android Auto smoothness** (user report: laggy, cursor teleports between fixes, HUD scattered):
  the base map is now one re-used `MapSnapshotter` (style parsed once) rendering an overscan
  snapshot capped at 1600 px, blitted every frame translated/rotated/scaled against the live
  view; a new snapshot is requested only when the view leaves the covered area or bearing/scale
  drift exceeds 7° / ×1.22 — no more full-surface 12 MB bitmap + fresh snapshotter per fix.
- **Cursor interpolation**: 25 fps render loop over a pure `CarCursorAnimator` — on-route arc
  walk at `speed × dt` with the route tangent as heading (smoothed through corners), straight
  dead-reckoning off route, 0.7 s correction decay on new fixes, 3 s extrapolation taper.
- **HUD**: single metrics system (`CarHudLayout`); the "then …" next manoeuvre is a second row
  **inside** the top-left turn card (under the instruction, with its own glyph); ETA chip is a
  two-line clock + distance · duration chip whose width bounds the turn card; alert banner,
  speed dock and attribution strip share one margin/radius/text hierarchy in the host safe area.
- **Frame rebuild**: markers pre-filtered by bounding box and memoised (`CarMarkerCache`) on
  list identity + ≈ 500 m position cell instead of rebuilt on every engine flow emission.
- 23 new unit tests (926 total per edition). Superseded 0.26-hotfix-5 APKs removed from
  `dist/` (still on their GitHub release). Not verified on a head unit.

## 0.26-hotfix-5 — 2026-12-29 (Android Auto crash fix: the map action strip must be icon-only)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-5-arm64-v8a.apk` (16 034 837 B, `EFA3D022…7ACA9996`) · `dist/RadarWay-0.26-hotfix-5-armeabi-v7a.apk` (12 609 221 B, `CDD9371D…A5294FF5`) · `dist/RadarWay-0.26-hotfix-5-x86_64.apk` (16 621 043 B, `43659872…846CA698`) · `dist/RadarWay-0.26-hotfix-5-universal.apk` (52 896 719 B, `FF5575E3…4FD05E3C`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-5-legal-arm64-v8a.apk` (16 686 417 B, `D79CC49E…B484D11B`) · `dist/RadarWay-0.26-hotfix-5-legal-armeabi-v7a.apk` (13 260 802 B, `F0791683…0883BF9F`) · `dist/RadarWay-0.26-hotfix-5-legal-x86_64.apk` (17 272 609 B, `E30F120C…FC67616C`) · `dist/RadarWay-0.26-hotfix-5-legal-universal.apk` (53 548 302 B, `73FAE7C7…B7D790D8`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-5.apk` (73 942 013 B, `DD668649…C1978DEF`) · `dist/RadarWay-legal-dev-0.26-hotfix-5.apk` (74 725 793 B, `6DFD2E24…A5D9403E`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-5` · versionCode 48 · minSdk 23 · target/compileSdk 36 |
| Tests | 903 unit tests (77 suites) per edition, 0 failed |

- **The Android Auto crash of 0.26-hotfix-4**: the head unit showed "RadarWay has encountered
  an unexpected error" because `setMapActionStrip` threw. The Car App Library validates the map
  action strip against `ActionsConstraints.ACTIONS_CONSTRAINTS_MAP` — 4 actions max and
  **no custom titles** (`maxCustomTitles = 0`) — and hotfix-4 gave Zoom in / Zoom out /
  Recenter titles: `IllegalArgumentException("Action list exceeded max number of 0 actions with
  custom titles")` out of `onGetTemplate()` → failure response → host error screen.
- The map strip is now icon-only (`car/CarMapActions`), `setMapActionStrip` is guarded, and
  `onGetTemplate()` falls back to a plain `MessageTemplate` on any failure instead of failing
  the host request. 2 new unit tests (`CarMapActionsTest`).
- Superseded 0.26-hotfix-4 APKs removed from `dist/` (still on their GitHub release).

## 0.26-hotfix-4 — 2026-12-28 (Android Auto: own HUD on the map, viewport radar markers, TTS works again, pan / pinch zoom)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-4-arm64-v8a.apk` (16 034 821 B, `A1B02A18…9CD5DD10`) · `dist/RadarWay-0.26-hotfix-4-armeabi-v7a.apk` (12 609 211 B, `60AFBD38…EBCB1BEE`) · `dist/RadarWay-0.26-hotfix-4-x86_64.apk` (16 621 022 B, `165E63DB…02E6BAD7`) · `dist/RadarWay-0.26-hotfix-4-universal.apk` (52 896 709 B, `D357C9B4…3FD1829C`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-4-legal-arm64-v8a.apk` (16 686 414 B, `81381B7F…442DBD17`) · `dist/RadarWay-0.26-hotfix-4-legal-armeabi-v7a.apk` (13 260 788 B, `DF7CE005…4499F74F`) · `dist/RadarWay-0.26-hotfix-4-legal-x86_64.apk` (17 272 603 B, `3CAF801F…EA7E8EB8`) · `dist/RadarWay-0.26-hotfix-4-legal-universal.apk` (53 548 286 B, `8D60D6CA…0F96A4B1`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-4.apk` (73 942 017 B, `6188BA9A…6654C971`) · `dist/RadarWay-legal-dev-0.26-hotfix-4.apk` (74 725 795 B, `CF4D69CE…936B61FA`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-4` · versionCode 47 · minSdk 23 · target/compileSdk 36 |
| Tests | 901 unit tests (76 suites) per edition, 0 failed |

- **Own HUD on the surface** (the host renders no navigation card/action strip on this head
  unit): top-left turn card (manoeuvre arrow, distance, instruction), top-right ETA pill + "then"
  line, bottom-left proximity alert banner (camera / police / hazard), bottom-right speed-limit
  roundel + speed ("53 km/h", red when over), small attribution line. Laid out in the host's safe
  area and drawn after the snapshot with `withLogo(false)` / `withAttribution(false)` — the
  MapLibre logo and the attribution pill no longer sit on top of the app's text. The host's
  destination travel-estimate card is gone (our ETA pill replaces it).
- **Overlays align with the base map**: the snapshot target is now the screen centre with the
  car 0.12 × height ahead-adjust (was a 12 % vertical shift, ~155 m at 1.8 m/px).
- **Radar / alert markers**: frame horizon 1.5 km → 20 km, renderer culls to the viewport (the
  nearest fixed radar to Évry is 1.8 km away); distinct colours and glyphs, level ring around
  the alerting marker.
- **TTS**: added the Android 11+ `<queries>` entry for `android.intent.action.TTS_SERVICE`
  (TextToSpeech could not bind to the engine → silent); init / language failures are logged; a
  route-start sentence ("Itinéraire : 8,5 kilomètres, 10 minutes.") is spoken when voice
  guidance is on and nothing more urgent is due on the first tick.
- **Gestures**: pan (`onScroll`), pinch zoom (`onScale`, 0.5–20 m/px), tap to recenter
  (`onClick`), map action strip with `Action.PAN` (mandatory for the host to forward gestures)
  + Zoom in / Zoom out / Recenter; manual camera auto-recenters after 150 m of driving.
- Route line recoloured for the night map; destination disc.
- 14 new unit tests (901 total per edition). Superseded 0.26-hotfix-2/3 APKs removed from
  `dist/` (still on their GitHub releases).

## 0.26-hotfix-3 — 2026-12-28 (Android Auto map renders: MapSnapshotter on the main thread · overlays aligned · phone-like speed dock)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-3-arm64-v8a.apk` (16 018 415 B, `69C38451…B3C55B07`) · `-armeabi-v7a.apk` (12 592 803 B, `AE874E6E…188D9C5D`) · `-x86_64.apk` (16 604 614 B, `04194CDA…9C87BF46`) · `-universal.apk` (52 880 302 B, `1F68605E…390ED353`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-3-legal-arm64-v8a.apk` (16 670 003 B, `3DA03D33…607A2DC6`) · `-legal-armeabi-v7a.apk` (13 244 389 B, `6BBE8BDF…3FD1362E`) · `-legal-x86_64.apk` (17 256 206 B, `2C038556…A74B024D`) · `-legal-universal.apk` (53 531 884 B, `E8BB5B77…684A1C5E`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-3.apk` (73 925 613 B, `5DA319B0…7E856EDC`) · `dist/RadarWay-legal-dev-0.26-hotfix-3.apk` (74 709 382 B, `5FEF2197…914D37E8`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-3` · versionCode 46 · minSdk 23 · target/compileSdk 36 |
| Tests | 887 unit tests (75 suites) per edition, 0 failed |

- **Android Auto map was black** because `MapSnapshotter` was constructed/started on the render
  worker: its constructor and `start()` call `ThreadUtils.checkThread` and must be on the main
  thread (MapLibre 13.8.0 bytecode), so it threw and no snapshot was ever produced. The request
  is now posted to the main looper, snapshotter errors are logged, and the bitmap swap still
  redraws the surface.
- **Overlays were misaligned with the snapshot** (raw GPS centre/heading vs the quantised
  snapshot camera: up to ~22 m and 7.5°): both now share the same quantised centre (0.0004°),
  heading (15°) and zoom (0.25 step; `CarProjection.metersPerPixelForZoom`), and the cursor is
  drawn at the projected GPS position. Zoom quantisation also stops small speed changes from
  re-rendering the snapshot every second.
- **Phone-like HUD**: bottom-left shows the speed-limit roundel and the current speed
  (`53 km/h`, red over the limit); cursor back to a readable 0.036 × the smaller surface side
  (the 0.022 of hotfix-2 left a ~29 px arrow on a 1280×720 head unit).
- Android Auto only supports Car App Library templates + a drawn map surface (no arbitrary
  phone UI), so the car screen mirrors the phone map on the surface inside the host template.

## 0.26-hotfix-2 — 2026-12-28 (Android Auto: service label/icon; launcher listing needs the Play installer record)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-2-arm64-v8a.apk` (16 018 418 B, `5603A35D…8E95A492`) · `-armeabi-v7a.apk` (12 592 805 B, `6F90CDCB…CF2AD6B7`) · `-x86_64.apk` (16 604 621 B, `0ACFEBEE…EADCB17C`) · `-universal.apk` (52 880 308 B, `CAC63BCC…11B6DCD4`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-2-legal-arm64-v8a.apk` (16 670 001 B, `3967E38F…3C42CA38`) · `-legal-armeabi-v7a.apk` (13 244 385 B, `7591FE49…CE198E2B`) · `-legal-x86_64.apk` (17 256 199 B, `732D1565…D970B7CA`) · `-legal-universal.apk` (53 531 884 B, `5EB083CF…B1411823`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-2.apk` (73 909 222 B, `13DA6EB0…464990AE`) · `dist/RadarWay-legal-dev-0.26-hotfix-2.apk` (74 692 995 B, `E421D7D1…AF55B1FD`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-2` · versionCode 45 · minSdk 23 · target/compileSdk 36 |
| Tests | 884 unit tests (74 suites) per edition, 0 failed |

- The Android Auto declaration was already complete since 0.18 (exported `CarAppService` with
  `androidx.car.app.CarAppService` + `androidx.car.app.category.NAVIGATION`,
  `res/xml/automotive_app_desc.xml` `<uses name="template"/>` via
  `com.google.android.gms.car.application`, `androidx.car.app.minCarApiLevel = 1`,
  `NAVIGATION_TEMPLATES` + `ACCESS_SURFACE`, `app`/`app-projected` libraries). This build adds
  the explicit `android:label` and `android:icon` on the service element so the host reads the
  launcher label/icon there.
- Android Auto only lists **sideloaded** navigation apps when "Unknown sources" is on in its
  developer settings AND the package is recorded as installed by the Play Store: `adb install -r
  -i com.android.vending <apk>` (or KingInstaller "Google installer"/root on HyperOS /
  Android 15+, or a root `pm install-create -i com.android.vending` session on Android 17),
  then force-stop Android Auto so it rescans. An in-app update resets the installer record.

## 0.26-hotfix-1 — 2026-12-27 (POI search without SQLite R*Tree · smaller Android Auto cursor)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-hotfix-1-arm64-v8a.apk` (16 018 415 B, `E2031BF5…FCD2B2B5`) · `-armeabi-v7a.apk` (12 592 809 B, `F0768412…B449BE0E`) · `-x86_64.apk` (16 604 614 B, `AC71A956…9C7A6E03`) · `-universal.apk` (52 880 303 B, `AFC14E08…0EFB5B5C`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-hotfix-1-legal-arm64-v8a.apk` (16 669 999 B, `36095BA0…25D9E3BC`) · `-legal-armeabi-v7a.apk` (13 244 383 B, `31A3ECBA…0C058AD2`) · `-legal-x86_64.apk` (17 256 188 B, `0E70731D…A399DEE5`) · `-legal-universal.apk` (53 531 882 B, `3AB99B8D…D20D5D5E`) |
| Debug APKs | `dist/RadarWay-dev-0.26-hotfix-1.apk` (73 909 228 B, `83B4790D…30A7A97E`) · `dist/RadarWay-legal-dev-0.26-hotfix-1.apk` (74 692 992 B, `8228502F…C03FC578`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26-hotfix-1` · versionCode 44 · minSdk 23 · target/compileSdk 36 |
| Tests | 884 unit tests (74 suites) per edition, 0 failed |

- **POI search no longer crashes on phones whose SQLite lacks the R*Tree module**
  (`no such module: rtree`): the route-corridor category query (`queryCategoryAlong`, any POI
  search with a route already planned) and `searchByName` still joined `pois_rtree`. New
  R*Tree-free variants with identical columns, result set and bind order —
  `PoiIndexQueries.categoryAlongBboxSql` (category index → `pois`, `route_boxes` matched
  against `pois(lat, lon)`) and `SQL_SEARCH_BY_NAME_BBOX` — are used when the open-time probe
  found no R*Tree. Validated on the real index databases: same ids as the rtree join, ~40–60 ms.
- **`PlaceSearch` treats a failing index call as "no answer"** and still falls back to Photon
  (no raw SQL error in the search field; "Search failed — check your connection" only when
  nothing answers).
- **Android Auto cursor/sizes**: the car surface overlays were scaled by the surface height —
  on a tall/portrait AA surface (phone-screen AA) the cursor, speed sign and texts came out
  giant next to the snapshot's fixed-size labels. `CarSurfaceRenderer` now scales by the
  smaller side of the surface (landscape head units unchanged) and the cursor is slightly
  smaller (0.022 of that unit).

## 0.26 — 2026-12-26 (predictive control-hotspot heatmap, full edition · free-roam snap no longer predicts turns)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.26-arm64-v8a.apk` (16 018 400 B, `AF2276F2…4330C017`) · `-armeabi-v7a.apk` (12 592 784 B, `F90A2D6B…1262341C`) · `-x86_64.apk` (16 604 596 B, `CF743F3E…B60EC21F`) · `-universal.apk` (52 880 286 B, `1D00C5FE…5401C632`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.26-legal-arm64-v8a.apk` (16 669 987 B, `9D1D7576…E512F621`) · `-legal-armeabi-v7a.apk` (13 244 374 B, `0089F6E1…94750EFB`) · `-legal-x86_64.apk` (17 256 178 B, `EDA704BB…2F2904B3`) · `-legal-universal.apk` (53 531 875 B, `55753CD8…D021F84E`) |
| Debug APKs | `dist/RadarWay-dev-0.26.apk` (73 909 223 B, `940FADB3…13DEB9C5`) · `dist/RadarWay-legal-dev-0.26.apk` (74 692 978 B, `16971D22…2994E8C0`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.26` · versionCode 43 · minSdk 23 · target/compileSdk 36 |
| Tests | 880 unit tests (74 suites) per edition, 0 failed |

- **Predictive control-hotspot heatmap — full edition only** (Serein logs nothing, shows nothing,
  zones stay generic):
  - *Local log*: every SABRE police / camera report received is stored on the phone (position,
    report time, kind, road, report id) in a DataStore (`radarway_hotspot_log`); deduplicated,
    newest 4 000 kept, never uploaded.
  - *Clustering*: reports within 120 m form a spot with a 7 × 24 (weekday × hour) histogram and
    the most frequent road name; "frequently controlled" = ≥ 2 reports in the ±1 h window.
  - *Heatmap screen*: own screen (SIREN tile on the map HUD, not in Settings) — reports logged
    and first date, a 7 × 24 density grid of the whole log, then the spots nearest-first (road,
    distance, police/camera counts, week strip, busiest window) and "Clear history".
  - *Route hint*: the route planner shows the first spot on the selected route (≤ 50 m) that is
    frequently controlled at the current weekday × hour — "Often controlled ~7–9 · D 606 · In
    2.4 km along this route".
  - *Time-aware risk*: a frequent hotspot within 250 m of a route adds 12 risk points at
    departure time, so LOWEST_RISK prefers roads not under control now and its re-routing
    excludes the active hotspot positions; empty log = unchanged scoring.
- **Free-roam bogus turn prediction fixed (both editions)**: free-roam snapping picked the
  nearest OSM way regardless of travel direction and replaced the cursor/map heading with that
  road's bearing — at town intersections the crossing street could win (GPS lag/noise) and the
  arrow + bearing-up map swung 90° onto it; a crossing/parallel way could do the same on a
  straight at speed. Snapping now only accepts roads within 45° of the driver's heading and
  free roam keeps the driver's own heading after snapping (the road only supplies one when none
  is known).
- Not implemented (dropped by the user): average-speed assistant, route-card camera counts.

## 0.25-hotfix-1 — 2026-12-26 (purple control zones · opening hours like fuel prices · no walking snap · instant traffic)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.25-hotfix-1-arm64-v8a.apk` (16 002 037 B, `D55961DA…73A4561E`) · `-armeabi-v7a.apk` (12 576 415 B, `CE5A9961…85982B04`) · `-x86_64.apk` (16 588 236 B, `65681B42…F2E4F31F`) · `-universal.apk` (52 863 914 B, `CF742351…E910F636`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.25-hotfix-1-legal-arm64-v8a.apk` (16 653 612 B, `B0F9E76A…74B67652`) · `-legal-armeabi-v7a.apk` (13 228 002 B, `0D9DC52F…6B23EF3B`) · `-legal-x86_64.apk` (17 239 817 B, `2A3474F0…4B5F81DB`) · `-legal-universal.apk` (53 515 502 B, `39E763C3…AEA1A991`) |
| Debug APKs | `dist/RadarWay-dev-0.25-hotfix-1.apk` (73 860 081 B, `62CC6EDD…283ECFA5`) · `dist/RadarWay-legal-dev-0.25-hotfix-1.apk` (74 643 839 B, `89C9692C…298203F5`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.25-hotfix-1` · versionCode 42 · minSdk 23 · target/compileSdk 36 |
| Tests | 863 unit tests (71 suites) per edition, 0 failed |

- **Control zones are purple** (was amber, which read as a road colour): day `#8B3FD9`, night
  `#C084FC`, opacity 0.55 / 0.5, still below the base labels, the route and the markers.
- **Opening hours now show everywhere they exist**: the remote geocoders (Photon / Nominatim)
  never ship `opening_hours`, so 0.25 only showed theirs for category searches answered by the
  offline index. `PoiIndex.openingHoursNear(near, radius)` backfills every search result within
  60 m from the nearest tagged POI in the index, and the chosen destination gets an
  `OpeningHoursCard` on the route planner (same Signage plate as the destination fuel prices,
  new `CLOCK` glyph) for a tagged POI within 80 m.
- **No road snapping at walking pace**: free-mode cursor snapping now requires ≥ 12 km/h; the
  walking-navigation cursor was already unsnapped.
- **Traffic colours load without moving**: the previously downloaded sheet is cached in the app
  cache and parsed/drawn first (no network wait, no GPS update needed); while no sheet is loaded
  yet the loop polls the manifest every 15 s and ticks every 3 s (was 20 s tick / 2 min gate,
  which only re-triggered on a location update). Traffic lines wider and more opaque
  (3.5 / 6 / 8.5 px at z10 / 14 / 17, opacity 0.9 / 0.85).
- Traffic data coverage (server side, unchanged): France-wide on motorways / trunk / primary
  roads (`france-z8`), secondary + tertiary only around Sens / Yonne (`yonne-z10`).

## 0.25 — 2026-12-26 (traffic colours fixed · clean control zones · vehicle speed limits · opening hours · walking mode)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.25-arm64-v8a.apk` (16 002 019 B, `7249A0EE…0D6E6F10`) · `-armeabi-v7a.apk` (12 576 405 B, `E21727E2…86FA0DBE`) · `-x86_64.apk` (16 588 218 B, `FB7AC72E…D3020FFA`) · `-universal.apk` (52 863 909 B, `826572BC…26A98413`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.25-legal-arm64-v8a.apk` (16 653 601 B, `61A8FAD8…7CB3E577`) · `-legal-armeabi-v7a.apk` (13 227 973 B, `6D3C60A6…B4C0B450`) · `-legal-x86_64.apk` (17 239 799 B, `CBC7F1C6…5F660FF1`) · `-legal-universal.apk` (53 515 477 B, `99A57115…32164F8F`) |
| Debug APKs | `dist/RadarWay-dev-0.25.apk` (73 843 679 B, `C9C14B59…B3D98472`) · `dist/RadarWay-legal-dev-0.25.apk` (74 627 448 B, `0563BB89…05178D57`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.25` · versionCode 41 · minSdk 23 · target/compileSdk 36 |
| Tests | 861 unit tests (71 suites) per edition, 0 failed |

- **Traffic colours now actually draw** (both editions). 0.24 built a JSON DOM of the ~29 MB
  TomTom sheet with org.json on the main thread: ~338 MB of objects (measured on the desktop
  JVM) → OOM on the phone, swallowed by the fetch loop, so the layer stayed empty. The sheet is
  now scanned in one pass straight off the gzip stream into flat arrays (~20 MB for 175 539
  segments / 1.08 M points, ~0.4 s on JVM) on `Dispatchers.IO`; `near()` selects the 1 500
  nearest segments within 30 km (~60 ms, also off the main thread). Sheet refresh: manifest
  polled every 2 min, sheet downloaded when `generated_at` changed and at most every 5 min.
  `rw-traffic` sits below the base map labels (above the base roads), widths 3/5/7 px.
- **Control zones (Serein) rebuilt clean.** Generator: walks never retrace (a closed loop ends
  the walk; both sides share the visited-vertex set), straight continuation capped at 300 m
  (was 1 500 m), merge is append-only at the corridor ends (join ≤ 25 m, turn ≤ 40°, advance
  ≥ 30 m, radar ≤ 200 m from the path; duplicates within 60 m absorbed) — no straight jumps,
  no out-and-back spurs. New asset: 2 878 zones (2 825 fixed, 53 section; 3 248 radars, 98.2 %),
  0 repeated vertices (was 1 161), longest gap 1 560 m, radar → polyline max 141 m. Zones now
  follow the real OSM road (median 1.9 km) instead of a nominal 3 km with long extrapolated
  lines. Map band: 5/8/11 px, opacity 0.5/0.45, drawn above the traffic colours and below the
  labels, the route and the markers (was drawn over the route line).
- **Speed limits adapt to the vehicle.** Truck (> 3.5 t): `maxspeed:hgv` when tagged, capped at
  90 km/h motorway, 90 up to 12 t on trunk/dual carriageway (80 above 12 t), 80 other roads,
  50 built-up (R413-8). Bus: `maxspeed:bus` when tagged, capped at 100 km/h motorway/dual
  carriageway up to 10 t (90 above), 90 other roads, 50 built-up (R413-10). Car and van keep
  the posted limit. Settings › Vehicle selection applies on the next lookup.
- **Opening hours** from the POI index (`opening_hours` tag, 300 473 POIs in the full index):
  shown under the address on search results, weekday codes translated in French (Mo→Lu …),
  `24/7` → `24h/24`.
- **Walking mode**: dock shows remaining distance + "On foot" instead of the speedometer and
  speed-limit roundel; no speed-limit lookup, no proximity alerts (no beeps, no voice, no zone
  chime) and no Driver Score while navigating on foot; fixed 17.2 zoom.

## 0.24 — 2026-12-26 (French UI · Serein legal edition: road-section zones, no rings, one chime · traffic colours)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.24-arm64-v8a.apk` (16 002 011 B, `95DF5899…886C9C01`) · `-armeabi-v7a.apk` (12 576 403 B, `8694574D…0C58F1C1`) · `-x86_64.apk` (16 588 211 B, `E1530F3B…82C064AA`) · `-universal.apk` (52 863 896 B, `F2913C11…53B9D864`) |
| Serein (legal) release APKs (signed) | `dist/RadarWay-0.24-legal-arm64-v8a.apk` (16 652 253 B, `92D5D01F…FA31BAC9`) · `-legal-armeabi-v7a.apk` (13 226 638 B, `23999372…03B8BBCF`) · `-legal-x86_64.apk` (17 238 450 B, `DA340960…25DEAAE7`) · `-legal-universal.apk` (53 514 128 B, `A191E1F2…9F2C7D61`) |
| Debug APKs | `dist/RadarWay-dev-0.24.apk` (73 827 287 B, `0D38D257…AB06563B`) · `dist/RadarWay-legal-dev-0.24.apk` (74 610 489 B, `EBAB97C3…85107D7C`) |
| Package | full `com.radarway.app` ("RadarWay") · legal `com.radarway.app.legal` ("Serein") · versionName `0.24` · versionCode 40 · minSdk 23 · target/compileSdk 36 |
| Tests | 846 unit tests (68 suites) per edition, 0 failed |

- **French UI**: Settings › Interface language (System / English / Français; System follows the
  device locale). English/French string pairs at every call site (`UiStrings`/`LocalUiStrings`,
  `UiText` for engine/services/car) across the HUD, Settings, route planner, Report screen,
  onboarding, sheets/dialogs, Android Auto screens, engine messages and notifications.
- **Legal edition is now "Serein"** (app label; no "radar" in any legal-build app-name string).
- **Zones are road sections**: generated from the 3 309 official radars + OSM roads
  (`tools/zones/build_control_zones.py` → 2 672 zones / 2.3 MB `control-zones-fr.json` in the
  legal APK only; 3 248 radars covered, 98.2 %, sections ≈ 3 km fixed / ≈ 10 km average-speed,
  merged along the same road axis, no circle centred on a camera point). SABRE camera reports
  become a straight section along their heading. Drawn as an amber road band; proximity = distance
  to the section (25 m road corridor); radars without a road section have no zone.
- **No proximity rings** in the legal edition (not drawn, switch hidden).
- **One neutral chime at zone entry** in the legal edition: nothing while approaching, one chime
  when entering the section, no repeats/ramp inside, silent until the next zone.
- **Traffic density colours** on the map (both editions, Settings › Map, off by default): shared
  TomTom flow sheet from `https://traffic.snassyyy.eu` (manifest polled every 2 min, 5.7 MB gzip
  sheet fetched only when updated), segments within 30 km of the driver (max 1 500) coloured
  green / orange / red / dark red.

## 0.23 — 2026-12-25 (France-legal edition "RadarWay Legal" alongside the full build)

| | |
|---|---|
| Full release APKs (signed) | `dist/RadarWay-0.23-arm64-v8a.apk` (15 969 253 B, `1E08DE0E…E479CA01`) · `-armeabi-v7a.apk` (12 543 639 B, `DDCC27BB…56A9DD4E`) · `-x86_64.apk` (16 555 457 B, `27BF0545…97065679`) · `-universal.apk` (52 831 144 B, `F5DC58A4…4310B443`) |
| Legal release APKs (signed) | `dist/RadarWay-0.23-legal-arm64-v8a.apk` (15 969 264 B, `9FA7E2CE…710E08B3`) · `-legal-armeabi-v7a.apk` (12 543 651 B, `B9E261C2…B79F172C`) · `-legal-x86_64.apk` (16 555 463 B, `4958505E…ACA7D187`) · `-legal-universal.apk` (52 831 153 B, `ADA8A979…97771638`) |
| Debug APKs | `dist/RadarWay-dev-0.23.apk` (73 778 147 B, `10BB3520…070FCB37`) · `dist/RadarWay-legal-dev-0.23.apk` (73 778 156 B, `BE8B7464…D8C36C7A`) |
| Package | full `com.radarway.app` · legal `com.radarway.app.legal` ("RadarWay Legal") · versionName `0.23` · versionCode 39 · minSdk 23 · target/compileSdk 36 |
| Tests | 851 unit tests (66 suites) per edition, 0 failed |

- **Two editions** (build flavours `full` / `legal`): the full build is unchanged (point radars
  with kind, mobile-camera reports); the legal build turns every camera — official CSV radar or
  camera-category SABRE report — into ONE generic "Zone de contrôle" area (400 m, 2 000 m for
  average-speed sections, overlapping zones merged), with no camera kind, no speed limit and no
  countdown to a camera point.
- Legal edition: proximity measured to the zone boundary (0 inside → RED), calm beep repeat
  inside zones, generic voice cue in every language, MOBILE_CAMERA reports disabled, zones drawn
  as translucent amber areas on the map, risk score without radar points.
- Flavour-aware updater (`pickApk(abis, legal)`): a legal install only accepts `-legal-` assets,
  the full build ignores them.
- 33 new tests (`ControlZonesTest` 22, `ZoneMapMarkersTest` 7, `LegalZoneAlertTest` 3, legal
  `pickApk` test). Not verified on a device yet.

## 0.22 — 2026-12-25 (Vehicle profile: truck & bus routing — dimensions, weight/axle limits, hazmat, bus access)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.22-arm64-v8a.apk` (15 969 261 B, SHA-256 `0BD9449A…C5D44EA7`) · `-armeabi-v7a.apk` (12 543 640 B, `37CD1477…D7E58DA1`) · `-x86_64.apk` (16 555 458 B, `11E8FA8B…93CB2AD8`) · `-universal.apk` (52 831 142 B, `97C78F12…3BB1F31B`) |
| Debug APK | `dist/RadarWay-dev-0.22.apk` (73 778 136 B, SHA-256 `61C3C32E…48A6835B`) |
| Package | `com.radarway.app` · versionName `0.22` · versionCode 38 · minSdk 23 · target/compileSdk 36 |
| Tests | 818 unit tests (63 suites), 0 failed |

- **Settings › Vehicle**: Car / Van / Truck / Bus; presets per type; Van/Truck dimensions (height
  1.5–5.0 m, width 1.6–3.0 m, length 3–25 m, weight 1–60 t, axle load 0.5–16 t, axle count 2–8)
  and a Hazmat switch.
- **Valhalla routing**: car → `auto`; van/truck → `truck` costing with
  `costing_options.truck {height, width, length, weight, axle_load, axle_count, hazmat}`; bus →
  `bus` costing. Avoid-tolls / shortest / use-highways and `date_time` ride in the same block;
  walking stays `pedestrian`. Route screen shows a vehicle chip (`Truck 4.0 m · 19.0 t`).
- Live-checked on the self-hosted Valhalla 3.9.3: a 4.0 m truck detours around the 3.5 m
  Avenue Pierre Mendès France ramp in Paris (0.204 km vs 0.081 km for a 3.2 m truck/car),
  hazmat changes Paris→Sens routing (119.6 vs 127.6 km), truck/bus options accepted by the
  public fallback too. No hosting change needed.

## 0.21-hotfix-2 — 2026-12-24 (hotfix: fuel popup only when relevant; bigger fixed-size map plates)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.21-hotfix-2-arm64-v8a.apk` (15 969 261 B, SHA-256 `569783B9…C99BB387`) · `-armeabi-v7a.apk` (12 543 649 B, `2E604573…33818CFE`) · `-x86_64.apk` (16 555 460 B, `DDA82F07…24726D70`) · `-universal.apk` (52 831 153 B, `549A668C…BC283D2B`) |
| Debug APK | `dist/RadarWay-dev-0.21-hotfix-2.apk` (73 761 787 B, SHA-256 `DEAA4F4E…AE468767`) |
| Package | `com.radarway.app` · versionName `0.21-hotfix-2` · versionCode 37 · minSdk 23 · target/compileSdk 36 |
| Tests | 803 unit tests (62 suites), 0 failed |

- **Destination-station info only for fuel-station destinations**: the route-planner card and
  the popup's destination section require the destination place to look like a fuel station
  (`FuelPrices.looksLikeFuelPlace`) + a feed record within 1.5 km; a non-station destination
  near a station no longer shows that station's prices.
- **Popup only opens when relevant**: fuel-station destination or trip ≥ the long-trip
  threshold; short trips to ordinary destinations start navigation directly. The "Near you"
  section is removed.
- **Map plates readable while driving**: fixed icon size 0.8 (no zoom-dependent resizing —
  opacity fade below zoom 11.5 instead), up to 25 nearest stations shown.
- Supersedes 0.21-hotfix-1 (its APKs were removed from `dist/`; the v0.21-hotfix-1 GitHub release stays up).

## 0.21-hotfix-1 — 2026-12-24 (hotfix: fuel popup in Signage style, flicker, station-accurate prices, app-style map plates)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.21-hotfix-1-arm64-v8a.apk` (15 969 257 B, SHA-256 `4D6518B3…BC6AB6EC`) · `-armeabi-v7a.apk` (12 543 650 B, `B87367B4…91DF46DF`) · `-x86_64.apk` (16 555 456 B, `060F1EA3…E4C9D896`) · `-universal.apk` (52 831 143 B, `1F4EE556…6CC9F2E1`) |
| Debug APK | `dist/RadarWay-dev-0.21-hotfix-1.apk` (73 761 774 B, SHA-256 `9DFCE441…03667334`) |
| Package | `com.radarway.app` · versionName `0.21-hotfix-1` · versionCode 36 · minSdk 23 · target/compileSdk 36 |
| Tests | 803 unit tests (62 suites), 0 failed |

- **Popup** restyled to the app's Signage panels (bottom sheet, `GlassPanel`, uppercase title,
  close button, `RWPrimaryButton`) instead of a stock Material dialog; the fetch no longer
  restarts on every GPS tick (departure captured once) — no more loading flicker.
- **Station cards**: every enabled fuel is listed per station with "—" where it is not sold;
  "Near you" lists the nearest stations (up to 3) instead of the cheapest per fuel; "Along the
  route" lists the cheapest stations ranked by the car's primary fuel (all fuels shown).
- **Destination fuel station** matches within 1.5 km when the destination place looks like a
  fuel station (name/brand keywords, `FuelPrices.looksLikeFuelPlace`), 250 m otherwise.
- **Map price labels** redrawn as Signage plate bitmaps (`MapSymbols.createFuelPriceIcon`,
  `MapMarkers.fuelIconId/fuelIconSpecs`) shown as icon markers; glyph text layer removed.
- Supersedes 0.21 (its APKs were removed from `dist/`; the v0.21 GitHub release stays up).

## 0.21 — 2026-12-24 (Fuel prices: official open-data feed, pre-trip popup, map labels, destination station, My Car)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.21-arm64-v8a.apk` (15 969 258 B, SHA-256 `205E70FC…629818B5`) · `-armeabi-v7a.apk` (12 543 640 B, `5CB4E59A…E13AFE5D`) · `-x86_64.apk` (16 555 453 B, `D09B2756…D97A586F`) · `-universal.apk` (52 831 142 B, `4CCE4666…C91CE010`) |
| Debug APK | `dist/RadarWay-dev-0.21.apk` (73 761 748 B, SHA-256 `E661B195…215D76AA`) |
| Package | `com.radarway.app` · versionName `0.21` · versionCode 35 · minSdk 23 · target/compileSdk 36 |
| Tests | 798 unit tests (61 suites), 0 failed |

- **Fuel prices** (`data/FuelPriceClient.kt`, `core/FuelPrices.kt`): keyless official French feed
  (data.economie.gouv.fr Opendatasoft Explore v2.1, dataset
  `prix-des-carburants-en-france-flux-instantane-v2`) — Gazole, SP95, SP98, E10, E85, GPLc;
  point probes and merged along-route probes (≤ 14, 4 in flight).
- **Pre-start popup** (`ui/FuelPriceUi.kt`): before a driving navigation starts — destination
  fuel station prices (within 250 m), cheapest station per enabled fuel along the route for
  trips ≥ 3 h (configurable 1–12 h), cheapest station per enabled fuel within 10 km of the
  departure. Start stays available offline.
- **Destination fuel station card** on the route planner; **map price labels** (toggle, default
  on) for up to 40 nearby stations, fetched only after 2.5 km of travel and at most every 45 s.
- **Settings › Fuel prices** (fuel type toggles, map switch, long-trip threshold) and
  **Settings › My Car** (Diesel / Petrol SP95, SP98, E10 / E85 / LPG / Hybrid / Electric — the
  primary fuel is listed first in the popup and drives the map label; Electric hides the fuel
  UI).

## 0.20-hotfix-1 — 2026-12-23 (hotfix: Driver Score grade scale — S top tier, no E)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.20-hotfix-1-arm64-v8a.apk` (15 952 883 B, SHA-256 `EB3AD4E2…0EE01D60`) · `-armeabi-v7a.apk` (12 527 268 B, `C0A03BE8…FCA989A2`) · `-x86_64.apk` (16 539 089 B, `47A7227A…CA6B1C7F`) · `-universal.apk` (52 814 772 B, `B46B880E…AF40E10C`) |
| Debug APK | `dist/RadarWay-dev-0.20-hotfix-1.apk` (73 696 248 B, SHA-256 `24FF37EF…169A0DF9`) |
| Package | `com.radarway.app` · versionName `0.20-hotfix-1` · versionCode 34 · minSdk 23 · target/compileSdk 36 |
| Tests | 759 unit tests (58 suites), 0 failed |

- **Grade scale changed** (`core/DriverScore.kt` `DriverScoreGrade.gradeFor`): S ≥ 97, A 90–96,
  B 80–89, C 70–79, D 60–69, F < 60. **E removed** — the American school scale with a for-fun S
  top tier. S gets its own gold colour in the trip-end dialog; the leaderboard average grade uses
  the same bands. Formula, penalty caps, thresholds, averages and storage are unchanged from 0.20.
- Supersedes 0.20 (its APKs were removed from `dist/`; the v0.20 GitHub release stays up).

## 0.20 — 2026-12-23 (Driver Score: opt-in local driver profiles, trip grades, comparison, leaderboard)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.20-arm64-v8a.apk` (15 952 864 B, SHA-256 `35F14024…561AA0A8`) · `-armeabi-v7a.apk` (12 527 253 B, `6EF2E429…95B6C46C`) · `-x86_64.apk` (16 539 069 B, `8325F6E1…227749EF`) · `-universal.apk` (52 814 749 B, `578AFF75…1D4E5C30`) |
| Debug APK | `dist/RadarWay-dev-0.20.apk` (73 696 215 B, SHA-256 `6E608ADF…1DDD723F`) |
| Package | `com.radarway.app` · versionName `0.20` · versionCode 33 · minSdk 23 · target/compileSdk 36 |
| Tests | 759 unit tests (58 suites), 0 failed |

- **Driver Score** (`core/DriverScoreMath.kt`, `core/HarshEventDetector.kt`, `location/DriveMotionSensor.kt`,
  `data/DriverScoreStore.kt`, `data/DriverScoreCodec.kt`): opt-in (off by default), local only.
  Up to 100 minus capped penalties for time-weighted overspeed (above limit + tolerance), harsh
  events per moving hour from the world-frame accelerometer and speed smoothness → letter grade
  (A–F in 0.20; S/A/B/C/D/F from 0.20-hotfix-1). Same formula for every profile.
- **Profiles & trips**: local driver profiles (name + colour, current driver), trip summaries written
  once at trip end to their own DataStore file (no raw GPS trace, no per-fix write); trip starts on
  driving navigation or free driving above 20 km/h, ends on arrival / stop / 3 min stationary /
  service stop / opt-out; trips under 30 s moving and 300 m are dropped.
- **UI**: Settings › Driving Score (switch, profiles, A/B comparison of all-time / this week / this
  month averages), separate leaderboard screen, trip-end dialog with grade and Keep / Wasn't me
  (reassign) / Discard.

## 0.19 — 2026-12-23 (beeps only near the limit; duplicate reports around radars greyed out)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.19-arm64-v8a.apk` (15 903 720 B, SHA-256 `3F5FA2C7…3ABD190D`) · `-armeabi-v7a.apk` (12 478 100 B, `ED7247B9…390674CD`) · `-x86_64.apk` (16 489 910 B, `E48FE48C…D2137496`) · `-universal.apk` (52 765 601 B, `1EB5C4A2…3CA4E922`) |
| Debug APK | `dist/RadarWay-dev-0.19.apk` (73 581 540 B, SHA-256 `3E6BFD08…4CF92E5F`) |
| Package | `com.radarway.app` · versionName `0.19` · versionCode 32 · minSdk 23 · target/compileSdk 36 |
| Tests | 708 unit tests (55 suites), 0 failed |

- **Beeps gated by speed, for radars and police** (`audio/ProximityEngine.kt` `BeeperPolicy.onTick`):
  with "Beep radars & police only near the speed limit" on (the former "Cameras beep only when
  speeding" switch, default on), CAMERA and POLICE alerts only beep when the driver's speed is
  within `overspeedToleranceKmh` (default 5 km/h) of the allowed speed — the alert's own limit
  first (official radar VMA, SABRE `speed_limit`), else the current road's OSM limit. Unknown
  speed or limit never silences the alert; other categories are untouched.
- **Duplicate SABRE reports around official radars are hidden** (`core/AlertShadowing.kt`,
  `SabreAlert.hidden`): a SABRE police or camera report within 150 m of a shown official radar is
  greyed on the map (new `rw_type_<code>_hidden` icons) and excluded from the hazard banner, the
  proximity panel, the beeper, spoken alerts, the risk score and route risk/avoidance. Recomputed
  whenever radars or alerts change.

## 0.18-hotfix-1 — 2026-12-23 (lowest-risk route avoids radars; updater URL migration + startup prompt)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.18-hotfix-1-arm64-v8a.apk` (15 903 733 B, SHA-256 `B38AFDDF…64AD2316`) · `-armeabi-v7a.apk` (12 478 127 B, `EA70E820…ECD5E535`) · `-x86_64.apk` (16 489 931 B, `4EF14E90…C5E34860`) · `-universal.apk` (52 765 621 B, `637421F3…DF3C310E`) |
| Debug APK | `dist/RadarWay-dev-0.18-hotfix-1.apk` (74 191 295 B, SHA-256 `86D54C27…DD27EA8B`) |
| Package | `com.radarway.app` · versionName `0.18-hotfix-1` · versionCode 31 · minSdk 23 · target/compileSdk 36 |
| Tests | 697 unit tests (54 suites), 0 failed |

- **Lowest-risk route really avoids radars**: `nav/RiskRoute.kt` re-routes with the radars / police
  alerts found on the best candidate as `exclude_locations` (up to 3 rounds, 25 points), so a
  radar-free detour becomes a candidate the `LOWEST_RISK` option can pick. `RiskModel.routeHits`
  exposes the hit positions the risk score is computed from.
- **In-app updater fixed**: the settings JSON stores `updateCheckUrl`; builds up to 0.17-hotfix-2
  saved the old `RadarWay-Reskin` URL there (private repo → 404), which won over the new default.
  `SettingsCodec` migrates a stored `/RadarWay-Reskin/` URL back to the main `RadarWay` releases
  list. Releases are published in `snassyyyVLR/RadarWay` only.
- **Startup prompt**: an `AlertDialog` ("Update available — vX", notes, Download / Later) once per
  version per run; the map banner stays.
- Install 0.18-hotfix-1 once by hand — older builds are stuck on the stale stored URL.

## 0.18 — 2026-12-22 (Android Auto port: navigation template, live car map, in-car search)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.18-arm64-v8a.apk` (15 883 959 B, SHA-256 `22E4B4E1…858BFD66`) · `-armeabi-v7a.apk` (12 458 341 B, `1FAEBB62…07149FE0`) · `-x86_64.apk` (16 470 157 B, `CA7215D6…68880FC0`) · `-universal.apk` (52 745 838 B, `9A0B3FCA…E6A69B3C`) |
| Debug APK | `dist/RadarWay-dev-0.18.apk` (73 565 140 B, SHA-256 `93EB2DBB…9B7959F0`) |
| Package | `com.radarway.app` · versionName `0.18` · versionCode 30 · minSdk 23 · target/compileSdk 36 |
| Tests | 685 unit tests (53 suites), 0 failed |

- Android Auto navigation screen (`NavigationTemplate` + `RoutingInfo`/`Trip`/`TravelEstimate`,
  action strip Stop / Search / Mute, `NavigationManager` started/ended/updateTrip/onStopNavigation).
- Car map surface drawn by `Canvas`: MapLibre snapshot of the Signage night style as the base map,
  route polyline, next manoeuvre, alert markers, heading-up cursor and speed-limit sign.
- In-car `SearchTemplate` with the phone's PlaceSearch (offline POI index + Photon), quick
  Home/Work/recents rows, routing via Valhalla + `RouteMath.buildOptions` → `startNavigation`.

## 0.17-hotfix-3 — 2026-12-22 (updater reads the RadarWay releases list, skips `poi-fr-*` data releases)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.17-hotfix-3-arm64-v8a.apk` (15 883 753 B, SHA-256 `FC1112F6…6B5698A4`) · `-armeabi-v7a.apk` (12 458 135 B, `AF0F22BE…CA3B50EF`) · `-x86_64.apk` (16 469 953 B, `AA0D844E…4EAA1CE5`) · `-universal.apk` (52 745 643 B, `60A67FD1…F4F52F6F`) |
| Debug APK | `dist/RadarWay-dev-0.17-hotfix-3.apk` (73 532 395 B, SHA-256 `5FBB11DC…70C5E676`) |
| Package | `com.radarway.app` · versionName `0.17-hotfix-3` · versionCode 29 · minSdk 23 · target/compileSdk 36 |
| Tests | 662 unit tests (51 suites), 0 failed |

- **Hotfix**: `DEFAULT_UPDATE_CHECK_URL` now points at the releases **list**
  (`snassyyyVLR/RadarWay/releases?per_page=30`) — same URL as `PoiIndexReleases.DEFAULT_RELEASES_URL`.
  `UpdateChecker.parse` accepts the GitHub releases array and picks the highest app version
  (tags starting with a digit after `v`; drafts, pre-releases and `poi-fr-*` data releases skipped),
  because `/releases/latest` would return a newer POI-index release and hide the app update.
  Public repo, so no built-in token (`UPDATE_TOKEN` empty); `poi-fr-2026.12` and `v0.17-hotfix-3`
  are published in `RadarWay`, and `v0.17-hotfix-3` is copied to `RadarWay-Reskin` as a bridge for
  installs still pointing there. Supersedes 0.17-hotfix-2 (removed).

## 0.17-hotfix-2 — 2026-12-22 — superseded by 0.17-hotfix-3 (APKs removed)

- First build pointing at `RadarWay` via `/releases/latest` — a newer `poi-fr-*` index release
  would have shadowed the app release, so it was replaced by 0.17-hotfix-3.

## 0.17-hotfix-1 — 2026-12-22 (POI index download: GitHub headers/redirect)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.17-hotfix-1-arm64-v8a.apk` (15 883 777 B, SHA-256 `C92330D8…494501BA`) · `-armeabi-v7a.apk` (12 458 158 B, `5FEAC50D…EBFCEAFB`) · `-x86_64.apk` (16 469 976 B, `1C948DB0…19531774`) · `-universal.apk` (52 745 652 B, `9742007A…54662CE8`) |
| Debug APK | `dist/RadarWay-dev-0.17-hotfix-1.apk` (73 532 401 B, SHA-256 `D949CEB2…88427957`) |
| Package | `com.radarway.app` · versionName `0.17-hotfix-1` · versionCode 27 · minSdk 23 · target/compileSdk 36 |
| Tests | 658 unit tests (51 suites), 0 failed |

- **Hotfix of 0.17**: Settings → About & licences → Download index failed because the release
  lookup sent `Accept: application/octet-stream` to the GitHub releases list (415) and the
  `.sha256` asset was fetched without following GitHub's 302 redirect (JSON metadata instead of
  the file). Releases list now uses `application/vnd.github+json`; assets go through
  `UpdateDownloader.openWithRedirects`. Supersedes the 0.17 APKs (deleted from `dist/`).

## 0.17 — 2026-12-22 (French search refactor: intent router, offline POI index, no live Overpass)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.17-arm64-v8a.apk` (15 883 751 B, SHA-256 `80A605BB…F86821E6`) · `-armeabi-v7a.apk` (12 458 137 B, `D199E59D…0EE590AD`) · `-x86_64.apk` (16 469 955 B, `13B350CE…E740C723`) · `-universal.apk` (52 745 637 B, `FC8E116B…FACAB9CD`) |
| Debug APK | `dist/RadarWay-dev-0.17.apk` (73 532 397 B, SHA-256 `0174A0B9…F8B39603`) |
| Package | `com.radarway.app` · versionName `0.17` · versionCode 26 · minSdk 23 · target/compileSdk 36 |
| Tests | 658 unit tests (51 suites), 0 failed |
| Data | POI index release `poi-fr-2026.12` (Tier A, 908 501 POIs, 80.2 MB gz) |

- **French intent router** (`nav/SearchText.kt`, `nav/FrenchSynonyms.kt`, `nav/IntentRouter.kt`):
  accent/case folding, 41-category FR/EN synonym table mapped to OSM tags, location-hint split
  ("pharmacie près de Sens"), residual name filter ("boulangerie Marie"), guards ("poste de secours").
  `SearchCategories` stays as a delegating view for the legacy call sites.
- **Offline POI index** (`nav/PoiIndex.kt`, `nav/PoiIndexQueries.kt`, `data/SqlitePoiIndex.kt`,
  `data/ManagedPoiIndex.kt`): read-only SQLite (schema v1, R*Tree, `meta` validation), radius +
  along-route corridor category queries, folded name filter, exact distance filter and de-dup in Kotlin.
- **Search flow** (`nav/PlaceSearch.kt`): category query with the index installed is answered
  locally with zero network calls (a location hint costs one Photon lookup and becomes the centre);
  named/address queries keep Photon + Nominatim. **Live Overpass is out of the search path**
  (`OverpassPoiClient` deleted).
- **Index download** (`data/PoiIndexManager.kt`): newest `poi-fr-*` release → `.db.gz` + `.sha256`,
  verify, gunzip, validate, atomic swap. Settings → About & licences → "Offline places index"
  (status, Download/Update/Delete, "Use the offline index" switch `offlinePoiIndexEnabled`).
- **Build tooling** (`tools/search-index/`): `categories.json` (tier 1/2), `schema.sql`,
  `build_poi_index.py` (pyosmium `FileProcessor` + `KeyFilter`), `README.md`.
  France 2026-12-22 extract: all tiers 3 010 558 POIs / 680 MB; shipped Tier A 908 501 POIs / 198.8 MB
  (80.2 MB gzip).

## 0.16-hotfix-1 — 2026-12-22 (Settings → Traffic-aware routing switch)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.16-hotfix-1-arm64-v8a.apk` (15 850 999 B, SHA-256 `DD8020DA…07E3665D`) · `-armeabi-v7a.apk` (12 425 388 B, `3CEBD775…2833DEBC`) · `-x86_64.apk` (16 437 202 B, `715036D7…04EF3A0C`) · `-universal.apk` (52 712 892 B, `8D78D32F…E3AB40F`) |
| Debug APK | `dist/RadarWay-dev-0.16-hotfix-1.apk` (73 466 876 B, SHA-256 `F91BF8B7…84E3AD6F`) |
| Package | `com.radarway.app` · versionName `0.16-hotfix-1` · versionCode 25 · minSdk 23 · target/compileSdk 36 |
| Tests | 615 unit tests (46 suites), 0 failed |

- **Settings → Navigation → "Traffic-aware routing"** (`AppSettings.trafficAwareRouting`, default on,
  JSON key `trafficAwareRouting`): sends the departure time (`date_time`) with every driving route
  request so ETA and route choice follow the time of day (live / predicted traffic when the routing
  tiles carry it); off = plain free-flow estimates. Wired to `ValhallaRouter.trafficAware` through a
  settings collector in DriveEngine; hint text explains the switch. Unit tests for the request
  difference (no `date_time` when off) and the settings round-trip.

## 0.16 — 2026-12-22 (self-hosted Valhalla routing with time-dependent requests, opposite-direction alert filter, learned ETA calibration)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.16-arm64-v8a.apk` (15 850 970 B, SHA-256 `A4DA17E9…9773482CB`) · `-armeabi-v7a.apk` (12 425 365 B, `6696BEBD…0C8612C265`) · `-x86_64.apk` (16 437 183 B, `51F6E2E3…2D4D2FFC50`) · `-universal.apk` (52 712 867 B, `FF739249…5CB1E7CAA`) |
| Debug APK | `dist/RadarWay-dev-0.16.apk` (73 466 853 B, SHA-256 `232EDF23…47B455B443`) |
| Package | `com.radarway.app` · versionName `0.16` · versionCode 24 · minSdk 23 · target/compileSdk 36 |
| Tests | 613 unit tests (46 suites), 0 failed |

- **Self-hosted Valhalla (`nav/ValhallaRouter.kt`)**: the default endpoint is now RadarWay's own Valhalla
  (`https://valhalla.snassyyy.eu/route`, France tiles, Valhalla 3.9.3, hosted on server1 behind nginx +
  Let's Encrypt), with the public `https://valhalla1.openstreetmap.de/route` kept as an automatic
  fallback when the self-hosted endpoint is unreachable. Driving requests carry
  `date_time: {type: 1, value: <now local YYYY-MM-DDTHH:MM>}` so Valhalla runs in time-dependent mode
  (the way traffic speeds / time-dependent restrictions are applied once the tiles carry traffic data —
  today the tile set has no traffic overlay, so it behaves as free-flow). `localDepartNow()` helper +
  unit tests for the request shape, the fallback and the date format.
- **Opposite-direction alert filter (`core/DirectionMath.kt`)**: proximity alerts that clearly belong
  to the other carriageway or lie behind the driver are dropped before the beeps / HUD: an alert's
  declared SABRE heading must be within 90° of our heading when present, otherwise (moving ≥ 5 m/s) the
  bearing from the driver must be within 100° of the heading. No heading (or non-finite coordinates) →
  never filter. Wired into the DriveEngine relevance step (`DirectionMath.filterRelevant`).
- **Learned ETA calibration (`nav/EtaCalibration.kt`)**: on arrival the drive engine records
  `actual elapsed / predicted` (EWMA, α 0.3, ratio accepted only in 0.5..2.0 and trips ≥ 4 min, factor
  clamped 0.8..1.35) and stores it as `AppSettings.etaFactor` / `etaSamples` (JSON keys `etaFactor`,
  `etaSamples`). Every route option is calibrated as `Valhalla time × 0.72 × etaFactor`
  (`RouteMath.calibrate` / `buildOptions(timeFactor = …)` — planner and reroute), so the ETA shown at
  departure, the route cards and the HUD all follow the learned factor.
- Verified: `GET https://valhalla.snassyyy.eu/status` → 200 (`3.9.3-907fb2291`), `POST /route` with
  `date_time` → 200 (Sens area 15.4 km, 1314.7 s); full unit suite green.
- Supersedes 0.15-hotfix-1.

## 0.15-hotfix-1 — 2026-12-22 (alert info card closes itself after a "still there" / "not there" answer)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.15-hotfix-1-arm64-v8a.apk` (15 851 005 B, SHA-256 `F4140CFD…61DC22D3B`) · `-armeabi-v7a.apk` (12 425 387 B, `E164CB06…0626E6F`) · `-x86_64.apk` (16 437 203 B, `C84C26EA…260B5394`) · `-universal.apk` (52 712 887 B, `53428444…2DDAF0B22`) |
| Debug APK | `dist/RadarWay-dev-0.15-hotfix-1.apk` (73 466 872 B, SHA-256 `1DCFD17E…502BD8F583`) |
| Package | `com.radarway.app` · versionName `0.15-hotfix-1` · versionCode 23 · minSdk 23 · target/compileSdk 36 |
| Tests | 576 unit tests (44 suites), 0 failed |

- **One less tap while driving**: answering **STILL THERE** / **NOT HERE** on the alert info card (tapped
  marker or nearby-alerts plate) now closes the card as soon as the SABRE plugin accepts the answer
  (`onHere` / `onNotHere` in `MainActivity.kt` return `Boolean`; the sheet's `onConfirm` / `onNotHere`
  clear `selectedAlertKey` on success). The hazard card's HERE / NOT HERE plates and the mute action are
  unchanged; a refused answer keeps the card open so it can be retried.
- Supersedes 0.15 (the 0.15 APK is still valid, this one only adds the auto-close).

## 0.15 — 2026-12-22 (Signage theme — daylight paper + inverted night plates, paper/ink map style, music banner stays on the map HUD)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.15-arm64-v8a.apk` (15 850 986 B, SHA-256 `4174CF1F…210FCFC6`) · `-armeabi-v7a.apk` (12 425 362 B, `CA3DFA6E…07411F87`) · `-x86_64.apk` (16 437 185 B, `997238EE…2D9B2552`) · `-universal.apk` (52 712 861 B, `D0D5B523…232BCA51`) |
| Debug APK | `dist/RadarWay-dev-0.15.apk` (74 702 390 B, SHA-256 `F8A1E2A7…63A8220DA`) |
| Package | `com.radarway.app` · versionName `0.15` · versionCode 22 · minSdk 23 · target/compileSdk 36 |
| Tests | 576 unit tests (44 suites), 0 failed |

- **Signage theme (UI candidate C)**: the whole UI is road-sign plates — 2 dp ink outline, 3 dp hard ink
  offset shadow (no translucency, no blur), 6–10 dp corners, bold/black weights, uppercase micro-labels,
  sign blue `#1E4FD8` / yellow `#FFD23F` / red `#D93025` / green `#1E8E4E` on paper `#EAE6DC`.
  Night is the **inverted Signage** variant: ink surfaces `#0F1214` / `#171B1F`, cream outline & text
  `#F2ECDD`, blue `#6E9BFF` (Auto / Day / Night / Dynamic keep working; `outline` is the ink colour).
- **Design system** (`ui/Design.kt`): `GlassPanel` is a sign plate (solid surface, 2 dp ink border, hard
  shadow; `color = primary` makes a blue board), `RoundGlyphButton` a square 46 dp tile, `RWChip` an
  uppercase tag, `RWPrimaryButton` a blue plate, `SignShadowBox` for custom plates.
- **Free-drive HUD**: top = status tags + square tile column; bottom = music strip, hazard card,
  nearby-alerts plate and the dock (big speed + speed-limit roundel); the "Where to?" search moved from
  the top into the dock as a sign-blue plate that opens the planner.
- **Navigation HUD**: the guidance card is a sign-blue board — white manoeuvre tile (ink glyph), 34 sp
  distance, instruction, white STOP plate, THEN row, lanes, divider, ETA row; the dock shows the ETA.
- **Hazard card / side chip**: white plate with level-coloured square icon tile, distance, 52 dp "HERE"
  (blue) / "NOT HERE" (outline) plates; the collapsed chip is a rotated (diamond) level-coloured sign
  with 2 dp ink outline and the distance tag.
- **Map** (`map/SignageStyle.kt` new): Signage paper (day) and ink (night) Liberty styles — paper
  `#EAE6DC`, white minor roads with `#C6BFAC` casings, `#FFF4C9` secondary, `#F2A100` motorway, ink
  casings at night, light-halo labels, buildings below roads; `RadarWayMapController` uses it in both
  modes. Route sign blue `#1E4FD8` with white casing by day / `#6E9BFF` at night; turn arrow, cursor
  (disc + ink ring + blue arrow), destination pin, radar badges and alert roundels recoloured
  (`MapSymbols`, `MapMarkers`). 10 new `SignageStyleTest` cases.
- **Screens**: Settings, Plan a route, Quick report, alert info sheet, spoken-directions sheet,
  onboarding and the Now Playing plate are restyled to plates / ink borders / hard shadows; switches are
  44×26 ink-bordered sign switches; section labels are uppercase ink.
- **Music banner layering fix**: the Now Playing banner / handle now live inside the bottom HUD stack
  (map HUD only) and are composed **before** the overlay screens, scrims and sheets, so they no longer
  paint over Settings, Report, Navigate, the alert sheet, the spoken-directions sheet or onboarding.
- **System bars / window**: dark status-bar icons in the daylight Signage theme and light ones at night
  (`WindowInsetsControllerCompat`), launch window background = paper / ink (`values` / `values-night`
  `colors.xml`).
- **Report screen header fix**: the local `SignButton` helper (ReportScreen.kt, same helper copy in
  NavigationScreen.kt) wrapped a `fillMaxSize()` Surface in a wrap-content Box, so inside a Row the
  button grabbed the whole row width: the "← CATEGORIES" plate stretched edge to edge, the group title
  ("POLICE", "CAMERAS", "ACCIDENTS & HAZARDS") was squeezed into a 1-character column at the right edge,
  and the stretched row left a huge blank gap. Now the Box uses `propagateMinConstraints = true` and the
  Surface wraps its label: the plate hugs "← CATEGORIES", the title sits on the right, no gap.
- Status: 576 unit tests green, dev APK + 4 signed release APKs built (offline toolchain). Installed
  0.15 (versionCode 22) on the phone over adb: the Signage night HUD renders — ink map, cream-outlined
  status tags and square tiles, cream cursor disc with blue arrow, red proximity ring, Now Playing plate
  with cover art and square transport tiles, and the dock with the speed-limit roundel and the blue
  "WHERE TO?" plate. The daylight palette and the overlay screens are being checked by the user.

## 0.14-hotfix-1 — 2026-12-21 (album cover in the Now Playing banner, redesigned mini-player)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.14-hotfix-1-arm64-v8a.apk` (15 867 110 B, SHA-256 `D98077C4…01016B39C5`) · `-armeabi-v7a.apk` (`37CBF759…925D6BD2A0`) · `-x86_64.apk` (`E9A99C4B…2A19EDAA`) · `-universal.apk` (`FC9A32B9…9F8D63E8`) |
| Debug APK | `dist/RadarWay-dev-0.14-hotfix-1.apk` (73 384 880 B, SHA-256 `AAF0D80E…96D802A0`) |
| Package | `com.radarway.app` · versionName `0.14-hotfix-1` · versionCode 21 · minSdk 23 · target/compileSdk 36 |
| Tests | 566 unit tests (43 suites), 0 failed |

- **Album cover in the Now Playing banner**: `NowPlaying.art` (Bitmap read in `MediaSessionHub.artworkOf`
  from `METADATA_KEY_ALBUM_ART`, else `METADATA_KEY_ART`, downscaled to ≤ 192 px) is drawn 54 dp,
  rounded 12 dp, on the left of the banner; the music-note glyph stays as the fallback when the
  player gives no artwork.
- **Banner redesign**: title row + collapse chevron, then cover · artist · `elapsed / total`
  ("1:23 / 2:49") with the thin progress bar · compact previous / play-pause / next buttons.
- Verified on the device over adb (YT Music Morphe, "Deathwish — LOCKED YEARS"): the cover art
  renders in the banner next to the live position / duration.

## 0.14 — 2026-12-21 (Now Playing banner with timestamps & controls, hazard banner collapses to a side chip, compact nearby-alerts card)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.14-arm64-v8a.apk` (15 867 090 B, SHA-256 `0BFB8937…AA7768A4`) · `-armeabi-v7a.apk` (`C7FB6291…AA3ECD7`) · `-x86_64.apk` (`6334C75F…0BFE50E9`) · `-universal.apk` (`4102E797…B2A427A`) |
| Debug APK | `dist/RadarWay-dev-0.14.apk` (73 896 784 B, SHA-256 `5B575919…56E4BC03`) |
| Package | `com.radarway.app` · versionName `0.14` · versionCode 20 · minSdk 23 · target/compileSdk 36 |
| Tests | 566 unit tests (43 suites), 0 failed |

- **Now Playing banner (music)**: reads Android's media session, so it works with any player —
  including YT Music Morphe / YouTube Music / Spotify — via a small `MediaListenerService`
  (Notification access) + `media/MediaSessionHub.kt`. When the track changes a banner flashes
  over the map for 5 s: music glyph, title, artist, **position / duration ("0:30 / 2:39") with a
  thin progress bar** (ticks every second while playing), previous / play-pause / next buttons
  (shown when the session advertises them) and a collapse chevron. A small **♪ + up-arrow handle
  above the speed card** re-opens the banner on demand (pinned 8 s). Settings → Music: switch
  "Show the Now Playing banner" (on by default) + "Allow" button that opens Android's Notification
  access page, with granted/required status.
- **Hazard banner no longer camps the top of the screen**: the big `HazardBanner` (Here / Not here
  / Mute) now appears only for ~6 s when the nearest hazard (police / camera) changes while free
  driving, then collapses into a **compact chip on the left edge** (type icon in its proximity
  colour + distance, ×N when grouped); tapping the chip re-opens the banner for a few seconds (also
  during navigation).
- **Nearby alerts card is compact**: one row (nearest alert: icon, label, distance, mute) plus the
  total count above the speed card — no more 3 stacked cards with answer buttons; tapping the
  card opens the full alert info card (with Still there / Not there / Mute).
- Verified on the device over adb with YT Music Morphe: track change banner, timestamps/progress,
  collapse to the handle, reopen on tap; the notification listener was granted via
  `cmd notification allow_listener`.
## 0.13-hotfix-2 — 2026-12-21 (turn arrow drawn along the route geometry)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.13-hotfix-2-arm64-v8a.apk` (15 850 575 B, SHA-256 `DAAF06CF…1EE8389`) · `-armeabi-v7a.apk` (`0769C6AE…AF6F8E1B`) · `-x86_64.apk` (`89A8D94C…4E84AD293`) · `-universal.apk` (`3616B9CB…711745C99`) |
| Debug APK | `dist/RadarWay-dev-0.13-hotfix-2.apk` (73 351 812 B, SHA-256 `A828AE05…7D8CF4`) |
| Package | `com.radarway.app` · versionName `0.13-hotfix-2` · versionCode 19 · minSdk 23 · target/compileSdk 36 |
| Tests | 557 unit tests (42 suites), 0 failed |

- The turn arrow is now **real map geometry built from the route itself** (`map/TurnArrowShape.kt`):
  a polygon whose shaft follows the route's own polyline from ~2.2 route-widths behind the manoeuvre
  vertex, bends with the road at the vertex into the outgoing road, and ends in a triangular head
  (1.7× the road wide, 1.5 route-widths long) pointing along the outgoing road. The map layer
  (`rw-maneuver` white fill + `rw-maneuver-outline` dark outline) sizes it from the route line
  width at the current zoom (`widthDp × metresPerPixel`), so the arrow is exactly as wide as the
  route and always aligned with the road, whatever the map rotation/zoom (the old icon was a fixed
  glyph rotated by the approach heading, which did not match the camera bearing or the real turn).
- `NavHud.maneuverIndex` (step `beginIndex`) added so the map knows the manoeuvre vertex.
- Verified on the phone over adb: navigation started on a 114 km route → the arrow paints the
  incoming route, bends left at the junction and its head points along Rue des Ramonedes, same
  width as the cyan route line.
## 0.13-hotfix-1 — 2026-12-21 (road-wide on-road turn arrows)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.13-hotfix-1-arm64-v8a.apk` (15 850 573 B, SHA-256 `FF24E596…2A45DBD6`) · `-armeabi-v7a.apk` (`743D7C7E…F14E42B`) · `-x86_64.apk` (`643FC1A0…45DD5F5`) · `-universal.apk` (`0AAC4F1E…8FB0198`) |
| Debug APK | `dist/RadarWay-dev-0.13-hotfix-1.apk` (73 335 429 B, SHA-256 `94489235…C10810`) |
| Package | `com.radarway.app` · versionName `0.13-hotfix-1` · versionCode 18 · minSdk 23 · target/compileSdk 36 |
| Tests | 552 unit tests (41 suites), 0 failed |

- The on-road turn arrow is now **as wide as the route line it sits on**: the manoeuvre glyph was
  redrawn on a 96 px canvas as a chunky arrow (30 px stroke, arrowhead 1.25× the stroke, thin
  dark halo) and the map layer now sizes the icon from the route-width expression × screen
  density ÷ stroke width, so the white arrow exactly covers the cyan route line at every zoom
  (centred on the manoeuvre point, rotated to the approach heading). Fixes the thin/tiny arrow.
## 0.13 — 2026-12-21 (spoken-directions sheet, alert info card, road-closure avoidance, POI search, dynamic zoom, on-road fixes)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.13-arm64-v8a.apk` (15 850 566 B, SHA-256 `C0971D18…7ADC9F`) · `-armeabi-v7a.apk` (`52514014…4D575CA0`) · `-x86_64.apk` (`6DFF51ED…13736F`) · `-universal.apk` (`230A671B…68A43151`) |
| Debug APK | `dist/RadarWay-dev-0.13.apk` (73 335 422 B, SHA-256 `AB1296C3…583502`) |
| Package | `com.radarway.app` · versionName `0.13` · versionCode 17 · minSdk 23 · target/compileSdk 36 |
| Tests | 552 unit tests (41 suites), 0 failed |

- **Spoken directions sheet on the map**: new speaker button (right column) opens a bottom sheet
  with Normal / Less chatty / Only alerts / Off and a "Current voice" picker. "Less chatty"
  skips the early ~450 m cue (near ~150 m + at the turn remain); the four modes map onto the
  existing voice switches (`AppSettings.voiceMode` / `withVoiceMode`).
- **Tap an alert on the map** → info card: type + icon, live distance, road, "3 days ago · by
  anonymous", thumbs-up count (SABRE `n_confirmations`), source label, camera speed limit, and
  Still there / Not there / Mute actions (`ui/AlertInfoSheet.kt`, `core/AlertInfoFormat.kt`).
- **Avoid road closures** (Settings → Navigation, on by default, not on the planner): routing
  sends reported road closures / lane closures / roadworks on the path to Valhalla as
  `exclude_locations` and prefers options clear of them; during navigation a closure detected on
  the active route triggers an automatic re-route (announced "rerouting…" / "route recalculated")
  with a 45 s / 300 m retry gate (`nav/ClosureMath.kt`, `AlertType.isRoadClosure`).
- **POI search overhaul**: far larger FR/EN category table (fuel, charging, parking, toilets,
  bakery, supermarket, convenience, pharmacy, hospital, restaurant, hotel, ATM…), Overpass now
  matches `name` OR `brand` OR `operator` with accent-insensitive regexes, keeps name-less POIs
  (brand/operator/label fallback), bigger result pool, Photon gets `osm_tag` filters, ranking
  keeps category POIs (e.g. "gas" finds TotalEnergies station-service).
- **Dynamic zoom**: while navigating the map eases towards the road's class — zoomed in inside
  built-up areas (≤ 50 km/h), wider on 110/130 km/h roads (`map/AutoZoom.kt`).
- **Bigger on-road turn arrows** (1.7× glyph + larger icon size).
- **Theme cohesion + seasons**: dark/light + dynamic palette resolved once from the collected
  driver/settings/weather so the UI and the map can never disagree (the palette used to fall
  back to system dark before the first fix); Dynamic palette adds a season tint
  (`SunMath.season`) on top of phase + weather.
- **On-road fixes**: removed the stationary low-power location downgrade (it cut location when
  stopped at lights, re-inserting into traffic after a turn, or doing gates at the start of a
  route); off-route distance is now measured to road *segments* instead of vertices (endless
  reroutes on sparse-vertex straights / exits); a speed filter rejects single-sample GPS speed
  spikes (no random overspeed flashes while under the limit); the manoeuvre arrow glyphs now
  actually render — Material Symbols path data lives in a 960×960 viewport (`0 -960 960 960`)
  and the old 24×24 builder pushed every arrow out of the viewport, which is why the direction
  banner, THEN row, step list and lane arrows showed no arrow.
## 0.12 — 2026-12-21 (in-app update download, voice alerts at the yellow ring, search retry, on-road turn arrows, Home/Work, battery)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.12-arm64-v8a.apk` (15 834 173 B, SHA-256 `A333AC6D…835E4D9`) · `-armeabi-v7a.apk` (`55DAF461…87A9E95`) · `-x86_64.apk` (`B6F4ED84…1E5155`) · `-universal.apk` (`83E9EDE1…B95D6148`) |
| Debug APK | `dist/RadarWay-dev-0.12.apk` (73 368 744 B, SHA-256 `E45476D4…B0118CC`) |
| Package | `com.radarway.app` · versionName `0.12` · versionCode 16 · minSdk 23 · target/compileSdk 36 |
| Tests | 482 unit tests (36 suites), 0 failed |

- **Updates download and install from inside the app** (users never open GitHub): the update
  banner now says "Tap to download & install vX" and downloads the APK matching the device ABI
  directly from the private release with the built-in token (GitHub asset API,
  `Accept: application/octet-stream`, redirect followed without leaking the token to the storage
  host), with a progress bar; when done the banner (and Settings → About) offers "Install vX" and
  opens the system installer through a FileProvider. `REQUEST_INSTALL_PACKAGES` is declared and
  the "install unknown apps" settings page is opened once when that permission is still missing.
  New: `data/UpdateDownloader.kt`, `update/ApkInstaller.kt`, `res/xml/file_paths.xml`; `UpdateInfo`
  now carries every `.apk` asset (name, API URL, browser URL, size) and `pickApk(abis)`.
- **Spoken camera/police alerts** now fire once per alert, at the YELLOW proximity threshold
  (the "Yellow (m)" distance setting) instead of fixed 800 m / 300 m tiers — one announcement
  with the distance and the section speed limit when known, no reminder.
- **Search reliability**: `PlaceSearch` retries a source once on an empty/failed/timed-out
  answer (sources that returned results are not retried) and reports whether every source
  failed; the planner then shows "Search failed — check your connection" with a **Retry**
  button (same query re-run) instead of "Nothing found". 8 new `PlaceSearchTest` cases.
- **Turn-by-turn directions**: the top banner now always shows the manoeuvre it counts down to
  (instruction + arrow + distance match; the "THEN" row got its own arrow glyph), so the first
  instruction has an arrow too. On the map the upcoming manoeuvre is drawn as a **white turn
  arrow painted on the road**, rotated to the approach heading (`nav/TurnArrowMath.kt`,
  `MapSymbols.createManeuverIcon` now renders a transparent-background arrow with a dark halo,
  layer uses `rotation`), and the marker is read live from the engine (it was captured stale
  before, so the marker barely showed up).
- **Home / Work and recents**: Home and Work can now be set, changed and removed at any time —
  search results carry "save as Home / Work" buttons, the search screen lists Home/Work under
  SAVED PLACES with Change/Remove and the recents under RECENT SEARCHES; recents only appear in
  the search screen, no longer on the main planner page, and Home/Work taps no longer pollute
  recents. Changing a shortcut does not change the trip destination.
- **Battery optimisations**: the 30 Hz cursor/map loop is lifecycle-bound (`STARTED`, so it
  pauses with the screen off and keeps running in PiP), road/route snapping is skipped while
  parked, the alert relevance filter over the whole national radar list is cached and only
  recomputed after 20 m of movement, a 20° turn (free driving) or a change of alerts/route/roads,
  the risk scan only refreshes when the driver moved 25 m or inputs changed, weather is only
  polled on the Dynamic theme, and the on-map manoeuvre marker is de-duplicated before
  re-sending it to the map.
## 0.11 — 2026-12-21 (engine/service ownership, PiP, lanes, alternatives, search, voice alerts, themes, Android Auto)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.11-arm64-v8a.apk` (15 800 827 B, SHA-256 `F08E1D8A68CDCAF22B751E2B77C6264255E6CB04F79F11B18DE1966B080EB1B8`) · `-armeabi-v7a.apk` (`25705019…22C4FBEF`) · `-x86_64.apk` (`4AD63024…BF1CC7`) · `-universal.apk` (`406C11DF…403C7B`) |
| Debug APK | `dist/RadarWay-dev-0.11.apk` (73 220 098 B) |
| Package | `com.radarway.app` · versionName `0.11` · versionCode 15 · minSdk 23 · target/compileSdk 36 |
| Tests | 459 unit tests, 0 failed |

- **Background work moved into an application-scoped `DriveEngine`** (`RadarWayApplication` +
  `drive/DriveEngine.kt`): location, SABRE fetch, speed limits + prefetch, proximity/beeps/risk,
  navigation/reroute/voice, compass, update check and the foreground notification now run outside
  the Activity, so the service keeps everything alive when the Activity is destroyed.
- **Picture-in-picture**: pressing Home while navigating shrinks the map into a PiP window (HUD
  hidden, cursor + engine keep running), `supportsPictureInPicture` + config changes added.
- **Lane guidance**: Valhalla intersections/lanes/signs are parsed (`nav/LaneGuidance.kt`), the
  nav banner shows lane arrows (active lanes highlighted) and the exit sign ("Sortie 12 · Paris");
  a turn-arrow marker is drawn on the map at the next manoeuvre.
- **Alternative routes on the map**: drawn in deep blue, barely visible, under the main route;
  tapping one switches to that option; route cards show the compared ETA ("+5 min" / "similar ETA").
- **Search**: category queries (station service, boulangerie, épicerie, proxy, parking, toilettes…)
  now hit Overpass by tag instead of name, POIs searched along the active route corridor, and
  Home / Work + recent destination chips appear in the planner.
- **Alert UX**: report screen is now 3 category cards → tap a category to expand its types → tap
  a type to send and close the report screen; the hazard banner shows when the alert was last
  confirmed/reported.
- **Spoken alerts (opt-in)**: cameras & police announced early (~800 m, with the speed limit of
  the section when known, again at ~300 m), also outside navigation via a second opt-in; TTS now
  requests transient audio focus (ducks music); "rerouting" / "route recalculated" are spoken.
- **Battery/motion awareness**: after 30 s below 2 km/h the location provider drops to a 5 s /
  balanced-power cadence until speed exceeds 7 km/h; the notification only re-posts on change.
- **Themes**: Automatic now follows the sunset/sunrise at the driver's position (`Core/SunMath`),
  plus a fourth **Dynamic (weather & time)** mode that tints the Material palette from dawn/day/
  dusk/night and Open-Meteo current weather; optional night screen dimming.
- **SABRE dataset**: bumped to the current official data.gouv file (updated 2025-12-30, hash
  checked — already identical to the bundled one); section-control (average speed) cameras now get
  their own alert type + icon.
- **Android Auto / Automotive**: Car App Library integration skeleton (`car/RadarWayCarAppService`,
  `NavigationTemplate` with action strip + surface placeholder, automotive descriptor + manifest).
- Polish: adaptive/status icon kept, `Automotive` uses-feature, manifest for PiP; `SECTION_CONTROL`
  icon in the incident icon set.
## 0.10-hotfix-2 — 2026-12-21 (built-in update token, voice fixes)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.10-hotfix-2-arm64-v8a.apk` (15 671 192 B, SHA-256 `7764C91DBCE8C8CE1219490DA22828B92FEED047A72423DE98E4CFDE23B507EA`) · `dist/RadarWay-0.10-hotfix-2-armeabi-v7a.apk` (`38E55586…B985`) · `dist/RadarWay-0.10-hotfix-2-x86_64.apk` (`E1EEB5FF…DB5A`) · `dist/RadarWay-0.10-hotfix-2-universal.apk` (`BE08F8D0…DB62`) |
| Debug APK | `dist/RadarWay-dev-0.10-hotfix-2.apk` (71 901 772 B) |
| Package | `com.radarway.app` · versionName `0.10-hotfix-2` · versionCode 14 · minSdk 23 · target/compileSdk 36 |
| Tests | 388 unit tests, 0 failed |

- **Built-in update token**: every user's app now finds updates on the private release repository
  without entering anything. The APK embeds a read-only fine-grained GitHub token (Contents:
  read-only on `snassyyyVLR/RadarWay-Reskin` only), injected at build time from the
  `RADARWAY_UPDATE_TOKEN` environment variable (`BuildConfig.UPDATE_TOKEN`, never committed).
  The Settings field is now just an optional override (rotation without a new build). Note: an
  embedded token is extractable from the APK — it grants read-only access to this repository's
  contents only; revoke/rotate it in GitHub settings if abused and rebuild.
- **Voice guidance fixed**: the announcement now targets the *upcoming* manoeuvre (the next step,
  e.g. "Dans 69 mètres, tournez à gauche sur Rue des Ramoneds" at route start) instead of the
  step already being driven, and the next instruction is spoken immediately whenever a step becomes
  active — including "Continuez sur D 976" style straight/continue steps right after a turn — then
  again at 450 m / 150 m / at the turn.
- **Planner**: removed the "Type a destination to plan a route …" hint card.
## 0.10-hotfix-1 — 2026-12-21 (hotfix on 0.10: update check for the private repo)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.10-hotfix-1-arm64-v8a.apk` (15 671 195 B, SHA-256 `61E22D0B3C8535FE923FFBF63196747876C3623948B3614DEC71BB73EF9DCF22`) · `dist/RadarWay-0.10-hotfix-1-armeabi-v7a.apk` (`F3B1EC11…D68B`) · `dist/RadarWay-0.10-hotfix-1-x86_64.apk` (`CB580A23…AD03`) · `dist/RadarWay-0.10-hotfix-1-universal.apk` (`EDAF635D…709D`) |
| Debug APK | `dist/RadarWay-dev-0.10-hotfix-1.apk` (72 132 435 B) |
| Package | `com.radarway.app` · versionName `0.10-hotfix-1` · versionCode 13 · minSdk 23 · target/compileSdk 36 |
| Tests | 388 unit tests, 0 failed |

The update check can now read this **private** repository: a GitHub token entered in
Settings › About & licences › "GitHub token (private repo, optional)" is sent as
`Authorization: Bearer …` on the latest-release request (never logged, stored only on the phone).
Leave it blank for public repos. Create a fine-grained PAT limited to this repository with
read-only "Contents" access (classic `repo` scope also works but is broader).
## 0.10 — 2026-12-21 (feature release: foreground service, POI search, voice guidance, release builds)

| | |
|---|---|
| Release APKs (signed) | `dist/RadarWay-0.10-arm64-v8a.apk` (15 671 182 B) · `dist/RadarWay-0.10-armeabi-v7a.apk` (12 245 570 B) · `dist/RadarWay-0.10-x86_64.apk` (16 257 382 B) · `dist/RadarWay-0.10-universal.apk` (52 533 058 B) |
| SHA-256 | arm64-v8a `2E8FCBF621AB038B37007995F20B6B4F74095D6DC3D403281F823B9D36E9198E` · armeabi-v7a `D598BB2E3B0B1D82C28219F40A4C0333507E6B1D84EE8CE903FCCA2042245284` · x86_64 `96D9AB06B528D3C2348B6FD0F325E47CF611CB6ED1FC493B99A2AC7DDD143D72` · universal `C4BDB98311C98D2E89C26F09DC45FD03FF151E785DC167C8D03D7F34D1501769` |
| Debug APK | `dist/RadarWay-dev-0.10.apk` (71 730 284 B) · `com.radarway.app.dev` · versionName `0.10-dev` |
| Release package | `com.radarway.app` · versionName `0.10` · versionCode 12 · minSdk 23 · targetSdk/compileSdk 36 · signed with the RadarWay release key (CN=RadarWay, cert SHA-256 `c238dab56baecf5cd9f02ed652312330ae102a5c7b1f47b7531710c189ba64ad`) |
| Tests | 386 unit tests, 0 failed (`testDebugUnitTest`) |

Install the APK matching the phone's ABI (almost every recent phone is `arm64-v8a`):

```powershell
adb install -r dist\RadarWay-0.10-arm64-v8a.apk
```

### Changes

- **Foreground service** (`service/DriveService.kt`, `DriveNotification.kt`): location, alerts and
  navigation keep running while the app is in the background; persistent notification shows the
  current instruction (or "watching for alerts") plus speed / speed limit, updates once a second,
  has a **Stop** action (stops location tracking too) and opens the app on tap. New permissions:
  `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`.
- **Keep screen on**: while RadarWay is in front the display stays on (`FLAG_KEEP_SCREEN_ON`),
  toggle in Settings › Map & display.
- **First-run onboarding** (`ui/OnboardingScreen.kt`): explains precise location, notifications
  and battery optimisation with status cards + buttons; shown until "Start driving / Continue".
- **POI search & ranking**: Photon + Nominatim + a new **Overpass POI** source
  (`nav/OverpassPoiClient.kt`) queried concurrently, merged and ranked by `nav/PlaceRanking.kt`
  (exact name ≫ prefix ≫ contains, city/town/village kind bonus, distance penalty, near-duplicate
  merge). Searching "Sens" now puts the city of Sens first. `Place` gained `kind` + `importance`.
- **Voice guidance (TTS, opt-in)** (`nav/VoiceGuidance.kt`, `audio/TtsSpeaker.kt`): announces the
  manoeuvre ≈450 m before, again at 150 m, at the turn and on arrival; picks the highest-quality
  installed voice of the language (neural/network voices preferred; offline wins ties); Settings
  voice picker + "Test voice".
- **Directions language**: new setting (Français, English, Deutsch, Español, Italiano, Português,
  Nederlands, Polski) applied to the Valhalla instructions (`directions_options.language`) and to
  the spoken guidance (voice + phrase templates). The UI stays English for now.
- **Update check** (`data/UpdateChecker.kt`): reads the GitHub "latest release" API (or a simple
  JSON manifest), compares versions (`0.10` > `0.9`, `-hotfix-N` ordering), shows an "Update
  available" banner on the map and a "Check for updates" button in Settings › About.
- **Release engineering**: release signing from the environment (`RADARWAY_KEYSTORE_FILE`,
  `RADARWAY_KEYSTORE_PASSWORD`, `RADARWAY_KEY_ALIAS`, `RADARWAY_KEY_PASSWORD`), R8 code shrinking +
  resource shrinking, per-ABI splits and a `packageReleaseApk` Gradle task. The signed release
  APKs are 12–16 MB per ABI (universal 52 MB) instead of the 71 MB debug APK.
- **UI fixes from feedback**: the trip editor is back to the 0.9 glass card (chevrons, red pin)
  with a full-width "Add a stop" pill; the route option cards are back to the compact 0.8 design
  (kind icon, description, duration right, badges row).
## 0.9-hotfix-1 — 2026-12-21 (hotfix on 0.9)

| | |
|---|---|
| APK | [`dist/RadarWay-dev-0.9-hotfix-1.apk`](dist/RadarWay-dev-0.9-hotfix-1.apk) |
| Size | 71 631 039 bytes |
| SHA-256 | `FCEF9E6E5096FB6797E9EC8857674D18B1F4C386D6107D445097A6CAD1F23DE5` |
| Package | `com.radarway.app.dev` · versionName `0.9-hotfix-1-dev` · versionCode 11 · minSdk 23 · targetSdk/compileSdk 36 |
| Signing | debug-signed |
| Tests | 324 unit tests, 0 failed |

Hotfix: the redesigned trip card in the route planner looked cluttered. Restored the 0.8 trip
card visuals (solid 18 dp surface, 14 dp padding, 10 dp dots, "Change / Edit" text buttons, thin
dividers, "+ Add a stop" / "Use my location" outlined buttons) while keeping the 0.9 interaction:
the whole FROM / STOP / TO row is still tappable and opens the search for that field.
The rest of the planner (route cards, mode pill, auto-routing) is unchanged.
## 0.9 — 2026-12-20 (reskin, first release of this fork)

| | |
|---|---|
| APK | [`dist/RadarWay-dev-0.9.apk`](dist/RadarWay-dev-0.9.apk) |
| Size | 71 614 646 bytes |
| SHA-256 | `FDA6D6A1FD0980464868592CF017E6B32F45E365ED12E1127D98684EB52DA366` |
| Package | `com.radarway.app.dev` · versionName `0.9-dev` · versionCode 10 · minSdk 23 · targetSdk/compileSdk 36 |
| Signing | debug-signed (installable with `adb install -r`) |
| Tests | 324 unit tests, 0 failed (`testDebugUnitTest`) |

Install:

```powershell
adb install -r dist\RadarWay-dev-0.9.apk
```

### Changes

- **Shared design system** (`ui/Design.kt`): glass panels, round glyph buttons, chips, pill
  buttons, trip field rows; all colours from the Material theme so the day and night palettes both
  work.
- **Route planner redesign** (`ui/NavigationScreen.kt`): one trip card with tappable **From**,
  **To** and stop rows (tap a row to search that field — the separate search bar is gone),
  Drive/Walk segmented pill, auto-routing with a 250 ms debounce (with a manual
  Find/Refresh routes button), Google-Maps-style route cards (big duration, "via …", toll/risk
  chips, selected accent border), collapsible steps, full-width pill "Start navigation".
- **Map HUD redesign** (`MainActivity.kt`): floating "Where to?" search pill (replaces the bottom
  Navigate button), Waze-style navigation banner (56 dp manoeuvre badge, big distance, THEN row,
  ETA row, Stop pill), glass status chips (SABRE, risk, permissions) + round recenter/report/
  settings buttons, Google-Maps-like speed cluster with a speed-limit sign, restyled nearby-alerts
  card and police/camera hazard banner.
- **Manoeuvre glyph fix** (`ui/ManeuverGlyph.kt`): Valhalla start types 1–3 show the straight
  arrow instead of the ring glyph that looked like an empty circle in the banner.
- **Settings and Quick report reskinned** (`ui/SettingsScreen.kt`, `ui/ReportScreen.kt`):
  collapsible glass category cards with animated chevrons, chips/steppers, report type tiles;
  all behaviour and callbacks unchanged.

### Notes

- Built from the fork source in a sandbox-writable mirror of this folder; the APK is copied back
  into `dist/`.
- Not device-tested in this release (unit tests + build only).
