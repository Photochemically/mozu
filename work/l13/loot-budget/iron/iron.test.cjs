'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {originals}=require('../../material-bypass-review/processing.cjs');
const {prepare,distribute,retained}=require('../large/allocate.cjs');
const {odds}=require('../budget.cjs');
const {verify}=require('./sources.cjs');
const {settle,tally,route}=require('./model.cjs');
const {calculate,context,observed,validateObservation,countsOf}=require('./analyze.cjs');
const report=require('./results.json'),previous=require('../large/results.json');
const ctx=context(),{source,offers,yields}=ctx;
const bucket='minecraft:bucket';
const item=(id,count=1)=>({id:'minecraft:'+id,count});
const site=(key,...stacks)=>({key,table:'test',stacks});
const budget=points=>({index:4,gates:Object.fromEntries(odds.map(k=>[k,1])),units:points*36});
function evaluate(...stacks) {
  const sample=prepare([site('a',...stacks)],offers.prior,'same');
  return settle(tally(sample,null,yields),[0],source);
}

test('nuggets pool across sites once, remainder does not pay fuel or grant steel',()=>{
  const sample=prepare([site('a',item('iron_nugget',8)),site('b',item('iron_nugget',2))],offers.prior,'n');
  const rows=tally(sample,null,yields);
  assert.equal(settle(rows,[0],source).steel,0);
  assert.deepEqual(settle(rows,[1,0],source),{loose:10/9,smeltOnly:1,halfGear:1,fullGear:1,
    bucketIron:0,steel:1,leftover:1,cokeGain:3,charcoalGain:-2});
  assert.equal(evaluate(item('iron_block')).steel,9);
});

test('one salvage route per object, half loss rounds per object, no second credit for debris',()=>{
  const r=evaluate(item('iron_axe',2),item('chainmail_chestplate',3),item('ancient_debris',12));
  assert.deepEqual([r.loose,r.smeltOnly,r.halfGear,r.fullGear,r.steel,r.leftover],[0,0,2,6,6,3]);
  assert.equal(evaluate(item('iron_horse_armor')).steel,6);
  assert.equal(evaluate(item('iron_shovel',9)).halfGear,1);
  assert.equal(evaluate(item('bucket',2)).fullGear,0);
  assert.equal(evaluate(item('bucket',2)).steel,6);
});

test('revisiting or sharing a container does not multiply iron or steel',()=>{
  const sample=prepare([site('a',item('iron_ingot',3)),site('b',item('bucket'))],offers.prior,'visit');
  const rows=tally(sample,null,yields);
  assert.deepEqual(settle(rows,[1,0,1,0],source),settle(rows,[0,1],source));
  assert.throws(()=>settle(rows,[0,2],source),/Unknown site/);
});

test('iron, recovered material and fuel charged at most once, prior prices stay intact',()=>{
  for(const [mode,b,p,q] of [['prior',2,4,32],['bucketReserve',12,4,32],['precharge',21,7,56]]) {
    const price=offers[mode].economic;
    assert.deepEqual([price(bucket),price('minecraft:iron_ingot'),price('minecraft:iron_chestplate')],[b,p,q]);
    assert.equal(price('minecraft:iron_nugget')*36,4*p);
    assert.equal(price('minecraft:chainmail_chestplate'),5);
    assert.equal(price('minecraft:ancient_debris'),offers.prior.economic('minecraft:ancient_debris'));
  }
  assert(!offers.prior.recovered.has(bucket));
});

test('optional utility slot uses a real stack, unchanged metadata and only the remaining budget',()=>{
  const stack={...item('bucket',2),note:'stay-on-original'};
  const sites=[site('b',stack),site('a',item('bucket'),item('bread'))];
  const allocate=rows=>{
    const s=prepare(rows,offers.bucketReserve,'fixed');
    const r=distribute(s,budget(12),true,bucket);
    assert.equal(r.spent,12);
    const out=retained(s,r);
    assert.equal(out.flatMap(x=>x.stacks).filter(x=>x?.id===bucket).length,1);
    assert.equal(out[0].stacks[1].id,'minecraft:bread');
    assert.equal(distribute(s,budget(11),true,bucket).spent,0);
    return out;
  };
  assert.deepEqual(allocate(sites),allocate([...sites].reverse()));
  assert.equal(stack.count,2);
  const one=prepare([site('a',stack)],offers.bucketReserve,'meta');
  assert.deepEqual(retained(one,distribute(one,budget(12),true,bucket))[0].stacks[0],{...stack,count:1});
  const missing=prepare([site('x',item('bread'))],offers.bucketReserve,'x');
  assert.deepEqual(distribute(missing,budget(12),true,bucket),distribute(missing,budget(12)));
});

test('utility cannot bypass diamond limits or displace the only high-tier reward',()=>{
  const s=prepare([site('a',item('netherite_ingot'),item('bucket'),item('diamond'))],offers.bucketReserve,'g');
  const r=distribute(s,budget(40),true,bucket);
  assert.deepEqual(r.kept,[[1,0,0]]);
  for(const id of ['minecraft:netherite_ingot','minecraft:diamond'])
    assert.throws(()=>distribute(s,budget(40),true,id),/Invalid utility/);
});

test('observations select unique shared positions and cannot change the whole roll',()=>{
  const tables={'dungeons_arise:chests/shiraz_palace/shiraz_palace_library':3,
    'dungeons_arise:chests/shiraz_palace/shiraz_palace_towers':2};
  const [a,b]=Object.keys(tables),row={structure:'dungeons_arise:shiraz_palace',tier:3,tables};
  const order=route([{table:a},{table:b},{table:a}],'field',{[a]:2});
  assert.deepEqual(order.sort(),[0,2]);
  const read=opened=>observed({...row,opened},ctx).scenarios[0];
  const zero=read({}),few=read({[a]:1,[b]:1}),all=read(tables);
  for(const name of ['prior','bucketReserve','precharge','utilityFirst']) {
    const [z,f,t]=[zero,few,all].map(x=>x.tiers[0][name]);
    assert.equal(z.steel,0);
    assert.equal(z.wholeSpent,f.wholeSpent);
    assert.equal(f.wholeSpent,t.wholeSpent);
    assert.equal(f.wholeSteel,t.steel);
    assert(f.steel<=t.steel);
  }
  for(const extra of [{opened:{[a]:4}},{tier:0},{structure:'other'},{extra:'unexpected'},
    {tables:{[a]:1.25}},{tables:{[a]:513}},{tables:{}},{tables:{[a]:2},opened:{[b]:1}}])
    assert.throws(()=>validateObservation({...row,opened:{},...extra}));
});

test('original layouts do not accumulate repaired positions between passes',()=>{
  const towers=require('../../loot-valuation/building/layouts.json').filter(l=>l.structure.endsWith(':bandit_towers'));
  assert.equal(towers.length,10);
  assert.equal(towers.filter(l=>JSON.stringify(countsOf(l,true))!==JSON.stringify(countsOf(l,false))).length,9);
  assert.deepEqual(towers.map(l=>countsOf(l,false)),towers.map(l=>l.tables));
});

test('changed bucket, slag, fuel or powder inputs require a new audit',()=>{
  const atlas=originals();
  verify(atlas,offers.prior);
  for(const [id,bad] of [['minecraft:bucket',{pattern:['###']}],['minecraft:bucket',{conditions:[{}]}],
    ['immersiveengineering:arcfurnace/dust_steel',{slag:{tag:'forge:slag'}}],
    ['immersiveengineering:blastfurnace/fuel_coke',{time:2400}],
    ['create:crushing/blaze_rod',{results:[item('blaze_powder',6)]}]]) {
    const recipes=new Map(atlas.recipes);
    recipes.set(id,{...recipes.get(id),...bad});
    assert.throws(()=>verify({...atlas,recipes},offers.prior));
  }
});

test('paired prior agrees with the published allocation across variants, tiers and tag sets',()=>{
  assert.equal(report.trials,previous.trials);
  assert.deepEqual(report.scenarios.map(s=>s.buildings.length),[3,1]);
  for(const [i,s] of report.scenarios.entries())for(const b of s.buildings) {
    const match=previous.scenarios[i].buildings.find(x=>x.name===b.structure && x.repair===b.repaired);
    assert.deepEqual(b.sites,match.refs);
    for(const [j,t] of b.tiers.entries()) {
      assert.deepEqual(t.prior.wholeSpent,match.tiers[j].meanSpent);
      assert.deepEqual(t.prior.wholeEmptied,match.tiers[j].meanEmptied);
      for(const r of [t.prior,t.precharge,t.bucketReserve,t.utilityFirst].filter(Boolean)) {
        assert(r.wholeSpent[1]<=t.cap);
        assert(r.halfGear[1]<=r.fullGear[1] && r.fullGear[1]<=r.steel[1]);
      }
      if(t.utilityFirst) {
        assert.deepEqual(t.utilityFirst.anyBucket,[1,1]);
        assert(t.utilityFirst.steel[1]<t.prior.steel[0]);
        assert.equal(t.utilityFirst.wholeEmptied[1],0);
      }
    }
  }
});

test('locked originals reproduce the published paired replay',()=>assert.deepEqual(calculate(ctx),report));
