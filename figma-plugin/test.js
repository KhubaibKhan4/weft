"use strict";
// node --test figma-plugin/test.js      WEFT_UPDATE_DOCS=1 rewrites example.weft.json, which the dashboard's tests import.
const { test } = require("node:test"), assert = require("node:assert/strict"), fs = require("node:fs"), path = require("node:path");
const { convert, screenIds, designSystem } = require("./code.js");

// ---- Stand-ins for Figma's nodes. As in Figma, properties are getters that refuse to work on a copy, and setting one fails. ----
let next = 1; const GROUPS = new Set(["GROUP", "BOOLEAN_OPERATION"]);
function node(type, name, x, y, width, height, more = {}, children) {
  const data = { id: `1:${next++}`, type, name, visible: true, opacity: 1, width, height, rotation: 0, fills: [], strokes: [], strokeWeight: 1, effects: [], reactions: [], constraints: { horizontal: "MIN", vertical: "MIN" }, x, y, ...more };
  if (children) { data.children = children; data.layoutMode ??= "NONE"; }
  const place = (ox, oy) => { data.absoluteBoundingBox = { x: ox + x, y: oy + y, width, height }; data.absoluteTransform = [[1, 0, ox + x], [0, 1, oy + y]]; const inner = GROUPS.has(type) ? [ox, oy] : [ox + x, oy + y]; for (const c of children ?? []) c[PLACE](...inner); };
  const out = Object.create(null); const proto = {};
  for (const k of new Set([...Object.keys(data), "absoluteBoundingBox", "absoluteTransform"])) Object.defineProperty(proto, k, { get() { if (this !== out) throw new Error(`in get_${k}: not a node`); return data[k]; }, set() { throw new Error("read-only"); } });
  if (type === "TEXT") proto.getStyledTextSegments = () => data.segments ?? [{ characters: data.characters, fontSize: data.fontSize, fontWeight: data.fontWeight, fontName: { family: "Inter", style: "Regular" }, fills: data.fills, textDecoration: "NONE", textCase: data.textCase ?? "ORIGINAL", hyperlink: null }];
  proto[PLACE] = place; return Object.setPrototypeOf(out, proto);
}
const PLACE = Symbol(), frame = (...a) => { const f = node("FRAME", ...a); f[PLACE](1000, 500); return f; };
const rgb = (h, more) => ({ type: "SOLID", visible: true, opacity: 1, color: { r: parseInt(h.slice(1, 3), 16) / 255, g: parseInt(h.slice(3, 5), 16) / 255, b: parseInt(h.slice(5, 7), 16) / 255 }, boundVariables: {}, ...more });
const text = (s, x, y, w, h, size = 16, color = "#17201C", more = {}) => node("TEXT", s, x, y, w, h, { characters: s, fontSize: size, fontWeight: 400, fills: [typeof color === "string" ? rgb(color) : color], textAlignHorizontal: "LEFT", textAutoResize: "WIDTH_AND_HEIGHT", textTruncation: "DISABLED", maxLines: null, layoutSizingHorizontal: "HUG", layoutSizingVertical: "HUG", ...more });
const rect = (name, x, y, w, h, fills, more) => node("RECTANGLE", name, x, y, w, h, { fills, cornerRadius: 0, ...more });
const column = (more) => ({ layoutMode: "VERTICAL", itemSpacing: 0, primaryAxisAlignItems: "MIN", counterAxisAlignItems: "MIN", layoutWrap: "NO_WRAP", paddingLeft: 0, paddingRight: 0, paddingTop: 0, paddingBottom: 0, layoutSizingHorizontal: "FILL", layoutSizingVertical: "HUG", ...more }), row = (more) => column({ layoutMode: "HORIZONTAL", ...more });
const tap = (...actions) => [{ trigger: { type: "ON_CLICK" }, actions }], go = (id) => ({ type: "NODE", destinationId: id, navigation: "NAVIGATE" });
const vector = (name, x, y, w, h, d, color) => node("VECTOR", name, x, y, w, h, { fills: [rgb(color)], fillGeometry: [{ windingRule: "NONZERO", data: d }], strokeGeometry: [] });
const heart = (x, y, color) => node("FRAME", "heart", x, y, 24, 24, { layoutSizingHorizontal: "FIXED", layoutSizingVertical: "FIXED" }, [vector("Vector", 2, 3, 20, 18, "M 10 18 L 0 8 C 0 0 10 0 10 5 C 10 0 20 0 20 8 Z", color)]);
const env = (id, more) => ({ id, variable: async () => null, component: async (n) => n.name, route: async () => null, ...more });
const all = (n, type) => [n, ...(n.children ?? []), ...Object.values(n.slots ?? {})].flatMap((c) => c === n ? (n.type === type ? [n] : []) : all(c, type));
const go_ = async (f, more) => { const r = await convert(f, env("s", more)); return { ...r, body: r.document.root.children[0], find: (t) => all(r.document.root, t) }; };

const button = (label, x, y, more = {}) => node("INSTANCE", "Button/Primary", x, y, 327, 48, row({ primaryAxisAlignItems: "CENTER", counterAxisAlignItems: "CENTER", fills: [rgb("#0B6E4F")], cornerRadius: 12, layoutSizingVertical: "FIXED", ...more }), [text(label, 130, 14, 60, 20, 16, "#FFFFFF")]);
const field = (label, hint, y) => node("INSTANCE", "Text field", 24, y, 327, 72, column({ itemSpacing: 6 }), [text(label, 0, 0, 40, 18, 14), node("FRAME", "Box", 0, 24, 327, 48, row({ paddingLeft: 12 }), [text(hint, 12, 14, 140, 20, 16, "#777777")])]);

function design() {
  const home = "9:1";
  const login = frame("Sign in", 0, 0, 375, 812, column({ itemSpacing: 16, paddingLeft: 24, paddingRight: 24, paddingTop: 64, paddingBottom: 24, fills: [rgb("#FFFFFF")] }), [
    node("INSTANCE", "Status Bar", 0, 0, 375, 44, { layoutPositioning: "ABSOLUTE" }, [text("9:41", 20, 12, 40, 20)]),
    text("Welcome back", 24, 64, 200, 40, 32), field("Email", "you@example.com", 120), field("Password", "At least 8 characters", 208),
    node("INSTANCE", "Checkbox", 24, 296, 200, 24, row({ itemSpacing: 8 }), [rect("Box", 0, 0, 24, 24, []), text("Keep me signed in", 32, 2, 140, 20)]),
    button("Sign in", 24, 336, { reactions: tap(go(home)) }), text("Forgot your password?", 24, 400, 160, 20, 14, "#0B6E4F", { reactions: tap({ type: "URL", url: "https://example.com/reset" }) }),
  ]);
  const card = (title, price, y) => node("FRAME", "Card", 16, y, 343, 96, { fills: [rgb("#F3F6F4")], cornerRadius: 16, reactions: tap(go("9:2")) }, [
    rect("Photo of " + title, 12, 12, 72, 72, [{ type: "IMAGE", visible: true, opacity: 1, scaleMode: "FILL", imageHash: "aa11" }], { cornerRadius: 12 }), text(title, 96, 24, 120, 22, 18), text(price, 96, 52, 60, 20, 14, "#55635C"), heart(303, 36, "#B3261E")]);
  // Drawn by hand, without auto layout, as many files are.
  const shop = frame("Home", 0, 0, 375, 812, { fills: [rgb("#FFFFFF")] }, [
    text("Good morning", 16, 60, 160, 34, 28), text("Fresh tea, ready in 5 minutes", 16, 100, 220, 20, 14, "#55635C"), card("Green tea", "$4.50", 144), card("Masala chai", "$3.90", 256),
    node("FRAME", "Offer", 16, 376, 343, 80, column({ paddingLeft: 16, paddingTop: 16, paddingRight: 16, paddingBottom: 16, layoutSizingVertical: "FIXED", cornerRadius: 16, fills: [{ type: "GRADIENT_LINEAR", visible: true, opacity: 1, gradientTransform: [[1, 0, 0], [0, 1, 0]], gradientStops: [{ position: 0, color: { r: 0, g: 0.4, b: 0.3, a: 1 } }, { position: 1, color: { r: 0, g: 0.6, b: 0.4, a: 1 } }] }] }), [text("Second cup free", 16, 16, 150, 22, 18, "#FFFFFF")]),
    node("FRAME", "Bottom Nav", 0, 732, 375, 80, row({ primaryAxisAlignItems: "SPACE_BETWEEN", counterAxisAlignItems: "CENTER", paddingLeft: 48, paddingRight: 48, fills: [rgb("#FFFFFF")], strokes: [rgb("#D5DFD9")] }), [text("Home", 48, 30, 40, 20, 14), text("Orders", 160, 30, 44, 20, 14), text("Profile", 280, 30, 44, 20, 14)]),
  ]);
  const detail = frame("Green Tea / Details", 0, 0, 375, 812, column({ itemSpacing: 12, paddingLeft: 16, paddingRight: 16, paddingTop: 16, paddingBottom: 16, fills: [rgb("#FFFFFF")] }), [
    text("Back", 16, 16, 40, 20, 16, "#0B6E4F", { reactions: tap({ type: "BACK" }) }), text("Green tea", 16, 48, 160, 34, 28), text("Bright and grassy, from the first harvest.", 16, 90, 343, 40, 16, "#55635C", { layoutSizingHorizontal: "FILL", textAutoResize: "HEIGHT" }), button("Add to cart", 16, 150),
  ]);
  return { frames: [login, shop, detail], ids: { [home]: "home", "9:2": "green-tea-details" } };
}

test("a whole design becomes screens that lead to each other", async () => {
  const { frames, ids } = design(), names = Object.values(screenIds(frames)), screens = [], images = {};
  assert.deepEqual(names, ["sign-in", "home", "green-tea-details"]);
  for (const [i, f] of frames.entries()) { const r = await convert(f, env(names[i], { route: async (id) => ids[id] })); screens.push({ id: r.id, document: r.document, notes: r.notes }); for (const p of r.images) images[p.key] = p; }
  const [login, home, detail] = screens.map((s) => s.document), text = JSON.stringify(login);
  assert.equal(text.includes("9:41"), false, "the phone draws its own status bar");
  assert.deepEqual(all(login.root, "textField").map((n) => n.props), [{ bind: "form.email", label: "Email", placeholder: "you@example.com", kind: "email" }, { bind: "form.password", label: "Password", placeholder: "At least 8 characters", kind: "password" }]);
  assert.deepEqual(login.state, { form: { email: "", password: "", keepMeSignedIn: false } });
  const [b] = all(login.root, "button"); assert.deepEqual([b.props, b.on], [{ text: "Sign in", color: "#0B6E4F", contentColor: "#FFFFFF" }, { click: [{ do: "navigate", args: { route: "home" } }] }]); assert.equal(b.modifier.fillWidth, true);
  assert.match(text, /"openUrl","args":{"url":"https:\/\/example.com\/reset"}/); assert.equal(login.theme.dark.background, "#FFFFFF"); assert.equal(login.theme.light.primary, "#0B6E4F");
  assert.equal(home.root.slots.bottomBar.children.length, 3); const body = home.root.children[0]; assert.equal(body.type, "column"); assert.equal(body.props.scroll, true); assert.equal(body.children.length, 5);
  const card = body.children[2]; assert.equal(card.modifier.fillWidth, true, "wide parts follow the phone's width"); assert.equal(card.modifier.width, undefined); assert.equal(card.type, "row"); assert.ok(card.children.some((c) => c.type === "spacer")); assert.equal(card.a11y.role, "button");
  assert.deepEqual(card.children.at(-1).modifier.margin, { end: 16 }); assert.equal(JSON.stringify(card.children[1]).includes("fillWidth"), false, "text beside an icon leaves it room"); assert.equal(login.theme.light.onSurface, "#17201C");
  assert.deepEqual(Object.keys(images), ["aa11"]); assert.equal(all(home.root, "image")[0].props.url, "figma:aa11"); assert.equal(all(home.root, "image")[0].props.alt, "Photo of Green tea"); assert.equal(all(home.root, "canvas").length, 2);
  assert.deepEqual(all(detail.root, "text")[0].on, { click: [{ do: "back" }] }); assert.ok(screens[2].notes.some((n) => n.includes("“Add to cart” does nothing yet")));
  const png = fs.readFileSync(path.join(__dirname, "tea.png")).toString("base64");
  const file = path.join(__dirname, "example.weft.json"), made = JSON.stringify({ weft: "figma", version: 1, screens, images: [{ key: "aa11", data: png }] }, null, 1) + "\n";
  if (process.env.WEFT_UPDATE_DOCS) fs.writeFileSync(file, made); assert.equal(fs.readFileSync(file, "utf8"), made, "run again with WEFT_UPDATE_DOCS=1");
});
test("auto layout keeps its rules", async () => {
  const { body } = await go_(frame("A", 0, 0, 375, 400, column({ primaryAxisAlignItems: "SPACE_BETWEEN" }), [
    node("FRAME", "Row", 0, 0, 375, 50, row({ itemSpacing: 8, counterAxisAlignItems: "CENTER", paddingLeft: 4, paddingRight: 4, paddingTop: 2, paddingBottom: 2 }), [text("Grow", 0, 0, 200, 20, 16, "#000000", { layoutSizingHorizontal: "FILL" }), rect("Box", 210, 0, 50, 50, [rgb("#112233", { opacity: 0.5 })], { layoutSizingHorizontal: "FIXED", layoutSizingVertical: "FIXED", cornerRadius: 25 })]),
    node("FRAME", "Tags", 0, 60, 375, 50, row({ layoutWrap: "WRAP", itemSpacing: 6, counterAxisSpacing: 10 }), [text("a", 0, 0, 10, 20), text("b", 16, 0, 10, 20)]),
    node("FRAME", "Strip", 0, 120, 375, 50, row({ overflowDirection: "HORIZONTAL" }), [text("a", 0, 0, 10, 20)])]));
  assert.equal(body.props.arrange, "spaceBetween"); assert.equal(body.modifier.fill, true); assert.equal(body.props.scroll, undefined);
  const [r, tags, strip] = body.children; assert.deepEqual(r.props, { spacing: 8, align: "center" }); assert.deepEqual(r.modifier, { padding: { horizontal: 4, vertical: 2 }, fillWidth: true }); assert.equal(r.children[0].modifier.weight, 1);
  assert.deepEqual(r.children[1].modifier, { background: "#80112233", radius: "full", width: 50, height: 50 }); assert.deepEqual([tags.type, tags.props], ["flowRow", { spacing: 6, runSpacing: 10 }]); assert.equal(strip.props.scroll, true);
});
test("overlapping parts keep their places, also from the right and the bottom", async () => {
  const { body, find } = await go_(frame("A", 0, 0, 300, 300, {}, [node("FRAME", "Card", 0, 60, 300, 200, {}, [rect("Photo", 0, 0, 300, 200, [{ type: "IMAGE", scaleMode: "FIT", imageHash: "h" }]), rect("Dot", 270, 170, 20, 20, [rgb("#FF0000")], { constraints: { horizontal: "MAX", vertical: "MAX" } })])]));
  const box = find("box")[0]; assert.equal(box.children[1].modifier.align, "bottomEnd"); assert.deepEqual(box.children[1].modifier.offset, { x: -10, y: -10 }); assert.equal(find("image")[0].props.fit, "contain"); assert.equal(find("image")[0].props.alt, "Photo"); assert.ok(body);
});
test("drawings, masks and text with several styles", async () => {
  const r = await go_(frame("A", 0, 0, 300, 300, {}, [heart(10, 60, "#FF0000"), node("GROUP", "Portrait", 10, 100, 80, 80, {}, [node("ELLIPSE", "Mask", 10, 100, 80, 80, { isMask: true }), rect("Me", 10, 100, 80, 80, [{ type: "IMAGE", imageHash: "z" }])]),
    text("Only $5 today", 10, 200, 100, 20, 16, "#000000", { segments: [{ characters: "Only ", fontSize: 16, fontWeight: 400, fills: [rgb("#000000")], textDecoration: "NONE", textCase: "ORIGINAL" }, { characters: "$5 today", fontSize: 16, fontWeight: 700, fills: [rgb("#FF0000")], textDecoration: "UNDERLINE", textCase: "UPPER" }] })]));
  const [c] = r.find("canvas"); assert.deepEqual([c.props.width, c.props.height, c.props.ops[0].fill], [24, 24, "#FF0000"]); assert.match(c.props.ops[0].d, /^M 12 21 L 2 11 C 2 3 12 3 12 8 /);
  assert.equal(r.images.length, 1); assert.ok(r.images[0].node); assert.ok(r.notes.some((n) => n.includes("mask")));
  assert.deepEqual(r.find("richText")[0].props.spans, [{ text: "Only ", color: "#000000", size: 16 }, { text: "$5 TODAY", bold: true, color: "#FF0000", size: 16, underline: true }]);
});
test("all variables become a design system", () => {
  const d = designSystem("Tea shop", [{ name: "Brand/Primary", kind: "COLOR", light: "#0B6E4F", dark: "#7FDBB6" }, { name: "Text/Default/Secondary", kind: "COLOR", light: "#444444", dark: null }, { name: "Radius/Medium", kind: "FLOAT", light: 14 }, { name: "Space/Large", kind: "FLOAT", light: 24 }, { name: "Opacity/Half", kind: "FLOAT", light: 50 }, { name: "Radius/Full", kind: "FLOAT", light: 9999 }]);
  assert.equal(d.weft, "design"); assert.equal(Object.keys(d.theme.light).length, 2); assert.equal(d.theme.light.textSecondary, "#444444"); assert.equal(d.theme.dark.textSecondary, "#444444", "without a dark mode, the light one stays"); assert.deepEqual([d.theme.radius, d.theme.spacing], [{ medium: 14 }, { large: 24 }]);
});
test("variables become the theme, with their dark mode", async () => {
  const brand = rgb("#0B6E4F", { boundVariables: { color: { id: "v1" } } }), r = await go_(frame("A", 0, 0, 300, 300, column({ fills: [rgb("#FFFFFF", { boundVariables: { color: { id: "v2" } } })] }), [text("Hi", 0, 60, 30, 20, 16, brand)]), { variable: async (id) => id === "v1" ? { name: "Color/Brand Main", light: "#0B6E4F", dark: "#7FDBB6" } : { name: "background", light: "#FFFFFF", dark: "#000000" } });
  assert.equal(r.find("text")[0].props.color, "brandMain"); assert.equal(r.document.root.props.color, "background"); assert.deepEqual(r.document.theme.dark, { background: "#000000", brandMain: "#7FDBB6", surface: "#000000", onBackground: "#7FDBB6", onSurface: "#7FDBB6" });
});
// ---- Found with a design made from Figma's Simple Design System ----
test("colors of a design system that all end in Default keep their own names", async () => {
  const VARS = { bg: ["Background/Default/Default", "#FFFFFF", "#1E1E1E"], ink: ["Text/Default/Default", "#1E1E1E", "#FFFFFF"], quiet: ["Text/Default/Secondary", "#757575", "#B3FFFFFF"], soft: ["Background/Default/Secondary", "#F5F5F5", "#2C2C2C"], blue: ["Blue/500", "#0000FF", null], on: ["Text/Brand/On Brand", "#F5F5F5", "#1E1E1E"] };
  const use = (id) => rgb(VARS[id][1], { boundVariables: { color: { id } } });
  const r = await go_(frame("A", 0, 0, 300, 300, column({ fills: [use("bg")] }), [text("Title", 0, 0, 30, 20, 28, use("ink")), text("A much longer line that explains it", 0, 30, 30, 20, 16, use("quiet")), node("FRAME", "Box", 0, 60, 300, 40, column({ fills: [use("soft")] }), [text("x", 0, 0, 9, 9, 16, use("blue")), text("y", 0, 0, 9, 9, 16, use("on"))])]), { variable: async (id) => ({ name: VARS[id][0], light: VARS[id][1], dark: VARS[id][2] }) });
  assert.deepEqual(r.find("text").map((t) => t.props.color), ["text", "textSecondary", "blue500", "onBrand"]); assert.equal(r.document.root.props.color, "background"); assert.equal(r.find("column").at(-1).modifier.background, "backgroundSecondary");
  const { light, dark } = r.document.theme; assert.deepEqual([light.text, dark.text, dark.background, light.onBackground, dark.onBackground], ["#1E1E1E", "#FFFFFF", "#1E1E1E", "#1E1E1E", "#FFFFFF"], "text stays readable in dark mode");
});
test("controls of a kit keep their explanations", async () => {
  const kit = (name, y, children, more = {}) => node("INSTANCE", name, 0, y, 300, 46, column({ ...more }), children), line = { strokes: [rgb("#D9D9D9")] };
  const r = await go_(frame("A", 0, 0, 300, 600, column(), [
    kit("Input Field", 0, [text("Password", 0, 0, 90, 20), text("Use letters and numbers.", 0, 22, 200, 20), node("FRAME", "Input", 0, 44, 300, 40, row(line), [text("At least 8", 12, 10, 90, 20)])]),
    kit("Switch Field", 100, [node("FRAME", "Checkbox and Label", 0, 0, 300, 24, row(), [text("Updates", 0, 0, 90, 20), rect("Switch", 260, 0, 40, 24, [])]), text("We tell you.", 0, 24, 90, 20)], { componentProperties: { "Value Type": { type: "VARIANT", value: "Checked" } } }),
    kit("Checkbox Field", 200, [text("I agree", 28, 0, 90, 20), text("Read them.", 28, 24, 90, 20)], { componentProperties: { "Has Description#1:2": { type: "BOOLEAN", value: true }, "Value Type": { type: "VARIANT", value: "Unchecked" } } }),
    kit("Slider Field", 300, [text("Sugar", 0, 0, 90, 20), rect("Knob Start", 0, 30, 16, 16, []), rect("Knob End", 284, 30, 16, 16, [])]),
    node("FRAME", "Search row", 0, 400, 300, 40, column({ paddingLeft: 20, paddingRight: 20 }), [node("INSTANCE", "Search", 20, 0, 260, 40, row(), [text("Search teas", 0, 0, 90, 20)])]),
    node("FRAME", "Icons", 0, 460, 64, 24, row({ itemSpacing: 16 }), [node("INSTANCE", "Search", 0, 0, 24, 24, {}, [vector("Icon", 0, 0, 24, 24, "M 0 0 L 24 24 Z", "#000000")]), heart(40, 0, "#000000")])]), {});
  assert.deepEqual(r.find("textField")[0].props, { bind: "form.password", label: "Password", placeholder: "At least 8", helper: "Use letters and numbers.", kind: "password" });
  assert.deepEqual([r.find("toggle")[0].props, r.find("checkbox")[0].props, r.find("rangeSlider")[0].props], [{ bind: "form.updates", label: "Updates" }, { bind: "form.iAgree", label: "I agree" }, { bind: "form.sugar", label: "Sugar", min: 0, max: 100 }]);
  assert.deepEqual(r.document.state.form, { password: "", updates: true, iAgree: false, sugar: [0, 100], search: "" });
  assert.deepEqual(r.find("text").map((t) => [t.props.text, t.modifier?.margin]), [["We tell you.", undefined], ["Read them.", { start: 28 }]]);
  assert.equal(r.find("search").length, 1, "an icon named Search is not a field"); assert.deepEqual(r.body.children[4].modifier.padding, { horizontal: 20, vertical: 0 }); assert.equal(r.find("canvas").length, 2, "icons side by side stay apart");
});
test("a screen placed by hand scrolls, also when a sheet covers the edge of a photo", async () => {
  const photo = [{ type: "IMAGE", visible: true, opacity: 1, scaleMode: "FILL", imageHash: "p" }];
  const r = await go_(frame("A", 0, 0, 390, 844, { fills: [rgb("#FFFFFF")] }, [rect("Hero", 0, 0, 390, 320, photo), text("Back", 20, 56, 40, 20, 16, "#000000", { reactions: tap({ type: "BACK" }) }), rect("Sheet", 0, 288, 390, 556, [rgb("#EEEEEE")], { topLeftRadius: 24, topRightRadius: 24, cornerRadius: undefined }),
    text("Chai", 24, 316, 60, 30, 26), text("$3.90", 312, 320, 54, 24, 20), node("GROUP", "Avatar", 24, 452, 48, 48, {}, [node("ELLIPSE", "Mask", 24, 452, 48, 48, { isMask: true }), rect("Me", 24, 452, 48, 48, photo)])]));
  assert.equal(r.body.props.scroll, true); const [hero, sheet] = r.body.children; assert.equal(r.body.children.length, 2); assert.equal(hero.children[0].type, "image"); assert.equal(hero.children[0].modifier.fillWidth, true);
  assert.deepEqual([sheet.modifier.background, sheet.modifier.radius, sheet.modifier.offset, sheet.modifier.fillWidth], ["#EEEEEE", [24, 24, 0, 0], { x: 0, y: -32 }, true]); assert.equal(sheet.children[0].type, "row"); assert.deepEqual(r.images.map((i) => i.key).length, 2, "only the avatar becomes a picture"); assert.equal(r.find("text").length, 3);
});
test("cards share the width, one line stays one line, and hover effects are left out", async () => {
  const card = (n, x, y) => node("INSTANCE", "Tea card", x, y, 167, 60, column({ layoutSizingHorizontal: "FIXED", reactions: [{ trigger: { type: "ON_HOVER" }, actions: [{ type: "NODE", destinationId: "9:9", navigation: "CHANGE_TO" }] }] }), [text(n, 0, 0, 60, 20)]);
  const r = await go_(frame("A", 0, 0, 390, 844, column(), [node("FRAME", "Grid", 0, 0, 390, 200, row({ layoutWrap: "WRAP", itemSpacing: 16, counterAxisSpacing: 20, paddingLeft: 20, paddingRight: 20 }), [card("a", 20, 0), card("b", 203, 0), card("c", 20, 80)]),
    node("FRAME", "Bar", 0, 300, 390, 40, row({ strokes: [rgb("#D9D9D9")], strokeWeight: Symbol("mixed"), strokeTopWeight: 1, strokeRightWeight: 0, strokeBottomWeight: 0, strokeLeftWeight: 0 }), [text("Shop", 0, 0, 40, 20)])]));
  const [grid, bar] = r.body.children; assert.deepEqual(grid.children.map((l) => l.children.map((c) => [c.type, c.modifier.weight, c.modifier.width])), [[["column", 1, undefined], ["column", 1, undefined]], [["column", 1, undefined], ["spacer", 1, undefined]]]);
  assert.deepEqual(bar.children.map((c) => c.type), ["divider", "row"]); assert.equal(bar.children[1].modifier.border, undefined); assert.deepEqual(r.notes, []);
});
test("hidden layers, empty frames and names that look alike", async () => {
  const r = await go_(frame("A", 0, 0, 300, 300, column(), [text("Secret", 0, 0, 10, 10, 16, "#000000", { visible: false }), node("FRAME", "Gap", 0, 0, 300, 24, { layoutSizingHorizontal: "FILL", layoutSizingVertical: "FIXED" }, [])]));
  assert.equal(JSON.stringify(r.document).includes("Secret"), false); assert.equal(r.body.children[0].modifier.height, 24); assert.equal((await go_(frame("B", 0, 0, 10, 10, {}, []))).body.type, "column");
  assert.deepEqual(Object.values(screenIds([{ id: 1, name: "Home" }, { id: 2, name: "home" }, { id: 3, name: "…" }])), ["home", "home-2", "screen"]);
});
test("Figma can read the file", () => { const code = fs.readFileSync(path.join(__dirname, "code.js"), "utf8").replace(/^\/\/.*$/gm, ""); assert.doesNotMatch(code, /\?\.[a-zA-Z([]|\?\?|\{\s*\.\.\./); });
