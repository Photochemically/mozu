'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const old=release(43), current=release(44);
const mod=current.modules.find(x=>x.id==='plant_trunk');
test('trunk and stock notes can be disabled without changing processing or rewards',()=>{
  assert.deepEqual(release(44,{plant_trunk:false}).files,old.files);
  assert.deepEqual(current.recipes,old.recipes);
  const changed=[...current.files.keys()].filter(k=>!old.files.has(k)||
    !Buffer.from(old.files.get(k).content).equals(Buffer.from(current.files.get(k).content)));
  assert.deepEqual(changed.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js']);
});
test('industrial hints lead to real IE items and separate stock observations from restoration',()=>{
  const src=require('./economy.cjs').sources();
  const ie=archive(path.join(process.env.MOZU_MODS_DIR,src.files.find(n=>n.startsWith('ImmersiveEngineering-'))));
  assert.equal(current.jeiInfo.size-old.jeiInfo.size,3);
  for(const id of new Set([...Object.keys(mod.jeiInfo),...Object.keys(mod.tooltips)]))
    assert(ie.names.includes('assets/immersiveengineering/models/item/'+id.split(':')[1]+'.json'));
  for(const id of Object.keys(mod.jeiInfo))assert(!old.jeiInfo.has(id));
  const notes=Object.values(mod.jeiInfo).flat().join(' ');
  for(const cmd of ['trunk','watch','start','stock save','stock compare','stock clear'])
    assert(notes.includes('/mozu plants '+cmd));
  for(const term of ['勿相加','下半部','直接转送','实扣','替换旧盘点','不会恢复物品'])assert(notes.includes(term));
});
