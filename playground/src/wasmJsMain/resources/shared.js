"use strict";
/**
 * Components that many screens use, inside the dashboard: the form of one, making one, and editing one for all screens. Kotlin makes the edits,
 * and the dashboard around this page saves them. [api] has `make`, `builder()`, `edit(change)`, `status`, `send(message)`, `field`, `mode(on)`.
 */
function weftShared(api) {
  const { make } = api; let all = null, editing = null;
  const bar = make("div", { id: "editing", hidden: true }); bar.setAttribute("role", "status"); document.querySelector("main").before(bar);
  const call = (...args) => api.builder().shared(...[...args, "", "", ""].slice(0, 3)), named = (id) => all?.find((p) => p.id === id), button = (label, onclick, className = "quiet") => make("button", { type: "button", className, textContent: label, onclick });
  /** Changes of the screen itself go on one at a time, each as a step to undo. */
  const act = (...args) => { if (!api.edit(() => call(...args))) api.status("Fix the JSON first."); };
  const offer = (id) => { const text = api.edit(() => call("share")); if (!text) return api.status("This part cannot be shared. Choose one inside the screen."); api.send({ weft: "share", id, ...JSON.parse(text) }); };
  function open(id) {
    editing = id; if (!api.edit(() => call("open", id))) { editing = null; return api.status("Fix the JSON first."); } const p = named(id);
    const others = Math.max(0, (p?.screens ?? []).length);
    bar.replaceChildren(make("span", {}, make("b", { textContent: `Editing ${p?.name ?? id}` }), others > 1 ? ` It is on ${others} screens, and all of them will change.` : " It changes wherever it is used."), button("Cancel", close), button("Save everywhere", () => offer(id), "primary"));
    bar.hidden = false; document.body.classList.add("editing"); api.mode(true);
  }
  function close() { if (!editing) return; editing = null; bar.hidden = true; document.body.classList.remove("editing"); call("close"); api.mode(false); }
  function sign() { const ns = "http://www.w3.org/2000/svg", s = document.createElementNS(ns, "svg"), p = document.createElementNS(ns, "path"); s.setAttribute("viewBox", "0 0 24 24"); s.setAttribute("aria-hidden", "true"); p.setAttribute("d", "M12 3l4 4-4 4-4-4zM5 10l4 4-4 4-4-4zM19 10l4 4-4 4-4-4zM12 15l3 3-3 3-3-3z"); s.append(p); return s; }
  return {
    get editing() { return editing !== null; },
    close,
    /** The list of parts to drag onto the screen. */
    parts: () => (all ?? []).filter((p) => p.id !== editing).map((p) => ({ id: "shared:" + p.id, label: p.name, group: "Shared components" })),
    learn(parts) { all = parts ?? null; call("learn", "", JSON.stringify((all ?? []).map(({ screens, ...p }) => p))); },
    /** The dashboard saved what [offer] sent. */
    saved(message) { if (message.close) { const id = editing; close(); if (id) api.status(`${named(id)?.name ?? "The component"} is saved.`); } else if (message.replace) act("replace", message.replace); },
    /** The way to share an ordinary part, or why this one cannot be shared. */
    offer(form) {
      if (!all || editing || form.shared) return [];
      const why = form.place.startsWith("template:") ? "This part belongs to a template, so it cannot be shared." : form.path.length < 2 ? "This is the whole screen. Select a part inside it to share that." : "";
      if (why) return [make("p", { className: "share-row hint", textContent: why })];
      const b = button("Make shared", () => offer(), "share"); b.prepend(sign());
      return [make("div", { className: "share-row" }, b, make("span", { className: "hint", textContent: "Use it on many screens and change it once." }))];
    },
    /** What stands in the form instead of the properties. */
    form({ shared: s }) {
      const out = []; out.push(make("div", { className: "shared-head" }, make("b", { textContent: s.name }), make("span", { className: "hint", textContent: s.known ? "Shared component" : "Not in this project's shared components" })));
      const tools = make("div", { className: "tools" }); if (s.known && all && !editing) tools.append(button("Edit everywhere", () => open(s.id), "")); tools.append(button("Detach", () => { act("detach"); api.status("These parts belong to this screen alone now."); })); out.push(tools);
      if (s.stale && !editing) out.push(make("p", { className: "hint" }, "There is a newer version. ", button("Update", () => act("refresh"))));
      if (s.fields.length) out.push(make("p", { className: "hint", textContent: "Only on this screen:" }));
      for (const f of s.fields) out.push(field(f));
      if (!s.fields.length && s.known) out.push(make("p", { className: "hint", textContent: "It looks the same on every screen." })); return out;
    },
  };
  function field(f) {
    const plain = typeof f.value !== "object", id = `f-shared-${f.name}`, i = make("input", { type: "text", id, value: plain ? f.value : JSON.stringify(f.value), readOnly: !plain, placeholder: typeof f.default === "string" ? f.default : "" }); i.dataset.key = id;
    i.oninput = () => api.edit(() => call("set", f.name, JSON.stringify(typeof f.default === "number" && i.value.trim() && Number.isFinite(Number(i.value)) ? Number(i.value) : i.value)), id);
    return make("div", { className: "field" }, make("label", { htmlFor: id, textContent: f.label }), i);
  }
}
