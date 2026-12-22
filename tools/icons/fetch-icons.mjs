#!/usr/bin/env node
// Downloads the open icon sets RadarWay uses and converts them into Kotlin path tables:
//
//  - Incident icons (one per AlertType): Lucide (https://lucide.dev, ISC licence).
//  - Navigation manoeuvre icons: Material Symbols Outlined (Apache-2.0).
//
// Outputs:
//  - design/incident-icons/<slug>.svg            (our copies, licence headers kept)
//  - design/maneuver-icons/<name>.svg
//  - app/src/main/java/com/radarway/app/ui/IncidentIconPaths.kt
//  - app/src/main/java/com/radarway/app/ui/ManeuverIconPaths.kt
//
// Run: node tools/icons/fetch-icons.mjs

import fs from "node:fs";
import path from "node:path";

const LUCIDE_TAG = "0.545.0";
const LUCIDE_BASE = `https://unpkg.com/lucide-static@${LUCIDE_TAG}/icons/`;
const MATERIAL_BASE =
  "https://raw.githubusercontent.com/google/material-design-icons/master/symbols/web/";

/** AlertType enum name -> [lucide icon name, file slug]. */
const INCIDENT_ICONS = {
  POLICE_VISIBLE: ["siren", "police_visible"],
  POLICE_HIDING: ["binoculars", "police_hiding"],
  ACCIDENT_MINOR: ["car-front", "accident_minor"],
  ACCIDENT_MAJOR: ["circle-alert", "accident_major"],
  HAZARD_ON_ROAD: ["triangle-alert", "hazard_on_road"],
  HAZARD_ON_SHOULDER: ["traffic-cone", "hazard_on_shoulder"],
  HAZARD_WEATHER: ["cloud-alert", "hazard_weather"],
  HAZARD_ON_ROAD_OBJECT: ["package", "hazard_on_road_object"],
  HAZARD_ON_ROAD_POT_HOLE: ["circle-dashed", "hazard_on_road_pot_hole"],
  HAZARD_ON_ROAD_ROAD_KILL: ["rabbit", "hazard_on_road_road_kill"],
  HARARD_ON_ROAD_CAR_STOPPED: ["car", "hazard_on_road_car_stopped"],
  HAZARD_ON_SHOULDER_CAR_STOPPED: ["truck", "hazard_on_shoulder_car_stopped"],
  HAZARD_ON_SHOULDER_ANIMALS: ["paw-print", "hazard_on_shoulder_animals"],
  HAZARD_ON_SHOULDER_MISSING_SIGN: ["signpost", "hazard_on_shoulder_missing_sign"],
  HAZARD_WEATHER_FOG: ["cloud-fog", "hazard_weather_fog"],
  HAZARD_WEATHER_HAIL: ["cloud-hail", "hazard_weather_hail"],
  HAZARD_WEATHER_HEAVY_RAIN: ["cloud-rain", "hazard_weather_heavy_rain"],
  HAZARD_WEATHER_HEAVY_SNOW: ["cloud-snow", "hazard_weather_heavy_snow"],
  HAZARD_WEATHER_FLOOD: ["waves", "hazard_weather_flood"],
  HAZARD_WEATHER_MONSOON: ["cloud-rain-wind", "hazard_weather_monsoon"],
  HAZARD_WEATHER_TORNADO: ["tornado", "hazard_weather_tornado"],
  HAZARD_WEATHER_HEAT_WAVE: ["thermometer-sun", "hazard_weather_heat_wave"],
  HAZARD_WEATHER_HURRICANE: ["wind", "hazard_weather_hurricane"],
  HAZARD_WEATHER_FREEZING_RAIN: ["cloud-drizzle", "hazard_weather_freezing_rain"],
  HARARD_ON_ROAD_LANE_CLOSED: ["ban", "hazard_on_road_lane_closed"],
  HAZARD_ON_ROAD_OIL: ["droplet", "hazard_on_road_oil"],
  HAZARD_ON_ROAD_ICE: ["snowflake", "hazard_on_road_ice"],
  HAZRAD_ON_ROAD_CONSTRUCTION: ["construction", "hazard_on_road_construction"],
  FIXED_CAMERA: ["cctv", "fixed_camera"],
  MOBILE_CAMERA: ["camera", "mobile_camera"],
  END_OF_TAILBACK: ["list-end", "end_of_tailback"],
  UNKNOWN: ["circle-help", "unknown"],
};

/** Extra named glyphs used by the UI (Lucide names -> key). */
const EXTRA_GLYPHS = {
  NAVIGATE: "navigation",
  SETTINGS: "settings",
  RECENTER: "locate-fixed",
  REPORT: "megaphone",
  BELL: "bell-ring",
  GAUGE: "gauge",
  ROUTE: "route",
  MAP: "map",
  SIREN: "siren",
  INFO: "info",
  SLIDERS: "sliders-horizontal",
  CHEVRON: "chevron-down",
  CLOSE: "x",
  PLUS: "plus",
  MINUS: "minus",
  REFRESH: "refresh-cw",
  SOUND: "volume-2",
  MUTE: "volume-x",
  CHECK: "check",
};

/** Valhalla manoeuvre type -> Material Symbols name. */
const MANEUVER_ICONS = {
  0: ["straight", "straight"],
  1: ["radio_button_checked", "start"],
  2: ["radio_button_checked", "start_right"],
  3: ["radio_button_checked", "start_left"],
  4: ["flag", "destination"],
  5: ["flag", "destination_right"],
  6: ["flag", "destination_left"],
  7: ["straight", "becomes"],
  8: ["straight", "continue"],
  9: ["turn_slight_right", "slight_right"],
  10: ["turn_right", "right"],
  11: ["turn_sharp_right", "sharp_right"],
  12: ["u_turn_right", "u_turn_right"],
  13: ["u_turn_left", "u_turn_left"],
  14: ["turn_sharp_left", "sharp_left"],
  15: ["turn_left", "left"],
  16: ["turn_slight_left", "slight_left"],
  17: ["straight", "ramp_straight"],
  18: ["ramp_right", "ramp_right"],
  19: ["ramp_left", "ramp_left"],
  20: ["ramp_right", "exit_right"],
  21: ["ramp_left", "exit_left"],
  22: ["straight", "stay_straight"],
  23: ["turn_right", "stay_right"],
  24: ["turn_left", "stay_left"],
  25: ["merge", "merge"],
  26: ["roundabout_right", "roundabout_enter"],
  27: ["roundabout_right", "roundabout_exit"],
  37: ["merge", "merge_right"],
  38: ["merge", "merge_left"],
};

// ---------------------------------------------------------------------------------------------
// SVG -> path data
// ---------------------------------------------------------------------------------------------

const K = 0.5522847498;
const f = (n) => Math.round(n * 100) / 100;

function circlePath(cx, cy, r) {
  const k = r * K;
  return (
    `M${f(cx - r)} ${f(cy)}C${f(cx - r)} ${f(cy - k)} ${f(cx - k)} ${f(cy - r)} ${f(cx)} ${f(cy - r)}` +
    `C${f(cx + k)} ${f(cy - r)} ${f(cx + r)} ${f(cy - k)} ${f(cx + r)} ${f(cy)}` +
    `C${f(cx + r)} ${f(cy + k)} ${f(cx + k)} ${f(cy + r)} ${f(cx)} ${f(cy + r)}` +
    `C${f(cx - k)} ${f(cy + r)} ${f(cx - r)} ${f(cy + k)} ${f(cx - r)} ${f(cy)}Z`
  );
}
function ellipsePath(cx, cy, rx, ry) {
  const kx = rx * K;
  const ky = ry * K;
  return (
    `M${f(cx - rx)} ${f(cy)}C${f(cx - rx)} ${f(cy - ky)} ${f(cx - kx)} ${f(cy - ry)} ${f(cx)} ${f(cy - ry)}` +
    `C${f(cx + kx)} ${f(cy - ry)} ${f(cx + rx)} ${f(cy - ky)} ${f(cx + rx)} ${f(cy)}` +
    `C${f(cx + rx)} ${f(cy + ky)} ${f(cx + kx)} ${f(cy + ry)} ${f(cx)} ${f(cy + ry)}` +
    `C${f(cx - kx)} ${f(cy + ry)} ${f(cx - rx)} ${f(cy + ky)} ${f(cx - rx)} ${f(cy)}Z`
  );
}
function rectPath(x, y, w, h, rx) {
  const r = Math.min(rx || 0, w / 2, h / 2);
  if (r <= 0) return `M${f(x)} ${f(y)}H${f(x + w)}V${f(y + h)}H${f(x)}Z`;
  const k = r * (1 - K);
  return (
    `M${f(x + r)} ${f(y)}H${f(x + w - r)}C${f(x + w - k)} ${f(y)} ${f(x + w)} ${f(y + k)} ${f(x + w)} ${f(y + r)}` +
    `V${f(y + h - r)}C${f(x + w)} ${f(y + h - k)} ${f(x + w - k)} ${f(y + h)} ${f(x + w - r)} ${f(y + h)}` +
    `H${f(x + r)}C${f(x + k)} ${f(y + h)} ${f(x)} ${f(y + h - k)} ${f(x)} ${f(y + h - r)}` +
    `V${f(y + r)}C${f(x)} ${f(y + k)} ${f(x + k)} ${f(y)} ${f(x + r)} ${f(y)}Z`
  );
}
function pointsToPath(points, close) {
  const pts = points
    .trim()
    .split(/[\s,]+/)
    .map(Number)
    .filter((n) => Number.isFinite(n));
  if (pts.length < 4) return "";
  let d = `M${pts[0]} ${pts[1]}`;
  for (let i = 2; i + 1 < pts.length; i += 2) d += `L${pts[i]} ${pts[i + 1]}`;
  return close ? d + "Z" : d;
}
function attr(tag, name) {
  const m = tag.match(new RegExp(`\\b${name}="([^"]*)"`));
  return m ? m[1] : null;
}

/** Extracts every drawable element of a 24x24 SVG as a list of path data strings. */
function svgToPaths(svg) {
  const out = [];
  // Strip comments and the opening/closing <svg> tags.
  const body = svg.replace(/<!--[\s\S]*?-->/g, "");
  const elements = body.match(/<(path|circle|ellipse|rect|line|polyline|polygon)\b[^>]*\/?>/g) || [];
  for (const el of elements) {
    const tag = el.match(/^<(\w+)/)[1];
    if (tag === "path") {
      const d = attr(el, "d");
      if (d) out.push(d.trim());
    } else if (tag === "circle") {
      out.push(circlePath(Number(attr(el, "cx")), Number(attr(el, "cy")), Number(attr(el, "r"))));
    } else if (tag === "ellipse") {
      out.push(
        ellipsePath(
          Number(attr(el, "cx")),
          Number(attr(el, "cy")),
          Number(attr(el, "rx")),
          Number(attr(el, "ry"))
        )
      );
    } else if (tag === "rect") {
      out.push(
        rectPath(
          Number(attr(el, "x") || 0),
          Number(attr(el, "y") || 0),
          Number(attr(el, "width")),
          Number(attr(el, "height")),
          Number(attr(el, "rx") || 0)
        )
      );
    } else if (tag === "line") {
      out.push(
        `M${attr(el, "x1")} ${attr(el, "y1")}L${attr(el, "x2")} ${attr(el, "y2")}`
      );
    } else if (tag === "polyline" || tag === "polygon") {
      const d = pointsToPath(attr(el, "points") || "", tag === "polygon");
      if (d) out.push(d);
    }
  }
  return out.map((d) => d.replace(/\s+/g, " ").trim()).filter(Boolean);
}

async function fetchText(url) {
  const r = await fetch(url, { headers: { "User-Agent": "RadarWay icon builder" } });
  if (!r.ok) throw new Error(`${r.status} for ${url}`);
  return r.text();
}

const ktString = (s) => s.replace(/\\/g, "\\\\").replace(/"/g, '\\"').replace(/\$/g, "\\$");

function writeFileEnsured(file, text) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, text);
}

async function main() {
  const designIncidents = "design/incident-icons";
  const designManeuvers = "design/maneuver-icons";
  fs.mkdirSync(designIncidents, { recursive: true });
  fs.mkdirSync(designManeuvers, { recursive: true });

  // ---- incident icons (Lucide, stroke style) ------------------------------------------------
  const incidentRows = [];
  for (const [enumName, [lucide, slug]] of Object.entries(INCIDENT_ICONS)) {
    const svg = await fetchText(`${LUCIDE_BASE}${lucide}.svg`);
    const paths = svgToPaths(svg);
    if (paths.length === 0) throw new Error(`no paths in lucide ${lucide}`);
    const body = paths
      .map(
        (d) =>
          `  <path d="${d}" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>`
      )
      .join("\n");
    writeFileEnsured(
      path.join(designIncidents, `${slug}.svg`),
      `<!-- RadarWay incident icon "${slug}" — Lucide "${lucide}" (v${LUCIDE_TAG}, ISC licence) -->\n` +
        `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="48" height="48" fill="none">\n${body}\n</svg>\n`
    );
    incidentRows.push(
      `        AlertType.${enumName} to listOf(${paths
        .map((d) => `IconPath("${ktString(d)}")`)
        .join(", ")})`
    );
    console.log(`incident ${enumName.padEnd(32)} <- lucide:${lucide} (${paths.length} paths)`);
  }

  // extras (stroke glyphs used by HUD buttons)
  const extraRows = [];
  for (const [key, lucide] of Object.entries(EXTRA_GLYPHS)) {
    const svg = await fetchText(`${LUCIDE_BASE}${lucide}.svg`);
    const paths = svgToPaths(svg);
    const body = paths
      .map(
        (d) =>
          `  <path d="${d}" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>`
      )
      .join("\n");
    writeFileEnsured(
      path.join(designManeuvers, `lucide_${lucide}.svg`),
      `<!-- Lucide "${lucide}" (v${LUCIDE_TAG}, ISC licence) -->\n<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="48" height="48" fill="none">\n${body}\n</svg>\n`
    );
    extraRows.push(
      `        "${key}" to listOf(${paths.map((d) => `IconPath("${ktString(d)}")`).join(", ")})`
    );
    console.log(`extra    ${key.padEnd(32)} <- lucide:${lucide} (${paths.length} paths)`);
  }

  const incidentKotlin = `package com.radarway.app.ui

import com.radarway.app.core.AlertType

/**
 * One drawing operation of an icon: SVG path data in a 24×24 viewport. [filled] ops are filled
 * shapes (Material Symbols); non-filled ops are drawn with a 2-unit round-capped stroke (Lucide).
 */
internal data class IconPath(val data: String, val filled: Boolean = false)

/**
 * Generated by \`tools/icons/fetch-icons.mjs\` — do not edit by hand.
 * Source SVGs: \`design/incident-icons/<slug>.svg\`. One Lucide icon per [AlertType] (ISC licence).
 */
internal object IncidentIconPaths {
    val BY_TYPE: Map<AlertType, List<IconPath>> = mapOf(
${incidentRows.join(",\n")}
    )

    /** SVG file slug per type (matches \`design/incident-icons/<slug>.svg\`). */
    val SLUGS: Map<AlertType, String> = mapOf(
${Object.entries(INCIDENT_ICONS)
  .map(([n, [, slug]]) => `        AlertType.${n} to "${slug}"`)
  .join(",\n")}
    )
}

/** Stroke glyphs for HUD buttons (Lucide, ISC licence). Keys: NAVIGATE, SETTINGS, RECENTER, REPORT. */
internal object AppGlyphPaths {
    val BY_NAME: Map<String, List<IconPath>> = mapOf(
${extraRows.join(",\n")}
    )
}
`;
  writeFileEnsured("app/src/main/java/com/radarway/app/ui/IncidentIconPaths.kt", incidentKotlin);

  // ---- manoeuvre icons (Material Symbols Outlined, filled) ---------------------------------
  const maneuvers = {};
  const usedSymbols = new Map();
  for (const [type, [symbol, slug]] of Object.entries(MANEUVER_ICONS)) {
    if (!usedSymbols.has(symbol)) {
      const url = `${MATERIAL_BASE}${symbol}/materialsymbolsoutlined/${symbol}_24px.svg`;
      const svg = await fetchText(url);
      const paths = svgToPaths(svg);
      if (paths.length === 0) throw new Error(`no paths in material ${symbol}`);
      usedSymbols.set(symbol, paths);
      const body = paths.map((d) => `  <path d="${d}" fill="currentColor"/>`).join("\n");
      writeFileEnsured(
        path.join(designManeuvers, `${symbol}.svg`),
        `<!-- Material Symbols Outlined "${symbol}" (Apache-2.0, Google) -->\n` +
          // Material Symbols path data is in a 960×960 viewport with Y from -960 to 0.
          `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 -960 960 960" width="48" height="48" fill="none">\n${body}\n</svg>\n`
      );
      console.log(`maneuver symbol ${symbol} <- ${paths.length} path(s)`);
    }
    maneuvers[type] = { slug, paths: usedSymbols.get(symbol) };
  }

  const maneuverRows = Object.entries(maneuvers).map(
    ([type, { paths }]) =>
      `        ${type} to listOf(${paths.map((d) => `IconPath("${ktString(d)}", filled = true)`).join(", ")})`
  );
  const symbolRows = [...usedSymbols.entries()].map(
    ([symbol, paths]) =>
      `        "${symbol}" to listOf(${paths.map((d) => `IconPath("${ktString(d)}", filled = true)`).join(", ")})`
  );

  const maneuverKotlin = `package com.radarway.app.ui

/**
 * Generated by \`tools/icons/fetch-icons.mjs\` — do not edit by hand.
 * Navigation manoeuvre glyphs: Material Symbols Outlined (Apache-2.0), keyed by Valhalla
 * manoeuvre type (see [ManeuverType]). Source SVGs: \`design/maneuver-icons/<symbol>.svg\`.
 */
internal object ManeuverIconPaths {
    val BY_TYPE: Map<Int, List<IconPath>> = mapOf(
${maneuverRows.join(",\n")}
    )

    /** Every Material Symbols glyph used, by symbol name. */
    val BY_SYMBOL: Map<String, List<IconPath>> = mapOf(
${symbolRows.join(",\n")}
    )
}
`;
  writeFileEnsured("app/src/main/java/com/radarway/app/ui/ManeuverIconPaths.kt", maneuverKotlin);
  console.log(
    `done: ${incidentRows.length} incident icons, ${extraRows.length} UI glyphs, ${Object.keys(maneuvers).length} manoeuvre mappings (${usedSymbols.size} Material symbols)`
  );
}

main().catch((e) => {
  console.error("icon build failed:", e);
  process.exit(1);
});
