const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const read=p=>fs.readFileSync(p,'utf8');
const root='android-native/app/src/cortex/';
const build=read('android-native/scripts/build-cortex-workstation.sh');
const wf=read('.github/workflows/aksara-cortex-preview.yml');
const runtime=read(root+'java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt');
const smoke=read(root+'assets/cortex-foundation/aksara-workstation');
test('full workstation uses arm64 sealed payload, network-isolated checks, single APK',()=>{
  assert.match(build,/scripts\.bundles\.native/);
  assert.match(build,/sha256sum -c/);
  assert.match(build,/unshare --net/);
  assert.match(build,/apt-mark hold libc6 libc-bin/);
  assert.match(build,/zstd -t/);
  assert.match(wf,/ubuntu-24\.04-arm/);
  assert.match(wf,/integration\/cortex-full-workstation/);
  assert.match(wf,/payloadSha256/);
  assert.match(wf,/APK exceeds single-file delivery budget/);
});
test('fresh initialization checks actual local execution before a durable receipt',()=>{
  assert.match(runtime,/if \(!installed\(context\)\)/);
  assert.match(runtime,/verifyWorkstationIfNeeded/);
  assert.match(runtime,/verifyWorkstation\(context\)[\s\S]*AtomicFile/);
  assert.match(smoke,/hermes tools list/);
  assert.match(smoke,/ffprobe/);
  assert.match(smoke,/gcc "\$scratch\/probe\.c"/);
  assert.match(smoke,/WORKSTATION_LOCAL_OK/);
});

 test('existing Cortex service policy is preserved across CI package installation',()=>{
  assert.match(build,/sudo mv -- "\$policy" "\$work\/original-policy-rc.d"/);
  assert.match(build,/sudo mv -- "\$work\/original-policy-rc.d" "\$policy"/);
  assert.doesNotMatch(build,/Unexpected existing policy-rc.d/);
});

test('PPTX is bundled using an integrity-pinned wheel and real import',()=>{
  assert.doesNotMatch(build.match(/packages=\([^\n]+\)/)[0],/python3-pptx/);
  assert.match(build,/python_pptx-1\.0\.2-py3-none-any\.whl/);
  assert.match(build,/160838e0b8565a8b1f67947675886e9fea18aa5e795db7ae531606d68e785cba/);
  assert.match(build,/--no-deps --no-index/);
  assert.match(build,/from pptx import Presentation/);
});

test('attested development overlay is installed before the compiler apt transaction',()=>{
  assert.match(build,/sudo python3 scripts\/install-cortex-dev-overlay.py/);
  assert.ok(build.indexOf('install-cortex-dev-overlay.py') < build.indexOf('inside apt-get -s install'));
  assert.match(build,/dpkg-query -W libc6-dev libc-dev-bin libcrypt-dev linux-libc-dev rpcsvc-proto/);
  const overlay=read('android-native/scripts/install-cortex-dev-overlay.py');
  assert.match(overlay,/tar\.extractall\(root,filter='data'\)/);
  assert.match(overlay,/status\.workstation-new/);
});

test('Hermes native staging uses the upstream isolated PM entry point',()=>{
  assert.match(build,/from scripts\.bundles\.native import stage_native/);
  assert.match(build,/stage_native\(Namespace\(out=sys\.argv\[1\]/);
  assert.doesNotMatch(build,/python3 -B -m scripts\.bundles\.native/);
});
