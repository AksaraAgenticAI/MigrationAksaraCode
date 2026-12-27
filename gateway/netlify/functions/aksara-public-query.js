"use strict";
// Validate the material a public query would disclose, not its subject words. The semantic provider still owns
// public query resolution.
const {PRIVATE}=require("./lib/native-privacy");
const hasPrivateMaterial=value=>PRIVATE.test(value);
function safeResearchQuery(value){
 // Google public-query transport permits 800 characters; no clipping or
 // guessing a topic from an arbitrary substring. URL access is a separate tool.
 return typeof value==="string"&&value.trim().length>0&&value.length<=800&&!value.includes("://")&&!/[\u0000-\u001f\u007f]/.test(value)&&!hasPrivateMaterial(value);
}
module.exports={hasPrivateMaterial,safeResearchQuery};
