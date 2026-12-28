'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm');
const {market,cycle,compare,review}=require('./recovery.cjs');
const {offers}=require('./circular.cjs');
const {sources}=require('./economy.cjs');
const built=require('./build.cjs').assemble(),src=sources(),stock=offers(src);
const {rules,buyers}=market(src,stock,built),probe=require('./quote-probe.cjs');
const ie='immersiveengineering:',steel=rules.get(ie+'steel_scaffolding_standard'),
  alu=rules.get(ie+'alu_scaffolding_standard'),tank=rules.get('create:copper_backtank');
test('actual IE lots, stock and press costs reproduce previous observed six-grain routes',()=>{
  assert.deepEqual(buyers.steel,{min:3,max:6,uses:12,ratio:1,energy:0});
  assert.deepEqual(buyers.aluminum,{min:4,max:8,uses:16,ratio:2,energy:2400});
  assert.deepEqual([steel.lot,alu.lot,steel.uses,alu.uses],[4,4,12,12]);
  const a=cycle(alu,buyers.aluminum,6,1,3,1,4);
  assert.deepEqual(a,{batches:12,spare:0,net:72,ingots:8,units:16,unsold:0,earned:4,paid:3,delta:1,fe:633600});
  const b=cycle(steel,buyers.steel,6,1,3,1,3);
  assert.equal(b.delta,-1);
  assert.equal(b.unsold,2);
  assert.equal(b.fe,614400);
  assert.equal(compare(alu,buyers.aluminum,6,1).state,'base-risk');
  assert.equal(compare(steel,buyers.steel,6,1).state,'discount-risk');
  assert.equal(compare(alu,buyers.aluminum,6,1).base.delta,4);
  assert.equal(compare(alu,buyers.aluminum,6,1).floor.unsold,48);
  assert.throws(()=>cycle(alu,buyers.aluminum,1,1,13,1,1));
});
test('stock, spare nuggets and discounted buybacks never hide a break-even route',()=>{
  let checked=0;
  for(const [id,r] of rules)if(r.cap && id.startsWith(ie)){
    const buyer=buyers[r.metal];
    assert.equal(compare(r,buyer,r.cap,r.size).state,'below',id);
    for(let lot=2;lot<=4;lot++)for(let n=1;n<=r.uses;n++)for(let ask=1;ask<=buyer.max;ask++){
      const row=cycle({...r,lot:lot*r.size},buyer,r.cap,r.size,n,1,ask);
      assert(row.delta<0 && row.unsold>=0 && row.earned<=buyer.uses,id);
      assert.equal(row.net,lot*n*r.cap);
      checked++;
    }
  }
  assert.equal(checked,5040);
  assert.equal(compare({...steel,lot:9},buyers.steel,1,1).state,'break-even');
  assert.equal(compare(alu,buyers.aluminum,2,1).state,'discount-risk');
  assert.equal(compare({...alu,uses:1},buyers.aluminum,6,1).state,'base-risk');
  // Four frames produce two whole ingots and six spare grains: one sale now, surplus after three lots.
  assert.equal(compare({...alu,uses:1},buyers.aluminum,6,1).base.delta,0);
});
test('reserve the actual non-discountable material bill before counting new metal',()=>{
  assert.equal(tank.price,7);
  assert.equal(tank.cost,81);
  assert.equal(compare(tank,buyers.copper,108,1).floor.delta,5);
  assert.equal(compare(tank,buyers.copper,81,1).state,'covered');
  assert.equal(compare(rules.get(ie+'wire_electrum'),buyers.electrum,4,1).newMetal,-1);
  assert.equal(compare(rules.get('create:brass_sheet'),null,9,1).newMetal,0);
  assert.equal(compare(rules.get(ie+'armor_steel_helmet'),buyers.steel,45,1).state,'material-only');
  assert.equal(compare(rules.get(ie+'hammer'),buyers.iron,18,1).base.delta,0);
  assert.equal(compare(rules.get(ie+'armor_faraday_helmet'),buyers.aluminum,45,1).state,'discount-risk');
});

// Sanitized quantities from the 0.10.0 field pass, in grains. No world, identity, log or live-game assertion.
test('the earlier 45 trials preserve missing purchase costs and surface discount-only risks',()=>{
  const hits=[];
  function sample(item,metal,amounts){
    const key=ie+'recycling/'+item.split(':')[1];
    const trials=amounts.map((grains,damage)=>{
      const returned=[];
      if(grains>=9)returned.push([['iron','copper'].includes(metal)?'minecraft:'+metal+'_ingot':
        metal==='brass'?'create:brass_ingot':ie+'ingot_'+metal,Math.floor(grains/9)]);
      if(grains%9)returned.push([metal==='iron'?'minecraft:iron_nugget':ie+'nugget_'+metal,grains%9]);
      return {matches:true,selected:key,returned,tagged:false,damage};
    });
    hits.push({item,required:1,recipe:key,trials});
  }
  for(const style of ['standard','grate_top','wooden_top']){
    sample(ie+'alu_scaffolding_'+style,'aluminum',[6]);
    sample(ie+'steel_scaffolding_'+style,'steel',[6]);
  }
  for(const [i,slot] of ['helmet','chestplate','leggings','boots'].entries()){
    sample(ie+'armor_steel_'+slot,'steel',[[45,22,0],[72,36,0],[63,31,0],[36,18,0]][i]);
    sample(ie+'armor_faraday_'+slot,'aluminum',[[45,24,4],[72,36,4],[63,33,4],[36,19,2]][i]);
  }
  sample(ie+'hammer','iron',[18,9,0]);
  sample(ie+'wirecutter','iron',[9,4,0]);
  sample(ie+'wire_electrum','electrum',[4]);
  sample('create:brass_sheet','brass',[9]);
  sample('create:copper_backtank','copper',[108]);
  sample('create:copper_diving_helmet','copper',[45,22,0]);
  sample('create:copper_diving_boots','copper',[36,18,0]);
  const counts={};
  for(const {state} of review({hits},src,stock,built).rows)counts[state]=(counts[state]||0)+1;
  assert.deepEqual(counts,{'base-risk':3,'discount-risk':15,'material-only':12,below:5,covered:2,'no-output':8});
});

function hit(item,required,returned){
  const recipe=ie+'recycling/'+item.split(':')[1];
  return {item,required,recipe,trials:[{matches:true,selected:recipe,returned,tagged:false,damage:0}]};
}
test('probe independently classifies missing, over-cap, shadowed, foreign and partial observations',()=>{
  const a=hit(ie+'steel_scaffolding_standard',1,[[ie+'nugget_steel',2]]);
  const b=hit(ie+'slab_alu_scaffolding_standard',1,[[ie+'nugget_aluminum',1]]);
  const c=hit('create:copper_backtank',1,[['minecraft:copper_ingot',12]]);
  const d=hit(ie+'hammer',1,[['minecraft:diamond',1]]);
  const e=hit('create:whisk',1,[['minecraft:iron_ingot',1]]);
  const f=structuredClone(a); f.trials[0].selected='mod:other';
  const g=structuredClone(a); g.trials[0].tagged=true;
  const {rows,missing,violations,unseenForms}=review({hits:[a,b,c,d,e,f,g]},src,stock,built);
  assert.equal(missing.length,5);
  assert.deepEqual(new Set(violations),new Set([a.item,b.item,c.item]));
  assert.equal(unseenForms.length,13);
  assert.equal(review({hits:[]},src,stock,built).missing.length,7);
  assert.equal(rows[0].withinLimit,true);
  assert.equal(rows[1].withinLimit,false);
  assert.equal(rows[2].withinLimit,false);
  assert.deepEqual(rows.slice(3).map(x=>x.state),['unknown-metal','unknown-source','shadowed','tagged']);
  assert(rows.slice(3).every(x=>!('grains' in x)));
});
test('optional isolated observer records only targeted transactions after discounts and stock use',()=>{
  const lines=[];
  let trade;
  vm.runInNewContext(probe.script(),{ForgeEvents:{onEvent(name,f){
    assert.equal(name,'net.minecraftforge.event.entity.player.TradeWithVillagerEvent');
    trade=f;
  }},console:{info:l=>lines.push(l)}});
  const stack=(id,count)=>({id,getCount:()=>count,isEmpty:()=>!count});
  function emit(a,n,out,m,b='',k=0,marked=null,base=4){
    trade({getAbstractVillager:()=>({getTags:()=>({contains:key=>{
      assert.equal(key,'expedition_bridge.field_resident');if(marked===null)throw Error('unknown');
      return marked;
    }})}),getMerchantOffer:()=>({getBaseCostA:()=>stack(a,base),getCostA:()=>stack(a,n),
      getCostB:()=>stack(b,k),getResult:()=>stack(out,m),getUses:()=>3,getMaxUses:()=>16,
      getDemand:()=>0,getSpecialPriceDiff:()=>n-base,getPriceMultiplier:()=>0.05})});
  }
  const em='minecraft:emerald';
  emit(em,1,ie+'alu_scaffolding_standard',4);
  emit(ie+'wire_aluminum',2,em,1);
  emit(em,1,'create:copper_backtank',1,'minecraft:copper_block',1);
  emit(em,1,'minecraft:carrot',1);
  emit(em,1,'create:copper_backtank',1,'minecraft:dirt',1);
  const text=lines.join('\n'),rows=probe.read(text);
  assert.deepEqual(rows.map(x=>[x.paid,x.firstSlotDelta,x.extra,x.remaining]),[[1,-3,0,13],[2,-2,0,13],[1,-3,1,13]]);
  assert.throws(()=>probe.read(''));
  assert.throws(()=>probe.read(text.replace('"used":3','"used":17')));
  assert.throws(()=>probe.read(text.replace('"paid":1','"paid":0')));
  assert.throws(()=>probe.read(text.replace('"paid":1','"paid":3')),/price differs/);
  assert.deepEqual(rows[0].ifRestocked,{demand:-10,quote:1});
  assert.equal(rows[0].ordinaryWithoutSpecial,4);
  assert.deepEqual(rows[0].ifCatchUp,[
    {missed:1,demand:-16,quote:1,withoutSpecial:4},
    {missed:2,demand:-32,quote:1,withoutSpecial:4}
  ]);
  emit('minecraft:iron_ingot',2,em,1,'',0,false);
  emit(em,3,'minecraft:iron_helmet',1,'',0,true);
  assert.deepEqual(probe.read(lines.join('\n')).map(r=>r.channel),['unknown','unknown','unknown','unmarked','marked']);
  assert.throws(()=>probe.read(text.replace('"unknown"','"injected"')));
  for(const form of ['horizontal','packaged','vertical'])emit(ie+'treated_wood_'+form,2,em,1);
  emit(ie+'treated_wood_horizontal',1,em,1);
  emit(ie+'coal_coke',4,em,1,'',0,false,8);
  emit(ie+'coal_coke',4,em,1,'',0,false,9);
  emit(ie+'coal_coke',1,em,1,'',0,false,2);
  emit(ie+'coke',1,em,1);
  emit(ie+'slab_treated_wood_horizontal',1,em,1);
  const supply=probe.read(lines.join('\n')).slice(5);
  assert.deepEqual(supply.map(r=>r.supply),['within-bound','within-bound','within-bound','review','within-bound','review','other-listing']);
  assert.deepEqual(supply.map(r=>r.minimum),[2,2,2,2,4,5,undefined]);
  for(const row of built.files.values())assert(!row.content.includes('MOZU_QUOTE_'));
});
