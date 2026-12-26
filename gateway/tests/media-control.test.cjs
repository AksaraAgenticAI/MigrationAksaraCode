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
