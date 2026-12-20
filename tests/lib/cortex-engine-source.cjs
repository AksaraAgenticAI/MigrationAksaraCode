"use strict";
// The Cortex engine keeps its guest-side Python programs as asset files. Contract tests that assert
// on guest behaviour read them through this helper, together with the Kotlin dispatcher.
const fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,"../..");
const engineFile=path.join(root,"android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentEngine.kt");
const guestDir=path.join(root,"android-native/app/src/cortex/assets/cortex-foundation/guest");
function guestScripts(){
 return Object.fromEntries(fs.readdirSync(guestDir).filter(f=>f.endsWith(".py")).sort().map(f=>[f.slice(0,-3),fs.readFileSync(path.join(guestDir,f),"utf8")]));
}
// Re-inlines each guest script where the dispatcher loads it, so contract tests keep reasoning about
// "the code that runs for this kind" without caring whether it is a literal or an asset.
function engineSource(){
 const scripts=guestScripts();
 return fs.readFileSync(engineFile,"utf8").replace(/CortexGuestScripts\.load\(context,"([a-z-]+)"\)/g,(_,name)=>{
  if(!(name in scripts))throw new Error("Missing guest script "+name);
  const body=scripts[name].split("\n").map(l=>l?" ".repeat(16)+l:l).join("\n");
  return '"""\n'+body+'\n            """.trimIndent()';
 });
}
module.exports={engineSource,guestScripts,engineFile,guestDir};
