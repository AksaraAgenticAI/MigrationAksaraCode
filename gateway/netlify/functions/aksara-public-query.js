"use strict";
// Validate actual disclosure material, not subject words. These checks are
// defense in depth; the semantic provider still owns public query resolution.
const credential=/\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-(?:proj-)?[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{30,}|eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}|bearer\s+[A-Za-z0-9_.-]{8,})\b/i;
const explicitField=/\b(?:password|kata laluan|api key|access key|private key|secret|token|authorization|otp|seed phrase|recovery code|passport|nric|account number|nombor akaun|nombor telefon|home address|alamat rumah)(?:\s+(?:aku|saya|my))?\s*(?:[:=]|\s+(?:is|ialah|adalah)\b)\s*\S+/i;
const personalSecret=/\b(?:(?:my|aku punya|saya punya)\s+(?:password|api key|private key|secret|otp|seed phrase|recovery code|account number|home address)|(?:kata laluan|api key|private key|token rahsia|otp|nombor akaun|alamat rumah)\s+(?:aku|saya))\b/i;
const privateValue=/[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b\d{6}-\d{2}-\d{4}\b|\b(?:\d[ -]?){13,19}\b|https?:\/\/[^\s/]+:[^\s/]+@|[?&](?:access_token|api_key|token|password|secret|signature|code)=[^&#\s]+/i;
function hasPrivateMaterial(value){
 const q=String(value??"");
 return credential.test(q)||explicitField.test(q)||personalSecret.test(q)||privateValue.test(q);
}
function safeResearchQuery(value){
 // Google public-query transport permits 800 characters; no clipping or
 // guessing a topic from an arbitrary substring. URL access is a separate tool.
 return typeof value==="string"&&value.trim().length>0&&value.length<=800&&!value.includes("://")&&!/[\u0000-\u001f\u007f]/.test(value)&&!hasPrivateMaterial(value);
}
module.exports={hasPrivateMaterial,safeResearchQuery};
