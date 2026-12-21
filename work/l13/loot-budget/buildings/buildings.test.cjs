'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const path=require('node:path'),{execFileSync}=require('node:child_process');
const {openMc,openJar,modsDir}=require('../../loot-valuation/sources.cjs');
const {verify,compare}=require('../exterior/verify.cjs');
const {risk}=require('./check.cjs');
const policy=require('../../bridge/src/main/resources/b4/exterior-buildings-v1.json');
const rules=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const end='expedition:city_wrappers/minecraft/chests/end_city_treasure';
test('all registered roots resolve exactly once apart from the independent dungeon',()=>{
  const bins=[0,0,0,0,0,0];
  for(const id of Object.keys(rules.roots)){
    const row=risk(id,0);
    if(row===null){assert.equal(id,'minecraft:chests/simple_dungeon');bins[0]++;continue}
    const [family,grade,value]=row;
    assert(policy.families[family]||policy.city[family]);
    assert(value>0&&value<=720);bins[grade]++;
  }
  assert.deepEqual(bins,[1,17,43,8,6,3]);
  assert.equal(risk(end,0)[1],2);assert.equal(risk(end,3)[1],3);
  assert.equal(risk(end,-1)[0],'cellar');assert.equal(risk('minecraft:chests/end_city_treasure',0)[1],5);
  assert.equal(risk('lostcities:chests/raildungeonchest',-3)[0],'rail');
  assert.throws(()=>risk('minecraft:chests/nether_bridge',2));
});
test('29 structure IDs resolve to actual vanilla resources without cross-family overlap',()=>{
  const mc=openMc(),names=Object.values(policy.families).flat();
  assert.equal(names.length,29);assert.equal(new Set(names).size,29);
  for(const name of names) {
    const file='data/minecraft/worldgen/structure/'+name+'.json';
    assert(mc.names.includes(file),file);
    assert(JSON.parse(mc.read(file)).type.startsWith('minecraft:'));
  }
  for(const [name,[family]] of Object.entries(policy.vanilla)) {
    if(!name.includes('*'))assert(mc.names.includes('data/minecraft/loot_tables/chests/'+name+'.json'),name);
    assert(policy.families[family]);
  }
});
test('installed Lost Cities matches the public IMC, identity, floor and multi-chunk calls',()=>{
  const jar=openJar('lostcities-');
  assert.equal(jar.sha256,'1a473ca9e7a1040d5e3b402a42eddd7b2fc34a5f270f9c6d0c604f0c0faa8009');
  const pin=require('../../../mod-audit/manifest.json').find(m=>m.file.startsWith('lostcities-'));
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-p','-c','-classpath',path.join(modsDir(),pin.file),'mcjty.lostcities.LostCities',
      ...['ILostCities','ILostCityInformation','ILostChunkInfo','ILostChunkInfo$MultiBuildingInfo'].map(x=>'mcjty.lostcities.api.'+x)],
    {encoding:'utf8'});
  for(const name of ['String getLostCities\n','java/util/function/Function.apply','getLostInfo(net.minecraft.world.level.Level)',
    'getChunkInfo(int, int)','getRealHeight(int)','getCityLevel()','isCity()','getBuildingId()','getNumFloors()',
    'getNumCellars()','getMultiBuildingInfo()','buildingType()','offsetX()','offsetZ()','int w()','int h()'])
      assert(dump.replaceAll('\r','').includes(name),name);
});
function sample() {
  return {scope:'all_instances',exteriorLoot:[3063,3064].map((share,i)=>{
    const part=Math.floor(share*463/3312);
    return {sample:'a'+i,host:'minecraft:overworld',root:end,profile:'city',cap36:3600,mode:'SETTLE',state:'FINAL',
      kind:'chest',access:'no_player',raw36:600,planned36:500,protected36:0,held36:500,paid36:460,
      wouldRemove:0,removed:0,unpriced:0,watch:0,
      building:{id:'city/lostcities:foo/-1/4',family:'street',grade:2,floor:0,sites:2,limit36:3312,
        budget36:6127,share36:share,bonusShare36:part,dynamic36:856,allowed36:share,bonusLimit36:part,
        asked36:100,granted36:0,paidBonus36:0,conversions:1,extras:0,gems:0,wouldRestore:1,wouldBlock:0,ambiguous:0}};
  })};
}
function pending(row){
  row.state='PENDING';
  for(const k of 'access raw36 planned36 protected36 held36 wouldRemove removed unpriced watch paid36'.split(' '))delete row[k];
  for(const k of 'allowed36 bonusLimit36 asked36 granted36 paidBonus36 conversions extras gems wouldRestore wouldBlock ambiguous'.split(' '))delete row.building[k];
}
function captured(){
  const f=sample(),run='12345678abcd9000';
  for(const row of f.exteriorLoot)row.building.discovery=run;
  f.buildingDiscovery={run,host:'minecraft:overworld',filter:'city',mode:'SETTLE',running:true,stopped:'',
    chunks:3,rejectedChunks:0,sites:4,NO_EVIDENCE:1,UNLOADED:0,NOT_READY:0,attempts:3,retries:1,expired:0,abandoned:0,
    registered:2,groups:1,pending:1,CHANGED:1,CONFLICT:0,UNSUPPORTED:0,LIMIT:0,ERROR:0};
  return f;
}
test('a new run and its signed group have separate lifetimes and charges',()=>{
  const f=captured(),g=verify(f).discovery;
  assert.equal(g.session.pending,1);assert.equal(g.session.needsReview,false);
  assert.equal(g.batches[0].final,2);assert.equal(g.batches[0].debited36,920);
  const next=structuredClone(f);
  delete next.buildingDiscovery;
  assert.deepEqual(compare(f,next).after.discovery.batches,g.batches);
  const another=captured();another.buildingDiscovery.run='8888888888888888';
  assert(verify(another).discovery.session.needsReview);
  const stopped=captured();
  Object.assign(stopped.buildingDiscovery,{pending:0,abandoned:1,stopped:'operator',running:false});
  assert.equal(compare(f,stopped).after.discovery.session.abandoned,1);
  assert.throws(()=>compare(stopped,f));
});
test('discovery reviews never use a prior or manual success as session evidence',()=>{
  const {review}=require('./review.cjs');
  const f=captured(),s=f.buildingDiscovery;
  const ok=review(f);
  assert(ok.gaps.includes('autoQueue'));assert(ok.gaps.includes('autoRejected'));
  assert(!ok.gaps.includes('noSessionFinal'));
  Object.assign(s,{run:'0000000000000abc',sites:0,pending:0,groups:0,registered:0,chunks:0,CHANGED:0,retries:0,NO_EVIDENCE:0,attempts:0});
  const empty=review(f);
  for(const k of ['noFreshChunks','noAutoCandidates','noAutoGroups','noSessionFinal'])assert(empty.gaps.includes(k));
  assert.equal(empty.evidence.final,2);
  s.filter='village';s.expired=1;s.sites=1;s.attempts=8;s.retries=7;s.chunks=1;s.UNLOADED=8;
  assert(review(f).gaps.includes('incompleteAutoScan'));
});
test('legacy manual, pure pending, empty observations and cancelled batches stay distinct',()=>{
  assert(!verify(sample()).discovery);
  const f=captured();
  for(const row of f.exteriorLoot)pending(row);
  assert.equal(verify(f).discovery.batches[0].pending,2);
  const gone=structuredClone(f);gone.exteriorLoot=[];
  const delta=compare(f,gone);
  assert.equal(delta.missingPending,2);assert.equal(delta.after.discovery.session.missingSites,2);
  assert.equal(delta.after.discovery.session.needsReview,true);
  assert.equal(delta.after.discovery.batches.length,0);
});
test('auto proof omissions, reshuffled shares and impossible coverage are rejected',()=>{
  for(const change of [f=>delete f.exteriorLoot[0].building.discovery,f=>f.exteriorLoot.reverse(),
      f=>f.exteriorLoot[1].building.discovery='ffffffffffffffff',f=>f.buildingDiscovery.sites++,
      f=>f.buildingDiscovery.mode='SURVEY',f=>f.buildingDiscovery.filter='end',f=>f.buildingDiscovery.filter='?',f=>f.buildingDiscovery.host='minecraft:the_end',
      f=>f.buildingDiscovery.groups=0,f=>f.buildingDiscovery.attempts++,f=>f.buildingDiscovery.NO_EVIDENCE++,f=>f.buildingDiscovery.running=false,
      f=>f.buildingDiscovery.chunks=4097,f=>f.buildingDiscovery.run=23,f=>f.buildingDiscovery.extra='no']){
    const f=captured();change(f);assert.throws(()=>verify(f));
  }
  const older=captured();older.buildingDiscovery.chunks++;
  assert.throws(()=>compare(older,captured()));
  const manual=sample();for(const row of manual.exteriorLoot)pending(row);
  assert.throws(()=>compare(manual,captured()));
});
test('pending shares remain unavailable, overflow and interrupted rolls are different',()=>{
  const a=sample(),[p,h]=a.exteriorLoot;pending(p);
  h.state='HELD';delete h.paid36;delete h.building.paidBonus36;
  const result=compare(a,sample());
  const [group]=result.before.buildings;
  assert.equal(group.held,1);assert.equal(group.reserved36,3063);assert.equal(group.dynamicReserved36,428);
  assert.equal(group.debited36,500);assert.equal(result.after.buildings[0].debited36,920);
  assert.equal(result.advanced,2);
  h.building.asked36--;assert.throws(()=>compare(a,sample()));
});
test('survey reports actual uncapped bonus without buying more room',()=>{
  const a=sample();
  for(const row of a.exteriorLoot){
    Object.assign(row,{mode:'SURVEY',held36:600,paid36:600});row.building.paidBonus36=100;
  }
  const [g]=verify(a).buildings;
  assert.equal(g.debited36,1000);assert.equal(g.wouldRestore,2);assert.equal(g.dynamicDebit36,0);
  a.exteriorLoot[0].building.paidBonus36=0;assert.throws(()=>verify(a));
});
test('policy drift, malformed IDs, missing boxes, unauthorized credits and changing samples are rejected',()=>{
  for(const change of [a=>a.pop(),a=>a[0].building.grade++,a=>a[0].building.floor=-1,
    a=>a[0].building.share36++,a=>a[0].building.dynamic36++,a=>a[1].building.id+='/-1',
    a=>a[1].building.paidBonus36++,a=>a[1].building.conversions=0,
    a=>a[0].building.bonusLimit36=999,a=>a[0].building.wouldRestore=0]){
    const a=sample();change(a.exteriorLoot);assert.throws(()=>verify(a));
  }
  const a=sample();a.exteriorLoot[0].paid36--;assert.throws(()=>compare(a,sample()));
});
test('the first chest cannot use another pending share, even when the individual cap permits it',()=>{
  const a=sample(),[p,f]=a.exteriorLoot;pending(p);
  Object.assign(f,{raw36:3400,held36:3300,planned36:3300,paid36:3300});
  f.building.allowed36=3312;
  assert.throws(()=>verify(a));
  f.building.allowed36=3064;f.protected36=3300;
  assert.equal(verify(a).buildings[0].protectedException36,236);
});
test('shared funds cannot lift a box above the policy carry ceiling',()=>{
  const a=sample(),[f]=a.exteriorLoot;
  f.building.allowed36=3187;f.building.bonusLimit36=445;verify(a);
  f.building.allowed36++;assert.throws(()=>verify(a));
  f.building.allowed36--;f.building.bonusLimit36++;assert.throws(()=>verify(a));
});
test('survey, settlement and standalone samples remain separate, malformed building keys fail',()=>{
  const a=sample(),[b]=a.exteriorLoot;
  const other=structuredClone(b);
  delete other.building;Object.assign(other,{sample:'bb',raw36:500});
  a.exteriorLoot.push(other);
  assert.equal(Object.keys(verify(a).groups).length,2);
  for(const r of a.exteriorLoot.slice(0,2))r.building.id='city/lostcities:foo/1/2/3';
  assert.throws(()=>verify(a));
});
test('current Java policy reproduces matched baseline, reverse, full carry and synthetic bonus pressure',()=>{
  const {output,calculate}=require('./project.cjs'),data=calculate();
  assert.deepEqual(data,require(output));
  assert.equal(data.draws,19872);assert.equal(data.trials,216);
  const total=(variant,field)=>data.rows.reduce((sum,r)=>sum+r[variant][field],0);
  for(const row of data.rows){
    for(const s of [row.baseline,row.stress,row.fullCarry]){
      assert.equal(s.emptyAfterCut,0);assert.equal(s.reverseEmptyAfterCut,0);
      assert(s.forward<=row.limit+s.protectedOver+0.002);
    }
    assert(row.stress.asked>row.stress.approved&&row.stress.approved>0);
    assert(row.stress.approved<=row.dynamic);
    assert(row.stress.blocked>0);
    assert(row.baseline.forward<=row.raw);
  }
  assert(total('baseline','meanOrderGap')<0.65*total('fullCarry','meanOrderGap'));
  assert(total('baseline','forward')>0.96*total('fullCarry','forward'));
  assert(total('stress','restored')>0);
});
const {review}=require('./review.cjs');
test('no sample and a standalone sample never prove a building path',()=>{
  const a=sample();
  for(const r of a.exteriorLoot){delete r.building;r.raw36=500}
  for(const exteriorLoot of [[],a.exteriorLoot]){
    const b=review({scope:'all_instances',exteriorLoot});
    assert.equal(b.sites,0);assert(b.gaps.includes('noBuildings'));assert.equal(b.evidence.final,0);
  }
});
test('a final followed by a matching final has evidence, advancing a pending row alone does not',()=>{
  const a=sample();pending(a.exteriorLoot[0]);
  const v=review(a,sample());
  assert.equal(v.completeGroups,1);assert.equal(v.evidence.unchangedFinal,1);
  assert.equal(v.evidence.noPlayer,2);assert.equal(v.evidence.partialSlots,2);
  assert.equal(v.byGrade['SETTLE 2'].paid36,920);assert(v.gaps.includes('gems'));
  assert(!v.gaps.includes('grade2'));assert(v.gaps.includes('grade3'));
  const b=sample();b.exteriorLoot[1].paid36--;assert.throws(()=>review(a,b));
});
test('pending and interrupted rows never count as dynamic outcomes',()=>{
  const a=sample(),[p,h]=a.exteriorLoot;pending(p);h.state='HELD';
  delete h.paid36;delete h.building.paidBonus36;
  const v=review(a);
  assert.equal(v.held,1);assert.equal(v.pending,1);assert.equal(v.completeGroups,0);
  assert.equal(v.evidence.conversions,0);assert.equal(v.evidence.final,0);
});
test('a survey can show a proposed restoration but never an applied restoration',()=>{
  const a=sample();
  for(const r of a.exteriorLoot)Object.assign(r,{mode:'SURVEY',held36:600});
  const v=review(a);
  assert.equal(v.evidence.restorePlanned,2);assert.equal(v.evidence.restoreInSettlement,0);
  assert(v.gaps.includes('restoreInSettlement'));assert(v.gaps.includes('SETTLE'));
});

function journal(){
  const a=captured();
  a.buildingDiscovery.chunks=22;
  a.buildingDiscovery.batch={cursor:8,length:19,deferrals:2,deferred:0,resumes:0,slices:1,paused:false,nativeOnly:{}};
  return a;
}
test('saved discovery pauses, restarts the current pass and refuses unconfirmed progress',()=>{
  const a=journal(),paused=journal();
  Object.assign(paused.buildingDiscovery.batch,{paused:true,cursor:0,length:0});
  assert(review(a,paused).gaps.includes('autoPaused'));
  const bad=structuredClone(paused);
  bad.buildingDiscovery.batch.paused=false;
  assert.throws(()=>compare(paused,bad));
  bad.buildingDiscovery.batch.resumes=1;compare(paused,bad);
  const deferred=structuredClone(bad);
  deferred.buildingDiscovery.batch.deferred=1;
  assert(review(bad,deferred).gaps.includes('waitingForGeneration'));
  assert.throws(()=>compare(deferred,a));
});
test('a pending slice cannot be finished, beyond coverage or parked at the same time',()=>{
  const a=journal();assert(review(a).gaps.includes('inProgressSlice'));
  for(const patch of [{cursor:9},{length:8},{length:24},{resumes:-1},{deferred:1},{paused:true},{slices:0}]){
    const bad=journal();Object.assign(bad.buildingDiscovery.batch,patch);assert.throws(()=>verify(bad));
  }
  assert.throws(()=>compare(a,captured()));
});
test('archaeology and temple observations never become ordinary or payable samples',()=>{
  const a=journal();a.buildingDiscovery.filter='all';
  const obs=a.buildingDiscovery.batch.nativeOnly={TEMPLE:1,PYRAMID:2,TRAIL_RARE:7};
  const v=verify(a);assert.equal(v.samples,2);assert.equal(v.discovery.batches[0].debited36,920);
  const b=structuredClone(a);delete b.buildingDiscovery.batch.nativeOnly.TEMPLE;
  assert.throws(()=>compare(a,b));
  a.buildingDiscovery.filter='city';assert.throws(()=>verify(a));
  a.buildingDiscovery.filter='all';obs.TEMPLE=-1;assert.throws(()=>verify(a));
  delete obs.TEMPLE;obs.UNKNOWN=1;assert.throws(()=>verify(a));
});
test('signed compact containers are accounted within one building with exact menu bounds',()=>{
  const a=journal(),[h,d]=a.exteriorLoot;
  h.kind='hopper';d.kind='dropper';
  const out=review(a,structuredClone(a));
  assert.equal(out.compat.coverage.hopper.stable,1);assert.equal(out.compat.coverage.dropper.final,1);
  assert.equal(out.buildings,1);assert.equal(out.byGrade['SETTLE 2'].paid36,920);
  for(const [r,slots] of [[h,5],[d,9]]){
    r.access='player';r.menu={status:'MIXED',added:slots*64,removed:1,value36:1000,unpriced:0,debit36:0};
    verify(a);r.menu.added++;assert.throws(()=>verify(a));delete r.menu;
  }
  h.kind='dispenser';assert.throws(()=>verify(a));
});

test('remote block members keep shares, need a live witness and cannot change provenance',()=>{
  const f=captured(),rows=f.exteriorLoot;
  rows[0].building.detached=true;
  const [g]=verify(f).buildings;
  assert.equal(g.detached,1);assert.equal(g.detachedFinal,1);assert.equal(g.budget36,6127);
  const copy=structuredClone(f);delete copy.exteriorLoot[0].building.detached;
  assert.throws(()=>compare(f,copy));
  rows[1].building.detached=true;assert.throws(()=>verify(f));
  delete rows[1].building.detached;delete rows[0].building.discovery;
  assert.throws(()=>verify(f));
});
test('side results stay out of whole-building charges and require append-only history',()=>{
  const f=captured(),d=f.buildingDiscovery;
  const sample={root:'minecraft:archaeology/desert_pyramid',stage:'SELECTED',items:[{item:'minecraft:diamond',count:1,unit36:360}],known36:360,unknown:0};
  d.sideRewards={samples:[sample],skipped:0};
  assert.throws(()=>verify(f));d.filter='all';
  const next=structuredClone(f);
  next.buildingDiscovery.sideRewards.samples.push({...sample,stage:'SPAWNED',parent:1});
  const r=compare(f,next).after;
  assert.equal(r.discovery.rewards.spawned,1);assert.equal(r.discovery.rewards.pending,0);
  assert.equal(r.buildings[0].budget36,6127);assert.throws(()=>compare(next,f));
  delete next.buildingDiscovery.sideRewards;assert.throws(()=>compare(f,next));
});

test('parked candidates are a disjoint pending subset, cleared by pause',()=>{
  const a=journal(),batch=a.buildingDiscovery.batch;
  batch.parked=1;
  assert.throws(()=>verify(a)); // the single pending task is already scanning
  Object.assign(batch,{cursor:0,length:0});
  assert(review(a).gaps.includes('waitingForLoad'));
  for(const patch of [{parked:2},{parked:0},{paused:true},{deferred:1}]){
    const bad=structuredClone(a);Object.assign(bad.buildingDiscovery.batch,patch);assert.throws(()=>verify(bad));
  }
});

function personalBatch(){
  const s=journal(),d=s.buildingDiscovery;
  const candidate={root:'minecraft:archaeology/desert_pyramid',stage:'SELECTED',
    items:[{item:'minecraft:diamond',count:2,unit36:360}],known36:720,unknown:0};
  Object.assign(d,{witnessed:true,filter:'all',balanced:true,decisions:1,
    sideRewards:{samples:[candidate,{...candidate,stage:'SPAWNED',parent:1}],skipped:0,receipts:[
      {sample:2,slot:0,window:2,action:'DROP',amount:0},
      {sample:2,slot:0,window:2,action:'PICKUP',amount:2,actor:1}]}});
  s.exteriorIntegrity=s.exteriorLoot.map(r=>({sample:r.sample,finding:'SPENT'}));
  for(const r of s.exteriorLoot)r.building.shared={};
  const box=s.exteriorLoot[0];
  Object.assign(box,{access:'player',menuPath:'slot',menuOwner:'PLAYER_SLOTS',
    menu:{status:'CLEAN',added:0,removed:0,unpriced:0,value36:0,debit36:0},
    deliveries:[{to:'PLAYER',key:'probe:paper',item:'minecraft:paper',count:32,delay:4,unit36:36,
      state:'PAID',room36:576,sent:16,debit36:576,proof:'READ_BACK'}]});
  box.building.shared['probe:paper']={window:2,through:2,actor:1,earned36:720,prior36:0,room36:576,sequence:0};
  return s;
}
test('pickup receipts reduce only personal supplements, not the whole-building base',()=>{
  const f=personalBatch(),z=verify(f),d=z.discovery;
  assert.equal(d.arrivals.picked,2);assert.equal(d.arrivals.eligible36,720);
  assert.equal(d.personal.debited36,576);assert.equal(d.personal.checked,1);
  assert.equal(z.buildings[0].debited36,920+576);assert.equal(d.session.needsReview,false);
  assert.equal(review(f).discovery.integrity.counts.SPENT,2);
});
test('a delayed offer can acquire exactly one immutable decision after menu closure',()=>{
  const later=personalBatch(),before=structuredClone(later),box=before.exteriorLoot[0];
  before.buildingDiscovery.decisions=0;box.building.shared={};
  Object.assign(box.deliveries[0],{state:'WAITING',proof:'BOUND',sent:0,room36:0,debit36:0});
  assert.equal(compare(before,later).after.discovery.personal.debited36,576);
  assert.throws(()=>compare(later,before));
  const changed=structuredClone(later);
  Object.assign(changed.exteriorLoot[0].building.shared['probe:paper'],{actor:0,earned36:0,room36:864});
  assert.throws(()=>compare(later,changed));
});
test('pickups cannot pay before spawn, spoof actors or disappear from a later snapshot',()=>{
  for(const mutation of [
    a=>a[1].sample=1,a=>a[1].amount=3,a=>a[1].actor=2,a=>a[0].actor=1,a=>a.shift(),
    a=>a[1].action='STORE',a=>a[1].player='raw',a=>a.push({...a[1]}),a=>a[0].action='REFUSED'
  ]){
    const f=personalBatch();mutation(f.buildingDiscovery.sideRewards.receipts);
    assert.throws(()=>verify(f));
  }
  const a=personalBatch(),b=structuredClone(a);
  b.buildingDiscovery.sideRewards.receipts[0].window=1;
  verify(b);assert.throws(()=>compare(a,b));
});
test('a receipt suffix cannot rewrite an earlier allowance or be spent by a different actor',()=>{
  for(const mutation of [
    q=>q.window=1,q=>q.through=1,q=>q.through=3,q=>q.actor=2,q=>q.prior36=1,q=>q.room36=864,
    q=>q.earned36=0,q=>q.sequence=-1
  ]){
    const f=personalBatch();mutation(f.exteriorLoot[0].building.shared['probe:paper']);
    assert.throws(()=>verify(f));
  }
  const a=personalBatch(),b=structuredClone(a);
  b.buildingDiscovery.sideRewards.samples.push({...structuredClone(a.buildingDiscovery.sideRewards.samples[0])});
  b.buildingDiscovery.sideRewards.samples.push({...structuredClone(a.buildingDiscovery.sideRewards.samples[1]),parent:3});
  b.buildingDiscovery.sideRewards.receipts.push({sample:4,slot:0,action:'DROP',amount:0,window:2},
    {sample:4,slot:0,action:'PICKUP',amount:1,window:2,actor:2},{sample:4,slot:0,action:'PICKUP',amount:1,window:2,actor:1});
  const d=compare(a,b).after.discovery;
  assert.equal(d.arrivals.actors,2);assert.equal(d.arrivals.eligible36,1440);assert.equal(d.personal.debited36,576);
});
test('a physical audit cannot be omitted, duplicated, or treat a replay as delivered',()=>{
  for(const mutation of [f=>delete f.exteriorIntegrity,f=>f.exteriorIntegrity.pop(),
    f=>f.exteriorIntegrity[1].sample='a0',f=>f.exteriorIntegrity[1].finding='MATCH',
    f=>f.buildingDiscovery.decisions=2,f=>delete f.exteriorLoot[1].building.shared,
    f=>f.buildingDiscovery.filter='city',f=>f.buildingDiscovery.balanced=false]){
    const f=personalBatch();mutation(f);assert.throws(()=>verify(f));
  }
  const f=personalBatch();
  f.exteriorIntegrity[0].finding='REPLAY';f.exteriorIntegrity[1].finding='UNLOADED';
  const s=review(f);
  assert.equal(s.discovery.session.needsReview,true);assert.deepEqual(s.discovery.integrity.issues,['a0']);
  assert(s.gaps.includes('physicalConflict')&&s.gaps.includes('physicalUnchecked'));
});
test('a stopped or archived batch keeps budget history without borrowing evidence from a new session',()=>{
  const s=personalBatch();
  delete s.buildingDiscovery;delete s.exteriorIntegrity;
  const z=verify(s).discovery;
  assert.equal(z.personal.archived,1);assert.equal(z.personal.checked,0);assert.equal(z.arrivals,undefined);
});
test('guide fallback, split gifts and undelivered stacks remain distinguishable',()=>{
  const {replay}=require('./receipts.cjs');
  const samples=[
    {root:'apotheosis:book',stage:'GENERATED',items:[{count:1,unit36:100}]},
    {root:'immersiveengineering:gameplay/hero_of_the_village/machinist',stage:'GENERATED',items:[{count:6,unit36:720},{count:2}]}
  ];
  const e=(sample,action,amount,actor,slot=0)=>({sample,slot,action,amount,window:3,...(actor?{actor}:{})});
  const receipts=[e(1,'FULL',0,1),e(1,'DROP',0),e(1,'PICKUP',1,2),e(2,'DROP',0),e(2,'PICKUP',1,1),
    e(2,'PICKUP',3,2),e(2,'DROP',0,null,1),e(2,'PICKUP',1,2,1)];
  const r=replay({samples,receipts});assert.equal(r.result.protected36,100);assert.equal(r.result.outstanding,3);
  assert.equal(r.result.unknown,1);assert.equal(r.earned({through:8,actor:2,window:3}),2160);
  assert.equal(r.earned({through:8,actor:1,window:3}),720);
  receipts.push(e(2,'REVIEW',0));assert.equal(replay({samples,receipts}).result.review,1);
  receipts.push(e(2,'PICKUP',1,1));assert.throws(()=>replay({samples,receipts}));
});

test('合测工具分别核实新增实收、上限缩减、延迟扣款、稳定重开与匿名历史',()=>{
  const {inspect}=require('./arrivals.cjs');
  const s=personalBatch(),r=s.exteriorLoot[0],b=r.building.shared;
  s.buildingDiscovery.decisions=2;
  const p=b['probe:paper'];delete b['probe:paper'];b['balance:paper']=p;
  Object.assign(r.deliveries[0],{key:'balance:paper',delay:0});
  b['balance:bread']={...p,sequence:1,prior36:576,room36:0};
  r.deliveries.push({key:'balance:bread',item:'minecraft:bread',count:1,to:'PLAYER',delay:40,unit36:36,
    state:'CAPPED',sent:0,room36:0,debit36:0,proof:'CHECKED'});
  const early=structuredClone(s),box=early.exteriorLoot[0];
  early.buildingDiscovery.decisions=0;early.buildingDiscovery.sideRewards.receipts.pop();
  box.building.shared={};
  for(const g of box.deliveries)Object.assign(g,{state:'WAITING',proof:'BOUND',sent:0,room36:0,debit36:0});
  const first=inspect(early,s);assert.equal(first.newGains['minecraft:archaeology/desert_pyramid'].pickup,2);
  assert.deepEqual(first.gaps,['needStableReopen']);
  const second=inspect(s,structuredClone(s));assert.equal(second.newEvents,0);assert.deepEqual(second.gaps,[]);
  assert.equal(second.probes[0].paper,16);assert.equal(second.probes[0].bread,0);
  const remote=structuredClone(s);remote.exteriorIntegrity[0].finding='UNLOADED';
  assert(inspect(s,remote).gaps.includes('probeNotObservedSpent'));
  const live=structuredClone(s);
  Object.assign(live.exteriorLoot[0].deliveries[0],{state:'WRITING',proof:'CHECKED',sent:0});
  assert(inspect(live,s).gaps.includes('needStableReopen'));
  const bad=structuredClone(s);bad.exteriorLoot[0].building.shared['balance:bread'].sequence=2;
  assert.throws(()=>verify(bad));
  const anon=structuredClone(s);
  for(const q of Object.values(anon.exteriorLoot[0].building.shared))Object.assign(q,{actor:0,earned36:0,room36:864-q.prior36});
  assert.equal(verify(anon).discovery.personal.unlinked,2);
  anon.exteriorLoot[0].building.shared['balance:bread'].sequence=2;assert.throws(()=>verify(anon));
});

test('新档按建筑等级重算，旧批次不得途中切换到分档限额',()=>{
  const s=personalBatch(),v=structuredClone(s);
  v.buildingDiscovery.scale=2;
  for(const r of v.exteriorLoot)r.building.scale=2;
  assert.throws(()=>verify(v));
  const b=v.exteriorLoot[0];b.building.shared['probe:paper'].room36=144;
  Object.assign(b.deliveries[0],{room36:144,sent:4,debit36:144});
  assert.equal(verify(v).discovery.personal.debited36,144);
  assert.throws(()=>compare(s,v));
  delete v.exteriorLoot[1].building.scale;
  assert.throws(()=>verify(v));
});
test('成对定向核查不把旧的拾取或已结案的路线算进下一轮',()=>{
  const {check}=require('./route.cjs');
  const a=personalBatch(),z=structuredClone(a),rr=z.buildingDiscovery.sideRewards;
  rr.samples.push(structuredClone(rr.samples[0]),{...structuredClone(rr.samples[1]),parent:3});
  const ground={sample:4,slot:0,window:2,action:'DROP',amount:0},host=z.buildingDiscovery.host;
  rr.receipts.push(ground,{...ground,action:'HOPPER',amount:2,intake:{host,before:2,increase:2,left:0}});
  const report=check(a,z,'HOPPER');
  assert.deepEqual(report.gaps,[]);assert.equal(report.amount,2);
  assert.deepEqual(check(z,z,'HOPPER').gaps,['noLinkedRoute']);
  assert.deepEqual(check(a,z,'PICKUP').gaps,['noLinkedRoute']);
  rr.receipts[0].window=1;assert.throws(()=>check(a,z,'HOPPER'));
});

test('保护批次必须携带可核的箱位顺序和余额，不接受挪用或跨版本置换',()=>{
  const v=personalBatch();v.buildingDiscovery.scale=3;
  for(const r of v.exteriorLoot)r.building.scale=3;
  const b=v.exteriorLoot[0],q=b.building.shared['probe:paper'];
  q.room36=144;Object.assign(b.deliveries[0],{room36:144,sent:4,debit36:144});
  assert.throws(()=>verify(v));
  q.reserve={free36:144,locked36:0,pending:[]};
  assert.equal(verify(v).discovery.personal.debited36,144);
  for(const bad of [{free36:143},{locked36:1},{pending:[0]},{pending:[1,1]}]){
    const w=structuredClone(v);Object.assign(w.exteriorLoot[0].building.shared['probe:paper'].reserve,bad);
    assert.throws(()=>verify(w));
  }
  v.exteriorLoot[1].building.scale=2;assert.throws(()=>verify(v));
});
