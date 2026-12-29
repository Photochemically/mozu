'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {paint}=require('./limbo-turntable.cjs');
function catalog(markdown){
  let section;
  const entries=[];
  for(const line of markdown.split(/\r?\n/)){
    if(line.startsWith('## '))section=line.slice(3);
    if(!/^\|[A-F]\d+\|/.test(line))continue;
    const [,id,name,note]=line.split('|');
    assert(section&&section.startsWith(id[0])&&name&&note);
    entries.push({section,id,name,note});
  }
  assert.equal(entries.length,new Set(entries.map(x=>x.id)).size);
  return entries;
}
const views={
  A1:{'展翅':'MOTH0'},A2:{'摇铃':'HART0'},A3:{'显形':'GUEST0'},
  A4:{'抬手':'KNOCK0','敲门':'KNOCK1'},
  A5:{'覆面':'MIRROR0','分开':'MIRROR1','摘面':'MIRROR2','露眼':'MIRROR3'},
  A6:{'左':'BORROWER0','中':'BORROWER1','右':'BORROWER2'},
  A7:{'初校':'READER0','折页':'READER1','终审':'ECHO2','逆读':'SEAL2','落笔':'STRIKE3','镜影':'REFLECTION0'},
  B1:{'车灯':'TRAIN0'}
};
function build(out){
  const names=catalog(fs.readFileSync(path.join(__dirname,'../LIMBO_NAMES.md'),'utf8'));
  const raw=JSON.parse(fs.readFileSync(path.join(__dirname,'../exchange/build/limbo-poses.json'),'utf8'));
  const poses={};
  for(const [id,group] of Object.entries(views)){
    assert(names.some(r=>r.id===id));
    for(const v of Object.values(group)){
      const seq=raw[v];
      assert.equal(seq.length,32);
      assert(seq.every(f=>f.length&&f.every(p=>p.length===13&&p.every(Number.isFinite))));
      poses[v]=seq;
    }
  }
  const page=fs.readFileSync(path.join(__dirname,'limbo-gallery.html'),'utf8')
    .replace('/* GEOMETRY */',()=>paint.toString())
    .replace('/* DATA */',()=>JSON.stringify({names,poses,views}).replaceAll('<','\\u003c'));
  fs.writeFileSync(out,page,{encoding:'utf8',flag:'wx'});
  console.log('Models',Object.keys(views).length,'views',Object.keys(poses).length,'names',names.length);
}
if(require.main===module){
  assert(process.argv[2]?.endsWith('.html'),'Pass a fresh output HTML path for the local preview');
  build(process.argv[2]);
}
module.exports={views,catalog};
