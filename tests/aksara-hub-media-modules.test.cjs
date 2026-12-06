"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src");
const read=(p)=>fs.readFileSync(path.join(root,p),"utf8");

test("Aksara Hub keeps Music Player and Video Editor and removes Video Player",()=>{
 const hub=read("main/java/my/aksara/nativeapp/feature/chat/AksaraHub.kt");
 const labels=["Main Website","Browser","Sastera","Play Station","Image Generation","Music Player","Video Editor"];
 const routes=["external-home","browser","literary-notice","game-hub","studio","music-player","video-editor"];
 const destinations=hub.slice(hub.indexOf("internal val AksaraHubDestinations"),hub.indexOf("/** Use the exact Settings shell"));
 const positions=routes.map(route=>destinations.indexOf('"'+route+'"'));
 assert.ok(positions.every((value,index)=>value>=0&&(index===0||value>positions[index-1])));
 for(const label of labels.slice(5)) assert.ok(hub.includes('HubDestination("'+label+'"'));
 assert.match(hub,/preferredHeight=445\.dp/);
 assert.ok(hub.includes('HubDestination("Video Editor","","video","video-editor")'));
 assert.ok(hub.includes('HubDestination("Music Player","","audio","music-player")'));
 assert.doesNotMatch(hub,/Video Player/);
});

test("Media modules route through the existing Aksara overlay and Liquid Glass system",()=>{
 const overlay=read("main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt");
 const modules=read("main/java/my/aksara/nativeapp/feature/chat/AksaraMediaModules.kt");
 const screen=read("main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
 assert.ok(screen.includes('"media","game-hub","music-player","video-editor","linux-observe","studio-observe","studio"->"portal"'));
 assert.doesNotMatch(screen,/video-player/);
 assert.match(overlay,/setOf\("music-player","video-editor"\)/);
 assert.doesNotMatch(overlay,/video-player/);
 assert.match(overlay,/AksaraMediaModuleScreen\(kind,onBack=onClose\)/);
 assert.match(modules,/AksaraGlassSurface/);
 assert.match(modules,/AksaraDialogHeader/);
 assert.match(modules,/MediaModuleFrame\("Music Player",onBack\)/);
 assert.match(modules,/MediaModuleFrame\("Video Editor",onBack\)/);
 assert.doesNotMatch(modules,/Streaming catalog · Local files · Background playback|Timeline Pro · Effects · Speed · Keyframed Motion · Export/);
 assert.match(modules,/ActivityResultContracts\.OpenMultipleDocuments/);
 assert.match(modules,/ActivityResultContracts\.OpenDocument/);
});

test("Media3 playback, background session and offline Transformer export are wired",()=>{
 const gradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
 const manifest=fs.readFileSync(path.join(root,"main/AndroidManifest.xml"),"utf8");
 const modules=read("main/java/my/aksara/nativeapp/feature/chat/AksaraMediaModules.kt");
 const service=read("main/java/my/aksara/nativeapp/feature/chat/AksaraMediaSessionService.kt");
 for(const artifact of ["media3-exoplayer","media3-exoplayer-hls","media3-session","media3-ui","media3-transformer"]) assert.ok(gradle.includes("androidx.media3:"+artifact+":$media3Version"));
 assert.doesNotMatch(modules,/AksaraVideoPlayer|video-player/);
 assert.match(modules,/ExoPlayer\.Builder/);
 assert.match(modules,/Transformer\.Builder/);
 assert.match(modules,/setClippingConfiguration/);
 assert.match(modules,/splitSelected/);assert.match(modules,/duplicateSelected/);
 assert.match(modules,/undoStack/);assert.match(modules,/redoStack/);
 assert.match(modules,/RgbFilter\.createGrayscaleFilter/);assert.match(modules,/RgbFilter\.createInvertedFilter/);
 assert.match(modules,/Brightness\(brightness\)/);assert.match(modules,/Contrast\(contrast\)/);
 assert.match(modules,/RgbMatrix/);assert.match(modules,/Fade through black/);
 assert.match(modules,/SpeedProvider/);assert.match(modules,/\.setSpeed\(speedProvider\)/);
 assert.match(modules,/MatrixTransformation/);assert.match(modules,/zoomStart/);assert.match(modules,/panEndY/);
 assert.match(modules,/DefaultGainProvider/);assert.match(modules,/GainProcessor/);
 assert.match(modules,/musicVolume/);assert.match(modules,/originalVolume/);assert.match(modules,/musicFadeInMs/);
 assert.match(modules,/overlaySubtitle/);assert.match(modules,/StaticOverlaySettings/);
 assert.match(modules,/overlayStyle/);assert.match(modules,/overlayPosition/);
 assert.match(modules,/aksara-video-project/);assert.match(modules,/CreateDocument/);assert.match(modules,/loadProjectPicker/);
 assert.match(modules,/setVideoMimeType/);assert.match(modules,/MimeTypes\.VIDEO_H265/);

 assert.match(modules,/Environment\.DIRECTORY_MOVIES\+"\/Aksara"/);
 assert.match(modules,/V6 · MULTI-TRACK TIMELINE/);
 assert.match(modules,/TimelineRenderPlan\.build\(timelineProject/);
 assert.match(modules,/VideoEditorProjectJson\.encode\(timelineProject\)/);
 assert.match(modules,/VideoEditorProjectJson\.decode\(savedTimeline\)/);
 assert.match(modules,/addTimelineAsset\(TrackKind\.VIDEO,uri\)/);
 assert.match(modules,/addTimelineAsset\(TrackKind\.AUDIO,uri\)/);
 assert.match(modules,/timelineStore\.updateTrack\(track\.id,muted=/);
 assert.match(modules,/MediaMetadataRetriever\.METADATA_KEY_DURATION/);
 assert.match(service,/MediaSessionService/);
 assert.match(manifest,/FOREGROUND_SERVICE_MEDIA_PLAYBACK/);
 assert.match(manifest,/AksaraMediaSessionService/);
});
