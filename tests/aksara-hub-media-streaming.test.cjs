"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat");

test("native streaming catalog has Audius, Jamendo and Radio Browser adapters",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraStreamingCatalog.kt"),"utf8");
 for(const provider of ["AUDIUS","JAMENDO","RADIO_BROWSER"]) assert.ok(source.includes(provider));
 assert.match(source,/discoveryprovider\.audius\.co/);
 assert.match(source,/tracks\/search/);
 assert.match(source,/addPathSegment\("stream"\)/);
 assert.match(source,/api\.jamendo\.com/);
 assert.match(source,/JAMENDO_CLIENT_ID/);
 assert.match(source,/de1\.api\.radio-browser\.info/);
 assert.match(source,/url_resolved/);
 assert.match(source,/resolveRadioBrowserPlayback/);
 assert.match(source,/all\.api\.radio-browser\.info/);
 assert.match(source,/Dispatchers\.IO/);
});

test("Music Player searches providers and sends real stream URLs to Media3",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 assert.match(source,/AksaraStreamingCatalog\.search/);
 assert.match(source,/track\.toMediaItem\(\)/);
 assert.match(source,/Add to queue/);
 assert.match(source,/Streaming catalog/);
 const service=fs.readFileSync(path.join(root,"AksaraMediaSessionService.kt"),"utf8");
 assert.match(service,/MediaSessionService/);
});

test("Video Player accepts direct streaming URLs while retaining local playback",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 const gradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
 assert.match(source,/Play streaming URL/);
 assert.match(source,/MediaItem\.fromUri\(Uri\.parse\(value\)\)/);
 assert.match(source,/Choose local video/);
 assert.match(gradle,/media3-exoplayer-hls/);
 assert.match(gradle,/media3-exoplayer-dash/);
});

test("provider credentials are optional build-time configuration, not hard-coded secrets",()=>{
 const gradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
 assert.match(gradle,/providers\.environmentVariable\("AUDIUS_API_KEY"\)/);
 assert.match(gradle,/providers\.environmentVariable\("JAMENDO_CLIENT_ID"\)/);
 assert.match(gradle,/buildConfigField\("String", "AUDIUS_API_KEY"/);
 assert.match(gradle,/buildConfigField\("String", "JAMENDO_CLIENT_ID"/);
});
