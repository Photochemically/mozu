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
const current=release(77),previous=release(76);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const fs=require('node:fs'),{createHash}=require('node:crypto'),{execFileSync}=require('node:child_process');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const pathKey='kubejs/data/expedition/expedition_exchange/coast.json';
const mc='minecraft:';
test('0.77 adds just two independent switches with no change to registered foods, books or historical costs',()=>{
  assert.equal(current.files.size,previous.files.size+5);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+11);
  for(const key of ['items','materials','book'])assert.deepEqual(current[key],previous[key]);
  for(const [key,r] of Object.entries(previous.recipes))assert.deepEqual(current.recipes[key],r,key);
  const off=release(77,{field_coast:false,coast_processing:false});
  assert.deepEqual(off.files,previous.files);assert.deepEqual(off.modules,previous.modules);
  for(const dep of ['field_coast','field_market','field_care','field_brewing','field_departure','field_rations']){
    const v=release(77,{[dep]:false});
    assert(!v.files.has(pathKey) && !v.jeiInfo.has(mc+'salmon'));
    assert(!v.recipes.coast_wrap_cod && !v.recipes.coast_wrap_salmon && v.recipes.coast_kelp);
  }
  const light=release(77,{coast_processing:false,wandering_barter:false});
  assert(light.files.has(pathKey) && !light.recipes.coast_kelp && !light.recipes.coast_fertilizer);
  assert.deepEqual(light.recipes.coast_wrap_salmon,current.recipes.coast_wrap_salmon);
  const manifest=require('../../outputs/联动试用版-v0.76.0/文件清单.json').files;
  const rebuilt=require('./build.cjs').assemble({version:'0.76.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  assert.equal(rebuilt.files.size,manifest.length);
  for(const f of manifest)assert.equal(createHash('sha256').update(rebuilt.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
test('one cooked loose fish, two sheets, three other exact items and heat make one existing ration',()=>{
  assert.deepEqual(JSON.parse(current.files.get(pathKey).content),{schema:1,coast:[{cod:3,bucket:2,kelp:2}]});
  const foods=JSON.parse(current.files.get(pathKey.replace('coast.json','rations.json')).content).rations;
  const meal=foods.find(r=>r.mode==='dive');
  for(const fish of ['cod','salmon']){
    const r=current.recipes['coast_wrap_'+fish];
    assert.deepEqual(r,{type:'create:mixing',heatRequirement:'heated',ingredients:[
      mc+'cooked_'+fish,mc+'dried_kelp',mc+'dried_kelp',mc+'sweet_berries',meal.hand,'immersiveengineering:hemp_fiber'
    ].map(item=>({type:'forge:nbt',item})),results:[{item:meal.item,count:1}],
      conditions:['create','immersiveengineering'].map(modid=>({type:'forge:mod_loaded',modid}))});
  }
  for(const [key,r] of Object.entries(current.recipes))if(key.startsWith('coast_'))
    assert(!JSON.stringify(r).includes('_bucket'));
  assert(forge.names.some(s=>s.endsWith('/StrictNBTIngredient.class')));
});
test('locked cooking and kelp yields match the planner for both smoke paths and nine-sheet unpacking',()=>{
  for(const [raw,done] of [['cod','cooked_cod'],['salmon','cooked_salmon'],['kelp','dried_kelp']]){
    const r=read('minecraft',done+'_from_smoking');
    assert.equal(r.type,'minecraft:smoking');assert.equal(r.cookingtime,100);
    assert.deepEqual(r.ingredient,{item:mc+raw});assert.equal(r.result,mc+done);
  }
  const r=read('minecraft','dried_kelp');
  assert.equal(r.type,'minecraft:crafting_shapeless');
  assert.deepEqual(r.ingredients,[{item:mc+'dried_kelp_block'}]);
  assert.deepEqual(r.result,{item:mc+'dried_kelp',count:9});
  const b=read('minecraft','dried_kelp_block');
  assert.equal(b.pattern.join('').length,9);assert.equal(b.result.item,r.ingredients[0].item);
});
test('industrial recipe shapes, render implementation and absence of competing direct conversions in four locked mods',()=>{
  const cactus=read('immersiveengineering','cloche/cactus');
  assert.deepEqual(current.recipes.coast_kelp,{...JSON.parse(JSON.stringify(cactus).replaceAll('cactus','kelp')),
    time:640,conditions:[{type:'forge:mod_loaded',modid:'immersiveengineering'}]});
  assert(jars.minecraft.names.includes('assets/minecraft/blockstates/kelp.json'));
  assert(jars.immersiveengineering.names.some(n=>n.endsWith('ClocheRenderFunctions$RenderFunctionStacking.class')));
  const bone=read('create','milling/bone');
  assert.deepEqual(current.recipes.coast_fertilizer,{type:bone.type,ingredients:[{type:'forge:nbt',item:mc+'tropical_fish'}],
    results:[{item:bone.results[0].item,count:1}],processingTime:200,conditions:[{type:'forge:mod_loaded',modid:'create'}]});
  for(const [id,jar] of Object.entries(jars))if(id!=='minecraft')
    for(const n of jar.names)if(/^data\/[^/]+\/recipes\/.*\.json$/.test(n))
      assert(!/"minecraft:(?:tropical_fish|cod|salmon|pufferfish|kelp)"/.test(jar.read(n).toString()),n);
});

const v='1.20.1-47.4.10_mapped_official_1.20.1';
const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
  ['-classpath',mapped,'-c','-p',...['entity.npc.VillagerTrades','entity.npc.VillagerTrades$ItemsAndEmeraldsToItems',
    'entity.npc.VillagerTrades$ItemsForEmeralds','entity.npc.VillagerTrades$EmeraldForItems',
    'item.MobBucketItem','item.BucketItem','entity.animal.Bucketable'].map(k=>'net.minecraft.world.'+k)],
  {encoding:'utf8',maxBuffer:4000000});
function order(text,...keys){
  let i=0;for(const key of keys){const pos=text.indexOf(key,i);assert(pos>=0,key);i=pos+key.length;}
}
test('locked native fisherman purchases, bucket quotes and same-species emerald-first cooking',()=>{
  const pier=dump.split('VillagerProfession.FISHERMAN:')[1].split('VillagerProfession.')[0];
  const road=dump.split('Field TRADES:Ljava/util/Map;').at(-1).split('Field WANDERING_TRADER_TRADES:')[0];
  function listings(text,item){
    return text.split('Items.'+item+':').slice(1).map(part=>part.split('invokespecial')[0]).map(s=>
      [...s.matchAll(/(?:iconst_|bipush\s+)(\d+)/g)].map(m=>+m[1]));
  }
  assert.deepEqual(listings(pier,'COD'),[[6,6,16,1],[15,16,10]]);
  assert.deepEqual(listings(pier,'SALMON'),[[6,6,16,5],[13,16,20]]);
  assert.deepEqual(listings(pier,'COD_BUCKET'),[[3,1,16,1]]);
  assert.deepEqual(listings(pier,'TROPICAL_FISH'),[[6,12,30]]);
  assert.deepEqual(listings(pier,'PUFFERFISH'),[[4,12,30]]);
  order(pier,'Items.COD:','Items.COOKED_COD:','Items.SALMON:','Items.COOKED_SALMON:');
  for(const item of ['TROPICAL_FISH_BUCKET','PUFFERFISH_BUCKET'])assert.deepEqual(listings(road,item),[[5,1,4,1]]);
  assert.deepEqual(listings(road,'KELP'),[[3,1,12,1]]);
  for(const type of ['ItemsForEmeralds','EmeraldForItems']){
    const raw=dump.split('VillagerTrades$'+type+' implements')[1].split('Compiled from')[0];
    order(raw,'float 0.05f','priceMultiplier:F',' getOffer(','priceMultiplier:F');
  }
  const cook=dump.split('VillagerTrades$ItemsAndEmeraldsToItems implements')[1];
  order(cook,'iconst_1','float 0.05f',' getOffer(','Items.EMERALD','emeraldCost:I','fromItem:','fromCount:I','toItem:','toCount:I');
});
test('native live bucket restores entity data and does not use the base bucket fluid wrapper',()=>{
  const mob=dump.split('Compiled from "MobBucketItem.java"')[1].split('Compiled from')[0];
  order(mob,'EntityType.spawn:', 'Bucketable.loadFromBucketTag:', 'Bucketable.setFromBucket:');
  const base=dump.split('Compiled from "BucketItem.java"')[1].split('Compiled from')[0];
  order(base,'Items.BUCKET:', ' initCapabilities(', 'Object.getClass:', 'class net/minecraft/world/item/BucketItem',
    'if_acmpne','FluidBucketWrapper','Item.initCapabilities:');
  const capture=dump.split('Compiled from "Bucketable.java"')[1];
  order(capture,'Items.WATER_BUCKET:', 'saveToBucketTag:', 'ItemUtils.createFilledResult:');
  for(const fish of ['pufferfish','tropical_fish','salmon','cod'])assert(current.jeiInfo.has(mc+fish+'_bucket'));
});
test('only verified menus and stock are read, no machine access, spawning, or speculative credits',()=>{
  const coast=java('CoastRoutes')+java('CoastPlan');
  assert.doesNotMatch(coast,/\.(?:setItem|shrink|grow|addFreshEntity|getBlockEntity|getEntitiesOfClass|assemble|hurt)\(/);
  order(java('ProvisionOrder'),'take(WRAP,food.hand()', 'CoastPlan.ready','shore.held.forEach','missingMeals=','conditional=cook(');
  order(java('MarketDesk'),'CoastPlan.LIVE.contains(key)','else if','plain(s)','bag.merge(key');
  for(const [name,token] of [['SupplyDesk','shore.instructions()'],['ResupplyPlan','order.prepared()'],
    ['StationSurvey','CoastPlan.kitchen'],['DepartureDesk','CoastPlan.ready'],['RationShelf','market coast']])
    assert(java(name).includes(token));
});
