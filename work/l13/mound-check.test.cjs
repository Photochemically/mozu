'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {check}=require('./mound-check.cjs');
function sample(t){
  const target='born_in_chaos_v1:mound_of_hounds',n=Math.min(t-1,3);
  const b={structure:target,reportSchema:1,state:'READY',portalPhaseAtFinish:'READY',portal:'A',seed:'11',runtimeAcceptancePassed:false};
  const battle=[0,3,7,15,24][t-1],waves=Math.max(0,t-3),budget=battle-waves*3;
  if(t>1)b.encounterBudget={retainedHostiles:n,retainedCost:2,deducted:n*2,battlePoints:battle,budget,
    plannedPoints:budget,usedPoints:budget,refundedPoints:0,reservedPoints:waves*3,reinforcementWaves:waves};
  const w={cage:'verified',cageLimit:t<=2?0:t+1,originalResidents:n,loadedOrdinary:0,
    loadedResidents:Array.from({length:n},(_,i)=>({unit:'resident-'+i,persistent:true}))};
  const a={reportSchema:2,source:'current_server_memory',scope:'A',portalCount:1,runtimeAcceptancePassed:false,
    portals:[{id:'A',phase:'READY',effectiveTier:t,seedExact:'11',structure:target,
      selection:{id:'expedition_bridge:external_v3/mound_of_hounds',target,provider:'BIC'},
      destination:{dimension:'dimdoors:dungeon_pockets',nativePocketId:8}}],
    pocketPopulation:{tier:t,available:true,loadedOnly:true,houndMound:w}};
  return [b,a];
}
test('same original residents in five grades, other occupants do not prove a spawn',()=>{
  for(let t=1;t<=5;t++){
    const [b,a]=sample(t),next=structuredClone(a),w=next.pocketPopulation.houndMound;
    w.loadedResidents.reverse();
    if(t>2)w.loadedOrdinary=w.cageLimit-w.originalResidents;
    assert.equal(check(b,a,next).spawnOriginVerified,false);
    w.loadedOrdinary++;
    assert.throws(()=>check(b,a,next));
  }
});
test('replaced resident, inactive seal, different pocket, double charge and wrong tier are rejected',()=>{
  const [b,a]=sample(3);
  for(const change of [x=>x.loadedResidents[0].unit='other',x=>x.loadedResidents[1].persistent=false,
      x=>x.cage='unloaded',x=>x.cage='unbound',x=>x.cageLimit=6]){
    const next=structuredClone(a);
    change(next.pocketPopulation.houndMound);
    assert.throws(()=>check(b,a,next));
  }
  const next=structuredClone(a);
  next.portals[0].destination.nativePocketId=7;
  assert.throws(()=>check(b,a,next));
  b.encounterBudget.deducted++;
  assert.throws(()=>check(b,a,a));
});
