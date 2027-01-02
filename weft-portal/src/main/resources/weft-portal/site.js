"use strict";
// The pages anyone can read before signing in. portal.js decides which one to show.
const weftSite = (make, open, charts, pictures, looks) => {
  const p = (textContent, className = "") => make("p", { className, textContent });
  const h = (level, textContent) => make("h" + level, { textContent });
  const to = (href, textContent, className = "") => make("a", { href, textContent, className });
  const band = (className, ...kids) => make("section", { className: "band " + className }, make("div", { className: "inner" + (/hero|top/.test(className) ? "" : " come") }, ...kids));
  const CODE = "https://github.com/KhubaibKhan4/weft", PLAY = "https://khubaibkhan4.github.io/weft/";
  // Without open sign-up, people need an invitation, so the page does not promise them an account.
  const begin = () => (open === null ? to("#/", "Your projects", "cta") : open ? to("#/sign-up", "Make an account", "cta") : to("#/sign-in", "Sign in", "cta"));

  /** A small working example of the main idea: a change is a draft until it is released. */
  function tryIt() {
    const title = make("input", { id: "try-title", value: "Autumn teas are here", maxLength: 40 }), label = make("input", { id: "try-label", value: "See the teas", maxLength: 24 });
    const color = make("select", { id: "try-color" }, ...[["green", "Green"], ["plum", "Plum"], ["blue", "Blue"]].map(([v, t]) => new Option(t, v)));
    const seen = { title: h(3, "Good morning"), button: make("span", { className: "phone-button", textContent: "Order your usual" }) };
    const phone = make("div", { className: "phone", ariaLabel: "What people see in the app" }, make("div", { className: "phone-top" }, make("span", { textContent: "9:41" })), make("div", { className: "phone-body" }, make("div", { className: "cup" }), seen.title, p("Fresh from the pot, ready in ten minutes."), seen.button));
    const say = make("p", { className: "try-say", textContent: "People still see the version before." }); say.setAttribute("role", "status");
    let revision = 1; const release = make("button", { type: "submit", className: "primary", textContent: "Release to everyone" });
    const changed = () => { say.textContent = "Draft changed. People still see the version before."; release.disabled = false; };
    for (const e of [title, label, color]) e.oninput = changed;
    const field = (text, input) => make("label", {}, make("span", { textContent: text }), input);
    const form = make("form", { className: "try", onsubmit: (e) => {
      e.preventDefault(); seen.title.textContent = title.value.trim() || "Good morning"; seen.button.textContent = label.value.trim() || "Order"; phone.dataset.color = color.value;
      phone.classList.remove("fresh"); void phone.offsetWidth; phone.classList.add("fresh"); say.textContent = `Released. The app shows version ${++revision}, without an update.`; release.disabled = true;
    } }, h(2, "Try it"), field("Headline", title), field("Button", label), field("Button color", color), release, say);
    return make("div", { className: "stage" }, form, phone);
  }

  const svg = (path, size = 20) => { const NS = "http://www.w3.org/2000/svg", e = document.createElementNS(NS, "svg"), d = document.createElementNS(NS, "path"); e.setAttribute("viewBox", "0 0 24 24"); e.setAttribute("width", size); e.setAttribute("height", size); e.setAttribute("aria-hidden", "true"); d.setAttribute("d", path); e.append(d); return e; };
  /** The end of every public page. */
  function foot() {
    const column = (name, ...links) => make("div", {}, h(2, name), make("ul", {}, ...links.filter(Boolean).map(([href, label]) => make("li", {}, to(href, label)))));
    const LOOKS = [["light", "Light"], ["dark", "Dark"], ["system", "Automatic"]], choice = make("div", { className: "look" }, ...LOOKS.map(([id, label]) => { const b = make("button", { type: "button", textContent: label, onclick: () => { looks.set(id); } }); b.dataset.look = id; return b; })); choice.setAttribute("role", "group"); choice.setAttribute("aria-label", "Colors");
    const pressed = () => { if (!choice.isConnected && seen) { document.removeEventListener("weft-look", pressed); return; } seen = choice.isConnected; for (const b of choice.children) b.setAttribute("aria-pressed", b.dataset.look === looks.now()); }; let seen = false; document.addEventListener("weft-look", pressed); pressed();
    const cloth = make("div", { className: "cloth" }); cloth.setAttribute("aria-hidden", "true");
    return make("footer", { className: "foot" }, cloth, make("div", { className: "inner" },
      make("div", { className: "foot-top" },
        make("div", { className: "foot-brand" }, make("a", { href: "#/home", className: "foot-logo" }, make("img", { src: "logo.svg", alt: "", width: 34, height: 34 }), make("b", { textContent: "Weft" })), p("Screens for Kotlin Multiplatform apps that you change without a release."), make("div", { className: "row" }, begin(), make("a", { href: CODE, className: "cta quiet" }, svg("M9 19c-4.5 1.4-4.5-2.3-6.3-2.8M15 21.5v-3.4c0-1 .1-1.4-.5-2 2.9-.3 5.5-1.4 5.5-6a4.6 4.6 0 0 0-1.3-3.2 4.2 4.2 0 0 0-.1-3.2s-1.1-.3-3.5 1.3a12.3 12.3 0 0 0-6.2 0C6.5 3.4 5.4 3.7 5.4 3.7a4.2 4.2 0 0 0-.1 3.2A4.6 4.6 0 0 0 4 10.1c0 4.6 2.6 5.7 5.5 6-.6.6-.6 1.2-.5 2v3.4"), "GitHub"))),
        make("nav", { ariaLabel: "Footer" },
          column("Product", ["#/pricing","Pricing"], ["#/features", "Features"], ["#/platforms", "Platforms"], ["#/components", "Components"], ["#/templates", "Templates"], ["#/changelog", "Changelog"]),
          column("Learn", ["#/start", "Get started"], ["#/docs/tutorial", "Tutorial"], ["#/docs/guide", "Guide"], ["#/docs/protocol", "Document format"], ["#/questions", "Questions"]),
          column("Project", [CODE, "Source code"], [CODE + "/issues", "Report a problem"], [PLAY, "Playground"], [CODE + "/blob/main/LICENSE", "License"], open !== null && ["#/sign-in", "Sign in"]))),
      make("div", { className: "foot-end" }, p("Weft is open source, under the Apache License 2.0."), choice, make("button", { type: "button", className: "up", onclick: () => { document.getElementById("page").scrollTo({ top: 0, behavior: charts.still.matches ? "auto" : "smooth" }); document.querySelector(".home")?.focus({ preventScroll: true }); } }, svg("M12 19V5M6 11l6-6 6 6", 18), "Back to top"))));
  }
  const list = (items) => make("dl", { className: "facts" }, ...items.map(([name, about]) => make("div", {}, make("dt", { textContent: name }), make("dd", { textContent: about }))));

  /** Threads that weave behind the first words. */
  function threads() {
    const NS = "http://www.w3.org/2000/svg", svg = document.createElementNS(NS, "svg"); svg.setAttribute("class", "threads"); svg.setAttribute("viewBox", "0 0 1200 600"); svg.setAttribute("preserveAspectRatio", "xMidYMid slice"); svg.setAttribute("aria-hidden", "true");
    const line = (d, name, i) => { const p = document.createElementNS(NS, "path"); p.setAttribute("d", d); p.setAttribute("class", name); p.setAttribute("pathLength", 1); p.style.animationDelay = i * 70 + "ms"; svg.append(p); };
    for (let i = 0; i < 16; i++) line(`M${i * 80} 0V600`, "warp", i);
    for (let i = 0; i < 8; i++) { let d = `M0 ${40 + i * 76}`; for (let x = 0; x < 15; x++) d += `q40 ${(x + i) % 2 ? 26 : -26} 80 0`; line(d, "weft", i + 4); }
    return svg;
  }
  const PLACES = [["Android", "minSdk 24"], ["iOS", "arm64 devices and simulators"], ["Desktop", "macOS, Windows and Linux"], ["Web", "JavaScript and Wasm"]];
  const places = () => make("ul", { className: "places" }, ...PLACES.map(([name, about]) => make("li", {}, make("b", { textContent: name }), make("span", { textContent: about }))));
  /** Four devices that show the same moment. */
  function devices() {
    const SIZES = { android: [300, 667], ios: [300, 652], desktop: [760, 463], web: [760, 463] }, images = [];
    const device = (name, title, about) => {
      const [width, height] = SIZES[name], wide = width > 400, img = pictures.image("p-" + name, `The sample shop on ${title}. A banner says 20% off everything today.`, { plain: true, width, height }); img.loading = "eager"; images.push(img);
      const bar = wide && make("div", { className: "bar" }, make("i"), make("i"), make("i"), make("span", { textContent: name === "web" ? "localhost:8098" : "Weft sample" })); if (bar) bar.setAttribute("aria-hidden", "true");
      return make("figure", { className: `device ${name}` }, make("div", { className: wide ? "window" : "handset" }, bar, img), make("figcaption", {}, make("b", { textContent: title }), make("span", { textContent: about })));
    };
    const all = PLACES.map(([title, about]) => device(title.toLowerCase(), title, about));
    return make("div", { className: "devices" }, ...all, pictures.films(images));
  }
  const home = () => [
    band("hero", threads(), make("div", { className: "pitch" }, h(1, "Change your app's screens without an app release"), p("Weft draws native screens on Android, iOS, desktop and the web from your server. Edit a screen here, release it to a few people first, and take it back if something goes wrong."), make("div", { className: "row" }, begin(), to("#/start", "See how it works", "cta quiet"))), tryIt()),
    band("", h(2, "One place for everything about your app"), list([
      ["Screens", "Drag parts onto a screen, or edit it as JSON, and see it drawn as you type."],
      ["Releases", "Start with a share of people, plan a time, or aim at a country or an app version."],
      ["A/B tests", "Show two versions and see whether the difference is more than luck."],
      ["Analytics", "Sessions, funnels and builds side by side, from the people who agreed to it."],
      ["Crash reports", "Give a problem an owner and a priority, and mark it resolved."],
      ["Remote config", "Change values, announcements and required updates while the app is out."],
    ]), pictures.film("f-builder", "Someone drags a picture and a button onto a phone and makes the screen green.", { width: 1400, height: 875 }), to("#/features", "All features")),
    band("tint", h(2, "From first screen to release"),
      make("div",{className:"home-product-grid"},
        ...[["f-flows","Connect screens and conditions","#/features"],["f-analytics","See how people use your app","#/features"],["k-fieldwork","Preview an app starter kit","#/templates/kit-fieldwork"]]
          .map(([image,title,href])=>make("figure",{}, image.startsWith("k-")
            ? make("img",{src:"pictures/"+image+".png",alt:"Fieldwork starter kit home screen",loading:"lazy"})
            : pictures.image(image,title,{width:1400,height:875}),
            make("figcaption",{},to(href,title)))))),
    band("deep", h(2, "One screen, four platforms"), p("The same document becomes a native Compose screen everywhere your Kotlin Multiplatform app runs."), places(), to("#/platforms", "What works where")),
    band("numbers", make("div", { className: "split" }, make("div", {}, h(2, "See a change land"), p("Follow each screen by the day. Point at the chart, or use the arrow keys."), to("#/docs/app-services", "How the numbers are counted")), sample())),
    band("tint", h(2, "From an empty project to a live screen"), steps(["Make a project", "It gets its own screens, team, key and numbers."], ["Connect your app", "Paste a few lines of Kotlin from the project's settings."], ["Release a screen", "Your app shows it the next time someone opens it, or at once if they are looking at it."]), begin()),
    band("", h(2,"One project is free"),p("Pro includes 10 open projects for $19 a month. Team includes 50 for $100 a month."),to("#/pricing","Compare plans","cta")),
    foot(),
  ];
  function sample() {
    const days = Array.from({ length: 14 }, (_, i) => new Date(Date.UTC(2026, 9, 5 + i)).toISOString().slice(0, 10)), values = [212, 230, 221, 248, 240, 190, 176, 236, 251, 388, 432, 470, 421, 455];
    return make("div", { className: "card" }, h(3, "Basket opened, per day"), charts.chart(days, values, "Basket opened"), p("Example numbers. A new basket button went live on October 14.", "soft"));
  }
  const platforms = () => {
    const rows = [["Rendering", "Yes", "Yes", "Yes", "Yes"], ["Disk storage", "Yes", "Yes", "Yes", "Yes"], ["Network monitoring", "Yes", "Yes", "Local network only", "Yes"], ["Choosing a file to upload", "Yes", "Yes", "Yes", "Yes"], ["Share sheet", "Yes", "Yes", "Copies the text", "Where the browser has one"]];
    const cell = (c) => make("td", { className: c === "Yes" ? "yes" : "soft" }, c === "Yes" && svg("M5 12.5l4.5 4.5L19 7.5", 20), make("span", { textContent: c }));
    const stop = (name, ...lines) => make("li", {}, make("b", { textContent: name }), ...lines.map((l) => make("span", { textContent: l })));
    return [band("top together", threads(), make("div", { className: "pitch" }, h(1, "One library for every place Kotlin runs"), p("Your screens, logic and tests are the same on Android, iOS, desktop and the web. Here a sale starts on the server, and all four apps show it while they are open.")), devices(), make("p", { className: "small", textContent: "A recording of the sample app on an Android emulator, an iPhone simulator, a desktop and in Chrome. They were connected to one server." })),
      make("section", { className: "band" }, make("div", { className: "inner" }, group("The same screen, at home everywhere", "This screen with charts and a table is one document. It fits itself to the size, and to light or dark colors.", [
        ["Android", "From minSdk 24, with Material 3 and the back gesture. Needs compileSdk 37.1.", "android-charts", { alt: "The dashboard on two Android phones, in light and dark colors." }],
        ["iOS", "On arm64 devices and simulators. It sits in your SwiftUI app as one view.", "ios-charts", { alt: "The dashboard on two iPhones, in light and dark colors." }],
        ["Desktop", "On macOS, Windows and Linux. A wide window puts the cards side by side.", "desktop-charts", { alt: "The dashboard in a desktop window, with its cards side by side." }],
        ["Web", "As Wasm or JavaScript, on a page of your own.", "web-charts", { alt: "The dashboard in a browser window." }]].map(([a, b, shot, more]) => [a, b, shot, { ...more, plain: true, from: "p-" }])))),
      band("tint", h(2, "What works where"), make("div", { className: "scroll" }, make("table", { className: "matrix" }, make("thead", {}, make("tr", {}, ...["", "Android", "iOS", "Desktop", "Web"].map((t) => make("th", { textContent: t, scope: "col" })))), make("tbody", {}, ...rows.map(([name, ...cells]) => make("tr", {}, make("th", { textContent: name, scope: "row" }), ...cells.map(cell)))))), p("Weft has no video or audio player of its own. You can plug one in.", "soft")),
      band("", h(2, "How a screen gets there"), p("Take only the parts you need. They work together, and each is small."), make("ol", { className: "way" }, stop("Your server", "weft-server writes screens in Kotlin", "weft-portal is this website"), stop("One document", "JSON, signed if you like", "Sent again only where it changed"), stop("Your app", "weft-ktor loads it", "weft-core runs its logic"), stop("The screen", "weft-compose draws it", "weft-coil and weft-lottie add pictures and motion")), p("There is also weft-dashboard, with the builder for a Ktor server you already have, and weft-test, which uses a screen the way a person would.", "soft"), to("#/docs", "Read the docs", "cta")), foot()];
  };
  const questions = () => [band("top", h(1, "Questions")), band("", make("div", { className: "asked" }, ...[
    ["Do I have to move my whole app?", "No. A Weft screen is a composable, so it sits next to your native ones. Screens that change often gain the most, such as home, offers and forms. A screen full of custom gestures is usually better native."],
    ["What do people see without a connection?", "The last version that worked, or a copy you ship inside the app for the first start. Actions wait and are sent when the connection is back."],
    ["What if an old version of my app does not know a new component?", "It shows the fallback you give, or leaves that part out and reports it. Your app can also tell the server what it can show, so it gets a layout that fits. A test can check your screens against each version you have released."],
    ["Does Apple allow this?", "Apple allows layouts that come from a server. Read review guideline 2.5.2 before you ship behavior that changes what the app is."],
    ["Can someone change my screens on the way?", "You can sign documents on your own server, and the app refuses what is changed, expired or swapped. This portal relies on https."],
    ["Is it only for this portal?", "No. The portal is one way to use Weft. You can also serve screens from any server, or put the dashboard into a Ktor server you already have."],
    ["What does the portal know about the people who use my app?", "The id your app gives for a person, the facts it sends, and its events. Use an id that says nothing about who they are, and only track people who agreed to it."],
  ].map(([q, a]) => make("details", {}, make("summary", { textContent: q }), p(a))))), foot()];
  /** A template on a phone. */
  const handset = (t, alt = "") => { const img = pictures.image("t-" + t.id, alt, { width: 320, height: 560 }); return [make("div", { className: "handset" }, img), img]; };
  function showTemplates({ all }, use, closer) {
    const [fan, images] = ["order", "plans", "feedback"].map((id) => all.find((t) => t.id === id)).map((t) => handset(t, `The template ${t.name} on a phone`)).reduce(([a, b], [x, y]) => [[...a, x], [...b, y]], [[], []]); images.forEach((i) => { i.loading = "eager"; });
    const tile = (t) => {
      const [phone, img] = handset(t), look = make("a", { href: "#/templates/" + t.id, ariaLabel: `Look at ${t.name}`, className: "peek", onclick: (e) => { if (e.metaKey || e.ctrlKey || e.shiftKey) return; e.preventDefault(); closer(t); } }, phone, make("span", { className: "moves", textContent: "Moves" })); look.style.setProperty("--tone", t.theme.light.primary);
      const section = make("section", { className: "template" }, look, make("div", { className: "about" }, h(3, t.name), p(t.about, "soft"), make("button", { type: "button", className: "primary", textContent: "Use this", ariaLabel: `Use ${t.name}`, onclick: use(t) })));
      const go = (on) => { if (!pictures.still.matches) pictures.play(img, on); }; section.onpointerenter = (e) => { if (e.pointerType === "mouse") go(true); }; section.onpointerleave = () => go(false); look.onfocus = () => { if (look.matches(":focus-visible")) go(true); }; look.onblur = () => go(false); return section;
    };
    const categories = {
      "Getting started": ["welcome","splash","sign-in"],
      "Commerce": ["offer","plans","order"],
      "Account and support": ["activity","settings","help","feedback"],
      "Social": ["short-videos","social-feed","photo-profile","chats","conversation"]
    };
    const filter = make("select", { ariaLabel: "Template category" }, new Option("All categories", ""),
      ...Object.keys(categories).map(name => new Option(name,name)));
    const grid = make("div", { className:"templates" }, ...all.map(tile));
    filter.onchange = () => grid.replaceChildren(...all.filter(t => !filter.value || categories[filter.value].includes(t.id)).map(tile));
    return [band("top lead starters", make("div", { className: "pitch" }, h(1, "Begin with a screen that works"), p("Choose a template, and it becomes a draft in your project. Change its words, colors and parts, then release it to your app."), begin()), make("div", { className: "fan" }, ...fan, pictures.films(images))),
      make("section", { className: "band" }, make("div", { className: "inner" }, h(2, `${all.length} templates`), p("Point at one to see it move, or open it for a closer look.", "soft"), filter, grid)),
      band("tint", h(2, "Then make it yours"), p("Drag in more parts, change the colors, and see the result on a phone as you work. Nobody else sees it until you release it."), pictures.film("f-builder", "Someone drags a picture and a button onto a phone and makes the screen green.", { width: 1400, height: 875 })), foot()];
  }

  function steps(...items) { return make("ol", { className: "steps" }, ...items.map(([name, about, more]) => make("li", {}, h(3, name), p(about), more ?? null))); }

  /** Features to choose from, and a picture of the chosen one. */
  let shows = 0;
  function group(name, about, items) {
    const id = "show" + shows++, stage = make("div", { className: "frame", id: id + "-panel" }); stage.setAttribute("role", "tabpanel");
    const tabs = items.map(([title, words, shot, options = {}], i) => {
      const t = make("button", { type: "button", id: `${id}-${i}`, onclick: () => pick(i) }, make("b", { textContent: title }), make("span", { textContent: words })); t.setAttribute("role", "tab"); t.setAttribute("aria-controls", stage.id); return t;
    });
    function pick(i) {
      const [title, , shot, { film = false, plain = false, from = "f-", alt }] = [...items[i], {}].slice(0, 4); tabs.forEach((t, k) => { t.setAttribute("aria-selected", k === i); t.tabIndex = k === i ? 0 : -1; }); stage.setAttribute("aria-labelledby", tabs[i].id);
      stage.replaceChildren(film ? pictures.film(from + shot, alt, { plain, width: 1400, height: 875 }) : make("div", { className: "film" }, pictures.image(from + shot, alt ?? title, { plain, width: 1400, height: 875 })));
    }
    const list = make("div", { className: "choices", onkeydown: (e) => { const step = { ArrowDown: 1, ArrowRight: 1, ArrowUp: -1, ArrowLeft: -1 }[e.key]; if (!step) return; e.preventDefault(); const i = (tabs.indexOf(document.activeElement) + step + tabs.length) % tabs.length; pick(i); tabs[i].focus(); } }, ...tabs); list.setAttribute("role", "tablist"); list.setAttribute("aria-label", name); list.setAttribute("aria-orientation", "vertical"); pick(0);
    return make("section", { className: "group come" }, make("div", { className: "group-head" }, h(2, name), p(about)), list, stage);
  }
  const wall = () => ["chart", "calendar", "poll", "lazyRow", "gauge", "choiceCards", "beforeAfter", "timeline", "rating", "colorPicker", "radar", "chatBubble"].map((n) => make("a", { href: "#/components/" + n, ariaLabel: n }, pictures.image(n, "")));
  const features = () => [
    band("top lead", make("div", { className: "pitch" }, h(1, "What Weft does"), p("Every project has all of this. Each person on the team gets only the rights they need."), begin()), pictures.film("f-live", "A price changes on the server, and the open app shows it at once.", { plain: true, width: 900, height: 640 })),
    make("section", { className: "band" }, make("div", { className: "inner" }, group("Build", "Make a screen without waiting for the next app version.", [
      ["Builder", "Drag parts onto a phone, tablet or desktop screen. Undo, compare two versions, and copy the result as Kotlin.", "builder", { film: true, alt: "Someone drags a picture and a button onto a phone and makes the screen green." }],
      ["Import from Figma", "A plugin turns frames into screens with real fields, buttons and links between them.", "figma", { film: true, plain: true, alt: "A frame in Figma becomes a working screen." }],
      ["Flows", "A map of which screen leads where. It marks links to screens that do not exist.", "flows", { alt: "A map with arrows from the home screen to the basket, the teas and help." }],
      ["Translations", "Collects the texts of a screen, so you can translate them side by side.", "languages", { alt: "Adding German to a screen with four texts." }]]),
      group("Release", "Decide who sees a change, and when.", [
        ["Rollouts", "Begin with a few percent. When too many people report a problem, the version from before comes back.", "rollouts", { film: true, alt: "A rollout grows from 25 to 50, then to 80 percent of users." }],
        ["Planned releases", "A screen goes live at a set time, and ends at another.", "planned", { alt: "The release schedule, with one planned screen and two rollouts." }],
        ["Audiences", "By country, language, app version, or any fact your app sends.", "audiences", { alt: "Releasing to people in two countries only." }],
        ["Reviews", "Comments and approvals, with checks for contrast, labels and long texts.", "reviews", { alt: "A comment on a draft, with buttons to ask for changes or approve." }]]),
      group("Understand", "See what people do with it.", [
        ["Analytics", "Live sessions, funnels, and builds side by side.", "analytics", { alt: "Sessions, installs, revenue and event volume of the last hour." }],
        ["Events", "How often something happened each day, for up to 90 days.", "events", { film: true, alt: "Pointing along a chart of how often a screen was opened each day." }],
        ["A/B tests", "Counts who reaches a goal, and says when it is too early to tell.", "tests", { alt: "Two versions of a screen, and how many people ordered with each." }],
        ["Crash reports", "Find the screen, device and build, and assign it to someone.", "crashes", { alt: "Crash-free sessions by app build and by version of a screen." }]]),
      group("Work together", "Your team, with clear limits.", [
        ["Five roles", "Look, review, edit, release or own.", "roles", { alt: "The team page, with an owner and an editor." }],
        ["Testers", "Chosen phones show drafts before anyone else sees them.", "testers", { alt: "Adding a phone as a tester." }],
        ["Slack", "A channel hears about releases and versions that were taken back.", "slack", { alt: "The setting for a Slack channel." }],
        ["Your own server", "Run the portal yourself, with your own database.", "live", { film: true, plain: true, alt: "A command on your own server changes the open app." }]]))),
    band("tint", h(2, "127 components, ready to use"), p("Weft drew these pictures itself, just as your app would."), make("div", { className: "wall" }, ...wall()), to("#/components", "See all components", "cta")),
    band("", h(2, "Start with one screen"), p("You can keep the rest of your app as it is. A Weft screen sits next to the native ones."), begin()), foot(),
  ];

  function start() {
    const code = `val portal = PortalClient(\n    client, "https://your-portal.example.com",\n    app = "tea-shop", key = "...", scope,\n    user = { installId },\n)\nval config = WeftConfig(\n    KtorTransport(client),\n    analytics = portal::track,\n    onProblem = portal::report,\n)\nval router = Router(\n    DocumentRepository(portal.screens, storage),\n    "home", scope, config, live = portal.live,\n)`;
    return [
      band("top", h(1, "Get started"), p("You need a Kotlin app with Compose. Android, iOS, desktop and the web all work the same way.")),
      band("", steps(["Make a project", open ? "Make an account and choose New project. Its overview shows what to do next." : "Accounts on this portal are by invitation. Sign in and choose New project.", begin()],
        ["Draw your first screen", "Open Screens, choose New screen and call it home. Add a text and a button. It is saved as a draft that nobody else sees."],
        ["Connect your app", "Your project's Settings page has this code with the right address and key filled in. Add weft-ktor and weft-compose to your app first.", make("pre", { textContent: code })],
        ["Release it", "Choose Release. Open the app, and the screen is there. Change it once more to see it move while you look."])),
      band("tint", h(2, "Read more"), make("ul", { className: "links" }, ...[["#/docs", "Documentation", "The tutorial, the guide and every component"], [CODE + "/tree/main/starter", "Starter project", "An Android and iOS app with a portal on your own computer"], [PLAY, "Playground", "Try the builder without an account"]].map(([href, name, about]) => make("li", {}, to(href, name), p(about))))), foot(),
    ];
  }
  return { home, features, start, platforms, questions, templates: showTemplates, foot, threads };
};
