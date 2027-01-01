'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');

function locked(file,sha){
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return j;
}
const mod=(name,sha)=>locked(path.join(process.env.MOZU_MODS_DIR,name+'.jar'),sha);
const jars={
  create:mod('create-1.20.1-6.0.8','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'),
  immersiveengineering:mod('ImmersiveEngineering-1.20.1-10.2.0-183','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'),
  silentgear:mod('silent-gear-1.20.1-3.6.7','0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a'),
  born_in_chaos_v1:mod('born_in_chaos_[Forge]1.20.1_1.7.5','9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d')
};
const read=(mod,recipe)=>JSON.parse(jars[mod].read('data/'+mod+'/recipes/'+recipe+'.json'));
const current=release(70),previous=release(69);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const {bill}=require('./base-audit.cjs');
const fs=require('node:fs');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const file='kubejs/data/expedition/expedition_exchange/stations.json';

test('station policy and instructions have no new registrations, recipes, loot or machine rates',()=>{
  const mod=current.modules.find(m=>m.id==='station_demand');
  assert.deepEqual(mod.requires,['create','expedition_exchange']);
  assert.deepEqual(mod.dependsOn,[]);
  assert.deepEqual(JSON.parse(current.files.get(file).content),{schema:1,stations:[{radius:8,baskets:1}]});
  assert.deepEqual(current.files.get(file).modules,['station_demand']);
  assert.deepEqual(current.recipes,previous.recipes);
  assert.deepEqual(current.materials,previous.materials);
  assert.deepEqual(current.items,previous.items);
  assert.deepEqual(current.book,previous.book);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+3);
  assert.equal(current.files.size,previous.files.size+1);
  for(const [id,lines] of Object.entries(mod.jeiInfo)){
    const [domain,key]=id.split(':');
    assert(jars[domain].names.includes('assets/'+domain+'/models/item/'+key+'.json'));
    assert.deepEqual(current.jeiInfo.get(id),{module:mod.id,lines});
  }
  assert.match(JSON.stringify(mod.jeiInfo),/\/mozu depot check dive long/);
});

test('gated station pages disappear independently, previous release rebuilds byte for byte',()=>{
  const off=release(70,{station_demand:false});
  assert.deepEqual(off.modules,previous.modules);
  assert.deepEqual(off.files,previous.files);
  for(const flags of [{base_depot:false},{jei_information:false}]){
    const pack=release(70,flags);
    for(const entry of pack.jeiInfo.values())assert.notEqual(entry.module,'station_demand');
    if(flags.base_depot===false)assert(!pack.modules.find(x=>x.id==='station_demand').tooltips);
  }
  const old=require('./build.cjs').assemble({version:'0.69.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.69.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  const {createHash}=require('node:crypto');
  for(const f of saved)
    assert.equal(createHash('sha256').update(old.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
function recipe(id){
  const key='data/minecraft/recipes/'+id+'.json';
  return forge.names.includes(key)?JSON.parse(forge.read(key)):read('minecraft',id);
}
test('all extra conversion costs match pinned workbench recipes and exact yields',()=>{
  const entries=[...java('StationPlan').matchAll(/(?:HAY|MELON|PUMPKIN)\("(\w+)","(\w+)",(\d+)\)/g)];
  assert.equal(entries.length,3);
  for(const [,input,out,n] of entries){
    const r=recipe(out);
    assert.equal(r.type,'minecraft:crafting_shapeless');
    assert.deepEqual(bill(r),['minecraft:'+input]);
    assert.equal(r.result.item,'minecraft:'+out);
    assert.equal(r.result.count??1,Number(n));
  }
  const hide=recipe('leather');
  assert.deepEqual(hide.pattern,['##','##']);
  assert.deepEqual(bill(hide),Array(4).fill('minecraft:rabbit_hide'));
  assert.equal(hide.result.item,'minecraft:leather');
  assert.equal(hide.result.count??1,1);
});
test('opening a real barrel remains mandatory and no station recommendation mutates inventory or queues a transfer',()=>{
  for(const unit of ['StationSurvey','StationPlan','StationDesk','StationTrip']){
    const source=java(unit);
    assert.doesNotMatch(source,/\.setItem\(|\.setChanged\(|\.shrink\(|\.grow\(|\.insertItem\(|\.extractItem\(|\.apply\(access\)|\.arm\(|\.putInt\(|\.getChunk\(|\.getCapability\(|TickEvent|\.executeCommand\(/);
  }
  const transfer=java('DepotTransfer');
  const claim=transfer.indexOf('var request=tickets.claim');
  const dispatch=transfer.indexOf('var result=plan.apply',claim);
  assert(claim>=0 && dispatch>claim);
  const section=transfer.slice(claim,dispatch);
  assert.match(section,/SupplyRefill\.valid[\s\S]*?instanceof DepotTickets\.Material material\)\{\s*receive\(p,menu,pos,material\);\s*return;\s*\}[\s\S]*?instanceof DepotTickets\.Inspection/);
  assert.match(section,/target\.owns\(menu\.getContainer\(\)\)[\s\S]*?SupplyRefill\.valid[\s\S]*?instanceof DepotTickets\.Inspection[\s\S]*?StationDesk\.show[\s\S]*?return;[\s\S]*?instanceof DepotTickets\.Ticket/);
  assert.match(transfer,/ids\.contains\(id\)\?plain\(stack,id\):Cell\.BLOCKED/);
  assert.match(java('StationSurvey'),/i<DepotPlan\.SLOTS/);
  const desk=java('StationDesk');
  assert.doesNotMatch(desk,/ send"|RUN_COMMAND|inventoryMenu/);
  assert.match(desk,/depot check /);
});
