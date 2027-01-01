"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
const app="android-native/app/src/main/",java=app+"java/my/aksara/nativeapp/";
const levels=read(app+"assets/ordinary-puzzles.txt").trim().split("\n").map(row=>{
 const [size,id,name,cells]=row.split("|");return {size,id,name,rows:cells.split("/")};
});

/** Counts the solutions of a puzzle and stops at two. Each number takes one line of exactly its length. */
function solutions(rows){
 const width=rows[0].length,height=rows.length,bit=(r,c)=>1n<<BigInt(r*width+c);
 let dots=0n,numbers=0n;const all=[];
 rows.forEach((row,r)=>[...row].forEach((v,c)=>{if(v===".")dots|=bit(r,c);else if(v!=="_"){numbers|=bit(r,c);all.push([r,c,Number(v)]);}}));
 const options=all.map(([r,c,n])=>{
  const found=new Set();
  for(let s=0;s<n;s++)for(const down of [false,true]){
   const from=down?r-s:c-s;if(from<0||from+n>(down?height:width))continue;
   let line=0n;for(let k=0;k<n;k++)line|=down?bit(from+k,c):bit(r,from+k);
   if(!(line&numbers&~bit(r,c)))found.add(line);
  }
  return [...found];
 });
 let count=0;
 const search=(open,used)=>{
  if(count>1)return;
  open=open.map(lines=>lines.filter(line=>!(line&used)));
  if(open.some(lines=>!lines.length))return;
  let reach=used;for(const lines of open)for(const line of lines)reach|=line;
  if(dots&~reach)return;
  if(!open.length){count++;return;}
  let at=0;open.forEach((lines,i)=>{if(lines.length<open[at].length)at=i;});
  const rest=open.filter((_,i)=>i!==at);
  for(const line of open[at])search(rest,used|line);
 };
 search(options,0n);return count;
}

test("every packaged puzzle is well formed and has exactly one solution",()=>{
 assert.equal(levels.length,689);
 assert.equal(new Set(levels.map(l=>l.id)).size,levels.length);
 const shape={small:[6,9],medium:[7,10],large:[8,11],extraordinary:[8,11]};
 for(const {size,id,name,rows} of levels){
  assert.ok(shape[size],id);assert.match(id,/^[0-9a-f]{12}$/);assert.ok(name,id);
  assert.equal(rows.length,shape[size][1],id);
  for(const row of rows){assert.equal(row.length,shape[size][0],id);assert.match(row,/^[1-9._]+$/,id);}
  assert.equal(solutions(rows),1,id);
 }
});

test("the practice boards can be solved",()=>{
 const page=read(java+"feature/puzzles/PuzzlePage.kt");
 const lessons=[...page.matchAll(/PuzzleLevel\("lesson-\d","lesson","\d",listOf\(([^)]*)\)\)/g)].map(m=>[...m[1].matchAll(/"([^"]+)"/g)].map(x=>x[1]));
 assert.equal(lessons.length,5);
 for(const rows of lessons)assert.ok(solutions(rows)>=1,rows.join("/"));
});

test("Brain states the real number of puzzles in each size",()=>{
 const text=JSON.parse(read("contracts/aksara-brain.json")).knowledge.find(s=>s.id==="games").text;
 const of=size=>levels.filter(l=>l.size===size).length;
 assert.ok(text.includes(`${levels.length} puzzle: Kecil ${of("small")}, Sederhana ${of("medium")}, Besar ${of("large")} dan Luar biasa ${of("extraordinary")}`));
});

test("the game works without the Internet and its licence is packaged",()=>{
 for(const file of fs.readdirSync(path.join(root,java+"feature/puzzles")))
  assert.doesNotMatch(read(java+"feature/puzzles/"+file),/okhttp|SharedHttp|HttpURLConnection|WebView/,file);
 assert.match(read(app+"assets/licenses/ordinary-puzzles-MIT.txt"),/Copyright \(c\) 2019 Matteo Mazzarolo/);
});
