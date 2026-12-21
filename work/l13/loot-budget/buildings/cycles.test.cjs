'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {summary,transition}=require('./cycles.cjs');
const {openJar}=require('../../loot-valuation/sources.cjs');
const data=require('./fluids.json');
const r=(step,route,before,after,previous)=>({host:'minecraft:overworld',step,route,before,after,...(previous?{previous}:{})});
const sample=(...rows)=>({rows,limited:false});
const oven=()=>sample(r('COKE','COAL',0,500),r('COKE','COAL',500,1000,1),r('CAN','OIL',1000,0,2));
const loop=()=>sample(r('EMPTY','HONEY',0,250),r('FILL','HONEY',250,0,1));

test('对照本机锁定的焦炉配方、桶、瓶装双向配方',()=>{
  const create=openJar('create-1.'),ie=openJar('ImmersiveEngineering');
  assert.equal(create.sha256,data.locked.create);assert.equal(ie.sha256,data.locked.immersiveengineering);
  for(const [name,route] of [['coke','COAL'],['coke_block','BLOCK'],['charcoal','LOG']]){
    const c=JSON.parse(ie.read('data/immersiveengineering/recipes/cokeoven/'+name+'.json'));
    assert.equal(summary(sample(r('COKE',route,0,c.creosote))).oilMb,c.creosote);
  }
  const wood=JSON.parse(create.read('data/create/recipes/filling/compat/immersiveengineering/treated_wood_in_spout.json'));
  assert.deepEqual(wood.ingredients,[{tag:'minecraft:planks'},{amount:125,fluidTag:'forge:creosote'}]);
  assert.equal(wood.results[0].item,'immersiveengineering:treated_wood_horizontal');
  for(const name of ['honey_bucket','chocolate_bucket'])assert(create.read('assets/create/models/item/'+name+'.json'));
  for(const name of ['coal_coke','coke','creosote_bucket','plantoil_bucket','ethanol_bucket','biodiesel_bucket'])assert(ie.read('assets/immersiveengineering/models/item/'+name+'.json'));
  for(const [name,route,fluid] of [['honey_bottle','HONEY','create:honey'],['builders_tea','TEA','create:tea']]){
    const recipe=p=>JSON.parse(create.read('data/create/recipes/'+p+'/'+name+'.json'));
    const a=recipe('emptying'),b=recipe('filling');
    assert.equal(a.results[1].fluid,fluid);
    assert.equal(a.results[0].item,'minecraft:glass_bottle');
    assert.equal(a.results[0].item,b.ingredients[0].item);
    assert.equal(a.ingredients[0].item,b.results[0].item);
    if(route==='TEA')assert.equal(b.ingredients[1].fluid,fluid);
    else assert.equal(b.ingredients[1].fluidTag,'forge:honey');
    const s=summary(sample(r('EMPTY',route,0,a.results[1].amount),r('FILL',route,b.ingredients[1].amount,0,1)));
    assert.equal(s.linked[route],1);
  }
});
test('同刻产油并装桶分开计算，计入桶内的油只占副产物原有份额',()=>{
  const s=summary(oven());
  assert.equal(s.coalCans,1);assert.equal(s.oilMb,1000);assert.equal(s.spent.bucket,1);
  for(const p of s.sensitivity){
    assert.equal(p.input36,144);assert.equal(p.solid36+p.oil36,p.input36);assert.equal(p.ofOilInCans36,p.oil36);
  }
  assert.equal(s.sensitivity[1].ofOilInCans36,72);
});
test('旧存量、混合来源、断开的余液不冒认成新煤炭产油',()=>{
  const j=oven();assert.equal(summary(j,1).coalCans,0);
  delete j.rows[1].previous;assert.equal(summary(j).coalCans,0);
  const mixed=sample(r('COKE','LOG',0,250),r('COKE','LOG',250,500,1),r('COKE','COAL',500,1000,2),r('CAN','OIL',1000,0,3));
  const x=summary(mixed);assert.equal(x.otherCans,1);assert.equal(x.sensitivity[2].ofOilInCans36,0);
});
test('返空和用空独立，单看液量相同不证明回灌',()=>{
  const j=loop(),s=summary(j);assert.equal(s.returned.bottle,1);assert.equal(s.spent.bottle,1);
  assert.equal(s.linked.HONEY,1);assert.equal(summary(j,1).unlinked,1);
  delete j.rows[1].previous;assert.deepEqual(summary(j).linked,{});
  for(const k of ['LAVA','WATER','OIL','PLANT','ETHANOL','DIESEL','CHOCOLATE','SYRUP']){
    const a=summary(sample(r('EMPTY',k,0,1000),r('FILL',k,1000,0,1)));
    assert.equal(a.linked[k],1);assert.equal(a.returned.bucket,1);assert.equal(a.spent.bucket,1);
    assert.equal(a.sensitivity[2].input36,0);
  }
});
test('拒绝跨维、跨液体、重复使用同一份液体和非法字段',()=>{
  for(const patch of [{previous:2},{previous:0},{previous:null},{host:'minecraft:the_end'},{route:'TEA'},
      {route:'toString'},{step:'CAN'},{before:125},{after:1},{after:-1},{value:10}]){
    const j=loop();Object.assign(j.rows[1],patch);assert.throws(()=>summary(j));
  }
  const j=loop();j.rows.push(j.rows[1]);assert.throws(()=>summary(j));
  assert.throws(()=>summary(sample(r('COKE','COAL',0,500),r('FILL','OIL',1000,0,1))));
  assert.throws(()=>summary(sample(r('EMPTY','HONEY',250,500),r('FILL','HONEY',500,250,1))));
});
test('截断标记不可抹除，暂停期间历史不可改写',()=>{
  const a={liquidJournal:loop()},b=structuredClone(a);transition(a,b);
  delete b.liquidJournal.rows[1].previous;
  assert.throws(()=>transition(a,b));assert.throws(()=>transition(a,{}));
  a.liquidJournal.limited=true;assert.throws(()=>summary(a.liquidJournal));
  const j=sample(...Array(2048).fill(r('COKE','COAL',0,500)));j.limited=true;
  assert(summary(j).limited);j.rows.push(j.rows[0]);assert.throws(()=>summary(j));
});

test('一桶杂酚油恰好八块木板，不将防腐木折算重复计入焦炉或战利品',()=>{
  const j=sample(r('EMPTY','OIL',0,1000));
  for(let i=1;i<=8;i++){
    j.rows.push(r('TREAT','OAK',1125-i*125,1000-i*125,i));
    const s=summary(j);assert.equal(s.usedOilBuckets,i===8?1:0);
    assert.equal(s.linkedPlanks,i);assert.equal(s.woodEstimate[1].forLinked36,18*i);
    assert.equal(s.spent.bucket,0);assert.equal(s.sensitivity[1].input36,0);
  }
  assert.equal(summary(j,1).linkedPlanks,0);
  assert.equal(summary(j,5).usedOilBuckets,0);
  j.rows.push(r('TREAT','OAK',125,0,8));assert.throws(()=>summary(j));
});
test('一桶蜂蜜只允许四瓶，混入不明余液时不能接着认领',()=>{
  const j=sample(r('EMPTY','SYRUP',0,1000));
  for(let i=1;i<=4;i++)j.rows.push(r('FILL','HONEY',1250-i*250,1000-i*250,i));
  const s=summary(j);assert.equal(s.honeyBuckets,1);assert.equal(s.honeyBottles,4);
  assert.equal(s.returned.bucket,1);assert.equal(s.spent.bottle,4);
  assert.deepEqual(s.linked,{});
  j.rows[0].route='CHOCOLATE';assert.throws(()=>summary(j));
  j.rows[0].route='SYRUP';delete j.rows[1].previous;assert.throws(()=>summary(j));
});
