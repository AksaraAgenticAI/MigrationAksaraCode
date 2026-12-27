"use strict";
// Finds protected values, never topics: naming a password, a bank or a medicine is ordinary conversation.
// Same grammar as NativeSensitiveInput.kt; both sides run the cases in tests/privacy-cases.json.
const SECRET=String.raw`(?:password|passcode|kata laluan|kata sandi|kata kunci rahsia|api[ _-]?key|access[ _-]?(?:key|token)|private[ _-]?key|client[ _-]?secret|secret(?:[ _-]?key)?|token(?: rahsia)?|credential|authorization|otp|pin number|seed phrase|recovery code|frasa pemulihan)`;
const grammar=pattern=>new RegExp(pattern,"i");
const VALUES=[
 // Keys and tokens recognisable by their own shape.
 grammar(String.raw`\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-(?:proj-)?[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{30,}|AKIA[A-Z0-9]{16}|xox[abprs]-[A-Za-z0-9-]{10,}|eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}|bearer\s+(?=[A-Za-z0-9_.-]*\d)[A-Za-z0-9_.-]{8,})|-----BEGIN [A-Z ]{0,20}PRIVATE KEY-----`),
 // "password: value". Code that only names the field (a type, a call, a placeholder) holds no value, and neither
 // does a heading such as "password: reset workflow".
 grammar("\\b"+SECRET+"(?:\\s+(?:llm|model|api|oauth|http|wifi|aku|saya|kami|my))*[\"\\']?\\s*[:=]\\s*(?![\"']{2}|[\"']?\\s*(?:[,;)}\\]]|$)|(?:string|str|char|text|bool|boolean|any|null|none|nil|undefined|true|false)\\b|(?:reset|resets|rotation|rotate|rotating|policy|policies|management|manager|strategy|strategies|workflow|storage|security|hashing|strength|validation|expiry|requirements?|best|how|what|why|when|where|who|guide|cara|macam|bagaimana|kenapa|apa)(?=[?.!,]*(?:\\s|$))|[A-Za-z_$.]+[(\\[]|process\\.env|os\\.environ|buildconfig\\.|[<{$])[\"\\']?[^\\s\"\\']+"),
 // "my password is value", "kata laluan aku ialah value".
 grammar("(?:\\b(?:my|our)\\s+(?:\\w+\\s+)?"+SECRET+"\\s+is|\\b"+SECRET+"(?:\\s+\\w+)?\\s+(?:aku|saya|kami)\\s+(?:is|ialah|adalah))\\s+(?!(?:not|no|wrong|incorrect|invalid|expired|required|too|being|never|always|still|the|an?|yang|tak|tidak|bukan|salah|lupa)\\b)\\S+"),
 // "password value1".
 grammar("\\b(?!token\\b)"+SECRET+"(?:\\s+(?:aku|saya|kami|wifi|baru|is|ialah|adalah|api|llm|model))*\\s+(?=[^\\s?]*\\d)[^\\s?]{4,}"),
 // Identity, account and card fields with their number.
 grammar(String.raw`\b(?:nric|ssn|social security|passport|pasport|kad pengenalan|nombor akaun|account[ _]number|credit card(?:[ _]number)?|debit card|kad kredit|nombor kad|iban|swift code|routing[ _]number)(?:\s+(?:aku|saya|kami|my))?["\']?\s*(?:[:=]|\b(?:ialah|adalah|is)\b)?\s*["\']?(?=[A-Za-z]{0,4}[\d -]*\d{4})[A-Za-z0-9][A-Za-z0-9 -]{4,}`),
 // National identity numbers, addresses that carry a login, signed links.
 grammar(String.raw`\b\d{6}-\d{2}-\d{4}\b|\b\d{4}([ -])\d{4}\1\d{4}\1\d{4}\b|https?://[^\s/]+:[^\s/]+@|[?&](?:access_token|api_key|token|password|secret|signature|code)=[^&#\s]+`)
];
const CARD=/(?<!\d)(?:\d[ -]?){12,18}\d(?!\d)/g;
const CONTACT=grammar(String.raw`[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:nombor telefon|phone[ _]number|alamat rumah|home[ _]address|tarikh lahir|date[ _]of[ _]birth|birth[ _]date)(?:\s+(?:aku|saya|kami|my))?["\']?\s*(?:[:=]|\s(?:ialah|adalah|is)\b)\s*\S+`);
// Payment cards carry a check digit; order numbers and timestamps almost never pass it.
function card(value){
 const digits=value.replace(/\D/g,"");
 return digits.length>=13&&digits.length<=19&&[...digits].reverse().reduce((sum,c,i)=>{const d=Number(c)*(i%2?2:1);return sum+(d>9?d-9:d);},0)%10===0;
}
/** A key, password, identity, account or card number is in the text. */
const PROTECTED={test:text=>{const t=String(text??"");return VALUES.some(p=>p.test(t))||(t.match(CARD)||[]).some(card);}};
/** Protected, or a way to reach or identify a person: stays out of public searches and shared caches. */
const PRIVATE={test:text=>PROTECTED.test(text)||CONTACT.test(String(text??""))};
const MARK="[removed]";
const anywhere=(pattern,tail="")=>new RegExp(pattern.source+tail,"gi");
const KEY_BLOCK=/-----BEGIN [A-Z ]{0,20}PRIVATE KEY-----[\s\S]*?(?:-----END [A-Z ]{0,20}PRIVATE KEY-----|$)/gi;
const SHAPED=[anywhere(VALUES[0]),anywhere(VALUES[5])];
// A labelled value can be several words, so the rest of its line goes with it.
const LABELLED=VALUES.slice(1,5).map(p=>anywhere(p,"[^\\n]*"));
/** The same text without its protected values, for providers that share a conversation. */
function redact(text){
 if(!PROTECTED.test(text))return text;
 let t=String(text).replace(KEY_BLOCK,MARK);
 for(const p of SHAPED)t=t.replace(p,MARK);
 t=t.replace(CARD,v=>card(v)?MARK:v);
 for(const p of LABELLED)t=t.replace(p,MARK);
 return PROTECTED.test(t)?MARK:t;
}
module.exports={PROTECTED,PRIVATE,redact};
