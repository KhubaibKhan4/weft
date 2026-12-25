// Changes issue metadata. Use an isolated local demo with simulated traffic.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
const port = Number(process.env.WEFT_DEMO_PORT || 8793);

(async () => {
  const browser = await chromium.launch({channel:"chrome",headless:true});
  try {
    const page = await browser.newPage();
    page.setDefaultTimeout(8000);
    await page.goto("http://127.0.0.1:" + port + "/weft/");
    await page.click('[data-view="quality"]');
    await page.waitForSelector("#build-delta .stat");
    await page.click("#pause-stream");
    assert.equal(await page.locator("#build-delta .stat").count(),6);
    const baseline = await page.inputValue("#base-build");
    const candidate = await page.inputValue("#next-build");
    await page.selectOption("#next-build",baseline);
    assert.match(await page.innerText("#build-delta"),/different builds/);
    await page.selectOption("#next-build",candidate);
    await page.fill("#issue-search","P2");
    const issue = page.locator("#issue-list .incident").filter({hasText:"Assign to me"}).first();
    const key = await issue.locator("details").getAttribute("data-key");
    await page.fill("#issue-search",key);
    const item = page.locator("#issue-list .incident").first();
    const click = name => item.getByRole("button",{name,exact:true}).click();
    await click("Assign to me");
    await item.getByText("Unassign",{exact:true}).waitFor();
    await click("Set P1");
    await item.getByText("P1",{exact:true}).waitFor();
    await click("Set P2");
    await item.getByText("P2",{exact:true}).waitFor();
    await click("Unassign");
    await item.getByText("Assign to me",{exact:true}).waitFor();
    assert.equal(await page.inputValue("#next-build"),candidate);
    console.log("Build comparison, assignment and priority passed");
  } finally { await browser.close(); }
})();
