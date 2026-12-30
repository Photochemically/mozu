'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const {release}=require('./asset-history.cjs');
const prefix='kubejs/data/expedition/expedition_exchange/';
const key=prefix+'fitting.json';
const old=release(47),live=release(48);

test('0.48 fits using the native recipe and has no new crafting or equipment rules',()=>{
  assert.deepEqual(release(48,{part_fitting:false}).files,old.files);
  const changed=[...new Set([...live.files.keys(),...old.files.keys()])].filter(k=>
    !old.files.has(k)||!live.files.has(k)||!Buffer.from(live.files.get(k).content).equals(Buffer.from(old.files.get(k).content)));
  assert.deepEqual(changed.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',key]);
  assert.deepEqual(live.recipes,old.recipes);
  assert.deepEqual(live.materials,old.materials);
  assert.deepEqual(JSON.parse(live.files.get(key).content),{schema:1,parts:2,recipe:'silentgear:swap_gear_part'});
});
test('archived releases only change five payloads, preserving the actual guide claim flag',()=>{
  const {assemble}=require('./build.cjs');
  const {createHash}=require('node:crypto');
  const build=minor=>{
    const base='../../outputs/联动试用版-v0.'+minor+'.0/';
    const {version,modules}=require(base+'模块清单.json');
    const flags=Object.fromEntries(modules.map(m=>[m.id,true]));
    const cfg={version,guideVersion:'0.29.0',modules:flags};
    const result=assemble(cfg);
    const manifest=require(base+'文件清单.json').files;
    assert.equal(result.files.size,manifest.length);
    for(const file of manifest)assert.equal(createHash('sha256').update(result.files.get(file.path).content).digest('hex'),file.sha256,file.path);
    return result;
  };
  const a=build(47).files,b=build(48).files;
  const compare=[...new Set([...a.keys(),...b.keys()])].filter(k=>!a.has(k)||!b.has(k)||
    !Buffer.from(a.get(k).content).equals(Buffer.from(b.get(k).content)));
  const guide='kubejs/server_scripts/expedition_guide.js',items='kubejs/startup_scripts/expedition_items.js';
  assert.deepEqual(compare.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',key,guide,items].sort());
  for(const path of [guide,items])assert.equal(a.get(path).content.replaceAll('0.47.0','0.48.0'),b.get(path).content);
  assert(b.get(guide).content.includes('expeditionGuideV0290'));
});
test('set service and exploration overlays remain independently selectable',()=>{
  for(const field_survey of [false,true])for(const set_service of [false,true]){
    const flags={field_survey,set_service};
    const current=release(48,flags);
    assert.equal(current.files.has(prefix+'surveys.json'),field_survey);
    assert.equal(current.files.has(prefix+'roster.json'),set_service);
    assert.deepEqual(current.files.get(key),live.files.get(key));
    for(const stem of ['suits','weaves','loadout','materials','service']){
      const path=prefix+stem+'.json';
      assert.deepEqual(current.files.get(path),old.files.get(path));
    }
  }
});
test('fitting does not silently enable a disabled loadout module',()=>{
  const single=release(48,{loadout_review:false});
  assert(!single.files.has(prefix+'loadout.json'));
  assert(single.files.has(key));
  assert.deepEqual(release(48,{loadout_review:false,part_fitting:false}).files,release(46).files);
});
test('workbench guidance distinguishes preview, manual assembly and the personal receipt',()=>{
  const text=live.jeiInfo.get('minecraft:crafting_table').lines.join(' ');
  for(const note of ['试装','不会消耗','工作台换件','/mozu gear fit check','余件','记下方案','十分钟','离线'])assert(text.includes(note),note);
});
