"use strict";
// Lists the screens, saves drafts and releases them. The editor is the playground's page in a frame; the server checks every permission again.
(() => {
  const $ = (id) => document.getElementById(id);
  const make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids.filter((k) => k != null)); return e; };
  let user = { name: "", edit: false, release: false };
  let id = null, data = null, draft = 0, unsaved = null, timer = 0, saving = null, round = 0;

  async function ask(method, path, body) {
    let response;
    try { response = await fetch("api/" + path, { method, headers: { "Weft-Dashboard": "1" }, body: body && JSON.stringify(body) }); }
    catch { throw new Error("The server cannot be reached."); }
    if (response.status === 401 || response.redirected) throw new Error("You are signed out. Sign in again and reload; keep this tab open until then, so nothing is lost.");
    const answer = await response.json().catch(() => ({}));
    if (!response.ok) throw Object.assign(new Error([answer.error ?? "Something went wrong on the server.", ...(answer.issues ?? [])].join("\n• ")), { status: response.status });
    return answer;
  }
  const at = (name) => "/" + encodeURIComponent(name);
  function notice(text, ...actions) { $("notice").replaceChildren(text ?? "", ...actions.filter(Boolean).map(([label, onclick]) => make("button", { type: "button", textContent: label, onclick }))); $("notice").hidden = !text; }
  const reload = ["Reload", () => location.reload()];

  function ago(time) {
    const s = (time - Date.now()) / 1000, format = new Intl.RelativeTimeFormat("en", { numeric: "auto" });
    if (s > -45) return "just now";
    for (const [unit, size] of [["day", 86400], ["hour", 3600], ["minute", 60]]) if (-s >= size || unit === "minute") return format.format(Math.round(s / size), unit);
  }
  const percent = (n) => `${Number(n.toFixed(2))}%`;
  const people = (n) => n === 1 ? "1 person" : `${n} people`;

  // ---- All screens ----
  async function showList() {
    const mine = ++round; const all = await ask("GET", "screens"); if (mine !== round) return;
    know(all.user);
    const rows = all.screens.map((s) => make("li", {}, make("a", { href: "#" + at(s.id) }, make("b", { textContent: s.id }),
      s.rollout ? make("span", {}, `${percent(s.rollout.percent)} of users see a new version`, s.rollout.failing ? make("span", { className: "bad", textContent: `, ${people(s.rollout.failing)} had a problem` }) : null)
        : make("span", { className: "soft", textContent: s.published ? "Everyone sees the same version" : "Not released yet" }),
      make("span", { className: "soft", textContent: s.draft ? `Draft by ${s.draft.by}, ${ago(s.draft.at)}` : "" }))));
    const name = make("input", { placeholder: "Name, such as home", pattern: "[A-Za-z0-9_\\-][A-Za-z0-9._\\-]*", maxLength: 100, required: true, title: "Letters, digits, dots, dashes and underscores" }); name.setAttribute("aria-label", "Name of the new screen");
    const add = make("form", { className: "row", onsubmit: (e) => { e.preventDefault(); create(name.value, all.screens); } }, name, make("button", { className: "primary", textContent: "New screen" }), make("button", { type: "button", textContent: "Import from Figma", onclick: openImport }));
    if (document.activeElement?.closest?.("#list form")) return; // do not take the field away from someone who is typing
    $("list").replaceChildren(...(user.edit ? [add] : []), rows.length ? make("ul", {}, ...rows) : make("p", { className: "soft", textContent: "There are no screens yet." }));
  }
  async function create(name, all) {
    if (all.some((s) => s.id === name)) { location.hash = "#" + at(name); return; }
    const text = JSON.stringify({ id: name, root: { type: "column", props: { spacing: 12, scroll: true }, modifier: { padding: 16, fillWidth: true }, children: [{ type: "text", props: { text: name, style: "headlineSmall" } }] } }, null, 2);
    try { await ask("PUT", "screens" + at(name) + "/draft", { text, version: 0 }); location.hash = "#" + at(name); } catch (e) { notice(e.message); }
  }

  // ---- Designs from Figma ----
  let design = null;
  function openImport() { design = null; $("import-text").value = ""; $("import-file").value = ""; $("import-done").replaceChildren(); $("import-say").textContent = ""; $("import-go").disabled = true; $("import-go").hidden = false; $("import").showModal(); }
  function readDesign(text) {
    design = null; $("import-done").replaceChildren(); $("import-go").hidden = false;
    try { const d = JSON.parse(text); if (d.weft === "figma" && d.screens.length) design = d; } catch { /* said below */ }
    $("import-say").textContent = design ? `${design.screens.length === 1 ? "1 screen" : design.screens.length + " screens"}: ${design.screens.map((s) => s.id).join(", ")}` : text.trim() ? "This did not come from the Weft plugin for Figma." : "";
    $("import-go").disabled = !design;
  }
  $("import-text").oninput = () => readDesign($("import-text").value);
  $("import-file").onchange = async () => { const f = $("import-file").files[0]; if (f) readDesign(await f.text()); };
  $("import-close").onclick = () => $("import").close();
  $("import-go").onclick = async () => {
    const say = $("import-say"), go = $("import-go"); go.disabled = true; say.textContent = "Importing…";
    try {
      let answer = await ask("POST", "import", design);
      if (answer.taken) {
        const list = answer.taken.map((t) => `${t.id} (by ${t.by})`).join(", ");
        if (!await confirm("Replace these drafts?", `They have changes that are not released: ${list}.`, "Replace", true)) { say.textContent = "Nothing was imported."; go.disabled = false; return; }
        answer = await ask("POST", "import", { ...design, replace: true });
      }
      const failed = answer.screens.filter((s) => !s.saved).map((s) => s.id);
      say.textContent = failed.length ? `Someone else was saving these just now, so they were not imported: ${failed.join(", ")}. Try again.` : "Imported as drafts. What is left to do:";
      if (!failed.length && answer.screens.every((s) => !s.notes.length)) say.textContent = "Imported as drafts.";
      $("import-done").replaceChildren(...answer.screens.filter((s) => s.saved).map((s) => make("li", {}, make("a", { href: "#" + at(s.id), textContent: s.id, onclick: () => $("import").close() }), s.notes.length ? make("ul", {}, ...s.notes.map((n) => make("li", { textContent: n }))) : null)));
      go.hidden = !failed.length; go.disabled = false; showList().catch(() => {});
    } catch (e) { say.textContent = e.message; go.disabled = false; }
  };
  function know(next) { user = next; $("person").textContent = user.name + (user.release ? "" : user.edit ? " (can edit)" : " (can look)"); }

  // ---- One screen ----
  async function showScreen(name) {
    const mine = ++round; const [all, next] = await Promise.all([ask("GET", "screens"), ask("GET", "screens" + at(name))]); if (mine !== round) return;
    know(all.user); routes = all.screens.map((s) => s.id); id = name; data = next; looked = null; $("connect").hidden = true; draft = next.draft?.version ?? 0; unsaved = null;
    $("saved").textContent = ""; side();
    // A new page each time, so no undo step can bring back another screen.
    $("builder").src = "builder/index.html?embed=" + mine;
  }
  function hand(text) { toBuilder({ weft: "open", text, edit: user.edit, components: data.components, pictures: data.pictures, uploads: data.uploads }); }
  function toBuilder(message) { $("builder").contentWindow.postMessage(message, location.origin); }
  addEventListener("message", (e) => {
    if (e.origin !== location.origin || e.source !== $("builder").contentWindow || !id) return;
    if (e.data?.weft === "ready") hand(data.draft?.text ?? data.text);
    if (e.data?.weft === "changed" && user.edit) { unsaved = e.data.text; $("saved").textContent = "Saving…"; clearTimeout(timer); timer = setTimeout(() => save().catch(() => {}), 800); side(); }
  });

  /** Saves what is on the page. One request at a time, since each has to name the version before it. */
  async function save() {
    clearTimeout(timer);
    while (saving) await saving.catch(() => {});
    if (unsaved === null) return;
    const text = unsaved, name = id; unsaved = null;
    saving = ask("PUT", "screens" + at(name) + "/draft", { text, version: draft });
    try {
      const { version } = await saving; if (name !== id) return;
      draft = version; data.draft = { text, by: user.name, at: Date.now(), version };
      if (unsaved === null) $("saved").textContent = "Draft saved";
      side();
    } catch (e) {
      if (name === id) {
        e.shown = true; unsaved ??= text; $("saved").textContent = "Not saved"; side();
        if (e.status === 409) conflict(); else notice(e.message, ["Try again", () => { notice(); save().catch(() => {}); }]);
      }
      throw e;
    } finally { saving = null; }
  }

  /** Someone else saved first. Neither text is lost until this person picks one. */
  function conflict() {
    const name = id;
    notice("Someone else changed this draft while you were editing, so yours is not saved.",
      ["Open theirs", async () => {
        if (!await confirm("Open the other draft?", "Your changes since the last save are gone.", "Open theirs", true)) return;
        unsaved = null; notice(); drawn = ""; showScreen(name).catch((e) => notice(e.message, reload));
      }],
      ["Keep mine", async () => {
        if (!await confirm("Keep your version?", "It replaces the other draft.", "Keep mine", true)) return;
        try { draft = (await ask("GET", "screens" + at(name))).draft?.version ?? 0; notice(); await save(); } catch (e) { if (e.status !== 409) notice(e.message, ["Try again", conflict]); }
      }]);
  }

  function confirm(title, text, yes, danger) {
    const box = $("ask"); $("ask-title").textContent = title; $("ask-text").textContent = text; $("ask-yes").textContent = yes; $("ask-yes").className = danger ? "danger" : "primary"; box.returnValue = "no"; box.showModal();
    return new Promise((done) => box.addEventListener("close", () => done(box.returnValue === "yes"), { once: true }));
  }
  /** [body] names the version that was on the page when the person pressed the button, not one that arrived while they were deciding. */
  async function change(path, body, message) {
    await ask(path === "draft" ? "DELETE" : "POST", `screens${at(id)}/${path}`, body);
    wanted = null;
    if (path === "release" || path === "draft") draft = 0; // the draft is gone; if someone saved a new one meanwhile, the next look says so
    await refresh(true); $("saved").textContent = message;
  }
  const run = (work) => async (e) => { const b = e?.currentTarget; if (b) b.disabled = true; notice(); try { await work(); } catch (x) { if (!x.shown) notice(x.message, x.status === 409 && reload); } finally { if (b) b.disabled = false; } };

  // ---- Connecting buttons, lists and fields ----
  // The server reads and changes the text; the builder shows the result, so undo and saving work as for any other change.
  let look = 0, looked = null, routes = [];
  const text = () => unsaved ?? data?.draft?.text ?? data?.text;
  const wire = (from, step) => ask("POST", "wiring", { text: from, step });
  function lookAgain() { clearTimeout(look); look = setTimeout(connections, 400); }
  async function connections() {
    const now = text(), name = id; if (!name || !user.edit || !now) { $("connect").hidden = true; looked = null; return; }
    if (now === looked) return;
    let parts; try { parts = await wire(now); } catch { return; } // half-typed JSON; the builder already says what is wrong
    if (name !== id || now !== text()) return;
    looked = now; drawConnections(parts, now);
  }
  function drawConnections(parts, now) {
    const box = $("connect"), key = box.contains(document.activeElement) ? document.activeElement.dataset.key : null;
    const button = (label, on, title, key) => { const b = make("button", { type: "button", className: "link", textContent: label, title, onclick: on }); b.dataset.key = key; b.setAttribute("aria-label", title); return b; };
    const row = (place, name, state, open, label, done) => make("li", {}, make("span", {}, place ? button(name, () => toBuilder({ weft: "select", place }), `Show ${name} on the screen`, "show " + place) : name, make("span", { className: done ? "soft" : "bad", textContent: ` ${state}` })), button(label, open, `${label} ${name}`, "open " + place));
    const does = (b) => ({ nothing: "does nothing yet", back: "goes back", open: `opens ${b.route}`, send: `sends to ${b.url}`, custom: "has its own actions" })[b.does];
    const rules = (f) => [f.required && "required", f.format && ({ email: "an email", url: "a link", number: "a number" })[f.format], f.min && `at least ${f.min} characters`, f.more > 0 && `${f.more} more`].filter(Boolean).join(", ") || "not checked";
    const group = (title, rows) => rows.length ? [make("h3", { textContent: title }), make("ul", {}, ...rows)] : [];
    // Without an example the preview has nothing to show. A release takes examples out, so there has to be a way to give one again.
    const from = (one) => (parts.connected ?? []).filter((c) => c.url.includes("{id}") === one).map((c) => make("li", {}, make("span", {}, `${c.source} `, make("span", { className: "soft", textContent: `from ${c.url}` })), button("Example", () => openExample(c, now), `Example answer for ${c.source}`, "example " + c.source)));
    const all = [
      ...group("Buttons", parts.buttons?.map((b) => row(b.at, b.text, does(b), () => openButton(b, now), b.does === "nothing" ? "Connect" : "Change", b.does !== "nothing")) ?? []),
      ...group("Lists", [...parts.lists?.map((l) => row(`${l.at}/${l.from}`, l.text || "Items", `${l.count} drawn by hand`, () => openList(l, now), "Connect", true)) ?? [], ...from(false)]),
      ...group("Checks", parts.fields?.map((f) => row(f.at, f.label, rules(f), () => openField(f, now), f.suggested ? "Add" : "Change", !f.suggested)) ?? []),
      ...group("One item", [...parts.item ? [row(null, "What this screen shows", "drawn by hand", () => openItem(parts.item, now), "Connect", true)] : [], ...from(true)]),
    ];
    box.replaceChildren(make("h2", { textContent: "Connect" }), ...(all.length ? all : [make("p", { className: "soft", textContent: "Nothing to connect. Add a button, a field, or a few cards that look alike." })])); box.hidden = false;
    if (key) [...box.querySelectorAll("button")].find((b) => b.dataset.key === key)?.focus({ preventScroll: true });
  }

  /** [read] turns what was filled in into a step. The dialog stays open, with the reason, until the step works. */
  function openWire(title, now, read, ...fields) {
    $("wire-title").textContent = title; $("wire-fields").replaceChildren(...fields); $("wire-say").textContent = "";
    $("wire-form").onsubmit = async (e) => {
      e.preventDefault(); const go = $("wire-form").querySelector(".primary"); go.disabled = true; $("wire-say").textContent = "";
      try {
        const next = (await wire(now, read())).text;
        if (now !== text()) throw new Error("The screen changed in the meantime. Close this and try again.");
        toBuilder({ weft: "replace", text: next }); $("wire").close();
      } catch (x) { $("wire-say").textContent = x.message; } finally { go.disabled = false; }
    };
    $("wire").showModal(); $("wire").querySelector("input, select, textarea")?.focus();
  }
  $("wire-close").onclick = () => $("wire").close();
  const line = (label, input, hint) => make("label", {}, make("span", { textContent: label }), input, hint ? make("span", { className: "soft", textContent: hint }) : null);
  const words = (value, placeholder = "", more = {}) => make("input", { value: value ?? "", placeholder, autocomplete: "off", spellcheck: false, ...more });
  const tick = (label, checked) => { const box = make("input", { type: "checkbox", checked: !!checked }); return { box, row: make("label", { className: "tick" }, box, label) }; };
  function choose(options, value) { const s = make("select", {}, ...options.map(([v, label]) => new Option(label, v))); s.value = value; if (s.selectedIndex < 0) s.selectedIndex = 0; return s; }
  /** The other screens, and the one that is named now even if it is not here. */
  const screens = (now) => choose([...new Set([...(now ? [now] : []), ...routes.filter((r) => r !== id)])].map((r) => [r, r]), now);
  const ADDRESS = "Starts with / for your own server, or with https://. The app has to allow other servers.";

  function openButton(b, now) {
    const what = choose([["send", "Send to a server"], ["open", "Open a screen"], ["back", "Go back"], ["nothing", "Do nothing"]], b.does === "nothing" || b.does === "custom" ? "send" : b.does);
    const url = words(b.url, "/orders"), method = choose([["POST", "POST: add something"], ["PUT", "PUT: replace it"], ["PATCH", "PATCH: change part of it"], ["DELETE", "DELETE: remove it"]], b.method ?? "POST");
    const names = b.values.map((v) => ({ from: v.from, input: words(v.name, "Not sent"), label: v.label }));
    // What the design already did when tapped still happens, once the server has said yes.
    const then = choose([["stay", "Stay on this screen"], ["open", "Open a screen"], ["back", "Go back"], ...(b.then === "custom" ? [["custom", "What it does now"]] : [])], b.then ?? (b.does === "open" || b.does === "back" ? b.does : "stay"));
    const route = screens(b.route), message = words(b.message, "Such as: Your order is on its way"), failed = words(b.failed, "That did not work. Try again.");
    const send = [line("Address", url, ADDRESS), line("Method", method), make("fieldset", {}, make("legend", { textContent: "What to send, and its name on the server" }), ...names.map((n) => make("label", {}, make("span", { textContent: n.label, title: n.label }), n.input))),
      line("Message when it worked", message), line("Afterwards", then)], last = line("Message when it failed", failed, "The server can also mark fields: {\"errors\": {\"email\": \"Already in use\"}} with status 422.");
    const target = line("Screen", route), warning = make("p", { className: "bad", textContent: "This replaces the button's own actions." }); warning.hidden = b.does !== "custom";
    const show = () => { const on = what.value === "send"; for (const e of [...send, last]) e.hidden = !on; target.hidden = !(what.value === "open" || on && then.value === "open"); };
    what.onchange = then.onchange = show; show();
    openWire(`When someone taps “${b.text}”`, now, () => ({ do: "tap", at: b.at, does: what.value, url: url.value, method: method.value, route: route.value, then: then.value, message: message.value, failed: failed.value, values: names.map((n) => ({ from: n.from, name: n.input.value })) }), warning, line("It should", what), ...send, target, last);
  }

  function openField(f, now) {
    const s = f.suggested ?? f, required = tick("Has to be filled in", s.required), message = words(f.message, "This field is required"), format = choose([["", "Anything"], ["email", "An email address"], ["url", "A link"], ["number", "A number"]], s.format), min = words(s.min, "No limit", { type: "number", min: 1 });
    const typed = f.type === "textField";
    openWire(`Check “${f.label}”`, now, () => ({ do: "check", at: f.at, required: required.box.checked, message: message.value, format: typed ? format.value : "", min: typed ? min.value : "" }), required.row, line("Message when it is empty", message), ...(typed ? [line("It has to be", format), line("Shortest length", min)] : []),
      make("p", { className: "soft", textContent: "Fields are checked when a button sends them." }));
  }

  function openList(l, now) {
    const url = words("", "/teas"), answer = make("textarea", { rows: 4, spellcheck: false, placeholder: '[{ "id": 1, "title": "Green tea" }]' }), path = words("", "The answer itself is the list"), key = words("id", "None"), empty = words("", "Nothing here yet."), failed = words("", "This could not be loaded.");
    const known = make("datalist", { id: "wire-names" }), names = l.shows.map((s) => words(s.name, "Stays as drawn")); for (const i of [...names, key]) i.setAttribute("list", "wire-names");
    let round = 0;
    answer.onchange = async () => {
      const mine = ++round; $("wire-say").textContent = ""; if (!answer.value.trim()) return;
      try {
        const m = await wire(now, { do: "match", at: l.at, from: l.from, answer: answer.value }); if (mine !== round) return;
        path.value = m.path; key.value = m.id; names.forEach((n, i) => { n.value = m.shows[i]; }); known.replaceChildren(...m.names.map((n) => new Option(n)));
      } catch (x) { if (mine === round) $("wire-say").textContent = x.message; }
    };
    openWire(`Fill “${l.text || "this list"}” from a server`, now, () => ({ do: "list", at: l.at, from: l.from, url: url.value, path: path.value, id: key.value, shows: names.map((n) => n.value), answer: answer.value, empty: empty.value, failed: failed.value }),
      make("p", { className: "soft", textContent: "The first item becomes the pattern for all of them. The others were examples, and are removed." }), line("Address", url, ADDRESS), line("Example answer (optional)", answer, "Paste one to fill in the names below. Only this draft and its preview use it; apps do not get it."),
      line("Where the list is in the answer", path), make("fieldset", {}, make("legend", { textContent: "What each item shows, and its name on the server" }), ...l.shows.map((s, i) => make("label", {}, make("span", { textContent: s.picture ? "The picture" : s.sample, title: s.sample }), names[i])), make("label", {}, make("span", { textContent: "What tells items apart" }), key)),
      line("Message when there are none", empty), line("Message when it failed", failed), known);
  }

  function openItem(item, now) {
    const url = words("", "/teas/{id}"), answer = make("textarea", { rows: 4, spellcheck: false, placeholder: '{ "id": 1, "title": "Green tea" }' }), path = words("", "The answer itself is the item"), failed = words("", "This could not be loaded.");
    const known = make("datalist", { id: "wire-names" }), names = item.shows.map((s) => words(s.name, "Stays as drawn")); for (const i of names) i.setAttribute("list", "wire-names");
    let round = 0;
    answer.onchange = async () => {
      const mine = ++round; $("wire-say").textContent = ""; if (!answer.value.trim()) return;
      try {
        const m = await wire(now, { do: "match", item: true, answer: answer.value }); if (mine !== round) return;
        path.value = m.path; names.forEach((n, i) => { n.value = m.shows[i]; }); known.replaceChildren(...m.names.map((n) => new Option(n)));
      } catch (x) { if (mine === round) $("wire-say").textContent = x.message; }
    };
    openWire("Fill this screen with one item", now, () => ({ do: "item", url: url.value, path: path.value, shows: names.map((n) => n.value), answer: answer.value, failed: failed.value }),
      make("p", { className: "soft", textContent: "For a details screen. A list passes on the id of the item that was tapped." }), line("Address", url, "Write {id} where that id belongs. " + ADDRESS), line("Example answer (optional)", answer, "Paste one to fill in the names below. Only this draft and its preview use it; apps do not get it."),
      line("Where the item is in the answer", path), make("fieldset", {}, make("legend", { textContent: "What the screen shows, and its name on the server" }), ...item.shows.map((s, i) => make("label", {}, make("span", { textContent: s.picture ? "The picture" : s.sample, title: s.sample }), names[i]))), line("Message when it failed", failed), known);
  }

  function openExample(c, now) {
    const answer = make("textarea", { rows: 10, spellcheck: false, value: c.example ?? "" });
    openWire(`Example answer from ${c.url}`, now, () => ({ do: "example", source: c.source, answer: answer.value }), make("p", { className: "soft", textContent: "The preview shows this. Apps get the real answer from your server, and a release takes the example out." }), line("Example answer", answer));
  }

  let wanted = null; // a percentage someone typed and has not used yet
  function shareField(value) {
    const input = make("input", { type: "number", min: 0, max: 100, step: "any", value: wanted ?? value, oninput: () => { wanted = input.value; } }); input.setAttribute("aria-label", "Percentage of users"); input.id = "share";
    return { input, row: make("label", { className: "share" }, input, "% of users") };
  }
  function read(input) { if (input.value === "" || !input.checkValidity()) { input.reportValidity(); return null; } return Number(input.value); }

  let drawn = "";
  /** Draws the column on the right, and leaves it alone while nothing in it changed, so a field keeps what someone types. */
  function side() {
    lookAgain();
    const r = data.rollout, changed = unsaved !== null || data.draft;
    const now = JSON.stringify([id, user, r, data.version, data.published, changed && (unsaved !== null || [data.draft.by, ago(data.draft.at)]), data.history]);
    if (now === drawn) return; drawn = now;
    const focus = document.activeElement?.closest?.("aside") ? document.activeElement : null, key = focus?.id || focus?.textContent;

    $("running").hidden = !r; if (!r) $("running").replaceChildren();
    if (r) {
      const share = shareField(r.percent), bar = make("meter", { min: 0, max: 100, value: r.percent }); bar.setAttribute("aria-label", "Share of users with the new version");
      $("running").replaceChildren(make("h2", { textContent: `${percent(r.percent)} of users see the new version` }), bar,
        make("p", {}, `${people(r.served)} opened it. `, make("span", { className: r.failing ? "bad" : "soft", textContent: r.failing ? `${people(r.failing)} had a problem.` : "No problems reported." })),
        ...(user.release ? [make("div", { className: "row" }, share.row, make("button", { type: "button", textContent: "Change", onclick: run(async () => { const p = read(share.input), version = data.version; if (p !== null) await change("percent", { percent: p, version }, "Changed"); }) })),
          make("p"), make("div", { className: "row" },
            make("button", { type: "button", className: "primary", textContent: "Give to everyone", onclick: run(async () => { const version = data.version; if (await confirm("Give the new version to everyone?", "It replaces the old version for all users, and the rollout ends.", "Give to everyone")) await change("finish", { version }, "Released to everyone"); }) }),
            make("button", { type: "button", className: "danger", textContent: "Take back", onclick: run(async () => { if (await confirm("Take the new version back?", "Everyone gets the old version again, also in apps that are open now.", "Take back", true)) await change("rollback", { version: data.version }, "Taken back"); }) }))] : []));
    }

    const box = [make("h2", { textContent: "Draft" })];
    if (!changed) box.push(make("p", { className: "soft", textContent: user.edit ? "No changes. Edit the screen and they are saved here, where users do not see them." : "No changes." }));
    else {
      box.push(make("p", {}, unsaved !== null ? "You are changing this screen. " : `Saved by ${data.draft.by}, ${ago(data.draft.at)}. `, make("span", { className: "soft", textContent: "Users do not see it yet." })));
      if (user.release) {
        const share = shareField(5), some = data.published != null;
        const go = (p) => run(async () => {
          const n = p ?? read(share.input); if (n === null) return;
          const all = n === 100, version = data.version;
          if (await confirm(all ? "Release to everyone?" : `Release to ${percent(n)} of users?`, all ? "All users get this version now, also in apps that are open." : r ? "It replaces the new version that is out now, and counting problems starts over." : "The others keep the version they have. You can take it back at any time.", "Release")) { await save(); await change("release", { percent: n, draft, version }, "Released"); }
        });
        if (some) box.push(make("div", { className: "row" }, r ? null : share.row, r ? make("button", { type: "button", className: "primary", textContent: `Release to the same ${percent(r.percent)}`, onclick: go(r.percent), disabled: r.percent === 100 }) : make("button", { type: "button", className: "primary", textContent: "Release", onclick: go() })), make("p"));
        if (r) box.push(make("p", { className: "soft", textContent: "To release this to everyone, first give the version above to everyone or take it back." }));
        else box.push(make("p", {}, make("button", { type: "button", className: some ? "" : "primary", textContent: "Release to everyone", onclick: go(100) })));
      } else box.push(make("p", { className: "soft", textContent: "Someone who may release can show it to users." }));
      if (user.edit) box.push(make("button", { type: "button", className: "link", textContent: "Discard draft", onclick: run(async () => {
        if (!await confirm("Discard this draft?", "The changes are gone for everyone. This cannot be undone.", "Discard", true)) return;
        clearTimeout(timer); while (saving) await saving.catch(() => {});
        unsaved = null; if (draft) await change("draft", { version: draft }, "Draft discarded"); else $("saved").textContent = "Draft discarded";
        side();
        if (!data.text) location.hash = "#/"; else hand(data.text);
      }) }));
    }
    $("draft").replaceChildren(...box);

    const WORDS = { publish: "Released to everyone", start: "Released to", percent: "Changed to", finish: "Gave the new version to everyone", rollback: "Took the new version back" };
    $("history").replaceChildren(...(data.history.length ? data.history.map((h) => make("li", {}, make("div", { textContent: `${WORDS[h.action] ?? h.action}${h.detail ? (h.action === "rollback" ? ": " : " ") + h.detail : ""}` }),
      make("div", { className: "soft" }, `${h.by}, ${ago(h.at)}`), user.edit && h.revision != null ? make("button", { type: "button", className: "link", textContent: "Edit this version", onclick: run(async () => {
        if (changed && !await confirm("Replace the draft?", "The current draft is replaced by this older version. You can undo this in the builder.", "Replace")) return;
        toBuilder({ weft: "replace", text: (await ask("GET", `screens${at(id)}/versions/${h.revision}`)).text });
      }) }) : null)) : [make("li", { className: "soft", textContent: "Not released yet." })]));
    if (key) [...document.querySelectorAll("aside button, aside input")].find((e) => (e.id || e.textContent) === key)?.focus({ preventScroll: true });
  }

  /** Looks at what others did. The editor keeps its text; saving says so if someone was faster. */
  async function refresh(mine) {
    const name = id, before = draft, next = await ask("GET", "screens" + at(name)).catch((e) => { if (mine) throw e; return null; });
    if (!next || name !== id || !mine && (saving || draft !== before)) return; // an own save overtook this answer
    const theirs = next.draft?.version ?? 0;
    if (!mine && theirs !== draft && !saving && unsaved === null) notice(next.draft ? `${next.draft.by} saved a newer draft.` : "This draft was released or discarded.", reload);
    data = next; side();
  }
  setInterval(() => { if (document.hidden) return; if (id) { if (!saving) refresh(false); } else showList().catch(() => {}); }, 4000);

  // ---- Which page ----
  let here = null;
  async function open() {
    if (here !== null && location.hash === here) return;
    // Leaving a screen saves it first, and stays if that fails.
    if (unsaved !== null || saving) { try { await save(); } catch { history.replaceState(null, "", here); return; } }
    here = location.hash; wanted = null; $("import").close(); $("wire").close(); $("ask").close("no"); notice(); $("saved").textContent = ""; drawn = "";
    const name = decodeURIComponent(here.replace(/^#\/?/, ""));
    id = null; $("list").hidden = !!name; $("screen").hidden = !name; $("title").textContent = name; document.title = name ? `${name} · Weft dashboard` : "Weft dashboard";
    if (!name) $("builder").removeAttribute("src");
    try { await (name ? showScreen(name) : showList()); } catch (e) { if (name) $("screen").hidden = true; notice(e.message, reload); }
  }
  addEventListener("hashchange", open);
  addEventListener("beforeunload", (e) => { if (unsaved !== null || saving) e.preventDefault(); });
  open();
})();
