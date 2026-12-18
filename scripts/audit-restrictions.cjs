#!/usr/bin/env node
// Read-only lexical inventory; matches are review candidates, not confirmed defects.
const fs = require('node:fs');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const root = execFileSync('git',['rev-parse','--show-toplevel'],{encoding:'utf8'}).trim();
const tracked = execFileSync('git',['ls-files','-z'],{cwd:root,encoding:'utf8',maxBuffer:64*1024*1024}).split('\0').filter(Boolean);
const source = /\.(?:kt|kts|java|js|mjs|cjs|ts|tsx|py|rs|go|sh|c|cc|cpp|h|hpp|gradle)$/i;
const patterns = {
  regex: /\b(?:Regex|RegExp)\s*\(|\.(?:toRegex|match|matchAll|test|exec|matches|matchEntire|containsMatchIn)\s*\(/,
  regexLiteralCandidate: /(?:[=(,:!]\s*\/(?![/*])|\breturn\s+\/(?![/*]))/,
  limits: /\b(?:withTimeout(?:OrNull)?|callTimeout|readTimeout|connectTimeout|coerceIn|coerceAtMost|MAX_[A-Z_]+|maxTokens|max_tokens|limitBytes)\b/,
  admission: /\b(?:require|check|assert|throw|return\s+null|return\s+false)\b/,
  policy: /\b(?:allowlist|denylist|whitelist|blacklist|supported|unsupported|capability|consent|approval|permission|quota|safe\w*|unsafe\w*|privacy|private|protected\w*|sensitive\w*|deny\w*|block\w*|restrict\w*)\b/i,
  keyword: /\b(?:keyword\w*|trigger\w*|intent\w*|eligible\w*|admi(?:t|ssion)\w*)\b/i,
  truncation: /\.(?:take|takeLast|slice|substring|subSequence|drop|limit|coerceAtLeast|coerceAtMost)\s*\(|\b(?:max[_A-Z]*|limit[_A-Z]*|budget[_A-Z]*)\s*[:=]/
};
const counts = Object.fromEntries(Object.keys(patterns).map(k=>[k,0]));
const candidates = [], failures = [];
const areas = {};
function area(file) {
  if (file.startsWith('android-native/app/src/main/')) return 'Android runtime';
  if (file.startsWith('android-native/app/src/')) return 'Android other source/tests';
  if (file.startsWith('gateway/')) return 'Gateway';
  return file.split('/')[0];
}
let scanned = 0, lines = 0, eligible = 0;
for (const file of tracked) {
  if (!source.test(file)) continue;
  eligible++;
  const stats = areas[area(file)] ??= {eligible:0,scanned:0,lines:0,counts:Object.fromEntries(Object.keys(patterns).map(k=>[k,0]))};
  stats.eligible++;
  try {
    const full = path.join(root,file);
    if (!fs.lstatSync(full).isFile()) throw new Error('not a regular file');
    const rows = fs.readFileSync(full,'utf8').split(/\r?\n/);
    scanned++; lines += rows.length; stats.scanned++; stats.lines += rows.length;
    rows.forEach((line,i)=>{
      const categories = Object.keys(patterns).filter(k=>patterns[k].test(line));
      if (!categories.length) return;
      categories.forEach(k=>{counts[k]++;stats.counts[k]++;});
      // Do not copy potentially sensitive literals into a report.
      candidates.push({file,line:i+1,categories});
    });
  } catch (e) { failures.push({file,error:e.code||'unreadable'}); }
}
const report = {scope:'tracked source files; lexical candidates only',revision:execFileSync('git',['rev-parse','HEAD'],{cwd:root,encoding:'utf8'}).trim(),tracked:tracked.length,eligible,scanned,lines,counts,areas,failures,candidates};
process.stdout.write(JSON.stringify(report,null,2)+'\n');
if(failures.length) process.exitCode=1;
