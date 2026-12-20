# 03 — French radar and road-hazard data sources: access, formats, coverage, cadence, licensing

**Date:** 2026-12-19 · **Author:** research subagent `fr-data-sources` · **Status:** final
**Question:** which French data sources can feed a France-focused Android app that shows fixed/mobile speed cameras ("radars") and other road hazards (accidents, roadworks, weather hazards, closures, etc.), and for each: what does it provide, how is it accessed, in what format, with what coverage, update cadence, licence/terms as published, and known limits?
**Out of scope:** legal/regulatory analysis (reuse of radar data in an app, privacy, enforcement). Licence and terms strings are quoted as published on the source page; no legal conclusion is drawn.

---

## 1. What was verified and how

Every source below was opened on 2026-12-19 either by fetching the page/dataset API or by hitting the live endpoint (`curl.exe` / `Invoke-WebRequest` from this workspace). Claims that could only be seen in a search-result snippet are explicitly marked **(snippet-only)**. Data counts labelled "recomputed" come from scripts run against files saved under `research/_tmp/`. No legal advice is given.

---

## 2. Comparison table

| # | Source | Covers | Access | Format | Cadence | Coverage | Licence / terms as published | Auth |
|---|---|---|---|---|---|---|---|---|
| 1 | [Liste des radars fixes en France](https://www.data.gouv.fr/fr/datasets/liste-des-radars-fixes-en-france/) — data.gouv.fr, Ministère de l'Intérieur | Fixed speed cameras only, with type code, installation date, VMA (speed limit), coordinates | CSV download (static URL); dataset metadata via data.gouv API | CSV `;`-separated, 6 columns | `frequency: annual`; last update 30/12/2025 | ~3 400 cameras (description); 3 309 rows in Dec-2025 file, 3 268 in 2024 file (recomputed) | `lov2` (Licence Ouverte 2.0) | None |
| 2 | [Événements routiers sur le réseau national non concédé](https://www.data.gouv.fr/fr/datasets/evenements-routiers-sur-le-reseau-routier-national-non-concede/) — TIPI / Bison Futé, hosted by the Point d'Accès National | Real-time road events (accidents, roadworks, closures, restrictions, weather) | Direct XML polling (`content.xml`, snapshot of all current events), HTML recap pages, DATEX II | DATEX II XML (schema v2, `SituationPublication`), HTML | `frequency: continuous`; XML regenerated continuously (`updateMethod: snapshot`) | Direction Interdépartementale des Routes (DIR) network only, i.e. **non-conceded national roads**; 171 situations in the 19/12/2026 snapshot (recomputed) | `lov2` on the data.gouv dataset; site footer links the Etalab Licence Ouverte v2.0 | None |
| 3 | [Sytadin](https://www.sytadin.fr/) — DiRIF | Real-time traffic, bottleneck and incident map for Île-de-France | Web map only (HTML/JS); no dataset or API found on the site | HTML; no open data file found | Data recomputed every 1–6 min (per site) | Île-de-France only | Linking allowed without prior authorisation; pages must not be embedded ("incrustées") in another site; reproduction requires prior written agreement of DiRIF; footer "© 2014 – Toute reproduction interdite…" | None |
| 4 | [Météo-France Vigilance API](https://www.data.gouv.fr/fr/dataservices/api-bulletin-vigilance/) | Weather alert bulletin (text) and risk map (JSON + PNG) | Portail API Météo-France, account required; open archive on `files.data.gouv.fr` without key | JSON (`CDP_TEXTES_VIGILANCE.json`, `CDP_CARTE_EXTERNE.json`), PDF, PNG | Archive folders timestamped `HHMMSS` (sampled 19/12/2026 050007); refreshed within the day | Metropolitan France: national, 3 defence zones (`ZDF_NORD`, `ZDF_SUD_EST`, `ZDF_SUD_OUEST`), departments | `lov2`; `access_type: open_with_account` | Account/API key (portal API); archive is open |
| 5 | [OpenStreetMap `highway=speed_camera` via Overpass](https://overpass-api.de/api/interpreter) | Fixed speed cameras (community-mapped), optional `maxspeed`, `direction`, `enforcement=*` | Overpass QL query; POST to interpreter | JSON or XML (Overpass `out` variants) | Live OSM mirror: `timestamp_osm_base 2026-12-19T17:50:20Z` | 3 953 elements in France (3 952 nodes, 1 relation) (recomputed); 63 % carry `maxspeed` (2 502/3 953) | ODbL per Overpass `osm3s.copyright`; OSM wiki tag page: status de facto | None (fair-use rate limits) |
| 6 | [Waze GeoRSS Data Feed](https://support.google.com/waze/partners/answer/10618035?hl=en) | Waze alerts (accidents, hazards, roadworks, potholes, stopped vehicles…) and jams | Partner Hub → Toolbox → Waze Data Feed; feed URLs scoped to partner polygons | XML or JSON GeoRSS | "updated every 2 minutes" | Wherever Waze partners' polygons are; not open to the general public | Waze for Cities partner terms (Waze for Cities Terms and Conditions) | Partner account |
| 7 | [HERE Traffic API v7](https://docs.here.com/traffic-api/docs/incidents-here-traffic-api-v7-concepts) | Incidents (closures, roadworks, accidents), flow | REST `GET https://data.traffic.hereapi.com/v7/incidents?in=circle:…&apiKey=…` | JSON | Real-time (incident `sourceUpdated`, `entryTime`, `endTime`) | Global where HERE has data | HERE Limited Plan: 1 000 daily requests; RPS table; "Safety Enhancement Alerts" among excluded use cases (see §5) | API key |
| 8 | [TomTom Traffic Incidents](https://docs.tomtom.com/traffic-api/documentation/tomtom-maps/v1/traffic-incidents/traffic-incidents-service) | Incidents (delay type, length, significance) | REST; also Incident Tile API; Orbis Maps v2 | JSON; raster/vector tiles | Real-time | Global; free monthly quota per API (Traffic Incidents free 2.5K → 1M/5M/10M) | (snippet-only for endpoint/fields); pricing page opened | API key |
| 9 | [Mapbox Directions API `driving-traffic`](https://docs.mapbox.com/api/navigation/directions/) | `incidents` array and `closures` annotation along a route | REST Directions API; no standalone incidents feed | JSON | Real-time (per route request) | Only along the requested route, for the `mapbox/driving-traffic` profile | Mapbox terms | Access token |
| 10 | [Infotrafic](https://www.infotrafic.com/) | Traffic info site — JavaScript-only app | Web page returns only a JS shell ("Veillez activer JavaScript…"); no API found | — | — | — | — | — |
| 11 | [Radars automatiques](https://www.data.gouv.fr/fr/datasets/radars-automatiques/) — community (owner A. Augusti) | ~3 000 fixed radars with direction, equipment, max-speed by vehicle class, road, section length | CSV via data.gouv; GitHub copy | CSV | `frequency: monthly` nominally; `last_update` 11/07/2024, last_modified 28/10/2018 | France | `lov2` | None |
| 12 | [ExCam camera database (WzSabre)](https://wzsabre.rocks/) | "more than 100.000 cameras around the world in ExCam format" — includes speed, red-light, average-speed, bus-lane, weight, entrance, overtaking flags | `https://wzsabre.rocks/cameras` (online, auto-update) or `/cameras.download` (offline) | ExCam: LZMA-compressed JSONL (`application/x-excam` for download; `application/json` online) | File meta dated 2026-10-18; online endpoint says "automatic updates" | World; 12 519 in a France bounding box (recomputed) | No licence statement seen on site | None |

---

## 3. Official speed-camera dataset (source 1)

### 3.1 Identity and metadata (verified via API)

- Dataset id `6712583387af110196942793`, slug `liste-des-radars-fixes-en-france`, organisation `ministere-de-linterieur`, `license: lov2`, `frequency: annual`, `last_update`/`last_modified` **30/12/2025 14:51:11**.
- Page badges: "Service public certifié", "Qualité des métadonnées Bon (100 %)", 3 files, "Réutilisations et API 9", "Discussions 2".
- Description: **"environ 3 400 radars automatiques fixes"** — the dataset is described as covering **fixed** automatic cameras only. No mobile / moveable / "radar feu" placement is mentioned; mobile and featured-in-vehicle radars are not claimed. (Verified, dataset description.)

### 3.2 Files and URLs (verified)

| File | URL | Size | Notes |
|---|---|---|---|
| 12-2025 CSV | `https://static.data.gouv.fr/resources/liste-des-radars-fixes-en-france/20251230-134204/jeu-de-donnees-liste-des-radars-fixes-en-france-12-2025.csv` | 169 819 B | resource id `17f7cfd9-a5fe-4b6a-9f5d-3625feaa396e`; byte-size identical to local `research/_tmp/radars-2025-12.csv` |
| Documentation PDF | `https://static.data.gouv.fr/resources/liste-des-radars-fixes-en-france/20251230-135111/jeu-de-donnees-liste-des-radars-fixes-en-france-v2.pdf` | 461 245 B | created 18/10/2024 |
| 2024 CSV (previous year) | `https://static.data.gouv.fr/resources/liste-des-radars-fixes-en-france/20241018-124508/jeu-de-donnees-liste-des-radars-fixes-en-france-2024-.csv` | 141 024 B | matches local `research/_tmp/radars-2024.csv` |

Resource-level `updated_at` / `filesize` are returned empty by the `/resources/` endpoint; sizes above come from the download itself. The PDF was **not opened** (binary fetch not attempted within the timebox) — fields are therefore described from the CSV itself, not from the vendor documentation.

### 3.3 CSV structure (recomputed)

- 2025-12 file: **3 309 data rows**, 6 columns, `;` separator, header `Numéro de radar;Type de radar;Date de mise en service;VMA ;Latitude; Longitude`.
- 2024 file: **3 268 data rows**, header `Numéro de radar ;Type de radar ;Date de mise-en-service;Latitude;Longitude;VMA` (different column order and date format: `2003-11-05` vs `31/10/2011 00:00` in 2025). **A parser must accept both layouts.**
- Example row (2025): `12001;ETD;31/10/2011 00:00;70;+45.361;+4.2526`.
- VMA: **"NA" for 678 of 3 309 rows** (2025); non-numeric placeholder, not empty. 2024 used empty strings (704). Valid values 30–130.
- Coordinates: decimal degrees, 4–6 decimals; latitude/longitude ranges include **overseas departments**: 103 rows fall outside the metropolitan bounding box (lon −61.76 to 55.80; e.g. +16.25/−61.56 Guadeloupe, +4.81/−52.35 French Guiana). An app limited to metropolitan France must filter.
- 3 282 distinct rounded coordinate pairs, 14 duplicated pairs (twin cameras on opposite carriageways are separate rows with distinct `Numéro de radar`).
- All 3 309 `Numéro de radar` values distinct in 2025; 3 268 in 2024. IDs are strings (e.g. `12001`, `FE395502`).

### 3.4 Type codes (published definitions on the dataset page)

| Code | Published meaning |
|---|---|
| **ETF** | radar vitesse fixe classique |
| **ETD** | radar vitesse fixe discriminant (poids lourds vs véhicules légers, seuils différents) |
| **ETT** | radar vitesse fixe de nouvelle génération (vitesse ou franchissement) |
| **ETU** | radar vitesse fixe de nouvelle génération en milieu urbain |
| **ETVM** | radar vitesse moyenne (entre deux points) |
| **ETFR** | radar de franchissement de feu rouge |
| **ETPN** | radar de passage à niveau |

Counts in 2025-12: ETT 1 492, ETF 605, ETD 554, ETFR 496, ETPN 69, ETVM 66, ETU 27. (2024: ETT 1 417, ETF 651, ETFR 529, ETD 517, ETPN 71, ETVM 70, ETU 13.) The dataset therefore **does** include red-light (ETFR) and level-crossing (ETPN) cameras and average-speed sections (ETVM) even though the title says "radars fixes".

### 3.5 Limits / notes

- Annual refresh only; year-over-year delta 2024 → 2025 (recomputed): ETT +75, ETF −46, ETFR −33, ETD +37, ETPN −2, ETVM −4, ETU +14 (net +41 rows).
- No `last_verified`/direction fields; direction and road names are *not* in the CSV.
- One row per device (no carriageway direction), coordinates in WGS84 degrees.

---

## 4. Other official live traffic / road-event sources

### 4.1 Bison Futé / TIPI — events on the non-conceded network (source 2)

**Dataset** ([data.gouv](https://www.data.gouv.fr/fr/datasets/evenements-routiers-sur-le-reseau-routier-national-non-concede/)): id `62558686864eeafd3af07eac`, organisation "Point d'Accès National transport.data.gouv.fr", `license: lov2`, `frequency: continuous`, `last_update` 19/12/2026 14:20:49, 10 resources.

Resources (all `updated_at` / `filesize` empty in the API):

| Resource | URL |
|---|---|
| Évènements en cours sur le réseau routier national non concédé (xml) | `http://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/` |
| Agrégation de l'ensemble des évènements routiers du réseau national non concédé (xml) | `http://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/content.xml` |
| Recaps (HTML) | `.../Evenementiel-DIR/cnir/RecapTraficFranceEntiere.html`, `RecapBouchonsFranceEntiere.html`, `RecapChantiersEnCours.html`, `RecapChantiersPrevi.html` |
| Cerema DATEX II guides (PDF) | `https://trafic-routier.data.cerema.fr/IMG/pdf/2013_echange_de_donneesde_trafic_en_datexii.pdf` (and 2012, 2015, 2021 editions) |

**Live endpoint verified** (19/12/2026, `HTTP 200`, `Last-Modified: Sat, 19 Dec 2026 17:24:33 GMT`, 1 447 556 bytes, `application/xml`):

- Root: `soap:Envelope` → `d2LogicalModel` (`http://datex2.eu/schema/2/2_0`, DATEX II v2) → `payloadPublication xsi:type="SituationPublication" lang="fr"`, `feedType` 3750214, `publicationTime` 2026-12-19T18:24:32.795+01:00, `publicationCreator` nationalIdentifier `Tipi`.
- `subscription` block: `updateMethod snapshot`, `subscriptionState active`.
- Snapshot content (recomputed): **171 `situation` elements, 268 `situationRecord` elements**. Record `xsi:type` distribution: RoadOrCarriagewayOrLaneManagement 57, MaintenanceWorks 49, VehicleObstruction 37, SpeedManagement 23, ReroutingManagement 20, ConstructionWorks 15, GeneralNetworkManagement 13, GeneralObstruction 12, WeatherRelatedRoadConditions 11, GeneralInstructionOrMessageToRoadUsers 9, EnvironmentalObstruction 7, Accident 6, AbnormalTraffic 4, AnimalPresenceObstruction 2, InfrastructureDamageObstruction 2, RoadsideServiceDisruption 1. Severity: medium 151, low 13, high 7; `informationStatus` = `real` for all 171.
- Fields per record (sample `MaintenanceWorks` 260303-001546-1): `situationRecordCreationTime`, `…ObservationTime`, `…VersionTime`, `probabilityOfOccurrence`, `source/sourceIdentification` ("Direction interdépartementale des routes/DIR Méditerranée") and `sourceName` ("CEI Les Angles"), `validity/validityStatus` (`definedByValidityTimeSpec`) with `overallStartTime`, `generalPublicComment/comment` (free-text description, e.g. "Raccordement fibre optique"), `groupOfLocations` with **WGS84 `latitude`/`longitude`** (`43.95063, 4.7095`), `roadNumber` (`N0100`), `distanceAlongLinearElement` PR reference, direction (`bothWays`, `directionRelativeAtPoint`), `roadworksScale`, `subjects/subjectTypeOfWorks`, `roadMaintenanceType`.
- **Scope caveat:** the Bison Futé legend lists categories Accidents, Bouchons, Travaux, Incidents, Restrictions, Obstacles, Mesures de trafic, Intempéries, Route fermée, but the DIR feed covers the **réseau non concédé** only; motorway concessionaires (SCA: SANEF, ASF, APRR…) are separate publishers and are not in this file. "Bouchons" do not appear as records in the snapshot (traffic is published separately by the DIR traffic feed per Bison Futé's "Accès aux données" page).
- Site version: V2.67.0; the former `diffusion-numerique.info-routiere.gouv.fr` URLs (`/publication/grt/ACTION-B/`, `/TraficDir/`) now map to `tipi.bison-fute.gouv.fr/bison-fute-ouvert/…`; DIR publication is now "accès libre (sans login et mot de passe)"; restricted partner feeds remain at `/bison-fute-restreint/publications-restreintes/grt/ACTION-B/` and `ACTION-C/`.

### 4.2 Sytadin — Île-de-France (source 3)

- Site editor page ([sytadin.fr/pratique/info_editeur.html](https://www.sytadin.fr/pratique/info_editeur.html), HTTP 200): "Tout site public ou privé est autorisé à établir, sans autorisation préalable, un lien vers les informations diffusées par le site www.sytadin.fr. En revanche les pages du site ne doivent pas être incrustées à l'intérieur des pages d'un autre site." Footer: "© 2014 – Toute reproduction interdite sans l'accord écrit préalable de la Direction des routes Île-de-France (DiRIF)", site version 2.8.0. (The page's "licence" link points to `vigilance.meteofrance.fr`.)
- Coverage: Île-de-France; data refresh 1–6 min per site statements.
- **No open data / API** was found on the site; the map is the only interface. `robots.txt` returned 404. Treat as **not usable** for an app without a data agreement; a link-out is the only permitted integration path stated on the page.

### 4.3 Cerema / GART DATEX II material (context)

Cerema publishes DATEX II v1.0 / v2.3 exchange guides at `https://trafic-routier.data.cerema.fr/IMG/pdf/…` (4 PDFs linked from the Bison Futé dataset). These are documentation, not data.

---

## 5. Météo-France Vigilance (source 4)

- data.gouv dataservice: id `6661e4099e5c08ae03ef7904`, slug `api-bulletin-vigilance`, org Météo-France, `base_api_url` `https://portail-api.meteofrance.fr/web/fr/api/DonneesPubliquesVigilance`, `license: lov2`, `access_type: open_with_account`.
- Product description: JSON "bulletin" (national, zonal defence zones, departmental) and JSON "carte" (risk forecast, chronology, national + departmental), plus three PNG vignettes (J and J+1, J only, J+1 only).
- **Open archive (no key)**: `https://files.data.gouv.fr/meteofrance/data/vigilance/metropole/<YYYY>/<MM>/<DD>/<HHMMSS>/` — index lists 2022 → 2026; a typical directory (2026/12/19/050007) contains `CARTE_NATIONAL_J_J1.pdf`, `CDP_CARTE_EXTERNE.json`, `CDP_TEXTES_VIGILANCE.json`, `VIGNETTE_NATIONAL_J1_500X500.png`, `VIGNETTE_NATIONAL_J_ET_J1_1000X500.png`.
- `CDP_TEXTES_VIGILANCE.json` (31 633 B): `product{type_cdp:"cdp_textes", version_vigilance:"V6", version_cdp:"1.0.0", domain_id:"FRA", update_time:"2026-12-19T05:00:10Z", text_bloc_items[{domain_id, domain_name, bloc_title, bloc_id:"BULLETIN_NATIONAL"|"BULLETIN_ZONAL", bloc_items[{id, type_name, type_group, text_items[{type_code, hazard_code, hazard_name, term_items[{term_names:"J", start_time, end_time, risk_name:"Jaune", risk_code:"2", risk_color:"#f9ff00", risk_level:1, subdivision_text[{text[]}]}]}]}]}]}`. Zonal domains present: `ZDF_NORD`, `ZDF_SUD_EST`, `ZDF_SUD_OUEST`.
- `CDP_CARTE_EXTERNE.json` (222 543 B): `product{type_cdp:"cdp_carte_externe", domain_id:"FRA", global_max_color_id:"2", update_time, periods[{echeance:"J", begin_validity_time, end_validity_time, text_items{title, text[]}, timelaps{domain_ids[{domain_id:"3010"|"3410"|"5910"|"6410"|"FRA", max_color_id, phenomenon_items[{phenomenon_id:"9"|"1", phenomenon_max_color_id, timelaps_items[{begin_time, end_time, color_id}]}]}]}}]}`.
- **For an app**: visibility of a coloured department/day is a `(period.echeance, department domain_id, phenomenon_id)` → `color_id` lookup; the textual advice is in `text_bloc_items`. Colour names are in the text product (`risk_name`, `risk_color`). Departments are identified by numeric codes (`domain_id` 2- or 4-digit); the mapping table is not part of these two files in the sample.
- data.gouv also lists "Vigilance météorologique | Météo-France" dataset `69cb8c3efb376113fa42881a` (updated 19/12/2026) and a regional "Météo Vigilance niveau départemental (Île-de-France)" dataset (`685e6e679d…`, updated 17/12/2026).
- **Limits:** the archive is a directory listing of timestamped folders; there is no documented "latest" alias in the schema observed — a client must resolve the newest `HHMMSS` folder. Road-level weather (ice, snow on a specific road) is **not** in Vigilance, which is a department-level colour map; Bison Futé events carry `WeatherRelatedRoadConditions` records (11 in the snapshot) for road-specific weather restrictions.

---

## 6. OSM `highway=speed_camera` via Overpass (source 5)

- Live query (19/12/2026, Overpass API `0.7.62.11`): area `ISO3166-1=FR` + `admin_level=2`, `node/way/relation[highway=speed_camera]`, `out count` → **nodes 3 952, ways 0, relations 1, total 3 953**; `timestamp_osm_base 2026-12-19T17:50:20Z`, `timestamp_areas_base 2026-12-19T13:23:01Z`; attribution "© OpenStreetMap contributors, ODbL" returned by the API itself.
- Tag distribution over the 3 953 elements (`out tags` dump, recomputed): `maxspeed` 2 502 (63 %), `direction` 1 670 (42 %), `ref` 180, `source` 175, `name` 172, `description` 154, `enforcement` 127, `note` 78, `type` 67, `website` 62, `mapillary` 46, `start_date` 44, `panoramax` 41, `fixme` 38, `model` 37, `manufacturer` 36, `man_made` 32, `check_date` 32, `model:wikidata` 28, `oneway` 28, `maxspeed:hgv` 28, `speed_camera` 28, `survey:date` 25, `milestone` 22, `image` 19, `kartaview` 19, `maxspeed:truck` 16, `description:fr` 14, `distance` 11, `mobile` 11, `intermittent` 8.
- `maxspeed` values: 80 (597), 50 (593), 90 (520), 70 (367), 110 (239), 130 (113), 30 (62). `enforcement`: maxspeed 82, traffic_signals 33, average_speed 9. `source`: survey 59, Ortho HR 13. `man_made=mast` 21. `speed_camera=traffic_signals` 19. `name`: "Radar" 24, "Radar Tourelle" 9. `direction`: numeric bearings (180:64, 90:60, 70:50, 250:46, 0:46) plus `both` 24.
- Wiki ([Tag:highway=speed_camera](https://wiki.openstreetmap.org/wiki/Tag:highway%3Dspeed_camera)): "A fixed road-side or overhead speed camera"; suggested combinations `maxspeed=*`, `direction=*`, `operator=*`, `ref=*`; see also `highway=speed_display`, `Relation:enforcement`; status **de facto**.
- **Compare with official**: 3 953 OSM elements vs 3 309 official rows (Dec-2025). OSM is **direction-aware** (42 % have a bearing) and includes newer "radar tourelle" / urban cameras; the official file is authoritative for type code and installation date. A merged layer needs a proximity+direction dedupe. `mobile=11` and `intermittent=8` tags exist in tiny numbers but the tag page describes fixed cameras only — mobile units are not a coverage of this tag.
- **Limits:** Overpass is a shared public service (use a descriptive User-Agent; cache results; bulk extracts via Geofabrik/planet are the alternative for the whole of France). Coverage of OSM mapping is uneven across regions; `check_date`/`survey:date` present on only 57 elements.

---

## 7. Crowd-sourced and commercial alert sources

### 7.1 Waze Data Feed (source 6)

Opened [support.google.com/waze/partners/answer/10618035](https://support.google.com/waze/partners/answer/10618035?hl=en) (HTTP 200, 1 603 871 B page; text read after tag-strip):

- "Waze makes its data available for you through a localized XML or JSON GeoRSS feed that's updated every 2 minutes."
- Access: log in to the **Partner Hub → Toolbox → Waze Data Feed**; "The feed links contain Waze traffic data for your polygons." (i.e. a Waze for Cities partner's own geographic polygons, not arbitrary bboxes).
- User-report categories listed: Traffic accidents, Hazards, Construction, Potholes, Roadkill, Stopped vehicles, Objects on the road, Missing signs. Jams are auto-detected by comparing current vs historical speed.
- Parser notes on the page: "For jams: speedKMH: km/h, speed: m/s (this is the exception, for historical reasons)"; "For irregularities: speed: km/h, regularSpeed: km/h".
- "The maximum number of events in the Waze Data Feed is 5,000."
- [Waze for Cities two-pager](https://web-assets.waze.com/cms/Waze%20for%20Cities-Two-Pager_DIGITAL_Final.pdf): "a free, two-way data exchange empowering public sector decision makers", launched Oct 2014 with 10 city partners, >1 500 partners (2021-04-06).
- **Fit for the app:** the feed is a public-sector (Waze for Cities) partnership product; pages seen describe no self-service developer signup for a consumer app. Eligibility/terms text for a private app was **not opened** (snippet-only: Waze for Cities Terms and Conditions page exists in the partner help nav). Treat Waze direct data as **not accessible** without a partner agreement; the Waze paths actually available to an Android app are the community SABRE plugins (WzSabre and derivative proxy APKs) that talk to Waze's servers on the app's behalf (§8.3).

### 7.2 HERE Traffic API v7 (source 7)

- Two feeds: flow (`GET /v7/flow`, `speed` capped at legal limit, `freeFlow`) and incidents (`GET /v7/incidents`). Mandatory: geospatial filter `in` + `apiKey`. Host: **`data.traffic.hereapi.com`**.
- Verified example from docs: `curl "https://data.traffic.hereapi.com/v7/incidents?in=circle:52.50811,13.47853;r=2000&locationReferencing=olr&apiKey=$API_KEY"`.
- Response shape: `{sourceUpdated, results[{location{length, olr}, incidentDetails{id, originalId, startTime, endTime, entryTime, roadClosed, criticality, type, typeDescription{value, language}, codes[], description…}}]}`. "Incidents: discrete events that affect specific sections of a roadway … closures, road works, and accidents."
- **HERE Limited Plan usage restrictions** (fetched from here.com; the page states): "In addition to a limit of 1,000 daily Requests, the following Requests Per Second (RPS) limits apply to Limited Plan customers" (table of service limits: Geocode 5, Search 5, Vector/Raster Tile 50, Routing car 10, Destination Weather 10 …). Excluded use cases include: "**'Safety Enhancement Alerts'** … (iv) alerts that inform drivers of potential hazards on the road such as incoming pedestrians, vehicle braking, dynamic hazards or potholes", "Asset Management", "Usage Based Insurance/Telematics", "Optimization". A radar/hazard-warning driving app falls close to the excluded "alerts that inform drivers of potential hazards" wording — flag for the team's terms review (fact reported, not legal analysis).
- Pricing: `https://www.here.com/platform/pricing` → 404; `here.com/pricing…` redirects to a generic portal page. Free-tier/price figures therefore **snippet-only** and not quoted here.
- Docs pages opened: `docs.here.com/traffic-api/docs/incidents-here-traffic-api-v7-concepts`, `…/how-to-request-incident-data`, `…/incidents-here-traffic-api-v7-request-type`.

### 7.3 TomTom Traffic Incidents (source 8)

- Docs: `docs.tomtom.com/traffic-api/documentation/tomtom-maps/v1/traffic-incidents/traffic-incidents-service` (search result title: "Traffic Incidents service"; "Last edit: 2026.11.12" — **snippet-only** for the fields below). Fields listed: start/end location, road name, type of delay, length (time) of delay, significance, distance. Also Incident Tile API. Newer product line: TomTom Orbis Maps v2.
- [Pricing page](https://docs.tomtom.com/pricing) (HTTP 200): Traffic Incidents free 2.5K → 1M / 5M / 10M; Vector Tiles free 200K → 10M / 50M / 100M; Raster Tiles free 200K; Traffic Flow API Segment Data (TomTom Maps only) free 20K → 1M / 5M / 10M; Intermediate Traffic API (Orbis Maps). "Free monthly requests per API, no credit card needed … pay-as-you-grow"; "Copyright © 2026 TomTom International BV". Paid price amounts were truncated on the page → **snippet-only**, not quoted.
- **Fit:** a commercial incidents feed with a usable free tier; per-incident schema and exact endpoint path **not verified** (doc body not re-fetched within the timebox).

### 7.4 Mapbox Directions `driving-traffic` (source 9)

- Opened [docs.mapbox.com/api/navigation/directions](https://docs.mapbox.com/api/navigation/directions/) (HTTP 200, 114 201 chars of text).
- `incidents`: "An array of incident objects describing temporary events that occur along the roadway. This is only provided if incidents exist and you are using the `mapbox/driving-traffic` profile."
- `annotations=closure`: closure objects with `geometry_index_start`, `geometry_index_end`, `admins.iso_3166_1` (e.g. `US`), `admins.iso_3166_1_alpha3`; `annotation.congestion` (`severe|heavy|moderate|low|unknown`), `annotation.congestion_numeric` 0–100, `annotation.maxspeed` (BETA, legal or advisory limit, `km/h` or `mph`), `annotation.distance`, `annotation.duration`, `annotation.speed` (m/s).
- Incident object fields previously gathered: `id`, `description`, `long_description`, `creation_time`, `start_time`, `end_time`, `impact` (`unknown|critical|major|minor|low`), `lanes_blocked`, `num_lanes_blocked`, `congestion.value` (0–101), types `accident|congestion|construction|disabled_vehicle|lane_restriction|mass_transit|miscellaneous|other_news|planned_event|road_closure|road_hazard|weather` (**snippet-only** — the full field list was not re-read on the page this round).
- **Fit:** useful only to decorate a computed route with incidents along it; **no standalone incidents-for-bbox feed** is offered. Coverage outside early markets (US/Canada/Mexico at launch, 2018) is **snippet-only** and unverified for France.

---

## 8. Other French services, community datasets and plugin data

### 8.1 Infotrafic (source 10)

- `https://www.infotrafic.com/` (HTTP 200) serves a 3.5 KB Angular SPA shell: "Veillez activer JavaScript pour utiliser cette application." `humans.txt` lists the team, "Last update: 2019/04/29", "Components: Angular". The main bundle fetched returned the HTML fallback (SPA routing), so no API base could be extracted.
- Note the name collision: **`infotrafic.gouv.fr` does not resolve** (DNS `NO_DATA` on 19/12/2026); `data.gouv.fr` has **0 datasets** for "infotrafic", 0 for "bouchons temps réel", 0 for "circulation routière temps réel". The former state service is now reachable through Bison Futé / TIPI (§4.1). `infotrafic.com` is a private real-time information company (pro site `pro.infotrafic.com`), not a public data publisher found so far.

### 8.2 Community dataset "Radars automatiques" (source 11)

- [data.gouv dataset](https://www.data.gouv.fr/fr/datasets/radars-automatiques/) id `5b3f9369c751df4bbdb0a1ea`, owner `antoine-augusti`, **no organisation** (community), created 2018-07-06, `last_modified` 2018-10-28, `last_update` 2024-07-11T20:39:29Z, `frequency: "monthly"` (frequency_date 2018-11-28), `license: lov2`, 2 resources, 7 discussions, 8 reuses, 45 505 views, 170 889 downloads.
- Source stated on the dataset: `https://radars.securite-routiere.gouv.fr`; a GitHub preview exists at `https://github.com/AntoineAugusti/radars-france/blob/master/data/radars.csv`.
- CSV header (as fetched): `date_heure_dernier_changement,date_heure_creation,departement,latitude,longitude,id,direction,equipement,date_installation,type,emplacement,route,longueur_troncon_km,vitesse_poids_lourds_kmh,vitesse_vehicules_legers_kmh`; sample row has `type=Radar fixe`, `equipement=MORPHO`. It offers **direction, equipment, road, section length and per-vehicle-class speeds** that the official file lacks — but it is **stale since 2018** and is a community re-publication, not an official source. Treat as historical/enrichment only.
- Other data.gouv hits for "radars": "Radars fixes (OSM)" (`radars-fixes-osm`, `radars-fixes-osm-1`, `fr-lo`, last update 05/12/2015 — obsolete), municipal "radars pédagogiques" datasets (Bordeaux Métropole `radars-pedagogiques-de-bordeaux-2`, Toulouse Métropole `localisation-des-radars-pedagogiques`) — educational speed displays, not enforcement cameras.

### 8.3 ExCam camera database / WzSabre plugin data (source 12)

- [wzsabre.rocks](https://wzsabre.rocks/): "WzSabre is SABRE plugin for loading police and hazards data from popular crowd-sourced networks"; "**ExCam cameras database**: Camera database has more than 100.000 cameras around the world in ExCam format." Online format: enter `https://wzsabre.rocks/cameras` in an ExCam-capable app (auto-updates); offline: `/cameras.download`. HEAD checks: `/cameras` → `200 application/json`; `/cameras.download` → `200 application/x-excam` (no `Content-Length`/`Last-Modified` headers exposed).
- File probed: `research/_tmp/wz_world.excam` (1 917 232 B) — header bytes `fd 37 7a 58 5a 00` = XZ/LZMA container; decompresses to 11 232 604 bytes of **JSON Lines**: line 1 meta `{"_meta":{"name":"World cameras by @schuster","date":"2026-10-18"}}`, then objects `{lat, lon, str, flg, spd, dir}` (123 145 features world-wide).
- Flag bits observed in the world file (recomputed; **bit meanings are inferred from the data patterns, not from any published spec**): bits 0,1,2,3,5,7,8,10,11,12 occur; working hypothesis 1 = speed, 2 = red light, 4 and 8 = average-speed start/end, 32 = bus lane, 256 = overtaking, 2048 = weight, 4096 = entrance. France bounding box (41.3…51.1 N, −5.2…9.6 E): **12 519 features**; exact `flg` values: 1 (8 568), 2 (1 619), 13 (1 099, = 1+4+8, i.e. speed + avg start + avg end), 3 (795), 9 (147), 5 (145), 4096 (65), 32 (50), 256 (7), 15 (7), 2048 (3), 33 (3). Bit 4 present on 1 253 features, bit 8 on 1 254. Speeds in the French box: 50 (4 669), 70 (968), 90 (865), 30 (836), 80 (807), 110 (248), 48 (182), 120 (143)… `dir` is an array of bearings, present on 1 293 of 12 519 French features (1 113 of those have one bearing).
- **Limits:** no licence, publisher or terms statement is shown on the site; it advertises cryptocurrency donations; data provenance ("by @schuster") and refresh process are not documented beyond the 2026-10-18 meta date; 6 rows inside the France bbox have German street names and `spd=10` (bbox leakage), and some street names come out as mojibake under UTF-8 (decode as latin-1/cp1252); the format is not a published spec (structure inferred from the file). Usability: technically trivial to parse, but licence/provenance unknown → do not rely on it as a primary source for the app.
- SABRE plugins generally (WzSabre, plus Proxy/Sabreplus/Vela plugins found on rdforum and GitHub) are the only observed route by which a consumer Android app obtains Waze police/hazard reports; the plugin performs the network I/O, the host app exchanges JSON over intents (see sibling strand `research/01-map-bases.md` §1).

---

## 9. Gaps and negative results

- **Mobile / moving radars**: no official feed exists in the data opened. The official dataset is explicitly "radars automatiques fixes". Mobile-unit positions are not published by the state; the only sources that surface them are crowd-sourced (Waze/SABRE proxies, ExCam's `mobile`-like flags at negligible counts in OSM).
- **Bison Futé coverage gap**: motorway concessionaires (ASF, APRR, SANEF, COFIROUTE…) are not in `content.xml`; each SCA publishes separately (not investigated within the timebox).
- **Sytadin**: no machine-readable data found; only link-permission wording.
- **Infotrafic**: state site gone (`infotrafic.gouv.fr` DNS dead); private `infotrafic.com` is a JS app with no discoverable API.
- **HERE pricing / free tier**: page 404 / redirect → snippet-only.
- **TomTom incident schema**: page body not opened; field list is snippet-only.
- **Mapbox incident field list and France coverage**: snippet-only.
- **Official radar documentation PDF** (`…-v2.pdf`) not opened: column semantics come from the CSV and the dataset page's type-code table.
- **Waze for Cities eligibility** for a consumer app: not established from an opened page; the partner help text describes access via Partner Hub and partner polygons.
- **Météo-France**: department-code mapping and "latest folder" alias not documented in the files sampled; portal API rate limits not fetched.

---

## 10. Bottom line for the app

| Need | Best available | Second choice | Notes |
|---|---|---|---|
| **Fixed speed cameras** | Official data.gouv CSV (annual, Lov2, ~3 309 rows, 7 types incl. red-light, level-crossing, average-speed) | OSM `highway=speed_camera` via Overpass or a daily Geofabrik extract (ODbL, 3 953 elements, direction-aware) | merge on proximity + bearing; filter overseas rows and `NA` VMA |
| **Speed limit / road context** | OSM `maxspeed` on the camera node (63 % coverage) or per-way `maxspeed`; official dataset's `VMA` for camera limits | "Liaisons du réseau routier national" (RRN, `fr-lo`, annual, 48 resources, `routes-2026.csv` 1.9 MB) for road names/classes | official VMA is empty/`NA` for 20 % of cameras |
| **Live road events** | Bison Futé/TIPI `content.xml` (DATEX II, `lov2`, continuous, free, non-conceded national network) | HERE/TomTom incidents API for concessionaire motorways and arterials (commercial, free tier) | Bison Futé XML is the only no-key, no-login, machine-readable official feed verified |
| **Crowd-sourced alerts (police, hazards, mobile radars)** | SABRE proxy plugins (WzSabre et al.) which relay Waze/other crowd data into the host app | Waze GeoRSS feed only via a Waze for Cities partner agreement | no direct public Waze feed for private apps |
| **Weather hazards** | Météo-France Vigilance archive JSON (Lov2, open, department colour map + text advice) | Bison Futé `WeatherRelatedRoadConditions` records; Vigilance API with account for real-time | department-level only, no road-segment weather |
| **Route incidents** | Mapbox Directions `driving-traffic` `incidents`/`closures` (route-scoped) | TomTom / HERE incidents for bbox queries | Mapbox is not a standalone incidents feed |

**Licence summary (as published, not legal advice):** official radars, Bison Futé events, Météo-France Vigilance and the community "Radars automatiques" dataset are **Licence Ouverte 2.0 (`lov2`)**; OSM is **ODbL** with attribution required; Sytadin permits linking only and forbids embedding/reproduction without written agreement; Waze/HERE/TomTom/Mapbox are commercial or partner terms; ExCam/WzSabre show no licence statement.

---

## 11. Source list (all opened 2026-12-19 unless noted)

- [Liste des radars fixes en France](https://www.data.gouv.fr/fr/datasets/liste-des-radars-fixes-en-france/) — dataset page and `/api/2/datasets/liste-des-radars-fixes-en-france/`, `/api/2/datasets/6712583387af110196942793/resources/` (opened)
- [Radars automatiques (community)](https://www.data.gouv.fr/fr/datasets/radars-automatiques/) — `/api/2/datasets/radars-automatiques/` (opened)
- [Événements routiers — réseau non concédé](https://www.data.gouv.fr/fr/datasets/evenements-routiers-sur-le-reseau-routier-national-non-concede/) — dataset API + `content.xml` (opened)
- [Bison Futé — Accès aux données](https://www.bison-fute.gouv.fr/acces-aux-donnees.html) (opened)
- [Bison Futé — directive STI](https://www.bison-fute.gouv.fr/directive-sti.html) (opened)
- [Sytadin — info éditeur](https://www.sytadin.fr/pratique/info_editeur.html) (opened)
- [Météo-France Vigilance API (data.gouv dataservice)](https://www.data.gouv.fr/fr/dataservices/api-bulletin-vigilance/) (opened); archive `https://files.data.gouv.fr/meteofrance/data/vigilance/metropole/2026/12/19/050007/` (opened)
- [Overpass API](https://overpass-api.de/api/interpreter) (queried) — [Tag:highway=speed_camera](https://wiki.openstreetmap.org/wiki/Tag:highway%3Dspeed_camera) (opened)
- [Waze Data Feed](https://support.google.com/waze/partners/answer/10618035?hl=en) (opened); [Waze for Cities two-pager](https://web-assets.waze.com/cms/Waze%20for%20Cities-Two-Pager_DIGITAL_Final.pdf) (opened)
- [HERE Traffic API — incidents concepts](https://docs.here.com/traffic-api/docs/incidents-here-traffic-api-v7-concepts) (opened); HERE Limited Plan restrictions page (opened)
- [TomTom Traffic Incidents](https://docs.tomtom.com/traffic-api/documentation/tomtom-maps/v1/traffic-incidents/traffic-incidents-service) (search result; body not opened) — [TomTom pricing](https://docs.tomtom.com/pricing) (opened)
- [Mapbox Directions API](https://docs.mapbox.com/api/navigation/directions/) (opened)
- [Infotrafic](https://www.infotrafic.com/) (opened — JS shell only)
- [WzSabre / ExCam](https://wzsabre.rocks/) (opened; `/cameras`, `/cameras.download` HEAD, `wz_world.excam` probed)
