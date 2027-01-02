// Run against the local demo. Subscription lookup does not make a Stripe change.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");

(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  try {
    const page = await browser.newPage({ viewport: { width: 1320, height: 900 } });
    page.setDefaultTimeout(10000);
    const base = "http://localhost:" + (process.env.PORT || 8792) + "/#/";
    await page.goto(base + "sign-in");
    await page.getByLabel("Email").fill("ann@example.com");
    await page.getByLabel("Password").fill("tea and biscuits");
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    await page.locator(".project").first().waitFor();
    await page.goto(base + "account/admin");
    const first = page.locator(".admin-projects .row").first();
    const project = await first.locator("strong").innerText();
    await page.getByRole("searchbox", { name: "Search projects" }).fill(project);
    await first.getByRole("button", { name: "Rename", exact: true }).click();
    const renamed = "Admin smoke " + Date.now();
    await page.getByLabel("Project name").fill(renamed);
    await page.getByRole("button", { name: "Confirm", exact: true }).click();
    await page.locator(".admin-projects").getByText(renamed, { exact: true }).waitFor();
    await page.getByLabel("Account email").fill("ann@example.com");
    await page.getByRole("button", { name: "Look up", exact: true }).click();
    assert.match(await page.locator(".admin-subscription strong").innerText(), /Team/);
    console.log("Admin project rename and subscription lookup passed");
  } finally {
    await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
