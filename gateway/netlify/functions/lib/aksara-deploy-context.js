"use strict";
const Build=require("./aksara-build");
const OPEN=Object.freeze(["deploy-preview","branch-deploy","dev","test"]);
/** Whether phones must be able to prove themselves here. Only a build for a preview, or a local run that says so, is anything else:
 * AKSARA_GATEWAY_CONTEXT is not read in code that Netlify built. */
const production=()=>!OPEN.includes(Build.context??process.env.AKSARA_GATEWAY_CONTEXT);
/** A secret that can carry the signatures: long, in one piece and not one repeated pattern. Says why not, never what it is. */
function problem(secret){
 if(!secret)return "missing";
 if(secret.length<32)return "shorter than 32 characters";
 if(secret.length>512||!/^[\x21-\x7e]+$/.test(secret))return "malformed";
 return new Set(secret).size<10?"too simple":null;
}
module.exports={production,problem};
