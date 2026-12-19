'use strict';
// Keep the conditional IE route separate from guaranteed smelting and static SG recipes.
const assert=require('node:assert/strict');
const path=require('node:path');
const {modsDir}=require('../../loot-valuation/sources.cjs');
const {inspect}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const {originals,resolver}=require('../../material-bypass-review/processing.cjs');
const previous=require('../../material-bypass-review/results.json');
const pins=require('../../../mod-audit/manifest.json');
const mc='minecraft:',ie='immersiveengineering:';

function checkArc() {
  const jar=pins.filter(p=>p.file.startsWith('ImmersiveEngineering-'));
  assert.equal(jar.length,1);
  // originals() checks this file's digest before we read the methods.
  const root='blusunrize.immersiveengineering.';
  const types=['ImmersiveEngineering','common.crafting.ArcRecyclingCalculator',
    'common.crafting.ArcRecyclingCalculator$RecipeIterator','common.crafting.ArcRecyclingRecipe'].map(n=>root+n);
  const [init,calc,iterator,output]=types;
  const bytecode=inspect(path.join(modsDir(),jar[0].file),types);
  bytecode.in(init,'setup','RecipeType.f_44107_',1); // CRAFTING
  bytecode.in(init,'setup','ArcRecyclingChecker.allowRecipeTypeForRecycling:',2);
  bytecode.in(init,'setup','ArcRecyclingChecker.allowSimpleItemForRecycling:',2);
  bytecode.in(init,'lambda$setup$5','net/minecraft/world/item/BucketItem',1);
  for(const key of ['ApiUtils.breakStackIntoPreciseIngots','ArcRecyclingChecker.isValidRecyclingOutput','ddiv'])
    bytecode.in(iterator,'getRecycleCalculation',key);
  bytecode.in(calc,'makeRecipe','int 51200',1);
  assert(bytecode.code(calc,'makeRecipe').some(line=>/bipush\s+100$/.test(line.trim())));
  for(const key of ['m_41763_', 'm_41776_', 'm_41773_', 'isub','fdiv','addOutputToList'])
    bytecode.in(output,'generateActualOutput',key);
  bytecode.in(output,'addOutputToList','double 9.0d',1);
  bytecode.in(output,'addOutputToList','d2i',3);
}

function cycles(recipe) {
  const metalTrips=previous.diagnostics.roundTrips.filter(t=>[mc+'iron_ingot',ie+'ingot_steel'].includes(t.item));
  assert.equal(metalTrips.length,10);
  assert(metalTrips.every(t=>t.rate===1));
  for(const metal of ['iron','steel']) {
    const dust='forge:dusts/'+metal,ingot='forge:ingots/'+metal;
    const crush=recipe(ie+'crusher/ingot_'+metal),arc=recipe(ie+'arcfurnace/dust_'+metal);
    assert.deepEqual(crush.input,{tag:ingot});
    assert.deepEqual(crush.result,{tag:dust});
    assert.deepEqual(crush.secondaries,[]);
    assert.deepEqual(arc.input,{tag:dust});
    assert.deepEqual(arc.results,[{tag:ingot}]);
    assert.deepEqual(arc.additives,[]);
    assert(!arc.slag && !arc.secondaries);
  }
  const slag=recipe(ie+'crusher/slag');
  assert.deepEqual(slag.input,{tag:'forge:slag'});
  assert.deepEqual(slag.result,{item:ie+'slag_gravel'});
  assert.deepEqual(slag.secondaries,[]);

  const press=recipe(ie+'metalpress/blaze_rod'),crusher=recipe(ie+'crusher/blaze_powder');
  assert.deepEqual(press.input,{base_ingredient:{item:mc+'blaze_powder'},count:5});
  assert.deepEqual(press.result,{item:mc+'blaze_rod'});
  assert.deepEqual(crusher.input,{tag:'forge:rods/blaze'});
  assert.deepEqual(crusher.result,{count:4,item:mc+'blaze_powder'});
  assert.deepEqual(crusher.secondaries,[{chance:0.5,output:{tag:'forge:dusts/sulfur'}}]);
  const create=recipe('create:crushing/blaze_rod');
  assert.deepEqual(create.ingredients,[press.result]);
  assert(create.results.every(r=>r.item===mc+'blaze_powder'));
  const powder=create.results.reduce((sum,r)=>sum+(r.count??1)*(r.chance??1),0);
  assert.equal(powder,3.75);
  const obsidian=recipe('create:crushing/obsidian');
  assert.deepEqual(obsidian.ingredients,[{item:mc+'obsidian'}]);
  assert.deepEqual(obsidian.results,[{item:'create:powdered_obsidian'},{chance:0.75,item:mc+'obsidian'}]);
  return {equalMetalTrips:metalTrips.length,blazePowderIn:press.input.count,
    iePowder:crusher.result.count,ieExpectedSulfur:crusher.secondaries[0].chance,createExpectedPowder:powder,
    expectedPowderedObsidianWithRepeatedCrushing:1/(1-obsidian.results[1].chance)};
}

function verify({recipes,tags},prices) {
  const recipe=k=>{assert(recipes.has(k),'Missing recipe '+k);return recipes.get(k);};
  for(const optional of [false,true]) {
    const tag=resolver(tags,optional);
    assert.deepEqual(tag('forge:ingots/iron'),[mc+'iron_ingot']);
    assert.deepEqual(tag('forge:ingots/steel'),[ie+'ingot_steel']);
    assert.deepEqual(tag('forge:slag'),[ie+'slag']);
    assert(!tag(ie+'recycling/ignored_components').includes(mc+'iron_ingot'));
    assert(tag('forge:rods/blaze').includes(mc+'blaze_rod'));
  }
  const bucket=recipe(mc+'bucket');
  assert.equal(bucket.type,mc+'crafting_shaped');
  assert(!bucket.conditions);
  assert.deepEqual([...recipes].filter(([,r])=>r.result?.item===mc+'bucket' || r.result===mc+'bucket')
    .map(([id])=>id),[mc+'bucket']);
  assert.deepEqual(bucket.pattern,['# #',' # ']);
  assert.deepEqual(bucket.key,{'#':{tag:'forge:ingots/iron'}});
  assert.deepEqual(bucket.result,{item:mc+'bucket'});
  const smelt=recipe(mc+'iron_nugget_from_smelting'),blast=recipe(mc+'iron_nugget_from_blasting');
  assert.equal(smelt.type,mc+'smelting');
  assert.equal(blast.type,mc+'blasting');
  assert.deepEqual(smelt.ingredient,blast.ingredient);
  assert.equal(smelt.result,mc+'iron_nugget');
  assert.equal(blast.result,smelt.result);
  const smeltable=new Set(smelt.ingredient.map(i=>i.item));
  assert(smeltable.has(mc+'chainmail_chestplate') && !smeltable.has(mc+'bucket'));
  const steel=recipe(ie+'blastfurnace/steel');
  assert.equal(steel.type,ie+'blast_furnace');
  assert.equal(steel.time,1200);
  assert.deepEqual(steel.input,{tag:'forge:ingots/iron'});
  assert.deepEqual(steel.result,{tag:'forge:ingots/steel'});
  assert.deepEqual(steel.slag,{tag:'forge:slag'});
  const fuels={};
  for(const [name,source] of Object.entries(previous.fuels)) {
    const fuel=recipe(source.id);
    assert.equal(fuel.type,ie+'blast_furnace_fuel');
    assert(resolver(tags,false)(fuel.input.tag).includes(source.item));
    assert.equal(fuel.time,source.ticks);
    assert.equal(prices.value(source.item),source.price);
    const pieces=steel.time/fuel.time;
    assert.equal(pieces,source.perSteel);
    fuels[name]={pieces,cost:pieces*source.price};
  }
  assert.deepEqual(fuels,{coke:{pieces:1,cost:3},charcoal:{pieces:4,cost:8}});
  const iron=prices.value(mc+'iron_ingot'),steelValue=prices.value(ie+'ingot_steel');
  assert.deepEqual([iron,steelValue,prices.value(mc+'iron_nugget'),prices.value(mc+'iron_block')],[4,10,4/9,36]);
  return {smeltable,iron,steelValue,fuels,cycles:cycles(recipe)};
}

function sources(prices) {
  const result=verify(originals(),prices);
  checkArc();
  return result;
}
module.exports={sources,verify};
