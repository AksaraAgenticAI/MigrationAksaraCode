const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const root = path.resolve(__dirname, "..");
const read = (file) => fs.readFileSync(path.join(root, file), "utf8");

test("Minor adjustment menu positions are exact", () => {
  const attachments = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AttachmentsPopover.kt");
  assert.ok(attachments.indexOf('AttachmentMenuItem("Plugins"') < attachments.indexOf('AttachmentMenuItem("Photos"'));

  const hub = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraHub.kt");
  assert.ok(hub.indexOf('HubDestination("Play Station"') < hub.indexOf('HubDestination("Image Generation"'));

  const settings = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt");
  const report = settings.indexOf('AksaraSettingsRow("Report a Problem"');
  const about = settings.indexOf('AksaraSettingsRow(uiLabel("About Aksara"');
  assert.ok(report >= 0 && about > report);
});

test("Aksara Linux Settings mirrors Report a Problem before About", () => {
  const linux = read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
  const settingsStart = linux.indexOf('"Settings" -> {');
  const settingsEnd = linux.indexOf('"Account" -> LocalAccountSettings()', settingsStart);
  const settings = linux.slice(settingsStart, settingsEnd);
  assert.ok(settings.indexOf('AksaraSettingsRow("Report a Problem"') < settings.indexOf('AksaraSettingsRow("About Cortex"'));
  assert.match(linux, /"Report a Problem" -> AksaraReportIssuePage\(\)/);
});

test("Customize owns three persistent appearance modes and preserves the original wallpaper", () => {
  const appearance = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt");
  const customize = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraCustomize.kt");
  const wallpaper = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatWallpaper.kt");
  const design = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  assert.match(appearance, /theme:String="default"/);
  assert.match(appearance, /prefs\.getString\("theme","dark"\)/);
  assert.match(appearance, /fun theme\(value:String\)/);
  assert.match(customize, /AksaraCustomizeTitle\("themes"\)/);
  assert.match(customize, /controller\.theme\("light"\)/);
  assert.match(customize, /controller\.theme\("dark"\)/);
  assert.match(wallpaper, /selectedTheme=="light"\)Color\.White else Color\.Black/);
  assert.match(appearance, /val foreground:Color get\(\)=if\(isLight\)Color\.Black else Color\.White/);
  assert.doesNotMatch(design, /Color\(0xffe6c58b\)/);
});

test("Main chat message metadata and icon actions share one bubble", () => {
  const chat = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
  const bubble = chat.slice(chat.indexOf("@Composable fun AksaraChatBubble("), chat.indexOf("/** Restored Aksara identity:"));
  assert.match(bubble, /AksaraGlassSurface[\s\S]*AksaraBrandAvatar[\s\S]*NativeMarkdown[\s\S]*Diterima[\s\S]*ChatBubbleIconAction/);
  for (const icon of ['"copy"', '"repeat"', '"pencil"', '"git-branch"']) assert.ok(bubble.includes('ChatBubbleIconAction(' + icon));
  assert.match(bubble, /color=AksaraUnifiedGlass\.secondary/);
  assert.match(bubble, /Modifier\.size\(40\.dp\)/);
  assert.doesNotMatch(bubble, /AksaraText\(uiLabel\("Copy"/);
  assert.doesNotMatch(bubble, /AksaraText\("Edit",Modifier\.clickable/);
});
\n\ntest("Theme switching restores the original Liquid Glass tokens and keeps foregrounds theme-aware",()=>{\n const appearance=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt");\n const design=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");\n const search=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraGlobalSearchField.kt");\n const hub=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSearchHub.kt");\n assert.match(appearance,/val isDefault:Boolean get\\(\\)=theme=="default"/);\n assert.match(design,/Color\\(0x6B1C2632\\)/);\n assert.match(design,/Color\\(255,247,224,9\\)/);\n assert.match(design,/LiquidGlassRole\\.Modal -> if\\(AksaraThemeState\\.isDefault\\)Color\\(0x650B1722\\)/);\n assert.match(search,/AksaraUnifiedGlass\\.primary/);\n assert.match(hub,/contentColor=AksaraUnifiedGlass\\.primary/);\n});\n