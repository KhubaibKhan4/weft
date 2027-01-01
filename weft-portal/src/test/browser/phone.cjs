"use strict";
// The code that shows a draft on a phone: make it in the dashboard, read it from the picture's link, open it without signing in, change the draft.
// Start the demo first: PHONES=yes PORT=8798 ./gradlew :weft-portal:demo
// Then: PORT=8798 node weft-portal/src/test/browser/phone.cjs
const { chromium } = require("playwright-core"), fs = require("fs"), path = require("path"), os = require("os"), assert = require("assert"), port = Number(process.env.PORT || 8792), base = `http://localhost:${port}/`, out = process.env.WEFT_SHOTS || path.join(os.tmpdir(), "weft-shots"); fs.mkdirSync(out, { recursive: true });
(async () => {
  const b = await chromium.launch({ channel: "chrome", headless: true }), desk = await (await b.newContext({ viewport: { width: 1500, height: 950 } })).newPage(), errs = []; desk.setDefaultTimeout(12000);
  const watch = (p) => { p.on("pageerror", (e) => errs.push(e.message)); p.on("console", (m) => m.type() === "error" && !/404|422/.test(m.text()) && errs.push(m.text())); }; watch(desk);
  await desk.goto(base + "#/sign-in"); await desk.fill("input[type=email]", "ann@example.com"); await desk.fill("input[type=password]", "tea and biscuits"); await desk.keyboard.press("Enter"); await desk.waitForSelector(".project");
  await desk.goto(base + "#/apps/tea-shop/screens/help"); const d = desk.frameLocator("#frame"), f = d.frameLocator("#builder"); await f.locator("#loading").waitFor({ state: "hidden" }); await desk.waitForTimeout(800);
  const type = (text, doc) => f.locator("#source").evaluate((e, [t, whole]) => { e.value = whole ?? JSON.stringify({ schema: 1, id: "help", state: { name: "" }, root: { type: "column", modifier: { padding: 16 }, children: [{ type: "text", props: { text: t, style: "headlineSmall" } }, { type: "textField", props: { label: "Your name", bind: "name" } }, { type: "button", props: { text: "Send" } }] } }, null, 2); e.dispatchEvent(new Event("input", { bubbles: true })); }, [text, doc]);
  await type("First words"); await d.locator("#phone").click(); await d.locator(".scan svg").waitFor(); const link = await d.locator(".scan a").getAttribute("href"); await desk.screenshot({ path: `${out}/phone-1-code.png` }); console.log("ok   the code");
  assert.match(link, /\/preview\/#[\w-]{43}$/); if (process.env.PHONES === "yes") assert.ok(!link.includes("localhost"), link);
  const ctx = await b.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, colorScheme: "dark" }), phone = await ctx.newPage(); phone.setDefaultTimeout(20000); watch(phone);
  const asked = []; phone.on("request", (r) => asked.push(r.url())); let t = Date.now(); await phone.goto(link); await phone.locator("#pill").waitFor(); await phone.waitForTimeout(600); console.log("ok   opens on the phone in", Date.now() - t, "ms"); await phone.screenshot({ path: `${out}/phone-2-open.png` });
  assert.ok(!asked.some((u) => u.includes(link.split("#")[1])), "the secret is in no address"); assert.equal((await ctx.cookies()).length, 0);
  await d.locator(".seen.on").waitFor(); assert.match(await d.locator(".seen").innerText(), /^1 phone shows/); console.log("ok   the desk sees the phone"); await d.locator("#wire-close").click();
  // What the phone draws is a canvas, so its player's text tells what it shows.
  const shown = (words) => phone.frameLocator("iframe").locator("#source").evaluate((e, w) => new Promise((ok, no) => { const end = Date.now() + 9000, look = () => e.value.includes(w) ? ok() : Date.now() > end ? no(new Error("the phone does not show " + w)) : setTimeout(look, 30); look(); }), words);
  await shown("First words"); await phone.touchscreen.tap(190, 130); await phone.keyboard.type("Ann"); await phone.waitForTimeout(400);
  t = Date.now(); await type("Second words"); await shown("Second words"); console.log("ok   a change arrives in", Date.now() - t, "ms"); await phone.waitForTimeout(500); await phone.screenshot({ path: `${out}/phone-3-changed.png` });
  await type("",JSON.stringify({schema:1,id:"help",root:{type:"column",children:[
    {type:"button",props:{text:"Updated button"},animate:{enter:"fade"}},
    {type:"image",props:{url:base.split("#")[0]+"pictures/t-order.webp",alt:"Changed photo"}}
  ]}}));
  await shown("Updated button"); await shown("Changed photo"); await shown("fade"); console.log("ok   button, image and motion received");
  await type("Second words"); await shown("Second words");
  await type("", "{ broken"); await phone.waitForTimeout(3500); await shown("Second words"); console.log("ok   keeps the last one that worked:", await phone.locator("#state").innerText()); await type("Third words"); await shown("Third words");
  await phone.locator("#pill").tap(); await phone.locator("#app").waitFor(); assert.match(await phone.locator("#app").getAttribute("href"), /^weft:\/\/preview\?link=http/); await phone.screenshot({ path: `${out}/phone-4-about.png` }); await phone.locator("#close").tap();
  await desk.waitForTimeout(1200); await d.locator("#phone").click(); await d.locator(".scan >> text=End all links").click(); await phone.locator("text=This link has ended").waitFor(); await phone.screenshot({ path: `${out}/phone-5-ended.png` }); console.log("ok   ends at once");
  await desk.setViewportSize({ width: 390, height: 844 }); await d.locator("#release-mode").click(); await d.locator("#phone").click(); await d.locator(".scan svg").waitFor(); await desk.screenshot({ path: `${out}/phone-6-small.png` });
  assert.deepEqual(errs, []); await b.close(); console.log("PHONE PASS");
})().catch((e) => { console.error(e.message.slice(0, 600)); process.exit(1); });
