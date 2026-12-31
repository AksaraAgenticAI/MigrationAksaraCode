'use strict';
const { readFileSync } = require('node:fs');
const { test } = require('node:test');
const assert = require('node:assert/strict');
const patch = readFileSync('android-native/integrations/mochy/patches/0010-global-appearance-surfaces.patch','utf8');
const changes = patch.split(/^diff --git /m).slice(1);
function plus(file) {
  const part=changes.find(p=>p.split('\n')[0].endsWith('/'+file));
  assert.ok(part, file+' missing from actual pinned upstream patch');
  return part.split('\n').filter(l=>l.startsWith('+')&&!l.startsWith('+++')).join('\n');
}
test('Mochy ordinary materials use hosted surfaces and matched ink, not upstream white/grey Material defaults',()=>{
  const look=plus('LookTheme.kt'), material=plus('Theme.kt');
  for(const role of ['pageColor','surfaceColor','secondarySurfaceColor','selectedSurfaceColor'])assert.ok(look.includes('AksaraLook.'+role));
  for(const role of ['background=paper','surface=sheet','surfaceVariant=raised','surfaceContainerHighest=raised','onSurfaceVariant=AksaraLook.textInkFor(base.surfaceVariant)'])assert.ok(material.includes(role));
});
test('Mochy flat chrome no longer tints nav and player against incompatible artwork, and optical branch survives',()=>{
  const chrome=plus('FrostedGlass.kt');
  assert.match(chrome,/if \(LookTheme\.hostFlat\)/);
  assert.match(chrome,/background\(LookTheme\.chromeSurface\)/);
  assert.match(chrome,/aksaraGlass\(corner, LookTheme\.chromeSurface\)/);
  assert.match(plus('MainActivity.kt'),/val mediaStatus = fullPlayer/);
  assert.match(plus('MorphingCover.kt'),/LookTheme\.mediaSurface/);
});
test('Mochy library/search chips and profile labels use the same surface/ink contract',()=>{
  assert.match(plus('LibraryTabs.kt'),/LookTheme\.selectedSurface/);
  assert.match(plus('LibraryTabs.kt'),/AksaraLook\.textInkFor/);
  assert.match(plus('SearchDesign.kt'),/AksaraLook\.textInkFor\(LookTheme\.selectedSurface\)/);
  assert.match(plus('ProfileScreen.kt'),/aksaraWallpaper\(LookTheme\.pageSurface\)/);
  assert.match(plus('ProfileScreen.kt'),/PageTitleCache\.current\(\)\.copy\(color = LookTheme\.ordinaryText/);
  assert.match(plus('HomeScreen.kt'),/LookTheme\.mediaIcon\(\).*LookTheme\.ordinaryIcon/);
});
