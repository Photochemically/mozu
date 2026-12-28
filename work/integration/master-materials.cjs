'use strict';
const assert=require('node:assert/strict');
const changes={
  super_magnet_ring:{6:['minecraft:lapis_lazuli','silentgear:azure_electrum_ingot'],8:['minecraft:lapis_lazuli','silentgear:azure_electrum_ingot']},
  mining_charm:{0:['minecraft:iron_nugget','immersiveengineering:component_steel'],2:['minecraft:iron_nugget','immersiveengineering:component_steel']},
  ender_ring:{0:[null,'silentgear:blaze_gold_ingot'],2:[null,'silentgear:blaze_gold_ingot']},
  extradimensional_eye:{3:['minecraft:gold_ingot','silentgear:crimson_steel_ingot'],5:['minecraft:gold_ingot','silentgear:crimson_steel_ingot'],7:['minecraft:blaze_powder','create:precision_mechanism']}
};
const pathFor=id=>'data/enigmaticlegacy/recipes/'+id+'.json';
const demands=[["engineer","silentgear:crimson_steel_dust",1,3,6,9],["machinist","silentgear:tyrian_steel_dust",1,5,9,13],["electrician","silentgear:azure_electrum_dust",1,4,7,10],["outfitter","create:sturdy_sheet",2,2,5,8],["gunsmith","silentgear:blaze_gold_ingot",2,3,5,8]];
const materialFile='kubejs/data/expedition/expedition_exchange/materials.json';
function grid(recipe){
  assert.deepEqual(Object.keys(recipe).sort(),['conditions','key','pattern','result','type']);
  assert.deepEqual(recipe.pattern.map(s=>s.length),[3,3,3]);
  const cells=Array.from(recipe.pattern.join(''));
  assert.deepEqual([...new Set(cells.filter(c=>c!==' '))].sort(),Object.keys(recipe.key).sort());
  return cells.map(c=>{
    if(c===' ')return null;
    const slot=recipe.key[c];
    assert.deepEqual(Object.keys(slot),['item']);
    assert.match(slot.item,/^[a-z0-9_]+:[a-z0-9_]+$/);
    return slot.item;
  });
}
function rules(built,src) {
  const names=Object.keys(changes);
  const expected=new Map(names.map(id=>['enigmaticlegacy:'+id,[]]));
  // Look for additional static producers, including conditional recipe children and nested result stacks.
  function visit(value,key,output=false){
    if(typeof value==='string' && output && expected.has(value))expected.get(value).push(key);
    else if(value && typeof value==='object')for(const [k,v] of Object.entries(value))
      visit(v,key,output||['result','results','output','outputs','secondaries'].includes(k));
  }
  const candidates=/enigmaticlegacy:(?:super_magnet_ring|mining_charm|ender_ring|extradimensional_eye)\b/;
  for(const [k,v] of src.data)if(k.includes('/recipes/') && candidates.test(v))visit(JSON.parse(v),k);
  for(const [k,v] of built.files)if(k.includes('/recipes/') && !names.some(id=>k==='kubejs/'+pathFor(id))
      && candidates.test(v.content.toString()))visit(JSON.parse(v.content),k);
  for(const id of names){
    const item='enigmaticlegacy:'+id,path=pathFor(id);
    assert.deepEqual(expected.get(item),[path],item+' has other static results');
    const old=src.read(path),current=JSON.parse(built.files.get('kubejs/'+path).content);
    for(const r of [old,current]){
      assert.equal(r.type,'minecraft:crafting_shaped');
      assert.deepEqual(r.conditions,[{type:'enigmaticlegacy:is_enabled',item}]);
      assert.deepEqual(r.result,{item});
    }
    const want=grid(old);
    for(const [slot,[from,to]] of Object.entries(changes[id])){
      assert.equal(want[slot],from);
      want[slot]=to;
    }
    assert.deepEqual(grid(current),want,id);
  }
}
function stock(built) {
  const table=JSON.parse(built.files.get(materialFile).content);
  assert.deepEqual(table,{schema:1,materials:demands.map(([job,material,quantity,C,A,S])=>({job,material,quantity,C,A,S}))});
  return table.materials;
}

// Whole batches for a single upgrade. These are alternative bills, not global minima.
// A surplus is kept, never sold or used to pay another route.
function acquisition(built,src) {
  const {batch,assemblyBill}=require('./economy.cjs');
  const read=k=>src.read('data/'+k.replace(':','/recipes/')+'.json');
  const needed=new Map();
  for(const id of Object.keys(changes)){
    const recipe=JSON.parse(built.files.get('kubejs/'+pathFor(id)).content);
    const entries=grid(recipe);
    for(const [cell,[,key]] of Object.entries(changes[id])){
      assert.equal(entries[cell],key);
      needed.set(key,(needed.get(key)??0)+1);
    }
  }
  const bill=(id,recipe)=>{
    const n=needed.get(id);
    assert(n>0);
    const {components,result}=batch(recipe);
    const size=result.count??1;
    assert.deepEqual(result,size===1 && result.count==null?{item:id}:{item:id,count:size});
    assert(Number.isSafeInteger(size)&&size>0);
    const runs=Math.ceil(n/size);
    const inputs={};
    for(let item of components){
      if(item.startsWith('#')){
        const tag=src.tags[item.slice(1)];
        assert.equal(tag?.length,1,'unresolved or ambiguous material '+item);
        item=tag[0];
      }
      inputs[item]=(inputs[item]??0)+runs;
    }
    return {runs,spare:runs*size-n,inputs};
  };
  const sg='silentgear:',ie='immersiveengineering:',c='create:';
  const metal=(name,industrial)=>{
    const id=sg+name+'_ingot';
    const result={manual:bill(id,read(id)),heated:bill(id,built.recipes[industrial])};
    if(name!=='azure_electrum')result.compound=bill(id,read(sg+'compounding/metal/'+name+'_ingot'));
    return result;
  };
  const part=ie+'component_steel';
  const sequence=read(c+'sequenced_assembly/precision_mechanism');
  const target=c+'precision_mechanism';
  assert.equal(needed.get(target),1);
  const steps=assemblyBill(sequence);
  const exact=sequence.results.filter(it=>it.item===target);
  assert.equal(exact.length,1);
  assert.equal(exact[0].count??1,1);
  const weight=sequence.results.reduce((sum,it)=>sum+(it.chance??1),0);
  const successes=exact[0].chance??1;
  assert(sequence.results.every(it=>(it.chance??1)>0));
  return {
    azure:metal('azure_electrum','azure_electrum_mixing'),
    blaze:metal('blaze_gold','blaze_gold_heated'),
    crimson:metal('crimson_steel','crimson_steel_mixing'),
    steel:[read(ie+'crafting/component_steel'),built.recipes.mechanical_steel,read(ie+'blueprint/component_steel')].map(r=>bill(part,r)),
    mechanism:{steps:steps.length,successes,weight,meanAttempts:weight/successes}
  };
}
if(require.main===module){
  const src=require('./economy.cjs').sources(),built=require('./build.cjs').assemble();
  rules(built,src);
  console.log(JSON.stringify({archives:src.archives,upgrades:acquisition(built,src),orders:stock(built)},null,2));
}
module.exports={acquisition,stock,rules,changes,materialFile,pathFor,grid};
