'use strict';
// Dry-run accounting only. No recipe is rolled and no simulated capability
// call can prove a remaining amount. See basin-check.cjs for the field trial.
const assert=require('node:assert/strict');
const {divide}=require('./ground.cjs');
const {unit36}=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const itemId=/^[a-z0-9_.-]+:[a-z0-9_./-]+$/;
// This example has no sample numbers. Use a single synthetic sample
// with the unique input slots as stable origin keys.
function allocate(rows,units,start,n){
  const origin=row=>'1/'+row.slot;
  const values=divide(new Map(rows.map(row=>[origin(row),row.value])),units,start,n);
  return rows.map(row=>({...row,value:values.get(origin(row))}));
}
function audit({committed,inputs,outputs}){
  assert.equal(committed,true,'模拟或中断不能入账');
  assert(Array.isArray(inputs)&&inputs.length>=1&&inputs.length<=16);
  assert(Array.isArray(outputs)&&outputs.length>=1&&outputs.length<=16);
  const count=n=>Number.isSafeInteger(n)&&n>=0&&n<=64;
  const keys=new Set();
  function check(row){
    assert(typeof row.item==='string'&&row.item!=='minecraft:air'&&itemId.test(row.item));
    assert(count(row.before)&&count(row.after)&&count(row.slot)&&row.slot<64);
    assert(!Object.hasOwn(row,'fluid')&&!Object.hasOwn(row,'nbt'),'液体和特殊物品须单独验证');
  }
  const owners=inputs.map(row=>{
    check(row);
    assert(!keys.has(row.slot)&&typeof row.origin==='string'&&row.origin.length>0&&row.origin.length<=128);
    keys.add(row.slot);
    const n=row.before-row.after;
    assert(n>0&&n===row.consumed,'模拟、余料或取料与实际消耗不符');
    // Price only directly sourced, unmodified inputs. A carried or exempt
    // share must be supplied explicitly; never reprice an intermediate.
    const value=row.direct===true?unit36[row.item]*n:row.basis36;
    assert(Number.isSafeInteger(value)&&value>=0&&value<=Number.MAX_SAFE_INTEGER/65536&&(row.direct!==true||value>0)
      &&typeof row.exempt==='boolean'&&typeof row.direct==='boolean'&&row.direct!==Object.hasOwn(row,'basis36'),
      '缺少原料估值、来源属性或已有分摊');
    return {origin:row.origin,slot:row.slot,item:row.item,n,exempt:row.exempt,value};
  });
  keys.clear();
  let units=0;
  for(const row of outputs){
    check(row);
    assert(!keys.has(row.slot)&&row.before===0&&row.after>0&&row.after===row.produced,'产物混装或未完整接收');
    keys.add(row.slot);units+=row.after;
  }
  let offset=0;
  const products=outputs.map(row=>{
    const shares=allocate(owners,units,offset,row.after);
    offset+=row.after;
    return {slot:row.slot,item:row.item,units:row.after,shares};
  });
  return {owners,products,total36:owners.reduce((n,r)=>n+r.value,0)};
}
// A later transfer uses its own interval. An exempt origin never becomes
// a paid ingredient because a second source was mixed into the same output.
function portions(product,start,taken){
  return allocate(product.shares,product.units,start,taken);
}
function brass(){
  const {openJar}=require('../../loot-valuation/sources.cjs');
  const create=openJar('create-1.');
  const recipe=JSON.parse(create.read('data/create/recipes/mixing/brass_ingot.json'));
  assert.deepEqual(recipe,{type:'create:mixing',heatRequirement:'heated',
    ingredients:[{tag:'forge:ingots/copper'},{tag:'forge:ingots/zinc'}],results:[{count:2,item:'create:brass_ingot'}]});
  const inputs=['minecraft:copper_ingot','create:zinc_ingot'].map((item,slot)=>
    ({slot,item,origin:'fixture-'+slot,before:1,after:0,consumed:1,direct:true,exempt:false}));
  const outputs=recipe.results.map((r,slot)=>({slot,item:r.item,before:0,after:r.count,produced:r.count}));
  const lot=audit({committed:true,inputs,outputs});
  return {mode:'offline-example',source36:lot.total36,nominal36:unit36[outputs[0].item]*outputs[0].produced,
    ingots:[0,1].map(i=>portions(lot.products[0],i,1).map(r=>r.value))};
}
if(require.main===module)console.log(JSON.stringify(brass()));
module.exports={audit,portions,brass};
