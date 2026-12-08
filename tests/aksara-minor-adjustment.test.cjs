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

test("Customize exposes three persistent appearance modes and preserves the original wallpaper", () => {
  const appearance = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt");
  const customize = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraCustomize.kt");
  const wallpaper = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatWallpaper.kt");
  const design = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  assert.match(appearance, /theme:String="default"/);
  assert.match(appearance, /prefs\.getString\("theme","default"\)/);
  assert.match(appearance, /setOf\("default","light","dark"\)/);
  assert.match(appearance, /fun reset\(\)\{apply\(AksaraAppearance\(revision=state\.revision\+1\)\)\}/);
  assert.match(customize, /AksaraCustomizeTitle\("themes"\)/);
  assert.match(customize, /AksaraSettingsRow\("Liquid Glass"/);
  assert.doesNotMatch(customize, /AksaraSettingsRow\("Default Liquid Glass"/);
  assert.match(customize, /uiLabel\("Default","Lalai"\)/);
  assert.match(customize, /controller\.theme\("default"\)/);
  assert.match(customize, /controller\.theme\("light"\)/);
  assert.match(customize, /controller\.theme\("dark"\)/);
  assert.match(wallpaper, /selectedTheme=="light"\|\|selectedTheme=="dark"/);
  assert.match(appearance, /val isDefault:Boolean get\(\)=theme=="default"/);
  assert.match(design, /Color\(0x6B1C2632\)/);
  assert.match(design, /Color\(255,247,224,9\)/);
});

test("Main chat message metadata and icon actions share one bubble", () => {
  const chat = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
  const bubble = chat.slice(chat.indexOf("@Composable fun AksaraChatBubble("), chat.indexOf("/** Restored Aksara identity:"));
  assert.match(bubble, /AksaraGlassSurface[\s\S]*AksaraBrandAvatar[\s\S]*NativeMarkdown[\s\S]*Diterima[\s\S]*ChatBubbleIconAction/);
  assert.match(bubble, /ChatBubbleIconAction\("copy","Copy",onCopy,showLabel=true\)/);
  assert.match(bubble, /ChatBubbleIconAction\("repeat","Reuse",onClick=\{onReuse\(message\.text\)\},showLabel=true\)/);
  assert.match(bubble, /ChatBubbleIconAction\("pencil","Edit",onEdit,showLabel=true\)/);
  assert.match(bubble, /ChatBubbleIconAction\("git-branch","Branch",onBranch,showLabel=true\)/);
  assert.match(bubble, /ChatBubbleIconAction\(if\(listening\)"stop" else "speaker",if\(listening\)"Stop" else "Listen",onListen,showLabel=true\)/);
  assert.match(bubble, /ChatBubbleIconAction\("refresh","Regenerate",onRetry,showLabel=true\)/);
  assert.match(bubble, /"aksara-provider-arrow"/);
  assert.match(bubble, /color=AksaraUnifiedGlass\.secondary/);
  assert.doesNotMatch(bubble, /AksaraText\("Edit",Modifier\.clickable/);
});

test("Search and New Chat foregrounds follow the selected theme", () => {
  const search = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraGlobalSearchField.kt");
  const hub = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSearchHub.kt");
  assert.match(search, /AksaraIcon\("search", Modifier\.size\(18\.dp\), AksaraUnifiedGlass\.primary\)/);
  assert.match(search, /AksaraIcon\("close", Modifier\.size\(15\.dp\), AksaraUnifiedGlass\.primary\)/);
  assert.match(hub, /contentColor=AksaraUnifiedGlass\.primary/);
});

test("Theme switching restores original Liquid Glass materials and refreshes theme-bound surfaces", () => {
  const design = read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  const voice = read("android-native/app/src/main/java/my/aksara/nativeapp/feature/voice/VoiceScreen.kt");
  assert.match(design, /remember\(icon,AksaraThemeState\.theme\)/);
  assert.match(design, /LiquidGlassRole\.Modal, LiquidGlassRole\.Floating -> if\(AksaraThemeState\.isDefault\)if\(useShader\)Color\(0x350A1722\) else Color\(0x550A1722\)/);
  assert.match(voice, /remember\(AksaraThemeState\.theme\)/);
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
  const skill=read(base+"feature/chat/OfficialPluginsDialog.kt");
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
  assert.match(focus,/isCrossWindowBlurEnabled/);
  assert.match(focus,/removeCrossWindowBlurEnabledListener/);
  assert.match(focus,/LocalBackdrop provides backdrop/);
  assert.match(report,/AksaraNativeGlassDialog\(onDismissRequest/);
  assert.match(studio,/AksaraNativeGlassDialog\(onDismissRequest/);
  assert.doesNotMatch(overlay,/Triple\("Video","Video"|Triple\("Audio","Audio"/);
  assert.match(provider,/ProviderListIconSize = 23\.dp/);
  assert.match(skill,/OfficialOrganizationMark\(name,Modifier.size\(ProviderListIconSize\)/);
  assert.match(mcp,/McpProviderMark\(entry, Modifier.size\(ProviderListIconSize\)/);
});
