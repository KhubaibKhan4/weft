"use strict";
/** One draft on a phone. What comes after the # is the secret, which browsers never send along with the address. */
(() => {
  const $ = (id) => document.getElementById(id), secret = location.hash.slice(1), night = matchMedia("(prefers-color-scheme: dark)"), phone = Array.from(crypto.getRandomValues(new Uint8Array(9)), (b) => b.toString(16).padStart(2, "0")).join("");
  let frame = null, ready = false, text = null, shown = null, mark = "", over = false;
  addEventListener("hashchange", () => location.reload());
  const send = (message) => frame.contentWindow.postMessage(message, location.origin), open = () => { send({ weft: "open", text, edit: false, pictures: true, dark: night.matches }); shown = text; };
  function end(title, say) { over = true; frame?.remove(); $("pill").hidden = true; if ($("about").open) $("about").close(); $("wait").hidden = false; $("wait").className = "ended"; $("title").textContent = title; $("say").textContent = say; }
  function state(word, off) { $("state").textContent = word; $("pill").classList.toggle("off", !!off); }
  function show() {
    if (!frame) { frame = document.createElement("iframe"); frame.title = "Your screen"; frame.src = "player/index.html?embed=1&compare=1&bare=1"; document.body.prepend(frame); setTimeout(() => { if (!ready && !over) { $("title").textContent = "This takes longer than usual"; $("say").textContent = "It may still open. If it does not, update your phone and its browser. An iPhone needs iOS 18.2 or later."; } }, 30_000); return; }
    if (!ready || text === shown) return;
    if (shown === null) open(); else { send({ weft: "replace", text }); shown = text; $("pill").classList.remove("fresh"); void $("pill").offsetWidth; $("pill").classList.add("fresh"); }
  }
  addEventListener("message", (e) => { if (e.origin !== location.origin || e.source !== frame?.contentWindow || e.data?.weft !== "ready") return; ready = true; show(); frame.classList.add("on"); $("wait").hidden = true; $("pill").hidden = false; });
  night.addEventListener("change", () => { if (ready) send({ weft: "dark", on: night.matches }); });
  const pause = (ms) => new Promise((done) => setTimeout(done, ms));
  async function follow() {
    let wait = 1000;
    while (!over) {
      try {
        const r = await fetch("api/draft?after=" + mark, { headers: { "Weft-Preview": secret, "Weft-Phone": phone }, cache: "no-store", signal: AbortSignal.timeout?.(35_000) });
        if (r.status === 404) return end("This link has ended", "Make a new code in the portal and scan it again.");
        if (r.status === 429) return end("Too many phones use this link", "Close it on another phone, or make a new code.");
        if (!r.ok) throw new Error(r.status);
        wait = 1000; state("Live");
        if (r.status === 200) {
          const d = await r.json(); mark = d.mark; document.title = d.screen + " – Weft preview"; $("about-title").textContent = d.screen; $("about-project").textContent = d.project; $("about-until").textContent = "This link works until " + new Date(d.until).toLocaleString([], { weekday: "long", hour: "2-digit", minute: "2-digit" }) + ".";
          if (d.text !== undefined) { text = d.text; show(); } else { state("Waiting for a fix", true); if (text === null) { $("title").textContent = "The draft has a mistake"; $("say").textContent = "It shows here as soon as it is fixed in the builder."; } }
        }
      } catch { state("Reconnecting…", true); if (!ready && text === null) $("say").textContent = "The portal does not answer. Is this phone in the same network?"; await pause(wait); wait = Math.min(wait * 2, 8000); }
    }
  }
  $("pill").onclick = () => $("about").showModal(); $("close").onclick = () => $("about").close(); $("again").onclick = () => { open(); $("about").close(); };
  $("app").href = "weft://preview?link=" + encodeURIComponent(location.href);
  if (/^[\w-]{20,100}$/.test(secret)) follow(); else end("This link is not complete", "Scan the code in the portal again.");
})();
