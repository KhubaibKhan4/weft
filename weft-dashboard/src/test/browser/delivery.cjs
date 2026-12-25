// This test restores a sample release. Use an isolated, fresh WEFT_DEMO_TRAFFIC=off instance.
const assert = require("node:assert/strict");
const base = "http://127.0.0.1:"+Number(process.env.WEFT_DEMO_PORT || 8794);
const headers = {"Weft-Demo-Audience":"qa-device","Weft-Dashboard":"1"};
async function request(path,options={}) {
  const response = await fetch(base+path,{headers,signal:AbortSignal.timeout(9000),...options});
  assert.ok(response.ok,path+" "+response.status);
  return response;
}
async function json(path) { return (await request(path)).json(); }
async function screen(id) {
  const signed = await json("/app/ui/"+id);
  assert.equal(signed.keyId,"demo");
  assert.ok(signed.signature);
  return JSON.parse(signed.payload);
}
(async () => {
  const w = (await json("/weft/api/workspace")).workspace;
  assert.ok(w.demo && !w.simulated && w.name==="Development");
  const report = async () => (await json("/weft/api/screens/offer")).rollout.test;
  const before = await report();
  assert.equal(before.people+before.oldPeople,0);
  const offer = await screen("offer");
  assert.deepEqual(await screen("offer").then(x=>x.revision),offer.revision);
  for(let i=0;i<2;i++) await request("/app/goal/ordered",{method:"POST"});
  const after = await report();
  assert.equal(after.people+after.oldPeople,1);
  assert.equal(after.reached+after.oldReached,1);
  console.log("Stable assignment and duplicate goal suppression passed");
  const old = await json("/weft/api/screens/account");
  const previous = old.history.find(item => item.action==="publish" && item.revision!==old.published);
  assert.ok(previous);
  const stream = await request("/app/live/account?revision="+old.published);
  await request("/weft/api/screens/account/restore",{method:"POST",body:JSON.stringify({revision:previous.revision,version:old.version})});
  const updated = await screen("account");
  assert.ok(updated.revision>old.published);
  assert.equal(updated.root.props.text,"Your profile");
  const reader = stream.body.getReader(), decoder = new TextDecoder();
  let text="";
  try {
    while(!text.match(/^data:.*\r?\n/m)) {
      const {done,value} = await reader.read();
      assert.ok(!done);
      text+=decoder.decode(value,{stream:true});
    }
    const envelope = JSON.parse(text.match(/^data:(.*)\r?\n/m)[1]);
    assert.ok(envelope.signature);
    assert.ok(envelope.payload.includes(String(updated.revision)));
    console.log("Restored publication received over the live signed patch stream");
  } finally {await reader.cancel();}
})();
