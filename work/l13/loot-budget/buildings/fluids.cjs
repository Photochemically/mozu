'use strict';
// Offline sensitivity analysis only. Recipe books cannot identify who
// supplied the contents of a shared tank. Never write these prices to a world.
const assert=require('node:assert/strict');
const {openJar}=require('../../loot-valuation/sources.cjs');
const prices=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const locked={
  create:'6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0',
  immersiveengineering:'061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'
};
const positive=n=>{assert(Number.isSafeInteger(n)&&n>0);return n};
const gcd=(a,b)=>b?gcd(b,a%b):a;
const perBucket=(v,mb)=>v==null?null:1000*v/positive(mb);
function recipeRows(jar,ns,families){
  assert.equal(jar.sha256,locked[ns]);
  const root='data/'+ns+'/recipes/';
  return jar.names.filter(n=>n.startsWith(root)&&n.endsWith('.json')&&families.includes(n.slice(root.length).split('/')[0]))
    .sort().map(n=>({id:ns+':'+n.slice(root.length,-5),data:JSON.parse(jar.read(n))}));
}
function fluidPart(i,price){
  const key=i.fluid??'#'+i.fluidTag;
  const tag=i.nbt&&Object.keys(i.nbt).length?i.nbt:null;
  const unit=tag?null:price[key]??null;
  return {fluid:key,mb:positive(i.amount),...(tag?{nbt:tag}:{}),value36:unit===null?null:unit*i.amount/1000};
}
function material(i,price){
  const id=i.item??'#'+i.tag,count=positive(i.count??1),v=price[id];
  return {item:id,count,value36:v>0?v*count:null};
}
function createRoute(id,r,prices,bucket){
  const map=i=>i.fluid||i.fluidTag?fluidPart(i,bucket):material(i,prices);
  const inputs=r.ingredients.map(map),outputs=r.results.map(map);
  if(![...inputs,...outputs].some(i=>i.fluid))return null;
  const deterministic=r.results.every(i=>i.chance==null||i.chance===1);
  const heat=r.heatRequirement??null;
  const missing=inputs.filter(x=>x.value36==null).map(x=>x.item??x.fluid);
  // A co-product such as the empty bottle requires an explicit deposit.
  const total36=deterministic&&outputs.length===1&&!missing.length?inputs.reduce((v,i)=>v+i.value36,0):null;
  const knownInputs36=inputs.reduce((v,i)=>v+(i.value36??0),0);
  return {id,inputs,outputs,heat,deterministic,missing,knownInputs36,total36};
}
function produce(id,r,price){
  const input=material(r.input,price);
  const returns=r.result?material(r.result,price):null;
  const cost=input.value36!=null&&(!returns||returns.value36!=null)?input.value36-(returns?.value36??0):null;
  const fluid=r.fluid.fluid,mb=positive(r.fluid.amount);
  return {id,fluid,mb,input,returns,energy:positive(r.energy),input36:cost,perBucket36:perBucket(cost,mb)};
}
// Calculate the smallest exact batch, not fractional recipe executions.
function batch(recipe,a,b){
  const period=(output,input)=>output/gcd(output,input);
  const x=period(a.mb,recipe.input0.amount),y=period(b.mb,recipe.input1.amount);
  const runs=positive(x*y/gcd(x,y)),na=positive(runs*recipe.input0.amount/a.mb),nb=positive(runs*recipe.input1.amount/b.mb);
  const mb=positive(runs*recipe.result.amount),input36=a.input36==null||b.input36==null?null:na*a.input36+nb*b.input36;
  return {oil:a.id,ethanol:b.id,oilRuns:na,ethanolRuns:nb,runs,mb,input36,perBucket36:perBucket(input36,mb),
    energy:na*a.energy+nb*b.energy+runs*positive(recipe.energy)};
}
// Keep the solid and liquid as a single investment. Both endpoints
// bound the cost of a fluid withdrawal, neither is a second reward.
function cokeShare(oven,wood,price){
  const n=positive(oven.data.creosote),mb=positive(wood.inputs.find(i=>i.fluid==='#forge:creosote').mb);
  const coal=positive(price[oven.data.input.item]),oak=positive(price['minecraft:oak_planks']);
  assert.equal(wood.inputs[0].item,'#minecraft:planks');
  assert.equal(wood.inputs[0].count,1);assert.equal(wood.outputs[0].count,1);
  assert.equal(n%mb,0);
  const planks=n/mb;
  return {oven:oven.id,wood:wood.id,planks,mb,oak36:oak,source36:coal,
    scenarios:[0,0.5,1].map(fraction=>{
      const creosote36=coal*fraction,held36=coal-creosote36;
      return {fraction,held36,creosote36,perPlank36:oak+creosote36/planks};
    })};
}
function generate(){
  const create=openJar('create-1.'),ie=openJar('ImmersiveEngineering');
  const v=prices.unit36;assert.equal(prices.scale,36);
  const empty=positive(v['minecraft:bucket']),bucket={};
  for(const liquid of ['water','lava']){
    const key='minecraft:'+liquid;
    const net=positive(v[key+'_bucket'])-empty;assert(net>=0);bucket[key]=net;
  }
  const recipes=recipeRows(create,'create',['mixing','compacting','emptying','filling']);
  const routes=[],excluded=[];
  for(const {id,data:r} of recipes){
    if(r.conditions&&!r.conditions.every(x=>x.type==='forge:mod_loaded'&&x.modid==='immersiveengineering')){
      excluded.push(id);continue;
    }
    const row=createRoute(id,r,v,bucket);if(row)routes.push(row);
  }
  const sources=recipeRows(ie,'immersiveengineering',['fermenter','squeezer','refinery','cokeoven']);
  const extract=sources.filter(x=>x.data.fluid?.fluid).map(({id,data})=>produce(id,data,v));
  const refinery=sources.filter(x=>x.data.type==='immersiveengineering:refinery');
  const ovens=sources.filter(x=>x.data.type==='immersiveengineering:coke_oven');
  const treatedWood=cokeShare(ovens.find(x=>x.id.endsWith('/coke')),
    routes.find(x=>x.id.endsWith('/treated_wood_in_spout')),v);
  const diesel=refinery.find(x=>x.id.endsWith('/biodiesel')).data;
  const choices=[diesel.input0,diesel.input1].map(x=>{
    const tag=JSON.parse(ie.read('data/'+x.tag.replace(':','/tags/fluids/')+'.json'));
    assert.equal(tag.values.length,1);
    const rows=extract.filter(r=>r.fluid===tag.values[0]);assert(rows.length);return rows;
  });
  const scenarios=choices[0].flatMap(a=>choices[1].map(b=>batch(diesel,a,b)));
  const priced=scenarios.map(x=>x.perBucket36).filter(x=>x!=null);
  const unknown=extract.filter(x=>x.perBucket36==null).map(x=>x.id);
  return {version:1,scope:'material-only',runtimeBilling:false,scale:36,locked,
    bucket:{sizeMb:1000,empty36:empty,net36:bucket},routes,excluded,extract,unknown,refinery,scenarios,ovens,treatedWood,
    biodiesel:{priced:priced.length,unknown:scenarios.length-priced.length,min36:Math.min(...priced),max36:Math.max(...priced)}};
}
if(require.main===module)console.log(JSON.stringify(generate(),null,2));
module.exports={generate,createRoute,batch};
