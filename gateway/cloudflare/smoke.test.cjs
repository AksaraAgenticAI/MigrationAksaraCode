const assert = require("node:assert/strict");
const {execFileSync} = require("node:child_process");
const {mkdtempSync, readFileSync, rmSync} = require("node:fs");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const {Miniflare, convertV4MiniflareOptions} = require("miniflare");

// Reproduce the exact historical compatibility error without a real upstream,
// then verify the fail-closed option does not follow a redirect with credentials.
test("workerd rejects the old redirect option before dispatch; configured flag rejects redirects", async () => {
  const config = JSON.parse(readFileSync(path.join(__dirname, "../wrangler.jsonc"), "utf8"));
  assert.ok(config.compatibility_flags.includes("fetch_redirect_error"));
  for (const flags of [config.compatibility_flags.filter(f => f !== "fetch_redirect_error"),config.compatibility_flags]) {
    const calls=[];
    const probe = new Miniflare(convertV4MiniflareOptions({cf:false,workers:[{
      name:"probe",modules:true,scriptPath:"probe.js",
      script:`export default {async fetch(){try{await fetch("https://fixture.invalid/first",{redirect:"error",headers:{Authorization:"Bearer fixture-only"}});return Response.json({ok:true});}catch(e){return Response.json({name:e.name,message:e.message});}}}`,
      compatibilityDate:config.compatibility_date,compatibilityFlags:flags,
      outboundService:async req => {
        calls.push(req.url);
        return Response.redirect("https://redirect.invalid/never",302);
      }
    }]}));
    try {
      const response=await probe.dispatchFetch("https://probe.invalid");
      const error=await response.json();
      assert.equal(error.name,"TypeError");
      if (!flags.includes("fetch_redirect_error")) {
        assert.match(error.message,/Invalid redirect value.*fetch_redirect_error/);
        assert.deepEqual(calls,[]);
      } else {
        assert.deepEqual(calls,["https://fixture.invalid/first"]);
      }
    } finally { await probe.dispose(); }
  }
});

function delayedSse(model,duration,effort) {
  const encoder=new TextEncoder(),pieces=[];
  const count=duration/15;
  for(let i=1;i<=count;i++)pieces.push(`Bahagian ${effort} ${i}: pembiasan cahaya ☀.`+(i<count?" ":""));
  let timer, start=Date.now(),index=0;
  const wire=(delta,finish=null,usage)=>"data: "+JSON.stringify({model,choices:[{index:0,delta,finish_reason:finish}],...(usage?{usage}: {})})+"\n\n";
  const stream=new ReadableStream({
    start(controller) {
      const enqueue=value=>{
        const bytes=encoder.encode(value);
        // Split a multibyte UTF-8 code point across transport chunks.
        const cut=bytes.indexOf(0xe2);
        if(cut>=0){controller.enqueue(bytes.slice(0,cut+1));controller.enqueue(bytes.slice(cut+1));}
        else controller.enqueue(bytes);
      };
      enqueue(wire({reasoning_content:"fixture-hidden-reasoning"}));
      const tick=()=>{
        enqueue(wire({content:pieces[index++]}));
        if(index===pieces.length){
          enqueue(wire({},"stop",{prompt_tokens:30,completion_tokens:count*15,total_tokens:30+count*15}));
          enqueue("data: [DONE]\n\n");controller.close();
        } else timer=setTimeout(tick,Math.max(0,start+(index+1)*15000-Date.now()));
      };
      timer=setTimeout(tick,15000);
    },
    cancel(){clearTimeout(timer);}
  });
  return {stream,reply:pieces.join("")};
}

test("Worker runtime routes streaming chat and commits its quota ledger atomically", async t => {
  const bundle = mkdtempSync(path.join(os.tmpdir(), "aksara-worker-"));
  t.after(() => rmSync(bundle, {recursive: true, force: true}));
  const gateway = path.resolve(__dirname, "..");
  const wrangler = path.join(gateway, "node_modules/wrangler/bin/wrangler.js");
  execFileSync(process.execPath, [wrangler, "deploy", "--dry-run", "--outdir", bundle], {
    cwd: gateway,
    env: {...process.env, WRANGLER_SEND_METRICS: "false"}
  });
  const origin = "https://aksara-gateway.fixture.workers.dev";
  const allowedIp = "192.0.2.21";
  const config = JSON.parse(readFileSync(path.join(gateway, "wrangler.jsonc"), "utf8"));
  const calls = [];
  let behavior="normal";
  const expectedLong=new Map();
  const densePieces=Array.from({length:5550},(_,i)=>i===5549?"tamat.":i%10===0?"cahaya ☀ ":"kata ");
  const worker = new Miniflare(convertV4MiniflareOptions({
    cf: false,
    workers: [{
      name: "gateway",
      modules: true,
      script: readFileSync(path.join(bundle, "worker.js"), "utf8"),
      scriptPath: "worker.js",
      compatibilityDate: config.compatibility_date,
      compatibilityFlags: config.compatibility_flags,
      bindings: {
        ...config.vars,
        ALLOWED_ORIGIN: origin,
        AKSARA_PREVIEW_ALLOWED_IP: allowedIp,
        AKSARA_WORKER_VERSION: {id:"11111111-1111-4111-8111-111111111111"},
        ILMU_API_KEY: "fixture-ilmu-key",
        GROQ_API_KEY:"fixture-groq-key",GROQ_FREE_CONFIRMED:"true"
      },
      outboundService: async request => {
        calls.push(request.url);
        const ilmu=request.url==="https://api.ilmu.ai/v1/chat/completions";
        if(ilmu){
          assert.equal(request.headers.get("Authorization"), "Bearer fixture-ilmu-key");
          assert.equal(request.headers.get("X-ILMU-No-Capture"),"true");
        }else{
          assert.equal(request.url,"https://api.groq.com/openai/v1/chat/completions");
          assert.equal(request.headers.get("Authorization"),"Bearer fixture-groq-key");
        }
        const {model, stream,reasoning_effort:effort,tools} = await request.json();
        if(ilmu&&behavior==="android_headers"){
          assert.equal(stream,true);assert.ok(tools?.length,"Android unified intent must remain active");
          await new Promise(resolve=>setTimeout(resolve,14000));
        }
        if(ilmu&&behavior==="suffix"){
          assert.equal(stream??false,false);
          await new Promise(resolve=>setTimeout(resolve,20000));
          return Response.json({model,choices:[{index:0,message:{content:"Exact suffix OK"},finish_reason:"stop"}],
            usage:{prompt_tokens:30,completion_tokens:4,total_tokens:34}});
        }
        if(ilmu&&behavior==="rest")return Response.json({error:{code:"server_error"}},{status:503,headers:{"retry-after":"60"}});
        if(ilmu&&behavior==="dense"){
          assert.equal(stream,true);assert.ok(tools?.length);
          const encoder=new TextEncoder();
          const wire=delta=>"data: "+JSON.stringify({model,choices:[{index:0,delta,finish_reason:null}]})+"\n\n";
          let index=-1;
          return new Response(new ReadableStream({pull(controller){
            if(index===-1){controller.enqueue(encoder.encode(wire({reasoning_content:"fixture-hidden-reasoning"})));index++;}
            else if(index<densePieces.length){controller.enqueue(encoder.encode(wire({content:densePieces[index++]})));}
            else {controller.enqueue(encoder.encode("data: "+JSON.stringify({model,choices:[{index:0,delta:{},finish_reason:"stop"}],usage:{prompt_tokens:30,completion_tokens:5550,total_tokens:5580}})+"\n\ndata: [DONE]\n\n"));controller.close();}
          }}),{headers:{"content-type":"text/event-stream"}});
        }
        if(ilmu&&behavior==="long"){
          assert.equal(model,"ilmu-glm-5.3-flash");
          const duration={low:60,medium:120,high:300}[effort];
          assert.ok(duration);
          const fixture=delayedSse(model,duration,effort);
          expectedLong.set(effort,fixture.reply);
          return new Response(fixture.stream,{headers:{"content-type":"text/event-stream"}});
        }
        assert.equal(stream, true);
        const frames = [
          {model, choices: [{index: 0, delta: {content: ilmu?"ILMU fixture OK":"Free fallback fixture OK"}}]},
          {model, choices: [{index: 0, delta: {}, finish_reason: "stop"}],
            usage: {prompt_tokens: 30, completion_tokens: 4, total_tokens: 34}}
        ];
        const wire = frames.map(frame => "data: " + JSON.stringify(frame) + "\n\n").join("");
        return new Response(wire + "data: [DONE]\n\n", {
          headers: {"Content-Type": "text/event-stream"}
        });
      },
      durableObjects: {GATEWAY_LEDGER: {className: "GatewayLedger", useSQLite: true}}
    }]
  }));
  t.after(() => worker.dispose());
  const url = origin + "/.netlify/functions/aksara-native-stream";
  const requestId = "d0e68f93-cbb4-4f21-ba3c-fc1b51d7f8fa";
  const payload = {
    nativeProtocol: 1,
    nativePlan: {purpose: "chat", task: "general", effort: "low", providers: ["ilmu"]},
    question: "kira 6 * 7",
    calculatorOnly: true,
    history: []
  };
  const headers = {
    "CF-Connecting-IP": allowedIp,
    "Content-Type": "application/json",
    Origin: origin,
    "X-Aksara-Request-Id": requestId
  };
  const denied = await worker.dispatchFetch(url, {method: "OPTIONS",
    headers: {...headers, "CF-Connecting-IP": "192.0.2.22"}});
  assert.equal(denied.status, 403);
  for (const route of ["aksara-native-stream","aksara-native-chat","aksara-native-mcp","aksara-installation",
    "bilik-antara-live-token","aksara-large-upload","aksara-report-issue","studio-image","studio-enhance"]) {
    const forbidden=await worker.dispatchFetch(origin+"/.netlify/functions/"+route,{
      method:"POST",headers:{...headers,"CF-Connecting-IP":"192.0.2.22","x-nf-client-connection-ip":allowedIp},body:"{}"});
    assert.equal(forbidden.status,403,route);
  }
  const wrongOrigin=await worker.dispatchFetch(url,{method:"POST",headers:{...headers,Origin:"https://other.invalid"},body:"{}"});
  assert.equal(wrongOrigin.status,403);
  assert.deepEqual(calls,[],"denied requests cannot dispatch upstream");
  const response = await worker.dispatchFetch(url, {method: "POST", headers, body: JSON.stringify(payload)});
  const body = await response.text();
  assert.equal(response.status, 200, body);
  assert.equal(response.headers.get("X-Aksara-Request-Id"), requestId);
  const frames = body.trim().split("\n").map(JSON.parse);
  assert.deepEqual(frames.map(frame => frame.type), ["start", "done"]);
  assert.equal(frames[1].reply, "42");
  assert.equal(frames[1].model, "native-calculator");

  const providerResponse = await worker.dispatchFetch(url, {
    method: "POST", headers,
    body: JSON.stringify({...payload, calculatorOnly: false, nativeIntentResolved: true, question: "Say OK."})
  });
  const providerFrames = (await providerResponse.text()).trim().split("\n").map(JSON.parse);
  const terminal = providerFrames.at(-1);
  assert.equal(terminal.type, "done", JSON.stringify({terminal, calls}));
  assert.equal(terminal.provider, "ilmu");
  assert.equal(terminal.reply, "ILMU fixture OK");
  assert.ok(providerFrames.some(frame => frame.type === "delta"));
  const admission=providerFrames.find(frame=>frame.type==="transport"&&frame.attemptProvider==="ilmu");
  assert.equal(admission.requestId,requestId);
  assert.equal(admission.attemptModel,"ilmu-glm-5.3-flash");
  assert.equal(admission.versionId,"11111111-1111-4111-8111-111111111111");
  assert.ok(admission.providerRemainingMs>320000);
  assert.ok(providerFrames.indexOf(admission)<providerFrames.findIndex(frame=>frame.type==="delta"));

  assert.equal(calls.length, 1);
  assert.equal(terminal.model,"ilmu-glm-5.3-flash");
  assert.equal(terminal.partial??false,false);
  assert.equal(terminal.gatewayTransport.runtime,"cloudflare");
  assert.equal(terminal.gatewayTransport.versionId,"11111111-1111-4111-8111-111111111111");
  assert.equal(terminal.gatewayTransport.envelopeMs,330000);
  assert.equal(terminal.gatewayTransport.requestId,requestId);
  assert.ok(terminal.gatewayTransport.inferenceBudgetMs>320000 && terminal.gatewayTransport.inferenceBudgetMs<330000);
  assert.ok(terminal.gatewayTransport.providerRemainingMs>320000 && terminal.gatewayTransport.providerRemainingMs<330000);
  // Run the 60/120/300 second gates concurrently using the same gateway and
  // ledger, no external inference and no changes to the production deadlines.
  behavior="long";
  const readLong=async(effort,seconds,i)=>{
    const id=`00000000-0000-4000-8000-00000000000${i}`;
    const started=Date.now();
    const response=await worker.dispatchFetch(url,{
      method:"POST",headers:{...headers,"X-Aksara-Request-Id":id},
      body:JSON.stringify({...payload,calculatorOnly:false,nativeIntentResolved:true,question:"Write a continuous fixture essay.",
        nativePlan:{...payload.nativePlan,effort}})
    });
    assert.equal(response.status,200);
    assert.equal(response.headers.get("X-Aksara-Request-Id"),id);
    let pending="",frames=[],firstDelta=0;
    for await(const part of response.body.pipeThrough(new TextDecoderStream())){
      pending+=part;
      let end;
      while((end=pending.indexOf("\n"))>=0){
        const frame=JSON.parse(pending.slice(0,end));pending=pending.slice(end+1);
        frames.push(frame);
        if(frame.type==="delta"&&!firstDelta)firstDelta=Date.now()-started;
      }
    }
    assert.equal(pending,"");
    const final=frames.at(-1),elapsedMs=Date.now()-started;
    assert.equal(final.type,"done",JSON.stringify(final));
    assert.equal(final.provider,"ilmu");
    assert.equal(final.model,"ilmu-glm-5.3-flash");
    assert.equal(final.partial??false,false);
    assert.equal(final.gatewayTransport.requestId,id);
    assert.equal(final.gatewayTransport.runtime,"cloudflare");
    assert.equal(final.gatewayTransport.envelopeMs,330000);
    assert.ok(final.gatewayTransport.inferenceBudgetMs>320000&&final.gatewayTransport.inferenceBudgetMs<=327000);
    assert.ok(final.gatewayTransport.elapsedMs>=seconds*1000-500);
    assert.equal(final.reply,expectedLong.get(effort));
    assert.equal(frames.filter(f=>f.type==="delta").map(f=>f.text).join(""),final.reply);
    assert.equal(frames.filter(f=>f.type==="done"||f.type==="error").length,1);
    assert.ok(frames.some(f=>f.type==="ping"));
    assert.ok(firstDelta>0&&firstDelta<30000);
    assert.ok(elapsedMs>=seconds*1000-500&&elapsedMs<330000,`elapsed ${elapsedMs}`);
    assert.ok(!JSON.stringify(frames).includes("fixture-hidden-reasoning"));
    console.info("controlled streaming gate",{seconds,effort,elapsedMs,firstDelta,deltaCount:frames.filter(f=>f.type==="delta").length,pings:frames.filter(f=>f.type==="ping").length});
  };
  await Promise.all([readLong("low",60,1),readLong("medium",120,2),readLong("high",300,3)]);
  assert.equal(calls.length,4);
  behavior="android_headers";
  const unifiedStart=Date.now(),unifiedId="00000000-0000-4000-8000-200000000001";
  const androidShape={...payload,calculatorOnly:false,nativeIntentRouting:true,equalProviderPool:true,contextFallback:true,nativeReplyEnvelope:2,
    allowedNativeHandoffActions:["studio.generate","linux.probe"],question:"Explain light in an essay.",
    nativePlan:{...payload.nativePlan,effort:"medium",equalProviderPool:true,contextFallback:true,outputBudgetMode:"provider"}};
  const unified=await worker.dispatchFetch(url,{method:"POST",headers:{...headers,"X-Aksara-Request-Id":unifiedId},body:JSON.stringify(androidShape)});
  const unifiedFrames=(await unified.text()).trim().split("\n").map(JSON.parse);
  const unifiedDone=unifiedFrames.at(-1);
  assert.equal(unifiedDone.type,"done");assert.equal(unifiedDone.routing.intentMode,"unified_stream");
  assert.equal(unifiedDone.model,"ilmu-glm-5.3-flash");assert.equal(unifiedDone.partial??false,false);
  assert.equal(unifiedDone.gatewayTransport.requestId,unifiedId);
  assert.ok(Date.now()-unifiedStart>=14000);
  assert.equal(calls.length,5,"one actual combined native inference");
  behavior="dense";
  const denseId="00000000-0000-4000-8000-200000000003";
  const dense=await worker.dispatchFetch(url,{method:"POST",headers:{...headers,"X-Aksara-Request-Id":denseId},body:JSON.stringify(androidShape)});
  const denseFrames=(await dense.text()).trim().split("\n").map(JSON.parse);
  const denseDone=denseFrames.at(-1);
  assert.equal(denseDone.type,"done");assert.equal(denseDone.model,"ilmu-glm-5.3-flash");
  assert.equal(denseDone.partial??false,false);assert.equal(denseDone.gatewayTransport.requestId,denseId);
  assert.equal(denseDone.reply,densePieces.join(""));
  assert.equal(denseFrames.filter(f=>f.type==="delta").map(f=>f.text).join(""),denseDone.reply);
  assert.equal(denseFrames.filter(f=>f.type==="delta").length,densePieces.length);
  assert.equal(denseFrames.filter(f=>f.type==="done"||f.type==="error").length,1);
  assert.ok(!JSON.stringify(denseFrames).includes("fixture-hidden-reasoning"));
  assert.equal(calls.length,6,"dense native inference dispatches once");
  behavior="suffix";
  const suffixId="00000000-0000-4000-8000-200000000002",suffixStart=Date.now();
  const suffix=await worker.dispatchFetch(url,{method:"POST",headers:{...headers,"X-Aksara-Request-Id":suffixId},
    body:JSON.stringify({...payload,calculatorOnly:false,nativeSynthesis:true,webSearchEnabled:false,adaptiveTaskInference:true,textSuffix:true,
      equalProviderPool:true,adaptiveTaskRoute:{provider:"ilmu",model:"ilmu-glm-5.3-flash"},question:"Continue exactly from the anchor.",
      nativePlan:{...payload.nativePlan,effort:"high",equalProviderPool:true}})});
  const suffixFrames=(await suffix.text()).trim().split("\n").map(JSON.parse);
  const suffixDone=suffixFrames.at(-1);
  assert.equal(suffixDone.type,"done");assert.equal(suffixDone.adaptiveTaskRouteVerified,true);
  assert.equal(suffixDone.reply,"Exact suffix OK");assert.equal(suffixDone.gatewayTransport.requestId,suffixId);
  assert.equal(suffixFrames.filter(f=>f.type==="delta").length,0);
  assert.ok(Date.now()-suffixStart>=20000);assert.equal(calls.length,7,"one exact buffered suffix");
  const {GATEWAY_LEDGER} = await worker.getBindings("gateway");
  const ilmuLedger=GATEWAY_LEDGER.get(GATEWAY_LEDGER.idFromName("ilmu"));
  const monthKey="month/"+new Date(Date.now()+8*3600000).toISOString().slice(0,7);
  const settled=(await ilmuLedger.read(monthKey)).data;
  assert.ok(settled.spent>0);
  assert.deepEqual(settled.held,{},"all completed actual Worker reservations settle");
  assert.ok(!JSON.stringify(settled).includes(allowedIp),"ledger stores only a keyed network hash");
  assert.deepEqual([config.vars.ILMU_DAILY_LIMIT_MYR,config.vars.ILMU_DAILY_LIMIT_PER_IP_MYR,
    config.vars.ILMU_WEEKLY_LIMIT_MYR,config.vars.ILMU_MONTHLY_LIMIT_MYR],["20","20","50","80"]);
  behavior="rest";
  const fallbackPayload={...payload,calculatorOnly:false,nativeIntentResolved:true,equalProviderPool:true,contextFallback:true,question:"Say OK.",
    nativePlan:{...payload.nativePlan,providers:["ilmu","groq"],equalProviderPool:true,contextFallback:true}};
  let fallbackIndex=0;
  const fallback=async()=>{
    const r=await worker.dispatchFetch(url,{method:"POST",headers:{...headers,"X-Aksara-Request-Id":`00000000-0000-4000-8000-10000000000${++fallbackIndex}`},body:JSON.stringify(fallbackPayload)});
    const frames=(await r.text()).trim().split("\n").map(JSON.parse);
    assert.equal(frames.at(-1).type,"done",JSON.stringify(frames.at(-1)));
    assert.equal(frames.at(-1).provider,"groq");
    assert.equal(frames.at(-1).reply,"Free fallback fixture OK");
    assert.equal(frames.filter(f=>f.type==="done"||f.type==="error").length,1);
  };
  await fallback();
  const before=calls.filter(u=>u==="https://api.ilmu.ai/v1/chat/completions").length;
  assert.equal(before,8);
  await fallback();
  assert.equal(calls.filter(u=>u==="https://api.ilmu.ai/v1/chat/completions").length,before,"rest must not contact ILMU");


  const duringRest=(await ilmuLedger.read(monthKey)).data;
  assert.ok(duringRest.rest>Date.now(),"provider Retry-After remains enforced by the shared Durable Object");
  const stub = GATEWAY_LEDGER.get(GATEWAY_LEDGER.idFromName("test"));
  const first = await stub.write("month/test", {spent: 10}, {onlyIfNew: true});
  assert.equal(first.modified, true);
  const concurrent = await Promise.all([12, 14].map(spent =>
    stub.write("month/test", {spent}, {onlyIfMatch: first.etag})
  ));
  assert.equal(concurrent.filter(result => result.modified).length, 1);
  assert.ok([12, 14].includes((await stub.read("month/test")).data.spent));
});
