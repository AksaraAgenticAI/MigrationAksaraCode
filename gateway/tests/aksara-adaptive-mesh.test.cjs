const test=require("node:test");const assert=require("node:assert/strict");const M=require("../netlify/functions/aksara-adaptive-mesh");const R=require("../netlify/functions/aksara-native-runtime-v5");const H=require("../netlify/functions/lib/aksara-horde-queue");
test("adaptive effort no longer forces high",()=>{assert.equal(M.effort("apa khabar",{task:"general",effort:"high"}),"low");assert.equal(M.effort("kenapa masa relatif",{task:"general"}),"low","no phrase list raises effort");assert.equal(M.effort("audit kernel",{task:"technical"}),"medium");assert.equal(M.effort("audit kernel",{task:"critical",depth:"deep"}),"high");assert.equal(M.effort("/agent audit",{}),"high");assert.equal(M.budget("low"),1600);});
test("provider reasoning controls and approved provider inventory",()=>{assert.deepEqual(M.applyBody("sealion",{},"high"),{chat_template_kwargs:{thinking_mode:"on"}});assert.match(M.NEW_PROVIDERS.find(p=>p.id==="crowllm").model,/:free$/);assert.deepEqual(M.CHAT_PROVIDERS,["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter"]);assert.ok(!M.CHAT_PROVIDERS.includes("ai_horde"));for(const id of ["nvidia","zai","typhoon"])assert.ok(!M.CHAT_PROVIDERS.includes(id));});
test("runtime routes fast and skips cooldown",()=>{const r=R.createRuntime();r.observe("gemini",true,2000,200,990);r.observe("groq",true,200,200,991);assert.equal(r.order(["gemini","groq"],"low",1000)[0],"groq");r.observe("groq",false,0,429,1000,60);assert.deepEqual(r.order(["gemini","groq"],"low",2000),["gemini"]);});
test("Horde key check only returns status, never account data",async()=>{const r=await H.probe({env:{AIHORDE_API_KEY:"secret"},fetchFn:async()=>Response.json({username:"private"})});assert.equal(r.http,200);assert.equal(r.username,undefined);});

test("SEA-LION model override is restricted and reasoning options are model-specific",()=>{assert.equal(M.seaModel({}),M.SEA_REASONING);assert.equal(M.seaModel({SEALION_MODEL:"unreviewed"}),M.SEA_REASONING);assert.equal(M.seaModel({SEALION_MODEL:M.SEA_INSTRUCT}),M.SEA_INSTRUCT);assert.deepEqual(M.applyBody("sealion",{model:M.SEA_INSTRUCT},"high"),{model:M.SEA_INSTRUCT});assert.equal(M.applyBody("sealion",{model:M.SEA_REASONING},"high").chat_template_kwargs.thinking_mode,"on");});

test("SEA-LION public embeddings are opt-in and reject private queries",async()=>{const P=require("../netlify/functions/aksara-native-provider-potential");const sources=[{kind:"search-snippet",extract:"public one"},{kind:"search-snippet",extract:"public two"}];let calls=0;const env={AKSARA_FREE_FALLBACKS:"true",AKSARA_SEALION_EMBEDDINGS_ENABLED:"true",SEALION_API_KEY:"test"};const fetchFn=async(url,opts)=>{calls++;assert.equal(url,"https://api.sea-lion.ai/v1/embeddings");assert.equal(JSON.parse(opts.body).input.length,3);const v=(x,y)=>[x,y,...Array(1022).fill(0)];return Response.json({data:[{index:0,embedding:v(1,0)},{index:1,embedding:v(0,1)},{index:2,embedding:v(1,0)}]});};assert.equal(await P.embedPublic("password rahsia",sources,{env,fetchFn}),sources);assert.equal(calls,0);const out=await P.embedPublic("weather in Malaysia",sources,{env,fetchFn});assert.equal(calls,1);assert.equal(out[0].extract,"public two");assert.equal(out[0].rerankProvider,"sealion");});

test("Groq image fallback requires confirmed free access",()=>{const P=require("../netlify/functions/aksara-native-provider-potential");assert.equal(P.imageProvider("groq",{}),false);assert.equal(P.imageProvider("groq",{GROQ_FREE_CONFIRMED:"true"}),true);assert.equal(P.imageProvider("kilo",{}),false);});
test("explicit audio transcription sends only a single file to named provider",async()=>{const P=require("../netlify/functions/aksara-native-provider-potential");const audio={mimeType:"audio/wav",data:"UklGRgAAAAA="};const base={q:"izin transkripsi groq",purpose:"chat",media:[audio],files:[],history:[{role:"user",content:"private history"}]};assert.equal(P.audioRequest({...base,q:"transcribe this"}),null);assert.equal(P.audioRequest({...base,doc:"private document"}),null);const request=P.audioRequest(base);assert.equal(request.provider,"groq");const out=await P.transcribe(request,{env:{AKSARA_FREE_FALLBACKS:"true",GROQ_FREE_CONFIRMED:"true",GROQ_API_KEY:"test"},fetchFn:async(url,opts)=>{assert.equal(url,"https://api.groq.com/openai/v1/audio/transcriptions");assert.deepEqual([...opts.body.keys()].sort(),["file","model"]);assert.equal(opts.body.get("model"),"whisper-large-v3");return Response.json({text:"ujian audio"});}});assert.equal(out.reply,"ujian audio");assert.deepEqual(out.toolsUsed,["audio_transcription"]);});

test("capability selection is model-aware and image fallback stays on approved providers",()=>{const P=require("../netlify/functions/aksara-native-provider-potential");assert.equal(P.nativeFunctionProvider("crowllm",{}),true);assert.equal(P.nativeFunctionProvider("sealion",{}),false);assert.equal(P.nativeFunctionProvider("sealion",{SEALION_MODEL:M.SEA_INSTRUCT}),true);assert.equal(P.imageProvider("apisfreellm",{}),false);assert.equal(P.imageProvider("kilo",{}),false);});

test("CrowLLM pricing cache isolates tool model from ordinary free chat",async()=>{const chat=M.NEW_PROVIDERS.find(p=>p.id==="crowllm").model;const fetchFn=async()=>Response.json({data:[{model_name:chat,model_ratio:0},{model_name:M.CROW_TOOL_MODEL,model_ratio:1}]});assert.equal(await M.crowFree(chat,{fetchFn,now:900000}),true);assert.equal(await M.crowFree(M.CROW_TOOL_MODEL,{fetchFn,now:900000}),false);});
test("Studio TTS rejects wrong language and produces real WAV from PCM",async()=>{const S=require("../netlify/functions/lib/studio-speech");assert.throws(()=>S.validate({provider:"groq",language:"ms",text:"uji"},{}));const env={GEMINI_API_KEY:"test"};const spec=S.validate({provider:"gemini",language:"ms",text:"uji"},env);const result=await S.generate(spec,{env,fetchImpl:async(url,opts)=>{assert.ok(url.includes("gemini-3.8-flash-tts"));assert.deepEqual(JSON.parse(opts.body).generationConfig.responseModalities,["AUDIO"]);return Response.json({candidates:[{finishReason:"STOP",content:{parts:[{inlineData:{mimeType:"audio/L16;codec=pcm;rate=24000",data:Buffer.from([0,0,1,0]).toString("base64")}}]}}]});}});const bytes=Buffer.from(result.audio,"base64");assert.equal(bytes.toString("ascii",0,4),"RIFF");assert.equal(bytes.readUInt32LE(24),24000);assert.equal(bytes.length,48);});
test("Horde image editing accepts only bounded WebP and explicit mask",async()=>{const raw=Buffer.alloc(120);raw.write("RIFF",0);raw.write("WEBP",8);raw.write("VP8X",12);raw.writeUIntLE(511,24,3);raw.writeUIntLE(511,27,3);const image=raw.toString("base64");assert.throws(()=>H.editPayload({mode:"inpainting",image}));assert.throws(()=>H.editPayload({mode:"img2img",image:"https://example.com/private"}));const job=await H.submitImage("test",{env:{AIHORDE_API_KEY:"test"},edit:{mode:"inpainting",image,mask:image},fetchFn:async(url,opts)=>{const body=JSON.parse(opts.body);assert.equal(body.source_processing,"inpainting");assert.equal(body.source_mask,image);assert.equal(body.shared,false);return Response.json({id:"00000000-0000-0000-0000-000000000000"});}});assert.ok(job.id);});

test("APIsFreeLLM is an anonymous OpenAI-compatible chat and SSE routes",async()=>{
 const R=require("../netlify/functions/aksara-native-provider-router");
 const oldFallback=process.env.AKSARA_FREE_FALLBACKS,originalFetch=global.fetch;
 const specs=[
  {id:"apisfreellm",url:"https://api.apisfreellm.com/v1/chat/completions",model:"free-ai"}
 ];
 try{
  process.env.AKSARA_FREE_FALLBACKS="true";
  for(const spec of specs){
   assert.ok(R.configured().some(p=>p.id===spec.id),spec.id+" must not require a key");
   let streaming=false;
   global.fetch=async(url,options)=>{
    assert.equal(url,spec.url);
    assert.equal(options.headers.Authorization,undefined,"anonymous provider must not receive a fabricated bearer token");
    const body=JSON.parse(options.body);assert.equal(body.model,spec.model);
    if(streaming){
     const event={choices:[{delta:{content:"Aliran OK"},finish_reason:"stop"}]};
     return new Response("data: "+JSON.stringify(event)+"\n\ndata: [DONE]\n\n",{status:200,headers:{"content-type":"text/event-stream"}});
    }
    return Response.json({model:spec.model,choices:[{message:{content:"Respons OK"},finish_reason:"stop"}]});
   };
   const normal=await R.complete({system:"BM",history:[],question:"Uji anonim",only:[spec.id],maxTokens:512});
   assert.equal(normal.provider,spec.id);assert.equal(normal.reply,"Respons OK");
   streaming=true;const deltas=[];
   const streamed=await R.complete({system:"BM",history:[],question:"Uji streaming",only:[spec.id],maxTokens:512,onDelta:value=>deltas.push(value)});
   assert.equal(streamed.provider,spec.id);assert.ok(deltas.join("").includes("Aliran OK"));
  }
 }finally{
  global.fetch=originalFetch;
  if(oldFallback===undefined)delete process.env.AKSARA_FREE_FALLBACKS;else process.env.AKSARA_FREE_FALLBACKS=oldFallback;
 }
});

test("APIsFreeLLM alternate endpoint shares provider identity and never retries quota",async()=>{
 const Router=require("../netlify/functions/aksara-native-provider-router");
 const old=process.env.AKSARA_FREE_FALLBACKS, original=global.fetch;
 try {
  process.env.AKSARA_FREE_FALLBACKS="true";
  let urls=[];
  global.fetch=async(url,opts)=>{urls.push(url);assert.equal(opts.headers.Authorization,undefined);return urls.length===1?new Response("bad gateway",{status:502}):Response.json({model:"free-ai",choices:[{message:{content:"OK"},finish_reason:"stop"}]});};
  const result=await Router.complete({system:"BM",question:"Public test",history:[],only:["apisfreellm"],allowAlternateEndpoint:true,maxTokens:512,synthetic:false,observeRuntime:false});
  assert.equal(result.provider,"apisfreellm");
  assert.deepEqual(urls,["https://api.apisfreellm.com/v1/chat/completions","https://api.freeapillm.com/v1/chat/completions"]);
  urls=[];global.fetch=async(url)=>{urls.push(url);return new Response("quota",{status:429,headers:{"retry-after":"60"}});};
  await Router.complete({system:"BM",question:"Public test",history:[],only:["apisfreellm"],allowAlternateEndpoint:true,maxTokens:512,observeRuntime:false});
  assert.deepEqual(urls,["https://api.apisfreellm.com/v1/chat/completions"]);
 }finally{global.fetch=original;if(old===undefined)delete process.env.AKSARA_FREE_FALLBACKS;else process.env.AKSARA_FREE_FALLBACKS=old;}
});
