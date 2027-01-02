"use strict";
// Lists the screens, saves drafts and releases them. The editor is the playground's page in a frame; the server checks every permission again.
(() => {
  // In the portal, the page around this one already says where and who you are.
  const framed = window.parent !== window;
  document.documentElement.classList.toggle("framed", framed);
  const $ = (id) => document.getElementById(id);
  const make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids.filter((k) => k != null)); return e; };
  let user = { name: "", edit: false, release: false, approve: false };
  let id = null, data = null, draft = 0, unsaved = null, timer = 0, saving = null, savingText = null, round = 0;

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
  function notice(text, ...actions) { $("notice").replaceChildren(text ?? "", ...actions.filter(Boolean).map(([label, onclick]) => make("button", { type: "button", textContent: label, onclick }))); $("notice").hidden = !text; $("notice").className = ""; }
  /** Something went well, so it should not look like a problem. */
  const good = (text, ...actions) => { notice(text, ...actions); $("notice").className = "good"; };
  const reload = ["Reload", () => location.reload()];

  function ago(time) {
    const s = (time - Date.now()) / 1000, format = new Intl.RelativeTimeFormat("en", { numeric: "auto" });
    if (s > -45) return "just now";
    for (const [unit, size] of [["day", 86400], ["hour", 3600], ["minute", 60]]) if (-s >= size || unit === "minute") return format.format(Math.round(s / size), unit);
  }
  const percent = (n) => `${Number(n.toFixed(2))}%`;
  const when = (time) => new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(time);
  const word = (goal) => goal.replaceAll("_", " ");
  const people = (n) => n === 1 ? "1 person" : `${n} people`;

  // ---- Who a version is for ----
  const COMPARE = { is: "is", isNot: "is not", atLeast: "is at least", below: "is below" };
  const those = (a) => a ? `people whose ${a.rules.map((r) => `${word(r.fact)} ${COMPARE[r.compare]} ${r.values.join(" or ")}`).join(" and ")}` : "users";
  const REVIEW = { approved: "approved", asked: "waiting for a review", changes: "changes asked for", changed: "changed since the approval" };

  const WORDS = { restore: "Released again:", publish: "Released to everyone", start: "Released to", percent: "Changed to", finish: "Gave the new version to everyone", rollback: "Took the new version back", test: "Started an A/B test with", plan: "Planned", unplan: "Dropped the plan", begin: "The planned version began", end: "The planned version ended", miss: "No server was running at the planned time", offline: "Taken offline", online: "Brought back" };
  /** One entry of a history, in words. */
  function happened(h) {
    const detail = (h.detail ?? "").replace(/\d{4}-\d\d-\d\dT[\d:.]+Z/g, (t) => when(new Date(t)));
    return `${WORDS[h.action] ?? h.action}${detail ? (["rollback", "finish", "begin"].includes(h.action) ? ": " : h.action === "publish" ? ", " : " ") + detail : ""}`;
  }

  // ---- All screens ----
  let inventory = [], selected = "All screens";
  const filters = new Map([
    ["All screens", () => true],
    ["Drafts", s => s.draft],
    ["Scheduled", s => s.plan],
    ["Rollouts", s => s.rollout],
    ["A/B tests", s => s.rollout?.test],
    ["With issues", s => s.rollout?.failing > 0],
  ]);
  const nextChange = s => (s.plan?.running ? s.plan.until : s.plan?.at) ?? Infinity;
  const sorts = {
    name: (a, b) => a.id.localeCompare(b.id, "en", { numeric: true }),
    recent: (a, b) => (b.draft?.at ?? 0) - (a.draft?.at ?? 0),
    issues: (a, b) => (b.rollout?.failing ?? 0) - (a.rollout?.failing ?? 0),
    next: (a, b) => nextChange(a) - nextChange(b),
  };
  function icon(path) {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("aria-hidden", "true");
    const line = document.createElementNS(svg.namespaceURI, "path");
    line.setAttribute("d", path); svg.append(line);
    return svg;
  }
  const symbols = [
    "M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z",
    "M4 16 16 4q2-2 4 0t0 4L8 20l-5 1z M14 6l4 4",
    "M4 5h16v16H4z M4 10h16 M8 3v4 M16 3v4 M8 14h2 M14 14h2 M8 17h2",
    "M4 20v-5 M10 20V9 M16 20V4 M3 9l5-5",
    "M8 3h8 M10 3v7L4 20q0 1 2 1h12q2 0 2-1l-6-10V3 M8 14h8",
    "M12 3 2 21h20z M12 10v4 M12 17v.5"
  ];
  for (const label of filters.keys()) {
    $("metrics").append(make("button", { type: "button", onclick: () => {
      selected = label; drawList();
    } }, icon(symbols[$("metrics").childElementCount]), label, make("strong")));
  }
  $("query").oninput = $("order").onchange = drawList;
  $("reset-list").onclick = () => {
    $("folder").value = ""; setCollection(""); selected = "All screens"; $("query").value = ""; $("order").value = "name";
    drawList(); $("query").focus();
  };

  async function showList() {
    const mine = ++round;
    let all;
    try { all = await ask("GET", "screens"); }
    catch (e) {
      if (mine === round) $("sync").textContent = e.message + " Retrying…";
      return;
    }
    if (mine !== round) return;
    know(all.user);
    inventory = all.screens;
    analytics(); agenda(); studio.experiments();
    loadWorkspace().catch(e => { $("sync").textContent = e.message; });
    $("sync").textContent = "Updated " + new Date().toLocaleTimeString();
    if (!user.edit) $("creation").replaceChildren();
    else if (!$("creation").firstChild) createForm();

    drawList();
  }

  $("folder").onchange = drawList;
  function organize(id) {
    const current = prefs.labels[id];
    const folder = make("input", { maxLength: 48, value: current?.folder || "" });
    const tags = make("input", { maxLength: 180, value: current?.tags.join(", ") || "" });
    openDialog("Organize " + id, "Save", async () => {
      const names = [...new Set(tags.value.split(",").map(t => t.trim()).filter(Boolean))];
      prefs.labels[id] = { folder: folder.value.trim(), tags: names };
      remember(); drawList();
    }, line("Folder", folder, "Leave blank to remove from a folder."),
      line("Tags", tags, "Separate with commas. Folders and tags are private to this browser."));
  }
  function drawList() {
    const folder = $("folder"), previous = folder.value;
    const names = new Set(inventory.map(s => prefs.labels[s.id]?.folder).filter(Boolean));
    folder.replaceChildren(new Option("All folders", ""), ...[...names].sort().map(n => new Option(n,n)));
    if (names.has(previous)) folder.value = previous;
    let i = 0;
    for (const label of filters.keys()) $("metrics").children[i++].setAttribute("aria-pressed", label === selected);
    const query = $("query").value.trim().toLowerCase();
    const sort = collection === "recent" ? (a, b) => prefs.recent.indexOf(a.id) - prefs.recent.indexOf(b.id) : sorts[$("order").value];
    const subset = inventory.filter(inCollection).filter(s => !folder.value || prefs.labels[s.id]?.folder === folder.value);
    let j = 0;
    for (const accepts of filters.values()) {
      const count = subset.filter(accepts).length, metric = $("metrics").children[j++];
      metric.lastChild.textContent = count;
      metric.style.setProperty("--share", (count * 100 / (subset.length || 1)) + "%");
    }
    visible = subset.filter(filters.get(selected)).filter(s =>
      [s.id, s.draft?.by ?? "", prefs.labels[s.id]?.folder ?? "", ...(prefs.labels[s.id]?.tags ?? [])].some(value => value.toLowerCase().includes(query))
    ).sort((a, b) => sort(a, b) || sorts.name(a, b));
    const rows = visible.map((s) => make("li", {}, favorite(s.id),
      make("button", { type: "button", className: "organize", title: "Organize " + s.id, ariaLabel: "Organize " + s.id, onclick: () => organize(s.id) },
        icon("M3 6h7l2 2h9v11H3Z")), make("a", { href: "#" + at(s.id) }, make("b", {}, icon("M7 2h10q2 0 2 2v16q0 2-2 2H7q-2 0-2-2V4q0-2 2-2 M11 18h2"), s.id),
      s.plan ? make("span", { className: "tag plan", textContent: s.plan.running ? `A planned version shows until ${when(s.plan.until)}${s.plan.audience ? ` to ${those(s.plan.audience)}` : ""}` : `A new version is planned for ${when(s.plan.at)}` })
        : s.rollout ? make("span", { className: "tag rollout" }, s.rollout.test ? `A/B test: ${word(s.rollout.test.goal)}` : `Rollout · ${percent(s.rollout.percent)}${s.rollout.audience ? ` of ${those(s.rollout.audience)}` : ""}`, s.rollout.failing ? make("span", { className: "bad", textContent: ` · ${s.rollout.failing} affected` }) : null)
        : s.offline ? make("span", { className: "tag bad", textContent: "Offline: nobody gets it" })
        : make("span", { className: s.published != null ? "tag live" : "tag", title: s.published != null ? "Revision " + s.published : "", textContent: s.published != null ? "Live" : "Not released yet" }),
      make("span", { className: "soft", textContent: s.draft ? `Draft by ${s.draft.by}, ${ago(s.draft.at)}${s.draft.review ? `, ${REVIEW[s.draft.review]}` : ""}` : "No draft" },
        prefs.labels[s.id] ? make("div", { textContent: [prefs.labels[s.id].folder, ...prefs.labels[s.id].tags.map(t => "#" + t)].filter(Boolean).join(" · ") }) : null))));
    const summary = !inventory.length ? "There are no screens yet." :
      !subset.length && collection === "favorites" ? "Star a screen in the library to save it here." :
      !subset.length && collection === "mine" ? "You have no drafts in this workspace." :
      !subset.length && collection === "recent" ? "Open a screen to see it here." : !rows.length ?
      "No matching screens. Try another search or reset the filters." : `${rows.length} of ${subset.length} ${subset.length === 1 ? "screen" : "screens"}`;
    if ($("matches").textContent !== summary) $("matches").textContent = summary;
    const list = $("results"), active = document.activeElement;
    const focused = list.contains(active) && active.closest("li")?.querySelector("a").href;
    list.hidden = !rows.length; $("columns").hidden = !rows.length || !!prefs.grid;
    $("reset-list").hidden = !folder.value && !collection && selected === "All screens" && !query && $("order").value === "name"; $("export-all").hidden = !inventory.length; $("export-app").hidden = !user.edit || !inventory.length;
    list.replaceChildren(...rows);
    if (focused) {
      const link = [...list.querySelectorAll("a")].find(a => a.href === focused);
      ((active.tagName === "BUTTON" ? link?.previousSibling : link) ?? $("query")).focus({ preventScroll: true });
    }
  }

  // Local preferences never contain document bodies or team notes.
  let collection = "", visible = [], prefs = {}, owner = "";
  function remember() {
    try { localStorage.setItem(owner, JSON.stringify(prefs)); } catch { /* session only */ }
  }
  function applyPrefs() {
    let theme = prefs.theme;
    if (framed) try { theme = localStorage.getItem("weft.portal.theme") ?? "system"; } catch { theme = "system"; }
    document.documentElement.style.colorScheme = ["light", "dark"].includes(theme) ? theme : "light dark";
    $("theme").value = prefs.theme;
    $("results").classList.toggle("grid", prefs.grid);
    $("layout").textContent = prefs.grid ? "List view" : "Grid view";
    $("layout").setAttribute("aria-pressed", !!prefs.grid);
  }
  function preferences() {
    const key = JSON.stringify(["weft.dashboard.v1", location.pathname, user.name]);
    if (key === owner) return;
    owner = key;
    let saved;
    try { saved = JSON.parse(localStorage.getItem(key)); } catch { /* storage unavailable */ }
    const ids = values => Array.isArray(values) ? values.filter(v => typeof v === "string") : [];
    prefs = { labels: Object.assign(Object.create(null), saved?.labels), alerts:saved?.alerts !== false, compact:!!saved?.compact, read:Number(saved?.read) || 0,
      frequency:[2,5,15,60].includes(saved?.frequency) ? saved.frequency : 2, favorites: ids(saved?.favorites), recent: ids(saved?.recent), grid: !!saved?.grid, tucked: !!saved?.tucked,
      theme: ["dark", "light"].includes(saved?.theme) ? saved.theme : "system" };
    applyPrefs(); tuck(); studio.preferences();
  }
  // The portal chooses the theme for both pages.
  if (framed) addEventListener("storage", e => { if (e.key === "weft.portal.theme") applyPrefs(); });
  $("theme").onchange = () => { prefs.theme = $("theme").value; applyPrefs(); remember(); };
  $("layout").onclick = () => { prefs.grid = !prefs.grid; applyPrefs(); remember(); drawList(); };

  const star = "M12 2l3 6.5 7 .9-5 5 1.2 7-6.2-3.3-6.2 3.3 1.2-7-5-5 7-.9z";
  const navIcons = [symbols[0], symbols[2], "M4 20V10h4v10z M10 20V4h4v16z M16 20V8h4v12z",
    "M2 12h5l3-8 4 16 3-8h5", "M4 7h4m4 0h8M4 17h8m4 0h4M8 5h4v4H8zM12 15h4v4h-4z",
    star, symbols[1], "M3 12a9 9 0 1 0 9-9 9 9 0 0 0-9 9M12 7v5l4 2"];
  navIcons.splice(3,0, symbols[5], symbols[4],
    "M3 6h18M3 12h18M3 18h18M8 4v4M16 10v4M9 16v4",
    "M5 12l7-7 7 7M12 5v14M4 20h16",
    "M4 17h16l-2-3V9a6 6 0 0 0-12 0v5zM10 20h4");
  document.querySelectorAll("nav button").forEach((button, i) => button.prepend(icon(navIcons[i])));
  function libraryTitle() {
    const current = document.querySelector("[data-collection][aria-pressed=true]");
    $("heading").textContent = current?.textContent ?? "Screen library";
  }
  function setCollection(value) {
    collection = value;
    for (const b of document.querySelectorAll("[data-collection]")) b.setAttribute("aria-pressed", b.dataset.collection === value);
    document.querySelector('[data-view="library"]').setAttribute("aria-pressed", !value);
    $("order").disabled = value === "recent";
    if (view === "library") libraryTitle();
  }
  for (const b of document.querySelectorAll("[data-collection]")) b.onclick = () => {
    const again = framed && collection === b.dataset.collection;
    document.querySelector('[data-view="library"]').click();
    $("query").value = ""; selected = "All screens";
    setCollection(again ? "" : b.dataset.collection); drawList();
  };
  function inCollection(s) {
    if (collection === "mine") return s.draft?.by === user.name;
    return !collection || prefs[collection].includes(s.id);
  }
  function favorite(name) {
    const marked = prefs.favorites.includes(name);
    const button = make("button", { className: "favorite", title: (marked ? "Unstar " : "Star ") + name,
      onclick: () => {
        prefs.favorites = marked ? prefs.favorites.filter(v => v !== name) : [...prefs.favorites, name];
        remember(); drawList();
      } }, icon(star));
    button.setAttribute("aria-pressed", marked);
    button.setAttribute("aria-label", button.title);
    return button;
  }
  function download(filename, content, type) {
    const url = URL.createObjectURL(new Blob([content], { type }));
    make("a", { download: filename, href: url }).click();
    setTimeout(() => URL.revokeObjectURL(url), 30000);
  }
  function csv(name, rows) {
    const field = v => {
      const text = String(v ?? "").replace(/^([\s]*[=+@-])/, "'$1");
      return '"' + text.replaceAll('"', '""') + '"';
    };
    download(name + ".csv", rows.map(r => r.map(field).join(",")).join("\r\n"), "text/csv;charset=utf-8");
  }
  const stamp = t => t == null ? "" : new Date(t).toISOString();
  $("export-list").onclick = () => csv("weft-screens", [
    ["Screen", "Live revision", "Draft author", "Edited UTC", "Scheduled UTC", "Ends UTC", "Rollout %", "Served", "Problems", "Goal", "Reached", "Candidate", "Original reached", "Original"],
    ...visible.map(s => {
      const r = s.rollout, t = r?.test;
      return [s.id, s.published, s.draft?.by, stamp(s.draft?.at), stamp(s.plan?.at), stamp(s.plan?.until),
        r?.percent, r?.served, r?.failing, t?.goal, t?.reached, t?.people, t?.oldReached, t?.oldPeople];
    })]);
  $("download").onclick = () => download(id + ".json", unsaved ?? savingText ?? data.draft?.text ?? data.text, "application/json");
  $("make-tests").onclick = async () => {
    try {
      const { text, name } = await ask("POST", `screens/${encodeURIComponent(id)}/tests`, { text: unsaved ?? savingText ?? data.draft?.text ?? data.text }), code = make("pre", { className: "code-out", textContent: text, tabIndex: 0 });
      openDialog("Tests for this screen", "Download", async () => download(name, text, "text/plain"), hint("They compare pictures in light, dark and on a tablet, tap every button, and type into the fields. Put the file in src/jvmTest/kotlin and add weft-test. Your computer runs them, not this page."), code);
    } catch (x) { notice(x.message); }
  };
  $("phone").onclick = async () => {
    try {
      await save(); const name = id, { link, until, code } = await ask("POST", `screens${at(name)}/phone`), n = code.length + 8, ns = "http://www.w3.org/2000/svg";
      const svg = document.createElementNS(ns, "svg"), path = document.createElementNS(ns, "path"); svg.setAttribute("viewBox", `0 0 ${n} ${n}`); svg.setAttribute("role", "img"); svg.setAttribute("aria-label", "Code with the link to this draft"); svg.setAttribute("shape-rendering", "crispEdges");
      path.setAttribute("d", code.flatMap((row, y) => [...row.matchAll(/1+/g)].map((m) => `M${m.index + 4} ${y + 4}h${m[0].length}v1h-${m[0].length}z`)).join("")); svg.append(path);
      const seen = make("p", { className: "seen", role: "status" }, make("i"), make("span", { textContent: "Waiting for a phone" })), here = /^(localhost|127\.)/.test(new URL(link).hostname);
      const copy = make("button", { type: "button", textContent: "Copy link", onclick: async () => { try { await navigator.clipboard.writeText(link); copy.textContent = "Copied"; } catch { copy.textContent = "Could not copy"; } setTimeout(() => copy.textContent = "Copy link", 1800); } });
      const stop = make("button", { type: "button", textContent: "End all links", title: "Nobody can open this draft with a code any more", onclick: async () => { try { await ask("DELETE", `screens${at(name)}/phone`); $("wire").close(); notice("The links to this draft have ended."); } catch (x) { $("wire-say").textContent = x.message; } } });
      openDialog("See it on your phone", "", null, make("div", { className: "scan" }, svg, make("div", {}, make("p", { textContent: "Point your phone's camera at the code. What you change here shows on the phone about a second later." }), seen,
        hint(here ? "This address only works on this computer. Your phone cannot open it until the portal has an address in your network." : "The phone has to reach this portal, for example in the same Wi-Fi."),
        hint(`Anyone with the code can see this draft, until ${new Date(until).toLocaleString([], { weekday: "long", hour: "2-digit", minute: "2-digit" })}.`), make("div", { className: "row" }, make("a", { href: link, target: "_blank", rel: "noreferrer", textContent: "Open it here" }), copy, stop))));
      (async function look() { while ($("wire").open && seen.isConnected) { const { watching } = await ask("GET", `screens${at(name)}/phone`).catch(() => ({ watching: 0 })); seen.classList.toggle("on", watching > 0); const now = watching ? `${watching} ${watching === 1 ? "phone shows" : "phones show"} this draft` : "Waiting for a phone"; if (seen.lastChild.textContent !== now) seen.lastChild.textContent = now; await new Promise((r) => setTimeout(r, 2000)); } })();
    } catch (x) { notice(x.message); }
  };
  $("share-link").onclick = async () => {
    try { await navigator.clipboard.writeText(location.href); $("share-link").lastChild.textContent = "Copied";
      setTimeout(() => $("share-link").lastChild.textContent = "Copy link", 1800);
    } catch { notice("Copy the screen URL from the address bar."); }
  };
  function events() {
    const q = $("event-filter").value.toLowerCase().trim(), kind = $("event-kind").value;
    const days = Number($("event-window").value);
    const cutoff = days ? Date.now() - days * 86400000 : 0;
    const matches = workspace.events.filter(e => e.at >= cutoff && (kind === "all" || kind === (e.note ? "notes" : /draft/i.test(e.action) ? "draft" : "other"))
      && [e.id, e.by, e.action, e.note].some(v => v?.toLowerCase().includes(q)));
    return $("event-order").value === "asc" ? matches.reverse() : matches;
  }
  function drawFeed() {
    const matches = events();
    const groups = new Map();
    for (const event of matches) {
      const date = new Date(event.at).toLocaleDateString(undefined,{weekday:"short",month:"short",day:"numeric"});
      if (!groups.has(date)) groups.set(date,[]);
      groups.get(date).push(event);
    }
    const summary = make("div",{className:"row"},
      make("span",{className:"tag live",textContent:matches.length + " events"}),
      make("span",{className:"tag rollout",textContent:new Set(matches.map(e => e.by)).size + " contributors"}),
      make("span",{className:"tag",textContent:matches.filter(e => e.note).length + (matches.filter(e => e.note).length === 1 ? " note" : " notes")}));
    $("feed").replaceChildren(card("Team activity",summary,hint(workspace.persistent ? "The latest 200 events, saved across restarts." : "The latest 200 events. Releases are saved; drafts and settings changes since the server started."),
      ...(matches.length ? [...groups].flatMap(([date,events]) => [make("h4",{textContent:date}), ...events.map(eventRow)]) : [hint("No matching events.")])));
  }
  $("event-filter").oninput = $("event-kind").onchange = $("event-order").onchange = $("event-window").onchange = drawFeed;
  $("event-export").onclick = () => csv("weft-activity", [["Time UTC", "Screen", "Person", "Action", "Note"],
    ...events().map(e => [stamp(e.at), e.id, e.by, e.action, e.note])]);

  function agenda() {
    const planned = inventory.filter(s => s.plan).sort(sorts.next);
    const active = inventory.filter(s => s.rollout).sort(sorts.issues);
    const entry = (s, tag, kind, detail, share) => make("a", { href: "#" + at(s.id), className: "release" },
      make("strong", { textContent: s.id }), make("span", { className: "tag " + kind, textContent: tag }),
      share == null ? null : make("progress", { max: 100, value: share, ariaLabel: `${percent(share)} get the new version` }), hint(detail));
    const none = (title, text) => make("div", { className: "none" }, make("b", { textContent: title }), hint(text));
    const released = inventory.filter(s => s.published != null);
    const upcoming = planned.filter(s => !s.plan.running || s.plan.until);
    const schedule = actionButton("Export calendar", () => {
      const date = t => new Date(t).toISOString().replaceAll("-","").replaceAll(":","").replace(/\.\d{3}/,"");
      const lines = ["BEGIN:VCALENDAR","VERSION:2.0","PRODID:-//Weft//Release schedule//EN"];
      for (const s of upcoming) {
        const t = s.plan.running ? s.plan.until : s.plan.at;
        lines.push("BEGIN:VEVENT","UID:" + s.id + "-" + t + "@weft","DTSTAMP:" + date(Date.now()),"DTSTART:" + date(t),
          "SUMMARY:" + (s.plan.running ? "End release " : "Release ") + s.id);
        if (!s.plan.running && s.plan.until) lines.push("DTEND:" + date(s.plan.until));
        lines.push("END:VEVENT");
      }
      download("weft-releases.ics",lines.concat("END:VCALENDAR","").join("\r\n"),"text/calendar");
    });
    schedule.disabled = !upcoming.length;
    const failing = active.filter(s => s.rollout.failing).length;
    const totals = [["Live screens", released.length, "Released to everyone"], ["Running now", active.length, "Rollouts and A/B tests"],
      ["Planned", planned.length, "At a set time"], ["With problems", failing, failing ? "Look at these first" : "Nothing reported"]];
    const recent = workspace.events.filter(e => e.kind).slice(0, 8);
    $("agenda").replaceChildren(
      make("div", { className: "stats" }, ...totals.map(([label, n, about]) => make("div", { className: "stat" }, make("span", { textContent: label }), make("strong", { textContent: n }), make("span", { textContent: about })))),
      make("div", { className: "lanes" }, make("div", {},
        card("Running now", ...(active.length ? active.map(s => entry(s, s.rollout.test ? "A/B test" : "Rollout", "rollout",
          `${percent(s.rollout.percent)} get the new version · ${s.rollout.served ? `${people(s.rollout.served)} so far` : "nobody yet"} · ${s.rollout.failing ? people(s.rollout.failing) + " with problems" : "no problems reported"}`, s.rollout.percent))
          : [none("Nothing is running", "A rollout shows a new version to some people first. Open a draft and choose Release.")])),
        card("Planned", schedule, ...(planned.length ? [...planned.map(s => entry(s, s.plan.running ? "Active" : "Scheduled", "plan",
          (s.plan.running ? "Started " : "Starts ") + when(s.plan.at) + (s.plan.until ? " · Ends " + when(s.plan.until) : "") + " · " + s.plan.by)),
          hint("Times in " + Intl.DateTimeFormat().resolvedOptions().timeZone)]
          : [none("Nothing is planned", "Open a draft of a released screen to choose when it goes live.")])),
        card("Live screens", released.length ? make("table", {}, make("thead", {}, make("tr", {}, ...["Screen", "Released", "Next"].map(textContent => make("th", { scope: "col", textContent })))),
          make("tbody", {}, ...released.map(s => make("tr", {}, make("td", {}, make("a", { href: "#" + at(s.id), textContent: s.id })), make("td", { textContent: s.published > 1e12 ? when(s.published) : "Revision " + s.published }),
            make("td", { className: "soft", textContent: s.draft ? `Draft by ${s.draft.by}` : "No changes waiting" })))))
          : none("No screen is live", "Your first release shows up here."))),
        card("Latest releases", recent.length ? make("ol", { className: "timeline" }, ...recent.map(e => make("li", {},
          make("a", { href: "#" + at(e.id), textContent: e.id }), make("div", { textContent: happened({ action: e.kind, detail: e.detail }) }), make("small", { className: "soft", textContent: `${e.by} · ${ago(e.at)}`, title: when(e.at) }))))
          : none("No releases yet", "Who released what, and when, is listed here."))));
  }

  // Move the original menu and account controls so permissions and handlers stay in sync.
  const narrow = matchMedia("(max-width: 1050px)");
  const menu = $("mobile-menu"), nav = document.querySelector("nav");
  const dockItems = ["library","analytics","agenda"].map(name => {
    const original = nav.querySelector('[data-view="' + name + '"]');
    const shortcut = original.cloneNode(true);
    shortcut.removeAttribute("data-view");
    shortcut.dataset.shortcut = name;
    shortcut.onclick = () => original.click();
    $("dock").insertBefore(shortcut,$("more"));
    return shortcut;
  });
  function updateDock() {
    const selected = nav.querySelector("button[aria-pressed=true]")?.dataset.view;
    for (const button of dockItems) button.setAttribute("aria-pressed",button.dataset.shortcut === selected);
    $("more").setAttribute("aria-pressed",!dockItems.some(b => b.dataset.shortcut === selected));
  }
  function layoutMenu() {
    menu.close();
    if (narrow.matches) {
      menu.insertBefore(nav,$("mobile-account"));
      $("mobile-account").append($("person"),$("theme"));
    } else {
      menu.after(nav);
      $("inbox").before($("theme"));
      $("inbox").after($("person"));
    }
    updateDock();
  }
  narrow.addEventListener("change",layoutMenu);
  layoutMenu();
  $("more").onclick = () => menu.showModal();
  $("close-menu").onclick = () => menu.close();
  nav.addEventListener("click",event => {
    if (!event.target.closest("button")) return;
    menu.close();
    updateDock();
    if (narrow.matches) window.scrollTo(0,0);
  });
  function releaseMode(enabled) {
    $("screen").classList.toggle("releasing",enabled);
    $("edit-mode").setAttribute("aria-pressed",!enabled);
    $("release-mode").setAttribute("aria-pressed",enabled);
  }
  $("edit-mode").onclick = () => releaseMode(false);
  $("release-mode").onclick = () => releaseMode(true);
  function choices() {
    const query = $("jump").value.toLowerCase().trim();
    const items = [...document.querySelectorAll("nav button, #collections button")].map(b => [b.textContent, () => {
      b.click(); if (id) location.hash = "#/";
    }]);
    if (user.edit && !id) items.unshift(["New screen", () => newScreen()]);
    items.push(...inventory.map(s => ["Open / " + s.id, () => { location.hash = "#" + at(s.id); }]));
    const hits = items.filter(([label]) => label.toLowerCase().includes(query)).slice(0, 40);
    $("choices").replaceChildren(...(hits.length ? hits.map(([label, run]) =>
      actionButton(label, () => { $("palette").close(); run(); })) : [hint("No matches")]));
  }
  $("commands").onclick = () => { $("jump").value = ""; choices(); $("palette").showModal(); $("jump").focus(); };
  $("jump").oninput = choices;
  $("palette").onkeydown = e => {
    const buttons = [...$("choices").children];
    if (e.key === "Enter" && e.target === $("jump")) { e.preventDefault(); buttons[0]?.click(); }
    if (["ArrowDown", "ArrowUp"].includes(e.key)) {
      e.preventDefault();
      (buttons[buttons.indexOf(e.target) + (e.key === "ArrowDown" ? 1 : -1)] ?? $("jump")).focus();
    }
  };
  addEventListener("keydown", e => {
    if (document.querySelector("dialog[open]") || ($("list").hidden && !id)) return;
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") { e.preventDefault(); if (framed) window.parent.postMessage({ weft: "find" }, location.origin); else $("commands").click(); }
    if (e.key === "/" && !id && !e.target.matches("input, textarea, select, [contenteditable]")) {
      e.preventDefault(); document.querySelector('[data-view="library"]').click(); $("query").focus();
    }
  });

  // The overview and editor share the same authenticated workspace.
  let workspace = { events: [], environments: {} }, view = "library";
  const actionButton = (textContent, onclick, className = "") => make("button", { type: "button", textContent, onclick, className });
  const card = (title, ...children) => make("article", {}, make("h3", { textContent: title }), ...children);
  const hint = textContent => make("p", { className: "soft", textContent });
  function eventRow(event) {
    return make("div", { className: "event" },
      make("b", { textContent: event.by }), " · ", event.action, " ",
      make("a", { href: "#" + at(event.id), textContent: event.id, hidden: !event.id }),
      make("small", { textContent: when(event.at) }), event.note ? make("p", { textContent: event.note }) : null);
  }
  let workspaceRequest = 0;
  async function loadWorkspace() {
    const request = ++workspaceRequest;
    const { workspace: w, guard } = await ask("GET", "workspace");
    if (request !== workspaceRequest) return;
    if (w.analyticsError && !workspace?.analyticsError) notice("Analytics storage unavailable. New reports may be rejected until the server can write again.");
    if (w.storageError && !workspace?.storageError) notice("Activity storage failed. Recent decisions may be lost on restart.");
    // Releases come from the store, in its own words.
    w.events = w.events.map(e => e.kind ? { ...e, action: happened({ action: e.kind, detail: e.detail }) + " ·" } : e);
    workspace = w; $("ai-change").hidden = !(w.aiChanges && user?.edit); wished();
    $("scope").textContent = w.name + (w.demo ? " · Demo" : "");
    agenda();
    studio.preferences();
    const env = $("environment");
    if (env.dataset.name !== w.name) {
      env.dataset.name = w.name;
      env.replaceChildren(...Object.entries(w.environments).map(([label, path]) => new Option(label, path, false, label === w.name)));
      env.hidden = !w.environments[w.name];
    }
    const access = [user.edit && "Edit", user.release && "Release"].filter(Boolean).join(" + ") || "View only";
    $("server-settings").replaceChildren(
      card("Data retention",
        hint(w.analyticsError ? "Analytics storage failed. Check disk space and file permissions." :
          w.analyticsPersistent ? "Analytics saved · Up to 20,000 events over 24 hours" : "Analytics held in memory · Resets on restart"),
        hint(w.storageError ? "Activity storage failed." : w.persistent ? "Team activity and issue decisions saved" : "Team activity and issue decisions reset on restart")),
      card("Automatic rollback", hint(guard ? `Weft rolls back when at least ${guard.minimum} people report problems and they account for ${percent(guard.rate * 100)} or more of the candidate audience.` : "Disabled on this server.")),
      card("Release notifications", hint("Slack · " + (w.slack ? "Configured" : "Off")), hint("Email · " + (w.email ? "Configured" : "Off"))),
      card("AI screen generation", hint(w.ai ? "Enabled for editors" : "No generator configured")),
      card("Your access", hint(user.name + " · " + access),
        hint("The server administrator manages access and integrations.")));
    drawFeed();
  }
  $("environment").onchange = async e => {
    const path = e.target.value;
    e.target.value = workspace.environments[workspace.name];
    try { if (unsaved !== null || saving) await save(); location.assign(path); }
    catch (error) { if (!error.shown) notice(error.message); }
  };
  for (const button of document.querySelectorAll("[data-view]")) button.onclick = () => {
    view = button.dataset.view;
    setCollection("");
    if (view === "library") drawList();
    for (const b of document.querySelectorAll("[data-view]")) {
      $(b.dataset.view).hidden = b !== button;
      b.setAttribute("aria-pressed", b === button);
    }
    describe();
    studio.navigate();
    $("list").scrollTop = 0;
    $("creation").hidden = view !== "library";
    $("heading").textContent = view === "library" ? "Screen library" : button.textContent;
    tell();
  };
  const ABOUT = { library: "Every screen your app can open, and what people see of each one.", agenda: "What is live, what is on its way, and what changed lately.",
    analytics: "What people do in your app, as it happens.", quality: "Where the app fails, on which devices, and since which build.", experiments: "Two versions of a screen, side by side.",
    config: "Values your app reads, changed without a release.", updates: "Which builds have to update, and which only should.", messages: "News for your team, and announcements inside the app.",
    activity: "Who changed what, and when.", settings: "How this dashboard behaves on this device." };
  function describe() { $("about").textContent = ABOUT[view] ?? ""; }
  describe();
  // The portal's own menu replaces this one, so it has to know which page is open. The collections move next to the screens.
  function tell(screen = null) { if (framed) window.parent.postMessage({ weft: "page", view, screen }, location.origin); }
  if (framed) {
    $("library").prepend(make("div", { id: "collections", className: "row" }, ...document.querySelectorAll("nav [data-collection]")));
    document.querySelector(".home").textContent = "← Back";
  }

  function analytics() {
    const active = inventory.filter(s => s.rollout);
    const chart = (label, count, total) => {
      const rate = total ? count * 100 / total : 0;
      return make("div", { className: "chart" }, make("div", { className: "overview" }, label,
        make("b", { textContent: total ? `${count} / ${total} · ${percent(rate)}` : "Waiting for data" })),
        make("progress", { max: 100, value: rate, title: label, ariaLabel: label }));
    };
    $("rollout-charts").replaceChildren(...(active.length ? active.map(({id, rollout: r}) => {
      const t = r.test;
      return card(id, hint(`${percent(r.percent)} rollout · ${people(r.served)} served the candidate`),
        chart("Reported problems", r.failing, r.served),
        ...(t ? [make("h4", { textContent: "Goal · " + word(t.goal) }), chart("Original", t.oldReached, t.oldPeople),
          chart("Candidate", t.reached, t.people), hint("Verdict · " + word(t.verdict))] : []),
        make("a", { textContent: "Review rollout →", href: "#" + at(id) }));
    }) : [card("No active rollouts", hint("Start a gradual release or A/B test to see live results."))]));
  }

  function createForm() {
    $("creation").replaceChildren(actionButton("Create with AI", () => {
      if (workspace.ai) ai.create();
      else if (framed) window.parent.postMessage({ weft: "ai" }, location.origin);
      else openDialog("Connect an AI provider", "Done", async () => {}, hint("Configure DashboardWorkspace.generate on the server with a trusted provider. Only your prompt is shared. Drafts are validated before saving."),
        make("pre",{className:"json-view",textContent:"generate = screenGenerator(endpoint, model, key)"}));
    }),actionButton("Import", openImport), actionButton("+ New screen", () => newScreen(), "primary"));
  }
  const templates = {
    Blank: ["New screen"],
    Welcome: ["Welcome back", "Your next adventure starts here.", "Get started"],
    Offer: ["Weekend special", "Save 20% on your next order.", "Shop now"],
    Help: ["How can we help?", "Orders and delivery", "Returns", "Contact us"],
  };
  function newScreen(source = "") {
    const name = words(source ? source.slice(0, 95) + "-copy" : "", "e.g. checkout", {
      required: true, maxLength: 100, pattern: "[A-Za-z0-9_\\-][A-Za-z0-9._\\-]*"
    });
    // The portal around this page has complete screens, with pictures. On its own, the dashboard has a few plain ones.
    let starts = null; try { starts = framed ? window.parent.weftStarts : null; } catch { /* a page of someone else */ }
    const options = starts ? [["Blank", "Blank"], ...starts.all.map(t => ["start:" + t.id, t.name])] : Object.keys(templates).map(t => [t, t]);
    if (workspace.ai) options.push(["ai", "Create with AI"]);
    const start = choose([...options, ...inventory.map(s => ["copy:" + s.id, "Copy · " + s.id])], source ? "copy:" + source : "Blank");
    const tiles = starts && !source ? make("div", { className: "starts" }, ...[{ id: "", name: "Blank", about: "An empty screen." }, ...starts.all].map(t => {
      const tile = make("button", { type: "button", title: t.about, value: t.id ? "start:" + t.id : "Blank" }, t.id ? make("img", { src: starts.picture(t.id), alt: "", loading: "lazy" }) : make("span", { className: "plain", textContent: "+" }), make("span", { textContent: t.name }));
      tile.onclick = () => { start.value = tile.value; start.onchange(); return false; }; return tile;
    })) : null;
    if (tiles) { tiles.setAttribute("role", "group"); tiles.setAttribute("aria-label", "Templates"); }
    /** The name follows the template until someone types their own. */
    let given = "";
    function follow() {
      for (const t of tiles?.children ?? []) t.setAttribute("aria-pressed", t.value === start.value);
      if (!starts || name.value !== given) return;
      const wish = start.value.startsWith("start:") ? start.value.slice(6) : ""; let free = wish;
      for (let n = 2; wish && inventory.some(s => s.id === free); n++) free = `${wish}-${n}`;
      name.value = given = free;
    }
    start.onchange = () => { if (start.value === "ai") { $("wire").close(); return ai.create(); } follow(); };
    start.onchange();
    openDialog(source ? "Duplicate screen" : "New screen", "Create draft", async () => {
      const target = name.value, template = start.value;
      if (inventory.some(s => s.id === target)) throw Error("That screen already exists.");
      let doc;
      if (template.startsWith("copy:")) {
        const original = await ask("GET", "screens" + at(template.slice(5)));
        doc = JSON.parse(original.draft?.text ?? original.text);
        if (doc.meta) delete doc.meta.replies;
      } else if (template.startsWith("start:")) {
        doc = starts.documentOf(starts.all.find(t => "start:" + t.id === template), target);
      } else {
        const children = templates[template].map((text, i, items) => {
          if (!i) return { type: "text", props: { text: template === "Blank" ? target : text, style: "headlineSmall" } };
          if (template === "Help") return { type: "listItem", props: { title: text } };
          if (i === items.length - 1) return { type: "button", props: { text }, modifier: { fillWidth: true } };
          return { type: "text", props: { text } };
        });
        doc = { root: { type: "column", props: { spacing: 16, scroll: true }, modifier: { padding: 20, fillWidth: true }, children } };
      }
      if (!$("wire").open || !name.isConnected) return;
      doc.id = target; delete doc.revision;
      await ask("PUT", "screens" + at(target) + "/draft", { text: JSON.stringify(doc, null, 2), version: 0 });
      location.hash = "#" + at(target);
    }, line("Screen name", name), ...(tiles ? [tiles] : []), line("Start from", start, "Copies use the latest draft when available. Review actions and links before release."));
  }
  $("copy-screen").onclick = async () => {
    try { await save(); newScreen(id); } catch (e) { if (!e.shown) notice(e.message); }
  };

  const previews = new Map();
  let versions = [], comparison = 0;
  function versionOptions() {
    const items = [];
    if (data.liveText) items.push(["Live", data.liveText]);
    if (data.rollout || (data.plan && !data.plan.running)) items.push(["Candidate", data.text]);
    if (unsaved !== null || savingText !== null || data.draft) items.push(["Draft", unsaved ?? savingText ?? data.draft.text]);
    const seen = new Set([data.published, data.rollout?.revision]);
    for (const h of data.history) {
      if (h.revision == null || seen.has(h.revision)) continue;
      items.push([when(h.at) + " · " + h.by + " · " + h.revision, null, h.revision]);
      seen.add(h.revision);
    }
    return items;
  }
  function showDelta(original, updated) {
    const changes = [];
    function visit(a, b, path) {
      if (a === b || changes.length >= 300) return;
      if (a && b && typeof a === "object" && typeof b === "object" && Array.isArray(a) === Array.isArray(b)) {
        for (const key of new Set([...Object.keys(a), ...Object.keys(b)]))
          visit(Object.hasOwn(a, key) ? a[key] : undefined, Object.hasOwn(b, key) ? b[key] : undefined, path + "/" + key);
        return;
      }
      const value = v => v === undefined ? "Absent" : JSON.stringify(v, null, 2);
      changes.push(make("div", { className: "delta" }, make("b", { textContent: path || "/" }),
        make("pre", { textContent: value(a) }), make("pre", { textContent: value(b) })));
    }
    visit(JSON.parse(original), JSON.parse(updated), "");
    $("deltas").replaceChildren(hint(changes.length === 300 ? "Showing the first 300 changes." :
      changes.length ? (changes.length === 1 ? "1 changed field" : changes.length + " changed fields") + " · Original on the left, updated on the right" : "No differences in the JSON."), ...changes);
  }
  async function compareVersions() {
    const request = ++comparison;
    previews.clear(); $("pair").replaceChildren(); $("deltas").replaceChildren();
    $("compare-error").textContent = "Loading versions…";
    try {
      const pair = await Promise.all(["before", "after"].map(async key => {
        const option = versions[$(key).selectedIndex];
        if (option[1] == null) option[1] = (await ask("GET", "screens" + at(id) + "/versions/" + option[2])).text;
        return option;
      }));
      if (comparison !== request) return;
      $("compare-error").textContent = "";
      if (!$("deltas").hidden) return showDelta(pair[0][1], pair[1][1]);
      $("pair").replaceChildren(...pair.map(([title, text]) => {
        const frame = make("iframe", { title, src: "builder/index.html?embed=1&compare=1" });
        previews.set(frame, text);
        return make("div", {}, make("h3", { textContent: title }), frame);
      }));
    } catch (e) { if (request === comparison) $("compare-error").textContent = e.message; }
  }
  function compareMode(diff) {
    $("deltas").hidden = !diff; $("pair").hidden = diff;
    $("diff").textContent = diff ? "Show phones" : "Show changes";
    $("diff").setAttribute("aria-pressed", diff);
    compareVersions();
  }
  $("diff").onclick = () => compareMode($("deltas").hidden);
  $("before").onchange = $("after").onchange = compareVersions;
  $("compare").onclick = () => {
    versions = versionOptions();
    for (const key of ["before", "after"]) $(key).replaceChildren(...versions.map(([label], i) => new Option(label, i)));
    $("after").selectedIndex = Math.max(1, versions.findIndex(([label]) => label === "Draft"));
    $("phones").showModal(); compareMode(false);
  };
  $("close-phones").onclick = () => $("phones").close();
  $("phones").onclose = () => {
    comparison++; versions = []; previews.clear(); $("pair").replaceChildren(); $("deltas").replaceChildren();
  };
  addEventListener("message", e => {
    if (e.origin !== location.origin || e.data?.weft !== "ready") return;
    for (const [frame, text] of previews) if (frame.contentWindow === e.source)
      e.source.postMessage({ weft: "open", text, edit: false, components: data?.components, pictures: data?.pictures }, location.origin);
  });
  // ---- Designs from Figma ----
  let design = null, fileRead = 0;
  function openImport() {
    fileRead++; design = null; $("import-text").value = ""; $("import-file").value = "";
    $("import-done").replaceChildren(); $("import-selection").replaceChildren(); $("import-say").textContent = "";
    $("import-go").disabled = true; $("import-go").hidden = false; $("import").showModal();
  }
  function readDesign(text) {
    design = null; $("import-done").replaceChildren(); $("import-selection").replaceChildren();
    $("import-go").hidden = false; $("import-go").disabled = true;
    const status = $("import-say"); status.textContent = "";
    if (!text.trim()) return;
    try {
      const d = JSON.parse(text);
      if (!["figma", "screens"].includes(d.weft) || d.version !== 1 || !Array.isArray(d.screens) || !d.screens.length || d.screens.length > 200)
        throw Error("Choose a file from the Weft plugin for Figma or from another dashboard, with 1 to 200 screens.");
      const names = new Set();
      const items = d.screens.map(frame => {
        if (!frame?.id || typeof frame.id !== "string" || frame.document?.id !== frame.id || names.has(frame.id))
          throw Error("Every screen needs a unique name matching its document.");
        names.add(frame.id);
        const existing = inventory.find(s => s.id === frame.id);
        const input = make("input",{type:"checkbox",checked:!existing?.draft});
        return { frame,input,element:make("label",{className:"frame-choice"},input,
          make("b",{textContent:frame.id}),
          make("small",{textContent:existing?.draft ? "Draft by " + existing.draft.by : existing ? "Published" : "New"}),
          make("span",{className:"soft",textContent:(frame.notes?.length ?? 0) + (frame.notes?.length === 1 ? " note" : " notes")})) };
      });
      const images = Array.isArray(d.images) ? d.images : [];
      function select() {
        const screens = items.filter(i => i.input.checked).map(i => i.frame);
        design = {weft:d.weft,version:1,screens,images};
        status.textContent = screens.length + " of " + items.length + " screens selected" + (images.length ? " · " + images.length + " images" : "");
        $("import-go").disabled = !screens.length;
      }
      for (const i of items) i.input.onchange = select;
      const toggle = checked => { items.forEach(i => i.input.checked = checked); select(); };
      $("import-selection").replaceChildren(make("div",{className:"row"},actionButton("Select all",()=>toggle(true)),actionButton("Clear",()=>toggle(false))),
        ...items.map(i=>i.element));
      select();
    } catch (e) { status.textContent = e instanceof SyntaxError ? "This cannot be read. Paste everything the Weft plugin copied." : e.message; }
  }
  async function readExport(file) {
    if (!file) return;
    const request = ++fileRead;
    readDesign(""); $("import-text").value = "";
    try {
      if (file.size > 50000000) throw Error("Choose a file smaller than 50 MB.");
      const text = await file.text();
      if (request === fileRead) readDesign(text);
    } catch(e) { if (request === fileRead) $("import-say").textContent = e.message; }
  }
  $("import-text").oninput = () => { fileRead++; $("import-file").value = ""; readDesign($("import-text").value); };
  $("import-file").onchange = () => readExport($("import-file").files[0]);
  $("import").ondragover = e => e.preventDefault();
  $("import").ondrop = e => { e.preventDefault(); readExport(e.dataTransfer.files[0]); };
  $("import-close").onclick = () => $("import").close();
  $("import-go").onclick = async () => {
    const say = $("import-say"), go = $("import-go"); go.disabled = true; say.textContent = "Importing…";
    try {
      const payload = { ...design };
      const selectedText = JSON.stringify(payload.screens.map(s => s.document));
      payload.images = payload.images.filter(image => typeof image?.key === "string" && selectedText.includes(JSON.stringify("figma:" + image.key)));
      let answer = await ask("POST", "import", payload);
      if (answer.taken) {
        const list = answer.taken.map((t) => `${t.id} (by ${t.by})`).join(", ");
        if (!await confirm("Replace these drafts?", `They have changes that are not released: ${list}.`, "Replace", true)) { say.textContent = "Nothing was imported."; go.disabled = false; return; }
        answer = await ask("POST", "import", { ...payload, replace: true });
      }
      const failed = answer.screens.filter((s) => !s.saved).map((s) => s.id);
      say.textContent = failed.length ? `Someone else was saving these just now, so they were not imported: ${failed.join(", ")}. Try again.` : "Imported as drafts. What is left to do:";
      if (!failed.length && answer.screens.every((s) => !s.notes.length)) say.textContent = "Imported as drafts.";
      $("import-done").replaceChildren(...answer.screens.filter((s) => s.saved).map((s) => make("li", {}, make("a", { href: "#" + at(s.id), textContent: s.id, onclick: () => $("import").close() }), s.notes.length ? make("ul", {}, ...s.notes.map((n) => make("li", { textContent: n }))) : null)));
      go.hidden = !failed.length; go.disabled = false; showList().catch(() => {});
    } catch (e) { say.textContent = e.message; go.disabled = false; }
  };
  function know(next) { const more = next.release !== user.release; user = next; preferences(); if (more) studio.permissions(); $("person").textContent = user.name + (user.release ? "" : user.edit ? " (can edit)" : user.approve ? " (can approve)" : " (can look)"); }

  // ---- The panel beside a screen ----
  const SHAPE = { phone: "M7 3h10v18H7z M11 18h2", compare: "M4 4h6v16H4z M14 4h6v16h-6z", copy: "M9 9h11v11H9z M5 15H4V4h11v1", save: "M12 4v11 M8 11l4 4 4-4 M4 20h16", link: "M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1 M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1",
    live: "M5 12l5 5L20 7", rise: "M4 20v-5 M10 20V9 M16 20V4", test: "M8 3h8 M10 3v7L4 20q0 1 2 1h12q2 0 2-1l-6-10V3 M8 14h8", clock: "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z M12 7v5l3 2", off: "M5 5l14 14 M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z", draft: "M4 16 16 4q2-2 4 0t0 4L8 20l-5 1z", back: "M9 14 4 9l5-5 M4 9h10a6 6 0 0 1 0 12h-3", people: "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z M2 21q0-7 7-7t7 7 M17 4a4 4 0 0 1 0 7 M18 14q4 1 4 7", go: "M9 5l7 7-7 7", warn: "M12 3 2 21h20z M12 10v4 M12 17v.5", tuck: "M4 4h16v16H4z M15 4v16 M8 9l3 3-3 3", open: "M4 4h16v16H4z M15 4v16 M11 9l-3 3 3 3" };
  for (const [name, shape] of [["compare", "compare"], ["copy-screen", "copy"], ["download", "save"], ["make-tests", "live"], ["ai-change", "draft"], ["share-link", "link"], ["phone", "phone"]]) $(name).replaceChildren(icon(SHAPE[shape]), make("span", { textContent: $(name).textContent }));
  const tabs = [...$("panel-tabs").children];
  function tab(name, focus) {
    for (const t of tabs) { const on = t.id === "tab-" + name; t.setAttribute("aria-selected", on); t.tabIndex = on ? 0 : -1; $(t.getAttribute("aria-controls")).hidden = !on; if (on && focus) t.focus(); }
    $("panel-tabs").dataset.at = name; document.querySelector("aside").scrollTop = 0;
  }
  for (const t of tabs) t.onclick = () => tab(t.id.slice(4));
  $("panel-tabs").onkeydown = (e) => { const n = tabs.indexOf(document.activeElement), next = { ArrowRight: (n + 1) % 3, ArrowLeft: (n + 2) % 3, Home: 0, End: 2 }[e.key]; if (n < 0 || next === undefined) return; e.preventDefault(); tab(tabs[next].id.slice(4), true); };
  function mark(name, count, title) { const t = $("tab-" + name); if (count) { t.dataset.count = count; t.title = title; } else { delete t.dataset.count; t.title = ""; } }
  function tuck() { const on = !!prefs.tucked, b = $("tuck"), say = on ? "Show the panel" : "Hide the panel"; $("screen").classList.toggle("tucked", on); b.setAttribute("aria-expanded", !on); b.setAttribute("aria-label", say); b.title = say; b.replaceChildren(icon(on ? SHAPE.open : SHAPE.tuck)); }
  $("tuck").onclick = () => { prefs.tucked = !prefs.tucked; remember(); tuck(); };

  /** A bar that moves on from where it was, also when everything around it is drawn again. */
  const widths = new Map();
  function grow(key, share, className = "") {
    const fill = make("i"), track = make("div", { className: "track " + className }, fill); fill.style.width = `${widths.get(key) ?? 0}%`; widths.set(key, share);
    requestAnimationFrame(() => requestAnimationFrame(() => { fill.style.width = `${share}%`; })); return track;
  }
  const option = (label, shape, about, onclick, className = "") => make("button", { type: "button", className: "option " + className, onclick }, icon(SHAPE[shape]), make("span", {}, make("b", { textContent: label }), make("span", { className: "soft", textContent: about })), icon(SHAPE.go));
  const callout = (tone, shape, ...content) => make("p", { className: "callout " + tone }, icon(SHAPE[shape]), make("span", {}, ...content));

  let stood = "";
  /** What people get right now, in one line at the top. */
  function standing(changed) {
    const r = data.rollout, p = data.plan, to = r && (r.audience ? "some people" : "users");
    const [tone, shape, title, about] = data.offline ? ["off", "off", "Offline", "Nobody gets this screen"]
      : r?.test ? ["rollout", "test", "A/B test running", `${percent(r.percent)} of ${to} see the new version`]
      : r ? ["rollout", "rise", "Rolling out", `${percent(r.percent)} of ${to} see the new version`]
      : p?.running ? ["plan", "clock", "Planned version showing", `Until ${when(p.until)}`]
      : p ? ["plan", "clock", "Release planned", `From ${when(p.at)}`]
      : data.published != null ? ["live", "live", "Live", "Everyone gets this version"] : ["off", "draft", "Not released yet", "Nobody sees this screen"];
    mark("release", changed && "•", "There is a draft");
    const now = JSON.stringify([id, tone, title, about]); if (now === stood) return; stood = now;
    $("standing").replaceChildren(make("span", { className: "state " + tone }, icon(SHAPE[shape])), make("div", {}, make("b", { textContent: title }), make("span", { className: "soft", textContent: about })));
  }

  // ---- One screen ----
  async function showScreen(name) {
    const mine = ++round; const [all, next, parts] = await Promise.all([ask("GET", "screens"), ask("GET", "screens" + at(name)), ask("GET", "shared")]); if (mine !== round) return; library = parts;
    know(all.user); inventory = all.screens; routes = all.screens.map((s) => s.id); id = name; data = next; looked = null; checked = null; found = null; tongues = null; $("note").value = ""; $("changes").hidden = $("checks").hidden = $("connect").hidden = $("languages").hidden = true; draft = next.draft?.version ?? 0; unsaved = null;
    prefs.recent = [name, ...prefs.recent.filter(v => v !== name)].slice(0, 20); remember();
    widths.clear(); tab("release"); mark("content", 0); $("screen").hidden = false; $("saved").textContent = ""; side();
    loadWorkspace().catch(e => notice(e.message));
    // A new page each time, so no undo step can bring back another screen.
    $("builder").src = "builder/index.html?embed=" + mine;
  }
  function hand(text) { toBuilder({ weft: "open", text, edit: user.edit, components: data.components, pictures: data.pictures, uploads: data.uploads, shared: library.parts }); }

  // ---- Components that many screens use ----
  let library = { parts: [], ready: [], mixed: [] };
  const many = (n) => `${n} other ${n === 1 ? "screen" : "screens"}`;
  /** Someone wants to make the selected part shared, or to save the one that is open in the builder. */
  function share({ id: known, clip, texts, name }) {
    const on = id, old = library.parts.find((p) => p.id === known), title = words(name, "Header", { maxLength: 60, required: true });
    const short = (v) => { const s = typeof v === "string" ? v : JSON.stringify(v); return s.length > 48 ? s.slice(0, 47) + "…" : s; };
    const row = (label, value, checked) => { const t = tick("", checked); t.row.append(make("span", { className: "may" }, make("b", { textContent: label }), make("span", { className: "soft", textContent: short(value) }))); return t; };
    const keep = (old?.fields ?? []).map((f) => ({ ...row(f.label, f.default, true), name: f.name })), fresh = texts.map((t) => ({ ...row(t.label, t.value, false), t }));
    const choices = keep.length + fresh.length ? make("fieldset", { className: "may-differ" }, make("legend", { textContent: "Can differ on each screen" }), ...keep.map((k) => k.row), ...fresh.map((k) => k.row)) : null;
    const others = old ? old.screens.filter((s) => s !== on).length : 0;
    const about = make("p", { className: "soft", textContent: old ? (others ? `${many(others)} will get a new draft. Apps change once you release them.` : "No other screen uses it yet.") : "Use it on as many screens as you like. When you change it, it changes on all of them." });
    openDialog(old ? `Save ${old.name} everywhere` : "Make a shared component", old ? "Save everywhere" : "Share", async () => {
      const wish = title.value.trim(), slug = wish.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]+/g, "-").replace(/^[^a-z]+|-+$/g, "").slice(0, 50) || "part", taken = new Set(library.parts.map((p) => p.id));
      let to = known ?? slug; for (let i = 2; !known && taken.has(to); i++) to = `${slug}-${i}`;
      const next = await ask("PUT", "shared/" + encodeURIComponent(to), { version: old?.version ?? 0, name: old?.name ?? wish, clip, except: on, keep: keep.filter((k) => k.box.checked).map((k) => k.name), texts: fresh.filter((k) => k.box.checked).map(({ t }) => ({ at: t.at, prop: t.prop, label: t.label })) });
      library = next; if (on !== id) return; toBuilder({ weft: "library", parts: next.parts, ...(old ? { close: true } : { replace: to }) });
      const said = [next.changed.length ? `${many(next.changed.length)} ${next.changed.length === 1 ? "has" : "have"} a new draft: ${next.changed.join(", ")}.` : "", next.missed.length ? `Not updated, because of a broken draft or someone else's change: ${next.missed.join(", ")}.` : ""].filter(Boolean).join(" ");
      if (said) (next.missed.length ? notice : good)(said, user.release && next.ready.length ? [`Release ${next.ready.length === 1 ? "it" : next.ready.length + " screens"}`, () => releaseShared(next.ready)] : null, ["Close", () => notice()]);
    }, about, old ? null : line("Name", title), choices);
  }
  async function releaseShared(ready) {
    if (!await confirm("Release to everyone?", `These screens get the new component: ${ready.map((r) => r.id).join(", ")}.`, "Release")) return;
    try { const { released, left, ...next } = await ask("POST", "shared-release", { screens: ready }); library = { ...library, ...next }; (left.length ? notice : good)([released.length && `Released: ${released.join(", ")}.`, ...left.map((l) => `${l.id}: ${l.why}`)].filter(Boolean).join(" "), ["OK", () => notice()]); } catch (e) { notice(e.message, ["Close", () => notice()]); }
  }
  $("ai-change").onclick = () => ai.change();
  function toBuilder(message) { $("builder").contentWindow.postMessage(message, location.origin); }
  addEventListener("message", (e) => {
    if (e.origin !== location.origin || e.source !== $("builder").contentWindow || !id) return;
    if (e.data?.weft === "ready") hand(data.draft?.text ?? data.text);
    if (e.data?.weft === "share" && user.edit) return share(e.data);
    if (e.data?.weft === "changed" && user.edit) { unsaved = e.data.text; $("saved").textContent = "Saving…"; clearTimeout(timer); timer = setTimeout(() => save().catch(() => {}), 800); side(); }
  });

  /** Saves what is on the page. One request at a time, since each has to name the version before it. */
  async function save() {
    clearTimeout(timer);
    while (saving) await saving.catch(() => {});
    if (unsaved === null) return;
    const text = unsaved, name = id; unsaved = null;
    savingText = text;
    saving = ask("PUT", "screens" + at(name) + "/draft", { text, version: draft });
    try {
      const { version } = await saving; if (name !== id) return;
      draft = version; const old = data.draft; data.draft = { text, by: user.name, at: Date.now(), version, authors: [...new Set([...(old?.authors ?? []), user.name])], review: old?.review === "approved" ? "changed" : old?.review, reviewer: old?.reviewer };
      if (unsaved === null) $("saved").textContent = "Draft saved";
      side();
    } catch (e) {
      if (name === id) {
        e.shown = true; unsaved ??= text; $("saved").textContent = "Not saved"; side();
        if (e.status === 409) conflict(); else notice(e.message, ["Try again", () => { notice(); save().catch(() => {}); }]);
      }
      throw e;
    } finally { saving = null; savingText = null; }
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
    if (["release", "plan", "draft"].includes(path)) draft = 0; // the draft is gone; if someone saved a new one meanwhile, the next look says so
    await refresh(true); $("saved").textContent = message;
  }
  const run = (work) => async (e) => { const b = e?.currentTarget; if (b) b.disabled = true; notice(); try { await work(); } catch (x) { if (!x.shown) notice(x.message, x.status === 409 && reload); } finally { if (b) b.disabled = false; } };

  // ---- Connecting buttons, lists and fields ----
  // The server reads and changes the text; the builder shows the result, so undo and saving work as for any other change.
  let look = 0, looked = null, routes = [];
  const text = () => unsaved ?? data?.draft?.text ?? data?.text;
  const wire = (from, step) => ask("POST", "wiring", { text: from, step });
  function lookAgain() { clearTimeout(look); look = setTimeout(() => { connections(); check(); }, 400); }
  async function connections() {
    const now = text(), name = id; if (!name || !user.edit || !now) { $("connect").hidden = $("languages").hidden = true; looked = null; return; }
    if (now === looked) return;
    let parts, words; try { [parts, words] = await Promise.all([wire(now), speak(now)]); } catch { return; } // half-typed JSON; the builder already says what is wrong
    if (name !== id || now !== text()) return;
    looked = now; tongues = words; drawConnections(parts, now); drawLanguages(words, now);
  }
  /** Draws a list on the right again, and gives the button that had the focus it back. */
  function redraw(box, ...content) {
    const key = box.contains(document.activeElement) ? document.activeElement.dataset.key : null;
    box.replaceChildren(...content); box.hidden = false;
    if (key) [...box.querySelectorAll("button")].find((b) => b.dataset.key === key)?.focus({ preventScroll: true });
  }
  const button = (label, on, title, key) => { const b = make("button", { type: "button", className: "link", textContent: label, title, onclick: on }); b.dataset.key = key; b.setAttribute("aria-label", title); return b; };
  function drawConnections(parts, now) {
    const row = (place, name, state, open, label, done) => make("li", {}, make("span", {}, place ? button(name, () => toBuilder({ weft: "select", place }), `Show ${name} on the screen`, "show " + place) : name, make("span", { className: done ? "soft" : "bad", textContent: state })), button(label, open, `${label} ${name}`, "open " + place));
    const does = (b) => ({ nothing: "does nothing yet", back: "goes back", open: `opens ${b.route}`, send: `sends to ${b.url}`, custom: "has its own actions" })[b.does];
    const rules = (f) => [f.required && "required", f.format && ({ email: "an email", url: "a link", number: "a number" })[f.format], f.min && `at least ${f.min} characters`, f.more > 0 && `${f.more} more`].filter(Boolean).join(", ") || "not checked";
    const group = (title, rows) => rows.length ? [make("h3", { textContent: title }), make("ul", {}, ...rows)] : [];
    // Without an example the preview has nothing to show. A release takes examples out, so there has to be a way to give one again.
    const from = (one) => (parts.connected ?? []).filter((c) => c.url.includes("{id}") === one).map((c) => make("li", {}, make("span", {}, c.source, make("span", { className: "soft", textContent: `from ${c.url}` })), button("Example", () => openExample(c, now), `Example answer for ${c.source}`, "example " + c.source)));
    const all = [
      ...group("Buttons", parts.buttons?.map((b) => row(b.at, b.text, does(b), () => openButton(b, now), b.does === "nothing" ? "Connect" : "Change", b.does !== "nothing")) ?? []),
      ...group("Lists", [...parts.lists?.map((l) => row(`${l.at}/${l.from}`, l.text || "Items", `${l.count} drawn by hand`, () => openList(l, now), "Connect", true)) ?? [], ...from(false)]),
      ...group("Checks", parts.fields?.map((f) => row(f.at, f.label, rules(f), () => openField(f, now), f.suggested ? "Add" : "Change", !f.suggested)) ?? []),
      ...group("One item", [...parts.item ? [row(null, "What this screen shows", "drawn by hand", () => openItem(parts.item, now), "Connect", true)] : [], ...from(true)]),
    ];
    redraw($("connect"), make("h2", { textContent: "Connect" }), ...(all.length ? all : [make("p", { className: "soft", textContent: "Nothing to connect. Add a button, a field, or a few cards that look alike." })]));
  }

  /** [read] turns what was filled in into a step. The dialog stays open, with the reason, until the step works. */
  const openWire = (title, now, read, ...fields) => openForm(title, "Connect", now, async () => (await wire(now, read())).text, ...fields);
  /** [work] returns the changed screen for the builder. */
  const openForm = (title, yes, now, work, ...fields) => openDialog(title, yes, async () => {
    const next = await work();
    if (now !== text()) throw new Error("The screen changed in the meantime. Close this and try again.");
    toBuilder({ weft: "replace", text: next });
  }, ...fields);
  function openDialog(title, yes, work, ...fields) {
    $("wire-title").textContent = title; $("wire-go").textContent = yes; $("wire-go").hidden = !yes; $("wire-close").textContent = yes ? "Cancel" : "Close"; $("wire-fields").replaceChildren(...fields.filter(Boolean)); $("wire-say").textContent = "";
    $("wire-form").onsubmit = async (e) => {
      e.preventDefault(); if (!yes) return; const go = $("wire-form").querySelector(".primary"); go.disabled = true; $("wire-say").textContent = "";
      try {
        await work(); $("wire").close();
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

  // ---- Languages ----
  const LANGUAGES = "ar bg bn ca cs da de el en es et fa fi fr he hi hr hu id it ja ko lt lv ms nl no pa pl pt pt-BR ro ru sk sl sr sv sw ta te th tr uk ur vi zh zh-TW".split(" ");
  let tongues = null;
  const speak = (from, step) => ask("POST", "languages", { text: from, step });
  const language = (code) => { try { return new Intl.DisplayNames(["en"], { type: "language" }).of(code) ?? code; } catch { return code; } };
  const texts = (n) => n === 1 ? "1 text" : `${n} texts`;
  const inPreview = (code) => toBuilder({ weft: "locale", locale: code });
  function drawLanguages(words, now) {
    const title = make("h2", { textContent: "Languages" });
    if (!words.base) return redraw($("languages"), title, make("p", { className: "soft", textContent: words.loose.length ? `Everyone sees the same ${texts(words.loose.length)}.` : "This screen has no text yet." }),
      words.loose.length ? button("Translate this screen", () => openLanguage("Translate this screen", "The texts are now in", "start", "en", now, []), "Translate this screen", "start") : "");
    const rows = words.languages.map((l) => make("li", {}, make("span", {}, button(language(l.code), () => inPreview(l.code), `Show the screen in ${language(l.code)}`, "show " + l.code), make("span", { className: l.missing ? "bad" : "soft", textContent: l.code === words.base ? texts(words.texts.length) : l.missing ? `${l.missing} missing` : "complete" })),
      button("Edit", () => openTexts(l.code, words, now), `Edit ${language(l.code)}`, "edit " + l.code)));
    redraw($("languages"), title, make("ul", {}, ...rows),
      words.loose.length ? make("p", { className: "bad" }, `${texts(words.loose.length)} on the screen can’t be translated yet. `, button("Add to the list", run(async () => toBuilder({ weft: "replace", text: (await speak(now, { do: "start" })).text })), "Add new texts to the list", "loose")) : "",
      button("Add a language", () => openLanguage("Add a language", "Language", "add", "", now, words.languages.map((l) => l.code)), "Add a language", "add"));
  }
  function openLanguage(title, label, step, value, now, taken) {
    const names = LANGUAGES.filter((c) => !taken.includes(c)).map((c) => [c, language(c)]).sort((a, b) => a[1].localeCompare(b[1]));
    const pick = choose([...names, ["", "Another one"]], value || names[0][0]), code = words("", "Such as es-MX", { maxLength: 35 }), other = line("Its code", code); const show = () => { other.hidden = pick.value !== ""; }; pick.onchange = show; show();
    openForm(title, step === "add" ? "Add" : "Continue", now, async () => { const chosen = pick.value || code.value; const next = (await speak(now, { do: step, language: chosen })).text; inPreview(chosen); return next; }, line(label, pick), other,
      make("p", { className: "soft", textContent: step === "add" ? "Until a text is translated, people see it in the first language." : "Texts move from the screen into a list with one column per language. The screen looks the same." }));
  }
  function openTexts(code, words, now) {
    const base = code === words.base, value = (t) => t.in[code] ?? "", rows = [...words.texts].sort((a, b) => !!value(a) - !!value(b));
    const said = make("p", { className: "soft" }); said.setAttribute("role", "status");
    const suggest = make("button", { type: "button", textContent: "Suggest translations", onclick: async () => {
      suggest.disabled = true; said.textContent = "Translating…";
      try {
        const { texts: found, left } = await ask("POST", "translate", { text: now, language: code }); let n = 0;
        for (const f of fields) if (found[f.t.key] && !f.box.value) { f.box.value = found[f.t.key]; f.box.classList.add("guess"); n++; }
        said.textContent = `${texts(n)} filled in and marked. Read them before you save: a machine wrote them.${left ? ` ${texts(left)} could not be translated.` : ""}`;
      } catch (e) { said.textContent = e.message; } finally { suggest.disabled = false; }
    } });
    const fields = rows.map((t) => { const box = make("textarea", { rows: 1 + Math.floor((t.in[words.base] ?? "").length / 45), value: value(t), dir: "auto", lang: code, placeholder: base ? "" : "Not translated" }); return { t, box, row: make("label", { className: "words" }, make("span", { textContent: base ? t.key : t.in[words.base] ?? t.key, title: t.key }), box) }; });
    openForm(base ? `Texts in ${language(code)}` : `Translate into ${language(code)}`, "Save", now, async () => { const changed = fields.filter((f) => f.box.value !== value(f.t)).map((f) => [f.t.key, f.box.value]); const next = (await speak(now, { do: "write", language: code, texts: Object.fromEntries(changed) })).text; inPreview(code); return next; },
      ...(words.texts.some((t) => /\{\w+\}/.test(t.in[words.base] ?? "")) ? [make("p", { className: "soft", textContent: "Keep names in {braces} as they are. The app puts a value there." })] : []), ...(!base && data.suggests && rows.some((t) => !value(t)) ? [suggest, said] : []), ...fields.map((f) => f.row),
      ...(base ? [] : [make("p", {}, make("button", { type: "button", className: "link", textContent: `Remove ${language(code)}`, onclick: run(async () => { if (!await confirm(`Remove ${language(code)}?`, "Its texts are removed from this draft. You can undo this in the builder.", "Remove", true)) return; const next = (await speak(now, { do: "remove", language: code })).text; $("wire").close(); inPreview(words.base); toBuilder({ weft: "replace", text: next }); }) }))]));
  }
  // ---- Checks, and what is different ----
  let checked = null, found = null;
  async function check() {
    const now = text(), name = id, key = JSON.stringify([now, data?.version]); if (!name || !now || key === checked) return;
    let next; try { next = await ask("POST", `screens${at(name)}/check`, { text: now }); } catch (e) {
      // Half-typed JSON, or broken for good. Someone who is still typing just goes on.
      if (e.status !== 422 || name !== id || now !== text() || !user.edit) return;
      checked = null; found = { count: 1 }; $("changes").hidden = true; mark("content", 1, "");
      return redraw($("checks"), make("h2", { textContent: "Checks" }), callout("bad", "warn", make("b", { textContent: "This screen does not work" }), " " + e.message), make("div", { className: "row" }, button("Repair it", () => ai.repair(), "Repair this screen", "repair")));
    }
    if (name !== id || now !== text()) return;
    checked = key; found = next;
    // Languages already counts the texts that are missing.
    const list = next.findings.filter((f) => f.rule !== "missing-translation"), spot = (label, place, n) => place ? button(label, () => toBuilder({ weft: "select", place }), `Show on the screen: ${label}`, `at ${n} ${place}`) : label;
    found.count = list.length; mark("content", list.length, warnings().trim());
    redraw($("checks"), make("h2", { textContent: "Checks" }), list.length ? make("ul", {}, ...list.map((f, n) => make("li", { className: f.error ? "found error" : "found" }, icon(SHAPE.warn), make("span", { className: f.error ? "bad" : "" }, f.error ? "Has to be fixed: " : "", spot(f.message, f.at, n))))) : callout("good", "live", make("b", { textContent: "Nothing found" }), " Contrast, labels, sizes and expressions were checked."),
      make("div", { className: "row ai-tools" }, button("Accessibility", () => ai.accessibility(), "Find what makes this screen hard to use", "accessibility"), list.some((f) => f.error) && user.edit ? button("Repair errors", () => ai.repair(), "Repair the errors on this screen", "repair") : ""));
    const open = $("changes").querySelector("details")?.open ?? true, changes = next.changes ?? [];
    if (changes.length && (data.draft || unsaved !== null)) redraw($("changes"), make("details", { open }, make("summary", {}, make("h2", { textContent: `What changes (${changes.length})` })), make("ul", {}, ...changes.map((c, n) => make("li", {}, make("span", {}, spot(c.text, c.at, n))))))); else $("changes").hidden = true;
  }
  const warnings = () => found?.count && checked === JSON.stringify([text(), data.version]) ? ` ${found.count === 1 ? "1 check needs" : `${found.count} checks need`} a look.` : "";

  // ---- Review ----
  const KINDS = { comment: "", ask: "asked for a review", approve: "approved this", changes: "asked for changes" };
  const worked = () => unsaved !== null || (data.draft?.authors ?? []).includes(user.name);
  const approved = () => unsaved === null && data.draft?.review === "approved";
  let reviewed = "";
  function review() {
    const d = data.draft; $("review").hidden = !d; if (!d) { reviewed = ""; return; }
    const now = JSON.stringify([id, user, unsaved !== null, d.review, d.reviewer, d.authors, data.notes?.map((n) => [n, ago(n.at)])]); if (now === reviewed) return; reviewed = now;
    const state = unsaved !== null && d.review === "approved" ? "changed" : d.review;
    $("review-state").className = state === "approved" ? "good" : state === "changes" ? "bad" : "soft";
    $("review-state").textContent = { approved: `Approved by ${d.reviewer}.`, asked: `${d.reviewer} asked for a review.`, changes: `${d.reviewer} asked for changes.`, changed: "It changed after it was approved, so it needs another look." }[state] ?? (data.needsApproval ? "Someone who did not work on this draft has to approve it before a release." : "Nobody has reviewed this draft yet.");
    $("notes").replaceChildren(...(data.notes ?? []).map((n) => make("li", {}, make("div", { className: "soft", textContent: `${n.by} ${KINDS[n.kind]}${KINDS[n.kind] ? ", " : "· "}${ago(n.at)}` }), n.text)));
    const act = (label, kind, message, className = "", off) => { const b = make("button", { type: "button", className, textContent: label, disabled: !!off, title: off || "", onclick: run(async () => {
      const seen = draft; await save(); // what they looked at, plus their own changes
      await ask("POST", `screens${at(id)}/notes`, { kind, text: $("note").value, draft: kind === "approve" ? seen : draft }); $("note").value = ""; await refresh(true); $("saved").textContent = message;
    }) }); return b; };
    $("note").hidden = !(user.edit || user.approve);
    $("review-acts").replaceChildren(...[(user.edit || user.approve) && act("Comment", "comment", "Comment added"), user.edit && state !== "asked" && state !== "approved" && act("Ask for a review", "ask", "Asked for a review"),
      user.approve && act("Ask for changes", "changes", "Asked for changes"), user.approve && state !== "approved" && act("Approve", "approve", "Approved", "primary", worked() && "You worked on this draft, so someone else has to approve it.")].filter(Boolean));
  }

  /** For the question before a release. */
  function untranslated() {
    const gaps = looked === text() ? tongues?.languages.filter((l) => l.missing && l.code !== tongues.base) ?? [] : [];
    return gaps.length ? ` Not everything is translated: ${gaps.map((l) => `${texts(l.missing)} in ${language(l.code)}`).join(", ")}. People see those in ${language(tongues.base)}.` : "";
  }

  // ---- Later, or as a test ----
  /** Everyone, or people who fit every rule. [read] gives null for everyone. */
  function audiencePicker(always) {
    if (!data.facts.length) return { read: () => null, rows: [] };
    const rules = make("div"), box = make("fieldset", {}, make("legend", { textContent: "Only people whose" }), rules, make("button", { type: "button", className: "link", textContent: "Add a rule", onclick: () => add() })), who = choose([["all", "Everyone"], ["some", "Only some people"]], always ? "some" : "all"), list = [];
    function add() {
      const fact = choose(data.facts.map((f) => [f.name, word(f.name)])), compare = choose(Object.entries(COMPARE)), value = words("", "", { required: true }), names = make("datalist", { id: `fact-${Math.random().toString(36).slice(2)}` }), rule = { fact, compare, value };
      fact.setAttribute("aria-label", "What"); compare.setAttribute("aria-label", "Compare"); value.setAttribute("aria-label", "Value"); value.setAttribute("list", names.id);
      const show = () => { const known = data.facts.find((f) => f.name === fact.value).values, number = compare.value === "atLeast" || compare.value === "below"; names.replaceChildren(...known.map((v) => new Option(v))); value.placeholder = number ? "Such as 2.4" : known.length ? known.slice(0, 2).join(", ") : "One or more, with commas"; };
      const row = make("div", { className: "rule" }, fact, compare, value, button("Remove", () => { list.splice(list.indexOf(rule), 1); row.remove(); if (!list.length) add(); }, "Remove this rule", "remove"), names);
      fact.onchange = compare.onchange = show; show(); list.push(rule); rules.append(row);
    }
    // Hidden fields that are required would keep the form from being sent.
    const show = () => { box.hidden = who.value !== "some"; box.disabled = box.hidden; }; add(); who.onchange = show; show();
    const read = () => who.value !== "some" ? null : { rules: list.map((r) => ({ fact: r.fact.value, compare: r.compare.value, values: r.value.value.split(",").map((v) => v.trim()).filter(Boolean) })) };
    return { read, rows: [...(always ? [] : [line("Who gets it", who)]), box, make("p", { className: "soft", textContent: "All rules have to fit. Someone about whom the server does not know this keeps the version from before." })] };
  }
  function openSome() {
    const share = make("input", { type: "number", min: 0.01, max: 100, step: "any", value: 100, required: true }), who = audiencePicker(true), version = data.version;
    openDialog("Release to some people", "Release", async () => { await save(); await change("release", { percent: Number(share.value), audience: who.read(), draft, version }, "Released"); }, ...who.rows, line("Percentage of them", share, "You can change this later, and take the version back at any time."), ...before());
  }
  const before = () => { const say = (untranslated() + warnings()).trim(); return say ? [make("p", { className: "soft", textContent: say })] : []; };
  function openPlan() {
    const who = audiencePicker();
    const local = (time) => { const d = new Date(time); return new Date(time - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16); };
    const hour = Math.ceil(Date.now() / 3600000) * 3600000 + 3600000, from = make("input", { type: "datetime-local", value: local(hour), required: true }), to = make("input", { type: "datetime-local" }), version = data.version;
    openDialog("Release at a set time", "Plan", async () => { await save(); await change("plan", { at: new Date(from.value).getTime(), until: to.value ? new Date(to.value).getTime() : null, audience: who.read(), draft, version }, "Planned"); },
      make("p", { className: "soft", textContent: `People get the draft at that time, also in apps that are open. Times are yours: ${Intl.DateTimeFormat().resolvedOptions().timeZone}.${untranslated()}${warnings()}` }),
      ...(data.plan ? [make("p", { className: "bad", textContent: `This replaces the version that is planned for ${when(data.plan.at)}.` })] : []), line("Start", from), line("End (optional)", to, "The version from before returns then."), ...who.rows);
  }
  function openTest() {
    const goal = choose(data.goals.map((g) => [g, word(g)])), share = make("input", { type: "number", min: 1, max: 99, value: 50, required: true }), version = data.version, who = audiencePicker();
    openDialog("Compare the draft with the version from before", "Start the test", async () => { await save(); await change("release", { percent: Number(share.value), goal: goal.value, audience: who.read(), draft, version }, "The test has started"); },
      line("What should more people do?", goal, "Your server counts who does this."), line("Percentage of users with the draft", share, "It stays the same during the test. Half and half gives an answer soonest."),
      ...who.rows, ...before());
  }
  const VERDICTS = { TooEarly: "Too early to say. It takes 100 people with each version, and 20 who did it.", NoClearDifference: "No clear difference so far.", Better: "The new version does better. This is unlikely to be luck.", Worse: "The new version does worse. This is unlikely to be luck." };
  function results(t) {
    const rate = (n, of) => of ? 100 * n / of : 0, both = [["New version", t.reached, t.people, ""], ["Version before", t.oldReached, t.oldPeople, "old"]], most = Math.max(...both.map(([, n, of]) => rate(n, of))) || 1;
    // The longer bar is full, so a small difference between two low shares can still be seen.
    return [make("ul", { className: "versus" }, ...both.map(([name, n, of, old]) => make("li", {}, make("span", { textContent: name }), make("strong", { textContent: of ? percent(Math.round(10 * rate(n, of)) / 10) : "–" }), grow("test" + old, 100 * rate(n, of) / most, old), make("span", { className: "soft", textContent: `${n} of ${people(of)} · ${word(t.goal)}` })))),
      callout({ Better: "good", Worse: "bad" }[t.verdict] ?? "", { Better: "live", Worse: "warn" }[t.verdict] ?? "clock", VERDICTS[t.verdict])];
  }

  let wanted = null; // a percentage someone typed and has not used yet
  function shareField(value) {
    const input = make("input", { type: "number", min: 0, max: 100, step: "any", value: wanted ?? value }), show = () => { for (const b of quick) b.setAttribute("aria-pressed", Number(input.value) === Number(b.dataset.share)); }; input.setAttribute("aria-label", "Percentage of users"); input.id = "share";
    const quick = [5, 25, 50].map((n) => { const b = make("button", { type: "button", textContent: `${n}%`, onclick: () => { input.value = wanted = n; show(); } }); b.dataset.share = n; return b; });
    input.oninput = () => { wanted = input.value; show(); }; show();
    return { input, row: make("div", { className: "share" }, make("label", {}, input, "% of users"), make("div", { className: "quick", role: "group", ariaLabel: "Common percentages" }, ...quick)) };
  }
  function read(input) { if (input.value === "" || !input.checkValidity()) { input.reportValidity(); return null; } return Number(input.value); }

  function planned(p) {
    const act = (label, path, title, body, danger) => make("button", { type: "button", className: danger ? "danger" : "", textContent: label, onclick: run(async () => { const version = data.version; if (await confirm(title, body, label, danger)) await change("plan/" + path, { version }, "Done"); }) });
    return [make("h2", { textContent: p.running ? "Planned version" : "Next release" }), make("p", { textContent: p.running ? `Until ${when(p.until)}. Then the version from before returns.` : `From ${when(p.at)}${p.until ? `, until ${when(p.until)}. Then the version from before returns.` : "."}` }), p.audience ? make("p", { textContent: `Only for ${those(p.audience)}.` }) : "", make("p", { className: "soft", textContent: `Planned by ${p.by}.` }),
      ...(user.release ? [make("div", { className: "row" }, ...(p.running ? [act("End now", "end", "End it now?", "Everyone gets the version from before again.", true), act("Keep it", "cancel", "Keep this version?", "It stays for everyone, and the version from before does not return.")] : [act("Cancel the plan", "cancel", "Cancel the plan?", "Nothing changes for users. The planned version stays in the history.", true)]))] : [])];
  }

  const MARKS = { start: ["rise", "rollout"], percent: ["rise", "rollout"], test: ["test", "rollout"], rollback: ["back", "undone"], offline: ["off", "undone"], miss: ["warn", "undone"], plan: ["clock", "plan"], unplan: ["clock", "plan"], begin: ["clock", "plan"], end: ["clock", "plan"], restore: ["back"], online: ["back"] };
  let drawn = "";
  /** Draws the column on the right, and leaves it alone while nothing in it changed, so a field keeps what someone types. */
  function side() {
    lookAgain(); review();
    const r = data.rollout, test = r?.test, p = data.plan, changed = unsaved !== null || data.draft;
    $("compare").disabled = versionOptions().length < 2;
    $("phone").hidden = !(data.phone && (user.edit || user.approve));
    $("copy-screen").hidden = !user.edit;
    const now = JSON.stringify([id, user, r, p, data.version, data.published, changed && (unsaved !== null || [data.draft.by, ago(data.draft.at), data.draft.review]), data.history]);
    if (now === drawn) return; drawn = now;
    const focus = document.activeElement?.closest?.("aside") ? document.activeElement : null, key = focus?.id || focus?.textContent;

    $("running").hidden = !r && !p; if (!r) $("running").replaceChildren(...(p ? planned(p) : []));
    if (r) {
      const share = shareField(r.percent), bar = grow("share", r.percent, "tall"); for (const [k, v] of Object.entries({ role: "meter", "aria-valuemin": 0, "aria-valuemax": 100, "aria-valuenow": r.percent, "aria-label": "Share of users with the new version" })) bar.setAttribute(k, v);
      $("running").replaceChildren(make("h2", { textContent: test ? "Results" : "Rollout" }), test ? "" : make("p", { className: "figure" }, make("strong", { textContent: percent(r.percent) }), r.audience ? " of some people see the new version" : " of users see the new version"), ...(r.audience ? [make("p", { textContent: `Only for ${those(r.audience)}.` })] : []), ...(p ? [make("p", { textContent: `Planned by ${p.by}. It ends on ${when(p.until)}. ` }, ...(user.release ? [make("button", { type: "button", className: "link", textContent: "Keep it after that", onclick: run(async () => { const version = data.version; if (await confirm("Keep this version?", "It no longer ends by itself.", "Keep it")) await change("plan/cancel", { version }, "Done"); }) })] : []))] : []), ...(test ? results(test) : [bar]),
        make("p", { className: "facts" }, test ? "" : `${people(r.served)} opened it. `, make("span", { className: r.failing ? "bad" : "soft", textContent: r.failing ? `${people(r.failing)} had a problem${test ? " with the new version" : ""}.` : "No problems reported." })),
        ...(user.release ? [test ? "" : make("div", { className: "ramp" }, share.row, make("button", { type: "button", textContent: "Change share", onclick: run(async () => { const p = read(share.input), version = data.version; if (p !== null) await change("percent", { percent: p, version }, "Changed"); }) })),
          make("div", { className: "row pair" },
            make("button", { type: "button", className: "primary", textContent: "Give to everyone", onclick: run(async () => { const version = data.version; if (await confirm("Give the new version to everyone?", `It replaces the old version for all users${r.audience ? `, not only for ${those(r.audience)}` : ""}, and the rollout ends.`, "Give to everyone")) await change("finish", { version }, "Released to everyone"); }) }),
            make("button", { type: "button", className: "danger", textContent: "Take back", onclick: run(async () => { if (await confirm("Take the new version back?", "Everyone gets the old version again, also in apps that are open now.", "Take back", true)) await change("rollback", { version: data.version }, "Taken back"); }) }))] : []));
    }

    standing(changed);
    const box = [make("h2", { textContent: "Draft" })];
    if (!changed) box.push(make("p", { className: "blank soft", textContent: user.edit ? "No changes yet. Edit the screen and they are saved here, where users do not see them." : "No changes." }));
    else {
      box.push(callout("", "draft", unsaved !== null ? "You are changing this screen. " : `Saved by ${data.draft.by}, ${ago(data.draft.at)}. `, make("span", { className: "soft", textContent: "Users do not see it yet." })));
      if (user.release && data.needsApproval && !approved()) box.push(make("p", { className: "soft", textContent: "It can be released once someone who did not work on it has approved it." }));
      else if (user.release) {
        const share = shareField(5), some = data.published != null;
        const go = (p) => run(async () => {
          const n = p ?? read(share.input); if (n === null) return;
          const all = n === 100 && !r?.audience, version = data.version;
          if (await confirm(all ? "Release to everyone?" : `Release to ${percent(n)} of ${those(r?.audience)}?`, (all ? "All users get this version now, also in apps that are open." : r ? "It replaces the new version that is out now, and counting problems starts over." : "The others keep the version they have. You can take it back at any time.") + untranslated() + warnings(), "Release")) { await save(); await change("release", { percent: n, audience: r?.audience, draft, version }, "Released"); }
        });
        if (some && !p && !test) box.push(make("div", { className: "ramp" }, r ? null : share.row, r ? make("button", { type: "button", className: "primary", textContent: `Release to the same ${r.audience ? "people" : percent(r.percent)}`, onclick: go(r.percent), disabled: r.percent === 100 && !r.audience || r.percent === 0 }) : make("button", { type: "button", className: "primary", textContent: "Release", onclick: go() })));
        if (r) box.push(make("p", { className: "soft", textContent: "To release this to everyone, first give the version above to everyone or take it back." }));
        else box.push(make("button", { type: "button", className: some ? "wide" : "primary wide", textContent: "Release to everyone", onclick: go(100) }));
        const later = [!p && data.facts.length > 0 && option("Release to some people", "people", "By platform, version and more", openSome), !p?.running && option("Release at a set time", "clock", "And end by itself, if you like", openPlan), !p && data.goals.length > 0 && option("Run an A/B test", "test", "Compare it with the version from before", openTest)].filter(Boolean);
        if (some && !r && later.length) box.push(make("div", { className: "options" }, ...later));
        if (p?.running) box.push(make("p", { className: "soft", textContent: `If you release this now, it still ends on ${when(p.until)}.` }));
      } else box.push(make("p", { className: "soft", textContent: "Someone who may release can show it to users." }));
      if (user.edit) box.push(make("button", { type: "button", className: "quiet danger", textContent: "Discard draft", onclick: run(async () => {
        if (!await confirm("Discard this draft?", "The changes, and the comments about them, are gone for everyone. This cannot be undone.", "Discard", true)) return;
        clearTimeout(timer); while (saving) await saving.catch(() => {});
        unsaved = null; if (draft) await change("draft", { version: draft }, "Draft discarded"); else $("saved").textContent = "Draft discarded";
        side();
        if (!data.text) location.hash = "#/"; else hand(data.text);
      }) }));
    }
    $("draft").replaceChildren(...box);
    if (data.offline) $("draft").prepend(callout("bad", "off", "This screen is offline. Nobody gets it until you bring it back or release it to everyone."));

    const acts = [user.release && data.published != null && (data.offline ? option("Bring it back", "back", "Everyone gets this screen again", run(() => change("offline", { offline: false, version: data.version }, "Brought back")))
        : !r && !p && option("Take it offline", "off", "Nobody can load it until you bring it back", run(async () => { if (await confirm("Take this screen offline?", "Nobody can load it any more. Apps that have it open or saved keep it until then, and links to it stop working. Nothing is deleted, and you can bring it back.", "Take offline", true)) await change("offline", { offline: true, version: data.version }, "Taken offline"); }), "danger"))].filter(Boolean);
    $("manage").replaceChildren(...acts); $("manage").hidden = !acts.length;

    $("history").replaceChildren(...(data.history.length ? data.history.map((h) => make("li", { className: MARKS[h.action]?.[1] ?? "" }, make("span", { className: "dot" }, icon(SHAPE[MARKS[h.action]?.[0] ?? "live"])), make("div", { className: "what", textContent: happened(h) }),
      make("div", { className: "soft" }, `${h.by}, ${ago(h.at)}`),
      user.release && !r && !p && !data.offline && h.revision != null && h.revision !== data.published && ["publish","finish","restore"].includes(h.action) ?
        actionButton("Restore release", run(async () => {
          const version = data.version, name = id;
          if (!await confirm("Restore published version?", "Everyone will see the release from " + when(h.at) + ". The current draft stays available.", "Restore release",true)) return;
          await save();
          if (id !== name) return;
          await change("restore",{revision:h.revision,version},"Release restored");
          if (!data.draft && unsaved === null && !saving) hand(data.text);
        }),"link") : null,
      user.edit && h.revision != null ? make("button", { type: "button", className: "link", textContent: "Edit this version", onclick: run(async () => {
        if (changed && !await confirm("Replace the draft?", "The current draft is replaced by this older version. You can undo this in the builder.", "Replace")) return;
        toBuilder({ weft: "replace", text: (await ask("GET", `screens${at(id)}/versions/${h.revision}`)).text });
      }) }) : null)) : [make("li", { className: "blank soft", textContent: "Not released yet. Every release shows up here, and you can go back to it." })]));
    if (key) [...document.querySelectorAll("aside button, aside input")].find((e) => (e.id || e.textContent) === key)?.focus({ preventScroll: true });
  }

  /** Looks at what others did. The editor keeps its text; saving says so if someone was faster. */
  async function refresh(mine) {
    const name = id, before = draft, next = await ask("GET", "screens" + at(name)).catch((e) => { if (mine) throw e; return null; });
    if (!next || name !== id || !mine && (saving || draft !== before)) return; // an own save overtook this answer
    const theirs = next.draft?.version ?? 0;
    if (!mine && theirs !== draft && !saving && unsaved === null) notice(next.draft ? `${next.draft.by} saved a newer draft.` : "This draft was released or discarded.", reload);
    data = next; side(); loadWorkspace().catch(() => {});
  }
  let polling = false;
  setInterval(async () => {
    if (document.hidden || polling) return;
    polling = true;
    try {
      if (id) { if (!saving) await refresh(false); }
      else if (!$("list").hidden) await showList();
    } catch (e) { notice(e.message); }
    finally { polling = false; }
  }, 4000);

  // ---- Which page ----
  let here = null;
  async function open() {
    if (here !== null && location.hash === here) return;
    // Leaving a screen saves it first, and stays if that fails.
    if (unsaved !== null || saving) { try { await save(); } catch { history.replaceState(null, "", here); return; } }
    menu.close(); releaseMode(false); window.scrollTo(0,0);
    here = location.hash; $("palette").close(); $("phones").close(); wanted = null; $("import").close(); $("wire").close(); ai.close(); $("ask").close("no"); notice(); $("saved").textContent = ""; drawn = "";
    // "#view/analytics" opens a page of the menu, and "#/home" a screen.
    const page = document.querySelector(`nav [data-view="${/^#view\/([a-z]+)$/.exec(here)?.[1]}"]`);
    const name = page ? "" : decodeURIComponent(here.replace(/^#\/?/, ""));
    id = null; $("list").hidden = !!name; $("screen").hidden = true; $("title").textContent = name; document.title = name ? `${name} · Weft dashboard` : "Weft dashboard";
    $("builder").removeAttribute("src");
    if (page) page.click(); else if (!name) studio.navigate(); else studio.watchChanges();
    if (!page) tell(name || null);
    try { await (name ? showScreen(name) : showList()); const then = arrived; arrived = null; then?.(); } catch (e) { if (name) $("screen").hidden = true; notice(e.message, reload); }
  }
  addEventListener("hashchange", open);
  addEventListener("beforeunload", (e) => { if (unsaved !== null || saving) e.preventDefault(); });
  let arrived = null;
  const ai = aiStudio({ $, make, ask, at, icon, SHAPE, hint, good, notice, text, toBuilder, line, words, state: () => ({ user, workspace, inventory, id, data }), go: (name, then) => { arrived = then; location.hash = "#" + at(name); } });
  /** The page around this one can ask for a window, such as from its Flows page. */
  function wished() { let wish = null; try { wish = framed && !id && workspace?.ai && user.edit && window.parent.weftWish; if (wish) window.parent.weftWish = null; } catch { return; } if (wish) ai.create(wish); }
  addEventListener("message", (e) => { if (e.origin === location.origin && e.source === window.parent && framed && e.data?.weft === "wish" && workspace) wished(); });
  const studio = appStudio({ $, make, ask, actionButton, card, hint, csv, when, percent, at, run, notice, confirm,
    openDialog, line, words, choose, state: () => ({ user, workspace, view, prefs, inventory, id }), remember, eventRow, results });
  preferences();
  open();
})();
