"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),app="android-native/app/src/main/java/my/aksara/nativeapp/";
const read=p=>fs.readFileSync(path.join(root,p),"utf8"),src=p=>read(app+p);

test("Weather and Writing expose one entry point each in the shared shell: Weather as an open page, Writing expanded",()=>{
 for(const [file,entry,shell] of [["feature/weather/WeatherExperience.kt","WeatherExperience","open"],["feature/writing/WritingStudio.kt","WritingStudio","expanded"]]){
  const s=src(file);
  assert.match(s,new RegExp("@Composable internal fun "+entry+"\\(onClose:\\(\\)->Unit\\)"));
  assert.match(s,new RegExp("AksaraGlassModal\\([^\\n]+"+shell+"=true\\)"));
 }
 assert.match(src("feature/chat/AksaraGlassModal.kt"),/if\(expanded\|\|open\)Modifier\.safeDrawingPadding\(\)/);
});
test("Weather reuses the existing repositories and adds no network client or service",()=>{
 const all=fs.readdirSync(path.join(root,app,"feature/weather")).map(f=>src("feature/weather/"+f)).join("\n");
 assert.doesNotMatch(all,/https?:\/\/|OkHttp|SharedHttp|HttpURLConnection/);
 assert.match(all,/TodayRepository\(context\)\.weather\(/);assert.match(all,/TodayDetailRepository\(context\)\.forecast\(/);
 assert.match(all,/repeatOnLifecycle\(Lifecycle\.State\.RESUMED\)/);assert.doesNotMatch(all,/0xFF/);
});
test("Drafts stay in app-private storage and leave it only through a grant or the system picker",()=>{
 const all=fs.readdirSync(path.join(root,app,"feature/writing")).map(f=>src("feature/writing/"+f)).join("\n");
 assert.doesNotMatch(all,/https?:\/\/|SharedHttp|externalMedia|getExternal/);
 assert.match(all,/ATOMIC_MOVE/);assert.match(all,/fd\.sync\(\)/);assert.match(all,/FLAG_GRANT_READ_URI_PERMISSION/);assert.match(all,/ActivityResultContracts\.CreateDocument/);
 assert.match(read("android-native/app/src/main/res/xml/autonomous_file_paths.xml"),/<cache-path name="writing_share" path="writing-share\/"/);
 assert.match(all,/AksaraSoundPolicy\.allowed\(/);assert.match(all,/USAGE_ASSISTANCE_SONIFICATION/);
});
test("Covers come only from Project Gutenberg with bounded caches and an honest fallback",()=>{
 const c=src("feature/library/GutenbergCovers.kt");
 assert.deepEqual([...new Set(c.match(/https:\/\/[^/"]+/g))],["https://www.gutenberg.org"]);
 assert.match(c,/inSampleSize/);assert.match(c,/LruCache/);assert.match(c,/coversToEvict\(/);
 assert.match(src("feature/chat/GutenbergLibrary.kt"),/GeneratedBookCover\(/);
});
