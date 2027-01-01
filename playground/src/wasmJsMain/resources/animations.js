"use strict";
// Animations to choose from in the builder, drawn for Weft. Each is written once, as layers, and becomes both a small moving picture for
// the list and the Lottie file that goes into the screen. The middle is 0, 0 and the picture is 200 wide and high.
const weftAnimations = (() => {
  const GREEN = "#2A9D74", RED = "#E5484D", AMBER = "#F5A524", BLUE = "#3B82F6", PURPLE = "#8B5CF6", PINK = "#EC4899", GREY = "#94A3B8", DARK = "#334155", WHITE = "#FFFFFF", PALE = "#DCE5EF", FPS = 30;
  const el = (w, h = w) => ({ el: [w, h] }), box = (w, h, r = 0) => ({ box: [w, h, r] }), path = (d) => ({ d });
  /** A layer: a [shape], what it is painted with, where it is, and how it moves. Times are frames. `off` moves the shape away from the point it turns around. */
  const fill = (shape, color, more = {}) => ({ shape, fill: color, ...more }), line = (shape, color, width, more = {}) => ({ shape, line: color, width, ...more });
  const beat = (...v) => v.map(([t, s]) => [t, Array.isArray(s) ? s : [s, s]]), spin = (n, by = 360) => ({ r: [[0, 0], [n, by]], even: true });
  const HEART = "M0 62 C-20 44 -64 16 -64 -16 C-64 -40 -46 -54 -28 -54 C-14 -54 -5 -46 0 -36 C5 -46 14 -54 28 -54 C46 -54 64 -40 64 -16 C64 16 20 44 0 62 Z";
  const star = (out, into, n = 5) => "M" + Array.from({ length: n * 2 }, (_, i) => { const a = Math.PI * (i / n - 0.5), d = i % 2 ? into : out; return `${(Math.cos(a) * d).toFixed(1)} ${(Math.sin(a) * d).toFixed(1)}`; }).join(" L") + " Z";
  const CLOUD = "M-50 34 C-76 34 -86 14 -78 -4 C-72 -18 -56 -22 -46 -18 C-40 -44 -8 -54 14 -38 C24 -32 30 -22 32 -12 C52 -18 76 -6 74 14 C72 28 60 34 48 34 Z";
  const around = (n, far, make) => Array.from({ length: n }, (_, i) => { const a = Math.PI * 2 * i / n; return make([Math.cos(a) * far, Math.sin(a) * far], i, a); });
  /** Small pieces that fly out from the middle. */
  const burst = (n, far, at, colors) => around(n, far, (to, i) => fill(i % 2 ? el(11) : box(10, 16, 3), colors[i % colors.length], { o: 0, move: { p: [[at, [0, 0]], [at + 22, to]], r: [[at, 0], [at + 30, i % 2 ? 90 : 220]], o: [[at, 0], [at + 2, 100], [at + 18, 100], [at + 30, 0]] } }));
  const pop = (at = 0) => beat([at, 0], [at + 12, 112], [at + 19, 100]);

  const list = [
    ["success", "Status", "done check tick ok complete paid saved confirm yes", 80, [fill(el(150), GREEN, { move: { s: pop() } }), line(path("M-32 2 L-10 24 L34 -22"), WHITE, 14, { move: { trim: [[14, 0], [32, 100]] } })]],
    ["error", "Status", "failed wrong cross no cancel problem declined", 80, [fill(el(150), RED, { move: { s: pop(), r: [[20, 0], [26, -9], [32, 9], [38, -5], [44, 0]] } }), line(path("M-25 -25 L25 25"), WHITE, 14, { move: { trim: [[14, 0], [24, 100]] } }), line(path("M25 -25 L-25 25"), WHITE, 14, { move: { trim: [[20, 0], [30, 100]] } })]],
    ["warning", "Status", "alert careful attention problem caution", 70, [fill(path("M0 -72 C6 -72 10 -68 13 -63 L76 48 C81 58 76 66 65 66 L-65 66 C-76 66 -81 58 -76 48 L-13 -63 C-10 -68 -6 -72 0 -72 Z"), AMBER, { move: { s: beat([0, 100], [12, 106], [24, 100], [70, 100]) } }), line(path("M0 -28 L0 18"), WHITE, 13, { move: { s: beat([0, 100], [12, 112], [24, 100], [70, 100]) } }), fill(el(15), WHITE, { p: [0, 43] })]],
    ["empty", "Status", "nothing box no results none missing", 90, [fill(el(110, 16), PALE, { p: [0, 74] }), fill(el(40), AMBER, { p: [0, -20], move: { p: [[0, [0, 20]], [30, [0, -48]], [60, [0, 20]], [90, [0, 20]]] } }), fill(path("M-56 0 L56 0 L48 62 L-48 62 Z"), GREY), fill(path("M-56 0 L-74 -24 L-14 -24 L0 0 Z"), DARK), fill(path("M56 0 L74 -24 L14 -24 L0 0 Z"), DARK)]],
    ["offline", "Status", "no internet connection wifi network lost", 90, [...[0, 1, 2].map((i) => line(path(`M${-24 - i * 24} ${10 - i * 24} C${-12 - i * 12} ${-4 - i * 32} ${12 + i * 12} ${-4 - i * 32} ${24 + i * 24} ${10 - i * 24}`), GREY, 12, { o: 30, move: { o: [[i * 12, 30], [i * 12 + 10, 100], [60, 100], [72, 30], [90, 30]] } })), fill(el(20), GREY, { p: [0, 40] }), line(path("M-58 62 L58 -62"), RED, 11, { move: { trim: [[40, 0], [54, 100]] } })]],
    ["spinner", "Loading", "wait progress busy circle ring", 40, [line(el(120), PALE, 14), line(path("M0 -60 C33 -60 60 -33 60 0"), BLUE, 14, { move: spin(40) })]],
    ["bouncing-dots", "Loading", "wait three typing busy", 48, [-46, 0, 46].map((x, i) => fill(el(28), [BLUE, PURPLE, PINK][i], { p: [x, 14], move: { p: [[i * 6, [x, 14]], [i * 6 + 11, [x, -28]], [i * 6 + 22, [x, 14]], [48, [x, 14]]] } }))],
    ["loading-bars", "Loading", "wait equalizer busy", 40, [-52, -26, 0, 26, 52].map((x, i) => fill(box(15, 90, 7), BLUE, { p: [x, 0], move: { s: [[0, [100, 40]], [i * 4 + 6, [100, 40]], [i * 4 + 14, [100, 110]], [i * 4 + 22, [100, 40]], [40, [100, 40]]] } }))],
    ["pulse", "Loading", "wait ripple radar circle searching nearby", 60, [fill(el(150), PURPLE, { move: { s: beat([0, 20], [60, 110]), o: [[0, 60], [60, 0]] } }), fill(el(44), PURPLE, { move: { s: beat([0, 100], [15, 116], [30, 100], [60, 100]) } })]],
    ["orbit", "Loading", "wait planet turning busy space", 60, [line(el(130), PALE, 5), fill(el(50), AMBER), fill(el(26), BLUE, { off: [65, 0], move: spin(60) }), fill(el(14), PINK, { off: [-65, 0], move: spin(60) })]],
    ["hourglass", "Loading", "wait time sand later", 80, [fill(path("M-44 -66 L44 -66 C44 -30 12 -14 12 0 C12 14 44 30 44 66 L-44 66 C-44 30 -12 14 -12 0 C-12 -14 -44 -30 -44 -66 Z"), PALE, { move: { r: [[50, 0], [74, 180], [80, 180]] } }), fill(path("M-32 -44 L32 -44 C26 -24 6 -12 0 2 C-6 -12 -26 -24 -32 -44 Z"), AMBER, { move: { o: [[0, 100], [40, 0], [72, 0], [80, 100]] } }), fill(path("M-34 62 C-28 40 -8 34 0 30 C8 34 28 40 34 62 Z"), AMBER, { move: { o: [[0, 0], [40, 100], [50, 100], [56, 0], [80, 0]] } }), line(path("M-52 -68 L52 -68"), DARK, 12, { move: { r: [[50, 0], [74, 180], [80, 180]] } }), line(path("M-52 68 L52 68"), DARK, 12, { move: { r: [[50, 0], [74, 180], [80, 180]] } })]],
    ["refresh", "Loading", "reload sync update again retry arrow", 60, [line(path("M42 -42 C18 -66 -24 -64 -47 -36 C-72 -4 -62 38 -26 54 C6 68 44 52 56 20"), GREEN, 13, { move: { r: [[0, 0], [40, 360], [60, 360]] } }), fill(path("M58 -66 L58 -22 L14 -26 Z"), GREEN, { move: { r: [[0, 0], [40, 360], [60, 360]] } })]],
    ["heart", "Reactions", "like love favorite beat health", 40, [fill(path(HEART), RED, { move: { s: beat([0, 100], [7, 118], [14, 100], [20, 112], [27, 100], [40, 100]) } })]],
    ["like-burst", "Reactions", "heart love favorite celebrate", 70, [...burst(10, 82, 10, [RED, PINK, AMBER]), fill(path(HEART), RED, { move: { s: pop() } })]],
    ["star", "Reactions", "favorite rate rating win gold review", 70, [...burst(8, 86, 10, [AMBER, BLUE, PINK]), fill(path(star(66, 30)), AMBER, { move: { s: pop(), r: [[0, -70], [19, 0]] } })]],
    ["confetti", "Reactions", "party celebrate congratulations birthday win hooray", 80, [[-70, 0, BLUE], [-48, 8, PINK], [-26, 2, AMBER], [-6, 14, GREEN], [16, 5, PURPLE], [38, 11, RED], [60, 3, BLUE], [-58, 20, AMBER], [-16, 24, RED], [26, 22, GREEN], [72, 18, PINK]].map(([x, t, c], i) => fill(i % 3 ? box(12, 18, 3) : el(13), c, { p: [x, -90], o: 0, move: { p: [[t, [x, -90]], [t + 52, [x + (i % 2 ? 14 : -14), 92]]], r: [[t, 0], [t + 52, i % 2 ? 420 : -300]], o: [[t, 0], [t + 4, 100], [t + 42, 100], [t + 52, 0]], even: true } }))],
    ["sparkles", "Reactions", "new magic shine ai clean stars", 60, [[0, 8, 58, 0], [52, -48, 28, 16], [-54, -40, 22, 30]].map(([x, y, size, t], i) => fill(path(star(size, size * 0.24, 4)), [PURPLE, AMBER, PINK][i], { p: [x, y], move: { s: beat([t, 20], [t + 12, 110], [t + 24, 20], [60, 20]), o: [[t, 0], [t + 6, 100], [t + 18, 100], [t + 24, 0], [60, 0]] } }))],
    ["trophy", "Reactions", "win winner prize award cup first champion", 80, [...burst(8, 88, 14, [AMBER, BLUE, GREEN]), line(path("M-36 -48 C-74 -50 -70 -6 -28 -2"), AMBER, 10, { move: { s: pop() } }), line(path("M36 -48 C74 -50 70 -6 28 -2"), AMBER, 10, { move: { s: pop() } }), fill(path("M-40 -62 L40 -62 C40 -14 26 14 8 20 L8 42 L28 42 L28 60 L-28 60 L-28 42 L-8 42 L-8 20 C-26 14 -40 -14 -40 -62 Z"), AMBER, { move: { s: pop() } })]],
    ["cart", "Shopping", "basket buy checkout shop bag order", 80, [...[-20, 34].map((x) => fill(el(18), DARK, { p: [x, 54], move: { p: [[0, [x - 150, 54]], [24, [x, 54]], [56, [x, 54]], [80, [x + 150, 54]]] } })), line(path("M-66 -44 L-46 -44 L-28 32 L44 32"), DARK, 10, { move: { p: [[0, [-150, 0]], [24, [0, 0]], [56, [0, 0]], [80, [150, 0]]] } }), fill(path("M-40 -28 L62 -28 L48 18 L-29 18 Z"), GREEN, { move: { p: [[0, [-150, 0]], [24, [0, 0]], [56, [0, 0]], [80, [150, 0]]] } })]],
    ["coin", "Shopping", "money pay price gold reward points cash", 60, [fill(el(124), AMBER, { move: { s: [[0, [100, 100]], [15, [8, 100]], [30, [100, 100]], [45, [8, 100]], [60, [100, 100]]] } }), line(el(92), "#FFDD8A", 8, { move: { s: [[0, [100, 100]], [15, [8, 100]], [30, [100, 100]], [45, [8, 100]], [60, [100, 100]]] } }), fill(path(star(30, 13)), WHITE, { move: { s: [[0, [100, 100]], [15, [8, 100]], [30, [100, 100]], [45, [8, 100]], [60, [100, 100]]] } })]],
    ["gift", "Shopping", "present surprise box birthday offer reward", 70, [fill(box(108, 72, 8), PINK, { p: [0, 30] }), fill(box(18, 72), WHITE, { p: [0, 30], o: 80 }), fill(box(126, 30, 8), "#DB2777", { p: [0, -18], move: { p: [[0, [0, -18]], [14, [0, -46]], [28, [0, -18]], [70, [0, -18]]], r: [[0, 0], [14, -10], [28, 0], [70, 0]] } }), line(path("M0 -34 C-50 -84 -60 -26 0 -34 C60 -26 50 -84 0 -34"), AMBER, 9, { move: { p: [[0, [0, 0]], [14, [0, -28]], [28, [0, 0]], [70, [0, 0]]] } })]],
    ["delivery", "Shopping", "truck shipping on its way van transport order", 40, [line(path("M-88 62 L88 62"), PALE, 7), fill(box(92, 66, 8), BLUE, { p: [-24, 4], move: { p: [[0, [-24, 4]], [10, [-24, 1]], [20, [-24, 4]], [30, [-24, 1]], [40, [-24, 4]]] } }), fill(path("M26 -16 L54 -16 L74 12 L74 38 L26 38 Z"), DARK), fill(path("M36 -6 L50 -6 L62 12 L36 12 Z"), PALE), ...[-38, 46].flatMap((x) => [fill(el(30), DARK, { p: [x, 44] }), line(path("M0 -8 L0 8"), WHITE, 5, { p: [x, 44], move: spin(40) })])]],
    ["bell", "Messages", "notification ring alarm remind subscribe", 70, [fill(el(24), AMBER, { p: [0, -56], off: [0, 112], move: { r: [[0, 0], [8, -14], [16, 14], [24, -10], [32, 8], [40, 0], [70, 0]] } }), fill(path("M0 0 C10 0 14 8 13 14 C40 24 44 48 46 78 C47 90 58 94 58 104 L-58 104 C-58 94 -47 90 -46 78 C-44 48 -40 24 -13 14 C-14 8 -10 0 0 0 Z"), AMBER, { p: [0, -62], move: { r: [[0, 0], [8, 16], [16, -14], [24, 10], [32, -6], [40, 0], [70, 0]] } })]],
    ["mail", "Messages", "email sent letter envelope inbox send", 80, [fill(box(130, 90, 10), BLUE, { move: { p: [[0, [0, 60]], [20, [0, 0]], [80, [0, 0]]], o: [[0, 0], [12, 100], [70, 100], [80, 0]] } }), line(path("M-56 -34 L0 10 L56 -34"), WHITE, 9, { move: { trim: [[18, 0], [38, 100]], o: [[14, 0], [18, 100], [70, 100], [80, 0]] } })]],
    ["typing", "Messages", "chat message writing bubble talk answer", 48, [fill(path("M-52 -50 L52 -50 C68 -50 78 -40 78 -24 L78 14 C78 30 68 40 52 40 L-18 40 L-50 66 L-46 40 L-52 40 C-68 40 -78 30 -78 14 L-78 -24 C-78 -40 -68 -50 -52 -50 Z"), PALE), ...[-34, 0, 34].map((x, i) => fill(el(18), DARK, { p: [x, -5], move: { o: [[i * 7, 30], [i * 7 + 9, 100], [i * 7 + 20, 30], [48, 30]], p: [[i * 7, [x, -5]], [i * 7 + 9, [x, -14]], [i * 7 + 20, [x, -5]], [48, [x, -5]]] } }))]],
    ["call", "Messages", "phone ringing mobile contact incoming", 60, [...[0, 15].map((t) => line(el(110), GREEN, 6, { o: 0, move: { s: beat([t, 70], [t + 40, 150]), o: [[t, 0], [t + 6, 70], [t + 40, 0]] } })), fill(el(104), GREEN), line(path("M-24 -24 C-22 6 -6 22 24 24 M-24 -24 L-14 -28 M24 24 L28 14"), WHITE, 13, { move: { r: [[0, 0], [5, -12], [10, 12], [15, -12], [20, 12], [25, 0], [60, 0]] } })]],
    ["sun", "Weather", "sunny day light warm clear summer", 120, [...around(8, 1, (_, i) => line(path("M0 -60 L0 -80"), AMBER, 10, { r: i * 45, move: { r: [[0, i * 45], [120, i * 45 + 90]], even: true } })), fill(el(84), AMBER, { move: { s: beat([0, 100], [60, 106], [120, 100]) } })]],
    ["rain", "Weather", "rainy cloud wet storm drops", 36, [...[-38, -6, 26, 52].map((x, i) => line(path("M0 0 L-6 18"), BLUE, 7, { p: [x, 34], o: 0, move: { p: [[i * 5, [x, 30]], [i * 5 + 20, [x - 14, 76]]], o: [[i * 5, 0], [i * 5 + 4, 100], [i * 5 + 15, 100], [i * 5 + 20, 0]], even: true } })), fill(path(CLOUD), GREY, { p: [0, -14] })]],
    ["cloud", "Weather", "cloudy sky grey overcast wind", 100, [fill(path(CLOUD), PALE, { p: [20, -22], move: { p: [[0, [20, -22]], [50, [8, -22]], [100, [20, -22]]] } }), fill(path(CLOUD), GREY, { p: [-8, 14], move: { p: [[0, [-8, 14]], [50, [8, 14]], [100, [-8, 14]]] } })]],
    ["swipe-up", "Actions", "arrow scroll gesture next more up", 50, [0, 1, 2].map((i) => line(path("M-34 16 L0 -18 L34 16"), BLUE, 12, { p: [0, 46 - i * 38], o: 20, move: { o: [[i * 7, 20], [i * 7 + 9, 100], [i * 7 + 22, 20], [50, 20]] } }))],
    ["download", "Actions", "save file arrow get install", 60, [line(path("M-56 28 L-56 60 L56 60 L56 28"), DARK, 12), line(path("M0 -66 L0 18 M-28 -8 L0 20 L28 -8"), BLUE, 12, { move: { p: [[0, [0, -18]], [22, [0, 8]], [34, [0, 0]], [60, [0, -18]]] } })]],
    ["search", "Actions", "find look magnifier explore", 80, [fill(el(74), PALE, { move: { p: [[0, [-12, -12]], [20, [16, -16]], [40, [12, 12]], [60, [-16, 8]], [80, [-12, -12]]] } }), line(el(74), DARK, 12, { move: { p: [[0, [-12, -12]], [20, [16, -16]], [40, [12, 12]], [60, [-16, 8]], [80, [-12, -12]]] } }), line(path("M28 28 L58 58"), DARK, 15, { move: { p: [[0, [-12, -12]], [20, [16, -16]], [40, [12, 12]], [60, [-16, 8]], [80, [-12, -12]]] } })]],
    ["lock", "Actions", "secure password private safe login", 70, [line(path("M-28 0 L-28 -26 C-28 -64 28 -64 28 -26 L28 0"), DARK, 13, { p: [0, -4], move: { p: [[0, [0, -22]], [14, [0, -22]], [24, [0, -4]], [70, [0, -4]]] } }), fill(box(98, 76, 13), GREEN, { p: [0, 32], move: { s: beat([20, 100], [27, 107], [35, 100]) } }), fill(el(20), WHITE, { p: [0, 24] }), line(path("M0 0 L0 20"), WHITE, 9, { p: [0, 26] })]],
    ["location", "Actions", "place map pin here address near", 60, [fill(el(70, 18), PALE, { p: [0, 70], move: { s: beat([0, 100], [20, 60], [40, 100], [60, 100]) } }), ...[["M0 66 C-16 38 -46 14 -46 -18 C-46 -46 -26 -64 0 -64 C26 -64 46 -46 46 -18 C46 14 16 38 0 66 Z", RED]].map(([d, c]) => fill(path(d), c, { move: { p: [[0, [0, 0]], [20, [0, -22]], [40, [0, 0]], [60, [0, 0]]] } })), fill(el(34), WHITE, { move: { p: [[0, [0, -18]], [20, [0, -40]], [40, [0, -18]], [60, [0, -18]]] } })]],
    ["recording", "Actions", "microphone voice audio speak listen sound", 60, [fill(el(150), RED, { o: 20, move: { s: beat([0, 70], [30, 108], [60, 70]) } }), fill(el(96), RED), fill(box(24, 44, 12), WHITE, { p: [0, -9] }), line(path("M-22 2 C-22 30 22 30 22 2 M0 24 L0 34"), WHITE, 6)]],
    ["clock", "Actions", "time wait schedule hour soon appointment", 90, [fill(el(150), BLUE), fill(el(122), WHITE), line(path("M0 0 L0 -30"), DARK, 11, { move: spin(90, 360) }), line(path("M0 0 L0 -44"), RED, 6, { move: spin(90, 1080) }), fill(el(15), DARK)]],
  ].map(([id, kind, also, frames, layers]) => ({ id, name: id.replace(/-/g, " "), kind, also, frames, layers: layers.flat() }));

  // ---- As a Lottie file ----
  const rgb = (c) => [1, 3, 5].map((i) => Math.round(parseInt(c.slice(i, i + 2), 16) / 255 * 1000) / 1000);
  /** The letters this file uses, M L C and Z, as the points and handles of Lottie. One entry for each separate line. */
  function curves(d) {
    const out = []; let now = null;
    for (const [, letter, rest] of d.matchAll(/([MLCZ])([^MLCZ]*)/g)) {
      const n = (rest.match(/-?[\d.]+/g) ?? []).map(Number);
      if (letter === "Z") { now.c = true; const last = now.v.length - 1; if (last > 0 && now.v[last][0] === now.v[0][0] && now.v[last][1] === now.v[0][1]) { now.i[0] = now.i[last]; for (const k of ["v", "i", "o"]) now[k].pop(); } continue; }
      if (letter === "M") { now = { c: false, v: [], i: [], o: [] }; out.push(now); }
      for (let k = 0; k < n.length; k += letter === "C" ? 6 : 2) {
        const end = letter === "C" ? [n[k + 4], n[k + 5]] : [n[k], n[k + 1]], from = now.v.at(-1);
        if (letter === "C") now.o[now.o.length - 1] = [n[k] - from[0], n[k + 1] - from[1]];
        now.v.push(end); now.i.push(letter === "C" ? [n[k + 2] - end[0], n[k + 3] - end[1]] : [0, 0]); now.o.push([0, 0]);
      }
    }
    return out;
  }
  const still = (k) => ({ a: 0, k });
  function track(keys, value, even) {
    return { a: 1, k: keys.map(([t, v], n) => ({ t, s: value(v), ...(n < keys.length - 1 ? even ? { i: { x: [1], y: [1] }, o: { x: [0], y: [0] } } : { i: { x: [0.3], y: [1] }, o: { x: [0.4], y: [0] } } : {}) })) };
  }
  function lottie({ id, frames, layers }) {
    const layer = (l, ind) => {
      const m = l.move ?? {}, off = l.off ?? [0, 0], [px, py] = l.p ?? [0, 0], s = l.shape, even = m.even;
      const shapes = s.el ? [{ ty: "el", p: still(off), s: still(s.el) }] : s.box ? [{ ty: "rc", p: still(off), s: still(s.box.slice(0, 2)), r: still(s.box[2]) }] : curves(s.d).map((k) => ({ ty: "sh", ks: still(k) }));
      if (m.trim) shapes.push({ ty: "tm", s: still(0), e: track(m.trim, (v) => [v], even), o: still(0), m: 1 });
      shapes.push(l.fill ? { ty: "fl", c: still([...rgb(l.fill), 1]), o: still(100), r: 1 } : { ty: "st", c: still([...rgb(l.line), 1]), o: still(100), w: still(l.width), lc: 2, lj: 2 });
      shapes.push({ ty: "tr", p: still([0, 0]), a: still([0, 0]), s: still([100, 100]), r: still(0), o: still(100) });
      return { ty: 4, ind, nm: `${id} ${ind}`, ip: 0, op: frames, st: 0, ks: {
        o: m.o ? track(m.o, (v) => [v], even) : still(l.o ?? 100), r: m.r ? track(m.r, (v) => [v], even) : still(l.r ?? 0),
        p: m.p ? track(m.p, ([x, y]) => [100 + x, 100 + y, 0], even) : still([100 + px, 100 + py, 0]), a: still([0, 0, 0]), s: m.s ? track(m.s, (v) => [...v, 100], even) : still([100, 100, 100]) }, shapes: [{ ty: "gr", it: shapes }] };
    };
    // Lottie begins with the layer in front.
    return JSON.stringify({ v: "5.7.4", fr: FPS, ip: 0, op: frames, w: 200, h: 200, nm: id, ddd: 0, assets: [], layers: layers.map((l, i) => layer(l, layers.length - i)).reverse() });
  }

  // ---- As a small moving picture in this page ----
  const NS = "http://www.w3.org/2000/svg", tag = (name, set = {}) => { const e = document.createElementNS(NS, name); for (const [k, v] of Object.entries(set)) e.setAttribute(k, v); return e; };
  /** [moves] is false for someone who prefers less motion. They see a moment from the middle. */
  function picture({ frames, layers }, moves) {
    const svg = tag("svg", { viewBox: "0 0 200 200", "aria-hidden": "true" }), length = frames / FPS * 1000;
    const run = (e, keys, write, even) => {
      const all = keys.map(([t, v]) => ({ offset: Math.min(1, t / frames), ...write(v), easing: even ? "linear" : "cubic-bezier(.4,0,.3,1)" })); if (all[0].offset > 0) all.unshift({ ...all[0], offset: 0 }); if (all.at(-1).offset < 1) all.push({ ...all.at(-1), offset: 1 });
      const a = e.animate(all, { duration: length, iterations: Infinity }); if (!moves) { a.pause(); a.currentTime = length * 0.5; }
    };
    for (const l of layers) {
      const m = l.move ?? {}, s = l.shape, [ox, oy] = l.off ?? [0, 0], paint = l.fill ? { fill: l.fill } : { fill: "none", stroke: l.line, "stroke-width": l.width, "stroke-linecap": "round", "stroke-linejoin": "round" };
      const shape = s.el ? tag("ellipse", { cx: ox, cy: oy, rx: s.el[0] / 2, ry: s.el[1] / 2, ...paint }) : s.box ? tag("rect", { x: ox - s.box[0] / 2, y: oy - s.box[1] / 2, width: s.box[0], height: s.box[1], rx: s.box[2], ...paint }) : tag("path", { d: s.d, ...paint });
      const size = tag("g"), turn = tag("g"), place = tag("g"); size.append(shape); turn.append(size); place.append(turn); svg.append(place);
      const [px, py] = l.p ?? [0, 0]; place.style.transform = `translate(${100 + px}px, ${100 + py}px)`; if (l.r) turn.style.transform = `rotate(${l.r}deg)`; if (l.o !== undefined) place.style.opacity = l.o / 100;
      if (m.p) run(place, m.p, ([x, y]) => ({ transform: `translate(${100 + x}px, ${100 + y}px)` }), m.even); if (m.o) run(shape, m.o, (v) => ({ opacity: v / 100 }), m.even); if (m.o) place.style.opacity = 1;
      if (m.r) run(turn, m.r, (v) => ({ transform: `rotate(${v}deg)` }), m.even); if (m.s) run(size, m.s, ([x, y]) => ({ transform: `scale(${x / 100}, ${y / 100})` }), m.even);
      if (m.trim) { shape.setAttribute("pathLength", 1); shape.style.strokeDasharray = "1 2"; run(shape, m.trim, (v) => ({ strokeDashoffset: 1 - v / 100, strokeOpacity: v ? 1 : 0 }), m.even); }
    }
    return svg;
  }

  /** What [query] finds. Every word has to begin a word of the name, of its kind, or of what else people call it. */
  function find(query) {
    const q = query.toLowerCase().split(/[\s-]+/).filter(Boolean), score = (a) => { const name = a.name.split(" "), all = [...name, a.kind.toLowerCase(), ...a.also.split(" ")]; return q.every((w) => all.some((x) => x.startsWith(w))) ? q.some((w) => name.some((x) => x.startsWith(w))) ? 2 : 1 : 0; };
    return list.map((a) => [score(a), a]).filter(([s]) => s).sort((a, b) => b[0] - a[0]).map(([, a]) => a);
  }
  return { list, find, lottie, picture, kinds: [...new Set(list.map((a) => a.kind))] };
})();
