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
const current=release(75),previous=release(74);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const fs=require('node:fs'),{createHash}=require('node:crypto'),{execFileSync}=require('node:child_process');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');

const selected=Object.entries(current.recipes).filter(([k])=>k.startsWith('care_'));
const mc='minecraft:';
test('optional supplies and honey processing have independent switches; exact rebuild of 0.74',()=>{
  const cfg='kubejs/data/expedition/expedition_exchange/care.json';
  assert.equal(current.files.size,previous.files.size+3);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+7);
  assert.deepEqual(JSON.parse(current.files.get(cfg).content),{schema:1,care:[{honey:1,milk:1}]});
  const noHelp=release(75,{field_care:false});
  assert(!noHelp.files.has(cfg));assert(!noHelp.jeiInfo.has('minecraft:milk_bucket'));
  assert.deepEqual(noHelp.recipes,current.recipes);
  const noWork=release(75,{honey_processing:false});
  assert.deepEqual(noWork.files.get(cfg),current.files.get(cfg));
  assert.deepEqual(noWork.recipes,previous.recipes);
  const off=release(75,{field_care:false,honey_processing:false});
  assert.deepEqual(off.files,previous.files);
  assert.deepEqual(off.modules,previous.modules);
  for(const k of ['items','book','materials'])assert.deepEqual(current[k],previous[k]);
  const files=require('../../outputs/联动试用版-v0.74.0/文件清单.json').files;
  const old=require('./build.cjs').assemble({version:'0.74.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  assert.equal(old.files.size,files.length);
  for(const f of files)assert.equal(createHash('sha256').update(old.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
test('honey drains and fills at 250 mB, no free bottle in either conversion or fermentation',()=>{
  const drain=read('create','emptying/honey_bottle'),fill=read('create','filling/honey_bottle');
  assert.deepEqual(drain.ingredients,[{item:mc+'honey_bottle'}]);
  assert.deepEqual(drain.results,[{item:mc+'glass_bottle'},{fluid:'create:honey',amount:250}]);
  assert.deepEqual(fill.ingredients,[{item:mc+'glass_bottle'},{fluidTag:'forge:honey',amount:250}]);
  assert.deepEqual(fill.results,drain.ingredients);
  const block=read('create','mixing/honey');
  assert.deepEqual(block.ingredients,[{item:mc+'honey_block'}]);
  assert.equal(block.heatRequirement,'heated');
  assert.deepEqual(block.results,[{fluid:'create:honey',amount:1000}]);
  const split=read('minecraft','honey_bottle');
  assert.deepEqual(split.ingredients.map(i=>i.item),[mc+'honey_block',...Array(4).fill(mc+'glass_bottle')]);
  assert.deepEqual(split.result,{item:mc+'honey_bottle',count:4});
  const b=current.recipes.stead_bottle_honey;
  assert.deepEqual(b.fluid,{tag:'forge:honey',amount:250});
  assert.deepEqual(b.input,fill.ingredients[0]);assert.deepEqual(b.results,fill.results);
  const f=read('immersiveengineering','fermenter/honey');
  assert.deepEqual(f.input,drain.ingredients[0]);assert.deepEqual(f.result,drain.results[0]);
  assert.deepEqual(f.fluid,{fluid:'immersiveengineering:ethanol',amount:250});assert.equal(f.energy,6400);
  const bucket=read('minecraft','bucket');
  assert.deepEqual(bucket.pattern,['# #',' # ']);assert.deepEqual(bucket.key,{'#':{item:mc+'iron_ingot'}});
  assert.deepEqual(bucket.result,{item:mc+'bucket'});
});
test('heated honey recipes match three sugars or exceed the existing two-sugar cake price',()=>{
  assert.equal(selected.length,2);
  const sugar=read('minecraft','sugar_from_honey_bottle'),eye=read('minecraft','fermented_spider_eye');
  assert.deepEqual(sugar.ingredients,[{item:mc+'honey_bottle'}]);
  assert.deepEqual(sugar.result,{item:mc+'sugar',count:3});
  assert.deepEqual(eye.ingredients.map(i=>i.item).sort(),['brown_mushroom','spider_eye','sugar'].map(i=>mc+i));
  const base=current.recipes.farm_cake;
  assert.equal(base.ingredients.filter(i=>i.item===mc+'sugar').length,2);
  assert.equal(base.ingredients.find(i=>i.fluidTag==='forge:milk').amount,1000);
  for(const [key,r] of selected){
    const cake=key==='care_cake';
    const solids=cake?['create:dough',mc+'egg']:[...Array(3).fill(mc+'spider_eye'),...Array(3).fill(mc+'brown_mushroom')];
    const parts=solids.map(item=>({type:'forge:nbt',item}));
    if(cake)parts.push({fluidTag:'forge:milk',amount:1000});
    parts.push({fluidTag:'forge:honey',amount:250});
    assert.deepEqual(r,{type:'create:mixing',heatRequirement:'heated',ingredients:parts,
      results:cake?base.results:[{item:eye.result.item,count:3}],conditions:[{type:'forge:mod_loaded',modid:'create'}]});
  }
  require('./basin-conflicts.cjs').checkBatches(jars,forge,current,selected);
});
test('locked vanilla and Forge effect removal, actual stacked return, adult cow and full hive paths',()=>{
  const v='1.20.1-47.4.10_mapped_official_1.20.1';
  const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-classpath',mapped,'-c','-p','net.minecraft.world.item.MilkBucketItem','net.minecraft.world.item.HoneyBottleItem',
      'net.minecraft.world.entity.LivingEntity','net.minecraft.world.entity.animal.Cow','net.minecraft.world.level.block.BeehiveBlock',
      'net.minecraft.world.effect.MobEffectInstance','net.minecraftforge.common.extensions.IForgeMobEffectInstance',
      'net.minecraftforge.fluids.capability.wrappers.FluidBucketWrapper'],{encoding:'utf8',maxBuffer:4000000});
  function body(name,method){
    const c=dump.split('Compiled from "').find(s=>s.startsWith(name+'.java"'));
    assert(c,name);
    const i=c.indexOf(method+'(');
    assert(i>0,method);
    return c.slice(i).split(/\r?\n\r?\n/)[0];
  }
  function order(s,...keys){
    let start=0;
    for(const k of keys){const pos=s.indexOf(k,start);assert(pos>=0,k);start=pos+k.length;}
  }
  const honey=body('HoneyBottleItem','finishUsingItem');
  order(honey,'MobEffects.POISON','removeEffect:','isEmpty:','Items.GLASS_BOTTLE','instabuild','Inventory.add:','Player.drop:');
  assert(!honey.includes('curePotionEffects:'));
  order(body('MilkBucketItem','finishUsingItem'),'curePotionEffects:','instabuild','shrink:','Items.BUCKET:');
  order(body('LivingEntity','curePotionEffects'),'isCurativeItem:','MobEffectEvent$Remove','post:','onEffectRemoved:','Iterator.remove:');
  order(body('MobEffectInstance','setDetailsFrom'),'curativeItems:','ArrayList','curativeItems:');
  order(body('IForgeMobEffectInstance','isCurativeItem'),'getCurativeItems:','anyMatch:');
  order(body('FluidBucketWrapper','getFluid'),'MilkBucketItem','ForgeMod.MILK','1000');
  order(body('Cow','mobInteract'),'Items.BUCKET:','isBaby:','Items.MILK_BUCKET:');
  order(body('BeehiveBlock','use'),'iconst_5','Items.GLASS_BOTTLE','Items.HONEY_BOTTLE','isSmokeyPos:');
});
test('read-only preview, advisory farm and consumption records do not alter effects, production or dispatch',()=>{
  const ui=java('CareDesk'),log=java('JourneyLog'),proc=java('CareProcessing');
  for(const src of [ui,proc,java('CarePlan')])
    assert.doesNotMatch(src,/\.(?:shrink|grow|setCanceled|give|addItem|addEffect|curePotionEffects|removeEffect|setItem|setBlock|getBlockEntity|getChunk|spawnAtLocation|setChanged)\(/);
  assert(ui.includes('new MobEffectInstance(instance).isCurativeItem(milk.copy())'));
  assert(ui.indexOf('world.hasChunksAt')<ui.indexOf('p.pick('));
  assert(ui.includes('LivingEntityUseItemEvent.Start') && ui.includes('p.displayClientMessage'));
  assert(log.includes('CarePlan.spent') && log.includes('trip.drink(kind)') && log.includes('!ledger.contains(LIVE)'));
  assert(proc.includes('FluidUtil.getFluidHandler(sample(MILK))'));
  assert(java('StationSurvey').includes('CarePlan.kit'));
  assert(java('BrewDesk').includes('CarePlan.Pack.of(loaded.care(),true,CareDesk.stock(p))'));
  assert(java('BrewDesk').includes('CarePlan.substitute(sugar,reserve.honey().spare())'));
  assert(proc.includes('one(input.getCraftingRemainingItem(),sample(EMPTY),1)'));
  assert(java('DepartureDesk').includes('CareDesk.link'));
  assert(java('JourneyDesk').includes('j.honeyUsed()'));
  assert(!java('DepotRules').includes('milk_bucket'));
  assert(!java('RefillPlan').includes('honey_bottle'));
});
