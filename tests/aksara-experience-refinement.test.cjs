const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/main/';
const read=p=>fs.readFileSync(root+p,'utf8');
const chat='java/my/aksara/nativeapp/feature/chat/';
test('philosophy catalog ships 300 offline Malay love quotations with primary texts and stable legacy IDs',()=>{
 const raw=read('assets/philosophy-journey.json');
 const rows=JSON.parse(raw);
 const love=rows.filter(q=>q.category==='Philosophy of Love');
 const other=rows.filter(q=>q.category!=='Philosophy of Love');
 assert.equal(love.length,300);
 assert.deepEqual(rows.flatMap((q,i)=>q.category==='Philosophy of Love'?[i]:[]),[...Array.from({length:211},(_,i)=>i+100),...Array.from({length:89},(_,i)=>511+i)]);
 const hash=value=>require('node:crypto').createHash('sha256').update(JSON.stringify(value)).digest('hex');
 // Preserve the original sources in place, including for adjusted verse boundaries.
 assert.equal(hash(love.slice(0,211).map(({author,work,url,category})=>({author,work,url,category}))),'255d4ff3dc9282442d6caa6faca81044ac989044717017b234961034be0ed9fe');
 assert.equal(hash(love),'4903bacf27e754bd75d05a269ececc120d594f303c850fe695c2bc5d8a924dfa');
 const loveBlocks=[...raw.matchAll(/^  \{\n[\s\S]*?^  \}/gm)].map(m=>m[0]).filter(v=>v.includes('"category": "Philosophy of Love"'));
 assert.equal(loveBlocks.length,300);
 assert.equal(require('node:crypto').createHash('sha256').update(loveBlocks.join('\n')).digest('hex'),'327ecd0aaaf89e02801671b6228cf4cc2ef99d9cda366f5cc31196ed4814b940');
 assert.equal(rows.length,780);
 assert.equal(other.length,480);
 assert.deepEqual(Object.fromEntries([...new Set(other.map(q=>q.category))].map(k=>[k,other.filter(q=>q.category===k).length])),{'Stoicism':85,'Classical Philosophy':75,'Existentialism':85,'Absurdism':70,'Eastern Philosophy':85,'Modern Philosophy':80});
 // New rows append after all 600 legacy IDs. Rewording does not change legacy metadata.
 assert.equal(hash(rows.slice(0,600).filter(q=>q.category!=='Philosophy of Love').map(({translation,...metadata})=>metadata)),'ef54edc4739702c20e68363fd7553fbd1dded0b4a6a47401f63133bb0bc98cd0');
 assert.equal(rows[0].translation,'Hidup yang kita tak pernah renung tak layak dijalani.');
 const added=rows.slice(600);
 assert.equal(added.length,180);
 assert.deepEqual(Object.fromEntries([...new Set(added.map(q=>q.category))].map(k=>[k,added.filter(q=>q.category===k).length])),{'Stoicism':30,'Classical Philosophy':30,'Existentialism':30,'Absurdism':30,'Eastern Philosophy':30,'Modern Philosophy':30});
 assert.equal(new Set(added.map(q=>q.original)).size,180);
 for(const q of added){
  assert.ok(q.original.trim()&&q.original!==q.translation&&q.section.trim());
  assert.equal(q.rights,'Public domain (US)');
  assert.match(q.url,/^https:\/\/www\.gutenberg\.org\/ebooks\/(11|12|2017|2680|3800|8438|22367|52881)$/);
 }
 const key=s=>s.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]/gu,'');
 assert.equal(new Set(rows.map(q=>key(q.translation))).size,rows.length);
 for(const q of rows){assert.ok(q.author&&q.work&&q.translation);assert.match(q.url,/^https:\/\//);}
 const authors={
  '158':['Jane Austen'],'1342':['Jane Austen'],'1260':['Charlotte Brontë'],'105':['Jane Austen'],'768':['Emily Brontë'],'1041':['William Shakespeare'],'1279':['Robert Burns'],
  '2002':['Elizabeth Barrett Browning'],'3692':['Dante Gabriel Rossetti'],
  '15448':['Michael Drayton','Bartholomew Griffin'],'16950':['Christina Rossetti'],'18842':['Samuel Daniel']
 };
 assert.equal(new Set(love.map(q=>key(q.original))).size,300);
 assert.equal(love.filter(q=>q.url.startsWith("https://shakespeare.mit.edu/")).length,72);
 for(const q of love){
  assert.deepEqual(Object.keys(q),['author','work','section','url','translation','category','original','rights']);
  assert.ok(q.original.trim()&&q.original!==q.translation);
  assert.equal(q.rights,'Public domain (US)');
  const m=q.url.match(/^https:\/\/www\.gutenberg\.org\/ebooks\/(\d+)$/);
  if(m)assert.ok(authors[m[1]]?.includes(q.author));
  else {
   assert.equal(q.author,'William Shakespeare');
   assert.match(q.url,/^https:\/\/shakespeare\.mit\.edu\/(romeo_juliet|much_ado|twelfth_night|midsummer|asyoulikeit|merchant)\/full\.html#/);
   assert.equal(q.url.split('#')[1],q.section.slice(4).split('–')[0]);
  }
  assert.ok(q.section.trim().length>0&&q.translation.length<=520);
 }
 assert.ok(new Set(love.map(q=>q.author)).size>=10);
 assert.ok(love.some(q=>q.author==='Jane Austen'&&q.translation==='Kau menusuk jiwaku. Separuh diriku dalam seksa, separuh lagi penuh harapan.'));
 assert.ok(love.some(q=>q.author==='Michael Drayton'&&q.work.endsWith('Sonnet LXI')&&q.translation.startsWith("Kalau dah tak ada jalan lain, mari kita bercium dan berpisah.")));
});
test('quote selection creates assistant-only local receipt and retains session boundary',()=>{
 const vm=read(chat+'ChatViewModel.kt');
 const branch=vm.slice(vm.indexOf('if(quoteOnly){'),vm.indexOf('val corrected = LocalReasoningEngine.correctionQuery'));
 assert.match(branch,/Message\(UUID\.randomUUID\(\)\.toString\(\),"assistant",quote\.answer/);
 assert.doesNotMatch(branch,/"user"|\.send\(/);
 assert.match(branch,/sessionStarts=if\(prior\.isEmpty\(\)\)/);
 assert.match(branch,/persistArchive\(\)/);
 assert.match(vm,/target\.model=="local-philosophy-quote"/);
});
test('existing Adaptive selector is shared with memory and voice',()=>{
 const selector=read(chat+'AksaraModeSegments.kt'),settings=read(chat+'AksaraSettings.kt');
 assert.match(selector,/AksaraGlobalSelector\(labels,selected,enabled/);
 assert.match(settings,/AksaraGlobalSelector\(listOf\(on,off\),if\(state\.memoryEnabled\)/);
 assert.doesNotMatch(settings,/AksaraGlobalSelector\(VoiceLanguageStyles/);
 const voice=read(chat+"../voice/VoiceScreen.kt");
 assert.doesNotMatch(voice,/AksaraGlobalSelector\(VoicePersonalities/);
 assert.match(voice,/AksaraText\("Sara",Modifier.fillMaxWidth\(\)/);
 assert.match(voice,/AksaraGlobalSelector\(VoiceSpokenLanguages\.map\{spokenLanguageLabels\.getValue\(it\)\},spokenLanguageLabels\.getValue\(restoreVoiceSpokenLanguage\(spokenLanguage\)\),vertical=true\)/);
 const voiceOwner=read(chat+"../voice/VoiceContent.kt");
 assert.match(voiceOwner,/VoicePersonalities=listOf\("Sara"\)/);
 assert.match(voiceOwner,/VoiceSpokenLanguages=listOf\("auto","ms-MY","en"\)/);
 assert.match(voiceOwner,/voiceSpokenLanguageInstruction\(spokenLanguage\)/);
 assert.match(voiceOwner,/putString\("spoken_language",next\)/);
 assert.doesNotMatch(settings,/import .*VoiceLanguageStyles/);
});

test('specialized selectors share selection styles and retain disabled options',()=>{
 const selector=read(chat+'AksaraModeSegments.kt');
 assert.match(selector,/optionEnabled\(label\)/);
 assert.match(selector,/aksaraGlobalSelectionRow/);
 assert.match(read('java/my/aksara/nativeapp/feature/studio/StudioWorkspace.kt'),/optionEnabled=\{model=="klein"\|\|it=="1:1"\}/);
 assert.match(read('java/my/aksara/nativeapp/feature/today/TutorialTools.kt'),/AksaraGlobalSelector\(options,selected/);
 assert.match(read('java/my/aksara/nativeapp/feature/tools/NativeToolsContent.kt'),/AksaraGlobalSelector\(tabs.map/);
 const cortex=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt','utf8');
 assert.match(cortex,/AksaraGlobalSelector\(choices,selected,vertical=true\)/);
 assert.match(cortex,/controller.settings\(slot,workspace,mode,model,provider,session\)/);
});

test('smart composer shares one editor, conditionally expands, and preserves canonical mode IDs',()=>{
 const screen=read(chat+'AksaraScreen.kt'),layout=read(chat+'AdaptiveComposerLayout.kt'),thinking=read(chat+'NativeThinkingContent.kt');
 const composer=screen.slice(screen.indexOf('testTagCompat("composer-form")'),screen.indexOf('AksaraModalFocusLayer(scene,modalFocus'));
 assert.equal((composer.match(/BasicTextField\(/g)||[]).length,1);
 assert.match(screen,/composerExpanded=screenActive&&\(composerFocused\|\|imeOpen\|\|draft.isNotEmpty\(\)/);
 assert.match(composer,/forceExpanded=composerExpanded/);
 assert.match(composer,/if\(draft.isNotBlank\(\)\|\|hasAttachments\) ReactiveSendButton/);
 assert.doesNotMatch(composer,/ReactiveThinkingButton\(/);
 assert.match(layout,/currentExpansion.value \?:/);
 assert.match(thinking,/thinkingModeIds=listOf\("cahaya","adaptive","gelap"\)/);
 assert.match(thinking,/"cahaya"->"Quick Thinking";"gelap"->"Deep Reasoning";else->"Autonomous"/);
 assert.match(thinking,/aksaraAttachmentEntrance\(/);
 assert.match(thinking,/ThinkingModeSelector\(state\.mode,!state\.busy,onMode\)/);
});

test('Global Search UI law enforces one fixed New Chat geometry and centered Search placeholder',()=>{
 const base='java/my/aksara/nativeapp/';
 const component=read(base+'core/design/AksaraGlobalSearchField.kt');
 assert.match(component,/\.height\(52\.dp\)/);
 assert.match(component,/AksaraIcon\("search", Modifier.size\(18\.dp\)/);
 assert.match(component,/AksaraText\("Search",Modifier.align\(Alignment.Center\)/);
 assert.match(component,/else Spacer\(Modifier.size\(18\.dp\)\)/);
 assert.doesNotMatch(component,/placeholder:|height: Dp/);
 for(const file of ['chat/AksaraSearchHub.kt','chat/QuoteFilsafatLibrary.kt','chat/OfficialPluginsDialog.kt','chat/AksaraNativeCapabilities.kt','chat/AksaraOverlay.kt','library/LibraryContent.kt','studio/StudioWorkspace.kt','today/TutorialScreen.kt','today/TodayMap.kt','today/TodayDetailWindows.kt']){
  assert.match(read(base+'feature/'+file),/AksaraGlobalSearchField\(/,file);
 }
 const music=read(base+'feature/chat/AksaraMediaModules.kt');
 assert.match(music.slice(music.indexOf('private fun AksaraMusicPlayer'),music.indexOf('private fun rememberAksaraMediaController')),/AksaraGlobalSearchField\(discoveryQuery/);
 const artifact=read(base+'core/storage/ArtifactPreviewWidgets.kt');
 assert.equal((artifact.match(/AksaraGlobalSearchField\(/g)||[]).length,2);
 const cortex=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt','utf8');
 assert.match(cortex,/AksaraGlobalSearchField\(/);
 assert.doesNotMatch(cortex,/Text\(tutorial\.level/);
 function audit(dir){
  for(const entry of fs.readdirSync(dir,{withFileTypes:true})){
   const path=dir+'/'+entry.name;
   if(entry.isDirectory())audit(path);
   else if(entry.name.endsWith('.kt'))assert.doesNotMatch(fs.readFileSync(path,'utf8'),/(?:BasicTextField|OutlinedTextField|TextField)\(\s*(?:value\s*=\s*)?(?:query|search|searchTerm)\s*,/,path);
  }
 }
 audit('android-native/app/src/main/java');
 audit('android-native/app/src/cortex/java');
});
test('Thinking uses one shared provider panel, nested mode selection and wallpaper focus',()=>{
 const thinking=read(chat+'NativeThinkingContent.kt'),screen=read(chat+'AksaraScreen.kt');
 const popup=thinking.slice(thinking.indexOf('fun ComposerThinkingPopover'));
 assert.equal((popup.match(/AksaraGlassSurface\(/g)||[]).length,1);
 assert.match(popup,/AksaraDialogHeader\("AI Models",onBack=/);
 const access=read(chat+"PersonalProviderContent.kt");
 assert.match(access,/expandedId==AdaptiveMenuRoutes.THINKING/);
 assert.match(access,/ThinkingModeSelector\(state.mode,!state.busy\)/);
 assert.match(access,/onMode\(id\)\s*onExpandedChange\(""\)/);
 assert.match(popup,/AdaptiveAccessContent\(state,onRefresh,expandedId/);
 assert.match(thinking,/AksaraText\(thinkingModeDescription\(id\),size=12f,line=16f,color=AksaraUnifiedGlass.secondary\)/);
 assert.match(thinking,/if\(active==index\) AksaraText\(uiLabel\("Selected","Dipilih"\).*color=tint\)/);
 assert.match(thinking,/@Composable internal fun thinkingModeDescription/);
 assert.match(thinking,/thinkingModeIds\.forEachIndexed/);
 assert.doesNotMatch(thinking,/AksaraGlobalSelector|textOnly/);
 assert.match(screen,/aksaraModalFocusProgress\(composerThinkingOpen\)/);
 assert.match(screen,/AksaraModalFocusLayer\(scene,thinkingFocus,Modifier.fillMaxSize\(\)\)/);
 assert.match(screen,/aksaraModalForeground\(\(focusVisible\|\|thinkingFocusVisible\) && !flatTheme\)/);
 // The popover is now anchored by its own IME-aware bottom-aligned layout.
 // Do not require obsolete per-frame coordinate writes from the message list.
 assert.doesNotMatch(screen,/thinkingAnchorBottom|thinkingRootTop/);
 assert.match(screen,/BoxWithConstraints\(Modifier.fillMaxSize\(\).imePadding\(\)\)/);
 assert.match(screen,/Column\(Modifier\.align\(Alignment\.BottomCenter\)\.fillMaxWidth\(\)\.heightIn\(max=\(maxHeight-margins\.top-margins\.bottom\)/);
 assert.match(screen,/ComposerThinkingPopover\(state,onRefresh/);
});
test('Approved UI label removals and compact voice selectors remain enforced',()=>{
 const quote=read(chat+'QuoteFilsafatLibrary.kt'),settings=read(chat+'AksaraSettings.kt');
 assert.doesNotMatch(quote,/groups\.getValue\(name\)\.size|quotes\.orEmpty\(\)\.size\} Quotes/);
 assert.match(quote,/AksaraButton\(name,\{category=name\}/);
 assert.doesNotMatch(settings,/SettingsLabel\(uiLabel\("Memory","Memori"\)\)/);
 for(const label of ['Captions','Microphone Mode']){
  assert.ok(settings.includes('AksaraCompactSelector(uiLabel("'+label+'"'),label);
 }
 assert.match(settings,/AksaraCompactSelector\(uiLabel\("Captions","Kapsyen"\),listOf\("On","Off"\),if\(captions\)"On" else "Off"\)/);
 assert.match(settings,/preferences\.edit\(\)\.putBoolean\("captions_visible",captions\)\.apply\(\)/);
 assert.match(settings,/preferences\.edit\(\)\.putBoolean\("push_to_talk",pushToTalk\)\.apply\(\)/);
 assert.doesNotMatch(settings,/SettingsLabel\(uiLabel\("(Captions|Microphone Mode)"/);
 assert.match(settings,/"Audio Devices" -> \{\s*my\.aksara\.nativeapp\.feature\.voice\.VoiceAudioDeviceSettings\(\)/);
 assert.match(settings,/"Voice & Audio" -> \{\s*VoiceModelsContent\(state\.busy\)/);
});

test('Quote continuation is visible for restored and newly selected quote messages without creating fake turns',()=>{
 const screen=read(chat+'AksaraScreen.kt');
 assert.match(screen,/state.messages.lastOrNull\(\)\?\.model=="local-philosophy-quote"\) "Words of Wisdom" else state.nextJourney/);
 assert.match(screen,/if\(nextJourney=="Words of Wisdom"\)open\("quote-library"\) else onJourney\(nextJourney\)/);
});
test('Settings shares a single icon column and label baseline across account, Adaptive and regular entries',()=>{
 const settings=read(chat+'AksaraCustomize.kt'),account=read(chat+'AksaraLocalAccount.kt'),adaptive=read(chat+'ReactiveControls.kt');
 assert.match(settings,/fun AksaraSettingsAlignedRow/);
 assert.match(settings,/Box\(Modifier.size\(20.dp\),contentAlignment=Alignment.Center\)\{icon\(\)\}/);
 assert.match(account,/AksaraSettingsAlignedRow\(uiLabel\("Account","Akaun"\)/);
 const entry=adaptive.slice(adaptive.indexOf('fun AdaptiveEntryRow'));
 assert.match(entry,/AksaraSettingsAlignedRow\("AI Models"/);
 assert.match(entry,/AksaraIcon\("adapter",Modifier.size\(20.dp\)/);
 assert.doesNotMatch(entry,/ReactiveAdaptiveIcon/);
});

test('Dashboard Search migration preserves independent prayer zone input and crypto chart',()=>{
 const detail=read('java/my/aksara/nativeapp/feature/today/TodayDetailWindows.kt');
 const prayer=detail.slice(detail.indexOf('fun PrayerDetail('),detail.indexOf('fun MarketPriceChart('));
 const crypto=detail.slice(detail.indexOf('fun CryptoDetail('),detail.indexOf('fun DevelopmentDetail('));
 assert.match(prayer,/BasicTextField\(zoneInput/);
 assert.doesNotMatch(prayer,/AksaraGlobalSearchField\(/);
 assert.match(detail,/fun MarketPriceChart\(/);
 assert.match(crypto,/AksaraGlobalSearchField\(search,\{search=it\}/);
 assert.match(crypto,/MarketPriceChart\(prices\)/);
});

test('Device feedback: Message title, stable IME handoff and content-fitting Guest bubbles',()=>{
 const screen=read(chat+'AksaraScreen.kt'),hub=read(chat+'AksaraSearchHub.kt');
 assert.match(hub,/else uiLabel\("Message","Mesej"\)/);
 assert.match(screen,/focus.clearFocus\(\);keyboard\?\.hide\(\);composerThinkingPending=true/);
 assert.match(screen,/composerThinkingPending&&!imeOpen/);
 assert.match(screen,/aksaraModalForeground\(thinkingFocusVisible\)/);
 assert.match(screen,/identityMinimum=if\(ai\)220\.dp else singleLineIdentityWidth\(/);
 assert.match(screen,/minimum=identityMinimum/);
 assert.match(screen,/maxLines=1,softWrap=false,overflow=androidx\.compose\.ui\.text\.style\.TextOverflow\.Ellipsis/);
});

test('Only Love uses plain, smaller, right-aligned author and work attribution',()=>{
 const catalog=read(chat+'LocalJourneyCatalog.kt');
 assert.match(catalog,/author\+" • \[Source\]\("\+url/);
 assert.ok(catalog.includes('if(category=="Philosophy of Love")translation+"\\n\\n"+author+" · "+work'));
 const screen=read(chat+'AksaraScreen.kt');
 assert.match(screen,/if\(message.model=="local-philosophy-quote"\)loveAttribution\(displayText\)/);
 assert.match(screen,/AksaraText\(loveCredit,Modifier.fillMaxWidth\(\),size=12f,[\s\S]*?textAlign=androidx.compose.ui.text.style.TextAlign.Right/);
 assert.match(catalog,/val work:String/);
 assert.match(catalog,/fun compactPhilosophyAttribution/);
 assert.match(read(chat+'AksaraScreen.kt'),/message\.model=="local-philosophy-quote"\)compactPhilosophyAttribution\(visibleMessage\)/);
});

test('root Sara playful idle glass inherits the shared workspace backdrop',()=>{
 const screen=read(chat+'AksaraScreen.kt'),sara=read(chat+'SaraCharacterOwner.kt');
 assert.match(sara,/if\(phrase!=null\)\s*\{[\s\S]*?AksaraGlassSurface\(/);
 assert.match(screen,/CompositionLocalProvider\(LocalBackdrop provides workspaceBackdrop\)\s*\{\s*SaraCharacterLayer\(saraCharacterOwner,Modifier\.matchParentSize\(\),visible=!cameraVisionOpen&&!islandOpen,\s*hideIdleAnchor=[^\n]+\)\s*\}/);
});

test('Sara free motion keeps frame target reads local and gesture scope stable on layout resize',()=>{
 const sara=read(chat+'SaraCharacterOwner.kt');
 const root=sara.slice(sara.indexOf('internal fun SaraCharacterLayer'),sara.indexOf('private fun SaraCharacterTranslation'));
 const motion=sara.slice(sara.indexOf('private fun SaraCharacterTranslation'));
 assert.match(root,/SaraCharacterTranslation\(anchored,free,freePositionState,::bound,spec\)/);
 assert.doesNotMatch(root,/animateFloatAsState\(shift\./);
 assert.match(motion,/val position=if\(free\)freePosition\.value else null/);
 assert.match(motion,/val movementSpec=if\(position!=null\)snap<Float>\(\) else spec/);
 assert.match(root,/\.pointerInput\(owner,baseWidth,baseHeight\)/);
 assert.doesNotMatch(root,/\.pointerInput\(rootSize,free\)/);
 assert.match(root,/spring<Float>\(dampingRatio=\.78f,stiffness=380f\)/);
 assert.match(root,/kotlin\.math\.exp\(-4\.8f\*dt\)/);
 assert.match(root,/detectDragGesturesAfterLongPress\(/);
});

test('Shared Sara overlay releases only a vacated workspace row while active Island keeps measured space',()=>{
 const screen=read(chat+'AksaraScreen.kt'),nav=read(chat+'AksaraWorkspaceNavigation.kt'),sara=read(chat+'SaraCharacterOwner.kt');
 assert.ok(sara.includes('owner.updateAnchorPlacement(free,position,anchored,anchorHalfRow)'));
 assert.ok(nav.includes('onReserveSpaceChange(islandOccupiesSpace||(workspaceCharacter&&showSaraAnchor&&characterOwner?.anchorDetached!=true))'));
 assert.ok(nav.includes('Modifier.heightIn(min=if(islandOccupiesSpace)0.dp else anchorRowHeight)'));
 assert.ok(nav.includes('val anchorRowHeight=if(minimized)48.dp else 84.dp'));
 assert.ok(nav.includes('if(showSaraAnchor&&workspaceCharacter)Modifier.heightIn'));
 assert.ok(screen.includes('if(reserveIslandSpace)measuredIslandSlotHeight else 0.dp'));
 assert.ok(screen.includes('onReserveSpaceChange={reserveIslandSpace=it}'));
});

test('approved glass refinement preserves reference sheets and wraps the island without clipping',()=>{
 const nav=read(chat+'AksaraWorkspaceNavigation.kt'),screen=read(chat+'AksaraScreen.kt'),byok=read(chat+'PersonalProviderContent.kt');
 const modal=read(chat+'AksaraGlassModal.kt'),attachment=read(chat+'AttachmentsPopover.kt');
 assert.match(modal,/modalTintScale = if\(refinedWallpaperOptics\) \.8f else 1f/);
 assert.doesNotMatch(attachment,/refinedWallpaperOptics/);
 assert.match(nav,/size=14f,weight=550,softWrap=true,color=if\(display.label/);
 assert.doesNotMatch(nav,/surfaceTint=AksaraUnifiedGlass.userBubble/);
 assert.match(screen,/AksaraModalFocusLayer\(workspaceBackdrop,saraHomeFocus/);
 assert.match(byok,/if\(tab!="BYOK"\|\|usageExpanded\)/);
 assert.match(byok,/if\(tab!="BYOK"\|\|advancedExpanded\)/);
 assert.match(byok,/ProviderBrandIcon\(provider.id,Modifier.size\(ProviderListIconSize\),AksaraColors.muted,navigationInk=tab=="BYOK"\)/);
});

test('About dialogs share refined wallpaper optics without changing artwork or content surfaces',()=>{
 const settings=read(chat+'AksaraSettings.kt');
 assert.match(settings,/refinedWallpaperOptics=\(expanded\.isBlank\(\)\|\|expanded=="Tentang Aksara"\)/);
 const cortex=require('node:fs').readFileSync(require('node:path').join(__dirname,'../android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt'),'utf8');
 assert.match(cortex,/refinedWallpaperOptics=title in setOf\("Settings","Cortex HUB","Tutorial Library","Smart Clipboard","About Cortex"\)/);
});

test('Literature directory keeps authored library routes and restores Gutenberg with user initiated offline reading',()=>{
 const screen=read(chat+'AksaraScreen.kt'),library=read(chat+'GutenbergLibrary.kt');
 for(const route of ['"Puisi Gaya Bebas" to "library"','"Words of Wisdom" to "quote-library"','"Project Gutenberg" to "gutenberg"'])assert.ok(library.includes(route));
 assert.ok(screen.includes('overlay=="literature") LiteratureDirectory'));
 assert.ok(screen.includes('overlay=="gutenberg") GutenbergLibrary'));
 assert.ok(screen.includes('literatureChild&&overlay in setOf("library","quote-library","gutenberg")'));
 assert.ok(!library.includes('"Beyond the Code" to "beyond-the-code"'));
 assert.ok(screen.includes('"Beyond the Code"->open("beyond-the-code")'));
 assert.ok(library.includes('listOf("Discover","Downloaded")'));
 assert.ok(library.includes('https://www.gutenberg.org/ebooks/$id'));
 assert.ok(library.includes('openGutenberg(context,book.source)'));
 assert.ok(library.includes('https://www.gutenberg.org/cache/epub/'));
 assert.ok(library.includes('temporary.renameTo(destination)'));
 assert.ok(library.includes('ensureActive()'));
 assert.ok(library.includes('getSharedPreferences("gutenberg_reader"'));
 assert.ok(screen.includes('NativeMarkdown(quoteFooter,Modifier.fillMaxWidth(),alignEnd=true'));
});

test('Speech diagnostics matches compact selector and Gutenberg uses compact title and action rows',()=>{
 const settings=read(chat+'AksaraSettings.kt'),g=read(chat+'GutenbergLibrary.kt');
 assert.ok(settings.includes('AksaraCompactAction(uiLabel("Diagnostics","Diagnostik"),uiLabel("Check","Semak"))'));
 assert.ok(g.includes('if(tab=="Discover") AksaraGlobalSearchField'));
 const discover=g.slice(g.indexOf('AksaraGlobalSelector(listOf("Discover","Downloaded")'));
 assert.equal((discover.match(/AksaraGlobalSearchField\(/g)||[]).length,1);
 assert.doesNotMatch(discover,/Search (?:the )?official catalog|Cari katalog rasmi|ebooks\/search|Spacer\(/i);
 assert.match(discover,/val visible=candidates\.filter[^\n]+\n\s+notice\?\.let[^\n]+\n\s+LazyColumn/);
 assert.match(discover,/No matching books/);
 assert.match(discover,/it\.id\.toString\(\)==query/);

 assert.ok(g.includes('if(current.author.isNotBlank())'));
});
