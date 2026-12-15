'use strict';
// Structure migration evidence only. No registry edits or world access.
const fs=require('node:fs');
const path=require('node:path');
const assert=require('node:assert/strict');
const {archive,readNbt}=require('../audit-lib.cjs');
const {verifyForge,verifyApotheosis,verifyBic}=require('./verify-spawner-paths.cjs');
const REPORT=path.join(__dirname,'structure-spawn-review.json');
const POCKET={dimension:'dimdoors:dungeon_pockets',biome:'dimdoors:dangerous_black_void',
  generator:'dimdoors:blank',type:'dimdoors:pocket',fixedTime:6000,skylight:true,monsterBlockLightLimit:0};
const towers=['mound_of_hounds','lookout_tower','dark_tower','firewell','mini_ferma'];

function spawnEntry(data,weight=1) {
  const id=data?.entity?.id;
  if(!id || !Number.isInteger(weight) || weight<0)throw Error('Invalid spawner data');
  return {id,weight,customSpawnRules:data.custom_spawn_rules??null};
}

function spawnerFacts(n,pos) {
  const current=n.SpawnData?spawnEntry(n.SpawnData):null;
  return {pos,current:current?.id??null,customSpawnRules:current?.customSpawnRules??null,
    potentials:(n.SpawnPotentials??[]).map(p=>spawnEntry(p.data,p.weight)),
    initialDelay:n.Delay??0,spawnRange:n.SpawnRange??4,spawnCount:n.SpawnCount??4,
    maxNearbyEntities:n.MaxNearbyEntities??6,requiredPlayerRange:n.RequiredPlayerRange??16,
    delay:[n.MinSpawnDelay??200,n.MaxSpawnDelay??800],
    ignoreConditions:!!n.ignore_conditions,ignoreLight:!!n.ignore_light};
}

function templateSpawnFacts(jar,nbtFile){
  const data=readNbt(jar.read(nbtFile));
  const entities={},spawners=[],lanterns=[];
  function add(tag){
    entities[tag.id]=(entities[tag.id]??0)+1;
    for(const rider of tag.Passengers??[])add(rider);
  }
  for(const e of data.entities??[])add(e.nbt);
  for(const b of data.blocks??[]){
    const name=data.palette[b.state].Name;
    if(name==='minecraft:lantern')lanterns.push(b.pos);
    if(name==='minecraft:spawner')spawners.push(spawnerFacts(b.nbt,b.pos));
  }
  return {size:data.size,entities:Object.fromEntries(Object.keys(entities).sort().map(k=>[k,entities[k]])),lanterns,spawners};
}

// Only the predicate stage is classified. Forge events and actual placement can change the result.
const DARK=new Set(['minecraft:spider','minecraft:zombie','minecraft:cave_spider','minecraft:stray','minecraft:vex']);
function classifySpawnerEntity(id,facts,entry={},sp={}) {
  if(sp.ignoreConditions)return {id,verdict:'ignores_conditions'};
  if(entry.customSpawnRules!=null)return {id,verdict:sp.ignoreLight?'custom_ignore_light':'custom_light_limits'};
  if(sp.ignoreLight)return {id,verdict:'modified_light_requires_review'};
  if(DARK.has(id))return {id,verdict:'light_dependent'};
  if(!facts?.classFound || facts.id!==id)return {id,verdict:'insufficient'};
  if(facts.placementRegistered===false)return {id,verdict:'no_bic_predicate'};
  const c=facts.condition;
  if(!facts.placementRegistered || !c || c.missing)return {id,verdict:'insufficient'};
  if(c.dimensionCheck && Array.isArray(c.nonOverworldBiomes)){
    if(!c.nonOverworldBiomes.length)return {id,verdict:'rejected_dimension'};
    if(!c.nonOverworldBiomes.includes(POCKET.biome))return {id,verdict:'rejected_biome'};
    return {id,verdict:'conditional_biome_match'};
  }
  if(c.dimensionCheck===false && c.skyLightCheck===false && c.gamerule)return {id,verdict:'gamerule_dependent'};
  return {id,verdict:'insufficient'};
}

// BaseSpawner.load sets nextSpawnData before reading potentials. A failed predicate alone
// does not invoke delay(). A pool choice after a reset is conditional, not a guaranteed wave.
function phases(sp){
  const current=sp.current?[{id:sp.current,weight:1,customSpawnRules:sp.customSpawnRules??null}]:[];
  const pool=sp.potentials.filter(p=>p.weight>0);
  const afterReset=pool.length?pool:current;
  return {first:sp.initialDelay===-1||!current.length?afterReset:current,afterReset};
}

function review(sp,entities) {
  const {first,afterReset}=phases(sp);
  const classify=e=>({...e,...classifySpawnerEntity(e.id,entities[e.id],e,sp)});
  return {...sp,first:first.map(classify),afterReset:afterReset.map(classify)};
}

function addSpawns(jar){
  const out=[];
  for(const n of jar.names.filter(n=>n.endsWith('.json')&&n.includes('biome_modifier')).sort()){
    const j=JSON.parse(jar.read(n));
    if(j.type!=='forge:add_spawns')continue;
    for(const sp of [].concat(j.spawners??[])){
      assert.ok(sp.type,'Invalid add_spawns in '+n);
      out.push({entity:sp.type,biomes:j.biomes,weight:sp.weight??1});
    }
  }
  return out.sort((a,b)=>a.entity<b.entity?-1:a.entity>b.entity?1:0);
}

function pocketFacts(jar) {
  const read=id=>JSON.parse(jar.read('data/dimdoors/'+id+'.json'));
  const dim=read('dimension/dungeon_pockets');
  assert.equal(dim.type,'dimdoors:pocket');
  const props=read('dimension_type/pocket');
  const source=dim.generator.biome_source;
  assert.equal(source.type,'minecraft:fixed');
  const facts={dimension:'dimdoors:dungeon_pockets',biome:source.biome,generator:dim.generator.type,
    type:dim.type,fixedTime:props.fixed_time,skylight:props.has_skylight,
    monsterBlockLightLimit:props.monster_spawn_block_light_limit};
  assert.deepEqual(facts,POCKET);
  return facts;
}

function inputs(env=process.env){
  const pins=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
  const fg='1.20.1-47.4.10_mapped_official_1.20.1';
  const forge=env.MOZU_FORGE_NAMED_JAR||path.join(__dirname,'../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge',fg,'forge-'+fg+'.jar');
  const mods={};
  for(const [name,prefix] of [['BIC','born_in_chaos_'],['DD','dimdoors-'],['APO','Apotheosis-']]){
    const pin=pins.find(p=>p.file.startsWith(prefix));
    const file=env['MOZU_'+name+'_JAR'] || (env.MOZU_MODS_DIR && path.join(env.MOZU_MODS_DIR,pin.file));
    mods[name]={file,pin};
  }
  return {mods,forge};
}

function pinned({file,pin}){
  assert.ok(file && fs.existsSync(file),'Missing pinned jar '+pin.file+' (set MOZU_MODS_DIR or per-mod environment variables)');
  const jar=archive(file);
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),pin.file);
  return jar;
}

function scan({mods,forge}=inputs()){
  assert.ok(fs.existsSync(forge),'Compile the Forge bridge first or set MOZU_FORGE_NAMED_JAR');
  const jars=Object.fromEntries(Object.entries(mods).map(([k,v])=>[k,pinned(v)]));
  const pocket=pocketFacts(jars.DD);
  const paths={...verifyForge(forge),apotheosis:verifyApotheosis(mods.APO.file)};
  assert.deepEqual(Object.keys(paths.predicates).sort(),[...DARK].sort());
  const entities=verifyBic(mods.BIC.file);
  const structures={};
  for(const name of towers){
    const {spawners,...facts}=templateSpawnFacts(jars.BIC,'data/born_in_chaos_v1/structures/'+name+'.nbt');
    structures[name]={...facts,spawnerReview:spawners.map(sp=>review(sp,entities))};
  }
  return {schema:2,sha256:Object.fromEntries(Object.entries(jars).map(([k,v])=>[k,v.sha256])),
    pocket,paths,structures,entities,addSpawns:addSpawns(jars.BIC)};
}

if(require.main===module){
  const args=process.argv.slice(2);
  if(args.length && !(args.length===1&&args[0]==='--write'))throw Error('Expected no options (check) or --write');
  const result=scan();
  if(args.length)fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  const all=Object.values(result.structures).flatMap(s=>s.spawnerReview);
  console.log('Cages:',all.length,'first attempts rejected by pinned BiC predicates:',
    all.filter(s=>s.first.length && s.first.every(e=>e.verdict.startsWith('rejected_'))).length);
}
module.exports={scan,inputs,pinned,templateSpawnFacts,spawnerFacts,classifySpawnerEntity,phases,review,addSpawns,pocketFacts,POCKET};
