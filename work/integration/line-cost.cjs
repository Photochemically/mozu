'use strict';
// Material conservation at pinned defaults. Keep FE, item lots, work and heat separate.
const assert=require('node:assert/strict');
const {assemble}=require('./build.cjs');
const {sources}=require('./economy.cjs');
const {chain,furnace}=require('./byproducts.cjs');
const ie='immersiveengineering:',mc='minecraft:';
const natural=x=>assert(Number.isSafeInteger(x)&&x>=0&&x<=1000000000,'out of range');
const tag=x=>({tag:'forge:'+x}), item=x=>({item:x});
const sized=(base_ingredient,count)=>({base_ingredient,count});
const liquid=(id,n)=>({amount:n,fluid:ie+id}),feed=(id,n)=>({amount:n,...tag(id)});

function evidence(src,built){
  const supply=chain(src);
  const check=(id,type,body)=>{
    const r=src.read('data/immersiveengineering/recipes/'+id+'.json');
    assert.deepEqual(r,{type:ie+type,...body},id);
    return r;
  };
  const cooked=check('arcfurnace/steel','arc_furnace',{input:tag('ingots/iron'),additives:[tag('dusts/coal_coke')],
    results:[tag('ingots/steel')],slag:tag('slag'),time:400,energy:204800});
  const graphite=tag('ingots/hop_graphite'),dust=tag('dusts/coal_coke');
  const squeeze=check('squeezer/graphite_dust','squeezer',{input:sized(dust,8),energy:19200,result:tag('dusts/hop_graphite')});
  const ingot=src.read('data/immersiveengineering/recipes/smelting/ingot_hop_graphite.json');
  assert.deepEqual(ingot,{type:mc+'smelting',category:'misc',cookingtime:200,experience:0.5,
    ingredient:item(ie+'dust_hop_graphite'),result:ie+'ingot_hop_graphite'});
  const electrode=item(ie+'graphite_electrode');
  check('blueprint/graphite_electrode','blueprint',{category:'electrode',inputs:[sized(graphite,4)],
    result:{...electrode,nbt:'{graphDmg:0}'}});
  const press=check('metalpress/electrode','metal_press',{input:sized(graphite,4),energy:4800,mold:ie+'mold_rod',
    result:{...electrode,nbt:'{graphDmg:48000}'}});
  const plate=check('metalpress/plate_steel','metal_press',{input:tag('ingots/steel'),energy:2400,
    mold:ie+'mold_plate',result:tag('plates/steel')});
  const blade=src.read('data/immersiveengineering/recipes/crafting/sawblade.json');
  assert.deepEqual(blade.key,{p:plate.result,i:plate.input});
  assert.deepEqual(blade.pattern,['ipi','p p','ipi']);
  assert.deepEqual(blade.result,item(ie+'sawblade'));
  const offer=require('./circular.cjs').offers(src).find(x=>x.key==='SAWBLADE');
  assert.deepEqual(offer,{mode:'ONE_ITEM_FOR_EMERALDS',key:'SAWBLADE',range:[20,40],uses:3,xp:15,multiplier:0.2});

  const honey=check('fermenter/honey','fermenter',{input:item(mc+'honey_bottle'),fluid:liquid('ethanol',250),
    result:item(mc+'glass_bottle'),energy:6400});
  const grain=check('squeezer/wheat_seeds','squeezer',{input:item(mc+'wheat_seeds'),fluid:liquid('plantoil',80),energy:6400});
  const fuel=check('refinery/biodiesel','refinery',{input0:feed('plantoil',8),input1:feed('ethanol',8),
    catalyst:tag('dusts/saltpeter'),result:liquid('biodiesel',16),energy:80});
  const base=check('refinery/acetaldehyde','refinery',{input0:feed('ethanol',8),catalyst:tag('plates/silver'),
    result:liquid('acetaldehyde',8),energy:120});
  const resin=check('refinery/resin','refinery',{input0:feed('acetaldehyde',12),input1:feed('creosote',8),
    result:liquid('phenolic_resin',8),energy:240});
  const boards=src.read('data/immersiveengineering/recipes/crafting/fiberboard.json');
  assert.deepEqual(boards.pattern,['www','wbw','www']);
  assert.deepEqual(boards.key,{w:tag('dusts/wood'),b:{type:ie+'fluid',...feed('phenolic_resin',1000)}});
  assert.deepEqual(boards.result,{item:ie+'fiberboard',count:8});
  const cement=check('mixer/concrete','mixer',{fluid:{tag:mc+'water',amount:500},inputs:[
    sized(tag('sand'),2),tag('gravel'),tag('clay')],result:liquid('concrete',500),energy:3200});
  assert(src.tags['forge:gravel'].includes(ie+'slag_gravel'));
  const arcs=[];
  for(const [path,raw] of src.data)if(path.includes('/recipes/')){
    const r=JSON.parse(raw);
    if(r.type===ie+'arc_furnace')arcs.push(r);
  }
  const custom=Object.values(built.recipes).filter(r=>r.type===ie+'arc_furnace');
  assert.equal(custom.length,8);
  const all=arcs.concat(custom);
  for(const r of all){
    assert(r.time>0&&r.energy>=r.time&&r.energy%r.time===0);
    assert(r.additives.length<=4);
    for(const x of r.secondaries||[])assert.equal(x.chance,0.5);
  }
  const {azure_electrum_arc:a,rift_electrum_arc:b,tyrian_arc:t}=built.recipes;
  assert.deepEqual(a.input,sized(tag('ingots/azure_silver'),4));
  assert.deepEqual(a.input,b.input);
  assert.deepEqual(a.results,b.results);
  assert.deepEqual(a.additives,[sized(tag('ingots/gold'),2),tag('ender_pearls')]);
  assert.deepEqual(b.additives,[tag('ingots/gold'),item('dimdoors:rift_pearl')]);
  assert.deepEqual(t.additives,[tag('ingots/crimson_steel'),tag('ingots/azure_electrum'),item(mc+'netherite_scrap')]);
  assert.deepEqual(t.results,[{item:'silentgear:tyrian_steel_ingot',count:4}]);
  return {supply,cooked,squeeze,ingot,press,plate,honey,grain,fuel,base,resin,cement,
    arcs:all.length,random:all.filter(r=>r.secondaries?.length).length,mixed:all.filter(r=>r.additives.length).length};
}

// A synchronized wave needs one electrode set regardless of the number of active slots.
// Buy tools only in whole sets. Unused graphite life stays in the tools, not in the feed.
function steelLine(data,runs,parallel,pressed=false){
  natural(runs);natural(parallel);
  assert(parallel>=1&&parallel<=12);
  const ticks=Math.ceil(runs/parallel)*data.cooked.time, life=96000-(pressed?48000:0);
  const sets=Math.ceil(ticks/life), electrodes=sets*3;
  const graphite=electrodes*data.press.input.count,overhead=graphite*data.squeeze.input.count;
  const fe=runs*data.cooked.energy+graphite*data.squeeze.energy+(pressed?electrodes*data.press.energy:0);
  return {runs,iron:runs,slag:runs,cokeDust:runs+overhead,overhead,ticks,sets,electrodes,
    graphite,smeltingTicks:graphite*data.ingot.cookingtime,perRodLeft:sets*life-ticks,fe};
}

// In a dedicated line with a constant stock of interchangeable blades, the final cut is delivered.
function sawLine(data,cuts,initial=10000){
  natural(cuts);natural(initial);assert(initial<=10000);
  const first=Math.min(cuts,Math.ceil(initial/5));
  const spares=Math.ceil((cuts-first)/2000);
  return {cuts,spares,steel:8*spares,plateFE:4*spares*data.plate.energy,
    remaining:Math.max(0,initial-first*5)+spares*10000-(cuts-first)*5};
}

// Supply fuel first up to an explicit lot limit. Only convert ethanol still needed by the resin line.
// The caller must provide the catalysts. Fluid residue and returned bottles remain physical stock.
function fluids(data,input){
  const keys=['honey','seeds','oil','wood','fuelLots','ethanol','plant','aldehyde','resin'];
  assert(Object.keys(input).every(k=>keys.includes(k)));
  const [honey,seeds,oil,wood,fuelLots,carry,carryPlant,carryBase,carryResin]=keys.map(k=>input[k]===undefined?0:input[k]);
  for(const n of [honey,seeds,oil,wood,fuelLots,carry,carryPlant,carryBase,carryResin])natural(n);
  const ethanol=honey*data.honey.fluid.amount+carry,plant=seeds*data.grain.fluid.amount+carryPlant;
  const fuel=Math.min(fuelLots,Math.floor(plant/8),Math.floor(ethanol/8));
  const afterFuel=ethanol-8*fuel;
  const resin=Math.min(Math.floor(oil/8),Math.floor((Math.floor(afterFuel/8)*8+carryBase)/12));
  const base=Math.max(0,Math.ceil((resin*12-carryBase)/8));
  const volume=resin*8+carryResin;
  const lots=Math.min(Math.floor(volume/1000),Math.floor(wood/8));
  const left={oil:oil-8*resin,wood:wood-8*lots,ethanol:afterFuel-8*base,plant:plant-8*fuel,
    aldehyde:carryBase+8*base-12*resin,resin:volume-1000*lots};
  assert(Object.values(left).every(n=>Number.isSafeInteger(n)&&n>=0));
  assert.equal(ethanol+carryBase,left.ethanol+left.aldehyde+fuel*8+resin*12);
  return {bottles:honey,biodiesel:fuel*16,boards:lots*8,left,
    fe:honey*data.honey.energy+seeds*data.grain.energy+fuel*data.fuel.energy+base*data.base.energy+resin*data.resin.energy};
}

function concrete(data,sand,gravel,clay,water){
  for(const n of [sand,gravel,clay,water])natural(n);
  const r=data.cement,bulk=r.result.amount;
  const n=Math.min(Math.floor(sand/2),gravel,clay,Math.floor(water/bulk)),amount=n*bulk;
  return {amount,nominal:n*r.energy,draw:Math.floor(r.energy/bulk)*amount,
    left:[sand-2*n,gravel-n,clay-n,water-amount],fills:Math.ceil(amount/8000)};
}

function audit(src=sources(),built=assemble()){
  const d=evidence(src,built);
  const heat=d.supply.coke_block.burn,time=d.supply.steelTime;
  return {arcs:d.arcs,random:d.random,mixed:d.mixed,
    steel:{single:steelLine(d,240,1),press:steelLine(d,240,1,true),parallel:steelLine(d,240,12)},
    blast:{ideal:furnace(heat,time,[[10,0]]),stalled:furnace(heat,time,[[9,0],[1,1200]])},
    saw:sawLine(d,2001),cement:concrete(d,35,20,17,9000),
    fiber:fluids(d,{honey:7,oil:1000,wood:8}),split:fluids(d,{honey:7,seeds:4,oil:1000,wood:8,fuelLots:40})};
}
module.exports={evidence,steelLine,sawLine,fluids,concrete,audit};
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
