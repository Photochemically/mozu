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
const current=release(72),previous=release(71);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');


const fs=require('node:fs'),{createHash}=require('node:crypto');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const selected=Object.entries(current.recipes).filter(([key])=>key.startsWith('library_'));
const row=id=>current.recipes['library_'+id];
const items=(id,count)=>Array.from({length:count},()=>({item:id}));
const vanilla=id=>'assets/minecraft/models/item/'+id+'.json';
test('0.72 preserves existing recipes, registrations and guide, adding bounded planning and library production',()=>{
  assert.equal(selected.length,7);
  assert.equal(current.files.size,previous.files.size+8);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+4);
  for(const key of ['items','materials','book'])assert.deepEqual(current[key],previous[key]);
  for(const [id,r] of Object.entries(previous.recipes))assert.deepEqual(current.recipes[id],r,id);
  const data=current.files.get('kubejs/data/expedition/expedition_exchange/batches.json');
  assert.deepEqual(JSON.parse(data.content),{schema:1,batches:[{limit:4}]});
  for(const id of ['name_tag','lectern','cartography_table','enchanting_table']){
    assert(jars.minecraft.names.includes(vanilla(id)));
    assert.equal(current.jeiInfo.get('minecraft:'+id).module,id==='name_tag'?'batch_lists':'scriptorium');
  }
});
test('independent switches and historical bytes',()=>{
  const off=release(72,{scriptorium:false,batch_lists:false});
  assert.deepEqual(off.files,previous.files);
  assert.deepEqual(off.modules,previous.modules);
  for(const opt of ['task_lists','station_demand','base_depot','jei_information']){
    const pack=release(72,{[opt]:false});
    assert(!pack.jeiInfo.has('minecraft:name_tag'));
    if(opt!=='jei_information')assert(!pack.modules.find(m=>m.id==='batch_lists').tooltips);
    assert.deepEqual(pack.recipes.library_cloth,row('cloth'));
  }
  const old=require('./build.cjs').assemble({version:'0.71.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.71.0/文件清单.json').files;
  assert.equal(old.files.size,files.length);
  for(const f of files)assert.equal(createHash('sha256').update(old.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
test('batch tickets bind to the opened menu and never mutate inventory or keep a logistics pointer',()=>{
  assert.match(java('DepotTransfer'),/target.owns\(menu.getContainer\(\)\)[^]*?SupplyRefill.valid[^]*?instanceof DepotTickets.Inspection[^]*?BatchDesk.show[^]*?return;[^]*?instanceof DepotTickets.Ticket/);
  assert.match(java('TaskDesk'),/BatchDesk.history.reset[^]*BatchDesk.history.clear/);
  assert.match(java('StationSurvey'),/TaskParcels.scan\(p,menu,jobs\)[^]*?TaskStock.count\(job,found\)[^]*?after.resolved\(\)/);
  for(const cls of ['BatchPlan','BatchDesk','StationSurvey','TaskParcels','TaskStock'])
    assert.doesNotMatch(java(cls),/\.setItem\(|\.setChanged\(|\.apply\(access\)|\.insertItem\(|\.extractItem\(|\.arm\(|\.getChunk\(|getCapability|TickEvent|\.shrink\(|\.grow\(|depot send/);
});
test('unmixed natural fibres follow IE wood-pulp water and yield, preserving the existing sawdust recipe',()=>{
  const native=read('immersiveengineering','crafting/paper_from_sawdust');
  assert.equal(native.ingredients.length,5);
  assert.equal(native.ingredients[4].amount,1000);
  assert.equal(native.ingredients[4].tag,'minecraft:water');
  assert.equal(row('sawdust'),undefined);
  for(const [key,material] of [['hemp','immersiveengineering:hemp_fiber'],['flax','silentgear:flax_fiber']]){
    const recipe=row(key);
    const [mod,id]=material.split(':');
    assert(jars[mod].names.includes('assets/'+mod+'/models/item/'+id+'.json'));
    assert.deepEqual(recipe.ingredients,[...items(material,4),{fluid:'minecraft:water',amount:1000,nbt:{}}]);
    assert.deepEqual(recipe.results,[native.result]);
    assert.deepEqual(recipe.results,current.recipes.farm_paper.results);
  }
});
test('binding preserves three plain sheets and one cover, no salvage of written or enchanted books',()=>{
  const book=read('create','crafting/appliances/book');
  const fabric=read('immersiveengineering','crafting/hemp_fabric');
  assert.equal(fabric.result.item,'immersiveengineering:hemp_fabric');
  for(const [key,cover] of [['cardboard','create:cardboard'],['cloth',fabric.result.item]]){
    assert.deepEqual(row(key).ingredients,[...items('minecraft:paper',3),{item:cover}]);
    assert.deepEqual(row(key).results,[{item:book.result.item,count:1}]);
  }
  assert.deepEqual(book.ingredients,[{item:'create:cardboard'},...items('minecraft:paper',3)]);
  assert.equal(current.recipes.stead_bookcase.ingredients.filter(i=>i.item==='minecraft:book').length,3);
});
test('study routes match the locked manual and machine costs and fail closed on unknown ingredients',()=>{
  const base=read('minecraft','book');
  assert.deepEqual(base.ingredients,[...items('minecraft:paper',3),{item:'minecraft:leather'}]);
  assert.equal(base.type,'minecraft:crafting_shapeless');
  const bindings=java('BookBinding');
  for(const [id,ingredient] of [
    ['create:crafting/appliances/book','create:cardboard'],['minecraft:book','minecraft:leather'],
    ['expedition:library_cloth','immersiveengineering:hemp_fabric'],
    ['expedition:farm_paper','immersiveengineering:dust_wood'],
    ['expedition:library_flax','silentgear:flax_fiber'],['expedition:library_hemp','immersiveengineering:hemp_fiber']
  ])assert(bindings.includes('"'+id+'","'+ingredient+'"'),id);
  assert.match(bindings,/BenchPlan\.price[^]*getRequiredHeat[^]*getChance[^]*getRequiredAmount\(\)==1000[^]*matchesFluid/);
  assert.match(java('StationSurvey'),/if\(bindings==null\)[^]*route.active\(player.level\(\)\)/);
  assert.doesNotMatch(bindings,/getOrCreateTag|\.assemble\(|\.setItem\(|\.shrink\(|\.grow\(/);
});
test('blueprints retain the paper and blue dye charge and both furniture grids retain native quantities',()=>{
  const paper=read('silentgear','blueprint_paper');
  assert.deepEqual(paper.ingredients.map(i=>i.tag),[...Array(4).fill('forge:paper'),'forge:dyes/blue']);
  assert.deepEqual(row('blueprint').ingredients,[...items('minecraft:paper',4),{item:'minecraft:blue_dye'}]);
  assert.deepEqual(row('blueprint').results,[paper.result]);
  for(const [key,id] of [['lectern','lectern'],['maps','cartography_table']]){
    const shape=read('minecraft',id);
    const charge=shape.pattern.join('').split('').filter(c=>c!==' ').map(c=>shape.key[c]);
    const sorted=values=>values.map(i=>JSON.stringify(i)).sort();
    assert.deepEqual(sorted(row(key).ingredients),sorted(charge));
    assert.deepEqual(row(key).results,[{item:shape.result.item,count:1}]);
  }
});
test('basin recipes have no competing subset among locked workbench and machine charges',()=>{
  for(const [key,recipe] of selected){
    assert.equal(recipe.type,key==='library_maps'?'create:mixing':'create:compacting');
    assert.deepEqual(recipe.conditions,['create','immersiveengineering','silentgear'].map(modid=>({type:'forge:mod_loaded',modid})));
  }
  require('./basin-conflicts.cjs').checkBatches(jars,forge,current,selected);
});
