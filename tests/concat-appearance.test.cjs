"use strict";
const test = require("node:test"), assert = require("node:assert/strict"), fs = require("node:fs");
const patch = fs.readFileSync("android-native/integrations/concat/patches/0006-global-surface-appearance.patch", "utf8");
const added = patch.split("\n").filter(line => line.startsWith("+") && !line.startsWith("+++")).join("\n");

test("Concat ordinary palette comes from the host rather than the upstream dark editor", () => {
  for (const role of ["pageColor", "surfaceColor", "secondarySurfaceColor", "selectedSurfaceColor", "textInkFor(surface)", "iconInkFor(surface)"]) assert.ok(added.includes("AksaraLook."+role), role);
  assert.match(added, /if \(ConcatColors\.lightSurface\) lightColorScheme\(\) else darkColorScheme\(\)/);
  assert.match(added, /onBackground = ConcatColors\.pageText/);
  assert.match(patch, /^\s+onSurface = ConcatColors\.fg,/m);
  assert.match(added, /surfaceTint = Color\.Transparent/);
  assert.doesNotMatch(added, /val (?:page|launchPanel|launchRaised|panel|fg) = Color\(/);
  assert.match(added, /contrast\(candidate, surface\) >= 4\.5f/);
});
test("Concat ordinary icons, text, system bars and typography refresh with the host", () => {
  assert.match(added, /tint: Color = ConcatColors\.pageIcon/);
  assert.match(added, /val raisedIcon get\(\) = iconFor\(raised\)/);
  assert.match(added, /val raisedText get\(\) = textFor\(raised\)/);
  assert.match(added, /AksaraLook\.current\.headingFont/);
  assert.match(added, /AksaraLook\.current\.font/);
  assert.match(added, /LaunchedEffect\(light\)/);
  assert.match(added, /isAppearanceLightStatusBars = light/);
  assert.match(added, /isAppearanceLightNavigationBars = light/);
});
test("the host theme does not tint Concat media preview and thumbnail metadata", () => {
  assert.match(added, /height\(previewHeight\)\.background\(ConcatColors\.mediaMatte\)/);
  assert.match(added, /val mediaInk = Color\.White/);
  assert.match(added, /drawRect\(ConcatColors\.mediaWell, rect\.topLeft, rect\.size\)/);
  assert.match(added, /ruleStyle\(\) = TextStyle\(color = ConcatColors\.pageDim/);
  assert.match(added, /tint = ConcatColors\.mediaInk/);
  assert.doesNotMatch(added, /KindColors.*=/);
});
