"use strict";
const {say}=require("./lib/app-language");
// Public HTTPS only; DNS is re-resolved and pinned on each redirect.
const https=require("node:https");
const dns=require("node:dns").promises;
const PublicUrl=require("./aksara-public-url");
const MAX_BYTES=2*1024*1024,MAX_PAGES=6,MAX_DEPTH=3,MAX_REDIRECTS=2;
function publicIp(ip){
 const a=String(ip).split(".").map(Number);
 if(a.length!==4||a.some(n=>!Number.isInteger(n)||n<0||n>255))return false;
 const [x,y,z]=a;
 return x>0&&x<224&&x!==10&&x!==127&&!(x===100&&y>=64&&y<=127)&&!(x===169&&y===254)&&!(x===172&&y>=16&&y<=31)&&!(x===192&&(y===0||y===168||y===88&&z===99))&&!(x===198&&(y===18||y===19||y===51&&z===100))&&!(x===203&&y===0&&z===113);
}
// The one page the owner named may carry a query (a video, an article id). A crawl follows plain paths only, so that
// it never walks an endless set of filter links. PublicUrl refuses addresses that carry a key either way.
const pageTarget=value=>PublicUrl.safeUrl(value);
function safeTarget(value){const safe=PublicUrl.safeUrl(value);if(!safe)return null;const u=new URL(safe);return u.search?null:u.href;}
function decode(s){return String(s||"").replace(/&(?:nbsp|amp|lt|gt|quot|apos|#39|#x[0-9a-f]{1,6}|#[0-9]{1,7});/gi,m=>{
 const t=m.toLowerCase(),map={"&nbsp;":" ","&amp;":"&","&lt;":"<","&gt;":">","&quot;":'"',"&apos;":"'","&#39;":"'"};
 if(map[t]!==undefined)return map[t];const n=t.startsWith("&#x")?parseInt(t.slice(3,-1),16):Number(t.slice(2,-1));return n>0&&n<=0x10ffff&&!(n>=0xd800&&n<=0xdfff)?String.fromCodePoint(n):" ";
});}
function clean(s){return decode(String(s||"").replace(/<!--[\s\S]*?-->|<(script|style|noscript|svg|template)\b[^>]*>[\s\S]*?<\/\1\s*>/gi," ").replace(/<[^>]*>/g," ")).replace(/[\u0000-\u001f\u007f\s]+/g," ").trim();}
function sameOrigin(value,origin,base=origin){try{const u=safeTarget(new URL(decode(value),base).href);return u&&new URL(u).origin===origin?u:null;}catch(_){return null;}}
function htmlTarget(value,origin,base){const u=sameOrigin(value,origin,base);return u&&!/\.(?:zip|apk|png|jpe?g|gif|webp|avif|svg|mp4|mp3|pdf|css|js|xml|gz|woff2?|ico)$/i.test(new URL(u).pathname)?u:null;}
function extract(html,url){
 const title=clean(html.match(/<title\b[^>]*>([\s\S]*?)<\/title>/i)?.[1])||new URL(url).hostname;
 const body=clean(html.match(/<main\b[^>]*>([\s\S]*?)<\/main>/i)?.[1]||html.match(/<body\b[^>]*>([\s\S]*?)<\/body>/i)?.[1]||html);
 const links=[],origin=new URL(url).origin;
 const markup=html.replace(/<!--[\s\S]*?-->|<(script|style|noscript|template)\b[^>]*>[\s\S]*?<\/\1\s*>/gi," ");
 for(const m of markup.matchAll(/<a\b[^>]*\bhref\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>]+))/gi)){
  const next=htmlTarget(m[1]||m[2]||m[3],origin,url);if(next&&next!==url&&!links.includes(next))links.push(next);
  if(links.length>=40)break;
 }
 return {title:title.slice(0,140),url,extract:body.slice(0,8500),kind:"native-page",verifiedLive:true,links};
}
async function resolveBounded(host,lookup,signal){
 if(signal?.aborted)return null;
 let timer,abort;
 try{return await Promise.race([Promise.resolve().then(()=>lookup(host)).catch(()=>null),new Promise(resolve=>{abort=()=>resolve(null);timer=setTimeout(abort,1200);signal?.addEventListener("abort",abort,{once:true});if(signal?.aborted)abort();})]);}
 finally{clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
async function fetchOne(target,{signal,lookup=dns.resolve4,request=https.request,accept="page"}={}){
 if(!pageTarget(target)||signal?.aborted)return {reason:"cancelled_or_unsafe"};
 const u=new URL(target),ips=await resolveBounded(u.hostname,lookup,signal);
 if(signal?.aborted)return {reason:"cancelled"};
 if(!Array.isArray(ips)||!ips.length)return {reason:"dns_unavailable"};
 if(ips.some(ip=>!publicIp(ip)))return {reason:"non_public_address"};
 const pinned=ips[0];
 return new Promise(resolve=>{
  let finished=false,req,timer;
  const finish=v=>{if(finished)return;finished=true;clearTimeout(timer);signal?.removeEventListener("abort",abort);resolve(v);};
  const abort=()=>{finish({reason:signal?.aborted?"cancelled":"timeout"});req?.destroy();};
  if(signal?.aborted)return abort();
  try{
   req=request(u,{method:"GET",family:4,agent:false,lookup:(_host,opts,cb)=>opts?.all?cb(null,[{address:pinned,family:4}]):cb(null,pinned,4),headers:{"User-Agent":"AksaraWebReader/2.0","Accept":accept==="xml"?"application/xml,text/xml,text/plain":accept==="robots"?"text/plain":"text/html,text/plain,application/xhtml+xml","Accept-Encoding":"identity"}},res=>{
    const http=res.statusCode||0;
    if([301,302,303,307,308].includes(http)){finish({http,redirect:typeof res.headers.location==="string"?res.headers.location:""});res.destroy();return;}
    if(http!==200){finish({http,reason:"http_error"});res.destroy();return;}
    const type=String(res.headers["content-type"]||"");
    const valid=accept==="xml"?/^(?:text\/(?:xml|plain)|application\/(?:xml|[^;]+\+xml))\b/i.test(type):accept==="robots"?/^text\/plain\b/i.test(type):/^(?:text\/(?:html|plain)|application\/xhtml\+xml)\b/i.test(type);
    if(!valid){finish({http,reason:"unsupported_content"});res.destroy();return;}
    if(Number(res.headers["content-length"])>MAX_BYTES){finish({http,reason:"size_limit"});res.destroy();return;}
    let size=0;const chunks=[];
    res.on("data",chunk=>{size+=chunk.length;if(size>MAX_BYTES){finish({http,reason:"size_limit"});res.destroy();return;}chunks.push(chunk);});
    res.on("error",()=>finish({http,reason:"connection_error"}));
    res.on("aborted",()=>finish({http,reason:"connection_error"}));
    res.on("end",()=>finish({http,body:Buffer.concat(chunks).toString("utf8")}));
   });
   req.on("error",()=>finish({reason:"connection_error"}));timer=setTimeout(abort,3000);signal?.addEventListener("abort",abort,{once:true});if(signal?.aborted)return abort();req.end();
  }catch(_){finish({reason:"connection_error"});}
 });
}
async function fetchPublic(value,options={}){
 const target=pageTarget(value);if(!target)return {reason:"unsafe_url"};
 const origin=new URL(target).origin,visited=new Set();let url=target;
 for(let hops=0;hops<=MAX_REDIRECTS;hops++){
  if(visited.has(url))return {url,reason:"redirect_loop",redirects:hops};
  visited.add(url);
  if(options.allowUrl&&!options.allowUrl(url))return {url,reason:"robots_disallowed",redirects:hops};
  const result=await fetchOne(url,options);
  if(result.redirect!==undefined){
   // Every hop is resolved and checked again by fetchOne, so another public site is as safe as the first.
   let next=null;try{next=options.follow?pageTarget(new URL(result.redirect,url).href):sameOrigin(result.redirect,origin,url);}catch(_){/* not an address */}
   if(!result.redirect||!next)return {url,http:result.http,reason:"redirect_blocked",redirects:hops};
   if(hops===MAX_REDIRECTS)return {url,http:result.http,reason:"redirect_limit",redirects:hops};
   url=next;continue;
  }
  return {...result,url,redirects:hops};
 }
 return {url,reason:"redirect_limit"};
}
async function readDetailed(value,options={}){
 const r=await (options.fetchImpl||fetchPublic)(value,options);
 if(!r.body)return {reason:r.reason||"empty_content",http:r.http,url:r.url,redirects:r.redirects||0};
 const page=extract(r.body,r.url);
 if(page.extract.length<30)return {reason:"insufficient_text",http:r.http,url:r.url,redirects:r.redirects};
 return {page,http:r.http,url:r.url,redirects:r.redirects};
}
function robotsMatch(pattern,path){
 const end=pattern.endsWith("$");
 if(end)pattern=pattern.slice(0,-1);
 let i=0,j=0,star=-1,retry=0;
 while(j<path.length){
  if(i===pattern.length&&!end)return true;
  if(pattern[i]==="*"){star=i++;retry=j;continue;}
  if(i<pattern.length&&pattern[i]===path[j]){i++;j++;continue;}
  if(star>=0){i=star+1;j=++retry;continue;}
  return false;
 }
 while(pattern[i]==="*")i++;
 return i===pattern.length;
}
function robotsPolicy(raw){
 const groups=[];let group=null;const sitemaps=[];
 for(const line of String(raw||"").split(/\r?\n/).slice(0,4000)){
  const m=line.replace(/#.*$/,"").match(/^\s*([a-z-]+)\s*:\s*(.*?)\s*$/i);if(!m)continue;
  const key=m[1].toLowerCase(),value=m[2];
  if(key==="sitemap"){if(value&&sitemaps.length<3)sitemaps.push(value);continue;}
  if(key==="user-agent"){if(!group||group.rules.length||group.delay!==null){group={agents:[],rules:[],delay:null};groups.push(group);}group.agents.push(value.toLowerCase());}
  else if(group&&["allow","disallow"].includes(key)&&value&&group.rules.length<200)group.rules.push({allow:key==="allow",path:value.slice(0,400)});
  else if(group&&key==="crawl-delay"&&Number.isFinite(Number(value)))group.delay=Number(value);
 }
 const exact=groups.filter(g=>g.agents.some(a=>a&&a!=="*"&&"aksarawebreader".startsWith(a)));
 const applicable=exact.length?exact:groups.filter(g=>g.agents.includes("*"));
 const rules=applicable.flatMap(g=>g.rules);
 return {sitemaps,delay:applicable.some(g=>g.delay>0),allow(url){
  const p=new URL(url).pathname;let best=null;
  for(const rule of rules){
   if(robotsMatch(rule.path,p)&&(!best||rule.path.length>best.path.length||rule.path.length===best.path.length&&rule.allow))best=rule;
  }
  return best?best.allow:true;
 }};
}
function parseSitemap(raw,origin){
 const index=/<(?:\w+:)?sitemapindex\b/i.test(raw),urls=[];
 for(const m of String(raw||"").matchAll(/<(?:\w+:)?loc\b[^>]*>\s*([^<]+?)\s*<\/(?:\w+:)?loc>/gi)){
  const u=index?sameOrigin(m[1],origin):htmlTarget(m[1],origin,origin);
  if(u&&!urls.includes(u))urls.push(u);if(urls.length>=40)break;
 }
 return {index,urls};
}
async function read(url,{crawl=false,signal:outerSignal,readImpl=null,fetchImpl=fetchPublic,maxPages=MAX_PAGES}={}){
 const target=(crawl?safeTarget:pageTarget)(url);if(!target)return {status:"unsafe-or-unsupported-url",sources:[]};
 const signal=outerSignal?AbortSignal.any([outerSignal,AbortSignal.timeout(8200)]):AbortSignal.timeout(8200);
 const origin=new URL(target).origin,limit=crawl?Math.max(1,Math.min(MAX_PAGES,Number.isInteger(maxPages)?maxPages:MAX_PAGES)):1;
 const queue=[],seen=new Set(),finalSeen=new Set(),sources=[],pages=[];
 let policy=robotsPolicy(""),robots="not_requested",sitemap="not_requested";
 const add=(value,depth,discoveredBy)=>{const u=htmlTarget(value,origin,origin);if(u&&!seen.has(u)&&depth<=MAX_DEPTH&&queue.length<80){seen.add(u);queue.push({url:u,depth,discoveredBy});}};
 if(crawl&&!readImpl&&!signal.aborted){
  const short=AbortSignal.any([signal,AbortSignal.timeout(1000)]);
  let result;try{result=await fetchImpl(origin+"/robots.txt",{signal:short,accept:"robots"});}catch(_){result={};}
  if(result.http===200&&typeof result.body==="string"){policy=robotsPolicy(result.body);robots="read";}
  else if(result.http===404||result.http===410)robots="not_found";
  else robots="unavailable";
 }
 const allow=u=>policy.allow(u);
 add(target,0,"seed");
 if(!queue.length){seen.add(target);queue.push({url:target,depth:0,discoveredBy:"seed"});}
 async function discover(){
  if(!crawl||readImpl||signal.aborted||policy.delay||robots==="unavailable")return [];
  const candidate=policy.sitemaps.map(x=>sameOrigin(x,origin)).find(Boolean)||origin+"/sitemap.xml";
  const short=AbortSignal.any([signal,AbortSignal.timeout(1300)]);
  if(!allow(candidate)){sitemap="robots_disallowed";return [];}
  try{
   let r=await fetchImpl(candidate,{signal:short,accept:"xml",allowUrl:allow});
   if(!r.body){sitemap=r.reason||"unavailable";return [];}
   let data=parseSitemap(r.body,origin);
   if(data.index&&data.urls.length&&!short.aborted&&allow(data.urls[0])){r=await fetchImpl(data.urls[0],{signal:short,accept:"xml",allowUrl:allow});data=r.body?parseSitemap(r.body,origin):{index:true,urls:[]};}
   sitemap=data.index?"index_not_expanded":data.urls.length?"read":"empty";return data.index?[]:data.urls;
  }catch(_){sitemap="unavailable";return [];}
 }
 while(queue.length&&pages.length<limit&&!signal.aborted){
  const batch=queue.splice(0,Math.min(2,limit-pages.length));
  const results=await Promise.all(batch.map(async item=>{
   if(crawl&&(policy.delay||robots==="unavailable"||!allow(item.url)))return {item,result:{reason:policy.delay?"crawl_delay":robots==="unavailable"?"robots_unavailable":"robots_disallowed"}};
   try{const result=readImpl?{page:await readImpl(item.url,{signal})}:await readDetailed(item.url,{signal,fetchImpl,follow:!crawl,allowUrl:crawl?allow:undefined});return {item,result};}catch(_){return {item,result:{reason:"connection_error"}};}
  }));
  for(const {item,result} of results){
   const page=result.page,final=page&&(crawl?safeTarget:pageTarget)(page.url);
   if(page&&final&&(!crawl||new URL(final).origin===origin)&&page.verifiedLive===true&&page.extract?.length>=30){
    pages.push({...item,finalUrl:final,status:finalSeen.has(final)?"duplicate":"read",http:result.http||200,redirects:result.redirects||0});
    if(!finalSeen.has(final)){finalSeen.add(final);seen.add(final);const {links,...source}=page;sources.push(source);
     if(crawl)for(const link of links||[])add(link,item.depth+1,"link");}
   }else pages.push({...item,status:"failed",reason:result.reason||"page_unavailable",...(result.http?{http:result.http}:{})});
  }
  if(crawl&&pages.length===1&&!signal.aborted){for(const link of await discover())add(link,1,"sitemap");}
 }
 const report={revision:2,mode:crawl?"crawl":"read",target,attempted:pages.length,read:sources.length,failed:pages.filter(p=>p.status==="failed").length,duplicates:pages.filter(p=>p.status==="duplicate").length,maxPages:limit,maxDepth:MAX_DEPTH,pending:queue.length,stopReason:signal.aborted?"time_budget":queue.length&&pages.length>=limit?"page_limit":"queue_exhausted",robots,sitemap,pages};
 return {status:sources.length?"page-read":"native-page-unavailable",sources,webReadReport:report};
}
function reportText(report){
 const reasons={http_error:say("HTTP failed","HTTP gagal"),dns_unavailable:say("DNS unavailable","DNS tidak tersedia"),non_public_address:say("Not a public address","Alamat bukan awam"),timeout:"Timeout",cancelled:say("Time limit / cancelled","Had masa / dibatalkan"),cancelled_or_unsafe:say("Cancelled, or an unsafe URL","Dibatalkan atau URL tidak selamat"),redirect_blocked:say("Redirected to another or unsafe site","Redirect di luar origin / tidak selamat"),redirect_loop:say("Repeated redirect","Redirect berulang"),redirect_limit:say("Redirect limit","Had redirect"),unsupported_content:say("Unsupported format","Format tidak disokong"),size_limit:say("The page is too large","Saiz halaman melebihi had"),insufficient_text:say("Too little text","Teks terlalu sedikit"),robots_disallowed:say("Blocked by robots.txt","Disekat robots.txt"),robots_unavailable:say("robots.txt could not be checked","robots.txt tidak dapat disemak"),crawl_delay:say("Crawl-delay needs more time","Crawl-delay memerlukan masa tambahan"),connection_error:say("Connection failed","Sambungan gagal"),page_unavailable:say("Page unavailable","Halaman tidak tersedia")};
 const safeDisplay=u=>String(u||"").replace(/[\r\n\u0000-\u001f<>]/g,"").replace(/[\x60]/g,"%60").slice(0,1800);
 const stop={time_budget:say("Time limit","Had masa"),page_limit:say("Page limit","Had halaman"),queue_exhausted:say("All pages visited","Giliran URL selesai")}[report.stopReason]||say("Unknown","Tidak diketahui");
 const lines=[say("**Native Web ","**Laporan Native Web ")+(report.mode==="crawl"?"Crawler":"Reader")+" V2**",report.read+say(" pages read · "," halaman dibaca · ")+report.failed+say(" failed / blocked · "," gagal / disekat · ")+report.duplicates+say(" duplicates."," duplikasi.")];
 for(const p of report.pages){
  const status=p.status==="read"?say("Read","Dibaca"):p.status==="duplicate"?say("Duplicate","Duplikasi"):reasons[p.reason]||say("Could not be read","Tidak dapat dibaca");
  lines.push("- "+status+(p.http?" · HTTP "+p.http:"")+": "+safeDisplay(p.url)+(p.finalUrl&&p.finalUrl!==p.url?" → "+safeDisplay(p.finalUrl):""));
 }
 lines.push(say("Stopped: ","Berhenti: ")+stop+". "+report.pending+say(" URLs were still waiting."," URL dalam giliran yang belum diperiksa."));
 if(report.mode==="crawl")lines.push("robots.txt: "+report.robots+" · Sitemap: "+report.sitemap+".");
 lines.push(say("Scope: public HTTPS text, not JavaScript rendering or a full site audit.","Skop: teks HTTPS awam, bukan render JavaScript atau audit seluruh website."));
 return lines.join("\n");
}
module.exports={read,readDetailed,fetchPublic,extract,publicIp,safeTarget,parseSitemap,robotsPolicy,reportText};
