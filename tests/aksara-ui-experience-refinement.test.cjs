const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/main/java/my/aksara/nativeapp/';
const read=p=>fs.readFileSync(root+p,'utf8');
test('access lock has a distinct capture policy and shared selector',()=>{
 const a=read('MainActivity.kt'),s=read('feature/chat/AksaraSettings.kt');
 assert.match(a,/VaultCapturePolicy\.blocks\(vaultLocked\.value,vaultAuthentication\.value,captureOwners\.isNotEmpty\(\)/);
 assert.match(a,/setVaultLocked\(false\);refreshEntryPermissions\(\)/);
 const privacy=read('feature/chat/AksaraPrivacyDataControl.kt');
 assert.match(privacy,/AksaraCompactSelector\(uiLabel\("Access Lock","Kunci Akses"\),listOf\(on,off\),if\(lockedEnabled\)on else off,enabled=enabled&&!authenticating/);
 assert.match(privacy,/activity\.setVaultEnabled\(choice==on\)/);
 assert.doesNotMatch(s,/Lock settings/);
 assert.match(read('feature/chat/AksaraVaultGate.kt'),/ChatWallpaper\(/);
 assert.match(read('feature/chat/PersonalProviderContent.kt'),/ProtectSensitiveCapture\(password&&value.isNotBlank\(\)\)/);
});
test('adaptive rows and memory avoid duplicate surfaces',()=>{
 const p=read('feature/chat/PersonalProviderContent.kt'),s=read('feature/chat/AksaraSettings.kt');
 assert.match(p,/if\(tab=="Adaptive"&&expandedId.isBlank\(\)&&onMode!=null\)/);
 assert.match(p,/AksaraIcon\("gauge",Modifier.size\(ProviderListIconSize\)/);
 assert.doesNotMatch(s,/memory entries/);
 assert.match(read('feature/chat/AksaraMemoryContent.kt'),/memory entries/);
 const audio=read('feature/voice/VoiceAudioPreferences.kt'),selector=read('feature/chat/AksaraModeSegments.kt');
 assert.match(audio,/AksaraCompactSelector\(uiLabel\("Audio Devices","Peranti Audio"\),listOf\("Automatic","Manual"\),if\(manual\)"Manual" else "Automatic"\)/);
 assert.match(audio,/VoiceAudioPreferences\.setManual\(context,choice=="Manual"\);refresh\(\)/);
 assert.match(selector,/if\(expanded&&enabled\)AksaraGlobalSelector\(labels,selected,enabled=enabled,vertical=true\)/);
});
test('shared audio controls preserve explicit consent and observe real audio',()=>{
 const s=read('feature/chat/AksaraScreen.kt'),v=read('feature/chat/VoiceUiFoundation.kt'),n=read('feature/chat/VoiceNotesContent.kt'),r=read('feature/voice/AksaraSpeechInput.kt');
 assert.doesNotMatch(s,/if\(listeningMode\)Row/);
 assert.doesNotMatch(s,/contentDescription="Listening Mode";selected=listeningMode/);
 assert.match(s,/RegisterWorkspaceCancellation\("Reading Mode",listeningMode\)/);
 assert.match(s,/NativeRuntimeBus\.publish\("reading.mode",if\(listeningMode\)"active" else "idle"\)/);
 assert.match(read('feature/chat/AttachmentsPopover.kt'),/AttachmentMenuItem\("Listening Mode","listen","headphones"\)/);
 assert.match(v,/samples.add\(speech.level\)/);
 assert.match(n,/samples.add\(level\)/);
 assert.match(n,/confirmDiscard/);
 assert.match(n,/pauseOrResumeFile/);
 assert.match(r,/allowSystemRecognition:Boolean=false/);
 assert.match(v,/speech.retryWithSystemRecognition\(purpose\)/);
 assert.match(read('feature/chat/LocalConversationTranslation.kt'),/SpeechRecoveryControl\(speech,"translation"\)/);
});
test('global typography and native markdown share one contrast policy',()=>{
 assert.match(read('core/design/AksaraDesign.kt'),/shadow=if\(optical\)adaptiveShadow\(color\) else null/);
 assert.match(read('core/design/FluidityMarkdown.kt'),/AksaraTypography.adaptiveShadow/);
 assert.match(read('core/design/AksaraAppearance.kt'),/sampleWallpaperLuminance\(wallpaper\)/);
 assert.match(read('core/design/AksaraDesign.kt'),/AksaraThemeState.wallpaperLuminance/);
 assert.match(read('feature/chat/MessageListenEngine.kt'),/if\(filePlaybackPaused\)"idle" else "running"/);
});
