"use strict";
// The list of projects: how each one looks, how much it is used, and what waits for you.
const weftProjects = ({ make, draw, charts, icon, sign, input, choose, field, text, ask, at, dialog, count, ago, placeNames, placesOf, plant, templates, pictures, notice, ROLES }) => {
  const still = charts.still, keep = (k, v) => { try { if (v === undefined) return JSON.parse(localStorage.getItem("weft." + k)); localStorage.setItem("weft." + k, JSON.stringify(v)); } catch { /* not kept */ } return null; };
  const plus = (a, b) => a + b, week = (g) => g.opened.slice(-7).reduce(plus, 0), before = (g) => g.opened.slice(0, 7).reduce(plus, 0), waits = (g) => g.problems + g.drafts > 0;

  /** A phone that shows the first screen of the project in a few boxes. */
  function phone(g) {
    const box = ({ k, t, c }) => make("span", { className: "k-" + k + (t ? "" : " blank") }, t && (k === "item" ? make("i", { textContent: t }) : t), c?.map(box));
    const kids = (g.sketch ?? []).map(box), foot = kids.filter((e) => e.classList.contains("k-tabs")), rest = kids.filter((e) => !foot.includes(e));
    return make("div", { className: "phone" }, make("div", { className: "screen" }, rest.length || foot.length ? rest : [make("span", { className: "nothing-yet", textContent: "No screens yet" })]), foot[0]);
  }
  /** The last 14 days as a line. The week before is paler. */
  function line(values) {
    const W = 200, H = 44, top = Math.max(...values, 1), x = (i) => 3 + i * (W - 6) / (values.length - 1), y = (v) => H - 4 - (H - 10) * v / top, path = "M" + values.map((v, i) => `${x(i).toFixed(1)} ${y(v).toFixed(1)}`).join("L");
    return draw("svg", { class: "pulse", viewBox: `0 0 ${W} ${H}`, preserveAspectRatio: "none", "aria-hidden": "true" }, draw("path", { class: "area", d: `${path}L${x(values.length - 1)} ${H}L${x(0)} ${H}z` }), draw("path", { class: "line", d: path, pathLength: 1 }));
  }
  /** Threads that weave themselves behind the greeting. */
  function threads() {
    const s = draw("svg", { class: "threads", viewBox: "0 0 420 200", preserveAspectRatio: "xMaxYMid slice", "aria-hidden": "true" });
    for (let i = 0; i < 6; i++) { const y = 20 + i * 32, p = draw("path", { class: "weft", pathLength: 1, d: `M0 ${y}C70 ${y - 16} 70 ${y + 16} 140 ${y}S210 ${y + 16} 280 ${y}S350 ${y + 16} 420 ${y}` }); p.style.animationDelay = i * 90 + "ms"; s.append(p); }
    for (let i = 0; i < 9; i++) { const x = 60 + i * 42, p = draw("path", { class: "warp", pathLength: 1, d: `M${x} 0C${x - 12} 50 ${x + 12} 50 ${x} 100S${x + 12} 150 ${x} 200` }); p.style.animationDelay = 260 + i * 70 + "ms"; s.append(p); }
    return s;
  }

  const link = (a, tab = "") => `#/apps/${at(a.id)}${tab && "/" + tab}`;
  function tile(a, pins, onPin) {
    const cover = make("div", { className: "cover" }), said = make("div", { className: "states" }), numbers = make("div", { className: "numbers" }), team = make("div", { className: "team" }), when = make("span", { className: "soft" });
    cover.setAttribute("aria-hidden", "true");
    const pin = make("button", { type: "button", className: "pin", title: "Keep at the top" }, draw("svg", { viewBox: "0 0 24 24", width: 18, height: 18, "aria-hidden": "true" }, draw("path", { d: "M12 3.500l2.600 5.400 5.900.8-4.300 4.100 1.100 5.900L12 16.900l-5.300 2.800 1.100-5.900L3.500 9.700l5.900-.8z" })));
    const setPin = () => { pin.setAttribute("aria-pressed", pins.has(a.id)); pin.setAttribute("aria-label", `Keep ${a.name} at the top`); }; setPin(); pin.onclick = () => { if (!pins.delete(a.id)) pins.add(a.id); setPin(); onPin(); };
    const quick = make("nav", { className: "quick" }, [["screens", "Screens"], ["flows", "Flows"], ["releases", "Releases"], ["analytics", "Analytics"]].map(([tab, label]) => { const l = make("a", { href: link(a, tab), title: label }, icon(tab)); l.setAttribute("aria-label", `${label} of ${a.name}`); return l; })); quick.setAttribute("aria-label", `Go to a page of ${a.name}`);
    const e = make("article", { className: "project loading" }, cover, said, pin,
      make("div", { className: "about" }, sign(a.name, "big"), make("div", {}, make("h2", {}, make("a", { href: link(a), textContent: a.name })), make("p", { className: "soft", textContent: placeNames(a.platforms).join(" · ") || a.id }))),
      numbers, make("div", { className: "foot-row" }, team, when, quick));
    e.dataset.tone = sign(a.name).dataset.tone;
    function fill(g) {
      e.classList.remove("loading"); if (g.light) e.style.setProperty("--p-light", g.light); if (g.dark ?? g.light) e.style.setProperty("--p-dark", g.dark ?? g.light); cover.replaceChildren(phone(g));
      const now = week(g), then = before(g), change = then ? Math.round(100 * (now - then) / then) : null, b = make("b"); charts.count(b, now);
      said.replaceChildren(...[a.closed && ["bad", "Closed"], g.problems && ["bad", count(g.problems, "problem")], g.tests && ["on", count(g.tests, "A/B test")], g.rollouts && ["on", count(g.rollouts, "rollout")], g.drafts && ["", count(g.drafts, "draft")], !g.live && !g.drafts && ["", "New"]].filter(Boolean).slice(0, 3).map(([tone, words]) => make("span", { className: "state " + tone, textContent: words })));
      numbers.replaceChildren(make("div", {}, b, make("span", { className: "soft", textContent: "opened in 7 days" }), change !== null && make("span", { className: "trend " + (change < 0 ? "down" : "up"), textContent: `${change > 0 ? "+" : ""}${change}%`, title: "Compared with the 7 days before" })), g.opened.some(Boolean) ? line(g.opened) : make("p", { className: "soft small", textContent: g.live ? "Connect your app to see numbers." : g.drafts ? "Release a screen to begin." : "Make your first screen." }));
      team.replaceChildren(...g.team.map((p) => { const s = sign(p.name, "", p.photo); s.title = p.name; return s; }), ...(a.people > g.team.length ? [make("span", { className: "more soft", textContent: "+" + (a.people - g.team.length) })] : [])); team.setAttribute("role", "img"); team.setAttribute("aria-label", count(a.people, "person", "people"));
      when.textContent = "Changed " + ago(g.changed); when.title = ROLES[a.role];
    }
    const fail = () => { e.classList.remove("loading"); numbers.replaceChildren(text("Its numbers could not be loaded.", "soft small")); };
    return { a, e, fill, fail, g: null };
  }

  /** Asks for a name, the platforms and a first screen. */
  function begin(wish = "") {
    const name = input({ required: true, maxLength: 60, placeholder: "Tea shop" }), [where, ticked] = placesOf(["android", "ios"]), look = make("div", { className: "new-look" }), rail = make("div", { className: "rail" }); let made = null;
    const radio = (id, label, picture) => { const r = make("input", { type: "radio", name: "first", value: id, checked: id === wish }); return make("label", { className: "first" }, r, picture, make("span", { textContent: label })); };
    rail.append(radio("", "Empty", make("span", { className: "bare", textContent: "+", ariaHidden: "true" })), ...templates.all.map((t) => radio(t.id, t.name, pictures.image("t-" + t.id, "", { width: 320, height: 560 })))); rail.setAttribute("role", "radiogroup"); rail.setAttribute("aria-label", "First screen");
    const redraw = () => look.replaceChildren(sign(name.value.trim() || "?", "big"), make("div", {}, make("b", { textContent: name.value.trim() || "Your app" }), make("span", { className: "soft", textContent: placeNames(ticked()).join(" · ") || "Choose where it runs" }))); name.oninput = redraw; where.onchange = redraw; redraw();
    dialog("New project", "Create", async () => {
      if (!ticked().length) throw new Error("Choose at least one platform.");
      // If only the screen fails, trying again must not make a second project.
      made ??= (await ask("POST", "apps", { name: name.value, platforms: ticked() })).id; const t = templates.all.find((x) => x.id === rail.querySelector(":checked")?.value);
      if (!t) { location.hash = `#/apps/${at(made)}`; return; } const { id } = await plant(made, t, t.id); location.hash = `#/apps/${at(made)}/screens/${at(id)}`;
    }, look, field("Name", name, "Usually the name of your app."), where, make("div", { className: "firsts" }, make("span", { textContent: "First screen" }), rail)); document.getElementById("dialog").className = "make-dialog"; name.focus();
  }

  function page(apps, me, alive) {
    const pins = new Set(keep("pins") ?? []), hour = new Date().getHours(), hello = `Good ${hour < 5 ? "evening" : hour < 12 ? "morning" : hour < 18 ? "afternoon" : "evening"}, ${me.name.split(/\s+/)[0]}`;
    const grid = make("div", { className: "projects" }), none = make("p", { className: "soft none", textContent: "No project matches.", hidden: true }), totals = make("div", { className: "totals" }); none.setAttribute("role", "status");
    const q = input({ type: "search", placeholder: "Find a project" }), sort = choose([["changed", "Last changed"], ["opened", "Most opened"], ["name", "Name"]], keep("projects.sort") ?? "changed"), views = [["grid", "Cards", "overview"], ["list", "List", "activity"]]; q.setAttribute("aria-label", "Find a project"); sort.setAttribute("aria-label", "Sort by"); let only = false, view = keep("projects.view") ?? "grid";
    const used = apps.filter(a => a.role === "Owner" && !a.closed).length;
    const full = me.projectLimit != null && used >= me.projectLimit;
    const usage = make("a", { href:"#/account/billing", textContent: me.projectLimit ?
      me.plan + " · " + used + " of " + me.projectLimit + " open projects owned" : "Check billing" });
    const create = () => { if (full) location.hash = "#/account/billing"; else begin(); };
    const createLabel = full ? "Review plan" : "New project";
    const tiles = apps.map((a) => tile(a, pins, () => { keep("pins", [...pins]); order(); }));
    const add = make("button", { type: "button", className: "project add", onclick: create }, make("span", { className: "cross" }, icon("plus")), make("b", { textContent: createLabel }), make("span", { className: "soft", textContent: full ? "Project limit reached" : "Empty, or with a first screen" }));
    const look = make("button", { type: "button", className: "need", hidden: true, onclick: () => { only = !only; look.setAttribute("aria-pressed", only); order(); } }); look.setAttribute("aria-pressed", "false");
    /** Puts the cards in order. Those that move glide to their new place. */
    function order() {
      const was = new Map(tiles.map((t) => [t, t.e.isConnected && !t.e.hidden ? t.e.getBoundingClientRect() : null])), w = q.value.trim().toLowerCase(), by = { changed: (t) => -(t.g?.changed ?? 0), opened: (t) => -(t.g ? week(t.g) : 0), name: () => 0 }[sort.value];
      const sorted = [...tiles].sort((x, y) => pins.has(y.a.id) - pins.has(x.a.id) || by(x) - by(y) || x.a.name.localeCompare(y.a.name)); let shown = 0;
      sorted.forEach((t) => { t.e.hidden = !!w && !`${t.a.name} ${t.a.id} ${placeNames(t.a.platforms).join(" ")}`.toLowerCase().includes(w) || only && !(t.g && waits(t.g)); if (!t.e.hidden) shown++; });
      const focus = document.activeElement; if (sorted.some((t, i) => grid.children[i] !== t.e)) { grid.replaceChildren(...sorted.map((t) => t.e), add); if (focus?.isConnected && focus !== document.activeElement) focus.focus({ preventScroll: true }); } none.hidden = shown > 0;
      if (!still.matches) for (const [t, r] of was) { if (!r || t.e.hidden) continue; const n = t.e.getBoundingClientRect(), dx = r.left - n.left, dy = r.top - n.top; if (dx || dy) t.e.animate([{ transform: `translate(${dx}px, ${dy}px)` }, { transform: "none" }], { duration: 320, easing: "cubic-bezier(.2,.8,.2,1)" }); }
    }
    const pick = make("div", { className: "pick" }, views.map(([id, label]) => make("button", { type: "button", textContent: label, value: id, onclick: () => { view = id; keep("projects.view", id); show(); } }))), show = () => { grid.classList.toggle("list", view === "list"); [...pick.children].forEach((b) => b.setAttribute("aria-pressed", b.value === view)); }; pick.setAttribute("role", "group"); pick.setAttribute("aria-label", "Show as"); show();
    q.oninput = order; sort.onchange = () => { keep("projects.sort", sort.value); order(); };
    const total = (n, name) => { const b = make("b"); charts.count(b, n); return make("div", {}, b, make("span", { className: "soft", textContent: name })); };
    tiles.forEach((t, i) => { t.e.style.animationDelay = Math.min(i, 10) * 55 + "ms"; });
    // Each card fills as soon as its own numbers are there. The order waits for all, so that nothing jumps twice.
    Promise.all(tiles.map(async (t) => { try { t.g = await ask("GET", `apps/${at(t.a.id)}/glance`); t.fill(t.g); } catch { t.fail(); } })).then(() => {
      if (!alive()) return; const known = tiles.filter((t) => t.g).map((t) => t.g), all = (f) => known.map(f).reduce(plus, 0), need = known.filter(waits).length; order();
      totals.replaceChildren(total(all(week), "opened in 7 days"), total(all((g) => g.live), "live screens"), total(all((g) => g.drafts), "drafts waiting"), total(all((g) => g.tests), "A/B tests running")); look.hidden = !need; look.textContent = `${need} ${need === 1 ? "needs" : "need"} a look`;
    });
    order();
    return [make("section", { className: "hello" }, threads(), make("div", {}, make("h1", { textContent: "Your projects" }), make("p", { className: "soft", textContent: `${hello}. Each project is one app, with its own screens, team and numbers.` }), usage, totals), make("button", { className: "primary", type: "button", onclick: create }, icon(full ? "payments" : "plus"), createLabel)),
      apps.length > 1 && make("div", { className: "sift" }, q, look, make("span", { className: "grow" }), sort, pick), grid, none].filter(Boolean);
  }
  return { page, begin };
};
