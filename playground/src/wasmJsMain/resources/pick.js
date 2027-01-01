"use strict";
// Pickers for what goes into a part: icons, pictures, colors, values and lists. app.js opens them from its form.
const weftPick = ({ make, status, screen, icons, thumbnail, addresses, upload, busy }) => {
  const keep = (k, v) => { try { if (v === undefined) return JSON.parse(localStorage.getItem("weft." + k)); localStorage.setItem("weft." + k, JSON.stringify(v)); } catch { /* not kept */ } return null; };
  const words = (name) => name.replace(/([a-z])([A-Z0-9])/g, "$1 $2").replace(/([0-9])([A-Z])/g, "$1 $2").toLowerCase();
  const button = (text, on, props = {}) => make("button", { type: "button", textContent: text, onclick: on, ...props });
  const named = (e, name) => { e.setAttribute("aria-label", name); if (!e.title) e.title = name; return e; };
  function drawing(path) { const s = document.createElementNS("http://www.w3.org/2000/svg", "svg"), p = document.createElementNS("http://www.w3.org/2000/svg", "path"); s.setAttribute("viewBox", "0 0 24 24"); s.setAttribute("aria-hidden", "true"); p.setAttribute("d", path); s.append(p); return s; }
  const isAddress = (v) => /^https?:\/\//.test(v ?? "");
  /** A small picture from an address. The server loads it, since this page may not. */
  function photo(url, alt = "") { const i = make("img", { alt }); thumbnail(url).then((u) => { if (u) i.src = u; else i.classList.add("missing"); }); return i; }
  const draw = (data) => isAddress(data) ? photo(data) : drawing(data);

  // ---- The small window under a field ----
  let pop = null;
  function close(focus) { if (!pop) return; const { box, anchor } = pop; pop = null; box.remove(); if (focus) anchor()?.focus(); }
  function place() {
    if (!pop) return; const { box, anchor } = pop, a = anchor(); if (!a) return close(); 
    // On a phone it takes the whole width under the field, so the keyboard does not hide both.
    if (innerWidth <= 640) { const f = (a.closest(".pick, .cell") ?? a).getBoundingClientRect(), top = Math.max(0, f.bottom + 6); box.style.cssText = innerHeight - top < 260 ? "" : `top:${top}px;bottom:auto;max-height:${innerHeight - top - 8}px`; return; }
    const r = a.closest(".field, .cell")?.getBoundingClientRect() ?? a.getBoundingClientRect(), w = Math.min(380, innerWidth - 16), below = innerHeight - r.bottom - 14, up = r.top - 14, h = Math.min(box.scrollHeight + 2, 420), over = below < h && up > below;
    box.style.width = w + "px"; box.style.left = Math.max(8, Math.min(r.left, innerWidth - w - 8)) + "px"; box.style.maxHeight = Math.max(160, Math.min(420, over ? up : below)) + "px"; box.style.top = over ? "auto" : r.bottom + 5 + "px"; box.style.bottom = over ? innerHeight - r.top + 5 + "px" : "auto";
  }
  /** [key] names the field it belongs to. The form is drawn again after each change, so the field is looked up each time. */
  function open(key, label, ...kids) {
    close(); const box = make("div", { className: "pop" }, ...kids); box.setAttribute("role", "dialog"); box.setAttribute("aria-label", label);
    // The field keeps the cursor while someone presses something here.
    box.onmousedown = (e) => { if (!e.target.closest("input, select")) e.preventDefault(); };
    pop = { box, key, anchor: () => [...document.querySelectorAll("#form [data-key]")].find((e) => e.dataset.key === key) }; document.body.append(box); if (innerWidth <= 640) { const a = pop.anchor(); (a?.closest(".pick, .cell") ?? a)?.scrollIntoView({ block: "start" }); } place(); return box;
  }
  addEventListener("pointerdown", (e) => { if (pop && !pop.box.contains(e.target) && !pop.anchor()?.closest(".field, .cell")?.contains(e.target)) close(); }, true);
  addEventListener("keydown", (e) => { if (e.key === "Escape" && pop) { e.stopImmediatePropagation(); e.preventDefault(); close(true); } }, true);
  addEventListener("resize", place); document.addEventListener("scroll", (e) => { if (pop && !pop.box.contains(e.target)) place(); }, true);
  /** Arrow keys move through a grid of buttons. */
  function arrows(grid, back) {
    grid.addEventListener("keydown", (e) => {
      const all = [...grid.querySelectorAll("button")], i = all.indexOf(document.activeElement); if (i < 0) return;
      const top = all[0].offsetTop, wide = Math.max(1, all.findIndex((b) => b.offsetTop > top) < 0 ? all.length : all.findIndex((b) => b.offsetTop > top)), step = { ArrowRight: 1, ArrowLeft: -1, ArrowDown: wide, ArrowUp: -wide }[e.key]; if (!step) return;
      e.preventDefault(); if (i + step < 0) back?.(); else all[Math.min(all.length - 1, i + step)].focus();
    });
  }

  // ---- Icons ----
  const STYLES = [["filled", "Filled"], ["outlined", "Outlined"], ["rounded", "Rounded"], ["sharp", "Sharp"]], loaded = {}; let index = null;
  const get = (name) => loaded[name] ??= fetch(`icons/${name}.json`).then((r) => { if (!r.ok) throw new Error(); return r.json(); }).catch((e) => { delete loaded[name]; throw e; });
  let style = STYLES.some(([s]) => s === keep("icons.style")) ? keep("icons.style") : "filled";
  const recent = () => (keep("icons.recent") ?? []).filter((r) => r?.n && r.s), starred = () => new Set(keep("icons.starred") ?? []);
  const POPULAR = "home search menu close add check arrowBack arrowForward favorite star person settings shoppingCart notifications mail call place event schedule photoCamera image playArrow share edit delete download info lock visibility thumbUp chat send bookmark language work creditCard localShipping restaurant fitnessCenter flight directionsCar pets school lightMode darkMode cloud wifi filterList moreVert".split(" ");
  // What people type, and what the icons are called.
  const ALSO = { basket: "shopping", bag: "shopping", buy: "shopping shop", trash: "delete", bin: "delete", remove: "delete", heart: "favorite", like: "favorite thumb", love: "favorite", user: "person account", profile: "person account", account: "person", people: "group", team: "group", gear: "settings", cog: "settings", options: "settings tune", bell: "notifications", alert: "notifications warning", email: "mail", letter: "mail", phone: "call", clock: "schedule time", time: "schedule", date: "event calendar", calendar: "event", photo: "image camera", picture: "image photo", gallery: "photo collections", video: "movie videocam", film: "movie", music: "note audio", song: "music", sound: "volume", speaker: "volume", location: "place map", pin: "place push", marker: "place", address: "place home", plus: "add", new: "add fiber", minus: "remove", cross: "close cancel", x: "close", tick: "check done", ok: "check", yes: "check thumb", back: "arrow", left: "arrow", right: "arrow", next: "arrow navigate", previous: "arrow navigate", eye: "visibility", show: "visibility", hide: "visibility", password: "lock key", key: "vpn", safe: "security shield", money: "attach payments savings", cash: "payments money", dollar: "attach money", card: "credit", pay: "payment credit", delivery: "shipping", truck: "shipping", package: "inventory", box: "inventory", gift: "redeem giftcard", food: "restaurant fastfood", eat: "restaurant", tea: "cafe emoji", coffee: "cafe", drink: "bar cafe", car: "directions", bus: "directions", bike: "directions pedal", plane: "flight", travel: "flight luggage", hotel: "bed", gym: "fitness", sport: "sports", ball: "sports", doctor: "medical hospital", health: "medical", pill: "medication", dog: "pets", cat: "pets", animal: "pets", plant: "florist grass eco", leaf: "eco", tree: "park forest", sun: "sunny light", moon: "dark night", weather: "sunny cloud", rain: "umbrella water", fire: "whatshot fireplace department", hot: "whatshot", flash: "bolt", power: "bolt", energy: "bolt", idea: "lightbulb", lamp: "light", write: "edit create", pencil: "edit", pen: "edit draw", save: "bookmark", folder: "file", document: "description article", page: "description", paper: "description article", news: "newspaper feed", question: "help", support: "help headset", chat: "message forum", comment: "chat", talk: "chat voice", world: "public language", globe: "public language", web: "public language", link: "insert", computer: "laptop desktop", mobile: "smartphone", chart: "bar trending analytics", graph: "chart trending", stats: "chart analytics", trophy: "emoji events", win: "emoji events", award: "emoji military premium", smile: "satisfied mood emoji", happy: "satisfied mood", sad: "dissatisfied mood", face: "mood emoji", exit: "logout", signout: "logout", enter: "login", filter: "tune", list: "menu format", dots: "more", refresh: "sync autorenew", reload: "refresh", error: "warning report", house: "home", job: "work", office: "business", building: "apartment business", book: "menu library", study: "school", learn: "school", child: "care toys", baby: "child", game: "sports videogame", robot: "smart toy", ai: "auto awesome smart", magic: "auto awesome", sparkle: "auto awesome", cut: "content" };
  /** The best matches first: the whole name, then its beginning, then any word, then other names for the same thing. */
  function find(query, names) {
    const asked = query.toLowerCase().trim().split(/\s+/).filter(Boolean); if (!asked.length) return names;
    const scored = [];
    for (const n of names) {
      const w = words(n), parts = w.split(" "); let score = 0;
      for (const q of asked) { const s = w === q || n.toLowerCase() === q ? 0 : parts[0] === q ? 1 : parts.includes(q) ? 2 : w.startsWith(q) ? 3 : parts.some((p) => p.startsWith(q)) ? 4 : q.length > 2 && n.toLowerCase().includes(q) ? 6 : (ALSO[q] ?? "").split(" ").some((a) => a && parts.some((p) => p === a)) ? 5 : -1; if (s < 0) { score = -1; break; } score += s; }
      if (score >= 0) scored.push([score + n.length / 100, n]);
    }
    return scored.sort((a, b) => a[0] - b[0]).map(([, n]) => n);
  }
  /** The name an icon gets in this screen, and what the screen has to learn for it. */
  function use(n, s, path) {
    const own = screen().icons ?? {}, plain = n + (s === "filled" || s === "own" ? "" : s[0].toUpperCase() + s.slice(1));
    for (const [k, v] of Object.entries(own)) if (v === path) return [k, {}];
    for (const [k, v] of Object.entries(icons)) if (!(k in own) && v === path) return [k, {}];
    let name = plain, i = 2; while (name in own || name in icons) name = plain + i++; return [name, { [name]: path }];
  }
  const remember = (n, s) => keep("icons.recent", [{ n, s }, ...recent().filter((r) => r.n !== n || r.s !== s)].slice(0, 24));
  function styles(changed) {
    const bar = make("div", { className: "switch", role: "group" }, ...STYLES.map(([id, label]) => button(label, () => { style = id; keep("icons.style", id); mark(); changed(); }, { value: id }))); bar.setAttribute("aria-label", "Icon style");
    const mark = () => { for (const b of bar.children) b.setAttribute("aria-pressed", b.value === style); }; mark(); return bar;
  }
  const failed = () => make("p", { className: "hint", textContent: "The icons could not be loaded. Check your connection and try again." });

  /** The list under an icon field. Returns what to do with each key someone types there. */
  function iconList(key, pick) {
    let query = "", wanted = 0; const grid = make("div", { className: "icon-grid" }), note = make("p", { className: "hint" }); note.setAttribute("role", "status");
    const box = open(key, "Choose an icon", styles(() => show()), note, grid, make("div", { className: "pop-foot" }, button("All icons…", () => { close(); iconWindow(query, pick); }, { className: "primary" }), button("From your files…", () => { close(); iconFile(pick); })));
    arrows(grid, () => pop?.anchor()?.focus());
    async function show() {
      const mine = ++wanted, s = style; let all; try { all = await get(s); } catch { if (mine === wanted) grid.replaceChildren(failed()); return; } if (mine !== wanted) return;
      const mineFirst = query ? [] : recent().filter((r) => r.s === s && all[r.n]).map((r) => r.n), found = query ? find(query, Object.keys(all)) : [...new Set([...mineFirst, ...POPULAR.filter((n) => all[n])])];
      note.textContent = query ? found.length ? `${found.length} ${found.length === 1 ? "icon" : "icons"}` : "No icon matches. Try another word." : mineFirst.length ? "Recent and popular" : "Popular. Type to search all of them.";
      grid.replaceChildren(...found.slice(0, 48).map((n) => named(make("button", { type: "button", onclick: () => take(n, s, all[n]) }, drawing(all[n])), words(n)))); first = found[0] ? () => take(found[0], s, all[found[0]]) : null; place();
    }
    let first = null; const take = (n, s, path) => { remember(n, s); close(); pick(...use(n, s, path)); }; show();
    return { search: (q) => { query = q; show(); }, enter: () => first?.(), into: () => box.querySelector(".icon-grid button")?.focus() };
  }

  /** Every icon, by category. */
  async function iconWindow(query, pick) {
    const search = make("input", { type: "search", placeholder: "Search 2,100 icons", value: query }), side = make("div", { className: "kinds" }), grid = make("div", { className: "icon-grid big" }), about = make("div", { className: "chosen" }), count = make("p", { className: "hint" }), end = make("div", { className: "end" }); search.setAttribute("aria-label", "Search icons"); count.setAttribute("role", "status"); side.setAttribute("role", "group"); side.setAttribute("aria-label", "Categories");
    const box = library("Icons", [search, styles(() => { chosen = null; draw(); })], side, make("div", { className: "shelf" }, count, grid, end), make("div", { className: "library-foot" }, about, button("From your files…", () => { box.close(); iconFile(pick); }), button("Use this icon", () => take(), { className: "primary", disabled: true })));
    const go = box.querySelector(".library-foot .primary"); let all = {}, list = [], shown = 0, chosen = null, kind = "All";
    const take = () => { if (!chosen) return; const { n, s, path } = chosen; remember(n, s); box.close(); pick(...use(n, s, path)); };
    const see = new IntersectionObserver((e) => { if (e.some((x) => x.isIntersecting)) more(); }, { root: box.querySelector(".shelf"), rootMargin: "300px" }); see.observe(end); box.addEventListener("close", () => see.disconnect()); arrows(grid, () => search.focus());
    function more() { const next = list.slice(shown, shown + 180); shown += next.length; grid.append(...next.map(tile)); }
    function tile({ n, s, path }) { const b = named(make("button", { type: "button", onclick: () => choose({ n, s, path }, b), ondblclick: take }, draw_(path), make("span", { textContent: words(n) })), words(n)); b.setAttribute("aria-pressed", "false"); return b; }
    const draw_ = (path) => isAddress(path) ? photo(path) : drawing(path);
    function choose(c, b) {
      chosen = c; for (const x of grid.querySelectorAll("[aria-pressed=true]")) x.setAttribute("aria-pressed", "false"); b?.setAttribute("aria-pressed", "true"); go.disabled = !c;
      const star = c && c.s !== "own" ? button("", () => { const all = starred(); if (!all.delete(c.n)) all.add(c.n); keep("icons.starred", [...all]); sides(); star.setAttribute("aria-pressed", all.has(c.n)); star.textContent = all.has(c.n) ? "★ Favorite" : "☆ Favorite"; }, { className: "quiet" }) : null; if (star) { const on = starred().has(c.n); star.setAttribute("aria-pressed", on); star.textContent = on ? "★ Favorite" : "☆ Favorite"; }
      about.replaceChildren(...c ? [make("span", { className: "sizes" }, draw_(c.path), draw_(c.path), draw_(c.path)), make("b", { textContent: words(c.n) }), ...(star ? [star] : [])] : [make("span", { className: "hint", textContent: "Choose an icon to see it larger. Drawn by Google, Apache License 2.0." })]);
    }
    const own = () => Object.entries(screen().icons ?? {}).map(([n, path]) => ({ n, s: "own", path }));
    function sides() { const kinds = [["All", Object.keys(all).length], ["Recent", recent().length], ["Favorites", starred().size], ["In this screen", own().length], ...Object.entries(index ?? {}).map(([k, v]) => [k, v.length])]; side.replaceChildren(...kinds.filter(([, n]) => n).map(([k, n]) => { const b = make("button", { type: "button", onclick: () => { kind = k; search.value = ""; draw(); } }, k, make("span", { textContent: n })); b.setAttribute("aria-pressed", k === kind); return b; })); }
    let turn = 0; async function draw() {
      const mine = ++turn; try { index ??= await get("index"); all = await get(style); } catch { if (mine === turn) grid.replaceChildren(failed()); return; } if (mine !== turn) return;
      const q = search.value.trim(), plain = (names) => names.filter((n) => all[n]).map((n) => ({ n, s: style, path: all[n] })); if (q) kind = "All";
      if (kind === "Recent") { const maps = Object.fromEntries(await Promise.all([...new Set(recent().map((r) => r.s))].map(async (s) => [s, await get(s)]))); if (mine !== turn) return; list = recent().filter((r) => maps[r.s]?.[r.n]).map((r) => ({ ...r, path: maps[r.s][r.n] })); }
      else list = kind === "In this screen" ? own() : plain(kind === "All" ? find(q, Object.keys(all)) : kind === "Favorites" ? [...starred()] : index[kind] ?? []);
      sides(); shown = 0; grid.replaceChildren(); more(); choose(null); count.textContent = list.length ? `${list.length.toLocaleString("en")} ${list.length === 1 ? "icon" : "icons"}${q ? ` for “${q}”` : kind === "All" ? "" : ` in ${kind}`}` : "No icon matches. Try another word."; box.querySelector(".shelf").scrollTop = 0;
    }
    let typing = 0; search.oninput = () => { clearTimeout(typing); typing = setTimeout(draw, 120); }; search.onkeydown = (e) => { if (e.key === "Enter") { e.preventDefault(); grid.querySelector("button")?.click(); take(); } if (e.key === "ArrowDown") { e.preventDefault(); grid.querySelector("button")?.focus(); } };
    choose(null); await draw(); search.focus();
  }

  /** A large window with a search on top, a list at the side, and the choice at the bottom. */
  function library(title, top, side, shelf, foot) {
    const box = make("dialog", { className: "library" }, make("div", { className: "library-top" }, make("h2", { textContent: title }), ...top, named(button("✕", () => box.close(), { className: "quiet" }), "Close")), side, shelf, foot); box.setAttribute("aria-label", title); box.onclose = () => box.remove(); box.onclick = (e) => { if (e.target === box) box.close(); }; document.body.append(box); box.showModal(); return box;
  }
  function choose(accept, many, on) { const f = make("input", { type: "file", accept, multiple: many }); f.hidden = true; f.setAttribute("aria-label", "File"); document.body.append(f); f.onchange = () => { const files = [...f.files]; f.remove(); if (files.length) on(files); }; f.oncancel = () => f.remove(); f.click(); }
  /** An SVG becomes a drawing that takes the color of the text. A photo or a logo keeps its own colors. */
  function iconFile(pick) {
    choose(".svg,image/svg+xml,image/png,image/jpeg,image/webp,image/gif", false, async ([file]) => {
      const name = file.name.replace(/\.[^.]*$/, "").toLowerCase().replace(/[^a-z0-9]+(.)?/g, (_, c) => (c ?? "").toUpperCase()).replace(/^[^a-z]+/i, "").slice(0, 30) || "icon";
      try {
        if (/svg/.test(file.type) || /\.svg$/i.test(file.name)) { if (file.size > 300_000) throw new Error("this drawing is too detailed for an icon. The most is 300 KB"); return pick(...use(name, "own", svgPath(await file.text()))); }
        const url = await upload(file, 256); if (url) pick(...use(name, "own", url));
      } catch (e) { status(`Could not use ${file.name}: ${e.message}.`); }
    });
  }

  // ---- An SVG file as one path on a canvas of 24 by 24 ----
  const n2 = (v) => String(Math.round(v * 100) / 100).replace(/^(-?)0\./, "$1.");
  /** Lines and curves with absolute positions: ["M",x,y], ["L",x,y], ["C",x1,y1,x2,y2,x,y], ["Z"]. */
  function steps(d) {
    const out = [], parts = d.match(/[a-z][^a-z]*/gi) ?? []; let x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0, last = "";
    for (const part of parts.flatMap((p) => /e/i.test(p[0]) ? [] : [p])) {
      const letter = part[0], k = letter.toUpperCase(), rel = letter !== k, arc = k === "A"; let v;
      if (arc) { v = []; const t = part.slice(1); let i = 0, at = 0; const num = /[\s,]*([-+]?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?)/iy, flag = /[\s,]*([01])/y; for (;;) { const re = at % 7 === 3 || at % 7 === 4 ? flag : num; re.lastIndex = i; const m = re.exec(t); if (!m) break; v.push(+m[1]); i = re.lastIndex; at++; } } else v = (part.slice(1).match(/[-+]?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?/gi) ?? []).map(Number);
      const size = { M: 2, L: 2, H: 1, V: 1, C: 6, S: 4, Q: 4, T: 2, A: 7, Z: 0 }[k]; if (size === undefined) throw new Error("the drawing has a part that cannot be read");
      if (!size) { out.push(["Z"]); x = sx; y = sy; last = k; continue; }
      for (let i = 0; i + size <= v.length; i += size) {
        const a = v.slice(i, i + size), ox = rel ? x : 0, oy = rel ? y : 0, to = (nx, ny) => { x = nx; y = ny; };
        if (k === "M") { to(a[0] + ox, a[1] + oy); if (i === 0) { out.push(["M", x, y]); sx = x; sy = y; } else out.push(["L", x, y]); }
        else if (k === "L") { to(a[0] + ox, a[1] + oy); out.push(["L", x, y]); } else if (k === "H") { to(a[0] + ox, y); out.push(["L", x, y]); } else if (k === "V") { to(x, a[0] + oy); out.push(["L", x, y]); }
        else if (k === "C" || k === "S") { const again = /[CS]/.test(last), p = k === "C" ? a.slice(0, 2).map((n, j) => n + (j ? oy : ox)) : again ? [2 * x - cx, 2 * y - cy] : [x, y], r = k === "C" ? a.slice(2) : a; cx = r[0] + ox; cy = r[1] + oy; to(r[2] + ox, r[3] + oy); out.push(["C", ...p, cx, cy, x, y]); }
        else if (k === "Q" || k === "T") { const px = x, py = y, q = k === "Q" ? [a[0] + ox, a[1] + oy] : /[QT]/.test(last) ? [2 * x - cx, 2 * y - cy] : [x, y], r = k === "Q" ? a.slice(2) : a; [cx, cy] = q; to(r[0] + ox, r[1] + oy); out.push(["C", px + 2 / 3 * (cx - px), py + 2 / 3 * (cy - py), x + 2 / 3 * (cx - x), y + 2 / 3 * (cy - y), x, y]); }
        else { const px = x, py = y; to(a[5] + ox, a[6] + oy); out.push(...bow(px, py, a[0], a[1], a[2], a[3], a[4], x, y)); }
        last = k;
      }
    }
    return out;
  }
  /** An arc as curves, as in the SVG standard, F.6. */
  function bow(x1, y1, rx, ry, turn, big, sweep, x2, y2) {
    rx = Math.abs(rx); ry = Math.abs(ry); if (!rx || !ry) return [["L", x2, y2]]; if (x1 === x2 && y1 === y2) return [];
    const f = turn * Math.PI / 180, c = Math.cos(f), s = Math.sin(f), dx = (x1 - x2) / 2, dy = (y1 - y2) / 2, a = c * dx + s * dy, b = c * dy - s * dx, l = a * a / (rx * rx) + b * b / (ry * ry); if (l > 1) { rx *= Math.sqrt(l); ry *= Math.sqrt(l); }
    const q = Math.sqrt(Math.max(0, (rx * rx * ry * ry - rx * rx * b * b - ry * ry * a * a) / (rx * rx * b * b + ry * ry * a * a))) * (big === sweep ? -1 : 1), u = q * rx * b / ry, w = -q * ry * a / rx, mx = c * u - s * w + (x1 + x2) / 2, my = s * u + c * w + (y1 + y2) / 2;
    const from = Math.atan2((b - w) / ry, (a - u) / rx); let by = Math.atan2((-b - w) / ry, (-a - u) / rx) - from; if (sweep && by < 0) by += 2 * Math.PI; if (!sweep && by > 0) by -= 2 * Math.PI;
    const n = Math.ceil(Math.abs(by) / (Math.PI / 2) - 1e-9) || 1, d = by / n, t = 4 / 3 * Math.tan(d / 4), at = (p, q) => [mx + rx * p * c - ry * q * s, my + rx * p * s + ry * q * c], out = [];
    for (let i = 0; i < n; i++) { const g = from + i * d, h = g + d; out.push(["C", ...at(Math.cos(g) - t * Math.sin(g), Math.sin(g) + t * Math.cos(g)), ...at(Math.cos(h) + t * Math.sin(h), Math.sin(h) - t * Math.cos(h)), ...at(Math.cos(h), Math.sin(h))]); } return out;
  }
  function shape(e) {
    const v = (a, d = 0) => { const x = parseFloat(e.getAttribute(a)); return Number.isFinite(x) ? x : d; }, round = (cx, cy, rx, ry) => `M${cx - rx} ${cy}A${rx} ${ry} 0 1 1 ${cx + rx} ${cy}A${rx} ${ry} 0 1 1 ${cx - rx} ${cy}Z`;
    switch (e.localName) {
      case "path": return e.getAttribute("d") ?? ""; case "circle": return round(v("cx"), v("cy"), v("r"), v("r")); case "ellipse": return round(v("cx"), v("cy"), v("rx"), v("ry")); case "line": return `M${v("x1")} ${v("y1")}L${v("x2")} ${v("y2")}`;
      case "polyline": case "polygon": { const p = (e.getAttribute("points") ?? "").match(/[-+]?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?/gi) ?? []; return p.length < 4 ? "" : `M${p.slice(0, 2).join(" ")}L${p.slice(2).join(" ")}${e.localName === "polygon" ? "Z" : ""}`; }
      case "rect": { const x = v("x"), y = v("y"), w = v("width"), h = v("height"), rx = Math.min(v("rx", v("ry")), w / 2), ry = Math.min(v("ry", v("rx")), h / 2); return !w || !h ? "" : rx && ry ? `M${x + rx} ${y}H${x + w - rx}A${rx} ${ry} 0 0 1 ${x + w} ${y + ry}V${y + h - ry}A${rx} ${ry} 0 0 1 ${x + w - rx} ${y + h}H${x + rx}A${rx} ${ry} 0 0 1 ${x} ${y + h - ry}V${y + ry}A${rx} ${ry} 0 0 1 ${x + rx} ${y}Z` : `M${x} ${y}H${x + w}V${y + h}H${x}Z`; }
      default: return "";
    }
  }
  /** Points along each piece of a path. */
  function trace(all) {
    const runs = []; let run = null, x = 0, y = 0, start = [0, 0];
    for (const [k, ...a] of all) {
      if (k === "M") { run = { points: [[a[0], a[1]]], closed: false, steps: [[k, ...a]] }; runs.push(run); [x, y] = a; start = [x, y]; continue; }
      if (!run) { run = { points: [[x, y]], closed: false, steps: [["M", x, y]] }; runs.push(run); start = [x, y]; } run.steps.push([k, ...a]);
      if (k === "Z") { run.closed = true; [x, y] = start; run = null; continue; }
      if (k === "L") run.points.push([a[0], a[1]]); else { const n = Math.max(3, Math.min(16, Math.ceil(Math.hypot(a[4] - x, a[5] - y) * 1.5))); for (let i = 1; i <= n; i++) { const t = i / n, u = 1 - t; run.points.push([0, 1].map((j) => u * u * u * [x, y][j] + 3 * u * u * t * a[j] + 3 * u * t * t * a[2 + j] + t * t * t * a[4 + j])); } } [x, y] = a.slice(-2);
    } return runs;
  }
  const area = (p) => p.reduce((s, [x, y], i) => { const [u, v] = p[(i + 1) % p.length]; return s + x * v - u * y; }, 0);
  const within = ([x, y], p) => p.reduce((c, [a, b], i) => { const [u, v] = p[(i + 1) % p.length]; return (b > y) !== (v > y) && x < (u - a) * (y - b) / (v - b) + a ? !c : c; }, false);
  function reversed(all) { const ends = [], out = []; let x, y; for (const [k, ...a] of all) if (k !== "Z") { ends.push([k, ...a]); [x, y] = a.slice(-2); } out.push(["M", x, y]); for (let i = ends.length - 1; i > 0; i--) { const [k, ...a] = ends[i], [px, py] = ends[i - 1].slice(-2); out.push(k === "C" ? ["C", a[2], a[3], a[0], a[1], px, py] : ["L", px, py]); } return [...out, ["Z"]]; }
  /** A line with a width, as a shape: a strip along each smooth piece, and a dot at each corner and end. */
  function thick(run, half) {
    const p = run.points.filter((q, i, l) => !i || Math.hypot(q[0] - l[i - 1][0], q[1] - l[i - 1][1]) > 1e-3); if (run.closed && p.length > 2 && Math.hypot(p[0][0] - p.at(-1)[0], p[0][1] - p.at(-1)[1]) > 1e-3) p.push(p[0]);
    const dot = ([x, y]) => [["M", x - half, y], ...bow(x - half, y, half, half, 0, 0, 1, x + half, y), ...bow(x + half, y, half, half, 0, 0, 1, x - half, y), ["Z"]]; if (p.length < 2) return dot(p[0]);
    const way = p.slice(1).map((q, i) => Math.atan2(q[1] - p[i][1], q[0] - p[i][0])), bend = (a, b) => { let d = b - a; while (d > Math.PI) d -= 2 * Math.PI; while (d < -Math.PI) d += 2 * Math.PI; return d; }, out = []; let from = 0;
    for (let i = 1; i <= way.length; i++) {
      if (i < way.length && Math.abs(bend(way[i - 1], way[i])) < 0.6) continue;
      const side = (j) => { const a = j === from ? way[from] : j === i ? way[i - 1] : way[j - 1] + bend(way[j - 1], way[j]) / 2; return [-Math.sin(a) * half, Math.cos(a) * half]; }, l = [], r = []; for (let j = from; j <= i; j++) { const [u, v] = side(j); l.push([p[j][0] - u, p[j][1] - v]); r.push([p[j][0] + u, p[j][1] + v]); }
      out.push(...[...l, ...r.reverse()].map((q, j) => [j ? "L" : "M", ...q]), ["Z"], ...dot(p[from])); from = i;
    } return [...out, ...dot(p.at(-1))];
  }
  function svgPath(text) {
    const file = new DOMParser().parseFromString(text, "image/svg+xml"), root = file.documentElement; if (root.localName !== "svg") throw new Error("this is not an SVG drawing");
    const v = (root.getAttribute("viewBox") ?? "").trim().split(/[\s,]+/).map(Number), [x, y, w, h] = v.length === 4 && v.every(Number.isFinite) ? v : [0, 0, parseFloat(root.getAttribute("width")) || 24, parseFloat(root.getAttribute("height")) || 24], scale = 24 / Math.max(w, h), base = new DOMMatrix([scale, 0, 0, scale, (24 - w * scale) / 2 - x * scale, (24 - h * scale) / 2 - y * scale]), out = [];
    const says = (e, name) => { for (let n = e; n?.getAttribute; n = n.parentNode) { const s = new RegExp(`(?:^|;)\\s*${name}\\s*:\\s*([^;]+)`).exec(n.getAttribute("style") ?? "")?.[1].trim() ?? n.getAttribute(name); if (s && s !== "inherit") return s; } return null; };
    const matrix = (t) => { let m = new DOMMatrix(); for (const [, k, a] of (t ?? "").matchAll(/(\w+)\s*\(([^)]*)\)/g)) { const n = a.trim().split(/[\s,]+/).map(Number); m = m.multiply(k === "matrix" ? new DOMMatrix(n) : k === "translate" ? new DOMMatrix().translate(n[0], n[1] ?? 0) : k === "scale" ? new DOMMatrix().scale(n[0], n[1] ?? n[0]) : k === "rotate" ? new DOMMatrix().translate(n[1] ?? 0, n[2] ?? 0).rotate(n[0]).translate(-(n[1] ?? 0), -(n[2] ?? 0)) : k === "skewX" ? new DOMMatrix().skewX(n[0]) : new DOMMatrix().skewY(n[0])); } return m; };
    (function visit(e, m) {
      if (["defs", "clipPath", "mask", "symbol", "title", "desc", "style", "metadata"].includes(e.localName) || says(e, "display") === "none" || e.getAttribute("opacity") === "0") return;
      const own = e === root ? m : m.multiply(matrix(e.getAttribute("transform"))), d = shape(e);
      if (d) {
        const all = steps(d).map(([k, ...a]) => [k, ...a.flatMap((n, i) => i % 2 ? [] : (({ x, y }) => [x, y])(own.transformPoint(new DOMPoint(n, a[i + 1]))))]), runs = trace(all), fill = says(e, "fill"), stroke = says(e, "stroke");
        if (fill !== "none" && fill !== "transparent" && e.localName !== "line") { const odd = says(e, "fill-rule") === "evenodd"; for (const r of runs) { if (r.points.length < 3) continue; const deep = odd ? runs.filter((o) => o !== r && within(r.points[0], o.points)).length % 2 : 0; out.push(...(odd && (area(r.points) > 0) === (deep === 1) ? reversed(r.steps) : [...r.steps, ...(r.closed ? [] : [["Z"]])])); } }
        if (stroke && stroke !== "none" && stroke !== "transparent") { const half = (parseFloat(says(e, "stroke-width") ?? "1") || 1) * Math.sqrt(Math.abs(own.a * own.d - own.b * own.c)) / 2; for (const r of runs) out.push(...thick(r, half)); }
      }
      for (const c of e.children) visit(c, own);
    })(root, base);
    const path = out.map(([k, ...a]) => k + a.map(n2).join(" ")).join("").replace(/ -/g, "-"); if (!path) throw new Error("it has no shapes that can be an icon"); if (/NaN|Infinity/.test(path)) throw new Error("the drawing has a part that cannot be read"); if (path.length > 24_000) throw new Error("this drawing is too detailed for an icon"); return path;
  }

  // ---- Pictures ----
  const used = () => { const found = new Set(); (function visit(v, k) { if (typeof v === "string") { if (isAddress(v) && /^(url|avatar|cover|poster|image|src|photo)$/i.test(k)) found.add(v); } else if (v && typeof v === "object") for (const [n, x] of Object.entries(v)) visit(x, Array.isArray(v) ? k : n); })(screen().root, ""); return [...found]; };
  async function gather() { const here = used(), kept = await addresses(); return { all: [...new Set([...kept, ...here])], here: new Set(here) }; }
  const uploads = (many, done) => choose("image/png,image/jpeg,image/gif,image/webp,image/avif", many, async (files) => { let last = null; for (const f of files) { try { last = await upload(f) ?? last; } catch (e) { status(`Could not add ${f.name}: ${e.message}`); } } if (last) done(last); });
  async function pictureList(key, pick) {
    const grid = make("div", { className: "photo-grid" }), note = make("p", { className: "hint", textContent: "Loading your pictures…" }), can = busy.can(); arrows(grid);
    open(key, "Choose a picture", note, grid, make("div", { className: "pop-foot" }, ...(can ? [button("Upload a picture…", () => { close(); uploads(false, pick); }, { className: "primary" })] : []), button("All pictures…", () => { close(); pictureWindow(pick); }))); const mine = pop, { all } = await gather(); if (pop !== mine) return;
    note.textContent = all.length ? "Your latest pictures" : can ? "No pictures yet. Upload one, or type its address above." : "Type the address of a picture above. You can upload pictures in the portal."; grid.replaceChildren(...all.slice(0, 9).map((u) => named(make("button", { type: "button", onclick: () => { close(); pick(u); } }, photo(u)), "Use this picture"))); place();
  }
  async function pictureWindow(pick) {
    const grid = make("div", { className: "photo-grid big" }), count = make("p", { className: "hint", textContent: "Loading your pictures…" }), side = make("div", { className: "kinds" }), can = busy.can(), shelf = make("div", { className: "shelf" }, count, grid); let kind = "All", found = { all: [], here: new Set() }; arrows(grid);
    const address = make("input", { type: "url", placeholder: "Or paste an address: https://…" }), use = () => { const u = address.value.trim(); if (!isAddress(u)) { address.setCustomValidity("Begin with https://"); address.reportValidity(); return; } box.close(); pick(u); }; address.setAttribute("aria-label", "Address of a picture"); address.oninput = () => address.setCustomValidity(""); address.onkeydown = (e) => { if (e.key === "Enter") { e.preventDefault(); use(); } };
    const box = library("Pictures", can ? [button("Upload…", () => uploads(true, () => load()), { className: "primary" })] : [], side, shelf, make("div", { className: "library-foot" }, address, button("Use address", use)));
    function draw() { const list = kind === "All" ? found.all : [...found.here]; side.replaceChildren(...[["All", found.all.length], ["In this screen", found.here.size]].map(([k, n]) => { const b = make("button", { type: "button", onclick: () => { kind = k; draw(); } }, k, make("span", { textContent: n })); b.setAttribute("aria-pressed", k === kind); return b; })); count.textContent = list.length ? `${list.length} ${list.length === 1 ? "picture" : "pictures"}${can ? ". You can also drop files here." : ""}` : can ? "No pictures yet. Upload some, or drop them here." : "No pictures in this screen yet."; grid.replaceChildren(...list.map((u) => named(make("button", { type: "button", onclick: () => { box.close(); pick(u); } }, photo(u)), "Use this picture"))); }
    const load = async () => { found = await gather(); if (box.isConnected) draw(); };
    if (can) { box.ondragover = (e) => { e.preventDefault(); e.stopPropagation(); box.classList.add("over"); }; box.ondragleave = () => box.classList.remove("over"); box.ondrop = async (e) => { e.preventDefault(); e.stopPropagation(); box.classList.remove("over"); for (const f of [...e.dataTransfer.files].filter((f) => /^image\//.test(f.type))) try { await upload(f); } catch (x) { status(`Could not add ${f.name}: ${x.message}`); } load(); }; }
    await load();
  }

  // ---- Colors ----
  const ROLES = { primary: ["#6750A4", "#D0BCFF"], onPrimary: ["#FFFFFF", "#381E72"], primaryContainer: ["#EADDFF", "#4F378B"], onPrimaryContainer: ["#21005D", "#EADDFF"], secondary: ["#625B71", "#CCC2DC"], secondaryContainer: ["#E8DEF8", "#4A4458"], tertiary: ["#7D5260", "#EFB8C8"], tertiaryContainer: ["#FFD8E4", "#633B48"], surface: ["#FEF7FF", "#141218"], onSurface: ["#1D1B20", "#E6E0E9"], surfaceVariant: ["#E7E0EC", "#49454F"], onSurfaceVariant: ["#49454F", "#CAC4D0"], outline: ["#79747E", "#938F99"], error: ["#B3261E", "#F2B8B5"] };
  const COMMON = "#000000 #424242 #757575 #BDBDBD #EEEEEE #FFFFFF #B71C1C #E53935 #F4511E #FB8C00 #FDD835 #7CB342 #2E7D32 #00897B #00ACC1 #1E88E5 #1565C0 #3949AB #5E35B1 #8E24AA #D81B60 #F48FB1 #8D6E63 #546E7A".split(" ");
  /** #AARRGGBB, as Weft writes it, for the browser. */
  const css = (v) => /^#[0-9a-f]{8}$/i.test(v) ? "#" + v.slice(3) + v.slice(1, 3) : v;
  const hex = (v) => /^#([0-9a-f]{6}|[0-9a-f]{8})$/i.test(v ?? "");
  /** What a color looks like: a role of the theme, or a color itself. */
  function look(v) { if (hex(v)) return css(v); const t = screen().theme ?? {}, light = t.light?.[v] ?? ROLES[v]?.[0], dark = t.dark?.[v] ?? ROLES[v]?.[1] ?? light; return light && hex(light) && hex(dark) ? document.getElementById("device").classList.contains("dark") ? css(dark) : css(light) : null; }
  function colorList(key, value, set, clear) {
    let now = value; const t = screen().theme ?? {}, roles = [...new Set([...Object.keys(ROLES), ...Object.keys(t.light ?? {})])], tile = (v, label) => { const b = named(button("", () => pick(v)), label); b.value = v; b.style.background = look(v) ?? "transparent"; return b; }, pick = (v) => { now = v; set(v); mark(); };
    const seen = [...new Set([...JSON.stringify(screen().root ?? {}).matchAll(/"(#(?:[0-9a-f]{8}|[0-9a-f]{6}))"/gi)].map((m) => m[1].toUpperCase()))].filter((c) => !COMMON.includes(c)).slice(0, 12), group = (title, ...kids) => kids.length ? [make("p", { className: "hint", textContent: title }), make("div", { className: "swatch-grid" }, ...kids)] : [];
    const well = make("input", { type: "color" }), clearness = make("input", { type: "range", min: 0, max: 100, step: 1 }), box = open(key, "Choose a color", ...group("From your theme. These change with dark mode.", ...roles.map((r) => { const b = tile(r, words(r)); b.className = "role"; return b; })), ...group("In this screen", ...seen.map((c) => tile(c, c))), ...group("Common", ...COMMON.map((c) => tile(c, c))), make("div", { className: "mix" }, make("label", {}, "Own color ", well), make("label", {}, "Solid ", clearness)), make("div", { className: "pop-foot" }, button("No color", () => { close(); clear(); })));
    const solid = () => /^#[0-9a-f]{8}$/i.test(now ?? "") ? parseInt(now.slice(1, 3), 16) / 255 * 100 : 100, base = () => { const c = hex(now) ? now : look(now) ?? "#888888"; return "#" + (/^#[0-9a-f]{8}$/i.test(now ?? "") ? now.slice(3) : c.slice(1, 7)); };
    function mark() { for (const b of box.querySelectorAll(".swatch-grid button")) b.setAttribute("aria-pressed", b.value.toLowerCase() === String(now ?? "").toLowerCase()); well.value = base().toLowerCase(); clearness.value = Math.round(solid()); }
    const mix = (c, s) => pick((s >= 100 ? c : "#" + Math.round(s / 100 * 255).toString(16).padStart(2, "0") + c.slice(1)).toUpperCase()); well.oninput = () => mix(well.value, +clearness.value); clearness.oninput = () => mix(base(), +clearness.value); mark(); place();
  }

  // ---- Animations ----
  const moves = () => !matchMedia("(prefers-reduced-motion: reduce)").matches;
  /** The list under the name of an animation. [take] gets a name and its Lottie file, and [set] a name that the screen already has. */
  function animationList(key, take, set, file) {
    const shelf = make("div", { className: "film-shelf" }), note = make("p", { className: "hint" }); note.setAttribute("role", "status"); let first = null;
    open(key, "Choose an animation", note, shelf, make("div", { className: "pop-foot" }, button("From your files…", () => { close(); file(); }, { className: "primary" })));
    const box = pop.box, use = (a) => { close(); take(a.id, weftAnimations.lottie(a)); }, tile = (a) => named(make("button", { type: "button", onclick: () => use(a) }, weftAnimations.picture(a, moves()), make("span", { textContent: a.name })), a.name);
    const grid = (all) => { const g = make("div", { className: "film-grid" }, ...all.map(tile)); arrows(g, () => pop?.anchor()?.focus()); return g; };
    function search(q) {
      const found = weftAnimations.find(q), here = Object.keys(screen().animations ?? {}).filter((n) => !q || words(n).includes(q.toLowerCase())); first = found[0] ? () => use(found[0]) : null;
      note.textContent = q ? found.length ? `${found.length} ${found.length === 1 ? "animation" : "animations"}` : "No animation matches. Try another word, or use a file of your own." : `${found.length} animations, drawn for Weft. Type to search them.`;
      const mine = here.length ? [make("p", { className: "hint", textContent: "In this screen" }), make("div", { className: "value-list" }, ...here.map((n) => button(n, () => { close(); set(n); })))] : [];
      shelf.replaceChildren(...(q ? [] : mine), ...(q ? found.length ? [grid(found)] : [] : weftAnimations.kinds.flatMap((k) => [make("p", { className: "hint", textContent: k }), grid(found.filter((a) => a.kind === k))])), ...(q ? mine : [])); place();
    }
    search(""); return { search, enter: () => first?.(), into: () => box.querySelector(".film-grid button")?.focus() };
  }

  // ---- Values from the screen, and emoji ----
  function values() { const out = []; (function visit(v, path, deep) { for (const [k, x] of Object.entries(v ?? {})) { const p = path ? `${path}.${k}` : k; if (x && typeof x === "object" && !Array.isArray(x)) { if (deep < 3) visit(x, p, deep + 1); } else out.push([p, x]); } })(screen().state, "", 0); for (const k of Object.keys(screen().computed ?? {})) out.push([k, "worked out"]); return out; }
  const brief = (v) => Array.isArray(v) ? `${v.length} ${v.length === 1 ? "item" : "items"}` : v === "" ? "empty" : String(v).slice(0, 30);
  const EMOJI = "😀 smile happy|😂 laugh funny|😊 smile glad|😍 love eyes|😘 kiss|😎 cool|🤔 think|😢 sad cry|😡 angry|😴 sleep tired|🥳 party|🤩 wow star|👍 like yes good|👎 dislike no|👏 clap bravo|🙌 hands hooray|🙏 thanks please|👋 hello wave bye|💪 strong|🤝 deal handshake|👀 look eyes|❤️ heart love red|🧡 heart orange|💛 heart yellow|💚 heart green|💙 heart blue|💜 heart purple|🖤 heart black|💔 broken heart|🔥 fire hot|✨ sparkle new|⭐ star|🌟 star glow|💯 hundred|🎉 party celebrate|🎁 gift present|🏆 trophy win|🥇 medal first|🎯 target goal|🚀 rocket launch|💡 idea light|⚡ fast energy|✅ done check|❌ no wrong|⚠️ warning|❗ important|❓ question|🔔 bell notify|🔒 lock safe|🔑 key|📍 place pin|📅 calendar date|⏰ alarm time|📞 phone call|✉️ mail letter|💬 chat message|📷 camera photo|🎵 music note|🎬 film movie|📚 books read|✏️ write pencil|📦 package box|🚚 delivery truck|🛒 cart shop|🛍️ shopping bags|💳 card pay|💰 money|💵 cash dollar|📈 chart up|📉 chart down|🏠 home house|🏢 office|🏥 hospital|🏫 school|✈️ plane travel|🚗 car|🚌 bus|🚲 bike|🚆 train|🏖️ beach holiday|🏔️ mountain|☀️ sun|🌙 moon night|☁️ cloud|🌧️ rain|❄️ snow cold|🌈 rainbow|🌸 flower|🌿 leaf plant|🌳 tree|🐶 dog|🐱 cat|🐦 bird|🦋 butterfly|☕ coffee tea|🍵 tea|🍕 pizza|🍔 burger|🍣 sushi|🥗 salad|🍎 apple|🍰 cake|🍺 beer|🍷 wine|⚽ football soccer|🏀 basketball|🎾 tennis|🏃 run|🧘 yoga calm|🎮 game|🎧 headphones|👶 baby|👨‍👩‍👧 family|🧑‍💻 computer work|🌍 world earth".split("|").map((e) => { const i = e.indexOf(" "); return [e.slice(0, i), e.slice(i + 1)]; });
  function wordList(key, insert) {
    const all = values(), list = make("div", { className: "value-list" }), grid = make("div", { className: "emoji-grid" }), search = make("input", { type: "search", placeholder: "Search values and emoji" }); search.setAttribute("aria-label", "Search values and emoji"); arrows(grid, () => search.focus());
    const draw = () => { const q = search.value.trim().toLowerCase(), mine = all.filter(([k]) => k.toLowerCase().includes(q)), faces = EMOJI.filter(([, w]) => w.split(" ").some((x) => x.startsWith(q))); list.replaceChildren(...mine.length ? [make("p", { className: "hint", textContent: "A value of this screen. It updates by itself." }), ...mine.slice(0, 30).map(([k, v]) => make("button", { type: "button", onclick: () => { close(); insert(`{{${k}}}`); } }, make("code", { textContent: k }), make("span", { textContent: brief(v) })))] : []); grid.replaceChildren(...faces.map(([e, w]) => named(button(e, () => { close(); insert(e); }), w))); if (!mine.length && !faces.length) list.replaceChildren(make("p", { className: "hint", textContent: "Nothing matches." })); place(); };
    search.oninput = draw; open(key, "Insert a value or emoji", search, list, grid); draw(); if (innerWidth > 640) search.focus();
  }
  /** Names a part can be tied to. */
  function nameList(key, query, pick) { const all = values().filter(([k, v]) => v !== "worked out" && (!query || k.toLowerCase().includes(query.toLowerCase()))); if (!all.length) return close(); open(key, "Choose a value", make("div", { className: "value-list" }, make("p", { className: "hint", textContent: "Values of this screen" }), ...all.slice(0, 40).map(([k, v]) => make("button", { type: "button", onclick: () => { close(); pick(k); } }, make("code", { textContent: k }), make("span", { textContent: brief(v) }))))); }

  // ---- What app.js puts into its form ----
  /** An icon: what it looks like, its name, and a list that opens under it. */
  function iconField(value, key, set, label) {
    const known = (n) => screen().icons?.[n] ?? icons[n], face = named(make("button", { type: "button", className: "face" }), `Choose ${label}`), input = make("input", { type: "text", value: value ?? "", placeholder: "Search icons", autocomplete: "off", spellcheck: false }); let list = null, typed = false;
    input.dataset.key = key; input.setAttribute("aria-label", label); input.setAttribute("aria-haspopup", "dialog"); face.append(value && known(value) ? draw(known(value)) : make("span", { textContent: value?.includes?.("{{") ? "{ }" : "+" }));
    const pick = (name, added) => { typed = false; input.value = name; set(name, JSON.stringify(added)); }, show = () => { list = iconList(key, pick); };
    face.onclick = () => { if (pop?.key === key) return close(); if (innerWidth <= 640) return show(); input.focus({ preventScroll: true }); if (pop?.key !== key) show(); input.select(); }; input.onclick = () => { if (pop?.key !== key) { show(); input.select(); } };
    input.oninput = () => { typed = true; const v = input.value; if (v.includes("{{")) { close(); return; } if (pop?.key !== key) show(); list.search(v); };
    input.onkeydown = (e) => { if (e.key === "ArrowDown") { e.preventDefault(); if (pop?.key !== key) show(); else list?.into(); } if (e.key === "Enter") { e.preventDefault(); if (typed && pop?.key === key && !known(input.value)) list.enter(); else settle(); } };
    // Half a word is a search, not a name.
    const settle = () => { if (!typed) return; typed = false; const v = input.value.trim(); if (v === "") set(undefined, "{}"); else if (v.includes("{{") || known(v)) set(v, "{}"); else { input.value = value ?? ""; status(`There is no icon called “${v}”. Choose one from the list.`); } };
    input.addEventListener("blur", () => setTimeout(() => { if (input.isConnected && !pop?.box.contains(document.activeElement)) settle(); }));
    return make("span", { className: "pick" }, face, input);
  }
  /** The name of an animation. What someone types is a search, until it is a name that the screen has. */
  function animationField(input, key, value, set, take, file, label) {
    const known = (n) => Object.hasOwn(screen().animations ?? {}, n), drawn = weftAnimations.list.find((a) => a.id === value?.replace?.(/\d+$/, "")), face = named(make("button", { type: "button", className: "face" }), `Choose ${label}`); let list = null, typed = false;
    face.append(drawn && known(value) ? weftAnimations.picture(drawn, moves()) : make("span", { textContent: value?.includes?.("{{") ? "{ }" : value ? "▶" : "+" })); input.placeholder = "Search animations"; input.autocomplete = "off"; input.spellcheck = false; input.setAttribute("aria-haspopup", "dialog");
    const show = () => { list = animationList(key, take, set, file); };
    face.onclick = () => { if (pop?.key === key) return close(); if (innerWidth <= 640) return show(); input.focus({ preventScroll: true }); if (pop?.key !== key) show(); input.select(); }; input.onclick = () => { if (pop?.key !== key) { show(); input.select(); } };
    input.oninput = () => { typed = true; const v = input.value; if (v.includes("{{")) { close(); return; } if (pop?.key !== key) show(); list.search(v.trim()); };
    const settle = () => { if (!typed) return; typed = false; const v = input.value.trim(); if (v === "") set(undefined); else if (v.includes("{{") || known(v)) set(v); else { input.value = value ?? ""; status(`There is no animation called “${v}” in this screen. Choose one from the list.`); } };
    input.onkeydown = (e) => { if (e.key === "ArrowDown") { e.preventDefault(); if (pop?.key !== key) show(); else list?.into(); } if (e.key === "Enter") { e.preventDefault(); if (typed && pop?.key === key && !known(input.value.trim())) list.enter(); else settle(); } };
    input.addEventListener("blur", () => setTimeout(() => { if (input.isConnected && !pop?.box.contains(document.activeElement)) settle(); }));
    return make("span", { className: "pick" }, face, input);
  }
  function pictureField(input, key, value, pick, label) { const face = named(make("button", { type: "button", className: "face", onclick: () => pop?.key === key ? close() : pictureList(key, pick) }), `Choose ${label}`); face.append(isAddress(value) ? photo(value) : make("span", { textContent: "+" })); return make("span", { className: "pick" }, face, input); }
  function colorField(input, key, value, set, clear, label) { const face = named(make("button", { type: "button", className: "face color", onclick: () => pop?.key === key ? close() : colorList(key, value, set, clear) }), `Choose ${label}`), c = value ? look(value) : null; if (c) face.style.setProperty("--c", c); return make("span", { className: "pick" }, face, input); }
  function textField(input, key, set, label) {
    const more = named(make("button", { type: "button", className: "face plain", textContent: "☺" }), `Insert a value or emoji into ${label}`); let at = null; input.addEventListener("select", () => { at = [input.selectionStart, input.selectionEnd]; }); input.addEventListener("blur", () => { at = [input.selectionStart, input.selectionEnd]; });
    more.onclick = () => { if (pop?.key === key) return close(); wordList(key, (t) => { const i = pop?.anchor?.() ?? [...document.querySelectorAll("#form [data-key]")].find((e) => e.dataset.key === key) ?? input, [a, b] = at ?? [i.value.length, i.value.length]; i.value = i.value.slice(0, a) + t + i.value.slice(b); set(i.value); }); }; return make("span", { className: "pick" }, input, more);
  }
  function nameField(input, key, set) { const show = () => nameList(key, "", (n) => { input.value = n; set(n); }); input.autocomplete = "off"; input.addEventListener("click", () => { if (pop?.key !== key) show(); }); input.addEventListener("input", () => close()); return input; }

  return { iconField, animationField, pictureField, colorField, textField, nameField, iconWindow, pictureWindow, close, place, svgPath,
    /** After the form was drawn again. [same] tells whether it is still about the same part. */
    drawn(same) { if (pop && (!same || !pop.anchor())) close(); else place(); },
    begin(key) { const e = [...document.querySelectorAll("#form [data-key]")].find((x) => x.dataset.key === key); const f = e?.closest(".pick")?.querySelector(".face"); if (f) { e.scrollIntoView({ block: "nearest" }); f.click(); } } };
};
