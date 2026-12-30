"use strict";
// Turns Figma frames into Weft screens. The first part only reads plain objects, so test.js can run it without Figma; the last part talks to Figma.
// Figma runs this file as it is. It does not know newer syntax such as ?. or ??, and test.js checks for that.

const SHAPES = ["VECTOR", "STAR", "POLYGON", "BOOLEAN_OPERATION", "RECTANGLE", "ELLIPSE", "LINE"];
const CURVES = ["VECTOR", "STAR", "POLYGON", "BOOLEAN_OPERATION"];
const LONGEST_PATH = 20000; // characters; a larger drawing travels better as a picture

const round = (n) => Math.round(n * 100) / 100;
const shown = (n) => n.visible !== false && !!n.absoluteBoundingBox;
const kids = (n) => (n.children || []).filter(shown);
const box = (n) => n.absoluteBoundingBox;
const words = (name) => name.replace(/([a-z0-9])([A-Z])/g, "$1 $2").toLowerCase().split(/[^a-z0-9]+/).filter(Boolean);
const slug = (name) => words(name).join("-").slice(0, 80) || "screen";
const camel = (name) => words(name).map((w, i) => i ? w[0].toUpperCase() + w.slice(1) : w).join("").replace(/^(\d)/, "n$1");
/** Names for a color variable, best first. "Text/Default/Default" is "text", because many colors of a design system end in "Default". */
function colorNames(name) {
  const path = name.split("/").map((p) => words(p).join(" ")).filter((p) => p && !/^(colou?rs?|default|base|palette|semantic|primitives?|tokens?)$/.test(p));
  const last = path[path.length - 1] || name, vague = path.length > 1 && (/^(default|base)$/i.test(name.split("/").pop().trim()) || /^(secondary|tertiary|subtle|muted|strong|hover|pressed|active|disabled|main|light|dark|\d+)$/.test(last));
  const full = camel(path.join(" ")); return vague ? [full] : [camel(last), full];
}
/** A name that Figma made up says nothing to a screen reader. */
const given = (name) => /^(frame|group|rectangle|image|ellipse|vector|component|instance|union|line|text)?\s*\d*$/i.test(name.trim()) ? "" : name.trim();
function every(node, visit) { visit(node); for (const k of kids(node)) every(k, visit); }
function find(node, test) { const out = []; every(node, (n) => { if (test(n)) out.push(n); }); return out; }
const paints = (list) => Array.isArray(list) ? list.filter((p) => p.visible !== false && p.opacity !== 0) : [];

function hex(color, opacity) {
  const part = (n) => Math.round(Math.min(1, Math.max(0, n)) * 255).toString(16).padStart(2, "0").toUpperCase();
  const alpha = (opacity === undefined ? 1 : opacity) * (color.a === undefined ? 1 : color.a);
  return "#" + (alpha < 0.995 ? part(alpha) : "") + part(color.r) + part(color.g) + part(color.b);
}

/**
 * Converts one frame. `env` answers what the frame itself does not know:
 * variable(id) -> { name, light, dark } or null, component(node) -> name of its main component, route(id) -> name of another screen or null.
 */
async function convert(frame, env) {
  const notes = [], images = [], state = {}, light = {}, dark = {}, icons = {}, names = new Set();
  const note = (text) => { if (notes.indexOf(text) < 0) notes.push(text); };

  // ---- Colors ----
  async function solid(paint) {
    const bound = paint.boundVariables && paint.boundVariables.color, value = hex(paint.color, paint.opacity);
    const variable = bound && (paint.opacity === undefined || paint.opacity > 0.995) ? await env.variable(bound.id) : null;
    if (!variable) return value;
    const night = variable.dark || variable.light, free = (n) => n && (!(n in light) || light[n] === variable.light && dark[n] === night);
    const name = colorNames(variable.name).filter(free)[0]; if (!name) return value;
    light[name] = variable.light; dark[name] = night;
    return name;
  }
  /** The top paint as a color or a gradient. Pictures are handled where they are drawn. */
  async function fill(list) {
    const paint = paints(list).filter((p) => p.type !== "IMAGE" && p.type !== "VIDEO").pop();
    if (!paint) return null;
    if (paint.type === "SOLID") return solid(paint);
    if (!paint.gradientStops) return null;
    const stops = paint.gradientStops.map((s) => hex(s.color, paint.opacity));
    if (paint.type !== "GRADIENT_LINEAR") return { type: "radial", colors: stops };
    // The matrix leads from the shape to the gradient, so its inverse says where the gradient runs.
    const [[a, b], [d, e]] = paint.gradientTransform, turn = a * e - b * d || 1;
    return { colors: stops, angle: Math.round(Math.atan2(-d / turn, e / turn) * 180 / Math.PI) };
  }
  const flat = async (list) => { const f = await fill(list); return f && typeof f === "object" ? f.colors[0] : f; };
  const picture = (n) => paints(n.fills).filter((p) => p.type === "IMAGE" && p.imageHash).pop();
  function image(key, source, alt, fit) { if (!images.some((i) => i.key === key)) images.push(Object.assign({ key }, source)); return { type: "image", props: { url: "figma:" + key, alt, fit } }; }
  function photo(node, paint, alt) { return image(paint.imageHash, { hash: paint.imageHash }, alt, paint.scaleMode === "FIT" ? "contain" : "cover"); }
  function flatten(node) { return image("node-" + node.id.replace(/[^A-Za-z0-9]+/g, "-"), { node: node.id }, given(node.name), "contain"); }

  // ---- Drawings ----
  /** Moves a path to where it is on the canvas, so that parts of an icon can share one drawing. */
  function moved(data, matrix, origin, scale) {
    const [[a, c, e], [b, d, f]] = matrix; let x = null;
    return data.replace(/[A-Za-z]|-?\d*\.?\d+(?:e[-+]?\d+)?/gi, (part) => {
      if (/^[A-Za-z]$/.test(part)) return part;
      const n = Number(part);
      if (x === null) { x = n; return "\u0000"; }
      const px = (a * x + c * n + e - origin.x) * scale, py = (b * x + d * n + f - origin.y) * scale; x = null;
      return round(px) + " " + round(py);
    }).replace(/\u0000\s*,?\s*/g, "");
  }
  const drawing = (n) => {
    if (n.layoutMode && n.layoutMode !== "NONE" && kids(n).filter((k) => k.children && k.type !== "BOOLEAN_OPERATION").length > 1) return false; // several icons in a row
    const parts = find(n, (p) => !p.children || p.type === "BOOLEAN_OPERATION");
    return parts.length > 0 && parts.some((p) => CURVES.indexOf(p.type) >= 0) && parts.every((p) => SHAPES.indexOf(p.type) >= 0 && !picture(p) && !p.isMask);
  };
  /** The shapes of a drawing. A union draws itself, not its parts. */
  function shapes(n) { return n.type === "BOOLEAN_OPERATION" || !n.children ? [n] : [].concat(...kids(n).map(shapes)); }
  async function ops(node, scale) {
    const out = [];
    for (const s of shapes(node)) for (const [list, geometry] of [[s.fills, s.fillGeometry], [s.strokes, s.strokeGeometry]]) {
      const color = await flat(list);
      if (color && geometry) for (const g of geometry) out.push({ op: "path", d: moved(g.data, s.absoluteTransform, box(node), scale || 1), fill: color });
    }
    return out;
  }
  async function draw(node) {
    const all = await ops(node), { width, height } = box(node);
    if (!all.length) return null;
    if (width < 0.5 || height < 0.5 || JSON.stringify(all).length > LONGEST_PATH) return flatten(node);
    return { type: "canvas", props: { ops: all, width: round(width), height: round(height) } };
  }
  /** Buttons tint a named icon themselves, so theirs is one path on a 24 by 24 square. */
  async function icon(node) {
    const { width, height } = box(node), all = await ops(node, 24 / Math.max(width, height, 1));
    if (!all.length) return undefined;
    const name = unique(camel(given(node.name)) || "icon", icons); icons[name] = all.map((o) => o.d).join(" ");
    return name;
  }
  function unique(name, taken) { let n = name, i = 2; while (n in taken) n = name + i++; return n; }

  // ---- Text ----
  const cased = (text, c) => c === "UPPER" ? text.toUpperCase() : c === "LOWER" ? text.toLowerCase() : text;
  async function text(node) {
    const align = { CENTER: "center", RIGHT: "end", JUSTIFIED: "justify" }[node.textAlignHorizontal];
    const parts = node.getStyledTextSegments ? node.getStyledTextSegments(["fontSize", "fontWeight", "fontName", "fills", "textDecoration", "textCase", "hyperlink"]) : [];
    if (parts.length > 1) {
      const spans = [];
      for (const p of parts) spans.push(clean({ text: cased(p.characters, p.textCase), bold: p.fontWeight >= 600 || undefined, italic: slanted(p) || undefined, color: await flat(p.fills), size: round(p.fontSize), underline: p.textDecoration === "UNDERLINE" || undefined, strike: p.textDecoration === "STRIKETHROUGH" || undefined }));
      if (parts.some((p) => p.hyperlink)) note(`The link in “${short(node.characters)}” is not connected yet.`);
      return { type: "richText", props: clean({ spans, align: align === "justify" ? "start" : align }) };
    }
    const one = Object.assign({}, node, parts[0]), size = typeof one.fontSize === "number" ? round(one.fontSize) : undefined; // Figma's own objects do not copy, so read the rest from the node
    const get = (k) => one[k] === undefined ? node[k] : one[k], weight = get("fontWeight");
    return clean({ type: "text", props: clean({ text: cased(node.characters, get("textCase")), size: size || (typeof node.fontSize === "number" ? round(node.fontSize) : undefined), weight: typeof weight === "number" && weight !== 400 ? weight : undefined, color: await flat(get("fills")), align, italic: slanted({ fontName: get("fontName") }) || undefined, underline: get("textDecoration") === "UNDERLINE" || undefined, strike: get("textDecoration") === "STRIKETHROUGH" || undefined, maxLines: node.textTruncation === "ENDING" ? node.maxLines || 1 : undefined }), a11y: size >= 24 ? { heading: true } : undefined });
  }
  const slanted = (p) => !!p.fontName && /italic|oblique/i.test(p.fontName.style || "");
  const short = (s) => s.length > 30 ? s.slice(0, 29) + "…" : s;
  function clean(o) { for (const k of Object.keys(o)) if (o[k] === undefined || o[k] === null) delete o[k]; return o; }

  // ---- Looks shared by all parts ----
  async function look(node) {
    const m = {}, { width, height } = box(node);
    const background = SHAPES.indexOf(node.type) >= 0 || node.children ? await fill(node.fills) : null;
    if (background) m.background = background;
    const line = await flat(node.strokes);
    if (line && node.strokeWeight !== 0 && !sides(node)) m.border = { width: typeof node.strokeWeight === "number" ? round(node.strokeWeight) : 1, color: line };
    const corners = [node.topLeftRadius, node.topRightRadius, node.bottomRightRadius, node.bottomLeftRadius].map((r) => r || 0);
    if (node.type === "ELLIPSE") m.radius = "full";
    else if (typeof node.cornerRadius === "number" ? node.cornerRadius > 0 : corners.some(Boolean)) {
      const same = typeof node.cornerRadius === "number" ? node.cornerRadius : null;
      m.radius = same === null ? corners.map(round) : same >= Math.min(width, height) / 2 - 0.5 ? "full" : round(same);
    }
    for (const e of (node.effects || []).filter((e) => e.visible !== false)) {
      if (e.type === "DROP_SHADOW") m.shadow = Math.min(24, Math.max(1, Math.round(e.radius / 2)));
      if (e.type === "LAYER_BLUR") m.blur = Math.round(e.radius / 2);
    }
    if (node.opacity !== undefined && node.opacity < 0.995) m.alpha = round(node.opacity);
    return m;
  }

  /** The sides that have a line, when some have none. */
  function sides(node) {
    const all = [node.strokeTopWeight, node.strokeRightWeight, node.strokeBottomWeight, node.strokeLeftWeight]; if (all.some((w) => typeof w !== "number") || all.every(Boolean) || !all.some(Boolean)) return null;
    return { top: all[0], bottom: all[2] };
  }

  // ---- Places ----
  /** Figma's box around a turned part is larger than the part itself. */
  const turned = (n) => !!n.rotation && Math.abs(n.rotation) > 0.5 && !drawing(n);
  function upright(n) { const b = box(n); return turned(n) ? { x: b.x + (b.width - n.width) / 2, y: b.y + (b.height - n.height) / 2, width: n.width, height: n.height } : b; }
  /** The size of [node] inside an auto layout, or inside a layout worked out from positions. */
  function measure(node, m, place) {
    const { width, height } = upright(node), isText = node.type === "TEXT", size = (s) => place.auto ? s || "FIXED" : s === "HUG" ? s : "FIXED";
    const h = size(node.layoutSizingHorizontal), v = size(node.layoutSizingVertical);
    if (h === "FILL" || place.wide) { if (place.kind === "row" && !place.wide) m.weight = 1; else m.fillWidth = true; }
    else if (h === "FIXED") {
      if (place.auto && place.kind !== "row" && width >= place.width - 1) m.fillWidth = true;
      else if (!isText || node.textAutoResize !== "WIDTH_AND_HEIGHT") m.width = round(width);
    }
    if (isText) return;
    if (v === "FILL") { if (place.kind === "column") m.weight = 1; else m.height = round(height); }
    else if (v === "FIXED") {
      // Larger text needs more room than the design has, so a box with text may grow.
      const grows = node.children && find(node, (n) => n.type === "TEXT").length > 0 && !kids(node).some((k) => k.layoutSizingVertical === "FILL");
      m[grows ? "minHeight" : "height"] = round(height);
    }
  }
  /** Where a part sits when its parent has no auto layout, or when it ignores it. */
  function pin(node, m, area) {
    const b = upright(node), rules = node.constraints || {}, x = b.x - area.x, y = b.y - area.y;
    const right = area.width - x - b.width, bottom = area.height - y - b.height;
    const side = rules.horizontal === "MAX" ? "End" : rules.horizontal === "CENTER" ? "Center" : "Start", edge = rules.vertical === "MAX" ? "bottom" : rules.vertical === "CENTER" ? "center" : "top";
    if (rules.horizontal === "STRETCH") { delete m.width; m.fillWidth = true; if (x > 0.5 || right > 0.5) m.margin = { start: round(Math.max(0, x)), end: round(Math.max(0, right)) }; }
    const dx = rules.horizontal === "STRETCH" ? 0 : side === "End" ? -right : side === "Center" ? (x - right) / 2 : x, dy = edge === "bottom" ? -bottom : edge === "center" ? (y - bottom) / 2 : y;
    const align = edge + side; m.align = align === "centerCenter" ? "center" : align;
    if (Math.abs(dx) > 0.5 || Math.abs(dy) > 0.5) m.offset = { x: round(dx), y: round(dy) };
  }

  // ---- Layouts ----
  async function autoLayout(node, m, root, all) {
    const row = node.layoutMode === "HORIZONTAL", flow = all.filter((k) => k.layoutPositioning !== "ABSOLUTE"), free = all.filter((k) => k.layoutPositioning === "ABSOLUTE");
    const pad = { start: node.paddingLeft || 0, top: node.paddingTop || 0, end: node.paddingRight || 0, bottom: node.paddingBottom || 0 };
    if (pad.start || pad.top || pad.end || pad.bottom) m.padding = pad.start === pad.end && pad.top === pad.bottom ? (pad.start === pad.top ? round(pad.top) : { horizontal: round(pad.start), vertical: round(pad.top) }) : pad;
    const wrap = node.layoutWrap === "WRAP", between = node.primaryAxisAlignItems === "SPACE_BETWEEN", cross = { MIN: row ? "top" : "start", CENTER: "center", MAX: row ? "bottom" : "end", BASELINE: "bottom" }[node.counterAxisAlignItems || "MIN"];
    const scroll = node.overflowDirection === "BOTH" || node.overflowDirection === (row ? "HORIZONTAL" : "VERTICAL");
    const props = clean({ spacing: !between && node.itemSpacing > 0 ? round(node.itemSpacing) : undefined });
    if (wrap) { if (node.counterAxisSpacing || node.itemSpacing) props.runSpacing = round(node.counterAxisSpacing || node.itemSpacing); }
    else {
      const arrange = between ? "spaceBetween" : { CENTER: "center", MAX: "end" }[node.primaryAxisAlignItems];
      if (arrange) props.arrange = arrange;
      if (row || cross !== "start") props.align = cross;
      if (scroll && !root) props.scroll = true;
    }
    if (node.itemSpacing < 0) note(`“${given(node.name) || "A row"}” has overlapping items. They are shown side by side.`);
    const cards = wrap ? await shared(flow, box(node).width - pad.start - pad.end, node.itemSpacing || 0, props.runSpacing) : null; if (cards && !free.length) return cards;
    const kind = wrap ? "flowRow" : row ? "row" : "column", inner = box(node).width - pad.start - pad.end, children = [];
    for (const k of flow) children.push(await part(k, { auto: true, kind: wrap ? "wrap" : kind, width: inner }));
    const main = clean({ type: kind, props, children: children.filter(Boolean) });
    if (!free.length) return main;
    // Parts that ignore the auto layout float over it.
    const layer = Object.assign(main, { modifier: clean({ padding: m.padding, fillWidth: m.fillWidth || m.width || m.weight ? true : undefined }) }); delete m.padding;
    return { type: "box", children: [layer].concat(await pinned(free, box(node))) };
  }
  /** Cards of one width that fill the lines of a wrapping row share the width, so a narrower phone still shows as many side by side. */
  async function shared(flow, inner, gap, runs) {
    const width = flow.length ? box(flow[0]).width : 0, across = Math.floor((inner + gap + 1) / (width + gap));
    if (across < 2 || width < 80 || width * across + gap * (across - 1) < inner * 0.9 || !flow.every((k) => k.children && Math.abs(box(k).width - width) < 1)) return null;
    const lines = [];
    for (let i = 0; i < flow.length; i += across) {
      const children = [];
      for (const k of flow.slice(i, i + across)) { const n = await part(k, { auto: true, kind: "row", width: inner }); if (!n) continue; n.modifier = Object.assign({}, n.modifier, { weight: 1 }); delete n.modifier.width; children.push(n); }
      for (let n = children.length; n < across; n++) children.push({ type: "spacer", modifier: { weight: 1 } });
      lines.push({ type: "row", props: clean({ spacing: gap || undefined, align: "top" }), modifier: { fillWidth: true }, children });
    }
    return { type: "column", props: clean({ spacing: runs }), children: lines };
  }
  async function pinned(list, area) {
    const out = [];
    for (const k of list) { const n = await part(k, { auto: false, kind: "box", width: area.width }); if (n) { pin(k, n.modifier || (n.modifier = {}), area); out.push(n); } }
    return out;
  }
  /** A rectangle with parts on top of it, such as a card drawn by hand, becomes their parent. */
  function nested(list, area) {
    if (list.length < 2 || list.some((k) => k.isMask)) return list;
    const holds = (a, b) => b.x >= a.x - 1 && b.y >= a.y - 1 && b.x + b.width <= a.x + a.width + 1 && b.y + b.height <= a.y + a.height + 1;
    const top = [], open = [];
    for (const k of list) {
      const home = open.filter((o) => holds(box(o.of), box(k))).pop(), plain = k.type === "RECTANGLE" && !(k.opacity < 0.995) && !(Math.abs(k.rotation || 0) > 0.5) && !holds(box(k), area);
      const entry = { of: k, children: [] }; (home ? home.children : top).push(entry); if (plain) open.push(entry);
    }
    const KEEP = ["id", "name", "width", "height", "fills", "strokes", "strokeWeight", "strokeTopWeight", "strokeRightWeight", "strokeBottomWeight", "strokeLeftWeight", "cornerRadius", "topLeftRadius", "topRightRadius", "bottomRightRadius", "bottomLeftRadius", "effects", "constraints", "reactions", "absoluteBoundingBox", "absoluteTransform"];
    const close = (e) => { if (!e.children.length) return e.of; const f = { type: "FRAME", visible: true, opacity: 1, layoutMode: "NONE", children: e.children.map(close) }; for (const k of KEEP) f[k] = e.of[k]; return f; };
    return top.map(close);
  }
  /** Works out columns and rows from positions, so the screen adapts. Parts that overlap keep their places. */
  async function fromPlaces(all, area, stretch) {
    const list = nested(all, area);
    const cut = (axis, size) => {
      const groups = []; let end = -Infinity;
      for (const k of list.slice().sort((a, b) => box(a)[axis] - box(b)[axis])) { const at = box(k)[axis]; if (at >= end - 1) groups.push([k]); else groups[groups.length - 1].push(k); end = Math.max(end, at + box(k)[size]); }
      return groups;
    };
    const around = (group) => { const bs = group.map(box), x = Math.min(...bs.map((b) => b.x)), y = Math.min(...bs.map((b) => b.y)); return { x, y, width: Math.max(...bs.map((b) => b.x + b.width)) - x, height: Math.max(...bs.map((b) => b.y + b.height)) - y }; };
    const down = cut("y", "height"), across = down.length > 1 || list.length < 2 ? [] : cut("x", "width");
    if (across.length > 1) {
      const row = { type: "row", props: { align: "top" }, children: [] }; let x = area.x;
      const gaps = across.map((g) => { const b = around(g), gap = b.x - x; x = b.x + b.width; return gap; });
      const middle = across.every((g) => { const b = around(g); return Math.abs(b.y + b.height / 2 - area.y - area.height / 2) < 2; });
      if (middle) row.props.align = "center";
      // The widest gap gives way on narrow and wide phones.
      const widest = gaps.indexOf(Math.max(...gaps.slice(1)), 1), loose = widest > 0 && gaps[widest] > 24 && area.x + area.width - x < 40;
      if (loose) row.modifier = { fillWidth: true };
      for (let i = 0; i < across.length; i++) {
        const b = around(across[i]), n = await cluster(across[i], b, "row"); if (!n) continue;
        const m = n.modifier || (n.modifier = {}), margin = {};
        if (loose && i === widest) row.children.push({ type: "spacer", modifier: { weight: 1 } }); else if (gaps[i] > 0.5) margin.start = round(gaps[i]);
        if (!middle && b.y - area.y > 0.5) margin.top = round(b.y - area.y);
        if (loose && i === across.length - 1 && area.x + area.width - x > 0.5) margin.end = round(area.x + area.width - x);
        if (Object.keys(margin).length) m.margin = margin;
        row.children.push(n);
      }
      return row;
    }
    if (down.length > 1 || list.length === 1) {
      const column = { type: "column", props: {}, children: [] }; let y = area.y;
      for (const group of down) {
        const b = around(group), start = b.x - area.x, end = area.x + area.width - b.x - b.width, wide = stretch && (b.width >= area.width * 0.8 && Math.abs(start - end) < 3 || group.length > 1 && b.width > area.width * 0.6);
        const n = await cluster(group, b, "column", wide); if (!n) continue;
        const m = n.modifier || (n.modifier = {}), margin = {};
        if (b.y - y > 0.5) margin.top = round(b.y - y);
        if (wide) { if (start > 0.5) margin.start = round(start); if (end > 0.5) margin.end = round(end); }
        else if (Math.abs(start - end) < 2) { if (start > 1) m.align = "center"; }
        else if (end < start && end < 40) { m.align = "end"; if (end > 0.5) margin.end = round(end); }
        else if (start > 0.5) margin.start = round(start);
        if (Object.keys(margin).length) m.margin = margin;
        column.children.push(n); y = b.y + b.height;
      }
      return column;
    }
    // A sheet that covers the edge of the part above it still scrolls with it.
    const stack = list.slice().sort((a, b) => box(a).y - box(b).y), laps = stack.map((k, i) => i ? Math.max(0, box(stack[i - 1]).y + box(stack[i - 1]).height - box(k).y) : 0);
    if (stretch && stack.every((k, i) => list[i] === k && box(k).width >= area.width * 0.8 && laps[i] <= Math.min(box(k).height, i ? box(stack[i - 1]).height : Infinity) * 0.3)) {
      const column = { type: "column", props: {}, children: [] }; let y = area.y, up = 0;
      for (let i = 0; i < stack.length; i++) {
        const b = box(stack[i]), n = await part(stack[i], { auto: false, kind: "column", width: area.width, wide: true }), start = b.x - area.x, end = area.x + area.width - b.x - b.width; if (!n) continue;
        const m = n.modifier || (n.modifier = {}), margin = {}; up += laps[i];
        if (b.y - y > 0.5) margin.top = round(b.y - y); if (start > 0.5) margin.start = round(start); if (end > 0.5) margin.end = round(end);
        if (Object.keys(margin).length) m.margin = margin; if (up) m.offset = { x: 0, y: -round(up) };
        column.children.push(n); y = b.y + b.height;
      }
      return column;
    }
    return { type: "box", children: await pinned(list, area) };
  }
  async function cluster(group, area, kind, wide) {
    if (group.length === 1) return part(group[0], { auto: false, kind, width: area.width, wide });
    const n = await fromPlaces(group, area, !!wide), m = n.modifier || (n.modifier = {});
    if (wide) m.fillWidth = true;
    if (n.type === "box") { if (!wide) m.width = round(area.width); m.height = round(area.height); }
    return n;
  }

  // ---- Parts ----
  async function part(node, place) {
    if (node.isMask || kids(node).some((k) => k.isMask)) { note(`“${node.name}” uses a mask, so it became a picture.`); return finish(node, flatten(node), {}, place); }
    if (node.type === "TEXT") return finish(node, await text(node), node.opacity < 0.995 ? { alpha: round(node.opacity) } : {}, place);
    const known = await recognize(node);
    if (known) return finish(node, known.node, known.modifier || {}, place);
    if (node.type === "LINE" || !node.children && Math.min(box(node).width, box(node).height) <= 2) return rule(node, place);
    if (drawing(node) && !paints(node.children && node.fills).length) { const d = await draw(node); if (!d) return null; return finish(node, d, node.opacity < 0.995 ? { alpha: round(node.opacity) } : {}, place); }
    const m = await look(node), paint = picture(node), all = kids(node);
    if (paint && !all.length) return finish(node, photo(node, paint, given(node.name)), m, place);
    if (!node.children) return Object.keys(m).length ? finish(node, { type: "box" }, m, place) : null;
    if (!all.length && !Object.keys(m).length) return finish(node, { type: "box" }, m, place); // an empty frame still takes its room
    let list = all, inner;
    if (node.layoutMode === "HORIZONTAL" || node.layoutMode === "VERTICAL") inner = await autoLayout(node, m, false, all);
    else {
      const back = backdrop(node, list); if (back) { list = list.slice(1); Object.assign(m, await look(back), m); }
      inner = list.length ? await fromPlaces(list, box(node), true) : { type: "box" };
      if (inner.type === "column" && place.kind !== "box" && inner.modifier) delete inner.modifier.fillWidth;
    }
    if (paint) {
      const own = {}, height = round(box(node).height); measure(node, own, place); const wide = own.fillWidth || own.weight || own.width ? { fillWidth: true } : { width: round(box(node).width) };
      inner.modifier = clean(Object.assign({}, wide, inner.modifier, { padding: m.padding, minHeight: m.padding || node.layoutMode !== "NONE" ? height : undefined })); delete m.padding;
      inner = { type: "box", children: [Object.assign(photo(node, paint, ""), { modifier: Object.assign({ height }, wide) }), inner] };
    }
    if (inner.modifier && !paint) { const own = inner.modifier; delete inner.modifier; for (const k of Object.keys(own)) if (!(k in m)) m[k] = own[k]; }
    const made = await finish(node, inner, m, place), line = place.kind === "column" && !m.weight && sides(node), color = line && (line.top || line.bottom) ? await flat(node.strokes) : null;
    if (!color) return made;
    const edge = (w) => w ? [{ type: "divider", props: { color, thickness: round(w) } }] : [];
    return { type: "column", modifier: clean({ fillWidth: made.modifier.fillWidth, width: made.modifier.width }), children: [].concat(edge(line.top), made, edge(line.bottom)) };
  }
  /** A plain rectangle behind everything is the background of its parent. */
  function backdrop(node, list) {
    const first = list[0], a = first && box(first), b = box(node);
    return first && list.length > 1 && first.type === "RECTANGLE" && !picture(first) && a.width >= b.width - 1 && a.height >= b.height - 1 ? first : null;
  }
  async function rule(node, place) {
    const { width, height } = box(node), color = await flat(node.strokes) || await flat(node.fills); if (!color) return null;
    const flatLine = width >= height, thickness = Math.max(1, round(typeof node.strokeWeight === "number" && node.type === "LINE" ? node.strokeWeight : Math.min(width, height)));
    if (!flatLine) return { type: "box", modifier: { width: thickness, height: round(height), background: color } };
    const m = {}; measure(node, m, place); delete m.height; delete m.minHeight;
    return clean({ type: "divider", props: { color, thickness }, modifier: m });
  }
  async function finish(node, out, m, place) {
    measure(node, m, place);
    if (node.rotation && Math.abs(node.rotation) > 0.5 && out.type !== "canvas" && out.type !== "image") { m.rotate = round(-node.rotation); if (node.type === "TEXT") m.width = round(node.width); }
    if (out.type === "box" && !out.children && !m.height && m.minHeight) { m.height = m.minHeight; delete m.minHeight; }
    if (Object.keys(m).length) out.modifier = Object.assign({}, m, out.modifier && { padding: out.modifier.padding });
    if (out.modifier) clean(out.modifier);
    if (out.type === "canvas" && out.modifier) delete out.modifier.minHeight;
    await wire(node, out);
    return out;
  }

  // ---- Prototype links ----
  async function wire(node, out) {
    const actions = [];
    for (const r of node.reactions || []) {
      const list = (r.actions || (r.action ? [r.action] : [])).filter((a) => a && a.navigation !== "CHANGE_TO"); // another look of the same component, which Weft draws itself
      if (!list.length || r.trigger && /^(ON_HOVER|MOUSE_)/.test(r.trigger.type)) continue; // phones have no pointer
      if (!r.trigger || r.trigger.type !== "ON_CLICK") { note(`“${node.name}” reacts to something other than a tap, which is left out.`); continue; }
      for (const a of list) {
        if (a.type === "BACK" || a.type === "CLOSE") actions.push({ do: "back" });
        else if (a.type === "URL" && a.url) actions.push({ do: "openUrl", args: { url: a.url } });
        else if (a.type === "NODE" && a.destinationId && a.navigation !== "SCROLL_TO") {
          const route = await env.route(a.destinationId);
          if (route) actions.push({ do: "navigate", args: { route } }); else note(`“${node.name}” leads to a frame that no longer exists.`);
          if (a.navigation === "OVERLAY") note(`“${node.name}” opens “${route}” as a full screen. In Figma it is an overlay.`);
        } else note(`“${node.name}” has a prototype action that is left out.`);
      }
    }
    if (actions.length) {
      out.on = { click: actions };
      if (out.type !== "button") out.a11y = Object.assign({ role: "button" }, find(node, (n) => n.type === "TEXT").length ? {} : { label: given(node.name) || "Open" }, out.a11y);
      if (out.a11y) delete out.a11y.heading;
    } else if (out.type === "button") note(`The button “${out.props.text}” does nothing yet.`);
  }

  // ---- Parts that are real controls ----
  async function recognize(node) {
    if (!node.children || node.type === "BOOLEAN_OPERATION") return null;
    const main = node.type === "INSTANCE" ? await env.component(node) : "", said = words(main + " " + node.name).join(" "), has = (re) => re.test(said);
    const texts = find(node, (n) => n.type === "TEXT").filter((t) => t.characters.trim()), first = texts[0], { height } = box(node);
    if (height > 120 || node.type !== "INSTANCE" && kids(node).length === 1 && kids(node)[0].type === "INSTANCE") return null; // a section named after what it holds
    const label = first && first.characters.trim();
    /** Kits put a line of explanation under a control. */
    const explained = async (control) => {
      if (!texts[1]) return { node: control };
      const more = await text(texts[1]), start = round(box(texts[1]).x - box(node).x); if (start > 0.5) more.modifier = { margin: { start } };
      return { node: { type: "column", props: { spacing: 2 }, children: [control, more] } };
    };
    const fields = (label) => { let n = camel(label) || "value", i = 2; const base = n; while (names.has(n)) n = base + i++; names.add(n); return n; };
    const bind = (label, value) => { const n = fields(label); (state.form = state.form || {})[n] = value; return "form." + n; };
    if (has(/\b(text ?field|text ?input|input( field)?|text ?box|text ?area|form field)\b/) && texts.length && texts.length <= 4) {
      // The box says which text is the placeholder. What else is outside of it explains the field.
      const frame = find(node, (n) => n !== node && !!n.children && (paints(n.strokes).length > 0 || paints(n.fills).length > 0) && find(n, (t) => texts.indexOf(t) >= 0).length > 0)[0], inside = frame ? find(frame, (t) => texts.indexOf(t) >= 0) : [], outside = texts.filter((t) => inside.indexOf(t) < 0);
      const known = outside.length > 0 && inside.length > 0, label = (known ? outside[0] : first).characters.trim(), other = known ? inside[0] : texts[1], hint = other ? other.characters.trim() : undefined, helper = known && outside[1] ? outside[1].characters.trim() : undefined, about = `${label} ${hint || ""} ${node.name}`.toLowerCase();
      const kind = [["email", /e-?mail/], ["password", /password|passcode/], ["phone", /phone|mobile/], ["url", /website|url/], ["multiline", /message|description|notes|bio|text ?area/]].filter((k) => k[1].test(about)).map((k) => k[0])[0];
      return { node: { type: "textField", props: clean({ bind: bind(label, ""), label, placeholder: hint, helper, kind }) } };
    }
    if (has(/\bsearch( bar| field| box| input)?\b/) && !has(/\b(button|btn|icon)\b/) && texts.length <= 1 && (first || box(node).width >= 120)) return { node: { type: "search", props: clean({ bind: bind("search", ""), placeholder: first && first.characters.trim() }) } };
    const on = () => Object.keys(node.componentProperties || {}).some((k) => /\b(checked|selected|state|on|active|value|type)\b/.test(words(k.split("#")[0]).join(" ")) && !/^(has|show)\b/i.test(k) && /^(true|on|checked|selected|active)$/i.test(String(node.componentProperties[k].value)));
    if (has(/\b(switch|toggle)\b/) && !has(/\b(button|group)\b/) && texts.length <= 2) return explained({ type: "toggle", props: clean({ bind: bind(label || "enabled", on()), label }) });
    if (has(/\bcheck ?box\b/) && texts.length <= 2) return explained({ type: "checkbox", props: clean({ bind: bind(label || "checked", on()), label }) });
    if (has(/\bslider\b/) && !has(/\bimage\b/)) {
      const range = has(/\brange\b/) || find(node, (n) => n !== node && /\b(knob|thumb|handle)\b/.test(words(n.name).join(" "))).length > 1, name = label && /[a-z]/i.test(label) ? label : undefined;
      return { node: { type: range ? "rangeSlider" : "slider", props: clean({ bind: bind(name || "amount", range ? [0, 100] : 50), label: name, min: 0, max: 100 }) } };
    }
    if (has(/\b(button|btn|cta)\b/) && !has(/\b(group|radio|bar)\b/) && texts.length === 1 && height <= 80) {
      const l = await look(node), color = typeof l.background === "string" ? l.background : l.background ? l.background.colors[0] : null, art = kids(node).length > 1 || node.children.length > 1 ? find(node, (n) => n !== node && drawing(n))[0] : null;
      return { node: { type: "button", props: clean({ text: cased(first.characters, first.textCase).trim(), style: color ? undefined : l.border ? "outlined" : "text", color, contentColor: await flat(first.fills), icon: art ? await icon(art) : undefined }) }, modifier: clean({ radius: l.radius, shadow: l.shadow, alpha: l.alpha }) };
    }
    return null;
  }

  // ---- The screen ----
  const all = kids(frame).filter((k) => !/\b(status ?bar|home ?indicator)\b/.test(words(k.name).join(" ")));
  const bottom = all[all.length - 1], ground = await fill(frame.fills), area = box(frame), slots = {};
  if (bottom && /\b(bottom|tab ?bar|nav ?bar|navigation ?bar)\b/.test(words(bottom.name).join(" ")) && box(bottom).y + box(bottom).height >= area.y + area.height - 40 && all.length > 1) {
    all.pop(); slots.bottomBar = await part(bottom, { auto: false, kind: "column", width: area.width, wide: true });
    delete slots.bottomBar.modifier.align;
  }
  const m = {}; let body;
  if (!all.length) body = { type: "column" };
  else if (frame.layoutMode === "HORIZONTAL" || frame.layoutMode === "VERTICAL") body = await autoLayout(frame, m, true, all);
  else { const back = backdrop(frame, all); if (back) Object.assign(m, await look(back)); const rest = back ? all.slice(1) : all, top = Math.min(...rest.map((k) => box(k).y)); body = await fromPlaces(rest, { x: area.x, y: Math.min(top, area.y + 60) === top ? top : area.y, width: area.width, height: area.height }, true); if (top - area.y >= 1 && top - area.y <= 60) m.padding = { top: 16 }; }
  // A screen scrolls, unless its parts share out the height.
  const core = body.type === "box" ? body.children[0] : body, tall = all.some((k) => k.layoutPositioning !== "ABSOLUTE" && k.layoutSizingVertical === "FILL") && frame.layoutMode === "VERTICAL" || core.type === "column" && core.props && core.props.arrange;
  body.modifier = Object.assign(m, body.modifier, { fillWidth: true });
  if (tall) { body.modifier.fill = true; delete body.modifier.fillWidth; if (core !== body) core.modifier = Object.assign({}, core.modifier, { fill: true }); }
  else if (core.type === "column") core.props = Object.assign({ scroll: true }, core.props);
  if (typeof ground === "object" && ground) { body.modifier.background = ground; body.modifier.fill = true; }
  const cover = picture(frame);
  if (cover) body = { type: "box", modifier: { fill: true }, children: [Object.assign(photo(frame, cover, ""), { modifier: { fill: true } }), body] };
  const root = clean({ type: "scaffold", props: typeof ground === "string" ? { color: ground } : undefined, children: [body], slots: Object.keys(slots).length ? slots : undefined });

  // Parts without a color of their own follow the design too, and in dark mode as well, unless its variables have a dark mode.
  const value = (c, set) => c && c[0] !== "#" ? set[c] : c, buttons = [], colors = {};
  (function look(n) { if (n.type === "button" && n.props.color) buttons.push(n.props); if (n.type === "text" && n.props.color && !n.on) colors[n.props.color] = (colors[n.props.color] || 0) + n.props.text.length; (n.children || []).forEach(look); Object.keys(n.slots || {}).forEach((k) => look(n.slots[k])); })(root);
  // The main text color stands out most. A color used for a word or two does not count.
  const bright = (c) => { const h = value(c || "#FFFFFF", light).slice(-6); return parseInt(h.slice(0, 2), 16) * 0.3 + parseInt(h.slice(2, 4), 16) * 0.59 + parseInt(h.slice(4), 16) * 0.11; }, apart = (c) => Math.abs(bright(c) - bright(typeof ground === "string" ? ground : null)), total = Object.keys(colors).reduce((n, c) => n + colors[c], 0);
  const ink = Object.keys(colors).filter((c) => colors[c] >= total * 0.1).sort((a, b) => apart(b) - apart(a))[0];
  for (const set of [light, dark]) {
    const roles = clean({ background: typeof ground === "string" ? value(ground, set) : undefined, surface: typeof ground === "string" ? value(ground, set) : undefined, onBackground: value(ink, set), onSurface: value(ink, set), primary: buttons[0] && value(buttons[0].color, set), onPrimary: buttons[0] && value(buttons[0].contentColor, set) });
    for (const k of Object.keys(roles)) if (!(k in set) && /^#[0-9A-F]{6}$/.test(roles[k])) set[k] = roles[k];
  }
  const document = clean({ id: env.id, state: Object.keys(state).length ? state : undefined, theme: Object.keys(light).length ? { light, dark } : undefined, icons: Object.keys(icons).length ? icons : undefined, root });
  if (state.form) note("The form keeps what people type, but is not sent anywhere yet.");
  return { id: env.id, document, images, notes };
}

/** Gives every frame a name of its own that works in an address. */
function screenIds(frames) { const taken = {}, out = {}; for (const f of frames) { let id = slug(f.name), i = 2; while (taken[id]) id = slug(f.name) + "-" + i++; taken[id] = true; out[f.id] = id; } return out; }

/** All variables of a file as one design system. Each of [variables] is { name, kind, light, dark }, with a number instead of a color for sizes. */
function designSystem(name, variables) {
  const theme = { light: {}, dark: {}, radius: {}, spacing: {} };
  for (const v of variables) {
    if (v.kind === "COLOR") { const free = colorNames(v.name).filter((n) => n && !(n in theme.light))[0]; if (free) { theme.light[free] = v.light; theme.dark[free] = v.dark || v.light; } }
    else if (typeof v.light === "number" && v.light >= 0 && v.light <= 200) { const part = /radius|corner|round/i.test(v.name) ? "radius" : /spac|gap|padding/i.test(v.name) ? "spacing" : null, key = camel(v.name.split("/").pop()); if (part && key && !/^[0-9]/.test(key)) theme[part][key] = v.light; }
  }
  return { weft: "design", version: 1, name, theme };
}

if (typeof figma === "undefined") module.exports = { convert, screenIds, slug, camel, designSystem };
else {
  figma.showUI(__html__, { width: 360, height: 520, themeColors: true });
  let round_ = 0;
  const FRAMES = ["FRAME", "COMPONENT", "INSTANCE"];
  const frames = () => [].concat(...figma.currentPage.selection.map((n) => n.type === "SECTION" ? n.children : [n])).filter((n) => FRAMES.indexOf(n.type) >= 0 && n.visible);

  async function variable(id) {
    const v = await figma.variables.getVariableByIdAsync(id); if (!v || v.resolvedType !== "COLOR") return null;
    const set = await figma.variables.getVariableCollectionByIdAsync(v.variableCollectionId); if (!set) return null;
    async function color(v, mode, depth) {
      const raw = mode in v.valuesByMode ? v.valuesByMode[mode] : v.valuesByMode[Object.keys(v.valuesByMode)[0]];
      if (raw && raw.type === "VARIABLE_ALIAS") { const next = depth < 10 ? await figma.variables.getVariableByIdAsync(raw.id) : null; return next ? color(next, mode, depth + 1) : null; }
      return raw && raw.r !== undefined ? hex(raw) : null;
    }
    const night = set.modes.filter((m) => /dark|night/i.test(m.name))[0], day = set.modes.filter((m) => /light|day/i.test(m.name))[0];
    const light = await color(v, day ? day.modeId : set.defaultModeId, 0); if (!light) return null;
    return { name: v.name, light, dark: night ? await color(v, night.modeId, 0) : null };
  }
  async function colors() {
    const all = [];
    for (const v of await figma.variables.getLocalVariablesAsync()) {
      if (v.resolvedType === "COLOR") { const c = await variable(v.id); if (c) all.push({ name: v.name, kind: "COLOR", light: c.light, dark: c.dark }); }
      else if (v.resolvedType === "FLOAT") { const n = v.valuesByMode[Object.keys(v.valuesByMode)[0]]; if (typeof n === "number") all.push({ name: v.name, kind: "FLOAT", light: n }); }
    }
    figma.ui.postMessage({ kind: "design", text: all.some((v) => v.kind === "COLOR") ? JSON.stringify(designSystem(figma.root.name.slice(0, 60), all), null, 2) : "" });
  }
  async function component(node) { const main = await node.getMainComponentAsync(); return !main ? "" : main.parent && main.parent.type === "COMPONENT_SET" ? main.parent.name : main.name; }

  async function run() {
    const mine = ++round_, chosen = frames(), ids = screenIds(chosen), screens = [], images = {};
    figma.ui.postMessage({ kind: "working", count: chosen.length });
    try {
      for (const frame of chosen) {
        const missing = [];
        const route = async (id) => { if (ids[id]) return ids[id]; const n = await figma.getNodeByIdAsync(id); if (!n) return null; missing.push(n.name); return slug(n.name); };
        const { id, document, images: wanted, notes } = await convert(frame, { id: ids[frame.id], variable, component, route });
        for (const name of missing) notes.push(`This screen leads to “${name}”, which is not selected.`);
        screens.push({ id, document, notes });
        for (const i of wanted) if (!images[i.key]) {
          const picture = i.hash ? figma.getImageByHash(i.hash) : null, node = i.node ? await figma.getNodeByIdAsync(i.node) : null;
          const bytes = picture ? await picture.getBytesAsync() : node ? await node.exportAsync({ format: "PNG", constraint: { type: "SCALE", value: 2 } }) : null;
          if (bytes) images[i.key] = bytes;
        }
        if (mine !== round_) return;
      }
      figma.ui.postMessage({ kind: "done", screens, images });
    } catch (e) { if (mine === round_) figma.ui.postMessage({ kind: "failed", message: String(e && e.message || e) }); }
  }
  figma.on("selectionchange", run);
  figma.ui.onmessage = (m) => { if (m === "ready" || m === "again") run(); if (m === "design") colors().catch(() => figma.notify("The variables could not be read.")); if (m === "design-copied") figma.notify("Copied. Paste it on the Design system page of your project."); if (m === "no-design") figma.notify("This file has no color variables."); if (m === "copied") figma.notify("Copied. Paste it into the dashboard under Import."); };
}
