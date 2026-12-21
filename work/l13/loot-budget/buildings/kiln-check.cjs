'use strict';
// Compare a single two-press trial across unload, payout and a paused reload.
// No coordinates, private save tags, player identities or server log needed.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {isDeepStrictEqual:same}=require('node:util');
const {compare}=require('../exterior/verify.cjs'),{replay}=require('./receipts.cjs'),{trace}=require('./route.cjs');
function verify(a,b,c,d,mode='both'){
  assert(['both','slot'].includes(mode),'选择 both 或 slot');
  const gaps=new Set(),[start,middle,end,last]=[a,b,c,d].map(x=>x.buildingDiscovery);
  assert([start,middle,end,last].every(x=>x?.witnessed&&x.run===end.run&&x.host===end.host),'必须使用同一调查');
  for(const pair of [[a,b],[b,c],[c,d]]){
    const v=compare(...pair);
    if(v.missingPending||v.after.discovery.session.needsReview)gaps.add('review');
  }
  if(!middle.batch?.paused||!last.batch?.paused)gaps.add('needPausedReload');
  if(end.batch?.resumes!==middle.batch.resumes+1)gaps.add('needOneResume');
  if(!same(end.sideRewards,last.sideRewards))gaps.add('changedAfterReload');
  const snapshots=[start,middle,end].map(x=>replay(x.sideRewards,x.host).result.ground);
  const [base,parked,paid]=snapshots,rows=end.sideRewards,list=rows?.receipts||[];
  const offset=start.sideRewards?.receipts?.length||0,cut=middle.sideRewards?.receipts?.length||0;
  const early=list.slice(offset,cut),late=list.slice(cut);
  if(list.slice(offset).some(e=>['REVIEW','QUEUE_GAP'].includes(e.action)))gaps.add('review');
  function difference(g){
    return Object.fromEntries(Object.entries(g.fluid).map(([k,v])=>[k,v-base.fluid[k]]));
  }
  const during=difference(parked),after=difference(paid);
  const expected={lavaMb:200,buckets:1,spent36000:7200,device36000:3600,player36000:3600,pending36000:0,review36000:0};
  if(!same(during,expected)||!same(after,{...expected,device36000:0,player36000:7200}))gaps.add('wrongCostSplit');
  const mixes=early.filter(e=>e.action==='MIX'),[one,two]=mixes;
  const clay=one&&rows.samples[one.sample-1].items[one.slot];
  const press='create:compacting/andesite_from_flint';
  const linked=e=>e.sample===two.sample&&e.slot===two.slot&&e.branch===two.motion.into;
  let source36;
  if(mixes.length!==2||one.lava?.recipe!==press||two.lava?.recipe!==press||one.lava.previous!==0||
      two.lava.previous!==one.motion.into||one.products[0].prior||two.products[0].prior!==one.motion.into||
      clay?.item!=='minecraft:clay'||clay.count!==1||!clay.unit36||two.sample!==one.sample||two.slot!==one.slot||
      !early.some(e=>e.action==='YIELD'&&e.sample===one.sample&&e.slot===one.slot))gaps.add('needClayAndTwoPresses');
  else{
    source36=clay.unit36;
    const pull=early.find(e=>e.action==='PULL'&&linked(e)&&e.intake?.before===2);
    const hand=early.find(e=>e.action==='COLLECT'&&linked(e)&&e.amount===1);
    const join=late.find(e=>e.action==='RESLOT'&&linked(e)&&e.loads.length===1&&list[e.loads[0]-1]===pull);
    const back=late.find(e=>e.action==='RELAY'&&linked(e)&&list[e.motion.from-1]===pull);
    if(!pull||!hand||!join||!back||list.indexOf(join)>list.indexOf(back))gaps.add('missingRestoredSlot');
    const pickup=back&&late.find(e=>e.action==='PICKUP'&&e.branch===back.motion.into&&e.sample===two.sample&&e.slot===two.slot);
    if(!pickup||pickup.actor!==hand?.actor)gaps.add('needSamePlayer');
  }
  const restored=paid.restoredSlots-parked.restoredSlots,reloaded=paid.reloaded-parked.reloaded;
  const path='SAW,YIELD,BASIN,MIX,PULL,RESLOT,RELAY,'+(mode==='both'?'RELOAD,':'')+'EJECT,PICKUP';
  const proof=trace(rows,end.host,offset,path);
  const part=trace(middle.sideRewards,middle.host,offset,'SAW,YIELD,BASIN,MIX,COLLECT');
  if(proof.amount!==1||part.amount!==1||proof.unpriced||part.unpriced||proof.value36+part.value36!==source36||
      proof.deliveries[0]?.to!=='minecraft:andesite'||part.deliveries[0]?.to!=='minecraft:andesite')gaps.add('needLinkedPayout');
  if(mode==='both'&&!reloaded)gaps.add('needChunkReload');
  return {mode,during,after,restored,reloaded,source36,gaps:[...gaps]};
}
if(require.main===module)try{
  const [mode,...args]=process.argv.slice(2);
  assert(args.length===4,'请输入模式和开始、停机重载、收取、再次重载四份完整快照');
  const result=verify(...args.map(p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^﻿/,''))),mode);
  console.log(JSON.stringify(result,null,2));if(result.gaps.length)process.exitCode=2;
}catch(err){console.error(err.code==='ERR_ASSERTION'?err.message:'快照读取或字段错误');process.exitCode=1}
module.exports={verify};
