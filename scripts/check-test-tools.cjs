#!/usr/bin/env node
"use strict";
/**
 * What the host tests need, checked by running it. A test that cannot find its tool skips itself, and a skipped
 * test looks almost like a passed one, so CI runs this first and fails with the name of whatever is missing.
 *
 *   node scripts/check-test-tools.cjs            tools for the Node and Python tests
 *   node scripts/check-test-tools.cjs --android  also the toolchain for Gradle builds and tests
 */
const fs=require("node:fs");
const path=require("node:path");
const {spawnSync}=require("node:child_process");

const root=path.join(__dirname,"..");
const gradle=fs.readFileSync(path.join(root,"android-native/app/build.gradle.kts"),"utf8");
const pinned=(name,source=gradle)=>{
  const found=source.match(name)?.[1];
  if(!found)throw new Error(`Not found in the Gradle build files: ${name}`);
  return found;
};

/** [name, command, what it must print, the tests that use it, Ubuntu package] */
const HOST=[
  ["Node 22 or newer",["node","--version"],/^v(2[2-9]|[3-9]\d)\./,"every tests/*.test.cjs",null],
  ["Python 3.11 or newer",["python3","--version"],/3\.(1[1-9]|[2-9]\d)/,"android-native/ci, Cortex scripts","python3"],
  ["Bash",["bash","--version"],/version [5-9]/,"Cortex shell contracts","bash"],
  ["Git",["git","--version"],/git version/,"Forge, inventories","git"],
  ["ssh-keygen",["bash","-c","command -v ssh-keygen"],/ssh-keygen/,"cortex-workstation","openssh-client"],
  ["clangd",["clangd","--version"],/clangd version/,"cortex-v101-v170-foundation","clangd"],
  ["C compiler",["cc","--version"],/\d+\.\d+/,"cortex-v101-v170-foundation, cortex-runtime-reliability","gcc"],
  ["dpkg-deb",["dpkg-deb","--version"],/archive/i,"cortex-runtime-reliability","dpkg"],
  ["zstd",["zstd","--version"],/zstandard/i,"cortex-runtime-reliability","zstd"],
  ["xz",["xz","--version"],/xz/i,"cortex-runtime-reliability","xz-utils"],
  ["gzip",["gzip","--version"],/gzip/i,"cortex-runtime-reliability","gzip"],
  ["setsid, timeout and unshare",["bash","-c","command -v setsid && command -v timeout && command -v unshare"],/unshare/,"cortex-runtime-reliability","util-linux coreutils"],
];

function android(){
  const sdk=process.env.ANDROID_HOME||process.env.ANDROID_SDK_ROOT||"";
  const inSdk=(name,...parts)=>[name,sdk?fs.existsSync(path.join(sdk,...parts)):false,sdk?path.join(sdk,...parts):"ANDROID_HOME is not set"];
  const ndk=pinned(/ndkVersion\s*=\s*"([\d.]+)"/),compile=pinned(/compileSdk\s*=\s*(\d+)/);
  const cmake=pinned(/version\s*=\s*"([\d.]+)"/,fs.readFileSync(path.join(root,"android-native/engine/local-inference/build.gradle.kts"),"utf8"));
  const cargo=spawnSync("cargo",["--version"],{encoding:"utf8"});
  const javac=spawnSync("javac",["-version"],{encoding:"utf8"});
  return [
    ["JDK 17",/^javac 17\./.test(((javac.stdout||"")+(javac.stderr||"")).split("\n").find(line=>line.startsWith("javac"))||""),"javac -version"],
    inSdk(`Android platform ${compile}`,"platforms",`android-${compile}`,"android.jar"),
    inSdk(`NDK ${ndk}`,"ndk",ndk,"source.properties"),
    inSdk(`CMake ${cmake}`,"cmake",cmake,"bin","cmake"),
    ["Rust",cargo.status===0,(cargo.stdout||"cargo is not installed").trim()],
    inSdk("adb","platform-tools","adb"),
  ];
}

function check(tools=HOST,run=spawnSync){
  return tools.map(([name,[command,...args],expected,users,install])=>{
    const result=run(command,args,{encoding:"utf8",timeout:10_000});
    const output=`${result.stdout||""}${result.stderr||""}`;
    const ok=result.status===0&&expected.test(output);
    return {name,ok,users,install,found:ok?output.trim().split("\n")[0]:result.error?.code==="ENOENT"?"not installed":`unexpected: ${output.trim().split("\n")[0]||`exit ${result.status}`}`};
  });
}

function main(argv){
  const rows=check();
  for(const row of rows)console.log(`${row.ok?"ok     ":"MISSING"} ${row.name}: ${row.found}${row.ok?"":` (needed by ${row.users}${row.install?`; Ubuntu: apt-get install ${row.install}`:""})`}`);
  let ok=rows.every(row=>row.ok);
  if(argv.includes("--android"))for(const [name,present,where] of android()){
    console.log(`${present?"ok     ":"MISSING"} ${name}: ${where}`);
    ok&&=present;
  }
  return ok?0:1;
}

module.exports={HOST,check};
if(require.main===module)process.exitCode=main(process.argv.slice(2));
