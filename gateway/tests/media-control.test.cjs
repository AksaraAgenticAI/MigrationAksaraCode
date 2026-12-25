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
