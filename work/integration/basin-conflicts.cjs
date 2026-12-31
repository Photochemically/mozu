'use strict';
const assert=require('node:assert/strict');
const cr='create:';
// A competing recipe can consume a proper subset before the last charge arrives.
// Limit this check to the locked grids and processing recipes, not dynamic third-party matchers.
function checkBatches(jars,forge,current,selected){
  const rules=[],sources=new Map();
  for(const jar of [...Object.values(jars),forge])for(const file of jar.names)
    if(/^data\/[^/]+\/recipes\/.*\.json$/.test(file))sources.set(file,jar);
  const mix='create:mixing',press='create:compacting';
  for(const [file,jar] of sources){
    const r=JSON.parse(jar.read(file));
    if(r.type==='minecraft:crafting_shaped'){
      const shape=r.pattern.join('');
      if([4,9].includes(shape.length)&&new Set(shape).size===1)
        rules.push([file,press,Array(shape.length).fill(r.key[shape[0]])]);
    }
    if(r.type==='minecraft:crafting_shapeless'&&r.ingredients.length>=2)rules.push([file,mix,r.ingredients]);
    if([mix,press].includes(r.type))rules.push([file,r.type,r.ingredients]);
  }
  for(const [key,r] of Object.entries(current.recipes))if([mix,press].includes(r.type))rules.push([key,r.type,r.ingredients]);
  const content=new Map();
  function members(key){
    if(content.has(key))return content.get(key);
    const result=new Set();
    content.set(key,result);
    const name='data/'+key.replace(':','/tags/items/')+'.json';
    for(const src of [...Object.values(jars),forge]){
      if(!src.names.includes(name))continue;
      for(let v of JSON.parse(src.read(name)).values){
        if(typeof v!=='string')v=v.id;
        if(v.startsWith('#'))for(const x of members(v.slice(1)))result.add(x);
        else result.add(v);
      }
    }
    return result;
  }
  function fits(need,payment){
    if(Array.isArray(need))return need.some(v=>fits(v,payment));
    if(payment.amount)return payment.amount>=need.amount && payment.fluidTag===need.fluidTag && payment.fluid===need.fluid;
    const applicable=payment.item?[payment.item]:members(payment.tag);
    for(const k of applicable)if(k===need.item || (need.tag && members(need.tag).has(k)))return true;
    return false;
  }
  function intercept(bill,charge){
    const matches=bill.map(req=>charge.flatMap((i,j)=>fits(req,i)?[j]:[]));
    if(matches.some(set=>!set.length))return false;
    const used=new Map();
    function take(i,seen){
      for(const j of matches[i]){
        if(seen.has(j))continue;
        seen.add(j);
        if(!used.has(j)||take(used.get(j),seen)){used.set(j,i);return true;}
      }
      return false;
    }
    return matches.every((_,i)=>take(i,new Set()));
  }
  // Tablecloth is an example of why sail and nozzle use a different machine.
  assert(intercept([{tag:'minecraft:wool'},{item:cr+'andesite_alloy'}],current.recipes.stead_sail.ingredients));
  for(const [key,row] of selected)if([mix,press].includes(row.type)){
    for(const [other,type,inputs] of rules){
      if(key===other||type!==row.type||inputs.length>row.ingredients.length)continue;
      assert(!intercept(inputs,row.ingredients),key+' vs '+other);
    }
  }
}
module.exports={checkBatches};
