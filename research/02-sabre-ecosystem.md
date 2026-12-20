# 02 — SABRE ecosystem: hosts, plugins, protocol and Android constraints

*Research report for RadarWay (Android radar/hazard app for France). Access date for every source: **2026-12-19**. Legal/regulatory questions are out of scope.*

**Reading labels used in this file**

- **[opened]** — I fetched the page/repository/file and read its content.
- **[snippet-only]** — only a search-result snippet was readable (site blocked direct fetch). Treated as a lead, not as evidence.
- **[unopenable]** — source identified but every route failed (login wall, bot wall). Stated as a gap.
- **[maintainer claim]** — statement in a project's own code comment/README; credible but not independently re-tested by me.

---

## 1. Executive summary

1. **SABRE is a broadcast-intent protocol ("Special Activity Broadcast Receiving Engine"), at protocol v1.2.** A *host* app (Highway Radar, JBV1, Vela Maps, any app) exchanges JSON-in-`data`-extra broadcasts with a *proxy/plugin* app whose package name starts with `app.sabre.` ([sabre.app/tech](https://sabre.app/tech)) [opened]. It lets a host support any crowd-source protocol without native support, and — unlike the "hostname" mode — supports submitting reports and voting on them ([Highway Radar Book, SABRE](https://book.highwayradar.com/features/crowdsourced/sabre_plugin.html)) [opened].
2. **The ecosystem is small, US-centric, and mostly closed source.** Known hosts: Highway Radar (`com.highwayradar.app`, closed source, free, camera DB US/Canada only), JBV1 (`com.johnboysoftware.jbv1`, closed source), and Vela Maps (`app.vela`, open source — but **no SABRE code found in its public repository**). Known plugins: **WzSabre** (closed source, distributed only through RDForum, "first SABRE plugin for Highway Radar & JBV1") and **SABRE Plus** (`app.sabre.wzsabre`, MIT, open source, California-only sources), plus any `app.sabre.*` package.
3. **There is no French/European SABRE plugin.** WzSabre relays Waze (worldwide crowd-sourced police/hazards incl. France) and ships a world ExCam camera database (123,146 lines; **12,519 features inside the France bounding box**). SABRE Plus only covers California (CHP, Waze, Caltrans, WFIGS wildfires, chain controls).
4. **A host implementation is technically feasible, but the practical integration is fragile:** the protocol has no authentication or signature, requires a foreground service in the plugin, requires battery-optimization exemptions, declares `POST_NOTIFICATIONS` + exact-alarm permissions, and needs the plugin sideloaded. Highway Radar's discovery behaviour is not documented publicly and several hard-coded quirks exist (it caches the first plugin by package id, keeps using `app.sabre.wzsabre.*` actions, and parses discovery/fetch replies strictly).
5. **Recommendation for RadarWay (see §9):** treat SABRE as an *optional, additive* bridge, not the framework. Build RadarWay's own data layer around ExCam (open, documented, free, 12.5k French camera features already available in the world DB) and its own hazard model; then offer (a) **consumer** role: read ExCam camera DB directly, and optionally implement a SABRE *plugin* (`app.sabre.<name>`) so Highway Radar/JBV1 users can receive RadarWay alerts; and/or (b) **host** role: consume WzSabre alerts through the documented host contract. Do not depend on Waze private-protocol emulation (ToS risk explicitly acknowledged by SABRE Plus's README).

---

## 2. Ecosystem inventory

### 2.1 Hosts (apps that consume SABRE plugins)

| Host | Package | Source status | SABRE support evidence | France availability |
|---|---|---|---|---|
| **Highway Radar** | `com.highwayradar.app` | Closed source (no public repo found) [opened: highwayradar.com, book] | SABRE settings page in the official Book ([book…/sabre_plugin.html](https://book.highwayradar.com/features/crowdsourced/sabre_plugin.html)) [opened]; plugins found "at RDForum"; report button + voice reports; voting within 500 m of an alert | Not verified. Play Store page returned an empty body (blocked) [unopenable at fetch time]. App is US-oriented (camera DB US/Canada only). |
| **JBV1** | `com.johnboysoftware.jbv1` | Closed source ([jbv1app.com](https://jbv1app.com/) homepage lists Play link; no SABRE mention on homepage) [opened] | RDForum: reporting via WzSabre since 2022 ([threads/119700](https://www.rdforum.org/threads/119700/) [snippet-only]); "Option to use a plugin for CSA queries" in JBV1 2026.03.30 ([threads/152138](https://www.rdforum.org/threads/152138/)) [opened via r.jina.ai]; by Sep 2026 a user says CSA API is "forced" through the plugin ([threads/154772](https://www.rdforum.org/threads/154772/)) [opened]; "Other users is not available with the plugin" ([threads/152238](https://www.rdforum.org/threads/152238/)) [opened] | Not verified |
| **Vela Maps** | `app.vela` | Open source ([github.com/PimpinPumpkin/Vela](https://github.com/PimpinPumpkin/Vela), [velamaps.org](https://velamaps.org/)) [opened] | **Gap:** SABRE Plus pins `app.vela` by certificate because Vela publishes its cert fingerprint, and its changelog says "Vela Maps is answered without asking" — but a grep of the `main` and `canary` branches of the public repo found **zero occurrences of "sabre"** (manifest `<queries>` list only Gearhead, GMS, verifier; no SABRE receiver, no dynamic registration). Either the SABRE host lives in a non-public branch/build, or the pinning is anticipatory. | Vela is a GrapheneOS/no-GMS-oriented nav app; availability not a Play Store listing |
| Any SABRE-speaking app | any | — | SABRE Plus (Unreleased, after v1.11.1, 2026-12-18) adds `host_package` / `host_name` handshake fields and a consent prompt ("Allow / Don't allow / Remove", max 5 pending) for unknown hosts [opened: HostAllowlist.java, CHANGELOG.md] | — |

Highway Radar also has an iOS version: RDForum [threads/150917](https://www.rdforum.org/threads/150917) "HighwayRadar for iOS is live on the App Store!" (Jan 2026) [snippet-only]. Whether it carries SABRE is unknown; SABRE is Android-intent-based, so an iOS port would need another transport (not documented).

### 2.2 Plugins / proxies (apps that implement `app.sabre.*`)

| Plugin | Package | Source status | Data sources | Notes |
|---|---|---|---|---|
| **WzSabre** | `app.sabre.wzsabre` (inferred from SABRE Plus comments: HR-fixed action names `app.sabre.wzsabre.*`) | **Closed source.** No repo/source link on [wzsabre.rocks](https://wzsabre.rocks/) [opened]; distribution is the APK at `/download` (6,905,725 B, `application/vnd.android.package-archive`, [download](https://wzsabre.rocks/download)) and an RDForum thread that is login-walled ([threads/104240](https://www.rdforum.org/threads/104240/)) [unopenable]; not on Play Store | Waze (crowd-sourced police + hazards) + world ExCam camera DB "more than 100.000 cameras around the world in ExCam format" ([wzsabre.rocks](https://wzsabre.rocks/)) | "WzSabre is SABRE plugin for loading police and hazards data from popular crowd-sourced networks"; project supports itself with crypto donations only; "first SABRE plugin for Highway Radar & JBV1" ([threads/129796](https://www.rdforum.org/threads/129796/)) [opened] |
| **SABRE Plus** | `app.sabre.wzsabre` (deliberately identical, for HR discovery) | **Open source, MIT** — [github.com/nicglazkov/highway-radar-sabre-plus](https://github.com/nicglazkov/highway-radar-sabre-plus); HEAD `26a1e14` (2026-12-18), latest release v1.11.1 (2026-10-23) [opened via API/raw/README] | CHP statewide XML (every refresh), Waze (every refresh; emulates Waze's private mobile protocol with an anonymous session), Caltrans LCS lane closures (15 min), WFIGS wildfires (5 min), Caltrans chain controls (5 min); reports are echoed to Waze | Protocol v1.2, `minSdk 24`, `compileSdk 35`, Java 11 app code / JDK 17 Gradle. Package name shared with WzSabre ⇒ **only one of the two can be installed** (signature mismatch → "App not installed") |
| Any other | `app.sabre.<name>` | — | — | Spec: package must start with `app.sabre.` |

WzSabre ExCam cameras (details in §8): `https://wzsabre.rocks/cameras` → `{"_link":{"dataUrl":"https://wzsabre.rocks/cameras.download","date":"2026-10-18"}}`; downloads as `world_cameras_2026-10-18.excam` (`application/x-excam`, XZ-compressed JSON-lines).

### 2.3 What is *not* a SABRE host

Nothing on [jbv1app.com](https://jbv1app.com/) homepage mentions SABRE; SABRE there is a community-reported feature toggle. No other host (Waze itself, TomTom, Coyote, Waze-based French apps) was found in primary sources. Search coverage: sabre.app, wzsabre.rocks, highwayradar.com, book.highwayradar.com, RDForum threads (via r.jina.ai), GitHub, velamaps.org, jbv1app.com. No French-language source surfaced.

---

## 3. Protocol v1.2 — wire contract

Source of truth: [https://sabre.app/tech](https://sabre.app/tech) ("SABRE Protocol v1.2") [opened; full text saved during research, 328 lines]. The document has **no date, no changelog, no versioned copy**; v1.1 and v1.2 features are only marked inline ("new in SABRE v1.1", "new in SABRE v1.2"). See §10 for the typo catalogue.

### 3.1 Transport rules

- All messages are **Android broadcast intents**; payload is **JSON in the `data` string extra** (the YAML in the spec is illustrative only).
- **Host → proxy broadcasts must be explicit**: `Intent.setPackage(pkg).setComponent(ComponentName(pkg, pkg + ".MainBroadcastReceiver"))` ("specifying the package name, and `<packageName>.MainBroadcastReceiver` as a receiving class (this is needed to overcome broadcast limitations added in Android O)").
- **Proxy → host broadcasts must not name a target class**; they must be addressed with `Intent.setPackage(hostPackage)` and action = the `response_action` the host gave.
- "All unknown fields in JSON must be ignored by either side" — **not true in practice for Highway Radar 3.2** (see §5.3).

### 3.2 Roles and discovery

- Package name of a proxy must start with `app.sabre.` followed by a plugin name.
- The host lists installed apps, filters `app.sabre.*`, picks one if several exist, and sends `app.sabre.HANDSHAKE` (line 44) — note the doc's own inconsistency at line 49: "The action of intent should look like `app.sabre.<plugin_name>.HANDSHAKE`". WzSabre/SABRE Plus accept **both** `app.sabre.HANDSHAKE` and `app.sabre.<plugin_name>.HANDSHAKE` (SABRE Plus manifest filter lists both; its legacy action names are `app.sabre.wzsabre.REQUEST/.REPORT/.CONFIRM/.DISCARD/.SHUTDOWN`).
- On Android 11+ (API 30), package visibility filtering means a host can only see `app.sabre.*` packages if it declares `<queries><package android:name="app.sabre.…"/>` or a `<queries>` intent filter matching the plugin. SABRE Plus itself declares `<queries>` for `com.highwayradar.app` and `app.vela` ("to see the host apps we may talk to"). **Gap:** the spec does not address Android 11 visibility at all. A host that enumerates plugins needs `<queries>` with an intent filter or an explicit list.

### 3.3 Handshake

Host → proxy, action `app.sabre.HANDSHAKE` (or `app.sabre.<plugin_name>.HANDSHAKE`):

```json
{ "protocol_version": 1, "response_action": "app.sabre.DISCOVERY_RESPONSE" }
```

- `protocol_version` is the **integer major** version only (1 for v1.x); it "must match the major version number in the heading".
- `response_action` is a host-generated action string the proxy must use for its reply. SABRE Plus also accepts a `response_action` *intent extra* as a fallback (defensive: some hosts/extras differ).
- A proxy must not assume discovery is always sent (hosts cache it) and must wake on any incoming broadcast with a recognised action.

Proxy → host, action = `response_action`, explicit `setPackage(host)`:

```json
{
  "id": "app.sabre.wzsabre",
  "name": "SABRE Plus (CHP, Waze, Caltrans)",
  "package_name": "app.sabre.wzsabre",
  "version": "1.11.1",
  "supported_sources": [ { "id": "chp", "name": "CHP Live Feed" }, { "id": "waze", "name": "Waze" } ],
  "request_action": "app.sabre.wzsabre.REQUEST",
  "report_action": "app.sabre.wzsabre.REPORT",
  "confirm_action": "app.sabre.wzsabre.CONFIRM",
  "discard_action": "app.sabre.wzsabre.DISCARD",
  "shutdown_action": "app.sabre.wzsabre.SHUTDOWN",
  "alternative_startup_activity": "app.sabre.wzsabre.AltStartupActivity"
}
```

| Field | Meaning |
|---|---|
| `id` | Stable per-install id (`@proxy_id`); the spec even suggests the Android installation id. Hosts may store per-proxy data keyed on it. SABRE Plus sends its package name. |
| `name` | Display name. |
| `package_name` | Must start with `app.sabre.`. |
| `version` | Display only. |
| `supported_sources[]` | `{id, name}`; `id` must never change, `name` is user-facing. `alert_source` in alerts must equal one of these ids **case-sensitively** ([maintainer claim]: HR may crash with NPE/IOOB on an unknown source id). |
| `request_action` | Action for fetch requests. |
| `report_action` / `confirm_action` / `discard_action` | Actions for submit / confirm / discard. |
| `shutdown_action` | Action for graceful stop. |
| `alternative_startup_activity` | v1.1. Absent ⇒ alternative startup not available. |

### 3.4 Shutdown

- Host sends an **empty broadcast** with `shutdown_action`, explicitly to the proxy receiver. Hosts should do this when the proxy is no longer needed ("so it can immediately shut down the service and, thus, remove the mandatory notification").
- Proxy must not assume shutdown arrives (host may crash) and must **shut itself down after several minutes with no incoming broadcasts**. SABRE Plus uses `IDLE_TIMEOUT_MS = 5 min`, `SHUTDOWN_GRACE_MS = 20 s` (a new session within the grace period cancels the stop), `stopSelfResult(lastStartId)`.

### 3.5 Alternative startup (v1.1, disabled by default)

For firmware that blocks background foreground-service starts even on an explicit intent:

1. Host launches `ComponentName(pkg, alternative_startup_activity)` with extras `callback_app` and `callback_component`.
2. Proxy (now foregrounded) starts its foreground service.
3. Proxy starts the host activity built from `callback_app`/`callback_component` with `FLAG_ACTIVITY_NEW_TASK`.
4. Downside: the proxy UI is briefly displayed. The spec recommends the user enable this manually; HR exposes it as **"User alternative SABRE startup method"** at the bottom of the crowd-sourced alerts preferences ([book](https://book.highwayradar.com/features/crowdsourced/sabre_plugin.html)).
5. Security note from SABRE Plus: the exported activity is a "confused deputy" unless the callback package is checked against the host allowlist (`HostAllowlist.mayCallBack`); its `AltStartupActivity` is `exported="true"`, `excludeFromRecents`, translucent, no `taskAffinity`.

### 3.6 Fetch (poll) request / response

Host → proxy, action `request_action`:

```json
{ "request_id": "uuid", "lat": 48.8566, "lon": 2.3522, "radius_m": 8000.0, "response_action": "app.sabre.FETCH_RESPONSE" }
```

- `request_id` unique string; `lat`, `lon`, `radius_m` are **floats** (metres); `response_action` is where the reply goes.
- Spec typo: the field is shown as `@longidute` in the field list (line 133) — the key is `lon`.
- SABRE Plus additionally tolerates aliases `latitude` / `longitude` / `radius` in requests [maintainer claim].

Proxy → host, action = `response_action`, explicit `setPackage(host)`:

```json
{
  "request_id": "uuid",
  "error_message": null,
  "response": { "n_batches": 1, "batch_id": 0, "alerts": [ { … } ] }
}
```

- `error_message` and `response` are nullable and **exactly one must be set**.
- `n_batches` = total messages for this response; the proxy may split because of "the maximum allowed broadcast message size" (binder transaction limit, roughly 1 MB; plan for well under that — SABRE Plus caps batches at **200 alerts**, "matches the official wzsabre").
- `batch_id` runs `0 … n_batches-1`.
- On failure SABRE Plus sends `{"request_id":…, "error_message":"plugin error: <ExceptionClass>", "response":null}`.
- The response budget in SABRE Plus is 8 s (`RESPONSE_BUDGET_MS = 8_000`); a failing source is dropped from the batch rather than failing the whole fetch.

**Alert object**

| Field | Type | Spec notes |
|---|---|---|
| `alert_source` | string | must be an id from `supported_sources` (case-sensitive) |
| `alert_id` | string | unique, stable across fetches; used for confirm/discard |
| `type` | string | one of the 31 `@alert_type` codes (§4) |
| `lat`, `lon` | float | |
| `heading_deg` | float | degrees clockwise from true north; SABRE Plus sends `-720.0` for "unknown" (HR renders directionless) [maintainer claim] |
| `street_name` | string \| null | |
| `report_ts` | UNIX ts | |
| `confirm_ts` | UNIX ts \| null | last confirmation |
| `n_confirmations` | int | v1.1, may be absent |
| `is_response_accepted` | bool | v1.1, default true; false for own submissions / non-voting sources |
| `speed_limit` | float \| null | v1.1 |

### 3.7 Reporting (fire-and-forget; no reply expected)

Host → proxy, action `report_action`:

```json
{ "lat": 48.85, "lon": 2.35, "heading_deg": 90.0, "altitude_m": 35.0, "type": "POLICE_HIDING",
  "is_opposite": false, "time_delta_s": 12, "test": false }
```

- `altitude_m` float (driver GPS altitude); `is_opposite` bool (event on the opposite carriageway); `time_delta_s` int seconds since the event happened.
- `test` (bool, v1.2): *"specifies if the request should actually be sent, if set to false than the SABRE plugin should produce the same interaction, but not actually send the report."* — **contradictory wording**: read literally, `test=false` would mean "don't send", which would make every real report a no-op. SABRE Plus treats `test=true` as "do not send" (its Unreleased changelog: *"'test': true report no longer reaches Waze"*). Any new implementation must follow the `test=true ⇒ dry-run` interpretation; a host should always send `test:false` for real reports.
- Failure: proxy "may notify the user by showing a toast".

Host → proxy, action `confirm_action` / `discard_action`:

```json
{ "lat": 48.85, "lon": 2.35, "alert_id": "…", "test": false }
```

- `alert_id` must match one received in a fetch response; `lat`/`lon` are the driver's **current** position.
- `discard_action` = "not there". Spec writes `@action_discard_repor` in the definition list (typo).
- SABRE Plus `wazeAlertId()` parses a numeric Waze id out of `"alert-<id>/<uuid>"` or a bare number; mapping of confirm/discard to Waze is best-effort.

### 3.8 `@test` in practice

HR's reporting dialog and voice command submit real reports (`test:false`). The `test` flag exists for host self-tests ("draw the pin but send nothing"). RadarWay should mirror SABRE Plus: a "test mode" report draws a local pin and does not forward.

---

## 4. Alert types — the 31 `@alert_type` codes and how they map

### 4.1 Spec list (verbatim, including typos) and SABRE Plus behaviour

| # | Spec code (`@alert_type`) | Version | SABRE Plus emits? | HR 3.2 renders? [maintainer claim] | RadarWay semantic (proposed) |
|---|---|---|---|---|---|
| 1 | `POLICE_VISIBLE` | v1.0 | yes | yes (POLICE prefix) | Police visible (radar control) |
| 2 | `POLICE_HIDING` | v1.0 | yes (spelling `POLICE_HIDDEN` internally, sent as `POLICE_HIDING` per VALID_TYPES) | yes | Police hiding |
| 3 | `ACCIDENT_MINOR` | v1.0 | yes | yes (ACCIDENT prefix) | Minor accident |
| 4 | `ACCIDENT_MAJOR` | v1.0 | yes | yes | Major accident |
| 5 | `HAZARD_ON_ROAD` | v1.0 | Waze subtype passthrough | **dropped** (not in 6-name list) | Generic hazard on road |
| 6 | `HAZARD_ON_SHOULDER` | v1.0 | Waze subtype passthrough | dropped | Generic hazard on shoulder |
| 7 | `HAZARD_WEATHER` | v1.0 | Waze subtype passthrough | dropped | Generic weather |
| 8 | `HAZARD_ON_ROAD_OBJECT` | v1.0 | yes | **yes (native)** | Object/debris on road |
| 9 | `HAZARD_ON_ROAD_POT_HOLE` | v1.0 | yes | **yes** | Pothole |
| 10 | `HAZARD_ON_ROAD_ROAD_KILL` | v1.0 | yes | **yes** | Roadkill |
| 11 | `HARARD_ON_ROAD_CAR_STOPPED` **(typo)** | v1.0 | corrected `HAZARD_ON_ROAD_CAR_STOPPED` | **yes** (corrected spelling) | Stopped/broken vehicle on road |
| 12 | `HAZARD_ON_SHOULDER_CAR_STOPPED` | v1.0 | yes | **yes** | Stopped vehicle on shoulder |
| 13 | `HAZARD_ON_SHOULDER_ANIMALS` | v1.0 | yes | **yes** | Animals on shoulder |
| 14 | `HAZARD_ON_SHOULDER_MISSING_SIGN` | v1.0 | passthrough | dropped | Missing sign |
| 15 | `HAZARD_WEATHER_FOG` | v1.0 | yes | dropped (becomes generic) | Fog |
| 16 | `HAZARD_WEATHER_HAIL` | v1.0 | yes | dropped | Hail |
| 17 | `HAZARD_WEATHER_HEAVY_RAIN` | v1.0 | passthrough | dropped | Heavy rain |
| 18 | `HAZARD_WEATHER_HEAVY_SNOW` | v1.0 | passthrough | dropped | Heavy snow |
| 19 | `HAZARD_WEATHER_FLOOD` | v1.0 | passthrough | dropped | Flood |
| 20 | `HAZARD_WEATHER_MONSOON` | v1.0 | passthrough | dropped | Monsoon (irrelevant in FR) |
| 21 | `HAZARD_WEATHER_TORNADO` | v1.0 | passthrough | dropped | Tornado (irrelevant) |
| 22 | `HAZARD_WEATHER_HEAT_WAVE` | v1.0 | passthrough | dropped | Heat wave |
| 23 | `HAZARD_WEATHER_HURRICANE` | v1.0 | passthrough | dropped | Hurricane (irrelevant) |
| 24 | `HAZARD_WEATHER_FREEZING_RAIN` | v1.0 | passthrough | dropped | Freezing rain |
| 25 | `HARARD_ON_ROAD_LANE_CLOSED` **(typo)** | v1.0 | corrected `HAZARD_ON_ROAD_LANE_CLOSED` | dropped | Lane closed |
| 26 | `HAZARD_ON_ROAD_OIL` | v1.0 | passthrough | dropped | Oil spill |
| 27 | `HAZARD_ON_ROAD_ICE` | v1.0 | passthrough | dropped | Ice |
| 28 | `HAZRAD_ON_ROAD_CONSTRUCTION` **(typo)** | v1.0 | corrected `HAZARD_ON_ROAD_CONSTRUCTION` | dropped | Roadworks |
| 29 | `FIXED_CAMERA` | v1.1 | no (cameras use ExCam, not SABRE) | prefix not POLICE/HAZARD/ACCIDENT → dropped | Fixed speed camera |
| 30 | `MOBILE_CAMERA` | v1.1 | no | dropped | Mobile camera |
| 31 | `END_OF_TAILBACK` | v1.1 | no | dropped | End of tailback / traffic end |

Notes

- There is **no** unprefixed `HAZARD_WEATHER_RAIN`, `…_SNOW`, `…_WIND`, `…_STORM` in the spec — only the `HEAVY_RAIN`/`HEAVY_SNOW`/`FREEZING_RAIN`/`HAIL`/`FOG` codes. The spec also has no `HAZARD_ON_ROAD_CONGESTION`, `…_DEBRIS`, `…_SLIPPERY` (these are Waze/enum names SABRE Plus uses internally).
- Three codes in the spec contain typographical errors (`HARARD_`, `HAZRAD_`, `HARARD_`). A strict implementation should accept the spec string *and* the corrected spelling on input, and emit the corrected spelling (what wzsabre/HR actually accept).
- **Highway Radar 3.2 acceptance rule** [maintainer claim, verified by SABRE Plus author on live app 2026-09-16]: the type must start with `POLICE`, `HAZARD` or `ACCIDENT`. `POLICE*` is prefix-only (any suffix renders). For `HAZARD*`/`ACCIDENT*` HR does an **exact match** against `{HAZARD_ON_ROAD_OBJECT, HAZARD_ON_ROAD_POT_HOLE, HAZARD_ON_ROAD_CAR_STOPPED, HAZARD_ON_ROAD_ROAD_KILL, HAZARD_ON_SHOULDER_CAR_STOPPED, HAZARD_ON_SHOULDER_ANIMALS}` and **silently drops anything else**. So `ACCIDENT_*` is prefix-only too. SABRE Plus therefore rewrites all other hazards to `HAZARD_ON_ROAD_OBJECT` (generic) or `HAZARD_ON_ROAD_CAR_STOPPED` (for congestion/closures).
- `alert_source` must be one of the plugin's declared `supported_sources` ids; SABRE Plus uses `chp`, `waze`, `lcs`, `fire`, `chains`.
- Waze type vocabulary passed through raw by SABRE Plus: `POLICE`, `POLICE_HIDING`, `POLICE_WITH_MOBILE_CAMERA`, `ACCIDENT`, `JAM`, `JAM_*_TRAFFIC`, `HAZARD_*`, `ROAD_CLOSED*`, `CONSTRUCTION`, `PARKING`, `SOS_*`, `CRASH_PRONE*`, `TURN_CLOSED*`, `NEW_BAD_WEATHER`, `NEW_LANE_CLOSED`, `LANE_CLOSURE_*`, `PERMANENT_HAZARD_*`, etc. (full list in `SabreResponseBuilder.VALID_TYPES`, 100+ strings).

### 4.2 Proposed RadarWay ↔ SABRE mapping (for the French app)

If RadarWay acts as a **SABRE plugin** (serving HR/JBV1 users), emit only codes HR renders; collapse the rest:

| RadarWay internal category | Emit on the wire | Why |
|---|---|---|
| Radar control — visible | `POLICE_VISIBLE` | HR renders |
| Radar control — hidden / mobile control | `POLICE_HIDING` | HR renders (prefix-only) |
| Accident with injury / blocking | `ACCIDENT_MAJOR` | HR renders |
| Accident minor / material | `ACCIDENT_MINOR` | HR renders |
| Broken-down vehicle on carriageway | `HAZARD_ON_ROAD_CAR_STOPPED` | HR-native |
| Broken-down vehicle on hard shoulder | `HAZARD_ON_SHOULDER_CAR_STOPPED` | HR-native |
| Debris / object on road | `HAZARD_ON_ROAD_OBJECT` | HR-native |
| Pothole | `HAZARD_ON_ROAD_POT_HOLE` | HR-native |
| Animal on shoulder | `HAZARD_ON_SHOULDER_ANIMALS` | HR-native |
| Roadkill | `HAZARD_ON_ROAD_ROAD_KILL` | HR-native |
| Any other hazard (works, traffic jam, weather, flood, ice, oil…) | `HAZARD_ON_ROAD_OBJECT` | Only generic pin HR draws (SABRE Plus does this) |
| Fixed / mobile camera (if ever sent) | `FIXED_CAMERA` / `MOBILE_CAMERA` per spec, but **HR drops them** — send cameras via ExCam instead | HR camera DB is ExCam-based |

If RadarWay acts as a **host** (consuming WzSabre alerts), normalise incoming `type` with the inverse table: `POLICE_*` → radar/police; `ACCIDENT_*` → accident; `HAZARD_ON_ROAD_*` → road hazard; `HAZARD_WEATHER_*` → weather; `HAZARD_ON_ROAD_CAR_STOPPED`/`CONGESTION` → traffic; anything unknown → generic hazard. Do not drop unknown strings: SABRE Plus sends Waze vocabulary that the spec never defines.

---

## 5. Host-side contract (what RadarWay would have to implement to consume a plugin)

### 5.1 Discovery

1. Declare `<uses-permission android:name="android.permission.QUERY_ALL_PACKAGES"/>` **or** a `<queries>` block that matches `app.sabre.*` (e.g. `<queries><intent><action android:name="app.sabre.HANDSHAKE"/></intent></queries>` — HR's exact mechanism is not public; SABRE Plus's manifest filter for `app.sabre.HANDSHAKE` makes a query by intent match it, and an explicit `<package>` per known plugin is the fallback). Play-distributed apps should prefer `<queries>` with the handshake action over `QUERY_ALL_PACKAGES` (restricted permission).
2. Enumerate installed packages starting with `app.sabre.`. If several, HR "picks one" — a host should show a chooser; persist the chosen package **and** its `id` (SABRE Plus's `id` = package name).
3. Send handshake explicitly: `Intent("app.sabre.HANDSHAKE").setPackage(pkg).putExtra("data", json)`. Also acceptable: `app.sabre.<plugin_name>.HANDSHAKE`. The doc contradicts itself on this (lines 44 vs 49); WzSabre's receiver listens for both.
4. Wait for a broadcast on the `response_action` you generated (must be unique per host, e.g. `com.radarway.SABRE_DISCOVERY_RESPONSE`), with `setPackage(radarwayPkg)` expected from the plugin. **Verify `intent.getPackage()`/sender** — the protocol has no authentication, so any app may spoof a discovery reply.
5. Cache the discovery response. Re-handshake when the plugin package/version changes or on user request. HR's known quirk: it **caches the first discovered plugin's name/id and keeps firing `app.sabre.wzsabre.REQUEST`** even if another plugin is installed [maintainer claim, CHANGELOG 1.9.2/1.9.3, 1.9.6]. A well-behaved host should use the `request_action` returned by the current plugin rather than hard-coding it, but must tolerate legacy plugins that only answer `app.sabre.wzsabre.*` (SABRE Plus does).

### 5.2 Session lifecycle

1. User enables SABRE in settings (opt-in). Only then start polling.
2. First fetch acts as the "wake-up": the plugin's receiver starts its foreground service (or escalates, §6) and answers.
3. Poll loop: `FETCH_REQUEST` every few seconds while the host is active (HR polls "every few seconds" [maintainer claim]; SABRE Plus's idle timeout is 5 min, so a poll period ≤ 60 s keeps it alive; its own design assumes several seconds).
4. On exit/crash: send empty `SHUTDOWN` broadcast; also send it on `onDestroy`/screen-off if the user configured "stop when app closed".
5. If no reply to N consecutive fetches: mark plugin "not responding" and prompt the user to open the plugin once (Android 15/16 BFSL blocks background FGS starts; §6).
6. Handle `alternative_startup_activity`: expose a user setting "Alternative SABRE startup" (off by default) that, when the plugin fails to answer, launches `ComponentName(pluginPkg, altActivity)` with `callback_app = radarwayPkg`, `callback_component = <host activity class>`; the plugin then starts its FGS and calls back the host activity.

### 5.3 Parsing strictness observed in the field

- HR 3.2 appears to deserialize discovery and fetch responses with **kotlinx.serialization strict mode**: an extra key such as the old `update_url` field breaks discovery ([maintainer claim] SABRE Plus `MainBroadcastReceiver` comment: "HR 3.2 no longer accepts it and parses the discovery response strictly, so an extra key breaks discovery"), and alert objects must be **exactly 9 fields** (`alert_source`, `alert_id`, `type`, `lat`, `lon`, `heading_deg`, `street_name`, `report_ts`, `confirm_ts`) — the three v1.1 fields (`n_confirmations`, `is_response_accepted`, `speed_limit`) cause rejection if present. SABRE Plus strips them.
- `report_ts` is sent as an `Int` epoch-seconds value by SABRE Plus (not String, despite the spec's quoting).
- `heading_deg = -720.0` sentinel for "unknown"; HR filters by direction otherwise.
- HR accepts only the six native hazard names (see §4.1).
- HR uses `app.sabre.wzsabre.REQUEST` etc. as the action names regardless of what discovery returned (legacy wzsabre naming) [maintainer claim].
- Therefore: a host we write should be **lenient** (ignore unknown fields, per spec), but a plugin we write must be **minimal** (exact 9 alert fields, the v1.0 discovery fields only, unless the target host is known to accept more).

### 5.4 Host implementation checklist (RadarWay as host)

- [ ] `<queries>` for `app.sabre.*` (intent `app.sabre.HANDSHAKE` + explicit known packages). No `QUERY_ALL_PACKAGES` unless justified.
- [ ] Settings screen: "SABRE plugin" toggle, plugin chooser with `name` + `version` + `supported_sources`, per-source enable/disable (spec: "the host app may decide (or let user to choose) to leave reports from only some of them").
- [ ] Handshake sender + `response_action` receiver (dynamic `registerReceiver` for a host-specific action, `RECEIVER_NOT_EXPORTED` where possible; the plugin sends an explicit broadcast to `<host package>` so it is delivered to non-exported dynamic receivers).
- [ ] Validate discovery reply: `package_name` starts with `app.sabre.`, `package_name` equals the package we handshook, `id` non-empty, `supported_sources` non-empty, action strings non-empty.
- [ ] Fetch loop with unique `request_id` (UUID), lat/lon/radius_m floats, `response_action`; collect batches until `n_batches` reached or timeout (e.g. 10–15 s per batch); dedupe by `(alert_source, alert_id)`.
- [ ] Alert normaliser: 31 spec codes + corrected spellings + SABRE Plus's Waze vocabulary → RadarWay internal model. Tolerate missing v1.1 fields.
- [ ] Report UI: type picker (map RadarWay categories → SABRE codes), `heading_deg` from GPS bearing, `altitude_m` from GPS, `time_delta_s` (0 for "now"), `is_opposite` toggle; `test:false` always for real reports; show a local "sent" pin (fire-and-forget has no ack).
- [ ] Confirm/discard buttons on remote alerts (only when `is_response_accepted != false`), sending `alert_id` + current driver position.
- [ ] Shutdown on `onDestroy` / service stop; idle-stop the poll loop when the app is backgrounded.
- [ ] "Plugin not responding" UX: link to the plugin app, battery-optimisation exemption instructions (dontkillmyapp.com), "Alternative startup" toggle, explicit "Open plugin once after boot" note (SABRE Plus's BootReceiver starts its service on boot, but stock wzsabre is reported to need a manual open after reboot).
- [ ] No Waze private-protocol emulation in RadarWay itself; rely on the plugin for that.

### 5.5 Plugin implementation checklist (RadarWay as `app.sabre.<name>`)

- [ ] Package name starts with `app.sabre.`; pick a name that does not collide with `app.sabre.wzsabre` (HR's discovery is allowlist-based on `app.sabre.wzsabre` per SABRE Plus README, and HR may not list an unknown package — **this is the single biggest unknown for a new plugin**; SABRE Plus reused the wzsabre package id to be discovered).
- [ ] Exported receiver `app.sabre.<name>.MainBroadcastReceiver` with intent filters for `app.sabre.HANDSHAKE`, `app.sabre.<name>.HANDSHAKE`, and the action names advertised in discovery; `android:exported="true"`.
- [ ] Foreground service `exported="false"`, `foregroundServiceType="specialUse"` + `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" …/>`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`.
- [ ] Starter escalation for Android 12+ BFSL: `startForegroundService()` → exact alarm (`SCHEDULE_EXACT_ALARM` API 31–32, `USE_EXACT_ALARM` 33+) → expedited WorkManager.
- [ ] Battery-optimization exemption request (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) + onboarding screen.
- [ ] Strict outgoing JSON: 9-field alerts, v1.0 discovery (no extra keys), `setPackage(host)` on every reply, `id` stable.
- [ ] Host allowlist (default `com.highwayradar.app`; optional `host_package` consent flow).
- [ ] Idle timeout (5 min), shutdown grace, `onTimeout` override for `dataSync` (not needed with `specialUse`).
- [ ] HTTP client, TLS, caching, rate limits — not part of SABRE; RadarWay's own data fetching.

---

## 6. Android platform constraints (as they hit SABRE in practice)

| Topic | Fact | Source |
|---|---|---|
| Explicit broadcasts to manifest receivers | Required for host→proxy since Android 8 (implicit broadcast restrictions). Spec mandates `<packageName>.MainBroadcastReceiver`. | spec line 16; SABRE Plus manifest |
| Foreground service required | "On newer Android version, requests has to be processed in a foreground service." | spec §Proxy shutdown |
| FGS start from background (Android 12+, API 31+) | `startForegroundService()` from a background `BroadcastReceiver` throws `ForegroundServiceStartNotAllowedException` unless an exemption applies (visible activity, exact alarm, BOOT_COMPLETED, battery-optimisation exemption, SYSTEM_ALERT_WINDOW, …). The SABRE handshake/fetch broadcast is **not** an exemption. | [Android docs: restrictions-bg-start](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) [opened] |
| Exemptions that help | "Your app invokes an exact alarm to complete an action that the user requests"; "The user turns off battery optimizations for your app"; `ACTION_BOOT_COMPLETED` / `ACTION_MY_PACKAGE_REPLACED` | same page, lines 470–504 |
| SABRE Plus escalation chain | API <26 `startService()`; 26–30 `startForegroundService()`; ≥31 try `startForegroundService()`, on denial `AlarmManager.setExactAndAllowWhileIdle(RTC_WAKEUP, now, PendingIntent.getForegroundService(…))` if `canScheduleExactAlarms()`, else expedited `OneTimeWorkRequest` (`OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST`) → `ServiceStartWorker` | [ForegroundServiceStarter.java](https://github.com/nicglazkov/highway-radar-sabre-plus/blob/main/app/src/main/java/app/sabre/wzsabre/ForegroundServiceStarter.java) [opened] |
| Android 15/16 BFSL | SABRE Plus comment: "on Android 15/16 (useNewBfslLogic), BOTH startService() and startForegroundService() from a background BroadcastReceiver are denied ('Background start not allowed … caps=-------')" → HR shows "Crowd-Sourced Alert Problems" / "plugin not responding". The exact-alarm path needs `SCHEDULE_EXACT_ALARM` (auto-granted on ≤32; on 33+ it is denied by default but `USE_EXACT_ALARM` is auto-granted for sideloaded apps) | ForegroundServiceStarter.java comments; manifest |
| FGS type choice | `dataSync` is limited to **6 h per 24 h** for apps targeting Android 15+ (system calls `Service.onTimeout`, then the service is no longer foreground; further starts throw unless user interaction) and cannot be launched from `BOOT_COMPLETED`. `specialUse` has no runtime prerequisites but needs a Play Console justification; free-form subtype property `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE`. SABRE Plus chose `specialUse` with subtype "Relays live CHP, Waze, and Caltrans road alerts to the Highway Radar navigation app for the duration of a drive." | [Android docs: service-types](https://developer.android.com/develop/background-work/services/fgs/service-types) [opened]; [timeout](https://developer.android.com/develop/background-work/services/fgs/timeout) [opened] |
| Android 12+ background FGS return | A service started while the app is in the background cannot later re-enter the background as a foreground service; SABRE Plus stops itself rather than retry | SabreService comments |
| `POST_NOTIFICATIONS` (API 33+) | Runtime permission; without it the FGS notification is silent/absent but the service still runs. SABRE Plus asks on first launch | README |
| Battery optimisation | HR Book: "Both Highway Radar and any SABRE plugins must be whitelisted from any battery optimizations"; Samsung/Huawei reported; dontkillmyapp.com | [book](https://book.highwayradar.com/features/crowdsourced/sabre_plugin.html) |
| Boot | SABRE Plus `BootReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, exported) starts the service via the same escalation chain. Stock wzsabre reportedly needs the user to open it once after reboot | BootReceiver.java; README |
| Payload size | Binder transaction limit (~1 MB shared per process); spec says split into batches. SABRE Plus caps 200 alerts/batch. A 9-field alert is ~200 B ⇒ 200 alerts ≈ 40 KB, comfortable | spec line 173; SabreResponseBuilder.java |
| Package visibility (API 30+) | Hosts need `<queries>`; plugins need `<queries>` for the hosts they reply to (or just `setPackage`, which does not require visibility for sending) | SABRE Plus manifest; Android docs |
| `exported` receivers | Host receivers receiving the reply should be `RECEIVER_NOT_EXPORTED` dynamic receivers (API 33+ flag) or manifest receivers protected by `setPackage` from the plugin | Android docs |
| Android 14+ `BOOT_COMPLETED` FGS types | Certain types (camera, microphone, location, etc.) cannot start from `BOOT_COMPLETED`; `specialUse`/`dataSync` not on that list (but `dataSync` cannot start from boot on 15+) | service-types docs |
| Play policy | `specialUse` requires justification in Play Console; `QUERY_ALL_PACKAGES` is a restricted permission; `USE_EXACT_ALARM` is allowed only for alarm/clock/calendar apps on Play (sideloaded apps get it auto-granted) — SABRE plugins are sideloaded for this reason among others | service-types docs; SABRE Plus manifest comments |

---

## 7. Security model

**The protocol has no authentication, no signing, no permission requirement.** Every message is a plain broadcast with a JSON string extra.

Attack surface and the mitigations actually used by SABRE Plus:

| Risk | Mitigation in SABRE Plus | Source |
|---|---|---|
| Any app can send a handshake/fetch and receive alert data | Replies go only to `com.highwayradar.app` by default; unknown hosts must be approved by the user via a notification ("Allow"/"Don't allow", channel `SabreHostChannel`, id 4100, `MAX_PENDING = 5`, `MAX_NAME = 40`) or via the app's main screen (Other apps section, persisted in SharedPreferences `host_allowlist`) | HostAllowlist.java [opened] |
| Host spoofing | Optional non-standard `host_package` field in handshake/fetch; `packet` validated by regex `[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+`, ≤255; known hosts pinned by package + signing-cert SHA-256 (`app.vela` → `29938b48…0d36`, checked with `hasSigningCertificate` API 28+); denied hosts can be "turned off" | HostAllowlist.java |
| Reply interception by a registered receiver | `Intent.setPackage(target)` on every reply, never a component; reply action is host-specific | SabreResponseBuilder.java, MainBroadcastReceiver.java |
| Confused deputy in `AltStartupActivity` (exported) | Callback package checked against allowlist (`mayCallBack`) before launching | AltStartupActivity.java |
| Source id mismatch crashing host | `alert_source` fixed to declared ids | SabreResponseBuilder.java |
| Data harvesting of alert payload | `setPackage` + no class ⇒ only the host package's manifest receiver / non-exported dynamic receiver gets it | comments in SabreResponseBuilder |
| Malformed JSON / wrong types | `ReportRequest.fromJson` accepts `latitude`/`longitude` aliases; `numberExtra` accepts `Number` (adb `--ef` floats); defaults for optional fields; `type` required | ReportRequest.java, ConfirmDiscardRequest.java |

What is **not** protected: a malicious app that can send a broadcast can still ask for a handshake from the plugin and — if the user taps "Allow" on the notification — receive data; the approval prompt shows the package name. QR/scanning of host certs is ad hoc, not protocol-level. For RadarWay: if we ever act as host, treat every incoming alert as untrusted data (no code loading, no file paths, numeric bounds on lat/lon/radius/heading); if we act as plugin, mirror SABRE Plus's defaults.

---

## 8. ExCam — the open camera path (and what WzSabre ships)

**ExCam ("Extensible Cameras Format")** is Highway Radar's open, free, backward-compatible camera database format: XZ(LZMA)-compressed JSON-lines, UTF-8, one feature per line after a `_meta` header line ([highwayradar.com/excam](https://highwayradar.com/excam)) [opened].

- Line 1: `{"_meta":{"name":…,"date":"YYYY-MM-DD","revision":<optional>}}`.
- Feature: `lat`, `lon`, `flg` (required int bitmask), optional `dir` (list of degrees clockwise from true north; null/absent = unknown), `spd` (km/h; null = unknown), `str` (street name). Unknown fields must be ignored.
- `flg` bits: 0 speed camera, 1 red-light, 2 avg-speed start, 3 avg-speed end, 4 lane/violation-type (e.g. bus lane, see below), 5 bus lane, 6 dummy, 7 distance, 8 overtaking, 9 pedestrian crossing, 10 height, 11 weight, 12 entrance, 13 ANPR.
  *(Bits as documented by HR; the wzsabre DB in France shows combinations such as `flg=4096` for entrance, `flg=32` for bus lane, `flg=256` for overtaking, `flg=2048` for weight — consistent with bit positions 12, 5, 8, 11.)*
- Online variant: `{"_link":{"date":…,"revision":…,"dataUrl":…}}` for auto-updating sources.

**WzSabre's world DB snapshot 2026-10-18** (`https://wzsabre.rocks/cameras.download`, XZ 1.8 MB → 11,232,604 bytes, 123,146 lines, 123,145 features, meta `{"name":"World cameras by @schuster","date":"2026-10-18"}`, no `revision`):

| Metric | World | France bbox (41.3–51.1 N, −5.2–9.6 E) |
|---|---|---|
| Features | 123,145 | **12,519 (~10%)** |
| `speed` (bit 0) | 105,527 | 8,568 |
| `red light` (bit 1) | 23,910 | 1,619 |
| avg-speed start (bit 2) | 7,355 | 1,253 |
| avg-speed end (bit 3) | 7,360 | 1,254 |
| `speed+red light` (3) | — | 795 |
| `speed+avg start+avg end` (13) | — | 1,099 |
| `bus lane` (bit 5) | 987 | 50 |
| `overtaking` (bit 8) | 25 | 7 |
| `height` (bit 10) | 10 | 0 |
| `weight` (bit 11) | 27 | 3 |
| `entrance` (bit 12) | 173 | 65 |
| `dir` present | — | 1,293 (10.3%); null 11,226 |
| `str` present | — | 12,519 (100%) |
| Speeds top | — | 50: 4,669 · 70: 968 · 90: 865 · 30: 836 · 80: 807 · 110: 248 · 48: 182 · 120: 143 · 40: 140 · 130: 138 · 60: 136 · 100: 93 |
| Paris 30 km radius | — | 271 |
| Nice 40 km radius | — | 72 |
| Lyon 30 km radius | — | 56 |

Caveats: the bbox includes fringe features from Belgium/Germany/Switzerland/Italy/Spain (e.g. `(50.850952, 5.668873, 'Via Regia', 50)` is Aachen, DE; 6 features at 10 km/h with German street names). City mentions in `str` are sparse because `str` holds road names (`A13`, `N346`, `Avenue Albert Petit`, `Rue Jeanne d'Arc`). The DB has **no ANPR features at all** (bit 13 never set) and no lane-type bit 4.

**Legal note (out of scope, flagged only):** camera databases are regulated in France (the "radars" signalisation rules); RadarWay must treat the source's accuracy and use-case separately from this technical report.

**Implication:** a French app can ship cameras from ExCam directly — no SABRE, no plugin — and optionally merge WzSabre's ExCam download if its licence/terms permit (the wzsabre site describes the DB as "in ExCam format" and free to download; no explicit licence text found on the site).

---

## 9. Assessment for RadarWay

### 9.1 Should RadarWay "base its framework on SABRE"?

- **As the app's data framework: no.** SABRE is a *host↔plugin* bridge, not a data format or a source. It carries alerts only; cameras are ExCam; nothing about road-network data, display, routing, or French sources is covered. Every byte still has to come from somewhere — for France that is Waze (private protocol, ToS risk, no public API), ExCam (open), or RadarWay's own sources.
- **As an integration surface: yes, optionally.**
  - **RadarWay as host (consume WzSabre):** gets Waze crowd-sourced police/hazards in France via the plugin. Must handle: unknown plugin package discovery (HR allows only `app.sabre.wzsabre`; our own host can query any `app.sabre.*`), strictness asymmetries, FGS/BFSL failures, no reply guarantees, no auth verification, and the user must sideload WzSabre and exempt it from battery optimisation. Feasible; the protocol is 5 message types.
  - **RadarWay as plugin (serve HR/JBV1):** users of Highway Radar/JBV1 in France could get RadarWay's hazard/camera reports (incl. ExCam) through a plugin named `app.sabre.radarway`. **Blocker to validate early:** HR's discovery allowlist — SABRE Plus had to reuse the `app.sabre.wzsabre` package id to be found automatically, and the two cannot coexist. If HR only enumerates `app.sabre.wzsabre`, a differently named plugin will not be discovered unless HR picks any `app.sabre.*` (the spec says it does; SABRE Plus's README says HR "allowlists `app.sabre.wzsabre`"). This needs one empirical test on a real phone.
- **As a "framework" for the *plugin side*:** SABRE Plus (MIT) is a good reference implementation to fork for the Android plumbing (receiver, FGS escalation, host allowlist, JSON builder); its `SabreProtocolTest` (38 tests) and `SabreResponseBuilder` encode the quirks.
- **Do not** emulate Waze's private mobile protocol in RadarWay. SABRE Plus does it and its README says "This may break at any time … and it may be contrary to Waze's Terms of Service".

### 9.2 Concrete recommendation

1. **RadarWay core:** own data model + **ExCam camera layer** (XZ JSON-lines parser, `flg` bitmask, `dir`/`spd`/`str`, online `_link` updater). Ship the world ExCam or a French extract after verifying terms; evaluate French official/open alternatives separately.
2. **Optional SABRE plugin** (`app.sabre.radarway`, or a reserved id if HR requires `app.sabre.wzsabre`): expose RadarWay hazards/cameras as `supported_sources`, emit only HR-renderable types (§4.2), exact 9-field alerts, host allowlist defaulting to `com.highwayradar.app`. This gives RadarWay reach into the HR/JBV1 user base without RadarWay depending on them.
3. **Optional SABRE host** (Phase 2): a settings toggle "Use SABRE plugin" that consumes WzSabre for Waze CSA, with the full checklist in §5.4; off by default, clearly labelled as third-party data + sideloaded plugin.
4. **Test plan:** real device Android 14/15/16 — BFSL denial, exact-alarm fallback, WorkManager fallback, boot, battery-optimisation off, HR discovery with a non-wzsabre package id.

---

## 10. Spec versioning and typo catalogue

- The protocol document is titled **"SABRE Protocol v1.2"** at [sabre.app/tech](https://sabre.app/tech); **no date, no revision history, no versioned copies** (v1.1/v1.2 only appear as inline "(new in SABRE v1.x)" markers). Protocol version is carried only in the handshake (`protocol_version: 1` = major version).
- The site [sabre.app](https://sabre.app) is a single page pointing to the tech doc; no repository, no issue tracker, no licence, no changelog, no reference code.
- Document typos (all verified in the text): "codument", "mupltiple", "must response", "sprcific", "resouces", "staring", "the the end user", "aleert", "confiming", "respouse", `@action_discard_repor`, `@longidute`, "non-bachward-compatible", and three alert codes (`HARARD_ON_ROAD_CAR_STOPPED`, `HARARD_ON_ROAD_LANE_CLOSED`, `HAZRAD_ON_ROAD_CONSTRUCTION`).
- Contradictions in the doc: handshake action `app.sabre.HANDSHAKE` (line 44) vs `app.sabre.<plugin_name>.HANDSHAKE` (line 49); `@test` wording inverted (§3.7); `protocol_version` described as "1 must be used … this number must match the major version number in the heading" (so `1`, not `1.2`); "All unknown fields in JSON's must be ignored by either side" vs HR 3.2's strict parser (§5.3).

---

## 11. Open questions and gaps

1. **HR discovery allowlist**: does Highway Radar enumerate every `app.sabre.*` package, or only `app.sabre.wzsabre`? SABRE Plus README says HR "allowlists `app.sabre.wzsabre`"; the spec says the host picks among all `app.sabre.*`. Not testable without a device.
2. **WzSabre's actual manifest/receiver/JSON**: closed source; its wire format is known only through SABRE Plus's compatibility code. The RDForum thread 104240 (the official support thread) is login-walled.
3. **WzSabre licence/terms** for the ExCam world DB: no licence text on wzsabre.rocks; redistribution rights unclear.
4. **Vela Maps SABRE support**: SABRE Plus pins Vela's certificate, but public Vela source has zero SABRE references; branches `sdk37`, `roadmap-reception`, `feed-probe`, `wip/*` and tags were not grepped (shallow clone, `main`+`canary` only).
5. **Highway Radar iOS**: exists (Jan 2026, headline only); SABRE on iOS unknown; HR Play Store availability in France unverified (Play page blocked to fetch).
6. **HR version specifics**: "3.2 (update 7)" comes from SABRE Plus comments; the Highway Radar Book itself states v3.0 at `/changes/` (v3.1 changelog page exists). The strict-parsing and type-drop behaviours may change in any HR release.
7. **French data sources behind WzSabre**: WzSabre relays Waze; Waze's French police/hazard coverage depends on Waze users. No primary source quantifies it.
8. **Spec maintenance**: no public repo → no way to propose fixes for the typos; treat `sabre.app/tech` as frozen v1.2.

---

## 12. Sources (all accessed 2026-12-19 unless noted)

| # | Source | Status | Used for |
|---|---|---|---|
| S1 | [sabre.app/tech](https://sabre.app/tech) | opened (full text) | protocol v1.2, all message formats, typos, versioning |
| S2 | [sabre.app](https://sabre.app) | opened | landing page |
| S3 | [Highway Radar Book — SABRE](https://book.highwayradar.com/features/crowdsourced/sabre_plugin.html) | opened | SABRE definition, battery, reporting/voting, alternative startup pref |
| S4 | [Highway Radar Book — overview](https://book.highwayradar.com/) | opened | HR v3.0 doc, support policy |
| S5 | [Highway Radar Book — crowdsourced alerts](https://book.highwayradar.com/basic/crowdsourced.html) | opened | CSA basics |
| S6 | [highwayradar.com](https://highwayradar.com/) | opened | HR product scope (US/Canada cameras, crowd-sourced alerts) |
| S7 | [highwayradar.com/excam](https://highwayradar.com/excam) | opened | ExCam format |
| S8 | [wzsabre.rocks](https://wzsabre.rocks/) | opened | WzSabre description, donation model, ExCam claim |
| S9 | [wzsabre.rocks/download](https://wzsabre.rocks/download) | opened (headers) | APK size/type |
| S10 | [wzsabre.rocks/cameras](https://wzsabre.rocks/cameras) + `cameras.download` | opened | world ExCam snapshot 2026-10-18 + FR statistics |
| S11 | [github.com/nicglazkov/highway-radar-sabre-plus](https://github.com/nicglazkov/highway-radar-sabre-plus) | opened (HEAD `26a1e14`, 2026-12-18) | MIT plugin; manifest, receiver, service, starter, allowlist, response builder, HostAllowlist, HrTypes, README, CHANGELOG |
| S12 | [RDForum threads/104240](https://www.rdforum.org/threads/104240/) | unopenable (login wall, also via r.jina.ai) | WzSabre official thread (referenced by S11, S14) |
| S13 | [RDForum threads/152138](https://www.rdforum.org/threads/152138/) | opened via r.jina.ai | JBV1 2026.03.30 plugin option for CSA queries |
| S14 | [RDForum threads/152238](https://www.rdforum.org/threads/152238/) | opened via r.jina.ai | JBV1 "Other users" unavailable with plugin |
| S15 | [RDForum threads/129796](https://www.rdforum.org/threads/129796/) | opened via r.jina.ai | WzSabre = first SABRE plugin for HR & JBV1; JBV1 works with wzsabre (2022) |
| S16 | [RDForum threads/154772](https://www.rdforum.org/threads/154772/) | opened via r.jina.ai | Sep 2026: JBV1 CSA "forced through the plugin", reporting via VVZ icon |
| S17 | [RDForum threads/119700](https://www.rdforum.org/threads/119700/) | snippet-only (403) | JBV1 used wzsabre for reports since 2022 |
| S18 | [RDForum threads/150917](https://www.rdforum.org/threads/150917) | snippet-only | Highway Radar for iOS live (Jan 2026) |
| S19 | [RDForum threads/102737](https://www.rdforum.org/threads/102737) | snippet-only | HR v2.4 "Open API" (2020) |
| S20 | [RDForum threads/153254](https://www.rdforum.org/threads/153254/) | snippet-only | "Wz Sabre" (Jun 2026) |
| S21 | [jbv1app.com](https://jbv1app.com/) | opened | JBV1 is a Valentine One companion (no SABRE mention) |
| S22 | [velamaps.org](https://velamaps.org/) + [github.com/PimpinPumpkin/Vela](https://github.com/PimpinPumpkin/Vela) | opened (clone `main`/`canary`) | Vela Maps; no SABRE code in public source |
| S23 | [Android — restrictions on starting FGS from background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) | opened | BFSL, exemptions |
| S24 | [Android — FGS types](https://developer.android.com/develop/background-work/services/fgs/service-types) | opened | `dataSync` vs `specialUse`, boot restrictions |
| S25 | [Android — FGS timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout) | opened | 6 h/24 h `dataSync` limit, `onTimeout` |
| S26 | [Android Authority — Vela Maps](https://www.androidauthority.com/) (Nov 2026) | snippet-only | Vela coverage context |

*Research artefacts (downloaded HTML/MD, cloned repos, ExCam sample) were kept in `research/_tmp/` during the work and deleted after this report was written.*
