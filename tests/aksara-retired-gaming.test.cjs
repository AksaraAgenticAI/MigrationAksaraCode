const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs");
const native="android-native/",app=native+"app/src/main/",chat=app+"java/my/aksara/nativeapp/feature/chat/";
test("retired feature has no active Android module, bundled assets, host or launcher",()=>{
 for(const p of [native+"engine/chess",native+"chess-native",native+"game-tests",app+"assets/chess",app+"assets/game",app+"java/my/aksara/nativeapp/ChessActivity.kt",app+"java/my/aksara/nativeapp/GameActivity.kt"])assert.ok(!fs.existsSync(p),p);
 for(const p of [native+"app/build.gradle.kts",native+"settings.gradle.kts",app+"AndroidManifest.xml",chat+"AksaraUtilityPage.kt",app+"java/my/aksara/nativeapp/feature/dashboard/DashboardModules.kt",chat+"AksaraOverlay.kt"])assert.doesNotMatch(fs.readFileSync(p,"utf8"),/Stockfish|stockfish|engine:chess|ChessActivity|GameActivity|Play Station|game-hub/);
});
test("current product facts exclude retired applications and keep media and source verification",()=>{
 assert.doesNotMatch(fs.readFileSync(app+"assets/aksara-brain.json","utf8"),/Play Station|Stockfish/);
 const modules=fs.readFileSync(app+"java/my/aksara/nativeapp/feature/dashboard/DashboardModules.kt","utf8"),overlay=fs.readFileSync(chat+"AksaraOverlay.kt","utf8");
 for(const route of ["browser","library-shortcut"])assert.ok(modules.includes('_ROUTE="'+route+'"'),route);
 assert.ok(overlay.includes('"studio","studio-video" -> {'));
});
test("release workflows do not build or ship the retired engine",()=>{
 for(const p of ["aksara-cortex-preview.yml","android-source-check.yml","cortex-hermes-preflight.yml"])assert.doesNotMatch(fs.readFileSync(".github/workflows/"+p,"utf8"),/stockfish|engine:chess|game-tests/i);
});

test("tracked tree and executable delivery surfaces cannot retain retired gaming components",()=>{
 const {spawnSync}=require("node:child_process");
 const root=require("node:path").resolve(__dirname,"..");
 const git=(args)=>spawnSync("git",args,{cwd:root,encoding:"utf8",maxBuffer:16*1024*1024});
 const files=git(["ls-files","-z"]);
 assert.equal(files.status,0,files.stderr);
 const retiredPath=/(?:^|\/)(?:chess-native|chess-audio|chesslib|stockfish|game-tests|chess|game)(?:\/|$)|(?:^|\/)(?:ChessActivity|GameActivity|GameContent|ExploreGameIcon|ChessAndroidTest|NativeGameActivityTest|NativeGameAssetsTest)\.[^/]+$|(?:^|\/)(?:chess-runtime\.sh|phaser(?:\.min)?\.js|[^/]*stockfish[^/]*|[^/]+\.nnue)$/i;
 const leftovers=files.stdout.split("\0").filter(p=>p&&retiredPath.test(p));
 assert.deepEqual(leftovers,[],"Retired game source, assets, models or binaries remain tracked");
 const markers="stockfish|chesslib|engine:chess|ChessActivity|GameActivity|ExploreGameIcon|game-hub|Play Station|Cahaya vs Gelap|phaser[.]min[.]js|chess-native|chess-audio|game-tests|chess-runtime[.]sh";
 const scan=git(["grep","-I","-n","-i","-E",markers,"--","android-native/app/src/main","android-native/app/src/cortex","android-native/app/build.gradle.kts","android-native/settings.gradle.kts","android-native/ci","android-native/tools",".github/workflows","gateway/netlify/functions","forge/forge.cjs","forge/test-map.cjs","THIRD_PARTY_NOTICES.md","README.md"]);
 assert.equal(scan.status,1,scan.status===0?scan.stdout:scan.stderr||String(scan.error||"git grep failed"));
});
