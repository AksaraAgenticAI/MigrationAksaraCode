'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {spawnSync}=require('node:child_process');
test('a locked version inside an advisory is found, a repaired one and a withdrawn advisory are not',()=>{
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'advisories-'));
 try{
  const advisory=(id,ecosystem,name,events,more={})=>fs.writeFileSync(path.join(root,id+'.json'),JSON.stringify({id,aliases:[],summary:name,
   database_specific:{severity:'HIGH'},affected:[{package:{ecosystem,name},ranges:[{type:'ECOSYSTEM',events}],...more}],...(id.endsWith('gone')?{withdrawn:'2026-01-01'}:{})}));
  advisory('GHSA-npm','npm','left',[{introduced:'0'},{fixed:'1.10.0'}]);
  advisory('GHSA-gone','npm','left',[{introduced:'0'}]);
  advisory('GHSA-maven','Maven','org.example:right',[{introduced:'2.0.0-alpha1'},{fixed:'2.0.0'}]);
  advisory('GHSA-cargo','crates.io','middle',[{introduced:'0.3.0'}],{database_specific:{last_known_affected_version_range:'<= 0.3.5'}});
  const scan=(left,right,middle,python='sound==1')=>{
   fs.writeFileSync(path.join(root,'package-lock.json'),JSON.stringify({lockfileVersion:3,packages:{'':{},'node_modules/a/node_modules/left':{version:left}}}));
   fs.writeFileSync(path.join(root,'bom.json'),JSON.stringify({components:[{group:'org.example',name:'right',version:right,purl:'pkg:maven/org.example/right@'+right}]}));
   fs.writeFileSync(path.join(root,'Cargo.lock'),`[[package]]\nname="middle"\nversion="${middle}"\nsource="registry"\n`);
   const run=spawnSync('python3',['-I',path.join(__dirname,'..','scripts','advisory-scan.py'),root,...['package-lock.json','bom.json','Cargo.lock'].map(name=>path.join(root,name)),python],{encoding:'utf8'});
   return {status:run.status,ids:[...run.stdout.matchAll(/GHSA-\w+/g)].map(row=>row[0]).sort()};
  };
  assert.deepEqual(scan('1.9.9','2.0.0-rc1','0.3.5'),{status:1,ids:['GHSA-cargo','GHSA-maven','GHSA-npm']});
  assert.deepEqual(scan('1.10.0','2.0.0','0.3.6'),{status:0,ids:[]});
 }finally{fs.rmSync(root,{recursive:true,force:true});}
});
