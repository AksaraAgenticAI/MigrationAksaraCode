"use strict";
/** The address that limits count by. One IPv6 subscriber owns a whole /64, so a single address of it is not an identity:
 * counting each one would let a caller leave a limit behind by taking the next address. IPv4 counts as it is. */
function network(address){
 const ip=String(address||"unknown").split(",")[0].trim().toLowerCase();
 if(!ip.includes(":")||ip.includes("."))return ip;
 const [head,tail]=ip.split("::"),left=head?head.split(":"):[],right=tail?tail.split(":"):[];
 return [...left,...(tail===undefined?[]:Array(Math.max(0,8-left.length-right.length)).fill("0")),...right].slice(0,4).map(part=>part.replace(/^0+(?=.)/,"")).join(":");
}
module.exports={network};
