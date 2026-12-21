'use strict';
// Four independent source lines. Require real transfers and conservation both
// before and after a reload, without asking for inventory dumps or entity ids.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {check}=require('./route.cjs'),{replay}=require('./receipts.cjs');
function trial(start,end,reload){
  const gaps=new Set();
  const rows=end.buildingDiscovery.sideRewards,events=rows.receipts;
  const n=start.buildingDiscovery.sideRewards?.receipts?.length||0,actions=events.slice(n);
  const after=reload.buildingDiscovery;
  if(end.buildingDiscovery.run!==after.run||end.buildingDiscovery.host!==after.host
      ||!after.witnessed||!after.batch?.paused)gaps.add('needSameRunPausedReload');
  assert.deepEqual(rows,after.sideRewards,'重载后来源或收据改变');
  const result=replay(rows,end.buildingDiscovery.host).result;
  const moves=type=>actions.filter(x=>x.action===type);
  if(moves('JOIN').length!==2||moves('BASIN').length!==2||moves('MIX').length!==2
     ||moves('DROP').length!==4||moves('DRAW_IE').length!==1||moves('DRAW_CREATE').length!==1
     ||moves('DRAIN').length!==1||moves('PULL').length!==1||moves('HOPPER').length!==1
     ||moves('PICKUP').length!==1||actions.length!==16)gaps.add('unexpectedSteps');
  const loads=moves('DRAIN')[0];
  if(loads?.ordinary!==2||loads?.loads.length!==2||loads.loads.some(id=>id<=n))gaps.add('needMixedHopperSlot');
  const sources=new Map();
  let expected=0;
  for(const e of moves('DROP')){
    const p=rows.samples[e.sample-1].items[e.slot];
    if(e.slot!==0||p.count!==1||!p.unit36)gaps.add('unknownInput');
    expected+=p.unit36;sources.set(e.sample+'/'+e.slot,p.item);
    const cost=result.attribution?.[e.sample+'/'+e.slot];
    if(!cost||cost.player36+cost.device36!==p.unit36)gaps.add('originChanged');
  }
  if([...sources.values()].sort().join()!=='minecraft:blue_dye,minecraft:blue_dye,minecraft:white_dye,minecraft:white_dye')
    gaps.add('wrongMaterials');
  const prove=(steps,amount)=>{
    const p=check(start,end,steps);
    if(p.amount!==amount||p.deliveries.some(d=>d.to!=='minecraft:light_blue_dye'))gaps.add('missing:'+steps);
    p.gaps.forEach(g=>gaps.add(g));
    return p.value36;
  };
  const device=prove('JOIN,MIX,DRAIN',2),player=prove('JOIN,MIX,DRAW_CREATE,PICKUP',2);
  const landed=prove('JOIN,MIX,DRAW_IE,HOPPER,DRAIN',1),pulled=prove('JOIN,MIX,PULL,DRAIN',1);
  if(landed+pulled!==device)gaps.add('deviceSplitMismatch');
  if(device+player!==expected)gaps.add('costMismatch');
  return {expected36:expected,device36:device,player36:player,gaps:[...gaps]};
}
if(require.main===module){
  const args=process.argv.slice(2);
  assert([1,3].includes(args.length),'输入离线目录或开始、实收、暂停重载三份快照');
  const paths=args.length===1?['split-reloaded','freight-paid','freight-reloaded'].map(p=>path.join(args[0],p+'.json')):args;
  const a=paths.map(p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^﻿/,'')));
  const result=trial(...a);
  console.log(JSON.stringify(result));
  if(result.gaps.length)process.exitCode=2;
  if(args.length===1){
    const bad=structuredClone(a);
    for(const d of bad.slice(1))d.buildingDiscovery.sideRewards.receipts.find(e=>e.action==='DRAIN').loads.reverse();
    assert.throws(()=>trial(...bad));
  }
}
module.exports={trial};
