"use strict";
const {fields}=require("./adaptive.cjs");
const ledger=[
  ["EL-001","missing-status","6fa30797","unknown","Add classification column","35 unique classified rows","Validate transformation postconditions"],
  ["EL-002","stale-route","c14db4ae","pre-normalization assertion","Assert normalized connector request","Reject raw or unguarded dispatch","Trace shared route before changing assertions"],
  ["EL-003","timeout","c14db4ae","unknown","Separate 60s process ceiling from correctness","Preserve assertions and flag repeated slowdown","Review comparable durations before changing limits"],
  ["EL-004","callback-read","cd510179","callback reads composition local","Capture action during composition","Reject callback read and require Android compile","Separate source from compile"],
  ["EL-005","request-preservation","6fa30797","unknown","Normalize semantic request only","Preserve provider context, transcript and permission","Test owner dispatch and denial"]
].map(([id,failure,evidence,cause,correction,regression,proposal])=>({id,failure,evidence,cause,correction,regression,proposal}));
function consolidate(records){
  const unique=new Map();
  for(const r of records){
    fields(r,Object.keys(ledger[0]));
    // Only curated, public entries can enter the decision ledger.
    const known=ledger.find(x=>x.id===r.id);
    if(!known||Object.keys(known).some(k=>r[k]!==known[k]))throw Error("unknown lesson; human review required");
    unique.set(r.failure,r);
  }
  return [...unique.values()];
}
function classified(rows){
  const statuses=new Set(["Implemented and verified","Implemented but partially verified","Confirmed implementation gap","Environment-blocked","Explicitly owner-deferred","Not applicable"]);
  return rows.length===35&&new Set(rows.map(r=>r[1])).size===35&&
    rows.every((r,i)=>r.length===5&&r.every(Boolean)&&Number(r[0])===i+1&&statuses.has(r[2]));
}
function timing(samples,reference){
  if(!samples.length||!Number.isFinite(reference)||reference<=0||samples.some(s=>!s.environment||
     s.environment!==samples[0].environment||!Number.isFinite(s.ms)||s.ms<=0))throw Error("incomparable duration");
  return {passed:samples.every(s=>s.assertions===true&&s.ms<=60000),
    review:samples.length>=2&&samples.slice(-2).every(s=>s.ms>reference),ceilingMs:60000};
}
function fixtures(read){
  const chat="android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/";
  const vm=read(chat+"ChatViewModel.kt"),screen=read(chat+"AksaraScreen.kt");
  const rows=read("docs/android-rebuild/UNIFIED-INTELLIGENCE-SYSTEM-MASTER.md").split("\n")
    .filter(x=>/^\|\s*\d+\s*\|/.test(x)).map(x=>x.split("|").slice(1,-1).map(v=>v.trim()));
  // Connector requests: the provider's typed proposal selects only a registered connector, privacy admission uses the
  // owner's words, and the dispatcher passes that exact connector (no wording/keyword route exists any more).
  const guarded=s=>s.includes("val semanticChat=!offline&&!planSelected&&!localOnly&&!nativeDeterministic&&!publicOnly&&")&&s.includes("val semanticConnector=semanticChat&&\n                    McpChatTools.requestAdmission(routeQuestion)==McpChatTools.RequestAdmission.PROCEED")&&
    s.includes("if(connectorCatalogue.none{it.first==connector})")&&
    /McpChatTools\.run\(app,api,routeQuestion,[\s\S]*?targetIds=listOf\(connector\)\)/.test(s)&&s.includes("!NativeSemanticRetrieval.isPrivate(routeQuestion))ambientContext");
  const captured=s=>/LocalWorkspaceIslandOpen provides \{islandOpen=true\}/.test(s)&&
    !/LocalWorkspaceIslandOpen provides \{[^}]*LocalWorkspaceIslandOpen\.current/.test(s);
  const dispatch=s=>
    s.includes("NativeExecutionIntent.matches(routeQuestion)")&&s.includes("val routeQuestion = question")&&s.includes('"user", (displayQuestion?.takeIf{it.isNotBlank()}?:question)+note')&&
    ["AutonomousCore.isRequest","LocalChatRoute.requested"].every(owner=>s.includes(owner+"(routeQuestion)"))&&s.includes("McpChatTools.run(app,api,routeQuestion,")&&
    s.includes("memoryQuestion=if(localOnly)LocalChatRoute.question(routeQuestion) else routeQuestion")&&
    s.includes("publicQuestion, publicOnly, isolatedContext, acceptedAmbient, inferenceHistory")&&guarded(s);
  const slow={environment:"synthetic",ms:31000,assertions:true};
  return {
    "EL-001":classified(rows)&&!classified(rows.map(([n,d,,a,b])=>[n,d,a,b]))&&
      !classified(rows.slice(1))&&!classified(rows.map(r=>[...r.slice(0,2),"",...r.slice(3)])),
    "EL-002":guarded(vm)&&!guarded(vm.replaceAll("requestAdmission(routeQuestion)","requestAdmission(question)"))&&
      !guarded(vm.replaceAll("if(connectorCatalogue.none{it.first==connector})","if(false)"))&&!guarded(vm.replaceAll("targetIds=listOf(connector)","targetIds=connectorCatalogue.map{it.first}")),
    "EL-003":/test-cortex-bootstrap.py.*timeout:60000/.test(read("tests/cortex-workstation.test.cjs"))&&
      timing([slow,slow],29400).review&&timing([slow],29400).passed&&!timing([{...slow,assertions:false}],29400).passed,
    "EL-004":captured(screen)&&!captured(screen.replaceAll("LocalWorkspaceIslandOpen provides {islandOpen=true}","LocalWorkspaceIslandOpen provides {LocalWorkspaceIslandOpen.current?.invoke()}")),
    "EL-005":dispatch(vm)&&!dispatch(vm.replaceAll("val routeQuestion = question","question"))&&
      !dispatch(vm.replaceAll("(displayQuestion?.takeIf{it.isNotBlank()}?:question)+note","routeQuestion+note"))&&!dispatch(vm.replaceAll("!publicOnly","true"))
  };
}
module.exports={ledger,consolidate,fixtures,timing,classified};
