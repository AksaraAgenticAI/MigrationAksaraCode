'use strict';
const {say}=require('./app-language');
const HEADERS={'Cache-Control':'no-store','Content-Type':'application/json; charset=utf-8','X-Content-Type-Options':'nosniff','X-Robots-Tag':'noindex'};
const response=(status,data,retryAfter)=>({statusCode:status,headers:{...HEADERS,...(retryAfter?{'Retry-After':String(retryAfter)}:{})},body:JSON.stringify(data)});
function input(event,maxBytes=7000){
 if(event.httpMethod!=='POST')throw Object.assign(Error(say('Use POST.','Gunakan POST.')),{status:405});
 const h=event.headers||{},origin=h.origin||h.Origin,host=String(h.host||h.Host||'').toLowerCase();
 let good=false;try{const u=new URL(origin);good=u.protocol==='https:'&&u.host.toLowerCase()===host&&(!h['sec-fetch-site']||h['sec-fetch-site']==='same-origin');}catch(_){}
 if(!good)throw Object.assign(Error(say('Open Studio to make this request.','Buka Studio untuk buat permintaan ini.')),{status:403});
 if(!/^application\/json(?:\s*;|$)/i.test(h['content-type']||h['Content-Type']||''))throw Object.assign(Error(say('The request must be JSON.','Format permintaan mesti JSON.')),{status:415});
 if(event.isBase64Encoded||typeof event.body!=='string'||Buffer.byteLength(event.body)>maxBytes)throw Object.assign(Error(say('The request is too large.','Permintaan terlalu besar.')),{status:413});
 let data;try{data=JSON.parse(event.body);}catch(_){const oversized=Buffer.byteLength(event.body)>7000;throw Object.assign(Error(oversized?say('The request is too large.','Permintaan terlalu besar.'):say('The data is not valid.','Data tak sah.')),{status:oversized?413:400});}
 if(!data||Array.isArray(data)||typeof data!=='object')throw Object.assign(Error(say('The data is not valid.','Data tak sah.')),{status:400});
 return data;
}
async function readLimited(res,max){
 if(Number(res.headers.get('content-length'))>max)throw Error(say('The result is too large.','Hasil terlalu besar.'));
 const chunks=[];let size=0;
 for await(const chunk of res.body){size+=chunk.length;if(size>max)throw Error(say('The result is too large.','Hasil terlalu besar.'));chunks.push(Buffer.from(chunk));}
 return Buffer.concat(chunks);
}
function imageInfo(bytes){
 if(bytes.length<100||bytes.length>3500000)throw Error(say('The result size is not supported.','Saiz hasil tak disokong.'));
 if(bytes.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])))return {mime:'image/png',width:bytes.readUInt32BE(16),height:bytes.readUInt32BE(20)};
 if(bytes[0]===255&&bytes[1]===216){
  let at=2;while(at+8<bytes.length){if(bytes[at++]!==255)continue;let marker=bytes[at++];if(marker===217||marker===218)break;if(marker===0||marker===255)continue;const len=bytes.readUInt16BE(at);if(len<2||at+len>bytes.length)break;
   if([192,193,194,195,197,198,199,201,202,203,205,206,207].includes(marker))return {mime:'image/jpeg',height:bytes.readUInt16BE(at+3),width:bytes.readUInt16BE(at+5)};at+=len;
  }
 }
 if(bytes.length>=30&&bytes.toString('ascii',0,4)==='RIFF'&&bytes.toString('ascii',8,12)==='WEBP'){
  const tag=bytes.toString('ascii',12,16);
  if(tag==='VP8X')return {mime:'image/webp',width:1+bytes.readUIntLE(24,3),height:1+bytes.readUIntLE(27,3)};
  if(tag==='VP8L'&&bytes[20]===47){const bits=bytes.readUInt32LE(21);return {mime:'image/webp',width:1+(bits&16383),height:1+((bits>>>14)&16383)};}
  if(tag==='VP8 '&&bytes[23]===157&&bytes[24]===1&&bytes[25]===42)return {mime:'image/webp',width:bytes.readUInt16LE(26)&16383,height:bytes.readUInt16LE(28)&16383};
 }
 throw Error(say('The provider did not return a valid JPEG, PNG or WebP image.','Provider tak memulangkan imej JPEG, PNG atau WebP yang sah.'));
}
module.exports={response,input,readLimited,imageInfo};
