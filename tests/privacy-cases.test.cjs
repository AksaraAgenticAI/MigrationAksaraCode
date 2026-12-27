const test=require("node:test"),assert=require("node:assert/strict");
const cases=require("./privacy-cases.json");
const {PROTECTED,PRIVATE}=require("../gateway/netlify/functions/lib/native-privacy.js");
// The same cases run against the Android detector in PrivacyAndEvidenceBoundaryTest.
test("the gateway protects values and never the words of a topic",()=>{
 for(const q of cases.protected){assert.equal(PROTECTED.test(q),true,q);assert.equal(PRIVATE.test(q),true,q);}
 for(const q of cases.contact){assert.equal(PROTECTED.test(q),false,q);assert.equal(PRIVATE.test(q),true,q);}
 for(const q of cases.ordinary)assert.equal(PRIVATE.test(q),false,q);
});
