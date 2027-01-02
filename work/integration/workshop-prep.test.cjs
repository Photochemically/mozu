'use strict';
const assert=require('node:assert/strict'),test=require('node:test');
const path=require('node:path'),fs=require('node:fs');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
const mc=archive(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
const create=archive(path.join(process.env.MOZU_MODS_DIR,'create-1.20.1-6.0.8.jar'));
assert.equal(mc.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
assert.equal(create.sha256,'6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0');
const read=id=>JSON.parse(mc.read('data/minecraft/recipes/'+id+'.json'));
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
test('workshop bench sizes, empty cells, reusable fuel station and concrete material counts',()=>{
  const plank='#planks',f='#stone_crafting_materials',i='iron_ingot',s='smooth_stone',b='bamboo',g='gold_nugget';
  for(const [key,w,n,...cells] of [
    ['golden_carrot',3,1,g,g,g,g,'carrot',g,g,g,g],['stick',1,4,plank,plank],['loom',2,1,'string','string',plank,plank],
    ['crafting_table',2,1,plank,plank,plank,plank],['paper',3,3,'sugar_cane','sugar_cane','sugar_cane'],
    ['furnace',3,1,f,f,f,f,'',f,f,f,f],['blast_furnace',3,1,i,i,i,i,'furnace',i,s,s,s],
    ['shears',2,1,'',i,i,''],['smithing_table',2,1,i,i,plank,plank,plank,plank],
    ['scaffolding',3,6,b,'string',b,b,'',b,b,'',b],['bread',3,1,'wheat','wheat','wheat']
  ]){
    const r=read(key);
    assert.equal(r.type,'minecraft:crafting_shaped');
    assert.deepEqual([r.result.item,r.result.count||1,r.pattern[0].length],['minecraft:'+key,n,w]);
    assert.deepEqual([...r.pattern.join('')].map(x=>x===' '?'':r.key[x].item||'#'+r.key[x].tag),
      cells.map(x=>x===''?'':x.replace(/^#?/,m=>m+'minecraft:')),key);
  }
});
test('no creative shortcuts from a metal or dye conversion',()=>{
  for(const [key,item,n,target=key] of [['blue_dye','lapis_lazuli',1],['blue_dye_from_cornflower','cornflower',1,'blue_dye'],
      ['black_dye','ink_sac',1],['iron_nugget','iron_ingot',9],['gold_nugget','gold_ingot',9]]){
    const r=read(key);
    assert.equal(r.type,'minecraft:crafting_shapeless');
    assert.deepEqual(r.ingredients,[{item:'minecraft:'+item}]);
    assert.deepEqual([r.result.item,r.result.count||1],['minecraft:'+target,n]);
  }
  for(const [key,input,out=key] of [['stone','cobblestone'],['smooth_stone','stone'],['iron_ingot_from_smelting_raw_iron','raw_iron','iron_ingot']]){
    const r=read(key);
    assert.equal(r.type,'minecraft:smelting');
    assert.deepEqual(r.ingredient,{item:'minecraft:'+input});
    assert.equal(r.result,'minecraft:'+out);
    assert.ok(r.cookingtime>0);
  }
  assert.deepEqual(JSON.parse(create.read('data/create/recipes/pressing/iron_ingot.json')),
    {type:'create:pressing',ingredients:[{tag:'forge:ingots/iron'}],results:[{item:'create:iron_sheet'}]});
});
test('all three production routes consume a bucket of water and four fibers or wood dust per two papers',()=>{
  const pack=assemble();
  for(const [key,item] of Object.entries({farm_paper:'immersiveengineering:dust_wood',library_hemp:'immersiveengineering:hemp_fiber',library_flax:'silentgear:flax_fiber'})){
    const r=JSON.parse(pack.files.get('kubejs/data/expedition/recipes/'+key+'.json').content);
    assert.equal(r.type,'create:compacting');
    const input=key==='farm_paper'?{tag:'forge:dusts/wood'}:{item};
    assert.deepEqual(r.ingredients,[...Array(4).fill(input),{fluid:'minecraft:water',amount:1000,nbt:{}}]);
    assert.deepEqual(r.results,[{item:'minecraft:paper',count:2}]);
  }
});
test('compact and expanded workshop views are on demand, share one snapshot and never execute orders',()=>{
  const desk=java('MidDesk');
  assert.equal(desk.match(/MidProbe\.read\(/g).length,1);
  assert.match(desk,/literal\("more"\)[^\n]+way,food,false,null,true/);
  assert.match(desk,/WorkshopDesk.show\(p,stock,plans.get\(focus\),todo.get\(focus\),complete,extra,target\)/);
  const all=['WorkshopDesk','WorkshopNext','WorkshopPrep','WorkshopRecipes'].map(java).join('\n');
  assert.doesNotMatch(all,/\.getChunk\(|\.award\(|\.increaseUses\(|\.setItem\(|\.shrink\(|\.grow\(|\.openMenu\(|RUN_COMMAND|PlayerTickEvent|\.getCapability\(|WorkScan\.inspect|MidProbe\.read|\.getAllRecipesFor\(/);
  for(const needle of ['RationRecipes.amount','OrchardRoutes.hand','OrchardRoutes.strip','KitchenPrep.Route.BREAD.active','BookBinding.PULP','MidProbe.matches','KineticRoute.duration'])
    assert.ok(all.includes(needle),needle);
});
