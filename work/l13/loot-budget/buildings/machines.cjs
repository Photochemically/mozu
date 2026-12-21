'use strict';
// Real observations may include a random extra flour, seeds or clay ball.
// Require both machines in one session, an actual pause and a quiet reload.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {verify}=require('./transit.cjs'),{inspect}=require('./arrivals.cjs');
const root='minecraft:archaeology/trail_ruins_common';
function trial(a,b,c,d){
  const first=inspect(a,b),next=inspect(b,c),later=inspect(c,d);
  const gaps=new Set(),[before,paused,paid,final]=[a,b,c,d].map(x=>x.buildingDiscovery);
  const length=x=>x.sideRewards?.receipts?.length||0;
  const events=paid.sideRewards?.receipts||[],steps=events.slice(length(before),length(paused));
  const find=(item,action)=>steps.filter(e=>e.action===action&&paid.sideRewards.samples[e.sample-1].root===root
    &&paid.sideRewards.samples[e.sample-1].items[e.slot].item===item);
  const flour=find('minecraft:wheat','GRIND'),clay=find('minecraft:clay','YIELD');
  function check(rows,route,from,valid){
    const proof=verify(a,c,d,route);
    for(const g of proof.gaps)gaps.add(g);
    if(rows.length!==1||rows[0].motion.count!==1||rows[0].motion.base!==0){gaps.add('input:'+from);return []}
    const batch=rows[0],expected={},actual={};
    for(const p of batch.products)expected[p.item]=(expected[p.item]||0)+p.count;
    for(const p of proof.deliveries){
      if(p.from!==from||p.root!==root||!p.recipient.startsWith('player-'))gaps.add('unrelated:'+from);
      actual[p.to]=(actual[p.to]||0)+p.amount;
    }
    if(!valid(expected)||!require('node:util').isDeepStrictEqual(actual,expected)
       ||proof.source36!==36)gaps.add('products:'+from);
    return proof.deliveries;
  }
  const mill=check(flour,'MILL,GRIND,RESUME_MILL,COLLECT','minecraft:wheat',q=>
    [1,3].includes(q['create:wheat_flour'])&&[0,1].includes(q['minecraft:wheat_seeds']||0)
      &&Object.keys(q).every(k=>['create:wheat_flour','minecraft:wheat_seeds'].includes(k)));
  const crusher=check(clay,'CRUSH,YIELD,EJECT,PICKUP','minecraft:clay',q=>
    [3,4].includes(q['minecraft:clay_ball'])&&Object.keys(q).length===1);
  if(!paused.batch?.paused||paid.batch?.resumes!==paused.batch.resumes+1||!final.batch?.paused)
    gaps.add('needPauseResumeAndReload');
  if(first.newGains[root]?.known36!==36||next.newGains[root]?.known36!==36||
     first.newGains[root]?.unknown||next.newGains[root]?.unknown||later.newEvents)gaps.add('incorrectGains');
  const after=events.slice(length(paused));
  // A same-value pickup by a different sample cannot stand in for the
  // actual crusher payment, or for recovery of each occupied mill slot.
  const exact=(e,batch)=>e.sample===batch.sample&&e.slot===batch.slot;
  if(clay.length===1){
    if(clay[0].products.some((_,i)=>!steps.some(e=>exact(e,clay[0])&&e.action==='PICKUP'
        &&e.branch===clay[0].motion.into+4096*i))
        ||after.some(e=>exact(e,clay[0])))gaps.add('lateCrusher');
  }
  if(flour.length===1){
    const batch=flour[0];
    for(const [i,product] of batch.products.entries()){
      const id=batch.motion.into+4096*i;
      const chain=after.filter(e=>exact(e,batch)&&e.branch===id);
      if(chain.length!==2||chain[0].action!=='RESUME_MILL'||chain[0].motion.from!==id
         ||chain[1].action!=='COLLECT'||chain[1].amount!==product.count)gaps.add('millSlot');
    }
  }
  if(!steps.some(e=>e.action==='PICKUP')||!after.some(e=>e.action==='RESUME_MILL')
     ||!after.some(e=>e.action==='COLLECT')||steps.some(e=>e.action==='COLLECT'||e.action==='RESUME_MILL')
     ||next.arrivals?.outstanding||later.arrivals?.outstanding)gaps.add('unfinished');
  return {mill,crusher,gaps:[...gaps]};
}
const read=p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^﻿/,''));
function fixture(dir){
  const [a,b,c,d]=['split-reloaded','machine-paused','machine-paid','machine-reloaded'].map(x=>read(path.join(dir,x+'.json')));
  const result=trial(a,b,c,d);assert.deepEqual(result.gaps,[]);
  assert.equal(result.mill.length,2);assert.equal(result.crusher.length,1);
  assert.notEqual(result.mill[0].recipient,result.crusher[0].recipient);
  assert.deepEqual(result.mill.map(x=>x.source36),[27,9]);
  const changed=structuredClone(b);changed.buildingDiscovery.batch.paused=false;
  assert(trial(a,changed,c,d).gaps.includes('needPauseResumeAndReload'));
  const fake=[c,d].map(x=>structuredClone(x));
  for(const frame of fake)for(const e of frame.buildingDiscovery.sideRewards.receipts)
    if(e.action==='RESUME_MILL')e.action='REJOIN';
  const gaps=trial(a,b,...fake).gaps;
  assert(gaps.includes('noLinkedRoute')&&gaps.includes('millSlot'));
  return result;
}
if(require.main===module)try{
  const args=process.argv.slice(2);
  assert([1,4].includes(args.length),'请输入样本目录，或开始、停机暂停、续办实收、重载四份快照');
  const result=args.length===1?fixture(args[0]):trial(...args.map(read));
  console.log(JSON.stringify(result));if(result.gaps.length)process.exitCode=2;
}catch(error){console.error(error.message);process.exitCode=1}
module.exports={trial,fixture};
