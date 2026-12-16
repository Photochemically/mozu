'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {wrappers,supplies,directTables}=require('./audit.cjs');
const source=require('../../integration/modules/city_supplies.json').resources;
const pilot=require('./pilot-pack/data/expedition_bridge/expedition_tech/pilot.json');
const evidence=require('./sources.json');
const root='kubejs/data/expedition/loot_tables/';
const ordinary=root+'city_bonus.json';

test('industrial outcome includes pool chance and all competing weights',()=>{
  const actual=wrappers(source);
  assert.deepEqual(actual.counts,{city_bonus:34,rail_bonus:1});
  assert.equal(actual.city.industrialRoll,0.168);
  assert.equal(actual.rail.industrialRoll,0.5);
  assert.deepEqual(actual,evidence.lostCities);
});
test('nested conditions, extra rolls and quality must not be priced as a flat pool',()=>{
  for(const change of [p=>p.rolls++,p=>p.entries[0].quality=1,p=>p.entries[1].conditions=[{}],p=>p.bonus_rolls=1]) {
    const table=structuredClone(source[ordinary]);change(table.pools[0]);
    assert.throws(()=>supplies(table));
  }
});
test('no extra material roll or missing reference in a city wrapper',()=>{
  const key=root+'city_wrappers/lostcities/chests/lostcitychest.json';
  const extra=structuredClone(source);
  extra[key].pools.push(extra[key].pools[1]);
  assert.throws(()=>wrappers(extra));
  delete extra[key];
  assert.throws(()=>wrappers(extra));
});
test('non-block table scan includes nested item entries without inferring runtime injection',()=>{
  const container='data/sample/loot_tables/chests/box.json',block='data/sample/loot_tables/blocks/ore.json';
  const jar={names:[container,block],read:()=>JSON.stringify({pools:[{entries:[{name:'create:cogwheel'}]}]})};
  assert.deepEqual(directTables(jar),{nonBlockTables:1,directNamespaceMentions:[container]});
});
test('five draft tiers use both industrial mods and match the inspected models and maps',()=>{
  assert.deepEqual(Object.keys(pilot.limits).sort(),Object.keys(evidence.maps).sort());
  assert.equal(evidence.models.length,14);
  assert.deepEqual([...new Set(pilot.tiers.flat().map(o=>o.item))].sort(),evidence.models);
  assert.equal(pilot.tiers.length,5);
  for(const tier of pilot.tiers) {
    assert.equal(tier.reduce((w,e)=>w+e.weight,0),100);
    assert.deepEqual([...new Set(tier.map(e=>e.item.split(':')[0]))].sort(),['create','immersiveengineering']);
  }
  assert.equal(Object.values(evidence.maps).reduce((n,m)=>n+m.templates,0),66);
});
