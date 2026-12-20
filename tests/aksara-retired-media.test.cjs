"use strict";
// Owner-directed retirement of Music Player and Video Editor (post PR #259 consolidation).
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const {spawnSync}=require("node:child_process");
const root=path.resolve(__dirname,"..");
const app="android-native/app/src/main/";
const chat=app+"java/my/aksara/nativeapp/feature/chat/";
const read=p=>fs.readFileSync(path.join(root,p),"utf8");

test("HUB shows exactly Browser, Literature, Generate Image and Generate Video in that order",()=>{
 const hub=read(chat+"AksaraHub.kt");
 const list=hub.slice(hub.indexOf("internal val AksaraHubDestinations"),hub.indexOf("internal val RetiredMediaRoutes"));
 const rows=[...list.matchAll(/HubDestination\("([^"]+)","([^"]+)","([^"]+)"\)/g)].map(m=>[m[1],m[3]]);
 assert.deepEqual(rows,[["Browser","browser"],["Literature","literary-notice"],["Generate Image","studio"],["Generate Video","studio-video"]]);
 assert.doesNotMatch(list,/Music Player|Video Editor|Image Generation/);
 // No descriptions, badges or chevrons on HUB rows.
 assert.match(hub,/data class HubDestination\(val title:String,val icon:String,val route:String\)/);
 assert.match(hub,/AksaraSettingsRow\(label,artwork,\{onNavigate\(destination\.route\)\},iconColor=AksaraUnifiedGlass\.primary,navigationInk=true\)/);
});

test("retired media sources, services, dependencies and permissions are gone",()=>{
 for(const p of [chat+"AksaraMediaModules.kt",chat+"AksaraOpenMusic.kt",chat+"AksaraStreamingCatalog.kt",chat+"AksaraMediaSessionService.kt",chat+"videoeditor"])
  assert.ok(!fs.existsSync(path.join(root,p)),p);
 const manifest=read(app+"AndroidManifest.xml");
 assert.doesNotMatch(manifest,/MediaSessionService|FOREGROUND_SERVICE_MEDIA_PLAYBACK|mediaPlayback/);
 const gradle=read("android-native/app/build.gradle.kts");
 for(const a of ["media3-exoplayer","media3-exoplayer-hls","media3-exoplayer-dash","media3-session","media3-ui"]) assert.ok(!gradle.includes("androidx.media3:"+a+":"),a);
 // Shared media infrastructure stays: Camera effects and transcoding use Transformer/Effect.
 for(const a of ["media3-transformer","media3-effect"]) assert.ok(gradle.includes("androidx.media3:"+a+":"),a);
 assert.doesNotMatch(read(chat+"AksaraWorkspaceNavigation.kt"),/MediaPlaybackActivity/);
});

test("stale retired routes close safely and app-private state is cleaned once without touching user media",()=>{
 const overlay=read(chat+"AksaraOverlay.kt");
 assert.match(overlay,/if\(kind in RetiredMediaRoutes\) \{\s*LaunchedEffect\(kind\) \{ onClose\(\) \}\s*return/);
 assert.match(read(chat+"AksaraHub.kt"),/RetiredMediaRoutes=setOf\("music-player","video-editor"\)/);
 const cleanup=read(app+"java/my/aksara/nativeapp/core/storage/RetiredMediaCleanup.kt");
 assert.match(cleanup,/"aksara_music_preferences", "aksara_music_discovery_v3"/);
 assert.match(cleanup,/deleteSharedPreferences/);
 assert.match(cleanup,/isRetiredEditorTemp/);
 assert.doesNotMatch(cleanup,/MediaStore|DIRECTORY_MUSIC|DIRECTORY_MOVIES|externalCacheDir|getExternalFilesDir|deleteRecursively/);
 assert.match(read(chat+"AmbientIntelligence.kt"),/RetiredMediaCleanup\.run\(app\)/);
});

test("tracked delivery surfaces keep no Music Player or Video Editor implementation",()=>{
 const scan=spawnSync("git",["grep","-I","-n","-E","AksaraMusicPlayer|AksaraVideoEditor|VideoEditorMedia3Pipeline|VideoEditorStore|AksaraOpenMusic|AksaraStreamingCatalog|AksaraMediaSessionService|MediaPlaybackActivity|CompositionPlayer|radio-browser\\.info|Now Playing","--","android-native/app/src/main","android-native/app/src/cortex","android-native/app/src/test","android-native/app/src/androidTest","android-native/app/build.gradle.kts"],{cwd:root,encoding:"utf8"});
 assert.equal(scan.status,1,scan.stdout||scan.stderr);
});
