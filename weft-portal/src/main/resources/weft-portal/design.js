"use strict";
// Design systems: made from one color, taken from a ready-made set, or read from Figma variables and design-token files.
const weftDesign = (make) => {
  const clamp = (n, a, b) => Math.min(b, Math.max(a, n)), HEX = /^#[0-9a-f]{6}([0-9a-f]{2})?$/i;
  const rgb = (hex) => { const h = hex.length === 9 ? "#" + hex.slice(3) : hex; return [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16)); }, hex = (c) => "#" + c.map((v) => Math.round(clamp(v, 0, 255)).toString(16).padStart(2, "0")).join("").toUpperCase();
  const light = (h) => { const [r, g, b] = rgb(h).map((v) => { v /= 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
  const contrast = (a, b) => { const x = light(a), y = light(b); return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05); };
  // Colors are mixed in OKLCH, where the same lightness looks equally light in every hue.
  function lch(h) { const [r, g, b] = rgb(h).map((v) => { v /= 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }), l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b), m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b), s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b), L = 0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s, A = 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s, B = 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s; return [L, Math.hypot(A, B), (Math.atan2(B, A) * 180) / Math.PI]; }
  function color(L, C, H) {
    // Less color until the screen can show it.
    for (let c = C; ; c -= 0.005) { const a = Math.max(c, 0) * Math.cos((H * Math.PI) / 180), b = Math.max(c, 0) * Math.sin((H * Math.PI) / 180), l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3, m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3, s = (L - 0.0894841775 * a - 1.291485548 * b) ** 3, out = [4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s, -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s]; if (c <= 0 || out.every((v) => v >= -0.001 && v <= 1.001)) return hex(out.map((v) => { v = clamp(v, 0, 1); return 255 * (v <= 0.0031308 ? 12.92 * v : 1.055 * v ** (1 / 2.4) - 0.055); })); }
  }
  /** All colors of a light and a dark theme from one [seed]. The seed itself stays the main color if white or black can be read on it. */
  function from(seed) {
    const [L, C, H] = lch(seed), c = Math.max(C, 0.02), quiet = Math.min(C * 0.35, 0.05), faint = Math.min(C * 0.12, 0.012), third = H + 60;
    const role = (k, l, chroma, hue, on) => ({ [k]: color(l, chroma, hue), ["on" + k[0].toUpperCase() + k.slice(1)]: color(on, Math.min(chroma, 0.05), hue) });
    let main = seed.toUpperCase(); for (let l = Math.min(L, 0.62); contrast(main, "#FFFFFF") < 4.6; l -= 0.01) main = color(l, C, H);
    return {
      light: { primary: main, onPrimary: "#FFFFFF", ...role("primaryContainer", 0.92, Math.min(c, 0.06), H, 0.3), ...role("secondary", 0.48, quiet, H, 0.99), ...role("secondaryContainer", 0.93, quiet * 0.7, H, 0.3), ...role("tertiary", 0.48, Math.min(c, 0.1), third, 0.99), ...role("tertiaryContainer", 0.92, Math.min(c, 0.06), third, 0.3), background: color(0.985, faint, H), onBackground: color(0.22, faint, H), surface: color(0.985, faint, H), onSurface: color(0.22, faint, H), surfaceVariant: color(0.92, faint * 1.6, H), onSurfaceVariant: color(0.42, faint * 1.6, H), surfaceContainerLow: color(0.97, faint, H), surfaceContainer: color(0.955, faint, H), surfaceContainerHigh: color(0.94, faint, H), surfaceContainerHighest: color(0.925, faint, H), outline: color(0.58, faint * 1.6, H), error: "#B3261E", onError: "#FFFFFF" },
      dark: { ...role("primary", 0.83, Math.min(c, 0.12), H, 0.27), ...role("primaryContainer", 0.4, Math.min(c, 0.09), H, 0.93), ...role("secondary", 0.83, quiet, H, 0.28), ...role("secondaryContainer", 0.38, quiet, H, 0.93), ...role("tertiary", 0.83, Math.min(c, 0.09), third, 0.28), ...role("tertiaryContainer", 0.4, Math.min(c, 0.08), third, 0.93), background: color(0.18, faint, H), onBackground: color(0.92, faint, H), surface: color(0.18, faint, H), onSurface: color(0.92, faint, H), surfaceVariant: color(0.35, faint * 1.6, H), onSurfaceVariant: color(0.82, faint * 1.6, H), surfaceContainerLow: color(0.21, faint, H), surfaceContainer: color(0.23, faint, H), surfaceContainerHigh: color(0.27, faint, H), surfaceContainerHighest: color(0.31, faint, H), outline: color(0.64, faint * 1.6, H), error: "#F2B8B5", onError: "#601410" },
    };
  }
  const corners = (r) => ({ small: Math.round(r * 0.5), medium: r, large: Math.round(r * 1.6) }), gaps = (g) => ({ small: Math.round(g * 0.5), medium: g, large: g * 2 });
  const make1 = (name, seed, r, g = 12, fontScale = 1) => ({ name, seed, theme: { ...from(seed), radius: corners(r), spacing: gaps(g), fontScale } });
  const ready = [make1("Fern", "#0B6E4F", 14), make1("Harbor", "#1F5F9E", 10), make1("Clay", "#A33B20", 18), make1("Plum", "#7A2F8D", 22), make1("Ink", "#33415C", 4, 10), make1("Marigold", "#8A5300", 16), make1("Rose", "#C2255C", 26), make1("Lagoon", "#0F6B78", 12)];
  // Twelve hue families, each with nine combinations of density, contrast and type.
  const families = ["Berry","Ember","Honey","Citrus","Moss","Forest","Jade","Ocean","Cobalt","Iris","Orchid","Mulberry"];
  const profiles = [
    ["Ledger",4,8,.95,.46,.09], ["Paper",6,14,1.1,.42,.06], ["Grid",8,10,1,.51,.12],
    ["Studio",12,12,1,.49,.16], ["Calm",14,16,1.05,.47,.075], ["Canvas",16,14,1.1,.53,.14],
    ["Bloom",20,12,1,.48,.19], ["Cloud",24,16,1.15,.44,.10], ["Play",28,14,1.05,.52,.20]
  ];
  ready.forEach(r=>r.family="Originals");
  families.forEach((family,i)=>{
    for (const [profile,r,g,scale,l,c] of profiles)
      ready.push({...make1(family+" "+profile,color(l,c,5+i*30),r,g,scale),family});
  });


  // ---- Reading files ----
  const camel = (path) => { const words = path.join(" ").replace(/[^A-Za-z0-9]+/g, " ").trim().split(" ").filter((w, i, all) => w && !(i && /^(default|color|colors|value)$/i.test(w) && all.length > 1)); return words.map((w, i) => (i ? w[0].toUpperCase() + w.slice(1) : w[0].toLowerCase() + w.slice(1))).join("").replace(/^[0-9]+/, ""); };
  /** What other tools call the colors of a theme. */
  const SAME = { brand: "primary", accent: "tertiary", bg: "background", danger: "error", border: "outline", text: "onBackground", foreground: "onBackground", card: "surface", muted: "surfaceVariant" };
  const paint = (v) => { if (typeof v !== "string") { if (v && Array.isArray(v.components)) return hex(v.components.map((n) => n * 255)); return null; } const s = v.trim(); if (HEX.test(s)) return s.length === 9 ? (s.slice(7).toLowerCase() === "ff" ? s.slice(0, 7) : "#" + s.slice(7) + s.slice(1, 7)).toUpperCase() : s.toUpperCase(); if (/^#[0-9a-f]{3}$/i.test(s)) return ("#" + [...s.slice(1)].map((c) => c + c).join("")).toUpperCase(); const m = s.match(/^rgba?\(\s*(\d+)[,\s]+(\d+)[,\s]+(\d+)/i); return m ? hex(m.slice(1, 4).map(Number)) : null; };
  /** Reads what Weft's plugin for Figma copied, a file of design tokens, or a theme from a Weft screen. Returns {name, theme, notes}. */
  function read(textOrData) {
    let d; try { d = typeof textOrData === "string" ? JSON.parse(textOrData) : textOrData; } catch { throw new Error("This is not a JSON file."); }
    if (!d || typeof d !== "object" || Array.isArray(d)) throw new Error("There is no design system in this file.");
    const theme = { light: {}, dark: {}, radius: {}, spacing: {} }, notes = []; let left = 0;
    const take = (t) => { for (const part of ["light", "dark"]) for (const [k, v] of Object.entries(t?.[part] ?? {})) { const c = paint(v), n = camel([k]); if (c && n) theme[part][n] = c.length === 9 ? "#" + c.slice(1) : c; else left++; } for (const part of ["radius", "spacing"]) for (const [k, v] of Object.entries(t?.[part] ?? {})) if (Number.isFinite(+v)) theme[part][camel([k])] = clamp(+v, 0, 200); if (Number.isFinite(t?.fontScale)) theme.fontScale = clamp(t.fontScale, 0.5, 2); };
    if (d.weft === "design") take(d.theme);
    else if (Array.isArray(d.screens)) for (const s of d.screens) take((s.document ?? s).theme);
    else if (d.theme && typeof d.theme === "object" && (d.theme.light || d.theme.dark)) take(d.theme);
    else if (d.light && Object.values(d.light).some((v) => paint(v))) take(d);
    else {
      const all = new Map(), walk = (n, path, type, depth) => { if (depth > 12 || !n || typeof n !== "object") return; const t = n.$type ?? n.type ?? type, v = n.$value ?? (typeof n.value !== "object" || n.type ? n.value : undefined); if (v !== undefined) { all.set(path.join("."), { path, type: typeof t === "string" ? t : "", v }); return; } for (const [k, c] of Object.entries(n)) if (!k.startsWith("$")) walk(c, [...path, k], typeof t === "string" ? t : type, depth + 1); };
      walk(d, [], "", 0);
      const value = (v, depth = 0) => { const m = typeof v === "string" && v.match(/^\{([^}]+)\}$/); if (!m || depth > 10) return v; const next = all.get(m[1]) ?? [...all].find(([k]) => k.endsWith("." + m[1]))?.[1]; return next ? value(next.v, depth + 1) : null; };
      for (const { path, type, v } of all.values()) {
        const real = value(v), mode = path.find((p) => /^(light|dark)$/i.test(p))?.toLowerCase(), rest = path.filter((p) => !/^(light|dark|global|core|tokens?)$/i.test(p)), c = paint(real), size = typeof real === "object" && real ? +real.value : parseFloat(real);
        if (c && (type === "" || /colou?r/i.test(type))) { const n = camel(rest.filter((p, i) => !(i === 0 && /^colou?rs?$/i.test(p) && rest.length > 1))); if (!n) { left++; continue; } if (mode !== "dark") theme.light[n] = c; if (mode !== "light") theme.dark[n] ??= c; if (mode === "dark") theme.dark[n] = c; }
        else if (Number.isFinite(size) && /radius|corner|round/i.test(path.join(" ") + type)) theme.radius[camel(rest.slice(-1))] = clamp(size, 0, 200);
        else if (Number.isFinite(size) && /spac|gap|padding/i.test(path.join(" ") + type)) theme.spacing[camel(rest.slice(-1))] = clamp(size, 0, 200);
        else left++;
      }
    }
    if (!Object.keys(theme.light).length && !Object.keys(theme.dark).length) throw new Error("There are no colors in this file.");
    for (const part of [theme.light, theme.dark]) for (const [k, same] of Object.entries(SAME)) if (part[k] && !part[same]) part[same] = part[k];
    if (!theme.light.primary) notes.push("No color is called “primary”. Choose your main color below, and the missing ones are made from it."); if (left) notes.push(`${left} ${left === 1 ? "entry was" : "entries were"} left out, because screens cannot use ${left === 1 ? "it" : "them"}.`);
    return { name: typeof d.name === "string" ? d.name.slice(0, 60) : "", theme, notes };
  }
  /** Fills the gaps of an imported theme with colors made from its main one. */
  const complete = (theme) => { const base = from(theme.light?.primary ?? theme.dark?.primary ?? "#0B6E4F"), out = { ...theme }; for (const part of ["light", "dark"]) { const own = theme[part] ?? {}, made = { ...base[part] }; for (const k of Object.keys(own)) { const on = "on" + k[0].toUpperCase() + k.slice(1); if (made[on] && !own[on]) made[on] = contrast(own[k], "#FFFFFF") >= contrast(own[k], "#17201C") ? "#FFFFFF" : "#17201C"; } out[part] = { ...made, ...own }; } return out; };
  const PAIRS = [["primary", "onPrimary", "Buttons"], ["primaryContainer", "onPrimaryContainer", "Highlights"], ["secondaryContainer", "onSecondaryContainer", "Quiet buttons"], ["surface", "onSurface", "Text"], ["surfaceVariant", "onSurfaceVariant", "Cards and hints"], ["error", "onError", "Errors"]];
  return { from, ready, corners, gaps, read, complete, contrast, PAIRS };
};
