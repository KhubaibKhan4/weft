"use strict";
// Dedicated worker with a separate connect policy. No portal cookies or redirects.
self.onmessage = async ({data:{url,method,headers,body}})=>{
  try {
    const endpoint = new URL(url);
    if (endpoint.protocol !== "https:" || endpoint.origin === location.origin) throw Error("Use an external HTTPS test endpoint.");
    const start = performance.now();
    const response = await fetch(endpoint,{method,headers,body,redirect:"error",credentials:"omit",
      referrerPolicy:"no-referrer",cache:"no-store",signal:AbortSignal.timeout(15000)});
    const reader = response.body?.getReader(), decoder = new TextDecoder();
    let text = "", size = 0;
    while (reader) {
      const {value,done} = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > 262144) { await reader.cancel(); throw Error("Response exceeds 256 KiB."); }
      text += decoder.decode(value,{stream:true});
    }
    self.postMessage({status:response.status,ms:Math.round(performance.now()-start),text:text+decoder.decode()});
  } catch (e) {
    self.postMessage({error:e.name==="TypeError" ? "Request failed. Check CORS, network and redirects. Check server state before retrying a write." : e.message});
  }
};
