"use strict";
// Everything AI does for an editor, in one window: describe, look at the result, then use it or not. Nothing is saved before someone says so.
function aiStudio({ $, make, ask, at, icon, SHAPE, hint, good, notice, state, text, toBuilder, line, words, go }) {
  const box = $("ai"), body = $("ai-body"), foot = $("ai-foot"), frames = new Map();
  let turn = 0; // what belongs to an older window, or to an answer nobody waits for any more, is dropped
  const button = (label, on, className = "") => make("button", { type: "button", textContent: label, className, onclick: on });
  const say = (message = "") => { $("ai-say").textContent = message; };
  const writer = () => !!state().workspace?.aiChanges;
  const count = (n, one, more = one + "s") => `${n} ${n === 1 ? one : more}`;
  const SENT = "What you write, the picture and the screen are sent to the AI service this project uses. Leave out anything confidential.";

  function open(title) { turn++; frames.clear(); $("ai-title").textContent = title; say(); body.replaceChildren(); foot.replaceChildren(); if (!box.open) box.showModal(); return turn; }
  function close() { box.close(); }
  $("ai-close").onclick = close;
  box.onclose = () => { turn++; frames.clear(); body.replaceChildren(); foot.replaceChildren(); };
  function draw(content, ...buttons) { body.replaceChildren(...content.flat().filter(Boolean)); foot.replaceChildren(...buttons.filter(Boolean)); }

  /** Shows that something happens, and for how long. Returns what the work returns, or nothing if the window is gone by then. */
  async function wait(what, work, back) {
    const mine = turn, clock = make("span", { className: "soft" }), since = Date.now();
    draw([make("div", { className: "ai-wait" }, make("span", { className: "ai-thread", ariaHidden: "true" }, ...Array.from({ length: 5 }, () => make("i"))), make("b", { textContent: what }), clock)], button("Stop", () => { turn++; back(); }));
    say(); const timer = setInterval(() => { const s = Math.round((Date.now() - since) / 1000); clock.textContent = s > 4 ? `${s} seconds. It can take a minute or two.` : ""; }, 1000);
    try { const answer = await work(); return mine === turn ? answer : null; }
    catch (e) { if (mine === turn) { back(); say(e.message); } return null; }
    finally { clearInterval(timer); }
  }

  // ---- The preview ----
  addEventListener("message", (e) => {
    if (e.origin !== location.origin || e.data?.weft !== "ready") return;
    for (const [frame, shown] of frames) if (frame.contentWindow === e.source) hand(frame, shown);
  });
  function hand(frame, shown) { const d = state().data; frame.contentWindow.postMessage({ weft: "open", text: shown, edit: false, components: d?.components ?? [], pictures: d?.pictures ?? [] }, location.origin); }
  function phone(title, shown) {
    const frame = make("iframe", { title, src: "builder/index.html?embed=1&compare=1" }); frames.set(frame, shown);
    return make("figure", { className: "ai-phone" }, make("figcaption", { textContent: title }), frame);
  }
  const works = (t) => { try { return !!JSON.parse(t).root; } catch { return false; } };
  const told = (tone, shape, title, lines) => lines.length ? make("div", { className: "callout " + tone }, icon(SHAPE[shape]), make("div", {}, make("b", { textContent: title }), lines.length === 1 ? make("span", { textContent: lines[0] }) : make("ul", {}, ...lines.map((l) => make("li", { textContent: l }))))) : null;
  const list = (r) => make("div", { className: "ai-list" }, told("bad", "warn", "Look at this first", r.warnings ?? []), told("good", "live", "What was done", r.notes ?? []),
    make("h3", { textContent: r.changes?.length ? `What changes (${r.changes.length})` : "What changes" }), r.changes?.length ? make("ul", { className: "ai-changes" }, ...r.changes.map((c) => make("li", { textContent: c.text }))) : hint("Nothing that people can see."));

  /** The old screen beside the new one. [again] makes another proposal, with an optional wish. */
  function compare(title, old, result, { use, apply, again, more }) {
    frames.clear(); const pair = make("div", { className: "ai-pair" }, works(old) ? phone("Now", old) : null, phone("New", result.text));
    const wish = words("", "Anything to do differently? Such as: smaller title", { maxLength: 500, ariaLabel: "What to do differently" });
    $("ai-title").textContent = title;
    draw([make("div", { className: "ai-look" }, pair, list(result)), again && make("div", { className: "ai-again" }, wish, button("Try again", () => again(wish.value.trim())))],
      button(use, async (e) => { e.target.disabled = true; say(); try { await apply(result.text); close(); } catch (x) { say(x.message); e.target.disabled = false; } }, "primary"), more && button(more[0], more[1]), button("Discard", close));
  }
  /** Puts a proposal into the open screen, as one step that the builder can undo. */
  const put = (before, name) => async (next) => {
    if (state().id !== name || text() !== before) throw new Error("The screen changed in the meantime. Close this and try again.");
    toBuilder({ weft: "replace", text: next });
    good("The draft is changed. Nobody else sees it yet.", works(before) ? ["Undo", () => { notice(); if (state().id === name) toBuilder({ weft: "replace", text: before }); }] : null, ["OK", () => notice()]);
  };

  // ---- A picture ----
  /** A field for a picture: choose, drop or paste. It is made smaller here, so what leaves the computer is no larger than it has to be. */
  function pictureField(title, about) {
    let picture = null; const canvas = make("canvas", { hidden: true }), file = make("input", { type: "file", accept: "image/png,image/jpeg,image/webp", ariaLabel: title }), words = make("span", {}, make("b", { textContent: title }), make("span", { className: "soft", textContent: about })), clear = button("Remove", () => { picture = null; canvas.hidden = clear.hidden = true; words.hidden = false; file.value = ""; }, "link"); clear.hidden = true;
    const drop = make("label", { className: "ai-drop" }, file, canvas, words);
    async function take(f) {
      if (!f) return; say(); let image; try { if (!/^image\/(png|jpeg|webp)$/.test(f.type)) throw 0; image = await createImageBitmap(f); } catch { return say("Use a PNG, JPEG or WebP picture."); }
      const scale = Math.min(1, 2000 / Math.max(image.width, image.height)); canvas.width = Math.max(1, Math.round(image.width * scale)); canvas.height = Math.max(1, Math.round(image.height * scale));
      const c = canvas.getContext("2d"); c.fillStyle = "#fff"; c.fillRect(0, 0, canvas.width, canvas.height); c.drawImage(image, 0, 0, canvas.width, canvas.height); image.close();
      let url = canvas.toDataURL("image/png"); if (url.length > 3_500_000) url = canvas.toDataURL("image/jpeg", 0.88);
      picture = { data: url.slice(url.indexOf(",") + 1) }; canvas.hidden = clear.hidden = false; words.hidden = true;
    }
    file.onchange = () => take(file.files[0]);
    drop.ondragover = (e) => { e.preventDefault(); drop.classList.add("over"); }; drop.ondragleave = () => drop.classList.remove("over"); drop.ondrop = (e) => { e.preventDefault(); drop.classList.remove("over"); take(e.dataTransfer.files[0]); };
    return { row: make("div", { className: "ai-picture" }, drop, clear), take, get value() { return picture; } };
  }
  box.addEventListener("paste", (e) => { const f = [...e.clipboardData.files].find((f) => f.type.startsWith("image/")); if (f && pasted) { e.preventDefault(); pasted(f); } });
  let pasted = null;
  const ideas = (prompt, all) => make("div", { className: "row ai-ideas" }, ...all.map(([label, wish]) => button(label, () => { prompt.value = wish; prompt.oninput?.(); prompt.focus(); })));

  // ---- Change the open screen ----
  function change(first = "") {
    const name = state().id, before = text(); let said = first, field = null, picture = null;
    const form = () => {
      const prompt = make("textarea", { rows: 4, maxLength: 2000, value: said, placeholder: "Add a search field at the top, and show the list as cards" }); field = pictureField("Add a picture to follow", "Optional. Drop, paste or choose a screenshot or design."); pasted = field.take;
      draw([line("What should change?", prompt), ideas(prompt, [["Clearer", "Make the most important thing on this screen stand out, group what belongs together, and use consistent spacing."], ["More modern", "Give this screen a modern look, with cards, clear headings and more space."], ["Shorter", "Shorten all texts and remove what is not needed, but keep every field, list and button."], ["Friendlier", "Rewrite the texts in a warm and friendly tone. Keep the layout."]]), field.row, hint("Data, translations, pictures and what the buttons do are kept. " + SENT)],
        button("Show a preview", () => { said = prompt.value.trim(); picture = field.value; if (!said && !picture) { prompt.focus(); return say("Describe what should change, or add a picture."); } work(said); }, "primary"), button("Cancel", close)); prompt.focus();
    };
    async function work(wish) {
      const r = await wait("Changing the screen…", () => ask("POST", "ai/write", { prompt: wish, text: before, ...(picture ? { picture } : {}) }), form); if (!r) return;
      compare("Look at the change", before, r, { use: "Use this", apply: put(before, name), again: (more) => work([said, more].filter(Boolean).join("\nAlso: ").slice(0, 2000)) });
    }
    open("Change with AI"); form();
  }

  // ---- Repair ----
  function repair() {
    const name = state().id, before = text(); open("Repair this screen");
    const failed = (ai) => () => draw([hint(ai ? "AI could not repair it." : "Some mistakes need more than rules.")], writer() && button(ai ? "Try again" : "Let AI try", () => work(true), "primary"), button("Close", close));
    async function work(ai) {
      const r = await wait(ai ? "AI repairs the screen…" : "Repairing…", () => ask("POST", "ai/repair", { text: before, id: name, ai }), failed(ai)); if (!r) return;
      compare(r.left ? "Partly repaired" : "Repaired", before, r, { use: r.left ? "Use it anyway" : "Use this", apply: put(before, name), more: r.left && writer() ? [ai ? "Let AI try again" : "Let AI fix the rest", () => work(true)] : null });
    }
    work(false);
  }

  // ---- Accessibility ----
  async function accessibility() {
    const name = state().id, before = text(); open("Accessibility");
    const start = async () => {
      const r = await wait("Checking…", () => ask("POST", "ai/review", { text: before }), () => draw([], button("Check again", start, "primary"), button("Close", close))); if (!r) return;
      const easy = r.issues.filter((i) => i.easy).length, edit = state().user.edit;
      if (!r.issues.length) return draw([told("good", "live", "Nothing found", ["Contrast, text sizes, labels, descriptions and the size of what people tap were checked."]), hint("Only a person can tell whether a screen makes sense when it is read aloud. Try it with TalkBack or VoiceOver too.")], button("Close", close));
      draw([make("p", { textContent: `${count(r.issues.length, "thing makes", "things make")} this screen hard to use for some people.` }), make("ul", { className: "ai-issues" }, ...r.issues.map((i) => make("li", { className: i.error ? "error" : "" }, icon(SHAPE.warn), i.at ? make("button", { type: "button", className: "link", textContent: i.text, title: "Show it on the screen", onclick: () => { close(); toBuilder({ weft: "select", place: i.at }); } }) : make("span", { textContent: i.text }), i.easy ? make("span", { className: "tag", textContent: "Easy fix" }) : null))),
        edit && !writer() && easy < r.issues.length && hint("The others need words or colors that only a person can choose, or AI once a service is connected.")],
        edit && writer() && button("Fix all with AI", () => fix(true), "primary"), edit && easy > 0 && button(`Fix the ${easy === 1 ? "easy one" : `${easy} easy ones`}`, () => fix(false), writer() ? "" : "primary"), button("Close", close));
    };
    async function fix(ai) {
      const r = await wait("Fixing…", () => ask("POST", "ai/accessible", { text: before, ai }), start); if (!r) return;
      compare(r.left ? `${count(r.left, "thing is", "things are")} left` : "Everything found is fixed", before, r, { use: "Use this", apply: put(before, name), again: null, more: ["Back", start] });
    }
    start();
  }

  // ---- New screens ----
  const NAME = /^[A-Za-z0-9_-][A-Za-z0-9._-]*$/;
  const free = (wish) => { let n = wish; for (let i = 2; state().inventory.some((s) => s.id === n); i++) n = `${wish}-${i}`; return n; };
  const draftOf = (id, t) => { const d = JSON.parse(t); d.id = id; delete d.revision; return ask("PUT", `screens${at(id)}/draft`, { text: JSON.stringify(d, null, 2), version: 0 }); };
  const KINDS = [["describe", "Describe it"], ["picture", "From a screenshot"], ["flow", "Whole flow"], ["app", "Application"]];
  function create(kind = "describe") {
    const kept = { prompt: "", picture: null }; if (!writer()) kind = "describe";
    const tabs = (now) => writer() && make("div", { className: "ai-kinds", role: "group" }, ...KINDS.map(([k, label]) => { const b = button(label, () => { say(); form(k); }); b.setAttribute("aria-pressed", k === now); return b; }));
    function form(k) {
      kind = k; const flow = k === "flow" || k === "app", pic = k === "picture", prompt = make("textarea", { rows: pic ? 2 : 4, maxLength: 2000, value: kept.prompt, placeholder: flow ? "Ordering tea: choose from a list, see one tea, the cart, pay, and a thank-you screen" : pic ? "Optional. Such as: only the top half, and in green" : "A checkout with the items, the total, payment methods and a button to pay" }); prompt.oninput = () => { kept.prompt = prompt.value; };
      const field = pic ? pictureField("Drop a screenshot here", "Or paste it, or press to choose a file. PNG, JPEG or WebP.") : null; pasted = field?.take ?? null;
      draw([tabs(k), k==="app" && hint("Plan a connected application with sample data, recovery states and a shared theme. Review the drafts, then use Screens → Export KMP app to download the whole project."), field?.row, line(flow ? "What do people want to do?" : pic ? "Anything to add?" : "Describe your screen", prompt), !pic && ideas(prompt, flow ? [["Shop", "A tea shop: a list of teas, one tea with its details, the cart, checkout and a thank-you screen."], ["First steps", "First steps in a fitness app: welcome, choose goals, allow reminders, and a summary."], ["Booking", "Book a table: search by day and time, choose a restaurant, details, and a confirmation."]] : [["Welcome", "A welcome screen with a headline, three benefits and a get started button."], ["Checkout", "A checkout with three items, the total, a choice of payment methods and a pay button."], ["Profile", "An account page with a name, membership status and buttons for settings."]]),
        hint((pic ? "Weft copies the layout, texts and colors. Photos become icons, and you add your own. Only use designs you may copy. " : flow ? "You see the plan first and choose which screens to make. " : "") + SENT)],
        button(flow ? "Plan the screens" : "Show a preview", () => { if (pic ? !field.value : !prompt.value.trim()) { if (!pic) prompt.focus(); return say(pic ? "Add a screenshot first." : "Describe it first."); } kept.picture = field?.value ?? null; flow ? plan() : write(kept.prompt.trim()); }, "primary"), button("Cancel", close));
      if (k==="app") prompt.maxLength=1700;
      if (!pic) prompt.focus();
    }
    async function write(wish) {
      const r = await wait(kept.picture ? "Reading the picture…" : "Writing the screen…", () => writer() ? ask("POST", "ai/write", { prompt: wish, ...(kept.picture ? { picture: kept.picture } : {}) }) : ask("POST", "generate", { prompt: wish }), () => form(kind)); if (!r) return;
      let wishName = ""; try { wishName = JSON.parse(r.text).id ?? ""; } catch { /* the field stays empty */ } if (!NAME.test(wishName) || wishName === "generated") wishName = "new-screen";
      const name = words(free(wishName), "e.g. checkout", { required: true, maxLength: 100 }), wishMore = words("", "Anything to do differently? Such as: smaller title", { maxLength: 500, ariaLabel: "What to do differently" });
      frames.clear(); $("ai-title").textContent = "Look at the screen";
      draw([make("div", { className: "ai-look" }, make("div", { className: "ai-pair" }, phone("New", r.text)), make("div", { className: "ai-list" }, line("Screen name", name), told("bad", "warn", "Look at this first", r.warnings ?? []), make("details", {}, make("summary", { textContent: "Show the JSON" }), make("pre", { className: "json-view", textContent: r.text })))), make("div", { className: "ai-again" }, wishMore, button("Try again", () => write([kept.prompt.trim(), wishMore.value.trim()].filter(Boolean).join("\nAlso: ").slice(0, 2000))))],
        button("Create draft", async (e) => {
          const id = name.value.trim(); if (!NAME.test(id)) { name.focus(); return say("A name has letters, digits, dots, dashes and underscores."); } if (state().inventory.some((s) => s.id === id)) { name.focus(); return say("That screen already exists."); }
          e.target.disabled = true; try { await draftOf(id, r.text); close(); go(id); } catch (x) { say(x.message); e.target.disabled = false; }
        }, "primary"), button("Back", () => form(kind)), button("Discard", close));
    }
    function brief() {
      const guidance = "Create an application starting at home. Connect every screen by route ID. Use a consistent light and dark theme, realistic fictional sample state, and loading, empty and retry states. Do not invent credentials or execute transactions. ";
      return kind==="app" ? guidance+kept.prompt.trim() : kept.prompt.trim();
    }
    async function plan() {
      const p = await wait("Planning the screens…", () => ask("POST", "ai/plan", { prompt: brief() }), () => form("flow")); if (!p) return; choosePlan(p.screens);
    }
    function choosePlan(screens) {
      $("ai-title").textContent = "The plan"; const rows = screens.map((s) => { const t = make("input", { type: "checkbox", checked: true, ariaLabel: `Make ${s.title}` }); return { s, t, row: make("li", {}, make("label", {}, t, make("span", {}, make("b", { textContent: s.title }), make("code", { textContent: s.id }), make("span", { className: "soft", textContent: s.about }), s.opens.length ? make("span", { className: "soft", textContent: "Leads to " + s.opens.map((o) => screens.find((x) => x.id === o)?.title ?? o).join(", ") }) : null))) }; });
      const start = button("", () => { const ids = new Set(rows.filter((r) => r.t.checked).map((r) => r.s.id)); build(screens.filter((s) => ids.has(s.id)).map((s) => ({ ...s, opens: s.opens.filter((o) => ids.has(o)) }))); }, "primary"), tell = () => { const n = rows.filter((r) => r.t.checked).length; start.textContent = `Write ${count(n, "screen")}`; start.disabled = !n; }; for (const r of rows) r.t.onchange = tell; tell();
      draw([make("ol", { className: "ai-plan" }, ...rows.map((r) => r.row)), hint("Each screen is written on its own, and uses the style of the first. Nothing is saved yet.")], start, button("Plan again", plan), button("Back", () => form("flow")));
    }
    async function build(screens) {
      const mine = ++turn, items = screens.map((s) => ({ s, state: "waiting", use: true })); let shown = null; frames.clear(); $("ai-title").textContent = "Look at the screens";
      const tabsBox = make("div", { className: "ai-screens" }), view = make("div", { className: "ai-look" }), saveAll = button("", keep, "primary"), cancel = button("Discard", close); let frame = null, figure = null;
      draw([tabsBox, view], saveAll, cancel);
      const redraw = () => {
        const focus = [...tabsBox.querySelectorAll("button")].indexOf(document.activeElement);
        tabsBox.replaceChildren(...items.map((i) => { const b = button("", () => look(i)); b.append(make("span", { className: "ai-dot " + i.state, ariaHidden: "true" }), i.s.title, make("span", { className: "hidden-words", textContent: { waiting: ", waiting", working: ", being written", done: "", failed: ", did not work" }[i.state] })); b.setAttribute("aria-pressed", i === shown); return b; }));
        if (focus >= 0) tabsBox.querySelectorAll("button")[focus]?.focus();
        const ready = items.filter((i) => i.state === "done" && i.use).length, busy = items.some((i) => i.state === "waiting" || i.state === "working"); saveAll.textContent = busy ? `Writing ${items.filter((i) => i.state === "done" || i.state === "failed").length + 1} of ${items.length}…` : `Create ${count(ready, "draft")}`; saveAll.disabled = busy || !ready;
      };
      function look(i) {
        shown = i; redraw();
        if (i.state !== "done") { frames.clear(); frame = figure = null; return void view.replaceChildren(make("div", { className: "ai-wait" }, make("b", { textContent: i.state === "failed" ? "This screen did not work" : "Being written…" }), make("span", { className: "soft", textContent: i.error ?? i.s.about }), i.state === "failed" ? button("Try again", async () => { await one(i); redraw(); look(i); }) : null)); }
        const t = make("input", { type: "checkbox", checked: i.use, onchange: () => { i.use = t.checked; redraw(); } }), side = make("div", { className: "ai-list" }, make("h3", { textContent: i.s.title }), make("code", { textContent: i.s.id }), make("p", { className: "soft", textContent: i.s.about }), make("label", { className: "tick" }, t, "Keep this screen"), told("bad", "warn", "Look at this first", i.r.warnings ?? []), button("Write this one again", async () => { await one(i); redraw(); look(i); }));
        // One phone for all screens. Eight of them at once would be too much for many computers.
        if (!frame) { frames.clear(); figure = phone(i.s.title, i.r.text); frame = figure.querySelector("iframe"); view.replaceChildren(make("div", { className: "ai-pair" }, figure), side); }
        else { frames.set(frame, i.r.text); hand(frame, i.r.text); figure.firstChild.textContent = frame.title = i.s.title; view.lastChild.replaceWith(side); }
      }
      async function one(i) {
        i.state = "working"; i.error = null; if (shown === i) look(i); else redraw();
        try { const first = items.find((x) => x !== i && x.state === "done"); i.r = await ask("POST", "ai/write", { prompt: brief(), flow: { id: i.s.id, screens }, ...(first ? { like: first.r.text.slice(0, 200_000) } : {}) }); i.state = "done"; }
        catch (e) { i.state = "failed"; i.error = e.message; }
      }
      async function keep() {
        saveAll.disabled = true; say(); const chosen = items.filter((i) => i.state === "done" && i.use && !i.saved), wrong = [];
        for (const i of chosen) try { await draftOf(i.s.id, i.r.text); i.saved = true; } catch (e) { wrong.push(`${i.s.id}: ${e.status === 409 ? "a screen with this name exists by now" : e.message}`); }
        const done = items.filter((i) => i.saved); if (wrong.length) { say(`Not saved: ${wrong.join("; ")}`); saveAll.disabled = false; return; }
        close(); go(done[0].s.id, () => good(`${count(done.length, "draft")} made: ${done.map((i) => i.s.id).join(", ")}. Nobody sees them before you release them.`, ["OK", () => notice()]));
      }
      look(items[0]); await one(items[0]); if (mine !== turn) return; look(items[0]);
      // Two at a time is quicker, and few services refuse it.
      const rest = items.slice(1), next = async () => { for (let i; mine === turn && (i = rest.shift());) { await one(i); if (mine !== turn) return; if (shown === i) look(i); else redraw(); } };
      await Promise.all([next(), next()]); if (mine === turn) redraw();
    }
    open("Create with AI"); form(kind);
  }
  return { change, repair, accessibility, create, close, writer };
}
