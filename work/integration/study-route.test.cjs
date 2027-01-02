'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {assemble}=require('./build.cjs'),config=require('./config.json'),{plain}=require('./guide.cjs');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const built=assemble();
test('the existing high-tier page explains urgent reserves without an extra page or a new grant',()=>{
  const page=b=>b.book.pages.map(plain).find(p=>p.startsWith('三条高阶路线\n'));
  const off=id=>assemble({...config,modules:{...config.modules,[id]:false}});
  assert.match(page(built),/任选一条[\s\S]*\/mozu path master\n下一步，急修先留料。/);
  for(const id of ['field_start','set_service'])assert.doesNotMatch(page(off(id)),/急修先留料/);
  const lines=page(built).split('\n').reduce((n,v)=>n+Math.max(1,Math.ceil([...v].reduce((s,c)=>s+(c.charCodeAt(0)<128?6:10),0)/110)),0);
  assert(lines<=14,page(built));
});
test('same materials snapshot drives the bill, the next bench and the industrial comparison',()=>{
  const forge=java('ForgeDesk'),src=java('SourceProbe'),probe=java('MasterProbe');
  assert.match(forge,/StudyCare\.read\(p,covered\)[\s\S]*read\(p,priority\)/);
  assert.match(forge,/SourceProbe\.ore\(p,q\.priority\(\)\.exclude\(used\)\)[\s\S]*StudyRoute\.allocate\(ore,gaps\)\.remaining\(\)[\s\S]*SourceProbe\.price\([^\n]+order,ore\)/);
  assert.match(src,/MasterDesk\.additional[\s\S]*order,budget\.ore\(\)/);
  assert.match(probe,/care\.exclude\(committed\)[\s\S]*MasterPlan\.remaining\(blocked,id,[\s\S]*held\.merge/);
  assert.match(probe,/WEAVE_BASE\|\|m==COMPACT_BASE[\s\S]*MidProbe\.valid\(p,m==WEAVE_BASE\?MidRecipe\.FABRIC:MidRecipe\.PRESS\)/);
  assert.match(java('MidCounter'),/total-stock.care\(\).urgent\(\).getOrDefault\(id,0\)/);
  const files=['StudyCare','StudyRoute','StudyView','MasterDesk','MasterProbe','SourceProbe'].map(java).join('\n');
  assert.doesNotMatch(files,/\.getChunk\(|\.award\(|\.setItem\(|\.shrink\(|\.grow\(|\.openMenu\(|RUN_COMMAND|PlayerTickEvent|\.getCapability\(/);
});
test('stable recipes, industrial prices, achievements, tips data and rewards since 0.90',()=>{
  const previous=require('../../outputs/联动试用版-v0.90.0/文件清单.json').files;
  assert.equal(built.files.size,previous.length);
  const diff=previous.filter(f=>crypto.createHash('sha256').update(require('./asset-history.cjs').withLegacyToast(built,f.path)).digest('hex')!==f.sha256);
  assert.deepEqual(diff.map(f=>path.basename(f.path)).sort(),['expedition_guide.js','expedition_items.js','expedition_jei.js','expedition_tooltips.js']);
});
