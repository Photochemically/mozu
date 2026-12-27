'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const path=require('node:path');
const {triplet}=require('./routing-pair.fixtures.cjs');
const {verify,at,site}=require('./village-farm.cjs');
const {areas,start,sets}=require('./farm-scout.cjs');
const {archive}=require('./audit-lib.cjs');

const q=r=>r.towerRouting.comparison,c=r=>q(r).chunks[0],farm=r=>c(r).farms[0],farmer=r=>farm(r).farmers[0];
const pool='minecraft:village/plains/houses';
test('farm walking, local employment, real work and later reload are separate evidence',()=>{
  const group=fixture(),[,b,w,z]=group;
  for(const r of group)farm(r).access={room:'CLEAR',door:'CLEAR',stairs:'CLEAR',station:'CLEAR',field:'CLEAR'};
  const read=()=>site(farm(b),'routed',b.gameTime);
  assert.equal(read().stationWorkAt,undefined);
  farmer(b).firstAccess='WEB';assert.throws(read,/首次通行/);
  farmer(b).arrival='OBSTRUCTED';assert.equal(read().firstAccess,'WEB');
  farmer(b).arrival='CLAIMED';for(const r of [b,w,z])farmer(r).firstAccess='CLEAR';
  assert.ok(read().hints.some(t=>t.includes('实际工作')));
  farm(b).access.door='WEB';farm(b).access.field='UNLOADED';
  assert.ok(read().changed.some(t=>t.includes('西侧门')));
  assert.ok(read().pending.some(t=>t.includes('田边')));
  farm(b).access.door='OK';assert.throws(read,/通路状态/);farm(b).access.door='CLEAR';
  farm(b).access.field='CLEAR';
  farmer(b).stationWorkAt=101;assert.throws(read,/到岗时间/);
  for(const r of [b,w,z])farmer(r).stationWorkAt=99;
  assert.equal(read().stationWorkAt,99);verify(...group);
  delete farmer(z).firstAccess;assert.throws(()=>verify(...group),/首次通行/);
  farmer(z).firstAccess='CLEAR';
  delete farmer(z).stationWorkAt;
  assert.throws(()=>verify(...group),/首次到岗/);
});
function fixture(){
  const [a,b,z]=triplet();
  for(const [i,r] of [a,b,z].entries()){
    r.gameTime=i===2?2200:100;
    q(r).housingPools=i===2?{}:{[pool]:{draws:2,input:70,output:i===0?70:58,vanilla:55,careers:{plains_engineer:12}}};
    c(r).villages=[{id:'minecraft:village_plains',pieces:12,vanillaHouses:6,careers:i===0?[{name:'plains_engineer',origin:[0,80,0]}]:[]}];
  }
  const f={origin:[-16,70,0],rotation:'NONE',station:[-7,71,4],home:[-3,72,9],water:[-12,70,6],chest:[-5,72,9],
    bed:'PRESENT',crate:'PRESENT',irrigation:'PRESENT',mobGriefing:true,randomTickSpeed:3,unloaded:0,wet:37,farmland:37,
    ripe:37,growing:0,empty:0,other:0,wheat:37,lit:37,poi:'OCCUPIED',compost:3,free:0,capacity:1,spirits:[randomUUID()],
    farmers:[{id:randomUUID(),position:[-4,72,4],profession:'minecraft:farmer',tagged:true,routed:true,
      jobCleared:true,homeCleared:true,arrival:'CLAIMED',job:'LOCAL',home:'LOCAL',initialized:true,seedItems:0,
      offers:['potato','beetroot'].map((s,i)=>({input:'minecraft:'+s,base:i?15:26,output:'minecraft:emerald',quantity:1,uses:0,limit:16})),
      trades:0,lastTrade:0,refills:0,lastRefill:0,harvests:0,harvestsAt:0,plantings:0,plantingsAt:0}]};
  c(b).farms=[f];c(a).farms=[structuredClone(f)];
  Object.assign(farmer(a),{id:randomUUID(),routed:false,jobCleared:false,homeCleared:false,arrival:'CONTROL',job:'ELSEWHERE'});
  farm(a).spirits=[randomUUID()];
  const w=structuredClone(b);
  w.gameTime=1600;
  Object.assign(farmer(w),{trades:1,lastTrade:350,refills:1,lastRefill:600,harvests:1,harvestsAt:800,plantings:1,plantingsAt:800});
  c(z).farms=structuredClone(c(w).farms);
  return [a,b,w,z];
}
test('second layout accepts a fully moved farm and verifies its new plot on reload',()=>{
  const [a,b,w,z]=fixture();
  for(const r of [a,b,w,z]){
    q(r).settlements={version:2,wildDivisor:128,preserved:[],buffers:[],farmConflicts:[]};
    q(r).policy={...q(r).policy,regionChunks:4,settlements:true};
    c(r).slots=[];c(r).land={villages:1,farms:0,other:0};
    if(r===a)continue;
    if(r!==z)q(r).settlements.farmConflicts.push({x:-1,z:0,targetX:-3,targetZ:0,attempts:4});
    const f=farm(r);
    for(const key of ['origin','station','home','water','chest'])f[key][0]-=32;
    farmer(r).position[0]-=32;
    f.soilLoss=[];f.spawnWeb='CLEAR';f.farmerSpawn=at(f,12,2,4);farmer(r).web='CLEAR';
  }
  const result=verify(a,b,w,z,'farm');
  assert.deepEqual(result.changed,[]);
  assert.equal(result.farms[0].relocated.targetX,-3);
  q(b).settlements.farmConflicts[0].targetZ=1;
  assert.throws(()=>verify(a,b,w,z,'farm'),/换址坐标/);
});
test('web, missing field tile, unloaded and forged damage evidence remain distinct',()=>{
  const [,b]=fixture(),f=farm(b);
  Object.assign(f,{spawnWeb:'WEB',farmerSpawn:at(f,12,2,4),farmland:36,wet:36,
    soilLoss:[{at:at(f,3,0,3),replacement:'minecraft:dirt_path'}]});
  farmer(b).web='CLEAR';
  const row=site(f,'routed',100);
  assert.equal(row.changed.length,2);
  assert.equal(row.soilLoss[0].replacement,'minecraft:dirt_path');
  f.soilLoss[0].at=at(f,4,0,6);
  assert.throws(()=>site(f,'routed',100),/未知或重复/);
});
test('locked random spread parameters and negative cell floors, never claiming a valid biome',()=>{
  const vanilla=path.join(process.env.GRADLE_USER_HOME||path.join(__dirname,'gradle-cache'),'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar');
  for(const [kind,jar,key] of [['farm',process.env.MOZU_BIC_JAR,'born_in_chaos_v1/worldgen/structure_set/farm'],
                               ['village',vanilla,'minecraft/worldgen/structure_set/villages']]){
    const {placement}=JSON.parse(archive(jar).read('data/'+key+'.json'));
    const [spacing,separation,salt]=sets[kind];
    assert.deepEqual(placement,{type:'minecraft:random_spread',spacing,separation,salt});
    for(const cell of [0,-5,2]){
      const [x,z]=start('-9223372036854775808',cell,-1,kind);
      assert.equal(Math.floor(x/spacing),cell);assert.equal(Math.floor(z/spacing),-1);
    }
  }
  const s=areas('-9303127');
  assert.equal(s.windows.length,8);
  assert.deepEqual(s.windows[0],{center:[1880,-3512],farmChunk:[116,-219],villageChunk:[118,-221],gap:2,distance:219});
  assert.ok(!s.terrainChecked&&!s.biomesChecked&&!s.runtimeAcceptancePassed);
  assert.throws(()=>areas('9223372036854775808'));
});
test('full village and farm samples, separate modes and partial evidence',()=>{
  const [a,b,w,z]=fixture(),out=verify(a,b,w,z);
  assert.deepEqual(out.pending,[]);assert.deepEqual(out.changed,[]);
  assert.equal(out.runtimeAcceptancePassed,false);
  assert.equal(out.farms[0].activity.harvests,1);assert.equal(out.farms[0].reload.refills,1);
  assert.deepEqual(out.village.same[0].sessionCandidates,['plains_engineer']);
  assert.ok(verify(a,b).pending.length>=3);
  assert.deepEqual(verify(a,b,undefined,z,'village').pending,[]);
  assert.deepEqual(verify(a,b,w,z,'farm').pending,[]);
});
test('reject broader filtering, missing original house details, incorrect accounting and replay',()=>{
  for(const edit of [
    (a,b)=>q(b).housingPools[pool].output--,(a,b)=>q(b).housingPools[pool].careers.plains_engineer++,
    a=>q(a).housingPools[pool].vanilla=60,a=>q(a).housingPools['other:houses']=q(a).housingPools[pool],
    a=>delete c(a).villages,a=>c(a).villages[0].careers[0].name='plains_random',
    (a,b)=>c(b).careerPieces++,(a,b,w,z)=>c(z).villages[0].vanillaHouses--,
    (a,b,w,z)=>c(z).fresh=true,(a,b,w)=>q(w).session=randomUUID(),
    (a,b,w,z)=>z.ledgerLoadId=b.ledgerLoadId,(a,b,w,z)=>q(z).seedGroup=randomUUID()
  ]){
    const f=fixture();edit(...f);assert.throws(()=>verify(...f));
  }
});
test('no attribution to an unrelated session pool, existing chunks or a village without its own evidence',()=>{
  for(const change of [a=>c(a).fresh=false,(a,b)=>c(b).villages[0].vanillaHouses=0,
    (a,b)=>q(b).housingPools[pool].careers={plains_machinist:12},a=>q(a).housingPools[pool].vanilla=0]){
    const f=fixture();change(...f);assert.ok(verify(...f.slice(0,2)).pending.some(x=>x.includes('同址的原版住宅')));
  }
});
test('altered provenance, duplicate entities, incorrect rotations and non-monotonic progress rejected',()=>{
  for(const change of [
    a=>farmer(a).jobCleared=true,(a,b)=>farmer(b).homeCleared=false,(a,b)=>farm(b).chest[1]++,
    (a,b,w)=>farm(w).spirits.push(randomUUID()),(a,b,w)=>farm(w).farmers.push(farmer(b)),
    (a,b,w,z)=>farmer(z).arrival='PENDING',a=>farmer(a).arrival='CLAIMED',
    (a,b,w)=>farmer(w).id=randomUUID(),(a,b,w,z)=>farm(z).spirits=[randomUUID()],
    (a,b,w)=>farmer(w).harvestsAt=1700,(a,b,w)=>farmer(w).lastTrade=53,(a,b,w,z)=>farmer(z).trades=0,
    (a,b,w,z)=>farmer(z).lastRefill++,(a,b,w,z)=>farm(z).ripe--,(a,b)=>farm(b).free=1,
    (a,b)=>farm(b).wheat=38,(a,b)=>farmer(b).offers[0].uses=17
  ]){
    const f=fixture();change(...f);assert.throws(()=>verify(...f));
  }
});
test('trade list, ripe wheat, an occupied POI or a single snapshot do not prove work',()=>{
  for(const [change,message] of [
    [r=>Object.assign(farmer(r),{trades:0,lastTrade:0}),'尚无新交易'],
    [r=>farmer(r).lastTrade=750,'成交后完成补货'],
    [r=>Object.assign(farmer(r),{plantings:0,plantingsAt:0}),'收割或补种'],
    [r=>farmer(r).job='ELSEWHERE','认领与占用'],[r=>farmer(r).offers.pop(),'交易不齐'],
    [r=>farmer(r).offers[0].base++,'交易不齐'],[r=>farmer(r).offers[1].quantity++,'交易不齐'],
    [r=>farm(r).spirits=[],'原南瓜'],[r=>farm(r).farmers=[],'带来源的农夫'],
    [r=>farm(r).bed='UNLOADED','未加载']
  ]){
    const f=fixture();change(f[2]);change(f[3]);assert.ok(verify(...f).pending.some(x=>x.includes(message)),message);
  }
});
test('zero-XP control can lose stock; assigned routed farmer needs independent ticket and activity evidence',()=>{
  const [a,b,w,z]=fixture();
  Object.assign(farmer(a),{profession:'minecraft:none',offers:[],initialized:false});
  farmer(b).arrival='PENDING';farmer(w).arrival=farmer(z).arrival='UNAVAILABLE';
  const report=verify(a,b,w,z);
  assert.deepEqual(report.pending,[]);
  assert.equal(report.farms[0].control.original,false);
  assert.equal(report.farms[0].activity.original,true);
  assert.ok(report.farms[0].activity.hints.some(x=>x.includes('UNAVAILABLE')));
  Object.assign(farm(w),{poi:'UNCLAIMED',free:1});
  assert.ok(verify(a,b,w,z).pending.some(x=>x.includes('认领与占用')));
});
test('report missing physical blocks separately from conditions that merit investigation',()=>{
  const f=fixture();
  Object.assign(farm(f[2]),{mobGriefing:false,randomTickSpeed:0,lit:0,wet:0,crate:'CHANGED',irrigation:'DRY'});
  const r=verify(...f);
  assert.equal(r.changed.length,2);assert.ok(r.farms[0].activity.hints.length>=4);
  const row=farm(f[1]);
  for(const [rotation,expected] of [['CLOCKWISE_90',[-20,71,9]],['COUNTERCLOCKWISE_90',[-12,71,-9]],['CLOCKWISE_180',[-25,71,-4]]]){
    row.rotation=rotation;
    assert.deepEqual(at(row,9,1,4),expected);
    assert.throws(()=>site(row,'routed',100));
  }
});

test('farm-specific removal evidence remains distinct from a current sighting',()=>{
  const [,b]=fixture(),row=farm(b),id=farmer(b).id;
  row.farmers=[];
  row.farmerEvents=[{id,time:b.gameTime,event:'UNLOADED_TO_CHUNK',x:1,y:2,z:3}];
  const read=()=>site(row,'routed',b.gameTime);
  assert.ok(read().pending.some(s=>s.includes('未见带来源')));
  assert.ok(read().hints.some(s=>s.includes('UNLOADED_TO_CHUNK')));
  row.farmerEvents[0].event='KILLED';
  assert.ok(read().hints.some(s=>s.includes('KILLED')));
  row.farmerEvents[0].time++;
  assert.throws(read,/离场记录异常/);
});

test('protection records are local observations, never evidence of a worker or a control intervention',()=>{
  const [a,b]=fixture(),row=farm(b);
  row.prevented={trampling:3,naturalHostiles:2};
  row.farmers=[];
  const result=site(row,'routed',b.gameTime);
  assert.deepEqual(result.preventedThisSession,row.prevented);
  assert.ok(result.pending.some(s=>s.includes('未见带来源')));
  farm(a).prevented=row.prevented;
  assert.throws(()=>site(farm(a),'control',a.gameTime),/对照组/);
  row.prevented.trampling=-1;
  assert.throws(()=>site(row,'routed',b.gameTime));
});

test('plot vitals and incoming pursuit are checked independently of sightings and conversion',()=>{
  const [a,b]=fixture(),row=farm(b),f=farmer(b);
  const read=()=>site(row,'routed',b.gameTime);
  row.prevented={trampling:0,naturalHostiles:0,blockedTargets:4,releasedTargets:1};
  farm(a).prevented=row.prevented;
  assert.throws(()=>site(farm(a),'control',a.gameTime),/对照组/);
  Object.assign(f,{position:at(row,12,2,4),health:18,maxHealth:20,insidePlot:true});
  assert.equal(read().vitals.health,18);
  assert.equal(read().preventedThisSession.releasedTargets,1);
  f.position=at(row,12,5,4);
  assert.throws(read,/农场边界/);
  f.insidePlot=false;
  assert.ok(read().hints.some(x=>x.includes('离开工作')));
  f.health=0;
  assert.ok(read().pending.some(x=>x.includes('生命为零')));
  row.farmers=[];
  const e={id:f.id,time:b.gameTime,x:0,y:64,z:1,event:'CONVERTED'};
  row.farmerEvents=[e,{...e,event:'DISCARDED'}];
  assert.ok(read().hints.some(x=>x.includes('转化')));
  assert.ok(read().pending.some(x=>x.includes('未见带来源')));
  e.actor='minecraft:zombie';
  assert.throws(read);
  e.event='KILLED';
  assert.throws(read);
  e.lastDamage='minecraft:mob_attack';
  assert.equal(read().farmerEvents[0].actor,e.actor);
});

test('old production is never counted twice and station visits cannot regress on reload',()=>{
  const group=fixture(),[,b,w,z]=group;
  for(const r of group)farm(r).access={room:'CLEAR',door:'CLEAR',stairs:'CLEAR',station:'CLEAR',field:'CLEAR'};
  for(const r of [b,w,z])Object.assign(farmer(r),{
    stationWorkAt:91,lastStationWorkAt:r===b?91:550,stationVisits:r===b?1:2,
    immediateReplants:r===b?0:1,immediateReplantsAt:r===b?0:800,bareHarvests:0,bareHarvestsAt:0
  });
  const row=verify(...group).farms[0];
  assert.equal(row.sinceInitial.immediateReplants,1);assert.equal(row.sinceInitial.stationVisits,1);
  assert.equal(row.sinceActivity.harvests,0);assert.equal(row.sinceActivity.stationVisits,0);
  const old=structuredClone(farmer(z));
  for(const patch of [{lastStationWorkAt:92},{stationVisits:3},{immediateReplants:2},
      {stationVisits:1,lastStationWorkAt:91},{bareHarvestsAt:900}]){
    Object.assign(farmer(z),patch);assert.throws(()=>verify(...group));
    Object.assign(farmer(z),old);
  }
  Object.assign(farmer(z),{harvests:2,harvestsAt:2000,bareHarvests:1,bareHarvestsAt:2000});
  const later=verify(...group).farms[0];
  assert.ok(later.reload.hints.some(h=>h.includes('空田')));
  assert.equal(later.sinceActivity.bareHarvests,1);
});
test('melee saves and production cells are session evidence, not a kill verdict',()=>{
  const [a,b]=fixture();
  for(const r of [a,b])farm(r).prevented={trampling:0,naturalHostiles:0,stoppedMelee:1,sparedBlocks:3};
  assert.throws(()=>site(farm(a),'control',a.gameTime),/对照组/);
  assert.equal(site(farm(b),'routed',b.gameTime).preventedThisSession.sparedBlocks,3);
  delete farm(b).prevented.stoppedMelee;
  assert.throws(()=>site(farm(b),'routed',b.gameTime));
});

test('sleep at the stamped home, next morning and new production are separate observations',()=>{
  const group=fixture(),[,b,w,z]=group;
  for(const r of group)farm(r).access={room:'CLEAR',door:'CLEAR',stairs:'CLEAR',station:'CLEAR',field:'CLEAR'};
  for(const r of [b,w,z]){
    farmer(r).rest={lodging:'CLAIMED',nights:1,nightDay:2,nightAt:80,sleepingHere:r===b,
      mornings:r===b?0:1,...(r===b?{}:{morningAt:500})};
    farmer(r).stationWorkAt=61;
  }
  let row=verify(...group).farms[0];
  assert.equal(row.activity.rest.morning,true);
  assert.equal(row.sinceInitial.mornings,1);assert.equal(row.sinceActivity.mornings,0);
  assert.equal(row.sinceInitial.nights,0);
  assert.equal(row.activity.rest.workAfter,false);
  assert.ok(row.activity.rest.harvestAfter&&row.activity.rest.plantAfter&&row.activity.rest.refillAfter);
  for(const r of [w,z])Object.assign(farmer(r),{stationVisits:2,lastStationWorkAt:540});
  assert.ok(verify(...group).farms[0].reload.rest.workAfter);
  const good=structuredClone(farmer(z).rest);
  for(const change of [{morningAt:2222},{lodging:'ASSIGNED'},{mornings:0},{nightAt:70},{nightDay:1},{mornings:2}]){
    farmer(z).rest={...good,...change};
    assert.throws(()=>verify(...group));
  }
  delete farmer(z).rest;assert.throws(()=>verify(...group),/过夜/);
});
test('a subsequent night cannot reuse last morning or historical production',()=>{
  const group=fixture(),[,b,w,z]=group;
  farmer(b).rest={lodging:'PENDING',sleepingHere:false,nights:0,mornings:0};
  for(const r of [w,z])farmer(r).rest={lodging:'CLAIMED',sleepingHere:true,nights:2,nightDay:4,nightAt:1500,mornings:1,morningAt:350};
  const state=verify(...group).farms[0].activity.rest;
  assert.ok(!state.morning&&!state.harvestAfter&&!state.plantAfter&&!state.refillAfter);
});

test('morning hints are bounded per shift, persist and do not manufacture production',()=>{
  const group=fixture(),[,b,w,z]=group;
  for(const r of group)farm(r).access={room:'CLEAR',door:'CLEAR',stairs:'CLEAR',station:'CLEAR',field:'CLEAR'};
  for(const r of [b,w,z]){
    farmer(r).rest={lodging:'CLAIMED',nights:1,nightDay:2,nightAt:80,sleepingHere:r===b,
      mornings:r===b?0:1,sameDay:r!==b,...(r===b?{}:{morningAt:500,hintMorning:500,
        hintAt:720,stationHints:1,fieldHints:0,lastHint:'STATION'})};
    farmer(r).stationWorkAt=61;
  }
  const row=verify(...group).farms[0];
  assert.equal(row.activity.rest.workAfter,false);
  assert.ok(row.activity.rest.harvestAfter);
  const old=farmer(z).rest;
  const returning={...old,returns:1,returnAt:780,returnAction:'CLAIM',reservedAt:780};
  for(const r of [w,z])farmer(r).rest={...returning};
  assert.equal(verify(...group).farms[0].reload.rest.workAfter,false);
  for(const bad of [{returns:0},{returnAt:781},{returnAction:'RETURN'},{reservedAt:782}]){
    farmer(z).rest={...returning,...bad};
    assert.throws(()=>verify(...group));
  }
  farmer(w).rest={...old};farmer(z).rest=old;
  for(const delta of [{stationHints:0},{stationHints:2},{hintAt:500},{hintAt:1700,stationHints:3},
    {hintAt:1700,fieldHints:1},{lastHint:'FIELD'},{sameDay:1},{hintAt:undefined}]){
    farmer(z).rest={...old,...delta};
    assert.throws(()=>verify(...group));
  }
  farmer(z).rest={...old,sameDay:false};
  assert.equal(verify(...group).farms[0].reload.rest.harvestAfter,false);
  farmer(z).rest={...old,hintAt:2100,hintMorning:1800,nightDay:3,nightAt:1700,morningAt:1800,
    nights:2,mornings:2,lastHint:'FIELD',stationHints:0,fieldHints:1};
  assert.equal(verify(...group).farms[0].reload.rest.fieldHints,1);
});
