'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs');
const {derive,target}=require('./derive.cjs');
const {encode}=require('../analyze.cjs');
const v1=require(target);
test('pinned rates reproduce both tag scenarios and all signed table types',()=>{
  const calculated=derive();
  assert.deepEqual(v1,calculated);
  assert.equal(fs.readFileSync(target,'utf8').replaceAll('\r',''),encode(calculated));
  assert.equal(Object.keys(v1.items).length,81);
  assert.equal(Object.keys(v1.tables).length,14);
  assert.equal(Object.values(v1.tables).filter(v=>v.priority).length,3);
  for(const [root,row] of Object.entries(v1.tables)) {
    assert.match(root,/^dungeons_arise:chests\/(bandit_towers|shiraz_palace)\/\1_[a-z]+$/);
    for(const rate of Object.values(row.hit))assert(rate>=0 && rate<=1);
  }
});
test('nuggets, gear recovery and convertible growth sources keep exact prices',()=>{
  const get=name=>v1.items['minecraft:'+name];
  assert.equal(get('iron_nugget').cost,16);
  assert.equal(get('gold_nugget').cost,24);
  for(const name of ['iron','gold'])assert.equal(get(name+'_nugget').cost*9,get(name+'_ingot').cost);
  assert.equal(get('diamond_chestplate').salvage,8);
  assert.equal(get('diamond_chestplate').cost,get('diamond').cost*8);
  assert.equal(v1.items['silentgear:crimson_steel_dust'].group,'growth');
  for(const id of ['map','filled_map','bread','torch'])assert.equal(get(id),undefined);
  assert.equal(v1.items['apotheosis:gem'],undefined);
});
test('pilot is opt-in and the historical gem pack is unchanged',()=>{
  const cfg=require('./pilot-pack/data/expedition_bridge/expedition_tech/settlement.json');
  assert.deepEqual(cfg,{schema:1,share_percent:15});
  assert.deepEqual(cfg,require('../first-open/pilot-pack/data/expedition_bridge/expedition_tech/gems.json'));
  assert(!fs.existsSync(require('node:path').resolve(__dirname,
    '../../bridge/src/main/resources/data/expedition_bridge/expedition_tech/settlement.json')));
});
