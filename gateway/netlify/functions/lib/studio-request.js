'use strict';
const {say,inLanguage}=require('./app-language');
const {readLimited,response}=require('./studio-http');
module.exports=(request,...rest)=>inLanguage(request.headers,()=>adapt(request,...rest));
async function adapt(request,context,handler,maxBytes=7000){
 const headers=Object.fromEntries(request.headers);headers.host=new URL(request.url).host;
 if(context?.ip)headers['x-nf-client-connection-ip']=context.ip;
 let body='';
 if(request.method==='POST'){
  try{body=(await readLimited(request,maxBytes)).toString();}catch(_){const out=response(413,{error:say('The request is too large.','Permintaan terlalu besar.')});return new Response(out.body,{status:out.statusCode,headers:out.headers});}
 }
 const out=await handler({httpMethod:request.method,path:new URL(request.url).pathname,headers,body});
 return new Response(out.body||null,{status:out.statusCode,headers:out.headers});
}
