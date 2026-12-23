'use strict';
const assert=require('node:assert/strict');
const {test}=require('node:test');
const {generate,file}=require('./reserve-loot.cjs');
const data=require(file);
test('both tag resolutions and all reserve WDA roots reproduce from locked sources',()=>{
  assert.deepEqual(generate(),data);
  assert.equal(data.installed,false);
  assert.equal(data.runtimeVerified,false);
  assert.equal(Object.keys(data.maps).length,10);
  const ids=Object.values(data.maps).flatMap(Object.keys);
  assert.equal(ids.length,37);
  assert.equal(new Set(ids).size,37);
  assert.deepEqual(data.sources,{runtimeDictionary:98,economicModel:80,proposal:25});
  assert.equal(data.proposed36['minecraft:rose_bush'],3);
  assert.equal(data.proposed36['minecraft:skeleton_skull'],288);
});
test('individual table risk never assumes all reachable containers generated',()=>{
  for(const table of Object.values(data.maps).flatMap(Object.values)){
    assert.equal(table.expectedBasePoints.length,2);
    assert.ok(table.expectedBasePoints.every(n=>n>0));
    assert.equal(table.hitByClass.length,2);
    for(const row of table.hitByClass)for(const p of Object.values(row))assert.ok(p>=0&&p<=1);
    assert.ok(table.proposed.every(id=>data.proposed36[id]>0));
  }
  const treasure=data.maps['dungeons_arise:foundry']['dungeons_arise:chests/foundry/foundry_treasure'];
  assert.ok(treasure.rareOrRestricted.includes('minecraft:netherite_ingot'));
  assert.ok(treasure.expectedBasePoints.every(n=>n>800));
  assert.ok(treasure.hitByClass.every(r=>r.apex>0&&r.apex<=1));
});
