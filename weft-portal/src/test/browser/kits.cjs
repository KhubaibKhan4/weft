// Against a fresh local demo only.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
(async () => {
  const browser = await chromium.launch({channel:"chrome",headless:true});
  try {
    const page = await browser.newPage();
    page.setDefaultTimeout(9000);
    const base = "http://localhost:" + Number(process.env.PORT || 8792) + "/#/";
    const errors = [];
    page.on("pageerror",e => errors.push(e.message));
    await page.goto(base+"sign-in");
    await page.fill("input[type=email]","ann@example.com");
    await page.fill("input[type=password]","tea and biscuits");
    await page.click("main .primary");
    await page.waitForSelector("h1:has-text('Your projects')");
    for (const name of ["Fieldwork","Ledger","Saffron","Stride","Circle","Harbour"]) {
      await page.goto(base+"templates");
      await page.getByText("Explore " + name,{exact:true}).click();
      const response = page.waitForResponse(r => r.url().endsWith("/screens/api/import"));
      await page.click("#dialog-yes");
      const imported = await (await response).json();
      assert.equal(imported.screens?.length,4,JSON.stringify(imported));
      for (const item of imported.screens) {
        assert.ok(item.saved);
        assert.deepEqual(item.notes,[]);
      }
      await page.waitForURL("**/flows");
      await page.locator("#map .node").first().waitFor();
      assert.equal(await page.locator("#map .node").count(),4);
      console.log(name,"· 4 drafts");
    }
    await page.getByText("Add or replace a rule").click();
    page.on("dialog",d => d.accept());
    const form = page.locator("#dialog-body");
    await form.locator("select").nth(1).selectOption("auth");
    await form.locator("select").last().selectOption("booking");
    const saved = page.waitForResponse(r => r.url().endsWith("/draft") && r.request().method()==="PUT");
    await page.click("#dialog-yes");
    assert.ok((await saved).ok());
    await page.getByText("Navigation updated on home").first().waitFor();
    await page.getByText("Undo",{exact:true}).click();
    await page.locator(".said").waitFor({state:"detached"});
    assert.deepEqual(errors,[]);
    console.log("Flow guard and undo passed");
  } finally {await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
