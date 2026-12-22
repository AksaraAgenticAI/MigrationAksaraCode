'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {spawnSync}=require('node:child_process');
const root=path.join(__dirname,'../android-native/');
const read=p=>fs.readFileSync(root+p,'utf8');
const foundation='app/src/cortex/assets/cortex-foundation/';
const doctor=read(foundation+'aksara-doctor');
const audit=doctor.slice(doctor.indexOf('cortex_package_database() {'),doctor.indexOf('\n}\n',doctor.indexOf('cortex_package_database() {'))+3);

function withDpkg(body,script){
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-dpkg-'));
  try{
    fs.writeFileSync(path.join(dir,'dpkg'),'#!/bin/bash\n'+body+'\n',{mode:0o755});
    const r=spawnSync('bash',['-c',script],{encoding:'utf8',timeout:20000,env:{PATH:dir+':'+process.env.PATH}});
    return {status:r.status,out:r.stdout+r.stderr};
  }finally{fs.rmSync(dir,{recursive:true,force:true});}
}
const report=`cat <<'EOR'
The following packages are missing the md5sums control file in the
database, they need to be reinstalled:
 coreutils-from-uutils GNU coreutils stay installed

The following packages have been unpacked but not yet configured.
They must be configured using dpkg --configure or the configure
menu option in dselect for them to work:
 libfoo:arm64         Foo library
EOR`;

test('the audit names every affected package and how to resolve it, though dpkg exits 0',()=>{
  const r=withDpkg(report,audit+'\ncortex_package_database');
  assert.equal(r.status,1);
  assert.match(r.out,/^\[FAIL\] Package database \(required\): /);
  assert.match(r.out,/coreutils-from-uutils/);assert.match(r.out,/apt-get install --reinstall coreutils-from-uutils/);
  assert.match(r.out,/libfoo:arm64 \(to resolve: sudo dpkg --configure -a\)/);
  assert.equal(r.out.trim().split('\n').length,1);
});
test('a clean database passes; an unreadable one fails with its real message',()=>{
  assert.deepEqual(withDpkg('exit 0',audit+'\ncortex_package_database').status,0);
  const r=withDpkg('echo "dpkg: error: parsing file status near line 3" >&2; exit 2',audit+'\ncortex_package_database');
  assert.equal(r.status,1);assert.match(r.out,/exit 2: dpkg: error: parsing file/);
});
test('a failed audit never prevents the functional package test, and stays a failure',()=>{
  const health=doctor.slice(doctor.indexOf('    cortex_package_database || failed=1\n    check dpkg'),doctor.indexOf('    section Network'));
  const r=withDpkg(report,audit+'\nfailed=0; check(){ echo "RAN $*"; }\n'+health+'\nexit "$failed"');
  assert.equal(r.status,1);
  assert.match(r.out,/RAN dpkg 240 pkg/);assert.match(r.out,/RAN npm 150 npm/);
});
test('package integrity is fixed at its origin, never by an exception or a loosened check',()=>{
  const fix=read('app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPackageDatabase.kt');
  const runtime=read('app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt');
  const build=read('scripts/build-cortex-workstation.sh');
  assert.match(fix,/FileInstaller\.install\(manifest, "", 420\)/);
  assert.match(fix,/list\.readLines\(\)\.all/);
  // Runs on every shell verification, so an existing installation heals without a reinstall.
  assert.match(runtime,/CortexPackageDatabase\.completeStandIn\(root\)/);
  assert.doesNotMatch(doctor,/coreutils-from-uutils/);
  // Verified on the re-extracted archive and on the state the runtime's first start leaves.
  assert.ok(build.indexOf('final-archive-smoke.txt')<build.indexOf('verify-cortex-package-db.sh'));
  assert.match(build,/grep -qx CORTEX_PACKAGE_DB_OK/);
});
test('aksara-capabilities prints real newlines',()=>{
  const r=spawnSync('bash',[root+foundation+'aksara-capabilities'],{encoding:'utf8',timeout:20000});
  assert.equal(r.status,0);
  assert.doesNotMatch(r.stdout,/\\n/);
  assert.match(r.stdout,/\n\[Android native API bridge\]\n/);
});
