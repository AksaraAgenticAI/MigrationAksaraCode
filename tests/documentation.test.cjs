"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const {execFileSync}=require("node:child_process");
const root=path.join(__dirname,"..");
const files=execFileSync("git",["ls-files","-z","--cached","--others","--exclude-standard","*.md"],{cwd:root,encoding:"utf8"})
  .split("\0").filter(file=>file&&fs.existsSync(path.join(root,file)));
// Licence files shipped by other projects keep their own text.
const ours=files.filter(file=>!file.includes("/src/main/assets/"));
const links=file=>[...fs.readFileSync(path.join(root,file),"utf8").replace(/```[\s\S]*?```/g,"").matchAll(/\]\(([^)\s]+)\)/g)]
  .map(match=>match[1].split("#")[0]).filter(target=>target&&!/^[a-z]+:/i.test(target))
  .map(target=>path.posix.normalize(path.posix.join(path.posix.dirname(file),target)));

test("Internal documentation links resolve",()=>{
  const broken=ours.flatMap(file=>links(file).filter(target=>!fs.existsSync(path.join(root,target))).map(target=>`${file} -> ${target}`));
  assert.deepEqual(broken,[]);
});
test("Every engineering document is listed in the documentation index",()=>{
  const listed=new Set(links("docs/README.md"));
  const missing=ours.filter(file=>/^(docs|android-native\/docs)\//.test(file)&&file!=="docs/README.md"&&!listed.has(file));
  assert.deepEqual(missing,[]);
});
