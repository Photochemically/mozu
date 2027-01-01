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
const current=release(74),previous=release(73);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const fs=require('node:fs'),{createHash}=require('node:crypto'),{execFileSync}=require('node:child_process');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');

const selected=Object.entries(current.recipes).filter(([key])=>key.startsWith('brew_'));
test('garden and production can be removed independently; all pre-0.74 files rebuild exactly',()=>{
  assert.equal(selected.length,5);
  assert.equal(current.files.size,previous.files.size+6);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+9);
  for(const key of ['items','materials','book'])assert.deepEqual(current[key],previous[key]);
  for(const [id,r] of Object.entries(previous.recipes))assert.deepEqual(current.recipes[id],r,id);
  const file='kubejs/data/expedition/expedition_exchange/brewing.json';
  assert.deepEqual(JSON.parse(current.files.get(file).content),{schema:1,brewing:[{batch:3}]});
  const industrial=release(74,{field_brewing:false}),field=release(74,{herbal_workshop:false});
  assert(!industrial.files.has(file));assert(!industrial.jeiInfo.has('minecraft:brewing_stand'));
  assert.deepEqual(industrial.recipes,current.recipes);
  assert.deepEqual(field.files.get(file),current.files.get(file));
  assert.deepEqual(field.recipes,previous.recipes);
  const off=release(74,{herbal_workshop:false,field_brewing:false});
  assert.deepEqual(off.files,previous.files);
  assert.deepEqual(off.modules,previous.modules);
  const old=require('./build.cjs').assemble({version:'0.73.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.73.0/文件清单.json').files;
  assert.equal(old.files.size,files.length);
  for(const f of files)assert.equal(createHash('sha256').update(old.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
test('glass and additives cost exactly their original workbench ingredients, without consuming a filled bottle',()=>{
  const products={bottles:'glass_bottle',carrot:'golden_carrot',melon:'glistering_melon_slice',
    cream:'magma_cream',eye:'fermented_spider_eye'};
  for(const [k,out] of Object.entries(products)){
    const r=current.recipes['brew_'+k],v=read('minecraft',out);
    const inputs=v.pattern?v.pattern.join('').replaceAll(' ','').split('').map(c=>v.key[c]):v.ingredients;
    assert.equal(r.type,k==='bottles'?'create:mixing':'create:compacting');
    assert.deepEqual(r.ingredients.map(i=>i.item).sort(),inputs.map(i=>i.item).sort());
    for(const i of r.ingredients)assert.deepEqual(i,{type:'forge:nbt',item:i.item});
    assert.deepEqual(r.results,[{item:v.result.item,count:v.result.count??1}]);
    assert.deepEqual(r.conditions,[{type:'forge:mod_loaded',modid:'create'}]);
  }
  assert.deepEqual(read('minecraft','glass_bottle').pattern,['# #',' # ']);
  assert.deepEqual(read('minecraft','blaze_powder').result,{item:'minecraft:blaze_powder',count:2});
  assert.deepEqual(read('minecraft','sugar_from_sugar_cane').ingredients,[{item:'minecraft:sugar_cane'}]);
  require('./basin-conflicts.cjs').checkBatches(jars,forge,current,selected);
});
test('ten growing recipes use real soil, harvest and unpacking yield',()=>{
  for(const id of ['nether_wart','carrot','melon','sugar_cane','red_mushroom','brown_mushroom','poppy','allium','oxeye_daisy','dandelion']){
    const plant=read('immersiveengineering','cloche/'+id);
    assert.deepEqual(plant.input,{item:'minecraft:'+(id==='melon'?'melon_seeds':id)});
    assert(plant.time>0);
    if(id.endsWith('mushroom'))assert(plant.soil.some(i=>i.item==='minecraft:mycelium'));
    else if(id==='sugar_cane')assert.deepEqual(plant.soil,{tag:'forge:sand'});
    else assert.deepEqual(plant.soil,{item:id==='nether_wart'?'minecraft:soul_sand':'minecraft:dirt'});
    assert.equal(plant.results.length,1);
    assert.equal(plant.results[0].item,'minecraft:'+id);
    assert.equal(plant.results[0].count??1,['carrot','nether_wart'].includes(id)?2:1);
  }
  const press=read('immersiveengineering','metalpress/melon');
  assert.deepEqual(press.input,{item:'minecraft:melon'});
  assert.equal(press.mold,'immersiveengineering:mold_unpacking');
  assert.deepEqual(press.result,{item:'minecraft:melon_slice',count:9});
  assert.equal(read('minecraft','suspicious_stew').type,'minecraft:crafting_special_suspiciousstew');
});
test('compiled brewing steps, effect times, tank amounts, fuel, heat gate and return bottle',()=>{
  const v='1.20.1-47.4.10_mapped_official_1.20.1';
  const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
  const mods=['ImmersiveEngineering-1.20.1-10.2.0-183','create-1.20.1-6.0.8'].map(id=>path.join(process.env.MOZU_MODS_DIR,id+'.jar'));
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-classpath',[mapped,...mods].join(path.delimiter),'-c','-p','net.minecraft.world.item.alchemy.Potions',
    'net.minecraft.world.item.alchemy.PotionBrewing','net.minecraft.world.item.PotionItem',
    'net.minecraft.world.level.block.entity.BrewingStandBlockEntity',
    'com.simibubi.create.content.fluids.potion.PotionFluidHandler','com.simibubi.create.content.fluids.potion.PotionMixingRecipes',
    'com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity',
    'blusunrize.immersiveengineering.common.crafting.PotionRecipeGenerators'
    ],{encoding:'utf8',maxBuffer:4000000});
  function check(name,...tags){
    const c=dump.split('Compiled from "').find(s=>s.startsWith(name+'.java"'));
    assert(c,name);
    for(const tag of tags)assert.match(c,tag,name+' '+tag);
    return c;
  }
  check('BrewingStandBlockEntity',/bipush\s+20\b/,/sipush\s+400\b/,/BrewingRecipeRegistry\.canBrew/,/BrewingRecipeRegistry\.brewPotions/);
  check('PotionItem',/GLASS_BOTTLE/);
  const book=check('PotionBrewing',/NETHER_WART/,/REDSTONE/,/GLOWSTONE_DUST/);
  for(const tag of ['GOLDEN_CARROT','PUFFERFISH','MAGMA_CREAM','PHANTOM_MEMBRANE','SUGAR','GLISTERING_MELON_SLICE','FERMENTED_SPIDER_EYE'])
    assert(book.includes('Items.'+tag+':'),tag);
  const potions=check('Potions',/String strong_healing[\s\S]{0,830}iconst_1\s+\d+: iconst_1/);
  for(const name of ['night_vision','water_breathing','fire_resistance','slow_falling','swiftness','invisibility']){
    const slow=name==='slow_falling';
    for(const [id,ticks] of [[name,slow?1800:3600],['long_'+name,slow?4800:9600]]){
      const block=potions.split('String '+id)[1];
      assert(block && block.slice(0,845).match(new RegExp('sipush\\s+'+ticks)),id);
    }
  }
  check('PotionMixingRecipes',/sipush\s+1000/,/HeatCondition\.HEATED/,/BY_ITEM/);
  check('PotionFluidHandler',/getRequiredAmountForFilledBottle[\s\S]{0,200}sipush\s+250/,/fillBottle/);
  check('MechanicalMixerBlockEntity',/allowBrewingInMixer/,/PotionMixingRecipes\.BY_ITEM/);
  check('PotionRecipeGenerators',/sipush\s+1000[\s\S]{0,300}sipush\s+1000/,/sipush\s+250/,/sipush\s+6400/);
});
test('stand kit consults the real barrel planner and stays behind both features',()=>{
  const station=java('StationSurvey');
  assert(station.includes('if(!tasksEnabled())return false;'));
  assert(station.includes('if(task.purpose()==DepotTask.Purpose.BREW)return BrewDesk.enabled();'));
  assert(station.includes('BrewRoutes.parts(p.level())'));
  assert(station.includes('BrewPlan.starter(plan,brewing)'));
  assert(java('DepotTask').includes('BREW(Job.SHOP,"build brew"'));
  assert(java('BrewDesk').includes('if(StationSurvey.tasksEnabled())'));
  assert(java('DepartureBag').includes('BrewPlan.Medicine.valueOf(r.name()).matches('));
  assert(java('JourneyLog').includes('DepartureBag.drink('));
});
test('supply views are opt-in and read only, no world scans or grants',()=>{
  for(const key of ['BrewPlan','BrewDesk','BrewGarden','BrewRoutes']){
    assert.doesNotMatch(java(key),/\.(?:shrink|grow|give|addItem|drop|removeItem|setItem|setTag|setBlock|getBlockEntity|getChunk|getEntities|spawnAtLocation|setChanged|setCount)\(/);
  }
  assert(java('DepartureDesk').includes('BrewDesk.link'));
  assert(java('JourneyDesk').includes('BrewDesk.trips()'));
  assert(java('Exchange').includes('BrewDesk.commands()'));
  for(const tag of ['CustomPotionEffects','Items.POTION','ForgeCaps','FakePlayer','clearHands'])assert(java('BrewDesk').includes(tag));
  for(const tag of ['allowBrewingInMixer','BottlingMachineRecipe','MetalPressRecipe','BrewingRecipeRegistry','getRequiredAmountForFilledBottle'])
    assert(java('BrewRoutes').includes(tag));
});
