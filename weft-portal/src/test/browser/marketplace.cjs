// Run against the local portal demo.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");

(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
    const base = "http://localhost:" + (process.env.PORT || 8792) + "/#/";
    await page.goto(base + "sign-in");
    await page.getByLabel("Email").fill("ann@example.com");
    await page.getByLabel("Password").fill("tea and biscuits");
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    await page.locator(".project").first().waitFor();
    await page.goto(base + "templates/kit-fieldwork");
    const dialog = page.locator("#dialog");
    await dialog.getByRole("heading", { name: "Fieldwork · E-commerce" }).waitFor();
    const player = dialog.frameLocator(".kit-player");
    await player.locator("#preview canvas").first().waitFor({ timeout: 60000 });
    await dialog.getByLabel("Screen").selectOption("bag");
    await dialog.getByLabel("Theme").selectOption("dark");
    await player.locator("#source").evaluate(el => new Promise((resolve, reject) => {
      const deadline = Date.now() + 5000;
      function check() {
        if (el.value && JSON.parse(el.value).id === "bag") resolve();
        else if (Date.now() > deadline) reject(new Error("The preview did not switch to the bag"));
        else setTimeout(check, 50);
      }
      check();
    }));
    await dialog.getByRole("button", { name: "Create starter project" }).click();
    await page.waitForURL(/\/apps\/[^/]+\/flows$/);
    await page.locator("#map .node[data-id=order]").waitFor();
    const ids = await page.locator("#map .node:not(.gone)").evaluateAll(nodes => nodes.map(n => n.dataset.id).sort());
    assert.deepEqual(ids, ["bag", "home", "order", "product"]);
    console.log("Marketplace preview, theme selection and starter installation passed");
  } finally {
    await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
