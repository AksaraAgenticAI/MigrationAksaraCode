"use strict";
// Runs in the Netlify build, before functions are packed. A production build without working authentication fails here, so Netlify
// keeps serving the deploy before it. Names variables and what is wrong with them, never a value.
const fs=require("node:fs"),path=require("node:path");
const {problem}=require("../netlify/functions/lib/aksara-deploy-context");
function problems(env){
 const found=[],check=(name,required)=>{const value=String(env[name]||""),wrong=(required||value)&&problem(value);if(wrong)found.push(name+" is "+wrong);};
 check("AKSARA_AUTH_SECRET",true);check("AKSARA_AUTH_SECRET_PREVIOUS",false);check("AKSARA_AUTH_OPERATOR_SECRET",false);
 if(!["","off","observe","enforce"].includes(String(env.AKSARA_AUTH_MODE||"").trim().toLowerCase()))found.push("AKSARA_AUTH_MODE is none of off, observe, enforce");
 if(!["","allow","deny"].includes(String(env.AKSARA_AUTH_LEGACY||"").trim().toLowerCase()))found.push("AKSARA_AUTH_LEGACY is neither allow nor deny");
 const values=["AKSARA_AUTH_SECRET","AKSARA_AUTH_SECRET_PREVIOUS","AKSARA_AUTH_OPERATOR_SECRET"].map(name=>env[name]).filter(Boolean);
 if(new Set(values).size<values.length)found.push("two of the AKSARA_AUTH secrets are the same");
 return found;
}
function run(env,{file=path.join(__dirname,"../netlify/functions/lib/aksara-build.js"),log=console}={}){
 const context=/^[a-z-]{1,40}$/.test(env.CONTEXT||"")?env.CONTEXT:"production";
 if(context==="production"){
  const found=problems(env);
  if(found.length){
   log.error("[aksara-auth] This production build stops here. The deploy before it stays online.");
   for(const line of found)log.error("[aksara-auth] "+line+".");
   log.error("[aksara-auth] Set them in Netlify for the Production context (scopes Builds and Functions), then deploy again: docs/AKSARA_SENTINEL.md");
   return 1;
  }
  if(String(env.AKSARA_AUTH_MODE||"observe").trim().toLowerCase()!=="enforce")
   log.log("[aksara-auth] Verify enrollment and device-admin status before moving production to enforce. Mandatory cutoff 2027-05-01 MYT.");
  else if(String(env.AKSARA_AUTH_LEGACY||"").trim().toLowerCase()!=="deny")
   log.log("[aksara-auth] Verify legacy usage before retiring earlier tokens. Mandatory cutoff 2027-05-01 MYT.");
 }
 fs.writeFileSync(file,'"use strict";\n// Written by scripts/production-gate.cjs for this build.\nmodule.exports={context:'+JSON.stringify(context)+'};\n');
 log.log("[aksara-auth] build context: "+context);
 return 0;
}
if(require.main===module)process.exitCode=run(process.env);
module.exports={run,problems};
