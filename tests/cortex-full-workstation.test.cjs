const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const read=p=>fs.readFileSync(p,'utf8');
const root='android-native/app/src/cortex/';
const build=read('android-native/scripts/build-cortex-workstation.sh');
const wf=read('.github/workflows/aksara-cortex-preview.yml');
const stage=read('android-native/ci/stage_online_workstation.py');
const gradle=read('android-native/app/build.gradle.kts');
const runtime=read(root+'java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt');
const smoke=read(root+'assets/cortex-foundation/aksara-workstation');
test('workstation uses arm64 sealed payload, network-isolated checks, online APK budget',()=>{
  assert.match(build,/scripts\.bundles\.native/);
  assert.match(build,/sha256sum -c/);
  assert.match(build,/unshare --net/);
  assert.match(build,/apt-mark hold libc6 libc-bin/);
  assert.match(build,/zstd -t/);
  assert.match(wf,/ubuntu-24\.04-arm/);
  assert.match(stage,/sha256\(archive\) == manifest\["payloadSha256"\]/);
  assert.match(wf,/os\.path\.getsize\(sys\.argv\[1\]\) < 1000000000/);
  assert.match(wf,/APK exceeds distribution budget/);
});
test('single online APK delivers the entire verified workstation without a Full build toggle',()=>{
  assert.doesNotMatch(wf,/AKSARA_BUILD_FULL/);
  assert.match(gradle,/cortexBasic = [^\n]*\?: true$/m);
  assert.doesNotMatch(wf,/-P(enableCortexPreview|aksaraCortexBasic|aksaraStableCortex|aksaraPreviewSuffix)/);
  assert.ok(wf.includes('stage_online_workstation.py release workstation-payload'));
  assert.ok(stage.includes('(assets / ARCHIVE).unlink(missing_ok=True)'));
  assert.ok(wf.includes("assert 'assets/bootstrap-arm64.tar.zst' not in names"));
  assert.ok(wf.includes("assert 'assets/workstation-download.json' in names"));
  assert.ok(wf.includes('--allow-external-workstation'));
  assert.ok(wf.includes('--release-tag delivery/Aksara-Basic-arm64.apk workstation-payload/bootstrap-arm64.tar.zst'));
  assert.ok(wf.includes('apks=(Aksara-Basic-arm64.apk)'));
  assert.ok(wf.includes('test ! -e delivery/Aksara-Full-arm64.apk'));
  assert.doesNotMatch(wf,/cp .*Aksara-Full-arm64.apk/);
  assert.doesNotMatch(wf,/Build Basic APK from the same verified workstation/);
});
test('fresh initialization checks actual local execution before a durable receipt',()=>{
  // Every rootfs use passes the access gate; only the installer's verification accepts an unfinished install.
  assert.match(runtime,/private fun verifyShell\(context: Context, installing: Boolean\): Boolean \{\s+requireAccess\(context, installing\)/);
  assert.match(runtime,/verifyWorkstationIfNeeded/);
  assert.match(runtime,/verifyWorkstation\(context, installing\)[\s\S]*AtomicFile/);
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

test('Hermes bytecode coverage uses isolated staged Python and still rejects missing caches',()=>{
  const {spawnSync}=require('node:child_process');
  const os=require('node:os'), path=require('node:path');
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'hermes-bytecode-'));
  const patch=build.match(/python3 - "\$work\/hermes-src\/scripts\/bundles\/bytecode\.py" <<'PY'\n([\s\S]*?)\nPY\n/);
  assert.ok(patch,'pinned bytecode builder patch missing');
  const fixture=path.join(tmp,'bytecode.py');
  const source=[
    'import subprocess, sys',
    'from pathlib import Path',
    'def _uncovered(root):',
    '    from importlib.util import cache_from_source',
    '    assert sys.flags.isolated, "coverage must use isolated staged Python"',
    '    return [p for p in root.glob("*.py") if not Path(cache_from_source(p)).exists()], 0',
    'def check(python, source_root):',
    '    if True:',
    '        missing, _unparseable = _uncovered(source_root)',
    '        return missing',
  ].join('\n')+'\n';
  const run=(args)=>{
    const p=spawnSync('python3',args,{encoding:'utf8'});
    assert.equal(p.status,0,p.stderr||p.error?.message);
    return p.stdout;
  };
  try {
    fs.writeFileSync(fixture,source);
    run(['-c',patch[1],fixture]);
    run(['-c',[
      'import pathlib, runpy, sys, py_compile',
      'base=pathlib.Path(sys.argv[1])',
      'root=base/"payload"; root.mkdir()',
      'module=root/"sample.py"; module.write_text("x=1\\n")',
      'check=runpy.run_path(str(base/"bytecode.py"))["check"]',
      'assert check(sys.executable,root)==[module]',
      'py_compile.compile(str(module),doraise=True)',
      'assert check(sys.executable,root)==[]',
    ].join('\n'),tmp]);
  } finally {fs.rmSync(tmp,{recursive:true,force:true});}
});

test('workstation detaches pseudo-filesystems before symlink normalization and never walks them',()=>{
  const {spawnSync}=require('node:child_process');
  const os=require('node:os'), path=require('node:path');
  const detach=build.indexOf('while (($'+'{#mounted[@]})); do');
  const normalize=build.indexOf('# Normalize absolute Linux symlinks');
  assert.ok(detach>=0 && detach<normalize);
  assert.ok(build.indexOf('sudo unshare --net -- chroot')<detach);
  assert.ok(build.slice(detach,normalize).includes('sudo umount "$'+'{mounted[i]}"'));
  const script=build.slice(normalize).match(/sudo python3 - "\$root" <<'PY'\n([\s\S]*?)\nPY\n/);
  assert.ok(script);
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-symlinks-'));
  try {
    for(const name of ['proc','dev','sys','run','usr/bin','etc']) {
      fs.mkdirSync(path.join(tmp,name),{recursive:true});
      fs.symlinkSync('/etc/target',path.join(tmp,name,'link'));
    }
    const p=spawnSync('python3',['-c',script[1],tmp],{encoding:'utf8'});
    assert.equal(p.status,0,p.stderr||p.error?.message);
    for(const name of ['proc','dev','sys','run'])
      assert.equal(fs.readlinkSync(path.join(tmp,name,'link')),'/etc/target');
    assert.equal(fs.readlinkSync(path.join(tmp,'usr/bin/link')),'../../etc/target');
    assert.equal(fs.readlinkSync(path.join(tmp,'etc/link')),'target');
  } finally {fs.rmSync(tmp,{recursive:true,force:true});}
});

test('Cortex configures requested toolsets once through profile YAML and verifies the real CLI list',()=>{
  assert.match(build,/yaml\.safe_load/);
  assert.match(build,/config\["platform_toolsets"\] = platform_toolsets/);
  assert.match(build,/platform_toolsets\.get\("cli", \["hermes-cli"\]\)/);
  assert.match(build,/"hermes-cli", "video", "video_gen", "x_search", "stt", "kanban", "context_engine", "a2a"/);
  assert.doesNotMatch(build,/config\["toolsets"\] = toolsets/);
  assert.doesNotMatch(build,/tools enable video video_gen x_search stt kanban context_engine a2a/);
  assert.match(build,/config set stt\.enabled true/);
  assert.match(build,/\.aksara-full-toolsets-v1/);
  assert.match(build,/for name in \("video", "video_gen", "x_search", "kanban", "context_engine", "a2a"\)/);
  // Optional toolsets are persisted; credentials/plugins decide runtime availability.
  assert.match(build,/Hermes CLI optional toolset was not persisted/);
  assert.match(build,/Hermes core toolset not enabled/);
  assert.match(build,/grep -Eq/);
  assert.doesNotMatch(build,/for name in video video_gen x_search stt kanban context_engine a2a/);
  assert.doesNotMatch(build,/Hermes toolset not enabled/);
});
test('Android excludes only incompatible CUDA accelerator before sealing and retains online payload budget',()=>{
  assert.match(build,/name != "llamacpp-cuda"/);
  assert.match(build,/zstd -T2 -19/);
  assert.match(build,/rootfs-size\.txt/);
  assert.match(build,/test "\$bytes" -lt 2100000000/);
  assert.doesNotMatch(build,/test "\$bytes" -lt 1800000000/);
  assert.ok(2100000000 < 2 ** 31);
  assert.match(stage,/GITHUB_ASSET_LIMIT = 2 \* 1024\*\*3/);
});

test('PPTX uses the active apt Python site and a checksum-verified repair asset',()=>{
  assert.match(build,/--target "\$python_site"/);
  assert.match(build,/numpy\.__file__/);
  assert.match(stage,/"python_pptx-1\.0\.2-py3-none-any\.whl": WHEEL_SHA256/);
  assert.match(wf,/z\.read\('assets\/python_pptx-1\.0\.2-py3-none-any\.whl'\)/);
  assert.match(runtime,/stageRepairWheel/);
  assert.match(runtime,/MessageDigest\.getInstance\("SHA-256"\)/);
  assert.match(smoke,/PPTX repair wheel integrity mismatch/);
  assert.match(smoke,/os\.replace\(temp, dest\)/);
  assert.match(smoke,/PYTHON FAIL \$module/);
  assert.match(smoke,/PPTX ROUNDTRIP PASS/);
});
test('final archive passes without repair and disposable tree proves offline recovery',()=>{
  const sealed=build.indexOf('zstd -t "$delivery/bootstrap-arm64.tar.zst"');
  const final=build.indexOf('final-archive-smoke.txt');
  const repair=build.indexOf('offline-repair-smoke.txt');
  assert.ok(sealed>=0 && sealed<final && final<repair);
  assert.match(build,/Repair fixture still has an alternate PPTX installation/);
  assert.match(build,/sudo unshare --net -- chroot[^\n]+--runtime/);
  assert.match(runtime,/workstation-repair-v2/);
  assert.match(runtime,/runCatching \{ verifyWorkstationIfNeeded\(context, installing\) \}\.onFailure/);
  assert.match(runtime,/workstationWarning =/);
  assert.match(smoke,/HERMES FAIL/);
});

test('Ubuntu full-capability payload installs a safe pkg helper and capability probes',()=>{
  const builder=read('android-native/scripts/build-cortex-workstation.sh');
  const pkg=read(root+'assets/cortex-foundation/aksara-pkg');
  const caps=read(root+'assets/cortex-foundation/aksara-capabilities');
  const storage=read(root+'assets/cortex-foundation/aksara-setup-storage');
  assert.match(builder,/aksara-pkg "\$root\/usr\/local\/bin\/pkg"/);
  assert.match(builder,/aksara-capabilities "\$root\/usr\/local\/bin\/aksara-capabilities"/);
  assert.match(builder,/aksara-setup-storage "\$root\/usr\/local\/bin\/aksara-setup-storage"/);
  assert.match(builder,/aksara-native "\$root\/usr\/local\/bin\/aksara-native"/);
  assert.match(caps,/check 'Native API bridge' aksara-native/);
  for(const name of ['zsh','fish','coreutils','findutils','procps','psmisc','lsof','iproute2','iputils-ping','netcat-openbsd','socat','rsync','aria2','perl','ruby','php-cli','lua5.4','ninja-build','meson','vim','neovim','micro','screen','git-lfs'])
    assert.match(builder,new RegExp('\\b'+name+'\\b'));
  assert.ok(pkg.includes('--no-remove'));
  assert.ok(pkg.includes('full-upgrade|dist-upgrade'));
  assert.match(pkg,/exit 64/);
  assert.match(caps,/No Android root, systemd service manager, Docker daemon, FUSE mount/);
  assert.match(storage,/does not bypass Android permissions/);
  assert.match(smoke,/aksara-capabilities --check/);
  assert.match(smoke,/pkg full-upgrade/);
});
test('pkg helper blocks protected full distribution upgrades without invoking sudo',()=>{
  const {spawnSync}=require('node:child_process');
  const result=spawnSync('bash',[root+'assets/cortex-foundation/aksara-pkg','full-upgrade'],{encoding:'utf8'});
  assert.equal(result.status,64);
  assert.match(result.stderr,/Blocked: full-upgrade/);
});

test('existing Ubuntu installations receive full-capability helpers and an explicit non-destructive package migration',()=>{
  const runtime=read(root+'java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt');
  const smoke=read(root+'assets/cortex-foundation/aksara-workstation');
  assert.match(runtime,/"aksara-pkg", "aksara-capabilities", "aksara-setup-storage", "aksara-native"/);
  assert.match(runtime,/Os\.chmod\(temp\.absolutePath, 0x16D\)/);
  assert.doesNotMatch(runtime,/ensureChildExecTraversal|Os\.chmod\(root\.absolutePath/);
  assert.match(runtime,/"PATH=" \+ guestPath\(context, originalPath\)/);
  assert.match(smoke,/--full-capability/);
  assert.match(smoke,/SETUJU/);
  assert.match(smoke,/apt-get -s --no-install-recommends --no-remove install/);
  assert.match(smoke,/HOME and projects are not removed/);
  assert.match(smoke,/full-capability-v1/);
});


test('Hermes optional toolsets are configured non-interactively in the profile YAML',()=>{
  const builder=read('android-native/scripts/build-cortex-workstation.sh');
  assert.match(builder,/yaml\.safe_load/);
  assert.match(builder,/config\["platform_toolsets"\] = platform_toolsets/);
  assert.match(builder,/platform_toolsets\.get\("cli", \["hermes-cli"\]\)/);
  assert.match(builder,/"hermes-cli", "video", "video_gen", "x_search", "stt", "kanban", "context_engine", "a2a"/);
  assert.doesNotMatch(builder,/config\["toolsets"\] = toolsets/);
  assert.doesNotMatch(builder,/tools enable video/);
  assert.match(builder,/Hermes profile config was not created/);
  assert.match(builder,/Hermes STT config-only capability is not enabled/);
  assert.match(builder,/Video\/X search\/context engine\/A2A may legitimately remain unavailable/);
});

test('dual distribution preserves one runtime and explicit consent',()=>{
  const gradle=read('android-native/app/build.gradle.kts');
  const screen=require("./lib/ui-source.cjs").cortexWorkspace();
  assert.match(gradle,/aksaraCortexBasic/);
  assert.match(runtime,/LinuxPayloadDownload\.fetch\(spec/);
  assert.match(runtime,/LinuxPayloadDownload\.verify\(archive, spec\)/);
  assert.match(runtime,/BootstrapManager\.installBootstrap\(context, \{ archive\.inputStream\(\) \}/);
  assert.match(runtime,/BootstrapManager\.installBootstrapFromAssets\(context\) \{ report\(CortexInstallUpdate\(CortexInstallStage\.EXTRACT/);
  assert.match(runtime,/installationMarker/);
  assert.match(screen,/text\.trim\(\)\.equals\("setuju", true\)\|\|text\.trim\(\)\.equals\("agree", true\)/);
  assert.match(screen,/val english=uiLabel\("en","ms"\)=="en"/);
  assert.match(screen,/remember\(context,english\)\{CortexPreviewRuntime\.installationNotice\(context,english\)\}/);
  assert.match(runtime,/fun installationNotice\(context: Context, english:Boolean=true\)/);
  assert.match(runtime,/if\(english\)\{/);
});

test('workstation build-time APT uses one signed immutable snapshot, not runtime mirrors',()=>{
  assert.match(build,/apt_snapshot=20261219T190000Z/);
  assert.equal((build.match(/^apt_snapshot=/gm)||[]).length,1);
  assert.match(build,/URIs: https:\/\/snapshot\.ubuntu\.com\/ubuntu\/\$apt_snapshot\//);
  assert.match(build,/Signed-By: \/usr\/share\/keyrings\/ubuntu-archive-keyring\.gpg/);
  assert.match(build,/Dir::Etc::sourceparts "-"/);
  assert.match(build,/APT::Update::Error-Mode "any"/);
  assert.match(build,/indextargets --format/);
  assert.match(build,/apt-index-sha256\.txt/);
  assert.match(build,/sudo rm -f "\$root\/tmp\/aksara-snapshot\.sources" "\$root\/tmp\/aksara-snapshot\.conf"/);
  assert.doesNotMatch(build,/--allow-unauthenticated|trusted=yes/);
});
test('bootstrap and snapshot compatibility is checked before any expensive workstation preparation',()=>{
  const gate=build.indexOf('python3 scripts/check-bootstrap-snapshot.py "$base" "$apt_snapshot" --overlay "$overlay" --report "$delivery/snapshot-compatibility.txt"');
  assert.ok(gate>0);
  assert.ok(gate<build.indexOf('sudo tar --zstd -xf "$base" -C "$root"'));
  assert.ok(gate<build.indexOf('inside apt-get update'));
  assert.ok(build.indexOf('apt_snapshot=')<gate);
  const checker=read('android-native/scripts/check-bootstrap-snapshot.py');
  assert.match(checker,/"gpgv", "--keyring", str\(keyring\)/);
  assert.match(checker,/hashlib\.sha256\(data\)\.hexdigest\(\) != sums\[name\]/);
  assert.match(checker,/HELD = \("libc6", "libc-bin"\)/);
  assert.doesNotMatch(checker,/ports\.ubuntu\.com|archive\.ubuntu\.com/);
  const reviewed=build.match(/^reviewed_tar=(\S+)$/m)[1];
  assert.match(build,/test "\$tar_version" = "\$reviewed_tar"/);
  const patcher=read('android-native/scripts/patch-cortex-tar-source.py');
  assert.ok(patcher.includes(`if version != "${reviewed}":`));
});
test('separate tools have source or archive identity pins and explicit evidence',()=>{
  assert.match(build,/gh_commit=b54f7a3bde50df3c31fdd68b638a0c0378a0ad58/);
  assert.match(build,/rev-parse HEAD\)" = "\$gh_commit"/);
  assert.match(build,/gh_build_date=2024-03-20/);
  assert.match(build,/go build -trimpath -buildvcs=false/);
  assert.match(build,/test "\$pnpm_integrity" = "\$pnpm_expected"/);
  assert.match(build,/test "\$actual" = "\$pnpm_integrity"/);
  assert.match(build,/tar --sort=name/);
  for(const field of ['aptIndexReceiptSha256','cortexBaseSha256','cortexOverlaySha256','cortexUpstreamApkSha256','opencodeBinarySha256','pythonPptxSha256']){
    assert.ok(build.includes(field),field);
  }
});

test('Hermes bytecode uses canonical installed path and retains isolated compilation',()=>{
  assert.ok(build.includes('"-s", str(root), "-p", "/opt/aksara/hermes", str(source_root)'));
  assert.match(build,/Hermes compileall path contract changed/);
  assert.ok(build.includes('export SOURCE_DATE_EPOCH="$(git show -s --format=%ct "$pin")" TZ=UTC PYTHONHASHSEED=0'));
  assert.ok(build.indexOf('export SOURCE_DATE_EPOCH=') < build.indexOf('raise SystemExit(stage_native('));
  assert.match(build,/compileall -q -f --invalidation-mode checked-hash "\$python_site\/pptx"/);
  assert.ok(build.indexOf('compileall -q -f --invalidation-mode checked-hash "$python_site/pptx"') < build.indexOf('sudo tar --sort=name'));
  assert.match(build,/importlib\.util\.MAGIC_NUMBER/);

  assert.match(build,/--invalidation-mode", "unchecked-hash"/);
  assert.match(build,/offline-repair-smoke\.txt/);
});

test('Final Cortex APK verifies the approved native inference payload before publication',()=>{
  assert.ok(wf.includes('python3 android-native/ci/verify_local_generative_apk.py "$apk" > delivery/local-generative-apk.json'));
  assert.ok(wf.includes('SOURCE-COMMIT.txt local-generative-apk.json'));
  assert.ok(wf.includes('cp "$apk" delivery/Aksara-unsigned.apk'));
  assert.doesNotMatch(wf,/basic-local-generative-apk\.json/);
});

test('Cortex rebuilds the pinned security-patched tar source and requires ENOSYS workload evidence',()=>{
  assert.match(build,/Types: deb deb-src/);
  assert.match(build,/^reviewed_tar=1\.35\+dfsg-4ubuntu0\.5$/m);
  assert.match(build,/ac_cv_func_openat2=no/);
  assert.match(build,/dpkg-buildpackage -b -us -uc/);
  assert.match(build,/CORTEX_TAR_COMPAT_OK/);
  assert.match(wf,/tar-cortex-source\.tar\.gz tar-compatibility-smoke\.txt/);
  const probe=read('android-native/scripts/test-cortex-tar.py');
  assert.match(probe,/seccomp_rule_add/);
  assert.match(probe,/errno\.ENOSYS/);
  assert.match(probe,/\/usr\/bin\/dpkg-deb/);
  assert.match(probe,/sentinel\.read_text\(\) == "UNCHANGED"/);
});

test('only the disposable tar builder lifts the Cortex rust-coreutils pin; runtime pins stay byte-identical',()=>{
  const builder=build.indexOf('root="$work/tar-builder"');
  const unpin=build.indexOf("sudo sed -i 's/^Package: rust-coreutils sudo-rs$/Package: sudo-rs/' \"$builder_pins\"");
  const runtime=build.indexOf('root="$runtime_root"');
  assert.ok(builder>0&&unpin>builder&&unpin<runtime);
  assert.ok(unpin<build.indexOf('apt-get -s --no-install-recommends build-dep'));
  assert.match(build,/builder_pins="\$root\/etc\/apt\/preferences\.d\/01cortex-pins"/);
  assert.match(build,/grep -qx 'Package: rust-coreutils sudo-rs' "\$builder_pins"/);
  assert.equal((build.match(/sed -i [^\n]*01cortex-pins|sed -i [^\n]*_pins"/g)||[]).length,1);
  assert.ok(build.indexOf('tar --zstd -xOf "$base" etc/apt/preferences.d/01cortex-pins | cmp - "$runtime_pins"')>runtime);
  assert.doesNotMatch(build,/sed -i[^\n]*runtime_pins/);
});
test('tar build dependencies cannot replace GNU coreutils in the delivered root',()=>{
  assert.match(build,/runtime_root="\$root"/);
  assert.match(build,/root="\$work\/tar-builder"/);
  assert.match(build,/apt-get -s --no-install-recommends build-dep/);
  assert.match(build,/Remv.*coreutils-from-gnu/);
  assert.ok(build.indexOf('root="$work/tar-builder"') < build.indexOf('apt-get --no-install-recommends -y build-dep'));
  assert.ok(build.indexOf('root="$runtime_root"') < build.indexOf('inside dpkg -i /tmp/aksara-tar-build/tar.deb'));
  assert.match(build,/coreutils-from-gnu\)" = "\$gnu_before"/);
  assert.match(build,/apt-get install --no-remove --no-install-recommends/);
  assert.match(build,/CORTEX_TAR_COMPAT_OK/);
});

const jobs=Object.fromEntries(wf.slice(wf.indexOf('\njobs:\n')).split(/\n(?=  [a-z-]+:\n)/).slice(1).map(job=>[job.trim().split(':')[0],job]));
test('the workstation is sealed with tar evidence and only an explicit request on main can publish',()=>{
  assert.match(build,/final-tar-compatibility-smoke\.txt/);
  assert.match(wf,/final-tar-compatibility-smoke\.txt > WORKSTATION-SHA256SUMS/);
  assert.deepEqual(Object.keys(jobs),['request','workstation','native-engines','cortex','qa-apk','sign-apk','release-apk']);
  assert.match(jobs['release-apk'],/^    if: github\.ref == 'refs\/heads\/main' && inputs\.action == 'Publish release'$/m);
  for(const [name,job] of Object.entries(jobs)){
    assert.equal(/contents: write/.test(job),name==='release-apk',name+' may write to the repository only to publish');
    assert.equal(/gh release (create|upload|edit)/.test(job),name==='release-apk',name);
  }
  // A merge is already built by android-source-check; building it here as well took the same hour twice.
  assert.match(wf,/\non:\n  workflow_dispatch:/);
  // Building and testing privately is the default, so a hurried click publishes nothing.
  assert.match(wf,/action:\n[^\n]*\n        type: choice\n        default: Build and verify only\n/);
  assert.match(wf,/certificate:\n[^\n]*\n        type: choice\n        default: QA certificate\n/);
});

test('the signing key reaches only main, and the job that signs cannot publish',()=>{
  const secrets=['CORTEX_KEYSTORE_B64','CORTEX_KEYSTORE_PASSWORD','CORTEX_KEY_ALIAS','CORTEX_KEY_PASSWORD'];
  for(const [name,job] of Object.entries(jobs))for(const secret of secrets)
    assert.equal(job.includes('${{ secrets.'+secret+' }}'),['request','sign-apk'].includes(name),name+' '+secret);
  assert.match(jobs['sign-apk'],/^    if: github\.ref == 'refs\/heads\/main' && \(/m);
  const configuration=jobs.request.slice(jobs.request.indexOf('name: Require complete release signing'));
  assert.match(configuration,/^        if: github\.ref == 'refs\/heads\/main' && \(/m);
  assert.match(jobs['sign-apk'],/sign_release_apk\.py sign/);
  assert.match(jobs['release-apk'],/needs: \[cortex, sign-apk\]/);
  const publication=['verify-native-gateway.cjs --contract-only','sign_release_apk.py verify','gh release create'].map(step=>jobs['release-apk'].indexOf(step));
  assert.ok(publication[0]>0&&publication[0]<publication[1]&&publication[1]<publication[2],String(publication));
  assert.doesNotMatch(jobs['release-apk'],/Aksara-unsigned/);
  assert.match(jobs.cortex,/:app:assembleRelease /);
  assert.doesNotMatch(wf,/app-debug\.apk|assembleDebug|Preview|aksaraMinify/);
});

test('a private build is installable, cannot be mistaken for a release and can obtain its workstation',()=>{
  const qa=jobs['qa-apk'];
  assert.match(qa,/if: inputs\.action == 'Build and verify only' && inputs\.certificate == 'QA certificate'/);
  assert.match(qa,/sign_release_apk\.py qa/);
  assert.match(qa,/OU=Not for release/);
  assert.match(qa,/upload-artifact@/);
  assert.match(jobs.cortex,/stage_online_workstation\.py published/);
  assert.match(jobs.cortex,/verify_dual_distribution\.py --download "\$apk"/);
  // The application accepts exactly the release names the build can bind to; the hash is what it trusts.
  assert.match(stage,/PUBLISHED_TAG = re\.compile\(r"\(\?:aksara\|cortex-qa\)-\[a-f0-9\]\{40\}-\[0-9\]\+-\[0-9\]\+"\)/);
  assert.match(runtime,/releases\/download\/\(\?:aksara\|cortex-qa\)-\[a-f0-9\]\{40\}-\[0-9\]\+-\[0-9\]\+\/bootstrap-arm64/);
  assert.match(runtime,/check\(LinuxPayloadDownload\.verify\(archive, spec\)\)/);
});

test('every pull request validates the Cortex application without signing secrets',()=>{
  const source=read('.github/workflows/android-source-check.yml');
  const compile=source.slice(source.indexOf('\n  android-debug:'));
  const setup=read('.github/actions/android-build-setup/action.yml');
  assert.match(setup,/prepare_cortex_online\.sh/);
  assert.equal(compile.match(/uses: \.\/\.github\/actions\/android-build-setup/g).length,2);
  // main requires android-compile, so it has to wait for every part and accept no failed or missing one.
  const gate=compile.slice(compile.indexOf('\n  android-compile:'));
  assert.match(gate,/needs: \[scope, android-debug, android-release, android-device\]/);
  assert.match(gate,/\[\[ "\$DEBUG" == success && "\$RELEASE" == success \]\]/);
  assert.match(gate,/"\$DEVICE" == success \|\| \( "\$EMULATOR" == false && "\$DEVICE" == skipped \)/);
  assert.match(compile,/:app:assembleRelease/);
  // The same tasks, so that a pull request finds one the release build could not run.
  const tasks=text=>text.match(/:app:assembleRelease( :\S+)+/)[0];
  assert.equal(tasks(compile),tasks(jobs.cortex));
  assert.match(compile,/sign_release_apk\.py check/);
  assert.match(compile,/test_sign_release_apk\.py/);
  assert.match(compile,/check_e5_tokenizer_alignment\.py/);
  // GitHub counts a skipped required check as passed: only an explicit prose-only decision may skip.
  assert.match(compile,/if: \$\{\{ !cancelled\(\) && [^\n]*needs\.scope\.outputs\.build != 'false' \}\}/);
  assert.doesNotMatch(source,/secrets\./);
});

test('GNU tar package configure runs without root in the disposable builder',()=>{
  assert.match(build,/install fakeroot/);
  assert.match(build,/chroot --userspec=1000:1000 --groups=1000/);
  assert.match(build,/test "\$\(id -u\)" = 1000/);
  assert.doesNotMatch(build,/FORCE_UNSAFE_CONFIGURE=1/);
});


test('isolated tar builder restores POSIX temporary directory and probes unprivileged FIFO access',()=>{
  const isolated=build.slice(build.indexOf('root="$work/tar-builder"'),build.indexOf('root="$runtime_root"'));
  assert.match(isolated,/sudo chown 0:0 "\$root\/tmp"/);
  assert.match(isolated,/sudo chmod 1777 "\$root\/tmp"/);
  assert.match(isolated,/test -w \/tmp/);
  assert.match(isolated,/mktemp -d \/tmp\/aksara-tar-probe\.XXXXXX/);
  assert.match(isolated,/mkfifo "\$probe\/jobserver"/);
  assert.match(isolated,/dpkg-buildpackage -b -us -uc -j2/);
  assert.doesNotMatch(isolated,/DEB_BUILD_OPTIONS=.*nocheck/);
});


test("Vim is provisioned in both sealed and explicit full-capability paths and checked by workstation smoke",()=>{
  assert.match(build,/packages=\([^\n]*\bvim\b/);
  assert.match(smoke,/packages=\([^\n]*\bvim\b/);
  assert.match(smoke,/command -v vim/);
  assert.match(smoke,/dpkg-query -W -f=.+ vim/);
  assert.match(smoke,/\/usr\/bin\/vim\.basic --version/);
  assert.match(smoke,/TOOL FAIL full Vim package missing or not executable/);
  assert.match(smoke,/\[MISSING\] Vim \(existing workspace/);
});
