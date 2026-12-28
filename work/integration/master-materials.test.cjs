'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs'),config=require('./config.json');
const {rules,stock,changes,pathFor,materialFile}=require('./master-materials.cjs');
const {expected}=require('./asset-history.cjs');
const src=require('./economy.cjs').sources(),built=assemble();
const read=p=>JSON.parse(built.files.get(p).content);
const paths=Object.keys(changes).map(id=>'kubejs/'+pathFor(id));
test('two independent switches, four same-ID replacements, one stock file, no changes to older recipes',()=>{
  const previous=require('../../outputs/联动试用版-v0.22.0/文件清单.json').files;
  for(const master_materials of [false,true])for(const advanced_crafting of [false,true]){
    const now=assemble({...config,modules:{...config.modules,limbo_trial:false,relic_forging:false,master_materials,advanced_crafting}});
    const wanted=previous.map(r=>r.path).concat(master_materials?[materialFile]:[],advanced_crafting?paths:[]);
    assert.deepEqual([...now.files.keys()].sort(),wanted.sort());
    for(const row of previous)if(row.path.includes('/data/')||row.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(now.files.get(row.path).content).digest('hex'),expected(row),row.path);
  }
  assert.equal(previous.filter(r=>expected(r)!==r.sha256).length,4);
});
test('locked archives and pack contain no alternate explicit output for the four upgrades',()=>{
  assert.equal(src.archives,require('../mod-audit/manifest.json').length+2);
  rules(built,src);
});
test('reject a cheap shortcut, a duplicate result and loss of mod enablement condition',()=>{
  const original=read(paths[0]);
  for(const [path,change] of [[paths[0],{key:{...original.key,M:{item:'minecraft:iron_ingot'}}}],
    [paths[0],{conditions:[]}],['kubejs/data/example/recipes/loophole.json',{}]]){
    const files=new Map(built.files);
    files.set(path,{content:JSON.stringify({...original,...change})});
    assert.throws(()=>rules({files},src),{name:'AssertionError'});
  }
});
test('master goods are real gradeable materials, limited to one basket per exact grade',()=>{
  const rows=stock(built);
  const materials=new Set(Object.values(built.materials).map(v=>v.crafting_items.main?.item));
  const blaze=src.read('data/silentgear/silentgear_materials/blaze_gold.json');
  for(const item of src.tags[blaze.crafting_items.main.tag])materials.add(item);
  assert.equal(rows.length,5);
  assert.equal(new Set(rows.map(r=>r.material)).size,5);
  let max=0;
  for(const r of rows){
    assert(materials.has(r.material),r.material);
    assert(r.C>0 && r.A>r.C && r.S>r.A && r.S<=13);
    max+=r.C+r.A+r.S;
  }
  assert.equal(max,97);
});
test('three sources of tyrian keep both rare ingredients and the same batch yield',()=>{
  const original=src.read('data/silentgear/recipes/compounding/metal/tyrian_steel_ingot.json');
  const {tyrian_superheated:heated,tyrian_arc:arc}=built.recipes;
  const ids=list=>list.map(e=>e.item||e.tag).sort();
  for(const inputs of [original.ingredients,heated.ingredients,[arc.input,...arc.additives]])
    assert.deepEqual(ids(inputs),['forge:ingots/azure_electrum','forge:ingots/crimson_steel',
      'minecraft:netherite_scrap','silentgear:crushed_shulker_shell']);
  assert.equal(heated.heatRequirement,'superheated');
  assert(arc.energy>=153600 && arc.time>=200);
  for(const output of [[original.result],heated.results,arc.results])
    assert.deepEqual(output,[{item:'silentgear:tyrian_steel_ingot',count:4}]);
});
test('ordinary crushing and furnace returns cannot multiply a graded trade unit',()=>{
  for(const metal of ['azure_electrum','crimson_steel','tyrian_steel']){
    const mill=built.recipes['mill_'+metal],id='silentgear:'+metal;
    assert.deepEqual(mill.ingredients,[{item:id+'_ingot'},{item:id+'_ingot'},{item:'minecraft:flint'}]);
    assert.deepEqual(mill.results,[{item:id+'_dust',count:2}]);
    for(const mode of ['blasting','smelting']){
      const native=src.read('data/silentgear/recipes/'+metal+'_dust_'+mode+'.json');
      assert.deepEqual(native.ingredient,{tag:'forge:dusts/'+metal});
      assert.equal(native.result,id+'_ingot');
      assert.equal(native.count??1,1);
    }
  }
});

test('cost of each upgrade counts whole batches, including spare ingots and failed assembly attempts',()=>{
  const {acquisition}=require('./master-materials.cjs');
  const costs=acquisition(built,src);
  assert.deepEqual(costs.steel.map(c=>c.inputs['immersiveengineering:plate_steel']),[8,6,4]);
  assert(costs.steel.every(c=>c.inputs['minecraft:copper_ingot']===2 && c.spare===0));
  assert.deepEqual(costs.azure.manual,costs.azure.heated);
  assert.deepEqual(costs.azure.manual.inputs,{'silentgear:azure_silver_ingot':8,'minecraft:gold_ingot':4,'minecraft:ender_pearl':2});
  assert.deepEqual(costs.crimson.manual,costs.crimson.heated);
  assert.deepEqual(costs.crimson.manual.inputs,{'silentgear:crimson_iron_ingot':8,'minecraft:blaze_rod':4,'minecraft:magma_cream':2});
  assert.deepEqual(costs.crimson.compound,{runs:1,spare:1,inputs:{
    'silentgear:crimson_iron_block':1,'minecraft:blaze_rod':2,'minecraft:magma_cream':1}});
  assert.deepEqual(Object.values(costs.blaze).map(c=>c.inputs['minecraft:blaze_powder']),[8,6,4]);
  assert(Object.values(costs.blaze).every(c=>c.inputs['minecraft:gold_ingot']===2));
  assert.deepEqual(costs.mechanism,{steps:16,successes:120,weight:150,meanAttempts:1.25});
  const broad={...src,tags:{...src.tags,'forge:plates/steel':['minecraft:dirt','immersiveengineering:plate_steel']}};
  assert.throws(()=>acquisition(built,broad),/ambiguous material/);
});
