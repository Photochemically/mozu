'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const key='kubejs/data/expedition/expedition_exchange/decisions.json';
const base=release(48),live=release(49);
test('0.49 only adds a decision page, command guidance and a data switch',()=>{
  assert.deepEqual(release(49,{gear_decisions:false}).files,base.files);
  const changed=[...new Set([...base.files.keys(),...live.files.keys()])].filter(k=>!base.files.has(k)||!live.files.has(k)||
    !Buffer.from(live.files.get(k).content).equals(Buffer.from(base.files.get(k).content)));
  assert.deepEqual(changed.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',key]);
  assert.deepEqual(live.recipes,base.recipes);
  assert.deepEqual(live.materials,base.materials);
  assert.deepEqual(live.items,base.items);
});
test('0.49 checks archived manifests independently of the current release and does not reissue books',()=>{
  const build=minor=>{
    const dir='../../outputs/联动试用版-v0.'+minor+'.0/';
    const {version,modules}=require(dir+'模块清单.json');
    const data=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
    const manifest=require(dir+'文件清单.json').files;
    assert.equal(data.files.size,manifest.length);
    for(const row of manifest)assert.equal(createHash('sha256').update(data.files.get(row.path).content).digest('hex'),row.sha256,row.path);
    return data.files;
  };
  const a=build(48),b=build(49);
  const changed=[...new Set([...a.keys(),...b.keys()])].filter(k=>!a.has(k)||!b.has(k)||
      !Buffer.from(a.get(k).content).equals(Buffer.from(b.get(k).content)));
  const guide='kubejs/server_scripts/expedition_guide.js',startup='kubejs/startup_scripts/expedition_items.js';
  assert.deepEqual(changed.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',key,guide,startup].sort());
  for(const path of [guide,startup])assert.equal(a.get(path).content.replaceAll('0.48.0','0.49.0'),b.get(path).content);
  assert(b.get(guide).content.includes('expeditionGuideV0290'));
});
test('equipment decisions cannot enable an absent comparison, service, fitting or survey module',()=>{
  for(const part_fitting of [true,false])for(const loadout_review of [true,false])
    for(const set_service of [true,false])for(const field_survey of [true,false]){
      const flags={part_fitting,loadout_review,set_service,field_survey};
      const release49=release(49,flags);
      for(const [stem,on] of Object.entries({fitting:part_fitting,loadout:loadout_review,roster:set_service,surveys:field_survey}))
        assert.equal(release49.files.has(key.replace('decisions',stem)),on);
      assert.deepEqual(JSON.parse(release49.files.get(key).content),{schema:1,page:6,parts:2,spares:1});
    }
});
test('gear plan directions are clear about examples, manual assembly and replacement cost',()=>{
  const text=live.jeiInfo.get('minecraft:smithing_table').lines.join(' ');
  for(const note of ['/mozu gear plan','无需使用锻造台','自动示例','购置费','部件','分级料','余件','不会自动扣料','fit check'])
    assert(text.includes(note),note);
});
