// Takes the pictures and recordings of the Features page from the demos, in light and dark. Needs ffmpeg, and three fresh local demos:
// PORT=8794 and PORT=8793 for :weft-dashboard:demo (one per look, since they are changed), PORT=8798 for :weft-portal:demo.
const { chromium } = require("playwright-core"), fs = require("node:fs"), path = require("node:path"), os = require("node:os"), { execFileSync } = require("node:child_process");
const OUT = path.resolve(__dirname, "../../main/resources/weft-portal/pictures"), PORTAL = `http://localhost:${process.env.PORT || 8798}/`, only = process.env.ONLY?.split(",");
const frames = fs.mkdtempSync(path.join(os.tmpdir(), "weft-film-"));

(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  const look = async (dark) => {
    const DASH = `http://localhost:${dark ? 8793 : 8794}/`, tail = dark ? "-dark" : "";
    const context = await browser.newContext({ viewport: { width: 1200, height: 750 }, deviceScaleFactor: 2, colorScheme: dark ? "dark" : "light" });
    const small = await browser.newContext({ viewport: { width: 1200, height: 750 }, colorScheme: dark ? "dark" : "light" });
    /** Every picture has the shape 8:5. [clip] is its left top corner and its width. */
    const area = ([x, y, width]) => ({ x, y, width, height: Math.round(width * .625) });
    const still = async (page, name, clip = [0, 0, 1200]) => {
      const png = (await page.screenshot({ clip: area(clip) })).toString("base64"), draw = await context.newPage();
      const url = await draw.evaluate(async (png) => { const i = new Image(); i.src = "data:image/png;base64," + png; await i.decode(); const c = document.createElement("canvas"); c.width = 1400; c.height = 875; const g = c.getContext("2d"); g.imageSmoothingQuality = "high"; g.drawImage(i, 0, 0, 1400, 875); return c.toDataURL("image/webp", .84); }, png);
      fs.writeFileSync(`${OUT}/f-${name}${tail}.webp`, Buffer.from(url.split(",")[1], "base64")); await draw.close();
    };
    /** Records what [play] does. It gets a hand that moves a drawn pointer, since the real one is not in a screenshot. */
    const film = async (page, name, clip, play) => {
      const dir = path.join(frames, name + tail); fs.mkdirSync(dir); let n = 0, at = [clip[0] + clip[2] * .5, clip[1] + clip[2] * .4];
      await page.evaluate(() => { const c = document.createElement("div"); c.id = "film-hand"; c.style.cssText = "position:fixed;z-index:99999;width:24px;height:24px;margin:-12px;border-radius:50%;background:#5b7f9588;border:2px solid #fff;box-shadow:0 1px 5px #0006;pointer-events:none"; document.body.append(c); });
      const shot = async (times = 1) => { for (let i = 0; i < times; i++) await page.screenshot({ clip: area(clip), path: `${dir}/${String(n++).padStart(3, "0")}.png` }); };
      const go = async (x, y, steps = 7) => { const [a, b] = at; for (let i = 1; i <= steps; i++) { const s = i / steps, e = s * s * (3 - 2 * s); at = [a + (x - a) * e, b + (y - b) * e]; await page.mouse.move(...at); await page.evaluate(([x, y]) => { const c = document.getElementById("film-hand"); c.style.left = x + "px"; c.style.top = y + "px"; }, at); await shot(); } };
      const middle = async (e) => { let r = null; for (let i = 0; i < 20 && !r; i++) { r = await e.boundingBox(); if (!r) await page.waitForTimeout(100); } return [r.x + r.width / 2, r.y + r.height / 2]; };
      await go(...at, 1); await play({ page, shot, go, middle, click: async (e) => { await go(...await middle(e)); await page.mouse.down(); await page.mouse.up(); await shot(3); } });
      const filter = "scale=900:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=128:stats_mode=diff[p];[b][p]paletteuse=dither=none:diff_mode=rectangle";
      execFileSync("ffmpeg", ["-y", "-loglevel", "error", "-framerate", "10", "-i", dir + "/%03d.png", "-vf", "tpad=stop_mode=clone:stop_duration=1.5," + filter, "-loop", "0", `${OUT}/f-${name}${tail}.gif`]);
      // The first thing people see, and all that people see who prefer less motion.
      const last = await context.newPage(), png = fs.readFileSync(`${dir}/${String(n - 1).padStart(3, "0")}.png`, "base64"); await last.setViewportSize({ width: 1200, height: 750 }); await last.setContent(`<body style="margin:0"><img style="width:1200px;height:750px" src="data:image/png;base64,${png}">`); await last.waitForTimeout(150); await still(last, name); await last.close();
    };
    const work = {
      dash: async () => { const p = await context.newPage(); for (const [view, name] of [["analytics", "analytics"], ["quality", "crashes"], ["agenda", "planned"]]) { await p.goto(`${DASH}#view/${view}`); await p.waitForTimeout(1600); await still(p, name); } await p.close(); },
      // The two recordings of the README are used as they are. They only need a picture for when they do not play.
      readme: async () => { if (dark) return; for (const name of ["live", "figma"]) { const png = path.join(frames, name + ".png"); execFileSync("ffmpeg", ["-y", "-loglevel", "error", "-ss", "4", "-i", path.resolve(__dirname, `../../../../docs/images/${name}.gif`), "-frames:v", "1", png]); const p = await context.newPage(); const url = await p.evaluate(async (png) => { const i = new Image(); i.src = "data:image/png;base64," + png; await i.decode(); const c = document.createElement("canvas"); c.width = i.width; c.height = i.height; c.getContext("2d").drawImage(i, 0, 0); return c.toDataURL("image/webp", .86); }, fs.readFileSync(png, "base64")); fs.writeFileSync(`${OUT}/f-${name}.webp`, Buffer.from(url.split(",")[1], "base64")); await p.close(); } },
      builder: async () => {
        const p = await small.newPage(); await p.goto(DASH + "#/account"); await p.waitForTimeout(5000); const f = p.frames().find((x) => x !== p.mainFrame());
        await film(p, "builder", [0, 0, 1200], async ({ shot, go, middle, click }) => {
          const drag = async (name, x, y) => { await go(...await middle(f.locator(`button:text-is('${name}')`).first())); await p.mouse.down(); await shot(1); await go(x, y, 10); await p.mouse.up(); await p.waitForTimeout(350); await shot(6); };
          await shot(3); await drag("Image", 690, 260); await drag("Button", 660, 372); await click(f.getByRole("button", { name: "Green", exact: true })); await p.waitForTimeout(500); await shot(6);
        });
        // The draft this made can now be released, and reviewed.
        const q = await context.newPage(); await q.goto(DASH + "#/account"); await q.waitForTimeout(5000); await q.fill("#note", "Lovely. Can the button say what happens next?"); await q.click("#review-acts >> text=Comment"); await q.waitForTimeout(800); await q.locator("#review").evaluate((e) => e.scrollIntoView({ block: "center" })); await q.waitForTimeout(300); await still(q, "reviews", [480, 200, 720]);
        await q.click("text=Release to some people"); await q.waitForTimeout(700); await q.fill("dialog[open] input >> nth=0", "PK, DE"); await still(q, "audiences", [240, 110, 760]); await q.close(); await p.close();
      },
      rollout: async () => {
        const p = await small.newPage(); await p.goto(DASH + "#/home"); await p.waitForTimeout(5000);
        await film(p, "rollouts", [480, 70, 720], async ({ shot, click }) => {
          const box = p.locator("#running input").first(); await box.waitFor(); await shot(4);
          for (const share of ["50", "80"]) { await click(box); await box.fill(share); await shot(3); await click(p.locator("#running button:has-text('Change')")); await p.waitForTimeout(400); const yes = p.locator("#ask-yes"); if (await yes.isVisible()) await click(yes); await p.waitForTimeout(400); await shot(8); }
        }); await p.close();
      },
      languages: async () => { const p = await context.newPage(); await p.goto(DASH + "#/help"); await p.waitForTimeout(4500); await p.click("text=Translate this screen"); await p.click("text=Continue"); await p.waitForTimeout(2500); await p.click("text=Add a language"); await p.waitForTimeout(600); await p.locator("dialog[open] select").first().selectOption({ label: "German" }).catch(() => {}); await still(p, "languages"); await p.click("#wire-go"); await p.waitForTimeout(1500); await still(p, "languages2"); await p.close(); },
      portal: async () => {
        const p = await context.newPage(); await p.goto(PORTAL + "#/sign-in"); await p.fill("input[type=email]", "ann@example.com"); await p.fill("input[type=password]", "tea and biscuits"); await p.click("main .primary"); await p.waitForSelector("h1:has-text('Your projects')");
        const to = async (tab) => { await p.goto(PORTAL + "#/apps/tea-shop/" + tab); await p.waitForSelector("main h1"); await p.waitForTimeout(1600); };
        await to("flows"); await still(p, "flows", [216, 52, 984]); await to("tests"); await still(p, "tests", [216, 52, 984]); await to("team"); await still(p, "roles", [216, 52, 984]);
        await p.locator("h2:text-is('Testers')").evaluate((e) => e.scrollIntoView()); await p.click("text=Add a tester"); await p.waitForTimeout(500); await p.fill("#dialog input >> nth=0", "Ann's phone"); await p.fill("#dialog input >> nth=1", "tester-7"); await still(p, "testers", [270, 150, 700]); await p.click("#dialog-no");
        await to("settings"); await p.locator("label:has-text('Slack')").evaluate((e) => e.scrollIntoView({ block: "center" })); await p.fill("input[placeholder*='hooks.slack.com']", "https://hooks.slack.com/services/your-webhook"); await p.waitForTimeout(300); await still(p, "slack", [240, 180, 760]);
        const cookies = await context.cookies(); await small.addCookies(cookies); const q = await small.newPage(); await q.goto(PORTAL + "#/apps/tea-shop/events"); await q.waitForSelector(".plot"); await q.waitForTimeout(1500); const r = await q.locator(".plot").first().boundingBox();
        await film(q, "events", [216, 52, 984], async ({ shot, go, click }) => { const y = r.y + r.height * .5; await go(r.x + r.width * .2, y); await go(r.x + r.width * .92, y, 22); await shot(3); await click(q.locator(".pick >> text=Line").first()); await q.waitForTimeout(100); await shot(8); await go(r.x + r.width * .5, y, 10); await shot(2); }); await q.close(); await p.close();
      },
    };
    const done = await Promise.allSettled(Object.entries(work).filter(([n]) => !only || only.includes(n)).map(([n, f]) => f().catch((e) => { throw new Error(`${n}${tail}: ${e.message.slice(0, 400)}`); }))); for (const d of done) if (d.reason) { console.log(d.reason.message); process.exitCode = 1; }
  };
  await Promise.all([look(false), look(true)]); await browser.close(); fs.rmSync(frames, { recursive: true });
})();
