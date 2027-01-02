"use strict";
// Accounts, apps and what belongs to them. Screens are edited in the dashboard's page, in a frame. The server checks every permission again.
(() => {
  const $ = (id) => document.getElementById(id);
  const make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids.flat().filter((k) => k != null && k !== false)); return e; };
  const SVG = "http://www.w3.org/2000/svg";
  const draw = (tag, attributes, ...kids) => { const e = document.createElementNS(SVG, tag); for (const [k, v] of Object.entries(attributes)) e.setAttribute(k, v); e.append(...kids); return e; };
  let me = null, app = null, apps = [], round = 0, google = false, github = false;
  const charts = weftCharts(make, draw), docs = weftDocs(make), templates = weftTemplates(), designs = weftDesign(make), pictures = weftPictures(make, charts.still);
  /** The public pages, as this visitor sees them. */
  const site = () => weftSite(make, me ? null : opened, charts, pictures, { now: () => look, set: (name) => { look = name; turn(); } });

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
  const ICONS = { shared: "M12 3l4 4-4 4-4-4zM5 10l4 4-4 4-4-4zM19 10l4 4-4 4-4-4zM12 15l3 3-3 3-3-3z", back: "M19 12H5M11 6l-6 6 6 6", lock: "M6 11h12v9H6zM9 11V8a3 3 0 0 1 6 0v3", devices: "M4 5h16v11H4zM8 20h8", mail: "M4 6h16v12H4zM4 7l8 6 8-6", payments: "M3 7a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM3 10h18M7 15h4", ai: "M11 4l1.800 5.200L18 11l-5.200 1.800L11 18l-1.800-5.200L4 11l5.200-1.800zM18.500 15l.8 2.200 2.200.8-2.200.8-.8 2.200-.8-2.200-2.200-.8 2.200-.8z", design: "M12 3a9 9 0 1 0 0 18c1.2 0 2-.8 2-1.800 0-1.200-1-1.500-1-2.500 0-.9.700-1.700 1.700-1.700H17a4 4 0 0 0 4-4c0-4.500-4-8-9-8zM7.500 11.500h.01M10 7.500h.01M14.500 7.500h.01", next: "M9 5l7 7-7 7", overview: "M4 4h7v7H4zM13 4h7v4h-7zM13 11h7v9h-7zM4 14h7v6H4z", screens: "M7 3h10a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM11 18h2", flows: "M4 4h6v6H4zM14 14h6v6h-6zM10 7h4a3 3 0 0 1 3 3v4", releases: "M12 15V3M7.5 7.5 12 3l4.5 4.5M4 14v5a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5", tests: "M9 3h6M10 3v7l-5 9a1.4 1.4 0 0 0 1.3 2h11.4a1.4 1.4 0 0 0 1.3-2l-5-9V3M8 15h8",
    analytics: "M4 20v-8M10 20V4M16 20v-6M3 20h18", events: "M3 12h4l3-8 4 16 3-8h4", problems: "M12 4 2.5 20h19zM12 10v4M12 17v.2", crashes: "M8 10h8v5a4 4 0 0 1-8 0zM9 10a3 3 0 0 1 6 0M4 7l4 4M20 7l-4 4M3 14h5M16 14h5M5 21l4-4M19 21l-4-4", config: "M4 7h9M17 7h3M4 17h3M11 17h9M15 5v4M9 15v4", updates: "M12 3v11M7.5 10l4.5 4.5 4.5-4.5M4 20h16",
    team: "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM2.5 20a6.5 6.5 0 0 1 13 0M16 4.3a3.5 3.5 0 0 1 0 6.4M18 14.5a6.5 6.5 0 0 1 3.5 5.5", activity: "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 7v5l3 2", inbox: "M5 17h14l-2-3V9a5 5 0 0 0-10 0v5zM10 20h4", api: "M8 7l-5 5 5 5M16 7l5 5-5 5M14 4l-4 16", settings: "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1", preferences: "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0", plus: "M12 5v14M5 12h14" };
  const icon = (name) => draw("svg", { class: "icon", viewBox: "0 0 24 24", width: 18, height: 18, "aria-hidden": "true" }, draw("path", { d: ICONS[name] }));
  /** A person or a project as a small sign: the first letters, in a color that stays the same. */
  const sign = (name, className = "", photo) => {
    if (photo) { const e = make("span", { className: `sign ${className}` }, make("img", { src: photo, alt: "", loading: "lazy" })); e.setAttribute("aria-hidden", "true"); return e; }
    const e = make("span", { className: `sign ${className}`, textContent: name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => [...w][0]).join("").toUpperCase() }); e.setAttribute("aria-hidden", "true"); e.dataset.tone = [...name].reduce((n, c) => (n * 31 + c.codePointAt(0)) % 6, 7); return e; };
  /** The top of a page: what it is, what it is for, and what one can do. */
  const head = (title, about, ...acts) => make("div", { className: "page-head" }, make("div", {}, make("h1", { textContent: title }), about && text(about, "soft")), acts.some(Boolean) && make("div", { className: "row" }, acts));
  /** What a page says while there is nothing on it. */
  const empty = (name, title, about, ...acts) => make("section", { className: "card empty" }, icon(name), make("h2", { textContent: title }), text(about, "soft"), acts.some(Boolean) && make("div", { className: "row" }, acts));
  /** A setting: what it is on the left, the setting itself on the right. */
  const part = (title, about, ...kids) => make("section", { className: "card part-of" }, make("div", {}, make("h2", { textContent: title }), about && text(about, "soft")), make("div", {}, ...kids));
  const word = (s) => s.replaceAll("_", " "), count = (n, one, many = one + "s") => `${n.toLocaleString("en")} ${n === 1 ? one : many}`;
  const when = (t) => new Intl.DateTimeFormat(undefined, { dateStyle: "medium" }).format(t);
  const ROLES = { Viewer: "Can look", Reviewer: "Can review", Editor: "Can edit", Releaser: "Can release", Owner: "Owner" }, ORDER = Object.keys(ROLES);
  const may = (role) => ORDER.indexOf(app.role) >= ORDER.indexOf(role) && !app.closed;

  /** Asks in a dialog. It stays open, with the reason, until [work] succeeds. */
  function dialog(title, yes, work, ...fields) {
    const d = $("dialog"); d.className = ""; $("dialog-title").textContent = title; $("dialog-yes").textContent = yes; $("dialog-yes").hidden = !work; $("dialog-no").textContent = work ? "Cancel" : "Close"; $("dialog-say").textContent = ""; $("dialog-body").replaceChildren(...fields.filter(Boolean));
    $("dialog-form").onsubmit = async (e) => { e.preventDefault(); if (!work) return d.close(); $("dialog-yes").disabled = true; $("dialog-say").textContent = ""; try { await work(); d.close(); } catch (x) { $("dialog-say").textContent = x.message; } finally { $("dialog-yes").disabled = false; } };
    $("dialog-no").onclick = () => d.close(); if (!d.open) d.showModal(); d.querySelector("input, select, textarea")?.focus();
  }
  const text = (s, className = "") => make("p", { className, textContent: s });
  function shareLink(title, link, hint, what = "Link") { const box = input({ value: link, readOnly: true }); box.setAttribute("aria-label", what); $("dialog").close(); dialog(title, "", null, text(hint), box, make("div", { className: "row" }, make("button", { type: "button", textContent: "Copy", onclick: async (e) => { try { await navigator.clipboard.writeText(link); e.target.textContent = "Copied"; } catch { box.select(); } } }))); }

  // ---- The door ----
  function door(title, hint, yes, work, fields, ...more) {
    const say = make("p", { className: "bad" }); say.setAttribute("role", "alert"); say.hidden = true;
    const form = make("form", { onsubmit: async (e) => { e.preventDefault(); const b = form.querySelector(".primary"); b.disabled = true; say.hidden = true; try { await work(); } catch (x) { say.textContent = x.message; say.hidden = false; } finally { b.disabled = false; } } }, fields, say, make("button", { className: "primary", textContent: yes }));
    show(make("div", { className: "card door" }, make("h1", { textContent: title }), hint && text(hint, "soft"), form, ...more)); form.querySelector("input")?.focus();
  }
  const viaGoogle = (query = "", label = "Continue with Google") => google && make("div", { className: "or" }, make("a", { className: "google", href: "auth/google" + query }, googleMark(), label), make("span", { textContent: "or" }));
  function googleMark() { return draw("svg", { viewBox: "0 0 48 48", width: 20, height: 20, "aria-hidden": "true" }, draw("path", { fill: "#EA4335", d: "M24 9.5c3.5 0 6.7 1.2 9.2 3.6l6.8-6.8C35.9 2.4 30.5 0 24 0 14.6 0 6.5 5.4 2.6 13.2l8 6.2C12.4 13.7 17.7 9.5 24 9.5z" }), draw("path", { fill: "#4285F4", d: "M47 24.6c0-1.6-.2-3.1-.4-4.6H24v9h12.9c-.6 3-2.3 5.5-4.8 7.2l7.7 6C44.4 38 47 31.8 47 24.6z" }), draw("path", { fill: "#FBBC05", d: "M10.5 28.6c-.5-1.5-.8-3-.8-4.6s.3-3.1.8-4.6l-8-6.2C.9 16.5 0 20.1 0 24s.9 7.5 2.6 10.8l7.9-6.2z" }), draw("path", { fill: "#34A853", d: "M24 48c6.5 0 11.9-2.1 15.9-5.8l-7.7-6c-2.2 1.5-4.9 2.3-8.2 2.3-6.3 0-11.6-4.2-13.5-9.9l-8 6.2C6.5 42.6 14.6 48 24 48z" })); }
  const GOOGLE = { cancelled: "You stopped before Google was done. Nothing was changed.", failed: "Google did not confirm who you are. Try again in a moment.", again: "This attempt is too old, or it began in another browser. Try again.", exists: "There is already an account with this address. Sign in with your password, and connect Google under your name.", invitation: "You need an invitation. Ask someone on the team for a link, open it, and choose Google there.", busy: "Many people are making an account right now. Try again in 15 minutes.", link: "This invitation does not work any more. Ask for a new link.", taken: "Another account already uses this Google account." };
  const mail = () => input({ type: "email", autocomplete: "username", required: true }), secret = (kind) => input({ type: "password", autocomplete: kind, required: true, minLength: kind === "new-password" ? 10 : 0 });
  const before = (e) => { if (e) $("page").querySelector("form").before(e); };
  const inside = async (hash = "#/") => { me = null; if (location.hash === hash) await open(); else location.hash = hash; };
  function signIn(signUp, back) {
    const email = mail(), password = secret("current-password");
    door("Sign in", null, "Sign in", async () => { await ask("POST", "sign-in", { email: email.value, password: password.value }); await inside(back ?? "#/"); if (back) open(); }, [field("Email", email), field("Password", password)],
      make("p", { className: "soft" }, make("br"), make("a", { href: "#/forgot", textContent: "Forgot your password?" }), make("br"), "New here? ", signUp ? make("a", { href: "#/sign-up", textContent: "Make an account" }) : "Ask someone who has an account for an invitation."));
    before(viaGoogle());
    before(github && make("a",{className:"google",href:"auth/github",textContent:"Sign in with GitHub"}));
  }
  function newAccount(path, title, hint, extra = {}, after = "#/", ...fields) {
    const name = input({ autocomplete: "name", required: true, maxLength: 80 }), email = mail(), password = secret("new-password");
    door(title, hint, "Make the account", async () => { await ask("POST", path, { name: name.value, email: email.value, password: password.value, ...Object.fromEntries(Object.entries(extra).map(([k, v]) => [k, v.value ?? v])) }); await inside(after); }, [...fields, field("Your name", name), field("Email", email), field("Password", password, "At least 10 characters. A few words are fine.")]);
    if (path === "sign-up") before(viaGoogle(extra.invite ? "?invite=" + at(extra.invite) : ""));
  }
  const doorLink = (say, label) => make("p", { className: "soft" }, make("br"), say + " ", make("a", { href: "#/sign-in", textContent: label }));
  function signUpPage(signUp) {
    if (!signUp) return show(make("div", { className: "card door" }, make("h1", { textContent: "You need an invitation" }), text("Accounts on this portal are by invitation. Ask someone on the team for a link: an owner makes one on the project's Team page.", "soft"), doorLink("Have an account?", "Sign in")));
    newAccount("sign-up", "Make an account", "You can make your own projects right away.", {}, "#/welcome");
    $("page").firstChild.append(doorLink("Have an account?", "Sign in"));
  }
  function forgotPage(mailed) {
    if (!mailed) return show(make("div", { className: "card door" }, make("h1", { textContent: "Forgot your password?" }), text("This portal sends no email. Ask the person who set it up for a new password link. They find it under their own name, next to your account.", "soft"), text("The link works once, for one day.", "soft"), doorLink("Remembered it?", "Sign in")));
    const email = mail();
    door("Forgot your password?", "Enter your address, and we send you a link to choose a new one.", "Send the link", async () => {
      await ask("POST", "forgot", { email: email.value }); const h = make("h1", { textContent: "Look in your mailbox", tabIndex: -1 });
      show(make("div", { className: "card door" }, h, text(`If there is an account with ${email.value}, a link is on its way. It works once, for one hour.`, "soft"), text("Nothing after a few minutes? Look in your spam folder, or check the address.", "soft"), make("p", {}, button("Use another address", () => forgotPage(true), "link")), doorLink("Remembered it?", "Sign in"))); h.focus();
    }, [field("Email", email)], doorLink("Remembered it?", "Sign in"));
  }
  async function link(token, user, signUp) {
    const t = await ask("GET", "links/" + at(token));
    if (t.confirm) return door("Confirm your address", `Is ${t.email} yours?`, "Yes, confirm it", async () => {
      await ask("POST", "links/" + at(token)); if (me) me.unconfirmed = false; nudge(); const h = make("h1", { textContent: "Your address is confirmed", tabIndex: -1 });
      show(make("div", { className: "card door" }, h, text("From now on you can choose a new password by email if you forget yours.", "soft"), make("p", {}, make("a", { className: "cta", href: user ? "#/" : "#/sign-in", textContent: user ? "Your projects" : "Sign in" })))); h.focus();
    }, []);
    if (t.email) { const password = secret("new-password"); return door("Choose a new password", `For ${t.email}.`, "Save and sign in", async () => { await ask("POST", "links/" + at(token), { password: password.value }); await inside(); }, [field("New password", password, "At least 10 characters. A few words are fine.")]); }
    const about = `${t.by} invites you to ${t.app}. Your role: ${ROLES[t.role].toLowerCase()}.`;
    if (user) return door(`Join ${t.app}`, about, "Join", async () => { const { app } = await ask("POST", "links/" + at(token)); await inside(`#/apps/${at(app)}`); }, []);
    newAccount("sign-up", `Join ${t.app}`, about, { invite: token });
    $("page").firstChild.append(make("p", {}, make("br"), button("I already have an account", () => signIn(false, "#/link/" + token), "link")));
  }

  const PLACES = [["android", "Android"], ["ios", "iOS"], ["desktop", "Desktop"], ["web", "Web"]], placeNames = (list) => PLACES.filter(([k]) => list?.includes(k)).map(([, n]) => n);
  /** Boxes to tick, and what is ticked. */
  function placesOf(now) { const all = PLACES.map(([k, label]) => [k, make("input", { type: "checkbox", checked: now.includes(k) }), label]), e = make("fieldset", { className: "places" }, make("legend", { textContent: "Where it runs" }), all.map(([, box, label]) => make("label", { className: "tick" }, box, label))); return [e, () => all.filter(([, box]) => box.checked).map(([k]) => k)]; }

  // ---- All projects ----
  async function showApps() {
    const mine = round; ({ apps } = await ask("GET", "apps")); if (mine !== round) return;
    if (!apps.length && !skipped) { location.replace("#/welcome"); return; }
    show(...projects.page(apps, me, () => mine === round));
  }

  // ---- The first steps ----
  let skipped = false;
  const wanted = (id) => { try { if (id === undefined) return sessionStorage.getItem("weft.template"); if (id) sessionStorage.setItem("weft.template", id); else sessionStorage.removeItem("weft.template"); } catch { /* not kept */ } return null; };
  /** The dashboard in the frame offers these in its New screen window. */
  window.weftStarts = { all: templates.all, documentOf: templates.documentOf, picture: (id) => new URL(`pictures/t-${id}${document.documentElement.dataset.look === "dark" ? "-dark" : ""}.webp`, document.baseURI).href };
  /** Saves [t] as a draft of [project], under a name that is free, and returns that name. */
  async function plant(project, t, wish) {
    const api = (method, path, body) => ask(method, path, body, `apps/${at(project)}/screens/api/`, "Weft-Dashboard"), taken = new Set((await ask("GET", `apps/${at(project)}/flow`)).screens.map((s) => s.id));
    let id = wish; for (let n = 2; taken.has(id); n++) id = `${wish}-${n}`;
    const { version } = await api("PUT", `screens/${at(id)}/draft`, { text: JSON.stringify(templates.documentOf(t, id), null, 2), version: 0 }); return { id, version, api };
  }
  const copier = (what) => make("button", { type: "button", textContent: "Copy", onclick: async (e) => { try { await navigator.clipboard.writeText(what()); e.target.textContent = "Copied"; } catch { e.target.textContent = "Select it to copy"; } } });
  /** The code that connects an app to project [a]. */
  const snippet = (a, platform) => `val portal = PortalClient(\n    client, "${a.url}", app = "${a.id}", key = "${a.key}",\n    scope, facts = { mapOf("platform" to "${platform.toLowerCase()}", "app_version" to "2.4") },\n    user = { installId }, // an id that stays the same on this device\n)\nval config = WeftConfig(KtorTransport(client), analytics = portal::track, onProblem = portal::report)\nval router = Router(DocumentRepository(portal.screens), "${a.start ?? "home"}", scope, config, live = portal.live)\n\n// For Analytics, Crash reports, Remote config and In-app updates\nval services = portal.services(platform = "${platform}", build = 7)\nval settings = services.configuration()`;
  const projects = weftProjects({ make, draw, charts, icon, sign, input, choose, field, text, ask, at, dialog, count, ago, placeNames, placesOf, plant, templates, pictures, notice, ROLES });
  const welcome = weftWelcome({ make, draw, pictures, templates, site, ask, run, button, text, field, input, copier, snippet, plant, wanted, notice, show, me: () => me, skip: () => { skipped = true; location.hash = "#/"; } });

  // ---- Templates, components and the documentation ----
  async function useTemplate(t) {
    if (!me) { wanted(t.id); location.hash = "#/sign-up"; return; }
    const mine = ({ apps } = await ask("GET", "apps")).apps.filter((a) => ORDER.indexOf(a.role) >= ORDER.indexOf("Editor") && !a.closed); if (!mine.length) { wanted(t.id); skipped = false; location.hash = "#/welcome"; return; }
    const project = choose(mine.map((a) => [a.id, a.name]), app?.id ?? mine[0].id), name = input({ value: t.id, required: true, maxLength: 100, pattern: "[A-Za-z0-9_\\-][A-Za-z0-9._\\-]*", title: "Letters, digits, dots, dashes and underscores" });
    dialog(`Use “${t.name}”`, "Make a draft", async () => { const { id } = await plant(project.value, t, name.value.trim()); location.hash = `#/apps/${at(project.value)}/screens/${at(id)}`; }, field("Project", project), field("Name of the screen", name, "If it is taken, a number is added."));
  }
  function showTemplate(t) {
    const link = "#/templates/" + t.id, film = pictures.film("t-" + t.id, `The template ${t.name} on a phone`, { width: 320, height: 560 }), parts = new Set(); (function walk(n) { parts.add(n.type); [...(n.children ?? []), ...Object.values(n.slots ?? {})].forEach(walk); })(t.root);
    dialog(t.name, "", null, make("div", { className: "closer" }, film, make("div", {}, text(t.about), make("h3", { textContent: "State bindings" }),
      text(Object.keys(t.state ?? {}).join(", ") || "No initial state needed", "soft"),
      make("h3", { textContent: "Made of" }), make("p", { className: "props" }, [...parts].map((x) => make("a", { href: "#/components/" + x, textContent: x }))), text("These are built-in parts, so it works in any app that has Weft.", "soft small"), make("button", { type: "button", className: "primary", textContent: "Use this", onclick: () => { $("dialog").close(); run(() => useTemplate(t))(); } }))));
    $("dialog").className = "part-dialog template-dialog"; history.replaceState(null, "", link); $("dialog").addEventListener("close", () => { if (location.hash === link) history.replaceState(null, "", "#/templates"); }, { once: true });
  }
  function marketplace(selected) {
    const covers = {"E-commerce":"fieldwork","Fintech":"ledger","Food delivery":"saffron",
      "Fitness":"stride","Social":"circle","Travel":"harbour", "Learning":"stride",
      "Appointments":"harbour","Rentals":"fieldwork","Events":"circle","Home services":"harbour",
      "Wellness":"stride","Logistics":"saffron","Community":"circle","Subscriptions":"fieldwork",
      "Outdoors":"harbour","Media":"circle","Operations":"ledger"};
    function install(k) {
      const slug = "kit-" + k.name.toLowerCase();
      const frame = make("iframe", {className:"kit-player", title:k.name+" interactive preview"});
      const routes = choose(k.screens.map((screen,i) => [screen.id,k.steps[i]]));
      const theme = choose([["light","Light"],["dark","Dark"]]);
      const paint = () => {
        const screen = k.screens.find(screen => screen.id === routes.value);
        if (screen) frame.contentWindow?.postMessage({weft:"open",text:JSON.stringify(screen.document),
          platform:"ios",dark:theme.value==="dark",edit:false},location.origin);
      };
      const stack = [];
      const receive = event => {
        if (event.origin !== location.origin || event.source !== frame.contentWindow) return;
        const action = event.data;
        if (action?.weft === "ready") paint();
        if (action?.weft === "navigate" && k.screens.some(screen => screen.id === action.route)) {
          if (action.route === "home") stack.length = 0;
          else stack.push(routes.value);
          routes.value = action.route;
          paint();
        }
        if (action?.weft === "back" && stack.length) {
          routes.value = stack.pop();
          paint();
        }
      };
      routes.onchange = () => { stack.length = 0; paint(); };
      theme.onchange = () => frame.contentWindow?.postMessage({weft:"dark",on:theme.value==="dark"},location.origin);
      window.addEventListener("message",receive);
      const dialogElement = $("dialog");
      const cleanup = () => {
        if (dialogElement.open && dialogElement.contains(frame)) return;
        window.removeEventListener("message",receive);
        dialogElement.removeEventListener("close",cleanup);
        frame.remove();
      };
      dialogElement.addEventListener("close",cleanup);
      frame.src = "kit-preview/index.html?embed=1&compare=1&bare=1&kit=1";
      const preview = make("section",{className:"kit-preview"},
        make("div",{className:"kit-controls"},field("Screen",routes),field("Theme",theme)),frame,
        make("a",{href:"#/templates/"+at(slug),textContent:"Link to this kit"}));
      const name = input({required:true,maxLength:60,value:k.name});
      dialog(k.name + " · " + k.category, me ? "Create starter project" : "Sign in", async () => {
        if (!me) { $("dialog").close(); signIn(false,"#/templates/"+at(slug)); return; }
        const {id} = await ask("POST","apps",{name:name.value.trim(),platforms:["android","ios","web"]});
        const route = "#/apps/" + at(id);
        try {
          const result = await ask("POST","import",{weft:"screens",version:1,screens:k.screens},
            "apps/" + at(id) + "/screens/api/","Weft-Dashboard");
          if (!result.screens?.every(s => s.saved) || result.screens.length !== k.screens.length) throw Error("Incomplete import");
        } catch (e) {
          $("dialog-body").replaceChildren(text("Project created. " + e.message),make("a",{href:route,textContent:"Inspect drafts"}));
          $("dialog-yes").hidden = true; return Promise.reject(Error("Check the project before trying again."));
        }
        location.hash = route + "/flows";
      }, preview, text(k.steps.join(" → ")), me && field("New project",name),
        text("Four linked drafts with sample data, entrance motion and both themes. No real transactions."),
        make("h3",{textContent:"Connect the SDK"}),
        text("Open Settings and copy the PortalClient snippet into your shared module. Route by screen ID, starting at home. Connect " + k.bindings + " before release."),
        make("h3",{textContent:"Required bindings before release"}),
        text(k.bindings),
        make("a",{href:"#/docs/workflows",textContent:"SDK integration guide"}),
        text("Use On a phone to preview drafts. Release destinations before home.", "soft"));
      $("dialog").classList.add("kit-dialog");
    }
    const kits = weftKits(), grid = make("div",{className:"kit-grid"});
    const search = input({type:"search",placeholder:"Search apps, screens or services",ariaLabel:"Search starter kits"});
    const category = choose([["","All categories"],...Array.from(new Set(kits.map(k=>k.category))).sort().map(c=>[c,c])]);
    category.setAttribute("aria-label","Starter category");
    const count = make("span",{role:"status",className:"soft"});
    let limit = 12;
    const more = button("Show more kits",()=>{limit+=12; render();});
    function render() {
      const matches = kits.filter(k=>(!category.value || k.category===category.value) &&
        [k.name,k.category,k.item,...k.steps].join(" ").toLowerCase().includes(search.value.trim().toLowerCase()));
      count.textContent = matches.length ? Math.min(matches.length,limit)+" of "+matches.length+" kits" : "No matches. Try another search or category.";
      more.hidden = matches.length<=limit;
      grid.replaceChildren(...matches.slice(0,limit).map(k=>{
        const sample = make("div",{className:"kit-sample"},make("small",{textContent:k.category}),make("strong",{textContent:k.item}),make("span",{textContent:k.value}));
        sample.style.setProperty("--kit",k.light); sample.style.setProperty("--night",k.dark);
        const cover = covers[k.category];
        const image = cover && make("img",{className:"kit-cover",src:"pictures/k-"+cover+".png",
          loading:"lazy",alt:cover === k.name.toLowerCase() ? k.name+" app preview" : ""});
        return make("article",{},image,sample,make("h3",{textContent:k.name}),text(k.steps.join(" → "), "soft"),button("Explore " + k.name,()=>install(k),"primary"));
      }));
    }
    search.oninput = category.onchange = ()=>{limit=12; render();};
    render();
    const picked = kits.find(k => "kit-" + k.name.toLowerCase() === selected);
    if (picked) install(picked);
    return make("section",{className:"band",id:"starter-kits"},make("div",{className:"inner"},
      make("h2",{textContent:"App starter kits"}),text(kits.length+" apps with four connected screens each. Start with editable sample data.", "soft"),
      make("div",{className:"kit-tools"},search,category,count),grid,more));
  }
  const showTemplates = (id) => { const [hero,...rest] = site().templates(templates, (t) => run(() => useTemplate(t)), showTemplate); show(hero, marketplace(id), ...rest); $("page").classList.add("site"); arrive($("page")); const t = templates.all.find((x) => x.id === id); if (t) showTemplate(t); };
  /** What people call a component elsewhere. */
  const ALSO = { toggle: "switch", pager: "carousel slider pages swipe", progress: "spinner loading loader", skeleton: "loading shimmer", banner: "alert notice message", dropdown: "select picker menu combobox", segmented: "button group", chips: "filter tags", quantity: "stepper counter plus minus", stepper: "wizard steps", textField: "input text box email password", box: "stack overlay", fab: "floating action button", listItem: "row cell", lazyColumn: "list recycler", lazyRow: "carousel horizontal list", grid: "gallery", image: "photo picture", accordion: "collapse expand faq disclosure", drawer: "side menu hamburger", tooltip: "hint popover", rating: "stars review", otp: "pin code", lottie: "animation", confetti: "celebrate animation", chart: "graph line bar pie donut area", sparkline: "graph trend", stat: "kpi number metric", emptyState: "placeholder blank", signature: "sign draw", filePicker: "upload attachment photo", bottomBar: "tab bar navigation", topBar: "app bar toolbar header", divider: "line separator", spacer: "gap", beforeAfter: "compare slider", chatBubble: "message conversation", timeline: "history steps tracking", animatedNumber: "counter animation", typewriter: "animation", marquee: "ticker animation", countdown: "timer", flipCard: "animation turn", poll: "vote survey", matrix: "survey likert", feedbackScale: "nps survey", dateRange: "calendar", datePicker: "calendar", maskedField: "phone card number format", reorderable: "drag sort", swipe: "archive delete gesture", pullToRefresh: "reload gesture", zoomable: "pinch", checkbox: "tick", radioGroup: "option", search: "find query", heatmap: "graph", radar: "graph spider", scatter: "graph bubble", funnel: "graph conversion", gauge: "graph meter dial", candlestick: "graph stocks" };
  function showPart(c, look) {
    const link = "#/components/" + c.name, names = (title, list, must) => list.length ? make("div", {}, make("h3", { textContent: title }), make("p", { className: "props" }, list.map((x) => make("code", { textContent: x.replace("*", ""), className: must && x.endsWith("*") ? "must" : "" })))) : null, alt = `Example of ${c.name}`;
    dialog(c.name, "", null, look?.film ? pictures.film(c.name, alt) : pictures.image(c.name, alt), text(c.about), names("Props", c.props, true), c.props.some((x) => x.endsWith("*")) && text("Props with a dot are required.", "soft small"), names("Events", c.events), names("Slots", c.slots), make("p", {}, make("a", { href: "#/docs/components", textContent: "All of them in the docs" })));
    $("dialog").className = "part-dialog"; history.replaceState(null, "", link); $("dialog").addEventListener("close", () => { if (location.hash === link) history.replaceState(null, "", "#/components"); }, { once: true });
  }
  async function showComponents(name) {
    const mine = round, [all, looks] = await Promise.all([docs.components(), pictures.index()]); if (mine !== round) return;
    const GROUPS = [...new Set(["Layout", "Navigation", "Text and media", "Buttons", "Input", "Charts and data", "Feedback", "Social", ...Object.values(looks).map(look=>look.group)])], groupOf = (c) => looks[c.name]?.group ?? "Layout"; let group = "", hits = [];
    const q = input({ id: "component-search", type: "search", placeholder: "Search by name or by what it does", spellcheck: false, enterKeyHint: "search" }); q.setAttribute("aria-label", `Search ${all.length} components`);
    const said = make("span", { className: "found" }), clear = make("button", { type: "button", className: "clear", textContent: "Clear" }), chips = make("div", { className: "kinds" }), list = make("div", { className: "shelf" }); said.setAttribute("role", "status"); chips.setAttribute("role", "group"); chips.setAttribute("aria-label", "Kind of component");
    const score = (c, w) => { const n = c.name.toLowerCase(), spaced = c.name.replace(/[A-Z]/g, " $&").toLowerCase(), also = (ALSO[c.name] ?? "").split(" "); let sum = 0; for (const x of w) { const s = n === x ? 100 : n.startsWith(x) ? 60 : spaced.includes(" " + x) ? 40 : n.includes(x) ? 30 : also.includes(x) ? 26 : also.some((a) => a.startsWith(x)) ? 18 : c.about.toLowerCase().includes(x) ? 10 : (groupOf(c) + " " + c.props.join(" ") + " " + c.events.join(" ")).toLowerCase().includes(x) ? 4 : 0; if (!s) return 0; sum += s; } return sum; };
    const marked = (s, w) => { const at = w.map((x) => [s.toLowerCase().indexOf(x), x.length]).filter(([i]) => i >= 0).sort((a, b) => a[0] - b[0])[0]; return at ? [s.slice(0, at[0]), make("mark", { textContent: s.slice(at[0], at[0] + at[1]) }), s.slice(at[0] + at[1])] : [s]; };
    const tile = (c, w) => {
      const look = looks[c.name], img = pictures.image(c.name, ""), a = make("a", { className: "part", href: "#/components/" + c.name, onclick: (e) => { if (e.metaKey || e.ctrlKey || e.shiftKey) return; e.preventDefault(); showPart(c, look); } }, make("div", { className: "shot" }, img, look?.film && make("span", { className: "moves", textContent: "Moves" })), make("div", { className: "about" }, make("h3", {}, marked(c.name, w)), text(c.about)));
      if (look?.film) { const go = (on) => () => { if (!pictures.still.matches) pictures.play(img, on); }; a.onpointerenter = (e) => { if (e.pointerType === "mouse") go(true)(); }; a.onpointerleave = go(false); a.onfocus = () => { if (a.matches(":focus-visible")) go(true)(); }; a.onblur = go(false); } return a;
    };
    const shelf = (title, items, w) => make("section", {}, title && make("h2", { textContent: title }), make("div", { className: "parts" }, items.map((c) => tile(c, w))));
    /** The first result, right below the search. */
    const toTop = () => { const page = $("page"), over = tools.getBoundingClientRect().bottom - list.getBoundingClientRect().top; if (over > 0) page.scrollTop -= over; };
    function refresh() {
      const w = q.value.toLowerCase().split(/\s+/).filter(Boolean), found = all.map((c) => [c, w.length ? score(c, w) : 1]).filter(([, n]) => n).sort((a, b) => b[1] - a[1]).map(([c]) => c); hits = found.filter((c) => !group || groupOf(c) === group);
      const kind = (id, label, n) => { const b = make("button", { type: "button", onclick: () => { group = id; refresh(); toTop(); chips.querySelector("[aria-pressed=true]").focus(); }, disabled: !n && id !== group }, label, make("span", { textContent: n })); b.setAttribute("aria-pressed", id === group); return b; };
      chips.replaceChildren(kind("", "All", found.length), ...GROUPS.map((g) => kind(g, g, found.filter((c) => groupOf(c) === g).length))); clear.hidden = !q.value; bar.classList.toggle("filled", !!q.value); said.textContent = w.length || group ? `${hits.length} of ${all.length}` : "";
      if (hits.length) list.replaceChildren(...(w.length || group ? [shelf("", hits, w)] : GROUPS.map((g) => shelf(g, hits.filter((c) => groupOf(c) === g), w))));
      else list.replaceChildren(make("div", { className: "nothing" }, make("h2", { textContent: "No component matches" }), text(found.length ? `There is something in the other kinds, though.` : "Try another word, such as list, chart or date. You can also add your own components.", "soft"), make("div", { className: "row" }, found.length ? make("button", { type: "button", className: "primary", textContent: "Search all kinds", onclick: () => { group = ""; refresh(); q.focus(); } }) : make("button", { type: "button", className: "primary", textContent: "Show all components", onclick: () => clear.click() }), make("a", { href: "#/docs/guide/your-own-component", textContent: "Add your own" }))));
    }
    const bar = make("div", { className: "seek" }, draw("svg", { viewBox: "0 0 24 24", width: 22, height: 22, "aria-hidden": "true" }, draw("path", { d: "M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM16 16l5 5" })), q, said, clear, make("kbd", { textContent: "/", title: "Press / to search" }));
    q.oninput = () => { refresh(); toTop(); }; q.onkeydown = (e) => { if (e.key === "Enter" && hits[0]) { e.preventDefault(); showPart(hits[0], looks[hits[0].name]); } else if (e.key === "Escape" && q.value) { e.preventDefault(); clear.click(); } }; clear.onclick = () => { q.value = ""; group = ""; refresh(); q.focus(); }; bar.onclick = (e) => { if (e.target === bar) q.focus(); };
    const tools = make("div", { className: "tools" }, bar, chips); refresh();
    show(make("h1", { textContent: "Components" }), text(`${all.length} parts to build screens from. Weft drew each of these pictures, just as your app would. Point at one that moves, or open it, to see it play.`, "soft"), tools, list, site().foot());
    const c = all.find((x) => x.name === name); if (c) showPart(c, looks[c.name]);
  }
  async function showDocs(file, part) {
    const mine = round, all = await docs.pages(); if (mine !== round) return; const page = docs.find(all, file ?? "tutorial", part) ?? all[0];
    const link = (p) => { const a = make("a", { href: p.href, textContent: p.title }); if (p === page) a.setAttribute("aria-current", "page"); return a; }, results = make("div"), q = input({ id: "docs-search", type: "search", placeholder: "Search the docs" }); q.setAttribute("aria-label", "Search the docs");
    const groups = () => ["Start", "Guide", "Reference"].map((g) => make("div", {}, make("small", { textContent: g }), g === "Start" && make("a", { href: "#/start", textContent: "Get started" }), all.filter((p) => p.group === g).map(link)));
    q.oninput = () => { const w = q.value.trim(), hits = w ? docs.search(all, w) : null; results.replaceChildren(...(hits ? hits.length ? hits.map(link) : [text("Nothing found.", "soft")] : groups())); }; q.onkeydown = (e) => { if (e.key === "Enter") results.querySelector("a")?.click(); };
    results.append(...groups()); $("side").replaceChildren(q, results); $("side").hidden = $("menu").hidden = false; document.title = `${page.title} · Weft docs`;
    const body = docs.article(all, page), heads = [...body.querySelectorAll(page.file === "guide" ? "h3" : "h2")];
    show(make("div", { className: "docs" }, body, heads.length > 1 && make("aside", { className: "toc" }, make("b", { textContent: "On this page" }), heads.map((h) => make("a", { href: `#/docs/${page.file}/${h.id.slice(4)}`, textContent: h.textContent })))));
    results.querySelector("[aria-current]")?.scrollIntoView({ block: "nearest" }); if (part && part !== page.part) document.getElementById("doc-" + part)?.scrollIntoView();
  }
  async function showChangelog() { const mine = round, parts = await docs.changelog(); if (mine !== round) return; show(make("article", { className: "doc" }, make("h1", { textContent: "Changelog" }), parts), site().foot()); }

  // ---- Overview ----
  const DID = { restore: "released again", publish: "released to everyone", start: "began a rollout of", percent: "changed the share of", finish: "gave everyone the new version of", rollback: "took back the new version of", test: "started an A/B test on", plan: "planned a release of", unplan: "dropped the plan for", begin: "began the planned version of", end: "ended the planned version of", miss: "missed the planned time of", offline: "took offline", online: "brought back" };
  function recentProjects() {
    const key = JSON.stringify(["weft.visits", me.email]);
    try {
      const ids = JSON.parse(localStorage.getItem(key) || "[]");
      const recent = ids.map(id => apps.find(a => a.id === id && id !== app.id)).filter(Boolean).slice(0,4);
      localStorage.setItem(key, JSON.stringify([app.id, ...recent.map(a => a.id)]));
      return recent.length ? card(make("h2", { textContent: "Recently visited" }), make("div", { className: "row" },
        recent.map(a => make("a", { href: "#/apps/" + at(a.id), textContent: a.name })))) : null;
    } catch { return null; }
  }

  function telemetry(overview) {
    const pageRound = round;
    const body = make("div", {}, text("Checking telemetry…", "soft"));
    const panel = card(make("h2", { textContent: overview ? "SDK activity" : "Live event inspector" }), body);
    let paused = false;
    async function refresh() {
      if (!panel.isConnected || pageRound !== round) return;
      if (!paused && !document.hidden) {
        try {
          const [d, live] = await Promise.all([screens("GET", "insights?minutes=15"), overview && ask("GET", here("/connections"))]);
          if (!panel.isConnected || paused) return;
          if (overview) {
            body.replaceChildren(text(live.streams + " open screen streams on this server · " + d.active + " active sessions in the last minute"),
              text(d.sessions ? d.crashed + " of " + d.sessions + " sessions reported crashes in 15 minutes." : "No detailed SDK events in 15 minutes.", "soft"));
          } else {
            body.replaceChildren(...d.recent.map(e => make("div", { className: "row" },
              make("span", { className: "soft", textContent: new Date(e.at).toLocaleTimeString() }),
              button(e.event, () => dialog(e.event, "", null, make("pre", { textContent: JSON.stringify(e,null,2) })), "link"),
              text([e.screen,e.platform,e.build].join(" · "), "soft"))));
            if (!d.recent.length) body.append(text("No detailed events in the last 15 minutes.", "soft"));
          }
        } catch { body.replaceChildren(text("Telemetry unavailable. Retrying…", "soft")); }
      }
      if (panel.isConnected) setTimeout(refresh, overview ? 15000 : 4000);
    }
    if (!overview) {
      const pause = button("Pause", () => { paused = !paused; pause.textContent = paused ? "Resume" : "Pause"; });
      panel.append(make("div", { className: "row" }, pause, button("Validate event", () => {
        const payload = make("textarea", { rows: 8, value: JSON.stringify({session:"example", event:"tap", screen:"home"},null,2) });
        const result = text("", "good");
        payload.oninput = () => { result.textContent = ""; };
        dialog("Validate event", "", null, field("Sample JSON", payload, "Use sample values only. This check records no events."),
          button("Check schema", async () => {
            result.textContent = "";
            const sample = payload.value;
            try {
              await screens("POST", "insights/validate", JSON.parse(sample));
              if (sample === payload.value) { result.className = "good"; result.textContent = "Valid event"; }
            } catch (e) { if (sample === payload.value) { result.className = "bad"; result.textContent = e.message; } }
          }), result);
      })));
    }
    setTimeout(refresh);
    return panel;
  }

  async function showOverview() {
    const mine = round, [flow, d, tests, log] = await Promise.all([ask("GET", here("/flow")), ask("GET", here("/events?days=14")), ask("GET", here("/tests")), screens("GET", "activity")]); if (mine !== round) return;
    const to = (tab) => `#/apps/${at(app.id)}/${tab}`, counts = (name) => d.events.find((e) => e.name === name)?.counts ?? d.days.map(() => 0), sum = (list) => list.reduce((a, b) => a + b, 0), week = (name) => sum(counts(name).slice(-7));
    const than = (name) => { const now = week(name), then = sum(counts(name).slice(0, 7)); return then ? `Last 7 days, ${now >= then ? "+" : ""}${Math.round(100 * (now - then) / then)}% on the 7 before` : "Last 7 days"; };
    const live = flow.screens.filter((s) => s.released).length, drafts = flow.screens.filter((s) => s.draft).length, opened = week("screen_opened"), problems = week("problem");
    const stat = (tab, name, value, about) => make("a", { className: "card stat", href: to(tab) }, make("span", { className: "name" }, icon(tab), name), big(value), make("span", { className: "soft", textContent: about })), big = (n) => { const b = make("b"); charts.count(b, n); return b; };
    const releases = (await screens("GET","screens")).screens.filter(s => s.rollout || s.plan?.running);
    if (mine !== round) return;
    const steps = [[flow.screens.length > 0, "screens", "Make your first screen", "Draw it in the builder. Nobody sees it until you release it."], [live > 0, "screens", "Release a screen", "Open it and choose Release."], [counts("screen_opened").some(Boolean), "settings", "Connect your app", "Paste the code from Settings into your app."], [app.members.length > 1, "team", "Invite your team", "Choose what each person may do."]];
    const left = steps.filter(([done]) => !done).length;
    show(head(app.name, `${ROLES[app.role]} · ${count(app.members.length, "person", "people")}${app.closed ? " · closed" : ""}`, make("a", { className: "side-cta", href: to("releases") }, icon("releases"), "Releases"), may("Editor") && make("a", { className: "cta small", href: to("screens"), textContent: "Open screens" })),
      left > 0 && card(make("h2", { textContent: left === steps.length ? "Set up your project" : `${count(left, "step")} left` }), make("ul", { className: "todo" }, steps.map(([done, tab, name, about]) => make("li", { className: done ? "done" : "" }, make("span", { className: "tickbox", textContent: done ? "✓" : "", ariaHidden: "true" }), done ? make("span", { textContent: name + " (done)" }) : make("div", {}, make("a", { href: to(tab), textContent: name }), make("div", { className: "soft", textContent: about })))))),
      make("div", { className: "stats" }, stat("events", "Screens opened", opened, than("screen_opened")), stat("screens", "Live screens", live, drafts ? `${count(drafts, "draft")} waiting` : "No drafts waiting"), stat("tests", "A/B tests", tests.running.length, "Running now"), stat("problems", "Problems", problems, than("problem"))),
      make("div", { className: "two" }, telemetry(true), recentProjects()),
      releases.length > 0 && card(make("h2", {textContent:"Active releases"}), make("div",{className:"row"},
        releases.map(s => make("a",{href:to("screens/" + at(s.id)),textContent:s.id + " · " + (s.rollout ? s.rollout.percent + "%" : "Scheduled")})))) ,
      make("div", { className: "two" }, card(make("h2", { textContent: "Screens opened, per day" }), opened || counts("screen_opened").some(Boolean) ? charts.chart(d.days, counts("screen_opened"), "Screens opened") : text("Nothing yet. This fills once your app is connected and someone opens a screen.", "soft")),
        card(make("h2", { textContent: "Lately" }), log.events.length ? make("ul", { className: "plain people" }, log.events.slice(0, 6).map((e) => { const name = app.members.find((m) => m.email === e.by)?.name ?? e.by; return make("li", {}, sign(name), make("div", {}, make("b", { textContent: name }), ` ${DID[e.action] ?? word(e.action)} `, make("a", { href: to("screens/" + at(e.screen)), textContent: e.screen }), make("div", { className: "soft", textContent: ago(e.at) }))); })) : text("Releases show up here.", "soft"), make("a", { href: to("activity"), textContent: "All activity" }))));
  }
  function ago(t) { const s = Math.round((t - Date.now()) / 1000), [n, unit] = -s < 60 ? [0, "second"] : -s < 3600 ? [s / 60, "minute"] : -s < 86400 ? [s / 3600, "hour"] : [s / 86400, "day"]; return new Intl.RelativeTimeFormat("en", { numeric: "auto" }).format(Math.round(n), unit); }

  // ---- Flows ----
  let picked = null;
  /** Opens the dashboard's AI window for several screens at once. It says itself when no service is connected. */
  const aiFlow = () => may("Editor") && button("Create a flow with AI", async () => { const { provider } = await ask("GET", here("/ai")); if (!provider) { location.hash = `#/apps/${at(app.id)}/ai`; return; } window.weftWish = "flow"; location.hash = `#/apps/${at(app.id)}/screens`; });
  // Project board positions are personal. Moving a frame never changes navigation.
  function studioBoard(flow,lanes) {
    const project=app.id, key="weft.board."+project;
    const board=make("dialog",{className:"project-board"});
    const view=make("div",{className:"board-view"});
    const world=make("div",{className:"board-world"});
    const edges=draw("svg",{width:1,height:1,"aria-hidden":true});
    const vertical=make("div",{className:"board-guide vertical",hidden:true}), horizontal=make("div",{className:"board-guide horizontal",hidden:true});
    view.append(vertical,horizontal);
    const level=make("strong"), cards=new Map(), active=new Set(), live=new Map();
    let zoom=.75, x=48, y=36, drag=null;
    const width=300,height=534;
    let stored={};
    try { stored=JSON.parse(localStorage.getItem(key)) || {}; } catch { /* Use automatic layout. */ }
    const tool=(label,onclick)=>make("button",{type:"button",textContent:label,onclick});
    const platform=choose([["ios","iOS"],["android","Android"],["desktop","Desktop"]]);
    platform.ariaLabel="Canvas platform";
    function save() {
      try { localStorage.setItem(key,JSON.stringify(Object.fromEntries([...cards].map(([id,c])=>[id,[c.x,c.y]])))); } catch { /* Private mode. */ }
    }
    function paint() {
      world.style.transform="translate("+x+"px,"+y+"px) scale("+zoom+")";
      view.style.backgroundPosition=x+"px "+y+"px";
      view.style.backgroundSize=(24*zoom)+"px "+(24*zoom)+"px";
      level.textContent=Math.round(zoom*100)+"%";
      for (const [id,c] of cards) {
        c.el.style.transform="translate("+c.x+"px,"+c.y+"px)";
        c.el.classList.toggle("chosen",active.has(id));
      }
      edges.replaceChildren(...flow.links.flatMap(l=>{
        const a=cards.get(l.from),b=cards.get(l.to);
        if (!a || !b || a===b) return [];
        const right=b.x>=a.x, start=a.x+(right?width:0), end=b.x+(right?0:width);
        const ay=a.y+94,by=b.y+94, k=right?72:-72;
        return [draw("path",{d:["M",start,ay,"C",start+k,ay,end-k,by,end,by,"m",right?-10:10,-6,"L",end,by,"l",right?-10:10,6].join(" "),class:active.has(l.from)?"selected":""})];
      }));
    }
    function fit() {
      const all=[...cards.values()], left=Math.min(...all.map(c=>c.x)), top=Math.min(...all.map(c=>c.y));
      const w=Math.max(...all.map(c=>c.x))+width-left,h=Math.max(...all.map(c=>c.y))+height-top;
      zoom=Math.max(.05,Math.min(1,(view.clientWidth-60)/w,(view.clientHeight-60)/h));
      x=(view.clientWidth-w*zoom)/2-left*zoom; y=(view.clientHeight-h*zoom)/2-top*zoom;
      paint();
    }
    function scale(factor,cx=view.clientWidth/2,cy=view.clientHeight/2) {
      const next=Math.min(2,Math.max(.05,zoom*factor));
      x=cx-(cx-x)*next/zoom; y=cy-(cy-y)*next/zoom; zoom=next; paint();
    }
    function begin(e,id) {
      if (e.button || e.target.closest("button,a,iframe")) return;
      if (id) {
        if (e.shiftKey && active.has(id)) { active.delete(id); paint(); return; }
        if (!e.shiftKey && !active.has(id)) active.clear();
        active.add(id);
      } else active.clear();
      view.setPointerCapture(e.pointerId);
      drag={id,x,y,sx:e.clientX,sy:e.clientY,group:[...active].map(k=>({...cards.get(k),k}))};
      paint();
    }
    view.onpointerdown=e=>begin(e,e.target.closest("[data-screen]")?.dataset.screen);
    view.onpointermove=e=>{
      if (!drag) return;
      const dx=e.clientX-drag.sx,dy=e.clientY-drag.sy;
      if (!drag.id) { x=drag.x+dx; y=drag.y+dy; }
      else {
        const anchor=drag.group.find(c=>c.k===drag.id);
        function align(axis,delta,guide,offset) {
          const target=anchor[axis]+delta/zoom;
          guide.hidden=true;
          if (e.altKey) return delta/zoom;
          const others=[...cards].filter(([k])=>!active.has(k)).map(([,n])=>n[axis]);
          const near=others.find(v=>Math.abs(v-target)*zoom<=7);
          if (near!==undefined) {
            guide.style[axis==="x"?"left":"top"]=(offset+near*zoom)+"px";
            guide.hidden=false;
          }
          return (near??Math.round(target/12)*12)-anchor[axis];
        }
        const moveX=align("x",dx,vertical,x),moveY=align("y",dy,horizontal,y);
        for (const c of drag.group) Object.assign(cards.get(c.k),{x:c.x+moveX,y:c.y+moveY});
      }
      paint();
    };
    view.onpointercancel=view.onpointerup=()=>{
      if(drag?.id) save();
      drag=null; vertical.hidden=horizontal.hidden=true;
    };
    view.onwheel=e=>{
      e.preventDefault();
      const box=view.getBoundingClientRect();
      if (e.ctrlKey||e.metaKey) scale(Math.exp(-e.deltaY*.01),e.clientX-box.left,e.clientY-box.top);
      else { x-=e.deltaX;y-=e.deltaY;paint(); }
    };
    const seen=new Map();
    lanes.forEach((lane,i)=>lane.forEach((id,j)=>seen.set(id,[i*396,j*612])));
    function display(id) {
      const c=cards.get(id);
      if (!c?.text) return;
      if (live.has(id)) { live.delete(id);c.body.replaceChildren(c.sketch);c.toggle.textContent="Preview";return; }
      if (live.size>=2) display(live.keys().next().value);
      const frame=make("iframe",{title:id+" live preview",src:"apps/"+at(project)+"/screens/builder/index.html?embed=1&compare=1&bare=1"});
      live.set(id,frame);c.body.replaceChildren(frame);c.toggle.textContent="Outline";
    }
    const receive=e=>{
      if (e.origin!==location.origin || e.data?.weft!=="ready") return;
      for (const [id,frame] of live) if (frame.contentWindow===e.source)
        e.source.postMessage({weft:"open",text:cards.get(id).text,platform:platform.value,edit:false,pictures:true},location.origin);
    };
    platform.onchange=()=>{for (const id of [...live.keys()]) {display(id);display(id);}};
    window.addEventListener("message",receive);
    world.append(edges);
    for (const s of flow.screens) {
      const id=s.id, initial=seen.get(id)??[0,0], pos=stored[id];
      const [left,top]=Array.isArray(pos)&&pos.length===2&&pos.every(Number.isFinite)?pos:initial;
      const sketch=make("div",{className:"board-sketch"},"Reading draft…"), body=make("div",{className:"board-body"},sketch);
      const toggle=tool("Preview",()=>display(id));toggle.disabled=true;
      const edit=make("a",{href:"#/apps/"+at(project)+"/screens/"+at(id),textContent:may("Editor")?"Edit screen ↗":"View ↗",onclick:()=>board.close()});
      const el=make("article",{},make("header",{},make("strong",{},id),make("small",{},s.draft?"Draft":"Released")),body,make("footer",{},toggle,edit));
      el.dataset.screen=id;world.append(el);
      cards.set(id,{x:left,y:top,el,body,toggle,sketch,initial});
    }
    const pending=[...cards];
    async function read() {
      while (pending.length && board.open && app?.id===project) {
        const [id,c]=pending.shift();
        try {
          const response=await screens("GET","screens/"+at(id));
          c.text=response.draft?.text??response.text;
          const doc=JSON.parse(c.text), parts=[];
          function visit(n) {
            if (!n || parts.length>=9) return;
            const p=n.props??{};
            const label=p.text??p.title??p.label;
            if (label || !n.children?.length) {
              const words=String(label??n.type).replace(/{{(\w+)}}/g,(all,k)=>String(doc.state?.[k]??all));
              parts.push(make("div",{className:n.type==="button"?"sketch-action":/^headline|^title/.test(p.style)?"sketch-title":"sketch-item"},words));
            }
            n.children?.forEach(visit);
          }
          visit(doc.root);c.sketch.replaceChildren(...parts);c.toggle.disabled=false;
        } catch {c.sketch.textContent="Open this screen to inspect the draft.";}
      }
    }
    const reset=()=>{for(const c of cards.values()) [c.x,c.y]=c.initial;save();fit();};
    view.append(world);
    board.append(make("div",{className:"board-tools"},make("strong",{},"Project canvas"),platform,
      tool("−",()=>scale(.8)),level,tool("+",()=>scale(1.25)),tool("Fit",fit),tool("Auto layout",reset),tool("Close",()=>board.close())),
      view,text("Drag to pan · Shift selects multiple screens · Alt bypasses snap · Preview up to two screens together","soft"));
    const leave=()=>board.close();
    board.onclose=()=>{window.removeEventListener("message",receive);window.removeEventListener("hashchange",leave);board.remove();};
    window.addEventListener("hashchange",leave);
    document.body.append(board);board.showModal();fit();
    for (let i=0;i<3;i++) read();
  }
  async function showFlow() {
    const mine = round, f = await ask("GET", here("/flow")); if (mine !== round) return;
    if (!f.screens.length) return show(head("Flows", "How people get from screen to screen."), empty("flows", "There are no screens yet", "Make one, and this page shows how they lead to each other. Or describe what people want to do, and AI makes all of them.", aiFlow(), make("a", { className: "cta small", href: `#/apps/${at(app.id)}/screens`, textContent: "Go to Screens" })));
    const known = new Map(f.screens.map((s) => [s.id, s])), missing = [...new Set(f.links.filter((l) => !l.known).map((l) => l.to))];
    // Each screen stands as many columns from the start as it takes taps to get there.
    const depth = new Map([[f.start, 0]]); for (const id of depth.keys()) for (const l of f.links) if (l.from === id && !depth.has(l.to)) depth.set(l.to, depth.get(id) + 1);
    const lost = f.screens.filter((s) => !depth.has(s.id)).map((s) => s.id), last = Math.max(...depth.values()), lanes = Array.from({ length: last + 1 }, (_, d) => [...depth].filter(([, n]) => n === d).map(([id]) => id)); for (const id of missing) if (!depth.has(id)) lost.push(id); if (lost.length) lanes.push(lost);
    if (!known.has(picked)) picked = f.start;
    const W = 180, H = 66, X = W + 90, Y = H + 34, place = new Map(); lanes.forEach((lane, x) => lane.forEach((id, y) => place.set(id, [24 + x * X, 46 + y * Y])));
    const width = 24 + lanes.length * X, height = 46 + Math.max(...lanes.map((l) => l.length)) * Y, map = make("div", { id: "map", className: "card" }), side = make("aside", { className: "card beside" });
    const jump = choose([...known.keys()].sort().map(id=>[id,id]),picked);
    jump.setAttribute("aria-label","Jump to screen");
    function focusNode(id) {
      picked = id;
      redraw();
      map.querySelector("[aria-pressed=true]")?.scrollIntoView({block:"nearest",inline:"center"});
    }
    jump.onchange = ()=>focusNode(jump.value);
    const redraw = () => {
      jump.value = picked;
      const arrow = (id, name) => draw("marker", { id, class: name, viewBox: "0 0 8 8", refX: 7, refY: 4, markerWidth: 7, markerHeight: 7, orient: "auto" }, draw("path", { d: "M0 0L8 4L0 8z" }));
      const lines = [...new Set(f.links.map((l) => JSON.stringify([l.from, l.to])))].map((k) => JSON.parse(k)).filter(([a, b]) => a !== b).sort((a) => (a.includes(picked) ? 1 : -1)).map(([a, b]) => {
        const [x1, y1] = place.get(a), [x2, y2] = place.get(b), on = a === picked || b === picked, onward = x2 > x1;
        // Links back run below the screens' middle, so the two directions do not cover each other.
        const from = onward ? [x1 + W, y1 + H / 2 - 8] : [x1 + (x2 === x1 ? W : 0), y1 + H / 2 + 12], to = onward ? [x2, y2 + H / 2 - 8] : [x2 + W, y2 + H / 2 + 12], bend = onward ? 45 : 55;
        return draw("path", { class: on ? "on" : "", pathLength: 1, "marker-end": `url(#${on ? "tip-on" : "tip-off"})`, d: `M${from}C${from[0] + (onward || x2 === x1 ? bend : -bend)} ${from[1]} ${to[0] + (onward ? -bend : bend)} ${to[1]} ${to}` });
      });
      const nodes = [...place].map(([id, [x, y]]) => {
        const s = known.get(id), n = make("button", { type: "button", className: s ? "node" : "node gone", disabled: !s, onclick: () => { picked = id; redraw(); $("map").querySelector("[aria-pressed=true]")?.focus(); } }, make("b", { textContent: id }), make("span", { textContent: s ? `${id === f.start ? "Start · " : ""}${s.released ? `${s.opened.toLocaleString("en")} opened` : "Not released"}${s.draft && s.released ? " · draft" : ""}` : "Does not exist" }));
        n.dataset.id = id; n.style.left = x + "px"; n.style.top = y + "px"; n.setAttribute("aria-pressed", id === picked); return n;
      });
      // Handles to drag: a dot beside each screen makes a new arrow, and one on the end of an arrow moves it. The button in the panel does the same by keyboard.
      const grips = !may("Editor") ? [] : [...place].filter(([id]) => known.has(id)).map(([id, [x, y]]) => { const g = make("span", { className: "grip" + (id === picked ? " on" : ""), title: "Drag to another screen to connect them" }); g.setAttribute("aria-hidden", "true"); g.style.left = x + W - 11 + "px"; g.style.top = y + H / 2 - 19 + "px"; g.onpointerdown = (e) => { if (e.button === 0) pull(e, map, [x + W, y + H / 2 - 8], id, (to) => to && connect(id, f.screens.map((s) => s.id), to)); }; return g; });
      if (may("Editor")) for (const to of new Set(f.links.filter((l) => l.from === picked && l.to !== picked).map((l) => l.to))) { const [x1, y1] = place.get(picked), [x2, y2] = place.get(to), onward = x2 > x1, g = make("span", { className: "grip end", title: "Drag to another screen, or to an empty place to remove the arrow" }); g.setAttribute("aria-hidden", "true"); g.style.left = (onward ? x2 : x2 + W) - 11 + "px"; g.style.top = y2 + H / 2 + (onward ? -19 : 1) + "px"; g.onpointerdown = (e) => { if (e.button === 0) pull(e, map, [x1 + (onward ? W : 0), y1 + H / 2 - 8], picked, (id) => id === to ? null : redirect(picked, to, id)); }; grips.push(g); }
      const names = lanes.map((_, i) => { const e = make("span", { className: "lane", textContent: lost.length && i === lanes.length - 1 ? "Nothing leads here from the start" : i === 0 ? "Start" : count(i, "tap") }); e.style.left = 24 + i * X + "px"; e.style.top = "14px"; return e; });
      map.replaceChildren(draw("svg", { width, height, "aria-hidden": "true" }, draw("defs", {}, arrow("tip-off", ""), arrow("tip-on", "on")), ...lines), ...names, ...nodes, ...grips);
      // A box of the full size, so the last screens can be scrolled to.
      const size = make("div"); size.style.width = width + "px"; size.style.height = height + "px"; map.append(size);
      const out = f.links.filter((l) => l.from === picked), into = [...new Set(f.links.filter((l) => l.to === picked && l.from !== picked).map((l) => l.from))];
      const s = known.get(picked), step = (from, id, there = true) => make(there ? "button" : "div", { className: "step" + (there ? "" : " bad"), ...(there ? { type: "button", onclick: () => focusNode(id) } : {}) }, icon(there ? "screens" : "problems"), make("span", {}, make("b", { textContent: id }), make("span", { className: "soft", textContent: there ? from : `${from} · does not exist` })), there && icon("next"));
      const external = (f.externalLinks ?? []).filter(link => link.from === picked);
      side.replaceChildren(make("div", { className: "about-screen" }, make("span", { className: "tile" }, icon("screens")), make("div", {}, make("h2", { textContent: picked }), make("span", { className: "soft", textContent: s.released ? `${s.opened.toLocaleString("en")} opened in 7 days` : "Not released yet" }))),
        make("div", { className: "row acts" }, make("a", { className: "side-cta", href: `#/apps/${at(app.id)}/screens/${at(picked)}`, textContent: may("Editor") ? "Edit this screen" : "Look at this screen" }), may("Editor") && button("Connect a button", () => connect(picked, f.screens.map((s) => s.id)), "primary")),
        may("Editor") && button("Add data block", () => dataBlock(picked)),
        may("Editor") && button("Add or replace a rule", () => flowRule(picked, [...known.keys()])),
        make("h3", { textContent: "Leads to" }), out.length ? make("div", { className: "steps-list" }, out.map((l) => step(l.by, l.to, l.known))) : text("Nowhere. People go back, or stay.", "soft"),
        ...(external.length ? [make("section", {}, make("h3", { textContent: "External HTTPS links" }),
          ...external.map(link => text(link.by + " · " + link.url, "soft")))] : []),
        make("h3", { textContent: "Reached from" }), into.length ? make("div", { className: "steps-list" }, into.map((id) => step("Opens this screen", id))) : text(picked === f.start ? "The app starts here." : "No screen leads here.", picked === f.start ? "soft" : "bad"));
    };
    const total = new Set(missing).size + lost.filter((id) => known.has(id)).length;
    const tools = make("div",{className:"flow-tools"},
      make("strong",{},count(known.size,"screen")+" · "+count(f.links.length,"connection")),
      button("Project canvas",()=>studioBoard(f,lanes),"primary"),jump,button("Start screen",()=>focusNode(f.start)),
      lost.some(id=>known.has(id)) && button("Find unreachable",()=>focusNode(lost.find(id=>known.has(id)))),
      total>0 && text(count(total,"screen needs","screens need")+" attention","bad"));
    show(make("div",{className:"wide"},head("Flows","Select a screen to edit its API and navigation. Drag a connector to link screens.",aiFlow()),
      tools,make("div",{className:"flow"},map,side))); redraw();
  }
  /** What can open another screen on [id], with the text it was read from. */
  async function doors(id) {
    const now = await screens("GET", "screens/" + at(id)), source = now.draft?.text ?? now.text, { buttons, others = [] } = await screens("POST", "wiring", { text: source });
    return { now, source, all: [...buttons, ...others.filter((o) => o.does !== "custom")], free: [...buttons, ...others].filter((b) => b.does !== "custom" && b.does !== "send") };
  }
  /** Changes the draft of [id], says so, and offers to take it back. */
  async function rewire(id, from, step, said) {
    const { text } = step ? await screens("POST", "wiring", { text: from.source, step }) : from, had = from.now.draft;
    const { version } = await screens("PUT", `screens/${at(id)}/draft`, { text, version: had?.version ?? 0 }); await showFlow();
    const back = button("Undo", async () => { if (had) await screens("PUT", `screens/${at(id)}/draft`, { text: from.source, version }); else await screens("DELETE", `screens/${at(id)}/draft`, { version }); await showFlow(); }, "link");
    const bar = make("div", { className: "said" }, make("span", { textContent: said }), back); bar.setAttribute("role", "status"); $("map")?.parentElement.append(bar); setTimeout(() => bar.remove(), 12_000);
  }
  // Compose ordinary schema-1 nodes so the same blocks run on existing clients.
  async function dataBlock(id) {
    const mine = round;
    const now = await screens("GET","screens/"+at(id));
    if (mine !== round) return;
    const original = now.draft?.text ?? now.text;
    const doc = JSON.parse(original);
    if (doc.root.type !== "column" && doc.root.type !== "lazyColumn")
      return dialog("Data blocks","",null,text("Use a column or lazyColumn as the screen root to insert a data block."));
    const children = doc.root.children ??= [];
    const blocks = doc.meta?.portalBlocks ?? {};
    const existing = children.filter(n=>/^dataBlock[0-9]+$/.test(n.id) && Object.hasOwn(blocks,n.id));
    const pick = choose([["","New block"],...existing.map(n=>[n.id,n.id+" · "+blocks[n.id].kind])]);
    const kind = choose([["stat","Metric tile"],["row","Directory row"],["story","Headline card"],
      ["chat","Message preview"],["quote","Quote card"],["list","Repeating list"],["receipt","Success confirmation (no body)"]]);
    const mode = choose([["auto","GET when this screen opens"],["manual","On button tap"],["sample","Sample data only"]]);
    const url = input({placeholder:"/api/home",maxLength:2048});
    const path = input({placeholder:"data.products",maxLength:128});
    const title = input({required:true,maxLength:128}), value = input({required:true,maxLength:128});
    const sample = make("textarea",{rows:4,maxLength:16000,spellcheck:false});
    const preview = make("div",{className:"binding-preview",role:"status"});
    const remove = button("Remove block",async()=>{
      if (!pick.value) return;
      const updated = JSON.parse(original);
      updated.root.children = updated.root.children.filter(n=>n.id!==pick.value);
      delete updated.sources?.[pick.value];
      delete updated.state?.[pick.value];
      delete updated.meta.portalBlocks[pick.value];
      await save("Removed data block",updated);
      $("dialog").close();
    });
    const method = choose(["GET","POST","PUT","PATCH","DELETE"].map(v=>[v,v]));
    const headers = make("textarea",{rows:2,placeholder:'{"Accept":"application/json"}',maxLength:4096});
    const body = make("textarea",{rows:4,placeholder:'{"name":"Canvas"}',maxLength:16000});
    const auth = choose([["none","No test credentials"],["bearer","Bearer token"],["basic","Basic"],["key","API key"]]);
    const user = input({placeholder:"Username"}), keyName = input({value:"X-API-Key"});
    const secret = input({type:"password",autocomplete:"new-password"});
    const baseUrl = input({placeholder:"https://sandbox.example.com"});
    const result = make("pre",{className:"api-response",role:"status",hidden:true});
    const pairs = (...items)=>make("div",{className:"api-pair"},...items);
    const authFields = make("div",{className:"api-pair"});
    function authChanged() {
      secret.value = "";
      authFields.replaceChildren();
      if (auth.value==="basic") authFields.append(field("Username",user));
      if (auth.value==="key") authFields.append(field("API key header",keyName));
      if (auth.value!=="none") authFields.append(field(auth.value==="basic"?"Password":"Test credential",secret));
    }
    auth.onchange = authChanged;
    function requestSpec() {
      const endpoint = url.value.trim();
      if (!/^(?:\/(?!\/)|https:\/\/[^/])/i.test(endpoint) || /[\\{}#\s]/.test(endpoint))
        throw Error("Use HTTPS or a path such as /api/home.");
      const parsed = new URL(endpoint,location.origin);
      if (parsed.username || parsed.password) throw Error("Remove credentials from the URL.");
      const h = JSON.parse(headers.value.trim() || "{}");
      if (!h || Array.isArray(h) || typeof h!=="object") throw Error("Provide a JSON object of public headers.");
      for (const [k,v] of Object.entries(h)) {
        if (!/^[a-z][a-z0-9-]*$/i.test(k) || typeof v!=="string" || /[\r\n]/.test(v)) throw Error("Invalid header name or value.");
        if (/auth|cookie|token|secret|key|^host$|^origin$|^content-length$|^sec-|^proxy-/i.test(k))
          throw Error("Keep private headers in the SDK transport and test credentials section.");
      }
      const spec = {url:endpoint,method:method.value,headers:h,auto:method.value==="GET" && mode.value==="auto"};
      if (method.value!=="GET" && body.value.trim()) {
        spec.body = JSON.parse(body.value);
        if (spec.body===null) throw Error("Use a JSON object, array or value, or leave the body blank.");
      }
      return spec;
    }
    let worker, tested;
    const view = choose([["sample","Sample JSON"],["test","Last test response"]]);
    view.setAttribute("aria-label","Mapping preview");
    view.options[1].disabled = true;
    view.onchange = ()=>refresh();
    const test = button("Test request",async()=>{
      result.hidden = false;
      result.textContent = "";
      try {
        const spec = requestSpec();
        if (app.advanced === false && spec.method !== "GET") throw Error("Write requests in the portal tester require Pro or Team.");
        const target = new URL(spec.url,spec.url.startsWith("/") ? baseUrl.value.trim() : undefined);
        if (target.protocol!=="https:" || target.origin===location.origin || target.username || target.password)
          throw Error("Use a separate HTTPS test origin.");
        const h = new Headers(spec.headers);
        if (spec.body!==undefined && !h.has("Content-Type")) h.set("Content-Type","application/json");
        if (auth.value!=="none" && !secret.value) throw Error("Enter a test credential.");
        if (auth.value==="bearer") h.set("Authorization","Bearer "+secret.value);
        if (auth.value==="basic") h.set("Authorization","Basic "+btoa(String.fromCharCode(...new TextEncoder().encode(user.value+":"+secret.value))));
        if (auth.value==="key") h.set(keyName.value,secret.value);
        if ((spec.method!=="GET" || auth.value!=="none") &&
          !confirm("Send "+spec.method+" to "+target.href+"? This is a real request and may change remote data.")) return;
        result.textContent = "Sending…";
        tested = undefined;
        view.value = "sample";
        view.options[1].disabled = true;
        pick.disabled = true;
        result.scrollIntoView({block:"nearest"});
        const response = await new Promise((resolve,reject)=>{
          worker = new Worker("request-worker.js");
          worker.onmessage = e=>resolve(e.data);
          worker.onerror = ()=>reject(Error("Could not start API tester."));
          worker.postMessage({url:target.href,method:spec.method,headers:Object.fromEntries(h),body:JSON.stringify(spec.body)});
        });
        history.prepend(make("li",{},spec.method+" · "+target.host+" · "+(response.error?"Failed":response.status+" · "+response.ms+" ms")));
        if (history.children.length>10) history.lastChild.remove();
        if (response.error) throw Error(response.error);
        let rendered = response.text || "No response body";
        try {
          const json = JSON.parse(response.text);
          rendered = JSON.stringify(json,null,2);
          tested = json;
          view.options[1].disabled = false;
          view.value = "test";
          inspect(json); mapped(json);
        } catch(e) { if (response.text) preview.textContent = e.message; }
        result.textContent = "HTTP "+response.status+" · "+response.ms+" ms\n"+rendered;
      } catch(e) { result.textContent = e.message; }
      finally {
        pick.disabled = false;
        worker?.terminate();
        worker = null;
        result.scrollIntoView({block:"nearest"});
      }
    });
    // Read definitions locally. Never import credentials, headers, scripts or customer payloads.
    const file = input({type:"file",accept:".json,application/json"});
    const imported = make("div",{className:"request-list"});
    file.onchange=async()=>{
      const f=file.files[0]; if (!f) return;
      try {
        if (f.size>2000000) throw Error("Choose a JSON definition below 2 MB.");
        const spec=JSON.parse(await f.text()), operations=[];
        const add=(verb,path,name)=>{
          verb=String(verb).toUpperCase();
          if (!["GET","POST","PUT","PATCH","DELETE"].includes(verb)) return;
          if (typeof path!=="string") return;
          const route=path.replace(/^https?:\/\/[^/]+/i,"").replace(/^{{[^}]+}}/,"").split(/[?#]/)[0];
          if (!/^\/(?!\/)/.test(route)) return;
          operations.push(button(verb+"   "+route,()=>{
            method.value=verb;url.value=route;mode.value="manual";
            body.value="";headers.value="{}";auth.value="none";authChanged();
            baseUrl.value="";result.hidden=true;tested=undefined;view.value="sample";view.options[1].disabled=true;
            refresh();url.focus();
          }));
          operations.at(-1).title=String(name??"");
        };
        function read(items,depth=0) {
          if (depth>12 || !Array.isArray(items)) return;
          for (const item of items) {
            if (item.request) add(item.request.method,item.request.url?.raw??item.request.url,item.name);
            else read(item.item,depth+1);
          }
        }
        if (spec.openapi && spec.paths) {
          for (const [path,methods] of Object.entries(spec.paths))
            for (const [verb,operation] of Object.entries(methods)) add(verb,path,operation?.summary);
        } else read(spec.item);
        imported.replaceChildren(...(operations.length?operations:[text("No supported HTTP routes found.")]));
      } catch (e) { imported.textContent=e.message; }
    };
    const library=make("details",{className:"api-test"},make("summary",{},"Import endpoints"),
      text("OpenAPI 3 or Postman collection JSON. Select a method and path to replace the current request. Supply parameters, headers and body separately.","soft"),file,imported);
    const query=make("textarea",{rows:4,maxLength:12000,placeholder:"query Catalog { products { name price } }"});
    const variables=make("textarea",{rows:2,maxLength:3000,placeholder:"{}"});
    const graphql=make("details",{className:"api-test"},make("summary",{},"GraphQL over POST"),
      field("Query or mutation",query),field("Variables · JSON",variables),
      button("Build POST body",()=>{
        const args=JSON.parse(variables.value.trim() || "{}");
        if (!args || Array.isArray(args) || typeof args!=="object") throw Error("Variables must be an object.");
        if (!query.value.trim()) throw Error("Enter a GraphQL operation.");
        if (body.value.trim() && !confirm("Replace the request body?")) return;
        body.value=JSON.stringify({query:query.value.trim(),variables:args},null,2);
        method.value="POST";mode.value="manual";
        if (!url.value) url.value="/graphql";
        refresh();graphql.open=false;body.focus();
      }),text("Use data.products or another response path for mapping. Check GraphQL errors even on HTTP 200.","soft"));
    const history=make("ol",{className:"request-history"});
    const fields=make("div",{className:"binding-fields"});
    function inspect(data) {
      fields.replaceChildren();
      const entries=[];
      function visit(obj,prefix,depth) {
        if (depth>6 || entries.length>=60 || !obj || typeof obj!=="object") return;
        for (const [key,v] of Object.entries(obj)) {
          if (entries.length>=60) return;
          if (!/^[A-Za-z_]\w*$/.test(key)) continue;
          const name=prefix?prefix+"."+key:key;
          if (v && typeof v==="object") visit(v,name,depth+1);
          else if (v!=null) entries.push(name);
        }
      }
      let root=data;
      if (path.value) for(const k of path.value.split(".")) root=root?.[k];
      visit(Array.isArray(root)?root[0]:root,"",0);
      for (const name of entries) {
        const chip=make("code",{textContent:name,draggable:true});
        chip.ondragstart=e=>e.dataTransfer.setData("text/plain",name);
        fields.append(make("div",{},chip,...[title,value].map((target,i)=>button(i?"Value":"Title",()=>{target.value=name;refresh();}))));
      }
    }
    for (const control of [title,value]) {
      control.ondragover=e=>e.preventDefault();
      control.ondrop=e=>{e.preventDefault(); control.value=e.dataTransfer.getData("text/plain");refresh();};
    }
    const tester = make("details",{className:"api-test"},make("summary",{},"Test in browser"),
      text("Sends real requests. Use an HTTPS sandbox that allows CORS. Test credentials and responses stay out of the draft.","soft"),
      pairs(field("Test origin for relative paths",baseUrl),field("Test authentication",auth)),authFields,test,result,history);
    const parts = key=>{
      if (!key) return [];
      if (!/^[a-zA-Z_][a-zA-Z_0-9]*(\.[a-zA-Z_][a-zA-Z_0-9]*)*$/.test(key)) throw Error("Use field names separated by dots.");
      return key.split(".");
    };
    function mapped(data = JSON.parse(sample.value)) {
      if (kind.value==="receipt") { preview.textContent = "Success confirmation"; return data; }
      const get = (obj,key)=>parts(key).reduce((v,k)=>v && Object.hasOwn(v,k) ? v[k] : undefined,obj);
      const collection = get(data,path.value);
      const rows = kind.value==="list" ? collection : [collection];
      if (!Array.isArray(rows) || !rows.length) throw Error("Provide a nonempty sample array at the selected path.");
      const pairs = rows.slice(0,3).map(row=>[title.value,value.value].map(k=>{
        const v = get(row,k);
        if (!k || !["string","number","boolean"].includes(typeof v)) throw Error("No simple value found for "+k+".");
        return String(v);
      }));
      preview.replaceChildren(...pairs.map(([a,b])=>make("div",{},make("strong",{},a),text(b))));
      return data;
    }
    function refresh() {
      url.disabled = mode.value==="sample";
      url.required = !url.disabled;
      mode.options[0].disabled = method.value!=="GET";
      if (mode.options[0].disabled && mode.value==="auto") mode.value="manual";
      body.disabled = method.value==="GET" || url.disabled;
      headers.disabled = test.disabled = url.disabled;
      title.required = value.required = kind.value!=="receipt";
      fields.replaceChildren();
      try {
        const data=view.value==="test" ? tested : JSON.parse(sample.value);
        inspect(data);
        mapped(data);
      } catch(e) { preview.textContent = e.message; }
    }
    function reset() {
      query.value=variables.value="";
      const cfg = blocks[pick.value];
      kind.value = cfg?.kind ?? "stat";
      mode.value = cfg?.mode ?? "auto";
      const source = doc.sources?.[pick.value];
      url.value = source?.url ?? "";
      method.value = source?.method ?? "GET";
      headers.value = JSON.stringify(source?.headers ?? {},null,2);
      body.value = source?.body===undefined ? "" : JSON.stringify(source.body,null,2);
      auth.value = "none";
      authChanged();
      tested = undefined;
      view.value = "sample";
      view.options[1].disabled = true;
      result.hidden = true;
      result.textContent = "";
      path.value = cfg?.path ?? "";
      title.value = cfg?.title ?? "name";
      value.value = cfg?.value ?? "value";
      sample.value = JSON.stringify(doc.state?.[pick.value] ?? {name:"Orders today",value:42},null,2);
      remove.hidden = !pick.value;
      refresh();
    }
    method.onchange = refresh;
    pick.onchange = reset;
    for (const control of [mode,path,title,value,sample]) control.oninput = refresh;
    kind.onchange = ()=>{
      if (!pick.value && !path.value) {
        try {
          const data = JSON.parse(sample.value);
          if (kind.value==="list" && !Array.isArray(data)) sample.value = JSON.stringify([data],null,2);
          if (kind.value!=="list" && Array.isArray(data)) sample.value = JSON.stringify(data[0],null,2);
        } catch { /* Keep partial edits. */ }
      }
      refresh();
    };
    async function save(message,updated) {
      if (mine !== round) throw Error("Reopen Flows to edit this screen.");
      await rewire(id,{now,source:original,text:JSON.stringify(updated,null,2)},null,message+" on "+id);
    }
    dialog("Data block · "+id,"Save draft",async()=>{
      if (worker) throw Error("Wait for the test to finish before saving.");
      view.value = "sample";
      const data = mapped(), live = !url.disabled;
      const request = live ? requestSpec() : null;
      let index = 1;
      while (original.includes('"dataBlock'+index+'"')) index++;
      const key = pick.value || "dataBlock"+index;
      const base = key+(path.value ? "."+path.value : "");
      const list = kind.value==="list", prefix = list ? "entry" : base;
      const a = "{{"+prefix+"."+title.value+"}}", b = "{{"+prefix+"."+value.value+"}}";
      const label = (text,style)=>({type:"text",props:{text,style}});
      const row = {type:"listItem",props:{title:a,subtitle:b}};
      const content = {
        receipt:[label("Request completed","titleMedium")],
        stat:[{type:"stat",props:{label:a,value:b}}],
        row:[row],story:[label(a,"headlineSmall"),label(b,"bodyLarge")],
        chat:[{type:"chatBubble",props:{name:a,text:b,mine:false}}],
        quote:[label("“"+b+"”","titleLarge"),label(a,"labelLarge")],
        list:[{...row,repeat:{items:base,as:"entry"}}]
      }[kind.value];
      const status = "source."+key;
      const updated = JSON.parse(original);
      if (live) {
        (updated.sources ??= {})[key] = request;
        for (const node of content) node.if = status+".loaded && !"+status+".loading && "+status+".error == null";
        content.push({...label("Loading…","bodyMedium"),if:status+".loading"},
          {...label("Could not load data. Try again.","bodyMedium"),if:status+".error != null"},
          {type:"button",if:"!"+status+".loading",props:{text:request.method==="GET" ? "Load data" : request.method==="DELETE" ? "Delete" : "Submit"},on:{click:[{do:"load",args:{source:key}}]}});
      } else delete updated.sources?.[key];
      (updated.state ??= {})[key] = data;
      const config = {kind:kind.value,mode:mode.value,path:path.value,title:title.value,value:value.value};
      (updated.meta ??= {}).portalBlocks = {...blocks,[key]:config};
      const card = {id:key,type:"card",modifier:{fillWidth:true,padding:12},props:{spacing:10},children:content};
      const nodes = updated.root.children ??= [];
      if (pick.value) nodes[nodes.findIndex(n=>n.id===key)] = card;
      else nodes.unshift(card);
      await save("Saved "+key,updated);
    },existing.length ? field("Edit block",pick) : null,
      pairs(field("Component",kind),field("Load data",mode)),
      library, graphql, pairs(field("Method",method),field("Endpoint",url)),
      pairs(field("Public headers · JSON",headers),field("Request body · JSON",body)),
      text("The app receives the saved URL, headers and body. Keep all secrets in the SDK transport. Writes run on tap only.","soft"),
      tester,
      field("Sample JSON",sample,"Use fictional data only. Samples are stored in the document. Preview uses this sample."),
      field("Object or array path",path,"Leave blank for the response root."),
      make("div",{className:"row"},field("Title field",title),field("Value field",value)),
      field("Mapping preview",view), fields,preview,remove);
    $("dialog").className = "api-dialog";
    $("dialog").addEventListener("close",()=>{
      worker?.terminate();
      tested = undefined;
      fields.replaceChildren(); history.replaceChildren(); imported.replaceChildren();
      secret.value = user.value = result.textContent = preview.textContent = "";
    },{once:true});
    reset();
  }
  /** Configure the action that opens another screen. */
  async function flowRule(id, ids) {
    const mine = round, source = await doors(id);
    if (mine !== round) return;
    const document = JSON.parse(source.source);
    const opening = "@open";
    const trigger = choose([...source.all.map(b => [b.at, b.text + " · " + b.does]), [opening, "When the screen opens"]]);
    const mode = choose([["direct","Open screen"],["condition","Boolean field"],["expression","Condition expression"],["auth","Authentication guard"],["api","API response"],["validation","Form validation"],["link","HTTPS deep link"]]);
    const path = input({maxLength:512}), url = input({maxLength:2048});
    const form = input({maxLength:128}), validationForm = field("Form ID", form, "Leave blank to validate all fields.");
    const options = ids.map(n => [n,n]), yes = choose(options, ids.find(n => n !== id)), no = choose([["","Stay on this screen"],...options]);
    const sources = Object.entries(JSON.parse(source.source).sources ?? {});
    const copy = choose([["","New GET request"],...sources.map(([id,s])=>[id,id+" · "+(s.method || "GET")+" "+s.url])]);
    const requestField = field("Request",copy,"Copies the request into this rule. Reapply the rule after changing the source.");
    const by = field("Boolean field",path), address = field("Address",url), pass = field("On success",yes), fail = field("Otherwise",no);
    const help = text("", "soft");
    function update() {
      const m = mode.value;
      by.hidden = !["condition","expression","auth","api"].includes(m);
      validationForm.hidden = m !== "validation";
      path.required = ["condition","expression","auth"].includes(m);
      requestField.hidden = m!=="api" || !sources.length;
      address.hidden = m!=="link" && (m!=="api" || !!copy.value); url.required = !address.hidden;
      pass.hidden = m === "link"; fail.hidden = m === "link" || m === "direct";
      path.value = m === "auth" ? "signedIn" : "";
      path.placeholder = m === "api" ? "Optional, e.g. data.eligible" : "e.g. eligible";
      url.placeholder = m === "api" ? "/eligibility" : "https://example.com/items";
      help.textContent = {
        direct:"Open another screen directly.",
        expression:"Use a Weft expression such as eligible && total > 0.",
        condition:"Read a boolean from screen state. Only true follows the success route.",
        auth:"Read a host-supplied boolean from env.params. Enforce authorization on the server.",
        api:"Use a button for writes. Check a response field or branch on HTTP success. Failures take the other route.",
        validation:"Run the screen’s validation rules before navigating.",
        link:"Open a verified HTTPS app link through the device’s URL handler."
      }[m];
    }
    mode.onchange = update;
    copy.onchange = ()=>{ address.hidden = !!copy.value; url.required = !copy.value; };
    trigger.onchange = () => {
      const onOpen = trigger.value === opening;
      mode.querySelector('option[value="link"]').disabled = onOpen;
      if (onOpen && mode.value === "link") mode.value = "direct";
      for (const select of [yes,no]) {
        select.querySelectorAll("option").forEach(option => { option.disabled = onOpen && option.value === id; });
        if (select.selectedOptions[0]?.disabled) select.value = select === no ? "" : options.find(([name]) => name !== id)?.[0] ?? "";
      }
      update();
    };
    update();
    dialog("Navigation rule","Save rule", async () => {
      const action = source.all.find(b => b.at === trigger.value);
      const replaces = action ? action.does !== "nothing" : (document.onLoad ?? []).length > 0;
      if (replaces && !window.confirm(action ? "Replace the existing action on " + action.text + "?" :
        "Replace the existing screen-open actions?")) return;
      await rewire(id,source,{do:"tap",does:"rule",at:trigger.value,mode:mode.value,route:yes.value,fallback:no.value,
        field:by.hidden ? "" : path.value.trim(),url:url.value.trim(),copySource:copy.value,form:validationForm.hidden ? "" : form.value}, "Navigation updated on " + id);
    },field("Trigger",trigger),field("Rule",mode),help,requestField,by,address,validationForm,pass,fail);
  }
  async function connect(id, all, target) {
    const it = await doors(id), { free } = it;
    if (!free.length) {
      const why = it.all.length ? "Every button here already does something else." : "This screen has no button yet.", others = all.filter((s) => s !== id), to = choose(others.map((s) => [s, s]), target), label = input({ value: `Open ${target ?? others[0]}`, maxLength: 60, required: true });
      if (!others.length) return dialog("Connect a button", "", null, text(`${why} There is no other screen to open either.`));
      to.onchange = () => { label.value = `Open ${to.value}`; };
      return dialog(`Add a button to ${id}`, "Add button", async () => {
        const d = JSON.parse(it.source), node = { type: "button", props: { text: label.value }, on: { click: [{ do: "navigate", args: { route: to.value } }] } }, holds = ["column", "lazyColumn", "card", "form", "flowColumn"];
        // It goes at the end of the screen's outer layout. A frame keeps its bars around that.
        const under = (n) => (n?.type === "scaffold" ? { ...n, children: [under(n.children?.[0])] } : holds.includes(n?.type) ? { ...n, children: [...(n.children ?? []), node] } : { type: "column", props: { spacing: 12 }, children: [...(n ? [n] : []), node] });
        await rewire(id, { ...it, text: JSON.stringify({ ...d, root: under(d.root) }, null, 2) }, null, `${id} has a new button that opens ${to.value}.`);
      }, text(`${why} Add one for this?`), field("Words on the button", label), field("Opens", to), text("This changes the draft. People see it once the screen is released.", "soft"));
    }
    const rest = all.filter((s) => s !== id); if (!rest.length) return dialog("Connect a button", "", null, text("There is no other screen yet."));
    const save = (from, to) => rewire(id, it, { do: "tap", at: from.at, does: "open", route: to }, `“${from.text}” on ${id} now opens ${to}.`), empty = free.filter((b) => b.does === "nothing");
    if (target && empty.length === 1 && free.length === 1) return save(empty[0], target);
    const from = choose(free.map((b) => [b.at, b.text + (b.does === "open" ? ` (opens ${b.route})` : b.does === "back" ? " (goes back)" : "")]), (empty[0] ?? free[0]).at), to = choose(rest.map((s) => [s, s]), target);
    dialog(`Connect a button on ${id}`, "Connect", () => save(free.find((b) => b.at === from.value), to.value), field("When someone taps", from), field("open", to), text("This changes the draft. People see it once the screen is released.", "soft"));
  }
  /** Leads an arrow from [a] to [b] somewhere else, or nowhere when [to] is missing. */
  async function redirect(a, b, to) {
    const it = await doors(a), those = it.free.filter((d) => d.does === "open" && d.route.replace(/^\/|\/$/g, "") === b);
    if (!those.length) return dialog("Change this arrow", "", null, text("This arrow comes from actions made by hand. Open the screen to change them."));
    const which = choose(those.map((d) => [d.at, d.text])), save = () => { const d = those.find((d) => d.at === which.value); return rewire(a, it, to ? { do: "tap", at: d.at, does: "open", route: to } : { do: "tap", at: d.at, does: "nothing" }, to ? `“${d.text}” on ${a} now opens ${to}.` : `“${d.text}” on ${a} opens nothing now.`); };
    if (to && those.length === 1) return save();
    dialog(to ? "Change this arrow" : "Remove this arrow?", to ? "Change" : "Remove", save, those.length > 1 && field("For which button?", which), text(to ? `It will open ${to}.` : `“${those[0].text}” on ${a} will no longer open ${b}. The button itself stays.`));
  }
  /** Drags the end of an arrow over the [map]. [from] is where it starts, and [done] gets the screen it was let go over, or null. */
  function pull(e, map, from, self, done) {
    e.preventDefault(); e.stopPropagation(); const handle = e.currentTarget, svg = map.querySelector("svg"), line = draw("path", { class: "pull" }); svg.append(line); map.classList.add("pulling"); try { handle.setPointerCapture(e.pointerId); } catch { /* gone already */ }
    let over = null, x = e.clientX, y = e.clientY, timer = 0;
    const aim = () => {
      const box = map.getBoundingClientRect(), to = [x - box.left + map.scrollLeft, y - box.top + map.scrollTop], bend = Math.max(40, Math.abs(to[0] - from[0]) / 2);
      line.setAttribute("d", `M${from}C${from[0] + bend} ${from[1]} ${to[0] - bend} ${to[1]} ${to}`);
      const next = document.elementsFromPoint(x, y).find((n) => n.matches?.(".node:not(.gone)") && n.dataset.id !== self) ?? null; if (next !== over) { over?.classList.remove("aim"); next?.classList.add("aim"); over = next; }
    };
    // Close to its edge the map moves along.
    const roll = () => { const box = map.getBoundingClientRect(), by = (p, low, high) => (p < low + 36 ? -10 : p > high - 36 ? 10 : 0), dx = by(x, box.left, box.right), dy = by(y, box.top, box.bottom); if (dx || dy) { map.scrollBy(dx, dy); aim(); } timer = requestAnimationFrame(roll); };
    const end = (id, moved) => { cancelAnimationFrame(timer); line.remove(); over?.classList.remove("aim"); map.classList.remove("pulling"); handle.onpointermove = handle.onpointerup = handle.onpointercancel = null; removeEventListener("keydown", stop, true); if (moved) run(async () => done(id))(); };
    const stop = (k) => { if (k.key === "Escape") { k.stopPropagation(); end(null, false); } }, start = [x, y];
    addEventListener("keydown", stop, true); handle.onpointermove = (m) => { x = m.clientX; y = m.clientY; aim(); }; handle.onpointercancel = () => end(null, false);
    handle.onpointerup = () => end(over?.dataset.id ?? null, Math.hypot(x - start[0], y - start[1]) > 8); aim(); timer = requestAnimationFrame(roll);
  }

  const showShared = weftShared({ make, icon, head, text, ask, screens, here, at, dialog, run, show, count, ago, input, field, may, current: () => round });

  // ---- Design system ----
  async function showDesign() {
    const mine = round, [{ design }, f] = await Promise.all([ask("GET", here("/design")), ask("GET", here("/flow"))]); if (mine !== round) return;
    const edit = may("Editor"), first = designs.ready[0]; let d = design ? { name: design.name, theme: designs.complete(design.theme) } : { name: "", theme: structuredClone(first.theme) }, night = false, dirty = !design;
    const work = make("div", { className: "design-work" }), stage = make("div", { className: "card proof" }), said = make("span", { className: "good" }); said.setAttribute("role", "status");
    const set = (next, notes = []) => { d = next; dirty = true; said.textContent = ""; draw1(); note.replaceChildren(...notes.map((n) => text(n, "soft"))); }, note = make("div");
    const t = () => d.theme, side = () => (night ? "dark" : "light");
    // A small screen that shows what the choices do.
    const sample = () => {
      const c = t()[side()], r = t().radius ?? {}, g = t().spacing ?? {}, px = (n, or) => `${n ?? or}px`, e = (cls, bg, fg, words, more = {}) => { const n = make("div", { className: cls, textContent: words ?? "" }); if (bg) n.style.background = c[bg]; if (fg) n.style.color = c[fg]; n.style.borderRadius = px(more.r ?? r.medium, 12); n.style.fontSize = `${(more.size ?? 14) * (t().fontScale ?? 1)}px`; return n; };
      const screen = make("div", { className: "mini" }), cardy = e("mini-card", "surfaceContainerHighest", "onSurface"), row = make("div", { className: "mini-row" }), bar = e("mini-bar", "surfaceContainer", "onSurfaceVariant", "", { r: 0 }), field1 = e("mini-field", null, "onSurfaceVariant", "Your name"); field1.style.borderColor = c.outline;
      const like = e("mini-line", null, "onSurface", "Earl Grey", { size: 16 }), about = e("mini-line", null, "onSurfaceVariant", "Black tea with bergamot"); cardy.append(like, about); row.append(e("mini-button", "primary", "onPrimary", "Add to basket", { r: 99 }), e("mini-button", "secondaryContainer", "onSecondaryContainer", "Save", { r: 99 }));
      for (const [i, w] of ["Home", "Search", "You"].entries()) { const p = e("mini-tab", i ? null : "secondaryContainer", i ? "onSurfaceVariant" : "onSecondaryContainer", w, { r: 99, size: 12 }); bar.append(p); }
      const title = e("mini-line", null, "onSurface", "Good morning", { size: 22 }), chip = e("mini-chip", "tertiaryContainer", "onTertiaryContainer", "New", { r: r.small }), wrong = e("mini-line", null, "error", "This field needs an answer", { size: 12 });
      const body = make("div", { className: "mini-body" }, title, chip, cardy, field1, wrong, row); body.style.gap = px(g.medium, 12); body.style.padding = px((g.medium ?? 12) + 4); screen.style.background = c.surface; screen.append(body, bar); screen.setAttribute("aria-hidden", "true"); return screen;
    };
    const families = [...new Set(designs.ready.map(r=>r.family))];
    const family = choose(families.map(v=>[v,v]),designs.ready.find(r=>r.theme.light.primary===t().light.primary)?.family);
    family.setAttribute("aria-label","Design family");
    family.onchange = ()=>draw1();
    const draw1 = () => {
      const c = t()[side()], tab = (label, on) => { const b = make("button", { type: "button", textContent: label, onclick: () => { night = on; draw1(); } }); b.setAttribute("aria-pressed", night === on); return b; };
      stage.replaceChildren(make("div", { className: "row pick" }, tab("Light", false), tab("Dark", true)), sample(), make("h3", { textContent: "Easy to read?" }), make("ul", { className: "plain checks" }, designs.PAIRS.filter(([a, b]) => c[a] && c[b]).map(([a, b, what]) => { const n = designs.contrast(c[a], c[b]), ok = n >= 4.5; return make("li", {}, make("span", { textContent: what }), make("span", { className: ok ? "good" : "bad", textContent: `${n.toFixed(1)} : 1${ok ? "" : ", needs 4.5"}` })); })));
      const seed = make("input", { type: "color", value: (t().light.primary ?? "#0B6E4F").slice(0, 7).toLowerCase(), disabled: !edit }); seed.onchange = () => set({ ...d, theme: { ...t(), ...designs.from(seed.value) } }); seed.setAttribute("aria-label", "Main color");
      const range = (label, value, min, max, step, on) => { const n = make("input", { type: "range", min, max, step, value, disabled: !edit }), out = make("output", { textContent: value }); n.oninput = () => { out.textContent = n.value; }; n.onchange = () => on(Number(n.value)); return make("label", { className: "slide" }, make("span", { textContent: label }), n, out); };
      const swatch = ([k, v]) => { const well = make("input", { type: "color", value: v.length === 9 ? "#" + v.slice(3) : v, disabled: !edit }); well.setAttribute("aria-label", `${k}, ${side()}`); well.onchange = () => set({ ...d, theme: { ...t(), [side()]: { ...c, [k]: well.value.toUpperCase() } } }); return make("label", { className: "swatch" }, well, make("span", {}, make("b", { textContent: k }), make("span", { className: "soft", textContent: v }))); };
      const wall = make("input", { type: "checkbox", checked: t().dynamic === true, disabled: !edit }); wall.onchange = () => set({ ...d, theme: { ...t(), dynamic: wall.checked || undefined } });
      const name = input({ value: d.name, maxLength: 60, placeholder: `${app.name} design`, disabled: !edit }); name.oninput = () => { d.name = name.value; dirty = true; };
      const known = new Set(Object.keys(designs.ready[0].theme.light)), roles = Object.entries(c).filter(([k]) => known.has(k)), own = Object.entries(c).filter(([k]) => !known.has(k));
      work.replaceChildren(part("Theme library", designs.ready.length+" presets with light and dark colors, typography scale, spacing and corners.", field("Design family",family), make("div", { className: "ready" }, designs.ready.filter(r=>r.family===family.value).map((r) => { const b = make("button", { type: "button", disabled: !edit, onclick: () => set({ name: d.name || r.name, theme: { ...structuredClone(r.theme), dynamic: t().dynamic } }) }, make("span", { className: "dots" }, ["primary", "secondaryContainer", "tertiary"].map((k) => { const i = make("i"); i.style.background = r.theme.light[k]; return i; })), r.name); b.setAttribute("aria-pressed", r.theme.light.primary === t().light.primary); return b; })), make("div", { className: "row" }, make("label", { className: "seed" }, seed, "Your own color"), edit && make("button", { type: "button", textContent: "From Figma or a file", onclick: bring }), make("button", { type: "button", textContent: "Save as file", onclick: keep })), note),
        part("Shape and size", "Corners, space between parts, and text.", range("Corners", t().radius?.medium ?? 12, 0, 40, 1, (n) => set({ ...d, theme: { ...t(), radius: { ...t().radius, ...designs.corners(n) } } })), range("Space", t().spacing?.medium ?? 12, 4, 32, 1, (n) => set({ ...d, theme: { ...t(), spacing: { ...t().spacing, ...designs.gaps(n) } } })), range("Text size", t().fontScale ?? 1, 0.8, 1.5, 0.05, (n) => set({ ...d, theme: { ...t(), fontScale: n } })), make("label", { className: "tick" }, wall, "Use the colors of the phone's wallpaper on Android 12 and later")),
        part(`Colors, ${side()}`, "Change any of them by hand.", make("div", { className: "swatches" }, roles.map(swatch)), own.length > 0 && make("h3", { textContent: "Your own names" }), own.length > 0 && make("div", { className: "swatches" }, own.map(swatch))),
        edit && make("div", { className: "row saves" }, make("button", { type: "button", className: "primary", textContent: "Save", onclick: run(async () => { await save(); said.textContent = "Saved"; }) }), make("button", { type: "button", textContent: "Use it in your screens", onclick: run(apply) }), said), part("Name", "", field("Name of this design system", name)));
    };
    const save = async () => { await ask("PUT", here("/design"), { name: d.name, theme: t() }); dirty = false; };
    const apply = async () => {
      const ids = f.screens.map((s) => s.id); if (!ids.length) return dialog("Use it in your screens", "", null, text("There are no screens yet."));
      const ticks = ids.map((id) => make("input", { type: "checkbox", checked: true, value: id })); dialog("Use it in your screens", "Make drafts", async () => { if (dirty) await save(); const { changed, missed } = await ask("POST", here("/design/apply"), { screens: ticks.filter((c) => c.checked).map((c) => c.value) }); said.textContent = `${changed.length ? `${count(changed.length, "draft")} made. Look at them under Screens, and release them when you like.` : "These screens look like this already."}${missed.length ? ` Not changed, because someone is editing them: ${missed.join(", ")}.` : ""}`; }, text("Each screen gets a draft with the new look. People see it once you release it."), make("div", { className: "pick-screens" }, ids.map((id, i) => make("label", { className: "tick" }, ticks[i], id))));
    };
    const bring = () => { const box = make("textarea", { rows: 6, placeholder: "Paste here", spellcheck: false }), file = make("input", { type: "file", accept: ".json,application/json" }); file.onchange = async () => { const one = file.files[0]; if (!one) return; if (one.size > 5_000_000) { $("dialog-say").textContent = "This file is too large."; return; } box.value = await one.text(); };
      dialog("From Figma or a file", "Read it", async () => { const { name, theme, notes } = designs.read(box.value); set({ name: d.name || name, theme: { fontScale: t().fontScale, ...designs.complete(theme), radius: { ...t().radius, ...theme.radius }, spacing: { ...t().spacing, ...theme.spacing } } }, notes); }, text("In Figma, run the Weft plugin and press Copy design system. Files with design tokens work too, such as those of Tokens Studio."), field("What you copied", box), field("Or a file", file)); };
    const keep = () => { const a = make("a", { href: URL.createObjectURL(new Blob([JSON.stringify({ weft: "design", version: 1, name: d.name, theme: t() }, null, 2)], { type: "application/json" })), download: `${app.id}-design.json` }); a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 5000); };
    draw1(); show(make("div", { className: "wide" }, head("Design system", "The colors, corners and spacing all your screens share."), make("div", { className: "design" }, work, stage)));
  }

  // ---- Tests ----
  const VERDICTS = { TooEarly: "Too early to say. It takes 100 people with each version, and 20 who did it.", NoClearDifference: "No clear difference so far.", Better: "The new version does better. This is unlikely to be luck.", Worse: "The new version does worse. This is unlikely to be luck." };
  // Wilson score interval for each conversion proportion.
  function confidence(success, total) {
    if (!total) return "—";
    const p = success / total, z = 1.96, scale = 1 + z*z/total;
    const center = (p + z*z/(2*total)) / scale;
    const half = z * Math.sqrt((p*(1-p) + z*z/(4*total))/total) / scale;
    return [center-half, center+half].map(n => (100*Math.max(0,n)).toFixed(1) + "%").join("–");
  }
  async function showTests() {
    const mine = round, t = await ask("GET", here("/tests")); if (mine !== round) return;
    const rate = (n, of) => (of ? n / of : 0), show100 = (n, of) => (of ? `${(100 * n / of).toFixed(1)}%` : "–");
    const running = t.running.map((r) => {
      const most = Math.max(rate(r.reached, r.people), rate(r.oldReached, r.oldPeople), 0.0001), row = (name, n, of, old) => { const bar = make("i"); bar.style.width = `${100 * rate(n, of) / most}%`; return make("tr", {}, make("th", { textContent: name, scope: "row" }), make("td", { className: "n", textContent: of.toLocaleString("en") }), make("td", { className: "n", textContent: n.toLocaleString("en") }), make("td", { className: "n", textContent: show100(n, of) }), make("td", {}, make("div", { className: old ? "track old" : "track" }, bar))); };
      return card(make("div", { className: "row" }, make("h2", { className: "grow" }, make("a", { href: `#/apps/${at(app.id)}/screens/${at(r.screen)}`, textContent: r.screen })), make("span", { className: "chip on", textContent: "Running" })), text(`${Number(r.percent.toFixed(2))}% see the new version${r.audience ? `, only if ${word(r.audience)}` : ""}.`, "soft"),
        make("table", {}, make("thead", {}, make("tr", {}, ["Version", "People", word(r.goal), "Share", ""].map((h, i) => make("th", { textContent: h, scope: "col", className: i > 0 && i < 4 ? "n" : "" })))), make("tbody", {}, row("New", r.reached, r.people), row("Before", r.oldReached, r.oldPeople, true))),
        text("95% conversion intervals · New " + confidence(r.reached,r.people) + " · Before " + confidence(r.oldReached,r.oldPeople), "soft"),
        text(VERDICTS[r.verdict], r.verdict === "Worse" ? "bad" : r.verdict === "Better" ? "good" : ""), r.failing ? text(`${count(r.failing, "person", "people")} had a problem with the new version.`, "bad") : null);
    });
    const goal = input({ required: true, maxLength: 64, placeholder: "ordered", pattern: "[A-Za-z0-9_][A-Za-z0-9_.:\\-]*", title: "Letters, digits, dots, dashes and underscores" }); goal.setAttribute("aria-label", "Name of an event");
    const toggle = (name, on) => async () => { await ask("POST", here("/goals"), { name, on }); app.goals = on ? [...app.goals, name] : app.goals.filter((g) => g !== name); await showTests(); };
    show(head("A/B tests", "Show two versions of a screen and see which one gets more people to do something."), ...running,
      card(make("h2", { textContent: "Start a test" }), !t.goals.length ? text("First add a goal below.", "soft") : !t.screens.length ? text("First release a screen to everyone.", "soft") : [text("Open a screen, change it, and choose Run an A/B test. Its goals are the ones below.", "soft"), make("div", { className: "row" }, t.screens.map((s) => make("a", { className: "side-cta", href: `#/apps/${at(app.id)}/screens/${at(s)}` }, icon("screens"), s)))]),
      card(make("h2", { textContent: "Goals" }), text("A goal is an event your app sends, such as ordered. Each person counts once per test.", "soft"), t.goals.length ? make("ul", { className: "plain" }, t.goals.map((g) => make("li", { className: "row" }, make("span", { className: "grow", textContent: word(g) }), may("Releaser") && button("Remove", toggle(g, false), "link")))) : null,
        may("Releaser") && make("form", { className: "row", onsubmit: run(async () => toggle(goal.value, true)()) }, goal, make("button", { textContent: "Add a goal" }))),
      t.ended.length ? card(make("h2", { textContent: "Finished" }), make("table", {}, make("thead", {}, make("tr", {}, ["Screen", "When", "Result", "Afterwards"].map((h) => make("th", { textContent: h, scope: "col" })))), make("tbody", {}, t.ended.map((e) => make("tr", {}, make("td", { textContent: e.screen }), make("td", { textContent: `${when(e.from)} – ${when(e.to)}` }), make("td", { textContent: word(e.result || e.about) }), make("td", { textContent: e.kept ? "New version for everyone" : "Back to the version before" })))))) : null);
  }

  // ---- Events ----
  let days = 14, event = null;
  async function showEvents() {
    const range = app.advanced === false ? 7 : days;
    const mine = round, d = await ask("GET", here(`/events?days=${range}`)); if (mine !== round) return;
    const span = choose(app.advanced === false ? [[7, "Last 7 days"]] : [[7, "Last 7 days"], [14, "Last 14 days"], [30, "Last 30 days"], [90, "Last 90 days"]], range); span.setAttribute("aria-label", "Time"); span.onchange = run(async () => { days = Number(span.value); await showEvents(); });
    const top = head("Events", "How often something happened in your app.", span);
    if (!d.events.length) return show(top, telemetry(false), empty("events", "Nothing was counted in this time", "Opened screens and problems count by themselves once your app is connected, and so does everything a screen sends with track.", make("a", { className: "cta small", href: `#/apps/${at(app.id)}/settings`, textContent: "How to connect your app" })));
    const one = d.events.find((e) => e.name === event) ?? d.events[0]; event = one.name; const sum = (e) => e.counts.reduce((a, b) => a + b, 0);
    const places = Object.entries(one.screens).filter(([s]) => s);
    show(top, telemetry(false), card(make("h2", { textContent: `${word(one.name)}, per day` }), charts.chart(d.days, one.counts, word(one.name)), places.length ? make("p", { className: "soft", textContent: `By screen: ${places.map(([s, n]) => `${s} ${n.toLocaleString("en")}`).join(", ")}` }) : null),
      card(make("table", {}, make("thead", {}, make("tr", {}, make("th", { textContent: "Event", scope: "col" }), make("th", { className: "n", textContent: "Times", scope: "col" }), make("th", { className: "n", textContent: "Today", scope: "col" }), make("th", { textContent: "Goal for tests", scope: "col" }))), make("tbody", {}, d.events.map((e) => {
        const auto = e.name === "screen_opened" || e.name === "problem", on = d.goals.includes(e.name), tick = make("input", { type: "checkbox", checked: on, disabled: !may("Releaser"), onchange: run(async () => { await ask("POST", here("/goals"), { name: e.name, on: !on }); await showEvents(); }) }); tick.setAttribute("aria-label", `Use ${word(e.name)} as a goal`);
        const r = make("tr", {}, make("td", {}, make("button", { type: "button", className: "link", textContent: word(e.name), onclick: run(async () => { event = e.name; await showEvents(); }) })), make("td", { className: "n", textContent: sum(e).toLocaleString("en") }), make("td", { className: "n", textContent: e.counts.at(-1).toLocaleString("en") }), make("td", {}, auto ? make("span", { className: "soft", textContent: "Counted by itself" }) : tick)); r.setAttribute("aria-selected", e === one); return r;
      })))), text("These count how often something happened, not how many people did it. Days are in UTC.", "soft"));
  }

  // ---- Screen problems ----
  async function showProblems() {
    const mine = round, [{ problems }, d] = await Promise.all([ask("GET", here("/problems")), ask("GET", here("/events?days=14"))]); if (mine !== round) return;
    const time = (t) => new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(t), days = d.events.find((e) => e.name === "problem")?.counts, about = (p) => [p.revision ? `Version ${p.revision}` : "While it loaded", p.versions.length && `app ${p.versions.join(", ")}`, p.platforms.length && p.platforms.join(", "), p.node && `at ${p.node}`].filter(Boolean).join(" · ");
    show(head("Screen problems", "Why a screen, or a part of it, did not show. Crashes of the app itself are under Crash reports."),
      days && card(make("h2", { textContent: "Problems, per day" }), charts.chart(d.days, days, "Problems")),
      problems.length ? problems.map((p) => { const e = card(make("div", { className: "row" }, make("h2", { className: "grow", textContent: p.message }), make("span", { className: "chip bad times", textContent: count(p.count, "time") })), make("p", {}, make("a", { href: `#/apps/${at(app.id)}/screens/${at(p.screen)}`, textContent: p.screen }), make("span", { className: "soft", textContent: ` · ${about(p)}` })), make("div", { className: "row" }, make("span", { className: "soft grow", textContent: p.first === p.last ? time(p.last) : `First ${time(p.first)}, last ${time(p.last)}` }), p.revision && button("View revision", async () => {
        const version = await screens("GET", "screens/" + at(p.screen) + "/versions/" + at(p.revision));
        if (mine === round) dialog(p.screen + " · " + p.revision, "", null, make("pre", { textContent: version.text }));
      }, "link"), may("Editor") && button("Mark as fixed", async () => { await ask("POST", here("/problems/solved"), { key: p.key }); await showProblems(); }))); e.classList.add("trouble"); return e; }) : empty("problems", "No problems to look at", "Your app reports them once it is connected with onProblem = portal::report. A problem you marked as fixed comes back if it happens again."));
  }

  // ---- Access for scripts ----
  async function showTokens() {
    const mine = round, owner = app.role === "Owner", tokens = owner ? (await ask("GET", here("/tokens"))).tokens : null, whole = await ask("GET", here("")); if (mine !== round) return;
    const url = `${whole.url}/apps/${at(app.id)}/screens/api`, auth = `  -H "Authorization: Bearer $WEFT_TOKEN" -H "Weft-Dashboard: 1"`;
    const release = `jq '{release: true, document: .}' home.json |\n  curl --fail-with-body -X PUT "${url}/screens/home" \\\n${auth} \\\n  -H "Content-Type: application/json" --data-binary @-`, save = `curl --fail-with-body "${url}/export" \\\n${auth} -o screens.json`;
    const example = (title, about, code) => card(make("h2", { textContent: title }), text(about, "soft"), make("pre", { textContent: code }), copier(() => code)), NAMES = { Viewer: "Can look", Editor: "Can edit", Releaser: "Can release" };
    const add = () => { const name = input({ required: true, maxLength: 60, placeholder: "GitHub Actions" }), role = choose(Object.entries(NAMES), "Releaser"), lifetime = choose([[7,"7 days"],[30,"30 days"],[90,"90 days"],[365,"1 year"],[0,"No expiration"]], 90); dialog("New token", "Make a token", async () => { const { token } = await ask("POST", here("/tokens"), { name: name.value, role: role.value, days: Number(lifetime.value) }); setTimeout(async () => { await showTokens(); shareLink("Copy your token", token, "It is only shown now. Keep it like a password, for example as a secret of your build server.", "Token"); }); }, field("Name", name, "What uses it, so you know later whether you still need it."), field("It", role), field("Expires after", lifetime)); };
    show(head("API access", "Keep screens in your repository, and let your build server save and release them here.", owner && make("button", { type: "button", className: "primary", textContent: "New token", onclick: add })),
      owner ? card(make("h2", { textContent: "Tokens" }), tokens.length ? make("ul", { className: "plain" }, tokens.map((t) => make("li", { className: "row" }, make("span", { className: "grow" }, t.name, make("div", { className: "soft", textContent: `${NAMES[t.role]} · ${t.uses} authentications · ${t.expires ? (t.expires <= Date.now() ? "expired " : "expires ") + new Date(t.expires).toLocaleString() : "no expiration"} · ${t.used ? `used ${when(t.used)}` : "never used"} · made by ${t.by}` })), make("button", { type: "button", className: "link", textContent: "Delete", onclick: () => dialog(`Delete “${t.name}”?`, "Delete", async () => { await ask("POST", here("/tokens/revoke"), { id: t.id }); await showTokens(); }, text("Scripts that use it stop working at once.")) })))) : text("There are none yet.", "soft")) : card(text("Only an owner of this project can make tokens.", "soft")),
      example("Release a screen", "Sends a whole screen and shows it to everyone. Without release it only becomes a draft. If someone is working on a draft, it stops, unless you add replace: true. Needs jq.", release),
      example("Save all screens to a file", "Import in the Screens page reads this file again.", save));
  }

  // ---- Payments ----
  async function showPayments() {
    const mine = round, [now, whole] = await Promise.all([ask("GET", here("/payments")), ask("GET", here(""))]); if (mine !== round) return; app = whole; const owner = app.role === "Owner", runs = app.platforms.length ? app.platforms : PLACES.map(([k]) => k);
    const NAMES = { GooglePlay: "Google Play", RevenueCat: "RevenueCat", Stripe: "Stripe" }, CAN = { android: ["GooglePlay", "RevenueCat", "Stripe"], ios: ["RevenueCat", "Stripe"], desktop: ["Stripe"], web: ["Stripe"] };
    const pick = PLACES.filter(([k]) => runs.includes(k)).map(([k, label]) => [k, label, choose([["", "Nothing"], ...CAN[k].map((x) => [x, NAMES[x]])], now.use?.[k])]), products = make("textarea", { rows: 4, value: (now.products ?? []).join("\n"), placeholder: "plus_monthly\ncoins_100", spellcheck: false }), cat = (k, hint) => input({ value: now.revenueCat?.[k] ?? "", placeholder: hint, spellcheck: false }), droid = cat("android", "goog_..."), apple = cat("ios", "appl_...");
    const links = make("div", { className: "links" }), rows = [], add = (l) => {
      const p = l?.product ?? {}, one = (label, value, placeholder, type = "text") => { const i = input({ value: value ?? "", placeholder, type }); i.setAttribute("aria-label", label); return i; }, r = { id: one("Product id", p.id, "plus"), title: one("Name", p.title, "Plus"), price: one("Price", p.price, "€5 a month"), url: one("Payment link", l?.url, "https://buy.stripe.com/...", "url"), about: p.description ?? "", sub: !!p.subscription };
      const e = make("div", { className: "link-row" }, r.id, r.title, r.price, r.url, make("button", { type: "button", className: "link", textContent: "Remove", onclick: () => { rows.splice(rows.indexOf(r), 1); e.remove(); } })); rows.push(r); links.append(e); };
    (now.stripe ?? []).forEach(add); const store = make("section", { className: "card" }), rc = make("section", { className: "card" }), stripe = make("section", { className: "card" }), said = make("span", { className: "good" }), code = make("pre"); said.setAttribute("role", "status");
    const used = () => Object.fromEntries(pick.filter(([, , s]) => s.value).map(([k, , s]) => [k, s.value]));
    const CODE = { GooglePlay: "// Android: weft-play-billing\nval purchases = PlayPurchases(context, activity = { currentActivity })", RevenueCat: "// Android and iOS: weft-revenuecat\nval purchases = RevenueCatPurchases(apiKey = settings.revenueCat.getValue(platform), userId = installId)", Stripe: "// Stripe: opens the payment page\nval purchases = PaymentLinks(settings.stripe, prepare = { \"$it?client_reference_id=$installId\" }) { url -> uriHandler.openUri(url) }" };
    const follow = () => { const all = new Set(Object.values(used())); store.hidden = !all.has("GooglePlay") && !all.has("RevenueCat"); rc.hidden = !all.has("RevenueCat"); stripe.hidden = !all.has("Stripe"); if (!stripe.hidden && !rows.length && owner) add(); droid.parentElement.hidden = used().android !== "RevenueCat"; apple.parentElement.hidden = used().ios !== "RevenueCat";
      code.textContent = all.size ? "val settings = portal.payments() ?: PaymentSettings()\n" + [...all].map((x) => CODE[x]).join("\n") + "\nval config = WeftConfig(transport, device = DeviceServices(purchases = purchases))" : "Choose a service first."; };
    pick.forEach(([, , s]) => { s.onchange = follow; });
    store.append(make("h2", { textContent: "Products" }), text("The ids from the Play Console, App Store Connect or RevenueCat, one per line. Names and prices come from the store, in each person's currency.", "soft"), field("Product ids", products));
    rc.append(make("h2", { textContent: "RevenueCat" }), text("The public keys, from Project settings, API keys. Never paste a key that begins with sk_.", "soft"), field("Key for Android", droid), field("Key for iOS", apple));
    stripe.append(make("h2", { textContent: "Stripe" }), text("Make a payment link in Stripe for each product. People pay on Stripe's page, and Stripe tells your server. The app itself cannot see whether they paid.", "soft"), links, owner && make("div", {}, make("button", { type: "button", className: "link", textContent: "Add a product", onclick: () => add() })));
    const settings = () => { const use = used(), keys = {}; if (use.android === "RevenueCat") keys.android = droid.value.trim(); if (use.ios === "RevenueCat") keys.ios = apple.value.trim();
      return { use, products: [...new Set(products.value.split(/[\s,]+/).filter(Boolean))], revenueCat: keys, stripe: rows.filter((r) => r.id.value.trim() || r.url.value.trim()).map((r) => ({ url: r.url.value.trim(), product: { id: r.id.value.trim(), title: r.title.value.trim(), price: r.price.value.trim(), description: r.about, subscription: r.sub } })) };
    };
    const sandbox = async () => {
      const config = settings();
      await ask("POST", here("/payments/sandbox"), config);
      if (mine !== round) return;
      const routes = Object.entries(config.use).flatMap(([platform,provider]) =>
        (provider === "Stripe" ? config.stripe.map(s => s.product.id) : config.products).map(id => [platform,provider,id].join(" · ")));
      const item = choose(routes.map(r => [r,r]),routes[0]);
      const result = text("", "soft");
      dialog("Payment sandbox","",null,text("Configuration validated. Simulate an outcome without saving, contacting a provider or charging anyone.", "soft"),
        field("Checkout",item),make("div",{className:"row"},["Purchased","Cancelled","Declined"].map(status =>
          button(status, () => { result.textContent = item.value + " · " + status; }))),result);
    };
    const form = make("form", { className: "pay", onsubmit: run(async () => {
      said.textContent = ""; await ask("PUT", here("/payments"), settings()); said.textContent = "Saved."; }) },
      card(make("h2", { textContent: "Who takes the money" }), text("Choose one for each platform.", "soft"), pick.map(([, label, s]) => field(label, s)), text("For digital goods, Google and Apple usually ask apps to use their own payments. Check their rules before you choose Stripe on a phone.", "soft small")), store, rc, stripe,
      owner && make("div", { className: "row saves" }, button("Test in sandbox",sandbox), make("button", { className: "primary", textContent: "Save" }), said));
    if (!owner) form.querySelectorAll("input, select, textarea").forEach((e) => { e.disabled = true; });
    follow(); show(head("Payments", "Sell in your app with Google Play, RevenueCat or Stripe. A button on any screen can then use the purchase action."), !owner && text("Only an owner can change this.", "soft"), form,
      card(make("h2", { textContent: "In your app" }), text("Your app gets these settings from the portal. Everything here is public. Let your own server check each purchase before it unlocks something valuable.", "soft"), code, copier(() => code.textContent)));
  }

  // ---- AI and tools ----
  async function showAi() {
    const mine = round, now = await ask("GET", here("/ai")), whole = await ask("GET", here("")); if (mine !== round) return; const owner = whole.role === "Owner";
    const KINDS = [["Claude", "Claude", "Make a key in the Claude Console.", "claude-opus-5-6"], ["OpenAI", "ChatGPT", "Make a key on the OpenAI platform. A ChatGPT plan does not include one.", ""], ["Gemini", "Gemini", "Make a key in Google AI Studio.", ""], ["Compatible", "Another service", "Anything with OpenAI's chat completions: Ollama, OpenRouter, Mistral, Groq and more.", ""]];
    let kind = now.provider ?? "Claude"; const form = make("div"), said = make("span", { className: "good" }); said.setAttribute("role", "status");
    const drawForm = () => {
      const [, name, about, first] = KINDS.find(([k]) => k === kind), saved = now.provider === kind, model = input({ value: saved ? now.model : first, required: true, maxLength: 200, placeholder: "Name of the model" }), known = make("datalist", { id: "ai-models" }); model.setAttribute("list", "ai-models");
      const key = make("input", { type: "password", autocomplete: "off", spellcheck: false, maxLength: 500, placeholder: saved && now.key ? "Saved. Paste another one to replace it." : "" }), address = input({ value: saved ? now.address : "", placeholder: now.local ? "http://localhost:11434/v1" : "https://openrouter.ai/api/v1", type: "url" });
      const body = () => ({ provider: kind, model: model.value, key: key.value, address: address.value });
      form.replaceChildren(make("div", { className: "kinds" }, KINDS.map(([k, label]) => { const b = make("button", { type: "button", onclick: () => { kind = k; said.textContent = ""; drawForm(); } }, label, now.provider === k && make("span", { className: "tag", textContent: "In use" })); b.setAttribute("aria-pressed", k === kind); return b; })),
        make("form", { className: "form", onsubmit: run(async () => { said.textContent = ""; await ask("PUT", here("/ai"), body()); await showAi(); }) }, text(about, "soft"), kind === "Compatible" && field("Address", address), field(kind === "Compatible" ? "Key, if it needs one" : "Key", key, "It is encrypted on this server, and nobody can read it here again."),
          field("Model", model), known, make("div", { className: "row" }, make("button", { className: "primary", textContent: saved ? "Save" : `Use ${name}` }), make("button", { type: "button", textContent: "Test the key", onclick: run(async () => { said.textContent = "Asking…"; try { const { models } = await ask("POST", here("/ai/models"), body()); known.replaceChildren(...models.map((m) => new Option(m, m))); said.textContent = `It works. ${count(models.length, "model")} to choose from under Model.`; } catch (x) { said.textContent = ""; throw x; } }) }), saved && make("button", { type: "button", className: "link", textContent: "Disconnect", onclick: () => dialog("Disconnect AI?", "Disconnect", async () => { await ask("DELETE", here("/ai")); await showAi(); }, text("The saved key is deleted.")) }), said)));
    };
    const url = whole.url.replace(/\/$/, "") + "/mcp", TOOLS = [
      ["Claude Code", "Run this in your project's folder.", `claude mcp add --transport http weft ${url} \\\n  --header "Authorization: Bearer $WEFT_TOKEN"`],
      ["Codex", "Add this to ~/.codex/config.toml.", `[mcp_servers.weft]\nurl = "${url}"\nbearer_token_env_var = "WEFT_TOKEN"`],
      ["Gemini CLI", "Add this to ~/.gemini/settings.json.", JSON.stringify({ mcpServers: { weft: { httpUrl: url, headers: { Authorization: "Bearer $WEFT_TOKEN" } } } }, null, 2)],
      ["Cursor", "Add this to .cursor/mcp.json.", JSON.stringify({ mcpServers: { weft: { url, headers: { Authorization: "Bearer ${env:WEFT_TOKEN}" } } } }, null, 2)],
      ["VS Code", "Add this to .vscode/mcp.json. It asks for the token.", JSON.stringify({ inputs: [{ type: "promptString", id: "weft-token", description: "Weft token", password: true }], servers: { weft: { type: "http", url, headers: { Authorization: "Bearer ${input:weft-token}" } } } }, null, 2)]];
    let tool = 0; const how = make("div"), drawTool = () => { const [, about, code] = TOOLS[tool]; how.replaceChildren(make("div", { className: "kinds" }, TOOLS.map(([label], i) => { const b = make("button", { type: "button", textContent: label, onclick: () => { tool = i; drawTool(); } }); b.setAttribute("aria-pressed", i === tool); return b; })), text(about, "soft"), make("pre", { textContent: code }), copier(() => TOOLS[tool][2])); };
    drawTool(); if (owner) drawForm();
    show(head("AI and tools", "Describe a screen and let AI draft it, or let your coding tool work on your screens."),
      card(make("h2", { textContent: "Write screens with AI" }), text("Editors can describe a screen, copy one from a screenshot, plan a whole flow, change or repair a screen, translate it and make it accessible. They see every result before it is used. What they write, their picture and the screen they change are sent to the service you choose.", "soft"),
        now.provider && !now.works && text("The saved key cannot be read any more, because the server's secret changed. Paste it again.", "bad"),
        !owner ? text(now.provider ? `${KINDS.find(([k]) => k === now.provider)[1]} is connected, with ${now.model}.` : "An owner of this project can connect a service.") : now.ready ? form : text("This portal cannot keep keys yet. Whoever runs it has to set PORTAL_SECRET.")),
      card(make("h2", { textContent: "Connect your coding tool" }), text("Weft has an MCP server. Your tool can read screens and how they lead to each other, look up components, check, repair and translate screens, and save drafts. With a token that can release, it can also release. It can never approve a draft.", "soft"),
        make("ol", { className: "steps-plain" }, make("li", {}, "Make a token under ", make("a", { href: `#/apps/${at(app.id)}/api`, textContent: "API access" }), ". “Can edit” is enough for drafts."), make("li", {}, "Save it on your computer as WEFT_TOKEN."), make("li", {}, "Add Weft to your tool:")), how,
        text("ChatGPT and Claude on the web only connect to servers on the internet that offer a sign-in of their own, which this one does not have yet.", "soft")));
  }

  // ---- Team ----
  async function showTeam() {
    const mine = round; app = await ask("GET", here("")); if (mine !== round) return; const owner = app.role === "Owner";
    const pending = owner ? (await ask("GET", here("/invites"))).pending : [];
    if (mine !== round) return;
    const change = (email, role) => async () => { await ask("POST", here("/members"), role?.startsWith("@") ? {email, custom:role.slice(1)} : { email, role }); if (email === me.email && !role) location.hash = "#/"; else await showTeam(); };
    const invite = () => { const role = choose(ORDER.map((r) => [r, ROLES[r]]), "Editor"); dialog("Invite someone", "Make a link", async () => { const { link } = await ask("POST", here("/invites"), { role: role.value }); await showTeam(); setTimeout(() => shareLink("Send this link", link, "It works once, for 7 days. Whoever opens it joins the team, so only send it to the person you mean.")); }, field("They", role)); };
    const CAN = [["See screens, flows, tests and events", 0], ["Comment on drafts and approve them", 1], ["Change drafts", 2], ["Release, and run tests", 3], ["Change the team and the settings", 4]];
    show(head("Team", `${count(app.members.length, "person", "people")} can open this project.`, owner && make("button", { type: "button", className: "primary", textContent: "Invite someone", onclick: invite })),
      card(make("table", { className: "members" }, make("thead", {}, make("tr", {}, ["Person", "Role", ""].map((h) => make("th", { scope: "col", textContent: h })))), make("tbody", {}, app.members.map((m) => {
        const role = choose([...ORDER.map(r => [r, ROLES[r]]), ...app.customRoles.map(r => ["@" + r.name, r.name])], m.custom ? "@" + m.custom : m.role); role.setAttribute("aria-label", `Role of ${m.name}`); role.onchange = run(async () => { try { await change(m.email, role.value)(); } catch (x) { role.value = m.custom ? "@" + m.custom : m.role; throw x; } });
        const out = m.email === me.email ? "Leave" : "Remove";
        return make("tr", {}, make("td", {}, make("div", { className: "person" }, sign(m.name, "", m.photo), make("div", {}, make("b", { textContent: m.name }), make("div", { className: "soft", textContent: m.title ? `${m.title} · ${m.email}` : m.email })))), make("td", {}, owner ? role : m.custom || ROLES[m.role]), make("td", { className: "n" }, (owner || m.email === me.email) && make("button", { type: "button", className: "link", textContent: out, onclick: () => dialog(m.email === me.email ? "Leave this team?" : `Remove ${m.name}?`, out, change(m.email, null), text("They can be invited again.")) })));
      })))), may("Editor") && card(make("h2", { textContent: "Testers" }), text("These phones show drafts, before anyone else sees them. The id is the one your app gives as user, so let the app show it on a hidden page.", "soft"),
        app.testers.length ? make("ul", { className: "plain" }, app.testers.map((t) => make("li", { className: "row" }, make("span", { className: "grow" }, t.name, make("div", { className: "soft", textContent: t.id })), button("Remove", async () => { await ask("POST", here("/testers"), { name: t.name }); await showTeam(); }, "link")))) : null,
        button("Add a tester", async () => { const name = input({ required: true, maxLength: 60, placeholder: "Ann's phone" }), id = input({ required: true, minLength: 6, maxLength: 200 }); dialog("Add a tester", "Add", async () => { await ask("POST", here("/testers"), { name: name.value, id: id.value }); await showTeam(); }, field("Name", name), field("User id", id)); })),
      owner && pending.length > 0 && card(make("h2", {textContent:"Pending invitations"}), pending.map(t =>
        make("div", {className:"row"}, text(ROLES[t.role] + " · " + t.by + " · expires " + when(t.until)),
          button("Revoke", async () => { await ask("POST",here("/invites/revoke"),{id:t.id}); await showTeam(); })))),
      (owner || app.customRoles.length > 0) && card(make("h2", {textContent:"Custom roles"}),
        text("Assign a custom role after the person joins. Invite them as a viewer first.", "soft"),
        app.customRoles.map(r => make("div",{className:"row"}, text(r.name + " · " + ROLES[r.level] + (r.approve ? " · Can approve" : " · Cannot approve")),
          owner && button("Delete role",async () => { await ask("POST",here("/roles"),{name:r.name,remove:true}); await showTeam(); }))),
        owner && button("New role", () => {
          const name = input({required:true,maxLength:40}), level = choose([["Viewer","View"],["Editor","View and edit"],["Releaser","View, edit and release"]],"Viewer"), approve = input({type:"checkbox"});
          dialog("New role","Create",async () => {
            await ask("POST",here("/roles"),{name:name.value,level:level.value,approve:approve.checked}); await showTeam();
          },field("Name",name),field("Access",level),make("label",{className:"tick"},approve,"Approve drafts"));
        })),
      card(make("h2", { textContent: "What each role can do" }), make("div", { className: "scroll" }, make("table", { className: "roles" }, make("thead", {}, make("tr", {}, ["", ...ORDER.map((r) => ROLES[r])].map((h) => make("th", { scope: "col", textContent: h })))), make("tbody", {}, CAN.map(([what, from]) => make("tr", {}, make("th", { scope: "row", textContent: what }), ORDER.map((_, i) => make("td", { className: i >= from ? "good" : "soft", textContent: i >= from ? "✓" : "–", ariaLabel: i >= from ? "Yes" : "No" })))))))));
  }

  // ---- Settings ----
  const environmentPicker = value => choose([["","Unassigned"], ...["Development","Staging","Production"].map(s => [s,s])], value);
  async function showSettings() {
    const mine = round; app = await ask("GET", here("")); if (mine !== round) return; const owner = app.role === "Owner";
    const runs = placeNames(app.platforms), code = snippet(app, runs[0] ?? "Android");
    const environment = environmentPicker(app.environment);
    const animation = input({type:"file",accept:".json,application/json"});
    const asset = input({readOnly:true,placeholder:"Public animation URL"});
    const upload = async () => {
      const file = animation.files[0];
      if (!file || file.size > 199000) throw Error("Choose a Lottie JSON file under 199 KB.");
      const data = JSON.parse(await file.text());
      if (mine !== round) return;
      asset.value = (await ask("POST",here("/animations"),{animation:data})).url;
    };
    const parts = [head("Settings", `How ${app.name} is set up, and how your app reaches it.`), part("Connect your app", "Add weft-ktor and weft-compose, and paste this. The app then shows what you release here.", make("pre", { textContent: code }), make("div", { className: "row" }, make("button", { type: "button", textContent: "Copy", onclick: async (e) => { await navigator.clipboard.writeText(code).catch(() => {}); e.target.textContent = "Copied"; } }),
      owner && make("button", { type: "button", textContent: "Change the key", onclick: () => dialog("Change the key?", "Change it", async () => { await ask("POST", here("/key")); await showSettings(); }, text("Copies of the app with the old key stop getting changes until they are updated. They keep showing the screens they have saved.")) })))];
    if (may("Editor") && !app.closed) parts.push(part("Lottie animations",
      "Upload a public, self-contained JSON animation under 199 KB. Use its URL in a Lottie component.",
      field("Animation",animation),button("Upload animation",upload),field("URL",asset),copier(() => asset.value)));
    if (owner) {
      const [places, ticked] = placesOf(app.platforms.length ? app.platforms : PLACES.map(([k]) => k)), name = input({ value: app.name, required: true, maxLength: 60 }), start = input({ value: app.start ?? "", placeholder: "home" }), ok = make("input", { type: "checkbox", checked: app.needsApproval }), slack = input({ type: "url", maxLength: 300, placeholder: app.slack ? "Connected. Paste another address to replace it." : "https://hooks.slack.com/services/..." }), noSlack = make("input", { type: "checkbox" }), facts = make("div"), rows = [];
      const add = (k = "", v = []) => { const n = input({ value: k, placeholder: "plan" }), values = input({ value: v.join(", "), placeholder: "Any value, or a list: free, plus" }), row = { n, values }; n.setAttribute("aria-label", "Name of the fact"); values.setAttribute("aria-label", "Its values"); values.className = "grow"; const e = make("div", { className: "row" }, n, values, make("button", { type: "button", className: "link", textContent: "Remove", onclick: () => { rows.splice(rows.indexOf(row), 1); e.remove(); } })); e.style.marginBottom = "8px"; rows.push(row); facts.append(e); }; for (const [k, v] of Object.entries(app.facts)) add(k, v);
      const said = make("span", { className: "good" }); said.setAttribute("role", "status");
      parts.push(make("form", { className: "settings", onsubmit: run(async () => { said.textContent = ""; await ask("PUT", here("/settings"), { environment: environment.value, platforms: ticked(), name: name.value, start: start.value.trim(), needsApproval: ok.checked, ...(noSlack.checked ? { slack: "" } : slack.value.trim() ? { slack: slack.value.trim() } : {}), facts: Object.fromEntries(rows.filter((r) => r.n.value.trim()).map((r) => [r.n.value.trim(), r.values.value.split(",").map((v) => v.trim()).filter(Boolean)])) }); await list(); if (noSlack.checked || slack.value.trim()) { await showSettings(); return; } said.textContent = "Saved"; }) }, part("General", "The name your team sees, and where the app starts.", field("Name", name), field("Environment", environment, "Each environment uses a separate project and key. Use Copy below to create another. Changing this label keeps all data in place."), places, field("First screen", start, "Where the app starts. Flows begins there.")), part("Releases", "Who has to agree, and who hears about it.", make("label", { className: "tick" }, ok, "Someone else has to approve a draft before it is released"),
        field("Slack", slack, "Tells a channel about releases, and when one is taken back because of problems. Make an incoming webhook in Slack and paste its address."), app.slack && make("label", { className: "tick" }, noSlack, "Disconnect Slack")),
        part("What releases can be aimed at", "Your app sends these facts about the person using it. A list of values helps to avoid typing mistakes.", facts, make("div", {}, make("button", { type: "button", className: "link", textContent: "Add a fact", onclick: () => add() }))), make("div", { className: "row saves" }, make("button", { className: "primary", textContent: "Save" }), said)),
        part(app.closed ? "This app is closed" : "Close this app", app.closed ? "It gets no screens, and nobody can change it. Nothing was deleted." : "It stops getting screens, and nobody can change it. Nothing is deleted, and you can open it again.",
          make("button", { type: "button", className: app.closed ? "" : "danger", textContent: app.closed ? "Open it again" : "Close", onclick: () => dialog(app.closed ? "Open it again?" : `Close ${app.name}?`, app.closed ? "Open it" : "Close it", async () => { await ask("POST", here("/closed"), { closed: !app.closed }); await showSettings(); }, text(app.closed ? "It gets its screens again." : "People who use the app now only see what their phone has saved.")) })));
    }
    if (ORDER.indexOf(app.role) >= ORDER.indexOf("Editor")) parts.splice(owner ? parts.length - 1 : parts.length, 0, part("Copy this project", "Makes a new project with the same screens, as drafts, and the same settings. Useful for trying things out before your users see them. The team, the numbers and the key are not copied.",
      make("button", { type: "button", textContent: "Copy", onclick: () => { const target = environmentPicker("Staging"), name = input({ value: `${app.name} staging`.slice(0, 60), required: true, maxLength: 60 }); dialog("Copy this project", "Make the copy", async () => { const { id } = await ask("POST", here("/copy"), { name: name.value, environment: target.value }); location.hash = "#/apps/" + at(id); }, field("Name of the copy", name), field("Environment", target)); } })));
    show(...parts);
  }

  // ---- Your account ----
  const device = (b) => { const name = /Edg\//.test(b) ? "Edge" : /Firefox\//.test(b) ? "Firefox" : /OPR\//.test(b) ? "Opera" : /Chrome\//.test(b) ? "Chrome" : /Safari\//.test(b) ? "Safari" : "A browser", on = /iPhone/.test(b) ? "iPhone" : /iPad/.test(b) ? "iPad" : /Android/.test(b) ? "Android" : /Mac OS/.test(b) ? "Mac" : /Windows/.test(b) ? "Windows" : /Linux/.test(b) ? "Linux" : ""; return on ? `${name} on ${on}` : name; };
  /** The middle of a picture, small enough to send, without the place and time a camera writes into it. */
  async function square(file) {
    let img; try { img = await createImageBitmap(file); } catch { throw new Error("This picture cannot be read."); }
    const side = Math.min(img.width, img.height), c = make("canvas", { width: 256, height: 256 }), g = c.getContext("2d"); g.fillStyle = "#fff"; g.fillRect(0, 0, 256, 256); g.drawImage(img, (img.width - side) / 2, (img.height - side) / 2, side, side, 0, 0, 256, 256);
    const b = await new Promise((done) => c.toBlob(done, "image/jpeg", .86)), all = new Uint8Array(await b.arrayBuffer()); let t = ""; for (const x of all) t += String.fromCharCode(x); return btoa(t);
  }
  addEventListener("pageshow",e => {
    if (e.persisted && /^#\/(pricing|account\/billing)/.test(location.hash)) open();
  });
  function planName(plan) {
    return plan === "Unknown" ? "Plan unavailable" : plan + " plan";
  }
  function pricingThreads() {
    const strands = Array.from({length:52}, (_,i) => {
      const t = i / 51;
      return draw("path",{fill:"none",stroke:i < 36 ? "#72efba" : "#def99a",
        opacity:.28 + .48*t, "stroke-width":1.2,
        d:["M",-10,35+240*t,"C",155,420-420*t,290,40+455*t,540,365+45*t].join(" ")});
    });
    return draw("svg",{class:"pricing-threads",viewBox:"0 0 540 400",preserveAspectRatio:"none","aria-hidden":"true"},...strands);
  }
  function planMark(name) {
    const colors = {Free:["#77e7bd","#138661"],Pro:["#dafa8f","#6ecd9a"],Team:["#c7bcff","#7763cb"]};
    const [top,base] = colors[name];
    const layers = {Free:1,Pro:2,Team:3}[name];
    return draw("svg",{viewBox:"0 0 64 64","aria-hidden":"true",class:"plan-mark"},
      ...Array.from({length:layers},(_,i)=>draw("g",{transform:"translate(0 "+((layers-1)*6-i*12)+")"},
        draw("path",{d:"M3 29 L32 15 61 29 V35 L32 50 3 35Z",fill:base}),
        draw("path",{d:"M3 29 L32 14 61 29 32 44Z",fill:top}),
        draw("path",{d:"M32 44V50L61 35V29Z",fill:"#002530",opacity:.25}),
        draw("path",{d:"M15 29L32 20 49 29 32 38Z",fill:"none",stroke:base,"stroke-width":1.3}))));
  }
  async function showPlans(account = false) {
    const mine = round;
    let info;
    try { info = await ask("GET", "billing" + (account ? "?refresh=1" : "")); }
    catch (e) {
      if (mine === round) show(card(make("h2",{},"Billing unavailable"),text(e.message),button("Try again",()=>showPlans(account))));
      return;
    }
    if (mine !== round) return;
    const current = info.plans.find(p => p.name === info.plan);
    if (me) {
      me.plan = info.plan;
      document.querySelectorAll(".plan-label").forEach(e => e.textContent = planName(info.plan));
    }
    const manage = async () => {
      const {url} = await ask("POST","billing/manage",{});
      if (mine === round) location.assign(url);
    };
    const subscribe = async plan => {
      const {url} = await ask("POST","billing/checkout",{plan});
      if (mine === round) location.assign(url);
    };
    const sign = plan => make("a",{className:"side-cta",href: plan.price ? "#/pricing/" + plan.name : (opened ? "#/sign-up" : "#/sign-in"),
      textContent:plan.price ? "Sign in to choose " + plan.name : (opened ? "Start free" : "Sign in")});
    function action(plan) {
      if (plan === current) return make("span",{className:"selected-tier",textContent:"Current plan"});
      if (!plan.price && !me) return sign(plan);
      if (!info.enabled) return button("Explore " + plan.name,()=>dialog(planName(plan.name),"",null,
        text("$" + plan.price + " USD per month for up to " + plan.limit + " open projects."),
        text("Only projects you own count. Closing one frees up a slot."),
        text("Checkout is unavailable on this server.")));
      if (!me) return sign(plan);
      if (info.linked && info.status !== "free") return button("Manage subscription",manage);
      if (!plan.price) return null;
      return button("Choose " + plan.name,()=>subscribe(plan.name),plan.name === "Pro" ? "primary" : "");
    }
    const audience = {Free:"Build your first app.",Pro:"Run several apps side by side.",Team:"Manage a portfolio of apps."};
    const benefits = {
      Free: ["Design and release your first app", "Start from an application kit", "Compare drafts in browser device frames"],
      Pro: ["Own up to ten open projects", "Keep client apps in separate projects", "Preview drafts on devices with live QR links"],
      Team: ["Own up to fifty open projects", "Organize projects across teams and clients", "Assign custom project roles and stage releases"],
    };
    const sharedFeatures = [
      "Visual screen and flow editors",
      "App starter kits and design system",
      "SDK bindings and browser device previews",
    ];
    const grid = make("div",{className:"plans-grid"}, info.plans.map(p =>
      make("article",{className:"plan-card" + (p.name === "Pro" ? " featured-plan" : "")},
        make("div",{className:"plan-title"},planMark(p.name),make("h2",{},p.name)),
        text(audience[p.name],"soft"),
        make("div",{className:"plan-price"},make("strong",{},"$" + p.price)," / month"),
        make("b",{},p.limit + " open project" + (p.limit === 1 ? "" : "s")),
        make("ul",{className:"plan-benefits"},...benefits[p.name].map(label=>make("li",{},label))),
        action(p))));
    const compareRow = (label, values) => make("tr",{},make("th",{scope:"row"},label),
      ...values.map(value=>make("td",{},value)));
    const comparison = make("section",{className:"plan-comparison"},
      make("h2",{},"Compare plans"),
      text("Start with the core tools, then add live device previews and advanced release controls as you grow.","soft"),
      make("div",{className:"plan-table-scroll",tabIndex:0,role:"region",ariaLabel:"Plan comparison"},
        make("table",{},
          make("thead",{},make("tr",{},make("th",{scope:"col"},"Feature"),
            ...info.plans.map(p=>make("th",{scope:"col"},p.name)))),
          make("tbody",{},compareRow("Open projects you own",info.plans.map(p=>String(p.limit))),
            compareRow("Portal API tester", ["GET", "GET and writes", "GET and writes"]),
            compareRow("Live QR device previews", ["—", "Included", "Included"]),
            compareRow("Releases", ["Publish to everyone", "Publish, stage and schedule", "Publish, stage and schedule"]),
            compareRow("Event history", ["7 days", "90 days", "90 days"]),
            compareRow("Project collaboration", ["Standard roles", "Custom roles", "Custom roles"]),
            ...sharedFeatures.map(feature=>compareRow(feature,info.plans.map(()=>"Included")))))));
    const faq = make("section",{className:"plan-faq"},make("h2",{},"Pricing questions"),
      ...[
        ["What counts toward my project limit?","Open projects you own count, including projects you co-own. Projects where you only collaborate do not count. Closing a project frees a slot."],
        ["What happens if I downgrade?","Your existing projects remain accessible. To open another project, bring your usage below the new limit or upgrade."],
        ["How do I change or cancel a paid plan?","Open Account → Billing and choose Manage billing. If you cancel, your plan stays active until the current billing period ends."],
      ].map(([question,answer])=>make("details",{},make("summary",{},question),text(answer,"soft"))));
    const usage = current && card(
      make("div",{className:"row"}, make("h2",{className:"grow"},planName(current.name)),
        info.linked && button("Manage billing",manage)),
      text(info.used + " of " + current.limit + " open projects owned"),
      make("progress",{max:current.limit,value:Math.min(info.used,current.limit),ariaLabel:"Open project usage"}),
      info.used >= current.limit && text("Close a project or upgrade before opening another. Existing projects remain accessible.","soft"),
      info.status === "demo" && text("Demo account · No charges","soft"),
      info.ending && text("Cancellation scheduled. Your plan stays active until the billing period ends."),
      info.status && !["demo","free","active"].includes(info.status) && text("Subscription status · " + info.status.replaceAll("_"," ") + ". Check billing for details.","bad"),
      account && location.hash.endsWith("/return") && current.price === 0 && text("No active paid subscription confirmed yet. Refresh after Stripe processes your payment.","soft"),
      account && button("Refresh status",()=>showPlans(true),"link"));
    const terms = text("Prices in USD per account. Paid plans renew monthly until cancelled. Manage or cancel through Stripe. Only open projects you own count toward the limit.","soft plan-terms");
    const content = make("div",{className:"plans-content"},usage,grid,comparison,terms,!account && faq);
    if (account) return show(head("Billing","Your plan and project usage"),content);
    show(make("section",{className:"band pricing-hero"},pricingThreads(),pricingThreads(),
        make("div",{className:"inner"},make("strong",{},"Pricing"),
          make("h1",{},"Start free. ",make("em",{},"Grow with Weft.")),
          text("Design, preview and ship your apps. Compare project limits, live previews, release controls and team features."))),
      make("section",{className:"band pricing-body"},make("div",{className:"inner"},content)),site().foot());
    $("page").classList.add("site");
  }
  const SELF = [["profile", "Profile", "preferences"], ["billing","Billing","payments"], ["security", "Password and sign-in", "lock"], ["devices", "Devices", "devices"], ["admin", "Admin", "lock"], ["people", "Everyone", "team"]], selves = () => SELF.filter(([id]) => !["admin","people"].includes(id) || me.admin);
  const selfAt = (id) => "#/account" + (id === "profile" ? "" : "/" + id);
  /** The menu of the account, with the way back to where the person came from. */
  function selfside(now) {
    const back = make("a", { className: "back", href: app ? `#/apps/${at(app.id)}` : "#/" }, icon("back"), app ? app.name : "Your projects");
    $("side").replaceChildren(make("div", {}, back), make("div", {}, make("small", { textContent: "Your account" }), selves().map(([id, label, sign]) => { const a = make("a", { href: selfAt(id) }, icon(sign), label); a.dataset.tab = id; return a; })), ...(app ? [make("div", {}, make("a", { href: "#/" }, icon("overview"), "Your projects"))] : [])); mark(now);
  }
  /** Asks people to confirm their address, on every page until they did. */
  function nudge(on = !!me?.unconfirmed) {
    $("nudge").hidden = !on; if (!on) { $("nudge").replaceChildren(); return; } if ($("nudge").firstChild) return;
    $("nudge").append(icon("mail"), make("span", { textContent: `Confirm your address. We sent a link to ${me.email}.` }), button("Send it again", async () => { await ask("POST", "me/confirm"); $("nudge").querySelector("span").textContent = `Sent to ${me.email}. Look in your spam folder too.`; }, "link"));
  }
  async function showAccount(wish) {
    const now = selves().find(([id]) => id === wish)?.[0] ?? "profile", mine = round; selfside(now); document.title = `${SELF.find(([id]) => id === now)[1]} · Your account · Weft`;
    try { localStorage.setItem("weft.panel." + me.email, now); } catch {}
    if (now === "billing") return showPlans(true);
    if (now === "admin") {
      const data = await ask("GET","admin/overview");
      if (mine !== round) return;
      const query = input({type:"search",placeholder:"Search by project name or ID",ariaLabel:"Search projects"});
      const list = make("div",{className:"admin-projects"});
      const changeProject = (project, close) => {
        const name = input({value:project.name,required:true,maxLength:60});
        const label = close === undefined ? "Rename project" : close ? "Close project" : "Reopen project";
        dialog(label,"Confirm",async () => {
          await ask("POST","admin/projects/"+at(project.id),close === undefined ? {name:name.value.trim()} : {closed:close});
          await open();
        },close === undefined ? field("Project name",name) : text(close
          ? "Closing " + project.name + " keeps the project and its data, and stops it from serving screens."
          : "Reopening " + project.name + " is subject to the owners’ project limits."));
      };
      const email = input({type:"email",required:true,placeholder:"name@example.com"});
      const details = make("div",{role:"status",className:"admin-subscription"});
      const lookup = async (refreshStatus = false) => {
        if (!email.reportValidity()) return;
        const billing = await ask("POST","admin/subscriptions/inspect",{email:email.value,refresh:refreshStatus});
        const customer = billing.customer;
        details.replaceChildren(
          make("strong",{},billing.email+" · "+planName(billing.plan)),
          text(billing.status.replaceAll("_"," ") + (billing.ending ? " · Cancellation scheduled" : ""),"soft"),
          ...(customer ? [text("Stripe customer "+customer,"soft"),
            make("a",{href:"https://dashboard.stripe.com/customers/"+at(customer),target:"_blank",rel:"noopener noreferrer"}, "Open Stripe customer"),
            make("a",{href:"https://dashboard.stripe.com/test/customers/"+at(customer),target:"_blank",rel:"noopener noreferrer"}, "Open Stripe test customer")] : []),
        );
      };
      const refresh = () => {
        const term = query.value.trim().toLowerCase();
        const items = data.projects.filter(p => [p.name,p.id,p.environment].join(" ").toLowerCase().includes(term));
        list.replaceChildren(...(items.length ? items.map(p => make("div",{className:"row"},
          make("strong",{className:"grow"},p.name),text(p.id,"soft"),text(p.environment || "Default","soft"),
          text(count(p.members,"member"),"soft"),text(p.closed ? "Closed" : "Open","soft"),
          button("Rename",()=>changeProject(p),"link"),
          button(p.closed ? "Reopen" : "Close",()=>changeProject(p,!p.closed),"link"))) : [text("No matching projects.","soft")]));
      };
      query.oninput = refresh;
      refresh();
      return show(head("Admin","Portal accounts and project inventory"), card(make("div",{className:"row"},
        text(count(data.accounts,"account")),text(data.openProjects+" open projects"),text(data.closedProjects+" closed projects"),
        make("a",{href:"#/account/people",className:"side-cta"}, "Manage accounts"))),
        card(make("h2",{},"Projects"),query,list),
        card(make("h2",{},"Subscriptions"),
          text("Look up an account, refresh its Stripe status, and open its customer record to change a subscription.","soft"),
          make("form",{className:"row",onsubmit:run(async ()=>lookup())},
            field("Account email",email),make("button",{type:"submit"},"Look up"),
            button("Refresh from Stripe",()=>lookup(true),"link")),details));
    }
    const showAccount = () => open(), all = now === "people" ? (await ask("GET", "accounts")).accounts : null, { devices } = now === "devices" ? await ask("GET", "me/devices") : { devices: [] }; if (mine !== round) return;
    const myName = input({ value: me.name, required: true, maxLength: 80, autocomplete: "name" }), myTitle = input({ value: me.title ?? "", maxLength: 80, placeholder: "Designer", autocomplete: "organization-title" }), kept = make("span", { className: "good" }), file = make("input", { type: "file", accept: "image/png,image/jpeg,image/webp", hidden: true }); kept.setAttribute("role", "status");
    const again = () => open();
    file.onchange = run(async () => { if (file.files[0]) { await ask("PUT", "me/photo", { data: await square(file.files[0]) }); await again(); } });
    const profile = () => card(make("div", { className: "row photo" }, sign(me.name, "huge", me.photo), make("div", { className: "row" }, make("button", { type: "button", textContent: me.photo ? "Change photo" : "Add a photo", onclick: () => file.click() }), me.photo && button("Remove", async () => { await ask("DELETE", "me/photo"); await again(); }, "link"), file)),
      make("form", { className: "form", onsubmit: run(async () => { kept.textContent = ""; await ask("PUT", "me", { name: myName.value, title: myTitle.value }); await again(); notice(); const said = $("page").querySelector("form [role=status]"); if (said) said.textContent = "Saved."; }) }, field("Name", myName), field("What you do", myTitle, "Shown next to your name. You can leave it empty."), field("Email", input({ value: me.email, disabled: true }), me.unconfirmed ? "Not confirmed yet. Open the link we sent you." : ""), make("div", { className: "row" }, make("button", { className: "primary", textContent: "Save" }), kept)));
    const signed = make("ul", { className: "plain people" }, devices.map((d) => make("li", {}, icon(/Mobile|iPhone|Android/.test(d.browser) ? "screens" : "overview"), make("div", {}, make("b", { textContent: device(d.browser) }), make("div", { className: "soft", textContent: d.here ? "This device" : `Signed in ${d.at ? when(d.at) : "some time ago"}` })), !d.here && button("Sign out", async () => { await ask("POST", "me/devices/end", { id: d.id }); await showAccount(); }))));
    const old = secret("current-password"), next = secret("new-password"), said = make("span", { className: "good" }); said.setAttribute("role", "status");
    const people = () => card(make("table", {}, make("tbody", {}, all.map((a) => make("tr", {}, make("td", {}, make("div", { className: "person" }, sign(a.name), make("div", {}, a.name, make("div", { className: "soft", textContent: a.email + (a.unconfirmed ? " · not confirmed" : "") })))), make("td", { className: "n" }, button("New password link", async () => { const { link } = await ask("POST", "accounts/reset", { email: a.email }); shareLink("Send this link", link, `With it, ${a.name} chooses a new password. It works once, for one day. Whoever opens it gets into the account, so only send it to ${a.name}.`); }, "link"), " ", a.email !== me.email && button("Delete", async () => dialog(`Delete the account of ${a.name}?`, "Delete", async () => { await ask("POST", "accounts/delete", { email: a.email }); await showAccount(); }, text("They leave all teams. What they did stays in the history, under their address. This cannot be undone.")), "link")))))));
    if (now === "profile") return show(head("Profile", "Your teams see this."), profile());
    if (now === "devices") return show(head("Devices", "Where you are signed in."), card(signed), card(make("h2", { textContent: "Sign out everywhere else" }), text("Lost a phone, or used someone else's computer? This signs you out everywhere except here.", "soft"), button("Sign out everywhere else", async () => { await ask("POST", "sign-out-everywhere"); await open(); dialog("Done", "", null, text("Every other device has to sign in again.")); })));
    if (now === "people") return show(head("Everyone", "All accounts on this portal. You set it up, so you can help someone who forgot their password."), people());
    show(head("Password and sign-in", "How you get into your account."), card(make("form", { className: "form", onsubmit: run(async () => { said.textContent = ""; await ask("POST", "password", { ...(me.password ? { old: old.value } : {}), new: next.value }); if (!me.password) { me.password = true; await showAccount(); return; } old.value = next.value = ""; said.textContent = "Changed. Other devices are signed out."; }) }, make("h2", { textContent: me.password ? "Change your password" : "Choose a password" }), me.password ? field("Current password", old) : text("You sign in with Google. With a password, you can also sign in without it.", "soft"), field("New password", next, "At least 10 characters. A few words are fine."), make("div", { className: "row" }, make("button", { className: "primary", textContent: me.password ? "Change" : "Save" }), said))),
      (github || me.github) && card(make("h2",{textContent:"GitHub"}),me.github ?
        button("Disconnect GitHub",async () => { await ask("POST","github/disconnect"); await open(); location.reload(); }) :
        me.unconfirmed ? text("Confirm your email before linking GitHub.") : make("a",{href:"auth/github?connect=true",textContent:"Connect GitHub"})),
      (google || me.google) && card(make("h2", { textContent: "Google" }), text(me.google ? "Connected. You can sign in with Google." : "Connect your Google account, and sign in without typing a password.", "soft"), me.google ? button("Disconnect", async () => { await ask("POST", "google/disconnect"); me.google = false; await showAccount(); }) : make("a", { className: "google", href: "auth/google?connect=true" }, googleMark(), "Connect Google")),
      !me.admin && card(make("h2", { textContent: "Delete your account" }), text("You leave all teams. What you did stays in the history, under your address.", "soft"), button("Delete my account", async () => { const password = secret("current-password"); dialog("Delete your account?", "Delete", async () => { await ask("POST", "accounts/delete", { email: me.email, password: password.value }); app = null; await inside(); }, text("This cannot be undone."), me.password && field("Password", password)); }, "danger")));
  }

  // ---- Which page ----
  let shown = 0;
  function show(...parts) {
    const page = $("page"), fresh = shown !== round; $("frame").hidden = true; page.hidden = false; page.className = ""; page.replaceChildren(...parts.flat().filter(Boolean)); if (!fresh) return;
    shown = round; page.scrollTop = 0; void page.offsetWidth; page.className = "enter";
  }
  /** Sections of the public pages come in as they are reached. Without motion, or without this observer, they are simply there. */
  const arrive = (page) => { if (charts.still.matches || !("IntersectionObserver" in window)) return; const eye = new IntersectionObserver((all) => { for (const e of all) if (e.isIntersecting) { e.target.classList.remove("wait-in"); eye.unobserve(e.target); } }, { root: page, rootMargin: "0px 0px -6% 0px" }); for (const e of page.querySelectorAll(".come")) { e.classList.add("wait-in"); eye.observe(e); } };
  /** Each page of an app: its address, its name, and what draws it. A name in quotes is a page of the dashboard, which the frame shows. */
  const MENU = [["", [["overview", "Overview", showOverview]]],
    ["Build", [["screens", "Screens", "library"], ["flows", "Flows", showFlow], ["shared", "Shared components", () => showShared()], ["design", "Design system", showDesign], ["releases", "Releases", "agenda"], ["tests", "A/B tests", showTests]]],
    ["Understand", [["analytics", "Analytics", "analytics"], ["events", "Events", showEvents], ["problems", "Screen problems", showProblems], ["crashes", "Crash reports", "quality"]]],
    ["Deliver", [["config", "Remote config", "config"], ["updates", "In-app updates", "updates"], ["payments", "Payments", showPayments]]],
    ["Project", [["team", "Team", showTeam], ["activity", "Activity", "activity"], ["inbox", "Notifications", "messages"], ["ai", "AI and tools", showAi], ["api", "API access", showTokens], ["settings", "Settings", showSettings], ["preferences", "Preferences", "settings"]]]];
  const PAGES = MENU.flatMap(([, pages]) => pages), SITE = { home: "", features: "Features", start: "Get started", platforms: "Platforms", questions: "Questions" }, DOORS = ["sign-in", "sign-up", "forgot"];
  const OPEN = { pricing: ["Pricing", () => showPlans()], templates: ["Templates", showTemplates], components: ["Components", showComponents], docs: ["Docs", showDocs], changelog: ["Changelog", showChangelog] }, LINKS = [["features", "Features"], ["pricing","Pricing"], ["platforms", "Platforms"], ["templates", "Templates"], ["components", "Components"], ["docs", "Docs"], ["changelog", "Changelog"]];
  let opened = false;
  async function list() { ({ apps } = await ask("GET", "apps")); $("switch").replaceChildren(...apps.map((a) => new Option(a.environment ? a.name + " · " + a.environment : a.name, a.id)), new Option("All projects", "")); if (app) $("switch").value = app.id; }
  $("switch").onchange = () => { location.hash = $("switch").value ? `#/apps/${at($("switch").value)}` : "#/"; };
  const mark = (tab) => { for (const a of $("side").querySelectorAll("a")) if (a.dataset.tab === tab) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current"); };
  function sidebar(tab) {
    $("side").replaceChildren(...MENU.map(([name, pages]) => make("div", {}, name && make("small", { textContent: name }), pages.map(([id, label]) => { const a = make("a", { href: `#/apps/${at(app.id)}/${id}` }, icon(id), label); a.dataset.tab = id; return a; })))); mark(tab); fresh();
  }
  let unread = 0;
  /** How many messages wait, next to their page. */
  const fresh = () => { const a = $("side").querySelector("[data-tab=inbox]"); if (!a) return; if (unread) { a.dataset.count = unread > 99 ? "99+" : unread; a.title = `${unread} new`; } else { delete a.dataset.count; a.title = ""; } };
  const drawer = (on) => { document.body.classList.toggle("drawer", on); $("menu").setAttribute("aria-expanded", on); };
  $("menu").onclick = () => drawer(!document.body.classList.contains("drawer")); $("shade").onclick = () => drawer(false);
  addEventListener("keydown", (e) => { if (e.key === "Escape") drawer(false); });
  addEventListener("keydown", (e) => { const q = $("component-search"); if (e.key !== "/" || !q || e.metaKey || e.ctrlKey || e.altKey || document.querySelector("dialog[open]") || e.target.closest?.("input, textarea, select")) return; e.preventDefault(); q.focus(); q.select(); });
  // A click on the page that is already open changes no address, so it would otherwise leave the menu in the way.
  $("side").onclick = (e) => { const a = e.target.closest("a"); if (!a) return; drawer(false); if (a.getAttribute("href") === location.hash) { e.preventDefault(); open(); } };
  // The dashboard has pages of its own. The address follows them, so a reload or a copied link comes back to the same one.
  addEventListener("message", (e) => {
    if (e.origin !== location.origin || e.source !== $("frame").contentWindow) return;
    if (e.data?.weft === "find") return void find();
    if (e.data?.weft === "ai" && app) { location.hash = `#/apps/${at(app.id)}/ai`; return; }
    if (e.data?.weft === "unread") { unread = Number(e.data.count) || 0; if (app) fresh(); return; }
    if (e.data?.weft !== "page" || !app || $("frame").hidden) return;
    const tab = e.data.screen ? "screens" : PAGES.find(([, , view]) => view === e.data.view)?.[0]; if (!tab) return;
    history.replaceState(null, "", `#/apps/${at(app.id)}/${tab}${e.data.screen ? "/" + at(e.data.screen) : ""}`); mark(tab);
  });
  // Follows the device until someone chooses. The dashboard in the frame reads the same choice.
  const THEME = "weft.portal.theme", LOOKS = { system: ["Same as this device", "M4 5h16v11H4zM9 20h6M12 16v4"], light: ["Light", "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"], dark: ["Dark", "M20 14.5A8.5 8.5 0 0 1 9.5 4 8.5 8.5 0 1 0 20 14.5z"] };
  let look = "system"; try { look = localStorage.getItem(THEME) ?? look; } catch { /* not kept */ } if (!LOOKS[look]) look = "system";
  const themed = () => { document.documentElement.style.colorScheme = look === "system" ? "light dark" : look; const b = $("theme"); b.replaceChildren(draw("svg", { viewBox: "0 0 24 24", width: 20, height: 20, "aria-hidden": "true" }, draw("path", { d: LOOKS[look][1] }))); b.title = `Colors: ${LOOKS[look][0]}`; b.setAttribute("aria-label", `Colors: ${LOOKS[look][0]}. Press to change.`); };
  const night = matchMedia("(prefers-color-scheme: dark)"), tell = () => { document.documentElement.dataset.look = look === "dark" || look === "system" && night.matches ? "dark" : "light"; document.dispatchEvent(new Event("weft-look")); }; night.addEventListener("change", tell);
  const turn = () => { try { localStorage.setItem(THEME, look); } catch { /* not kept */ } document.documentElement.classList.add("turning"); themed(); tell(); setTimeout(() => document.documentElement.classList.remove("turning"), 300); };
  $("theme").onclick = () => { const names = Object.keys(LOOKS); look = names[(names.indexOf(look) + 1) % 3]; turn(); }; themed(); tell();

  // ---- Search ----
  const finder = $("finder"), words = $("finder-text"); let things = [], hits = [], chosen = 0;
  const known = (group, name, href, more = "") => ({ group, name, more, go: () => { location.hash = href; } });
  $("find").append(draw("svg", { viewBox: "0 0 24 24", width: 20, height: 20, "aria-hidden": "true" }, draw("path", { d: "M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM16 16l5 5" })), make("span", { textContent: "Search" }), make("kbd", { textContent: /Mac|iP/.test(navigator.platform) ? "⌘K" : "Ctrl K" }));
  async function find() {
    if (finder.open) return finder.close(); if ($("dialog").open) return;
    things = [...(me && app ? PAGES.map(([id, label]) => known(app.name, label, `#/apps/${at(app.id)}/${id}`)) : []), ...(me ? [known("Weft", "Your projects", "#/"), ...selves().map(([id, label]) => known("Your account", label, selfAt(id)))] : [known("Weft", "Sign in", "#/sign-in")]), ...LINKS.map(([id, label]) => known("Weft", label, "#/" + id)), { group: "Weft", name: "Change the colors", more: "light dark theme", go: () => $("theme").click() }, ...templates.all.map((t) => known("Template", t.name, "#/templates", t.about))];
    words.value = ""; refind(); finder.showModal(); const mine = things, add = (more) => { if (things !== mine) return; things.push(...more); refind(); }, none = () => {};
    if (me) ask("GET", "apps").then((r) => add(r.apps.map((a) => known("Project", a.name, "#/apps/" + at(a.id))))).catch(none);
    if (me && app) { const id = app.id; ask("GET", here("/flow")).then((f) => add(f.screens.map((s) => known("Screen", s.id, `#/apps/${at(id)}/screens/${at(s.id)}`)))).catch(none); }
    docs.pages().then((all) => add(all.map((p) => known("Docs", p.title, p.href)))).catch(none);
    docs.components().then((all) => add(all.map((c) => known("Component", c.name, "#/components/" + c.name, `${c.about} ${ALSO[c.name] ?? ""}`)))).catch(none);
  }
  function refind() {
    const w = words.value.toLowerCase().split(/\s+/).filter(Boolean), score = (t) => { const n = t.name.toLowerCase(), all = `${n} ${t.group.toLowerCase()} ${t.more.toLowerCase()}`; return w.every((x) => all.includes(x)) ? 1 + (w.length && n.startsWith(w[0]) ? 4 : 0) + (w.length && w.every((x) => n.includes(x)) ? 2 : 0) : 0; };
    hits = things.map((t) => [t, score(t)]).filter(([, n]) => n).sort((a, b) => b[1] - a[1]).slice(0, 40).map(([t]) => t); chosen = 0;
    $("finder-list").replaceChildren(...hits.map((t, i) => { const e = make("div", { id: "hit-" + i, onclick: () => take(i), onpointermove: () => { if (chosen !== i) point(i, false); } }, make("span", { textContent: t.name }), make("small", { textContent: t.group })); e.setAttribute("role", "option"); return e; })); $("finder-say").textContent = hits.length ? "" : "Nothing found."; point(0);
  }
  function point(i, scroll = true) { chosen = i; [...$("finder-list").children].forEach((e, k) => e.setAttribute("aria-selected", k === i)); const e = $("hit-" + i); if (e) { words.setAttribute("aria-activedescendant", e.id); if (scroll) e.scrollIntoView({ block: "nearest" }); } else words.removeAttribute("aria-activedescendant"); }
  function take(i) { const t = hits[i]; if (!t) return; finder.close(); t.go(); }
  words.oninput = refind; words.onkeydown = (e) => { const n = hits.length; if (e.key === "Enter") { e.preventDefault(); take(chosen); } else if (n && (e.key === "ArrowDown" || e.key === "ArrowUp")) { e.preventDefault(); point((chosen + (e.key === "ArrowDown" ? 1 : n - 1)) % n); } };
  finder.onclick = (e) => { if (e.target === finder) finder.close(); }; $("find").onclick = find;
  addEventListener("keydown", (e) => { if ((e.metaKey || e.ctrlKey) && !e.altKey && !e.shiftKey && e.key.toLowerCase() === "k") { e.preventDefault(); find(); } });

  /** The person's own menu. It is drawn again with every page, which also closes it. */
  function account() {
    let panel;
    try { panel = localStorage.getItem("weft.panel." + me.email); } catch {}
    const menu = make("div", { id: "mine", hidden: true }, make("div", { className: "who" }, make("b", { textContent: me.name }), make("div", { className: "soft", textContent: me.email })), make("a", { href: "#/", textContent: "Your projects" }), make("a", { href: selves().some(([id]) => id === panel) ? selfAt(panel) : "#/account", textContent: "Your account" }), make("a", { href: "#/docs", textContent: "Docs" }),
      button("Sign out", async () => { await ask("POST", "sign-out"); $("frame").removeAttribute("src"); app = null; await inside(); }));
    const b = make("button", { id: "me", type: "button", title: me.name, onclick: () => { menu.hidden = !menu.hidden; b.setAttribute("aria-expanded", !menu.hidden); } }, sign(me.name, "", me.photo)); b.setAttribute("aria-label", `${me.name}, your menu`); b.setAttribute("aria-expanded", "false"); b.setAttribute("aria-controls", "mine");
    const billing = make("a",{className:"plan-label",href:"#/account/billing",textContent:planName(me.plan)});
    menu.insertBefore(make("a",{href:"#/account/billing"}, "Billing · ",make("span",{className:"plan-label",textContent:planName(me.plan)})),menu.children[1]);
    menu.onclick = (e) => { if (e.target.closest("a")) shut(); }; return [billing,b, menu];
  }
  const shut = (back) => { const menu = $("mine"); if (!menu || menu.hidden) return; menu.hidden = true; $("me").setAttribute("aria-expanded", "false"); if (back) $("me").focus(); };
  addEventListener("pointerdown", (e) => { if (!e.target.closest?.("#who")) shut(); }); addEventListener("keydown", (e) => { if (e.key === "Escape") shut(true); }); addEventListener("blur", () => shut());
  async function open() {
    const mine = ++round, [kind, name, tab = "overview", part] = location.hash.replace(/^#\/?/, "").split("/").map(decodeURIComponent); notice(); drawer(false); if ($("dialog").open) $("dialog").close(); if (finder.open) finder.close();
    try {
      const state = await ask("GET", "me"); if (mine !== round) return; me = state.me ?? null; google = !!state.google; github = !!state.github; opened = !!state.signUp;
      const inApp = me && kind === "apps" && name; $("switch").hidden = !inApp; $("side").hidden = $("menu").hidden = !inApp && !(me && kind === "account"); document.title = "Weft portal";
      const outside = !me || Object.hasOwn(SITE, kind) || Object.hasOwn(OPEN, kind), links = () => LINKS.map(([id, textContent]) => { const a = make("a", { href: "#/" + id, textContent }); if (id === kind) a.setAttribute("aria-current", "page"); return a; });
      $("tabs").replaceChildren(...(outside ? links() : [])); document.body.classList.toggle("outside", outside); document.body.classList.toggle("console", !outside && kind !== "welcome");
      // On a phone the links do not fit, so they are in the menu.
      if (outside) { $("side").replaceChildren(make("div", {}, links())); $("menu").hidden = false; }
      $("who").replaceChildren(...(me ? [outside ? make("a", { href: "#/", className: "side-cta", textContent: "Your projects" }) : make("a", { href: "#/docs", className: "docs-link", textContent: "Docs" }), ...account()] : [make("a", { href: "#/sign-in", textContent: "Sign in" }), state.signUp && make("a", { className: "cta small", href: "#/sign-up", textContent: "Sign up" })].filter(Boolean)));
      nudge(!outside && !!me.unconfirmed && kind !== "link");
      if (kind === "link") return await link(name, me, state.signUp);
      if (state.setup) { const code = input({ required: true, placeholder: "XXXX-XXXX-XXXX-XXXX" }); return newAccount("setup", "Set up this portal", "Make the first account. The server printed a code when it started, which shows that this is your server.", { code }, "#/", field("Code", code)); }
      if (Object.hasOwn(SITE, kind) || !me && !kind) { show(...site()[kind || "home"]()); $("page").classList.add("site"); arrive($("page")); if (SITE[kind]) document.title = `${SITE[kind]} · Weft`; return; }
      if (!me && kind === "pricing" && ["Pro","Team"].includes(name)) return signIn(state.signUp,"#/pricing");
      if (Object.hasOwn(OPEN, kind)) { document.title = `${OPEN[kind][0]} · Weft`; return await OPEN[kind][1](name, location.hash.split("/")[3] && decodeURIComponent(location.hash.split("/")[3])); }
      if (kind === "github") return show(card(text("GitHub sign-in could not finish. Sign in first and link GitHub under Password and sign-in."),make("a",{href:me ? "#/account/security" : "#/sign-in",textContent:"Continue"})));
      if (kind === "google") { if (me) return show(card(make("h1", { textContent: "Google" }), text(GOOGLE[name] ?? GOOGLE.failed), make("a", { href: "#/account/security", textContent: "Your account" }))); signIn(state.signUp); const why = text(GOOGLE[name] ?? GOOGLE.failed, "bad"); why.setAttribute("role", "alert"); $("page").querySelector("h1").after(why); return; }
      if (!me) return kind === "sign-up" ? signUpPage(state.signUp) : kind === "forgot" ? forgotPage(state.mail) : signIn(state.signUp, DOORS.includes(kind) ? null : location.hash);
      if (DOORS.includes(kind)) { location.replace("#/"); return; }
      if (kind === "welcome") { app = null; return await welcome(() => mine === round, name); }
      if (kind === "account") return await showAccount(name);
      if (!inApp) { app = null; return await showApps(); }
      if (app?.id !== name) { app = await ask("GET", "apps/" + at(name)); picked = event = null; unread = 0; await list(); if (mine !== round) return; }
      const page = PAGES.find(([id]) => id === tab) ?? PAGES[0], work = page[2]; sidebar(page[0]);
      document.title = `${page[1]} · ${app.name} · Weft portal`; $("switch").value = app.id;
      if (typeof work !== "string") return await work();
      // The dashboard saves before it leaves a screen, so its frame only moves; it never starts over within one app.
      const frame = $("frame"), base = `apps/${at(app.id)}/screens/`, hash = part ? "#/" + at(part) : "#view/" + work; $("page").hidden = true; frame.hidden = false;
      if (!frame.src.includes("/" + base)) frame.src = base + hash; else if (frame.contentWindow.location.hash !== hash) frame.contentWindow.location.replace(new URL(base + hash, document.baseURI)); // in full, since it would count from this page
      if (window.weftWish) frame.contentWindow.postMessage({ weft: "wish" }, location.origin); // a page that still loads looks for it itself
    } catch (x) { if (mine !== round) return; if (x.status === 401) { me = null; signIn(false); } else { $("side").hidden = $("menu").hidden = true; show(card(text(x.message), make("a", { href: "#/", textContent: "Your projects" }))); } }
  }
  addEventListener("hashchange", open);
  open();
})();
