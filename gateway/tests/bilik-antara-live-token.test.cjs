const test=require("node:test");
const assert=require("node:assert/strict");
const path=require.resolve("../netlify/functions/bilik-antara-live-token.js");
const origin="https://aksara-native-gateway.netlify.app";
async function ask(answers,body){
 delete require.cache[path];
 const sent=[],before=global.fetch,key=process.env.GEMINI_API_KEY,model=process.env.GEMINI_LIVE_MODEL;
 process.env.GEMINI_API_KEY="test-only";delete process.env.GEMINI_LIVE_MODEL;
 global.fetch=async(_url,options)=>{sent.push(JSON.parse(options.body));const [status,json]=answers[sent.length-1];return {ok:status===200,status,json:async()=>json};};
 try{
  const result=await require(path).handler({httpMethod:"POST",headers:{origin},body});
  return {sent,status:result.statusCode,body:JSON.parse(result.body)};
 }finally{
  global.fetch=before;
  if(key===undefined)delete process.env.GEMINI_API_KEY;else process.env.GEMINI_API_KEY=key;
  if(model!==undefined)process.env.GEMINI_LIVE_MODEL=model;
 }
}
test("the token fixes only the model, so the app's own voice setting still counts",async()=>{
 const {sent,body}=await ask([[200,{name:"auth_tokens/a"}]]);
 assert.equal(sent.length,1);
 assert.deepEqual(sent[0].bidiGenerateContentSetup,{model:"models/gemini-3.8-live"});
 assert.equal(sent[0].fieldMask,"model");
 assert.equal(sent[0].uses,1);
 assert.ok(!("liveConnectConstraints" in sent[0]));
 assert.equal(body.model,"gemini-3.8-live");
});
test("a refused setup field still ends in a one-use token for the same model",async()=>{
 const refused={error:{status:"INVALID_ARGUMENT",message:"Unknown name \"fieldMask\" at 'auth_token'"}};
 const {sent,body}=await ask([[400,refused],[200,{name:"auth_tokens/b"}]]);
 assert.deepEqual(Object.keys(sent[1]).sort(),["expireTime","newSessionExpireTime","uses"]);
 assert.equal(body.model,"gemini-3.8-live");
});
test("a missing model moves on, a spent quota does not",async()=>{
 const missing=await ask([[404,{error:{status:"NOT_FOUND",message:"no model"}}],[200,{name:"auth_tokens/c"}]]);
 assert.equal(missing.body.model,"gemini-3.1-flash-live-preview");
 const spent=await ask([[429,{error:{status:"RESOURCE_EXHAUSTED",message:"quota"}}]]);
 assert.equal(spent.status,429);assert.equal(spent.sent.length,1);
});
