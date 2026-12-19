'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {describe,annotate,quote,selectRarity,policy}=require('./model.cjs');
const {prepare,distribute}=require('../large/allocate.cjs');
const {sampler,random}=require('../large/draw.cjs');
const {pricing}=require('../large/pricing.cjs');
const {inputs}=require('../stages.cjs');
const {tableLoader}=require('../../loot-valuation/sources.cjs');
const {calculate}=require('./analyze.cjs');
const data=require('./results.json');
const prices=pricing(),raw=tableLoader(),map=inputs()[0],tag=describe(raw);
const book='minecraft:book',sword='minecraft:iron_sword';
const staff=(id,affix,roll,level=30)=>({id,count:1,state:{enchant:{level,treasure:true},affix,roll}});
const tier=n=>({units:1000*36,index:n-1,gates:{gear:1,growth:1,apex:1,artifact:1},bookLimit:policy.bookLimit[n-1]});

test('the metadata observer leaves original draws and the loot RNG in sync',()=>{
  const left=sampler(map),right=sampler(map,tag);
  const a=random('compare'),b=random('compare');
  for(const s of require('../../loot-gear-review/results.json').structures)for(const {table} of s.tables) {
    for(let i=0;i<4;i++)assert.deepEqual(left(table)(a),right(table)(b).map(({id,count})=>({id,count})));
  }
  assert.equal(a(),b());
});
test('real cells recover both conditional probabilities, and failure retains the item',()=>{
  const id='dungeons_arise:chests/plague_asylum/plague_asylum_cells',pool=map.get(id).pools[0];
  const values=pool.entries.filter(e=>e.flags?.includes('conditional_enchantment')).map(e=>{
    const meta=tag({...e,weight:1,chance:1},id,0,pool);
    const stack={id:e.name,count:1,meta};
    const miss=annotate(stack,()=>.95);
    assert.equal(miss.id,e.name);
    assert.equal(miss.state.enchant,null);
    assert.equal(miss.state.affix,null);
    const hit=annotate(stack,()=>0);
    assert.equal(hit.state.affix,'common');
    assert.equal(hit.state.enchant.level,meta.enchant.levels[0]);
    return meta.enchant.chance;
  });
  assert.deepEqual(values,[.6,.4]);
});
test('the palace resets count only when converting a pre-counted book, not a later set_count',()=>{
  for(const suffix of ['rooms','supply','gardens']) {
    const id='dungeons_arise:chests/shiraz_palace/shiraz_palace_'+suffix;
    const p=map.get(id).pools.find(p=>p.entries.some(e=>e.name===book && e.functions?.length===2));
    const e=p.entries.find(e=>e.name===book && e.functions?.length===2);
    const meta=tag(e,id,0,p);
    const out=annotate({id:book,count:2,meta},()=>0);
    assert.equal(out.count,suffix==='rooms'?1:2);
    assert.equal(out.state.affix,null);
    assert.equal(out.state.roll,null);
  }
});
test('rarity boundaries at luck zero exclude zero-weight ancient',()=>{
  assert.deepEqual([0,.399,.40,.72,.87,.96,.99999].map(selectRarity),
    ['common','common','uncommon','rare','epic','mythic','mythic']);
  assert.throws(()=>selectRarity(1));
});
test('rarity and probability gates both apply without reroll or promotion',()=>{
  const a=staff(sword,'mythic',.01);
  for(let t=1;t<=4;t++)assert.equal(quote(a,t,prices).quality,null);
  assert.equal(quote(a,5,prices).quality,'mythic');
  assert.equal(quote(staff(sword,'epic',.01),4,prices).quality,'epic');
  assert.equal(quote(staff(sword,'common',.17),2,prices).quality,null);
  assert.equal(quote(staff(sword,'common',.14),2,prices).quality,'common');
  assert.equal(quote(staff(sword,'common',0),1,prices).quality,null);
  assert.equal(quote(staff(sword,null,.6),5,prices).quality,null);
  assert.throws(()=>quote(staff(sword,'ancient',.12),5,prices));
});
test('enchantment request cap, treasure flag and random books are independent',()=>{
  const a=staff(sword,null,.9,39);
  for(let t=1;t<=5;t++)assert.deepEqual(quote(a,t,prices).request,
    {level:[8,16,24,30,39][t-1],treasure:t>=3});
  assert.equal(quote(staff(sword,null,.9,1),4,prices).request.level,1);
  const b={id:book,count:1,state:{enchant:{random:true},affix:null,roll:null}};
  assert.equal(quote(b,2,prices).unit,1);
  assert.equal(quote(b,3,prices).unit,9);
  assert.throws(()=>quote(a,0,prices));
  assert.throws(()=>quote(a,6,prices));
});
test('gear uses the more valuable route, not cumulative gear plus dismantling',()=>{
  const a=staff('minecraft:netherite_helmet','mythic',.02);
  const p=quote(a,5,prices);
  assert.equal(p.unit,Math.max(90,56+7+3+30));
  assert.equal(p.extra,6);
  assert.equal(quote(staff('minecraft:diamond_chestplate','common',.01),5,prices).extra,0);
});
test('a premium on an unmanaged chestplate is charged once and rejected when unaffordable',()=>{
  const s=staff('minecraft:chainmail_chestplate','epic',.05);
  const sites=[{key:'one',table:'t',stacks:[s]}];
  const sample=prepare(sites,prices,'item',x=>quote(x,4,prices).unit);
  const unit=quote(s,4,prices).unit;
  assert.equal(distribute(sample,{...tier(4),units:36*unit-1}).spent,0);
  assert.equal(distribute(sample,tier(4)).spent,unit);
  for(const price of [1,NaN,Infinity,5.001])assert.throws(()=>prepare(sites,prices,'item',()=>price));
});
test('a shared book cap covers duplicate stacks and empty-site priority but not plain books',()=>{
  const sites=['a','b','c'].map(key=>({key,table:'t',stacks:[{id:book,count:2,bonus:true},{id:book,count:2}]}));
  const simulate=arr=>distribute(prepare(arr,prices,'book',x=>x.bonus?2:1),tier(1));
  const r=simulate(sites);
  assert.deepEqual(r,simulate(sites.slice().reverse()));
  assert.equal(r.kept.reduce((n,q)=>n+q[0],0),1);
  assert.equal(r.kept.reduce((n,q)=>n+q[1],0),6);
  assert.equal(r.spent,8);
  const alone=sites.map(x=>({...x,stacks:x.stacks.slice(0,1)}));
  assert.equal(simulate(alone).spent,2);
});
test('three buildings, two tag scenarios, no double charging and no over-budget results',()=>{
  assert.deepEqual(data.scenarios[0].buildings.map(x=>x.layouts),[1,10,14]);
  assert.deepEqual(data.scenarios[1].buildings.map(x=>x.structure),['shiraz_palace','plague_asylum']);
  for(const s of data.scenarios)for(const b of s.buildings)for(const t of b.tiers) {
    const a=t.after;
    assert.equal(a.overBudget[1],0);
    assert(a.spent[1]<=t.cap && a.qualityIncrement[1]<=a.spent[1]);
    assert(a.enchantedBooks[1]<=policy.bookLimit[t.tier-1]);
    if(t.tier<=2)assert.equal(a.treasureRequests[1],0);
    if(t.tier<4)assert.equal(a.epicOrBetter[1],0);
    if(t.tier<5)assert.equal(a.mythic[1],0);
    if(t.tier===1)assert.equal(a.converted[1],0);
  }
});
test('all shared-budget replays reproduce the checked-in results',()=>{
  assert.deepEqual(calculate(),data);
});
