'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const s=require('./economy.cjs').sources();
const ie=archive(path.join(process.env.MOZU_MODS_DIR,s.files.find(n=>n.startsWith('ImmersiveEngineering-'))));
const previous=release(40), built=release(41);
const m=built.modules.find(x=>x.id==='plant_meter');

test('meter adds advice only and is independently removable from the guide',()=>{
  assert.deepEqual(release(41,{plant_meter:false}).files,previous.files);
  assert.deepEqual(built.recipes,previous.recipes);
  assert.equal(Object.keys(m.jeiInfo).length,5);
  assert.equal(built.jeiInfo.size-previous.jeiInfo.size,5);
  for(const [id,lines] of Object.entries(m.jeiInfo)){
    assert.ok(!previous.jeiInfo.has(id));
    assert.ok(ie.names.includes('assets/immersiveengineering/models/item/'+id.split(':')[1]+'.json'));
    assert.ok(lines.every(x=>typeof x==='string'&&x.length>0));
  }
});
test('meter hints refer to the supported native chain and command examples',()=>{
  const text=Object.values(m.jeiInfo).flat().join(' ');
  for(const cmd of ['watch','start','loop 60 512 16000 hemp honey_bottle','run diesel 2'])
    assert.ok(text.includes('/mozu plants '+cmd));
  const read=id=>JSON.parse(ie.read('data/immersiveengineering/recipes/'+id+'.json'));
  assert.equal(read('generator_fuel/biodiesel').burnTime,250);
  const r=read('refinery/biodiesel');
  assert.equal(r.result.amount,16);
  assert.equal(r.energy,80);
  for(const name of ['hemp_seeds','wheat_seeds','beetroot_seeds','pumpkin_seeds','melon_seeds'])
    assert.equal(read('squeezer/'+name).energy,6400);
  for(const name of ['sugar_cane','apple','beetroot','potato','melon_slice','glow_berries','sweet_berries','honey'])
    assert.equal(read('fermenter/'+name).energy,6400);
});
