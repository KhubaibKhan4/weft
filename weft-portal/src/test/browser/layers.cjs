"use strict";
// The builder's Layers list, recently used parts, and copying between screens and projects. On a computer and on a phone.
// Start the demo first: PORT=8798 ./gradlew :weft-portal:demo
// Then: PORT=8798 node weft-portal/src/test/browser/layers.cjs
const { chromium } = require("playwright-core"), fs = require("fs"), path = require("path"), os = require("os"), assert = require("assert"), base = `http://localhost:${process.env.PORT || 8792}/`, out = process.env.WEFT_SHOTS || path.join(os.tmpdir(), "weft-shots"); fs.mkdirSync(out, { recursive: true });
async function visit(b, scheme, width, height) {
  const n = `layers-${scheme}`, phone = width < 641, p = await (await b.newContext({ viewport: { width, height }, colorScheme: scheme })).newPage(), errs = []; p.setDefaultTimeout(9000); p.on("pageerror", (e) => errs.push(e.message)); p.on("console", (m) => m.type() === "error" && errs.push(m.text()));
  let bad = 0; const shot = (x) => p.screenshot({ path: `${out}/${n}-${x}.png` }), step = async (t, f) => { try { await f(); console.log("ok  ", n, t); } catch (e) { bad++; console.log("FAIL", n, t, e.message.slice(0, 420)); await shot("fail-" + t.replace(/\W+/g, "-")); } };
  await p.goto(base + "#/sign-in"); await p.fill("input[type=email]", "ann@example.com"); await p.fill("input[type=password]", "tea and biscuits"); await p.keyboard.press("Enter"); await p.waitForSelector(".project");
  const f = p.frameLocator("#frame").frameLocator("#builder"), doc = async () => JSON.parse(await f.locator("#source").inputValue()), row = (place) => f.locator(`#layers li[data-place="${place}"]`), kids = async () => (await doc()).root.children, wait = () => p.waitForTimeout(450);
  /** Makes a project with one plain screen, and opens it in the builder. */
  const project = async (name) => {
    const id = await p.evaluate(async (name) => { const post = async (url, body, header) => { const r = await fetch(url, { method: "POST", headers: { [header]: "1", "Content-Type": "application/json" }, body: JSON.stringify(body) }); if (!r.ok) throw new Error(url + " " + r.status + " " + await r.text()); return r.json(); }; return (await post("api/apps", { name, platforms: ["android"] }, "Weft-Portal")).id; }, name);
    await p.goto(base + `#/apps/${id}/screens`); const d = p.frameLocator("#frame"); await d.getByRole("button", { name: /New screen/ }).first().click(); await d.locator('#wire .starts button[value="start:welcome"]').click(); await d.locator("#wire-go").click();
    await f.locator("#loading").waitFor({ state: "hidden", timeout: 40000 }); await f.locator("#part-tabs").waitFor({ timeout: 40000 }); await p.waitForTimeout(700);
    const text = JSON.stringify({ schema: 1, id: (await doc()).id, state: { cups: 2 }, root: { type: "column", children: [{ type: "text", props: { text: "First" } }, { type: "card", children: [{ type: "text", props: { text: "You have {{cups}} cups" } }, { type: "button", props: { text: "Pour" } }] }, { type: "text", props: { text: "Last" } }] } }, null, 2);
    await f.locator("#source").evaluate((e, t) => { e.value = t; e.dispatchEvent(new Event("input", { bubbles: true })); }, name.endsWith("B") ? text.replace('"cups": 2', '"mugs": 2').replace("{{cups}}", "{{mugs}}") : text); await wait();
  };
  await step("make a project", () => project(n + " A"));
  await step("the list shows every part", async () => { await f.locator("#part-tabs >> text=Layers").click(); await row("root/1/1").waitFor(); assert.equal(await f.locator("#layers li").count(), 6); assert.match(await row("root/0").innerText(), /First/); await shot("1-list"); });
  await step("choosing a row selects the part", async () => { await row("root/1").click(); await f.locator("#form .path button[aria-current=true]:has-text('card')").waitFor(); assert.equal(await row("root/1").getAttribute("aria-selected"), "true"); });
  await step("folding hides what is inside", async () => { await row("root/1").locator(".fold").click(); assert.equal(await f.locator("#layers li").count(), 4); await row("root/1").locator(".fold").click(); assert.equal(await f.locator("#layers li").count(), 6); });
  await step("rename", async () => { await row("root/1").dblclick({ position: { x: 90, y: 15 } }); await row("root/1").locator("input").fill("Cup card"); await p.keyboard.press("Enter"); await wait(); assert.equal((await kids())[1].editor.name, "Cup card"); assert.match(await row("root/1").innerText(), /Cup card/); });
  await step("hide and show", async () => { await row("root/0").click(); await f.getByRole("button", { name: "Hide First" }).click(); await wait(); assert.equal((await kids())[0].if, "false"); await shot("2-hidden"); await f.locator("#form >> text=This part is hidden").waitFor(); await f.getByRole("button", { name: "Show First" }).click(); await wait(); assert.equal((await kids())[0].if, undefined); });
  await step("a locked part stays where it is", async () => {
    await row("root/1").click(); await f.getByRole("button", { name: "Lock Cup card" }).click(); await wait(); assert.equal((await kids())[1].editor.locked, true); assert.ok(await f.locator("#form .tools >> text=Delete").isDisabled()); await row("root/1").focus(); await p.keyboard.press("Delete"); await wait(); assert.equal((await kids()).length, 3);
    await shot("3-locked"); await f.locator("#form >> text=Unlock").click(); await wait(); assert.equal((await kids())[1].editor.locked, undefined);
  });
  if (!phone) {
    const drag = async (from, to, at) => { const a = await row(from).boundingBox(), c = await row(to).boundingBox(); await p.mouse.move(a.x + 80, a.y + a.height / 2); await p.mouse.down(); await p.mouse.move(a.x + 90, a.y + a.height / 2 + 9, { steps: 3 }); await p.mouse.move(c.x + 80, c.y + c.height * at, { steps: 6 }); await shot("4-drag"); await p.mouse.up(); await wait(); };
    await step("drag below another", async () => { await drag("root/0", "root/2", .85); assert.equal((await kids()).at(-1).props.text, "First"); });
    await step("drag into a layout", async () => { await drag("root/2", "root/0", .5); assert.equal((await kids())[0].children.at(-1).props.text, "First"); await f.locator("#undo").click(); await f.locator("#undo").click(); await wait(); assert.equal((await kids())[0].props.text, "First"); });
    await step("keys move through the list", async () => { await row("root/0").click(); await row("root/0").focus(); await p.keyboard.press("ArrowDown"); await p.keyboard.press("ArrowRight"); await wait(); assert.equal(await row("root/1/0").getAttribute("aria-selected"), "true"); });
  }
  await step("find a layer", async () => { await f.locator("#layers input[type=search]").fill("pour"); assert.equal(await f.locator("#layers li").count(), 1); await f.locator("#layers input[type=search]").fill(""); assert.equal(await f.locator("#layers li").count(), 6); });
  await step("copy and paste on the same screen", async () => { await row("root/1").click(); await row("root/1").focus(); if (phone) { await f.locator("#form .tools >> text=Copy").click(); await f.locator("#form .tools >> text=Paste").click(); } else { await p.keyboard.press("Meta+c"); await p.keyboard.press("Meta+v"); } await wait(); assert.ok(JSON.stringify((await kids())).split("Pour").length === 3, "pasted once"); });
  await step("paste into another project, with its state", async () => {
    await project(n + " B"); assert.equal(await f.locator("#part-tabs >> text=Layers").count(), 1); await f.locator("#part-tabs >> text=Layers").click(); await row("root/0").click(); await f.locator("#form .tools >> text=Paste").click(); await wait();
    const x = await doc(); assert.deepEqual(x.state, { mugs: 2, cups: 2 }); assert.equal(x.root.children[1].editor.name, "Cup card"); assert.match(x.root.children[1].children[0].props.text, /cups/); assert.match(await f.locator("body").innerText(), /No problems/); await shot("5-pasted");
  });
  await step("recent parts come first", async () => { await f.locator("#part-tabs >> text=Add").click(); await f.locator("#part-list [data-part=button]").click(); await f.locator("#recent [data-recent=button]").waitFor(); await wait(); await shot("6-recent"); const before = JSON.stringify(await doc()).split('"button"').length; await f.locator("#recent [data-recent=button]").click(); await wait(); assert.equal(JSON.stringify(await doc()).split('"button"').length, before + 1); });
  assert.deepEqual(errs, []); assert.equal(bad, 0, n + " has failures");
}
(async () => { const b = await chromium.launch({ channel: "chrome", headless: true }); await Promise.all([visit(b, "light", 1500, 950), visit(b, "dark", 390, 800)]); await b.close(); console.log("LAYERS PASS"); })().catch((e) => { console.error(e.message.slice(0, 500)); process.exit(1); });
