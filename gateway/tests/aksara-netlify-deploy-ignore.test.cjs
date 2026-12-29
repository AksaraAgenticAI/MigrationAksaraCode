"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),os=require("node:os"),path=require("node:path"),{spawnSync}=require("node:child_process");
const script=path.resolve(__dirname,"../scripts/netlify-ignore-production.sh");
test("production deploy ignore compares cumulative gateway inputs and fails open on missing provenance",()=>{
 const root=fs.mkdtempSync(path.join(os.tmpdir(),"aksara-netlify-deploy-"));
 const git=(...args)=>{const r=spawnSync("git",args,{cwd:root,encoding:"utf8"});assert.equal(r.status,0,r.stderr);return r.stdout.trim();};
 const write=(name,content)=>{const file=path.join(root,name);fs.mkdirSync(path.dirname(file),{recursive:true});fs.writeFileSync(file,content);};
 const commit=()=>{git("add","-A");git("commit","-qm","fixture");return git("rev-parse","HEAD");};
 const check=(before,after,context="production")=>spawnSync("bash",[script],{cwd:path.join(root,"gateway"),env:{...process.env,CONTEXT:context,CACHED_COMMIT_REF:before,COMMIT_REF:after},encoding:"utf8"}).status;
 try{
  git("init","-q");git("config","user.name","fixture");git("config","user.email","fixture@example.invalid");
  write("gateway/netlify/functions/chat.js","v1");write("gateway/package-lock.json","v1");write("android-native/app/layout.kt","old");
  const base=commit();
  write("android-native/app/layout.kt","new");write("docs/guide.md","doc");write("gateway/tests/test.cjs","test");write("gateway/docs/report.md","report");write("android-native/asset.png","asset");
  const unrelated=commit();
  assert.equal(check(base,unrelated),0,"Android/UI/assets/docs/test-only skip");
  assert.equal(check(base,unrelated,"deploy-preview"),1,"preview is never skipped by production policy");
  write("gateway/netlify/functions/chat.js","v2");const changed=commit();
  write("android-native/cortex.kt","new");const latest=commit();
  assert.equal(check(unrelated,latest),1,"a preceding gateway change must not be hidden by final Android-only commit");
  assert.equal(check(changed,latest),0,"already-built gateway unchanged");
  write("gateway/package-lock.json","v2");const dependency=commit();assert.equal(check(latest,dependency),1);
  write("contracts/aksara-brain.json","new contract");const contract=commit();assert.equal(check(dependency,contract),1);
  write("gateway/future-runtime-config","future");const unknown=commit();assert.equal(check(contract,unknown),1);
  fs.unlinkSync(path.join(root,"gateway/netlify/functions/chat.js"));const deleted=commit();assert.equal(check(unknown,deleted),1);
  assert.equal(check(deleted,deleted),1,"no-cache identical refs fail open");
  assert.equal(check("",deleted),1);assert.equal(check("0".repeat(40),deleted),1);
  assert.equal(check("invalid",deleted),1);
  assert.equal(check(deleted,base),1,"divergent history fails open");
 }finally{fs.rmSync(root,{recursive:true,force:true});}
});
test("Netlify ignore hook is bound to production only",()=>{
 const cfg=fs.readFileSync(path.resolve(__dirname,"../netlify.toml"),"utf8");
 assert.match(cfg,/\[context\.production\]\s+ignore = "bash \.\/scripts\/netlify-ignore-production\.sh"/);
 assert.equal((cfg.match(/\bignore\s*=/g)||[]).length,1);
});
