'use strict';
// Run without arguments to check. Rebuild only after every pinned upstream fact is verified.
const assert=require('node:assert/strict');
const {isDeepStrictEqual:equal}=require('node:util');
const fs=require('node:fs'), path=require('node:path');
const prev=require('../structure-spawn-review/audit-structure-spawn.cjs');
const {verifyScopedCages}=require('../structure-spawn-review/verify-spawner-paths.cjs');
const {readNbt}=require('../audit-lib.cjs');
const REPORT=path.join(__dirname,'structure-spawn-compat.json');
const TARGETS=[
  ['mound_of_hounds',[2,0,3],'dread_hound',null,'bic_hounds_iii','DREADHOUNDSPAWN'],
  ['lookout_tower',[4,10,4],'restless_spirit',null,'bic_lookout_iv','RESTLESSSPIRITSPAWN'],
  ['lookout_tower',[3,31,6],'restless_spirit','minecraft:vex','bic_lookout_iv','RESTLESSSPIRITSPAWN'],
  ['dark_tower',[14,2,12],'baby_skeleton',null,'bic_dark_tower_v','BABYSKELETONSPAWN'],
  ['dark_tower',[6,9,8],'decrepit_skeleton',null,'bic_dark_tower_v','DECREPITSKELETONSPAWN']
].map(([structure,pos,entity,next,gate,rule])=>({
  id:structure+'@'+pos.join(','),structure,pos,entity:'born_in_chaos_v1:'+entity,next,gate,rule
}));

// A reset can draw the next slot even with no observed successful addition.
const resets=['initial_minus_one','missing_type','load_failed','nearby_cap','try_add_false','batch_flag'];
const retry=['collision','placement_denied','position_denied','custom_light_denied'];
function afterAttempt(current,pool,event){
  if(!resets.includes(event)&&!retry.includes(event))throw Error('Unknown spawner transition');
  const reset=resets.includes(event);
  return {reset,possible:reset&&pool.length?[...pool]:[current]};
}

// No fixed Pos in these original five entries. Report support, not fictitious brightness or probability.
function envelope([x,y,z],range){
  assert.ok(Number.isInteger(range)&&range>0&&range<=16);
  return {min:[x-range,y-1,z-range],max:[x+range,y+1,z+range],blocks:3*(range*2+1)**2,
    distribution:'triangular_xz_uniform_y',light:'measure_at_actual_attempt',collision:'runtime_only'};
}

function expected(t){
  return {id:'minecraft:mob_spawner',Delay:0,MinSpawnDelay:200,MaxSpawnDelay:800,
    SpawnCount:4,MaxNearbyEntities:6,RequiredPlayerRange:16,SpawnRange:4,
    SpawnData:{entity:{id:t.entity}},SpawnPotentials:t.next?[{weight:1,data:{entity:{id:t.next}}}]:[]};
}

function plan(t){
  return {site:t.id,gate:t.gate,action:t.gate?'scoped_bic_geography':'defer_no_fixture',
    scope:t.gate?['first_build_binding','ready_original_tile','same_instance_candidate','one_spawner_call']:[],
    contentMatch:{template:'born_in_chaos_v1:'+t.structure,pos:[...t.pos],original:expected(t)},
    gamerule:t.rule,guards:['never_write_spawn_rules','retain_placement_event','reject_modified_tile',
      'revoke_on_removal','ordinary_entity_only','no_claim_of_success_from_reset']};
}

// Strict allow-list, including absent/extra fields and exact correspondence between site and patch.
function validatePatch(spec,expectedId){
  const target=TARGETS.find(t=>t.id===expectedId);
  if(!target)return ['unknown site'];
  return equal(spec,plan(target))?[]:['unexpected source, scope, entity, rule, guard or NBT'];
}

function decide(t,nbt,facts,entity){
  const canonical=TARGETS.find(row=>row.id===t?.id);
  assert.ok(canonical&&equal(t,canonical),'unknown target');
  assert.deepEqual(structuredClone(nbt),expected(canonical),'source tile differs from pinned original '+t.id);
  const raw=prev.spawnerFacts(nbt,t.pos);
  assert.equal(entity?.condition?.gamerule,t.rule);
  assert.equal(entity?.condition?.defaultEnabled,true);
  assert.deepEqual(facts,prev.review(raw,{[t.entity]:entity}));
  assert.equal(facts.first.length,1);
  assert.equal(facts.first[0].verdict,t.entity==='born_in_chaos_v1:dread_hound'?'rejected_dimension':'rejected_biome');
  const patch=plan(t);
  assert.deepEqual(validatePatch(patch,t.id),[]);
  return {id:t.id,originalVerdict:facts.first[0].verdict,patch,
    candidateSupport:envelope(t.pos,raw.spawnRange),observedInGame:false};
}

function scan(inputs=prev.inputs()){
  // No fallback to a stale receipt on missing jars, signature drift or failed disassembly.
  const audit=prev.scan(inputs);
  assert.deepEqual(audit,require('../structure-spawn-review/structure-spawn-review.json'));
  const branchChecks=verifyScopedCages(inputs);
  const bic=prev.pinned(inputs.mods.BIC),templates=new Map();
  const cages=TARGETS.map(t=>{
    if(!templates.has(t.structure))templates.set(t.structure,readNbt(bic.read(
      'data/born_in_chaos_v1/structures/'+t.structure+'.nbt')));
    const data=templates.get(t.structure);
    const hits=data.blocks.filter(b=>equal(b.pos,t.pos)&&data.palette[b.state].Name==='minecraft:spawner');
    assert.equal(hits.length,1,t.id);
    const facts=audit.structures[t.structure].spawnerReview.find(c=>equal(t.pos,c.pos));
    return decide(t,hits[0].nbt,facts,audit.entities[t.entity]);
  });
  return {schema:2,sha256:audit.sha256,pocket:audit.pocket,branchChecks,transitions:{resets,retry},cages};
}

if(require.main===module){
  const args=process.argv.slice(2);
  if(args.length && !(args.length===1&&args[0]==='--write'))throw Error('Expected no options or --write');
  const result=scan();
  if(args.length)fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  console.log('Verified',result.cages.length,'cages. Isolated BiC pilots only, no runtime evidence.');
}
module.exports={scan,validatePatch,afterAttempt,envelope,decide,TARGETS};
