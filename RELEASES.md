# RadarWay Reskin — releases

This repository is a fork of the RadarWay base app
(`..\RadarWay`, tag `v0.8-hotfix-1`) that carries the **Waze × Google Maps UI redesign**.
The base app repository stays the pre-redesign baseline; every reskinned build is published here.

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
