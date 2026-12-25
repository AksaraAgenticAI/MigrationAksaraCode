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

test("the retired Hub launcher is gone and its four destinations stay reachable",()=>{
 assert.ok(!fs.existsSync(path.join(root,chat+"AksaraHub.kt")));
 const overlay=read(chat+"AksaraOverlay.kt"),modules=read(app+"java/my/aksara/nativeapp/feature/dashboard/DashboardModules.kt");
 assert.match(modules,/DashboardModule\("browser",[^\n]*activity=BROWSER_ACTIVITY/);
 assert.match(modules,/LITERATURE_ROUTE="library-shortcut"/);
 assert.match(modules,/DashboardModule\("studio","Studio","Generative Media"[^\n]*route=STUDIO_ROUTE,artwork=/);
 // Image and video generation share Studio.
 assert.match(overlay,/"studio","studio-video" -> \{[\s\S]{0,400}AksaraGlobalSelector\(listOf\(image,video\)/);
});

test("retired media sources, services, dependencies and permissions are gone",()=>{
 for(const p of [chat+"AksaraMediaModules.kt",chat+"AksaraOpenMusic.kt",chat+"AksaraStreamingCatalog.kt",chat+"AksaraMediaSessionService.kt",chat+"videoeditor"])
  assert.ok(!fs.existsSync(path.join(root,p)),p);
 const manifest=read(app+"AndroidManifest.xml");
 assert.doesNotMatch(manifest,/MediaSessionService/);
 // Reading a book aloud (owner-approved 2026-12-25) is the only playback of Aksara's own.
 const playback=manifest.split("\n").filter(line=>/mediaPlayback/.test(line));
 assert.equal(playback.length,1);assert.match(playback[0],/android:name="\.feature\.library\.BookListenService"/);
 const gradle=read("android-native/app/build.gradle.kts");
 for(const a of ["media3-exoplayer","media3-exoplayer-hls","media3-exoplayer-dash","media3-session","media3-ui"]) assert.ok(!gradle.includes("androidx.media3:"+a+":"),a);
 assert.ok(!gradle.includes("androidx.media3"),"the integrations declare the media libraries they use");
 assert.doesNotMatch(read(chat+"AksaraWorkspaceNavigation.kt"),/MediaPlaybackActivity/);
});

test("Camera Vision is gone and the phone's own camera takes the photo",()=>{
 const sources=fs.readdirSync(path.join(root,chat)).filter(name=>name.startsWith("Camera"));
 assert.deepEqual(sources,[]);
 for(const p of [app+"jni/camera",app+"jni/camera_accelerator","android-native/tools/build_camera_raw.py","android-native/tools/build_camera_accelerators.py"])
  assert.ok(!fs.existsSync(path.join(root,p)),p);
 const gradle=read("android-native/app/build.gradle.kts");
 for(const a of ["androidx.camera","org.opencv","com.google.mediapipe","prepareCamera","Depth-Anything","ESRGAN"]) assert.ok(!gradle.includes(a),a);
 // E5 runs on it; only the camera models are gone.
 assert.match(gradle,/onnxruntime-android/);
 const camera=read(chat+"PhoneCamera.kt");
 assert.match(camera,/ActivityResultContracts\.TakePicture\(\)/);
 // Android refuses the camera app to an application that declares CAMERA without holding it.
 assert.match(camera,/AksaraPermissions\.request\(context,AksaraPermission\.CAMERA,explicit=true\)/);
 assert.match(read(app+"AndroidManifest.xml"),/android\.permission\.CAMERA/);
 assert.match(read(app+"res/xml/autonomous_file_paths.xml"),/<cache-path name="camera" path="camera\/" \/>/);
 // Photos a person saved as references in Camera Vision are theirs; the upgrade does not delete them.
 assert.doesNotMatch(read(app+"java/my/aksara/nativeapp/core/storage/RetiredMediaCleanup.kt"),/camera-visual-references/);
});

test("stale retired routes close safely and app-private state is cleaned once without touching user media",()=>{
 const overlay=read(chat+"AksaraOverlay.kt");
 assert.match(overlay,/if\(kind in RetiredMediaRoutes\) \{\s*LaunchedEffect\(kind\) \{ onClose\(\) \}\s*return/);
 assert.match(overlay,/RetiredMediaRoutes=setOf\("music-player","video-editor"\)/);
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
