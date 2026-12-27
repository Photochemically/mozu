'use strict';
// A bounded balance sheet over the recipes in this pack. Expand only recipes with a
// single deterministic output and use the verified item tags, never JEI display names.
const assert=require('node:assert/strict');
const {assemble}=require('./build.cjs');
const {batch,sources,contract}=require('./economy.cjs');
const tiers=['common','uncommon','rare','epic','mythic'];
const metals=['crimson_steel','azure_electrum','tyrian_steel'];
const sg='silentgear:',ap='apotheosis:';
function parts(src,r) {
  if(r.type==='immersiveengineering:arc_furnace'){
    assert(Number.isSafeInteger(r.time)&&r.time>0&&Number.isSafeInteger(r.energy)&&r.energy>0);
    assert(r.additives.length<=4 && !r.slag && !r.secondaries && !r.byproducts);
    r={...r,inputs:[r.input,...r.additives]};
  }
  const {components,result}=batch(r);
  const items=components.map(i=>{
    if(!i.startsWith('#'))return i;
    const values=src.tags[i.slice(1)];
    assert.equal(values?.length,1,'ambiguous input '+i);
    return values[0];
  }).sort();
  assert.deepEqual(result,result.count===undefined?{item:result.item}:{item:result.item,count:result.count});
  return {items,item:result.item,count:result.count??1};
}
const stock=items=>Object.fromEntries([...new Set(items)].sort().map(k=>[k,items.filter(i=>i===k).length]));
function industrial(src,built){
  const recipes=built.recipes;
  const read=name=>src.read('data/silentgear/recipes/'+name+'.json');
  const check=r=>parts(src,r);
  const exact=(r,items,item,count=1)=>assert.deepEqual(check(r),{items:items.sort(),item,count});
  const flame='minecraft:blaze_powder',gold='minecraft:gold_ingot';
  for(const [recipe,n] of [[read('blaze_gold_ingot'),4],[read('compounding/metal/blaze_gold_ingot'),2],
    [recipes.blaze_gold_heated,3],[recipes.blaze_gold_arc,3]])
    exact(recipe,[gold,...Array(n).fill(flame)],sg+'blaze_gold_ingot');
  assert.equal(recipes.blaze_gold_heated.heatRequirement,'heated');
  assert.equal(recipes.shell_compacting.type,'create:compacting');
  assert.deepEqual(check(recipes.shell_compacting),check(read('crushed_shulker_shell')));
  const high=check(read('compounding/metal/tyrian_steel_ingot'));
  assert.equal(recipes.tyrian_superheated.heatRequirement,'superheated');
  for(const r of [recipes.tyrian_superheated,recipes.tyrian_arc])assert.deepEqual(check(r),high);
  const inputs=new Map();
  let energy=0,ticks=0;
  for(const [metal,mix,arc] of [
    ['crimson_steel',recipes.crimson_steel_mixing,recipes.crimson_steel_arc],
    ['azure_electrum',recipes.azure_electrum_mixing,recipes.azure_electrum_arc],
    ['tyrian_steel',recipes.tyrian_superheated,recipes.tyrian_arc]
  ]){
    assert.equal(mix.type,'create:mixing');
    assert.equal(arc.type,'immersiveengineering:arc_furnace');
    const step=check(arc);
    assert.deepEqual(check(mix),step);
    assert.equal(step.item,sg+metal+'_ingot');
    assert.equal(step.count,metal==='tyrian_steel'?4:1);
    inputs.set(step.item,step.items.flatMap(it=>inputs.get(it)??[it]));
    energy+=arc.energy;
    ticks+=arc.time;
  }
  inputs.set(sg+'crushed_shulker_shell',check(recipes.shell_compacting).items);
  const raw=inputs.get(high.item).flatMap(i=>i===sg+'crushed_shulker_shell'?inputs.get(i):[i]);
  const kits={};
  for(const [color,metal] of [['crimson','crimson_steel'],['azure','azure_electrum']]){
    const alt=recipes['assemble_'+color+'_kit'],orig=read(color+'_repair_kit');
    assert.equal(alt.type,'create:mechanical_crafting');
    const cells=r=>[...r.pattern.join('')].map(c=>r.key[c]??null);
    const expected=cells(orig);
    expected[7]={item:'immersiveengineering:component_steel'};
    assert.deepEqual(cells(alt),expected);
    assert.deepEqual(alt.result,orig.result);
    const result=check(alt);
    assert.equal(result.count,1);
    const alloy=sg+metal+'_ingot';
    assert.equal(result.items.filter(x=>x===alloy).length,4);
    const components=result.items.flatMap(item=>item===alloy?inputs.get(item):
      item==='immersiveengineering:component_steel'?check(recipes.mechanical_steel).items:[item]);
    kits[color]=stock(components);
  }
  for(const metal of metals){
    const ingot=sg+metal+'_ingot',dust=sg+metal+'_dust';
    const r=recipes['mill_'+metal];
    assert.equal(r.type,'create:mixing');
    exact(r,[ingot,ingot,'minecraft:flint'],dust,2);
    const hammer=read(metal+'_dust');
    assert(hammer.damage>0&&hammer.result.item===dust);
    for(const method of ['blasting','smelting']){
      const back=read(metal+'_dust_'+method);
      assert.deepEqual(src.tags[back.ingredient.tag],[dust]);
      assert.equal(back.result,ingot);
      assert(back.experience>0);
    }
    const mat=built.materials[metal+'_finish'];
    const base=src.read('data/silentgear/silentgear_materials/'+metal+'.json');
    assert.deepEqual(src.tags[base.crafting_items.main.tag],[ingot]);
    assert.equal(mat.availability.tier,base.availability.tier);
    assert.equal(mat.availability.can_salvage,false);
    assert.deepEqual(mat.crafting_items,{main:{item:dust}});
    assert.deepEqual(Object.keys(mat.stats),[metal==='crimson_steel'?'lining':'coating']);
  }
  return {tyrian:{input:stock(raw),output:high.count,energy,ticks},kits};
}

function bounds(min,max,durability,damage){
  assert(Number.isInteger(durability)&&durability>=0&&Number.isInteger(damage)&&damage>=0&&damage<=durability);
  const upper=durability?Math.max(min,Math.floor(max*(durability-damage)/durability)):max;
  return {min,max:upper,mean:(min+upper)/2};
}
function salvage(src,built){
  const rows=[];
  for(const tier of tiers){
    const path='data/apotheosis/recipes/salvaging/'+tier+'_material.json';
    const native=src.read(path), recipe=JSON.parse(built.files.get('kubejs/'+path).content);
    const fee=src.read('data/apotheosis/recipes/reforging/'+tier+'.json');
    assert.equal(fee.rarity,ap+tier);
    const base=native.outputs[0];
    assert.deepEqual([base.min_count,base.max_count,base.stack.item],[1,4,ap+tier+'_material']);
    const max=tier==='common'?1:2;
    assert.deepEqual(recipe,{...native,outputs:[{...base,max_count:max}]});
    assert(max<=fee.material_cost,'positive material return '+tier);
    rows.push({tier,old:bounds(1,4,100,0),full:bounds(1,max,100,0),worn:bounds(1,max,100,1),
      cost:[fee.material_cost,fee.sigil_cost,fee.level_cost]});
  }
  for(const tier of [...tiers,'ancient']){
    const path='data/apotheosis/recipes/salvaging/'+tier+'_gem_dust.json';
    assert.equal(src.read(path).input.type,'apotheosis:gem');
    assert(!built.files.has('kubejs/'+path));
  }
  return rows;
}
function grading(src,built){
  const recipes=built.recipes;
  for(const [name,tier] of [['glowing','common'],['blazing','uncommon']]){
    const recipe=recipes['reclaim_'+name+'_dust'];
    const orig=parts(src,src.read('data/silentgear/recipes/'+name+'_dust.json'));
    const alt=parts(src,recipe);
    assert.equal(recipe.type,'create:mixing');
    assert.equal(recipe.heatRequirement,'heated');
    assert.deepEqual(recipe.conditions,[{type:'apotheosis:module',module:'adventure'},{type:'forge:mod_loaded',modid:'silentgear'}]);
    const items=orig.items.filter(i=>i!=='minecraft:stick');
    const index=items.indexOf('minecraft:glowstone_dust');
    assert(index>=0);
    items[index]=ap+tier+'_material';
    assert.deepEqual(alt,{...orig,items:items.sort()});
  }
  const grades={};
  for(const [idx,tier] of tiers.slice(2).entries()){
    const slot=idx+2,item=ap+tier+'_material',name='grader_catalysts/tier'+slot;
    const tag=JSON.parse(built.files.get('kubejs/data/silentgear/tags/items/'+name+'.json').content);
    assert.deepEqual(tag,{replace:false,values:[{id:item,required:false}]});
    assert(!src.tags[sg+'grader_catalysts'].includes(item));
    grades[item]=slot;
  }
  return grades;
}
function audit(src=sources(),built=assemble()){
  const service=contract(built,'service').service;
  const targets=service.flatMap(g=>g.targets);
  assert.equal(new Set(targets).size,14);
  assert.equal(targets.length,14);
  assert.deepEqual(service.map(g=>[g.material,g.percent,g.cap,g.levels,g.limit]),[
    ['create:iron_sheet',25,64,1,3],['immersiveengineering:component_steel',35,192,2,2],
    ['immersiveengineering:wire_aluminum',15,48,1,3],['immersiveengineering:component_iron',30,120,2,2],
    [sg+'tyrian_steel_ingot',25,160,4,2]
  ]);
  return {archives:src.archives,...industrial(src,built),salvage:salvage(src,built),grades:grading(src,built),
    service:targets.length,scope:'Pinned static inputs only. No tag runtime, configuration multipliers or machine ticks simulated.'};
}
module.exports={audit,bounds};
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
