// Makes an account and a project. Use a fresh local demo: PORT=8797 ./gradlew :weft-portal:demo
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
const base = "http://localhost:" + Number(process.env.PORT || 8792) + "/", shots = process.env.WEFT_SHOTS;

(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  // Three visitors who do not know each other, at the same time
  const visitor = async (name, visit) => {
    const page = await (await browser.newContext({ viewport: { width: 1360, height: 860 } })).newPage();
    page.setDefaultTimeout(10000);
    const errors = [], stranger = name === "person"; // who may not even learn that the tea shop exists
    page.on("pageerror", (e) => errors.push(e.message)); page.on("console", (m) => { if (m.type() === "error" && !/status of (401|403|409)/.test(m.text()) && !(stranger && m.location().url.endsWith("api/apps/tea-shop"))) errors.push(m.text() + " " + m.location().url); });
    const snap = async (name) => { if (shots) { await page.waitForTimeout(500); await page.screenshot({ path: `${shots}/${name}.png` }); } };
    const at = async (hash) => { await page.goto(base + hash); };
    const fits = async (what) => assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth && document.getElementById("page").scrollWidth <= document.getElementById("page").clientWidth), what + " is wider than the phone");
    const frame = page.frameLocator("#frame");
    try { await visit({ page, snap, at, fits, frame }); assert.deepEqual(errors, []); console.log(name + " pass"); }
    catch (e) { await page.screenshot({ path: `${shots || require("node:os").tmpdir()}/failed-${name}.png` }).catch(() => {}); e.message = `${name}, at ${page.url()}: ${e.message}`; throw e; }
  };
  try { const all = await Promise.allSettled([visitor("site", async ({ page, snap, at }) => {

    // The pages anyone can read
    await at(""); await page.waitForSelector("text=without an app release"); await snap("1-home");
    await page.fill("#try-title", "Hello from the test"); assert.equal(await page.innerText(".phone h3"), "Good morning"); // still a draft
    await page.click(".try .primary"); assert.equal(await page.innerText(".phone h3"), "Hello from the test"); await page.waitForSelector("text=version 2");
    // Every section arrives when it is reached, and the example chart can be read
    await page.locator(".split .plot").scrollIntoViewIfNeeded(); await page.waitForTimeout(1500); await page.locator(".split .plot").hover({ position: { x: 300, y: 150 } }); await page.waitForSelector(".split .tip b"); await snap("1-home-chart");
    await page.click(".split >> text=Table"); await page.waitForSelector(".split td:text-is('455')");
    await page.evaluate(async () => { const m = document.getElementById("page"); for (let y = 0; y < m.scrollHeight; y += 500) { m.scrollTop = y; await new Promise((f) => setTimeout(f, 60)); } }); await page.waitForFunction(() => !document.querySelector(".wait-in"));
    await page.click("#tabs >> text=Features"); await page.waitForSelector("h1:has-text('What Weft does')"); await snap("2-features");
    await at("#/start"); await page.waitForSelector("pre"); await snap("3-start");
    await page.click("#tabs >> text=Platforms"); await page.waitForSelector(".matrix"); await snap("3-platforms");
    // Platforms: four recordings that start and stop together, and a picture for each platform
    const shown = (sel, end) => page.waitForFunction(([sel, end]) => { const all = [...document.querySelectorAll(sel)]; return all.length && all.every((i) => i.complete && i.naturalWidth && i.src.endsWith(end)); }, [sel, end]);
    assert.equal(await page.locator(".device img").count(), 4); await shown(".device img", ".gif"); await page.click(".devices .play"); await shown(".device img", ".webp"); await page.click(".devices .play"); await shown(".device img", ".gif");
    for (const tab of await page.locator(".group [role=tab]").all()) { await tab.click(); await shown(".group .frame img", "-charts.webp"); }
    await at("#/questions"); await page.click("summary >> nth=0"); await page.waitForSelector("text=sits next to your native ones");
    await page.click("#tabs >> text=Templates"); await page.waitForSelector(".template .peek img"); await snap("3-templates");
    // Templates: a picture for each, which plays under the mouse and opens for a closer look
    assert.equal(await page.locator(".template").count(), 15); for (const one of await page.locator(".template .peek").all()) await one.scrollIntoViewIfNeeded(); await page.waitForFunction(() => [...document.querySelectorAll(".template .peek img")].every((i) => i.complete && i.naturalWidth));
    await page.hover(".template:has-text('Plans') .peek"); await shown(".template:has-text('Plans') .peek img".replace(":has-text('Plans')", ":nth-child(4)"), "t-plans.gif"); await page.mouse.move(2, 2); await shown(".template:nth-child(4) .peek img", "t-plans.webp");
    await page.click(".template:has-text('Plans') .peek"); await page.waitForSelector("dialog[open] .closer"); await shown("dialog[open] .film img", ".gif"); await snap("3-template"); await page.keyboard.press("Escape"); await page.waitForSelector("dialog[open]", { state: "detached" }).catch(() => assert.fail("The template stays open"));
   
    // Features: each one shows its picture, by mouse and by keyboard, and a recording can be stopped
    await at("#/features"); const drawn = (sel) => page.waitForFunction((sel) => { const all = [...document.querySelectorAll(sel)]; return all.length && all.every((i) => i.complete && i.naturalWidth); }, sel);
    for (const group of await page.locator(".group").all()) { await group.scrollIntoViewIfNeeded(); for (const tab of await group.locator("[role=tab]").all()) { await tab.click(); const id = await group.locator(".frame").getAttribute("id"); await drawn(`#${id} img`); assert.ok(await group.locator(".frame img").getAttribute("alt")); } }
    await page.focus(".group >> nth=0 >> [role=tab] >> nth=3"); await page.keyboard.press("ArrowDown"); assert.equal(await page.getAttribute(".group [role=tab] >> nth=0", "aria-selected"), "true"); await page.waitForFunction(() => document.querySelector(".group .frame img").src.endsWith("f-builder.gif"));
    await page.click(".group .frame .play >> nth=0"); assert.ok((await page.getAttribute(".group .frame img >> nth=0", "src")).endsWith("f-builder.webp")); await page.locator(".group >> nth=0").evaluate((e) => e.scrollIntoView()); await snap("2-features-build");
    await page.locator(".foot").scrollIntoViewIfNeeded(); await page.click(".look >> text=Dark"); await page.waitForFunction(() => document.querySelector(".group .frame img").src.includes("-dark")); await snap("2-foot"); await page.click(".look >> text=Automatic"); await page.click(".up"); await page.waitForFunction(() => document.getElementById("page").scrollTop === 0);
    // Components: all of them have a picture, and the search understands other words for them
    await page.click("#tabs >> text=Components"); await page.waitForSelector(".part"); assert.equal(await page.locator(".part").count(), 127); await snap("3-components"); await page.evaluate(async () => { const m = document.getElementById("page"); for (let y = 0; y < m.scrollHeight; y += 400) { m.scrollTop = y; await new Promise((f) => setTimeout(f, 40)); } }); await drawn(".part img"); await snap("3-components-end");
    await page.keyboard.press("/"); await page.keyboard.type("carousel"); await page.waitForSelector(".found:has-text('2 of 127')"); assert.deepEqual((await page.locator(".part h3").allInnerTexts()).sort(), ["lazyRow", "pager"]);
    await page.fill("#component-search", "date"); assert.equal(await page.innerText(".part mark >> nth=0"), "date"); await page.click(".kinds >> text=Input"); assert.ok(await page.evaluate(() => document.querySelector(".part").getBoundingClientRect().top >= document.querySelector(".tools").getBoundingClientRect().bottom - 1), "a result hides below the search"); await snap("3-components-search"); await page.fill("#component-search", "xyzzy"); await page.waitForSelector("text=No component matches"); await page.keyboard.press("Escape"); assert.equal(await page.locator(".part").count(), 127);
    await page.fill("#component-search", "toggle"); await page.hover(".part >> nth=0"); await page.waitForFunction(() => document.querySelector(".part img").src.endsWith("toggle.gif")); await page.keyboard.press("Enter"); await page.waitForSelector(".part-dialog[open] >> text=bind"); assert.ok(page.url().endsWith("#/components/toggle")); await snap("3-component"); await page.keyboard.press("Escape"); await page.waitForFunction(() => location.hash === "#/components"); assert.equal(await page.inputValue("#component-search"), "toggle");
    await at("#/components/chart"); await page.waitForSelector("#dialog-title:text-is('chart')"); await page.click("#dialog-no");
    await page.click("#tabs >> text=Changelog"); await page.waitForSelector(".doc h2:text-is('0.2.0')");
    // The documentation: every page is drawn, without leftovers of Markdown, and no link leads nowhere
    await page.click("#tabs >> text=Docs"); await page.waitForSelector("#docs-search"); await page.waitForSelector(".doc h1"); await snap("3-docs"); const links = await page.$$eval("#side a[href^='#/docs']", (all) => all.map((a) => a.getAttribute("href"))); const parts = await page.evaluate(async () => { let code = false; return (await (await fetch("docs/guide")).text()).split("\n").filter((l) => { if (/^\s*```/.test(l)) code = !code; return !code && l.startsWith("## "); }).length; }); assert.equal(links.length, parts + 5); assert.equal(new Set(links).size, links.length);
    const bad = await page.evaluate(async (links) => {
      const docs = weftDocs((tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids.flat().filter((k) => k != null && k !== false)); return e; }), all = await docs.pages(), out = [];
      for (const p of all) {
        const e = docs.article(all, p), plain = [...e.querySelectorAll("p, li, td, h1, h2, h3")].map((n) => { const c = n.cloneNode(true); c.querySelectorAll("code, pre").forEach((x) => x.remove()); return c.textContent; }).join("\n");
        if (/\*\*|```|\]\(/.test(plain)) out.push(p.href + " has leftovers: " + /.{0,40}(\*\*|```|\]\().{0,40}/.exec(plain)[0]);
        for (const a of e.querySelectorAll("a[href^='#/docs/']")) { const [, , file, part] = a.getAttribute("href").split("/"), to = docs.find(all, file, part); if (!to || part && to.part !== part && !docs.article(all, to).querySelector("#doc-" + CSS.escape(part))) out.push(p.href + " links to " + a.getAttribute("href")); }
      } return out;
    }, links); assert.deepEqual(bad, []);
    await at("#/docs/guide/release-at-a-set-time"); await page.waitForSelector("#doc-release-at-a-set-time"); await page.fill("#docs-search", "offline"); await page.click("#side a >> nth=0"); await page.waitForSelector(".doc h1"); await snap("3-docs-guide");
    await at("#/forgot"); await page.waitForSelector("text=we send you a link");
  }), visitor("project", async ({ page, snap, at, frame, fits }) => {
    // A page that needs an account comes back after signing in.
    await at("#/apps/tea-shop/events"); await page.fill("input[type=email]", "ann@example.com"); await page.fill("input[type=password]", "wrong password"); await page.click("main .primary"); await page.waitForSelector("text=password is wrong"); await snap("4-sign-in");
    await page.fill("input[type=password]", "tea and biscuits"); await page.click("main .primary"); await page.waitForSelector("h1:has-text('Events')"); assert.ok(page.url().endsWith("#/apps/tea-shop/events"));

    // Every page of a project, from its menu
    await page.click("#side >> text=Overview"); await page.waitForSelector(".stat"); await page.waitForSelector(".plot"); await page.waitForTimeout(900); await page.focus(".plot"); await page.keyboard.press("End"); await page.keyboard.press("ArrowLeft"); await page.waitForSelector(".tip:has-text('from the day before')"); await page.click(".pick >> text=Line"); await page.locator(".plot").hover({ position: { x: 280, y: 120 } }); await page.waitForTimeout(800); await snap("5-overview"); await page.click(".pick >> text=Bars");
    const views = { Screens: "Screen library", Releases: "Releases", Analytics: "Analytics", "Crash reports": "Crash reports", "Remote config": "Remote config", "In-app updates": "In-app updates", Activity: "Activity", Notifications: "Notifications", Preferences: "Settings" };
    for (const [label, heading] of Object.entries(views)) {
      await page.click(`#side a:text-is("${label}")`); await frame.locator(`#heading:text-is("${heading}")`).waitFor();
      assert.equal(await page.innerText("#side [aria-current]"), label); assert.equal(await frame.locator("nav").first().isVisible(), false, "two menus"); await snap("6-" + label.replaceAll(" ", "-"));
    }
    // The title bar is there once, the unread messages are counted in the menu, and the releases say what is live and who changed it
    assert.ok(Number(await page.getAttribute("#side [data-tab=inbox]", "data-count")) > 0); await page.click('#side a:text-is("Releases")'); await frame.locator("#agenda .timeline li").first().waitFor(); assert.ok(await frame.locator("#agenda tbody tr").count() >= 5); for (const id of ["commands", "inbox", "scope"]) assert.equal(await frame.locator("#" + id).isVisible(), false, "twice: " + id);
    await at("#/apps/tea-shop/config"); await page.reload(); await frame.locator("button:text-is('+ Parameter')").waitFor();
    await page.click('#side a:text-is("Releases")'); await frame.locator("#heading:text-is('Releases')").click(); await page.keyboard.press("Control+k"); await page.waitForSelector("#finder[open]"); await page.keyboard.press("Escape");
    for (const label of ["Flows", "A/B tests", "Team", "Settings"]) { await page.click(`#side a:text-is("${label}")`); await page.waitForSelector(`main h1:text-is("${label}")`); await snap("6-" + label.replace(/\W/g, "-")); }
    // Why screens failed, and what is done about it
    await page.click('#side a:text-is("Screen problems")'); await page.waitForSelector(".trouble"); const troubles = await page.locator(".trouble").count(); assert.ok(troubles >= 3); await page.waitForSelector(".trouble:has-text('13 times'):has-text('app 2.4, 2.3')"); await snap("6-problems");
    await page.click(".trouble:has-text('picture') button:text-is('Mark as fixed')"); await page.waitForFunction((n) => document.querySelectorAll(".trouble").length === n - 1, troubles);
    // A script comes in with a token, exactly as the page says
    await page.click('#side a:text-is("API access")'); await page.click("text=New token"); await page.fill("#dialog input", "Build server"); await page.click("#dialog-yes"); await page.waitForSelector("#dialog input[readonly]"); const token = await page.inputValue("#dialog input[readonly]"); await page.click("#dialog-no"); await snap("6-api");
    const dir = require("node:fs").mkdtempSync(require("node:path").join(require("node:os").tmpdir(), "weft-")); require("node:fs").writeFileSync(dir + "/home.json", JSON.stringify({ schema: 1, id: "from-a-script", root: { type: "text", props: { text: "Sent by a script" } } }));
    const sh = (code) => require("node:child_process").execFileSync("bash", ["-c", "set -eo pipefail\n" + code], { cwd: dir, env: { ...process.env, WEFT_TOKEN: token }, encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }), codes = await page.$$eval("main pre", (all) => all.map((p) => p.textContent));
    assert.ok(sh(codes[0].replace("screens/home", "screens/from-a-script")).includes('"released":true')); sh(codes[1]); assert.ok(require("node:fs").readFileSync(dir + "/screens.json", "utf8").includes("Sent by a script")); require("node:fs").rmSync(dir, { recursive: true });
    await page.click("li:has-text('Build server') >> text=Delete"); await page.click("#dialog-yes"); await page.waitForSelector("text=There are none yet"); await fits("API access");
    // Search with the keyboard
    await page.keyboard.press("Control+k"); await page.fill("#finder-text", "from-a-script"); await page.waitForSelector("#hit-0:has-text('Screen')"); await page.fill("#finder-text", "te"); await page.waitForTimeout(300); await snap("6-search"); await page.fill("#finder-text", "a/b tests"); await page.keyboard.press("Enter"); await page.waitForSelector("main h1:text-is('A/B tests')");
    // A copy for trying things out
    await page.click('#side a:text-is("Settings")'); await page.click("section:has(h2:text-is('Copy this project')) button"); await page.click("#dialog-yes"); await page.waitForURL(/tea-shop-staging/); await page.waitForSelector(".stat"); await snap("6-copy"); await at("#/apps/tea-shop"); await page.waitForSelector(".stat");
    // Opening a screen inside the frame changes the address, so a reload comes back to it.
    await page.click('#side a:text-is("Screens")'); await frame.locator("#results b", { hasText: /^help$/ }).click(); await page.waitForURL("**/screens/help"); await page.reload();
    await frame.locator("#title:text-is('help')").waitFor(); await frame.frameLocator("#builder").locator("canvas").first().waitFor({ timeout: 35000 }); await page.waitForTimeout(1500); await snap("7-builder");
    await frame.locator(".home").click(); await page.waitForURL("**/apps/tea-shop/screens");
    await frame.locator("#collections >> text=My drafts").click(); await frame.locator("#heading:text-is('My drafts')").waitFor(); await frame.locator("#collections >> text=My drafts").click(); await frame.locator("#heading:text-is('Screen library')").waitFor();
    // One theme for both pages
    await page.click("#theme"); await frame.locator("html[style*='light;']").waitFor({ state: "attached" }); await page.click("#theme"); await frame.locator("html[style*='scheme: dark']").waitFor({ state: "attached" }); await snap("8-dark");
    await page.click("#side >> text=Overview"); await page.waitForSelector(".stat"); await page.waitForTimeout(900); await snap("8-dark-overview"); await at("#/home"); await page.waitForTimeout(1500); await snap("8-dark-home"); await at("#/docs/guide/animations"); await page.waitForSelector(".doc h1"); await snap("8-dark-docs"); await at("#/apps/tea-shop/screens"); await page.waitForSelector("#side");
    // The live chart in the frame
    const app = await page.evaluate(async () => (await fetch("api/apps/tea-shop")).json()); await page.evaluate(async (key) => { for (let i = 0; i < 12; i++) await fetch("v1/tea-shop/events", { method: "POST", headers: { "Weft-Key": key, "Weft-User": "someone" + i, "Content-Type": "application/json" }, body: JSON.stringify({ event: "searched", id: "e" + Date.now() + i, session: "session" + i, screen: "teas", at: Date.now(), platform: "Android", build: 7 }) }); }, app.key);
    await page.click('#side a:text-is("Analytics")'); await frame.locator(".volume").waitFor(); await page.waitForTimeout(1200); await frame.locator(".volume").focus(); await page.keyboard.press("End"); await frame.locator(".volume-tip strong").waitFor(); assert.ok((await frame.locator(".volume svg").boundingBox()).height > 120, "the live chart is squashed"); await snap("8-dark-analytics"); await page.waitForTimeout(2500); assert.ok(await frame.locator(".volume-tip").isVisible(), "a refresh closed the tip"); await page.click("#theme");
    await page.goBack(); await page.waitForTimeout(300); assert.ok(page.url().startsWith(base));
    await page.click("#me"); await page.click("#mine >> text=Sign out"); await page.waitForSelector("text=without an app release");

  }), visitor("person", async ({ page, snap, at, fits, frame }) => {
    // A new person
    await at(""); await page.waitForSelector("text=without an app release");
    const who = `new${Date.now()}${process.pid}@example.com`;
    await page.click("#who >> text=Sign up"); await page.fill("[autocomplete=name]", "Noor"); await page.fill("input[type=email]", "ann@example.com"); await page.fill("input[type=password]", "a long password"); await snap("9-sign-up"); await page.click("main .primary"); await page.waitForSelector("text=already an account");
    await page.fill("input[type=email]", who); await page.click("main .primary");
    // The first steps: a project, a screen, and an app that opens it
    await page.waitForSelector("h1:has-text('Welcome, Noor')"); await page.fill("#project-name", "Noor's bakery"); assert.equal(await page.innerText(".scene .tile >> nth=0"), "NB\nNoor's bakery"); await page.check(".spots [value=Web]"); await page.waitForSelector(".scene .window"); await page.check(".spots [value=Android]"); await page.waitForTimeout(600); await snap("10-welcome-1"); await page.click("main .primary");
    await page.waitForSelector(".offer"); assert.equal(await page.locator(".offer").count(), 15); await page.click(".offer:has-text('Order status')"); await page.waitForFunction(() => document.querySelector(".scene img").src.endsWith("t-order.gif")); await page.waitForTimeout(700); await snap("10-welcome-2"); await page.click("text=Use this screen");
    // The person's own words, which make the top of the screen grow. Going back and loading the page again keep them.
    await page.fill("#own-title", "Your warm bread is nearly there"); await page.fill("#own-about", "We are baking it now, and it is with you before breakfast."); assert.equal(await page.innerText(".scene .head b"), "Your warm bread is nearly there"); await page.waitForTimeout(400); await snap("10-welcome-words");
    await page.goBack(); await page.waitForSelector(".offer"); await page.goBack(); await page.waitForSelector("#project-name"); assert.equal(await page.inputValue("#project-name"), "Noor's bakery"); assert.equal(await page.isChecked(".spots [value=Web]"), true); await page.fill("#project-name", "Noor's breads"); await page.click("main .primary"); await page.waitForSelector(".offer"); await page.click(".progress a[aria-label='Go to Your words']"); assert.equal(await page.inputValue("#own-title"), "Your warm bread is nearly there");
    await page.click("text=Choose another"); await page.waitForSelector(".offer[aria-pressed=true]:has-text('Order status')"); await page.click("text=Use this screen"); assert.equal(await page.inputValue("#own-title"), "Your warm bread is nearly there"); await page.click("text=Save my screen"); await page.waitForSelector(".badge:text-is('Draft')"); await page.click("text=Change my words"); await page.fill("#own-about", "It is with you before breakfast, still warm from the oven."); await page.click("text=Save my screen"); await page.waitForSelector(".badge:text-is('Draft')"); await page.reload();
    await page.waitForSelector("pre:has-text('PortalClient')"); await page.click("text=Release it to everyone"); await page.waitForSelector("text=Waiting for your app"); await page.waitForSelector(".badge:text-is('Released')"); assert.equal(await page.locator(".progress a").count(), 0); await page.click(".tabs >> text=iOS"); await page.waitForSelector("pre:has-text('\"ios\"')"); await snap("10-welcome-3");
    const code = await page.innerText("main pre"), key = /key = "([^"]+)"/.exec(code)[1], id = /app = "([^"]+)"/.exec(code)[1];
    const got = await page.evaluate(async ([id, key]) => { const r = await fetch(`v1/${id}/screens/home`, { headers: { "Weft-Key": key } }); return [r.status, await r.text()]; }, [id, key]); assert.equal(got[0], 200); assert.ok(got[1].includes("Your warm bread is nearly there") && got[1].includes("still warm from the oven") && Number(/"height":(\d+)/.exec(got[1])[1]) > 176);
    await page.waitForSelector("text=Your app is connected"); await page.waitForSelector(".party i"); await page.waitForTimeout(900); await snap("10-welcome-4"); await page.waitForSelector(".party", { state: "detached" }); await page.click("text=Go to my project"); await page.waitForSelector("text=1 step left"); await snap("10-new-project");
    // The steps are over, so going back does not open them again
    await at("#/welcome/words"); await page.waitForSelector("h1:has-text('Your projects')");
    // Every template is a document without errors
    const wrong = await page.evaluate(async (id) => { const t = weftTemplates((tag) => document.createElement(tag)), out = []; for (const one of t.all) { const r = await (await fetch(`apps/${id}/screens/api/screens/${one.id}/check`, { method: "POST", headers: { "Weft-Dashboard": "1" }, body: JSON.stringify({ text: JSON.stringify(t.documentOf(one)) }) })).json(); if (!r.findings || r.findings.length) out.push([one.id, r]); } return out; }, id); assert.deepEqual(wrong, []);
    await at("#/templates"); await page.click(".template:has-text('Feedback') .primary"); await page.click("#dialog-yes"); await page.waitForURL("**/screens/feedback"); await frame.frameLocator("#builder").locator("canvas").first().waitFor({ timeout: 35000 }); await page.waitForTimeout(1500); await snap("10-template-in-builder");
    await page.click("#me"); await page.click("#mine >> text=Sign out"); await page.waitForSelector("text=without an app release");
    // Google, or here the page that stands in for it
    await at("#/sign-up"); await page.click(".google"); await page.waitForSelector("text=This is not Google"); await page.fill("[name=email]", `gul${Date.now()}${process.pid}@example.com`); await page.click("button"); await page.waitForSelector("h1:has-text('Welcome, Gul')");
    await page.click("text=Skip"); await page.waitForSelector("h1:has-text('Your projects')"); await page.click("#me"); await page.keyboard.press("Escape"); await page.waitForSelector("#mine", { state: "hidden" }); await page.click("#me"); await page.click("#mine >> text=Your account"); await page.waitForSelector("main h1:text-is('Profile')"); assert.equal(await page.isVisible("#nudge"), false); await page.click("#side >> text=Password and sign-in"); await page.waitForSelector("text=Choose a password"); await snap("10-google-account"); await page.click("#me"); await page.click("#mine >> text=Sign out"); await page.waitForSelector("text=without an app release");
    await at("#/sign-in"); await page.click(".google"); await page.fill("[name=email]", "ann@example.com"); await page.click("button"); await page.waitForSelector("text=already an account with this address"); await snap("10-google-exists");
    await page.fill("input[type=email]", who); await page.fill("input[type=password]", "a long password"); await page.click("main .primary"); await page.waitForSelector("h1:has-text('Your projects')");
    await at("#/apps/tea-shop"); await page.waitForSelector("text=There is no such app"); // someone else's
    await at("#/sign-in"); await page.waitForSelector("h1:has-text('Your projects')");

    await at("#/account/devices"); await page.click("main button:has-text('Sign out everywhere else')"); await page.waitForSelector("text=has to sign in again"); await page.click("#dialog-no");
    // The account has a menu, and a way back
    await page.click("#side >> text=Profile"); await page.fill("[autocomplete=organization-title]", "Baker"); await page.click("main .primary"); await page.waitForSelector("text=Saved."); assert.equal(await page.locator("#side a[aria-current]").innerText(), "Profile"); assert.equal(await page.locator("#side >> text=Everyone").count(), 0); await snap("14-account"); await page.click("#side .back"); await page.waitForSelector("h1:has-text('Your projects')");
    // The address: one more link, and the page it opens. Then a forgotten password.
    const inbox = async (subject) => { const p = await page.context().newPage(); await p.goto(base + "stand-in/mail"); const link = await p.frameLocator(`iframe[title="${subject}"]`).first().locator("a").first().getAttribute("href"); await p.close(); return link; };
    await page.click("#nudge >> text=Send it again"); await page.waitForSelector("text=spam folder too"); await snap("14-confirm-asked"); await page.goto(await inbox("Confirm your email address")); await page.waitForSelector("h1:text-is('Confirm your address')"); await page.click("main .primary"); await page.waitForSelector("h1:text-is('Your address is confirmed')"); await snap("14-confirmed"); await page.click("main .cta"); await page.waitForSelector("h1:has-text('Your projects')"); assert.equal(await page.isVisible("#nudge"), false);
    await page.click("#me"); await page.click("#mine >> text=Sign out"); await page.waitForSelector("text=without an app release"); await at("#/sign-in"); await page.click("text=Forgot your password?"); await page.waitForSelector("h1:text-is('Forgot your password?')"); await page.fill("input[type=email]", who); await page.click("main .primary"); await page.waitForSelector("h1:text-is('Look in your mailbox')"); await snap("14-forgot");
    await page.waitForTimeout(300); await page.goto(await inbox("Choose a new password")); await page.fill("input[type=password]", "a newer password"); await page.click("main .primary"); await page.waitForSelector("h1:has-text('Your projects')");
    // On a phone
    await page.setViewportSize({ width: 375, height: 780 }); await page.waitForSelector(".project .phone"); await fits("Projects"); await page.click("main .project h2 a"); await page.waitForSelector(".stat"); await fits("Overview"); await snap("11-phone-overview");
    await page.click("#menu"); await page.waitForTimeout(300); await snap("12-phone-menu"); await page.click('#side a:text-is("Team")'); await page.waitForSelector("main h1:text-is('Team')"); await page.waitForSelector("#side", { state: "hidden", timeout: 2000 }); await fits("Team");
    for (const label of ["Screen problems", "API access", "Settings"]) { await page.click("#menu"); await page.waitForTimeout(250); await page.click(`#side a:text-is("${label}")`); await page.waitForSelector(`main h1:text-is("${label}")`); await fits(label); await snap("12-phone-" + label.replaceAll(" ", "-")); }
    await page.click("#find"); await page.fill("#finder-text", "animations"); await page.waitForSelector("#hit-0:has-text('Animations')"); await snap("12-phone-search"); await page.click("#hit-0"); await page.waitForSelector(".doc h1:text-is('Animations')");
    for (const id of ["home", "features", "start", "platforms", "questions", "templates", "components", "docs/guide/animations", "docs/components", "changelog", "welcome", "account", "account/security", "account/devices"]) { await at("#/" + id); await page.waitForSelector("main h1"); await page.waitForTimeout(400); await fits(id); await snap("13-phone-" + id.replaceAll("/", "-")); }
    await at("#/docs"); await page.waitForSelector(".doc h1"); await page.click("#menu"); await page.waitForTimeout(300); await page.click("#side >> text=Animations"); await page.waitForSelector(".doc h1:text-is('Animations')"); await page.waitForSelector("#docs-search", { state: "hidden", timeout: 2000 });
  })]); const failed = all.filter((r) => r.status === "rejected").map((r) => r.reason); if (failed.length) throw failed.length > 1 ? new AggregateError(failed) : failed[0]; console.log("PORTAL PASS");
  } finally { await browser.close(); }
})().catch((e) => { console.error(e); process.exit(1); });
