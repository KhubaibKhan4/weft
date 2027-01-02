"use strict";
// The editor, the panels and the share links. Drawing and checking happen in Kotlin; see Main.kt.
(() => {
  const $ = (id) => document.getElementById(id);
  const source = $("source"), paint = $("paint");
  const MAX_LOTTIE = 1_000_000; // bytes. Larger ones belong on a server, with their address in `url`
  const MAX_SHARED = 1_000_000; // characters, so a small link cannot unpack into a huge text
  const DRAFT = "weft-playground";
  let weft = null, bad = new Set(), fresh = new Set(), timer = 0;
  // Inside the dashboard, that page hands over the text and saves it.
  const embedded = parent !== window && new URLSearchParams(location.search).has("embed");
  document.documentElement.toggleAttribute("data-embed", embedded);
  document.documentElement.toggleAttribute("data-compare", embedded && new URLSearchParams(location.search).has("compare"));
  // Only the screen, for a page that draws its own phone around it.
  const bare = embedded && new URLSearchParams(location.search).has("bare"); document.documentElement.toggleAttribute("data-bare", bare);
  let given = null;
  const calm = matchMedia("(prefers-reduced-motion: reduce)");

  // ---- Editor ----
  const escape = (s) => s.replace(/[&<>]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;" })[c]);
  const TOKEN = /("(?:\\.|[^"\\\n])*")(\s*:)?|\b(?:true|false|null)\b|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?/g;
  function highlight(line) {
    let out = "", last = 0;
    for (const m of line.matchAll(TOKEN)) {
      out += escape(line.slice(last, m.index));
      out += m[1] ? `<span class="${m[2] ? "k" : "s"}">${escape(m[1])}</span>${m[2] ?? ""}` : `<span class="v">${m[0]}</span>`;
      last = m.index + m[0].length;
    }
    return out + escape(line.slice(last));
  }
  function repaint() {
    const plain = source.value.length > 150_000; // coloring a very long text would make typing slow
    source.classList.toggle("plain", plain);
    paint.innerHTML = plain ? "" : source.value.split("\n").map((l, i) => bad.has(i + 1) || fresh.has(i + 1) ? `<span class="${bad.has(i + 1) ? "bad" : "new"}">${highlight(l) || " "}</span>` : highlight(l)).join("\n") + "\n";
    follow();
  }
  function follow() { paint.scrollTop = source.scrollTop; paint.scrollLeft = source.scrollLeft; }
  function goTo(line) {
    const lines = source.value.split("\n"), start = lines.slice(0, line - 1).reduce((n, l) => n + l.length + 1, 0);
    source.focus(); source.setSelectionRange(start, start + (lines[line - 1] ?? "").length);
    source.scrollTop = Math.max(0, (line - 5) * 20); source.scrollLeft = 0; follow();
  }
  function setText(text) { source.value = text; picked = null; fresh = new Set(); source.scrollTop = 0; source.setSelectionRange(0, 0); apply(); }
  /** Replaces the text as an update: marks the lines that changed and scrolls to the first. */
  function update(text) {
    const old = new Map(); for (const l of source.value.split("\n")) old.set(l, (old.get(l) ?? 0) + 1);
    const lines = text.split("\n"), changed = new Set();
    lines.forEach((l, i) => { const n = old.get(l) ?? 0; if (n > 0) old.set(l, n - 1); else changed.add(i + 1); });
    source.value = text; fresh = changed; save(); apply();
    const first = Math.min(...changed);
    if (changed.size) { source.scrollTop = Math.max(0, (first - 4) * 20); follow(); }
  }

  // Setting the text of a field clears the browser's own undo, so the page keeps its history itself.
  const past = []; let at = -1, lastKind = "", lastTime = 0;
  function record(kind) {
    const text = source.value, now = performance.now();
    if (past[at] === text) return;
    past.length = at + 1;
    // Dragging a slider or typing quickly is one step.
    if (kind && kind === lastKind && now - lastTime < 800 && at > 0) past[at] = text; else { past.push(text); if (past.length > 100) past.shift(); at = past.length - 1; }
    lastKind = kind; lastTime = now; steps();
  }
  function steps() { $("undo").disabled = at <= 0; $("redo").disabled = at >= past.length - 1; }
  function travel(by) {
    flush();
    if (past[at + by] === undefined) return;
    stopLive(); forget(); at += by; lastKind = ""; steps(); update(past[at]);
  }
  $("undo").onclick = () => travel(-1); $("redo").onclick = () => travel(1);

  /** Gives the dashboard the new text. A component that is open for editing is not part of this screen's draft until it is saved. */
  function tell() { if (embedded && given !== null && source.value !== given && !shares?.editing) { given = source.value; parent.postMessage({ weft: "changed", text: given }, location.origin); } }
  let kind = "", shares = null, sharedButtons = [];
  function apply() {
    studio?.sync();
    record(kind); kind = "";
    if (!weft) return repaint();
    const { ok, issues, look } = JSON.parse(weft.edit(source.value));
    tell();
    if (look) showLook(look);
    bad = new Set(issues.filter((i) => i.severity === "error").map((i) => i.line));
    repaint();
    const tab = $("tab-problems"), errors = issues.some((i) => i.severity === "error");
    tab.textContent = issues.length === 1 ? "1 problem" : issues.length ? `${issues.length} problems` : "No problems";
    tab.className = errors ? "error" : issues.length ? "warning" : "";
    if (errors && !open) { show(tab); helped = true; } else if (!errors && helped) { if (open === tab) show(null); helped = false; }
    const rows = issues.map((i) => {
      const row = document.createElement("button"), kind = document.createElement("b");
      row.type = "button"; row.className = "issue"; kind.className = i.severity; kind.textContent = `Line ${i.line}, ${i.severity}: `;
      row.append(kind, i.message); row.onclick = () => goTo(i.line);
      return row;
    });
    if (!ok) rows.push(line("The preview shows the last version that worked."));
    $("problems").replaceChildren(...(rows.length ? rows : [line("No problems found.")]));
  }
  function line(text, kind) {
    const p = document.createElement("p");
    if (kind) { const k = document.createElement("span"); k.className = `kind ${kind}`; k.textContent = kind; p.append(k); }
    p.append(text);
    return p;
  }
  function status(text) { $("status").textContent = text; clearTimeout(status.timer); status.timer = setTimeout(() => { $("status").textContent = ""; }, 8000); }

  source.addEventListener("scroll", follow);
  source.addEventListener("input", () => {
    stopLive(); bad = new Set(); fresh = new Set(); repaint();
    if (location.hash) history.replaceState(null, "", location.pathname + location.search); // the link no longer matches the text
    clearTimeout(timer); timer = setTimeout(typed, 250);
  });
  function typed() { timer = 0; kind = "type"; save(); apply(); }
  /** Lets the builder see what was typed a moment ago. */
  function flush() { if (timer) { clearTimeout(timer); typed(); } }
  function save() { if (!embedded) try { sessionStorage.setItem(DRAFT, source.value); } catch { /* private windows may refuse */ } }

  // ---- Share links: the whole screen, compressed, after the # that browsers never send to a server ----
  async function pack(text) {
    const zipped = new Uint8Array(await new Response(new Blob([text]).stream().pipeThrough(new CompressionStream("deflate-raw"))).arrayBuffer());
    let binary = ""; for (const b of zipped) binary += String.fromCharCode(b);
    return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
  }
  async function unpack(code) {
    const zipped = Uint8Array.from(atob(code.replaceAll("-", "+").replaceAll("_", "/")), (c) => c.charCodeAt(0));
    const reader = new Blob([zipped]).stream().pipeThrough(new DecompressionStream("deflate-raw")).pipeThrough(new TextDecoderStream("utf-8", { fatal: true })).getReader();
    let text = "";
    for (;;) {
      const { done, value } = await reader.read();
      if (done) return text;
      text += value;
      if (text.length > MAX_SHARED) { reader.cancel(); throw new Error("too large"); }
    }
  }
  async function shared() {
    const code = location.hash.match(/^#s=([\w-]+)$/)?.[1];
    if (!code || embedded) return null;
    try { return await unpack(code); } catch { status("That link is damaged, so it was not opened."); return null; }
  }
  $("share").onclick = async () => {
    if (source.value.length > MAX_SHARED) return status("This screen is too large for a link.");
    history.replaceState(null, "", "#s=" + await pack(source.value));
    try { await navigator.clipboard.writeText(location.href); status("Link copied. Anyone with it can see this screen."); }
    catch { status("Copy the link from the address bar."); }
  };
  addEventListener("hashchange", async () => { const text = await shared(); if (text !== null) setText(text); });

  // ---- Controls ----
  $("format").onclick = () => {
    try { source.value = JSON.stringify(JSON.parse(source.value), null, 2); save(); apply(); } catch { apply(); status("Fix the JSON first."); }
  };
  function forget() { history.replaceState(null, "", location.pathname + location.search); } // the link no longer matches the text
  function choose(name) {
    stopLive(); forget(); mark(name);
    dip(() => { setText(weft.sample(name)); save(); restart(); });
  }
  function mark(name) { for (const b of $("gallery").children) b.setAttribute("aria-current", b.dataset.name === name); }
  /** Fades the preview out and in around a change that would otherwise jump. */
  function dip(change) {
    if (calm.matches) return change();
    $("preview").classList.add("dip");
    setTimeout(() => { change(); requestAnimationFrame(() => requestAnimationFrame(() => $("preview").classList.remove("dip"))); }, 130);
  }
  for (const b of document.querySelectorAll("button[data-device]")) b.onclick = () => {
    for (const other of document.querySelectorAll("button[data-device]")) other.setAttribute("aria-pressed", other === b);
    $("device").dataset.device = b.dataset.device; weft?.statusBar(["phone","android"].includes(b.dataset.device) && !bare);
    weft?.platform(studio.platform()); studio.device();
  };
  // Compose measures its container only when the window changes size, and stretches the picture otherwise.
  new ResizeObserver(() => dispatchEvent(new Event("resize"))).observe($("preview"));
  function setDark(on) { $("dark").setAttribute("aria-pressed", on); $("device").classList.toggle("dark", on); weft?.dark(on); }
  $("dark").onclick = () => dip(() => setDark($("dark").getAttribute("aria-pressed") !== "true"));
  $("restart").onclick = () => { stopLive(); restart(); };
  function restart() { $("activity").replaceChildren(line("Requests, links and events appear here.")); weft?.restart(); }

  // ---- Theme: the controls write into the screen's own JSON, as a server would ----
  const COLORS = { Green: "#0B6E4F", Blue: "#1F5FA8", Purple: "#7A3FA0", Rose: "#B0305C", Orange: "#B4481E", Slate: "#475569" };
  let picked = null;
  function theme(color, radius, scale) {
    const text = weft?.retheme(source.value, color, radius, scale);
    if (!text) return status("Fix the JSON first.");
    stopLive(); forget(); if (color) picked = color;
    kind = "theme"; update(text);
  }
  for (const [name, color] of Object.entries(COLORS)) {
    const b = document.createElement("button");
    b.type = "button"; b.title = name; b.setAttribute("aria-label", name); b.dataset.color = color; b.style.background = color;
    b.onclick = () => theme(color, -1, -1);
    $("swatches").append(b);
  }
  const custom = Object.assign(document.createElement("input"), { type: "color", title: "Any color" });
  custom.setAttribute("aria-label", "Any color"); custom.oninput = () => theme(custom.value, -1, -1); $("swatches").append(custom);
  $("radius").oninput = () => theme("", Number($("radius").value), -1);
  $("scale").oninput = () => theme("", -1, Number($("scale").value));
  function showLook({ color, radius, scale }) {
    document.documentElement.style.setProperty("--tint", color); custom.value = color.toLowerCase();
    for (const b of $("swatches").querySelectorAll("button")) b.setAttribute("aria-pressed", b.dataset.color === picked);
    if (document.activeElement !== $("radius")) $("radius").value = radius;
    if (document.activeElement !== $("scale")) $("scale").value = scale;
  }

  // ---- Builder: the page draws the list and the form; Kotlin finds the places and makes the edits ----
  let rest = 0, rolling = 0, pointer = null;
  let builder = null, building = false, form = null, drag = null;
  function setBuilding(on) {
    if (on) { stopLive(); flush(); }
    building = on; $("build").setAttribute("aria-pressed", on); $("gallery").hidden = on; $("parts").hidden = !on; $("form").hidden = !on;
    builder.build(on); if (on) drawForm(null);
  }
  $("build").onclick = () => setBuilding(!building);
  for (const jump of document.querySelectorAll("[data-jump]")) jump.onclick = () => {
    const target = document.querySelector(jump.dataset.jump);
    if (target.hidden && builder) setBuilding(true);
    if (target.id==="editor") document.documentElement.setAttribute("data-code","");
    target.scrollIntoView({block:"start"});
    if (target.id === "parts") target.querySelector("input")?.focus({preventScroll:true});
  };

  function setUpBuilder() {
    builder = globalThis.playgroundBuilder; $("build").disabled = false;
    shares = weftShared({ make, status, builder: () => builder, edit: (change, key = "") => { flush(); forget(); kind = key; const ok = change(); if (!ok) kind = ""; return ok; }, send: (m) => parent.postMessage(m, location.origin), mode: () => { drawShared(); tell(); } });
    pick = weftPick({ make, status, screen, icons: builder.icons, thumbnail, addresses, upload: keepPicture, busy: { can: () => keeps } });
    const hint = document.createElement("p"); hint.textContent = "Drag onto the screen, or press to add.";
    const filter = document.createElement("input");
    filter.type = "search"; filter.placeholder = "Find a part"; filter.setAttribute("aria-label", "Find a component");
    filter.oninput = () => {
      const query = filter.value.trim().toLowerCase();
      let title; recent.hidden = !!query || !recent.childElementCount;
      for (const child of $("part-list").children) {
        if (child.tagName === "H2") { title = child; title.hidden = true; }
        if (child.dataset.part) {
          child.hidden = (categories.value && title?.textContent!==categories.value) || ![child.dataset.part, child.textContent, title?.textContent].some(t => t?.toLowerCase().includes(query));
          if (!child.hidden && title) title.hidden = false;
        }
      }
    };
    const families = [...new Set(builder.parts.map(p=>p.group))];
    const categories=make("select",{id:"studio-category"},new Option("All "+builder.parts.length+" parts",""),...families.map(g=>new Option(g,g)));
    categories.ariaLabel="Component category";
    categories.onchange=()=>filter.oninput();
    const list = make("div", { id: "part-list" }, filter, categories, recent, hint, ...partButtons(builder.parts)), tree = make("div", { id: "layers", hidden: true });
    const tab = (label, mine) => { const b = make("button", { type: "button", textContent: label, onclick: () => { for (const [e, x] of [[list, tabs[0]], [tree, tabs[1]]]) { e.hidden = e !== mine; x.setAttribute("aria-pressed", e === mine); } $("parts").scrollTop = 0; if (mine === tree) layers.draw(form?.place ?? null); } }); b.setAttribute("aria-pressed", mine === list); return b; };
    const tabs = [tab("Add", list), tab("Layers", tree)], both = make("div", { className: "switch", id: "part-tabs" }, ...tabs); both.setAttribute("role", "group"); both.setAttribute("aria-label", "Left panel");
    layers = weftLayers(tree, { make, status, builder: () => builder, edit: (change) => { flush(); forget(); return change(); }, name: (type) => labels.get(type) ?? type });
    $("parts").replaceChildren(both, list, tree); drawRecent();
  }
  function drawShared() {
    for (const b of sharedButtons) b.remove(); for (const id of [...labels.keys()]) if (id.startsWith("shared:")) labels.delete(id);
    sharedButtons = partButtons(shares.parts()); document.querySelector("#part-list > input").after(...sharedButtons); drawRecent();
  }
  let layers = null; const labels = new Map();
  // ---- The parts someone added last ----
  const RECENT = "weft.parts", recent = document.createElement("div"); recent.id = "recent"; let lately = [];
  try { lately = JSON.parse(localStorage.getItem(RECENT)) ?? []; if (!Array.isArray(lately)) lately = []; } catch { /* not kept */ }
  function added(id) { lately = [id, ...lately.filter((x) => x !== id)].slice(0, 5); try { localStorage.setItem(RECENT, JSON.stringify(lately)); } catch { /* not kept */ } drawRecent(); }
  function drawRecent() {
    const known = lately.filter((id) => labels.has(id)); recent.hidden = !known.length;
    if (!known.length) return recent.replaceChildren();
    const buttons = partButtons(known.map((id) => ({ id, label: labels.get(id), group: "Recent" }))); for (const b of buttons) if (b.dataset.part) { b.dataset.recent = b.dataset.part; delete b.dataset.part; }
    recent.replaceChildren(...buttons);
  }
  // ---- Copying parts, also to other screens and projects of this portal ----
  const CLIP = "weft.clip"; let clip = "";
  const clipped = () => { try { return localStorage.getItem(CLIP) ?? clip; } catch { return clip; } };
  function copyPart() {
    flush(); const text = builder.copy(); if (!text) return status("Select a part first."), false;
    clip = text; try { localStorage.setItem(CLIP, text); } catch { /* only this page then */ }
    navigator.clipboard?.writeText(text).catch(() => {}); status("Copied. Paste it here or in another screen."); drawForm(form); return true;
  }
  function pastePart() { const text = clipped(); if (!text) return status("Copy a part first."); flush(); forget(); if (!builder.paste(text)) status("This could not be pasted here."); }
  function partButtons(parts) {
    const all = [];
    for (const { id, label } of parts) labels.set(id, label);
    for (const group of new Set(parts.map((p) => p.group))) {
      const h = document.createElement("h2"); h.textContent = group; all.push(h);
      for (const { id, label } of parts.filter((p) => p.group === group)) {
        const b = document.createElement("button"); b.type = "button"; b.textContent = label; b.dataset.part = id;
        b.dataset.glyph = ({text:"T",button:"▭",image:"▧",lottie:"▷",icon:"☆",iconButton:"⊙",avatar:"◯",listItem:"☷",column:"▥",row:"▤",lazyColumn:"☰",divider:"―",spacer:"↕",badge:"◉",markdown:"M",banner:"⚑"})[id] ??
          ({Layout:"▦",Input:"✎",Finance:"↗",Store:"◇",Analytics:"▥",Messages:"◌",Data:"⌁"})[group] ?? "⁖";
        // A finger scrolls the list, so it has to rest on a part for a moment before it lifts it.
        b.ontouchmove = (e) => { if (drag?.ghost) e.preventDefault(); };
        b.oncontextmenu = (e) => { if (drag) e.preventDefault(); };
        b.onpointerdown = (e) => { if (e.pointerType === "touch") { const { clientX: x, clientY: y, pointerId } = e; clearTimeout(rest); rest = setTimeout(() => { drag = { id, label, x: x - 9, y, ghost: null }; try { b.setPointerCapture(pointerId); } catch { drag = null; return; } dragTo({ clientX: x, clientY: y }); navigator.vibrate?.(10); }, 280); b.dataset.at = `${x},${y}`; } else if (e.button === 0) { drag = { id, label, x: e.clientX, y: e.clientY, ghost: null }; b.setPointerCapture(e.pointerId); } };
        b.onpointermove = (e) => { if (drag) dragTo(e); else if (e.pointerType === "touch" && b.dataset.at) { const [x, y] = b.dataset.at.split(","); if (Math.hypot(e.clientX - x, e.clientY - y) > 8) clearTimeout(rest); } };
        b.onpointerup = () => {
          clearTimeout(rest);
          if (!drag?.ghost) { drag = null; return; }
          const { id } = drag; endDrag(); b.dataset.dragged = "1"; setTimeout(() => delete b.dataset.dragged);
          forget(); wanting = id; if (builder.drop(id)) added(id); else wanting = "";
        };
        b.onpointercancel = () => { clearTimeout(rest); endDrag(); builder.over(-1, -1); };
        b.onclick = () => { if (!b.dataset.dragged) { flush(); forget(); wanting = id; if (builder.add(id)) added(id); else wanting = ""; } };
        all.push(b);
      }
    }
    return all;
  }

  // ---- Pictures: only inside the dashboard, where the screens are the team's own ----
  const MAX_PICTURE = 10_000_000, WIDEST = 1600, WIDEST_UPLOAD = 2000; // bytes; pixels, since the preview is the size of a phone
  let served = false; // Dashboard assets go through the authenticated image endpoint.
  globalThis.playgroundPicture = async (url) => {
    const osmTile = /^https:\/\/tile\.openstreetmap\.org\/\d{1,2}\/\d{1,6}\/\d{1,6}\.png$/.test(url);
    if (!osmTile && (!embedded || !served)) return null;
    try {
      const answer = osmTile ? await fetch(url, { credentials: "omit", referrerPolicy: "origin" }) :
        await fetch("../api/image?url=" + encodeURIComponent(url), { headers: { "Weft-Dashboard": "1" } });
      const blob = answer.ok ? await answer.blob() : null;
      if (!blob || blob.size > MAX_PICTURE) throw new Error();
      const picture = await createImageBitmap(blob), scale = Math.min(1, WIDEST / Math.max(picture.width, picture.height));
      const canvas = new OffscreenCanvas(Math.max(1, Math.round(picture.width * scale)), Math.max(1, Math.round(picture.height * scale)));
      canvas.getContext("2d").drawImage(picture, 0, 0, canvas.width, canvas.height); picture.close();
      return new Int8Array(await (await canvas.convertToBlob()).arrayBuffer());
    } catch { playgroundLog("picture", `Could not show ${url} here. The app may still load it.`); return null; }
  };
  function dragTo(e) {
    if (!drag.ghost) {
      if (Math.hypot(e.clientX - drag.x, e.clientY - drag.y) < 5) return;
      flush(); drag.ghost = Object.assign(document.createElement("div"), { className: "ghost", textContent: drag.label }); document.body.append(drag.ghost);
    }
    const box = $("preview").getBoundingClientRect(), x = e.clientX - box.left, y = e.clientY - box.top;
    const inside = x >= 0 && y >= 0 && x < box.width && y < box.height;
    drag.ghost.classList.toggle("ok", builder.over(inside ? studio.unscale(x) : -1, inside ? studio.unscale(y) : -1));
    drag.ghost.style.transform = `translate(${Math.min(e.clientX + 12, innerWidth - drag.ghost.offsetWidth - 4)}px, ${e.clientY + 12}px)`;
    pointer = { clientX: e.clientX, clientY: e.clientY }; roll();
  }
  /** While something is dragged close to the top or bottom of the screen, the screen scrolls along. */
  function roll() {
    if (rolling || !pointer) return;
    rolling = setTimeout(() => {
      rolling = 0; if (!pointer) return;
      const box = $("preview").getBoundingClientRect(), { clientX, clientY } = pointer, canvas = $("preview").querySelector("canvas") ?? $("preview").shadowRoot?.querySelector("canvas") ?? $("preview");
      if (clientX < box.left || clientX > box.right || clientY < box.top || clientY > box.bottom) return;
      const by = clientY < box.top + 48 ? -18 : clientY > box.bottom - 48 ? 18 : 0; if (!by) return;
      canvas.dispatchEvent(new WheelEvent("wheel", { deltaY: by, clientX, clientY, bubbles: true, cancelable: true }));
      if (drag?.ghost) builder.over(studio.unscale(clientX - box.left), studio.unscale(clientY - box.top)); roll();
    }, 30);
  }
  // Parts of the screen itself are dragged inside it, and need the same.
  $("preview").addEventListener("pointermove", (e) => { if (building && !drag && e.buttons === 1 && e.pointerType !== "touch") { pointer = { clientX: e.clientX, clientY: e.clientY }; label(); roll(); } }, true);
  addEventListener("pointerup", () => { pointer = null; label(); }, true);
  let aimed = "";
  /** The name of the layout that would take the part, beside the pointer. */
  function label() {
    let tip = document.querySelector(".aim"); const into = aimed && pointer;
    if (drag?.ghost) { drag.ghost.dataset.into = aimed ? `into ${aimed}` : ""; tip?.remove(); return; }
    if (!into) { tip?.remove(); return; }
    if (!tip) { tip = make("div", { className: "aim" }); document.body.append(tip); }
    tip.textContent = `into ${aimed}`; tip.style.transform = `translate(${pointer.clientX + 14}px, ${pointer.clientY + 14}px)`;
  }
  function endDrag() { drag?.ghost?.remove(); drag = null; pointer = null; aimed = ""; label(); }

  const make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };
  const studio = weftStudio({ make, source, flush, status, forget, update, past, position:()=>at, travel, selected:()=>form?.place, select:path=>builder.select(path) });
  /** The screen as it is now, for the pickers. */
  let pick = null, wanting = "", parsed = { text: null, json: {} };
  function screen() { if (parsed.text !== source.value) { let json = {}; try { json = JSON.parse(source.value) ?? {}; } catch { /* half typed */ } parsed = { text: source.value, json }; } return parsed.json; }
  /** What someone chooses first for a part they just added. */
  const FIRST = { icon: "name", iconButton: "icon", fab: "icon", image: "url", avatar: "url", lottie: "name" };
  /** Draws the form, and keeps the cursor when the same part is drawn again after an edit. */
  function drawForm(next) {
    const box = $("form"), active = box.contains(document.activeElement) ? document.activeElement : null, key = active?.dataset.key, same = next && form && next.place === form.place;
    const focus = same && key ? { key, start: active.selectionStart, end: active.selectionEnd, value: active.value } : null, top = same ? box.scrollTop : 0;
    const open = same && box.querySelector("details")?.open;
    form = next; const first = next && wanting === next.type && FIRST[next.type]; if (next) wanting = "";
    if (building && !$("layers").hidden) layers.draw(next?.place ?? null);
    if (!next) pick?.close();
    const paste = clipped() && make("button", { type: "button", className: "quiet", textContent: "Paste", onclick: pastePart });
    if (!next) return box.replaceChildren(studio.overview(), ...(paste ? [make("div", { className: "tools" }, paste)] : []));
    const path = make("div", { className: "path" }, ...next.path.map(({ place, type }) => { const b = make("button", { type: "button", textContent: type, onclick: () => builder.select(place) }); b.setAttribute("aria-current", place === next.place); return b; }));
    const tool = (name, label, on) => make("button", { type: "button", className: "quiet", textContent: label, disabled: !on, onclick: () => act(name) });
    const parts = [path, make("div", { className: "tools" }, tool("up", "Move up", next.up), tool("down", "Move down", next.down), tool("duplicate", "Duplicate", next.copy), make("button", { type: "button", className: "quiet", textContent: "Copy", onclick: copyPart }), ...(paste ? [paste] : []), tool("remove", "Delete", next.remove))];
    if (next.held) parts.push(make("p", { className: "hint" }, "This part is locked, so it cannot be moved or deleted. ", ...(next.locked ? [make("button", { type: "button", className: "quiet", textContent: "Unlock", onclick: () => act("lock") })] : ["Unlock the layout around it under Layers."])));
    if (next.hidden) parts.push(make("p", { className: "hint" }, "This part is hidden, in the app too. ", make("button", { type: "button", className: "quiet", textContent: "Show", onclick: () => act("hide") })));
    parts.push(...shares.offer(next)); if (next.shared) parts.push(...shares.form(next));
    if (next.description && !next.shared) parts.push(make("p", { className: "hint", textContent: next.description }));
    if (next.repeats) parts.push(make("p", { className: "hint", textContent: "This part repeats for every item in a list. A change shows in all of them." }));
    else if (next.template && !shares.editing) parts.push(make("p", { className: "hint", textContent: "This part belongs to a template. A change shows wherever the template is used." }));
    if (next.type === "lottie") parts.push(make("div", { className: "tools" }, make("button", { type: "button", textContent: "Choose a Lottie file", onclick: () => $("lottie-file").click() })));
    parts.push(...next.fields.map(field));
    const slots = next.slots.filter((s) => !s.filled);
    if (slots.length) parts.push(make("div", { className: "tools" }, ...slots.map(({ name }) => make("button", { type: "button", textContent: `Add ${name}`, onclick: () => { flush(); forget(); builder.fill(name); } }))));
    if (!next.shared) parts.push(make("details", { open: open || next.layout.some((f) => f.value !== undefined) && !same }, make("summary", { textContent: "Size and space" }), ...next.layout.map(field)));
    box.replaceChildren(...parts); box.scrollTop = top;
    if (focus) {
      const again = [...box.querySelectorAll("[data-key]")].find((e) => e.dataset.key === focus.key);
      if (again) { if (again.tagName !== "SELECT" && again.type !== "color") again.value = focus.value; again.focus({ preventScroll: true }); try { again.setSelectionRange(focus.start, focus.end); } catch { /* not a text field */ } }
    }
    pick.drawn(same); if (first) pick.begin(`f-props-${first}`);
  }
  /** The pages of a bar, one row each, instead of a list in JSON. */
  function destinations(id, items, set) {
    const all = items.map((i) => (i && typeof i === "object" ? { ...i } : { label: String(i) }));
    const save = () => set(all);
    const box = (i, key, label) => { const e = make("input", { type: "text", value: all[i][key] ?? "", placeholder: label, title: label }); e.setAttribute("aria-label", `${label} of page ${i + 1}`); e.dataset.key = `${id}-${i}-${key}`; e.oninput = () => { const v = e.value; if (v === "") delete all[i][key]; else all[i][key] = v; if (key === "label" && all[i].value === undefined) all[i].value = v.toLowerCase(); save(); }; return e; };
    const symbol = (i, key, label) => { const e = pick.iconField(all[i][key], `${id}-${i}-${key}`, (v, added) => { if (v === undefined) delete all[i][key]; else all[i][key] = v; set(all, added); }, `${label} of page ${i + 1}`); e.classList.add("cell"); return e; };
    const tool = small;
    const rows = all.map((_, i) => make("div", { className: "page" }, box(i, "label", "Name"), symbol(i, "icon", "Icon"), box(i, "value", "Value"), box(i, "badge", "Badge"),
      tool("↑", `Move page ${i + 1} up`, i === 0, () => { all.splice(i - 1, 0, ...all.splice(i, 1)); save(); }), tool("↓", `Move page ${i + 1} down`, i === all.length - 1, () => { all.splice(i + 1, 0, ...all.splice(i, 1)); save(); }), tool("✕", `Remove page ${i + 1}`, all.length < 2, () => { all.splice(i, 1); save(); })));
    const names = new Set(all.map((p) => p.value ?? p.label)); let n = all.length + 1; while (names.has("page" + n)) n++;
    return make("fieldset", { className: "pages" }, make("legend", { textContent: "Pages" }), ...rows, tool("+ Add a page", "Add a page", all.length >= 7, () => { all.push({ label: `Page ${all.length + 1}`, icon: "star", value: "page" + n }); save(); }));
  }
  function small(text, label, off, on) { const b = make("button", { type: "button", className: "quiet", textContent: text, title: label, disabled: off, onclick: on }); b.setAttribute("aria-label", label); return b; }

  /** Lists that someone would rather see as JSON, by field. */
  const raw = new Set();
  const flat = (v) => v === null || typeof v !== "object";
  /** The names of what each item can have, from the component's own description, such as "items of {label, icon}". */
  function columns(name, items) {
    const said = [...(form?.description ?? "").matchAll(/([a-zA-Z`]*)[^{}.]*\{([a-zA-Z, ]+)\}/g)].map((m) => m[2].split(",").map((s) => s.trim())), known = said[0] ?? [];
    return [...new Set([...(items.some((i) => i && typeof i === "object") || !items.length ? known : []), ...items.flatMap((i) => (i && typeof i === "object" ? Object.keys(i) : []))])].filter((k) => k !== "children" && k !== "divider" && items.every((i) => flat(i?.[k] ?? null)));
  }
  /** A list as one row for each item. Null if its items are more than that. */
  function itemRows(id, name, items, set) {
    if (raw.has(id) || items.length > 40 || !items.every((i) => flat(i) || !Array.isArray(i) && Object.values(i).every(flat))) return null;
    const plain = items.every(flat), keys = plain && items.length ? [] : columns(name, items); if (!plain && items.some(flat)) return null; if (!items.length && !keys.length && !/^(options|labels|items|steps|values|colors|rules)$/.test(name) || name === "rules") return null;
    const simple = plain && items.length > 0 || !keys.length, all = items.map((i) => (flat(i) ? i : { ...i })), numbers = simple && all.length > 0 && all.every((v) => typeof v === "number") || name === "values" || name === "levels", save = (added) => set(all, added);
    const read = (text, old, k) => typeof old === "number" || k === "votes" || k === "count" ? (text.trim() !== "" && Number.isFinite(+text) ? +text : text) : text;
    function cell(i, k) {
      const old = k === null ? all[i] : all[i][k], key = `${id}-${i}-${k ?? "v"}`, label = `${k ?? "Item"} ${i + 1}`, put = (v, added) => { if (k === null) all[i] = v ?? ""; else if (v === undefined || v === "") delete all[i][k]; else all[i][k] = v; save(added); };
      if (k && /^(icon|selectedIcon)$/.test(k)) { const e = pick.iconField(old, key, put, label); e.classList.add("cell"); return e; }
      if (typeof old === "boolean" || /^(done|danger|enabled|seen|live|bold|italic|underline|strike|code|sortable)$/.test(k ?? "")) { const c = make("input", { type: "checkbox", checked: old ?? k === "enabled", onchange: () => put(c.checked) }); c.dataset.key = key; return make("label", { className: "cell tick" }, c, k); }
      const e = make("input", { type: "text", value: old ?? "", placeholder: k ?? (numbers ? "0" : "Text") }); e.setAttribute("aria-label", label); e.title = label; e.dataset.key = key; if (numbers) e.inputMode = "decimal"; e.oninput = () => put(read(e.value, numbers ? 0 : old, k));
      const wrap = k === "color" || name === "colors" && k === null ? pick.colorField(e, key, old, put, () => put(undefined), label) : /^(url|avatar|image)$/.test(k ?? "") ? pick.pictureField(e, key, old, put, label) : null; if (wrap) { wrap.classList.add("cell"); return wrap; } e.classList.add("cell"); return e;
    }
    const fresh = () => { if (numbers) return 0; const n = all.length + 1; if (simple) return name === "colors" ? "#1E88E5" : `${name === "steps" ? "Step" : name === "options" ? "Option" : "Item"} ${n}`; const o = {}; for (const k of keys) if (/^(label|title|name|text)$/.test(k) && !Object.keys(o).length) o[k] = `Item ${n}`; if (keys.includes("value") && typeof all[0]?.value !== "number") { const taken = new Set(all.map((x) => x.value)); let j = n; while (taken.has("item" + j)) j++; o.value = "item" + j; } if (!Object.keys(o).length && all.length) Object.assign(o, all.at(-1)); return o; };
    const title = name[0].toUpperCase() + name.slice(1);
    return make("fieldset", { className: "pages items" + (simple ? " simple" : "") }, make("legend", { textContent: title }), ...all.map((_, i) => make("div", { className: "page" }, ...(simple ? [cell(i, null)] : keys.map((k) => cell(i, k))),
      small("↑", `Move ${name} ${i + 1} up`, i === 0, () => { all.splice(i - 1, 0, ...all.splice(i, 1)); save(); }), small("↓", `Move ${name} ${i + 1} down`, i === all.length - 1, () => { all.splice(i + 1, 0, ...all.splice(i, 1)); save(); }), small("✕", `Remove ${name} ${i + 1}`, false, () => { all.splice(i, 1); save(); }))),
      make("div", { className: "tools" }, small("+ Add", `Add to ${name}`, all.length >= 40, () => { all.push(fresh()); save(); }), small("Edit as JSON", `Edit ${name} as JSON`, false, () => { raw.add(id); drawForm(form); })));
  }
  function act(name) { flush(); forget(); kind = ""; return builder.act(name); }
  /** One property. An empty field removes it, so the component's own default applies. */
  function field({ group, name, type, required, options, value }) {
    const id = `f-${group}-${name}`, plain = value === undefined || typeof value !== "object" || value === null;
    const expression = typeof value === "string" && value.includes("{{");
    const set = (v, added = "") => { flush(); forget(); kind = id; if (!builder.change(group, name, v === undefined ? "" : JSON.stringify(v), added)) kind = ""; };
    let input;
    if (group === "props" && name === "items" && ["bottomBar", "navigationRail", "drawer"].includes(form?.type) && (Array.isArray(value) || value === undefined)) return destinations(id, value ?? [], set);
    if (group === "props" && type === "list" && (value === undefined || Array.isArray(value))) { const rows = itemRows(id, name, value ?? [], set); if (rows) return rows; }
    if (type === "enum" && !expression || type === "bool" && plain && !expression) {
      const all = type === "bool" ? [["Yes", true], ["No", false]] : options.map((o) => [o, o]);
      input = make("select", {}, new Option("Default", ""), ...all.map(([label], i) => new Option(label, String(i + 1))));
      input.value = String(all.findIndex(([, v]) => v === value) + 1 || "");
      input.onchange = () => set(input.value === "" ? undefined : all[input.value - 1][1]);
    } else if (!plain || type === "list" || type === "any" && value !== undefined && typeof value !== "string") {
      input = make("textarea", { rows: 3, spellcheck: false, value: value === undefined ? "" : JSON.stringify(value) });
      input.onchange = () => { try { set(input.value.trim() === "" ? undefined : JSON.parse(input.value)); input.setCustomValidity(""); } catch { input.setCustomValidity("This is not valid JSON"); input.reportValidity(); } };
    } else {
      input = make("input", { type: "text", value: value ?? "" });
      if (type === "number") input.inputMode = "decimal";
      input.oninput = () => {
        const text = input.value;
        // A number may also be an expression, or the name of a size in the theme.
        set(text === "" && !(required && type === "text") ? undefined : type === "number" && text.trim() !== "" && Number.isFinite(Number(text)) ? Number(text) : text);
      };
    }
    input.id = id; input.dataset.key = id;
    const title = make("label", { htmlFor: id, textContent: name + (required ? " *" : "") }), row = make("div", { className: "field" }, title), typed = input.tagName === "INPUT";
    if (type === "icon" && typed) { const e = pick.iconField(value, id, set, name); e.querySelector("input").id = id; row.append(e); }
    else if (form?.type === "lottie" && group === "props" && name === "name" && typed) row.append(pick.animationField(input, id, value, set, (n, json) => { flush(); forget(); if (!builder.animate(n, json)) status("Fix the JSON first."); }, () => $("lottie-file").click(), name));
    else if (type === "color" && typed) row.append(pick.colorField(input, id, value, set, () => set(undefined), name));
    else if (typed && isPicture(group, name)) row.append(pick.pictureField(input, id, value, (url) => { if (["image", "avatar"].includes(form.type) && name === "url") { flush(); forget(); builder.picture(form.place, "picture", url); } else set(url); }, name));
    else if (type === "bind" && typed) row.append(pick.nameField(input, id, set));
    else if (type === "text" && typed && group === "props") row.append(pick.textField(input, id, set, name));
    else if (type === "number" && typed) {
      const step = (by) => { const n = Number(input.value === "" ? 0 : input.value), size = Math.abs(n) < 1 && n !== 0 ? 0.1 : group === "modifier" || n >= 40 ? 4 : 1; if (Number.isFinite(n)) set(Math.max(0, Math.round((n + by * size) * 100) / 100)); };
      row.append(make("span", { className: "pick" }, small("−", `Less ${name}`, false, () => step(-1)), input, small("+", `More ${name}`, false, () => step(1))));
    } else row.append(input);
    if (raw.has(id)) row.append(small("Rows", `Edit ${name} as rows`, false, () => { raw.delete(id); drawForm(form); }));
    return row;
  }

  const isPicture = (group, name) => group === "props" && (/^(avatar|cover|poster|image|picture|photo|logo)$/.test(name) || name === "url" && ["image", "avatar"].includes(form?.type));

  // ---- Your own pictures: the dashboard's server keeps them, and the screen gets the address ----
  const seen = new Map();
  /** A picture this page may show, or null. */
  function thumbnail(url) {
    if (!embedded || !served) return Promise.resolve(null);
    if (!seen.has(url)) seen.set(url, fetch("../api/image?url=" + encodeURIComponent(url), { headers: { "Weft-Dashboard": "1" } }).then(async (r) => r.ok ? URL.createObjectURL(await r.blob()) : null).catch(() => null));
    return seen.get(url);
  }
  async function addresses() { if (!keeps) return []; try { const r = await fetch("../api/pictures"); return r.ok ? (await r.json()).pictures ?? [] : []; } catch { return []; } }
  /** Sends a picture to the server, and returns its address. */
  async function keepPicture(file, widest) {
    if (!keeps) throw new Error("pictures can only be uploaded in the portal. Use an SVG drawing here");
    status(`Uploading ${file.name}…`);
    const bytes = new Uint8Array(await (await lighter(file, widest)).arrayBuffer());
    let binary = ""; for (let i = 0; i < bytes.length; i += 8192) binary += String.fromCharCode(...bytes.subarray(i, i + 8192));
    const response = await fetch("../api/picture", { method: "POST", headers: { "Weft-Dashboard": "1" }, body: JSON.stringify({ data: btoa(binary) }) }), answer = await response.json().catch(() => ({}));
    if (!response.ok || !answer.url) throw new Error(answer.error ?? "The server did not keep the picture.");
    status(`${file.name} is uploaded.`); return answer.url;
  }
  let keeps = false;
  async function uploadPicture(file, place) {
    try {
      const url = await keepPicture(file);
      flush(); forget(); status(builder.picture(place, fileTitle(file, "picture"), url) ? "Picture added. Check its alt text." : "Fix the JSON first.");
    } catch (e) { builder.over(-1, -1); status(`Could not add ${file.name}: ${e.message}`); }
  }
  /** Photos from a camera are far larger than a phone shows, and say where they were taken. Drawing them again solves both. */
  async function lighter(file, widest = WIDEST_UPLOAD) {
    if (file.type === "image/gif") return file;
    let picture; try { picture = await createImageBitmap(file); } catch { throw new Error("The browser cannot open it. Save it as a JPEG or PNG first."); }
    const scale = Math.min(1, widest / Math.max(picture.width, picture.height)), canvas = new OffscreenCanvas(Math.max(1, Math.round(picture.width * scale)), Math.max(1, Math.round(picture.height * scale)));
    canvas.getContext("2d").drawImage(picture, 0, 0, canvas.width, canvas.height); picture.close();
    return canvas.convertToBlob({ type: file.type === "image/jpeg" ? "image/jpeg" : "image/png", quality: 0.88 });
  }
  const fileTitle = (file, other) => file.name.replace(/\.[^.]*$/, "").toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 40) || other;

  // ---- Lottie files: the animation becomes part of the screen ----
  $("lottie-file").onchange = () => { const file = $("lottie-file").files[0]; $("lottie-file").value = ""; if (file) importLottie(file); };
  async function importLottie(file) {
    let text;
    try {
      if (file.size > MAX_LOTTIE) throw new Error(`it is larger than ${MAX_LOTTIE / 1_000_000} MB`);
      const bytes = new Uint8Array(await file.arrayBuffer()), data = bytes[0] === 0x50 && bytes[1] === 0x4b ? await unzipLottie(bytes) : JSON.parse(new TextDecoder().decode(bytes));
      if (!Array.isArray(data?.layers) || !(data.fr > 0) || !(data.w > 0)) throw new Error("it is not a Lottie animation");
      if ((data.assets ?? []).some((a) => a.p && !String(a.p).startsWith("data:"))) status("This animation uses pictures from other files. They will be missing.");
      text = JSON.stringify(data);
      if (text.length > MAX_LOTTIE) throw new Error("it is too large once unpacked");
    } catch (e) { builder.over(-1, -1); return status(`Could not open ${file.name}: ${e instanceof SyntaxError ? "it is not a Lottie animation" : e.message}.`); }
    flush(); forget();
    if (!builder.animate(fileTitle(file, "animation"), text)) status("Fix the JSON first.");
  }
  /** The first animation of a .lottie file, which is a zip, with its pictures put inside. */
  async function unzipLottie(bytes) {
    const view = new DataView(bytes.buffer), files = new Map();
    let end = bytes.length - 22; while (end >= 0 && view.getUint32(end, true) !== 0x06054b50) end--;
    if (end < 0) throw new Error("it is damaged");
    let at = view.getUint32(end + 16, true);
    for (let i = view.getUint16(end + 10, true); i > 0; i--) {
      if (view.getUint32(at, true) !== 0x02014b50) throw new Error("it is damaged");
      const method = view.getUint16(at + 10, true), size = view.getUint32(at + 20, true), n = view.getUint16(at + 28, true), start = view.getUint32(at + 42, true);
      const from = start + 30 + view.getUint16(start + 26, true) + view.getUint16(start + 28, true);
      files.set(new TextDecoder().decode(bytes.subarray(at + 46, at + 46 + n)), { method, data: bytes.subarray(from, from + size) });
      at += 46 + n + view.getUint16(at + 30, true) + view.getUint16(at + 32, true);
    }
    let left = MAX_LOTTIE * 2;
    async function read(name) {
      const f = files.get(name); if (!f) return null;
      if (f.method !== 0 && f.method !== 8) throw new Error("it is packed in a way this page cannot read");
      const reader = (f.method ? new Blob([f.data]).stream().pipeThrough(new DecompressionStream("deflate-raw")) : new Blob([f.data]).stream()).getReader(), parts = [];
      for (;;) { const { done, value } = await reader.read(); if (done) break; left -= value.length; if (left < 0) { reader.cancel(); throw new Error("it is too large once unpacked"); } parts.push(value); }
      return new Uint8Array(await new Blob(parts).arrayBuffer());
    }
    const text = async (name) => { const b = await read(name); return b && new TextDecoder().decode(b); };
    const id = JSON.parse(await text("manifest.json") ?? "{}").animations?.[0]?.id;
    const name = [`a/${id}.json`, `animations/${id}.json`].find((n) => files.has(n)) ?? [...files.keys()].find((n) => /^(a|animations)\/.+\.json$/.test(n));
    if (!name) throw new Error("there is no animation in it");
    const data = JSON.parse(await text(name));
    for (const a of data.assets ?? []) {
      const picture = typeof a.p === "string" && !a.p.startsWith("data:") ? await read(`i/${a.p}`) ?? await read(`images/${a.p}`) : null;
      if (!picture) continue;
      const kind = { png: "png", jpg: "jpeg", jpeg: "jpeg", webp: "webp" }[a.p.split(".").pop().toLowerCase()]; if (!kind) continue;
      let binary = ""; for (let i = 0; i < picture.length; i += 8192) binary += String.fromCharCode(...picture.subarray(i, i + 8192));
      a.p = `data:image/${kind};base64,${btoa(binary)}`; a.u = ""; a.e = 1;
    }
    return data;
  }
  // A file can also be dropped on the screen while building.
  const carriesFile = (e) => building && e.dataTransfer?.types.includes("Files");
  addEventListener("dragover", (e) => {
    if (!carriesFile(e)) return; e.preventDefault();
    const box = $("preview").getBoundingClientRect(), x = e.clientX - box.left, y = e.clientY - box.top, inside = x >= 0 && y >= 0 && x < box.width && y < box.height;
    e.dataTransfer.dropEffect = builder.over(inside ? studio.unscale(x) : -1, inside ? studio.unscale(y) : -1) ? "copy" : "none";
  });
  addEventListener("dragleave", (e) => { if (carriesFile(e) && !e.relatedTarget) builder.over(-1, -1); });
  addEventListener("drop", (e) => {
    if (!carriesFile(e)) return; e.preventDefault();
    const file = [...e.dataTransfer.files].find((f) => /\.(json|lottie)$/i.test(f.name));
    if (file) return importLottie(file);
    const photo = keeps && [...e.dataTransfer.files].find((f) => f.type.startsWith("image/"));
    if (photo) return uploadPicture(photo, "");
    builder.over(-1, -1); status(keeps ? "Drop a picture or a Lottie file." : "Drop a .json or .lottie animation here.");
  });

  addEventListener("keydown", (e) => {
    if ((e.metaKey || e.ctrlKey) && !e.altKey && e.key.toLowerCase() === "z") { e.preventDefault(); e.stopPropagation(); return travel(e.shiftKey ? 1 : -1); }
    if (!building || document.querySelector("dialog[open], .pop")) return;
    if (e.key === "Escape") { if (drag) { endDrag(); builder.over(-1, -1); } else builder.select(""); return; }
    if (e.target.closest?.("input, textarea, select")) return;
    if (e.altKey && (e.key === "ArrowUp" || e.key === "ArrowDown")) { e.preventDefault(); e.stopPropagation(); return act(e.key === "ArrowUp" ? "up" : "down"); }
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "d") { e.preventDefault(); e.stopPropagation(); return act("duplicate"); }
    const letter = (e.metaKey || e.ctrlKey) && !e.altKey && !e.shiftKey && e.key.toLowerCase(), reading = String(getSelection() ?? "").trim();
    if ((letter === "c" || letter === "x") && form && !reading) { e.preventDefault(); e.stopPropagation(); if (copyPart() && letter === "x") act("remove"); return; }
    if (letter === "v" && clipped()) { e.preventDefault(); e.stopPropagation(); return pastePart(); }
    if (e.key === "Delete" || e.key === "Backspace") { e.preventDefault(); e.stopPropagation(); act("remove"); }
  }, true);

  $("kotlin").onclick = () => {
    flush(); const code = builder?.kotlin(); if (!code) return status("Fix the JSON first.");
    $("code-text").textContent = code; $("code").showModal();
  };
  $("code-copy").onclick = async () => {
    try { await navigator.clipboard.writeText($("code-text").textContent); $("code-copy").textContent = "Copied"; setTimeout(() => { $("code-copy").textContent = "Copy"; }, 2000); }
    catch { getSelection().selectAllChildren($("code-text")); }
  };

  // ---- Live demo ----
  let playing = 0;
  function stopLive() { if (!playing) return; clearTimeout(playing); playing = 0; $("live-text").textContent = "Watch it live"; $("live").classList.remove("running"); $("caption").hidden = true; }
  function step(i) {
    if (i >= weft.live.length) return stopLive();
    if (i === 0) { setText(weft.step(0)); restart(); } else update(weft.step(i));
    const caption = $("caption"); caption.textContent = weft.live[i]; caption.hidden = false; caption.style.animation = "none"; void caption.offsetWidth; caption.style.animation = "";
    playing = setTimeout(() => step(i + 1), i === 0 ? 2200 : 3400);
  }
  $("live").onclick = () => {
    if (playing) return stopLive();
    if (building) setBuilding(false);
    forget(); mark(weft.samples[0].name); picked = null;
    $("live-text").textContent = "Stop"; $("live").classList.add("running"); step(0);
    if (matchMedia("(max-width: 640px)").matches) $("stage").scrollIntoView({ behavior: calm.matches ? "auto" : "smooth", block: "center" });
  };

  // ---- Panels: closed until someone asks, or something breaks ----
  const tabs = ["problems", "activity", "state"].map((id) => $("tab-" + id));
  let open = null, helped = false;
  function show(tab) { open = tab; for (const t of tabs) { t.setAttribute("aria-expanded", t === tab); $(t.getAttribute("aria-controls")).hidden = t !== tab; } }
  for (const t of tabs) t.onclick = () => { helped = false; show(open === t ? null : t); };

  $("use").onclick = () => $("install").showModal();
  $("copy").onclick = async () => {
    try { await navigator.clipboard.writeText($("dependency").textContent); $("copy").textContent = "Copied"; setTimeout(() => { $("copy").textContent = "Copy dependencies"; }, 2000); }
    catch { getSelection().selectAllChildren($("dependency")); }
  };

  // ---- Kotlin ----
  globalThis.playgroundLog = (kind, text) => { // This `kind` is the message's own.
    if (kind === "navigate" || kind === "back") {
      if (embedded && new URLSearchParams(location.search).get("kit") === "1")
        parent.postMessage({weft:kind,route:text},location.origin);
      return;
    }
    if (kind === "state") { $("state").textContent = text; return; }
    if (kind === "selected") return drawForm(text ? JSON.parse(text) : null);
    if (kind === "edited") return update(text);
    if (kind === "aim") { aimed = text; return label(); }
    if (kind === "status") return status(text);
    const panel = $("activity"), end = panel.scrollHeight - panel.scrollTop - panel.clientHeight < 30;
    panel.append(line(text.slice(0, 2000), kind));
    while (panel.childElementCount > 200) panel.firstElementChild.remove();
    if (end) panel.scrollTop = panel.scrollHeight;
  };
  globalThis.playgroundReady = async (api) => {
    weft = api; setUpBuilder();
    if (!embedded) $("gallery").replaceChildren(...api.samples.map(({ name, image }) => {
      const b = document.createElement("button"), img = document.createElement("img");
      b.type = "button"; b.dataset.name = name; img.src = image; img.alt = ""; img.width = 312; img.height = 448;
      b.append(img, name); b.onclick = () => choose(name);
      return b;
    }));
    $("live").disabled = false; api.statusBar(["phone","android"].includes($("device").dataset.device) && !bare);
    api.platform(studio.platform());
    if (matchMedia("(prefers-color-scheme: dark)").matches) setDark(true);
    restart();
    if (embedded) return parent.postMessage({ weft: "ready" }, location.origin);
    let draft = null; try { draft = sessionStorage.getItem(DRAFT); } catch { /* as above */ }
    const text = await shared() ?? draft ?? api.sample(api.samples[0].name);
    setText(text); mark(api.samples.find(({ name }) => api.sample(name) === text)?.name);
    $("loading").hidden = true;
  };
  addEventListener("message", (e) => {
    if (!embedded || e.source !== parent || e.origin !== location.origin || !weft) return;
    if (e.data?.weft === "open") {
      if (e.data.platform) weft.platform(e.data.platform);
      served = e.data.pictures === true; keeps = e.data.uploads === true;
      const own = JSON.parse(builder.learn(JSON.stringify(e.data.components ?? []))); document.querySelector("#part-list > input").after(...partButtons(own)); shares.learn(e.data.shared); drawShared();
      given = e.data.text; past.length = 0; at = -1; lastKind = ""; source.readOnly = !e.data.edit; $("build").disabled = $("format").disabled = $("look").disabled = !e.data.edit;
      if (typeof e.data.dark === "boolean") setDark(e.data.dark);
      setText(given); restart(); $("loading").hidden = true; if (e.data.edit && !building) setBuilding(true);
    } else if (e.data?.weft === "replace") { shares.close(); flush(); forget(); update(e.data.text); }
    else if (e.data?.weft === "library") { shares.learn(e.data.parts); drawShared(); shares.saved(e.data); }
    else if (e.data?.weft === "select" && building) { flush(); builder.select(e.data.place); }
    else if (e.data?.weft === "dark") setDark(e.data.on === true);
    else if (e.data?.weft === "locale") builder.locale(e.data.locale);
  });
  const stopped = () => { const p = $("loading"); p.textContent = "The preview stopped working. Reload the page to continue; your text is kept."; p.hidden = false; $("preview").hidden = true; save(); };
  addEventListener("error", (e) => { if (e.error instanceof WebAssembly.RuntimeError || e.error instanceof WebAssembly.Exception || e.error instanceof WebAssembly.CompileError) stopped(); });
  addEventListener("unhandledrejection", stopped);
})();
