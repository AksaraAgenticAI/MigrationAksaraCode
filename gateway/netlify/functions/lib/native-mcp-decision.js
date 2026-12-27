"use strict";
// The wire shape of a connector decision: the declared tool, how each provider returns it, and what it may carry.
const {PRIVATE}=require("./native-privacy");
const {fail}=require("./native-request");

/** Protected connector inference uses existing transports and ingress policy,
 * but cannot invoke normal chat orchestration, web tools, cross-review or fallback.
 * Approval is enforced on-device; the wire flag is not an authentication credential. */
const MCP_DECISION_NAME="aksara_mcp_decision";
const pinnedMcpDecisionTool=()=>({functionDeclarations:[{name:MCP_DECISION_NAME,description:"Choose one listed tool or answer from verified observations. For call use its index, JSON object arguments and empty answer. For answer use index -1, arguments_json {} and nonempty answer. Does not execute tools.",parametersJsonSchema:{type:"object",properties:{decision:{type:"string",enum:["call","answer"]},index:{type:"integer"},arguments_json:{type:"string"},answer:{type:"string"}},required:["decision","index","arguments_json","answer"],additionalProperties:false}}]});
function parsePinnedMcpDecision(candidate){
 const calls=(candidate?.content?.parts||[]).filter(p=>p.functionCall);
 const fc=calls[0]?.functionCall,a=fc?.args;
 if(candidate?.finishReason!=="STOP"||calls.length!==1||fc?.name!==MCP_DECISION_NAME||!a||typeof a!=="object"||Array.isArray(a)||Object.keys(a).sort().join(",")!=="answer,arguments_json,decision,index"||!Number.isSafeInteger(a.index)||typeof a.arguments_json!=="string"||a.arguments_json.length>12000||typeof a.answer!=="string")throw fail(502,"Invalid protected MCP function decision.");
 let args;try{args=JSON.parse(a.arguments_json);}catch(_){throw fail(502,"Invalid protected MCP function arguments.");}
 if(!args||typeof args!=="object"||Array.isArray(args))throw fail(502,"Invalid protected MCP function arguments.");
 if(a.decision==="call"&&a.index>=0&&a.index<=2147483647&&a.answer==="")return {index:a.index,arguments:args};
 if(a.decision==="answer"&&a.index===-1&&Object.keys(args).length===0&&a.answer.trim())return {answer:a.answer};
 throw fail(502,"Invalid protected MCP function decision.");
}
function pinnedMcpSensitive(text){
 const normalized=text.replace(/\\+(?=["/])/g,"");
 const typed=normalized.replace(/"avatar_url"\s*:\s*"https:(?:\\?\/){2}avatars\.githubusercontent\.com(?:\\?\/)u(?:\\?\/)[0-9]{1,20}(?:\?v=[0-9]{1,3})?"(?=\s*[,}\]])/gi,"[public avatar metadata]")
   .replace(/"(?:created_at|updated_at|published_at|closed_at|merged_at|started_at|completed_at)"\s*:\s*"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,9})?(?:Z|[+-][0-9]{2}:[0-9]{2})"(?=\s*[,}\]])/gi,"[technical timestamp]");
  const metadata=typed.replace(/"(?:sha|head_sha|base_sha|merge_commit_sha|commit_sha|tree_sha|blob_sha)"\s*:\s*"[0-9a-f]{40}"(?=\s*[,}\]])/gi,"[technical commit hash]").replace(/"(?:id|run_id|workflow_id|job_id|repository_id|pull_number|issue_number|total_count|databaseId|runId|workflowId|jobId|repositoryId|pullNumber|issueNumber|nodeId|installation_id|installationId|originalChars)"\s*:\s*"?[0-9]{1,20}"?(?=\s*[,}\]])/gi,"[technical identifier]")
  .replace(/\b(?:pagination|page|continuation|next page|previous page)\s+token\b|\btoken\s+count\b/gi,"[pagination metadata]")
  .replace(/\b(?:build|run|job|release|tag|version|versi|commit|issue|pull request|pr|workflow)(?:[ _-]?(?:id|number|no|tag|version))?\s*[:#]?\s*v?\d{1,20}\b(?![-\d])/gi,"[technical identifier]");
 const redacted=metadata.replace(/[\w.+-]+@[\w.-]+\.[a-z]{2,}/gi,"[contact]");
 // A connector also returns records about other people, where an unlabelled long number can be an account.
 return PRIVATE.test(redacted)||/\d{6,}/.test(redacted);
}
// Only replay the last approved proposal against the latest bounded observation.
// No historical transcript, reasoning text, provider credentials or server-side session.
function mcpContinuation(provider,model,id,args,signature=""){
 if(typeof id!=="string"||!(/^[A-Za-z0-9_:.+-]{0,200}$/.test(id))||(!id&&provider!=="gemini")||
    typeof signature!=="string"||signature.length>16384||!/^[a-zA-Z0-9+/=_-]*$/.test(signature)||
    (signature&&provider!=="gemini"))throw fail(400,"Invalid function identity.");
 const decision=parsePinnedMcpDecision({finishReason:"STOP",content:{parts:[{functionCall:{name:MCP_DECISION_NAME,args}}]}});
 if(!decision.arguments||pinnedMcpSensitive(args.arguments_json))throw fail(400,"Invalid continuation.");
 return {provider,model,id,args,signature};
}
function parseCompatibleMcp(call,provider,model){
 if(call.function?.name!==MCP_DECISION_NAME||typeof call.function.arguments!=="string"||call.function.arguments.length>24000)
  throw fail(502,"Unexpected function.");
 const args=JSON.parse(call.function.arguments);
 const decision=parsePinnedMcpDecision({finishReason:"STOP",content:{parts:[{functionCall:{name:MCP_DECISION_NAME,args}}]}});
 return {reply:JSON.stringify(decision),continuation:decision.arguments?mcpContinuation(provider,model,call.id,args):null};
}
module.exports={MCP_DECISION_NAME,parsePinnedMcpDecision,mcpContinuation,pinnedMcpDecisionTool,parseCompatibleMcp,pinnedMcpSensitive};
