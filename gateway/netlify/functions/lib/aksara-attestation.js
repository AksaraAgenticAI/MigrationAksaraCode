"use strict";
/*
 * Offline check of Android Key Attestation: was this key made inside the secure hardware of a phone that started verified
 * software, for the released Aksara? The answer is a level of trust and never a condition: a phone without attestation, with
 * other system software or a test build is "none" and works like any other.
 * Format: https://source.android.com/docs/security/features/keystore/attestation
 * Roots: https://android.googleapis.com/attestation/root (read 2027-01-02), pinned by the SHA-256 of their public key.
 * Not done here: Google's online list of withdrawn attestation keys. Nothing of the certificates is stored.
 */
const {X509Certificate,createHash}=require("node:crypto");
const PACKAGE="io.renaissance",SIGNER="26c98b75bf48ca6509c5c9fc7fe05aa49de6d414e09f37699ce71de8958a1c82";
const FACTORY_ROOT="feb2ea7551ee316ed4bb443c8293b884dbfdea40b603ee3e4f4a897e4580fbae";
const ROOTS=Object.freeze([FACTORY_ROOT,"3ee44512a1af2beb39c889490c60ea3f82e43f5d5a5532f5ab9419f676cd07ec","448683040b314116a2de8d318812da1d14ee2102a661859d8a8750ab1e4234c1"]);
const DESCRIPTION=Buffer.from("2b06010401d679020111","hex");
const MAX_CERTIFICATES=8,MAX_BYTES=12000;
const bad=()=>{throw Error("Malformed attestation");};
/** One DER element at [at]: its class and number as [tag] ("u16", "c704"), its content and where the next one starts. */
function element(data,at){
 const start=at;
 if(at>=data.length)bad();
 const first=data[at++];let number=first&31;
 if(number===31){number=0;let more=true;while(more){if(at>=data.length||number>0xffffff)bad();const b=data[at++];number=number*128+(b&127);more=(b&128)!==0;}}
 let length=data[at++];
 if(length===undefined||length===128)bad();
 if(length>128){let n=length&127;if(n>3)bad();length=0;while(n--){if(at>=data.length)bad();length=length*256+data[at++];}}
 if(at+length>data.length)bad();
 return {tag:"uacp"[first>>6]+number,body:data.subarray(at,at+length),raw:data.subarray(start,at+length),next:at+length};
}
function children(data){const rows=[];for(let at=0;at<data.length;){const row=element(data,at);rows.push(row);at=row.next;}return rows;}
const integer=row=>{if(!row||!["u2","u10"].includes(row.tag)||!row.body.length||row.body.length>6)bad();return row.body.readUIntBE(0,row.body.length);};
function description(certificate){
 const fields=children(element(children(element(certificate.raw,0).body)[0].raw,0).body),extensions=fields.find(row=>row.tag==="c3");
 if(!extensions)return null;
 for(const row of children(element(extensions.body,0).body)){
  const parts=children(row.body);
  if(parts[0]?.tag==="u6"&&parts[0].body.equals(DESCRIPTION))return element(parts.at(-1).body,0).body;
 }
 return null;
}
const field=(rows,number)=>{const row=rows.find(r=>r.tag==="c"+number);return row&&element(row.body,0);};
/** Proves the signatures up to a pinned root. Only the first certificate may describe a key: an attested key that signs
 * another certificate itself would otherwise pass its own claims off as the hardware's. */
function trustedChain(chain,now,roots){
 const root=createHash("sha256").update(chain.at(-1).publicKey.export({type:"spki",format:"der"})).digest("hex");
 if(!roots.includes(root))return false;
 const remote=chain.some(c=>/CN=Droid CA/.test(c.subject));
 for(let i=0;i<chain.length;i++){
  const issuer=chain[i+1];
  if(i&&description(chain[i]))return false;
  // The signature alone decides. Some phones write a key certificate whose other fields a strict comparison of names refuses.
  if(issuer&&!chain[i].verify(issuer.publicKey))return false;
  // Google keeps certificates that were put in at the factory valid after their date; the remotely issued ones are short-lived on purpose.
  if(i&&(issuer||root!==FACTORY_ROOT)&&(remote||root!==FACTORY_ROOT)&&(Date.parse(chain[i].validFrom)>now+86400000||Date.parse(chain[i].validTo)<now))return false;
 }
 return true;
}
/** "strongbox", "tee" or "none". [certificates] are base64 DER, the key's own first; [spki] is the key that must be attested. */
function level(certificates,{spki,challenge,now=Date.now(),roots=ROOTS,packageName=PACKAGE,signer=SIGNER}){
 try{
  if(!Array.isArray(certificates)||certificates.length<2||certificates.length>MAX_CERTIFICATES||certificates.some(c=>typeof c!=="string"||c.length>MAX_BYTES))return "none";
  const chain=certificates.map(c=>new X509Certificate(Buffer.from(c,"base64")));
  if(!chain[0].publicKey.export({type:"spki",format:"der"}).equals(spki)||!trustedChain(chain,now,roots))return "none";
  const rows=children(description(chain[0])||bad()),security=Math.min(integer(rows[1]),integer(rows[3]));
  if(security<1||security>2||!rows[4].body.equals(Buffer.from(challenge)))return "none";
  const software=children(rows[6].body),hardware=children(rows[7].body),boot=children((field(hardware,704)||bad()).body);
  // Made by the hardware itself, on a locked phone whose system was verified.
  if(integer(field(hardware,702))!==0||boot[1].body[0]!==255||integer(boot[2])!==0)return "none";
  const [packages,signers]=children(element((field(software,709)||bad()).body,0).body);
  if(!children(packages.body).some(row=>children(row.body)[0].body.toString()===packageName)||
     !children(signers.body).some(row=>row.body.toString("hex")===signer))return "none";
  return security===2?"strongbox":"tee";
 }catch(_){return "none";}
}
module.exports={level,PACKAGE,SIGNER,ROOTS};
