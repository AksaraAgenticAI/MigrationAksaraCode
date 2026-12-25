"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const base=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/"),read=file=>fs.readFileSync(base+file,"utf8");

test("a backup is sealed with the passphrase alone and never holds credentials",()=>{
 const cipher=read("feature/backup/BackupCipher.kt"),content=read("feature/backup/BackupContent.kt"),owner=read("feature/chat/ChatBackupCoordinator.kt");
 assert.match(cipher,/PBKDF2WithHmacSHA256/);assert.match(cipher,/ROUNDS=600_000/);assert.match(cipher,/AES\/GCM\/NoPadding/);
 // A key kept in this phone's Keystore could not be used on the next phone.
 assert.doesNotMatch(cipher,/AndroidKeyStore/);
 assert.doesNotMatch(content+owner,/ProviderVault|ChatGptPlanVault|ChatGptTrial|McpIntegration|ConnectorSharingPolicy|AdaptiveContextSharing|SpeechFallbackConsent/);
 assert.doesNotMatch(cipher+content+owner,/OkHttp|HttpURLConnection|Log\.[dewiv]\(/);
});

test("restore proves the whole file before the first change, under the chat's own locks",()=>{
 const owner=read("feature/chat/ChatBackupCoordinator.kt");
 const restore=owner.slice(owner.indexOf("override suspend fun restore("),owner.indexOf("private suspend fun commit("));
 assert.ok(restore.indexOf("BackupArchive.read(")<restore.indexOf("commit("));
 assert.match(restore,/archiveMutex\.withLock\{contextMutex\.withLock\{pendingMutex\.withLock\{commit\(/);
 assert.match(restore,/setArchiveMutation\(false\)/);
 const screen=read("feature/backup/BackupDialog.kt");
 assert.match(screen,/ChatRuntimeOwner\.model\(/);assert.doesNotMatch(screen,/viewModel</);
 assert.match(screen,/AksaraNativeGlassDialog\(/);assert.match(screen,/PasswordVisualTransformation\(\)/);assert.match(screen,/ProtectSensitiveCapture\(/);
 assert.doesNotMatch(screen,/rememberSaveable\{mutableStateOf\(""\)\}/);
});
