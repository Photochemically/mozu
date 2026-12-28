'use strict';
// Offline comparisons, no player identifiers, no assumptions about villager availability.
const assert=require('node:assert/strict');
const {batch,contract,sources}=require('./economy.cjs');
const {assemble}=require('./build.cjs');
const {gearBills,production,protectedReturn}=require('./workshop-cost.cjs');
const {offers,prices}=require('./circular.cjs');
const ie='immersiveengineering:',mc='minecraft:',cr='create:';
const metalId=(m,form)=>['iron','copper'].includes(m)&&form==='ingot'?mc+m+'_ingot':
  m==='iron'?mc+'iron_nugget':ie+form+'_'+m;
function tariff(stock,key,mode) {
  const rows=stock.filter(o=>o.key===key&&o.mode===mode);
  assert(rows.length,key);
  const {range:[min,max],uses}=rows[0];
  for(const n of [min,max,uses])assert(Number.isInteger(n)&&n>0&&n<=64,key);
  assert(min<=max);
  // Same quote sold by two professions is not double stock. Use one resident at a time.
  for(const r of rows.slice(1))assert.deepEqual(r,rows[0],key);
  return {min,max,uses};
}

function market(src,stock,built) {
  const {lots}=prices(src,stock);
  const rules=new Map(),buyers={};
  const read=name=>src.read('data/immersiveengineering/recipes/'+name+'.json');
  for(const [metal,key] of Object.entries({steel:'STEEL.ingot',aluminum:'aluminumWire',iron:'ironRod',
        copper:'copperWire',electrum:'electrumWire'})){
    const buy=tariff(stock,key,'EMERALD_FOR_ITEM');
    let ratio=1,energy=0;
    if(metal!=='steel'){
      const shape=metal==='iron'?'rod':'wire';
      const press=read('metalpress/'+shape+'_'+metal);
      const tag='forge:'+shape+'s/'+metal;
      assert.deepEqual(press.input,{tag:'forge:ingots/'+metal});
      assert.deepEqual(press.result,{base_ingredient:{tag},count:2});
      assert.equal(press.mold,ie+'mold_'+shape);
      assert(src.tags[tag].length>0);
      assert.equal(press.energy,2400);
      ratio=2;
      energy=press.energy;
    }
    buyers[metal]={...buy,ratio,energy};
  }
  for(const [abbr,metal] of [['steel','steel'],['alu','aluminum']]){
    const sale=tariff(stock,abbr.toUpperCase()+'_SCAFFOLDING.STANDARD','ITEMS_FOR_ONE_EMERALD');
    const frame={metal,lot:sale.max,uses:sale.uses,price:1,cost:0,size:1,cap:metal==='steel'?2:1};
    const check=(recipe,from,n,to,count)=>{
      const actual=batch(read('crafting/'+recipe));
      assert.deepEqual(actual.components,Array(n).fill(ie+from));
      assert.equal(actual.result.item,ie+to);
      assert.equal(actual.result.count??1,count);
    };
    for(const style of ['standard','grate_top','wooden_top']){
      const full=abbr+'_scaffolding_'+style;
      assert.equal(lots.get(ie+full),sale.max);
      rules.set(ie+full,frame);
      check(full+'_to_slab',full,3,'slab_'+full,6);
      check(full+'_from_slab','slab_'+full,2,full,1);
      rules.set(ie+'slab_'+full,{...frame,lot:2*sale.max,size:2});
      check('stairs_'+full,full,6,'stairs_'+full,4);
      // Overestimate both shaped variants as a 1:1 conversion, even though crafting costs 6 for 4.
      rules.set(ie+'stairs_'+full,frame);
    }
    check(abbr+'_slope',abbr+'_scaffolding_standard',6,abbr+'_slope',4);
    rules.set(ie+abbr+'_slope',frame);
  }
  for(const [key,item] of [['HAMMER','hammer'],['WIRECUTTER','wirecutter'],
          ...['helmet','chestplate','leggings','boots'].map(slot=>['FARADAY_SUIT.'+slot.toUpperCase(),'armor_faraday_'+slot])]){
    // Ignore the expensive enchanted offer when the cheaper plain hammer is available.
    const sales=stock.filter(r=>r.mode==='ONE_ITEM_FOR_EMERALDS'&&r.key===key).sort((a,b)=>a.range[0]-b.range[0]);
    const sale=tariff(sales.slice(0,1),key,'ONE_ITEM_FOR_EMERALDS');
    rules.set(ie+item,{metal:item.startsWith('armor')?'aluminum':'iron',lot:1,uses:sale.uses,price:sale.min,cost:0});
  }
  for(const slot of ['helmet','chestplate','leggings','boots']){
    rules.set(ie+'armor_steel_'+slot,{metal:'steel'});
    if(['helmet','boots'].includes(slot))rules.set(cr+'copper_diving_'+slot,{metal:'copper'});
  }
  const orders=['careers','refit'].flatMap(id=>contract(built,id).orders);
  for(const [item,metal,input,count,lot] of [[cr+'copper_backtank','copper',mc+'copper_block',1,1],
        [ie+'wire_electrum','electrum',ie+'nugget_electrum',9,2],[cr+'brass_sheet','brass',cr+'brass_nugget',36,4]]){
    const matches=orders.filter(r=>r.result.item===item);
    assert.equal(matches.length,1,item);
    const [order]=matches;
    assert.deepEqual(order.input,{item:input,count});
    assert.equal(order.result.count,lot);
    const cost=input===mc+'copper_block'?81:count;
    rules.set(item,{metal,lot,cost,uses:order.uses,price:order.emeralds,
      ...(metal==='copper'?{size:1,cap:cost}:{})});
  }
  return {rules,buyers};
}

// Count only net new metal after reserving the *entire* undiscounted slot B for another order.
// Use equal prices across an interval between restocks. FE is the pinned base cost, not a currency.
function cycle(rule,buyer,grains,size,trades,price,ask,arcFE=51200) {
  for(const n of [grains,size,trades,price,ask,arcFE])assert(Number.isSafeInteger(n)&&n>0);
  assert(trades<=rule.uses && price<=rule.price && ask<=buyer.max);
  const items=trades*rule.lot,batches=Math.floor(items/size),net=batches*grains-trades*rule.cost;
  const ingots=Math.max(0,Math.floor(net/9));
  const units=ingots*buyer.ratio,earned=Math.min(buyer.uses,Math.floor(units/ask));
  return {batches,spare:items%size,net,ingots,units,unsold:units-earned*ask,earned,
    paid:trades*price,delta:earned-trades*price,fe:batches*arcFE+ingots*buyer.energy};
}
function compare(rule,buyer,grains,size){
  if(!rule.price)return {state:'material-only',reason:'no-sourced-purchase'};
  const newMetal=rule.lot*grains-rule.cost*size;
  if(newMetal<=0)return {state:'covered',newMetal};
  if(!buyer)return {state:'unknown-buyer'};
  const base=cycle(rule,buyer,grains,size,rule.uses,rule.price,buyer.min);
  const floor=cycle(rule,buyer,grains,size,rule.uses,1,1);
  // Also test unbounded restocks: unsold units and remainders can accumulate.
  const rate=newMetal*buyer.ratio,cost=9*size;
  const state=rate>cost*rule.price*buyer.min?'base-risk':rate>cost?'discount-risk':
    rate===cost?'break-even':'below';
  return {state,base,floor};
}

function review(report,src,stock,built) {
  const {rules,buyers}=market(src,stock,built);
  const bills=gearBills(src);
  const rows=[];
  for(const {item,required,recipe,trials} of report.hits)for(const t of trials){
    const rule=rules.get(item);
    const row={item,damage:t.damage};
    rows.push(row);
    if(!t.matches){row.state='rejected';continue;}
    if(t.selected!==recipe){row.state='shadowed';continue;}
    if(t.tagged){row.state='tagged';continue;}
    const bill=bills.get(item);
    if(!t.returned.length){
      row.state='no-output';
      if(bill && recipe===ie+'recycling/'+item.split(':')[1])
        row.production=production(bill,buyers[bill.metal],0,required);
      continue;
    }
    if(!rule||recipe!==ie+'recycling/'+item.split(':')[1]){row.state='unknown-source';continue;}
    const {metal}=rule;
    let grains=0;
    for(const [id,n] of t.returned){
      if(id===(metal==='brass'?cr+'brass_ingot':metalId(metal,'ingot')))grains+=9*n;
      else if(id===metalId(metal,'nugget')||metal==='copper'&&id===cr+'copper_nugget')grains+=n;
      else {grains=null;break;}
    }
    if(grains===null){row.state='unknown-metal';continue;}
    Object.assign(row,{metal,grains},compare(rule,buyers[metal],grains,required));
    if(bill){
      assert.equal(bill.metal,metal);
      row.production=production(bill,buyers[metal],grains,required);
      row.protectedPocket=protectedReturn(rule,buyers[metal],bill,grains,required);
    }
    if(rule.cap && t.damage===0){
      row.withinLimit=required===rule.size && grains<=rule.cap && t.returned.length===1;
    }
  }
  // Only the seven cases observed in 0.10.0 are required to exist. Converted forms are
  // potential bypasses: absence is different from seeing an excessive return.
  const missing=[],unseenForms=[],violations=[];
  for(const [item,rule] of rules)if(rule.cap){
    const samples=rows.filter(r=>r.item===item);
    if(!samples.length && (item.includes(':slab_')||item.includes(':stairs_')||item.endsWith('_slope'))){
      unseenForms.push(item);
      continue;
    }
    if(!samples.length)missing.push(item);
    else if(samples.some(r=>r.withinLimit!==true))violations.push(item);
  }
  return {rows,missing,unseenForms,violations};
}
module.exports={market,cycle,compare,review};
if(require.main===module){
  const src=sources(),stock=offers(src),{rules,buyers}=market(src,stock,assemble());
  for(const id of [ie+'steel_scaffolding_standard',ie+'alu_scaffolding_standard',cr+'copper_backtank']){
    const rule=rules.get(id),buyer=buyers[rule.metal];
    const old=rule.metal==='copper'?108:6;
    console.log(JSON.stringify({id,buyer,rule,before:compare(rule,buyer,old,1),
      ceiling:compare(rule,buyer,rule.cap,rule.size)}));
  }
}
