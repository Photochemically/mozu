'use strict';
const assert = require('node:assert/strict');
const {openJar} = require('../loot-valuation/sources.cjs');
const city = require('../../integration/modules/city_supplies.json');

const conditionPath='data/lostcities/lostcities/conditions/chestloot.json';
const cityTable='lostcities:chests/lostcitychest', railTable='lostcities:chests/raildungeonchest';
const tablePath=id=>'kubejs/data/'+id.replace(':','/loot_tables/')+'.json';
const json=(jar,name)=>JSON.parse(jar.read(name).toString('utf8'));
function readDefaultChestLoot(jar=openJar('lostcities-')) { return json(jar,conditionPath); }
function readModuleChestLoot(resources=city.resources) {
  const key='kubejs/'+conditionPath;
  assert(resources[key],'Missing chestloot override');
  return resources[key];
}

// Validate all 37 condition rows, including duplicate targets, against the original.
// Resolve actual table references: a correct wrapper filename does not prove its contents.
function inspect(original,resources) {
  const mod=readModuleChestLoot(resources);
  assert.equal(mod.values.length,original.values.length);
  const expected=new Set();
  const rows=original.values.map(({value,...conditions},i)=>{
    assert(Object.keys(conditions).every(k=>['factor','range','inpart'].includes(k)));
    assert(Number.isSafeInteger(conditions.factor) && conditions.factor>0);
    if (conditions.range) assert(/^-?\d+,-?\d+$/.test(conditions.range));
    if (conditions.inpart) assert.equal(typeof conditions.inpart,'string');
    const wrapper='expedition:city_wrappers/'+value.replace(':','/');
    assert.deepEqual(mod.values[i],{...conditions,value:wrapper},'Changed chestloot row '+i);
    const kind=value===railTable?'rail':value===cityTable?'city':'vanilla';
    if(kind==='vanilla')assert(value.startsWith('minecraft:chests/'));
    const key=tablePath(wrapper);
    expected.add(key);
    const bonus=kind==='rail'?'expedition:rail_bonus':'expedition:city_bonus';
    assert.deepEqual(resources[key],{type:'minecraft:chest',pools:[value,bonus].map(name=>
      ({rolls:1,entries:[{type:'minecraft:loot_table',name}]}))},'Wrong wrapper contents '+wrapper);
    return {...conditions,wrapper,target:value,bonus,kind};
  });
  const prefix='kubejs/data/expedition/loot_tables/city_wrappers/';
  assert.deepEqual(Object.keys(resources).filter(s=>s.startsWith(prefix)).sort(),[...expected].sort());
  assert.deepEqual({...mod,values:[]},{...original,values:[]});
  const bonusPools={};
  for(const id of ['city_bonus','rail_bonus']){
    const {pools}=resources[tablePath('expedition:'+id)];
    const p=pools[0];
    assert(pools.length===1 && p.rolls===1 && p.conditions.length===1);
    const cond=p.conditions[0];
    assert(cond.condition==='minecraft:random_chance' && Number.isFinite(cond.chance) && cond.chance>=0 && cond.chance<=1);
    assert(p.entries.length>0 && p.entries.every(e=>e.type==='minecraft:item' && !e.conditions && e.weight>0));
    bonusPools[id]={chance:cond.chance,entries:p.entries.length};
  }
  const kinds=Object.fromEntries(['city','rail','vanilla'].map(k=>[k,rows.filter(r=>r.kind===k).length]));
  return {defaultCount:original.values.length,moduleCount:rows.length,wrappers:expected.size,kinds,bonusPools,rows};
}

function floorAt(blockY,cityGroundLevel) {
  assert(Number.isInteger(blockY) && Number.isInteger(cityGroundLevel));
  return Math.trunc((blockY-cityGroundLevel)/6)||0;
}
function choices(hook,floor,part) {
  assert(Number.isInteger(floor));
  const rows=hook.rows.filter(r=>{
    if(r.inpart && part!==r.inpart)return false;
    if(!r.range)return true;
    const [min,max]=r.range.split(',').map(Number);
    return floor>=min && floor<=max;
  });
  const total=rows.reduce((a,r)=>a+r.factor,0);
  assert(total>0);
  return {total,rows};
}

function analyze() {
  const jar=openJar('lostcities-');
  const hook=inspect(readDefaultChestLoot(jar),city.resources);
  const asset=name=>json(jar,'data/lostcities/lostcities/'+name+'.json');
  const common=asset('palettes/common').palette.find(x=>x.char==='C');
  assert(common.block.startsWith('minecraft:chest') && common.loot==='chestloot');
  assert(!asset('palettes/rails').palette.some(e=>e.char==='C'||e.loot==='chestloot'));
  const railPartMarkers={};
  for(const part of new Set(hook.rows.filter(r=>r.inpart).map(r=>r.inpart))){
    const data=asset('parts/'+part);
    assert.equal(data.refpalette,'rails');
    railPartMarkers[part]=data.slices.flat().join('').split('C').length-1;
  }
  return {...hook,railPartMarkers};
}
module.exports={readDefaultChestLoot,readModuleChestLoot,analyze,inspect,choices,floorAt};
