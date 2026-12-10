"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat");

test("native streaming catalog has Audius, Jamendo and Radio Browser adapters",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraStreamingCatalog.kt"),"utf8");
 for(const provider of ["AUDIUS","JAMENDO","RADIO_BROWSER"]) assert.ok(source.includes(provider));
 assert.match(source,/api\.audius\.co/);
 assert.match(source,/tracks\/search/);
 assert.match(source,/addPathSegment\("stream"\)/);
 assert.match(source,/api\.jamendo\.com/);
 assert.match(source,/JAMENDO_CLIENT_ID/);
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
 assert.ok(source.includes('Find radio stations'));
 assert.ok(source.includes('Tiada stesen radio ditemui di'));
 assert.match(source,/track\.toMediaItem\(\)/);
 assert.match(source,/Add to queue/);
 assert.match(source,/MediaModuleFrame\("Music Player",onBack\)/);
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

test("provider credentials are optional build-time configuration, not hard-coded secrets",()=>{
 const gradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
 assert.match(gradle,/providers\.environmentVariable\("AUDIUS_API_KEY"\)/);
 assert.match(gradle,/providers\.environmentVariable\("JAMENDO_CLIENT_ID"\)/);
 assert.match(gradle,/buildConfigField\("String", "AUDIUS_API_KEY"/);
 assert.match(gradle,/buildConfigField\("String", "JAMENDO_CLIENT_ID"/);
});

test("media modules use dedicated workspaces and a single horizontal video timeline",()=>{
 const source=fs.readFileSync(path.join(root,"AksaraMediaModules.kt"),"utf8");
 for(const label of ["Now Playing","Discover","Queue","Edit","Visual","Audio","Export"]) assert.ok(source.includes('"'+label+'"'));
 assert.match(source,/horizontalScroll\(timelineScroll\)/);
 assert.match(source,/aspectRatio\(16f\/9f\)/);
 assert.match(source,/val cursor=\(playheadMs\*speed/);
 assert.match(source,/TimelineClipPreview\(segment,track.kind/);
 assert.match(source,/snapEdges\.minByOrNull/);
 assert.doesNotMatch(source,/TIMELINE · \$\{clips\.size\} CLIPS/);
 assert.doesNotMatch(source,/AksaraText\("♫"/);
});
