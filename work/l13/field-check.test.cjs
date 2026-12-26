'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const {check,parse,repeat,fieldFixed}=require('./field-check.cjs');
test('intact paired scraps debit apex, growth and artifact without hiding the second scrap',()=>{
  const field={house:'',crates:0,opened:0,house36:0,crate36:0,terrain36:36,fixed36:10605,total36:10641,
    wholePlot:1,graves:['grave_tem_187'],credits:8,pairApex:1,pairGrowth:1,scrapPieces:2};
  const ledger={tier:5,signedSites:0,cap36:25920,supply36:0,used:[],growth:1,artifact:1,gear:0,apex:1,field};
  assert.equal(fieldFixed(ledger),10641);
  for(const row of [{growth:0},{artifact:0},{apex:2},{cap36:14187},{tier:4}])
    assert.throws(()=>fieldFixed({...ledger,...row}));
  for(const row of [{wholePlot:undefined},{scrapPieces:1},{pairApex:2},{pairGrowth:0}])
    assert.throws(()=>fieldFixed({...ledger,field:{...field,...row}}));
});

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

test('verified field stock and two signed crates are included once, with the same portal budget',()=>{
  const [b,a]=pair();
  Object.assign(b.field,{budgeted:true,unfunded:['grave_the_gentleman_frog'],exhausted:[]});
  assert.throws(()=>check(b,a));
  const field={house:b.field.house,credits:1,graves:b.field.placed,crates:2,opened:2,
    house36:108,fixed36:468,terrain36:81,crate36:216,total36:873};
  a.buildingLoot={status:'registered',tier:1,target:b.structure,field,signedSites:3,
    used:[72,144].map(goods36=>({table:'immersiveengineering:chests/engineers_house',goods36,gemPoints:0})),
    goods36:873,gemDebits:0,supply36:0,cap36:1080,remaining36:207};
  assert.equal(check(b,a).field36,873);
  a.portals[0].destination.nativePocketId=17;
  Object.assign(a.buildingLoot,{usedSites:2,truncated:false,access:{player:1,noPlayer:1,unknown:0,
    signedPairs:0,oneUsed:0,bothUsed:0,unpairedHalves:0,pairs:[],pairsTruncated:false,
    pendingExamples:[{x:2,y:70,z:3,table:'dungeons_arise:chests/small_prairie_house/small_prairie_house_normal'}]}});
  a.buildingLoot.used.forEach((r,i)=>Object.assign(r,{x:i,y:70,z:3,access:i?'player':'no_player'}));
  assert.equal(repeat(b,a,structuredClone(a)).unchangedLedger,true);
  const moved=structuredClone(a);
  moved.buildingLoot.used[0].z++;
  assert.throws(()=>repeat(b,a,moved));
  const other=structuredClone(a);
  other.portals[0].destination.nativePocketId++;
  assert.throws(()=>repeat(b,a,other));
  const duplicate=structuredClone(a);
  duplicate.buildingLoot.used[0].x++;
  assert.throws(()=>check(b,duplicate));
  for(const change of [{opened:1},{crates:3},{graves:[]},{total36:0},{fixed36:467},{crate36:433}])
    assert.throws(()=>check(b,{...a,buildingLoot:{...a.buildingLoot,field:{...field,...change}}}));
  a.buildingLoot.remaining36-=549;
  assert.throws(()=>check(b,a));
});

test('resident coverage rejects repeated feet, inflated counts and impossible surveys',()=>{
  const [b,a]=pair(),p=a.portals[0];
  p.effectiveTier=2;p.doorType='OAK';
  p.structure=p.selection.target=b.structure='dungeons_arise:merchant_campsite';
  b.field={edition:'grass_v1',ground:100,usable:0,chancePerTenThousand:0,planned:[],placed:[]};
  const placed=Array.from({length:10},(_,i)=>[0,20,3*i]);
  const ledger=b.encounterBudget={battlePoints:10,budget:10,reservedPoints:0,reinforcementWaves:0,retainedCost:1,
    retainedHostiles:0,deducted:0,positions:10,plannedMembers:10,placedMembers:10,unplacedMembers:0,
    plannedRoles:{melee:10},placedRoles:{melee:10},plannedMechanicPoints:0,placedMechanicPoints:0,
    plannedPoints:10,usedPoints:10,refundedPoints:0,siteSource:'grass_v1',fieldProbes:74,
    fieldWings:[{available:10,placed}]};
  assert.equal(check(b,a).levels,1);
  const row={unit:'a',startY:20,currentY:20,signal:'VISIBLE',waiting:false,noAI:false};
  a.pocketPopulation={available:true,loadedOnly:true,fieldWatch:[row]};
  assert.equal(check(b,a).signals.VISIBLE,1);
  assert.equal(check(b,a).unobserved,9);
  const {compareWake}=require('./field-check.cjs');
  p.destination.nativePocketId=1;
  const asleep=structuredClone(a);
  Object.assign(asleep.pocketPopulation.fieldWatch[0],{waiting:true,noAI:true,signal:'WAIT'});
  assert.equal(compareWake(b,asleep,a).awakened,1);
  assert.equal(compareWake(b,a,structuredClone(a)).compared,1);
  assert.throws(()=>compareWake(b,a,asleep));
  asleep.pocketPopulation.fieldWatch=[];
  assert.throws(()=>compareWake(b,a,asleep));
  for(const fields of [{startY:23},{waiting:true},{signal:'NEVER'},{noAI:true}]){
    a.pocketPopulation.fieldWatch=[{...row,...fields}];
    assert.throws(()=>check(b,a));
  }
  a.pocketPopulation.fieldWatch=[row,row];
  assert.throws(()=>check(b,a));
  a.pocketPopulation.fieldWatch=[row];
  const surveyed={...ledger,fieldClear:19,fieldPassages:24};
  const spare=check({...b,encounterBudget:{...surveyed,positions:12,
    fieldWings:[...ledger.fieldWings,{available:0,placed:[]},{available:2,placed:[]}]}},a);
  assert.deepEqual(spare.allocation,{wanted:10,searchGroups:3,usedGroups:1,noSpace:0,notPlanned:0,failed:0,missing:0});
  assert.ok(!spare.pending.includes('部分驻军区没有实际落位'));
  assert.deepEqual(check({...b,encounterBudget:surveyed},a).fieldCells,{clear:19,passages:24,blocked:31,spaced:10});
  for(const change of [{...surveyed,pubReserve:"YARD",pubYardSites:2},{fieldClear:3,fieldPassages:1},{fieldClear:10,fieldPassages:65},{fieldClear:10},{fieldProbes:4},{fieldProbes:4097},{positions:11},{fieldWings:[]}])
    assert.throws(()=>check({...b,encounterBudget:{...ledger,...change}},a));
  placed[1]=[0,20,1];
  assert.throws(()=>check(b,a));
});
