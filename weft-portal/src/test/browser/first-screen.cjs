"use strict";
// Every template, both ways someone can begin with it: the first steps after signing up, and New project.
// Start the demo first: PORT=8798 ./gradlew :weft-portal:demo
// Then: PORT=8798 node weft-portal/src/test/browser/first-screen.cjs
const { chromium } = require("playwright-core"), fs = require("fs"), path = require("path"), os = require("os"), assert = require("assert"), base = `http://localhost:${process.env.PORT || 8792}/`, out = process.env.WEFT_SHOTS || path.join(os.tmpdir(), "weft-shots"); fs.mkdirSync(out, { recursive: true });
const ALL = ["welcome", "offer", "sign-in", "plans", "order", "activity", "settings", "help", "feedback", "splash", "short-videos", "social-feed", "photo-profile", "chats", "conversation"], OWN = ["Our own words", "And a second line"];
async function visit(b, n, scheme, width, height, ids, projects) {
  const p = await (await b.newContext({ viewport: { width, height }, colorScheme: scheme })).newPage(), errs = []; p.setDefaultTimeout(15000); p.on("pageerror", (e) => errs.push(e.message)); p.on("console", (m) => m.type() === "error" && errs.push(m.text()));
  let bad = 0; const shot = (x) => p.screenshot({ path: `${out}/first-${n}-${x}.png` }), step = async (t, f) => { try { await f(); console.log("ok  ", n, t); } catch (e) { bad++; console.log("FAIL", n, t, e.message.slice(0, 400)); await shot("fail-" + t.replace(/\W+/g, "-")); } };
  const draft = (app, screen) => p.evaluate(async ([a, s]) => (await (await fetch(`apps/${a}/screens/api/screens/${s}`, { headers: { "Weft-Dashboard": "1" } })).json()).draft?.text ?? "", [app, screen]);
  await p.goto(base + "#/sign-up"); await p.waitForSelector("input[type=email]"); const name = p.locator("input[type=text], input:not([type])").first(); if (await name.count()) await name.fill("Test Person"); await p.fill("input[type=email]", `${n}-${Date.now()}@example.com`); await p.fill("input[type=password]", "only for this test run"); await p.keyboard.press("Enter");
  await p.fill("#project-name", "Trial " + n); await p.click(".welcome button.primary");
  for (const id of ids) await step("first steps: " + id, async () => {
    await p.goto(base + "#/welcome/screen"); await p.waitForSelector(".offers"); const card = p.locator(".offer").nth(ALL.indexOf(id)); await card.click(); if (id === ids[0]) { await p.waitForTimeout(900); await shot("choose"); }
    assert.ok(await card.locator("img").evaluate((i) => i.naturalWidth > 0 && Math.abs(i.clientWidth / i.clientHeight - 320 / 560) < .02 && i.parentNode.clientHeight === i.clientHeight), "the small picture is cut off");
    await p.click("text=Use this screen"); await p.waitForSelector("#own-title"); await p.fill("#own-title", OWN[0]); await p.fill("#own-about", OWN[1]);
    if (await p.locator(".glass iframe").count()) { await p.waitForSelector(".glass iframe.ready"); await p.waitForFunction((own) => own.every((w) => document.querySelector(".glass iframe").contentDocument.querySelector("#source").value.includes(w)), OWN); await p.waitForTimeout(700); await shot("words-" + id); }
    else assert.equal(await p.innerText(".scene .head b"), OWN[0]);
    await p.click("text=Save my screen"); await p.waitForSelector(".badge:text-is('Draft')"); const made = await p.evaluate(() => JSON.parse(sessionStorage.getItem("weft.begun"))), text = await draft(made.id, made.screen); for (const w of OWN) assert.ok(text.includes(w), `“${w}” is not in the draft`); if (id === ids.at(-1)) { await p.waitForTimeout(1500); await shot("app"); }
  });
  for (const id of projects) await step("new project: " + id, async () => {
    await p.goto(base + "#/"); await p.locator("main button:has-text('New project')").first().click(); await p.fill("#dialog input:not([type=radio]):not([type=checkbox])", "Shop " + id); const pick = p.locator(`#dialog .first:has([value="${id}"])`); await pick.scrollIntoViewIfNeeded(); await pick.click(); assert.ok(await pick.locator("img").evaluate((i) => i.naturalWidth > 0)); if (id === projects[0]) await shot("new-project");
    await p.locator("#dialog .primary, #dialog button[type=submit]").first().click(); await p.waitForURL(new RegExp(`/screens/${id}$`)); const app = p.url().match(/apps\/([^/]+)/)[1]; assert.ok((await draft(app, id)).includes(`"${id}"`)); await p.frameLocator("#frame").frameLocator("#builder").locator("#loading").waitFor({ state: "hidden", timeout: 30000 });
  });
  assert.deepEqual(errs, []); assert.equal(bad, 0, n + " has failures");
}
(async () => {
  const b = await chromium.launch({ channel: "chrome", headless: true }), part = (i) => ALL.filter((_, k) => k % 3 === i);
  await Promise.all([visit(b, "light", "light", 1440, 900, part(0), part(1)), visit(b, "dark", "dark", 1280, 860, part(1), part(2)), visit(b, "phone", "light", 390, 800, part(2), part(0))]); await b.close(); console.log("FIRST SCREEN PASS");
})().catch((e) => { console.error(e.message); process.exit(1); });
