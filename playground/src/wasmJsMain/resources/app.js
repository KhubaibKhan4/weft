"use strict";
// The editor, the panels and the share links. Drawing and checking happen in Kotlin; see Main.kt.
(() => {
  const $ = (id) => document.getElementById(id);
  const source = $("source"), paint = $("paint");
  const MAX_SHARED = 1_000_000; // characters, so a small link cannot unpack into a huge text
  const DRAFT = "weft-playground";
  let weft = null, bad = new Set(), timer = 0;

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
    paint.innerHTML = plain ? "" : source.value.split("\n").map((l, i) => bad.has(i + 1) ? `<span class="bad">${highlight(l) || " "}</span>` : highlight(l)).join("\n") + "\n";
    follow();
  }
  function follow() { paint.scrollTop = source.scrollTop; paint.scrollLeft = source.scrollLeft; }
  function goTo(line) {
    const lines = source.value.split("\n"), start = lines.slice(0, line - 1).reduce((n, l) => n + l.length + 1, 0);
    source.focus(); source.setSelectionRange(start, start + (lines[line - 1] ?? "").length);
    source.scrollTop = Math.max(0, (line - 5) * 20); source.scrollLeft = 0; follow();
  }
  function setText(text) { source.value = text; source.scrollTop = 0; source.setSelectionRange(0, 0); apply(); }

  function apply() {
    if (!weft) return repaint();
    const { ok, issues } = JSON.parse(weft.edit(source.value));
    bad = new Set(issues.filter((i) => i.severity === "error").map((i) => i.line));
    repaint();
    $("tab-problems").textContent = issues.length ? `Problems (${issues.length})` : "Problems";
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
    bad = new Set(); repaint();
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
  $("sample").onchange = () => { history.replaceState(null, "", location.pathname + location.search); setText(weft.sample($("sample").value)); save(); restart(); };
  $("size").onchange = () => { $("frame").style.maxWidth = $("size").value ? $("size").value + "px" : "none"; };
  $("dark").onchange = () => weft?.dark($("dark").checked);
  $("restart").onclick = () => restart();
  function restart() { $("activity").replaceChildren(line("Requests, links and events appear here.")); weft?.restart(); }

  const tabs = [...document.querySelectorAll("[role=tab]")];
  function select(tab) {
    for (const t of tabs) { const on = t === tab; t.setAttribute("aria-selected", on); t.tabIndex = on ? 0 : -1; $(t.getAttribute("aria-controls")).hidden = !on; }
  }
  tabs.forEach((t, i) => {
    t.onclick = () => select(t);
    t.onkeydown = (e) => { const d = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (d) { const next = tabs.at((i + d) % tabs.length); select(next); next.focus(); } };
  });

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
    $("sample").replaceChildren(...api.samples.map((name) => new Option(name)));
    restart();
    let draft = null; try { draft = sessionStorage.getItem(DRAFT); } catch { /* as above */ }
    setText(await shared() ?? draft ?? api.sample(api.samples[0]));
    $("loading").hidden = true;
  };
  const stopped = () => { const p = $("loading"); p.textContent = "The preview stopped working. Reload the page to continue; your text is kept."; p.hidden = false; $("preview").hidden = true; save(); };
  addEventListener("error", (e) => { if (e.error instanceof WebAssembly.RuntimeError || e.error instanceof WebAssembly.Exception || e.error instanceof WebAssembly.CompileError) stopped(); });
  addEventListener("unhandledrejection", stopped);
})();
