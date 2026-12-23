'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const path=require('node:path'),fs=require('node:fs');
const {archive}=require('../../audit-lib.cjs');
const {openMc}=require('../../loot-valuation/sources.cjs');
const {types,verify,compare}=require('./verify.cjs');
const {summarize}=require('./summarize.cjs');
const bridge=path.resolve(__dirname,'../../bridge');
const fixture=require('../../bridge/build/reports/b4-harvest-fixture.json');
const output=path.join(bridge,'build/libs/expedition-dimdoors-bridge-0.3.0-dev.jar');
const jar=archive(output),mc=openMc(),json=name=>JSON.parse(jar.read(name));
const names='dev/expedition/bridge/',source=name=>fs.readFileSync(path.join(bridge,'src/main/java',names,name+'.java'),'utf8')
  .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'').replace(/\s+/g,'');
const wda=k=>source('content/wda/'+k);

function report(key='settle',account=fixture[key]) {
  const l=structuredClone(account),m=l.structureMaterials;
  const id='00112233-4455-6677-8899-'+(key==='survey'?'aabbccddeeff':'ffeeddccbbaa');
  const samples=m.harvest.groups.flatMap(row=>row.examples.map(p=>{
    const expected=p.decision==='replace'?row.replacement:row.id;
    return {...p,source:row.id,expected,actual:expected,status:'match'};
  }));
  l.harvestInspection={samples,matches:samples.length,unloaded:0,changed:0,outside:0};
  return {scope:id,portalCount:1,portals:[{id,phase:'READY',effectiveTier:l.tier,structure:l.target}],buildingLoot:l};
}
test('all 100 layouts agree with independent NBT rotation, chunk boundaries and family allocation',()=>{
  assert.deepEqual(summarize(),require('./results.json'));
});
test('single-instance reads compare Java survey, first payment and replay without exposing personal fields',()=>{
  const a=report('survey'),b=report(),c=report('replay');
  assert.equal(verify(a).harvest36,0);assert.equal(verify(b).state,'sampled');
  assert.equal(compare(a,b).comparison,'same_counts');
  assert.equal(compare(b,c).newSites,1);
  assert.equal(compare(c,report('replay')).sameAccount,true);
  assert.equal(verify(c).gemPoints,6);assert.equal(verify(c).goods36,1728);
  assert(!JSON.stringify(compare(b,c)).includes(c.scope));
  assert.throws(()=>compare(c,b),/已用箱位消失/);
  assert.throws(()=>compare(b,a),/不同实例/);
  const alt=report();alt.buildingLoot.structureMaterials.harvest.sitesCRC32++;
  assert.throws(()=>compare(b,alt),/回执已改变/);
  const swap=report('replay');swap.buildingLoot.used[0].x++;
  assert.throws(()=>compare(c,swap),/已用箱位消失/);
});
test('field endowment is not an opened chest or a second harvest allowance',()=>{
  const r=report(),l=r.buildingLoot;
  l.field={house:'',house36:0,crates:0,opened:0,crate36:0,graves:['grave_feral'],
    credits:3,terrain36:108,fixed36:927,total36:1035};
  l.remaining36-=1035;l.goods36+=1035;
  assert.equal(verify(r).ledger,'balanced');
  assert.throws(()=>compare(report(),r),/附属物资/);
  l.goods36+=1035;l.remaining36-=1035;
  assert.throws(()=>verify(r));
});
test('unloaded, mined and missing samples never become confirmed block matches',()=>{
  for(const status of ['changed','unloaded','outside']) {
    const r=report(),inspection=r.buildingLoot.harvestInspection,s=inspection.samples[0];
    inspection.matches--;inspection[status]++;s.status=status;
    if(status==='changed')s.actual='minecraft:air';else delete s.actual;
    if(status==='outside')assert.throws(()=>verify(r),/越过/);
    else {
      assert.equal(verify(r).state,status==='changed'?'changed':'partial');
      assert.equal(compare(report(),r).sameAccount,true);
    }
    inspection.samples.pop();
    assert.throws(()=>verify(r));
  }
});
test('zero sources and observation-only sources are inconclusive even with a balanced account',()=>{
  for(const watch of [true,false]) {
    const a=report('survey'),l=a.buildingLoot,m=l.structureMaterials,h=m.harvest;
    h.groups=h.groups.filter(row=>watch&&row.surveyOnly);
    h.positions=h.observed=watch?1:0;m.allBlockCount=m.blockCount+h.positions;
    const q=l.harvestInspection;
    q.samples=q.samples.filter(row=>watch&&row.source==='minecraft:glowstone');q.matches=q.samples.length;
    assert.equal(verify(a).state,watch?'observation_only':'no_sources');
    assert.equal(compare(a,report()).comparison,'different_counts');
  }
});
test('malformed, truncated, duplicate, repriced or overspent exports are refused',()=>{
  for(const edit of [
    r=>r.scope='all_instances',r=>r.portals[0].phase='GENERATING',r=>r.portals[0].effectiveTier=1,
    (r,l)=>l.status='unregistered',(r,l)=>l.truncated=true,(r,l)=>l.remaining36++,
    (r,l)=>l.signedSites=41,(r,l)=>l.used[0].gemPoints++,(r,l)=>l.used[0].goods36++,
    (r,l)=>l.used[0].table='minecraft:chests/abandoned_mineshaft',(r,l)=>l.structure36++,
    (r,l,m)=>m.reserved36=l.cap36,(r,l,m)=>m.sources[0].debit36++,(r,l,m)=>m.display36++,
    (r,l,m,h)=>h.groups[0].unit36++,(r,l,m,h)=>h.groups[0].kept++,(r,l,m,h)=>h.groups.push(h.groups[0]),
    (r,l,m,h)=>h.groups[0].replacement='minecraft:air',(r,l,m,h)=>h.groups.at(-1).unit36=0,
    (r,l,m,h)=>h.groups[0].examples[0].x=9,(r,l,m,h)=>h.ceiling36++,
    (r,l)=>l.harvestInspection.samples[0].actual='minecraft:air'
  ]) {
    const r=report('replay'),l=r.buildingLoot,m=l.structureMaterials;
    edit(r,l,m,m.harvest);
    assert.throws(()=>verify(r),String(edit));
  }
});
test('packaged gate stays optional, and read-only inspection cannot request chunks or read inventories',()=>{
  const file='data/expedition_bridge/expedition_tech/material_harvest.json';
  assert.deepEqual(require('./harvest-pack/'+file),{schema:1,max_percent:15});
  assert(!jar.names.includes(file));
  for(const name of ['domain/HarvestBudget','content/wda/HarvestPlacement','content/wda/HarvestReceipt','content/wda/HarvestInspection'])
    assert(jar.names.includes(names+name+'.class'));
  const inspection=wda('HarvestInspection');
  assert(inspection.includes('getChunkNow(')&&inspection.includes('bounds.contains('));
  assert(!/\.getChunk\(|\.setBlock\(|\.getBlockEntity\(|\.getItem\(|addRegionTicket/.test(inspection));
  assert(wda('GemFill').includes('HarvestInspection.append(loot,portal,level)'));
  const step=wda('HarvestPlacement');
  assert(step.includes('if(!k.watch())FILL.put(')&&step.includes('if(!group.settle())continue;'));
  assert(step.includes('Math.min(maxBlocks,128)')&&step.includes('System.nanoTime()-started>=budgetNanos'));
  assert(!/destroyBlock|addRegionTicket|spawnAtLocation|getBlockEntity/.test(step));
  assert(wda('MaterialCapture').includes('policy.harvestPercent()>0?newHarvestPlacement():null'));
});
test('all 29 sources resolve and only the priced 15 use replacements',()=>{
  assert.equal(types.size,29);
  assert.equal([...types.values()].filter(t=>t.family).length,15);
  for(const [id,t] of types) {
    mc.read('assets/minecraft/blockstates/'+id.slice(10)+'.json');
    if(!t.family) {assert.equal(t.unit36,null);assert.equal(t.replacement,null);continue;}
    assert(!types.has(t.replacement));
    assert(t.unit36>0);
    if(t.replacement.startsWith('minecraft:')) {
      const fill=t.replacement.slice(10);
      mc.read('assets/minecraft/blockstates/'+fill+'.json');
      const drop=mc.read('data/minecraft/loot_tables/blocks/'+fill+'.json').toString();
      for(const original of types.keys())assert(!drop.includes('"'+original+'"'),fill);
    }
  }
});
test('sealed shelf has no item, loot or movement and keeps the ordinary enchantment tag',()=>{
  const id='expedition_bridge:archive_shelf';
  const reg=source('portal/ExpeditionDoors');
  assert(reg.includes('BLOCKS.register("archive_shelf",()->newBlock(BlockBehaviour.Properties.copy(Blocks.BOOKSHELF).pushReaction(PushReaction.BLOCK).noLootTable()))'));
  assert(!reg.includes('newBlockItem('));
  for(const file of jar.names.filter(f=>/^data\/[^/]+\/(recipes|loot_tables)\/.*\.json$/.test(f)))
    assert(!file.includes('archive_shelf')&&!jar.read(file).toString().includes(id),file);
  for(const tag of ['create/tags/blocks/non_movable','minecraft/tags/blocks/mineable/axe','minecraft/tags/blocks/enchantment_power_provider']){
    const t=json('data/'+tag+'.json');assert(!t.replace&&t.values.includes(id));
  }
  for(const lang of ['zh_cn','en_us'])assert(json('assets/expedition_bridge/lang/'+lang+'.json')['block.expedition_bridge.archive_shelf']);
});
test('shelf model uses only vanilla textures and exactly covers six faces with no overlap',()=>{
  const root='assets/expedition_bridge/';
  assert.equal(json(root+'blockstates/archive_shelf.json').variants[''].model,'expedition_bridge:block/archive_shelf');
  const model=json(root+'models/block/archive_shelf.json');
  for(const t of Object.values(model.textures))mc.read('assets/minecraft/textures/'+t.slice(10)+'.png');
  const cells=new Set();
  for(const e of model.elements)for(const [face,f] of Object.entries(e.faces)){
    assert.equal(f.cullface,face);assert(model.textures[f.texture.slice(1)]);
    const ax=['west','east'].includes(face)?0:['up','down'].includes(face)?1:2;
    assert.equal(e.from[ax],0);assert.equal(e.to[ax],16);
    const a=(ax+1)%3,b=(ax+2)%3;
    for(let i=e.from[a];i<e.to[a];i++)for(let j=e.from[b];j<e.to[b];j++){
      const key=face+':'+i+','+j;
      assert(!cells.has(key));cells.add(key);
    }
  }
  assert.equal(cells.size,6*256);
});

test('independent verifier balances every tier and target exported by the Java stress test',()=>{
  const accounts=require('../../bridge/build/reports/b4-harvest-accounts.json');
  assert.equal(accounts.length,135);
  const ids=new Set();
  for(const account of accounts) {
    const out=verify(report('settle',account));
    ids.add(out.target+'/'+out.tier);
    assert.equal(out.usedSites,1);
    assert.equal(out.ledger,'balanced');
  }
  assert.equal(ids.size,135);
});
const {batch}=require('./batch.cjs');
function withReports(entries,action){
  const folder=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'mozu-b4-snapshots-'));
  const paths=[];
  try {
    for(const [i,r] of entries.entries()){
      const file=path.join(folder,'state-00000000-f000-4000-b000-'+String(i).padStart(12,'0')+'.json');
      paths.push(file);
      if(r?.portals)r.portals[0].seed??=20261104;
      fs.writeFileSync(file,typeof r==='string'?r:JSON.stringify({...r,capturedAtUtc:new Date(10000+i*1000).toISOString(),
        players:[{name:'redacted-player-for-test'}]}));
    }
    const before=paths.map(f=>fs.readFileSync(f,'utf8'));
    const result=batch(folder,'1970-01-01T00:00:10Z');
    assert.deepEqual(before,paths.map(f=>fs.readFileSync(f,'utf8')));
    assert(!/redacted-player-for-test|00112233|20261104/.test(JSON.stringify(result)));
    action(result);
  } finally {
    for(const file of paths)if(fs.existsSync(file))fs.unlinkSync(file);
    fs.rmdirSync(folder);
  }
}
test('batch pairs compatible doors, orders a first fill and a stable later receipt, and skips unrelated exports',()=>{
  withReports([report('survey'),report(),{scope:'all_instances'},report('replay'),report('replay')],r=>{
    assert.deepEqual(r.issues,[]);assert.equal(r.skipped,1);assert.equal(r.runs.length,2);
    assert.deepEqual(r.pairs,[{survey:1,settle:2,comparison:'same_counts'}]);
    assert(r.runs[1].firstFillObserved&&r.runs[1].repeatAfterFill);
    assert.deepEqual(r.runs[1].unresolved,[]);
  });
});
test('batch separates missing samples, unsafe seeds, corrupt JSON, replays with changed sites and broken ledgers',()=>{
  const unsafe=report('survey');unsafe.portals[0].seed=Number.MAX_SAFE_INTEGER+100;
  const broken=report();broken.buildingLoot.remaining36++;
  const missing=report();delete missing.buildingLoot.structureMaterials.harvest;
  withReports([unsafe,report('replay'),report(),'{',broken,missing],r=>{
    assert.deepEqual(r.pairs,[]);
    assert.deepEqual(r.issues.map(x=>x.problem).sort(),['instance_changed','invalid_json','invalid_snapshot','missing_harvest']);
    assert(r.runs[1].unresolved.includes('missing_survey'));
    assert.equal(r.runs[1].repeatAfterFill,false);
  });
  assert.throws(()=>batch('.','yesterday'));
});
