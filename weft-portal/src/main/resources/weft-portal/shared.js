"use strict";
// Shared components: what a project has, where each one is used, and the screens that wait to be released after a change.
const weftShared = ({ make, icon, head, text, ask, screens, here, at, dialog, run, show, count, ago, input, field, may, current }) => async () => {
  const mine = current(); let all = null, looks = {};
  const load = async () => { [all, { sketches: looks }] = await Promise.all([screens("GET", "shared"), ask("GET", here("/sketches"))]); };
  await load(); if (mine !== current()) return;
  const edit = may("Editor"), release = may("Owner") || may("Releaser"), said = make("p", { className: "good", hidden: true }); said.setAttribute("role", "status");
  const say = (words) => { said.textContent = words; said.hidden = !words; };
  const box = ({ k, t, c }) => make("span", { className: "k-" + k + (t ? "" : " blank") }, t && (k === "item" ? make("i", { textContent: t }) : t), c?.map(box));
  const link = (id) => make("a", { className: "chip-link", href: `#${here("/screens/")}${at(id)}`.replace("#apps", "#/apps"), textContent: id });
  const again = (work, words) => run(async () => { all = await work(); say(words); draw(); });
  function card(p, i) {
    const look = looks[p.id] ?? [], stage = make("div", { className: "part-look" }, make("div", { className: "screen" }, look.map(box))); stage.setAttribute("aria-hidden", "true");
    const rename = () => { const name = input({ value: p.name, maxLength: 60, required: true }); dialog("Rename", "Save", async () => { all = await screens("PUT", "shared/" + at(p.id), { name: name.value, version: p.version }); say("Renamed."); draw(); }, field("Name", name)); };
    const remove = () => dialog(`Delete ${p.name}?`, "Delete", async () => { all = await screens("DELETE", "shared/" + at(p.id), { version: p.version }); say(`${p.name} is deleted.`); draw(); }, text(p.screens.length ? `${count(p.screens.length, "screen")} ${p.screens.length === 1 ? "keeps its" : "keep their"} own copy, so nothing changes in your app. You can no longer change them together.` : "No screen uses it."));
    const e = make("article", { className: "card part-card" }, stage, make("div", { className: "part-about" }, make("h2", { textContent: p.name }), text(`Changed ${ago(p.at)} by ${p.by}`, "soft"),
      p.fields.length > 0 && text(`Differs by screen: ${p.fields.map((f) => f.label).join(", ")}`, "soft"),
      make("div", { className: "used" }, p.screens.length ? [make("span", { className: "soft", textContent: "On" }), ...p.screens.slice(0, 8).map(link), p.screens.length > 8 && make("span", { className: "soft", textContent: `and ${p.screens.length - 8} more` })] : make("span", { className: "soft", textContent: "Not used yet. Find it at the top of the parts list in any screen." })),
      edit && make("div", { className: "row" }, make("button", { type: "button", textContent: "Rename", onclick: rename }), make("button", { type: "button", className: "quiet", textContent: "Delete", onclick: remove })))); e.style.animationDelay = Math.min(i, 8) * 50 + "ms"; return e;
  }
  function waiting() {
    if (!all.ready.length && !all.mixed.length) return null;
    const go = make("button", { type: "button", className: "primary", textContent: `Release ${count(all.ready.length, "screen")}`, onclick: () => dialog("Release to everyone?", "Release", async () => { const r = await screens("POST", "shared-release", { screens: all.ready }); all = r; say([r.released.length && `Released: ${r.released.join(", ")}.`, ...r.left.map((l) => `${l.id}: ${l.why}`)].filter(Boolean).join(" ")); draw(); }, text(`Everyone who uses your app gets the new components on ${all.ready.map((r) => r.id).join(", ")}.`)) });
    return make("section", { className: "card waiting-parts" }, make("div", {}, make("h2", { textContent: "Waiting for release" }),
      all.ready.length > 0 && make("div", { className: "used" }, make("span", { className: "soft", textContent: "Only components changed on" }), all.ready.map((r) => link(r.id))),
      all.mixed.length > 0 && make("div", { className: "used" }, make("span", { className: "soft", textContent: "Other changes too, so look at them first:" }), all.mixed.map(link))), release && all.ready.length > 0 && go);
  }
  function draw() {
    const steps = [["1", "Open a screen and select a part, such as its header."], ["2", "Press Make shared, and say which texts may differ."], ["3", "Drag it from the parts list onto other screens."]];
    show(make("div", { className: "wide shared-page" }, head("Shared components", "Headers, cards and other parts that many screens use. Change one, and it changes everywhere."), said, waiting(),
      all.parts.length ? make("div", { className: "part-grid" }, all.parts.map(card)) : make("section", { className: "card empty-parts" }, icon("shared"), make("h2", { textContent: "No shared components yet" }), make("ol", {}, steps.map(([, t]) => make("li", { textContent: t }))), edit && make("a", { className: "button primary", href: `#/${here("/screens")}`, textContent: "Open your screens" }))));
  }
  draw();
};
