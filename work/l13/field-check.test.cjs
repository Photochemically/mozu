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
  const higher=structuredClone(a);
  higher.pocketPopulation.fieldWatch[0].currentY+=3;
  assert.equal(compareWake(b,asleep,higher).elevation.up,1);
  assert.equal(compareWake(b,higher,a).elevation.down,1);
  assert.equal(compareWake(b,asleep,asleep).elevation.waiting,1);
  assert.equal(compareWake(b,a,a).elevation.withinOne,1);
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

test('second edition asylum uses its own physical capacity and a paired selection',()=>{
  const [b,a]=pair(),p=a.portals[0];
  p.effectiveTier=4;p.doorType='WARPED';
  p.structure=p.selection.target=b.structure='dungeons_arise:plague_asylum';
  p.selection.garrisonEdition=2;
  const roles={melee:19,ranged:8,mobile:6,elite:3};
  const g=b.encounterBudget={garrisonEdition:2,siteSource:'grass_v1',battlePoints:78,budget:75,reservedPoints:3,
    reinforcementWaves:1,retainedCost:1,retainedHostiles:0,deducted:0,positions:36,plannedMembers:36,
    placedMembers:36,unplacedMembers:0,plannedRoles:roles,placedRoles:roles,plannedMechanicPoints:16,
    placedMechanicPoints:16,plannedPoints:75,usedPoints:75,refundedPoints:0,fieldProbes:100,
    fieldWings:Array.from({length:7},(_,i)=>({available:i?5:6,
      placed:Array.from({length:i?5:6},(_,j)=>[3*i,64,3*j])}))};
  const flat=check(b,a);
  assert.equal(flat.target,36);
  assert.deepEqual(flat.deployment.byY,[[64,36]]);
  assert.ok(flat.pending.some(row=>row.includes('标高')));
  for(const p of g.fieldWings[1].placed)p[1]=69;
  assert.equal(check(b,a).pending.length,0);
  delete p.selection.garrisonEdition;
  assert.throws(()=>check(b,a),/驻军版本/);
  p.selection.garrisonEdition=g.garrisonEdition=3;
  assert.throws(()=>check(b,a),/未知驻军/);
  p.selection.garrisonEdition=g.garrisonEdition=2;
  g.battlePoints=82;
  assert.throws(()=>check(b,a));
});

test('position shortage, skipped slots and collision failures are distinct from retained mobs',()=>{
  const {coverage,denseProfile,verifyBudget}=require('./field-check.cjs');
  const profile=denseProfile('infested_temple',4,{garrisonEdition:2},{garrisonEdition:2});
  const g={garrisonEdition:2,retainedHostiles:2,retainedCost:1,deducted:2,plannedMembers:33,placedMembers:32,
    battlePoints:82,budget:79,reservedPoints:3,reinforcementWaves:1,positions:35,fieldProbes:250,unplacedMembers:1,
    plannedRoles:{melee:17,ranged:8,mobile:5,elite:3},placedRoles:{melee:16,ranged:8,mobile:5,elite:3},
    plannedMechanicPoints:16,placedMechanicPoints:14,plannedPoints:73,usedPoints:70,refundedPoints:3,
    fieldWings:Array.from({length:12},(_,i)=>({available:i===11?2:3,
      placed:Array.from({length:i<8?3:2},(_,j)=>[3*j,i*5,7])}))};
  const stats={name:'infested_temple',pending:[]};
  verifyBudget(profile,g,4,stats);
  coverage(g,stats);
  assert.deepEqual(stats.allocation,{wanted:38,searchGroups:12,usedGroups:12,noSpace:3,notPlanned:2,failed:1,missing:6});
  assert.equal(stats.deployment.refunded,3);
  assert.deepEqual(stats.pending,[]);
  // A plausible grand total must not hide a seventeenth ability point.
  Object.assign(g,{plannedMechanicPoints:17,plannedPoints:74,refundedPoints:4});
  assert.throws(()=>verifyBudget(profile,g,4,stats));
});

test('sight counters balance per session and never substitute for observed mob state',()=>{
  const {watches}=require('./field-check.cjs');
  const fieldSight={queued:7,repeated:11,cached:9,overflow:0,outstanding:1,invalid:1,unloaded:1,blocked:3,visible:1,peak:4};
  const report={},check=delta=>watches({available:true,loadedOnly:true,fieldWatch:[],fieldSight:{...fieldSight,...delta}},
    {placedMembers:7,fieldWings:[]},report);
  check({});
  assert.equal(report.signals.VISIBLE,0);
  assert.equal(report.sight.visible,1);
  assert.equal(report.unobserved,7);
  for(const delta of [{peak:5},{queued:8},{unloaded:-1},{queued:519,outstanding:513},{cached:1,blocked:0,visible:4}])
    assert.throws(()=>check(delta),/sight/);
});

test('walking requests preserve the queue balance without counting overflow as a failed path',()=>{
  const {watches}=require('./field-check.cjs');
  const fieldPaths={offered:17,pending:2,stale:3,limited:2,blocked:3,started:6,rejected:1,overflow:8};
  const report={},check=delta=>watches({available:true,loadedOnly:true,fieldWatch:[],fieldPaths:{...fieldPaths,...delta}},
    {placedMembers:7,fieldWings:[]},report);
  check({});
  assert.equal(report.paths.started,6);
  check({offered:21,congested:4});
  assert.equal(report.paths.congested,4);
  check({stops:{START:1,TARGET:1,BLOCKED:1}});
  assert.throws(()=>check({stops:{RANGE:1}}),/stop balance/);
  assert.throws(()=>check({stops:{START:3,TARGET:-1}}),/invalid path stop/);
  for(const congested of [null,1,-1,1.1])assert.throws(()=>check({congested}),/path/);
  for(const delta of [{offered:18},{pending:129,offered:144},{stale:-1},{started:0.1},{blocked:undefined}])
    assert.throws(()=>check(delta),/path/);
});

test('paired BiC moves keep one player sample and are not evidence of route handoff',()=>{
  const {watches}=require('./field-check.cjs')
  const lastPlayer={attacker:'s',attackerType:'minecraft:skeleton',tick:107650,samePocket:true,onGround:true,
    x:214.5,y:72,z:229.5,minY:72,maxY:73.8,support:'minecraft:spruce_planks',feet:'minecraft:air',head:'minecraft:air'}
  const verify=overrides=>{
    const out={}
    watches({chillingImpact:{entityMoves:3,playerMoves:2,playerSyncs:2,lastPlayer,...overrides}}, {}, out)
    return out
  }
  assert.equal(verify({}).chillingImpact.lastPlayer.y,72)
  assert.equal(verify({}).paths,undefined)
  for(const d of [{playerSyncs:1},{entityMoves:1},{lastPlayer:null},{lastPlayer:{...lastPlayer,maxY:72}}])
    assert.throws(()=>verify(d),/impact/)
})

test('match walking trace by loaded instance, unit and live target; never infer assist from Y alone',()=>{
  const {watches,transitions}=require('./field-check.cjs')
  const unit={unit:'a',entityId:3,startY:63,currentY:63,x:193.5,y:63,z:229.5,signal:'NEAR',
    waiting:false,noAI:false,onGround:true,targetId:5,targetHere:true,
    pursuit:{decision:'VANILLA',sampleTick:200,starts:0,offers:0,navigation:'VANILLA',nodes:4,index:1}}
  function snap(row,ledgerLoadId='a'){
    const pocketPopulation={available:true,loadedOnly:true,fieldWatch:[row]}
    watches(pocketPopulation,{fieldWings:[{placed:[[193,63,229]]}],placedMembers:1},{})
    return {ledgerLoadId,pocketPopulation,portals:[{destination:{nativePocketId:2}}]}
  }
  const before=snap(unit),upper={...unit,currentY:72,y:72}
  assert.equal(transitions(before,snap(upper)).walking.newStarts,0)
  const result={...unit.pursuit,lastResultTick:196,lastResult:'RANGE',offers:1,lastHeightGap:1,lastHorizontalSquared:4}
  snap({...unit,pursuit:result})
  const detail={...result,lastResult:'STARTED',lastHeightGap:9,lastHorizontalSquared:441,starts:1,
    stationaryTicks:0,lastVisited:32,lastSteps:21,lastStationaryTicks:40,lastDetour:true,lastStartTick:196}
  const after={...snap({...unit,pursuit:detail}),gameTime:201}
  const earlier={...before,gameTime:195}
  assert.deepEqual(transitions(earlier,after).walking.latestSearches,{units:1,visits:32,detours:1,detoursStarted:1})
  assert.equal(transitions({...earlier,gameTime:196},after).walking.latestSearches,undefined)
  assert.equal(transitions({...earlier,ledgerLoadId:'b'},after).walking,undefined)
  for(const change of [{stationaryTicks:9},{lastStationaryTicks:10},{lastSteps:0},{lastVisited:193},
    {lastSteps:37},{lastVisited:20},{lastResult:'BLOCKED'},{lastDetour:1}])
    assert.throws(()=>snap({...unit,pursuit:{...detail,...change}}),/pursuit/)
  for(const change of [{lastHeightGap:9},{lastHorizontalSquared:-1},{offers:0},{lastResult:'STARTED'}])
    assert.throws(()=>snap({...unit,pursuit:{...result,...change}}),/pursuit|distance/)
  const assisted={...upper,pursuit:{...unit.pursuit,decision:'FOLLOWING',offers:2,starts:1,
    sampleTick:250,lastStartTick:242,navigation:'ASSISTED'}}
  assert.deepEqual(transitions(before,snap(assisted)).walking,{comparable:1,samePlayer:1,newStarts:1,activeAssists:1})
  assert.equal(transitions(before,snap({...assisted,targetId:6})).walking.samePlayer,0)
  assert.equal(transitions(before,snap(assisted,'b')).walking,undefined)
  assert.equal(transitions(before,snap({...assisted,entityId:7})).walking,undefined)
  assert.throws(()=>transitions(snap(assisted),before),/reversed/)
  for(const change of [{index:4},{navigation:'ASSISTED'},{starts:1},{sampleTick:-1}])
    assert.throws(()=>snap({...unit,pursuit:{...unit.pursuit,...change}}),/pursuit/)
})

test('only credit a fresh intercepted player drop within the same ledger load and interval',()=>{
  const {transitions}=require('./field-check.cjs')
  const snap=(gameTime,ledgerLoadId,playerMoves,tick)=>({gameTime,ledgerLoadId,
    portals:[{destination:{nativePocketId:2}}],pocketPopulation:{chillingImpact:{playerMoves,
      lastPlayer:{tick,y:72,feet:'minecraft:air',head:'minecraft:air',onGround:true,samePocket:true}}}})
  const before=snap(100,'a',1,98)
  assert.equal(transitions(before,snap(200,'a',3,150)).impactWindow.newPlayerStops,2)
  for(const after of [snap(200,'a',1,98),snap(200,'a',3,100),snap(200,'b',3,150),snap(200,'a',3,201)])
    assert.equal(transitions(before,after).impactWindow,undefined)
})

test('compare the last victim only and never infer safe footing from their teammate',()=>{
  const {transitions,watches}=require('./field-check.cjs');
  const row={entityId:8,x:214.5,y:72,z:229.5,body:'AIR',onGround:true,support:'minecraft:spruce_planks',
    feet:'minecraft:air',head:'minecraft:air'};
  const snap=(time,players,windowId='same')=>{
    const pop={playerFooting:players,chillingImpact:{windowId,playerMoves:time,playerSyncs:time,entityMoves:time,
      lastPlayer:{...row,minY:72,maxY:73.8,samePocket:true,attacker:'a',attackerType:'test:mob',tick:time-1,victimId:8}}};
    watches(pop,{},{});
    return {gameTime:time,ledgerLoadId:'load',pocketPopulation:pop,portals:[{destination:{nativePocketId:0}}]};
  };
  const before=snap(10,[row]),teammate={...row,entityId:5};
  const compare=players=>transitions(before,snap(15,players)).impactWindow.lastVictim;
  assert.deepEqual(compare([teammate]),{bothSamples:false,elapsedTicks:1});
  assert.deepEqual(compare([teammate,{...row,body:'FULL',y:70}]),{bothSamples:true,elapsedTicks:1,body:'FULL',
    deltaY:-2,sameColumn:true,sameSupport:true,grounded:true,startY:72});
  assert.equal(compare([{...row,x:215}]).sameColumn,false);
  assert.equal(transitions(before,snap(15,[row],'evicted')).impactWindow,undefined);
  assert.throws(()=>snap(10,[row,row]),/footing/);
  assert.throws(()=>snap(10,[{...row,body:'safe'}]),/footing/);
});
