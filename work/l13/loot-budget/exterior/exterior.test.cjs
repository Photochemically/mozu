'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {generate,results,resource}=require('./build.cjs');
const {verify,compare}=require('./verify.cjs');
const {rules,report}=generate();
const vanilla='minecraft:chests/',city='expedition:city_wrappers/minecraft/chests/';
const row=id=>report.rows.find(x=>x.id===id);
test('full regeneration from originals matches both committed artifacts',()=>{
  assert.deepEqual(rules,require(resource));assert.deepEqual(report,require(results));
  assert.equal(Object.keys(rules.unit36).length,264);
  assert.equal(Object.keys(report.provisional).length,69);
  assert(Object.values(rules.unit36).every(x=>Number.isSafeInteger(x)&&x>0));
});
test('pinned three-dimension equipment and protected personal finds have positive base prices',()=>{
  const jar=require('../../loot-valuation/sources.cjs').openJar('Apotheosis-');
  const hosts=new Set(['minecraft:overworld','minecraft:the_nether','minecraft:the_end']);
  const entries=jar.names.filter(p=>p.startsWith('data/apotheosis/affix_loot_entries/')&&p.endsWith('.json'))
    .map(p=>JSON.parse(jar.read(p))).filter(row=>row.dimensions.some(dim=>hosts.has(dim)));
  const ids=new Set(entries.map(e=>e.stack.item));
  assert.equal(entries.length,65);assert.equal(ids.size,41);
  const settlement=require('../../bridge/src/main/resources/b4/settlement-v1.json').items;
  const tiers=require('../../bridge/src/main/resources/b4/tiers-v1.json').items;
  for(const id of ids){
    const row=settlement[id]??tiers[id];
    assert((rules.unit36[id]??(row?.group==='other'?0:row?.cost))>0,id);
  }
  assert.deepEqual(['boots','helmet','leggings','chestplate'].map(s=>rules.unit36['minecraft:chainmail_'+s]),
    [108,108,144,180]);
  const rates=rules.unit36;
  assert.equal(rates['minecraft:shield'],198);assert.equal(rates['minecraft:turtle_helmet'],360);
  assert.deepEqual(['enigmatic_eye','ichor_bottle','astral_fruit'].map(n=>rates['enigmaticlegacy:'+n]),[72,144,864]);
});
test('41 vanilla, 2 native city and 35 actual wrappers without standalone bonus billing',()=>{
  for(const [p,n] of [[vanilla,41],['lostcities:chests/',2],['expedition:city_wrappers/',35]])
    assert.equal(Object.keys(rules.roots).filter(k=>k.startsWith(p)).length,n);
  for(const x of ['expedition:city_bonus','expedition:rail_bonus',vanilla+'jungle_temple_dispenser',vanilla+'spawn_bonus_chest'])
    assert(!rules.roots[x]);
  assert.equal(row(city+'spawn_bonus_chest').profile,'city');
  assert.equal(row('expedition:city_wrappers/lostcities/chests/raildungeonchest').profile,'rail');
});
test('all 17 former gaps in seven independent sample roots are now included once',()=>{
  assert.equal(report.baselines.length,7);
  assert.equal(report.baselines.reduce((n,v)=>n+v.newItems,0),17);
  assert.equal(row(vanilla+'bastion_treasure').scenarios[0].mean,363.036871);
  assert.equal(row(vanilla+'abandoned_mineshaft').scenarios[0].mean,61.858767);
  for(const r of report.baselines)if(!r.newItems)assert.equal(r.before,r.completeBase);
});
test('overworld wrapper keeps child astral roll and its own ceiling, no End dimension inferred',()=>{
  const a=row(city+'end_city_treasure'),b=row(vanilla+'end_city_treasure');
  assert.deepEqual(a.scenarios[0].watch,b.scenarios[0].watch);
  assert.equal(a.scenarios[0].watch[0].chance,0.29146);
  assert(a.limit<b.limit);
  assert.deepEqual(rules.roots[a.id].hosts,['minecraft:overworld']);
  assert.deepEqual(rules.roots[b.id].hosts,['minecraft:the_end']);
});
test('ship map naming retains map price, supply uncertainty stays in both contexts',()=>{
  assert.equal(rules.unit36['minecraft:map'],rules.unit36['minecraft:filled_map']);
  assert(row(vanilla+'shipwreck_map').scenarios[0].mean>0);
  for(const root of [vanilla,city]) {
    const [low,high]=row(root+'shipwreck_supply').scenarios;
    assert.equal(Math.round(1e6*(high.mean-low.mean)),1200000);
  }
});
function fixture(){
  return {scope:'all_instances',exteriorLoot:[{sample:'ab1',kind:'cart',host:'minecraft:overworld',
    root:vanilla+'abandoned_mineshaft',profile:'field',cap36:84*36,mode:'SURVEY',state:'FINAL',
    access:'no_player',raw36:3600,planned36:3000,protected36:0,held36:3600,wouldRemove:10,removed:0,
    unpriced:1,watch:0,paid36:3400}]};
}
test('actual, survey and undelivered are distinct for a non-player extraction',()=>{
  const f=fixture(),g=Object.values(verify(f).groups)[0];
  assert.equal(g.plannedCut36,600);assert.equal(g.removed,0);assert.equal(g.noPlayer,1);
  assert.equal(g.missingFromSlots36,200);assert.equal(g.unknownItems,1);
  Object.assign(f.exteriorLoot[0],{mode:'SETTLE',held36:3000,paid36:2999,removed:10});
  assert.equal(Object.values(verify(f).groups)[0].removed,10);
});
test('reject duplicate samples, mixed hosts, fake cart types and invented debits',()=>{
  for(const change of [{state:'PENDING'},{state:'HELD'},{kind:'chest'},{host:'minecraft:the_end'},{removed:1},
      {planned36:3400},{paid36:3601},{mode:'SETTLE'},{access:'hopper'},{unknown:1}]) {
    const f=fixture();Object.assign(f.exteriorLoot[0],change);assert.throws(()=>verify(f));
  }
  const f=fixture();f.exteriorLoot.push(f.exteriorLoot[0]);assert.throws(()=>verify(f));
});
test('restart diff rejects record loss and double billing while allowing pending cancellation',()=>{
  const f=fixture(),n=fixture();
  assert.equal(compare(f,n).advanced,0);
  n.exteriorLoot[0].paid36--;assert.throws(()=>compare(f,n));
  n.exteriorLoot=[];assert.throws(()=>compare(f,n));
  const row=f.exteriorLoot[0];for(const k of Object.keys(row).slice(8))delete row[k];row.state='PENDING';
  assert.equal(compare(f,n).missingPending,1);
  assert.equal(compare(f,fixture()).advanced,1);
});

test('unknown item details reconcile, aggregate and never backfill old saves',()=>{
  const f=fixture(),row=f.exteriorLoot[0];
  assert.deepEqual(verify(f).priceGaps,{legacy:1,items:{},remainder:0});
  row.unpriced=5;row.priceGaps={items:{'test:a':3},remainder:2};
  f.exteriorLoot.push({...row,sample:'ab2'});
  assert.deepEqual(verify(f).priceGaps,{legacy:0,items:{'test:a':6},remainder:4});
  const old=structuredClone(f);
  row.priceGaps={items:{'test:b':3},remainder:2};
  assert.throws(()=>compare(old,f));
  for(const items of [{'test:a':2},{'other':3},{'test:a':-2},{'test:bad name':3},
      Object.fromEntries(Array.from({length:17},(_,i)=>['mod:x'+i,1]))]){
    row.priceGaps={items,remainder:2};assert.throws(()=>verify(f));
  }
  row.priceGaps={items:{'test:b':3},remainder:2,tag:'private'};assert.throws(()=>verify(f));
});
