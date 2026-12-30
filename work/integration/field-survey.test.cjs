'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const pins=require('../mod-audit/manifest.json');
const old=release(44), current=release(45);
const mod=current.modules.find(m=>m.id==='field_survey');
const packPath='kubejs/data/expedition/expedition_exchange/surveys.json';
const {surveys}=JSON.parse(current.files.get(packPath).content);
const artifacts=new Map();
function locked(prefix){
  if(artifacts.has(prefix))return artifacts.get(prefix);
  const matches=pins.filter(m=>m.file.startsWith(prefix));
  assert.equal(matches.length,1,prefix);
  const pin=matches[0];
  const jar=archive(path.join(process.env.MOZU_MODS_DIR,pin.file));
  assert.equal(jar.sha256.toLowerCase(),pin.sha256.toLowerCase(),pin.file);
  artifacts.set(prefix,jar);
  return jar;
}
test('disabling survey exactly restores 0.44. No recipe, growth or industrial drift',()=>{
  assert.deepEqual(release(45,{field_survey:false}).files,old.files);
  assert.deepEqual(current.recipes,old.recipes);
  const delta=[...new Set([...current.files.keys(),...old.files.keys()])].filter(k=>
    !old.files.has(k)||!current.files.has(k)||!Buffer.from(current.files.get(k).content).equals(Buffer.from(old.files.get(k).content)));
  assert.deepEqual(delta.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',packPath]);
  assert.deepEqual(surveys.map(s=>s.id),['mine','dive','ruin','path']);
});
test('native functional slots accept each relic and the head accessory',()=>{
  const el=locked('EnigmaticLegacy-');
  const slots=locked('curios-forge-');
  assert(slots.names.includes('top/theillusivec4/curios/api/type/inventory/ICurioStacksHandler.class'));
  for(const {slot,item} of surveys){
    const tag=JSON.parse(el.read('data/curios/tags/items/'+slot+'.json'));
    assert(tag.values.includes(item),item);
  }
  const head=JSON.parse(locked('create-1.20.1-').read('data/curios/tags/items/head.json'));
  assert(head.values.includes('create:goggles'));
});
test('headgear resources and salvage crate block ids exist in pinned mods',()=>{
  const files={create:'create-1.20.1-',dimdoors:'dimdoors-',silentgear:'silent-gear-',immersiveengineering:'ImmersiveEngineering-'};
  for(const id of surveys.flatMap(m=>m.heads)){
    const [ns,key]=id.split(':');
    assert(locked(files[ns]).names.includes('assets/'+ns+'/models/item/'+key+'.json'),id);
  }
  for(const crate of ['crate','reinforced_crate'])
    assert(locked(files.immersiveengineering).names.includes('assets/immersiveengineering/blockstates/'+crate+'.json'));
});
test('Create pressure sources match deployed tanks and the UI distinguishes air from time',()=>{
  const create=locked('create-1.20.1-');
  assert.deepEqual(JSON.parse(create.read('data/create/tags/items/pressurized_air_sources.json')).values.sort(),
    ['create:copper_backtank','create:netherite_backtank']);
  const air=create.read('com/simibubi/create/content/equipment/armor/BacktankUtil.class').toString('latin1');
  for(const name of ['getAir','maxAir','m_41784_','Air'])assert(air.includes(name));
  assert(current.jeiInfo.get('enigmaticlegacy:ocean_stone').lines.some(s=>s.includes('储气量')));
});
test('survey notes cover the four equipment pairs and waypoint controls without duplicate JEI pages',()=>{
  assert.equal(current.jeiInfo.size-old.jeiInfo.size,4);
  assert.deepEqual(Object.keys(mod.jeiInfo).sort(),surveys.map(s=>s.item).sort());
  for(const {item} of surveys){
    assert(!old.jeiInfo.has(item));
    const text=current.jeiInfo.get(item).lines.join(' ');
    for(const phrase of ['32 格','副手','普通指南针','主手','十分钟','/mozu gear field clear'])assert(text.includes(phrase));
    assert(mod.tooltips[item][0].includes('望远镜'));
  }
  assert(mod.tooltips['minecraft:spyglass'][0].includes('/mozu gear field'));
});
