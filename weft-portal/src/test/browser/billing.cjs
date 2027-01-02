// Local demo only. Never contact the payment provider.
const {chromium} = require("playwright-core");
const assert = require("node:assert/strict");
(async()=>{
 const browser=await chromium.launch({channel:"chrome",headless:true});
 try {
  const base="http://localhost:"+Number(process.env.PORT||8792)+"/#/";
  for (const [email,plan] of [["ed","Free"],["ann","Team"]]) {
   const page=await browser.newPage({viewport:{width:1330,height:900}});
   const errors=[];
   page.on("pageerror",e=>errors.push(e.message));
   page.setDefaultTimeout(6000);
   await page.goto(base+"pricing");
   await page.locator(".plans-grid").waitFor();
   assert.deepEqual(await page.locator(".plan-price strong").allTextContents(),["$0","$19","$100"]);
   assert.equal(await page.locator(".plan-benefits li").count(),9);
   assert.deepEqual(await page.getByRole("row",{name:/Open projects you own/}).locator("td").allTextContents(),["1","10","50"]);
   await page.getByText("What happens if I downgrade?",{exact:true}).click();
   assert.equal(await page.locator(".plan-faq details[open]").count(),1);
   for (const width of [1330,1000,910,390]) {
    await page.setViewportSize({width,height:860});
    await page.waitForTimeout(480);
    if(process.env.WEFT_SHOTS && email==="ed")await page.screenshot({path:process.env.WEFT_SHOTS+"/pricing"+width+".png"});
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth && document.querySelector("main").scrollWidth<=document.querySelector("main").clientWidth),"layout "+width);
   }
   await page.goto(base+"sign-in");
   await page.fill("input[type=email]",email+"@example.com");
   await page.fill("input[type=password]","tea and biscuits");
   await page.click("main .primary");
   await page.waitForSelector("#me");
   await page.locator(".hello a[href='#/account/billing']").waitFor();
   assert.ok((await page.locator(".hello a[href='#/account/billing']").innerText()).startsWith(plan));
   await page.click("#me");
   await page.locator('#mine a[href="#/account/billing"]').first().click();
   await page.locator(".selected-tier").waitFor();
   assert.equal(await page.locator(".plan-card:has(.selected-tier) h2").textContent(),plan);
   assert.equal(await page.locator(".plan-label").first().textContent(),plan+" plan");
   if (plan==="Free") {
     await page.route("**/api/billing?refresh=1",async route=>{
       const response=await route.fetch();
       await route.fulfill({response,json:{...await response.json(),enabled:true}});
     });
     await page.route("**/api/billing/checkout",route=>{
       assert.deepEqual(route.request().postDataJSON(),{plan:"Pro"});
       return route.fulfill({json:{url:"https://checkout.stripe.com/test-local"}});
     });
     await page.route("https://checkout.stripe.com/**",route=>route.fulfill({body:"Test checkout"}));
     await page.getByText("Refresh status").click();
     await page.getByText("Choose Pro").click();
     await page.waitForURL("https://checkout.stripe.com/test-local");
   }
   assert.deepEqual(errors,[]);
   await page.close();
   console.log(plan,"passed");
  }
 } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
