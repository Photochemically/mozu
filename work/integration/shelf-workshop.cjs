'use strict';
const assert=require('node:assert/strict');
// slot numbers are zero-based. A route can replace exactly two identical cells.
const swaps={
  rectifier:[3,5,'minecraft:honeycomb_block','create:electron_tube'],
  rectifier_t2:[3,5,'minecraft:gilded_blackstone','immersiveengineering:component_steel'],
  filtering_shelf:[6,8,'minecraft:prismarine_bricks','create:filter'],
  sightshelf:[6,8,'minecraft:gold_block','create:precision_mechanism'],
  sightshelf_t2:[6,8,'minecraft:emerald_block','silentgear:tyrian_steel_ingot'],
  treasure_shelf:[6,8,'#forge:storage_blocks/gold','silentgear:blaze_gold_ingot'],
  library:[6,8,'minecraft:ender_chest','immersiveengineering:component_electronic_adv']
};
const original=id=>'data/apotheosis/recipes/'+id+'.json';
const path=id=>'kubejs/data/expedition/recipes/workshop_'+id+'.json';
function grid(r){
  assert.equal(r.type,'minecraft:crafting_shaped');
  assert.deepEqual(r.conditions,[{type:'apotheosis:module',module:'enchantment'}]);
  assert.deepEqual(r.pattern.map(row=>row.length),[3,3,3]);
  const keys=[...r.pattern.join('')];
  assert(!keys.includes(' '));
  assert.deepEqual([...new Set(keys)].sort(),Object.keys(r.key).sort());
  return keys.map(k=>r.key[k]);
}
function audit(pack,read){
  const module=pack.modules.find(m=>m.id==='shelf_workshop');
  if(!module){
    for(const id of Object.keys(swaps))assert(!pack.files.has(path(id)));
    return [];
  }
  assert.deepEqual(Object.keys(module.recipes).sort(),Object.keys(swaps).map(k=>'workshop_'+k).sort());
  const plans=[];
  for(const [id,[a,b,old,part]] of Object.entries(swaps)){
    const native=read(original(id)),r=pack.recipes['workshop_'+id];
    assert.deepEqual(JSON.parse(pack.files.get(path(id)).content),r);
    assert.deepEqual(Object.keys(r).sort(),['conditions','key','pattern','result','type']);
    assert.deepEqual(native.result,{item:'apotheosis:'+id,count:1});
    assert.deepEqual(r.result,native.result);
    const before=grid(native),after=grid(r);
    for(let index=0;index<9;index++){
      if(index===a||index===b){
        assert.deepEqual(before[index],old.startsWith('#')?{tag:old.slice(1)}:{item:old});
        assert.deepEqual(after[index],{type:'forge:nbt',item:part});
      }else assert.deepEqual(after[index],before[index],id+' cell '+index);
    }
    assert.deepEqual(after.filter(e=>e.item===part),[after[a],after[b]]);
    plans.push({id,before,after});
  }
  return plans;
}
module.exports={swaps,original,path,grid,audit};
