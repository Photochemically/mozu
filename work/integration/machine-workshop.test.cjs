'use strict';
const assert=require('node:assert/strict');
const {test}=require('node:test');
const {release}=require('./asset-history.cjs');
const s=require('./economy.cjs').sources();
const entries=require('./exchange/src/main/resources/machine-costs.json');
const IE='immersiveengineering:', C='create:', V='minecraft:';
const built=release(39), recipes=built.recipes, rows=new Map(entries.map(x=>[x.id,x]));
const raw=id=>s.read('data/'+id.replace(':','/recipes/')+'.json');
const local=built.modules.find(x=>x.id==='machine_workshop').recipes;
test('machine switch only adds its own recipes and instructions',()=>{
  const previous=release(38);
  assert.deepEqual(release(39,{machine_workshop:false}).files,previous.files);
  for(const [key,value]of previous.files)if(!key.endsWith('.js'))assert.deepEqual(built.files.get(key).content,value.content,key);
  assert.equal(Object.keys(local).length,44);
  for(const key of Object.keys(local))assert.deepEqual(recipes[key],local[key]);
});
test('cost manifest accounts for every occupied cell, batch count and exact input on locked jars',()=>{
  assert.equal(entries.length,59);
  assert.equal(rows.size,59);
  assert.equal(new Set(entries.map(e=>e.id.replace(IE,'').replace(C,'create_'))).size,59);
  assert.ok(!rows.has(C+'creative_motor'));
  for(const e of entries){
    const r=raw(e.recipe);
    assert.equal(r.type,V+(e.width?'crafting_shaped':'crafting_shapeless'),e.id);
    assert.deepEqual({count:1,...r.result},{item:e.id,count:e.output});
    assert.equal(r.pattern?.length||0,e.height);
    for(const line of r.pattern||[])assert.equal(line.length,e.width);
    const counts={};
    for(const i of r.ingredients||[...r.pattern.join('')].filter(k=>k!==' ').map(k=>r.key[k])){
      if(i.type)assert.deepEqual(i,{type:IE+'fluid',amount:1000,tag:'forge:redstone_acid'});
      else assert.equal(Object.keys(i).length,1);
      const key=i.type?'@acid':i.item||'#'+i.tag;
      counts[key]=(counts[key]||0)+1;
    }
    assert.deepEqual(counts,e.inputs,e.id);
  }
  assert.deepEqual(entries.filter(e=>e.inputs['@acid']).map(e=>e.id),['lv','mv','hv'].map(k=>IE+'capacitor_'+k));
});
test('alternate feeds use two plates or eighteen grains plus copper, or replace leather with hemp',()=>{
  for(const m of ['iron','steel']){
    const id=IE+'component_'+m;
    assert.deepEqual(rows.get(id).inputs,{['#forge:plates/'+m]:4,'#forge:ingots/copper':1});
    const crafter=recipes['mechanical_'+m];
    assert.deepEqual(crafter.pattern,[' P ','PCP']);
    assert.deepEqual(crafter.key,{P:{tag:'forge:plates/'+m},C:{tag:'forge:ingots/copper'}});
    assert.deepEqual(crafter.result,{item:id});
    for(const grain of [true,false]){
      const r=grain?recipes['bill_component_'+m]:raw(IE+'blueprint/component_'+m);
      assert.equal(r.category,'components');
      assert.deepEqual({count:1,...r.result},{item:id,count:1});
      assert.deepEqual(r.inputs,[{base_ingredient:grain?{item:m==='iron'?V+'iron_nugget':IE+'nugget_steel'}:{tag:'forge:plates/'+m},
        count:grain?18:2},{tag:'forge:ingots/copper'}]);
    }
  }
  const belt=recipes.mechanical_conveyor;
  assert.deepEqual(belt.pattern,['FFF','IRI']);
  assert.deepEqual(belt.key,{F:{item:IE+'hemp_fabric'},I:{tag:'forge:ingots/iron'},R:{tag:'forge:dusts/redstone'}});
  assert.deepEqual(belt.result,{item:IE+'conveyor_basic',count:8});
});
test('a hammer returns at most the same plain subcomponent once, allowing for the full output batch',()=>{
  const parts=entries.filter(e=>e.part);
  assert.equal(parts.length,25);
  for(const e of parts){
    const recipe=recipes['strip_machine_'+e.id.split(':')[1]];
    assert.equal(recipe.type,V+'crafting_shapeless');
    assert.deepEqual(recipe.ingredients,[{type:'forge:nbt',item:e.id},{item:IE+'hammer'}]);
    assert.deepEqual(recipe.result,{item:e.part,count:e.returned});
    assert.ok(e.returned>0 && e.returned*e.output<=e.inputs[e.part],e.id);
  }
  for(const r of Object.values(local)){
    const i=r.ingredients[0];
    assert.ok(rows.has(i.item));
    assert.deepEqual(i,{type:'forge:nbt',item:i.item});
    assert.doesNotMatch(i.item,/capacitor|charging_station|creative/);
  }
});

// Lower bounds in ingots, ignoring incidental metal (electronic components, torches etc.).
// Do not price four modules as four full recipes or a HV spool as full steel AND aluminum.
function minimum(id,metal){
  if(id==='#forge:storage_blocks/'+metal)return 9;
  if(['ingots','plates','sheetmetals'].some(t=>id==='#forge:'+t+'/'+metal))return 1;
  if(id===IE+'component_iron')return metal==='iron'?2:metal==='copper'?1:0;
  if(id===IE+'coil_lv'||id===IE+'coil_mv'||id===IE+'coil_hv'){
    if(metal==='iron')return 1;
    if(id.endsWith('hv'))return ['steel','aluminum'].includes(metal)?2:0;
    return metal===(id.endsWith('lv')?'copper':'electrum')?4:0;
  }
  const e=rows.get(id);
  return !e?0:Object.entries(e.inputs).reduce((a,[item,n])=>a+minimum(item,metal)*n,0)/e.output;
}
test('each crushing operation loses metal even when looped through the cheapest blueprint',()=>{
  const jobs=Object.values(local).filter(r=>r.type===C+'crushing');
  assert.equal(jobs.length,19);
  const all=Object.values(recipes).filter(r=>r.type===C+'crushing' && rows.has(r.ingredients[0].item));
  assert.deepEqual(all.filter(r=>!jobs.includes(r)).map(r=>r.ingredients[0].item).sort(),
    [C+'brass_funnel',IE+'component_iron',IE+'component_steel']);
  assert.equal(new Set(all.map(r=>r.ingredients[0].item)).size,all.length);
  assert.deepEqual(recipes.recycle_brass_funnel.results,[{item:C+'brass_nugget',count:2}]);
  const inputs=new Set();
  for(const r of jobs){
    const id=r.ingredients[0].item;
    assert.equal(r.ingredients.length,1);
    assert.ok(!inputs.has(id));inputs.add(id);
    assert.ok(r.processingTime>=100 && r.results.length);
    const metals=new Map();
    for(const drop of r.results){
      assert.ok(!drop.chance && Number.isSafeInteger(drop.count) && drop.count>0);
      const metal=[V+'iron_nugget',V+'gold_nugget',C+'brass_nugget'].includes(drop.item)?
        drop.item.split(':')[1].split('_')[0]:drop.item.split(IE+'nugget_')[1];
      assert.ok(metal);
      metals.set(metal,(metals.get(metal)||0)+drop.count);
    }
    for(const [metal,n]of metals)assert.ok(n<9*minimum(id,metal),id+' '+metal+' '+n);
  }
});
