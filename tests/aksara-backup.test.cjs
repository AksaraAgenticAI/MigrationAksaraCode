"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const base=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/"),read=file=>fs.readFileSync(base+file,"utf8");

test("a backup is sealed with the passphrase alone and never holds credentials",()=>{
 const cipher=read("feature/backup/BackupCipher.kt"),content=read("feature/backup/BackupContent.kt"),owner=read("feature/chat/ChatBackupCoordinator.kt");
 assert.match(cipher,/PBKDF2WithHmacSHA256/);assert.match(cipher,/ROUNDS=600_000/);assert.match(cipher,/AES\/GCM\/NoPadding/);
 // A key kept in this phone's Keystore could not be used on the next phone.
 assert.doesNotMatch(cipher,/AndroidKeyStore/);
 assert.doesNotMatch(content+owner,/ProviderVault|McpIntegration|ConnectorSharingPolicy|AdaptiveContextSharing|SpeechFallbackConsent/);
 assert.doesNotMatch(cipher+content+owner,/OkHttp|HttpURLConnection|Log\.[dewiv]\(/);
});

test("restore proves the whole file before the first change, under the chat's own locks",()=>{
 const owner=read("feature/chat/ChatBackupCoordinator.kt");
 const restore=owner.slice(owner.indexOf("override suspend fun restore("),owner.indexOf("private suspend fun commit("));
 const checked=restore.indexOf("BackupArchive.readChecked(");
 assert.ok(checked>=0&&checked<restore.indexOf("journal.prepare("));
 assert.match(restore,/archiveMutex\.withLock\{contextMutex\.withLock\{pendingMutex\.withLock\{sessionMarks\.withRestore/);
 assert.match(restore,/WritingDrafts\.withRestore\(app\)[\s\S]*VoiceNoteStore\.withRestore/);
 assert.ok(restore.indexOf("journal.prepare(")<restore.indexOf("val committed=commit("));
 assert.ok(restore.indexOf("journal.finish()")<restore.indexOf("committed.publish()"));
 assert.match(restore,/committed\.publish\(\)[\s\S]*derivedContext\.scheduleClear\(\)/);
 assert.match(restore,/journal\.rollback[\s\S]*BackupSettings\.undo[\s\S]*store\.loadSnapshot\(\)/);
 assert.match(restore,/RestoreRecovery\.failed/);
 assert.match(owner,/val saved=content\.memory\.takeIf\{BackupPart\.MEMORY in content\.parts\}/);
 assert.match(restore,/setArchiveMutation\(false\)/);
 const screen=read("feature/backup/BackupDialog.kt");
 assert.match(screen,/ChatRuntimeOwner\.model\(/);assert.doesNotMatch(screen,/viewModel</);
 assert.match(screen,/AksaraNativeGlassDialog\(/);assert.match(screen,/PasswordVisualTransformation\(\)/);assert.match(screen,/ProtectSensitiveCapture\(/);
 assert.doesNotMatch(screen,/rememberSaveable\{mutableStateOf\(""\)\}/);
});

test("an interrupted restore recovers before consumers load or display canonical stores",()=>{
 const owner=read("feature/chat/ChatViewModel.kt");
 assert.ok(owner.indexOf("RestoreRecovery.awaitReady(app)")<owner.indexOf("store.loadSnapshot()"));
 const activity=read("MainActivity.kt");
 assert.ok(activity.indexOf("RestoreRecoveryScreen(recovery)")<activity.indexOf("AksaraApp(vm=model"));
 const journal=read("feature/backup/RestoreJournal.kt");
 assert.match(journal,/cipher\.seal\(manifest,aad\)/);
 assert.match(journal,/out\.fd\.sync\(\)/);
 assert.match(journal,/StandardCopyOption\.ATOMIC_MOVE/);
 assert.ok(journal.indexOf('point("verified")')<journal.indexOf("remove(to)"));
 assert.doesNotMatch(journal,/Log\.[dewiv]\(|OkHttp|HttpURLConnection/);
 const recovery=read("feature/backup/RestoreRecovery.kt");
 assert.match(recovery,/AndroidKeyStore/);
 assert.match(recovery,/existing==null&&hasPending\(context\)/);
 assert.match(recovery,/mutable\.first\{it==State\.READY\}/);
});
