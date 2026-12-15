'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {scan,validatePatch,afterAttempt,envelope,decide,TARGETS}=require('./audit-structure-spawn-compat.cjs');
const prev=require('../structure-spawn-review/audit-structure-spawn.cjs');
const baseline=require('../structure-spawn-review/structure-spawn-review.json');
const committed=require('./structure-spawn-compat.json');
const top='lookout_tower@3,31,6';
const patch=id=>structuredClone(committed.cages.find(c=>c.id===id).patch);
const blocked=(p,id=top)=>assert.ok(validatePatch(p,id).length>0);

test('only four tower sites and the original isolated hound mound',()=>{
  assert.equal(committed.cages.length,5);
  assert.equal(committed.cages.filter(c=>c.patch.action==='scoped_bic_geography').length,5);
  const id='mound_of_hounds@2,0,3',h=patch(id);
  assert.equal(h.gate,'bic_hounds_iii');
  assert.equal(h.gamerule,'DREADHOUNDSPAWN');
  blocked({...h,gate:'bic_lookout_iv'},id);
  for(const name of ['dire_hound_leader','dread_hound_not_despawn']){
    const wrong=patch(id);
    wrong.contentMatch.original.SpawnData.entity.id='born_in_chaos_v1:'+name;
    blocked(wrong,id);
  }
  for(const c of committed.cages)assert.deepEqual(validatePatch(c.patch,c.id),[]);
});
test('missing site and mismatched source cannot pass',()=>{
  blocked(patch(top),'lookout_tower@4,10,4');
  blocked(patch(top),'unknown');
  blocked({...patch(top),gate:'bic_dark_tower_v'});
});
test('missing objects and malformed old light policies return a denial',()=>{
  for(const p of [null,undefined,{},[],{customSpawnRules:{}},{customSpawnRules:{block_light_limit:null}}])blocked(p);
});
test('empty guards, wrong coordinates and incomplete originals cannot pass',()=>{
  for(const change of [{guards:[]},{contentMatch:{}},{scope:[]},{contentMatch:{template:'lookout_tower'}}])
    blocked({...patch(top),...change});
  const p=patch(top);p.contentMatch.pos[0]++;blocked(p);
});
test('no global world, dimension, biome or arbitrary fields',()=>{
  for(const change of [{scope:['all_worlds']},{global:true},{allowAll:true},{biome:'*'},{dimension:'*'},{patchPotentials:true}])
    blocked({...patch(top),...change});
});
test('ordinary replacement, permanent, summoned and controlled variants rejected',()=>{
  for(const entity of ['minecraft:wither','minecraft:spider','born_in_chaos_v1:dread_hound_not_despawn',
    'born_in_chaos_v1:baby_skeleton_minion','born_in_chaos_v1:controlled_baby_skeleton']){
    const p=patch(top);p.contentMatch.original.SpawnData.entity.id=entity;blocked(p);
  }
});
test('legacy custom light rules denied at any brightness on either slot',()=>{
  for(const max of [-1,0,4,8,16])for(const slot of ['current','potential']){
    const p=patch(top),tag=p.contentMatch.original;
    const data=slot==='current'?tag.SpawnData:tag.SpawnPotentials[0].data;
    data.custom_spawn_rules={sky_light_limit:{min_inclusive:0,max_inclusive:max}};
    blocked(p);
  }
});
test('no edit to weights, pool members, quantities, flags or gamerule identity',()=>{
  for(const fn of [x=>x.SpawnPotentials=[],x=>x.SpawnPotentials[0].weight=2,
    x=>x.SpawnPotentials[0].data.entity.id='minecraft:spider',x=>x.SpawnCount++,x=>x.ignore_light=1,x=>x.ignore_conditions=1]){
    const p=patch(top);fn(p.contentMatch.original);blocked(p);
  }
  blocked({...patch(top),gamerule:null});
});
test('raw source mismatch aborts analysis even if a suggested patch looks valid',()=>{
  const t=TARGETS.find(t=>t.id===top);
  const facts=baseline.structures[t.structure].spawnerReview.find(c=>c.pos.join()===t.pos.join());
  const run=raw=>decide(t,raw,facts,baseline.entities[t.entity]);
  for(const diff of [{Delay:-1},{SpawnData:{entity:{id:'minecraft:spider'}}},{SpawnPotentials:[]},
    {ignore_light:1},{ignore_conditions:1},{MinSpawnDelay:0}]){
    assert.throws(()=>run({...patch(top).contentMatch.original,...diff}));
  }
  assert.throws(()=>decide(t,patch(top).contentMatch.original,facts,{}));
});
test('support includes all three heights and both horizontal edges, not a brightness estimate',()=>{
  const box=envelope([3,31,6],4);
  assert.deepEqual(box.min,[-1,30,2]);
  assert.deepEqual(box.max,[7,32,10]);
  assert.equal(box.blocks,243);
  assert.equal(box.light,'measure_at_actual_attempt');
  assert.throws(()=>envelope([3,31,6],0));
});
test('pure failed attempts never draw vex',()=>{
  for(const event of ['placement_denied','position_denied','collision','custom_light_denied'])
    assert.deepEqual(afterAttempt('spirit',['vex'],event),{reset:false,possible:['spirit']});
  assert.throws(()=>afterAttempt('spirit',[],'unknown'));
});
test('reset on entity load failure and failed admission does not prove a kill or even a spawn',()=>{
  for(const event of ['load_failed','try_add_false','initial_minus_one','missing_type','nearby_cap','batch_flag'])
    assert.deepEqual(afterAttempt('spirit',['vex'],event),{reset:true,possible:['vex']});
});
test('empty pool retains the current slot on every reset',()=>{
  for(const event of committed.transitions.resets)
    assert.deepEqual(afterAttempt('hound',[],event),{reset:true,possible:['hound']});
});
test('first attempts, gamerules and default verdicts map to all five original sites',()=>{
  for(const t of TARGETS){
    const f=baseline.structures[t.structure].spawnerReview.find(c=>c.pos.join()===t.pos.join());
    assert.equal(f.first[0].id,t.entity);
    assert.equal(f.initialDelay,0);
    assert.equal(baseline.entities[t.entity].condition.gamerule,t.rule);
    assert.equal(f.first[0].verdict,t.entity==='born_in_chaos_v1:dread_hound'?'rejected_dimension':'rejected_biome');
  }
});
test('missing verification inputs cannot yield recommendations',()=>{
  assert.throws(()=>scan({...prev.inputs(),forge:''}));
});
const inputs=prev.inputs();
const ready=fs.existsSync(inputs.forge)&&Object.values(inputs.mods).every(m=>m.file&&fs.existsSync(m.file));
test('pinned original templates and executable control flow match committed data',{skip:!ready},()=>{
  assert.deepEqual(scan(inputs),committed);
  assert.equal(committed.branchChecks.apothCustomRulesSkipObstruction,true);
  assert.equal(committed.branchChecks.fixedTimeIsDay,false);
  assert.equal(committed.branchChecks.babySkeletonBaseXp,3);
});
