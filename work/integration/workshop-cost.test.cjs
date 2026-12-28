'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {sources}=require('./economy.cjs');
const {offers}=require('./circular.cjs');
const {assemble}=require('./build.cjs');
const {market,review}=require('./recovery.cjs');
const {gearBills,production,quote,restocked,caughtUp,guard,protectedReturn}=require('./workshop-cost.cjs');
const ie='immersiveengineering:',src=sources(),stock=offers(src),built=assemble();
const bills=gearBills(src),{rules,buyers}=market(src,stock,built);
test('pinned native signatures for both iron listings, aluminum and four Faraday prices',()=>{
  const rows=stock.filter(r=>r.key==='ironRod'||r.key==='aluminumWire'||r.key.startsWith('FARADAY_SUIT.'));
  assert.deepEqual(rows.map(r=>[r.key,...r.range,r.uses,r.xp,r.multiplier]),[
    ['ironRod',4,8,16,10,0.05],['ironRod',4,8,16,10,0.05],
    ['FARADAY_SUIT.BOOTS',5,7,3,15,0.2],['FARADAY_SUIT.LEGGINGS',9,11,3,15,0.2],
    ['aluminumWire',4,8,16,10,0.05],['FARADAY_SUIT.CHESTPLATE',11,15,3,20,0.2],
    ['FARADAY_SUIT.HELMET',5,7,3,20,0.2]]);
  assert.deepEqual(stock.filter(r=>['HAMMER','WIRECUTTER'].includes(r.key)&&r.uses===12)
    .map(r=>[r.key,...r.range,r.xp,r.multiplier]),[['HAMMER',1,3,1,0.2],['WIRECUTTER',1,3,1,0.2]]);
  assert.deepEqual(src.tags['forge:rods/iron'].slice().sort(),[ie+'stick_iron','silentgear:iron_rod']);
});
test('actual workbench bills, rod alternatives and nominal FE distinguish metal from other inputs',()=>{
  assert.equal(bills.size,13);
  function cost(id,returned){
    const b=bills.get(id);
    return production(b,buyers[b.metal],returned,1);
  }
  const hammer=cost(ie+'hammer',18),cutter=cost(ie+'wirecutter',9);
  assert.equal(hammer.otherPerItem.length,3);
  assert.deepEqual([hammer.handRods,hammer.arcFE,hammer.routeFE],[4,51200,56000]);
  assert.deepEqual([cutter.handRods,cutter.handSpareIngots,cutter.followUpUnits],[0,1,2]);
  const steel=cost(ie+'armor_steel_chestplate',36);
  assert.deepEqual([steel.inputGrains,steel.plateFE,steel.routeFE,steel.percent],[72,19200,70400,50]);
  const suit=cost(ie+'armor_faraday_chestplate',72);
  assert.deepEqual([suit.followUpUnits,suit.routeFE],[16,89600]);
  const worn=cost('create:copper_diving_helmet',22);
  assert.deepEqual([worn.percent,worn.followUpUnits,worn.spareGrains,worn.otherPerItem],[48,4,4,['#forge:glass']]);
  assert.equal(cost('create:copper_backtank',81).percent,75);
  assert.equal(cost('create:copper_diving_boots',0).percent,0);
  for(const path of ['metalpress/plate_steel','crafting/armor_steel_helmet','crafting/stick_iron']){
    assert.throws(()=>gearBills({...src,read(key){
      const obj=structuredClone(src.read(key));
      if(key.endsWith(path+'.json')){
        if(obj.energy)obj.energy=0;
        else obj.result.count=2;
      }
      return obj;
    }}),{name:'AssertionError'});
  }
});
test('production estimates on a real observed shape keep a missing merchant price separate',()=>{
  const item=ie+'armor_steel_helmet',recipe=ie+'recycling/armor_steel_helmet';
  const trials=[[[ie+'ingot_steel',5]],[[ie+'ingot_steel',2],[ie+'nugget_steel',4]],[]].map((returned,i)=>
    ({matches:true,selected:recipe,damage:[0,115,230][i],tagged:false,returned}));
  const {rows}=review({hits:[{item,recipe,required:1,trials}]},src,stock,built);
  assert.deepEqual(rows.map(r=>[r.state,r.production.net,r.production.percent]),[
    ['material-only',0,100],['material-only',-23,48],['no-output',-45,0]]);
  assert(rows.every(r=>!r.base&&!r.floor));
  trials[0].tagged=true;
  assert(!review({hits:[{item,recipe,required:1,trials}]},src,stock,built).rows[0].production);
});
test('ordinary refill updates demand using sales before resetting uses; discounts remain player specific',()=>{
  const r={base:8,special:-2,multiplier:0.05,demand:0,used:16,max:16};
  assert.deepEqual(restocked(r),{demand:16,quote:12});
  assert.equal(quote(8,16,0,0.05),14);
  assert.deepEqual(restocked({...r,demand:16,used:0}),{demand:0,quote:6});
  assert.deepEqual(restocked({...r,used:8}),{demand:0,quote:6});
  assert.equal(quote(64,1,0,0.05),64);
  assert.equal(quote(6,-11,-100,0.05),1);
  assert.throws(()=>restocked({...r,used:17}));
  assert.throws(()=>quote(8,2**30,0,0.05));
});
test('first work after missed cycles resets uses before demand, ordinary stock counts sales',()=>{
  for(const used of [6,12]){
    const r={base:4,max:12,used,demand:0,special:-2,multiplier:0.05};
    assert.deepEqual(restocked(r),used===6?{demand:0,quote:2}:{demand:12,quote:4});
    assert.deepEqual(caughtUp(r,2),{missed:2,demand:-24,quote:2});
    assert.deepEqual(caughtUp({...r,special:0},1),{missed:1,demand:-12,quote:4});
    assert.deepEqual(caughtUp({...r,demand:24},1),{missed:1,demand:12,quote:4});
    for(const n of [0,3,1.5])assert.throws(()=>caughtUp(r,n));
  }
});
test('at full recovery, separate residents, partial refills and accumulated leftovers do not create emeralds',()=>{
  let checked=0;
  for(const [id,bill] of bills){
    const rule=rules.get(id),buyer=buyers[bill.metal],limits=guard(rule,buyer,bill);
    if(!limits)continue;
    const returned=bill.inputGrains*buyer.ratio;
    const state=protectedReturn(rule,buyer,bill,bill.inputGrains,1);
    assert.equal(state.state,id===ie+'hammer'?'break-even':'below');
    // Vary demand, reputation and Hero of the Village independently on the seller and buyer.
    for(const [base,minimum,max,rate] of [[rule.price,limits.price,rule.uses,0.2],[buyer.min,limits.ask,buyer.uses,0.05]]){
      for(const demand of [-max,0,max])for(const rep of [-20,0,20,100,200])for(const hero of [-1,0,4]){
        const discount=-Math.floor(Math.fround(rep*Math.fround(rate)))-
            (hero<0?0:Math.max(1,Math.floor((0.3+hero*0.0625)*base)));
        for(let used=0;used<=max;used++){
          const special=Math.max(minimum-base,discount);
          const actual=restocked({base,max,used,demand,special,multiplier:rate}).quote;
          assert(actual>=minimum);
          checked++;
        }
      }
    }
    // Fractional upper bound includes any carry across stock resets and conversion batches.
    assert(returned<=limits.ask*limits.price*9);
  }
  assert.equal(checked,6480);
});
