'use strict';

// Read the two native costs independently of the application's recipes.
// In particular a pair of enclosed lamps must pay for BOTH glass blocks.
const assert=require('node:assert/strict');
const ie='immersiveengineering:', el='enigmaticlegacy:', mc='minecraft:';
const lights=['lantern','electric_lantern','floodlight'];
const cores={lamp:'glowstone',redstonelamp:'redstone_lamp',shroomlamp:'shroomlight'};
function key(cell){
  assert.equal(Object.keys(cell).length,1);
  assert(cell.item || cell.tag);
  return cell.item??'#'+cell.tag;
}
function shaped(r){
  const width=r.pattern[0].length;
  assert(r.pattern.every(row=>row.length===width));
  const inputs=[...r.pattern.join('')].filter(x=>x!==' ');
  assert.deepEqual(new Set(inputs),new Set(Object.keys(r.key)));
  return inputs.map(c=>key(r.key[c]));
}
function audit(built,read){
  const enabled=id=>built.modules.some(m=>m.id===id);
  const items=new Set(),bills=new Map();
  const outputs=[];
  function check(id,module,inputs,conditions,result,core=null){
    const recipe=built.recipes[id];
    assert(recipe,id);
    const file=built.files.get('kubejs/data/expedition/recipes/'+id+'.json');
    assert.deepEqual(file.modules,[module]);
    assert.deepEqual(JSON.parse(file.content),recipe);
    const required=['create',module==='industrial_lighting'?'immersiveengineering':'enigmaticlegacy'];
    conditions=[...required.map(modid=>({type:'forge:mod_loaded',modid})),...conditions];
    let cost;
    if(core){
      assert.deepEqual(recipe,{type:'create:mechanical_crafting',conditions,acceptMirrored:false,
        pattern:['ICI','GLG','IGI','P P'],key:{I:{tag:'forge:plates/iron'},C:{item:mc+'chain'},
          G:{item:mc+'gold_nugget'},L:{item:mc+core},P:{item:mc+'glass'}},result});
      cost=shaped(recipe);
    }else{
      assert.deepEqual(recipe,{type:'create:compacting',conditions,ingredients:recipe.ingredients,results:[result]});
      cost=recipe.ingredients.map(key);
      assert(cost.length<=9);
    }
    assert.deepEqual(cost.sort(),inputs.slice().sort(),id);
    assert.equal(new Set(cost.filter(i=>i.startsWith(el))).size,0);
    assert(!outputs.includes(result.item));
    outputs.push(result.item);
    const fingerprint=JSON.stringify([recipe.type,cost]);
    assert(!bills.has(fingerprint),'Duplicate lighting inputs');
    bills.set(fingerprint,id);
    if(enabled('jei_information'))assert.equal(built.jeiInfo.get(result.item)?.module,module);
  }
  for(const [module,expected] of [['industrial_lighting',3],['hanging_lights',6]]){
    const branch=built.modules.find(m=>m.id===module);
    if(!branch)continue;
    assert.equal(Object.keys(branch.recipes).length,expected);
    assert.deepEqual(branch.requires,['create',module==='industrial_lighting'?'immersiveengineering':'enigmaticlegacy']);
    assert.deepEqual(branch.dependsOn,[]);
    assert(!branch.items && !branch.resources);
  }
  if(enabled('industrial_lighting'))for(const lamp of lights){
    const native=read('immersiveengineering','crafting/'+lamp);
    assert.equal(native.type,'minecraft:crafting_shaped');
    assert.equal(native.result.item,ie+lamp);
    assert.equal(native.result.count??1,1);
    const cost=shaped(native);
    if(lamp!=='lantern')assert(cost.includes(ie+'light_bulb'));
    if(lamp==='floodlight')assert(cost.includes(ie+'component_iron'));
    check('press_ie_'+lamp,'industrial_lighting',cost,
      [],{item:ie+lamp,count:1});
    for(const item of cost)if(item.startsWith(mc))items.add(item);
  }
  if(enabled('hanging_lights')){
    const press=read('create','pressing/iron_ingot');
    assert.deepEqual(press.ingredients,[{tag:'forge:ingots/iron'}]);
    assert.deepEqual(press.results,[{item:'create:iron_sheet'}]);
    for(const [type,core] of Object.entries(cores)){
      const base=read('enigmaticlegacy','lamps/big_'+type);
      const cover=read('enigmaticlegacy','lamps/massive_'+type);
      const big=el+'big_'+type,closed=el+'massive_'+type;
      assert.equal(base.type,'minecraft:crafting_shaped');
      assert.deepEqual(base.result,{item:big,count:2});
      assert.equal(cover.type,'minecraft:crafting_shapeless');
      assert.deepEqual(cover.result,{item:closed});
      assert.deepEqual(cover.ingredients.map(key).sort(),[big,mc+'glass']);
      for(const r of [base,cover])assert.deepEqual(r.conditions,[{type:el+'is_enabled',item:r.result.item}]);
      const cost=shaped(base).map(item=>item===mc+'iron_ingot'?'#forge:plates/iron':item);
      assert.equal(cost.filter(item=>item==='#forge:plates/iron').length,4);
      for(const item of cost)if(item.startsWith(mc))items.add(item);
      items.add(mc+'glass');
      check('press_big_'+type,'hanging_lights',cost,base.conditions,base.result);
      check('assemble_massive_'+type,'hanging_lights',[...cost,mc+'glass',mc+'glass'],
        [...base.conditions,...cover.conditions],{item:closed,count:2},core);
    }
  }
  return {items,outputs,bills};
}
module.exports={audit};
