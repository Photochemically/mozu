'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs');
const {isDeepStrictEqual:same}=require('node:util');
const {compare}=require('../exterior/verify.cjs'),{replay}=require('./receipts.cjs');
const {trace}=require('./route.cjs');

// Keep per-run observations separate. An unrelated delivery or a second
// machine resuming somewhere else is never proof of this recipe's inputs.
function verify(a,b,c,d,mode){
  assert(['hopper','restart','unload','engineering'].includes(mode),'选择 hopper、restart、unload 或 engineering');
  const [start,parked,paid,last]=[a,b,c,d].map(x=>x.buildingDiscovery),gaps=new Set();
  assert([start,parked,paid,last].every(x=>x?.witnessed&&x.run===start.run&&x.host===start.host&&x.batch),'需要同一调查的完整快照');
  for(const pair of [[a,b],[b,c],[c,d]]){
    const check=compare(...pair);
    if(check.missingPending||check.after.discovery.session.needsReview)gaps.add('review');
  }
  const reload=mode!=='unload';
  if(!!parked.batch.paused!==reload||paid.batch.paused||paid.batch.resumes!==parked.batch.resumes+(reload?1:0))
    gaps.add('boundary');
  if(!last.batch.paused||paid.batch.resumes!==last.batch.resumes||!same(paid.sideRewards,last.sideRewards))
    gaps.add('changedAfterReload');
  const first=start.sideRewards?.receipts?.length||0,mid=parked.sideRewards?.receipts?.length||0;
  const rows=paid.sideRewards,all=rows?.receipts||[],old=all.slice(first,mid),active=all.slice(mid);
  const [origin,half,final]=[start,parked,paid].map(x=>replay(x.sideRewards,x.host).result);
  if(all.slice(first).some(e=>['QUEUE_GAP','REVIEW'].includes(e.action)))gaps.add('review');
  const by=(xs,key)=>xs.filter(e=>e.action===key);
  if(mode==='hopper'){
    const resumed=by(active,'RESLOT').filter(x=>x.delivered);
    const done=by(active,'DRAIN');
    const r=resumed[0],e=done[0];
    const ticket=r?.loads?.[0],source=ticket&&all[ticket-1];
    if(resumed.length!==1||done.length!==1||r.loads.length!==1||!old.includes(source)||source.action!=='HOPPER'
        ||source.amount!==1||r.ordinary!==2||r.left!==2||!same(r.delivered,[1])
        ||!same(e.loads,r.loads)||all.indexOf(r)>=all.indexOf(e)||e.intake.before!==3)gaps.add('partialLink');
    if(half.ground.device36-origin.ground.device36!==36||final.ground.device36!==half.ground.device36
        ||origin.known36!==half.known36||origin.known36!==final.known36
        ||final.ground.drained-half.ground.drained!==1||final.ground.ordinaryDrained-half.ground.ordinaryDrained!==2)
        gaps.add('amount');
    if(trace(rows,paid.host,first,'HOPPER,RESLOT,DRAIN').amount!==1)gaps.add('notDelivered');
    return {mode,already:r?.delivered,left:r?.left,targets:e?.targets??(e?[e.intake.before]:[]),gaps:[...gaps]};
  }
  const xs=by(old,'MIX'),ys=by(active,'MIX'),one=xs[0],two=ys[0];
  const kind='expedition_test:b4/trace_blend';
  const restored=by(active,reload?'RESUME_BASIN':'RELOAD');
  let volumes;
  if(xs.length!==1||ys.length!==1||one.supply?.recipe!==kind||two.supply?.recipe!==kind)gaps.add('needTwoBlends');
  else{
    const clay=rows.samples[one.sample-1].items[one.slot];
    const only=(row,name)=>row.supply.doses.find(x=>x.fluid==='minecraft:'+name);
    const lava=only(one,'lava'),water=only(one,'water'),back=only(two,'lava'),other=only(two,'water');
    volumes={water:water.before,topUp:back.pipedIn,secondHand:back.handUsed,secondPipe:back.pipeUsed,
      remainingLava:back.left,remainingWater:other.left};
    if(lava.returned!=='minecraft:bucket'||water.pipedIn!==water.before||water.before<500||
        !back.restored||!other.restored||back.pipedIn!==100||other.pipedIn!==0||
        back.previous!==one.motion.into||other.previous!==one.motion.into)gaps.add('missingTankWitness');
    if(mode==='engineering'&&(water.ieIn!==water.before||water.ieUsed!==250||other.ieUsed!==250
        ||back.ieIn!==100||back.ieUsed!==10))gaps.add('engineeringNotProven');
    const renewed=id=>restored.find(p=>p.motion.from===id)?.motion.into;
    if(one.products[0].prior||!two.products[0].prior||two.products[0].prior!==renewed(one.motion.into)
        ||one.inputs.length!==two.inputs.length||
        !one.inputs.every(x=>two.inputs.some(y=>renewed(x.bundle)===y.bundle&&x.units===y.units)))gaps.add('machineContinuity');
    const collected=by(active,'COLLECT');
    if(clay.item!=='minecraft:clay'||clay.count!==1||clay.unit36!==36||one.sample!==two.sample||one.slot!==two.slot
        ||collected.length!==1||collected[0].branch!==two.motion.into||collected[0].amount!==2)
        gaps.add('missingSource');
    const route=trace(rows,paid.host,first,'SAW,YIELD,BASIN,'+(reload?'RESUME_BASIN':'RELOAD')+',MIX,COLLECT');
    if(route.value36!==36||route.amount!==2||route.deliveries[0]?.to!=='minecraft:andesite')gaps.add('unlinked');
  }
  const g=final.ground,h=half.ground,o=origin.ground;
  if(final.known36-origin.known36!==36||half.known36!==origin.known36
      ||h.fluid.pending36000-o.fluid.pending36000!==3600||g.fluid.pending36000!==o.fluid.pending36000
      ||g.fluid.spent36000-o.fluid.spent36000!==7200||g.fluid.player36000-o.fluid.player36000!==7200
      ||g.fluid.buckets-o.fluid.buckets!==1||g.waterMb-o.waterMb!==500||g.returnedBuckets!==o.returnedBuckets
      ||g.supply.pipeUsed-o.supply.pipeUsed!==510||g.supply.handUsed-o.supply.handUsed!==190)gaps.add('incorrectTotals');
  const ieUsed=g.supply.ieUsed-o.supply.ieUsed;
  if(mode==='engineering'?ieUsed!==510:ieUsed!==0)gaps.add('wrongSuppliers');
  return {mode,volumes,ieUsed,gaps:[...gaps]};
}
if(require.main===module)try{
  const [mode,...paths]=process.argv.slice(2);
  assert(paths.length===4,'请输入模式和开始、中断、实收、重载四份快照');
  const result=verify(...paths.map(p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^﻿/,''))),mode);
  console.log(JSON.stringify(result,null,2));if(result.gaps.length)process.exitCode=2;
}catch(err){console.error(err.code==='ERR_ASSERTION'?err.message:'快照读取或字段错误');process.exitCode=1}
module.exports={verify};
