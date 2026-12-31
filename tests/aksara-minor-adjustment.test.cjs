const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const root = path.resolve(__dirname, "..");
const read = (file) => fs.readFileSync(path.join(root, file), "utf8");

test("Minor adjustment menu positions are exact", () => {
  const attachments = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AttachmentsPopover.kt");
  const rootMenu=attachments.slice(attachments.indexOf('internal val attachmentMenuItems'),attachments.indexOf('internal fun AttachmentsPopover'));
  assert.deepEqual([...rootMenu.matchAll(/AttachmentMenuItem\("([^"]+)"/g)].map(m=>m[1]),['Camera','Photos','Documents','Connector','Web Search','Smart Clipboard']);

  const settings = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt");
  const report = settings.indexOf('AksaraSettingsRow(uiLabel("Report a Problem","Laporkan Masalah")');
  const about = settings.indexOf('AksaraSettingsRow(uiLabel("About"');
  assert.ok(about >= 0 && report > about);
});

test("Aksara Linux Settings mirrors Report a Problem after About", () => {
  const linux = require("./lib/ui-source.cjs").cortexWorkspace();
  const settingsStart = linux.indexOf('CortexDialogState.SettingsMenu() {');
  const settingsEnd = linux.indexOf('private fun CortexAbout(', settingsStart);
  assert.ok(settingsStart>0&&settingsEnd>settingsStart);
  const settings = linux.slice(settingsStart, settingsEnd);
  const report = settings.indexOf('AksaraSettingsRow(uiLabel("Report a Problem"');
  const about = settings.indexOf('AksaraSettingsRow(uiLabel("About","Tentang"');
  assert.ok(about >= 0 && report > about);
  assert.match(linux, /"Report a Problem" -> AksaraReportIssuePage\(\)/);
});

test("Customize exposes three persistent appearance modes and preserves the original wallpaper", () => {
  const appearance = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt");
  const customize = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraCustomize.kt");
  const wallpaper = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatWallpaper.kt");
  const design = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  assert.match(appearance, /defaultAppearanceTheme="light"/);
  assert.match(appearance, /theme:String=defaultAppearanceTheme/);
  assert.match(appearance, /theme=resolvedAppearanceTheme\(prefs\.getString\("theme",null\)\)/);
  const snapshot = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AppearanceSnapshotProvider.kt");
  assert.match(snapshot, /theme=resolvedAppearanceTheme\(values\["theme"\] as\? String\)/);
  assert.match(customize, /automaticSwatch=if\(AksaraThemeState\.foreground==Color\.White\)"F4F7FB" else "000000"/);
  assert.match(appearance, /setOf\("default","light","dark"\)/);
  assert.match(appearance, /fun reset\(\)\{apply\(AksaraAppearance\(revision=state\.revision\+1\)\)\}/);
  assert.match(customize, /AksaraCustomizeTitle\("themes"\)/);
  assert.match(customize, /listOf\("default" to "Liquid Glass","light" to "Light Mode","dark" to "Dark Mode"\)\.forEach/);
  assert.match(customize, /ThemeCard\(id,title,[^\n]*\{controller\.theme\(id\)\}/);
  assert.doesNotMatch(customize, /"Default Liquid Glass"/);
  assert.match(wallpaper, /theme=="light"\s*\|\|\s*theme=="dark"/);
  assert.match(appearance, /val isDefault:Boolean get\(\)=theme=="default"/);
  assert.match(design, /chatBubble get\(\)=when \{AksaraThemeState\.isDefault->Color\(0x1AFFFFFF\)/);
  assert.match(design, /Color\(255,247,224,9\)/);
});

test("Main chat uses a contextual menu and retains provider provenance", () => {
  const chat = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
  const bubble = chat.slice(chat.indexOf("@Composable fun AksaraChatBubble("), chat.indexOf("/** Restored Aksara identity:"));
  assert.match(bubble, /MessageSurface\(ai,[\s\S]*if\(!ai\) \{[\s\S]*LocalAccountAvatar[\s\S]*NativeMarkdown/);
  assert.doesNotMatch(bubble,/AksaraBrandAvatar\(/);
  const inspector=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraIntelligenceInspector.kt");
  assert.match(inspector,/answer\.provider\?\.let/);
  for (const label of ["Copy","Reuse","Edit","Listen","Regenerate","Details","Delete"]) assert.ok(bubble.includes('"' + label + '"'),label);
  assert.doesNotMatch(bubble,/MessageContextAction\("Branch"/);
  // Only the user's message has a bubble; a reply lies on the wallpaper with its own letter shadow.
  assert.match(chat, /if\(ai\)CompositionLocalProvider\(LocalOpenText provides true\)\{Box\(modifier\)\{content\(\)\}\}\s*else AksaraGlassSurface\(modifier,radius=22\.dp,role=LiquidGlassRole\.Bubble/);
  assert.match(bubble, /val messageLongPress:\(\(\)->Unit\)\?=if\(onMenu!=null&&actions\.isNotEmpty\(\)\)\(\{onMenu\(actions\)\}\) else null/);
  assert.match(bubble, /onLongClick=messageLongPress/);
  assert.match(bubble, /NativeMarkdown\(displayText,Modifier\.fillMaxWidth\(\),growing=message\.incomplete,onMessageLongPress=messageLongPress,preferPieces=watchedPieces\)/);
  // Both the optimized and canonical paths retain the same message long-press menu.
  assert.match(bubble, /if\(streamingPieces!=null\)\{\s*StreamingMarkdownPieces\(streamingPieces,Modifier\.fillMaxWidth\(\),onMessageLongPress=messageLongPress\)/);
  assert.match(chat, /val message=if\(streamingPieces!=null\)checkNotNull\(chunks\)\.metadata else if\(settled\.incomplete\)growingReply\(settled\.id\)\?:settled else settled/);
  assert.match(bubble, /MessageContextAction\("Select text","file-text",onSelectText\)/);
  assert.match(chat, /overlay=="message-select-text"/);
  const markdown=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/FluidityMarkdown.kt");
  assert.match(markdown,/val selectable=onMessageLongPress==null/);
  assert.match(markdown,/setOnLongClickListener\{onMessageLongPress\(\);true\}/);
  assert.match(markdown,/if\(onMessageLongPress==null\)SelectionContainer\{codeContent\(\)\} else codeContent\(\)/);
  assert.doesNotMatch(bubble, /"aksara-provider-arrow"/);
  assert.doesNotMatch(bubble, /ChatBubbleIconAction|Diterima|Dihantar/);
  assert.match(chat, /MessageContextDialog\(messageActions/);
});

test("Search and New Chat foregrounds follow the selected theme", () => {
  const search = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraGlobalSearchField.kt");
  const dashboard = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/dashboard/DashboardPanel.kt");
  assert.match(search, /AksaraIcon\("search", Modifier\.size\(18\.dp\), AksaraUnifiedGlass\.primary\)/);
  assert.match(search, /AksaraIcon\("close", Modifier\.size\(15\.dp\), AksaraUnifiedGlass\.primary\)/);
  assert.match(dashboard, /contentColor=AksaraUnifiedGlass\.primary/);
});

test("Theme switching restores original Liquid Glass materials and refreshes theme-bound surfaces", () => {
  const design = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  const voice = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/voice/VoiceScreen.kt");
  assert.match(design, /remember\(icon,AksaraThemeState\.theme\)/);
  assert.match(design, /LiquidGlassRole\.Modal -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=AksaraGlassTokens\.modalFlatOpacity\)\s+LiquidGlassRole\.Floating -> AksaraGlassTokens\.floatingSurfaceTone/);
  assert.match(design,/floatingSurfaceTone get\(\) = if\(AksaraThemeState\.isDefault\)wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=\.94f\)/);
  assert.match(voice, /ChatWallpaper\(Modifier\.fillMaxSize\(\)\.hazeSource\(voiceBackdrop\)\)/);
  assert.match(voice, /val voiceScene=if\(flatTheme\) flatVoiceScene else voiceBackdrop/);
  assert.doesNotMatch(voice, /voiceGlassStyle/);
  const wallpaper = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatWallpaper.kt");
  assert.match(wallpaper,/if\(theme=="light"\)AksaraVisualPolicy\.lightBackground else Color\.Black/);
});

test("Default optical glass removes hard white rim while preserving optional edges", () => {
  const design = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  assert.match(design, /else if\(optical && accent == null\) null/);
  assert.match(design, /if\(selected != null\) Modifier\.border/);
  assert.match(design, /Default Liquid Glass stays borderless at the optical rim/);
});
test("Attachment actions launch the matching Android media picker", () => {
  const screen = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
  const policy = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AttachmentSendPolicy.kt");
  assert.match(screen, /PickMultipleVisualMedia\(\)/);
  assert.match(screen, /PickVisualMedia\.ImageAndVideo/);
  assert.match(screen, /PickVisualMedia\.VideoOnly/);
  assert.match(screen, /GetMultipleContents\(\)/);
  assert.match(screen, /audioPicker\.launch\("audio\/\*"\)/);
  assert.match(screen, /OpenMultipleDocuments\(\)/);
  assert.match(screen, /onPickAttachment = ::launchAttachmentPicker/);
  assert.match(policy, /"Dokumen" -> arrayOf\(\s*"audio\/\*"/);
  assert.match(policy, /enum class PickerRoute \{ Photos, Videos, Audio, Documents \}/);
});


test("Modal Focus covers workspace, Dashboard, Voice and native approval windows",()=>{
  const base="android-native/app/src/main/java/my/aksara/nativeapp/";
  const screen=read(base+"feature/chat/AksaraScreen.kt");
  const voice=read(base+"feature/voice/VoiceScreen.kt");
  const focus=read(base+"core/design/AksaraNativeGlassDialog.kt");
  const overlay=read(base+"feature/chat/AksaraOverlay.kt");
  const report=read(base+"feature/chat/AksaraReportIssue.kt");
  const studio=read(base+"feature/studio/StudioWorkspace.kt");
  const provider=read(base+"feature/chat/ProviderBrandIcon.kt");
  const mcp=read(base+"feature/chat/McpAdaptiveContent.kt");
  assert.match(screen,/AksaraModalFocusLayer\(todayBackdrop,dashboardFocus/);
  assert.match(screen,/val todayBackdrop=if\(flatTheme\) flatTodayBackdrop else workspaceBackdrop/);
  assert.match(screen,/aksaraModalForeground\(dashboardFocusVisible && !flatTheme\)/);
  assert.match(screen,/flatTheme && dashboardFocusVisible\) Modifier.hazeSource\(todayBackdrop/);
  assert.match(screen,/AksaraNativeGlassDialog\(onDismissRequest = \{ vm.resolveMcpApproval\(proposal.id, false\)/);
  assert.match(screen,/AksaraNativeGlassDialog\(onDismissRequest=\{cancelPendingAttachments\(\)\}/);
  assert.match(screen,/remoteApproved=true/);
  assert.match(voice,/val voiceScene=if\(flatTheme\) flatVoiceScene else voiceBackdrop/);
  assert.match(voice,/aksaraModalForeground\(/);
  assert.match(voice,/if\(flatTheme && .*Modifier.hazeSource\(voiceScene\)/);
  assert.match(voice,/AksaraModalFocusLayer\(voiceScene,voiceFocus/);
  assert.match(focus,/FLAG_BLUR_BEHIND/);
  assert.match(focus,/clearFlags\(WindowManager.LayoutParams.FLAG_BLUR_BEHIND\)/);
  assert.doesNotMatch(focus,/addFlags\(WindowManager.LayoutParams.FLAG_BLUR_BEHIND\)/);
  assert.match(screen,/AksaraRegisteredModalHost\(modalRegistry,workspaceBackdrop,registeredFocus\)/);
  assert.match(focus,/LocalBackdrop provides backdrop/);
  assert.match(report,/AksaraConfirmDialog\("Public report"/);
  assert.match(read(base+"feature/chat/AksaraSettings.kt"),/fun AksaraConfirmDialog\([^\n]*\n\s*AksaraNativeGlassDialog\(onDismissRequest=onDismiss\)/);
  assert.doesNotMatch(read(base+"feature/chat/AksaraSettings.kt"),/AlertDialog\(/);
  assert.match(studio,/AksaraNativeGlassDialog\(onDismissRequest/);
  assert.doesNotMatch(overlay,/Triple\("Video","Video"|Triple\("Audio","Audio"/);
  assert.match(provider,/ProviderListIconSize = 23\.dp/);
  assert.match(mcp,/McpProviderMark\(entry, Modifier.size\(ProviderListIconSize\)/);
});
