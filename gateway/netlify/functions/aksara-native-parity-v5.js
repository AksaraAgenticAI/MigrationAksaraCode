"use strict";
// Native request guidance and reply checks. No Web brain imports or persistent personal state.
function guidance(r){
 if(r.purpose!=="chat")return "";
 const history=Array.isArray(r.history)?r.history:[];
 const corrections=history.filter(m=>m.role==="user"&&/\b(jangan|kekalkan|pembetulan|revert|batalkan|maksud aku|aku pilih|sebenarnya)\b/i.test(m.content)).length;
 return ["Jawab mengikut keperluan, bukan panjang soalan.",corrections?"Utamakan keputusan terbaru pengguna dalam sejarah tersedia; jangan mereka konteks.":"",r.effort==="high"?"Semak hujah apabila relevan; tidak wajib membantah.":""].filter(Boolean).join("\n");
}
function audit(reply,r){
 const s=String(reply||"").trim(),issues=[];
 if(!s)issues.push("empty");
 if(r.format==="json"){try{JSON.parse(s);}catch(_){issues.push("invalid_json");}}
 if(/^(?:sure[!,.\s]|of course[!,.\s])/i.test(s)&&!/\b(english|bahasa inggeris|translate|terjemah)\b/i.test(r.q||""))issues.push("possible_language_drift");
 return {issues,scope:"heuristic_format_and_completeness_not_accuracy"};
}
function recovery(status,code){
 if(code==="STREAM_INTERRUPTED")return "partial_preserved_manual_retry";
 if(status===429||status===402)return "respect_quota_retry_after";
 if(status===401||status===403)return "check_server_credentials";
 if(status===400||status===404)return "check_request_or_model";
 return "manual_retry_after_request_ends";
}
module.exports={guidance,audit,recovery};
