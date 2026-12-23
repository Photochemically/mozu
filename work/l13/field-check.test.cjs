'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const {check,parse}=require('./field-check.cjs');

function pair() {
  const structure='dungeons_arise:small_prairie_house';
  const build={reportSchema:1,runtimeAcceptancePassed:false,portal:'A',structure,state:'READY',portalPhaseAtFinish:'READY',
    seed:'927',field:{edition:'grass_v1',ground:1000,usable:457,chancePerTenThousand:4570,planned:['grave_nino_4416'],
      placed:['grave_nino_4416'],job:'engineer',house:'desert_engineer',residentAdded:true}};
  const player={id:'A',structure,phase:'READY',selection:{target:structure},seedExact:'927',
    destination:{dimension:'dimdoors:dungeon_pockets'},effectiveTier:1,doorType:'CHERRY'};
  const audit={reportSchema:2,source:'current_server_memory',runtimeAcceptancePassed:false,
    scope:'A',portalCount:1,portals:[player]};
  return [build,audit];
}

test('terminal evidence is tied to the same portal and exact seed, never a runtime pass',()=>{
  const [b,a]=pair();
  assert.equal(check(b,a).runtimeAcceptancePassed,false);
  assert.equal(parse('{"seed":9223372036854775806}').seed,'9223372036854775806');
  for (const change of [{portal:'B'},{state:'RUNNING'},{seed:'0927'},{runtimeAcceptancePassed:true}])
    assert.throws(()=>check({...b,...change},a));
});

test('rejects vacancy errors, unauthorized careers, duplicate or out-of-tier rewards',()=>{
  const [b,a]=pair();
  for (const change of [{chancePerTenThousand:4571},{residentAdded:false},{job:'gunsmith'},
    {planned:['grave_derivas']},{planned:[...b.field.planned,...b.field.planned]},{placed:['grave_feral']}])
    assert.throws(()=>check({...b,field:{...b.field,...change}},a));
  b.field.placed=[];
  assert.equal(check(b,a).pending.length,1);
  a.portals[0].doorType='UNSTABLE';
  assert.throws(()=>check(b,a));
});

test('giant V checks cost, actual places, shortfall, refunds and missing leader',()=>{
  const [b,a]=pair();
  const p=a.portals[0];
  p.effectiveTier=5;p.doorType='CRIMSON';
  p.structure=p.selection.target=b.structure='dungeons_arise:shiraz_palace';
  b.field={edition:'grass_v1',ground:2000,usable:0,chancePerTenThousand:0,planned:[],placed:[]};
  const roles={melee:30,ranged:15,mobile:8,elite:6,boss:1};
  const ledger=b.encounterBudget={battlePoints:144,budget:138,reservedPoints:6,reinforcementWaves:2,retainedCost:1,
    retainedHostiles:0,deducted:0,positions:64,plannedMembers:60,placedMembers:60,unplacedMembers:0,
    plannedRoles:roles,placedRoles:roles,plannedMechanicPoints:26,placedMechanicPoints:26,
    plannedPoints:138,usedPoints:138,refundedPoints:0,bossStatus:'placed'};
  assert.equal(check(b,a).pending.length,0);
  for(const change of [{retainedHostiles:1},{plannedPoints:139},{placedMechanicPoints:27},{reservedPoints:0},
      {positions:59},{refundedPoints:12},{placedRoles:{...roles,elite:7}}])
    assert.throws(()=>check({...b,encounterBudget:{...ledger,...change}},a));
  Object.assign(ledger,{placedRoles:{...roles,boss:0},usedPoints:126,refundedPoints:12,placedMembers:59,
    unplacedMembers:1,bossStatus:'planned_not_committed'});
  assert.equal(check(b,a).pending.length,2);
});
