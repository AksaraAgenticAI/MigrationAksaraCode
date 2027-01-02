// The operator's tool for registered phones. Reads AKSARA_AUTH_OPERATOR_SECRET from the environment, never from an argument.
//   node gateway/scripts/device-admin.mjs revoke <first 12 or more characters of the device>   (restore takes it back)
//   node gateway/scripts/device-admin.mjs revoke_all     every phone registers again with a new key
//   node gateway/scripts/device-admin.mjs status         answers per week by kind of phone, and how many are registered
//   node gateway/scripts/device-admin.mjs prune          removes records that nobody used for 400 days
const [command,device]=process.argv.slice(2),origin=process.env.AKSARA_GATEWAY_ORIGIN||"https://aksara-native-gateway.netlify.app";
const secret=process.env.AKSARA_AUTH_OPERATOR_SECRET||"";
if(!["revoke","restore","revoke_all","status","prune"].includes(command)||["revoke","restore"].includes(command)!==Boolean(device)||secret.length<32||!/^https:\/\//.test(origin)){
 console.error("Usage: AKSARA_AUTH_OPERATOR_SECRET=... node gateway/scripts/device-admin.mjs revoke|restore <device> | revoke_all | status | prune");process.exit(2);
}
const reply=await fetch(new URL("/.netlify/functions/aksara-installation",origin),{method:"POST",redirect:"error",signal:AbortSignal.timeout(30000),
 headers:{"Content-Type":"application/json","X-Aksara-Operator":secret},body:JSON.stringify({action:"operator",command,...(device?{device}:{})})});
console.log(reply.status,await reply.text());
process.exit(reply.ok?0:1);
