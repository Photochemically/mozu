'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const {release}=require('./asset-history.cjs');
const old=release(45), live=release(46);
const key='kubejs/data/expedition/expedition_exchange/roster.json';
test('turning off squad maintenance restores 0.45 exactly, including field and plant modules',()=>{
  assert.deepEqual(release(46,{set_service:false}).files,old.files);
  const changed=[...new Set([...live.files.keys(),...old.files.keys()])].filter(k=>
    !old.files.has(k)||!live.files.has(k)||!Buffer.from(live.files.get(k).content).equals(Buffer.from(old.files.get(k).content)));
  assert.deepEqual(changed.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',key]);
  assert.deepEqual(live.recipes,old.recipes);
  assert.deepEqual(live.materials,old.materials);
});
test('equipment review works without reconnaissance and leaves four sets of supply rules alone',()=>{
  const noField=release(46,{field_survey:false});
  assert(noField.files.has(key));
  assert(!noField.files.has(key.replace('roster','surveys')));
  for(const id of ['service','relics','materials','weaves']){
    const file=key.replace('roster',id);
    assert.deepEqual(noField.files.get(file).content,old.files.get(file).content);
  }
});
test('JEI describes the actual thresholds and both sorts of inventory requests',()=>{
  assert.equal(live.jeiInfo.size-old.jeiInfo.size,1);
  const data=JSON.parse(live.files.get(key).content);
  assert.deepEqual(data,{schema:1,low:20,critical:5});
  const note=live.jeiInfo.get('minecraft:anvil').lines.join(' ');
  for(const hint of ['/mozu service set','/mozu service set mix','/mozu service watch on','/mozu service watch off',
        data.low+'%',data.critical+'%','副手','最后一枚','品质'])assert(note.includes(hint),hint);
});
test('ordinary stock and the six-slot bill share existing per-part rates and visit bounds',()=>{
  const spec=JSON.parse(live.files.get(key.replace('roster','service')).content);
  const multi=JSON.parse(live.files.get(key.replace('roster','relics')).content);
  const ids=spec.service.flatMap(row=>row.targets);
  assert.equal(new Set(ids).size,14);
  assert.equal(multi.sets.length,3);
  const steel=spec.service.find(row=>row.material==='immersiveengineering:component_steel');
  assert.deepEqual([steel.targets.length,steel.percent,steel.cap,steel.levels,steel.limit],[4,35,192,2,2]);
  for(const r of [...spec.service,...multi.sets]){
    assert(r.limit*r.levels<40 && r.cap>=1);
    assert(!Object.hasOwn(r,'grade'));
  }
});
