const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const home = path.join(root, 'android-native/integrations');
const read = file => fs.readFileSync(path.join(root, file), 'utf8');
const upstreams = JSON.parse(read('android-native/integrations/upstreams.json'));
const files = dir => fs.readdirSync(dir, {withFileTypes: true}).flatMap(entry =>
  entry.isDirectory() ? files(path.join(dir, entry.name)) : [path.join(dir, entry.name)]);

test('every integrated upstream is pinned to the commit in the registry', () => {
  const registry = read('docs/integrations/UPSTREAM_REGISTRY.md');
  for (const [name, spec] of Object.entries(upstreams)) {
    assert.match(spec.commit, /^[0-9a-f]{40}$/, name);
    const row = registry.split('\n').find(line => line.toLowerCase().includes(`(${spec.repository.toLowerCase()})`));
    assert.ok(row, `${name} has a registry row`);
    assert.ok(row.includes(spec.commit), `${name}: registry and upstreams.json name the same commit`);
    assert.ok(row.trimEnd().endsWith('| Integrated |'), `${name}: registry status`);
  }
});

test('an upstream arrives as a pinned fetch, a patch and an overlay, never as a copy or an APK', () => {
  assert.match(fs.readFileSync(path.join(home, '.gitignore'), 'utf8'), /^checkouts\/$/m);
  for (const file of files(home).filter(file => !file.startsWith(path.join(home, 'checkouts')) && !file.startsWith(path.join(home, 'look/build'))))
    assert.doesNotMatch(file, /\.(apk|aab|aar|so|jar|dex)$/, file);
});

test('patches only target retained upstream files (removals run before patches)', () => {
  for (const name of Object.keys(upstreams)) {
    const folder = path.join(home, name);
    const removalList = path.join(folder, 'removed.txt');
    const patchDir = path.join(folder, 'patches');
    if (!fs.existsSync(removalList) || !fs.existsSync(patchDir)) continue;
    const removed = new Set(fs.readFileSync(removalList, 'utf8').split('\n').filter(Boolean));
    for (const patch of files(patchDir).filter(file => file.endsWith('.patch'))) {
      const diff = fs.readFileSync(patch, 'utf8');
      for (const [, from, to] of diff.matchAll(/^diff --git a\/(\S+) b\/(\S+)$/gm)) {
        assert.ok(!removed.has(from) && !removed.has(to), `${name}: ${path.basename(patch)} targets removed file ${from}`);
      }
    }
  }
});

test('each upstream has its own process and AksaraApplication starts nothing for the others', () => {
  const app = read('android-native/app/src/main/java/my/aksara/nativeapp/AksaraApplication.kt');
  const starts = [...app.matchAll(/(\w+)\.PROCESS -> (\w+)\.start\(this\b/g)];
  assert.ok(starts.length >= 1);
  for (const [, process, started] of starts) assert.equal(process, started);
  assert.match(app, /setDataDirectorySuffix/);
});

test('settings and the app include every pinned upstream', () => {
  const settings = read('android-native/settings.gradle.kts');
  const app = read('android-native/app/build.gradle.kts');
  for (const name of Object.keys(upstreams)) {
    assert.match(settings, new RegExp(`(integrate\\(\\s*"${name}"|include\\(":${name}"\\))`), name);
    assert.match(app, new RegExp(`project\\(":${name}(:app)?"\\)`), name);
  }
});

// The checkouts exist once Gradle settings have run; without them the rules above still hold.
const checkouts = path.join(home, 'checkouts');
const manifest = name => files(path.join(checkouts, name))
  .filter(file => file.endsWith('src/main/AndroidManifest.xml') && !file.includes('/build/'));
for (const name of Object.keys(upstreams)) {
  test(`${name}: every component runs outside Aksara's process and adds no launcher entry`,
    {skip: !fs.existsSync(path.join(checkouts, `${name}.recipe`)) && 'not prepared'}, () => {
      const modules = upstreams[name].modules.map(module => path.join(checkouts, name, module.replaceAll(':', '/')));
      for (const file of manifest(name).filter(file => modules.some(module => file.startsWith(module + '/')))) {
        const xml = fs.readFileSync(file, 'utf8').replace(/<!--[\s\S]*?-->/g, '');
        assert.doesNotMatch(xml, /category\.(LEANBACK_)?LAUNCHER"/, file);
        assert.doesNotMatch(xml, /android:screenOrientation="(portrait|landscape|sensorPortrait|userPortrait)"/, file);
        assert.doesNotMatch(xml, /REQUEST_INSTALL_PACKAGES"\s*\/>/, file);
        for (const [tag] of xml.matchAll(/<(activity|service|receiver|provider)\s[^>]*>/g)) {
          if (/tools:node="(remove|merge)"/.test(tag) || /SystemForegroundService/.test(tag)) continue;
          assert.match(tag, /android:process=":[\w]+"/, `${file}: ${tag.slice(0, 120)}`);
          assert.doesNotMatch(tag, /"androidx\.core\.content\.FileProvider"/, file);
        }
      }
    });
}

test('a reserved upstream name is not used as a product name', () => {
  assert.equal(upstreams.newpipe.rebrand.to, 'Stream');
  assert.match(read('android-native/integrations/concat/patches/0001-run-inside-aksara.patch'), /PRODUCT_NAME = "Editor"/);
});

test('Stream shows the theme, wallpaper and font that are chosen in Aksara', () => {
  const host = read('android-native/app/src/main/java/my/aksara/nativeapp/AksaraApplication.kt');
  assert.equal(host.match(/NewPipeApp\.start\(this/g).length, host.match(/NewPipeApp\.start\(this(?:@AksaraApplication)?,\s*\{\s*integratedLook\(this/g).length);
  const overlay = 'android-native/integrations/newpipe/overlay/app';
  // The drawables are made from their class name in XML, which R8 cannot see.
  assert.match(read(`${overlay}/consumer-rules.pro`), /-keep class org\.schabi\.newpipe\.aksara\.\*Drawable/);
  // Without a constant state Android shares one drawable between all rows, and hands it no theme.
  assert.match(read(`${overlay}/src/main/java/org/schabi/newpipe/aksara/GlassDrawable.kt`), /getConstantState\(\): ConstantState = state/);
  const services = read(`${overlay}/src/main/res/values/colors_services.xml`);
  const accents = new Set([...services.matchAll(/_(?:primary|accent)_color">(#\w+)</g)].map((match) => match[1]));
  // In Light a filled control is the shared cream and its words are the dark ink: no app has a green of its own.
  assert.deepEqual([...accents].sort(), ['#211E1B', '#D1C6B8', '#F4F7FB']);
  assert.ok([...services.matchAll(/light_\w+_primary_color">(#\w+)</g)].every((match) => match[1] === '#D1C6B8'));
  assert.match(read('android-native/integrations/newpipe/patches/0009-light-cream.patch'), /^\+\s*<item name="colorControlActivated">\?attr\/colorAccent</m);
  const warden = read('android-native/integrations/warden/patches/0010-light-cream.patch');
  assert.match(warden, /^\+\s*primary = AksaraPalette\.lightSelectedSurface,\n\+\s*onPrimary = AksaraPalette\.lightPrimary,\n\+\s*accentInk = AksaraPalette\.lightPrimary,/m);
  assert.match(warden, /^\+\s*val control = if \(isDark\) primary else accentInk/m);
});

test('every integrated app wears the one shared Aksara look', () => {
  const host = read('android-native/app/src/main/java/my/aksara/nativeapp/AksaraApplication.kt');
  const apps = { newpipe: 'NewPipeApp', browser: 'BrowserApp', warden: 'WardenApp', concat: 'ConcatApplication', mochy: 'MochyApp' };
  for (const [app, start] of Object.entries(apps)) {
    // Its Gradle file is Aksara's own (overlay) or upstream's with a line added (patch).
    const uses = files(path.join(home, app)).filter((file) => /(build\.gradle(\.kts)?|\.patch)$/.test(file))
      .some((file) => /^\+?\s*(implementation|api)\(?\s*\(?project\(path\s*[:=]\s*["']:look["']\)/m.test(fs.readFileSync(file, 'utf8')));
    assert.ok(uses, `${app} depends on :look`);
    const starts = host.split('\n').filter((line) => line.includes(`${start}.start(`));
    assert.ok(starts.length > 0, app);
    for (const line of starts) assert.match(line, /integratedLook\(/, `${app}: ${line.trim()}`);
  }
});

test('Browser starts empty with Google, and the glass of the Mochy mini player ends where its pill ends', () => {
  const browser = read('android-native/integrations/browser/patches/0001-run-inside-aksara.patch');
  assert.match(browser, /^-.*R\.raw\.default_bookmarks/m);
  assert.doesNotMatch(browser, /^\+.*default_bookmarks/m);
  assert.match(browser, /^\+.*SearchEngineChoice|^\+.*GOOGLE/mi);
  const mochy = read('android-native/integrations/mochy/patches/0007-aksara-look.patch');
  assert.match(mochy, /^\+\s+corner = if \(merged\) 100\.dp else [\w.]*PillCornerRadius/m);
  assert.match(mochy, /^\+.*AksaraSnackbarHost\(/m);
});

test('a song is followed on the clock its player uses, with the time of every word', () => {
  // System.nanoTime stands still while the phone sleeps; a media session counts that time.
  assert.match(read('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/NativeRuntimeOrchestrator.kt'),
    /object AksaraMonotonicClock \{\s+fun nowMillis\(\)=android\.os\.SystemClock\.elapsedRealtime\(\)/);
  const mochy = read('android-native/integrations/mochy/patches/0006-lyrics-for-the-island.patch');
  const bridge = read('android-native/app/src/main/java/my/aksara/nativeapp/feature/dashboard/IntegratedActivity.kt');
  for (const key of ['my.aksara.media.extra.LYRICS_SONG', 'my.aksara.media.extra.LYRICS']) {
    assert.ok(mochy.includes(`"${key}"`) && bridge.includes(`"${key}"`), key);
  }
});


// These regressions came from independently themed integrated screens. Keep the
// source contracts executable even when the CI source-check has not prepared
// Gradle checkouts yet.
test('Browser incognito disables the shared glass only in its private process', () => {
  const patch = read('android-native/integrations/browser/patches/0004-private-window-appearance.patch');
  const layout = read('android-native/integrations/browser/overlay/app/src/main/java/acr/browser/lightning/aksara/BrowserLook.kt');
  const original = read('android-native/integrations/browser/patches/0001-run-inside-aksara.patch');
  assert.match(original, /android:process=":browser_incognito"/);
  assert.match(layout, /Theme\.GLASS -> if \(incognito\) AppTheme\.BLACK else AppTheme\.DARK/);
  assert.match(patch, /AksaraLook\.fixed = incognito[\s\S]*AksaraWindows\(\)\.follow/);
  assert.match(layout, /AksaraLook\.textInkFor\(baseColors\(\)\.surface\)/);
  assert.match(layout, /AksaraLook\.iconInkFor\(baseColors\(\)\.surface\)/);
  // No green of its own: in Light words are the dark ink, and what is filled or on is the shared cream.
  assert.doesNotMatch(layout, /155D55/i);
  assert.match(layout, /lightColors = lightColorScheme\(\s*primary = Color\(0xFF211E1B\)/);
  assert.match(read('android-native/integrations/browser/overlay/app/src/main/java/acr/browser/lightning/aksara/AksaraButton.kt'), /containerColor = scheme\.primaryContainer, contentColor = scheme\.onPrimaryContainer/);
});

test('Stream always follows Aksara global appearance in Material palette', () => {
  const patch = read('android-native/integrations/newpipe/patches/0007-shared-material-appearance.patch');
  const palette = read('android-native/integrations/newpipe/overlay/shared/src/commonMain/kotlin/net/newpipe/app/aksara/Aksara.kt');
  const bridge = read('android-native/integrations/newpipe/overlay/shared/src/androidMain/kotlin/net/newpipe/app/aksara/Aksara.android.kt');
  assert.match(patch, /Stream has no theme of its own; Aksara's global appearance decides/); assert.match(patch, /No Theme selector: Stream follows Aksara global appearance/);
  assert.match(patch, /^\+\s*AksaraLook\.fixed = false$/m);
  assert.doesNotMatch(patch, /fixed = theme !=|THEME_LIGHT -> aksaraLightScheme|THEME_BLACK -> aksaraBlackScheme/);
  assert.doesNotMatch(patch, /^\+.*MODE_NIGHT_FOLLOW_SYSTEM/m);
  assert.match(bridge, /wallpaper\(MaterialTheme\.colorScheme\.background\)/);
  assert.match(palette, /background = HostPalette\.lightBackground/);
  assert.match(palette, /aksaraBlackScheme = aksaraDarkScheme\.copy\([\s\S]*surfaceContainerHigh = Color\(0xFF0B0B0B\)/);
  assert.match(palette, /surfaceTint = Color\.Transparent/);
});
test('Warden Material modals inherit the actual palette not stock M3 colors', () => {
  const patch = read('android-native/integrations/warden/patches/0006-global-material-containers.patch');
  for (const mapping of ['primaryContainer = surfaceVariant','secondaryContainer = surfaceVariant','tertiaryContainer = surfaceVariant','surfaceContainerLowest = flatPage','surfaceContainerLow = surface','surfaceContainer = surface','surfaceContainerHigh = surface','surfaceContainerHighest = surfaceVariant']) {
    assert.ok(patch.split('\n').some(line => line.startsWith('+') && line.includes(mapping)), mapping);
  }
  assert.match(patch, /isDark && !AksaraLook\.usesDarkGlassInk/);
  assert.match(patch, /surfaceTint = androidx\.compose\.ui\.graphics\.Color\.Transparent/);
  const artwork=read('android-native/integrations/warden/patches/0007-report-artwork-ink.patch');
  assert.match(artwork, /^\+.*MaterialIcon\(.*Color\(0xFFF4F7FB\)/m);
});

test('Stream XML bridge and Android Compose use the canonical shared palette', () => {
  const host=read('android-native/integrations/look/src/main/java/my/aksara/look/AksaraLook.kt');
  const xml=read('android-native/integrations/newpipe/patches/0004-aksara-look.patch');
  const bridge=read('android-native/integrations/newpipe/overlay/shared/src/androidMain/kotlin/net/newpipe/app/aksara/Aksara.android.kt');
  const warden=read('android-native/integrations/warden/patches/0008-shared-palette.patch');
  const roles={light_background_color:'lightBackground',light_dialog_background_color:'lightSurface',light_card_item_background_color:'lightSurface',light_card_item_contrast_color:'lightSecondarySurface',dark_dialog_background_color:'darkSecondarySurface',dark_card_item_background_color:'darkSecondarySurface',dark_card_item_contrast_color:'darkSelectedSurface'};
  for(const [name,role] of Object.entries(roles)) {
    const rgb=host.match(new RegExp('val '+role+' = Color\\(0xFF([0-9A-Fa-f]{6})\\)'))?.[1];
    assert.ok(rgb, role);
    assert.ok(xml.includes('name="'+name+'">#'+rgb+'</color>'), name);
    assert.ok(bridge.includes('= AksaraPalette.'+role), role);
    assert.ok(warden.includes('= AksaraPalette.'+role), role);
  }
  assert.match(bridge, /actual val darkBackground: Color get\(\) = AksaraPalette.darkBackground/);
  assert.match(warden, /background = AksaraPalette.darkBackground/);
});
