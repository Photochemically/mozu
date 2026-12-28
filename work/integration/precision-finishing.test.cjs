'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const config=require('./config.json'),{assemble}=require('./build.cjs');
const full=assemble(),moduleData=full.modules.find(m=>m.id==='precision_finishing');
const off=(id)=>assemble({...config,modules:{...config.modules,[id]:false}});
const routes={
  crimson_steel:['silentgear:crimson_steel_ingot','silentgear:crimson_steel_dust','crimson_steel_finish','lining'],
  azure_electrum:['silentgear:azure_electrum_ingot','silentgear:azure_electrum_dust','azure_electrum_finish','coating'],
  tyrian_steel:['silentgear:tyrian_steel_ingot','silentgear:tyrian_steel_dust','tyrian_steel_finish','coating'],
  rose_quartz:['create:rose_quartz','create:polished_rose_quartz','rose_tip','tip']
};
const recipe=k=>'kubejs/data/expedition/recipes/'+k+'.json';

test('disabling only precision finishing restores all 0.21 paths, prior data and reviewed icons match',()=>{
  const baseline={...config,modules:{...config.modules,limbo_trial:false,relic_forging:false,master_materials:false,advanced_crafting:false}};
  const full=assemble(baseline),old=assemble({...baseline,modules:{...baseline.modules,precision_finishing:false}});
  const previous=require('../../outputs/联动试用版-v0.21.0/文件清单.json').files;
  assert.deepEqual([...old.files.keys()].sort(),previous.map(row=>row.path).sort());
  for(const row of previous)if(row.path.includes('/data/')||row.path.endsWith('.png'))
    for(const bundle of [old,full])
      assert.equal(createHash('sha256').update(bundle.files.get(row.path).content).digest('hex'),require('./asset-history.cjs').expected(row),row.path);
  assert.deepEqual([...full.files.keys()].filter(k=>!old.files.has(k)).sort(),Object.keys(moduleData.recipes).map(recipe).sort());
  assert.deepEqual(full.materials,old.materials);
  assert.deepEqual(full.items,old.items);
});
test('each precision output maps uniquely to a real part and an active two-part effect',()=>{
  const rules=JSON.parse(full.files.get('kubejs/data/expedition/expedition_exchange/weaves.json').content).rules;
  for(const [,item,mat,slot] of Object.values(routes)){
    assert.deepEqual(Object.keys(full.materials).filter(k=>full.materials[k].crafting_items.main?.item===item),[mat]);
    assert(full.materials[mat].stats[slot]);
    assert(rules.some(r=>r.parts.length===2&&r.parts.includes(slot+'/'+mat)));
  }
});
test('no free grade reset, duplicate output, chance, extra ore or returned catalyst on either route',()=>{
  assert.equal(Object.keys(moduleData.recipes).length,8);
  for(const [id,[item,result]] of Object.entries(routes)){
    for(const kind of ['mixing','blueprint']){
      const r=JSON.parse(full.files.get(recipe('finish_'+id+'_'+kind)).content);
      const strict={type:'forge:nbt',item};
      const mods=['silentgear','create'].map(modid=>({type:'forge:mod_loaded',modid}));
      if(kind==='mixing')
        assert.deepEqual(r,{type:'create:mixing',conditions:mods,heatRequirement:'heated',
          ingredients:[strict,{item:'create:powdered_obsidian'},{item:'minecraft:amethyst_shard'}],
          results:[{item:result,nbt:{SGear_Grade:'C'}}]});
      else
        assert.deepEqual(r,{type:'immersiveengineering:blueprint',category:'components',
          conditions:[...mods,{type:'apotheosis:module',module:'adventure'}],
          inputs:[strict,{item:'immersiveengineering:dust_hop_graphite'},{item:'apotheosis:rare_material'}],
          result:{item:result,nbt:{SGear_Grade:'A'}}});
    }
  }
});
test('JEI notes identify consumed goods and repair scope, switching off notes leaves all recipes',()=>{
  const get=id=>full.jeiInfo.get('silentgear:'+id).lines.join('');
  assert.match(get('material_grader'),/高定向热解石墨粉.*发光水晶碎片.* A 级/);
  assert.match(get('sturdy_repair_kit'),/\/mozu service/);
  const disabled=off('jei_information');
  assert.equal(disabled.jeiInfo.size,0);
  assert.deepEqual(disabled.recipes,full.recipes);
  assert.deepEqual(off('gear_specialties').recipes,full.recipes);
});
test('isolated in-game checks cover the eight grade, ingredient and material identity triples',()=>{
  const cases=require('./material-probe.cjs').plan().filter(r=>r[8]&&r[0]==='recipe');
  assert.equal(cases.length,8);
  for(const [id,[input,item,mat]] of Object.entries(routes))for(const mode of ['mixing','blueprint']){
    const row=cases.find(r=>r[1]==='expedition:finish_'+id+'_'+mode);
    assert.equal(row[2],item);
    assert.deepEqual(row[8],[mode==='mixing'?'C':'A',input,'expedition:'+mat]);
  }
});
