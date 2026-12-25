"use strict";
// Accounts, apps and what belongs to them. Screens are edited in the dashboard's page, in a frame. The server checks every permission again.
(() => {
  const $ = (id) => document.getElementById(id);
  const make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids.flat().filter((k) => k != null && k !== false)); return e; };
  const SVG = "http://www.w3.org/2000/svg";
  const draw = (tag, attributes, ...kids) => { const e = document.createElementNS(SVG, tag); for (const [k, v] of Object.entries(attributes)) e.setAttribute(k, v); e.append(...kids); return e; };
  let me = null, app = null, apps = [], round = 0;

  async function ask(method, path, body, base = "api/", header = "Weft-Portal") {
    let r; try { r = await fetch(base + path, { method, headers: { [header]: "1" }, body: body && JSON.stringify(body) }); } catch { throw new Error("The server cannot be reached."); }
    const answer = await r.json().catch(() => ({}));
    if (!r.ok) throw Object.assign(new Error(answer.error ?? "Something went wrong on the server."), { status: r.status });
    return answer;
  }
  const at = (id) => encodeURIComponent(id), here = (rest) => `apps/${at(app.id)}${rest}`;
  /** The dashboard's own API, for the same app. */
  const screens = (method, path, body) => ask(method, path, body, `apps/${at(app.id)}/screens/api/`, "Weft-Dashboard");
  function notice(text) { $("notice").textContent = text ?? ""; $("notice").hidden = !text; }
  const run = (work) => async (e) => { e?.preventDefault?.(); const b = e?.submitter ?? e?.currentTarget; if (b && "disabled" in b) b.disabled = true; notice(); try { await work(); } catch (x) { if (x.status === 401 && me) { me = null; open(); } else notice(x.message); } finally { if (b && "disabled" in b) b.disabled = false; } };
  const button = (label, on, className = "") => make("button", { type: "button", className, textContent: label, onclick: run(on) });
  const field = (label, input, hint) => make("label", {}, make("span", { textContent: label }), input, hint && make("span", { className: "soft", textContent: hint }));
  const input = (props = {}) => make("input", { autocomplete: "off", ...props });
  const choose = (options, value) => { const s = make("select", {}, options.map(([v, label]) => new Option(label, v))); s.value = value ?? ""; if (s.selectedIndex < 0) s.selectedIndex = 0; return s; };
  const card = (...kids) => make("section", { className: "card" }, ...kids);
  const word = (s) => s.replaceAll("_", " "), count = (n, one, many = one + "s") => `${n.toLocaleString("en")} ${n === 1 ? one : many}`;
  const when = (t) => new Intl.DateTimeFormat(undefined, { dateStyle: "medium" }).format(t);
  const ROLES = { Viewer: "Can look", Reviewer: "Can review", Editor: "Can edit", Releaser: "Can release", Owner: "Owner" }, ORDER = Object.keys(ROLES);
  const may = (role) => ORDER.indexOf(app.role) >= ORDER.indexOf(role) && !app.closed;

  /** Asks in a dialog. It stays open, with the reason, until [work] succeeds. */
  function dialog(title, yes, work, ...fields) {
    const d = $("dialog"); $("dialog-title").textContent = title; $("dialog-yes").textContent = yes; $("dialog-yes").hidden = !work; $("dialog-no").textContent = work ? "Cancel" : "Close"; $("dialog-say").textContent = ""; $("dialog-body").replaceChildren(...fields);
    $("dialog-form").onsubmit = async (e) => { e.preventDefault(); if (!work) return d.close(); $("dialog-yes").disabled = true; $("dialog-say").textContent = ""; try { await work(); d.close(); } catch (x) { $("dialog-say").textContent = x.message; } finally { $("dialog-yes").disabled = false; } };
    $("dialog-no").onclick = () => d.close(); if (!d.open) d.showModal(); d.querySelector("input, select, textarea")?.focus();
  }
  const text = (s, className = "") => make("p", { className, textContent: s });
  function shareLink(title, link, hint) { const box = input({ value: link, readOnly: true }); box.setAttribute("aria-label", "Link"); $("dialog").close(); dialog(title, "", null, text(hint), box, make("div", { className: "row" }, make("button", { type: "button", textContent: "Copy", onclick: async (e) => { try { await navigator.clipboard.writeText(link); e.target.textContent = "Copied"; } catch { box.select(); } } }))); }

  // ---- The door ----
  function door(title, hint, yes, work, fields, ...more) {
    const say = make("p", { className: "bad" }); say.setAttribute("role", "alert"); say.hidden = true;
    const form = make("form", { onsubmit: async (e) => { e.preventDefault(); const b = form.querySelector(".primary"); b.disabled = true; say.hidden = true; try { await work(); } catch (x) { say.textContent = x.message; say.hidden = false; } finally { b.disabled = false; } } }, fields, say, make("button", { className: "primary", textContent: yes }));
    show(make("div", { className: "card door" }, make("h1", { textContent: title }), hint && text(hint, "soft"), form, ...more)); form.querySelector("input")?.focus();
  }
  const mail = () => input({ type: "email", autocomplete: "username", required: true }), secret = (kind) => input({ type: "password", autocomplete: kind, required: true, minLength: kind === "new-password" ? 10 : 0 });
  const inside = async (hash = "#/") => { me = null; if (location.hash === hash) await open(); else location.hash = hash; };
  function signIn(signUp, back) {
    const email = mail(), password = secret("current-password");
    door("Sign in", null, "Sign in", async () => { await ask("POST", "sign-in", { email: email.value, password: password.value }); await inside(back ?? "#/"); if (back) open(); }, [field("Email", email), field("Password", password)],
      make("p", { className: "soft" }, make("br"), signUp ? button("Make an account", () => newAccount("sign-up", "Make an account")) : "New here? Ask someone who has an account for an invitation. If you forgot your password, the person who set this portal up can give you a link."));
  }
  function newAccount(path, title, hint, extra = {}, after = "#/", ...fields) {
    const name = input({ autocomplete: "name", required: true, maxLength: 80 }), email = mail(), password = secret("new-password");
    door(title, hint, "Make the account", async () => { await ask("POST", path, { name: name.value, email: email.value, password: password.value, ...Object.fromEntries(Object.entries(extra).map(([k, v]) => [k, v.value ?? v])) }); await inside(after); }, [...fields, field("Your name", name), field("Email", email), field("Password", password, "At least 10 characters. A few words are fine.")]);
  }
  async function link(token, user, signUp) {
    const t = await ask("GET", "links/" + at(token));
    if (t.email) { const password = secret("new-password"); return door("Choose a new password", `For ${t.email}.`, "Save and sign in", async () => { await ask("POST", "links/" + at(token), { password: password.value }); await inside(); }, [field("New password", password, "At least 10 characters. A few words are fine.")]); }
    const about = `${t.by} invites you to ${t.app}. Your role: ${ROLES[t.role].toLowerCase()}.`;
    if (user) return door(`Join ${t.app}`, about, "Join", async () => { const { app } = await ask("POST", "links/" + at(token)); await inside(`#/apps/${at(app)}/screens`); }, []);
    newAccount("sign-up", `Join ${t.app}`, about, { invite: token });
    $("page").firstChild.append(make("p", {}, make("br"), button("I already have an account", () => signIn(false, "#/link/" + token), "link")));
  }

  // ---- All apps ----
  async function showApps() {
    const mine = round; ({ apps } = await ask("GET", "apps")); if (mine !== round) return;
    const add = () => { const name = input({ required: true, maxLength: 60, placeholder: "Tea shop" }); dialog("New app", "Create", async () => { const { id } = await ask("POST", "apps", { name: name.value }); location.hash = `#/apps/${at(id)}/screens`; }, field("Name", name)); };
    show(make("div", { className: "row" }, make("h1", { className: "grow", textContent: "Your apps" }), make("button", { className: "primary", type: "button", textContent: "New app", onclick: add })), make("br"),
      apps.length ? make("div", { className: "apps" }, apps.map((a) => make("a", { className: "card", href: `#/apps/${at(a.id)}/screens` }, make("b", { textContent: a.name }), make("span", { className: "soft", textContent: `${ROLES[a.role]} · ${count(a.people, "person", "people")}${a.closed ? " · closed" : ""}` })))) : card(text("Each app has its own screens, team, tests and events. Make the first one.", "soft")));
  }

  // ---- Flows ----
  let picked = null;
  async function showFlow() {
    const mine = round, f = await ask("GET", here("/flow")); if (mine !== round) return;
    if (!f.screens.length) return show(make("h1", { textContent: "Flows" }), card(text("There are no screens yet. Make one, and this page shows how they lead to each other.", "soft"), make("a", { href: `#/apps/${at(app.id)}/screens`, textContent: "Go to Screens" })));
    const known = new Map(f.screens.map((s) => [s.id, s])), missing = [...new Set(f.links.filter((l) => !l.known).map((l) => l.to))];
    // Each screen stands as many columns from the start as it takes taps to get there.
    const depth = new Map([[f.start, 0]]); for (const id of depth.keys()) for (const l of f.links) if (l.from === id && !depth.has(l.to)) depth.set(l.to, depth.get(id) + 1);
    const lost = f.screens.filter((s) => !depth.has(s.id)).map((s) => s.id), last = Math.max(...depth.values()), lanes = Array.from({ length: last + 1 }, (_, d) => [...depth].filter(([, n]) => n === d).map(([id]) => id)); for (const id of missing) if (!depth.has(id)) lost.push(id); if (lost.length) lanes.push(lost);
    if (!known.has(picked)) picked = f.start;
    const W = 180, H = 66, X = W + 90, Y = H + 34, place = new Map(); lanes.forEach((lane, x) => lane.forEach((id, y) => place.set(id, [24 + x * X, 46 + y * Y])));
    const width = 24 + lanes.length * X, height = 46 + Math.max(...lanes.map((l) => l.length)) * Y, map = make("div", { id: "map", className: "card" }), side = make("aside", { className: "card" });
    const redraw = () => {
      const arrow = (id, name) => draw("marker", { id, class: name, viewBox: "0 0 8 8", refX: 7, refY: 4, markerWidth: 7, markerHeight: 7, orient: "auto" }, draw("path", { d: "M0 0L8 4L0 8z" }));
      const lines = [...new Set(f.links.map((l) => JSON.stringify([l.from, l.to])))].map((k) => JSON.parse(k)).filter(([a, b]) => a !== b).sort((a) => (a.includes(picked) ? 1 : -1)).map(([a, b]) => {
        const [x1, y1] = place.get(a), [x2, y2] = place.get(b), on = a === picked || b === picked, onward = x2 > x1;
        // Links back run below the screens' middle, so the two directions do not cover each other.
        const from = onward ? [x1 + W, y1 + H / 2 - 8] : [x1 + (x2 === x1 ? W : 0), y1 + H / 2 + 12], to = onward ? [x2, y2 + H / 2 - 8] : [x2 + W, y2 + H / 2 + 12], bend = onward ? 45 : 55;
        return draw("path", { class: on ? "on" : "", "marker-end": `url(#${on ? "tip-on" : "tip-off"})`, d: `M${from}C${from[0] + (onward || x2 === x1 ? bend : -bend)} ${from[1]} ${to[0] + (onward ? -bend : bend)} ${to[1]} ${to}` });
      });
      const nodes = [...place].map(([id, [x, y]]) => {
        const s = known.get(id), n = make("button", { type: "button", className: s ? "node" : "node gone", disabled: !s, onclick: () => { picked = id; redraw(); $("map").querySelector("[aria-pressed=true]")?.focus(); } }, make("b", { textContent: id }), make("span", { textContent: s ? `${id === f.start ? "Start · " : ""}${s.released ? `${s.opened.toLocaleString("en")} opened` : "Not released"}${s.draft && s.released ? " · draft" : ""}` : "Does not exist" }));
        n.style.left = x + "px"; n.style.top = y + "px"; n.setAttribute("aria-pressed", id === picked); return n;
      });
      const names = lanes.map((_, i) => { const e = make("span", { className: "lane", textContent: lost.length && i === lanes.length - 1 ? "Nothing leads here from the start" : i === 0 ? "Start" : count(i, "tap") }); e.style.left = 24 + i * X + "px"; e.style.top = "14px"; return e; });
      map.replaceChildren(draw("svg", { width, height, "aria-hidden": "true" }, draw("defs", {}, arrow("tip-off", ""), arrow("tip-on", "on")), ...lines), ...names, ...nodes);
      // A box of the full size, so the last screens can be scrolled to.
      const size = make("div"); size.style.width = width + "px"; size.style.height = height + "px"; map.append(size);
      const out = f.links.filter((l) => l.from === picked), into = [...new Set(f.links.filter((l) => l.to === picked && l.from !== picked).map((l) => l.from))];
      const go = (id) => make("button", { type: "button", className: "link", textContent: id, onclick: () => { picked = id; redraw(); } });
      side.replaceChildren(make("h2", { textContent: picked }), make("p", {}, make("a", { href: `#/apps/${at(app.id)}/screens/${at(picked)}`, textContent: may("Editor") ? "Edit this screen" : "Look at this screen" })),
        make("h2", { textContent: "Leads to" }), out.length ? make("ul", { className: "plain" }, out.map((l) => make("li", {}, `${l.by} → `, l.known ? go(l.to) : make("span", { className: "bad", textContent: `${l.to}, which does not exist` })))) : text("Nowhere. People go back, or stay.", "soft"),
        make("h2", { textContent: "Reached from" }), into.length ? make("ul", { className: "plain" }, into.map((id) => make("li", {}, go(id)))) : text(picked === f.start ? "The app starts here." : "No screen leads here.", picked === f.start ? "soft" : "bad"),
        may("Editor") && button("Connect a button", () => connect(picked, f.screens.map((s) => s.id)), "primary"));
    };
    const total = new Set(missing).size + lost.filter((id) => known.has(id)).length;
    show(make("div", { className: "wide" }, make("h1", { textContent: "Flows" }), text(`How people get from screen to screen. Drafts count too, and “opened” is from the last 7 days.${total ? ` ${count(total, "screen needs", "screens need")} a look.` : ""}`, "soft"), make("div", { className: "flow" }, map, side))); redraw();
  }
  /** Makes a button of [id] open another screen, in the draft. */
  async function connect(id, all) {
    const now = await screens("GET", "screens/" + at(id)), source = now.draft?.text ?? now.text, { buttons } = await screens("POST", "wiring", { text: source });
    const free = buttons.filter((b) => b.does !== "custom" && b.does !== "send");
    if (!free.length) return dialog("Connect a button", "", null, text(buttons.length ? "Every button here already does something else. Open the screen to change them." : "This screen has no button yet. Add one first."));
    const from = choose(free.map((b) => [b.at, b.text + (b.does === "open" ? ` (opens ${b.route})` : b.does === "back" ? " (goes back)" : "")]), (free.find((b) => b.does === "nothing") ?? free[0]).at), to = choose(all.filter((s) => s !== id).map((s) => [s, s]));
    if (!to.length) return dialog("Connect a button", "", null, text("There is no other screen yet."));
    dialog(`Connect a button on ${id}`, "Connect", async () => {
      const { text } = await screens("POST", "wiring", { text: source, step: { do: "tap", at: from.value, does: "open", route: to.value } });
      await screens("PUT", `screens/${at(id)}/draft`, { text, version: now.draft?.version ?? 0 }); await showFlow();
    }, field("When someone taps", from), field("open", to), text("This changes the draft. People see it once the screen is released.", "soft"));
  }

  // ---- Tests ----
  const VERDICTS = { TooEarly: "Too early to say. It takes 100 people with each version, and 20 who did it.", NoClearDifference: "No clear difference so far.", Better: "The new version does better. This is unlikely to be luck.", Worse: "The new version does worse. This is unlikely to be luck." };
  async function showTests() {
    const mine = round, t = await ask("GET", here("/tests")); if (mine !== round) return;
    const rate = (n, of) => (of ? n / of : 0), show100 = (n, of) => (of ? `${(100 * n / of).toFixed(1)}%` : "–");
    const running = t.running.map((r) => {
      const most = Math.max(rate(r.reached, r.people), rate(r.oldReached, r.oldPeople), 0.0001), row = (name, n, of, old) => { const bar = make("i"); bar.style.width = `${100 * rate(n, of) / most}%`; return make("tr", {}, make("th", { textContent: name, scope: "row" }), make("td", { className: "n", textContent: of.toLocaleString("en") }), make("td", { className: "n", textContent: n.toLocaleString("en") }), make("td", { className: "n", textContent: show100(n, of) }), make("td", {}, make("div", { className: old ? "track old" : "track" }, bar))); };
      return card(make("h2", {}, make("a", { href: `#/apps/${at(app.id)}/screens/${at(r.screen)}`, textContent: r.screen })), text(`${Number(r.percent.toFixed(2))}% see the new version${r.audience ? `, only if ${word(r.audience)}` : ""}.`, "soft"),
        make("table", {}, make("thead", {}, make("tr", {}, ["Version", "People", word(r.goal), "Share", ""].map((h, i) => make("th", { textContent: h, scope: "col", className: i > 0 && i < 4 ? "n" : "" })))), make("tbody", {}, row("New", r.reached, r.people), row("Before", r.oldReached, r.oldPeople, true))),
        make("br"), text(VERDICTS[r.verdict], r.verdict === "Worse" ? "bad" : r.verdict === "Better" ? "good" : ""), r.failing ? text(`${count(r.failing, "person", "people")} had a problem with the new version.`, "bad") : null);
    });
    const goal = input({ required: true, maxLength: 64, placeholder: "ordered", pattern: "[A-Za-z0-9_][A-Za-z0-9_.:\\-]*", title: "Letters, digits, dots, dashes and underscores" }); goal.setAttribute("aria-label", "Name of an event");
    const toggle = (name, on) => async () => { await ask("POST", here("/goals"), { name, on }); app.goals = on ? [...app.goals, name] : app.goals.filter((g) => g !== name); await showTests(); };
    show(make("h1", { textContent: "A/B tests" }), text("Show two versions of a screen and see which one gets more people to do something.", "soft"), ...running,
      card(make("h2", { textContent: "Start a test" }), !t.goals.length ? text("First add a goal below.", "soft") : !t.screens.length ? text("First release a screen to everyone.", "soft") : [text("Open a screen, change it, and choose Run an A/B test. Its goals are the ones below.", "soft"), make("div", { className: "row" }, t.screens.map((s) => make("a", { href: `#/apps/${at(app.id)}/screens/${at(s)}`, textContent: s })))]),
      card(make("h2", { textContent: "Goals" }), text("A goal is an event your app sends, such as ordered. Each person counts once per test.", "soft"), t.goals.length ? make("ul", { className: "plain" }, t.goals.map((g) => make("li", { className: "row" }, make("span", { className: "grow", textContent: word(g) }), may("Releaser") && button("Remove", toggle(g, false), "link")))) : null,
        may("Releaser") && make("form", { className: "row", onsubmit: run(async () => toggle(goal.value, true)()) }, goal, make("button", { textContent: "Add a goal" }))),
      t.ended.length ? card(make("h2", { textContent: "Finished" }), make("table", {}, make("thead", {}, make("tr", {}, ["Screen", "When", "Result", "Afterwards"].map((h) => make("th", { textContent: h, scope: "col" })))), make("tbody", {}, t.ended.map((e) => make("tr", {}, make("td", { textContent: e.screen }), make("td", { textContent: `${when(e.from)} – ${when(e.to)}` }), make("td", { textContent: word(e.result || e.about) }), make("td", { textContent: e.kept ? "New version for everyone" : "Back to the version before" })))))) : null);
  }

  // ---- Events ----
  let days = 14, event = null;
  async function showEvents() {
    const mine = round, d = await ask("GET", here(`/events?days=${days}`)); if (mine !== round) return;
    const span = choose([[7, "Last 7 days"], [14, "Last 14 days"], [30, "Last 30 days"], [90, "Last 90 days"]], days); span.setAttribute("aria-label", "Time"); span.onchange = run(async () => { days = Number(span.value); await showEvents(); });
    const top = make("div", { className: "row" }, make("h1", { className: "grow", textContent: "Events" }), span);
    if (!d.events.length) return show(top, make("br"), card(text("Nothing was counted in this time. Opened screens and problems count by themselves once your app is connected, and so does everything a screen sends with track.", "soft"), make("a", { href: `#/apps/${at(app.id)}/settings`, textContent: "How to connect your app" })));
    const one = d.events.find((e) => e.name === event) ?? d.events[0]; event = one.name; const sum = (e) => e.counts.reduce((a, b) => a + b, 0);
    const places = Object.entries(one.screens).filter(([s]) => s);
    show(top, make("br"), card(make("h2", { textContent: `${word(one.name)}, per day` }), bars(d.days, one.counts, word(one.name)), places.length ? make("p", { className: "soft", textContent: `By screen: ${places.map(([s, n]) => `${s} ${n.toLocaleString("en")}`).join(", ")}` }) : null),
      card(make("table", {}, make("thead", {}, make("tr", {}, make("th", { textContent: "Event", scope: "col" }), make("th", { className: "n", textContent: "Times", scope: "col" }), make("th", { className: "n", textContent: "Today", scope: "col" }), make("th", { textContent: "Goal for tests", scope: "col" }))), make("tbody", {}, d.events.map((e) => {
        const auto = e.name === "screen_opened" || e.name === "problem", on = d.goals.includes(e.name), tick = make("input", { type: "checkbox", checked: on, disabled: !may("Releaser"), onchange: run(async () => { await ask("POST", here("/goals"), { name: e.name, on: !on }); await showEvents(); }) }); tick.setAttribute("aria-label", `Use ${word(e.name)} as a goal`);
        const r = make("tr", {}, make("td", {}, make("button", { type: "button", className: "link", textContent: word(e.name), onclick: run(async () => { event = e.name; await showEvents(); }) })), make("td", { className: "n", textContent: sum(e).toLocaleString("en") }), make("td", { className: "n", textContent: e.counts.at(-1).toLocaleString("en") }), make("td", {}, auto ? make("span", { className: "soft", textContent: "Counted by itself" }) : tick)); r.setAttribute("aria-selected", e === one); return r;
      })))), text("These count how often something happened, not how many people did it. Days are in UTC.", "soft"));
  }
  function bars(names, values, what) {
    const W = 1000, H = 220, L = 46, B = 26, T = 22, top = nice(Math.max(...values, 1)), step = (W - L) / values.length, y = (v) => T + (H - T - B) * (1 - v / top), day = (s) => new Intl.DateTimeFormat("en", { month: "short", day: "numeric", timeZone: "UTC" }).format(new Date(s + "T00:00Z"));
    const box = make("div", { className: "chart" }), tip = make("div", { id: "tip", hidden: true }), svg = draw("svg", { viewBox: `0 0 ${W} ${H}`, preserveAspectRatio: "none", role: "img", "aria-label": `${what} per day: ${names.map((n, i) => `${day(n)} ${values[i]}`).join(", ")}` });
    const label = (s, x, yy) => { const e = make("span", { className: "soft", textContent: s }); Object.assign(e.style, { position: "absolute", left: `${100 * x / W}%`, top: `${yy}px`, fontSize: "12px", transform: "translateX(-50%)", whiteSpace: "nowrap" }); return e; };
    const labels = []; for (const v of [0, top / 2, top]) if (Number.isInteger(v)) { svg.append(draw("line", { x1: L, x2: W, y1: y(v), y2: y(v) })); labels.push(label(v.toLocaleString("en"), 20, y(v) - 9)); }
    const every = Math.ceil(values.length / 7), wide = Math.min(step - 4, 46);
    values.forEach((v, i) => {
      const x = L + i * step + (step - wide) / 2, h = y(0) - y(v), r = Math.min(4, h), hit = draw("rect", { class: "hit", x: L + i * step, y: 0, width: step, height: H - B });
      hit.onmouseenter = () => { tip.textContent = `${day(names[i])}: ${v.toLocaleString("en")}`; tip.hidden = false; tip.style.left = `${100 * (x + wide / 2) / W}%`; tip.style.top = `${y(v) - 4}px`; }; hit.onmouseleave = () => { tip.hidden = true; };
      svg.append(hit); if (h > 0) svg.append(draw("path", { class: "bar", d: `M${x} ${y(0)}V${y(v) + r}q0 ${-r} ${r} ${-r}h${wide - 2 * r}q${r} 0 ${r} ${r}V${y(0)}z` }));
      if ((values.length - 1 - i) % every === 0) labels.push(label(day(names[i]), x + wide / 2, H - 20));
    });
    box.append(svg, ...labels, tip); return box;
  }
  function nice(n) { const p = 10 ** Math.floor(Math.log10(n)); return [1, 2, 4, 5, 10].map((k) => k * p).find((k) => k >= n) ?? 10 * p; }

  // ---- Team ----
  async function showTeam() {
    const mine = round; app = await ask("GET", here("")); if (mine !== round) return; const owner = app.role === "Owner";
    const change = (email, role) => async () => { await ask("POST", here("/members"), { email, role }); if (email === me.email && !role) location.hash = "#/"; else await showTeam(); };
    const invite = () => { const role = choose(ORDER.map((r) => [r, ROLES[r]]), "Editor"); dialog("Invite someone", "Make a link", async () => { const { link } = await ask("POST", here("/invites"), { role: role.value }); setTimeout(() => shareLink("Send this link", link, "It works once, for 7 days. Whoever opens it joins the team, so only send it to the person you mean.")); }, field("They", role)); };
    show(make("div", { className: "row" }, make("h1", { className: "grow", textContent: "Team" }), owner && make("button", { type: "button", className: "primary", textContent: "Invite someone", onclick: invite })), make("br"),
      card(make("table", {}, make("tbody", {}, app.members.map((m) => {
        const role = choose(ORDER.map((r) => [r, ROLES[r]]), m.role); role.setAttribute("aria-label", `Role of ${m.name}`); role.onchange = run(async () => { try { await change(m.email, role.value)(); } catch (x) { role.value = m.role; throw x; } });
        const out = m.email === me.email ? "Leave" : "Remove";
        return make("tr", {}, make("td", {}, make("b", { textContent: m.name }), make("div", { className: "soft", textContent: m.email })), make("td", {}, owner ? role : ROLES[m.role]), make("td", { className: "n" }, (owner || m.email === me.email) && make("button", { type: "button", className: "link", textContent: out, onclick: () => dialog(m.email === me.email ? "Leave this team?" : `Remove ${m.name}?`, out, change(m.email, null), text("They can be invited again.")) })));
      })))), may("Editor") && card(make("h2", { textContent: "Testers" }), text("These phones show drafts, before anyone else sees them. The id is the one your app gives as user, so let the app show it on a hidden page.", "soft"),
        app.testers.length ? make("ul", { className: "plain" }, app.testers.map((t) => make("li", { className: "row" }, make("span", { className: "grow" }, t.name, make("div", { className: "soft", textContent: t.id })), button("Remove", async () => { await ask("POST", here("/testers"), { name: t.name }); await showTeam(); }, "link")))) : null,
        button("Add a tester", async () => { const name = input({ required: true, maxLength: 60, placeholder: "Ann's phone" }), id = input({ required: true, minLength: 6, maxLength: 200 }); dialog("Add a tester", "Add", async () => { await ask("POST", here("/testers"), { name: name.value, id: id.value }); await showTeam(); }, field("Name", name), field("User id", id)); })),
      card(make("h2", { textContent: "What each role can do" }), text("Can look: see screens, flows, tests and events. Can review: also comment on drafts and approve them. Can edit: also change drafts. Can release: also decide what people see, and run tests. Owner: also the team and the settings.", "soft")));
  }

  // ---- Settings ----
  async function showSettings() {
    const mine = round; app = await ask("GET", here("")); if (mine !== round) return; const owner = app.role === "Owner";
    const code = `val portal = PortalClient(\n    client, "${app.url}", app = "${app.id}", key = "${app.key}",\n    scope, facts = { mapOf("platform" to "android", "app_version" to "2.4") },\n    user = { installId }, // an id that stays the same on this device\n)\nval config = WeftConfig(KtorTransport(client), analytics = portal::track, onProblem = portal::report)\nval router = Router(DocumentRepository(portal.screens), "${app.start ?? "home"}", scope, config, live = portal.live)\n\n// For Analytics, Crash reports, Remote config and In-app updates\nval services = portal.services(platform = "Android", build = 7)\nval settings = services.configuration()`;
    const parts = [make("h1", { textContent: "Settings" }), card(make("h2", { textContent: "Connect your app" }), text("Add weft-ktor and weft-compose, and paste this. The app then shows what you release here.", "soft"), make("pre", { textContent: code }), make("div", { className: "row" }, make("button", { type: "button", textContent: "Copy", onclick: async (e) => { await navigator.clipboard.writeText(code).catch(() => {}); e.target.textContent = "Copied"; } }),
      owner && make("button", { type: "button", textContent: "Change the key", onclick: () => dialog("Change the key?", "Change it", async () => { await ask("POST", here("/key")); await showSettings(); }, text("Copies of the app with the old key stop getting changes until they are updated. They keep showing the screens they have saved.")) })))];
    if (owner) {
      const name = input({ value: app.name, required: true, maxLength: 60 }), start = input({ value: app.start ?? "", placeholder: "home" }), ok = make("input", { type: "checkbox", checked: app.needsApproval }), slack = input({ type: "url", maxLength: 300, placeholder: app.slack ? "Connected. Paste another address to replace it." : "https://hooks.slack.com/services/..." }), noSlack = make("input", { type: "checkbox" }), facts = make("div"), rows = [];
      const add = (k = "", v = []) => { const n = input({ value: k, placeholder: "plan" }), values = input({ value: v.join(", "), placeholder: "Any value, or a list: free, plus" }), row = { n, values }; n.setAttribute("aria-label", "Name of the fact"); values.setAttribute("aria-label", "Its values"); values.className = "grow"; const e = make("div", { className: "row" }, n, values, make("button", { type: "button", className: "link", textContent: "Remove", onclick: () => { rows.splice(rows.indexOf(row), 1); e.remove(); } })); e.style.marginBottom = "8px"; rows.push(row); facts.append(e); }; for (const [k, v] of Object.entries(app.facts)) add(k, v);
      const said = make("span", { className: "good" }); said.setAttribute("role", "status");
      parts.push(card(make("form", { className: "form", onsubmit: run(async () => { said.textContent = ""; await ask("PUT", here("/settings"), { name: name.value, start: start.value.trim(), needsApproval: ok.checked, ...(noSlack.checked ? { slack: "" } : slack.value.trim() ? { slack: slack.value.trim() } : {}), facts: Object.fromEntries(rows.filter((r) => r.n.value.trim()).map((r) => [r.n.value.trim(), r.values.value.split(",").map((v) => v.trim()).filter(Boolean)])) }); await list(); if (noSlack.checked || slack.value.trim()) { await showSettings(); return; } said.textContent = "Saved"; }) }, field("Name", name), field("First screen", start, "Where the app starts. Flows begins there."), make("label", { className: "tick" }, ok, "Someone else has to approve a draft before it is released"),
        field("Slack", slack, "Tells a channel about releases, and when one is taken back because of problems. Make an incoming webhook in Slack and paste its address."), app.slack && make("label", { className: "tick" }, noSlack, "Disconnect Slack"),
        make("h2", { textContent: "What releases can be aimed at" }), text("Your app sends these facts about the person using it. A list of values helps to avoid typing mistakes.", "soft"), facts, make("div", {}, make("button", { type: "button", className: "link", textContent: "Add a fact", onclick: () => add() })), make("div", { className: "row" }, make("button", { className: "primary", textContent: "Save" }), said))),
        card(make("h2", { textContent: app.closed ? "This app is closed" : "Close this app" }), text(app.closed ? "It gets no screens, and nobody can change it. Nothing was deleted." : "It stops getting screens, and nobody can change it. Nothing is deleted, and you can open it again.", "soft"),
          make("button", { type: "button", className: app.closed ? "" : "danger", textContent: app.closed ? "Open it again" : "Close", onclick: () => dialog(app.closed ? "Open it again?" : `Close ${app.name}?`, app.closed ? "Open it" : "Close it", async () => { await ask("POST", here("/closed"), { closed: !app.closed }); await showSettings(); }, text(app.closed ? "It gets its screens again." : "People who use the app now only see what their phone has saved.")) })));
    }
    show(...parts);
  }

  // ---- Your account ----
  async function showAccount() {
    const mine = round, all = me.admin ? (await ask("GET", "accounts")).accounts : null; if (mine !== round) return;
    const old = secret("current-password"), next = secret("new-password"), said = make("span", { className: "good" }); said.setAttribute("role", "status");
    show(make("h1", { textContent: me.name }), text(me.email, "soft"), card(make("form", { className: "form", onsubmit: run(async () => { said.textContent = ""; await ask("POST", "password", { old: old.value, new: next.value }); old.value = next.value = ""; said.textContent = "Changed. Other devices are signed out."; }) }, make("h2", { textContent: "Change your password" }), field("Current password", old), field("New password", next, "At least 10 characters. A few words are fine."), make("div", { className: "row" }, make("button", { className: "primary", textContent: "Change" }), said))),
      all && card(make("h2", { textContent: "Everyone with an account" }), text("You set this portal up, so you can help someone who forgot their password.", "soft"), make("table", {}, make("tbody", {}, all.map((a) => make("tr", {}, make("td", {}, a.name, make("div", { className: "soft", textContent: a.email })), make("td", { className: "n" }, button("New password link", async () => { const { link } = await ask("POST", "accounts/reset", { email: a.email }); shareLink("Send this link", link, `With it, ${a.name} chooses a new password. It works once, for one day. Whoever opens it gets into the account, so only send it to ${a.name}.`); }, "link"), " ", a.email !== me.email && button("Delete", async () => dialog(`Delete the account of ${a.name}?`, "Delete", async () => { await ask("POST", "accounts/delete", { email: a.email }); await showAccount(); }, text("They leave all teams. What they did stays in the history, under their address. This cannot be undone.")), "link"))))))),
      !me.admin && card(make("h2", { textContent: "Delete your account" }), text("You leave all teams. What you did stays in the history, under your address.", "soft"), button("Delete my account", async () => { const password = secret("current-password"); dialog("Delete your account?", "Delete", async () => { await ask("POST", "accounts/delete", { email: me.email, password: password.value }); app = null; await inside(); }, text("This cannot be undone."), field("Password", password)); }, "danger")));
  }

  // ---- Which page ----
  function show(...parts) { $("frame").hidden = true; $("page").hidden = false; $("page").replaceChildren(...parts.flat().filter(Boolean)); }
  const TABS = [["screens", "Screens"], ["flows", "Flows", showFlow], ["tests", "A/B tests", showTests], ["events", "Events", showEvents], ["team", "Team", showTeam], ["settings", "Settings", showSettings]];
  async function list() { ({ apps } = await ask("GET", "apps")); $("switch").replaceChildren(...apps.map((a) => new Option(a.name, a.id))); if (app) $("switch").value = app.id; }
  $("switch").onchange = () => { location.hash = `#/apps/${at($("switch").value)}/screens`; };
  async function open() {
    const mine = ++round, [kind, name, tab = "screens", part] = location.hash.replace(/^#\/?/, "").split("/").map(decodeURIComponent); notice(); if ($("dialog").open) $("dialog").close();
    try {
      const state = await ask("GET", "me"); if (mine !== round) return; me = state.me ?? null;
      $("who").replaceChildren(...(me ? [make("a", { href: "#/account", textContent: me.name }), button("Sign out", async () => { await ask("POST", "sign-out"); $("frame").removeAttribute("src"); app = null; await inside(); }, "link")] : []));
      const inApp = me && kind === "apps" && name; $("tabs").replaceChildren(); $("switch").hidden = !inApp;
      if (kind === "link") return await link(name, me, state.signUp);
      if (state.setup) { const code = input({ required: true, placeholder: "XXXX-XXXX-XXXX-XXXX" }); return newAccount("setup", "Set up this portal", "Make the first account. The server printed a code when it started, which shows that this is your server.", { code }, "#/", field("Code", code)); }
      if (!me) return signIn(state.signUp, location.hash.length > 2 ? location.hash : null);
      if (kind === "account") return await showAccount();
      if (!inApp) { app = null; document.title = "Weft portal"; return await showApps(); }
      if (app?.id !== name) { app = await ask("GET", "apps/" + at(name)); picked = event = null; await list(); if (mine !== round) return; }
      document.title = `${app.name} · Weft portal`; $("switch").value = app.id;
      $("tabs").replaceChildren(...TABS.map(([id, label]) => { const a = make("a", { href: `#/apps/${at(app.id)}/${id}`, textContent: label }); if (id === tab) a.setAttribute("aria-current", "page"); return a; }));
      const work = TABS.find(([id]) => id === tab)?.[2]; if (work) return await work();
      // The dashboard saves before it leaves a screen, so its frame only moves; it never starts over within one app.
      const frame = $("frame"), base = `apps/${at(app.id)}/screens/`, hash = "#/" + (part ? at(part) : ""); $("page").hidden = true; frame.hidden = false;
      if (!frame.src.includes("/" + base)) frame.src = base + hash; else if (part) frame.contentWindow.location.hash = hash;
    } catch (x) { if (mine !== round) return; if (x.status === 401) { me = null; signIn(false); } else { show(card(text(x.message), make("a", { href: "#/", textContent: "Your apps" }))); } }
  }
  addEventListener("hashchange", open);
  open();
})();
