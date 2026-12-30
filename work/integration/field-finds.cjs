'use strict';
const assert=require('node:assert/strict');
const {vial}=require('./assets/vial.cjs');
const ledger='kubejs/data/expedition/expedition_exchange/finds.json';
const modes=['mine','dive','ruin','path'];

// Both industrial routes spend exactly one of the same unambiguous raw items.
// Keep the server's recipe IDs stable when the rows are reordered inside a group.
function expand(mod){
  assert.deepEqual(mod.finds.map(f=>f.mode),modes);
  for(const key of ['items','recipes','resources'])assert(!Object.hasOwn(mod,key));
  const seen=new Set(),rows=[];
  mod.items=[];
  mod.recipes={};
  mod.resources={[ledger]:{schema:1,finds:rows}};
  for(const {mode,name,sources} of mod.finds){
    const stem='powder_'+mode,id='expedition_'+stem,item='kubejs:'+id;
    assert(name.trim() && mod.jeiInfo[item]?.length && mod.tooltips[item]?.length);
    mod.items.push({id,name,texture:'minecraft:block/white_wool',model:'expedition:item/'+stem});
    mod.resources['kubejs/assets/expedition/models/item/'+stem+'.json']=vial(mode);
    assert.equal(sources.length,3);
    for(const {input,count} of sources){
      assert(/^(minecraft|born_in_chaos_v1):[a-z0-9_]+$/.test(input) && !seen.has(input),input);
      assert(Number.isInteger(count) && count>=1 && count<=3);
      assert(mod.tooltips[input]?.[0].includes(name+' ×'+count+'  /mozu finds '+mode),input);
      seen.add(input);
      const key=stem+'_'+input.split(':')[1];
      assert(!mod.recipes[key+'_mill']);
      mod.recipes[key+'_mill']={type:'create:milling',ingredients:[{item:input}],processingTime:180,results:[{item,count}]};
      mod.recipes[key+'_crush']={type:'immersiveengineering:crusher',input:{item:input},energy:1600,result:{item,count},secondaries:[]};
      rows.push({mode,item,input,count});
    }
  }
}
function startup(i){
  if(i.module!=='field_finds')return '';
  assert(i.model && !i.food);
  return '.parentModel('+JSON.stringify(i.model)+').maxStackSize(16)';
}
module.exports={ledger,expand,startup,modes};
