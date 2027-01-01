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
    await page.goto(base+"templates");
    await page.locator(".kit-grid article").first().waitFor();
    const catalog = await page.evaluate(()=>weftKits());
    assert.ok(catalog.length>=100);
    assert.equal(new Set(catalog.map(k=>k.name)).size,catalog.length);
    for (const kit of catalog) {
      const ids = new Set(kit.screens.map(s=>s.id));
      assert.equal(ids.size,4);
      for (const s of kit.screens) {
        const next = s.document.root.children.find(n=>n.type==="button");
        assert.ok(ids.has(next.on.click[0].args.route));
      }
    }
    await page.getByLabel("Starter category").selectOption("Learning");
    await page.getByLabel("Search starter kits").fill("Kotlin");
    assert.equal(await page.locator(".kit-grid article").count(),1);
    await page.getByLabel("Search starter kits").fill("");
    await page.getByLabel("Starter category").selectOption("");
    const examples = [...new Set(catalog.slice(6).map(k=>k.category))].map(c=>catalog.find(k=>k.category===c).name);
    for (const name of [...examples,"Fieldwork","Ledger","Saffron","Stride","Circle","Harbour"]) {
      await page.goto(base+"templates");
      await page.getByLabel("Search starter kits").fill(name);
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
    await page.getByText("Add data block",{exact:true}).click();
    await form.locator("select").first().selectOption("list");
    await form.getByLabel("Endpoint").fill("/api/home");
    const draft = page.waitForResponse(r=>r.url().endsWith("/draft") && r.request().method()==="PUT");
    await page.click("#dialog-yes");
    const result = await draft;
    assert.ok(result.ok(),await result.text());
    const doc = JSON.parse(result.request().postDataJSON().text);
    assert.equal(doc.sources.dataBlock1.url,"/api/home");
    assert.equal(doc.root.children[0].children[0].repeat.items,"dataBlock1");
    await page.getByText("Saved dataBlock1 on home").waitFor();
    await page.getByText("Add data block",{exact:true}).click();
    await form.locator("select").first().selectOption("dataBlock1");
    assert.equal(await form.getByLabel("Endpoint").inputValue(),"/api/home");
    await form.getByText("Remove block").click();
    await page.getByText("Removed data block on home").waitFor();
    await page.getByText("Add data block",{exact:true}).click();
    const sent = [];
    await page.context().route("https://sandbox.test/**",async route=>{
      const req = route.request();
      if (req.method()!=="OPTIONS") sent.push([req.method(),req.headers().authorization,req.postData()]);
      await route.fulfill({status:200,contentType:"application/json",headers:{
        "access-control-allow-origin":"*", "access-control-allow-methods":"GET, PUT, POST, PATCH, DELETE",
        "access-control-allow-headers":"authorization,content-type,x-region"
      },body:'{"name":"Mapped result","value":17}'});
    });
    await form.getByLabel("Endpoint").fill("https://sandbox.test/cart");
    await form.getByLabel("Public headers").fill('{"X-Region":"west"}');
    await form.getByText("Test in browser",{exact:true}).click();
    await form.getByLabel("Test authentication").selectOption("bearer");
    await form.getByLabel("Test credential",{exact:true}).fill("test-only");
    for (const method of ["GET","POST","PUT","DELETE","PATCH"]) {
      await form.getByLabel("Method").selectOption(method);
      if (method!=="GET") await form.getByLabel("Request body").fill('{"item":"ink"}');
      await form.getByText("Test request",{exact:true}).click();
      await form.locator(".api-response").filter({hasText:"HTTP 200"}).waitFor();
      assert.deepEqual(sent.at(-1),[method,"Bearer test-only",method==="GET" ? null : '{"item":"ink"}']);
      await form.locator(".binding-preview strong").filter({hasText:"Mapped result"}).waitFor();
    }
    const saveWrite = page.waitForResponse(r=>r.url().endsWith("/draft") && r.request().method()==="PUT");
    await page.click("#dialog-yes");
    const write = await saveWrite;
    assert.ok(write.ok());
    const savedText = write.request().postDataJSON().text;
    assert.ok(!savedText.includes("test-only") && !savedText.includes("Mapped result"));
    const source = JSON.parse(savedText).sources.dataBlock1;
    assert.equal(source.auto,false);
    assert.equal(source.method,"PATCH");
    assert.equal(source.headers["X-Region"],"west");
    assert.equal(source.body.item,"ink");
    await page.getByText("Saved dataBlock1 on home").waitFor();
    await page.getByText("Add or replace a rule").click();
    const selects = form.locator("select");
    await selects.nth(1).selectOption("api");
    await selects.nth(2).selectOption("dataBlock1");
    await form.getByLabel("Boolean field").fill("result.ready");
    const navigation = page.waitForResponse(r=>r.url().endsWith("/draft") && r.request().method()==="PUT");
    await page.click("#dialog-yes");
    const nav = await navigation;
    assert.ok(nav.ok());
    const actions = JSON.parse(nav.request().postDataJSON().text).root.children;
    assert.ok(JSON.stringify(actions).includes('"method":"PATCH"'));
    assert.deepEqual(errors,[]);
    console.log("Flow guard and undo passed");
  } finally {await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
