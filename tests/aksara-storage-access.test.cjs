'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const read=p=>fs.readFileSync(path.join(__dirname,'../android-native/app/src',p),'utf8');
const activity=read('main/java/my/aksara/nativeapp/MainActivity.kt');

test('the storage prompt is one title, one sentence, Cancel and Allow',()=>{
  const prompt=activity.slice(activity.indexOf('if(showStorage)'),activity.indexOf('LaunchedEffect(Unit)'));
  assert.deepEqual([...prompt.matchAll(/uiLabel\("([^"]+)"/g)].map(x=>x[1]),
    ['Storage Access','Allow Aksara to access your files.','Cancel','Allow']);
  assert.equal((prompt.match(/AksaraText\(/g)||[]).length,2);
});
test('Android still owns the grant: special access opens Settings, denial never blocks Main Chat',()=>{
  assert.match(activity,/ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION/);
  assert.match(activity,/recoverCatching \{ startActivity\(Intent\(android\.provider\.Settings\.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION\)\)/);
  assert.match(activity,/AksaraButton\(uiLabel\("Cancel","Batal"\),\{closeStoragePrompt\(false\)\}/);
  assert.match(activity,/AksaraButton\(uiLabel\("Allow","Benarkan"\),\{closeStoragePrompt\(true\)\}/);
  assert.match(activity,/\} else schedulePermissionStep\(\)/);
  const cortex=read('cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt');
  assert.match(cortex,/if\(storage!=null && !granted\) CortexModalAction\(uiLabel\("Allow Access","Benarkan Akses"\)/);
  assert.match(read('cortex/AndroidManifest.xml'),/MANAGE_EXTERNAL_STORAGE/);
  assert.doesNotMatch(read('main/AndroidManifest.xml'),/MANAGE_EXTERNAL_STORAGE/);
});
