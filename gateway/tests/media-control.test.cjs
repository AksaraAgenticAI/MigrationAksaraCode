"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const Intent=require("../netlify/functions/aksara-native-intent");
const actions=scope=>Intent.unifiedDeclaration(scope).parameters.properties.action.enum;

test("media control is offered only when the app has a player open, with a closed set of commands",()=>{
 assert.ok(!actions([]).includes("media.control"));assert.ok(actions(["media.control"]).includes("media.control"));
 const parse=prompt=>Intent.parse(JSON.stringify({action:"media.control",prompt}),"jeda lagu tu");
 for(const ok of ["now","play","pause","next","previous","+30","-10"])assert.deepEqual(parse(ok),{action:"media.control",prompt:ok});
 for(const no of ["","30","+0","play Hotel California"])assert.equal(parse(no),null);
});

test("a song is asked for by its words only, and only when the app can play it",()=>{
 assert.ok(!actions([]).includes("media.play"));assert.ok(actions(["media.play"]).includes("media.play"));
 const parse=prompt=>Intent.parse(JSON.stringify({action:"media.play",prompt}),"mainkan Hotel California");
 assert.deepEqual(parse("Hotel California Eagles"),{action:"media.play",prompt:"Hotel California Eagles"});
 for(const no of [""," ","a\nb","x".repeat(201)])assert.equal(parse(no),null);
});

test("a song still plays when the model also fills in fields of other actions",()=>{
 const name=Intent.unifiedDeclaration(["media.play"]).name;
 const run=(args,reason="STOP",text="Oke, aku mainkan.")=>{
  const s=Intent.createUnifiedStream("play lagu unethical");
  if(text)s.gemini([{text}]);
  if(args)s.gemini([{functionCall:{name,args}}]);
  return s.finish("gemini",reason);
 };
 for(const extra of [{},{prayer:""},{when:"today"},{kind:"music",reference:""},{op:"",target:"",mode:null}])
  assert.deepEqual(run({action:"media.play",prompt:"Unethical",...extra})[0].decision,{action:"media.play",prompt:"Unethical"});
 // Fields that carry a meaning still refuse an action they do not belong to.
 assert.equal(Intent.parse(JSON.stringify({action:"studio.generate",prompt:"A cat",reference:"a1",kind:"edit"}),"ubah gambar"),null);
 // Said something, finished, but proposed nothing usable: an answer with nothing run, not a broken connection.
 assert.equal(run({action:"media.play",prompt:""}),Intent.UNUSABLE);
 assert.equal(run(null,"MALFORMED_FUNCTION_CALL"),Intent.UNUSABLE);
 // Nothing was said, or the stream was cut off: unchanged.
 assert.throws(()=>run({action:"media.play",prompt:""},"STOP",""),/Invalid unified/);
 assert.throws(()=>run({action:"media.play",prompt:"Unethical"},""),/Invalid unified/);
});
