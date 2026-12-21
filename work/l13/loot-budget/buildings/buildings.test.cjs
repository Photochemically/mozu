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
