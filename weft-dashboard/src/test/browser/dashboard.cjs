const { chromium } = require('playwright-core');
const assert=require('node:assert/strict'), fs=require('node:fs/promises');
(async()=>{
const browser=await chromium.launch({channel:'chrome',headless:true});
try {
  const p=await browser.newPage({viewport:{width:1360,height:900},permissions:['clipboard-read','clipboard-write']});
  p.setDefaultTimeout(8000);
  const errors=[];
  p.on('pageerror',e=>errors.push(e.message));
  const download=async selector=>{
    const [item]=await Promise.all([p.waitForEvent('download'),p.click(selector)]);
    return fs.readFile(await item.path(),'utf8');
};
  await p.goto('http://127.0.0.1:'+Number(process.env.WEFT_DEMO_PORT||8790)+'/weft/');
  await p.waitForSelector('#results b');
  await p.click('button[title="Star home"]');
  await p.click('[data-collection=favorites]');
  assert.equal(await p.locator('#results b').allTextContents().then(a=>a.join()),'home');
  assert.equal((await download('#export-list')).split('\r\n').length,2);
  await p.click('#layout');
  await p.selectOption('#theme','dark');
  await p.reload();
  await p.waitForSelector('#results.grid b');
  assert.equal(await p.inputValue('#theme'),'dark');
  assert.equal(await p.locator('[title="Unstar home"]').count(),1);
  await p.click('[data-collection=mine]');
  for (const draft of await p.locator('#results .soft').allTextContents()) assert.match(draft, /Draft by you/);
  await p.click('[data-view=agenda]');
  await p.waitForSelector('#agenda .release');
  // Use the in-memory demo only. A comment belongs to a draft, so start one.
  await p.click('#agenda a[href="#/home"]');
  await p.waitForSelector('#compare');
  await p.evaluate(async()=>{
    const headers={'Weft-Dashboard':'1'}, at='api/screens/home';
    const {text,draft}=await (await fetch(at,{headers})).json();
    if(!draft) await fetch(at+'/draft',{method:'PUT',headers,body:JSON.stringify({text,version:0})});
  });
  await p.reload();
  await p.fill('#note','Check headline');
  await p.click('#review-acts button:has-text("Comment")');
  await p.waitForSelector('#notes:has-text("Check headline")');
  await p.click('.home');
  await p.click('[data-view=activity]');
  await p.selectOption('#event-kind','notes');
  await p.fill('#event-filter','headline');
  await p.waitForSelector('#feed .event');
  assert.ok((await download('#event-export')).includes('Check headline'));
  await p.keyboard.press('Control+k');
  await p.fill('#jump','open / home');
  await p.keyboard.press('Enter');
  await p.waitForSelector('#compare');
  assert.equal(JSON.parse(await download('#download')).id,'home');
  await p.click('#share-link');
  assert.equal(await p.evaluate(()=>navigator.clipboard.readText()),p.url());
  await p.click('#compare');
  await Promise.all([0, 1].map(i => p.frameLocator('#pair iframe').nth(i)
    .locator('#preview canvas').first().waitFor({timeout: 35000})));
  await p.click('#diff');
  await p.waitForSelector('.delta');
  assert.ok((await p.innerText('#deltas')).includes('skip the line'));
  await p.selectOption('#after','0');
  await p.waitForSelector('#deltas:has-text("No differences")');
  await p.click('#close-phones');
  await p.click('.home');
  await p.click('[data-collection=recent]');
  await p.waitForSelector('#results b');
  assert.equal(await p.locator('#results b').first().textContent(),'home');
  await p.click('[data-view=library]');
  await p.keyboard.press('/');
  assert.equal(await p.evaluate(()=>document.activeElement.id),'query');
  await p.setViewportSize({width:375,height:812});
  assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
  await p.goto('http://127.0.0.1:'+Number(process.env.WEFT_DEMO_PORT||8790)+'/look/');
  await p.waitForSelector('#results b');
  assert.equal(await p.locator('#creation button').count(),0);
  assert.deepEqual(errors,[]);
  console.log('FEATURES PASS');
}finally{await browser.close()}
})()
