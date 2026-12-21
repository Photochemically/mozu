'use strict';
const fs=require('node:fs'),assert=require('node:assert/strict');
const {compare}=require('../exterior/verify.cjs'),{replay}=require('./receipts.cjs'),{check}=require('./route.cjs');

// One observation window. Never infer a connection between a bucket proof
// and a separate dough stack just because both appear in the same snapshot.
function verify(a,b,c,mode){
  assert(['split','water','both'].includes(mode),'选择 split、water 或 both');
  const delta=compare(a,b),later=compare(b,c);
  const before=a.buildingDiscovery,end=b.buildingDiscovery,last=c.buildingDiscovery;
  assert(before?.witnessed&&end?.witnessed&&last?.witnessed&&before.run===end.run&&last.run===end.run);
  const gaps=new Set(),rows=end.sideRewards,events=rows?.receipts||[];
  if(!last.batch?.paused)gaps.add('needPausedReload');
  if(delta.missingPending||later.missingPending||[delta,later].some(d=>d.after.discovery.session.needsReview))gaps.add('review');
  if(!require('node:util').isDeepStrictEqual(rows,last.sideRewards))gaps.add('changedAfterReload');
  const offset=before.sideRewards?.receipts?.length||0,added=events.slice(offset);
  if(added.some(e=>e.action==='REVIEW'))gaps.add('review');
  let split=[],dough;
  if(mode!=='water'){
    const drains=added.filter(e=>e.action==='DRAIN'&&e.targets);
    if(!drains.length)gaps.add('missingSplit');
    if(drains.some(e=>e.loads.some(id=>id<=offset)))gaps.add('splitStartedEarlier');
    if(drains.length){
      const all=replay(rows,end.host).result.ground.splits;
      split=all.slice(-drains.length);
      if(!split.some(e=>e.ordinary>0))gaps.add('needOrdinaryControl');
      for(const e of drains)for(const id of e.loads){
        const p=events[id-1];
        if([p,...(p.parts||[])].some(x=>!rows.samples[x.sample-1].items[x.slot].unit36))gaps.add('missingPrice');
      }
    }
  }
  if(mode!=='split'){
    const fills=added.filter(e=>e.water);
    if(fills.length!==1)gaps.add('missingDoughExchange');
    else{
      const mix=fills[0],output=mix.motion.into;
      if(mix.products[0].prior)gaps.add('needEmptyOutput');
      const pull=added.find(p=>p.branch===output&&p.action==='PULL'&&p.sample===mix.sample&&p.slot===mix.slot);
      const relay=pull&&added.find(e=>e.action==='RELAY'&&events[e.motion.from-1]===pull);
      const exit=relay&&added.find(e=>e.action==='EJECT'&&e.motion.from===relay.motion.into&&e.branch===relay.motion.into);
      if(!exit||!added.some(e=>e.action==='PICKUP'&&e.branch===exit.branch&&e.sample===mix.sample&&e.slot===mix.slot))
        gaps.add('missingLinkedPickup');
      const proof=check(a,b,'MILL,GRIND,PULL,RELAY,EJECT,BASIN,MIX,PULL,RELAY,EJECT,PICKUP');
      for(const issue of proof.gaps)gaps.add(issue);
      const source=rows.samples[mix.sample-1].items[mix.slot];
      if(proof.amount!==1||proof.deliveries[0]?.to!=='create:dough'||source.item!=='minecraft:wheat'
          ||!source.unit36||proof.value36>source.unit36||added.filter(e=>e.action==='MIX').length!==1)
        gaps.add('needSingleWheatRoute');
      dough={waterMb:mix.water.before-mix.water.left,returned:mix.water.returned,matched:proof.amount,source36:proof.value36};
    }
  }
  return {mode,split,dough,gaps:[...gaps]};
}
if(require.main===module)try{
  const [mode,...args]=process.argv.slice(2);
  assert(args.length===3,'请输入模式和开始、实收、重载三份完整快照');
  const result=verify(...args.map(p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^\uFEFF/,''))),mode);
  console.log(JSON.stringify(result,null,2));if(result.gaps.length)process.exitCode=2;
}catch(err){console.error(err.code==='ERR_ASSERTION'?err.message:'快照读取或字段错误');process.exitCode=1}
module.exports={verify};
