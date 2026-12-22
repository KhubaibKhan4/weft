"use strict";
// The editor, the panels and the share links. Drawing and checking happen in Kotlin; see Main.kt.
(() => {
  const $ = (id) => document.getElementById(id);
  const source = $("source"), paint = $("paint");
  const MAX_SHARED = 1_000_000; // characters, so a small link cannot unpack into a huge text
  const DRAFT = "weft-playground";
  let weft = null, bad = new Set(), fresh = new Set(), timer = 0;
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

  function apply() {
    if (!weft) return repaint();
    const { ok, issues, look } = JSON.parse(weft.edit(source.value));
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
    clearTimeout(timer); timer = setTimeout(() => { save(); apply(); }, 250);
  });
  function save() { try { sessionStorage.setItem(DRAFT, source.value); } catch { /* private windows may refuse */ } }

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
    if (!code) return null;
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
    $("device").dataset.device = b.dataset.device; weft?.statusBar(b.dataset.device === "phone");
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
    update(text);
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
    forget(); mark(weft.samples[0].name); picked = null;
    $("live-text").textContent = "Stop"; $("live").classList.add("running"); step(0);
    if (matchMedia("(max-width: 800px)").matches) $("stage").scrollIntoView({ behavior: calm.matches ? "auto" : "smooth", block: "center" });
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
  globalThis.playgroundLog = (kind, text) => {
    if (kind === "state") { $("state").textContent = text; return; }
    const panel = $("activity"), end = panel.scrollHeight - panel.scrollTop - panel.clientHeight < 30;
    panel.append(line(text.slice(0, 2000), kind));
    while (panel.childElementCount > 200) panel.firstElementChild.remove();
    if (end) panel.scrollTop = panel.scrollHeight;
  };
  globalThis.playgroundReady = async (api) => {
    weft = api;
    $("gallery").replaceChildren(...api.samples.map(({ name, image }) => {
      const b = document.createElement("button"), img = document.createElement("img");
      b.type = "button"; b.dataset.name = name; img.src = image; img.alt = ""; img.width = 312; img.height = 448;
      b.append(img, name); b.onclick = () => choose(name);
      return b;
    }));
    $("live").disabled = false; api.statusBar(true);
    if (matchMedia("(prefers-color-scheme: dark)").matches) setDark(true);
    restart();
    let draft = null; try { draft = sessionStorage.getItem(DRAFT); } catch { /* as above */ }
    const text = await shared() ?? draft ?? api.sample(api.samples[0].name);
    setText(text); mark(api.samples.find(({ name }) => api.sample(name) === text)?.name);
    $("loading").hidden = true;
  };
  const stopped = () => { const p = $("loading"); p.textContent = "The preview stopped working. Reload the page to continue; your text is kept."; p.hidden = false; $("preview").hidden = true; save(); };
  addEventListener("error", (e) => { if (e.error instanceof WebAssembly.RuntimeError || e.error instanceof WebAssembly.Exception || e.error instanceof WebAssembly.CompileError) stopped(); });
  addEventListener("unhandledrejection", stopped);
})();
