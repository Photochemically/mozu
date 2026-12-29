'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const s=require('./economy.cjs').sources();
const ie=archive(path.join(process.env.MOZU_MODS_DIR,s.files.find(n=>n.startsWith('ImmersiveEngineering-'))));
const previous=release(41), built=release(42);
const m=built.modules.find(x=>x.id==='plant_flow');

test('flow adds advice only and is independently removable from the guide',()=>{
  assert.deepEqual(release(42,{plant_flow:false}).files,previous.files);
  assert.deepEqual(built.recipes,previous.recipes);
  assert.equal(Object.keys(m.jeiInfo).length,4);
  assert.equal(built.jeiInfo.size-previous.jeiInfo.size,4);
  for(const [id,lines] of Object.entries(m.jeiInfo)){
    assert.ok(!previous.jeiInfo.has(id));
    assert.ok(ie.names.includes('assets/immersiveengineering/models/item/'+id.split(':')[1]+'.json'));
    assert.ok(lines.every(x=>typeof x==='string'&&x.length>0));
  }
});
test('plant flow guide offers working default commands and buffer accounting',()=>{
  const text=Object.values(m.jeiInfo).flat().join(' ');
  for(const cmd of ['watch','start','flow 2 1024 16 10','flow 8 2048 32 90','recycle 4 2048'])
    assert.ok(text.includes('/mozu plants '+cmd));
  for(const term of ['拒收','实收','接头','泵费','主料实扣'])assert.ok(text.includes(term));
  for(const key of Object.keys(m.tooltips))assert.ok(Object.hasOwn(m.jeiInfo,key));
  const read=id=>JSON.parse(ie.read('data/immersiveengineering/recipes/'+id+'.json'));
  const oils=['hemp','wheat','beetroot','pumpkin','melon'].map(k=>read('squeezer/'+k+'_seeds').fluid.amount);
  const sugars=['sugar_cane','apple','beetroot','potato','melon_slice','glow_berries','sweet_berries','honey']
    .map(k=>read('fermenter/'+k).fluid.amount);
  assert.deepEqual(oils,[120,80,60,40,20]);
  assert.deepEqual(sugars,[80,80,40,80,20,100,50,250]);
  const debit=Math.floor(10000/read('generator_fuel/biodiesel').burnTime);
  const first=Math.ceil(debit/16);
  const starts=oils.flatMap(a=>sugars.map(b=>
    (Math.ceil(first*8/a)+Math.ceil(first*8/b))*6400+first*read('refinery/biodiesel').energy));
  assert.equal(starts.filter(n=>n>16000).length,12);
  assert.equal(Math.max(...starts),25840);
  assert.equal(read('refinery/biodiesel').result.amount,16);
});
