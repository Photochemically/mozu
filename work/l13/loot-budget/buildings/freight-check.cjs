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
function flow(start,end,reload){
  const d=end.buildingDiscovery,rows=d.sideRewards,n=start.buildingDiscovery.sideRewards.receipts.length;
  assert.equal(d.run,reload.buildingDiscovery.run);
  assert(reload.buildingDiscovery.batch?.paused&&reload.buildingDiscovery.witnessed);
  assert.deepEqual(rows,reload.buildingDiscovery.sideRewards);
  const delta=rows.receipts.slice(n);
  assert.equal(delta.map(e=>e.action).join(','),'DROP,MILL,GRIND,PULL,RELAY,EJECT,BASIN,MIX,PULL,RELAY,EJECT,PICKUP,DROP,HOPPER,DRAIN');
  const before=replay(start.buildingDiscovery.sideRewards,d.host).result.ground;
  const result=replay(rows,d.host).result,g=result.ground;
  const flour=rows.samples[delta[0].sample-1].items[0],clay=rows.samples[delta.at(-3).sample-1].items[0];
  assert(flour.item==='minecraft:wheat'&&flour.unit36>0&&clay.item==='minecraft:clay'&&clay.unit36>0);
  assert.deepEqual([g.waterMb-before.waterMb,g.returnedBuckets-before.returnedBuckets,g.relayed-before.relayed],[1000,1,2]);
  assert.deepEqual(g.splits.at(-1),{tracked:1,ordinary:2,targets:[{count:1,min:0,max:1},{count:2,min:0,max:1}]});
  const proof=check(start,end,'MILL,GRIND,PULL,RELAY,EJECT,BASIN,MIX,PULL,RELAY,EJECT,PICKUP');
  assert.deepEqual(proof.gaps,[]);assert.equal(proof.amount,1);assert.equal(proof.deliveries[0].to,'create:dough');
  assert.equal(proof.value36,flour.unit36);
  const a=result.attribution[delta[0].sample+'/0'];
  assert.equal(a.player36,flour.unit36);assert.equal(a.device36,0);
  assert.equal(g.device36-before.device36,clay.unit36);
  assert.equal(check(start,end,'HOPPER,DRAIN').value36,clay.unit36);
  return {waterMb:1000,player36:proof.value36,device36:clay.unit36};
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
    const supply=require('./supply-check.cjs').verify;
    const series=key=>['paused','paid','reloaded'].map(p=>JSON.parse(fs.readFileSync(path.join(args[0],key+'-'+p+'.json'),'utf8')));
    const pump=series('pump'),part=series('partial');
    for(const [mode,set] of [['restart',pump],['hopper',part]]){
      const report=supply(a[0],...set,mode);
      console.log(JSON.stringify(report));assert.deepEqual(report.gaps,[]);
    }
    const ie=series('engineering');
    const proof=supply(a[0],...ie,'engineering');
    console.log(JSON.stringify(proof));assert.deepEqual(proof.gaps,[]);
    assert(supply(a[0],...ie,'restart').gaps.includes('wrongSuppliers'));
    assert(supply(a[0],...pump,'engineering').gaps.includes('engineeringNotProven'));
    const sweep=require('./supply-stress.cjs');
    console.log(JSON.stringify({fluids:sweep.fluids(pump[1]),partial:sweep.deliveries(part[1]),suppliers:sweep.suppliers(ie[1])}));
    assert(supply(a[0],...pump,'unload').gaps.includes('boundary'));
    // Public replay variant only. The native same-session receipt and tank
    // tickets are exercised separately by Java tests, never by editing saves.
    const local=structuredClone(pump);
    local[0].buildingDiscovery.batch.paused=false;
    for(const copy of local.slice(1)){
      const x=copy.buildingDiscovery;x.batch.resumes--;
      for(const event of x.sideRewards.receipts.slice(local[0].buildingDiscovery.sideRewards.receipts.length))
        if(event.action==='RESUME_BASIN')event.action='RELOAD';
    }
    assert.deepEqual(supply(a[0],...local,'unload').gaps,[]);
    assert(supply(a[0],...local,'restart').gaps.includes('boundary'));
    for(const change of [q=>q[0].handUsed++,q=>q[1].previous--,q=>q[0].pipedIn++,q=>q[1].returned='minecraft:bucket']){
      const invalid=structuredClone(pump);
      for(const copy of invalid.slice(1))change(copy.buildingDiscovery.sideRewards.receipts.at(-2).supply.doses);
      assert.throws(()=>supply(a[0],...invalid,'restart'));
    }
    const noRestore=structuredClone(pump);
    for(const copy of noRestore.slice(1))delete copy.buildingDiscovery.sideRewards.receipts.at(-2).supply.doses[0].restored;
    assert(supply(a[0],...noRestore,'restart').gaps.includes('missingTankWitness'));
    const invalid=structuredClone(part);
    for(const copy of invalid.slice(1))copy.buildingDiscovery.sideRewards.receipts.at(-2).delivered=[2];
    assert.throws(()=>supply(a[0],...invalid,'hopper'));
    const cycle=['cycles-paid','cycles-reloaded'].map(p=>JSON.parse(fs.readFileSync(path.join(args[0],p+'.json'),'utf8')));
    const cycles=require('./cycles.cjs').verify;
    const result=cycles(a[0],...cycle);
    assert.deepEqual(result.gaps,[]);assert.deepEqual(result.observed.linked,{OIL:1,HONEY:1});
    assert.equal(result.observed.coalCans,1);
    assert.deepEqual(cycles(a[0],...cycle,'wood').gaps,[]);
    assert.equal(result.observed.linkedPlanks,8);
    assert.deepEqual(cycles(a[0],...cycle,'bottles').gaps,['needFourBottles']);
    console.log(JSON.stringify(result));
    const loose=structuredClone(cycle);
    for(const copy of loose)for(const row of copy.buildingDiscovery.liquidJournal.rows)delete row.previous;
    assert.deepEqual(cycles(a[0],...loose).gaps,['needCoalAndCan','needLinkedCycle']);
    assert.throws(()=>cycles(a[0],cycle[0],loose[1]));
    const fired=['fired-paused','fired-paid','fired-reloaded'].map(p=>JSON.parse(fs.readFileSync(path.join(args[0],p+'.json'),'utf8')));
    const kiln=require('./kiln-check.cjs').verify;
    for(const mode of ['both','slot'])assert.deepEqual(kiln(a[0],...fired,mode).gaps,[]);
    console.log(JSON.stringify(kiln(a[0],...fired)));
    for(const edit of [list=>list.at(-5).left++,list=>list.at(-5).through=list.at(-5).loads[0]-1,
        list=>list.at(-8).lava.previous--,list=>list.at(-3).motion.from--]){
      const changed=structuredClone(fired);
      for(const copy of changed.slice(1))edit(copy.buildingDiscovery.sideRewards.receipts);
      assert.throws(()=>kiln(a[0],...changed));
    }
    assert(kiln(a[0],fired[1],fired[1],fired[2]).gaps.includes('missingRestoredSlot'));
    const slotOnly=structuredClone(fired);
    for(const copy of slotOnly.slice(1)){
      const list=copy.buildingDiscovery.sideRewards.receipts;
      const [reload]=list.splice(-3,1);
      list.at(-2).motion.from=reload.motion.from;
    }
    assert.deepEqual(kiln(a[0],...slotOnly,'slot').gaps,[]);
    const incomplete=kiln(a[0],...slotOnly,'both');
    assert(incomplete.gaps.includes('needChunkReload')&&incomplete.gaps.includes('needLinkedPayout'));
    const side=fired[0].buildingDiscovery.sideRewards;
    console.log(JSON.stringify(require('./kiln-stress.cjs').sweep(side,fired[0].buildingDiscovery.host)));
    const pair=['flow-paid','flow-reloaded'].map(p=>JSON.parse(fs.readFileSync(path.join(args[0],p+'.json'),'utf8')));
    console.log(JSON.stringify(flow(a[0],...pair)));
    const {verify}=require('./flow-check.cjs');
    for(const mode of ['both','split','water'])assert.deepEqual(verify(a[0],...pair,mode).gaps,[]);
    const stripped=structuredClone(pair);
    for(const copy of stripped){
      const list=copy.buildingDiscovery.sideRewards.receipts;
      delete list.at(-8).water;delete list.at(-1).targets;
    }
    const missing=verify(a[0],...stripped,'both').gaps;
    assert(missing.includes('missingDoughExchange')&&missing.includes('missingSplit'));
    assert(verify(pair[0],...pair,'both').gaps.includes('missingSplit'));
    for(const edit of [
      list=>list.at(-8).water.left=1,list=>list.at(-8).water.returned='minecraft:glass_bottle',
      list=>list.at(-6).motion.from--,list=>list.at(-1).targets=[1,1]
    ]){
      const altered=structuredClone(pair);
      for(const copy of altered)edit(copy.buildingDiscovery.sideRewards.receipts);
      assert.throws(()=>flow(a[0],...altered));
    }
    const bad=structuredClone(a);
    for(const d of bad.slice(1))d.buildingDiscovery.sideRewards.receipts.find(e=>e.action==='DRAIN').loads.reverse();
    assert.throws(()=>trial(...bad));
  }
}
module.exports={trial};
