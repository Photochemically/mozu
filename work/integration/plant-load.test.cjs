'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const old=release(42), current=release(43);
const mod=current.modules.find(x=>x.id==='plant_load');

test('load guide is removable without changing machines, recipes or player rewards',()=>{
  assert.deepEqual(release(43,{plant_load:false}).files,old.files);
  assert.deepEqual(current.recipes,old.recipes);
  const changed=[...current.files.keys()].filter(k=>!old.files.has(k)||
    !Buffer.from(old.files.get(k).content).equals(Buffer.from(current.files.get(k).content)));
  assert.deepEqual(changed.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js']);
});
test('grid and cooperation notes use distinct real IE items and preserve the old quick start',()=>{
  const s=require('./economy.cjs').sources();
  const ie=archive(path.join(process.env.MOZU_MODS_DIR,s.files.find(n=>n.startsWith('ImmersiveEngineering-'))));
  assert.equal(current.jeiInfo.size-old.jeiInfo.size,3);
  for(const id of Object.keys(mod.jeiInfo)){
    assert(!old.jeiInfo.has(id));
    assert(ie.names.includes('assets/immersiveengineering/models/item/'+id.split(':')[1]+'.json'));
  }
  const notes=Object.values(mod.jeiInfo).flat().join(' ');
  for(const cmd of ['grid 512 192 320','watch','start','status','clear','pair 队友名'])
    assert(notes.includes('/mozu plants '+cmd));
  for(const term of ['自收','试抽不计','主动抽液','只取消本人','请勿相加'])assert(notes.includes(term));
});
