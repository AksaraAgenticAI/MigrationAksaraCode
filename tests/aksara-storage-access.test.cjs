'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const read=p=>fs.readFileSync(path.join(__dirname,'../android-native/app/src',p),'utf8');
const activity=read('main/java/my/aksara/nativeapp/MainActivity.kt');
const cortex=read('cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt');

test('launch never asks for file access or any runtime permission',()=>{
  assert.doesNotMatch(activity,/Storage Access|MANAGE_[A-Z_]*ALL_FILES|requestPermissions|RequestMultiplePermissions|LaunchedEffect\(Unit\)\{[^}]*request/);
  assert.match(activity,/AksaraPermissionHost\(this\)/);
});
test('Cortex Storage asks for all files itself, and Android Settings still owns the grant',()=>{
  assert.match(cortex,/if\(storage!=null && !granted\) CortexModalAction\(uiLabel\("Allow Access","Benarkan Akses"\)/);
  assert.match(cortex,/ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION/);
  assert.match(read('main/AndroidManifest.xml'),/MANAGE_EXTERNAL_STORAGE/);
});
