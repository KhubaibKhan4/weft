// Run against a local seeded demo. Does not publish, create drafts or change server settings.
const {chromium} = require("playwright-core");
const assert = require("node:assert/strict");
const port = Number(process.env.WEFT_DEMO_PORT || 8790);
(async () => {
  const browser = await chromium.launch({channel:"chrome",headless:true});
  try {
    const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
    page.setDefaultTimeout(12000);
    const errors = [];
    page.on("pageerror",e => { errors.push(e.message); console.error(e.message); });
    const snap = async name => {
      if (process.env.WEFT_SCREENSHOTS) await page.screenshot({path:process.env.WEFT_SCREENSHOTS+"/"+name+".png"});
    };
    async function check(name,frame=page) {
      const issues = await frame.evaluate(() => {
        const bad = [...document.querySelectorAll("button,select,input,a,aside,dialog[open],#list,#screen,article,.stat")].filter(el => {
          const r = el.getBoundingClientRect();
          return r.width && (r.left < -1 || r.right > innerWidth+1) && !el.closest("#gallery");
        }).map(el => el.id || el.textContent.trim().slice(0,24));
        if (document.documentElement.scrollWidth > innerWidth+1) bad.push("document");
        return bad;
      });
      if (issues.length) errors.push(name+" overflow "+issues.join(", "));
    }
    await page.goto("http://127.0.0.1:"+port+"/weft/");
    await page.waitForSelector("#results b");
    for (const width of [320,390,430,768,1024,1280]) {
      await page.setViewportSize({width,height:width===768 ? 390 : 844});
      for (const name of ["analytics","quality","experiments","config","updates","messages","activity","settings","agenda","library"]) {
        if (width<=1050) await page.tap("#more");
        await page.tap("[data-view="+name+"]");
        await page.waitForTimeout(180);
        await check(width+" "+name);
        if (width===390 && name==="analytics") {
          await page.waitForSelector("#pulse .stat");
          await snap("mobile-overview");
          await page.tap("#filter-toggle");
          await page.selectOption("#platform","Android");
          await page.waitForSelector('#filter-toggle:has-text("1")');
          await page.tap("#clear-segments");
          await page.tap("#filter-toggle");
        }
      }
      if (width<=1050) {
        await page.tap("#more");
        await check("menu");
        if (width===390) await snap("mobile-navigation");
        await page.tap("#close-menu");
        await page.tap('[data-shortcut=analytics]');
        await page.tap('[data-shortcut=library]');
      }
    }
    await page.setViewportSize({width:375,height:812});
    for (const name of ["Import from Figma","+ New screen"]) {
      await page.getByRole("button",{name,exact:true}).tap();
      await check(name);
      await page.keyboard.press("Escape");
    }
    await page.tap("#results a");
    await page.waitForSelector("#builder");
    const frame = await page.locator("#builder").elementHandle().then(el=>el.contentFrame());
    await frame.waitForSelector("#build:enabled");
    await check("builder",frame);
    await frame.tap('[data-jump="#parts"]');
    await frame.fill("#parts input","text");
    await frame.waitForSelector("#parts button:visible");
    await check("parts",frame);
    await snap("mobile-builder");
    await frame.tap('[data-jump="#editor"]');
    await frame.waitForSelector("#source");
    await page.tap("#release-mode");
    await page.waitForSelector("aside");
    await check("release");
    await snap("mobile-release");
    await page.tap("#edit-mode");
    await page.tap("#screen-switch a");
    await page.waitForSelector("#results b");
    assert.deepEqual(errors,[]);
    console.log("Mobile navigation, filters, dialogs, editor and release controls passed");
  } finally {await browser.close();}
})();
