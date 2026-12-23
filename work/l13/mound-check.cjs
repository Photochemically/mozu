'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs');
const {parse}=require('./field-check.cjs');
function inspect(b,a){
  const target='born_in_chaos_v1:mound_of_hounds';
  assert.ok(b.reportSchema===1&&b.runtimeAcceptancePassed===false&&b.state==='READY'&&b.portalPhaseAtFinish==='READY');
  assert.equal(b.structure,target);
  assert.ok(a.reportSchema===2&&a.runtimeAcceptancePassed===false&&a.source==='current_server_memory');
  assert.ok(a.scope&&a.scope===b.portal&&a.portalCount===1&&a.portals.length===1);
  const p=a.portals[0],t=p.effectiveTier;
  assert.ok(Number.isInteger(t)&&t>=1&&t<=5&&p.id===a.scope&&p.phase==='READY');
  assert.equal(p.seedExact,b.seed);
  assert.equal(p.structure,target);
  assert.ok(p.selection.id==='expedition_bridge:external_v3/mound_of_hounds'&&p.selection.provider==='BIC'&&p.selection.target===target);
  assert.equal(p.destination.dimension,'dimdoors:dungeon_pockets');
  const pocket=p.destination.nativePocketId;
  assert.ok(Number.isSafeInteger(pocket)&&pocket>=0);
  const resident=[0,1,2,3,3][t-1],cap=[0,0,4,5,6][t-1],waves=Math.max(0,t-3);
  const pop=a.pocketPopulation,w=pop.houndMound;
  assert.ok(pop.loadedOnly===true&&pop.available===true&&pop.tier===t);
  assert.equal(w.originalResidents,resident);
  assert.equal(w.cageLimit,cap);
  assert.equal(w.cage,'verified','请在原笼仍完整且区块已加载时取样');
  assert.ok(Array.isArray(w.loadedResidents)&&w.loadedResidents.every(r=>r.persistent===true&&typeof r.unit==='string'&&r.unit));
  const units=w.loadedResidents.map(r=>r.unit).sort();
  assert.equal(units.length,new Set(units).size);
  assert.equal(units.length,resident,'重载对照应在全部居民区块加载且未战斗时进行');
  assert.ok(Number.isSafeInteger(w.loadedOrdinary)&&w.loadedOrdinary>=0);
  assert.ok(t<=2?w.loadedOrdinary===0:w.loadedOrdinary+resident<=cap);
  const plan=b.encounterBudget;
  if(t===1)assert.equal(plan,undefined);
  else{
    assert.equal(plan.retainedHostiles,resident);
    assert.equal(plan.retainedCost,2);
    assert.equal(plan.deducted,resident*2);
    assert.equal(plan.battlePoints,[0,3,7,15,24][t-1]);
    assert.equal(plan.reinforcementWaves,waves);
    assert.equal(plan.reservedPoints,3*waves);
    assert.equal(plan.budget,plan.battlePoints-plan.reservedPoints);
    assert.ok(plan.deducted<=plan.usedPoints&&plan.usedPoints<=plan.plannedPoints&&plan.plannedPoints<=plan.budget);
    assert.equal(plan.refundedPoints,plan.plannedPoints-plan.usedPoints);
  }
  return {pocket,tier:t,units,ordinary:w.loadedOrdinary,cap};
}
function check(build,before,after){
  const a=inspect(build,before),b=inspect(build,after);
  assert.equal(a.pocket,b.pocket);
  assert.equal(a.tier,b.tier);
  assert.deepEqual(a.units,b.units);
  return {tier:a.tier,matchedResidents:a.units.length,ordinary:[a.ordinary,b.ordinary],cageLimit:a.cap,
    spawnOriginVerified:false,runtimeAcceptancePassed:false};
}
module.exports={check};
if(require.main===module){
  assert.equal(process.argv.length,5,'node mound-check.cjs wda-build.json before.json after.json');
  console.log(JSON.stringify(check(...process.argv.slice(2).map(f=>parse(fs.readFileSync(f,'utf8')))),null,2));
}
