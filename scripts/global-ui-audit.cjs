"use strict";
const {execFileSync}=require("node:child_process");
const path=require("node:path");
const root=path.resolve(__dirname,"..");
const git=(...args)=>execFileSync("git",args,{cwd:root,encoding:"utf8",maxBuffer:32*1024*1024});
const androidUi=/^android-native\/app\/src\/(?:main|cortex|noCortex)\/java\/.*\.kt$/;
const rules=[
  ["gold-accent",/\b(?:AksaraColors\.gold|AksaraUnifiedGlass\.accent|Color\(0x(?:FF)?E6C58B\b|Color\.Yellow\b)/i],
  ["blue-indigo-accent",/\b(?:accent(?:Color)?|iconTint|iconColor|tint)\s*=\s*Color\(0x(?:FF)?(?:2196F3|3F51B5|6366F1|4F46E5|2563EB|3B82F6|1D4ED8|3730A3|4338CA|818CF8)\b/i],
  ["symbol-icon",/\b(?:AksaraIcon|IconButton|AksaraButton|AksaraText|Text)\s*\(\s*"(?:[✓✔✕✖×✦★☆⚙☰➕➖▶◀►❯›→←↑↓]|\\u(?:2713|2714|00[dD]7|2605|2699|25[bB]6|219[0-3]))(?:\s*"|(?=\s))/u],
  ["emoji-icon",/\b(?:AksaraIcon|IconButton|AksaraButton|AksaraText|Text)\s*\(\s*"\p{Extended_Pictographic}(?:\ufe0f)?(?:\s*"|(?=\s))/u],
  ["remote-icon",/\b(?:iconUrl|logoUrl|faviconUrl|iconUri|logoUri)\s*=\s*"https?:\/\//i],
  ["white-outline",/\b(?:border\s*=\s*Color\.White\b|Modifier\.border\s*\([^,\n]+,\s*Color\.White\b)/],
  ["raw-dialog",/(?:^|[^\w.])(?:Dialog|AlertDialog)\s*\(/]
];
function violations(file,line){
  if(!androidUi.test(file))return [];
  const trimmed=line.trim();
  if(trimmed.startsWith("//")||trimmed.startsWith("*")||trimmed.startsWith("import "))return [];
  return rules.filter(([id,re])=>{
    if(!re.test(line))return false;
    if(id==="raw-dialog"){
      if(file.endsWith("/core/design/AksaraNativeGlassDialog.kt"))return false;
      // Fullscreen camera is a capture surface, not a translucent modal.
      if(file.endsWith("/feature/chat/CameraVisionDialog.kt")&&line.includes("usePlatformDefaultWidth = false"))return false;
    }
    return true;
  }).map(([id])=>id);
}
function audit(base){
  const files=git("diff","--name-only","-z","--diff-filter=ACMR",base,"HEAD").split("\0").filter(Boolean);
  let failures=[];let checked=0;
  for(const file of files){
    if(!androidUi.test(file))continue;
    checked++;
    const diff=git("diff","--no-ext-diff","--unified=0",base,"HEAD","--",file);
    let current=0;
    for(const line of diff.split("\n")){
      const hunk=/^@@ .* \+(\d+)(?:,\d+)? @@/.exec(line);
      if(hunk){current=Number(hunk[1]);continue;}
      if(line.startsWith("+++")||line.startsWith("---"))continue;
      if(line.startsWith("+")){
        for(const rule of violations(file,line.slice(1)))failures.push({file,line:current,rule});
        current++;
      }else if(line.startsWith(" "))current++;
    }
  }
  return {checked,failures};
}
// Check literal icon calls against the same local registry used by the renderer.
function iconRegistry(vectors,artwork){
  const ids=new Set([...vectors.matchAll(/^\s*"([^"]+)"\s+to\s+(?:listOf\(|R\.drawable\.)/gm)].map(m=>m[1]));
  const assets=artwork.split("val assets = mapOf(")[1]?.split("\n    )")[0]||"";
  for(const m of assets.matchAll(/"([^"]+)"\s+to\s+R\.drawable\./g))ids.add(m[1]);
  const aliases=artwork.split("val iconAssets = mapOf(")[1]?.split("\n    )")[0]||"";
  for(const m of aliases.matchAll(/"([^"]+)"\s+to\s+"([^"]+)"/g))if(ids.has(m[2]))ids.add(m[1]);
  return ids;
}
function literalIconViolations(file,line,ids){
  if(!androidUi.test(file)||/^\s*(?:\/\/|\*|import )/.test(line))return [];
  return [...line.matchAll(/\b(?:AksaraIcon|AudioControl)\s*\(\s*"([a-zA-Z0-9_-]+)"/g)]
    .filter(m=>!ids.has(m[1])).map(m=>"unregistered-icon:"+m[1]);
}
// Whole checkout, not only new diff lines. Use tracked immutable source, including
// unchanged legacy paths, so a clean PR cannot conceal earlier violations.
function auditTracked(){
  const files=git("ls-tree","-r","--name-only","-z","HEAD").split("\0").filter(file=>androidUi.test(file));
  if(!files.length)throw Error("No tracked Android UI source found");
  const failures=[];
  const design="android-native/app/src/main/java/my/aksara/nativeapp/core/design/";
  const ids=iconRegistry(git("show","HEAD:"+design+"AksaraVectorIcons.kt"),git("show","HEAD:"+design+"HumanisticArtwork.kt"));
  if(!ids.size)throw Error("Empty icon registry");
  for(const file of files){
    const content=git("show","HEAD:"+file);
    content.split("\n").forEach((line,i)=>{for(const rule of [...violations(file,line),...literalIconViolations(file,line,ids)])failures.push({file,line:i+1,rule});});
  }
  return {checked:files.length,failures};
}
module.exports={violations,audit,auditTracked,iconRegistry,literalIconViolations};
if(require.main===module){
  const base=process.env.UI_AUDIT_BASE;
  if(!base||/^0+$/.test(base)){
    if(process.env.GITHUB_EVENT_NAME==="pull_request")throw Error("UI audit requires the PR base SHA");
    console.log("No diff base supplied; full tracked-source audit still runs.");
  }else{
    // Validate the PR base/ref, preserving the existing changed-source report.
    const result=audit(base);
    console.log("Global UI changed-source audit: "+result.checked+" Kotlin files, "+result.failures.length+" violations.");
  }
  const result=auditTracked();
  for(const f of result.failures)console.error(f.file+":"+f.line+" ["+f.rule+"]");
  console.log("Global UI full tracked-source audit: "+result.checked+" Kotlin files, "+result.failures.length+" violations.");
  if(result.failures.length)process.exitCode=1;
}
