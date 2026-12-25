const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs");
const native="android-native/",app=native+"app/src/main/",chat=app+"java/my/aksara/nativeapp/feature/chat/";
test("retired feature has no active Android module, bundled assets, host or launcher",()=>{
 for(const p of [native+"engine/chess",native+"chess-native",native+"game-tests",app+"assets/chess",app+"assets/game",app+"java/my/aksara/nativeapp/ChessActivity.kt",app+"java/my/aksara/nativeapp/GameActivity.kt"])assert.ok(!fs.existsSync(p),p);
 for(const p of [native+"app/build.gradle.kts",native+"settings.gradle.kts",app+"AndroidManifest.xml",app+"java/my/aksara/nativeapp/feature/dashboard/DashboardModules.kt",chat+"AksaraOverlay.kt"])assert.doesNotMatch(fs.readFileSync(p,"utf8"),/Stockfish|stockfish|engine:chess|ChessActivity|GameActivity|Play Station|game-hub/);
});
test("current product facts exclude retired applications and keep media and source verification",()=>{
 assert.doesNotMatch(fs.readFileSync(app+"assets/aksara-brain.json","utf8"),/Play Station|Stockfish/);
 const modules=fs.readFileSync(app+"java/my/aksara/nativeapp/feature/dashboard/DashboardModules.kt","utf8"),overlay=fs.readFileSync(chat+"AksaraOverlay.kt","utf8");
 assert.ok(modules.includes('LITERATURE_ROUTE="library-shortcut"'));
 assert.ok(overlay.includes('"studio","studio-video" -> {'));
});
test("release workflows do not build or ship the retired engine",()=>{
 for(const p of ["aksara-cortex-preview.yml","android-source-check.yml","cortex-agent-preflight.yml"])assert.doesNotMatch(fs.readFileSync(".github/workflows/"+p,"utf8"),/stockfish|engine:chess|game-tests/i);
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

test("the retired second agent stays out of the app, its Ubuntu image, the build and the shared brain",()=>{
 const {spawnSync}=require("node:child_process");
 // The one-time clean-up of old installations has to name what it deletes. The licence rules describe the last release
 // that held it, and the brand note belongs to the Nous Research organisation mark.
 const allowed=["android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexRetiredAgent.kt","android-native/app/src/main/assets/brand-notices/README.txt","android-native/ci/license-rules.json"];
 const scan=spawnSync("git",["grep","-I","-l","-i","-E","hermes|widevine|[^a-z]bws[^a-z]","--","android-native/app/src/main","android-native/app/src/cortex","android-native/app/build.gradle.kts","android-native/artwork","android-native/scripts","android-native/ci",".github/workflows","gateway/netlify/functions"],{encoding:"utf8"});
 const brain=["android-native/app/src/main/assets/aksara-brain.json","gateway/netlify/functions/lib/aksara-brain.generated.json"];
 assert.deepEqual(scan.stdout.split("\n").filter(p=>p&&!allowed.includes(p)&&!brain.includes(p)),[]);
 // The brain says that it is gone, in the one section about agents.
 const knowledge=JSON.parse(fs.readFileSync(brain[0],"utf8")).knowledge.filter(s=>/hermes/i.test(JSON.stringify(s)));
 assert.deepEqual(knowledge.map(s=>s.id),["cortex-agents"]);
 assert.match(knowledge[0].text,/Hermes Agent pernah dibundel tetapi sudah dibuang/);
});
