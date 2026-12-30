'use strict';

const assert=require('node:assert/strict');
const {parcel}=require('./assets/parcel.cjs');
const ledger='kubejs/data/expedition/expedition_exchange/rations.json';
const wrap='immersiveengineering:hemp_fiber';
const rules={mine:['night_vision',90],dive:['water_breathing',60],ruin:['fire_resistance',40],path:['slow_falling',30]};

// Materialize the food, both native recipes and the server manifest from the same rows.
// No custom serializer, grant, inventory callback or per-player state is required.
function expand(mod){
  assert.deepEqual(mod.rations.map(r=>r.mode),Object.keys(rules));
  for(const k of ['items','recipes','resources'])assert(!Object.hasOwn(mod,k),k);
  mod.items=[];
  mod.recipes={};
  const rows=[];
  mod.resources={[ledger]:{schema:1,rations:rows}};
  const seen=new Set();
  for(const {mode,name,food,hand,basin,effect,seconds} of mod.rations){
    const stem='ration_'+mode,id='expedition_'+stem,item='kubejs:'+id;
    assert.equal(effect,'minecraft:'+rules[mode][0]);
    assert.equal(seconds,rules[mode][1]);
    assert.equal(typeof name,'string');
    assert(name.trim() && mod.jeiInfo[item]?.length && mod.tooltips[item]?.length);
    for(const [key,value] of Object.entries({create:food,minecraft:hand,born_in_chaos_v1:basin})){
      assert(value.startsWith(key+':') && /^[a-z0-9_]+:[a-z0-9_]+$/.test(value) && !seen.has(value),value);
      seen.add(value);
    }
    const model='expedition:item/'+stem;
    mod.items.push({id,name,texture:'minecraft:block/white_wool',model,food:{effect,seconds}});
    mod.resources['kubejs/assets/expedition/models/item/'+stem+'.json']=parcel(mode);
    // Keep the manual shape out of Create's auto-converted shapeless mixes.
    mod.recipes[stem]={type:'minecraft:crafting_shaped',category:'misc',pattern:['FC','H '],
      key:{F:{item:food},C:{item:hand},H:{item:wrap}},result:{item,count:1}};
    mod.recipes[stem+'_mix']={type:'create:mixing',heatRequirement:'heated',
      ingredients:[food,food,basin,wrap].map(item=>({item})),results:[{item,count:2}]};
    rows.push({mode,item,food,hand,basin,effect,seconds});
  }
}
function startup(item){
  if(!item.food)return '';
  assert.equal(item.module,'field_rations');
  const {effect,seconds}=item.food;
  return '.parentModel('+JSON.stringify(item.model)+').maxStackSize(16)'+
    '.food(f => f.hunger(4).saturation(0.4).alwaysEdible().effect('+JSON.stringify(effect)+', '+seconds*20+', 0, 1))';
}
module.exports={expand,startup,ledger,wrap};
