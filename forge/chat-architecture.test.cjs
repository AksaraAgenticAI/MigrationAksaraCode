"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const names=["ChatAutonomousRecovery","ChatAutonomousTurnRunner","ChatContextFingerprint","ChatContextMaintenance","ChatDerivedContextCoordinator","ChatInferencePayloadBuilder","ChatInferenceReducer","ChatInferenceTransport","ChatLocalEraseCoordinator","ChatMcpApprovalCoordinator","ChatProviderRefreshCoordinator","ChatSessionMutationCoordinator","ChatSessionPersistence","ChatState","ChatStreamCoordinator","ChatWorkspaceCheckpointCoordinator","ChatViewModel"];
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat");
const sources=()=>Object.fromEntries(names.map(name=>[name,fs.readFileSync(path.join(root,name+".kt"),"utf8")]));
function ownershipErrors(sources) {
  const errors=[];
  const owners={
    SessionStore:"ChatViewModel",SessionContextStore:"ChatViewModel",PendingDraftStore:"ChatViewModel",
    VectorIndexStore:"ChatDerivedContextCoordinator",SqliteKnowledgeGraphStore:"ChatDerivedContextCoordinator",
    UnifiedContextEngine:"ChatDerivedContextCoordinator"
  };
  for(const [constructor,owner] of Object.entries(owners)) {
    const pattern=new RegExp("\\b"+constructor+"\\s*\\(","g");
    const sites=Object.entries(sources).flatMap(([name,source])=>Array.from(source.matchAll(pattern),()=>name));
    if(sites.length!==1||sites[0]!==owner)errors.push(constructor+" must have one owner: "+owner);
  }
  for(const [name,source] of Object.entries(sources)) {
    let checked=source;
    if(name==="ChatDerivedContextCoordinator"){
      // Native teardown is the single exception: ViewModel cancellation must not
      // block JNI close on Main or interrupt it before the existing lease unwinds.
      // The scope is private, IO-only, and handed exclusively to retirement.
      const teardown="private val cleanupScope = CoroutineScope(SupervisorJob()+Dispatchers.IO)";
      const retirement="private val retirement=NativeEmbeddingRetirement(derivedIndexMutex,cleanupScope)";
      if(source.includes(teardown)&&source.includes(retirement)&&(source.match(/\bcleanupScope\b/g)||[]).length===2)
        checked=source.replace(teardown,"");
      else errors.push("Native teardown scope must belong exclusively to the shared retirement lease");
    }
    if(/\b(?:CoroutineScope|MainScope|SupervisorJob|Job)\s*\(|\bGlobalScope\s*\./.test(checked))
      errors.push(name+" must use the existing lifecycle scope");
  }
  const vm=sources.ChatViewModel;
  for(const lock of ["archiveMutex","contextMutex","pendingMutex"]) {
    const pattern=new RegExp("\\b"+lock+"\\s*=\\s*Mutex\\s*\\(","g");
    const sites=Object.entries(sources).flatMap(([name,source])=>Array.from(source.matchAll(pattern),()=>name));
    if(sites.length!==1||sites[0]!=="ChatViewModel")errors.push("Duplicate or missing shared lock: "+lock);
  }
  if(!/requestJob = viewModelScope\.launch\(start = CoroutineStart\.UNDISPATCHED\)/.test(vm))
    errors.push("Main request must remain lifecycle-owned");
  if(!/pending\.flush\(\)[\s\S]*?withContext\(NonCancellable\)[\s\S]*?persistArchive\(\)[\s\S]*?persistContext\(\)/.test(vm))
    errors.push("Final streamed text must be flushed before durable save");
  if(!/archiveMutex\.withLock\s*\{\s*contextMutex\.withLock\s*\{\s*pendingMutex\.withLock/.test(sources.ChatLocalEraseCoordinator))
    errors.push("Erase lock order changed");
  // Scope this invariant to session deletion, not the separate message-removal path.
  // Clearing a permanent chat rebuilds its empty local anchor in the retained snapshot.
  const deletion=sources.ChatSessionMutationCoordinator.split("suspend fun deleteSession(")[1]?.split("suspend fun deleteMessage(")[0]??"";
  const derivedClear=deletion.indexOf("derivedContext.clearDerivedContext()");
  const summarySave=deletion.indexOf("contextStore.save(cleared)");
  const archiveWrites=Array.from(deletion.matchAll(/\bstore\.save\s*\(/g));
  const archiveSave=archiveWrites[0]?.index??-1;
  if(derivedClear<0||summarySave<=derivedClear||archiveSave<=summarySave||archiveWrites.length!==1||
      !/val retained=if\(clearPermanent\)DefaultPinnedChats\.ensure\(SessionSnapshot\(plan\.archive,plan\.starts\),System\.currentTimeMillis\(\)\) else SessionSnapshot\(plan\.archive,plan\.starts\)[\s\S]*?store\.save\(retained\.messages, retained\.sessionStarts\)/.test(deletion))
    errors.push("Session deletion must clear derived context before canonical archive");
  if(!/withTimeout\(if\(hasPersonalSession\)ChatTransportBudget\.DIRECT_COLLECTION_TIMEOUT_MS else ChatTransportBudget\.gatewayCollectionTimeoutMs\(api\.origin\)\)\{\s*events\.collect[\s\S]*?\}\s*\}\s*(?:\/\/[^\n]*\n\s*)*(?:handoffEvent\?\.let\{consumeEvent\(it\)\}|var next=handoffEvent\s*\n\s*var steps=0\s*\n\s*while\(next!=null&&isCurrentRequest\(\)\))/.test(sources.ChatInferenceTransport))
    errors.push("Typed handoff must execute after transport collection releases scheduler");
  return errors;
}
test("Chat refactoring preserves single runtime and canonical persistence ownership",()=>{
  assert.deepEqual(ownershipErrors(sources()),[]);
});
test("Chat architecture guard rejects duplicate engine, detached scope and lock inversion",()=>{
  const duplicate=sources();
  duplicate.ChatInferenceTransport+="\nprivate val duplicate=UnifiedContextEngine(";
  assert.ok(ownershipErrors(duplicate).some(e=>e.includes("UnifiedContextEngine")));
  const detached=sources();
  detached.ChatInferenceTransport+="\nprivate val scope=CoroutineScope(";
  assert.ok(ownershipErrors(detached).some(e=>e.includes("existing lifecycle scope")));
  const rogue=sources();
  rogue.ChatDerivedContextCoordinator+="\ncleanupScope.launch { runInference() }";
  assert.ok(ownershipErrors(rogue).some(e=>e.includes("exclusively")));
  const movedOwner=sources();
  movedOwner.ChatDerivedContextCoordinator=movedOwner.ChatDerivedContextCoordinator.replace("NativeEmbeddingRetirement(derivedIndexMutex,cleanupScope)","NativeEmbeddingRetirement(derivedIndexMutex,scope)");
  assert.ok(ownershipErrors(movedOwner).some(e=>e.includes("exclusively")));
  const nested=sources();
  // Move typed-action execution inside the collection timeout (scheduler still held): must be rejected.
  const moved=nested.ChatInferenceTransport.replace('            events.collect { deferOrConsume(it) }\n        }\n','            events.collect { deferOrConsume(it) }\n');
  assert.notEqual(moved,nested.ChatInferenceTransport);
  nested.ChatInferenceTransport=moved;
  assert.ok(ownershipErrors(nested).some(e=>e.includes("Typed handoff")));
  const earlyDelete=sources();
  earlyDelete.ChatSessionMutationCoordinator=earlyDelete.ChatSessionMutationCoordinator.replace("derivedContext.clearDerivedContext()", "store.save(plan.archive, plan.starts)\n                derivedContext.clearDerivedContext()");
  assert.ok(ownershipErrors(earlyDelete).some(e=>e.includes("Session deletion")));
  const missingSummary=sources();
  missingSummary.ChatSessionMutationCoordinator=missingSummary.ChatSessionMutationCoordinator.replace("contextStore.save(cleared)", "/* summary save omitted */");
  assert.ok(ownershipErrors(missingSummary).some(e=>e.includes("Session deletion")));
  const wrongSnapshot=sources();
  wrongSnapshot.ChatSessionMutationCoordinator=wrongSnapshot.ChatSessionMutationCoordinator.replace("store.save(retained.messages, retained.sessionStarts)", "store.save(plan.archive, plan.starts)");
  assert.ok(ownershipErrors(wrongSnapshot).some(e=>e.includes("Session deletion")));
  const inverted=sources();
  inverted.ChatLocalEraseCoordinator=inverted.ChatLocalEraseCoordinator.replace("archiveMutex.withLock","pendingMutex.withLock");
  assert.ok(ownershipErrors(inverted).some(e=>e.includes("lock order")));
});
