"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat");

test("native streaming catalog preserves Radio Browser and adds open-license music",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraStreamingCatalog.kt"),"utf8");
 assert.match(source,/RADIO_BROWSER/);
 assert.doesNotMatch(source,/AUDIUS|JAMENDO|api\.audius\.co|api\.jamendo\.com/i);
 assert.match(source,/de1\.api\.radio-browser\.info/);
 assert.match(source,/url_resolved/);
 assert.match(source,/resolveRadioBrowserPlayback/);
 assert.match(source,/all\.api\.radio-browser\.info/);
 assert.match(source,/Dispatchers\.IO/);
 assert.ok(source.includes('DEFAULT_RADIO_COUNTRY = "Malaysia"'));
 assert.ok(source.includes('.addQueryParameter("country", country.trim().ifBlank { DEFAULT_RADIO_COUNTRY })'));
 assert.ok(source.includes('if (query.isNotBlank()) urlBuilder.addQueryParameter("name", query)'));
 assert.ok(source.includes('searchRadioBrowser(cleanQuery, radioCountry)'));
 assert.ok(source.includes('AKSARA_MUSIC_PREFERENCES'));
});

test("Music Player searches providers and sends real stream URLs to Media3",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 assert.match(source,/AksaraStreamingCatalog\.search/);
 assert.ok(source.includes('getString(RADIO_COUNTRY_PREFERENCE_KEY, DEFAULT_RADIO_COUNTRY)'));
 assert.ok(source.includes('putString(RADIO_COUNTRY_PREFERENCE_KEY'));
 assert.ok(source.includes('AksaraStreamProvider.RADIO_BROWSER,"",radioCountry'));
 assert.ok(source.includes('No stations found'));
 assert.match(source,/playable\.toMediaItem\(\)/);
 assert.doesNotMatch(source,/Add to queue/);
 assert.match(source,/MusicPlayerFrame\(onBack,/);
 assert.doesNotMatch(source,/Streaming catalog · Local files · Background playback/);
 const service=fs.readFileSync(path.join(root,"AksaraMediaSessionService.kt"),"utf8");
 assert.match(service,/MediaSessionService/);
});

test("Removed Video Player has no route or screen while Video Editor keeps local export",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 const hub=fs.readFileSync(path.join(root,"AksaraHub.kt"),"utf8");
 const gradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
 assert.doesNotMatch(source,/AksaraVideoPlayer|video-player/);
 assert.doesNotMatch(hub,/Video Player|video-player/);
 assert.match(source,/AksaraVideoEditor/);
 assert.match(source,/Transformer\.Builder/);
 assert.match(source,/Export video/);
 assert.match(gradle,/media3-transformer/);
});

test("retired music provider credential fields are removed",()=>{
 const gradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
 assert.doesNotMatch(gradle,/AUDIUS_API_KEY|JAMENDO_CLIENT_ID/);
});

test("media modules use dedicated workspaces and a single horizontal video timeline",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 for(const label of ["Now Playing","Discover","Radio","Edit","Visual","Audio","Export"]) assert.ok(source.includes('"'+label+'"'));
 assert.match(source,/horizontalScroll\(timelineScroll\)/);
 assert.match(source,/aspectRatio\(16f\/9f\)/);
 assert.match(source,/val cursor=\(playheadMs\*speed/);
 assert.match(source,/TimelineClipPreview\(segment,track.kind/);
 assert.match(source,/snapEdges\.minByOrNull/);
 assert.doesNotMatch(source,/TIMELINE · \$\{clips\.size\} CLIPS/);
 assert.doesNotMatch(source,/AksaraText\("♫"/);
});

test("Discover starts with zero-setup licensed music and preserves queue source separation",()=>{
 const ui=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 const source=fs.readFileSync(path.join(root,"AksaraOpenMusic.kt"),"utf8");
 assert.match(ui,/var musicWorkspace by remember \{ mutableStateOf\("Discover"\) \}/);
 assert.match(ui,/AksaraOpenMusic.page\(activeMusicQuery/);
 assert.match(ui,/setMediaItems\(musicResults.map/);
 assert.match(ui,/setMediaItems\(localItems,index,0L\)/);
 assert.match(source,/ccmixter.org/);
 assert.match(source,/archive.org/);
 assert.match(source,/api.openverse.org/);
 assert.match(source,/fun license/);
 assert.match(source,/MusicCursor/);
 assert.doesNotMatch(source,/Authorization|api_key|access_token/);
});
test("Video Editor uses source canvas and complete waveform interval while guarding export quality",()=>{
 const ui=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 const core=fs.readFileSync(path.join(root,"videoeditor/VideoEditorTimelineCore.kt"),"utf8");
 const wave=fs.readFileSync(path.join(root,"videoeditor/TimelineClipPreview.kt"),"utf8");
 const pipeline=fs.readFileSync(path.join(root,"videoeditor/VideoEditorMedia3Pipeline.kt"),"utf8");
 assert.match(ui,/timelineStore.setCanvas\(canvas.width,canvas.height/);
 assert.match(ui,/Encoder changed output resolution/);
 assert.doesNotMatch(ui,/segment.timelineStartUs\+250_000L|endMs-500/);
 assert.match(core,/fun setCanvas/);
 assert.match(wave,/val end=segment.sourceEndUs/);
 assert.doesNotMatch(wave,/MAX_WAVE_US/);
 assert.match(pipeline,/normalizeForMix=audioInputs>1/);
});

test("Music local selection and batch video import retain their independent lifecycle",()=>{
 const ui=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 assert.match(ui,/restoreLocalMusic\(context\)/);
 assert.match(ui,/persistedUriPermissions.filter\{it.isReadPermission\}/);
 assert.match(ui,/addTimelineAsset\(TrackKind.VIDEO,uri,targetTrackId,refresh=false\)/);
 assert.match(ui,/if\(!refresh\)return/);
 assert.match(ui,/if\(musicWorkspace!="Now Playing"\)return@LaunchedEffect/);
});

test("Video render hot paths reuse ordered keyframes and verify requested codec",()=>{
 const ui=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 const pipeline=fs.readFileSync(path.join(root,"videoeditor/VideoEditorMedia3Pipeline.kt"),"utf8");
 const plan=fs.readFileSync(path.join(root,"videoeditor/TimelineRenderPlan.kt"),"utf8");
 assert.match(pipeline,/val layerKeyframes=videoLayers.map/);
 assert.match(pipeline,/TimelineRenderPlan.evaluateOrdered/);
 assert.match(plan,/while\(lo<hi\)/);
 assert.match(ui,/actual.mime==requestedVideoMime/);
 assert.doesNotMatch(ui,/undoStack.size>30/);
 assert.match(ui,/trimHistoryForMemory/);
});

test("Music pagination extends only the matching active queue",()=>{
 const ui=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 assert.match(ui,/currentIds==previous.map\{it.provider.name\+":"\+it.id\}/);
 assert.match(ui,/player.addMediaItems\(combined.drop\(previous.size\)/);
 assert.match(ui,/page.next\?\.takeUnless\{it==cursor\}/);
});

test("Music discovery replaces the old catalog, keeps attribution and one search",()=>{
 const ui=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 const source=fs.readFileSync(path.join(root,"AksaraOpenMusic.kt"),"utf8");
 const catalog=fs.readFileSync(path.join(root,"AksaraStreamingCatalog.kt"),"utf8");
 assert.doesNotMatch(ui+source+catalog,/Wikimedia Commons|commons\.wikimedia\.org|COMMONS:/);
 assert.match(ui,/LaunchedEffect\(discoveryQuery\)\{delay\(650\)/);
 assert.doesNotMatch(ui,/MediaAction\("Search",\{submittedQuery/);
 assert.match(ui,/miniPlayer=\{/);
 assert.match(ui,/if\(trackInfo==track\)/);
 assert.match(ui,/track\.licenseUrl/);
 assert.match(source,/fun cached\(/);
 assert.match(source,/fun store\(/);
 assert.match(source,/fun unique\(/);
});

test("Music discovery prioritizes attributed Incompetech direct tracks and probes response bytes",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraOpenMusic.kt"),"utf8");
 const catalog=fs.readFileSync(path.join(root,"AksaraStreamingCatalog.kt"),"utf8");
 assert.match(catalog,/INCOMPETECH/);
 assert.ok(source.includes('reachableTracks(directTracks(query))'));
 assert.ok(source.includes('mp3-royaltyfree'));
 assert.ok(source.includes('https://creativecommons.org/licenses/by/4.0/'));
 assert.ok(source.includes('.header("Range","bytes=0-31")'));
 assert.ok(source.includes('return@withContext mp3||ogg||wave||flac'));
 assert.ok(source.includes('reachableTracks(entries)'));
});
