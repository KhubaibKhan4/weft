"use strict";
// The first steps of a new account: name a project, choose a screen, put your own words in it, and connect an app. A phone beside them shows
// each change. The place someone reached is kept for the tab, so reloading the page does not begin a second project.
const weftWelcome = ({ make, draw, pictures, templates, site, ask, run, button, text, field, input, copier, snippet, plant, wanted, notice, show, me, skip }) => {
  const STEPS = ["Your project", "First screen", "Your words", "Your app"], NAMES = ["project", "screen", "words", "app"], // each step has an address, so the browser's Back button goes one step back
    KEEP = "weft.begun", at = encodeURIComponent, still = pictures.still;
  // The icons at the top of the templates, from Icons.kt.
  const ICONS = { home: "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z", store: "M20,4L4,4v2h16L20,4zM21,14v-2l-1,-5L4,7l-1,5v2h1v6h10v-6h4v6h2v-6h1zM12,18L6,18v-4h6v4z", lockOpen: "M12,17c1.1,0,2,-0.9,2,-2s-0.9,-2,-2,-2s-2,0.9,-2,2s0.9,2,2,2zM18,8h-1L17,6c0,-2.76,-2.24,-5,-5,-5S7,3.24,7,6h1.9c0,-1.71,1.39,-3.1,3.1,-3.1c1.71,0,3.1,1.39,3.1,3.1v2L6,8c-1.1,0,-2,0.9,-2,2v10c0,1.1,0.9,2,2,2h12c1.1,0,2,-0.9,2,-2L20,10c0,-1.1,-0.9,-2,-2,-2zM18,20L6,20L6,10h12v10z", trophy: "M19,5h-2V3H7v2H5C3.9,5,3,5.9,3,7v1c0,2.55,1.92,4.63,4.39,4.94c0.63,1.5,1.98,2.63,3.61,2.96V19H7v2h10v-2h-4v-3.1c1.63,-0.33,2.98,-1.46,3.61,-2.96C19.08,12.63,21,10.55,21,8V7C21,5.9,20.1,5,19,5zM5,8V7h2v3.82C5.84,10.4,5,9.3,5,8zM19,8c0,1.3,-0.84,2.4,-2,2.82V7h2V8z", locationOn: "M12,2C8.13,2,5,5.13,5,9c0,5.25,7,13,7,13s7,-7.75,7,-13c0,-3.87,-3.13,-7,-7,-7zM12,11.5c-1.38,0,-2.5,-1.12,-2.5,-2.5s1.12,-2.5,2.5,-2.5s2.5,1.12,2.5,2.5s-1.12,2.5,-2.5,2.5z", event: "M17,12h-5v5h5v-5zM16,1v2L8,3L8,1L6,1v2L5,3c-1.11,0,-1.99,0.9,-1.99,2L3,19c0,1.1,0.89,2,2,2h14c1.1,0,2,-0.9,2,-2L21,5c0,-1.1,-0.9,-2,-2,-2h-1L18,1h-2zM19,19L5,19L5,8h14v11z", settings: "M19.14,12.94c0.04,-0.3,0.06,-0.61,0.06,-0.94c0,-0.32,-0.02,-0.64,-0.07,-0.94l2.03,-1.58c0.18,-0.14,0.23,-0.41,0.12,-0.61l-1.92,-3.32c-0.12,-0.22,-0.37,-0.29,-0.59,-0.22l-2.39,0.96c-0.5,-0.38,-1.03,-0.7,-1.62,-0.94L14.4,2.81c-0.04,-0.24,-0.24,-0.41,-0.48,-0.41h-3.84c-0.24,0,-0.43,0.17,-0.47,0.41L9.25,5.35C8.66,5.59,8.12,5.92,7.63,6.29L5.24,5.33c-0.22,-0.08,-0.47,0,-0.59,0.22L2.74,8.87C2.62,9.08,2.66,9.34,2.86,9.48l2.03,1.58C4.84,11.36,4.8,11.69,4.8,12s0.02,0.64,0.07,0.94l-2.03,1.58c-0.18,0.14,-0.23,0.41,-0.12,0.61l1.92,3.32c0.12,0.22,0.37,0.29,0.59,0.22l2.39,-0.96c0.5,0.38,1.03,0.7,1.62,0.94l0.36,2.54c0.05,0.24,0.24,0.41,0.48,0.41h3.84c0.24,0,0.44,-0.17,0.47,-0.41l0.36,-2.54c0.59,-0.24,1.13,-0.56,1.62,-0.94l2.39,0.96c0.22,0.08,0.47,0,0.59,-0.22l1.92,-3.32c0.12,-0.22,0.07,-0.47,-0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0,-3.6,-1.62,-3.6,-3.6s1.62,-3.6,3.6,-3.6s3.6,1.62,3.6,3.6S13.98,15.6,12,15.6z", help: "M12,2C6.48,2,2,6.48,2,12s4.48,10,10,10s10,-4.48,10,-10S17.52,2,12,2zM13,19h-2v-2h2v2zM15.07,11.25l-0.9,0.92C13.45,12.9,13,13.5,13,15h-2v-0.5c0,-1.1,0.45,-2.1,1.17,-2.83l1.24,-1.26c0.37,-0.36,0.59,-0.86,0.59,-1.41c0,-1.1,-0.9,-2,-2,-2s-2,0.9,-2,2L8,9c0,-2.21,1.79,-4,4,-4s4,1.79,4,4c0,0.88,-0.36,1.68,-0.93,2.25z", heart: "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z" };
  let begun = null, before = 0;
  const keep = () => { try { if (begun) sessionStorage.setItem(KEEP, JSON.stringify({ ...begun, who: me().email })); else sessionStorage.removeItem(KEEP); } catch { /* only until the page is loaded again */ } };
  const kept = () => { try { const b = JSON.parse(sessionStorage.getItem(KEEP)); return b?.who === me().email ? b : null; } catch { return null; } };
  const api = (method, path, body) => ask(method, path, body, `apps/${at(begun.id)}/screens/api/`, "Weft-Dashboard");
  const chosen = () => templates.all.find((t) => t.id === begun.template) ?? templates.all[0];
  /** Template [t] with the words of this person. The colored top grows when they need more room. */
  function own(t) {
    const mine = structuredClone(t), set = [begun.title ?? (t.id === "splash" ? begun.name : undefined), begun.about]; templates.words(mine).forEach(([, props, key], i) => { props[key] = set[i] ?? props[key]; });
    if (begun.height && templates.topped(t)) mine.root.children[0].modifier.height = begun.height; return mine;
  }

  // ---- The phone beside the steps ----
  const handset = (...kids) => make("div", { className: "handset" }, make("div", { className: "glass" }, ...kids));
  const picture = (t, alt = "") => { const img = pictures.image("t-" + t.id, alt, { width: 320, height: 560 }); img.loading = "eager"; return img; };
  /** The start of a phone or a window, with the app that is being named. */
  function launcher(name, platform) {
    const wide = platform === "Desktop" || platform === "Web", letters = name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => [...w][0].toUpperCase()).join("") || "?";
    const tile = make("div", { className: "tile" }, make("i", { textContent: letters }), make("span", { textContent: name || "Your app" })), others = Array.from({ length: wide ? 4 : 7 }, () => make("div", { className: "tile blank" }, make("i"), make("span")));
    const inside = make("div", { className: "launcher" }, tile, others);
    return wide ? make("div", { className: "window" }, make("div", { className: "bar" }, make("i"), make("i"), make("i"), make("span", { textContent: platform === "Web" ? "your-app.example" : name || "Your app" })), inside) : handset(inside);
  }
  /** What someone sees in the two texts of [t] now. */
  const said = (t) => templates.words(own(t)).map(([, props, key]) => props[key]);
  const night = () => document.documentElement.dataset.look === "dark";
  /** The builder's own player, without a phone around it. Until it is ready, or if it cannot load, the picture of the template stays. */
  function player(t) {
    const frame = make("iframe", { title: "Your screen", src: `apps/${at(begun.id)}/screens/builder/index.html?embed=1&compare=1&bare=1`, inert: true }), glass = handset(picture(t), frame); let ready = false;
    const write = (weft) => frame.contentWindow?.postMessage({ weft, text: JSON.stringify(templates.documentOf(own(t), begun.screen ?? "home"), null, 2), edit: false, dark: night() }, location.origin);
    const fit = new ResizeObserver(([e]) => { frame.style.transform = `scale(${e.contentRect.width / 320})`; }); fit.observe(glass.firstChild);
    const listen = (e) => { if (!begun || frame.isConnected === false && ready) return stop(); if (e.source !== frame.contentWindow || e.origin !== location.origin || e.data?.weft !== "ready") return; ready = true; write("open"); setTimeout(() => frame.classList.add("ready"), 400); };
    const turn = () => { if (!frame.isConnected) return stop(); if (ready) frame.contentWindow.postMessage({ weft: "dark", on: night() }, location.origin); }, stop = () => { removeEventListener("message", listen); document.removeEventListener("weft-look", turn); fit.disconnect(); };
    addEventListener("message", listen); document.addEventListener("weft-look", turn);
    return [glass, () => { if (ready) write("replace"); }];
  }
  /** The picture of a template, with its top drawn again so that it can follow the typing. */
  function live(t) {
    if (!templates.topped(t)) return player(t);
    const top = t.root.children[0], { colors } = top.modifier.background, height = top.modifier.height, icon = top.children[0].children[0], [first, second] = said(t);
    const b = make("b", { textContent: first }), s = make("span", { textContent: second }), svg = draw("svg", { viewBox: "0 0 24 24" }, draw("path", { d: ICONS[icon.props.name] })), head = make("div", { className: "head" }, svg, b, s), rest = make("div", { className: "rest" }, picture(t));
    head.style.background = `linear-gradient(125deg, ${colors[0]}, ${colors[1]})`; head.style.setProperty("--h", height); rest.style.setProperty("--h", height);
    const glass = handset(picture(t), rest, head);
    const set = (words, line) => {
      b.textContent = words; s.textContent = line; const dp = glass.firstChild.clientWidth / 320; if (!dp) return;
      const natural = Math.ceil(head.scrollHeight / dp), real = Math.max(height, Math.ceil([svg, b, s].reduce((sum, e) => sum + e.getBoundingClientRect().height, 0) / dp) + 52);
      begun.height = real > height ? Math.max(real, natural) + 8 : undefined; const grown = begun.height ?? height; head.style.setProperty("--h", grown); rest.style.setProperty("--grown", grown - height);
    };
    return [glass, set];
  }

  /** The last step someone may open. What is released stays released, so there is no way back from it. */
  const open = (step) => !begun ? step === 0 : begun.released ? step === 3 : step <= begun.step;
  const to = (step) => { location.hash = "#/welcome/" + NAMES[step]; };
  const reach = (step) => { begun.step = Math.max(begun.step, step); keep(); to(step); };
  const back = (step, label = "Back") => make("a", { className: "back", href: "#/welcome/" + NAMES[step], textContent: label });
  function frame(step, title, hint, content, stage) {
    const forward = step >= before, dots = make("ol", { className: "progress" }, STEPS.map((name, i) => { const e = make("li", { className: i < step ? "done" : "" }, make("i", { textContent: i < step ? "✓" : i + 1 }), make("span", { textContent: name })); if (i === step) e.setAttribute("aria-current", "step"); else if (open(i)) { const a = make("a", { href: "#/welcome/" + NAMES[i] }); a.setAttribute("aria-label", "Go to " + name); e.append(a); } if (i === step && step > before) e.classList.add("next"); return e; }));
    const h = make("h1", { textContent: title, tabIndex: -1 }), left = make("div", { className: "tell" }, h, text(hint, "soft lead"), ...content); before = step;
    show(make("div", { className: "welcome" + (forward ? "" : " back") }, dots, make("div", { className: "sides" }, left, make("div", { className: "scene" }, site().threads(), stage))));
    const first = left.querySelector("input[type=text], input:not([type])"); (first && matchMedia("(pointer: fine)").matches ? first : h).focus({ preventScroll: true });
  }

  // ---- 1: the project ----
  const PLATFORMS = [["Android", "Phones and tablets", "M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM11 18.5h2"], ["iOS", "iPhone and iPad", "M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM10 4.5h4"], ["Desktop", "Mac, Windows, Linux", "M3 4h18v12H3zM8 20h8M12 16v4"], ["Web", "In a browser", "M3 5h18v14H3zM3 9h18M6 7h.01"]];
  function project(alive) {
    const name = input({ id: "project-name", required: true, maxLength: 60, placeholder: "Tea shop", value: begun?.name ?? "" }), stage = make("div", { className: "slot" }); let platform = begun?.platform ?? "Android"; const chosenPlaces = new Set(begun?.platforms ?? [platform]);
    const look = (fresh) => { const now = launcher(name.value.trim(), platform); if (fresh) now.classList.add("in"); stage.replaceChildren(now); };
    const options = make("fieldset", { className: "spots" }, make("legend", { textContent: "Where does it run? Choose all that fit." }), PLATFORMS.map(([id, about, d]) => make("label", {}, make("input", { type: "checkbox", name: "platform", value: id, checked: chosenPlaces.has(id), onchange: (e) => { if (e.target.checked) { chosenPlaces.add(id); platform = id; } else { chosenPlaces.delete(id); if (platform === id) platform = [...chosenPlaces].at(-1) ?? id; } look(true); } }), draw("svg", { viewBox: "0 0 24 24", "aria-hidden": "true" }, draw("path", { d })), make("b", { textContent: id }), make("span", { textContent: about }))));
    name.oninput = () => look(false); look(true);
    frame(0, `Welcome, ${me().name.split(" ")[0]}`, "Four short steps to a screen you can change from here.", [make("form", { className: "form", onsubmit: run(async () => { if (!chosenPlaces.size) throw new Error("Choose at least one platform."); const platforms = [...chosenPlaces], chosen = { name: name.value, platforms: platforms.map((p) => p.toLowerCase()) };
      if (begun) { const a = await ask("GET", "apps/" + at(begun.id)); await ask("PUT", `apps/${at(begun.id)}/settings`, { facts: a.facts, needsApproval: a.needsApproval, start: a.start ?? "", ...chosen }); Object.assign(begun, { name: name.value, platform, platforms }); }
      else { const { id } = await ask("POST", "apps", chosen); begun = { id, name: name.value, platform, platforms, step: 1 }; }
      keep(); if (alive()) reach(1); }) },
      field("What is your app called?", name), options, make("p", { className: "soft small", textContent: "Weft works on all four, and you can change this later." }), make("div", { className: "row" }, make("button", { className: "primary big", textContent: "Continue" }), begun ? make("a", { href: `#/apps/${at(begun.id)}`, textContent: "Skip the rest", onclick: done }) : make("button", { type: "button", className: "link", textContent: "Skip", onclick: skip })))], stage);
  }

  // ---- 2: a screen ----
  function screen(alive) {
    let picked = templates.all.find((t) => t.id === (begun.template ?? wanted())) ?? templates.all[0]; wanted(null); const stage = make("div", { className: "slot" });
    const look = () => { const now = make("div", { className: "handset in" }, pictures.film("t-" + picked.id, `The screen ${picked.name} on a phone`, { width: 320, height: 560 })); stage.replaceChildren(now); };
    const cards = templates.all.map((t) => { const b = make("button", { type: "button", className: "offer", onclick: () => { if (picked === t) return; picked = t; cards.forEach((c) => c.setAttribute("aria-pressed", c === b)); look(); } }, make("span", { className: "thumb" }, pictures.image("t-" + t.id, "", { width: 320, height: 560 })), make("span", {}, make("b", { textContent: t.name }), make("small", { textContent: t.about }))); b.setAttribute("aria-pressed", t === picked); return b; });
    look(); frame(1, "Choose a first screen", "Each one works right away. The phone shows it in use.", [make("div", { className: "offers" }, cards), make("div", { className: "row stay" }, button("Use this screen", async () => { if (begun.template !== picked.id) { begun.title = begun.about = begun.height = undefined; } begun.template = picked.id; reach(2); }, "primary big"), back(0), make("a", { href: `#/apps/${at(begun.id)}`, textContent: "Begin with nothing", onclick: done }))], stage);
  }

  // ---- 3: your words ----
  function words(alive) {
    const t = chosen(), [a, b] = said(t), names = templates.words(t).map(([label]) => label), title = input({ id: "own-title", required: true, maxLength: 48, value: a }), about = input({ id: "own-about", maxLength: 90, value: b }), [phone, set] = live(t); phone.classList.add("in");
    const change = () => { begun.title = title.value; begun.about = about.value; set(title.value, about.value); keep(); }; title.oninput = about.oninput = change;
    frame(2, "Put your own words in it", "Type, and the phone follows. Only you see this until you release it.", [make("form", { className: "form", onsubmit: run(async () => {
      begun.title = title.value; begun.about = about.value;
      // Someone who came back changes the draft they have, and does not get a second one.
      if (begun.screen) begun.version = (await api("PUT", `screens/${at(begun.screen)}/draft`, { text: JSON.stringify(templates.documentOf(own(t), begun.screen), null, 2), version: begun.version })).version;
      else { const { id, version } = await plant(begun.id, own(t), "home"); Object.assign(begun, { screen: id, version }); }
      keep(); if (alive()) reach(3);
    }) }, field(names[0], title), field(names[1], about), make("p", { className: "soft small", textContent: "Colors, pictures and everything else can change later, in the builder." }), make("div", { className: "row" }, make("button", { className: "primary big", textContent: "Save my screen" }), back(1, "Choose another"), make("a", { href: `#/apps/${at(begun.id)}`, textContent: "Skip the rest", onclick: done })))], make("div", { className: "slot" }, phone));
    change(); document.fonts?.ready.then(() => { if (alive() && phone.isConnected) change(); });
  }

  // ---- 4: the app ----
  /** Threads that fall over the page once, when an app connects. */
  function party(scene) {
    if (still.matches) return; const all = make("div", { className: "party" }); all.setAttribute("aria-hidden", "true"); const colors = ["#8ff0c5", "#f0b64d", "#ff9d85", "#9cc4ff", "#ffffff"];
    for (let i = 0; i < 46; i++) { const s = make("i"); s.style.left = Math.random() * 100 + "%"; s.style.background = colors[i % colors.length]; s.style.animationDelay = Math.random() * .7 + "s"; s.style.setProperty("--turn", Math.random() * 900 - 450 + "deg"); s.style.setProperty("--drift", Math.random() * 120 - 60 + "px"); all.append(s); }
    scene.append(all); setTimeout(() => all.remove(), 4200);
  }
  function connect(alive) {
    const t = chosen(), [phone, set] = live(t), badge = make("p", { className: "badge" }), stage = make("div", { className: "slot send" }, make("div", { className: "desk" }, make("img", { src: "logo.svg", alt: "", width: 34, height: 34 }), make("span", { textContent: "This portal" })), make("div", { className: "wire" }, make("i"), make("i"), make("i")), phone, badge);
    const code = make("pre", { textContent: "" }), state = make("p", { className: "wait" }, make("i"), make("span")), place = make("div", { className: "tabs" }), list = make("ol", { className: "steps" }), after = make("div", { className: "row after" }); state.setAttribute("role", "status"); let about = null;
    const item = (title, ...kids) => make("li", {}, make("h3", { textContent: title }), ...kids), tick = (li, on) => li.classList.toggle("ready", on);
    const write = () => { if (about) code.textContent = snippet({ ...about, start: begun.screen ?? "home" }, begun.platform); place.querySelectorAll("button").forEach((b) => b.setAttribute("aria-pressed", b.textContent === begun.platform)); };
    place.append(...PLATFORMS.map(([id]) => make("button", { type: "button", textContent: id, onclick: () => { begun.platform = id; keep(); write(); } }))); place.setAttribute("role", "group"); place.setAttribute("aria-label", "Platform of the code");
    const release = button("Release it to everyone", async () => { await api("POST", `screens/${at(begun.screen)}/release`, { percent: 100, draft: begun.version, version: 0 }); begun.released = true; keep(); if (!alive()) return; for (const a of document.querySelectorAll(".progress a")) a.remove(); stage.classList.add("sending"); paint(); one.querySelector("h3").focus(); setTimeout(look, 3000); }, "primary");
    const told = make("p", { className: "good", textContent: "Released. Every app that opens this screen gets it." }), one = item("Release your screen", text("Until then it is a draft, and nobody sees it.", "soft"), release), two = item("Add this to your app", make("p", { className: "soft" }, "It needs weft-ktor and weft-compose. ", make("a", { href: "https://github.com/KhubaibKhan4/weft#quick-start", textContent: "How to add them" })), place, code, copier(() => code.textContent)), three = item("Start the app", state);
    one.querySelector("h3").tabIndex = -1;
    function paint() {
      const { released, connected } = begun; stage.classList.toggle("sent", !!released); stage.classList.toggle("there", !!connected); badge.textContent = connected ? "Your app has it" : released ? "Released" : "Draft"; tick(one, !!released); tick(two, !!connected); tick(three, !!connected);
      if (released && release.isConnected) { one.querySelector(".soft").remove(); release.replaceWith(told); }
      state.className = "wait" + (connected ? " there" : released ? " on" : ""); state.lastChild.textContent = connected ? "Your app is connected. Change the screen and see it move." : released ? "Waiting for your app to open the screen…" : "Release the screen, then start your app.";
      after.replaceChildren(...[make("a", { className: "cta", href: `#/apps/${at(begun.id)}`, textContent: "Go to my project", onclick: done }), !released && back(2, "Change my words"), connected ? make("a", { href: `#/apps/${at(begun.id)}/screens/${at(begun.screen)}`, textContent: "Change this screen", onclick: done }) : make("a", { href: "#/docs/tutorial", textContent: "Read the tutorial" })].filter(Boolean));
    }
    async function look() {
      if (!alive() || begun?.connected) return; const d = await ask("GET", `apps/${at(begun.id)}/events?days=1`).catch(() => null); if (!alive() || !begun) return;
      if (d?.events.some((e) => e.name === "screen_opened")) { begun.connected = true; keep(); paint(); party(stage.parentNode); } else setTimeout(look, 3000);
    }
    list.append(one, two, three); paint(); frame(3, "Show it in your app", "Release the screen, add a few lines of code, and start the app.", [list, after], stage); set(...said(t)); if (begun.released) look();
    ask("GET", "apps/" + at(begun.id)).then((a) => { about = a; write(); }).catch((x) => notice(x.message));
  }

  /** The steps are over, so the next visit begins a new project. */
  function done() { begun = null; before = 0; keep(); }
  /** Opens the step [wish], or the one someone had reached. [alive] says whether this page is still the one that is shown. */
  return async (alive, wish) => {
    const fresh = !begun; begun = kept(); if (fresh) before = begun?.step ?? 0;
    if (begun) try { const a = await ask("GET", "apps/" + at(begun.id)); if (a.closed) done(); } catch (x) { if (x.status !== 404 && x.status !== 403) throw x; done(); }
    if (!alive()) return; const step = NAMES.indexOf(wish);
    if (step > 0 && !begun) { location.replace("#/"); return; } // these steps are over
    if (step < 0 || !open(step)) { location.replace("#/welcome/" + NAMES[begun?.step ?? 0]); return; }
    [project, screen, words, connect][step](alive);
  };
};
