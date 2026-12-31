'use strict';
const assert=require('node:assert/strict');
const {bill}=require('./base-audit.cjs');
const mc='minecraft:',cr='create:',ie='immersiveengineering:';
const counts={base_depot:0,depot_lines:10,depot_conveyors:7};
const planks='#minecraft:planks',slabs='#minecraft:wooden_slabs';
const barrel=[...Array(6).fill(planks),slabs,slabs];
const hopper=[...Array(8).fill(planks),...Array(5).fill('#forge:ingots/iron')];
const grid=new Set(['hopper','stock_link','package_frogport','reinforced_crate']);
const press=new Set(['andesite_tunnel','brass_tunnel','conveyor_vertical']);
function audit(pack,read){
  const seen=new Set();
  const create=id=>read('create','crafting/'+id);
  const engineer=id=>read('immersiveengineering','crafting/'+id);
  const vanilla=['hopper','dried_kelp','comparator','lightning_rod','redstone_torch','iron_trapdoor'].map(k=>mc+k);
  function parts(id){
    if(id==='#forge:barrels/wooden')return barrel;
    if(id===cr+'item_vault')return bill(create('kinetics/item_vault')).flatMap(parts);
    if(id===cr+'transmitter')return bill(create('materials/transmitter'));
    if(id===ie+'crate')return bill(engineer('crate'));
    return [id];
  }
  for(const [owner,total] of Object.entries(counts)){
    const m=pack.modules.find(x=>x.id===owner);
    if(!m)continue;
    const mods=owner==='base_depot'?['create','expedition_exchange']:
      owner==='depot_lines'?['create']:['create','immersiveengineering'];
    assert.deepEqual(m.requires,mods);
    assert.deepEqual(m.dependsOn,[]);
    assert.equal(Object.keys(m.recipes||{}).length,total);
    assert(!m.items && !m.guidePages && !m.materials);
    if(owner==='base_depot'){
      const path='kubejs/data/expedition/expedition_exchange/depot.json';
      assert.deepEqual(Object.keys(m.resources),[path]);
      assert.deepEqual(JSON.parse(pack.files.get(path).content),{schema:1,depot:[{seconds:30,capacity:64}]});
      continue;
    }
    assert(!m.resources);
    const names=owner==='depot_lines'?
      'andesite_funnel andesite_tunnel brass_funnel brass_tunnel stockpile_switch packager item_vault stock_link package_frogport hopper':
      'sorter conveyor_extract conveyor_dropper conveyor_redstone conveyor_splitter conveyor_vertical reinforced_crate';
    for(const name of names.split(' ')){
      const id='depot_'+name;
      const r=m.recipes[id];
      const file=pack.files.get('kubejs/data/expedition/recipes/'+id+'.json');
      assert.deepEqual(r,pack.recipes[id]);
      assert.deepEqual(file.modules,[owner]);
      assert.deepEqual(JSON.parse(file.content),r,id);
      const native=name==='hopper'?null:owner==='depot_conveyors'?engineer(name):
        create((name==='item_vault'?'kinetics/':'logistics/')+name);
      const cost=native?bill(native).flatMap(parts):hopper;
      const product=native?{item:native.result.item,count:native.result.count||1}:{item:mc+'hopper',count:1};
      const conditions=mods.map(modid=>({type:'forge:mod_loaded',modid}));
      assert.equal(product.item,(name==='hopper'?mc:owner==='depot_lines'?cr:ie)+name);
      let inputs;
      if(grid.has(name)){
        assert.deepEqual(r,{type:cr+'mechanical_crafting',acceptMirrored:false,pattern:r.pattern,key:r.key,
          result:product,conditions},id);
        const line=r.pattern.join('');
        assert(r.pattern.length<=5 && r.pattern.every(s=>s.length===r.pattern[0].length && s.length<=4));
        assert.deepEqual([...new Set(line.replaceAll(' ',''))].sort(),Object.keys(r.key).sort());
        inputs=bill({...r,type:mc+'crafting_shaped'});
      }else{
        assert.deepEqual(r,{type:cr+(press.has(name)?'compacting':'mixing'),ingredients:r.ingredients,
          results:[product],conditions},id);
        assert(r.ingredients.length<=10);
        inputs=bill({...r,type:mc+'crafting_shapeless'});
      }
      assert.deepEqual(inputs.sort(),cost.slice().sort(),id);
      assert(!inputs.some(s=>/crate|vault|barrel|chest|postbox|package|filter/.test(s)));
      seen.add(id);
    }
  }
  assert.deepEqual([...seen].sort(),Object.keys(pack.recipes).filter(id=>id.startsWith('depot_')).sort());
  return {seen,items:vanilla};
}
module.exports={counts,audit};
