const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const source = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/design/FluidityMarkdown.kt', 'utf8');

test('Main Chat code blocks use the shared Liquid Glass tint used by Cortex, not an opaque slab', () => {
  assert.match(source, /val codeBackground=AksaraUnifiedGlass\.muted\.copy\(alpha=if\(AksaraThemeState\.isLight\)\.16f else \.22f\)/);
  assert.doesNotMatch(source, /0xD0141C24/);
  assert.doesNotMatch(source, /codeBackground=if\(terminalOutput\)/);
});

test('code blocks keep monospace, horizontal scroll, language label and Copy', () => {
  assert.match(source, /horizontalScroll\(rememberScrollState\(\)\)\)\{\s*AksaraText\(part\.text,[^\n]*family=FluidityTypography\.mono\)/);
  assert.match(source, /AksaraText\(part\.language,/);
  assert.match(source, /uiLabel\("Copy","Salin"\)/);
});
