'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const {release}=require('./asset-history.cjs');
const key='kubejs/data/expedition/expedition_exchange/loadout.json';
const old=release(46),live=release(47);
test('disabling loadout restores the whole previous distribution',()=>{
  assert.deepEqual(release(47,{loadout_review:false}).files,old.files);
  const changed=[...new Set([...live.files.keys(),...old.files.keys()])].filter(k=>
    !old.files.has(k)||!live.files.has(k)||!Buffer.from(live.files.get(k).content).equals(Buffer.from(old.files.get(k).content)));
  assert.deepEqual(changed.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',key]);
  assert.deepEqual(live.recipes,old.recipes);
  assert.deepEqual(live.materials,old.materials);
});
test('field surveys and set repair are optional in all four combinations',()=>{
  for(const field_survey of [false,true])for(const set_service of [false,true]){
    const current=release(47,{field_survey,set_service});
    assert.equal(current.files.has(key.replace('loadout','surveys')),field_survey);
    assert.equal(current.files.has(key.replace('loadout','roster')),set_service);
    assert.deepEqual(JSON.parse(current.files.get(key).content),{schema:1,page:6,slots:2});
    for(const stem of ['suits','weaves','relics','service','materials']){
      const path=key.replace('loadout',stem);
      assert.deepEqual(current.files.get(path).content,old.files.get(path).content);
    }
  }
});
test('armour stand guidance keeps the former hand comparison separate',()=>{
  const text=live.jeiInfo.get('minecraft:armor_stand').lines.join(' ');
  for(const note of ['/mozu gear swap','预览只读','比较替代','耐久','品质','不同部位','词缀'])assert(text.includes(note),note);
  assert(!text.includes('/mozu gear compare'));
  assert.equal(live.jeiInfo.size,old.jeiInfo.size+1);
});
