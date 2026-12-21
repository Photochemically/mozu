'use strict';
// Player-facing field summary. A successful replay requires receipts, actual units and a second identical export.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {compare}=require('../exterior/verify.cjs');
const expected=[
  ['probe:paper','minecraft:paper','PLAYER',1,0],
  ['probe:torch','minecraft:torch','BOX',3,20],
  ['probe:bread','minecraft:bread','PLAYER',1,40]
];
const live=g=>['WAITING','WRITING'].includes(g.state);
function inspect(first,last){
  compare(first,last);
  const prior=new Map(first.exteriorLoot.map(r=>[r.sample,r]));
  const results=[];
  for(const row of last.exteriorLoot){
    const grants=(row.deliveries||[]).filter(g=>g.key.startsWith('probe:'));
    if(!grants.length)continue;
    assert.deepEqual(grants.map(g=>[g.key,g.item,g.to,g.count,g.delay]),expected,'试验请求缺失、次序改变或内容不符');
    const previous=prior.get(row.sample)?.deliveries?.filter(g=>g.key.startsWith('probe:'));
    const stable=previous?.length===3 && !previous.some(live);
    const [paper,torch,bread]=grants;
    const stop=grants.slice(1).every(g=>g.state==='DETACHED'&&g.sent===0);
    const cancelled=paper.sent===1&&stop;
    const verified=grants.every(g=>g.proof==='READ_BACK');
    const earlyClose=paper.proof==='READ_BACK' && grants.slice(1).every(g=>g.proof==='MENU_CLOSED');
    const delivered=grants.every(g=>g.sent===g.count&&g.state==='PAID');
    const outcome=grants.some(live)?'waiting':!stable?'compareAgain':delivered?(verified?'delivered':'unproven'):cancelled?(earlyClose?'detached':'otherDetach'):'review';
    results.push({sample:row.sample,mode:row.mode,route:row.forgeScreen?'forge':'vanilla',outcome,
      paper:paper.sent,torch:torch.sent,bread:bread.sent,states:grants.map(g=>g.state),
      binding:grants.map(g=>g.proof??'LEGACY'),menuPath:row.menuPath??null,menuOwner:row.menuOwner??null,
      paid36:grants.reduce((s,g)=>s+g.unit36*g.sent,0),accounted36:grants.reduce((s,g)=>s+g.debit36,0)});
  }
  const gaps=[];
  if(!results.some(r=>r.outcome==='delivered'))gaps.push('fullDelivery');
  if(!results.some(r=>r.outcome==='detached'))gaps.push('earlyClose');
  if(!results.some(r=>r.route==='forge'&&r.outcome==='delivered'))gaps.push('forgeDelivery');
  if(!results.some(r=>r.mode==='SETTLE'&&r.outcome==='delivered'))gaps.push('settledDelivery');
  return {samples:results.length,results,gaps,needsReview:!results.length||
    results.some(r=>!['delivered','detached'].includes(r.outcome))};
}
if(require.main===module){
  try{
    assert.equal(process.argv.length,4,'用法 node probe.cjs 首开后.json 重载后.json');
    const out=inspect(...process.argv.slice(2).map(f=>JSON.parse(fs.readFileSync(f,'utf8').replace(/^\uFEFF/,''))));
    console.log(JSON.stringify(out,null,2));
    if(out.needsReview||out.gaps.length)process.exitCode=2;
  }catch(e){console.error(e.code==='ERR_ASSERTION'?e.message:'两份快照不完整或无法读取');process.exitCode=1}
}
module.exports={inspect};
