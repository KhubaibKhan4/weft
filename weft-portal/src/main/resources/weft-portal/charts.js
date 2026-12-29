"use strict";
// One series over days, as bars, a line or a table. The value under the pointer, or chosen with the arrow keys, is written out above it.
const weftCharts = (make, draw) => {
  const still = matchMedia("(prefers-reduced-motion: reduce)"), kinds = new Map(); // how each chart was last shown
  const nice = (n) => { const p = 10 ** Math.floor(Math.log10(n)); return [1, 2, 4, 5, 10].map((k) => k * p).find((k) => k >= n) ?? 10 * p; };
  const day = (s, more = {}) => new Intl.DateTimeFormat("en", { month: "short", day: "numeric", timeZone: "UTC", ...more }).format(new Date(s + "T00:00Z"));
  const number = (n) => n.toLocaleString("en");

  function chart(names, values, what) {
    const H = 240, L = 48, B = 28, T = 46, R = 8, top = nice(Math.max(...values, 1)), bottom = H - B;
    const tip = make("div", { className: "tip", hidden: true }), plot = make("div", { className: "plot", tabIndex: 0 }), svg = draw("svg", { height: H, "aria-hidden": "true" }), table = make("div", { className: "scroll", hidden: true });
    plot.setAttribute("role", "group"); plot.setAttribute("aria-label", `${what} per day. Use the left and right arrow keys to read each day.`); tip.setAttribute("role", "status");
    plot.append(svg, tip);
    let kind = kinds.get(what) ?? "Bars", at = null, grown = 0, frame = 0, marks = null, W = 0;
    const y = (v) => bottom - (bottom - T) * v / top, step = () => (W - L - R) / values.length, x = (i) => L + step() * (i + .5);

    function paint() {
      if (!W) return; const lines = [], labels = [], v = values.map((n) => n * grown), wide = Math.max(2, Math.min(step() - 2, 40));
      const label = (text, px, py, anchor) => { const e = draw("text", { x: px, y: py, "text-anchor": anchor }); e.textContent = text; return e; };
      for (const n of [0, top / 2, top]) if (Number.isInteger(n)) { lines.push(draw("line", { class: "rule", x1: L, x2: W - R, y1: y(n), y2: y(n) })); labels.push(label(number(n), L - 10, y(n) + 4, "end")); }
      const every = Math.ceil(values.length / Math.max(2, Math.floor((W - L) / 74))); names.forEach((n, i) => { if ((names.length - 1 - i) % every === 0) labels.push(label(day(n), Math.min(x(i), W - 24), H - 8, "middle")); });
      const cross = draw("line", { class: "cross", y1: T, y2: bottom }), dot = draw("circle", { class: "dot", r: 5 }); let shapes;
      if (kind === "Line") {
        const path = "M" + v.map((n, i) => `${x(i)} ${y(n)}`).join("L");
        shapes = [draw("path", { class: "area", d: `${path}L${x(v.length - 1)} ${bottom}L${x(0)} ${bottom}z` }), draw("path", { class: "line", d: path })];
      } else shapes = v.map((n, i) => { const h = bottom - y(n), r = Math.min(4, h, wide / 2), left = x(i) - wide / 2; return draw("path", { class: "bar", d: h > 0 ? `M${left} ${bottom}V${bottom - h + r}q0 ${-r} ${r} ${-r}h${wide - 2 * r}q${r} 0 ${r} ${r}V${bottom}z` : "" }); });
      svg.setAttribute("width", W); svg.replaceChildren(...lines, ...shapes, cross, dot, ...labels); marks = { shapes, cross, dot }; point(at);
    }
    function point(i) {
      at = i; if (!marks) return; const on = i !== null, { shapes, cross, dot } = marks, line = kind === "Line"; tip.hidden = !on;
      cross.style.display = on && line ? "" : "none"; dot.style.display = on && line ? "" : "none"; if (!line) shapes.forEach((s, k) => s.classList.toggle("dim", on && k !== i)); if (!on) return;
      cross.setAttribute("x1", x(i)); cross.setAttribute("x2", x(i)); dot.setAttribute("cx", x(i)); dot.setAttribute("cy", y(values[i] * grown));
      const before = values[i - 1], change = before ? Math.round(100 * (values[i] - before) / before) : null;
      tip.replaceChildren(make("b", { textContent: number(values[i]) }), make("span", { textContent: day(names[i], { weekday: "short" }) }), change === null ? "" : make("span", { textContent: `${change > 0 ? "+" : ""}${change}% from the day before` }));
      const half = tip.offsetWidth / 2; tip.style.left = Math.max(half, Math.min(W - half, x(i))) + "px"; tip.style.top = Math.max(0, y(values[i]) - tip.offsetHeight - 12) + "px";
    }
    function grow() {
      cancelAnimationFrame(frame); if (still.matches) { grown = 1; return paint(); }
      const from = performance.now(), go = (now) => { const t = Math.max(0, Math.min(1, (now - from) / 650)); grown = 1 - (1 - t) ** 3; paint(); if (t < 1) frame = requestAnimationFrame(go); }; frame = requestAnimationFrame(go);
    }
    plot.onpointermove = (e) => { if (W) point(Math.max(0, Math.min(values.length - 1, Math.floor((e.clientX - plot.getBoundingClientRect().left - L) / step())))); };
    plot.onpointerleave = () => { if (document.activeElement !== plot) point(null); }; plot.onblur = () => point(null); plot.onfocus = () => { if (at === null && plot.matches(":focus-visible")) point(values.length - 1); };
    plot.onkeydown = (e) => {
      const last = values.length - 1, now = at ?? last, next = { ArrowLeft: now - 1, ArrowRight: now + 1, Home: 0, End: last }[e.key];
      if (e.key === "Escape") point(null); if (next === undefined) return; e.preventDefault(); point(Math.max(0, Math.min(last, next)));
    };
    table.append(make("table", {}, make("thead", {}, make("tr", {}, make("th", { textContent: "Day", scope: "col" }), make("th", { textContent: "Times", scope: "col", className: "n" }))), make("tbody", {}, ...names.map((n, i) => make("tr", {}, make("td", { textContent: day(n, { weekday: "short" }) }), make("td", { className: "n", textContent: number(values[i]) }))).reverse())));
    const choices = ["Bars", "Line", "Table"].map((k) => make("button", { type: "button", textContent: k, onclick: () => { kinds.set(what, kind = k); use(); } }));
    function use() { choices.forEach((c) => c.setAttribute("aria-pressed", c.textContent === kind)); plot.hidden = kind === "Table"; table.hidden = !plot.hidden; at = null; if (!plot.hidden) grow(); }
    new ResizeObserver(() => { const w = plot.clientWidth; if (w && w !== W) { W = w; paint(); } }).observe(plot);
    const pick = make("div", { className: "pick" }, ...choices); pick.setAttribute("role", "group"); pick.setAttribute("aria-label", "Show as"); use();
    return make("div", { className: "chart" }, pick, plot, table);
  }

  /** Counts up to [n] in [element]. */
  function count(element, n) {
    element.textContent = number(n); if (still.matches || n < 5) return;
    const from = performance.now(), go = (now) => { const t = Math.max(0, Math.min(1, (now - from) / 700)); element.textContent = number(Math.round(n * (1 - (1 - t) ** 3))); if (t < 1 && element.isConnected) requestAnimationFrame(go); else element.textContent = number(n); };
    requestAnimationFrame(go);
  }
  return { chart, count, still };
};
