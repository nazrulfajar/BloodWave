#!/usr/bin/env node
// Build src/waveui/components/icon_glyphs.blood from the SVG files exported
// from docs/design/BloodWave.figcraft into docs/design/icons/.
//
// Each icon's FigCraft vector bounds are its SVG viewBox minus the stroke
// padding in the export transform. Stroke paths stay strokes; filled paths are
// flattened and ear-clipped into triangles because pkg/ui canvas has tri_solid.

import fs from "node:fs";
import path from "node:path";

const root = path.resolve(import.meta.dirname, "..", "..");
const iconsDir = path.join(root, "docs", "design", "icons");
const outFile = path.join(root, "src", "waveui", "components", "icon_glyphs.blood");
const outJava = path.join(root, "platforms", "android", "GlyphPaths.java");

const ICONS = [
  ["Search", "search.svg"],
  ["Home", "home-filled.svg"],
  ["HomeOff", "home-outline.svg"],
  ["Library", "library.svg"],
  ["Queue", "queue.svg"],
  ["Sunset", "sunset.svg"],
  ["Headphones", "focus.svg"],
  ["Moon", "jazz.svg"],
  ["Mic", "indie.svg"],
  ["Prev", "prev.svg"],
  ["Next", "next.svg"],
  ["Play", "play.svg"],
  ["Pause", "pause.svg"],
  ["Rewind", "rewind-10.svg"],
  ["Forward", "forward-10.svg"],
  ["Lyrics", "lyrics.svg"],
  ["ChevronUp", "chevron-up.svg"],
  ["ChevronDown", "chevron-down.svg"],
  ["ChevronLeft", "chevron-left.svg"],
  ["ChevronRight", "chevron-right.svg"],
  ["ChevronSmall", "chevron-small.svg"],
  ["Close", "close.svg"],
  ["Heart", "heart.svg"],
  ["Device", "device.svg"],
  ["File", "file.svg"],
  ["Playlist", "playlist.svg"],
  ["Recent", "recent.svg"],
  ["Settings", "settings.svg"],
  ["Artist", "artist.svg"],
  ["Album", "album.svg"],
  ["Chart", "chart.svg"],
  ["Shuffle", "shuffle.svg"],
  ["Repeat", "repeat.svg"],
  ["Speaker", "speaker.svg"],
  ["SoundWaves", "sound-waves.svg"],
  ["Note", "note.svg"],
  ["Fade", "fade.svg"],
  ["Theme", "theme.svg"],
  ["Text", "text.svg"],
  ["Wifi", "wifi.svg"],
];

const round = (v) => {
  const r = Math.round(v * 1000) / 1000;
  return Object.is(r, -0) || r === 0 ? 0 : r;
};
const fmt = (v) => {
  const r = round(v);
  return Number.isInteger(r) ? r.toFixed(1) : String(r);
};

function parsePath(d) {
  const tokens = d.match(/[MLCQZmlcqz]|-?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?/g) ?? [];
  const cmds = [];
  let i = 0;
  while (i < tokens.length) {
    const c = tokens[i++];
    if (!/^[MLCQZmlcqz]$/.test(c)) throw new Error("unexpected token " + c + " in " + d);
    if (c === "Z" || c === "z") {
      cmds.push({ c: "Z" });
      continue;
    }
    const need = c === "M" || c === "L" || c === "m" || c === "l" ? 2 : c === "Q" || c === "q" ? 4 : 6;
    const nums = [];
    for (let k = 0; k < need; k++) {
      const t = tokens[i++];
      if (t === undefined || /^[A-Za-z]$/.test(t)) throw new Error("missing number in " + d);
      nums.push(parseFloat(t));
    }
    cmds.push({ c, nums });
  }
  return cmds;
}

function attr(text, name) {
  const m = text.match(new RegExp(name + '="([^"]*)"'));
  return m ? m[1] : null;
}

function parseSvg(file) {
  const text = fs.readFileSync(file, "utf8");
  const width = parseFloat(attr(text, "width"));
  const height = parseFloat(attr(text, "height"));
  const pathTags = [...text.matchAll(/<path\b([^>]*?)\/?>/g)].map((m) => m[1]);
  const paths = pathTags.map((tag) => {
    const transform = attr(tag, "transform") ?? "";
    const dm = transform.match(/matrix\(1 0 0 1 (-?[\d.]+) (-?[\d.]+)\)/);
    const tx = dm ? parseFloat(dm[1]) : 0;
    const ty = dm ? parseFloat(dm[2]) : 0;
    const d = attr(tag, "d");
    const fill = attr(tag, "fill");
    const stroke = attr(tag, "stroke");
    const swAttr = attr(tag, "stroke-width");
    const sw = swAttr ? parseFloat(swAttr) : 0;
    return {
      tx,
      ty,
      cmds: parsePath(d),
      filled: fill && fill !== "none",
      stroked: stroke && stroke !== "none",
      sw,
    };
  });
  const padX = paths[0]?.tx ?? 0;
  const padY = paths[0]?.ty ?? 0;
  for (const p of paths) {
    if (Math.abs(p.tx - padX) > 1e-6 || Math.abs(p.ty - padY) > 1e-6) {
      throw new Error("mixed transforms in " + file);
    }
  }
  return { width: round(width - 2 * padX), height: round(height - 2 * padY), padX, padY, paths };
}

// Convert one parsed path (already in SVG-export coordinates) into segments in
// FigCraft vector-bound coordinates.
function toSegments(pathInfo) {
  const { cmds, tx, ty } = pathInfo;
  const P = (x, y) => [round(x), round(y)];
  const subpaths = [];
  let sub = null;
  let cur = null;
  const startSub = (pt) => {
    sub = { start: pt, segments: [], closed: false };
    subpaths.push(sub);
    cur = pt;
  };
  for (const cmd of cmds) {
    const n = cmd.nums;
    switch (cmd.c) {
      case "M":
        startSub(P(n[0], n[1]));
        break;
      case "L": {
        if (!sub) throw new Error("L without M");
        const pt = P(n[0], n[1]);
        sub.segments.push({ type: "line", from: cur, to: pt });
        cur = pt;
        break;
      }
      case "Q": {
        if (!sub) throw new Error("Q without M");
        const q = P(n[0], n[1]);
        const pt = P(n[2], n[3]);
        sub.segments.push({ type: "quad", from: cur, c1: q, to: pt });
        cur = pt;
        break;
      }
      case "C": {
        if (!sub) throw new Error("C without M");
        const a = P(n[0], n[1]);
        const b = P(n[2], n[3]);
        const pt = P(n[4], n[5]);
        sub.segments.push({ type: "cubic", from: cur, c1: a, c2: b, to: pt });
        cur = pt;
        break;
      }
      case "Z": {
        if (!sub) throw new Error("Z without M");
        sub.closed = true;
        if (Math.hypot(cur[0] - sub.start[0], cur[1] - sub.start[1]) > 1e-4) {
          sub.segments.push({ type: "line", from: cur, to: sub.start });
        }
        cur = sub.start;
        break;
      }
      default:
        throw new Error("unsupported command " + cmd.c);
    }
  }
  return subpaths;
}

function flattenSubpath(sub, tolerance = 0.02) {
  const pts = [sub.start];
  const push = (p) => {
    const last = pts[pts.length - 1];
    if (Math.hypot(p[0] - last[0], p[1] - last[1]) > 1e-5) pts.push(p);
  };
  const flattenQuad = (p0, p1, p2, depth) => {
    const mx = (p0[0] + p2[0]) * 0.5 - p1[0];
    const my = (p0[1] + p2[1]) * 0.5 - p1[1];
    const flat = Math.hypot(mx, my);
    if (depth >= 8 || flat <= tolerance) {
      push(p2);
      return;
    }
    const a = [(p0[0] + p1[0]) * 0.5, (p0[1] + p1[1]) * 0.5];
    const b = [(p1[0] + p2[0]) * 0.5, (p1[1] + p2[1]) * 0.5];
    const m = [(a[0] + b[0]) * 0.5, (a[1] + b[1]) * 0.5];
    flattenQuad(p0, a, m, depth + 1);
    flattenQuad(m, b, p2, depth + 1);
  };
  const flattenCubic = (p0, p1, p2, p3, depth) => {
    const dx = p3[0] - 3 * p2[0] + 3 * p1[0] - p0[0];
    const dy = p3[1] - 3 * p2[1] + 3 * p1[1] - p0[1];
    const flat = Math.max(Math.abs(dx), Math.abs(dy)) / 6;
    if (depth >= 8 || flat <= tolerance) {
      push(p3);
      return;
    }
    const a = [(p0[0] + p1[0]) * 0.5, (p0[1] + p1[1]) * 0.5];
    const b = [(p1[0] + p2[0]) * 0.5, (p1[1] + p2[1]) * 0.5];
    const c = [(p2[0] + p3[0]) * 0.5, (p2[1] + p3[1]) * 0.5];
    const d = [(a[0] + b[0]) * 0.5, (a[1] + b[1]) * 0.5];
    const e = [(b[0] + c[0]) * 0.5, (b[1] + c[1]) * 0.5];
    const m = [(d[0] + e[0]) * 0.5, (d[1] + e[1]) * 0.5];
    flattenCubic(p0, a, d, m, depth + 1);
    flattenCubic(m, e, c, p3, depth + 1);
  };
  for (const seg of sub.segments) {
    if (seg.type === "line") push(seg.to);
    else if (seg.type === "quad") flattenQuad(seg.from, seg.c1, seg.to, 0);
    else flattenCubic(seg.from, seg.c1, seg.c2, seg.to, 0);
  }
  if (pts.length > 1) {
    const first = pts[0];
    const last = pts[pts.length - 1];
    if (Math.hypot(first[0] - last[0], first[1] - last[1]) < 1e-5) pts.pop();
  }
  return pts;
}

function signedArea(poly) {
  let a = 0;
  for (let i = 0; i < poly.length; i++) {
    const p = poly[i];
    const q = poly[(i + 1) % poly.length];
    a += p[0] * q[1] - q[0] * p[1];
  }
  return a * 0.5;
}

function cross(a, b, c) {
  return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
}

function pointInTri(p, a, b, c) {
  const d1 = cross(a, b, p);
  const d2 = cross(b, c, p);
  const d3 = cross(c, a, p);
  const hasNeg = d1 < -1e-9 || d2 < -1e-9 || d3 < -1e-9;
  const hasPos = d1 > 1e-9 || d2 > 1e-9 || d3 > 1e-9;
  return !(hasNeg && hasPos);
}

function triangulate(poly) {
  if (poly.length < 3) return [];
  let pts = poly.slice();
  if (signedArea(pts) < 0) pts.reverse();
  const tris = [];
  let guard = 0;
  while (pts.length > 3 && guard++ < 4000) {
    let clipped = false;
    for (let i = 0; i < pts.length; i++) {
      const a = pts[(i - 1 + pts.length) % pts.length];
      const b = pts[i];
      const c = pts[(i + 1) % pts.length];
      if (cross(a, b, c) <= 1e-7) continue;
      let ear = true;
      for (let j = 0; j < pts.length; j++) {
        const p = pts[j];
        if (p === a || p === b || p === c) continue;
        if (pointInTri(p, a, b, c)) {
          ear = false;
          break;
        }
      }
      if (!ear) continue;
      tris.push([a, b, c]);
      pts.splice(i, 1);
      clipped = true;
      break;
    }
    if (!clipped) break;
  }
  if (pts.length === 3 && Math.abs(cross(pts[0], pts[1], pts[2])) > 1e-7) tris.push(pts);
  return tris;
}

function figmaCmds(cmds) {
  return cmds.map((cmd) => {
    if (cmd.c === "Z") return { c: "Z" };
    return { c: cmd.c, nums: cmd.nums.map((v) => round(v)) };
  });
}

function buildIcon(name, file) {
  const svg = parseSvg(path.join(iconsDir, file));
  const strokeLines = [];
  const fillTris = [];
  let strokeWidth = 0;
  let hasStroke = false;
  let hasFill = false;
  let javaCmds = null;
  for (const p of svg.paths) {
    const shifted = figmaCmds(p.cmds);
    if (javaCmds === null) {
      javaCmds = shifted;
    } else if (JSON.stringify(javaCmds) !== JSON.stringify(shifted)) {
      throw new Error("different fill and stroke paths in " + file);
    }
    if (p.filled) {
      hasFill = true;
      for (const sub of toSegments(p)) {
        const poly = flattenSubpath(sub);
        for (const t of triangulate(poly)) fillTris.push(t);
      }
    }
    if (p.stroked) {
      hasStroke = true;
      strokeWidth = p.sw || strokeWidth;
      for (const sub of toSegments(p)) {
        for (const seg of sub.segments) {
          if (seg.type === "line") strokeLines.push("line", seg.from, seg.to);
          else if (seg.type === "quad") strokeLines.push("quad", seg.from, seg.c1, seg.to);
          else strokeLines.push("cubic", seg.from, seg.c1, seg.c2, seg.to);
        }
      }
    }
  }
  return {
    enumName: name,
    fn: "ic_paint_fig_" + name.replace(/([a-z0-9])([A-Z])/g, "$1_$2").toLowerCase(),
    width: svg.width,
    height: svg.height,
    strokeWidth,
    hasStroke,
    hasFill,
    strokeLines,
    fillTris,
    javaCmds,
  };
}

function emitIcon(icon) {
  const lines = [];
  lines.push("fn " + icon.fn + "(mut c: ui.canvas.Ctx, sx: f32, sy: f32, ink: ui.Color) {");
  if (icon.hasFill) {
    const flat = [];
    for (const t of icon.fillTris) for (const p of t) flat.push(fmt(p[0]), fmt(p[1]));
    lines.push("    let tris: Vec<f32> = [");
    for (let i = 0; i < flat.length; i += 12) {
      lines.push("        " + flat.slice(i, i + 12).join(", ") + ",");
    }
    lines.push("    ]");
    lines.push("    ic_glyph_tris(mut c, tris, sx, sy, ink)");
  }
  if (icon.hasStroke) {
    lines.push("    let st = ic_st(ink, " + fmt(icon.strokeWidth) + ")");
    for (let i = 0; i < icon.strokeLines.length; ) {
      const type = icon.strokeLines[i++];
      const pt = (p) => "ic_glyph_pt(sx, sy, " + fmt(p[0]) + ", " + fmt(p[1]) + ")";
      if (type === "line") {
        const a = icon.strokeLines[i++];
        const b = icon.strokeLines[i++];
        lines.push("    c.line(" + pt(a) + ", " + pt(b) + ", st)");
      } else if (type === "quad") {
        const a = icon.strokeLines[i++];
        const b = icon.strokeLines[i++];
        const c = icon.strokeLines[i++];
        lines.push("    c.quad_bezier(" + pt(a) + ", " + pt(b) + ", " + pt(c) + ", st)");
      } else {
        const a = icon.strokeLines[i++];
        const b = icon.strokeLines[i++];
        const c = icon.strokeLines[i++];
        const d = icon.strokeLines[i++];
        lines.push("    c.cubic_bezier(" + pt(a) + ", " + pt(b) + ", " + pt(c) + ", " + pt(d) + ", st)");
      }
    }
  }
  lines.push("}");
  return lines.join("\n");
}

const JAVA_ICONS = [
  ["SEARCH", "Search"],
  ["HOME", "Home"],
  ["HOME_OUTLINE", "HomeOff"],
  ["LIBRARY", "Library"],
  ["QUEUE", "Queue"],
  ["SUNSET", "Sunset"],
  ["HEADPHONES", "Headphones"],
  ["MOON", "Moon"],
  ["MIC", "Mic"],
  ["PREV", "Prev"],
  ["NEXT", "Next"],
  ["PLAY", "Play"],
  ["PAUSE", "Pause"],
  ["REWIND", "Rewind"],
  ["FORWARD", "Forward"],
  ["LYRICS", "Lyrics"],
  ["CHEV_UP", "ChevronUp"],
  ["CHEV_DOWN", "ChevronDown"],
  ["CHEV_LEFT", "ChevronLeft"],
  ["CHEV_RIGHT", "ChevronSmall"],
  ["CLOSE", "Close"],
  ["HEART", "Heart"],
  ["DEVICE", "Device"],
  ["PLAYLIST", "Playlist"],
  ["RECENT", "Recent"],
  ["SETTINGS", "Settings"],
  ["ARTIST", "Artist"],
  ["ALBUM", "Album"],
  ["CHART", "Chart"],
  ["FILE", "File"],
  ["SHUFFLE", "Shuffle"],
  ["REPEAT", "Repeat"],
  ["NOTE", "Note"],
  ["FADE", "Fade"],
  ["THEME", "Theme"],
  ["TEXT", "Text"],
  ["WIFI", "Wifi"],
];

const icons = ICONS.map(([name, file]) => buildIcon(name, file));
for (const icon of icons) {
  if (icon.fillTris.length > 120) {
    throw new Error(icon.enumName + " emits " + icon.fillTris.length + " triangles (canvas limit 128)");
  }
  if (icon.fillTris.length > 0) {
    console.log(icon.enumName + ": width=" + icon.width + " height=" + icon.height + " triangles=" + icon.fillTris.length + " stroke=" + icon.strokeWidth);
  }
}

const out = [];
out.push("namespace bloodwave");
out.push("");
out.push("// Generated by scripts/design/build_waveui_icons.mjs from docs/design/icons/*.svg.");
out.push("// Coordinates use FigCraft vector bounds (export viewBox minus stroke padding).");
out.push("");
out.push("fn ic_glyph_pt(sx: f32, sy: f32, x: f32, y: f32) -> ui.canvas.Pt {");
out.push("    ui.canvas.Pt.new(x * sx, y * sy)");
out.push("}");
out.push("");
out.push("fn ic_glyph_tris(mut c: ui.canvas.Ctx, tris: Vec<f32>, sx: f32, sy: f32, ink: ui.Color) {");
out.push("    let i = 0u64");
out.push("    while i + 5u64 < tris.len() {");
out.push("        let a = ui.canvas.Pt.new(tris[i] * sx, tris[i + 1u64] * sy)");
out.push("        let b = ui.canvas.Pt.new(tris[i + 2u64] * sx, tris[i + 3u64] * sy)");
out.push("        let d = ui.canvas.Pt.new(tris[i + 4u64] * sx, tris[i + 5u64] * sy)");
out.push("        c.tri_solid(a, b, d, ink, 0u32)");
out.push("        i += 6u64");
out.push("    }");
out.push("}");
out.push("");
for (const icon of icons) {
  out.push(emitIcon(icon));
  out.push("");
}
out.push("fn bw_fig_icon_w(k: BwIcon) -> f32 {");
out.push("    match k {");
for (const icon of icons) out.push("        ." + icon.enumName + " => " + fmt(icon.width) + ",");
out.push("        _ => 0.0,");
out.push("    }");
out.push("}");
out.push("");
out.push("fn bw_fig_icon_h(k: BwIcon) -> f32 {");
out.push("    match k {");
for (const icon of icons) out.push("        ." + icon.enumName + " => " + fmt(icon.height) + ",");
out.push("        _ => 0.0,");
out.push("    }");
out.push("}");
out.push("");
out.push("fn ic_paint_fig(mut c: ui.canvas.Ctx, kind: BwIcon, sx: f32, sy: f32, ink: ui.Color) {");
out.push("    match kind {");
for (const icon of icons) out.push("        ." + icon.enumName + " => " + icon.fn + "(mut c, sx, sy, ink),");
out.push("        _ => {},");
out.push("    }");
out.push("}");
out.push("");

fs.writeFileSync(outFile, out.join("\n"), "utf8");
console.log("wrote " + path.relative(root, outFile) + " (" + icons.length + " icons)");

const javaOut = [];
javaOut.push("package com.nazrulfajar.bloodwave;");
javaOut.push("");
javaOut.push("import android.graphics.Canvas;");
javaOut.push("import android.graphics.Paint;");
javaOut.push("import android.graphics.Path;");
javaOut.push("");
javaOut.push("/** Vektor ikon FigCraft; dibangkitkan dari docs/design/icons/*.svg. */");
javaOut.push("final class GlyphPaths {");
javaOut.push("    private GlyphPaths() {}");
javaOut.push("");
javaOut.push("    static void draw(Canvas c, int kind, Paint stroke, Paint fill, Path path) {");
javaOut.push("        switch (kind) {");
for (const [javaName, enumName] of JAVA_ICONS) {
  javaOut.push("            case GlyphView." + javaName + ":");
  javaOut.push("                draw" + enumName + "(c, stroke, fill, path);");
  javaOut.push("                break;");
}
javaOut.push("            default:");
javaOut.push("                break;");
javaOut.push("        }");
javaOut.push("    }");
javaOut.push("");
const byEnum = new Map(icons.map((icon) => [icon.enumName, icon]));
for (const [javaName, enumName] of JAVA_ICONS) {
  const icon = byEnum.get(enumName);
  const ox = (24 - icon.width) * 0.5;
  const oy = (24 - icon.height) * 0.5;
  javaOut.push("    private static void draw" + enumName + "(Canvas c, Paint stroke, Paint fill, Path path) {");
  javaOut.push("        c.save();");
  javaOut.push("        c.translate(" + fmt(ox) + "f, " + fmt(oy) + "f);");
  javaOut.push("        path.reset();");
  for (const cmd of icon.javaCmds) {
    const n = cmd.nums;
    const point = (i) => fmt(n[i]) + "f, " + fmt(n[i + 1]) + "f";
    if (cmd.c === "M") javaOut.push("        path.moveTo(" + point(0) + ");");
    else if (cmd.c === "L") javaOut.push("        path.lineTo(" + point(0) + ");");
    else if (cmd.c === "Q") javaOut.push("        path.quadTo(" + point(0) + ", " + point(2) + ");");
    else if (cmd.c === "C") javaOut.push("        path.cubicTo(" + point(0) + ", " + point(2) + ", " + point(4) + ");");
    else if (cmd.c === "Z") javaOut.push("        path.close();");
  }
  if (icon.hasStroke) {
    javaOut.push("        stroke.setStrokeWidth(" + fmt(icon.strokeWidth) + "f);");
  }
  if (icon.hasFill) javaOut.push("        c.drawPath(path, fill);");
  if (icon.hasStroke) javaOut.push("        c.drawPath(path, stroke);");
  javaOut.push("        c.restore();");
  javaOut.push("    }");
  javaOut.push("");
}
javaOut.push("}");
javaOut.push("");
fs.writeFileSync(outJava, javaOut.join("\n"), "utf8");
console.log("wrote " + path.relative(root, outJava) + " (" + JAVA_ICONS.length + " icons)");
