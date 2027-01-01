"use strict";
/**
 * The list of everything on the screen: find, select, name, hide, lock and move parts. Kotlin makes the edits.
 * [api] has `make`, `builder()`, `edit(change)`, which runs one undoable edit, and `name(type)`, the label of a part.
 */
function weftLayers(box, api) {
  const { make } = api, closed = new Set(); let rows = [], chosen = null, naming = null, drag = null, query = "";
  const ns = "http://www.w3.org/2000/svg", draw = (...d) => { const s = document.createElementNS(ns, "svg"); s.setAttribute("viewBox", "0 0 24 24"); s.setAttribute("aria-hidden", "true"); for (const x of d) { const p = document.createElementNS(ns, "path"); p.setAttribute("d", x); s.append(p); } return s; };
  const ICON = { open: ["M6 9l6 6 6-6"], shut: ["M9 6l6 6-6 6"], eye: ["M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z", "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"], off: ["M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z", "M4 4l16 16"], lock: ["M6 11h12v9H6z", "M8 11V8a4 4 0 0 1 8 0v3"], free: ["M6 11h12v9H6z", "M8 11V8a4 4 0 0 1 7.5-2"] };
  const find = make("input", { type: "search", placeholder: "Find a layer", oninput: () => { query = find.value.trim().toLowerCase(); draw_(); } }); find.setAttribute("aria-label", "Find a layer");
  const list = make("ul"); list.setAttribute("role", "tree"); list.setAttribute("aria-label", "Layers");
  const tip = make("p", { className: "hint", textContent: "Double-click to rename. Drag to move." }); box.replaceChildren(find, tip, list);
  const up = (place) => (place.includes("/") ? place.slice(0, place.lastIndexOf("/")) : null), title = (r) => r.name || r.text || api.name(r.type);
  const held = (r) => rows.some((x) => x.locked && (r.place === x.place || r.place.startsWith(x.place + "/")));
  const on = (r, act) => { api.builder().select(r.place); api.edit(() => api.builder().act(act)); };
  function shown() {
    if (query) return rows.filter((r) => [r.name, r.text, r.type, api.name(r.type)].some((t) => t.toLowerCase().includes(query)));
    return rows.filter((r) => { for (let p = up(r.place); p; p = up(p)) if (closed.has(p)) return false; return true; });
  }
  function row(r) {
    const small = (icon, label, pressed, act, dim) => { const b = make("button", { type: "button", className: "mini" + (pressed ? " on" : ""), title: label, tabIndex: -1, disabled: dim, onclick: (e) => { e.stopPropagation(); act(); } }, draw(...ICON[icon])); b.setAttribute("aria-label", `${label} ${title(r)}`); b.setAttribute("aria-pressed", pressed); return b; };
    const e = make("li", { className: r.shared ? "shared" : "",  tabIndex: r.place === chosen || !chosen && r.root ? 0 : -1, title: r.type }); e.dataset.place = r.place; e.style.setProperty("--depth", query ? 0 : r.depth);
    e.setAttribute("role", "treeitem"); e.setAttribute("aria-level", r.depth + 1); e.setAttribute("aria-selected", r.place === chosen); e.classList.toggle("gone", rows.some((x) => x.hidden && (r.place === x.place || r.place.startsWith(x.place + "/"))));
    const shut = closed.has(r.place); if (r.inner) e.setAttribute("aria-expanded", !shut);
    const fold = r.inner && !query ? make("button", { type: "button", className: "fold", tabIndex: -1, onclick: (x) => { x.stopPropagation(); shut ? closed.delete(r.place) : closed.add(r.place); draw_(); } }, draw(...ICON[shut ? "shut" : "open"])) : make("span", { className: "fold" }); fold.setAttribute("aria-hidden", "true");
    const words = naming === r.place ? namer(r) : make("span", { className: "words" }, make("b", { textContent: title(r) }), (r.name || r.text || r.role) && make("small", { textContent: r.role || (r.shared ? "Shared component" : api.name(r.type)) }) || "");
    e.append(fold, words, small(r.locked ? "lock" : "free", r.locked ? "Unlock" : "Lock", r.locked, () => on(r, "lock")), small(r.hidden ? "off" : "eye", r.hidden ? "Show" : "Hide", r.hidden, () => on(r, "hide"), r.root));
    e.onclick = () => { if (naming !== r.place) api.builder().select(r.place); }; e.ondblclick = (x) => { if (!x.target.closest("button")) begin(r.place); };
    e.onpointerdown = (x) => { if (x.button === 0 && x.pointerType !== "touch" && r.child && !query && naming !== r.place && !x.target.closest("button, input")) drag = { from: r.place, x: x.clientX, y: x.clientY, to: null, on: false }; };
    return e;
  }
  function namer(r) {
    const i = make("input", { type: "text", value: r.name || "", placeholder: r.text || api.name(r.type), maxLength: 60 }); i.setAttribute("aria-label", "Name of this layer"); let done = false;
    const end = (save) => { if (done) return; done = true; naming = null; if (save && i.value.trim() !== r.name) { api.builder().select(r.place); api.edit(() => api.builder().rename(i.value)); } else draw_(); };
    i.onkeydown = (e) => { e.stopPropagation(); if (e.key === "Enter") { e.preventDefault(); end(true); focus(); } else if (e.key === "Escape") { end(false); focus(); } }; i.onblur = () => end(true); i.onclick = (e) => e.stopPropagation();
    return i;
  }
  function begin(place) { naming = place; draw_(); const i = list.querySelector("li input"); i?.focus(); i?.select(); }
  const focus = () => list.querySelector("[aria-selected=true]")?.focus({ preventScroll: true });
  function draw_() {
    const inside = list.contains(document.activeElement) && document.activeElement.localName === "li", top = box.scrollTop, all = shown();
    list.replaceChildren(...all.map(row)); tip.textContent = query ? `${all.length} found` : "Double-click to rename. Drag to move."; box.scrollTop = top; if (inside) focus();
  }
  // Dragging: the upper part of a row means before it, the lower part after it, and the middle of a layout inside it.
  const aim = (e) => {
    const li = document.elementFromPoint(e.clientX, e.clientY)?.closest?.("#layers li"), r = li && rows.find((x) => x.place === li.dataset.place); list.querySelectorAll("[data-drop]").forEach((x) => delete x.dataset.drop);
    if (!r || r.place === drag.from || r.place.startsWith(drag.from + "/")) return null;
    const a = li.getBoundingClientRect(), y = (e.clientY - a.top) / a.height, where = r.holds && (!r.child || y > .28 && y < .72) ? "in" : !r.child ? null : y < .5 ? "before" : "after"; if (!where) return null;
    const parent = where === "in" ? r.place : up(r.place), target = rows.find((x) => x.place === parent); if (!target?.holds || held(target)) return null;
    li.dataset.drop = where; return { parent, index: where === "in" ? 1e6 : Number(r.place.slice(r.place.lastIndexOf("/") + 1)) + (where === "after" ? 1 : 0) };
  };
  const stop = () => { drag = null; document.body.classList.remove("moving"); list.querySelectorAll("[data-drop], .lifted").forEach((x) => { delete x.dataset.drop; x.classList.remove("lifted"); }); };
  addEventListener("pointermove", (e) => {
    if (!drag) return; if (!drag.on) { if (Math.hypot(e.clientX - drag.x, e.clientY - drag.y) < 5) return; if (held(rows.find((r) => r.place === drag.from))) { api.status("This part is locked. Unlock it first."); return stop(); } drag.on = true; document.body.classList.add("moving"); list.querySelector(`[data-place="${CSS.escape(drag.from)}"]`)?.classList.add("lifted"); }
    drag.to = aim(e); const a = box.getBoundingClientRect(); if (e.clientY < a.top + 40) box.scrollTop -= 12; else if (e.clientY > a.bottom - 40) box.scrollTop += 12;
  });
  addEventListener("pointerup", () => { if (!drag) return; const { from, to, on } = drag; stop(); if (on && to) api.edit(() => api.builder().move(from, to.parent, to.index)); });
  addEventListener("pointercancel", stop);
  list.onkeydown = (e) => {
    if (e.target.localName !== "li") return; const all = shown(), i = all.findIndex((r) => r.place === e.target.dataset.place), r = all[i]; if (!r || e.altKey || e.metaKey || e.ctrlKey) return;
    const go = (x) => { if (x) { api.builder().select(x.place); focus(); } }, near = { ArrowDown: () => go(all[i + 1]), ArrowUp: () => go(all[i - 1]), Home: () => go(all[0]), End: () => go(all.at(-1)), F2: () => begin(r.place), Enter: () => begin(r.place),
      ArrowRight: () => { if (closed.delete(r.place)) draw_(); else if (r.inner) go(all[i + 1]); }, ArrowLeft: () => { if (r.inner && !closed.has(r.place) && !query) { closed.add(r.place); draw_(); } else go(rows.find((x) => x.place === up(r.place))); } }[e.key];
    if (near) { e.preventDefault(); e.stopPropagation(); near(); }
  };
  return {
    /** Draws the list again. While the text is broken it keeps the last one. */
    draw(place) {
      if (drag?.on || naming) return; const text = api.builder().outline(), was = chosen; if (text) rows = JSON.parse(text); chosen = place;
      if (place && place !== was) for (let p = up(place); p; p = up(p)) closed.delete(p);
      draw_(); if (place && place !== was) list.querySelector("[aria-selected=true]")?.scrollIntoView({ block: "nearest" });
    },
  };
}
