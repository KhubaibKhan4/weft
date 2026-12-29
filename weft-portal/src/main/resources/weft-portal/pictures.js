"use strict";
// Pictures that fit the light or the dark page. Weft drew the ones of components itself: see ComponentPictures.kt and features.cjs.
const weftPictures = (make, still) => {
  const dark = () => document.documentElement.dataset.look === "dark";
  const address = (img, moves) => `pictures/${img.dataset.picture}${dark() && !img.dataset.plain ? "-dark" : ""}.${moves ? "gif" : "webp"}`;
  function draw(img) {
    const want = address(img, img.dataset.moves === "yes"); if (img.dataset.want === want) return; img.dataset.want = want;
    if (!want.endsWith("gif")) { img.src = want; return; }
    // The still picture stays until the recording is there.
    const film = new Image(); film.onload = () => { if (img.dataset.want === want) img.src = want; }; film.src = want;
  }
  document.addEventListener("weft-look", () => document.querySelectorAll("img[data-picture]").forEach(draw));
  /** [plain] is for a picture that looks the same in the light and in the dark. */
  function image(name, alt, { plain = false, width = 640, height = 400 } = {}) {
    const img = make("img", { alt, loading: "lazy", decoding: "async", width, height }); img.dataset.picture = name; if (plain) img.dataset.plain = "yes"; draw(img); return img;
  }
  const play = (img, on) => { img.dataset.moves = on ? "yes" : "no"; draw(img); };
  /** A recording with a button to stop it. It plays by itself, unless someone prefers less motion. */
  function film(name, alt, options = {}) {
    const img = image(name, alt, options), b = make("button", { type: "button", className: "play" }); let on = !still.matches;
    const set = () => { play(img, on); b.textContent = on ? "Pause" : "Play"; b.setAttribute("aria-label", `${on ? "Pause" : "Play"} the recording`); b.dataset.on = on; }; b.onclick = () => { on = !on; set(); }; set();
    return make("div", { className: "film" }, img, b);
  }
  /** Recordings that belong together: they begin at the same moment, and one button stops them all. */
  function films(images) {
    const b = make("button", { type: "button", className: "play" }); let on = !still.matches, turn = 0;
    async function set() {
      const mine = ++turn; b.textContent = on ? "Pause" : "Play"; b.setAttribute("aria-label", `${on ? "Pause" : "Play"} the recordings`); b.dataset.on = on;
      if (on) await Promise.all(images.map((img) => new Promise((f) => { const film = new Image(); film.onload = film.onerror = f; film.src = address(img, true); }))); if (mine === turn) images.forEach((img) => play(img, on));
    }
    b.onclick = () => { on = !on; set(); }; set(); return b;
  }
  let known = null; const index = () => known ??= fetch("pictures/index.json").then((r) => { if (!r.ok) throw new Error("The pictures could not be loaded."); return r.json(); }).catch((e) => { known = null; throw e; });
  return { image, film, films, play, index, still };
};
