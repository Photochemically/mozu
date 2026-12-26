'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const {houseFor}=require('./field-landmarks.cjs');
const {parse}=require('./field-check.cjs');
const {verify,inspect,pair}=require('./resident-check.cjs');
const {survey,kind}=require('./resident-sources.cjs');
const camp='merchant_campsite',abbey='monastery',pub='greenwood_pub';
const point=x=>({x,y:80,z:33}),r=s=>s.fieldInspection.residents,person=s=>r(s).people[0];
function fixture(name=pub,tier=1){
  const portal=randomUUID(),runId=randomUUID(),player=randomUUID(),id=randomUUID();
  const structure='dungeons_arise:'+name,seed='-9223372036854775808',cherry=tier===1&&name!==pub;
  const dimension='dimdoors:dungeon_pockets',job=name===camp?'engineer':'machinist';
  const body=name!==camp,station=point(25),spawn=point(23),block=body?'minecraft:barrel':'minecraft:furnace';
  const field={edition:'grass_v1',ground:300,usable:0,chancePerTenThousand:0,planned:[],placed:[],budgeted:false,
    trace:{portal,run:runId,pocket:73,seed,plots:[]}};
  if(cherry){
    const house=houseFor(job,seed);
    Object.assign(field,{residentAdded:true,job,house});
    Object.assign(field.trace,{resident:randomUUID(),station:point(62),plots:[{id:house,origin:point(60)}]});
  }
  const trace={portal,run:runId,pocket:73,seed,target:structure,tier,filtered:tier===1?0:3,
    people:tier===1?[{id,spawn,stalePotential:name===pub}]:[],sites:[{at:station,block}]};
  const build={portal,structure,seed,runId,field,residents:trace,state:'READY',portalPhaseAtFinish:'READY',
    plannedPieceCount:7,buildingBounds:{minX:10,minY:64,minZ:12,maxX:39,maxY:98,maxZ:40},
    reportSchema:1,runtimeAcceptancePassed:false,reservedBounds:{minX:0,minY:0,minZ:0,maxX:95,maxY:160,maxZ:95}};
  if(tier===2)build.encounterBudget={siteSource:'grass_v1',fieldProbes:48,positions:4,retainedHostiles:0,
    plannedMembers:2,placedMembers:2,unplacedMembers:0,budget:10,usedPoints:3,deducted:0};
  const site=body?{kind:'JOB',at:station,block,status:'OCCUPIED',free:0,capacity:1,poi:'minecraft:fisherman'}:
    {kind:'UTILITY',at:station,block,status:'PRESENT'};
  const villager={id,status:'SEEN',position:spawn,baby:false,noAi:false,home:'NONE',potential:'NONE',
    ...(body?{job:'BODY',jobAt:station,profession:'minecraft:fisherman',occupation:'OCCUPIED'}:{job:'NONE',profession:'minecraft:none'}),
    offers:-1,used:-1,available:-1,trades:0,refills:0,tradesTime:0,refillsTime:0};
  const a={source:'current_server_memory',runtimeAcceptancePassed:false,scope:portal,reportSchema:2,portalCount:1,
    ledgerLoadId:randomUUID(),gameTime:100,onlinePlayers:[{id:player,alive:true,position:{dimension,...point(21)}}],
    portals:[{id:portal,structure,doorType:cherry?'CHERRY':tier===1?'UNSTABLE':'OAK',seedExact:seed,effectiveTier:tier,phase:'READY',
      destination:{dimension,nativePocketId:73,bounds:[0,0,0,95,160,95]},
      participants:[{player,presence:'ACTIVE',temporarilyInLivingSpace:false}],
      selection:{provider:'WDA',target:structure,field:cherry?job:'grass_v1'}}],
    fieldInspection:{schema:1,status:'OBSERVED',runtimeAcceptancePassed:false,trace:structuredClone(field.trace),
      residents:{status:'OBSERVED',trace:structuredClone(trace),people:tier===1?[villager]:[],sites:[site],dayTime:6000,fixedSky:true}}};
  let w;
  if(tier===1&&body){
    w=structuredClone(a);w.gameTime=800;
    Object.assign(person(w),{offers:2,used:0,available:2,trades:1,tradesTime:220,tradesAt:point(25),
      tradesProfession:'minecraft:fisherman',refills:1,refillsTime:600,refillsAt:point(25),refillsProfession:'minecraft:fisherman'});
  }
  const z=structuredClone(w||a);z.gameTime=930;z.ledgerLoadId=randomUUID();
  return [build,a,w,z];
}
test('WDA source graph distinguishes unused tents, unassigned villagers, duplicate old positions and actual workstation blocks',()=>{
  const {maps:m}=survey();
  assert.deepEqual([camp,pub,abbey].map(k=>[m[k].pools,m[k].templates]),[[4,11],[6,35],[8,20]]);
  assert.deepEqual(m[camp].unreferenced,['dungeons_arise:merchant_campsite/merchant_campsite_tent_4']);
  assert.ok(!Object.keys(m[camp].sites).some(k=>kind(k)==='JOB'));
  assert.equal(m[camp].sites['minecraft:furnace'],1);
  assert.deepEqual(m[pub].potential.sort(),['-101,-37,-208','-101,-37,-208','-94,-32,-210','-110,-38,-206','-110,-38,-206'].sort());
  assert.deepEqual([camp,pub,abbey].map(k=>m[k].populations['minecraft:villager']),[1,18,1]);
  assert.equal(m[pub].villagers['dungeons_arise:greenwood_pub/greenwood_pub_0'],17);
  assert.equal(m[pub].sites['minecraft:smoker'],1);
  assert.equal(m[abbey].sites['minecraft:brewing_stand'],2);
  assert.equal(m[abbey].sites['minecraft:lectern'],2);
  for(const k of [camp,pub,abbey])assert.equal(m[k].populations['minecraft:wandering_trader'],undefined);
});
test('camp residence, original job activity and hostile filtering are distinct goals',()=>{
  for(const name of [camp,pub,abbey])for(const tier of [1,2,3,4,5]){
    const args=fixture(name,tier),out=verify(...args);
    assert.equal(out.runtimeAcceptancePassed,false);
    assert.deepEqual(out.pending,[]);assert.deepEqual(out.changed,[]);
    assert.equal(out.goal,tier>1?'FILTER':name===camp?'RESIDENCE':'TRADE');
    assert.equal(out.confirmed.length,Number(name!==camp&&tier===1));
    assert.equal(out.initial.cleared,Number(name===pub&&tier===1));
    assert.ok(verify(...args.slice(0,2)).pending.length);
  }
});
test('ready body, signed world, seed, exact template run and separate annex identities required',()=>{
  for(const edit of [
    (b,a)=>a.fieldInspection.trace.run=randomUUID(),(b,a)=>r(a).trace.seed='0',
    (b,a)=>r(a).trace.pocket++,(b,a)=>a.portals[0].destination.bounds[4]++,
    (b,a)=>a.onlinePlayers[0].position.x=100,(b,a)=>a.portals[0].participants[0].presence='LEFT',
    (b,a)=>r(a).trace.people[0].id=randomUUID(),(b,a)=>r(a).status='NO_RECEIPT',
    (b,a)=>person(a).id=randomUUID(),(b,a)=>person(a).jobAt=point(62),
    (b,a)=>{a.fieldInspection.trace.resident=b.field.trace.resident=person(a).id;},
    (b,a)=>{b.residents.sites[0].at=r(a).trace.sites[0].at=r(a).sites[0].at=point(62);},
    (b,a)=>r(a).sites[0].free++,(b,a)=>r(a).sites[0].poi='minecraft:librarian',
    (b,a)=>person(a).position.x=-1,(b,a)=>person(a).offers=0
  ]){
    const [b,a]=fixture(abbey);edit(b,a);assert.throws(()=>inspect(b,a));
  }
  assert.equal(parse('{"seed":-9223372036854775808}').seed,'-9223372036854775808');
});
test('cannot validate an offer list, a different workstation, late profession change or reversed times',()=>{
  for(const edit of [
    c=>Object.assign(c,{trades:0,tradesTime:0,tradesAt:undefined,tradesProfession:undefined}),
    c=>c.refillsTime=c.tradesTime,c=>c.available=0,c=>c.used=1,c=>c.tradesAt=point(27),
    c=>c.refillsProfession='minecraft:librarian',c=>c.occupation='MISMATCH',c=>c.noAi=true,
    c=>c.profession='minecraft:none',c=>{delete c.tradesAt;delete c.tradesProfession;}
  ]){
    const args=fixture();edit(person(args[2]));edit(person(args[3]));
    const result=verify(...args);
    assert.equal(result.confirmed.length,0);assert.ok(result.pending.length);
  }
});
test('unloaded or changed facilities, foreign memories and missing residents are not inferred successes',()=>{
  for(const [status,key] of [['UNLOADED','pending'],['CHANGED','changed'],['NO_BLOCK_ENTITY','changed'],['POI_MISMATCH','changed']]){
    const args=fixture();r(args[1]).sites[0].status=status;assert.ok(verify(...args)[key].length);
  }
  for(const scope of ['FOREIGN','OUTSIDE']){
    const args=fixture();person(args[3]).potential=scope;assert.ok(verify(...args).changed.length);
  }
  const args=fixture();person(args[3]).status='NOT_SEEN';assert.ok(verify(...args).pending.length);
});
test('same session needed for work but reload must have a new ledger without regressions',()=>{
  for(const edit of [
    (b,a,w,z)=>z.ledgerLoadId=w.ledgerLoadId,(b,a,w)=>w.ledgerLoadId=randomUUID(),
    (b,a,w,z)=>z.gameTime=799,(b,a,w,z)=>person(z).refillsTime--,
    (b,a,w,z)=>person(z).tradesAt.x--,(b,a,w)=>person(w).refillsTime=850
  ]){
    const args=fixture();edit(...args);assert.throws(()=>verify(...args));
  }
});
test('uncertain draws, template civilian leaks and duplicate workstation claims',()=>{
  const [b,a]=fixture(camp,2);
  b.residents.filtered=r(a).trace.filtered=0;
  assert.ok(inspect(b,a).pending.length);
  b.residents.people=r(a).trace.people=[{id:randomUUID(),spawn:point(10),stalePotential:false}];
  r(a).people=[{id:b.residents.people[0].id,status:'NOT_SEEN'}];
  assert.throws(()=>inspect(b,a),/敌对等级/);
  const [p,v]=fixture();
  const id=randomUUID();
  p.residents.people.push({id,spawn:point(29),stalePotential:false});
  r(v).trace=structuredClone(p.residents);r(v).people.push({...person(v),id});
  assert.throws(()=>inspect(p,v),/两人占同一岗位/);
});
test('tier controls require independent pockets in one session and translation-invariant body landmarks',()=>{
  for(const name of [camp,abbey,pub]){
    const [one,a]=fixture(name),[two,b]=fixture(name,2);
    b.ledgerLoadId=a.ledgerLoadId;
    assert.throws(()=>pair(one,a,two,b));
    b.portals[0].destination.nativePocketId=two.field.trace.pocket=two.residents.pocket=84;
    two.buildingBounds.minX+=4;two.buildingBounds.maxX+=4;
    two.residents.sites[0].at=point(29);
    r(b).sites[0].at=point(29);
    b.fieldInspection.trace=structuredClone(two.field.trace);
    r(b).trace=structuredClone(two.residents);
    assert.ok(pair(one,a,two,b).pending.length);
    r(b).trace.filtered=two.residents.filtered=1;
    const result=pair(one,a,two,b);
    assert.ok(result.comparable);assert.deepEqual(result.pending,[]);
    r(b).sites[0].at=r(b).trace.sites[0].at=two.residents.sites[0].at=point(28);
    assert.equal(pair(one,a,two,b).comparable,false);
    two.plannedPieceCount++;
    assert.ok(pair(one,a,two,b).pending.length);
    b.ledgerLoadId=randomUUID();assert.throws(()=>pair(one,a,two,b));
  }
});

test('filtering passes independently of the B2 zero-site failure and a placement veto',()=>{
  for(const name of [camp,abbey,pub]){
    const [b,a]=fixture(name,2);
    Object.assign(b.encounterBudget,{positions:0,plannedMembers:0,placedMembers:0,usedPoints:0});
    assert.equal(inspect(b,a).filtered,3);
    assert.deepEqual(inspect(b,a).pending,['驻军未找到安全站位']);
    b.encounterBudget.positions=2;
    assert.deepEqual(inspect(b,a).pending,['已有站位但无新增驻军']);
    b.encounterBudget.placedMembers=2;
    assert.throws(()=>inspect(b,a),/驻军统计矛盾/);
    delete b.encounterBudget;
    assert.deepEqual(inspect(b,a).pending,['缺少二级驻军落位记录']);
  }
});

test('terrain projection distinguishes an aisle, protected door, wet floor and genuine deployment cell',()=>{
  const {flags}=require('./resident-ground.cjs');
  const p=[-2,10,5],floor=(x,y)=>y===9?'stone':'air';
  assert.equal(flags(floor,p,[]),3);
  const sign=(x,y)=>y===10?'spruce_wall_sign':floor(x,y);
  assert.equal(flags(sign,p,[]),0);
  assert.equal(flags(sign,p,[],true),6);
  assert.equal(flags((x,y)=>y===10?'water':floor(x,y),p,[],true),0);
  assert.equal(flags(floor,p,[[0,10,5]]),2);
  assert.equal(flags(floor,p,[[80,10,5],[1,10,5]]),2);
  assert.equal(flags((x,y)=>x===-1?'unknown':floor(x,y),p,[]),6);
  assert.equal(flags((x,y)=>y===9?'dirt_path':'air',p,[]),6);
  assert.equal(flags((x,y)=>y===9?'water':'air',p,[]),2);
  assert.equal(flags((x,y)=>y===10?'stone':'air',p,[]),0);
});

test('pub reserve is reported separately from actual placements and previous floor surveys',()=>{
  const [b,a]=fixture(pub,2),budget=b.encounterBudget;
  Object.assign(budget,{fieldClear:25,fieldPassages:10,pubReserve:'YARD',pubYardSites:3,battlePoints:12,
    budget:12,reinforcementWaves:0,reservedPoints:0,retainedCost:1,plannedMembers:2,placedMembers:2,
    plannedRoles:{melee:2},placedRoles:{melee:2},plannedMechanicPoints:0,placedMechanicPoints:0,
    plannedPoints:2,usedPoints:2,refundedPoints:0,fieldWings:[{available:4,placed:[[20,70,20],[24,70,22]]}]});
  const out=inspect(b,a);
  assert.equal(out.garrison.cells.yard,3);
  assert.equal(out.garrison.shortfall,8);
  assert.deepEqual(out.garrison.allocation,{wanted:12,searchGroups:1,usedGroups:1,noSpace:8,notPlanned:2,failed:0,missing:10});
  assert.ok(out.pending.includes('安全站位未用足，核对编队和剩余点数'));
  const mixed={...budget,plannedMembers:3,plannedRoles:{melee:3},plannedPoints:3,refundedPoints:1,unplacedMembers:1};
  assert.deepEqual(inspect({...b,encounterBudget:mixed},a).garrison.allocation,
    {wanted:12,searchGroups:1,usedGroups:1,noSpace:8,notPlanned:1,failed:1,missing:10});
  assert.ok(out.pending.includes('可用站位少于驻军目标'));
  for(const change of [{pubYardSites:5},{pubReserve:'ROOMS'},{fieldClear:2},{fieldPassages:27}])
    assert.throws(()=>inspect({...b,encounterBudget:{...budget,...change}},a));
});
