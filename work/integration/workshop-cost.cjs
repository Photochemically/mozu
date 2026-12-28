'use strict';
// Material accounting is independent of villager acquisition. Values use grains of ONE metal.
// Fixed FE below describes the locked IE base recipes, never the cost of other production paths.
const assert=require('node:assert/strict');
const {batch}=require('./economy.cjs');
const ie='immersiveengineering:',cr='create:';
const read=(src,id)=>src.read('data/'+id.replace(':','/recipes/')+'.json');
function gearBills(src){
  const bills=new Map();
  function add(id,metal,parts,extras=[],blocks=0){
    const plate=metal==='steel'||metal==='aluminum';
    const key=id.startsWith(cr)?id.replace(cr,cr+'crafting/appliances/'):id.replace(ie,ie+'crafting/');
    const recipe=batch(read(src,key));
    const material='#forge:'+(plate?'plates':'ingots')+'/'+metal;
    assert.equal(read(src,key).type,'minecraft:crafting_shaped');
    assert.deepEqual(recipe.result,{item:id});
    assert.deepEqual(recipe.components.sort(),[...Array(parts).fill(material),
      ...Array(blocks).fill('#forge:storage_blocks/copper'),...extras].sort(),id);
    let pressFE=0;
    if(plate){
      const press=read(src,ie+'metalpress/plate_'+metal);
      assert.equal(press.type,ie+'metal_press');
      assert.deepEqual(press.input,{tag:'forge:ingots/'+metal});
      assert.deepEqual(press.result,{tag:material.slice(1)});
      assert.equal(press.mold,ie+'mold_plate');
      assert.deepEqual(src.tags[material.slice(1)],[ie+'plate_'+metal]);
      assert.equal(press.energy,2400);
      pressFE=press.energy*parts;
    }
    bills.set(id,{metal,inputGrains:(parts+9*blocks)*9,extras,pressFE});
  }
  for(const [slot,count] of Object.entries({helmet:5,chestplate:8,leggings:7,boots:4})){
    add(ie+'armor_steel_'+slot,'steel',count);
    add(ie+'armor_faraday_'+slot,'aluminum',count);
  }
  const sticks=['#forge:rods/wooden','#forge:rods/wooden'];
  add(ie+'hammer','iron',2,[...sticks,'#forge:string']);
  add(ie+'wirecutter','iron',1,sticks);
  add(cr+'copper_diving_boots','copper',4,[cr+'andesite_alloy',cr+'andesite_alloy']);
  add(cr+'copper_diving_helmet','copper',5,['#forge:glass']);
  add(cr+'copper_backtank','copper',3,[cr+'andesite_alloy',cr+'andesite_alloy',cr+'shaft'],1);
  for(const [path,id] of [[ie+'crafting/stick_iron',ie+'stick_iron'],['silentgear:iron_rod','silentgear:iron_rod']]){
    const {result,components}=batch(read(src,path));
    assert.deepEqual(components,['#forge:ingots/iron','#forge:ingots/iron']);
    assert.deepEqual(result,{item:id,count:4});
    assert(src.tags['forge:rods/iron'].includes(id));
  }
  return bills;
}
function production(bill,buyer,grains,size){
  assert(Number.isSafeInteger(grains)&&grains>=0&&Number.isSafeInteger(size)&&size>=1);
  const input=bill.inputGrains*size,whole=Math.floor(grains/9);
  const post=buyer.energy*whole;
  return {inputGrains:input,otherPerItem:bill.extras,returned:grains,net:grains-input,
    percent:Math.floor(grains*100/input),plateFE:bill.pressFE*size,arcFE:51200,
    followUpUnits:whole*buyer.ratio,spareGrains:grains%9,followUpFE:post,
    routeFE:bill.pressFE*size+51200+post,
    ...(bill.metal==='iron'?{handRods:Math.floor(whole/2)*4,handSpareIngots:whole%2}:{})};
}

// Vanilla uses a float multiplication for the demand surcharge, then floors and clamps the result.
// Take the last quoted special price as given. Do not infer reputation from the amount paid.
function quote(base,demand,special,multiplier,limit=64){
  for(const x of [base,demand,special,limit])assert(Number.isSafeInteger(x));
  assert(base>=1 && base<=limit && limit<=64 && Number.isFinite(multiplier) && multiplier>=0 && multiplier<=1);
  assert(Math.abs(base*demand)<=2147483647);
  const premium=Math.max(0,Math.floor(Math.fround(Math.fround(base*demand)*Math.fround(multiplier))));
  const value=base+premium+special;
  assert(value>=-2147483648&&value<=2147483647);
  return Math.min(limit,Math.max(1,value));
}
// A new workday may skip one or two restocks. Vanilla clears uses BEFORE
// updating demand for those missed cycles. Zero misses does not clear uses.
function caughtUp(row,missed){
  assert(missed===1 || missed===2);
  assert(Number.isInteger(row.max)&&row.max>=1&&row.max<=64&&Number.isSafeInteger(row.demand));
  const demand=row.demand-missed*row.max;
  return {missed,demand,quote:quote(row.base,demand,row.special,row.multiplier)};
}
function restocked(row){
  assert(Number.isInteger(row.max)&&row.max>=1&&row.max<=64&&Number.isInteger(row.used)&&row.used>=0&&row.used<=row.max);
  const demand=row.demand+row.used-(row.max-row.used);
  return {demand,quote:quote(row.base,demand,row.special,row.multiplier)};
}
function guard(rule,buyer,bill){
  if(!rule.price || !['aluminum','iron'].includes(bill.metal))return null;
  const ask=bill.metal==='iron'?4:3;
  const units=bill.inputGrains*buyer.ratio/9;
  const price=bill.metal==='iron'?1:1+Math.floor(units/ask);
  assert(price<=rule.price && ask<=buyer.min);
  return {price,ask};
}

// Unit upper bound even across many restocks and mixed lots. Restrict to the guarded pocket quotes.
function protectedReturn(rule,buyer,bill,grains,size){
  const limits=guard(rule,buyer,bill);
  if(!limits)return null;
  const returned=grains*buyer.ratio,covered=9*size*limits.ask*limits.price;
  return {...limits,state:returned>covered?'risk':returned===covered?'break-even':'below'};
}
module.exports={gearBills,production,quote,restocked,caughtUp,guard,protectedReturn};
if(require.main===module){
  const src=require('./economy.cjs').sources(),built=require('./build.cjs').assemble();
  const stock=require('./circular.cjs').offers(src),{rules,buyers}=require('./recovery.cjs').market(src,stock,built);
  const rows=[];
  for(const [id,bill] of gearBills(src)){
    const rule=rules.get(id),buyer=buyers[bill.metal];
    const returned=rule.cap??bill.inputGrains;
    const cost=production(bill,buyer,returned,1);
    rows.push({id,primary:bill.inputGrains/9,extras:bill.extras.length,nominalFE:cost.routeFE,
      projectedPercent:cost.percent,guard:protectedReturn(rule,buyer,bill,returned,1)});
  }
  console.log(JSON.stringify(rows,null,2));
}
