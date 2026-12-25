// Use only the local demo. This check reads sample event aggregates and changes browser preferences.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
const port = Number(process.env.WEFT_DEMO_PORT || 8790);

(async () => {
  const browser = await chromium.launch({channel:"chrome", headless:true});
  try {
    const page = await browser.newPage({viewport:{width:1440,height:970}});
    const errors = [];
    page.on("pageerror", e => errors.push(e.message));
    page.setDefaultTimeout(10000);
    const base = "http://127.0.0.1:" + port + "/weft/";
    const view = name => page.click('[data-view="' + name + '"]');
    await page.goto(base);
    await page.waitForSelector('#results b');
    await view("analytics");
    await page.waitForSelector('#pulse .stat');
    const signal = await page.evaluate(async () => new Promise(resolve => {
      const events = new EventSource("api/insights/live");
      const timer = setTimeout(() => { events.close(); resolve("timeout"); }, 6500);
      events.onmessage = e => { clearTimeout(timer); events.close(); resolve(e.data); };
    }));
    assert.equal(signal,"refresh");
    await page.selectOption("#step0","install");
    await page.waitForSelector('#funnel-bars strong:has-text("install")');
    await page.selectOption("#platform","Android");
    await page.waitForFunction(() => document.querySelector('#audience').innerText.includes("Pixel") &&
      !document.querySelector('#audience').innerText.includes("iPhone"));
    await page.click("#pause-stream");
    const time = await page.innerText("#stream-state");
    await page.waitForTimeout(2300);
    assert.equal(await page.innerText("#stream-state"),time);
    await page.click("#pause-stream");
    await page.click("#clear-segments");
    await view("quality");
    await page.locator('#issue-list summary').first().click();
    await page.waitForTimeout(2000);
    assert.ok(await page.locator('#issue-list details[open]').count());
    await view("updates");
    const input = page.getByLabel("Installed build");
    for (const [number,label] of [[107,"Required update"],[110,"Optional update"],[112,"Up to date"]]) {
      await input.fill(String(number));
      await page.locator("#updates").getByText(label,{exact:false}).first().waitFor();
    }
    await page.setViewportSize({width:375,height:812});
    for (const name of ["analytics","quality","updates","config","messages","activity","settings","experiments","library","agenda"]) {
      await page.click("#more");
      await view(name);
      await page.waitForTimeout(240);
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth &&
        document.getElementById("list").scrollWidth <= innerWidth), name + " should fit on mobile");
    }
    assert.deepEqual(errors, []);
    console.log("Live reports, filters, issue details, update policy and mobile layouts passed");
  } finally {
    await browser.close();
  }
})();
