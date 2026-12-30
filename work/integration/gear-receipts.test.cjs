'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const key='kubejs/data/expedition/expedition_exchange/receipts.json';
const before=release(49),now=release(50);
test('switching off receipt tracking gives the preceding loadout with the current version string',()=>{
  assert.deepEqual(release(50,{gear_receipts:false}).files,before.files);
  for(const k of ['recipes','materials','items'])assert.deepEqual(now[k],before[k]);
  assert.deepEqual(JSON.parse(now.files.get(key).content),{schema:1,minutes:10,slots:6});
});
test('0.50 checks each archived hash and preserves guide issuance and pricing',()=>{
  function archived(minor){
    const root='../../outputs/联动试用版-v0.'+minor+'.0/';
    const {version,modules}=require(root+'模块清单.json');
    const {files}=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
    const manifest=require(root+'文件清单.json').files;
    assert.equal(manifest.length,files.size);
    assert.equal(new Set(manifest.map(m=>m.path)).size,files.size);
    for(const {path,sha256} of manifest)
      assert.equal(createHash('sha256').update(files.get(path).content).digest('hex'),sha256,path);
    return files;
  }
  const a=archived(49),b=archived(50);
  const changes=[...new Set([...a.keys(),...b.keys()])].filter(name=>!a.has(name)||!b.has(name)||
    !Buffer.from(a.get(name).content).equals(Buffer.from(b.get(name).content)));
  const guide='kubejs/server_scripts/expedition_guide.js',items='kubejs/startup_scripts/expedition_items.js';
  assert.deepEqual(changes.sort(),[key,'kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',guide,items].sort());
  for(const name of [guide,items])assert.equal(a.get(name).content.replaceAll('0.49.0','0.50.0'),b.get(name).content);
  assert(b.get(guide).content.includes('expeditionGuideV0290'));
});
test('the receipt resource cannot opt a player into an absent service or fitting system',()=>{
  for(const mask of Array.from({length:16},(_,n)=>n)){
    const flags={gear_decisions:!!(mask&1),part_fitting:!!(mask&2),loadout_review:!!(mask&4),set_service:!!(mask&8)};
    const {files}=release(50,flags);
    assert(files.has(key));
    for(const [i,stem] of ['decisions','fitting','loadout','roster'].entries())
      assert.equal(files.has(key.replace('receipts',stem)),!!(mask&(1<<i)),stem);
  }
});
test('iron helmet guidance separates net balances, anvil observations and workshop receipts',()=>{
  const text=now.jeiInfo.get('minecraft:iron_helmet').lines.join(' ');
  for(const part of ['gear plan check','gear fit check','旧件','十分钟','净变化','铁砧取件','离线','重生'])assert(text.includes(part),part);
});
