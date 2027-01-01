"use strict";
// node --test weft-portal/src/test/browser/design.cjs      Checks how design systems are made and read. Needs no browser.
const { test } = require("node:test"), assert = require("node:assert/strict"), fs = require("node:fs"), path = require("node:path");
const D = new Function(fs.readFileSync(path.join(__dirname, "../../main/resources/weft-portal/design.js"), "utf8") + "; return weftDesign(() => {});")();

test("every pair can be read, from any main color", () => {
  for (const seed of [...D.ready.map((r) => r.seed), "#000000", "#FFFFFF", "#FFFF00", "#00FFFF", "#FF0000", "#808080", "#0000FF"]) { const t = D.from(seed); for (const part of ["light", "dark"]) for (const [a, b, what] of D.PAIRS) { const n = D.contrast(t[part][a], t[part][b]); assert.ok(n >= 4.5, `${seed}, ${part}, ${what}: ${n.toFixed(2)}`); } for (const c of [...Object.values(t.light), ...Object.values(t.dark)]) assert.match(c, /^#[0-9A-F]{6}$/); }
});
test("reads design tokens, with aliases and modes", () => {
  const { theme, notes } = D.read(JSON.stringify({ base: { green: { $type: "color", $value: "#0b6e4f" } }, light: { color: { primary: { $type: "color", $value: "{base.green}" }, border: { $type: "color", $value: "#ccc" } } }, dark: { color: { primary: { $type: "color", $value: "#7fdbb6" } } }, radius: { medium: { $type: "dimension", $value: "14px" } }, spacing: { large: { $type: "dimension", $value: { value: 24, unit: "px" } } }, shadow: { low: { $type: "shadow", $value: {} } } }));
  assert.equal(theme.light.primary, "#0B6E4F"); assert.equal(theme.dark.primary, "#7FDBB6"); assert.equal(theme.light.outline, "#CCCCCC"); assert.deepEqual([theme.radius, theme.spacing], [{ medium: 14 }, { large: 24 }]); assert.match(notes.join(), /1 entry was left out/);
});
test("reads what the plugin for Figma makes, and screens", () => {
  const { designSystem } = require("../../../../figma-plugin/code.js"); const { theme, name } = D.read(designSystem("Shop", [{ name: "Primary", kind: "COLOR", light: "#0B6E4F", dark: "#7FDBB6" }])); assert.deepEqual([name, theme.light.primary, theme.dark.primary], ["Shop", "#0B6E4F", "#7FDBB6"]);
  const whole = D.complete(theme); assert.equal(whole.light.primary, "#0B6E4F"); assert.ok(whole.dark.surface); assert.ok(D.contrast(whole.light.primary, whole.light.onPrimary) >= 4.5);
  assert.throws(() => D.read("{"), /JSON/); assert.throws(() => D.read("{}"), /no colors/); assert.throws(() => D.read("[]"), /no design system/); assert.doesNotThrow(() => { try { D.read(JSON.stringify({ a: { $value: "{b}" }, b: { $value: "{a}" } })); } catch (e) { assert.match(e.message, /no colors/); } }, "aliases in a circle end");
});

test("at least 100 distinct preset themes", () => {
  assert.ok(new Set(D.ready.map(r=>JSON.stringify(r.theme))).size>=100);
});
