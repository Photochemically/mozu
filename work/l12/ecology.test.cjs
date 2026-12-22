'use strict';
// Locked pack definitions, not effective reload data or probabilities.
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const pin=require('../mod-audit/manifest.json').find(k=>k.file==='Apotheosis-1.20.1-7.4.8.jar');
const jar=archive(process.env.MOZU_APO_JAR||path.join(process.env.MOZU_MODS||'C:/mods',pin.file));
assert.equal(jar.sha256,pin.sha256.toLowerCase());
function pool(dir){
  const prefix='data/apotheosis/'+dir+'/overworld/';
  return Object.fromEntries(jar.names.filter(k=>k.startsWith(prefix)&&k.endsWith('.json'))
    .map(k=>[k.slice(prefix.length,-5),JSON.parse(jar.read(k))]));
}
test('the pinned natural overworld boss roster has exactly one hostile mount',()=>{
  const bosses=pool('bosses');
  assert.deepEqual(Object.keys(bosses).sort(),['husk','skeleton','stray','vindicator','witch','zombie']);
  for(const [id,b] of Object.entries(bosses)){
    assert.equal(b.entity,'minecraft:'+id);
    if(id==='stray')assert.equal(b.mount.entity,'spider');
    else assert.equal(b.mount,undefined);
  }
});
test('delayed bows and non-hostile mounts are independent from natural boss riders',()=>{
  const mini=pool('minibosses');
  assert.deepEqual(Object.keys(mini).sort(),['craig','honeyed_archer','undead_knight']);
  for(const [id,mount] of Object.entries({honeyed_archer:'minecraft:bee',undead_knight:'minecraft:skeleton_horse'})){
    const row=mini[id];
    assert.deepEqual(row.dimensions,['minecraft:overworld']);
    assert.deepEqual(row.entities,['minecraft:skeleton','minecraft:stray']);
    assert.deepEqual(row.valid_gear_sets,['#overworld_bow']);
    assert.equal(row.mount.entity,mount);
    assert.deepEqual(row.exclusions.find(e=>e.type==='apotheosis:spawn_type').spawn_types,
      ['spawn_egg','spawner','mob_summoned','conversion']);
    assert.equal(row.exclusions.find(e=>e.type==='apotheosis:surface_type').rule,'needs_surface');
  }
  assert.deepEqual(mini.craig.entities,['minecraft:goat']);
  assert.deepEqual(mini.craig.supporting_entities.map(s=>s.entity),['minecraft:sheep']);
});
