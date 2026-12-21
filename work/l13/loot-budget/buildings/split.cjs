'use strict';
// Four complete observations. Require one actual input and every resulting
// item through the same run, with a pause and a later quiet reload.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {verify}=require('./transit.cjs'),{inspect}=require('./arrivals.cjs');
const recipe=require('./split-pack/data/expedition_test/recipes/b4/trace_clay.json');
const root='minecraft:archaeology/trail_ruins_common';
function trial(a,b,c,d){
  const before=inspect(a,b),paid=inspect(b,c),later=inspect(c,d);
  const [first,frozen,received,final]=[a,b,c,d].map(row=>row.buildingDiscovery);
  const start=first.sideRewards?.receipts?.length||0,events=received.sideRewards?.receipts||[];
  const stop=frozen.sideRewards?.receipts?.length||0;
  const gaps=new Set(),steps=events.slice(start,stop);
  const batches=steps.filter(e=>e.action==='YIELD');
  const candidate=batches[0],sample=received.sideRewards?.samples?.[candidate?.sample-1];
  if(batches.length!==1||sample?.root!==root||sample?.items?.[candidate.slot]?.item!==recipe.ingredients[0].item
      ||candidate.motion.count!==1)gaps.add('needSingleClayBatch');
  const same=e=>candidate&&e.sample===candidate.sample&&e.slot===candidate.slot;
  if(events.slice(start).some(e=>!same(e)))gaps.add('otherTraffic');
  const feed=steps.some(e=>e.action==='FEED')?'BELT,FEED':'SAW';
  const route=verify(a,c,d,feed+',YIELD,SWITCH,REJOIN,EJECT,PICKUP');
  const branch=verify(b,c,d,'REJOIN,DIVERT,EJECT,PICKUP');
  for(const g of [...route.gaps,...branch.gaps])gaps.add(g);
  if(!frozen.batch?.paused||received.batch?.resumes!==frozen.batch?.resumes+1||!final.batch?.paused)
    gaps.add('needPauseResumeAndReload');
  if(later.newEvents||Object.keys(before.newGains).length)gaps.add('unexpectedReceipt');
  if(!events.slice(stop).some(e=>same(e)&&e.action==='DIVERT'&&e.motion.base>0))gaps.add('noActualSplit');
  const byRoot=paid.newGains[root],entries=route.deliveries.map(e=>[e.to,e.recipient,e.amount,e.source36]);
  if(route.matched!==7||route.source36!==36||byRoot?.known36!==36||byRoot?.pickup!==7
      ||byRoot?.unknown!==0||byRoot?.direct!==0)gaps.add('wrongTotal');
  for(const p of recipe.results){
    const group=route.deliveries.filter(e=>e.root===root&&e.from===recipe.ingredients[0].item&&e.to===p.item);
    if(group.reduce((n,e)=>n+e.amount,0)!==p.count)gaps.add('missingProduct');
  }
  return {entries,received:byRoot?.pickup||0,source36:byRoot?.known36||0,stable:route.stable,
    actors:new Set(route.deliveries.map(e=>e.recipient)).size,gaps:[...gaps]};
}
function split(folder){
  const [a,b,c,d]=['converted','split-belt','split-paid','split-reloaded'].map(n=>
    JSON.parse(fs.readFileSync(path.join(folder,n+'.json'),'utf8')));
  const summary=trial(a,b,c,d);
  assert.deepEqual(summary.gaps,[]);
  assert.deepEqual(summary.entries,[['minecraft:brick','player-2',1,5],
    ['minecraft:brick','player-1',3,15],['minecraft:flint','player-2',3,16]]);
  assert.equal(summary.actors,2);
  assert(verify(b,c,d,'DIVERT,REJOIN,PICKUP').gaps.includes('noLinkedRoute'));
  const fake=structuredClone(c);fake.buildingDiscovery.batch.resumes=b.buildingDiscovery.batch.resumes;
  assert(verify(a,fake,d,'FEED,REJOIN,DIVERT,PICKUP').gaps.includes('noResumeBoundary'));
  assert(trial(a,b,c,c).gaps.includes('needPauseResumeAndReload'));
  return summary;
}
if(require.main===module)try{
  const args=process.argv.slice(2);
  assert(args.length===1||args.length===4,'请输入合成样本目录，或开始、停带暂停、续办实收、重载四份快照');
  const summary=args.length===1?split(args[0]):trial(...args.map(file=>
    JSON.parse(fs.readFileSync(file,'utf8').replace(/^﻿/,''))));
  console.log(JSON.stringify(summary));if(summary.gaps.length)process.exitCode=2;
}catch(error){console.error(error.message);process.exitCode=1}
module.exports={trial,split};
